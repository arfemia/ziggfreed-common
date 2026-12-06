package com.ziggfreed.common.entity.title;

import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.event.events.player.PlayerConnectEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.playerdata.ZigPlayerRecordsRestoredEvent;
import com.ziggfreed.common.util.SafeLog;

/**
 * The per-player record of the MARKS a player holds (a mark is a short sign beside their name: above the head, in
 * menus, in chat) and the one they chose to show, persisted by the library so any mod can grant a mark and the library
 * shows it, whichever mods are installed. It is its own record beside {@link ZigTitleComponent}, never a leaf of it: a
 * 1.x CommonLib knows the title record and would drop a leaf it does not know at its next save, while it writes a record
 * it does not know at all back whole, so a server rolled back and upgraded again keeps every mark.
 *
 * <p>The title record's discipline holds here: ids lower-cased at write, an id carrying {@code '|'} or {@code ':'}
 * refused ({@link ZigTitleComponent#usesReservedDelimiter}, the held set persisting as one {@code '|'}-joined string),
 * a shown mark always a held one ({@link #shownMark()}), and {@code ChoseNone} kept while the player's last choice was
 * to show no mark, so a mark they earn later does not show itself.
 *
 * <p>{@link #register} runs once from the library's setup, BEFORE any world loads, and {@link #install} hangs the
 * connect hook (attach one to every player and seed {@link ActiveTitles}' marks), the disconnect hook (write that record
 * down) and the restore hook (seed again from a record a consumer's own store put in place). Write it only through
 * zc-objectives' mark write path ({@code MarkUnlocks}), which announces each change and keeps {@link ActiveTitles}
 * current. A reader PEEKS it ({@code TYPE} is null when registration failed) and treats a missing record as no marks.
 */
public class ZigMarkComponent implements Component<EntityStore> {

    /** The engine registry id; the persisted save key for this component. */
    public static final String REGISTRY_ID = "ZiggfreedCommon:Marks";

    /** The save's {@code Version} leaf. */
    public static final int VERSION = 1;

    /** The registered type, or null until {@link #register} runs (or when it failed). */
    @Nullable
    public static ComponentType<EntityStore, ZigMarkComponent> TYPE;

    /** Lower-cased ids of every mark the player holds. */
    private Set<String> heldMarks;

    /** The lower-cased id of the mark the player shows, or null; read through {@link #shownMark()}. */
    @Nullable
    private volatile String shownMark;

    /** The player chose to show no mark: a mark they earn later does not show itself. Saved only while set. */
    private volatile boolean choseNone;

    public static final BuilderCodec<ZigMarkComponent> CODEC;

    static {
        var builder = BuilderCodec.builder(ZigMarkComponent.class, ZigMarkComponent::new);
        builder.versioned().codecVersion(VERSION);
        builder.append(new KeyedCodec<>("HeldMarks", Codec.STRING),
                (c, v, info) -> c.heldMarks = ZigTitleComponent.deserializeStringSet(v),
                (c, info) -> ZigTitleComponent.serializeStringSet(c.heldMarks)).add();
        builder.append(new KeyedCodec<>("ShownMark", Codec.STRING),
                (c, v, info) -> c.shownMark = ZigTitleComponent.normalize(v),
                (c, info) -> c.shownMark == null ? "" : c.shownMark).add();
        builder.append(new KeyedCodec<>("ChoseNone", Codec.BOOLEAN),
                (c, v, info) -> c.choseNone = Boolean.TRUE.equals(v),
                (c, info) -> c.choseNone ? Boolean.TRUE : null).add();
        CODEC = builder.build();
    }

    public ZigMarkComponent() {
        this.heldMarks = ConcurrentHashMap.newKeySet();
    }

    /**
     * Register the component type. Called once at library setup, BEFORE any world loads. Never throws: a failure logs
     * and leaves {@link #TYPE} unset, and every reader guards on that.
     */
    @Nullable
    public static ComponentType<EntityStore, ZigMarkComponent> register(
            @Nonnull ComponentRegistryProxy<EntityStore> registry) {
        try {
            TYPE = registry.registerComponent(ZigMarkComponent.class, REGISTRY_ID, CODEC);
            return TYPE;
        } catch (Throwable t) {
            SafeLog.warn("[mark] could not register ZigMarkComponent", t);
            return null;
        }
    }

    /**
     * Hang the connect hook (attach and seed {@link ActiveTitles}' marks), the disconnect hook (write it down) and the
     * restore hook (seed again from a record a consumer's own store put in place). {@link ActiveTitles}' file is read
     * back by the title record's own install.
     */
    public static void install(@Nonnull PluginBase plugin) {
        plugin.getEventRegistry().register(PlayerConnectEvent.class, ZigMarkComponent::onPlayerConnect);
        plugin.getEventRegistry().register(PlayerDisconnectEvent.class, ZigMarkComponent::onPlayerDisconnect);
        plugin.getEventRegistry().registerGlobal(ZigPlayerRecordsRestoredEvent.class,
                ZigMarkComponent::onRecordsRestored);
    }

    private static void onRecordsRestored(@Nonnull ZigPlayerRecordsRestoredEvent event) {
        try {
            if (TYPE == null || !event.restored(REGISTRY_ID)) {
                return;
            }
            Ref<EntityStore> ref = PlayerAccess.liveRef(event.playerId());
            if (ref == null) {
                return;
            }
            seed(event.playerId(), ref.getStore().getComponent(ref, TYPE));
        } catch (Throwable t) {
            SafeLog.warn("[mark] could not seed a restored mark record: " + t.getMessage());
        }
    }

    private static void onPlayerConnect(@Nonnull PlayerConnectEvent event) {
        try {
            if (TYPE == null) {
                return;
            }
            // The holder is not in a world yet, so reading the saved record here is thread-safe.
            ZigMarkComponent record = event.getHolder().ensureAndGetComponent(TYPE);
            PlayerRef playerRef = event.getPlayerRef();
            seed(playerRef == null ? null : playerRef.getUuid(), record);
        } catch (Throwable t) {
            SafeLog.warn("[mark] could not ensure the mark record", t);
        }
    }

    private static void onPlayerDisconnect(@Nonnull PlayerDisconnectEvent event) {
        try {
            ActiveTitles.flush();
        } catch (Throwable t) {
            SafeLog.warn("[mark] could not write down a leaving player's shown mark: " + t.getMessage());
        }
    }

    /** Put what {@code record} holds (the shown mark and every held one) into the record for {@code playerId}. */
    static void seed(@Nullable UUID playerId, @Nullable ZigMarkComponent record) {
        if (playerId == null) {
            return;
        }
        ActiveTitles.refreshMarks(playerId, record == null ? null : record.shownMark(),
                record == null ? null : record.heldMarks);
    }

    /** Every mark the player holds, lower-cased, unmodifiable, in no set order. */
    @Nonnull
    public Set<String> held() {
        return Collections.unmodifiableSet(heldMarks);
    }

    /** True when {@code markId} (any case) is held. */
    public boolean holds(@Nullable String markId) {
        String id = ZigTitleComponent.normalize(markId);
        return id != null && heldMarks.contains(id);
    }

    /** Hold {@code markId}. True when newly added; a blank or reserved id is refused with one warning. */
    public boolean unlock(@Nullable String markId) {
        if (markId == null || markId.isBlank()) {
            return false;
        }
        if (ZigTitleComponent.usesReservedDelimiter(markId)) {
            SafeLog.warn("[mark] the mark id '" + markId + "' is REFUSED: it contains '|' or ':',"
                    + " which the per-player save format reserves. Rename the mark.");
            return false;
        }
        return heldMarks.add(markId.trim().toLowerCase(Locale.ROOT));
    }

    /** Take {@code markId} away, and stop showing it if it was shown. True when it was there. */
    public boolean revoke(@Nullable String markId) {
        String id = ZigTitleComponent.normalize(markId);
        if (id == null || !heldMarks.remove(id)) {
            return false;
        }
        if (id.equals(shownMark)) {
            shownMark = null;
        }
        return true;
    }

    /** The mark the player shows, lower-cased, or null for none; never one they do not hold. */
    @Nullable
    public String shownMark() {
        String shown = shownMark;
        return shown != null && heldMarks.contains(shown) ? shown : null;
    }

    /** Show {@code markId}, which clears {@link #choseNone()}. True when that changed what is shown. */
    public boolean show(@Nullable String markId) {
        String id = ZigTitleComponent.normalize(markId);
        if (id == null || !heldMarks.contains(id)) {
            return false;
        }
        choseNone = false;
        if (id.equals(shownMark())) {
            return false;
        }
        shownMark = id;
        return true;
    }

    /** Show no mark, which marks {@link #choseNone()}. True when one was shown. */
    public boolean showNone() {
        boolean wasShowing = shownMark() != null;
        shownMark = null;
        choseNone = true;
        return wasShowing;
    }

    /** True when the player's last choice was to show no mark and they have shown none since. */
    public boolean choseNone() {
        return choseNone;
    }

    @Override
    @SuppressWarnings("CloneDeclaresCloneNotSupported")
    public ZigMarkComponent clone() {
        ZigMarkComponent c = new ZigMarkComponent();
        c.heldMarks.addAll(this.heldMarks);
        c.shownMark = this.shownMark;
        c.choseNone = this.choseNone;
        return c;
    }
}
