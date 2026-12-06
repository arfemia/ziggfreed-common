package com.ziggfreed.common.stats.condition;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.server.core.asset.type.attitude.Attitude;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatsModule;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.blackboard.Blackboard;
import com.hypixel.hytale.server.npc.blackboard.view.attitude.AttitudeView;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.support.MarkedEntitySupport;
import com.ziggfreed.common.entity.Allies;
import com.ziggfreed.common.entity.CreatureOwners;
import com.ziggfreed.common.entity.CreatureTamers;
import com.ziggfreed.common.factor.HytaleFactors;

/**
 * Who is near an entity, read off the engine's own spatial trees (rebuilt every tick by the engine's spatial systems):
 * the foes, the allies and the other players within a radius, each one asked a set of native {@link Condition}s of its
 * own. Used by the {@code ZigFoesNear} and {@code ZigPlayersNear} conditions, by a conditional stat's {@code PerFoe}
 * count and by zc-track's procs. Every read is the one walk ({@link #walk}): the tree query, the living and
 * not-the-holder check, the kind's own check, then the conditions.
 *
 * <p><b>A foe</b> is a living creature (an NPC with no death component) that is hostile to the entity (the creature's
 * attitude toward it, through the NPC blackboard's attitude view) or has the entity in its {@code LockedTarget} slot
 * (a creature that has turned on it). With no attitude view to ask, a creature counts only by its target.
 *
 * <p><b>An ally</b> is another living player zc-core's {@link Allies} rule names one of a player holder's (R859: their
 * party's members, else any other player while the world's PvP is off). A creature holder has no allies.
 *
 * <p><b>Cost</b>: one tree query, then one kind read per entity found, then its conditions. A count stops as soon as
 * it reaches {@code stopAt}, so "three or more" asks no fourth. World thread only; never throws (a read that fails
 * counts nothing).
 */
public final class Nearby {

    private Nearby() {
    }

    /** Which entities a walk visits, beside the holder itself. */
    private enum Kind {
        /** Creatures hostile to the holder or locked on to it. */
        FOES,
        /** Other players the ally rule names the holder's. */
        ALLIES,
        /** Other players the holder may harm: PvP on in the world, and not the holder's allies. */
        ENEMIES,
        /** Every other player. */
        PLAYERS,
        /** Every living creature, hostile or not (a fish, a grazing animal, a critter, a foe). */
        CREATURES,
        /** Living creatures that act for a player holder (zc-core's {@link CreatureOwners}: companions, summons). */
        OWNED,
        /** Living tamed creatures, anyone's: the tamed roles' NPC group, and every creature some player owns. */
        TAMED,
        /** Living creatures that act for the player holder or for one of the holder's allies. */
        ALLIED_OWNED
    }

    /**
     * How many foes of {@code holder} are within {@code radius} blocks and meet every one of {@code conditions}
     * (none: every foe), counting no further than {@code stopAt} (0 or less: no limit).
     */
    public static int foes(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            double radius, @Nullable Condition[] conditions, @Nonnull Instant now, int stopAt) {
        return count(accessor, holder, Kind.FOES, radius, conditions, now, stopAt);
    }

    /**
     * How many allies of {@code holder} ({@link Allies}: their party, else other players while PvP is off) are within
     * {@code radius} blocks and meet every one of {@code conditions}, counting no further than {@code stopAt} (0 or
     * less: no limit). 0 for a holder that is no player.
     */
    public static int players(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            double radius, @Nullable Condition[] conditions, @Nonnull Instant now, int stopAt) {
        return count(accessor, holder, Kind.ALLIES, radius, conditions, now, stopAt);
    }

    /**
     * How many enemy players of {@code holder} are within {@code radius} blocks and meet every one of
     * {@code conditions}, counting no further than {@code stopAt} (0 or less: no limit): the other living players the
     * holder may harm ({@link Allies#mayHarm}: the world's PvP is on and the ally rule does not name them). 0 for a
     * holder that is no player, and in a world with PvP off.
     */
    public static int enemyPlayers(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            double radius, @Nullable Condition[] conditions, @Nonnull Instant now, int stopAt) {
        return count(accessor, holder, Kind.ENEMIES, radius, conditions, now, stopAt);
    }

    /**
     * The foes of {@code holder} within {@code radius} blocks that meet every one of {@code conditions} (none: every
     * foe), nearest first, no more than {@code limit} of them (0 or less: no limit). What a proc with no target of its
     * own seeks one among (zc-track's {@code proc/}). Empty, never null, when none or when a read fails.
     */
    @Nonnull
    public static List<Ref<EntityStore>> foesWithin(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, double radius, @Nullable Condition[] conditions, @Nonnull Instant now,
            int limit) {
        try {
            return foesAround(accessor, holder, positionOf(accessor, holder), radius, conditions, now, limit);
        } catch (Throwable t) {
            return List.of();
        }
    }

    /**
     * The foes of {@code holder} within {@code radius} blocks of {@code center} (another creature's spot, say) that
     * meet every one of {@code conditions}, nearest the center first, no more than {@code limit} (0 or less: no
     * limit). A foe is one of the holder's, as {@link #foesWithin} reads it. Empty, never null.
     */
    @Nonnull
    public static List<Ref<EntityStore>> foesAround(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nullable Vector3d center, double radius,
            @Nullable Condition[] conditions, @Nonnull Instant now, int limit) {
        return nearestFirst(accessor, holder, Kind.FOES, center, radius, conditions, now, limit);
    }

    /**
     * Every living creature (an NPC of any attitude: a passive animal, a fish, a critter as well as a foe) within
     * {@code radius} blocks of {@code center} that meets every one of {@code conditions}, nearest the center first, no
     * more than {@code limit} (0 or less: no limit); never a player and never the holder. What a proc's Area reaching
     * any creature walks. Empty, never null.
     */
    @Nonnull
    public static List<Ref<EntityStore>> creaturesAround(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nullable Vector3d center, double radius,
            @Nullable Condition[] conditions, @Nonnull Instant now, int limit) {
        return nearestFirst(accessor, holder, Kind.CREATURES, center, radius, conditions, now, limit);
    }

    /**
     * The allies of {@code holder} ({@link Allies}) within {@code radius} blocks of {@code center} that meet every one
     * of {@code conditions}, nearest the center first, no more than {@code limit} (0 or less: no limit): the one ally
     * read every "allies near" asks (R859). Empty, never null; empty for a holder that is no player.
     */
    @Nonnull
    public static List<Ref<EntityStore>> alliesAround(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nullable Vector3d center, double radius,
            @Nullable Condition[] conditions, @Nonnull Instant now, int limit) {
        return nearestFirst(accessor, holder, Kind.ALLIES, center, radius, conditions, now, limit);
    }

    /**
     * The hurt allies of {@code holder} ({@link Allies}) within {@code radius} blocks of {@code center}: each ally whose
     * health sits below its maximum (the range {@code ZigStatPercent} reads, {@link HytaleFactors#percentOf}) and meets
     * every one of {@code conditions}, the nearest the center first, or with {@code mostHurtFirst} the one with the
     * lowest share of its health left first (the nearer first on a tie), no more than {@code limit} (0 or less: no
     * limit). The one "who needs a heal" read: a heal aimed at a hurt ally asks it. An ally whose health cannot be read
     * is left out. Empty, never null; empty for a holder that is no player.
     */
    @Nonnull
    public static List<Ref<EntityStore>> hurtAlliesAround(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nullable Vector3d center, double radius,
            @Nullable Condition[] conditions, @Nonnull Instant now, int limit, boolean mostHurtFirst) {
        return hurtAlliesAround(accessor, holder, center, radius, conditions, now, limit, mostHurtFirst, false);
    }

    /**
     * {@link #hurtAlliesAround(ComponentAccessor, Ref, Vector3d, double, Condition[], Instant, int, boolean)}, and with
     * {@code friends} the hurt creatures that act for the holder or an ally of theirs ({@link #alliedOwnedAround}: a
     * pet, a summon) read in the same list: a hurt creature counts exactly as a hurt player does, by its share of
     * health left and its distance, and one at full health is left out. A creature whose owner is no ally of the
     * holder's (with PvP on, a player outside their party) is never in it; with PvP off every player's is.
     */
    @Nonnull
    public static List<Ref<EntityStore>> hurtAlliesAround(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nullable Vector3d center, double radius,
            @Nullable Condition[] conditions, @Nonnull Instant now, int limit, boolean mostHurtFirst,
            boolean friends) {
        try {
            if (center == null) {
                return List.of();
            }
            List<Hurt<Ref<EntityStore>>> found = new ArrayList<>();
            Predicate<Ref<EntityStore>> note = ref -> {
                Vector3d there = positionOf(accessor, ref);
                found.add(new Hurt<>(ref, there == null ? Double.MAX_VALUE : there.distanceSquared(center),
                        healthPercent(accessor, ref)));
                return true;
            };
            walk(accessor, holder, Kind.ALLIES, center, radius, conditions, now, note);
            if (friends) {
                walk(accessor, holder, Kind.ALLIED_OWNED, center, radius, conditions, now, note);
            }
            return capped(hurtFirst(found, mostHurtFirst), limit);
        } catch (Throwable t) {
            return List.of();
        }
    }

    /**
     * One ally a walk found: who, how far from the center (squared), and the share of its health it has left (0 to
     * 100, null when it cannot be read).
     */
    record Hurt<T>(@Nonnull T who, double distanceSq, @Nullable Double percent) {
    }

    /**
     * {@code found} with every one at full health or unreadable left out, the nearest first, or with
     * {@code mostHurtFirst} the lowest share of health first and the nearer first on a tie; equal ones keep the
     * order they were found in. Pure.
     */
    @Nonnull
    static <T> List<T> hurtFirst(@Nonnull List<Hurt<T>> found, boolean mostHurtFirst) {
        List<Hurt<T>> hurt = new ArrayList<>(found.size());
        for (Hurt<T> one : found) {
            if (one.percent() != null && one.percent() < 100.0) {
                hurt.add(one);
            }
        }
        Comparator<Hurt<T>> nearer = Comparator.comparingDouble(Hurt::distanceSq);
        hurt.sort(mostHurtFirst ? Comparator.<Hurt<T>>comparingDouble(Hurt::percent).thenComparing(nearer) : nearer);
        List<T> out = new ArrayList<>(hurt.size());
        for (Hurt<T> one : hurt) {
            out.add(one.who());
        }
        return out;
    }

    /** The share of its health {@code ref} has left (0 to 100), or null when it has no health to read. */
    @Nullable
    private static Double healthPercent(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> ref) {
        try {
            EntityStatMap stats = accessor.getComponent(ref, EntityStatsModule.get().getEntityStatMapComponentType());
            EntityStatValue health = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
            return health == null ? null : HytaleFactors.percentOf(health.get(), health.getMin(), health.getMax());
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The other living players within {@code radius} blocks of {@code center} that meet every one of
     * {@code conditions}, {@code holder} left out, nearest the center first, no more than {@code limit} (0 or less:
     * no limit), allies or not: a reader that wants only allies asks {@link #alliesAround}. Empty, never null.
     */
    @Nonnull
    public static List<Ref<EntityStore>> playersAround(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nullable Vector3d center, double radius,
            @Nullable Condition[] conditions, @Nonnull Instant now, int limit) {
        return nearestFirst(accessor, holder, Kind.PLAYERS, center, radius, conditions, now, limit);
    }

    /**
     * Is {@code creature} a creature whose locked target is {@code who} (it has turned on them)? False when it is no
     * creature or the read fails. The read the foe walk and the hit step's "not targeting you" share.
     */
    public static boolean isTargeting(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> creature, @Nonnull Ref<EntityStore> who) {
        return Targets.isTargeting(accessor, creature, who);
    }

    /**
     * The creatures that act for the player {@code holder} (zc-core's {@link CreatureOwners}: their companions,
     * summons and the animals they tamed) within {@code radius} blocks of {@code center} that meet every one of
     * {@code conditions}, nearest the center first, no more than {@code limit} (0 or less: no limit). Empty, never
     * null; empty for a holder that is no player. A heal, an aura or an order looking for a player's companions reads
     * this.
     */
    @Nonnull
    public static List<Ref<EntityStore>> ownedAround(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nullable Vector3d center, double radius,
            @Nullable Condition[] conditions, @Nonnull Instant now, int limit) {
        return nearestFirst(accessor, holder, Kind.OWNED, center, radius, conditions, now, limit);
    }

    /**
     * The creatures that act for the player {@code holder} or for one of the holder's allies ({@link Allies}: their
     * party, else other players while PvP is off) within {@code radius} blocks of {@code center} that meet every one of
     * {@code conditions}, nearest the center first, no more than {@code limit} (0 or less: no limit). Empty, never
     * null; empty for a holder that is no player. With {@link #alliesAround} it is the holder's friends: the one
     * reach for a help that is meant for the holder's allies and their companions and no one else (a wild animal and
     * the companion of a player who is no ally stay out: with PvP on, one outside the party; with PvP off every
     * player is an ally, so every player's pet is in).
     */
    @Nonnull
    public static List<Ref<EntityStore>> alliedOwnedAround(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nullable Vector3d center, double radius,
            @Nullable Condition[] conditions, @Nonnull Instant now, int limit) {
        return nearestFirst(accessor, holder, Kind.ALLIED_OWNED, center, radius, conditions, now, limit);
    }

    /**
     * The tamed creatures within {@code radius} blocks of {@code center}, anyone's (the tamed roles' NPC group, and
     * every creature some player owns), that meet every one of {@code conditions}, nearest the center first, no more
     * than {@code limit} (0 or less: no limit). Empty, never null.
     */
    @Nonnull
    public static List<Ref<EntityStore>> tamedAround(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nullable Vector3d center, double radius,
            @Nullable Condition[] conditions, @Nonnull Instant now, int limit) {
        return nearestFirst(accessor, holder, Kind.TAMED, center, radius, conditions, now, limit);
    }

    /**
     * How many tamed creatures (anyone's), or with {@code ownedOnly} the holder's own, are within {@code radius} blocks
     * of the holder and meet every one of {@code conditions}, counting no further than {@code stopAt}.
     */
    public static int tamed(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            double radius, boolean ownedOnly, @Nullable Condition[] conditions, @Nonnull Instant now, int stopAt) {
        return count(accessor, holder, ownedOnly ? Kind.OWNED : Kind.TAMED, radius, conditions, now, stopAt);
    }

    /** Is {@code creature} a tamed one, anyone's: in the tamed roles' NPC group, or owned by a player? */
    public static boolean isTamed(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> creature) {
        return CreatureTamers.inTamedRole(accessor, creature) || CreatureOwners.isOwned(accessor, creature);
    }

    /** The count every count read makes: the walk around the holder's own spot, stopping at {@code stopAt}. */
    private static int count(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull Kind kind, double radius, @Nullable Condition[] conditions, @Nonnull Instant now, int stopAt) {
        try {
            int[] count = new int[1];
            walk(accessor, holder, kind, positionOf(accessor, holder), radius, conditions, now, ref -> {
                count[0]++;
                return stopAt <= 0 || count[0] < stopAt;
            });
            return count[0];
        } catch (Throwable t) {
            return 0;
        }
    }

    /** The list every list read makes: the walk around {@code center}, nearest first, held to {@code limit}. */
    @Nonnull
    private static List<Ref<EntityStore>> nearestFirst(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull Kind kind, @Nullable Vector3d center, double radius,
            @Nullable Condition[] conditions, @Nonnull Instant now, int limit) {
        try {
            if (center == null) {
                return List.of();
            }
            List<Ref<EntityStore>> out = new ArrayList<>();
            List<Double> distances = new ArrayList<>();
            walk(accessor, holder, kind, center, radius, conditions, now, ref -> {
                nearestFirst(out, distances, ref, positionOf(accessor, ref), center);
                return true;
            });
            return capped(out, limit);
        } catch (Throwable t) {
            return List.of();
        }
    }

    /**
     * The one walk: every entity of {@code kind} within {@code radius} blocks of {@code center}, living, not the
     * holder, meeting every one of {@code conditions}, handed to {@code each} until it answers false.
     */
    private static void walk(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull Kind kind, @Nullable Vector3d center, double radius, @Nullable Condition[] conditions,
            @Nonnull Instant now, @Nonnull Predicate<Ref<EntityStore>> each) {
        if (center == null || !(radius > 0.0)) {
            return;
        }
        UUID holderId = null;
        boolean pvp = true;
        if (kind == Kind.OWNED || kind == Kind.ALLIED_OWNED) {
            holderId = accessor.getComponent(holder, PlayerRef.getComponentType()) == null
                    ? null : FirstHits.idOf(accessor, holder);
            if (holderId == null) {
                return; // only a player owns creatures
            }
            if (kind == Kind.ALLIED_OWNED) {
                pvp = Allies.pvpOn(accessor);
            }
        }
        if (kind == Kind.ALLIES || kind == Kind.ENEMIES) {
            holderId = accessor.getComponent(holder, PlayerRef.getComponentType()) == null
                    ? null : FirstHits.idOf(accessor, holder);
            if (holderId == null) {
                return; // only a player has allies or enemy players
            }
            pvp = Allies.pvpOn(accessor);
            if (kind == Kind.ENEMIES && !pvp) {
                return; // with PvP off no player may harm another
            }
        }
        boolean creatures = kind == Kind.FOES || kind == Kind.CREATURES || kind == Kind.OWNED || kind == Kind.TAMED
                || kind == Kind.ALLIED_OWNED;
        SpatialResource<Ref<EntityStore>, EntityStore> tree = accessor.getResource(creatures
                ? NPCPlugin.get().getNpcSpatialResource() : EntityModule.get().getPlayerSpatialResourceType());
        if (tree == null) {
            return;
        }
        List<Ref<EntityStore>> found = new ArrayList<>();
        tree.getSpatialStructure().collect(center, radius, found);
        if (found.isEmpty()) {
            return;
        }
        AttitudeView attitudes = kind == Kind.FOES ? attitudes(accessor) : null;
        for (Ref<EntityStore> other : found) {
            if (other == null || !other.isValid() || Targets.same(other, holder)
                    || accessor.getComponent(other, DeathComponent.getComponentType()) != null
                    || !isKind(accessor, kind, other, holder, holderId, pvp, attitudes)
                    || !allHold(accessor, other, conditions, now)) {
                continue;
            }
            if (!each.test(other)) {
                return;
            }
        }
    }

    /** Is {@code other} of {@code kind} for {@code holder}? */
    private static boolean isKind(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Kind kind,
            @Nonnull Ref<EntityStore> other, @Nonnull Ref<EntityStore> holder, @Nullable UUID holderId, boolean pvp,
            @Nullable AttitudeView attitudes) {
        return switch (kind) {
            case FOES -> isFoe(accessor, other, holder, attitudes);
            case ALLIES -> {
                UUID otherId = FirstHits.idOf(accessor, other);
                yield holderId != null && otherId != null && Allies.areAllies(holderId, otherId, pvp);
            }
            case ENEMIES -> {
                UUID otherId = FirstHits.idOf(accessor, other);
                yield holderId != null && otherId != null && !holderId.equals(otherId)
                        && !Allies.areAllies(holderId, otherId, true);
            }
            case PLAYERS -> true;
            case CREATURES -> Targets.isCreature(accessor, other);
            case OWNED -> holderId != null && holderId.equals(CreatureOwners.ownerOf(accessor, other));
            case TAMED -> isTamed(accessor, other);
            case ALLIED_OWNED -> holderId != null && Allies.actsForFriend(accessor, holderId, other, pvp);
        };
    }

    /** Put {@code ref} into {@code into} by its distance from {@code center} (unplaced last). */
    private static void nearestFirst(@Nonnull List<Ref<EntityStore>> into, @Nonnull List<Double> distances,
            @Nonnull Ref<EntityStore> ref, @Nullable Vector3d there, @Nonnull Vector3d center) {
        double distance = there == null ? Double.MAX_VALUE : there.distanceSquared(center);
        int slot = 0;
        while (slot < distances.size() && distances.get(slot) <= distance) {
            slot++;
        }
        into.add(slot, ref);
        distances.add(slot, distance);
    }

    @Nonnull
    private static List<Ref<EntityStore>> capped(@Nonnull List<Ref<EntityStore>> refs, int limit) {
        if (limit > 0 && refs.size() > limit) {
            return List.copyOf(refs.subList(0, limit));
        }
        return List.copyOf(refs);
    }

    /** Are two refs one live entity (the same slot of the same store)? */
    public static boolean same(@Nullable Ref<EntityStore> a, @Nullable Ref<EntityStore> b) {
        return Targets.same(a, b);
    }

    /**
     * Is {@code creature} unaware of {@code who}: a creature (one with a target slot at all) whose target is someone
     * else, or no one? The one read behind {@code Hit.NotTargeted} and the weak-spot step's unaware way. False for a
     * player or an entity it cannot read.
     */
    public static boolean unaware(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> creature,
            @Nonnull Ref<EntityStore> who) {
        return Targets.isCreature(accessor, creature) && !Targets.isTargeting(accessor, creature, who);
    }

    /**
     * Is the creature {@code creature} hostile toward {@code who}, by its attitude as the game reads it now (its role's
     * attitude group, an override a hit gave it)? Not whether it is locked onto them: a creature following a player for
     * the food in their hand targets them and is not hostile. False for an entity that is no creature and when it
     * cannot tell. World thread; never throws.
     */
    public static boolean hostileToward(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> creature, @Nonnull Ref<EntityStore> who) {
        try {
            NPCComponent npc = accessor.getComponent(creature, NPCComponent.getComponentType());
            AttitudeView view = npc == null ? null : attitudes(accessor);
            return view != null && view.getAttitude(creature, npc.getRoleIndex(), who, accessor) == Attitude.HOSTILE;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Is the creature hostile to {@code holder}, or locked on to it? */
    private static boolean isFoe(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> creature,
            @Nonnull Ref<EntityStore> holder, @Nullable AttitudeView attitudes) {
        if (Targets.isTargeting(accessor, creature, holder)) {
            return true;
        }
        if (attitudes == null) {
            return false;
        }
        NPCComponent npc = accessor.getComponent(creature, NPCComponent.getComponentType());
        if (npc == null) {
            return false;
        }
        return attitudes.getAttitude(creature, npc.getRoleIndex(), holder, accessor) == Attitude.HOSTILE;
    }

    /**
     * Do all of {@code conditions} hold on {@code ref}? True for none. A condition that throws on an entity it
     * cannot read (the engine's {@code Wielding} on an entity with no damage data) does not hold.
     */
    public static boolean allHold(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nullable Condition[] conditions, @Nonnull Instant now) {
        if (conditions == null || conditions.length == 0) {
            return true;
        }
        for (Condition condition : conditions) {
            if (condition == null) {
                continue;
            }
            try {
                if (!condition.eval(accessor, ref, now)) {
                    return false;
                }
            } catch (Throwable t) {
                return false;
            }
        }
        return true;
    }

    /** Where the entity stands, or null when it has no transform. */
    @Nullable
    public static Vector3d positionOf(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref) {
        TransformComponent transform = accessor.getComponent(ref, TransformComponent.getComponentType());
        return transform == null ? null : transform.getPosition();
    }

    @Nullable
    private static AttitudeView attitudes(@Nonnull ComponentAccessor<EntityStore> accessor) {
        try {
            Blackboard blackboard = accessor.getResource(Blackboard.getResourceType());
            return blackboard == null ? null : blackboard.getView(AttitudeView.class, 0);
        } catch (Throwable t) {
            return null;
        }
    }

    /** The {@code LockedTarget} read, shared with the hit step's "not targeting you". */
    static final class Targets {

        private Targets() {
        }

        /** Is {@code creature} an NPC whose {@code LockedTarget} slot holds {@code who}? False when unreadable. */
        static boolean isTargeting(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> creature,
                @Nonnull Ref<EntityStore> who) {
            try {
                MarkedEntitySupport marked = accessor.getComponent(creature, MarkedEntitySupport.getComponentType());
                if (marked == null) {
                    return false;
                }
                return same(marked.getMarkedEntityRef(MarkedEntitySupport.DEFAULT_TARGET_SLOT), who);
            } catch (Throwable t) {
                return false;
            }
        }

        /** Are two refs one live entity (the same slot of the same store)? A ref holds no equality of its own. */
        static boolean same(@Nullable Ref<EntityStore> a, @Nullable Ref<EntityStore> b) {
            if (a == null || b == null || !a.isValid() || !b.isValid()) {
                return false;
            }
            return a == b || (a.getIndex() == b.getIndex() && a.getStore() == b.getStore());
        }

        /** Is {@code creature} an NPC (one with a target slot at all)? */
        static boolean isCreature(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref) {
            try {
                return accessor.getComponent(ref, MarkedEntitySupport.getComponentType()) != null;
            } catch (Throwable t) {
                return false;
            }
        }
    }
}
