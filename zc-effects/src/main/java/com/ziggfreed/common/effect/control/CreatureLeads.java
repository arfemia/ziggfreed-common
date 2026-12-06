package com.ziggfreed.common.effect.control;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.entity.CombatState;
import com.ziggfreed.common.entity.CreatureOwners;
import com.ziggfreed.common.stats.condition.HitTargets;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.support.MarkedEntitySupport;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.util.SafeLog;

/**
 * Orders to creatures: come to the one who calls, follow them a while, go back home, take a new home, stop fleeing,
 * and have the creatures near them forget them. The engine has no move-to for a creature, so every order works through
 * the creature's own leash point ({@code NPCComponent.setLeashPoint}, the spot its role's wander and leash motions steer
 * by, saved with it: a creature wanders back toward it), its target slot ({@code MarkedEntitySupport}, cleared so a
 * fleeing or charging one lets go), and {@link AggroControl#drop} for the creatures near it. One shape for every door
 * ({@link Order}): the {@code ZigLead} interaction Type and a proc's {@code Lead} action both hand an order here, and
 * {@link #select} is the one read of whom it reaches (the chain's or moment's target, the creatures acting for the
 * holder, the tamed creatures in reach). A {@code MarkHome} skips a creature whose home another mod keeps
 * ({@link HomeKeeper}), and with {@code Pens} keeps the holder's marked homes to that many ({@link #keepPens}).
 *
 * <p>A timed order ({@code FollowSeconds}, {@code CalmSeconds}) is kept in memory per holder ({@link #LEADS}, transient
 * and single-process by design: an order lasts seconds), stepped by {@link Pass} on the holder's world thread every
 * tick: the leash moved onto the holder while it follows, the target cleared while it is calm, and the leash point it
 * had before put back once it stops following (a home taken meanwhile wins). A holder who leaves the world drops their
 * orders ({@link #forget}, called by zc-track's holder cleanup as a player leaves; any holder no longer valid is also
 * dropped at the next order given); a creature that is gone is dropped on the next step. A creature with no role leash (the game's livestock)
 * still wanders about its leash point, so it drifts toward the spot rather than walking straight there.
 */
public final class CreatureLeads {

    /** The most creatures one order reaches. */
    public static final int MAX_CAP = 32;

    /** How many it reaches unless written. */
    public static final int DEFAULT_MAX = 16;

    /** How far it reaches unless written, in blocks. */
    public static final double DEFAULT_RADIUS = 16.0;

    /** The farthest an order reaches, in blocks. */
    public static final double RADIUS_CAP = 64.0;

    /** The longest a timed order lasts, in seconds. */
    public static final double SECONDS_CAP = 600.0;

    /** The radius {@code Forget} drops aggro within, around each led creature. */
    static final double FORGET_RADIUS = 12.0;

    /**
     * One order: what each creature it reaches does. Every knob is off unless written, and any mix runs (come and
     * calm, mark a home and follow), in the order {@code MarkHome}, {@code Home}, {@code Come}, then the timed ones.
     * {@code pens} above 0 keeps the homes a holder marked to that many pens: a mark past it moves the creatures of
     * the holder's oldest pen onto the new one ({@link #give}).
     */
    public record Order(boolean come, double followSeconds, boolean home, boolean markHome, double calmSeconds,
            boolean forget, int pens) {

        /** An order that keeps no count of its homes. */
        public Order(boolean come, double followSeconds, boolean home, boolean markHome, double calmSeconds,
                boolean forget) {
            this(come, followSeconds, home, markHome, calmSeconds, forget, 0);
        }

        /** Does it order anything at all? */
        public boolean any() {
            return come || followSeconds > 0.0 || home || markHome || calmSeconds > 0.0 || forget;
        }
    }

    /**
     * A mod that keeps a creature's home its own way (a taming mod's own pen for its companion): a creature it answers
     * true for takes no {@code MarkHome}, so the order never fights the mod over where the creature lives.
     */
    @FunctionalInterface
    public interface HomeKeeper {

        /** Does this mod keep {@code creature}'s home? World thread; never throws. */
        boolean keepsHome(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> creature);
    }

    /** The home keepers mods registered, by id. */
    private static final Map<String, HomeKeeper> HOME_KEEPERS = new ConcurrentHashMap<>();

    /** Register a mod's home keeper under {@code id} (a later one of the same id replaces it). */
    public static void registerHomeKeeper(@Nonnull String id, @Nonnull HomeKeeper keeper) {
        HOME_KEEPERS.put(id, keeper);
    }

    /** Take the home keeper registered under {@code id} away. */
    public static void unregisterHomeKeeper(@Nonnull String id) {
        HOME_KEEPERS.remove(id);
    }

    /** Does a registered mod keep {@code creature}'s home? */
    public static boolean homeKeptElsewhere(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> creature) {
        for (HomeKeeper keeper : HOME_KEEPERS.values()) {
            try {
                if (keeper.keepsHome(accessor, creature)) {
                    return true;
                }
            } catch (Throwable t) {
                SafeLog.fine("[leads] a home keeper failed: " + t.getMessage());
            }
        }
        return false;
    }

    /** The most pens one holder keeps, whatever an order asks. */
    public static final int PENS_CAP = 8;

    /** One home a holder marked: where, and the creatures that took it. */
    static final class Pen {
        final Vector3d spot;
        final List<Ref<EntityStore>> creatures = new ArrayList<>();

        Pen(@Nonnull Vector3d spot) {
            this.spot = spot;
        }
    }

    /**
     * Each holder's pens, oldest first, for an order that counts them; touched on the holder's world thread alone,
     * transient and single-process (a holder leaving the world drops them, the homes themselves staying on the
     * creatures, which keep their leash point).
     */
    private static final Map<Ref<EntityStore>, Deque<Pen>> PENS = new ConcurrentHashMap<>();

    /**
     * Whom an order reaches: the given target, the creatures acting for the holder, any tamed creature, and with
     * {@code creatures} any creature, in reach; each reached by radius meeting every one of {@code conditions}, asked
     * about it for the holder ({@code HitTargets.asker}).
     */
    public record Reach(boolean target, boolean owned, boolean tamed, double radius, boolean aroundTarget, int max,
            boolean creatures, @Nullable Condition[] conditions) {

        /** A reach over the holder's own and the tamed creatures, asking nothing of them. */
        public Reach(boolean target, boolean owned, boolean tamed, double radius, boolean aroundTarget, int max) {
            this(target, owned, tamed, radius, aroundTarget, max, false, null);
        }
    }

    /** One creature under a timed or homing order of one holder. */
    static final class Lead {
        final Ref<EntityStore> creature;
        @Nullable Vector3d before;
        long followUntil;
        long calmUntil;

        Lead(@Nonnull Ref<EntityStore> creature) {
            this.creature = creature;
        }
    }

    /** Each holder's orders, by holder; touched on the holder's world thread alone. */
    private static final Map<Ref<EntityStore>, List<Lead>> LEADS = new ConcurrentHashMap<>();

    private CreatureLeads() {
    }

    /**
     * The creatures {@code reach} names for {@code holder}: the target (when asked and a creature), then the creatures
     * acting for the holder, then the tamed ones, then with {@code creatures} any creature, within the radius of the
     * holder (or of the target), none twice, at most {@code max}. In a world that keeps its creatures from harm
     * (zc-entity's {@link CombatState#keepsCreaturesSafe}: the Forgotten Temple, a hub built on it) only the holder's
     * own creatures, so no order moves a wild creature, another player's animal or one of the world's there. World
     * thread; never throws.
     */
    @Nonnull
    public static List<Ref<EntityStore>> select(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nullable Ref<EntityStore> target, @Nonnull Reach reach,
            @Nonnull Instant now) {
        List<Ref<EntityStore>> out = new ArrayList<>();
        try {
            // In a world that keeps its creatures from harm (the Forgotten Temple) an order moves only the holder's own.
            boolean safe = CombatState.keepsCreaturesSafe(accessor);
            int max = Math.max(0, Math.min(MAX_CAP, reach.max()));
            if (reach.target() && target != null && target.isValid() && !Nearby.same(target, holder)
                    && accessor.getComponent(target, NPCComponent.getComponentType()) != null
                    && (!safe || CreatureOwners.ownedBy(accessor, target, holder))) {
                out.add(target);
            }
            double radius = Math.max(0.0, Math.min(RADIUS_CAP, reach.radius()));
            if ((reach.owned() || reach.tamed() || reach.creatures()) && radius > 0.0) {
                Ref<EntityStore> centreOn = reach.aroundTarget() ? target : holder;
                Vector3d centre = centreOn == null || !centreOn.isValid() ? null
                        : Nearby.positionOf(accessor, centreOn);
                Condition[] asked = reach.conditions();
                // Each creature in reach is asked the conditions for the holder (HitTargets.asker), as a proc's
                // Target group is, so a condition about the two (calm toward the one giving the order) reads both;
                // with conditions the walks take every creature in reach, the list held to max below.
                int limit = asked == null || asked.length == 0 ? max : 0;
                List<Ref<EntityStore>> found = new ArrayList<>();
                if (reach.owned() || reach.tamed()) {
                    addNew(found, Nearby.ownedAround(accessor, holder, centre, radius, null, now, limit));
                }
                if (reach.tamed() && !safe) {
                    addNew(found, Nearby.tamedAround(accessor, holder, centre, radius, null, now, limit));
                }
                if (reach.creatures() && !safe) {
                    addNew(found, Nearby.creaturesAround(accessor, holder, centre, radius, null, now, limit));
                }
                for (Ref<EntityStore> one : found) {
                    if (HitTargets.allHoldAbout(accessor, one, holder, asked, now)) {
                        addNew(out, List.of(one));
                    }
                }
            }
            return out.size() > max ? List.copyOf(out.subList(0, max)) : out;
        } catch (Throwable t) {
            SafeLog.fine("[leads] choosing whom an order reaches failed: " + t.getMessage());
            return out;
        }
    }

    /**
     * Give {@code order} to each of {@code creatures} for {@code holder}. World thread; never throws. Answers how many
     * took it.
     */
    public static int give(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull List<Ref<EntityStore>> creatures, @Nonnull Order order) {
        if (!order.any() || creatures.isEmpty()) {
            return 0;
        }
        Vector3d at = Nearby.positionOf(accessor, holder);
        if (at == null) {
            return 0;
        }
        long nowNanos = System.nanoTime();
        LEADS.keySet().removeIf(gone -> !gone.isValid());
        PENS.keySet().removeIf(gone -> !gone.isValid());
        Pen pen = order.markHome() && order.pens() > 0 ? new Pen(new Vector3d(at)) : null;
        int took = 0;
        for (Ref<EntityStore> creature : creatures) {
            try {
                NPCComponent npc = creature == null || !creature.isValid() ? null
                        : accessor.getComponent(creature, NPCComponent.getComponentType());
                if (npc == null) {
                    continue;
                }
                Lead lead = leadOf(holder, creature, order);
                boolean marks = order.markHome() && !homeKeptElsewhere(accessor, creature);
                if (marks) {
                    npc.setLeashPoint(new Vector3d(at));
                    if (lead != null) {
                        lead.before = new Vector3d(at);
                    }
                }
                if (order.home() && !order.markHome()) {
                    if (lead != null && lead.before != null) {
                        npc.setLeashPoint(new Vector3d(lead.before));
                    }
                    if (lead != null) {
                        lead.followUntil = 0L;
                    }
                }
                if (order.come() || order.followSeconds() > 0.0) {
                    remember(lead, npc);
                    npc.setLeashPoint(new Vector3d(at));
                }
                if (lead != null && order.followSeconds() > 0.0) {
                    lead.followUntil = Math.max(lead.followUntil, nowNanos + nanos(order.followSeconds()));
                }
                if (order.calmSeconds() > 0.0) {
                    calm(accessor, creature);
                    if (lead != null) {
                        lead.calmUntil = Math.max(lead.calmUntil, nowNanos + nanos(order.calmSeconds()));
                    }
                }
                if (order.forget()) {
                    AggroControl.drop(accessor, creature, FORGET_RADIUS);
                }
                if (pen != null && marks) {
                    pen.creatures.add(creature);
                }
                took++;
            } catch (Throwable t) {
                SafeLog.fine("[leads] an order to a creature failed: " + t.getMessage());
            }
        }
        if (pen != null && !pen.creatures.isEmpty()) {
            keepPens(accessor, holder, pen, Math.min(PENS_CAP, order.pens()));
        }
        return took;
    }

    /**
     * Keep {@code pen} as {@code holder}'s newest pen and at most {@code pens} of them: each creature leaves any older
     * pen it was in, and the creatures of a pen past the count, still in this world, take the new one as their home.
     */
    private static void keepPens(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull Pen pen, int pens) {
        Deque<Pen> kept = PENS.computeIfAbsent(holder, h -> new ArrayDeque<>());
        for (Pen older : kept) {
            older.creatures.removeIf(one -> !one.isValid()
                    || pen.creatures.stream().anyMatch(n -> Nearby.same(n, one)));
        }
        kept.removeIf(older -> older.creatures.isEmpty());
        kept.addLast(pen);
        while (kept.size() > Math.max(1, pens)) {
            Pen oldest = kept.pollFirst();
            if (oldest == null) {
                break;
            }
            for (Ref<EntityStore> creature : oldest.creatures) {
                try {
                    NPCComponent npc = creature.isValid() && creature.getStore() == holder.getStore()
                            ? accessor.getComponent(creature, NPCComponent.getComponentType()) : null;
                    if (npc == null) {
                        continue;
                    }
                    npc.setLeashPoint(new Vector3d(pen.spot));
                    Lead lead = leadIn(holder, creature);
                    if (lead != null) {
                        lead.before = new Vector3d(pen.spot);
                    }
                    pen.creatures.add(creature);
                } catch (Throwable t) {
                    SafeLog.fine("[leads] moving a creature to its new pen failed: " + t.getMessage());
                }
            }
        }
    }

    /** The lead {@code holder} keeps on {@code creature}, or null. */
    @Nullable
    private static Lead leadIn(@Nonnull Ref<EntityStore> holder, @Nonnull Ref<EntityStore> creature) {
        List<Lead> leads = LEADS.get(holder);
        if (leads != null) {
            for (Lead lead : leads) {
                if (Nearby.same(lead.creature, creature)) {
                    return lead;
                }
            }
        }
        return null;
    }

    /** The lead to keep for a timed or homing order, made on first need; null for an order that keeps none. */
    @Nullable
    private static Lead leadOf(@Nonnull Ref<EntityStore> holder, @Nonnull Ref<EntityStore> creature,
            @Nonnull Order order) {
        boolean keeps = order.followSeconds() > 0.0 || order.calmSeconds() > 0.0 || order.come() || order.home()
                || order.markHome();
        if (!keeps) {
            return null;
        }
        List<Lead> leads = LEADS.computeIfAbsent(holder, h -> new ArrayList<>());
        for (Lead lead : leads) {
            if (Nearby.same(lead.creature, creature)) {
                return lead;
            }
        }
        Lead made = new Lead(creature);
        leads.add(made);
        return made;
    }

    /** Note where the creature was leashed before an order moved it, once. */
    private static void remember(@Nullable Lead lead, @Nonnull NPCComponent npc) {
        if (lead != null && lead.before == null) {
            Vector3d point = npc.getLeashPoint();
            lead.before = point == null ? null : new Vector3d(point);
        }
    }

    /** Clear what the creature targets, so a fleeing or charging one lets go. */
    private static void calm(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> creature) {
        MarkedEntitySupport marked = accessor.getComponent(creature, MarkedEntitySupport.getComponentType());
        if (marked != null) {
            marked.setMarkedEntity(MarkedEntitySupport.DEFAULT_TARGET_SLOT, null);
        }
    }

    /** One step of {@code holder}'s timed orders: follow, calm, and put each leash back once it stops following. */
    static void step(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            long nowNanos) {
        List<Lead> leads = LEADS.get(holder);
        if (leads == null || leads.isEmpty()) {
            return;
        }
        Vector3d at = Nearby.positionOf(accessor, holder);
        Iterator<Lead> it = leads.iterator();
        while (it.hasNext()) {
            Lead lead = it.next();
            try {
                NPCComponent npc = lead.creature.isValid() && lead.creature.getStore() == holder.getStore()
                        ? accessor.getComponent(lead.creature, NPCComponent.getComponentType()) : null;
                if (npc == null) {
                    it.remove();
                    continue;
                }
                boolean following = lead.followUntil > nowNanos;
                boolean calming = lead.calmUntil > nowNanos;
                if (following && at != null) {
                    npc.setLeashPoint(new Vector3d(at));
                }
                if (calming) {
                    calm(accessor, lead.creature);
                }
                if (!following && lead.followUntil != 0L) {
                    if (lead.before != null) {
                        npc.setLeashPoint(new Vector3d(lead.before));
                    }
                    lead.followUntil = 0L;
                }
                if (!following && !calming) {
                    it.remove();
                }
            } catch (Throwable t) {
                it.remove();
            }
        }
        if (leads.isEmpty()) {
            LEADS.remove(holder);
        }
    }

    /** Forget a holder's orders and pens (they left the world). */
    public static void forget(@Nonnull Ref<EntityStore> holder) {
        LEADS.remove(holder);
        PENS.remove(holder);
    }

    private static void addNew(@Nonnull List<Ref<EntityStore>> into, @Nonnull List<Ref<EntityStore>> more) {
        for (Ref<EntityStore> one : more) {
            boolean held = false;
            for (Ref<EntityStore> ref : into) {
                if (Nearby.same(ref, one)) {
                    held = true;
                    break;
                }
            }
            if (!held) {
                into.add(one);
            }
        }
    }

    private static long nanos(double seconds) {
        return (long) (Math.min(seconds, SECONDS_CAP) * 1_000_000_000.0);
    }

    /**
     * Steps every player's timed orders each tick on their world thread (a player with none costs one map read).
     * Registered by the module's bootstrap.
     */
    public static final class Pass extends EntityTickingSystem<EntityStore> {

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            if (LEADS.isEmpty()) {
                return;
            }
            Ref<EntityStore> holder = chunk.getReferenceTo(index);
            if (holder != null && LEADS.containsKey(holder)) {
                step(commandBuffer, holder, System.nanoTime());
            }
        }
    }
}
