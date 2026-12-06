package com.ziggfreed.common.damage.pvp;

import java.util.List;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.meta.MetaKey;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.util.SafeLog;

/**
 * A player's hit on a player that the engine's PvP switch would refuse, let through where it is wanted, PvP off
 * included: the engine's own player filter ({@code DamageSystems.PlayerDamageFilterSystem}) cancels every hit whose
 * source is a player while its world's PvP is off, the player's own blast and fire on themselves among them, so a
 * hit wanted anyway is marked just before that filter ({@link Mark}, only a hit nothing cancelled yet) and its cancel
 * taken back just after it ({@link Restore}, only while that filter is what cancelled it: spawn protection still
 * refuses). Two ways a hit is wanted, both asked only with the world's PvP off:
 * <ul>
 *   <li><b>Your own hit.</b> A hit whose source is the one it lands on (a bomb's blast, a fire it set) reaches a player
 *   who wears an effect whose own file carries the native tag {@value #OWN_HITS_TAG} (R751: a mod opts its effect in
 *   with one line, {@code "Tags": { "ZigOwnHits": [] }}): a talent's cost ("your blasts can hurt you"), or a move that
 *   rides its own blast (the hit then reaches the procs' HitIncoming, which may soak it).</li>
 *   <li><b>A pair a mod allows.</b> Each {@link Allowance} registered ({@link #register}) is asked of an attacker and
 *   a victim, both players: a consented duel lets its two fighters' hits on each other through.</li>
 * </ul>
 * A hit let through reads {@link #letThrough}. World thread; never throws.
 */
public final class PvpLetThrough {

    /** The effect tag whose wearer's own hits reach them while PvP is off. */
    public static final String OWN_HITS_TAG = "ZigOwnHits";

    /** A mod's word on whether one player's hit on another goes through while PvP is off (a duel's pair). */
    @FunctionalInterface
    public interface Allowance {
        /** Does {@code attacker}'s hit on {@code victim} (two players, never the same) go through? World thread. */
        boolean allows(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> attacker,
                @Nonnull Ref<EntityStore> victim);
    }

    private static final List<Allowance> ALLOWANCES = new CopyOnWriteArrayList<>();

    /** The mark a hit wanted through carries between the two steps. */
    private static final class Meta {
        static final MetaKey<Boolean> WANTED = Damage.META_REGISTRY.registerMetaObject();
    }

    private PvpLetThrough() {
    }

    /** Let {@code allowance}'s pairs through, from now on. Call at setup; a second registration of one is ignored. */
    public static void register(@Nonnull Allowance allowance) {
        if (!ALLOWANCES.contains(allowance)) {
            ALLOWANCES.add(allowance);
        }
    }

    /** Was {@code damage} let through past the engine's PvP switch? */
    public static boolean letThrough(@Nullable Damage damage) {
        if (damage == null) {
            return false;
        }
        try {
            return Boolean.TRUE.equals(damage.getIfPresentMetaObject(Meta.WANTED));
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Is {@code attacker}'s hit on {@code victim}, both live, wanted through: the victim's own hit while they wear the
     * {@value #OWN_HITS_TAG} tag, or a pair an allowance lets through?
     */
    static boolean wanted(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> attacker,
            @Nonnull Ref<EntityStore> victim) {
        if (Nearby.same(attacker, victim)) {
            return WornTags.wears(accessor, victim, OWN_HITS_TAG, null);
        }
        for (Allowance allowance : ALLOWANCES) {
            try {
                if (allowance.allows(accessor, attacker, victim)) {
                    return true;
                }
            } catch (Throwable t) {
                SafeLog.warn("[pvp] a hit allowance failed: " + t.getMessage());
            }
        }
        return false;
    }

    /** Is PvP off in {@code store}'s world (so the engine's player filter cancels a player's hit on a player)? */
    private static boolean pvpOff(@Nonnull Store<EntityStore> store) {
        World world = store.getExternalData().getWorld();
        return world != null && !world.getWorldConfig().isPvpEnabled();
    }

    /** The live player the hit {@code damage} came from, or null. */
    @Nullable
    private static Ref<EntityStore> playerSource(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Damage damage) {
        if (!(damage.getSource() instanceof Damage.EntitySource source)) {
            return null;
        }
        Ref<EntityStore> ref = source.getRef();
        return ref != null && ref.isValid() && accessor.getComponent(ref, Player.getComponentType()) != null
                ? ref : null;
    }

    /** Just before the engine's player filter: mark a hit on a player that is wanted through, not yet cancelled. */
    public static final class Mark extends DamageEventSystem {

        @Nonnull
        private final Set<Dependency<EntityStore>> dependencies = Set.of(
                new SystemDependency<>(Order.BEFORE, DamageSystems.PlayerDamageFilterSystem.class));

        @Nonnull
        @Override
        public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getFilterDamageGroup();
        }

        @Nonnull
        @Override
        public Set<Dependency<EntityStore>> getDependencies() {
            return dependencies;
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return Player.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull Damage damage) {
            try {
                if (damage.isCancelled() || !pvpOff(store)) {
                    return;
                }
                Ref<EntityStore> attacker = playerSource(commandBuffer, damage);
                if (attacker != null && wanted(commandBuffer, attacker, chunk.getReferenceTo(index))) {
                    damage.putMetaObject(Meta.WANTED, Boolean.TRUE);
                }
            } catch (Throwable t) {
                SafeLog.warn("[pvp] the let-through mark failed: " + t.getMessage());
            }
        }
    }

    /**
     * Just after the engine's player filter: a marked hit it cancelled goes through again, unless the player is under
     * spawn protection (the filter's other refusal).
     */
    public static final class Restore extends DamageEventSystem {

        @Nonnull
        private final Set<Dependency<EntityStore>> dependencies = Set.of(
                new SystemDependency<>(Order.AFTER, DamageSystems.PlayerDamageFilterSystem.class));

        @Nonnull
        @Override
        public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getFilterDamageGroup();
        }

        @Nonnull
        @Override
        public Set<Dependency<EntityStore>> getDependencies() {
            return dependencies;
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return Player.getComponentType();
        }

        /** Hear a cancelled hit: taking back the PvP switch's cancel is the point. */
        @Override
        protected boolean shouldProcessEvent(@Nonnull Damage event) {
            return true;
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull Damage damage) {
            try {
                if (!damage.isCancelled() || !letThrough(damage)) {
                    return;
                }
                Player player = chunk.getComponent(index, Player.getComponentType());
                if (player == null || player.hasSpawnProtection()) {
                    return;
                }
                damage.setCancelled(false);
            } catch (Throwable t) {
                SafeLog.warn("[pvp] the let-through step failed: " + t.getMessage());
            }
        }
    }
}
