package com.ziggfreed.common.proc;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.stats.condition.ConditionalStats;
import com.ziggfreed.common.stats.condition.Nearby;

/**
 * The ThrownLanding and ThrownImpact moments' producer: a creature the holder struck or pushed (a hit of theirs, a
 * proc's {@code Push}, a consumer's own throw through {@link Procs#thrown}) is watched for a few seconds. Once it has
 * left the ground and comes down again (on the ground, or into water), the holder's ThrownLanding fires about it, its
 * amount the blocks it dropped from the highest it flew. While it moves fast (on the ground or in the air) it is
 * watched for what it slams into: each foe of the holder's its body meets ({@value #IMPACT_REACH} blocks, at
 * {@value #IMPACT_MIN_SPEED} blocks a second or more), once each per flight, and a sudden stop from
 * {@value #WALL_MIN_SPEED} blocks a second or more to under {@value #WALL_STOP_SPEED} with no creature met (a wall), once
 * per flight: each a ThrownImpact about the thrown creature, its amount the speed it struck at
 * ({@link #impactOnCreature} says which, while it is answered). One that never leaves the ground and never moves fast
 * soon after, or flies longer than the watch, is let go. Noted only while a proc answers one of the two moments, so it
 * costs nothing otherwise.
 *
 * <p>Where it landed is read as it lands ({@link #inWater}, {@link #onCreature}), for a proc's {@code Thrown} group.
 * A creature's ground and water flags are the engine's own movement states, written by its role a tick behind; its
 * speed is read off its own position from one look to the next.
 *
 * <p>World thread: a holder's watch is touched by its own world's thread, and a target leaving any world is forgotten
 * from every holder's watch ({@link #forget}), so both levels are concurrent maps.
 */
final class ThrownLandings {

    /** How long after a launch its landing or an impact still counts. */
    static final long WATCH_NANOS = 4_000_000_000L;

    /** How long a struck creature may stay on the ground, moving slowly, before it is let go as never launched. */
    static final long LIFT_NANOS = 600_000_000L;

    /** The most creatures one holder's watch keeps; a new one past it is not noted. */
    static final int MAX_WATCHED = 16;

    /** How close, in blocks, another creature must stand to where one landed for it to have come down on it. */
    static final double ON_CREATURE_REACH = 1.5;

    /** How close, in blocks, a flying creature's body must come to another creature to strike it. */
    static final double IMPACT_REACH = 1.2;

    /** How fast, in blocks a second, a thrown creature must move to strike another one. */
    static final double IMPACT_MIN_SPEED = 3.0;

    /** How fast, in blocks a second, a thrown creature must have been moving for a sudden stop to be a wall. */
    static final double WALL_MIN_SPEED = 5.0;

    /** Under how many blocks a second a thrown creature that was moving fast has stopped against a wall. */
    static final double WALL_STOP_SPEED = 1.5;

    /** How many creatures near a thrown one a look asks. */
    private static final int IMPACT_ASK = 4;

    /** While a ThrownImpact is answered: whether the creature struck another creature (else a wall). */
    private static final ThreadLocal<Boolean> IMPACT = new ThreadLocal<>();

    /** One creature in the air, or sliding, or about to be. */
    static final class Flight {
        final long sinceNanos;
        boolean airborne;
        double peakY = Double.NEGATIVE_INFINITY;
        long lookNanos = -1L;
        double lastX;
        double lastZ;
        double speed;
        boolean walled;
        long creatureNanos = -1L;
        final Set<Integer> struck = new HashSet<>();

        Flight(long sinceNanos) {
            this.sinceNanos = sinceNanos;
        }
    }

    private static final Map<Ref<EntityStore>, Map<Ref<EntityStore>, Flight>> WATCHED = new ConcurrentHashMap<>();

    private ThrownLandings() {
    }

    /** Does a proc answer either moment this watch produces? */
    static boolean listening() {
        return Procs.listens(ProcTrigger.THROWN_LANDING) || Procs.listens(ProcTrigger.THROWN_IMPACT);
    }

    /**
     * The holder struck or pushed {@code target}: watch it for its landing and its impacts, afresh. Only while a proc
     * answers ThrownLanding or ThrownImpact; never the holder themselves.
     */
    static void launched(@Nonnull Ref<EntityStore> holder, @Nullable Ref<EntityStore> target, long nanos) {
        if (target == null || !listening() || Nearby.same(holder, target)) {
            return;
        }
        Map<Ref<EntityStore>, Flight> watch = WATCHED.computeIfAbsent(holder, h -> new ConcurrentHashMap<>());
        if (watch.size() >= MAX_WATCHED && !watch.containsKey(target)) {
            return;
        }
        Flight was = watch.get(target);
        if (was == null || (!was.airborne && was.speed < IMPACT_MIN_SPEED)) {
            watch.put(target, new Flight(nanos));
        }
    }

    /** One impact a look found: the thrown creature, how fast it struck, and whether it met a creature. */
    private record Impact(@Nonnull Ref<EntityStore> target, double speed, boolean onCreature) {
    }

    /** Every tick: look at each creature the holder launched, and answer each that came down or struck. Never throws. */
    static void check(@Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder, long nanos) {
        Map<Ref<EntityStore>, Flight> watch = WATCHED.get(holder);
        if (watch == null || watch.isEmpty()) {
            return;
        }
        boolean impacts = Procs.listens(ProcTrigger.THROWN_IMPACT);
        List<Landed> landed = null;
        List<Impact> struck = null;
        Iterator<Map.Entry<Ref<EntityStore>, Flight>> it = watch.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Ref<EntityStore>, Flight> entry = it.next();
            Ref<EntityStore> target = entry.getKey();
            Flight flight = entry.getValue();
            try {
                if (!target.isValid() || target.getStore() != store || nanos - flight.sinceNanos > WATCH_NANOS) {
                    it.remove();
                    continue;
                }
                MovementStatesComponent states =
                        commandBuffer.getComponent(target, MovementStatesComponent.getComponentType());
                MovementStates now = states == null ? null : states.getMovementStates();
                Vector3d at = Nearby.positionOf(commandBuffer, target);
                if (now == null || at == null) {
                    it.remove();
                    continue;
                }
                double before = flight.speed;
                trackSpeed(flight, at.x, at.z, nanos);
                if (impacts) {
                    struck = impactsOf(commandBuffer, holder, target, flight, at, before, nanos, struck);
                }
                Verdict verdict = step(flight, down(now), at.y, nanos);
                if (verdict == Verdict.LET_GO && impacts && flight.speed >= IMPACT_MIN_SPEED) {
                    // Sliding fast along the ground: kept for what it slams into.
                    verdict = Verdict.WAIT;
                }
                if (verdict == Verdict.LANDED) {
                    if (landed == null) {
                        landed = new ArrayList<>(1);
                    }
                    landed.add(new Landed(target, Math.max(0.0, flight.peakY - at.y)));
                }
                if (verdict == Verdict.LANDED && impacts && flight.speed >= IMPACT_MIN_SPEED) {
                    // Down, but still moving fast: watched on for what it slides into.
                    flight.airborne = false;
                    flight.peakY = Double.NEGATIVE_INFINITY;
                } else if (verdict != Verdict.WAIT) {
                    it.remove();
                }
            } catch (Throwable t) {
                it.remove();
            }
        }
        if (landed != null && Procs.listens(ProcTrigger.THROWN_LANDING)) {
            for (Landed one : landed) {
                Procs.fire(new ProcMoment(ProcTrigger.THROWN_LANDING, store, commandBuffer, holder, one.target(),
                        null, one.dropped(), null));
            }
        }
        if (struck != null) {
            for (Impact one : struck) {
                IMPACT.set(one.onCreature());
                try {
                    Procs.fire(new ProcMoment(ProcTrigger.THROWN_IMPACT, store, commandBuffer, holder, one.target(),
                            null, one.speed(), null));
                } finally {
                    IMPACT.remove();
                }
            }
        }
    }

    /**
     * The impacts one look finds for a thrown creature at {@code at}: each foe of the holder's its body newly meets
     * while it moves fast, and, with none met lately, a sudden stop from fast to slow (a wall), once per flight.
     * {@code before} is its speed at the last look.
     */
    @Nullable
    private static List<Impact> impactsOf(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull Ref<EntityStore> target, @Nonnull Flight flight,
            @Nonnull Vector3d at, double before, long nanos, @Nullable List<Impact> found) {
        List<Impact> out = found;
        double fastest = Math.max(before, flight.speed);
        if (fastest >= IMPACT_MIN_SPEED) {
            Instant now = ConditionalStats.now(accessor);
            for (Ref<EntityStore> other : Nearby.foesAround(accessor, holder, at, IMPACT_REACH, null, now,
                    IMPACT_ASK)) {
                if (Nearby.same(other, target) || Nearby.same(other, holder) || !flight.struck.add(other.getIndex())) {
                    continue;
                }
                flight.creatureNanos = nanos;
                if (out == null) {
                    out = new ArrayList<>(1);
                }
                out.add(new Impact(target, fastest, true));
            }
        }
        boolean metLately = flight.creatureNanos >= 0L && nanos - flight.creatureNanos < LIFT_NANOS;
        if (!flight.walled && !metLately && stoppedShort(before, flight.speed)) {
            flight.walled = true;
            if (out == null) {
                out = new ArrayList<>(1);
            }
            out.add(new Impact(target, before, false));
        }
        return out;
    }

    /**
     * Read a creature's speed along the ground off its position since the last look ({@code x}, {@code z} at
     * {@code nanos}); the first look only notes where it is. Pure over the flight it updates.
     */
    static void trackSpeed(@Nonnull Flight flight, double x, double z, long nanos) {
        if (flight.lookNanos >= 0L && nanos > flight.lookNanos) {
            double seconds = (nanos - flight.lookNanos) / 1_000_000_000.0;
            double dx = x - flight.lastX;
            double dz = z - flight.lastZ;
            flight.speed = Math.sqrt(dx * dx + dz * dz) / seconds;
        }
        flight.lookNanos = nanos;
        flight.lastX = x;
        flight.lastZ = z;
    }

    /**
     * Did a creature moving at {@code before} blocks a second stop short against a wall, now moving at {@code now}: from
     * {@value #WALL_MIN_SPEED} or more to under {@value #WALL_STOP_SPEED} in one look (a knockback slows far more
     * gently on its own)? Pure.
     */
    static boolean stoppedShort(double before, double now) {
        return before >= WALL_MIN_SPEED && now < WALL_STOP_SPEED;
    }

    /**
     * While a ThrownImpact is answered: whether its creature struck another creature (true) or a wall (false); null
     * outside one.
     */
    @Nullable
    static Boolean impactOnCreature() {
        return IMPACT.get();
    }

    /** One creature that came down, and how far it dropped. */
    private record Landed(@Nonnull Ref<EntityStore> target, double dropped) {
    }

    /** What one look decides about a creature in the watch. */
    enum Verdict {
        WAIT, LANDED, LET_GO
    }

    /**
     * One look at a watched creature: {@code down} (on the ground or in water) at height {@code y}. A creature that
     * left the ground and is down again landed; one still down {@value #LIFT_NANOS} ns after it was struck never
     * flew. Pure over the flight it updates.
     */
    @Nonnull
    static Verdict step(@Nonnull Flight flight, boolean down, double y, long nanos) {
        if (!flight.airborne) {
            if (!down) {
                flight.airborne = true;
                flight.peakY = y;
                return Verdict.WAIT;
            }
            return nanos - flight.sinceNanos > LIFT_NANOS ? Verdict.LET_GO : Verdict.WAIT;
        }
        if (y > flight.peakY) {
            flight.peakY = y;
        }
        return down ? Verdict.LANDED : Verdict.WAIT;
    }

    /** Is a creature in these movement states down: on the ground, or in water? */
    private static boolean down(@Nonnull MovementStates states) {
        return states.onGround || states.inFluid || states.swimming;
    }

    /** Is {@code ref} in water now? False when it cannot tell. */
    static boolean inWater(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref) {
        try {
            MovementStatesComponent states = accessor.getComponent(ref, MovementStatesComponent.getComponentType());
            MovementStates now = states == null ? null : states.getMovementStates();
            return now != null && (now.inFluid || now.swimming);
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Did {@code landed} come down on another creature: one of the holder's foes (never the holder, never itself)
     * standing within {@value #ON_CREATURE_REACH} blocks of where it is? False when it cannot tell.
     */
    static boolean onCreature(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull Ref<EntityStore> landed) {
        try {
            Vector3d at = Nearby.positionOf(accessor, landed);
            if (at == null) {
                return false;
            }
            Instant now = ConditionalStats.now(accessor);
            for (Ref<EntityStore> other : Nearby.foesAround(accessor, holder, at, ON_CREATURE_REACH, null, now, 3)) {
                if (!Nearby.same(other, landed) && !Nearby.same(other, holder)) {
                    return true;
                }
            }
            return false;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Forget {@code ref} (it left its store): as a holder, and from every holder's watch. */
    static void forget(@Nonnull Ref<EntityStore> ref) {
        WATCHED.remove(ref);
        for (Map<Ref<EntityStore>, Flight> watch : WATCHED.values()) {
            watch.remove(ref);
        }
    }

    /** Forget everything (a test). */
    static void clear() {
        WATCHED.clear();
    }
}
