package com.ziggfreed.common.track.fusion;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.interaction.NativeChainFire;
import com.ziggfreed.common.util.SafeLog;

/**
 * What a fusion's parts are on this server: the seam a mod that HAS abilities fills with its own, so a fusion names its
 * abilities by that mod's ids and the library names none (M513). One filling at a time, the last one winning.
 *
 * <p>Unfilled, the library's own answer stands ({@link #NATIVE}): a part is a game {@code RootInteraction} id, known
 * when the game has one by that id, always learned, costing nothing, waiting its root's own cooldown, and cast by
 * firing the root on the player. So a fusion works on a server running the library alone.
 */
public final class FusionParts {

    /** One part as the composition reads it: what it costs in which pool, and how long it waits, as authored. */
    public record Part(@Nonnull String id, @Nullable String costStat, double costAmount, long cooldownMs) {

        /** A part costing nothing. */
        @Nonnull
        public static Part free(@Nonnull String id, long cooldownMs) {
            return new Part(id, null, 0.0, cooldownMs);
        }

        /** Does it cost anything? */
        public boolean costs() {
            return costStat != null && !costStat.isBlank() && costAmount > 0.0;
        }
    }

    /** A mod's answer for the abilities it owns. World thread for every call that takes a store. */
    public interface Parts {

        /** Is {@code id} (lower case) an ability of this mod a player presses, so one they may fuse? */
        boolean isPart(@Nonnull String id);

        /** May a fused chain cast {@code id} (lower case): a part, or something only a chain casts (an effect)? */
        boolean isCastable(@Nonnull String id);

        /** Has the player at {@code ref} learned the part {@code id}? */
        boolean learned(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull String id);

        /** The part's cost and cooldown as authored, before the caster's own cuts; null for one unknown. */
        @Nullable
        Part part(@Nonnull String id);

        /**
         * What the part {@code id} would cost in the pool {@code stat} (a stat id), at the rate the mod prices that pool
         * at; NaN when it cannot say. Read when a fusion's parts pay from two pools, so the fused cast pays one.
         */
        default double costIn(@Nonnull String id, @Nonnull String stat) {
            return Double.NaN;
        }

        /** Why the player cannot cast part {@code id} right now (its own cooldown, a weapon it needs), or null. */
        @Nullable
        default Message notReady(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
                @Nonnull String id) {
            return null;
        }

        /**
         * Cast {@code id} on the player at {@code ref} as one step of a fused cast, costing nothing: a part
         * ({@code asPart}, its own cooldown started) or an effect. True when it went off.
         */
        boolean cast(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull String id,
                boolean asPart);

        /** What a player calls {@code id}. */
        @Nonnull
        Message name(@Nonnull String id);
    }

    /** The library's own parts: a game {@code RootInteraction} id, fired on the player. */
    public static final Parts NATIVE = new Parts() {

        @Override
        public boolean isPart(@Nonnull String id) {
            return root(id) != null;
        }

        @Override
        public boolean isCastable(@Nonnull String id) {
            return root(id) != null;
        }

        @Override
        public boolean learned(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull String id) {
            return true;
        }

        @Nullable
        @Override
        public Part part(@Nonnull String id) {
            RootInteraction root = root(id);
            if (root == null) {
                return null;
            }
            long cooldownMs = 0L;
            try {
                if (root.getCooldown() != null) {
                    cooldownMs = Math.max(0L, Math.round(root.getCooldown().cooldown * 1000.0));
                }
            } catch (Throwable t) {
                cooldownMs = 0L;
            }
            return Part.free(id, cooldownMs);
        }

        @Override
        public boolean cast(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull String id,
                boolean asPart) {
            RootInteraction root = root(id);
            return root != null && NativeChainFire.fire(store, ref, root.getId(), InteractionType.Dodge);
        }

        @Nonnull
        @Override
        public Message name(@Nonnull String id) {
            RootInteraction root = root(id);
            return FusionText.line("part.native", root == null ? id : root.getId());
        }
    };

    private static final AtomicReference<Parts> FILLED = new AtomicReference<>();
    private static final AtomicBoolean REPORTED = new AtomicBoolean();

    private FusionParts() {
    }

    /** Answer every fusion's parts through {@code parts}; null puts the library's own answer back. Last fill wins. */
    public static void fill(@Nullable Parts parts) {
        Parts before = FILLED.getAndSet(parts);
        if (parts != null && before != null && before != parts && REPORTED.compareAndSet(false, true)) {
            SafeLog.info("[track] a second mod answers what a fusion's parts are; the last one to load counts");
        }
    }

    /** Does a mod answer for the parts on this server (else the library's own game interactions)? */
    public static boolean isFilled() {
        return FILLED.get() != null;
    }

    /** The answer in force: a mod's, else {@link #NATIVE}. */
    @Nonnull
    public static Parts current() {
        Parts parts = FILLED.get();
        return parts == null ? NATIVE : parts;
    }

    /** Empty the seam; for a test starting from nothing. */
    public static void resetForTests() {
        FILLED.set(null);
        REPORTED.set(false);
    }

    /** The game root an id names: as written, else any case; null when the game has none or cannot be asked. */
    @Nullable
    static RootInteraction root(@Nullable String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        try {
            RootInteraction root = RootInteraction.getAssetMap().getAsset(id.trim());
            if (root != null) {
                return root;
            }
            for (String key : RootInteraction.getAssetMap().getAssetMap().keySet()) {
                if (key != null && key.equalsIgnoreCase(id.trim())) {
                    return RootInteraction.getAssetMap().getAsset(key);
                }
            }
            return null;
        } catch (Throwable t) {
            return null;
        }
    }
}
