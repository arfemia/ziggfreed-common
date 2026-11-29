package com.ziggfreed.common.proc;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.role.support.CombatSupport;

/**
 * A proc's {@code DelayAttack}: a creature's next attack waits longer. The engine keeps a creature's pause between
 * attacks on its {@code CombatSupport} (an attack sets it, a stun holds it), which can be set but never read, so a
 * delay never writes over a pause that runs: a creature that is attacking or pausing now ({@code isExecutingAttack})
 * is noted, and the holder's pass sets the delay as its pause the first tick it is free, so nothing it was doing is cut
 * short and its next attack waits the delay on top. A note waits at most {@value #WINDOW_NANOS} ns; a creature that is
 * free now takes the delay at once. Only a creature has an attack pause: a player is passed over. World thread; the
 * maps are concurrent, since a creature leaving another world is forgotten from that world's thread.
 */
final class AttackDelays {

    /** How long a delay waits for its creature to be free before it is let go. */
    static final long WINDOW_NANOS = 6_000_000_000L;

    /** The longest delay a proc may set, in seconds. */
    static final double MAX_SECONDS = 10.0;

    /** One creature's delay, waiting for it to be free. */
    private record Waiting(double seconds, long sinceNanos) {
    }

    private static final Map<Ref<EntityStore>, Map<Ref<EntityStore>, Waiting>> WAITING = new ConcurrentHashMap<>();

    private AttackDelays() {
    }

    /**
     * Delay {@code creature}'s next attack by {@code seconds} (held to {@value #MAX_SECONDS}): at once when it is free,
     * else noted under {@code holder} for their pass. A creature with no attack pause (a player) is passed over.
     *
     * @return true when the delay was set or noted
     */
    static boolean delay(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nullable Ref<EntityStore> creature, double seconds, long nanos) {
        double held = held(seconds);
        if (creature == null || !creature.isValid() || !(held > 0.0)) {
            return false;
        }
        CombatSupport combat = combatOf(accessor, creature);
        if (combat == null) {
            return false;
        }
        if (!combat.isExecutingAttack()) {
            pause(combat, held);
            return true;
        }
        WAITING.computeIfAbsent(holder, h -> new ConcurrentHashMap<>()).merge(creature,
                new Waiting(held, nanos), (was, now) -> was.seconds() >= now.seconds() ? was : now);
        return true;
    }

    /** Every tick, for the holder: set each noted delay whose creature is free now, drop the ones past their wait. */
    static void check(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder, long nanos) {
        Map<Ref<EntityStore>, Waiting> waiting = WAITING.get(holder);
        if (waiting == null || waiting.isEmpty()) {
            return;
        }
        Iterator<Map.Entry<Ref<EntityStore>, Waiting>> it = waiting.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<Ref<EntityStore>, Waiting> entry = it.next();
            Ref<EntityStore> creature = entry.getKey();
            try {
                if (!creature.isValid() || creature.getStore() != holder.getStore()
                        || nanos - entry.getValue().sinceNanos() > WINDOW_NANOS) {
                    it.remove();
                    continue;
                }
                CombatSupport combat = combatOf(accessor, creature);
                if (combat == null) {
                    it.remove();
                } else if (!combat.isExecutingAttack()) {
                    pause(combat, entry.getValue().seconds());
                    it.remove();
                }
            } catch (Throwable t) {
                it.remove();
            }
        }
    }

    /** {@code seconds} held to (0, {@value #MAX_SECONDS}]; 0 for none or not a number. Pure. */
    static double held(double seconds) {
        return Double.isFinite(seconds) && seconds > 0.0 ? Math.min(MAX_SECONDS, seconds) : 0.0;
    }

    /** Set a free creature's pause, keeping whether its attacks reach its friends. */
    private static void pause(@Nonnull CombatSupport combat, double seconds) {
        combat.setExecutingAttack(null, combat.isDealingFriendlyDamage(), seconds);
    }

    @Nullable
    private static CombatSupport combatOf(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> creature) {
        try {
            return accessor.getComponent(creature, CombatSupport.getComponentType());
        } catch (Throwable t) {
            return null;
        }
    }

    /** Forget {@code ref}, as a holder and as a creature (it left its store). */
    static void forget(@Nullable Ref<EntityStore> ref) {
        if (ref == null) {
            return;
        }
        WAITING.remove(ref);
        for (Map<Ref<EntityStore>, Waiting> waiting : WAITING.values()) {
            waiting.remove(ref);
        }
    }
}
