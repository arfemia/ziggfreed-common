package com.ziggfreed.common.entity.look;

import java.util.Collections;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.event.events.player.PlayerConnectEvent;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.entity.title.ZigTitleComponent;
import com.ziggfreed.common.util.SafeLog;

/**
 * The per-player record of the LOOKS a player owns (a look is how everyone around them sees them: a glow, a trail)
 * and the one they wear, persisted by the library so any mod can grant a look and the library draws it, whichever
 * mods are installed. A look is drawn by a held effect gated on {@code ziggfreedcommon:look_worn}, which reads this
 * record live; nothing here knows what a look looks like.
 *
 * <p>Its own record, beside the title and mark records and never a leaf of either: a look is no title, and a
 * CommonLib that does not know this record writes it back whole. The title record's id discipline holds here
 * ({@link ZigTitleComponent#normalize}, {@link ZigTitleComponent#usesReservedDelimiter}): ids lower-cased at write, an
 * id carrying {@code '|'} or {@code ':'} refused, the owned set saved as one {@code '|'}-joined string, and a worn
 * look always an owned one ({@link #wornLook()}).
 *
 * <p>{@link #register} runs once from the library's setup, BEFORE any world loads, and {@link #install} hangs the
 * connect hook that attaches one to every player (a save from before looks existed gets an empty one). Write it only
 * through zc-objectives' look write path ({@code look/LookUnlocks}), which announces each change, the saved-record
 * event included, so a consumer keeping player data outside the engine's save writes it. A reader PEEKS it
 * ({@code TYPE} is null when registration failed) and treats a missing record as no looks.
 */
public class ZigLookComponent implements Component<EntityStore> {

    /** The engine registry id; the persisted save key for this component, and the record id its change event names. */
    public static final String REGISTRY_ID = "ZiggfreedCommon:Looks";

    /** The save's {@code Version} leaf. */
    public static final int VERSION = 1;

    /** The registered type, or null until {@link #register} runs (or when it failed). */
    @Nullable
    public static ComponentType<EntityStore, ZigLookComponent> TYPE;

    /** Lower-cased ids of every look the player owns. */
    private Set<String> ownedLooks;

    /** The lower-cased id of the look the player wears, or null; read through {@link #wornLook()}. */
    @Nullable
    private volatile String wornLook;

    public static final BuilderCodec<ZigLookComponent> CODEC;

    static {
        var builder = BuilderCodec.builder(ZigLookComponent.class, ZigLookComponent::new);
        builder.versioned().codecVersion(VERSION);
        builder.append(new KeyedCodec<>("OwnedLooks", Codec.STRING),
                (c, v, info) -> c.ownedLooks = ZigTitleComponent.deserializeStringSet(v),
                (c, info) -> ZigTitleComponent.serializeStringSet(c.ownedLooks)).add();
        builder.append(new KeyedCodec<>("WornLook", Codec.STRING),
                (c, v, info) -> c.wornLook = ZigTitleComponent.normalize(v),
                (c, info) -> c.wornLook == null ? "" : c.wornLook).add();
        CODEC = builder.build();
    }

    public ZigLookComponent() {
        this.ownedLooks = ConcurrentHashMap.newKeySet();
    }

    /**
     * Register the component type. Called once at library setup, BEFORE any world loads. Never throws: a failure logs
     * and leaves {@link #TYPE} unset, and every reader guards on that.
     */
    @Nullable
    public static ComponentType<EntityStore, ZigLookComponent> register(
            @Nonnull ComponentRegistryProxy<EntityStore> registry) {
        try {
            TYPE = registry.registerComponent(ZigLookComponent.class, REGISTRY_ID, CODEC);
            return TYPE;
        } catch (Throwable t) {
            SafeLog.warn("[look] could not register ZigLookComponent", t);
            return null;
        }
    }

    /** Hang the connect hook that attaches one of these to every player. */
    public static void install(@Nonnull PluginBase plugin) {
        plugin.getEventRegistry().register(PlayerConnectEvent.class, ZigLookComponent::onPlayerConnect);
    }

    private static void onPlayerConnect(@Nonnull PlayerConnectEvent event) {
        try {
            if (TYPE == null) {
                return;
            }
            event.getHolder().ensureAndGetComponent(TYPE);
        } catch (Throwable t) {
            SafeLog.warn("[look] could not ensure the look record", t);
        }
    }

    /** Every look the player owns, lower-cased, unmodifiable, in no set order. */
    @Nonnull
    public Set<String> owned() {
        return Collections.unmodifiableSet(ownedLooks);
    }

    /** True when {@code lookId} (any case) is owned. */
    public boolean owns(@Nullable String lookId) {
        String id = ZigTitleComponent.normalize(lookId);
        return id != null && ownedLooks.contains(id);
    }

    /** Own {@code lookId}. True when newly added; a blank or reserved id is refused with one warning. */
    public boolean unlock(@Nullable String lookId) {
        if (lookId == null || lookId.isBlank()) {
            return false;
        }
        if (ZigTitleComponent.usesReservedDelimiter(lookId)) {
            SafeLog.warn("[look] the look id '" + lookId + "' is REFUSED: it contains '|' or ':',"
                    + " which the per-player save format reserves. Rename the look.");
            return false;
        }
        return ownedLooks.add(lookId.trim().toLowerCase(Locale.ROOT));
    }

    /** Take {@code lookId} away, and take it off if it was worn. True when it was owned. */
    public boolean revoke(@Nullable String lookId) {
        String id = ZigTitleComponent.normalize(lookId);
        if (id == null || !ownedLooks.remove(id)) {
            return false;
        }
        if (id.equals(wornLook)) {
            wornLook = null;
        }
        return true;
    }

    /** The look the player wears, lower-cased, or null for none; never one they do not own. */
    @Nullable
    public String wornLook() {
        String worn = wornLook;
        return worn != null && ownedLooks.contains(worn) ? worn : null;
    }

    /** Wear {@code lookId}, which must be owned. True when that changed what is worn. */
    public boolean wear(@Nullable String lookId) {
        String id = ZigTitleComponent.normalize(lookId);
        if (id == null || !ownedLooks.contains(id) || id.equals(wornLook())) {
            return false;
        }
        wornLook = id;
        return true;
    }

    /** Wear no look. True when one was worn. */
    public boolean takeOff() {
        boolean wasWearing = wornLook() != null;
        wornLook = null;
        return wasWearing;
    }

    @Override
    @SuppressWarnings("CloneDeclaresCloneNotSupported")
    public ZigLookComponent clone() {
        ZigLookComponent c = new ZigLookComponent();
        c.ownedLooks.addAll(this.ownedLooks);
        c.wornLook = this.wornLook;
        return c;
    }
}
