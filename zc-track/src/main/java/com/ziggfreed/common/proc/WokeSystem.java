package com.ziggfreed.common.proc;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.builtin.beds.sleep.components.PlayerSleep;
import com.hypixel.hytale.builtin.beds.sleep.components.PlayerSomnolence;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.stats.condition.ConditionalStats;
import com.ziggfreed.common.stats.condition.Nearby;

/**
 * The {@link ProcTrigger#WOKE} moment. A player WAKES when their sleep state (the game's {@code PlayerSomnolence}, which
 * its beds plugin keeps) goes back to fully awake after they lay in a bed through a night, in either of two ways:
 * <ul>
 *   <li>the world slept (every player lay down and the game moved the clock on): the state went {@code NoddingOff},
 *       then {@code Slumber}, then awake; this always counts;</li>
 *   <li>the world did not sleep (another player stayed up, so the state stays {@code NoddingOff}): they left the bed
 *       after lying in it at least {@value #DEFAULT_LAIN_SECONDS} seconds (real time) that began inside the world's
 *       sleeping hours (its gameplay config's sleep hours, the same range the game's own bed check reads).</li>
 * </ul>
 * A player's moment is used up for one game night only when a Woke proc actually ran for them, so a lie in a room that fails the proc's conditions can be tried again the same night; it fires at most once for one game night (a night is read from the world clock shifted back twelve
 * hours, so one sleeping range that crosses midnight is one night), kept in memory only: a relog forgets it, and the
 * next night is a new one. The default minute is more than a lie-down to look at the bed and get up (the game itself
 * takes over three seconds just to start a slumber) and short enough that a night spent at the hearth while a friend
 * stays up counts; a proc raises it with its own {@code MinAmount} (the moment's amount is the seconds in bed; a night
 * the world slept through counts as at least {@value #SLEPT_NIGHT_SECONDS} seconds), and the night is only used up by
 * a lie that reached the lowest {@code MinAmount} any live Woke proc asks. Ticks only while a Woke proc listens. A
 * player who left the world while in bed is dropped on the sweep and on {@link #forget}. The moment is the holder's
 * own, at the place they stand as they wake. Where the beds plugin is not running, the component type is not there
 * and the system does nothing.
 */
public final class WokeSystem extends EntityTickingSystem<EntityStore> {

    /** The least real seconds in a bed that count as a night's rest when no proc asks for more. */
    public static final double DEFAULT_LAIN_SECONDS = 60.0;

    /** What a night the world slept through counts as, in seconds in bed. */
    public static final double SLEPT_NIGHT_SECONDS = WakeRules.SLEPT_NIGHT_SECONDS;

    /** One player's time in a bed: when it began, whether it began in sleeping hours, which night, and a slumber. */
    private record Lain(long sinceNanos, boolean night, long nightId, boolean slumbered) {
    }

    /** The players in a bed now. */
    private static final Map<Ref<EntityStore>, Lain> LAIN = new ConcurrentHashMap<>();

    /** The night each player's last Woke moment was for. */
    private static final Map<Ref<EntityStore>, Long> LAST_NIGHT = new ConcurrentHashMap<>();

    @Nonnull
    private final Query<EntityStore> query = Query.and(Player.getComponentType());

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return query;
    }

    @Override
    public boolean isParallel(int archetypeChunkSize, int taskCount) {
        return false;
    }

    @Override
    public void tick(float dt, int systemIndex, @Nonnull Store<EntityStore> store) {
        if (!Procs.listens(ProcTrigger.WOKE)) {
            if (!LAIN.isEmpty()) {
                LAIN.clear();
            }
            return;
        }
        LAIN.keySet().removeIf(ref -> !ref.isValid());
        LAST_NIGHT.keySet().removeIf(ref -> !ref.isValid());
        super.tick(dt, systemIndex, store);
    }

    @Override
    public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        try {
            ComponentType<EntityStore, PlayerSomnolence> type = somnolenceType();
            if (type == null) {
                return;
            }
            PlayerSomnolence sleep = chunk.getComponent(index, type);
            if (sleep == null) {
                return;
            }
            Ref<EntityStore> ref = chunk.getReferenceTo(index);
            PlayerSleep state = sleep.getSleepState();
            if (state instanceof PlayerSleep.Slumber) {
                Lain lain = LAIN.computeIfAbsent(ref, r -> began(store));
                LAIN.put(ref, new Lain(lain.sinceNanos(), true, lain.nightId(), true));
            } else if (state instanceof PlayerSleep.NoddingOff) {
                if (!LAIN.containsKey(ref)) {
                    warm(store, ref);
                }
                LAIN.computeIfAbsent(ref, r -> began(store));
            } else {
                Lain lain = LAIN.remove(ref);
                if (lain != null) {
                    woke(store, commandBuffer, ref, lain);
                }
            }
        } catch (Throwable t) {
            Procs.failed("a player's waking", t);
        }
    }

    /**
     * A lie-down begins: ask the Holder conditions of the live Woke procs that answer guests once, so a room check
     * that must read an absent builder's saved talent has started that read before the player wakes (the answer of a
     * first ask is no; {@link RoomBuilderPicks}).
     */
    private static void warm(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        try {
            Instant now = ConditionalStats.now(store);
            for (ProcConfig.Def def : ProcConfig.getInstance().forTrigger(ProcTrigger.WOKE)) {
                if (def.asset().guests() && def.asset().holderConditions().length > 0) {
                    Nearby.allHold(store, ref, def.asset().holderConditions(), now);
                }
            }
        } catch (Throwable t) {
            // a warm-up only; the wake asks again
        }
    }

    /** A lie-down that begins now: is it inside the world's sleeping hours, and which night is it? */
    @Nonnull
    private static Lain began(@Nonnull Store<EntityStore> store) {
        LocalDateTime now = null;
        boolean night = false;
        try {
            now = store.getResource(WorldTimeResource.getResourceType()).getGameDateTime();
            night = store.getExternalData().getWorld().getGameplayConfig().getWorldConfig().getSleepConfig()
                    .isWithinSleepHoursRange(now);
        } catch (Throwable t) {
            // no clock to read: not a night, so only a slumber the game itself ran can count
        }
        return new Lain(System.nanoTime(), night, now == null ? 0L : WakeRules.nightOf(now), false);
    }

    /** The lowest MinAmount any live Woke proc asks, else the default: the lie a night is used up by. */
    static double floorSeconds() {
        double floor = Double.MAX_VALUE;
        for (ProcConfig.Def def : ProcConfig.getInstance().forTrigger(ProcTrigger.WOKE)) {
            Double asked = def.asset().minAmount();
            floor = Math.min(floor, asked == null ? DEFAULT_LAIN_SECONDS : asked);
        }
        return floor == Double.MAX_VALUE ? DEFAULT_LAIN_SECONDS : Math.max(0.0, floor);
    }

    /** A player left their bed: fire Woke for the night when the lie counts and the night is not used up. */
    private static void woke(@Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> ref, @Nonnull Lain lain) {
        double seconds = (System.nanoTime() - lain.sinceNanos()) / 1_000_000_000.0;
        double amount = WakeRules.countedSeconds(lain.slumbered(), lain.night(), seconds, floorSeconds());
        if (amount < 0.0) {
            return;
        }
        Long last = LAST_NIGHT.get(ref);
        if (last != null && last == lain.nightId()) {
            return;
        }
        int before = Procs.ranCount();
        Procs.fire(new ProcMoment(ProcTrigger.WOKE, store, commandBuffer, ref, null, null, amount, null));
        // The night is used up only when a proc ran: a lie in the wrong room (a failed Holder check) can be tried again.
        if (Procs.ranCount() != before) {
            LAST_NIGHT.put(ref, lain.nightId());
        }
    }

    /** The game's sleep component type, or null where its beds plugin is not running. */
    @Nullable
    private static ComponentType<EntityStore, PlayerSomnolence> somnolenceType() {
        try {
            return PlayerSomnolence.getComponentType();
        } catch (Throwable t) {
            return null;
        }
    }

    /** Forget a player who left their store. */
    static void forget(@Nonnull Ref<EntityStore> ref) {
        LAIN.remove(ref);
        LAST_NIGHT.remove(ref);
    }
}
