package com.ziggfreed.common.proc;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDocument;
import org.bson.BsonValue;
import org.joml.Vector3d;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.storage.AlarmStore;
import com.hypixel.hytale.server.npc.util.Alarm;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.util.SafeLog;

/**
 * A pace over the game's own produce waits, for the creatures that act for a player. The game's livestock keeps two
 * waits as alarms on the creature, both in game time (the engine's {@code ActionSetAlarm} sets one to the world's game
 * time plus the role's range; the shared source's {@code Template_Livestock}): {@value AnimalCares#HARVEST_ALARM}, set
 * to the role's {@code HarvestTimeout} as it is milked, sheared or plucked and cleared once it passes (no harvest until
 * then), and {@value #PRODUCE_ALARM}, set to its {@code ProduceTimeout} each time it lays what it produces (a chicken's
 * egg). A wait's end is moved through the alarm's own {@code set}, which marks the creature dirty, so the shortened
 * wait is saved with it. A mod registers a {@link Source} that answers how many percent sooner one player's
 * animal's produce comes back (its talents); the library's holder pass ({@link #check}) looks at the creatures acting
 * for each player within {@value #REACH} blocks every {@value #EVERY_MILLIS} ms, and each time one of those waits is
 * newly set it pulls its end in to {@code now + left / (1 + pace / 100)}, once per wait. A wait first seen already
 * running (after a restart, a creature that just came near, or one nobody looked at for a few passes) is only noted,
 * so none is shortened twice and none on what changed while nobody looked.
 *
 * <p>A produce wait newly set is also a lay just made, which {@link AnimalYields} may pay once more; the pass runs while
 * either kind of source is registered.
 *
 * <p>With no source registered nothing is read (one list read a player), so a server running the library alone pays
 * nothing for it. The waits noted are transient and single-process. World thread.
 */
public final class AnimalPaces {

    /** The alarm the game's livestock sets on each thing it lays or drops. */
    static final String PRODUCE_ALARM = "Produce_Ready";

    /** How far from its owner a creature's waits are read, in blocks. */
    static final double REACH = 64.0;

    /** The most creatures one owner's pass reads. */
    static final int MAX_CREATURES = 32;

    /** How often one owner's creatures are read, in milliseconds. */
    static final long EVERY_MILLIS = 2000L;

    /** One mod's answer: how many percent sooner {@code animal}'s produce comes back for {@code owner}; 0 for none. */
    @FunctionalInterface
    public interface Source {

        /** World thread; cheap; never throws past the seam. */
        double percentSooner(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> owner,
                @Nonnull Ref<EntityStore> animal);
    }

    private static final Map<String, Source> SOURCES = new ConcurrentHashMap<>();

    /** Each creature's waits as last seen (a null instant for one unset), by alarm name. */
    private static final Map<Ref<EntityStore>, Map<String, Instant>> SEEN = new ConcurrentHashMap<>();

    /**
     * When each creature was last looked at, in nanos: one not looked at for {@value #STEADY_LOOKS} passes (it left the
     * reach, or others were nearer) has its waits noted afresh, never paced on what changed while nobody looked.
     */
    private static final Map<Ref<EntityStore>, Long> LOOKED = new ConcurrentHashMap<>();

    /** How many owner passes a creature may go unlooked at and still have a newly set wait paced. */
    static final int STEADY_LOOKS = 3;

    /** Each owner's next read, in nanos. */
    private static final Map<Ref<EntityStore>, Long> NEXT = new ConcurrentHashMap<>();

    /** A wait seen unset, kept apart from a missing entry (never seen). */
    private static final Instant UNSET = Instant.MIN;

    private AnimalPaces() {
    }

    /** Register a mod's source under {@code id} (a later one of the same id replaces it). */
    public static void register(@Nonnull String id, @Nonnull Source source) {
        SOURCES.put(id, source);
    }

    /** Take the source registered under {@code id} away. */
    public static void unregister(@Nonnull String id) {
        SOURCES.remove(id);
    }

    /** The holder pass for the player {@code holder}: their creatures' newly set waits, paced. World thread. */
    static void check(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> holder, long nanos) {
        if (SOURCES.isEmpty() && !AnimalYields.any()) {
            return;
        }
        Long next = NEXT.get(holder);
        if (next != null && nanos < next) {
            return;
        }
        NEXT.put(holder, nanos + EVERY_MILLIS * 1_000_000L);
        try {
            WorldTimeResource time = store.getResource(WorldTimeResource.getResourceType());
            Vector3d at = Nearby.positionOf(store, holder);
            if (time == null || at == null) {
                return;
            }
            Instant now = time.getGameTime();
            List<Ref<EntityStore>> creatures = Nearby.ownedAround(store, holder, at, REACH, null, Instant.now(),
                    MAX_CREATURES);
            for (Ref<EntityStore> creature : creatures) {
                AlarmStore alarms = creature == null || !creature.isValid() ? null
                        : store.getComponent(creature, AlarmStore.getComponentType());
                if (alarms != null) {
                    Long last = LOOKED.put(creature, nanos);
                    boolean steady = last != null && nanos - last <= STEADY_LOOKS * EVERY_MILLIS * 1_000_000L;
                    pace(store, holder, creature, alarms, AnimalCares.HARVEST_ALARM, now, steady);
                    pace(store, holder, creature, alarms, PRODUCE_ALARM, now, steady);
                }
            }
            SEEN.keySet().removeIf(gone -> !gone.isValid());
            LOOKED.keySet().removeIf(gone -> !gone.isValid());
        } catch (Throwable t) {
            Procs.failed("an animal's produce pace", t);
        }
    }

    /**
     * One wait of one creature: noted, and pulled in when it was newly set since the last look, a look a pass or so
     * before ({@code steady}).
     */
    private static void pace(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> owner,
            @Nonnull Ref<EntityStore> creature, @Nonnull AlarmStore alarms, @Nonnull String name,
            @Nonnull Instant now, boolean steady) {
        Alarm alarm = alarms.get(name);
        Instant ends = alarm == null || !alarm.isSet() ? UNSET : endOf(alarm);
        if (ends == null) {
            return;
        }
        Map<String, Instant> seen = SEEN.computeIfAbsent(creature, c -> new ConcurrentHashMap<>());
        Instant before = seen.put(name, ends);
        if (!steady || before == null || ends == UNSET || ends.equals(before) || !ends.isAfter(now)) {
            return;
        }
        if (PRODUCE_ALARM.equals(name) && before != UNSET && !before.isAfter(now)) {
            // A produce wait set again after the last one ran out is a lay just made: it may pay once more. One set
            // from unset is the game starting the wait on a creature that just came into the world, no lay.
            AnimalYields.laid(store, owner, creature);
        }
        double percent = percentSooner(store, owner, creature);
        if (!(percent > 0.0)) {
            return;
        }
        Duration left = Duration.between(now, ends);
        Instant paced = now.plusMillis((long) (left.toMillis() / (1.0 + percent / 100.0)));
        alarm.set(creature, paced, store);
        seen.put(name, paced);
    }

    /** The sum of every source's answer, 0 or more. */
    static double percentSooner(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> owner,
            @Nonnull Ref<EntityStore> creature) {
        double sum = 0.0;
        for (Source source : SOURCES.values()) {
            try {
                double v = source.percentSooner(store, owner, creature);
                sum += Double.isFinite(v) ? v : 0.0;
            } catch (Throwable t) {
                SafeLog.fine("[procs] a produce pace source failed: " + t.getMessage());
            }
        }
        return Math.max(0.0, sum);
    }

    /**
     * When {@code alarm} goes off, read through the engine's own codec (the alarm keeps its instant to itself), or
     * null when it cannot be read.
     */
    @Nullable
    static Instant endOf(@Nonnull Alarm alarm) {
        try {
            BsonValue encoded = Alarm.CODEC.encode(alarm, new ExtraInfo());
            BsonDocument doc = encoded == null || !encoded.isDocument() ? null : encoded.asDocument();
            BsonValue instant = doc == null ? null : doc.get("Instant");
            return instant == null || instant.isNull() ? null : Codec.INSTANT.decode(instant, new ExtraInfo());
        } catch (Throwable t) {
            return null;
        }
    }

    /** Forget a holder that left its store (its creatures' notes go as each creature leaves). */
    static void forget(@Nonnull Ref<EntityStore> holder) {
        NEXT.remove(holder);
    }
}
