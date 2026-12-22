package com.ziggfreed.common.health;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.event.events.player.RemovedPlayerFromWorldEvent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.ziggfreed.common.entity.Allies;
import com.ziggfreed.common.entity.CreatureOwners;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The recent hostile damage a player took, the one reading of it: per player, what creatures' hits took from them in
 * the last ten seconds ({@link HostileDamagePool#WINDOW_MS}), and what a heal may still be credited for (R788). A heal
 * given earns credit (a skill's healing XP, a quest's health healed) only for the health it restores out of the healed
 * player's pool, and draws the pool down by that much ({@link #draw}), so no credit is ever paid for damage a creature
 * did not deal: a fall, fire, drowning, a hit of one's own or another player's (PvP never counts, even in a PvP
 * world) fills nothing.
 *
 * <p>Fed after a hit lands ({@link HostileDamageSystems.Taken}, in the Inspect group: the damage as applied, never a
 * cancelled hit) when its source is a creature, a non-player NPC, its own blow, projectile or damage over time (an
 * effect it put on). Never more than the health the player is missing: every hit they take, whatever dealt it, first
 * holds the pool to what they were missing just before it, and so does every heal before it draws, so health a potion,
 * food or regeneration gave back is never credited again. Kept in memory, per player, bounded
 * ({@link HostileDamagePool#MAX_ENTRIES} entries each) and pruned as it fades, and forgotten when the player leaves
 * the server or their world, or dies. Works on a server running the library alone; a consumer only reads it.
 *
 * <p>A second pool per entity is what a heal-given moment answers ({@link #drawHostile}, R1291): what a creature's OR
 * AN ENEMY PLAYER's hits took off it in the last ten seconds (a player the family's one rule lets the attacker harm,
 * {@link Allies#mayHarm}: PvP on and never an ally), so a healer in a PvP fight keeps every heal-given knack, while a
 * fall, drowning, fire or a hit of the target's own feeds nothing, and a hit the healer dealt (himself, or through a
 * creature of his) never feeds his own heal. It is kept for a player and for a creature acting for one (a pet, a
 * summon, a tamed animal, {@link HostileDamageSystems.CreatureTaken}: a hostile creature's hit, never one of a
 * creature of the same owner's, and an enemy player's), held to the health missing the same way, and drawn apart from
 * the first, so healing credit stays what creatures alone took. A faded pool is swept away as others land.
 *
 * <p>World thread: a pool is filled and drawn on its entity's own world thread; the maps are concurrent so a
 * departure on another thread can forget it.
 */
@Internal
public final class RecentHostileDamage {

    /** How long a creature's hit stays creditable, in milliseconds. */
    public static final long WINDOW_MS = HostileDamagePool.WINDOW_MS;

    /** Creatures' hits on players: what a heal is credited for (R788). */
    private static final Map<UUID, HostileDamagePool> POOLS = new ConcurrentHashMap<>();

    /** Creatures' and enemy players' hits, each named for who dealt it: what a heal-given moment answers (R1291). */
    private static final Map<UUID, HostileDamagePool> HOSTILE = new ConcurrentHashMap<>();

    /** When the faded pools were last swept, in epoch millis. */
    private static volatile long lastSweep;

    private RecentHostileDamage() {
    }

    /**
     * A hit landed on {@code entity} (a player, or a creature acting for one) just now, from any source: both its
     * pools are first held to {@code missingBefore}, the health it was missing just before the hit (so damage some
     * other heal already gave back, a potion's or regeneration's, never stays creditable, and a hit taken at full
     * health leaves nothing behind it; a {@code missingBefore} that is not a number holds nothing back); then
     * {@code creatureDamage}, the part a creature dealt (0 for a fall, fire or a player's hit, and for a creature
     * victim, whose heals earn no credit), joins the credit pool, and {@code hostileDamage}, the part a creature or an
     * enemy player dealt, joins the hostile pool named for {@code by} (the player who dealt it, or the owner of the
     * creature that did; null for a creature nobody owns). 0 adds nothing.
     */
    public static void landed(@Nonnull UUID entity, double missingBefore, double creatureDamage, double hostileDamage,
            @Nullable UUID by) {
        long now = System.currentTimeMillis();
        sweep(now);
        fill(POOLS, entity, missingBefore, creatureDamage, null, now);
        fill(HOSTILE, entity, missingBefore, hostileDamage, by, now);
    }

    /** Hold {@code entity}'s pool in {@code pools} to {@code missingBefore}, then add {@code damage} by {@code by}. */
    private static void fill(@Nonnull Map<UUID, HostileDamagePool> pools, @Nonnull UUID entity, double missingBefore,
            double damage, @Nullable UUID by, long now) {
        HostileDamagePool pool = pools.get(entity);
        if (pool != null) {
            pool.clampTo(missingBefore, now);
        }
        if (damage > 0.0 && Double.isFinite(damage)) {
            pools.computeIfAbsent(entity, id -> new HostileDamagePool()).add(damage, now, by);
        } else if (pool != null && pool.isEmpty(now)) {
            pools.remove(entity, pool);
        }
    }

    /**
     * Drop every pool that has faded, at most once a {@link #WINDOW_MS} window: a pet's pool is never forgotten by a
     * departure (a creature does not leave the server), so one that died or wandered off goes here.
     */
    private static void sweep(long now) {
        long last = lastSweep;
        if (now - last < WINDOW_MS) {
            return;
        }
        lastSweep = now;
        POOLS.entrySet().removeIf(entry -> entry.getValue().isEmpty(now));
        HOSTILE.entrySet().removeIf(entry -> entry.getValue().isEmpty(now));
    }

    /**
     * Does {@code entity} hold a pool now, either kind (a hit on it that no creature or enemy dealt still has one to
     * hold back)?
     */
    public static boolean holds(@Nullable UUID entity) {
        return entity != null && (POOLS.containsKey(entity) || HOSTILE.containsKey(entity));
    }

    /**
     * The health a player was missing just before a hit of {@code hit} landed, read after it from their health now
     * ({@code current}) and its maximum, never under 0; NaN when either reading is not a number. What
     * {@link #landed} holds a pool to.
     */
    public static double missingBefore(double current, double max, double hit) {
        return HostileDamagePool.missingBefore(current, max, hit);
    }

    /** What creatures' hits took from {@code player} in the last ten seconds, less what heals already drew; 0 for none. */
    public static double held(@Nullable UUID player) {
        HostileDamagePool pool = player == null ? null : POOLS.get(player);
        if (pool == null) {
            return 0.0;
        }
        long now = System.currentTimeMillis();
        double held = pool.held(now);
        if (pool.isEmpty(now)) {
            POOLS.remove(player, pool);
        }
        return held;
    }

    /**
     * A heal restores {@code restored} health on {@code player}, who is missing {@code missing} as it lands: hold the
     * pool to {@code missing} first (damage some other heal already gave back is not creditable), then draw what of
     * the heal it can credit, and say how much, never more than {@code restored} nor than the pool holds; 0 for a
     * player with no recent creature damage. A {@code missing} that is not a number holds nothing back.
     */
    public static double draw(@Nullable UUID player, double restored, double missing) {
        HostileDamagePool pool = player == null ? null : POOLS.get(player);
        if (pool == null) {
            return 0.0;
        }
        long now = System.currentTimeMillis();
        pool.clampTo(missing, now);
        double drawn = pool.draw(restored, now);
        if (pool.isEmpty(now)) {
            POOLS.remove(player, pool);
        }
        return drawn;
    }

    /**
     * A heal restoring {@code restored} that {@code healer} gives lands on {@code target} (a player, the healer on a
     * self-heal, or a creature acting for one), before its health moves: what of it the hits of creatures and enemy
     * players on the target in the last ten seconds answer, held to the health it is missing now and drawn down by as
     * much, every hit the healer dealt (himself, or through a creature of his) passed over; 0 for a target with no
     * such hit, and when it cannot be read. What a heal must find before it is a heal-given moment at all (R1291): a
     * fall, drowning, fire, the target's own hurt or the healer's feeds nothing. Drawn apart from the healing credit
     * ({@link #draw}), which stays creatures' alone. World thread; never throws.
     */
    public static double drawHostile(@Nonnull Store<EntityStore> store, @Nullable Ref<EntityStore> healer,
            @Nullable Ref<EntityStore> target, double restored) {
        try {
            if (target == null || !target.isValid()) {
                return 0.0;
            }
            UUID id = idOf(store, target);
            HostileDamagePool pool = id == null ? null : HOSTILE.get(id);
            if (pool == null) {
                return 0.0;
            }
            double missing = Math.max(0.0, HealthUtil.max(store, target) - HealthUtil.current(store, target));
            long now = System.currentTimeMillis();
            pool.clampTo(missing, now);
            double drawn = pool.draw(restored, now, healer == null || !healer.isValid() ? null : idOf(store, healer));
            if (pool.isEmpty(now)) {
                HOSTILE.remove(id, pool);
            }
            return drawn;
        } catch (Throwable t) {
            return 0.0;
        }
    }

    /** Forget {@code entity}'s pools (a player died, left their world or the server). */
    public static void forget(@Nullable UUID entity) {
        if (entity != null) {
            POOLS.remove(entity);
            HOSTILE.remove(entity);
        }
    }

    /**
     * Is {@code damage}'s source a creature that may fill {@code victim}'s pool: an entity (a blow, the shooter of a
     * projectile, the one who put a damage-over-time effect on) that is a non-player NPC and not the victim itself?
     * Never throws: an unreadable source is no creature.
     */
    static boolean fromCreature(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Damage damage,
            @Nonnull Ref<EntityStore> victim) {
        try {
            Ref<EntityStore> attacker = attackerOf(damage, victim);
            return attacker != null && accessor.getComponent(attacker, PlayerRef.getComponentType()) == null
                    && accessor.getComponent(attacker, NPCComponent.getComponentType()) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * The player who dealt {@code damage}, while PvP is on in the world: the one kind of hit an enemy player can deal
     * ({@link #enemy}); null for any other hit (a creature's, a fall, the victim's own, any with PvP off). A cheap
     * read, asked before anything heavier. Never throws.
     */
    @Nullable
    static UUID pvpAttacker(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Damage damage,
            @Nonnull Ref<EntityStore> victim) {
        try {
            Ref<EntityStore> attacker = attackerOf(damage, victim);
            PlayerRef player = attacker == null ? null : accessor.getComponent(attacker, PlayerRef.getComponentType());
            return player == null || !Allies.pvpOn(accessor) ? null : player.getUuid();
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Is {@code attacker}, a player who dealt a hit with PvP on ({@link #pvpAttacker}), an enemy of {@code side}, the
     * player the hit counts against (the victim, or the owner of a creature victim): the family's one rule lets him
     * harm that player ({@link Allies#mayHarm(UUID, UUID, boolean)}: never oneself, never an ally)? False for null on
     * either side.
     */
    static boolean enemy(@Nullable UUID attacker, @Nullable UUID side) {
        return attacker != null && side != null && Allies.mayHarm(attacker, side, true);
    }

    /** The owner of the creature that dealt {@code damage} ({@link CreatureOwners}), or null. Never throws. */
    @Nullable
    static UUID ownerOfAttacker(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Damage damage,
            @Nonnull Ref<EntityStore> victim) {
        try {
            Ref<EntityStore> attacker = attackerOf(damage, victim);
            return attacker == null ? null : CreatureOwners.ownerOf(accessor, attacker);
        } catch (Throwable t) {
            return null;
        }
    }

    /** The entity that dealt {@code damage} (a blow, a shooter, a damage over time's), never the victim; or null. */
    @Nullable
    private static Ref<EntityStore> attackerOf(@Nonnull Damage damage, @Nonnull Ref<EntityStore> victim) {
        if (!(damage.getSource() instanceof Damage.EntitySource source)) {
            return null;
        }
        Ref<EntityStore> attacker = source.getRef();
        return attacker == null || !attacker.isValid() || attacker.equals(victim) ? null : attacker;
    }

    /** The id a pool is kept under: a player's own, else the entity's; null when neither reads. */
    @Nullable
    private static UUID idOf(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref) {
        PlayerRef player = accessor.getComponent(ref, PlayerRef.getComponentType());
        if (player != null) {
            return player.getUuid();
        }
        UUIDComponent uuid = accessor.getComponent(ref, UUIDComponent.getComponentType());
        return uuid == null ? null : uuid.getUuid();
    }

    /** A player left a world: their pool goes (the next world's creatures fill a new one). */
    public static void onLeftWorld(@Nonnull RemovedPlayerFromWorldEvent event) {
        try {
            PlayerRef player = event.getHolder().getComponent(PlayerRef.getComponentType());
            if (player != null) {
                forget(player.getUuid());
            }
        } catch (Throwable t) {
            SafeLog.fine("[health] a departing player's recent damage could not be forgotten: " + t.getMessage());
        }
    }

    /** A player left the server: their pool goes. */
    public static void onDisconnect(@Nonnull PlayerDisconnectEvent event) {
        try {
            PlayerRef player = event.getPlayerRef();
            if (player != null) {
                forget(player.getUuid());
            }
        } catch (Throwable t) {
            SafeLog.fine("[health] a departing player's recent damage could not be forgotten: " + t.getMessage());
        }
    }
}
