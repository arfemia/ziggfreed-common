package com.ziggfreed.common.health;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.Invulnerable;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathSystems;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.ziggfreed.common.entity.CreatureOwners;
import com.ziggfreed.common.util.SafeLog;

/**
 * The two systems behind {@link RecentHostileDamage}: a creature's hit on a player fills that player's pool once it
 * has landed, and a player's death empties it. Registered once, by {@link HealCreditBootstrap} (the system registry
 * is class-keyed).
 */
public final class HostileDamageSystems {

    private HostileDamageSystems() {
    }

    /**
     * A hit on a player, in the Inspect group: the engine has applied it (its amount the health it took, whole), so a
     * cancelled hit, the Forgotten Temple's included, an empty one or one on an invulnerable player changes nothing.
     * Every other hit first holds the player's pools to the health they were missing before it; a creature's
     * ({@link RecentHostileDamage#fromCreature}) then adds to both, named for the creature's owner, and an enemy
     * player's ({@link RecentHostileDamage#enemy}: PvP on, never an ally) to the hostile pool alone, named for him.
     */
    public static final class Taken extends DamageEventSystem {

        @Override
        public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getInspectDamageGroup();
        }

        @Nullable
        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull Damage damage) {
            if (damage.isCancelled() || !(damage.getAmount() > 0f)) {
                return;
            }
            try {
                Ref<EntityStore> victim = chunk.getReferenceTo(index);
                PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
                if (player == null || store.getComponent(victim, Invulnerable.getComponentType()) != null) {
                    return;
                }
                UUID id = player.getUuid();
                boolean creature = RecentHostileDamage.fromCreature(store, damage, victim);
                UUID attacker = creature ? null : RecentHostileDamage.pvpAttacker(store, damage, victim);
                UUID enemy = RecentHostileDamage.enemy(attacker, id) ? attacker : null;
                boolean holds = RecentHostileDamage.holds(id);
                if (!creature && enemy == null && !holds) {
                    return;
                }
                // Any hit first holds the pools to what the player was missing before it (one health read, and only
                // while there is a pool to hold), so a hit at full health leaves no healed damage creditable.
                double missing = holds ? RecentHostileDamage.missingBefore(HealthUtil.current(store, victim),
                        HealthUtil.max(store, victim), damage.getAmount()) : Double.NaN;
                double amount = damage.getAmount();
                RecentHostileDamage.landed(id, missing, creature ? amount : 0.0,
                        creature || enemy != null ? amount : 0.0,
                        creature ? RecentHostileDamage.ownerOfAttacker(store, damage, victim) : enemy);
            } catch (Throwable t) {
                SafeLog.fine("[health] a creature's hit could not be noted: " + t.getMessage());
            }
        }
    }

    /**
     * A hit on a creature that acts for a player (a pet, a summon, a tamed animal: {@link CreatureOwners}), in the
     * Inspect group, kept the same way under the creature's own id, in its hostile pool alone (a heal on a creature
     * earns no healing credit): a hostile creature's hit fills it, named for that creature's owner, and so does an
     * enemy player's (one the rule lets harm the owner: PvP on, never an ally), named for him; a hit of its owner's
     * own, an ally's, another creature of the same owner's, a fall or fire fills nothing. So a heal given to a pet is a
     * heal-given moment only for what a creature or an enemy took off it (R1291), and a player who hurts his own pet
     * cannot heal it back for a knack. A creature acting for nobody keeps no pool. A pool fades as a player's does, and
     * one nobody reads again goes with the sweep in {@link RecentHostileDamage#landed}.
     */
    public static final class CreatureTaken extends DamageEventSystem {

        @Override
        public SystemGroup<EntityStore> getGroup() {
            return DamageModule.get().getInspectDamageGroup();
        }

        @Nullable
        @Override
        public Query<EntityStore> getQuery() {
            return NPCComponent.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull Damage damage) {
            if (damage.isCancelled() || !(damage.getAmount() > 0f)) {
                return;
            }
            try {
                Ref<EntityStore> victim = chunk.getReferenceTo(index);
                UUIDComponent uuid = chunk.getComponent(index, UUIDComponent.getComponentType());
                if (uuid == null || store.getComponent(victim, Invulnerable.getComponentType()) != null) {
                    return;
                }
                UUID id = uuid.getUuid();
                boolean holds = RecentHostileDamage.holds(id);
                boolean creature = RecentHostileDamage.fromCreature(store, damage, victim);
                UUID attacker = creature ? null : RecentHostileDamage.pvpAttacker(store, damage, victim);
                if (!creature && attacker == null && !holds) {
                    return;
                }
                UUID owner = CreatureOwners.ownerOf(store, victim);
                if (owner == null && !holds) {
                    // Nobody's creature: nothing a heal on it could be answered for.
                    return;
                }
                UUID by = creature ? RecentHostileDamage.ownerOfAttacker(store, damage, victim) : null;
                if (creature && owner != null && owner.equals(by)) {
                    // A creature of the same owner's (their summon, another pet): a hit the owner could set up.
                    creature = false;
                }
                UUID enemy = RecentHostileDamage.enemy(attacker, owner) ? attacker : null;
                if (!creature && enemy == null && !holds) {
                    return;
                }
                double missing = holds ? RecentHostileDamage.missingBefore(HealthUtil.current(store, victim),
                        HealthUtil.max(store, victim), damage.getAmount()) : Double.NaN;
                RecentHostileDamage.landed(id, missing, 0.0, creature || enemy != null ? damage.getAmount() : 0.0,
                        creature ? by : enemy);
            } catch (Throwable t) {
                SafeLog.fine("[health] a creature's hit on a pet could not be noted: " + t.getMessage());
            }
        }
    }

    /** A player died: whatever creatures took from them is no longer health a heal could give back. */
    public static final class Died extends DeathSystems.OnDeathSystem {

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void onComponentAdded(@Nonnull Ref<EntityStore> ref, @Nonnull DeathComponent death,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            try {
                PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
                if (player != null) {
                    RecentHostileDamage.forget(player.getUuid());
                }
            } catch (Throwable t) {
                SafeLog.fine("[health] a dead player's recent damage could not be forgotten: " + t.getMessage());
            }
        }
    }
}
