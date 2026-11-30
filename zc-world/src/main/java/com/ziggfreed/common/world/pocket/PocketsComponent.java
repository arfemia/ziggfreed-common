package com.ziggfreed.common.world.pocket;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.map.MapCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.event.events.player.PlayerConnectEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.codec.DeferredCodec;
import com.ziggfreed.common.util.SafeLog;

/**
 * What each of a player's pockets holds ({@link PocketAsset}), saved with the player ({@link #REGISTRY_ID}): per pocket
 * id, the pocket's own item container, every stack whole through the engine's own container codec (its slot, its count
 * and its metadata), so a pocket is a chest that rides its player.
 *
 * <p><b>The container is the record.</b> A pocket's window shows this very container ({@link Pockets#open}), never a
 * copy written back later, so there is one place the items are: a move between the bag and the pocket is the engine's
 * own move between two containers of one player, and the engine saves the bag and this record together, in the one
 * save of the player's entity. A pocket with nothing in it is not written. Registered at library setup, before any
 * world loads, and attached to every player on connect, so a save carrying it always reads back; a stack whose item the
 * server no longer has (its mod removed) is read as written and saved again, never dropped.
 *
 * <p><b>Nothing is ever taken out but by the player.</b> No code here removes a stack: a pocket only grows ({@link
 * #sized}), a pocket the server no longer ships keeps its container under its id, and a version of the library that
 * does not know this record (a rollback) keeps it whole as an unknown component of the player.
 */
public final class PocketsComponent implements Component<EntityStore> {

    /** The engine registry id; the persisted save key. Saved data: never respelt. */
    public static final String REGISTRY_ID = "ZiggfreedCommon:Pockets";

    /** The save's {@code Version} leaf (zc-core's {@code codec/} router). */
    public static final int VERSION = 1;

    /** One pocket's container, the engine's own codec, resolved only when a container actually flows. */
    private static final Codec<PocketContainer> CONTAINER = new DeferredCodec<>(() -> PocketContainer.CODEC);

    /** Every pocket by its id. */
    private static final Codec<Map<String, PocketContainer>> POCKETS =
            new MapCodec<>(CONTAINER, LinkedHashMap::new, false);

    @Nonnull
    public static final BuilderCodec<PocketsComponent> CODEC = BuilderCodec
            .builder(PocketsComponent.class, PocketsComponent::new)
            .versioned()
            .codecVersion(VERSION)
            .append(new KeyedCodec<>("Pockets", POCKETS),
                    (c, v) -> c.load(v),
                    c -> c.save()).add()
            .build();

    /** The registered type, or null until {@link #register} runs (or when it failed). */
    @Nullable
    private static volatile ComponentType<EntityStore, PocketsComponent> type;

    /** Pocket id (lower case) to its container. */
    private final Map<String, PocketContainer> pockets = new ConcurrentHashMap<>();

    public PocketsComponent() {
    }

    /**
     * Register the component type. Once, at library setup, BEFORE any world loads. Never throws: a failure logs and
     * leaves the type unset, and then no pocket opens this boot (nothing is written, so nothing is lost).
     */
    @Nullable
    public static ComponentType<EntityStore, PocketsComponent> register(
            @Nonnull ComponentRegistryProxy<EntityStore> registry) {
        try {
            type = registry.registerComponent(PocketsComponent.class, REGISTRY_ID, CODEC);
            return type;
        } catch (Throwable t) {
            SafeLog.warn("[pocket] could not register the pocket record: no pocket opens this boot", t);
            return null;
        }
    }

    /** Hang the connect hook that attaches one of these to every player's holder. */
    public static void install(@Nonnull PluginBase plugin) {
        plugin.getEventRegistry().register(PlayerConnectEvent.class, PocketsComponent::onPlayerConnect);
    }

    /** The registered type, or null when registration has not run or failed. */
    @Nullable
    public static ComponentType<EntityStore, PocketsComponent> getComponentType() {
        return type;
    }

    private static void onPlayerConnect(@Nonnull PlayerConnectEvent event) {
        try {
            ComponentType<EntityStore, PocketsComponent> registered = type;
            if (registered != null) {
                event.getHolder().ensureAndGetComponent(registered);
            }
        } catch (Throwable t) {
            SafeLog.warn("[pocket] could not attach the pocket record", t);
        }
    }

    /** The record on the player at {@code ref}, or null (no player, not registered); on that entity's world thread. */
    @Nullable
    public static PocketsComponent of(@Nonnull ComponentAccessor<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        ComponentType<EntityStore, PocketsComponent> registered = type;
        if (registered == null || !ref.isValid()) {
            return null;
        }
        try {
            return store.getComponent(ref, registered);
        } catch (Throwable t) {
            SafeLog.fine("[pocket] the pocket record could not be read: " + t.getMessage());
            return null;
        }
    }

    // ==================== Reads ====================

    /** The container pocket {@code id} keeps (any case), or null when it has never held anything. */
    @Nullable
    public SimpleItemContainer get(@Nonnull String id) {
        return pocket(id);
    }

    /** {@link #get} as the pocket's own container class, for the window that shows it. */
    @Nullable
    PocketContainer pocket(@Nonnull String id) {
        return pockets.get(key(id));
    }

    /** Every pocket id holding at least one stack, sorted. */
    @Nonnull
    public Set<String> heldIds() {
        TreeSet<String> out = new TreeSet<>();
        for (Map.Entry<String, PocketContainer> e : pockets.entrySet()) {
            if (!e.getValue().isEmpty()) {
                out.add(e.getKey());
            }
        }
        return Collections.unmodifiableSet(out);
    }

    /** How many stacks pocket {@code id} holds (0 for none). */
    public int stacks(@Nonnull String id) {
        SimpleItemContainer held = get(id);
        if (held == null) {
            return 0;
        }
        int n = 0;
        for (short slot = 0; slot < held.getCapacity(); slot++) {
            if (!ItemStack.isEmpty(held.getItemStack(slot))) {
                n++;
            }
        }
        return n;
    }

    // ==================== The one container a pocket has ====================

    /**
     * Pocket {@code id}'s container, at least {@code size} slots: made empty the first time, grown when the pocket
     * grew (a new container of the new size holding every stack in its own slot, the old one emptied and let go), and
     * never shrunk, so the slots past a smaller size keep what they hold. On the player's world thread, with no window
     * open on this pocket (its opener closes the player's earlier one first).
     */
    @Nonnull
    PocketContainer sized(@Nonnull String id, int size) {
        String key = key(id);
        int wanted = Math.max(1, Math.min(Short.MAX_VALUE, size));
        PocketContainer held = pockets.get(key);
        if (held != null && held.getCapacity() >= wanted) {
            return held;
        }
        PocketContainer grown = new PocketContainer((short) wanted);
        if (held != null) {
            for (short slot = 0; slot < held.getCapacity(); slot++) {
                ItemStack stack = held.getItemStack(slot);
                if (!ItemStack.isEmpty(stack)) {
                    grown.setItemStackForSlot(slot, stack, false);
                }
            }
            // The old container is let go emptied, so no reference to it can hand a stack out a second time.
            held.removeAllItemStacks();
        }
        pockets.put(key, grown);
        return grown;
    }

    @Nonnull
    private static String key(@Nonnull String id) {
        return id.trim().toLowerCase(Locale.ROOT);
    }

    // ==================== Save ====================

    /** Each pocket holding something, sorted, as its container; null when none does, so nothing is written. */
    @Nullable
    private Map<String, PocketContainer> save() {
        Map<String, PocketContainer> out = new TreeMap<>();
        for (Map.Entry<String, PocketContainer> e : pockets.entrySet()) {
            if (!e.getValue().isEmpty()) {
                out.put(e.getKey(), e.getValue());
            }
        }
        return out.isEmpty() ? null : out;
    }

    private void load(@Nullable Map<String, PocketContainer> saved) {
        pockets.clear();
        if (saved == null) {
            return;
        }
        for (Map.Entry<String, PocketContainer> e : saved.entrySet()) {
            if (e.getKey() == null || e.getKey().isBlank() || e.getValue() == null) {
                continue;
            }
            pockets.put(key(e.getKey()), e.getValue());
        }
    }

    /** A deep copy, so a save on another thread never reads a container mid-move. */
    @Override
    public PocketsComponent clone() {
        PocketsComponent copy = new PocketsComponent();
        for (Map.Entry<String, PocketContainer> e : pockets.entrySet()) {
            copy.pockets.put(e.getKey(), e.getValue().clone());
        }
        return copy;
    }

    @Override
    public String toString() {
        Map<String, Integer> counts = new TreeMap<>();
        for (String id : pockets.keySet()) {
            counts.put(id, stacks(id));
        }
        return "PocketsComponent" + counts;
    }
}
