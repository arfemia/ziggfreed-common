package com.ziggfreed.common.objectives.producer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.progress.ObjectiveDef;
import com.ziggfreed.common.progress.ObjectiveIndex;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.track.TrackObjectives;
import com.ziggfreed.common.track.event.ZigTrackPicksChangedEvent;
import com.ziggfreed.common.track.pick.PickService;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * Turns the picks a player owns into quest and achievement progress: {@code TRACK_PICKS}, value-based
 * ({@link TrackObjectives} is the contract), Target a pick id pattern, Amount the takes the player owns on every track
 * of every pick or option whose id matches it, read through {@link PickService#takenMatching}, the one count the
 * {@code ziggfreedcommon:track_picks_taken} requirement reads too.
 *
 * <p>A pattern is the step's own (any pack names its own), so the moments follow the steps: one per distinct pattern
 * the shared engines' indexes hold for the kind (quests and achievements, a step's {@code Target} and each
 * {@code Targets} entry; a step naming none reads every take, {@link TrackObjectives#PICKS_ALL}), its Target the
 * pattern as written, so a step matches its own pattern whatever its match mode, as the reach-location producer fires
 * a place's authored string. Restated whenever the player's picks change ({@code ZigTrackPicksChangedEvent}: a pick
 * bought or taught, a choice, an undo, a respec, a build swap, a prestige) and once for every pattern at each ready
 * (a login or a world change), so a step accepted after the picks were owned settles at the next of either, and a
 * restatement changes nothing: a respec that lowered a count moves no step back. With no step of the kind anywhere it
 * costs one look at each index.
 *
 * <p>An EVENT-BUS listener like {@link ZigTrackProducer}. The count is read at once, where the event fires on the
 * player's own thread, after the record was kept; only the dispatch waits: a pick can change inside a reward payout
 * (the {@code Pick} reward kind's Collect), so every moment goes out DEFERRED onto the player's world thread
 * ({@link PlayerMomentDispatch#fireDeferred}) and reaches the steps once the payout has settled. A step whose own
 * pattern sits inside another step's (a step on {@code Eternal} beside one on {@code Your_*_Eternal}) writes
 * {@code "MatchMode": "EXACT"}, since a moment's Target is matched as every target is.
 */
@Internal
public final class ZigTrackPicksProducer {

    private static final String LABEL = "track picks";

    /** The last pair of indexes read, and the patterns they held. */
    @Nullable
    private static volatile Patterns lastRead;

    private ZigTrackPicksProducer() {
    }

    /** Listen for pick changes and readies on the shared bus. Registration only, from {@code ProgressionDefaults}. */
    public static void install(@Nonnull PluginBase plugin) {
        plugin.getEventRegistry().registerGlobal(ZigTrackPicksChangedEvent.class, ZigTrackPicksProducer::onChanged);
        plugin.getEventRegistry().registerGlobal(PlayerReadyEvent.class, ZigTrackPicksProducer::onPlayerReady);
    }

    /** Guarded whole: a producer that throws would take the change's other listeners down with it. */
    static void onChanged(@Nonnull ZigTrackPicksChangedEvent event) {
        try {
            restate(event.playerId());
        } catch (Throwable t) {
            SafeLog.warn("[progression] track picks progress failed", t);
        }
    }

    /** At a ready: restate every pattern, on a later world task once the player is in. */
    static void onPlayerReady(@Nonnull PlayerReadyEvent event) {
        try {
            Player player = event.getPlayer();
            Ref<EntityStore> ref = event.getPlayerRef();
            World world = player == null ? null : player.getWorld();
            if (world == null || ref == null) {
                return;
            }
            world.execute(() -> restateAt(ref));
        } catch (Throwable t) {
            SafeLog.warn("[progression] the login track picks progress could not be queued: " + t.getMessage());
        }
    }

    private static void restateAt(@Nonnull Ref<EntityStore> ref) {
        try {
            if (!ref.isValid()) {
                return;
            }
            PlayerRef player = ref.getStore().getComponent(ref, PlayerRef.getComponentType());
            UUID playerId = player == null ? null : player.getUuid();
            if (playerId != null) {
                restate(playerId);
            }
        } catch (Throwable t) {
            SafeLog.warn("[progression] the login track picks progress failed: " + t.getMessage());
        }
    }

    /** One moment per pattern the loaded steps name, each at the player's count now. Its player's world thread. */
    private static void restate(@Nonnull UUID playerId) {
        for (String pattern : patterns()) {
            long owned = PickService.takenMatching(playerId, pattern);
            PlayerMomentDispatch.fireDeferred(LABEL, playerId, TrackObjectives.PICKS, pattern, null, owned, null);
        }
    }

    /**
     * The distinct patterns the kind's steps name, quests first, read off the shared engines' indexes and kept until
     * either is replaced (an index is immutable and swapped whole on a content change). Empty before the shared runtime
     * is built (a player's ready builds it).
     */
    @Nonnull
    private static List<String> patterns() {
        if (!ProgressionRuntime.isBuilt()) {
            return List.of();
        }
        ObjectiveIndex quests = ProgressionRuntime.quests().index();
        ObjectiveIndex achievements = ProgressionRuntime.achievements().index();
        Patterns held = lastRead;
        if (held != null && held.quests() == quests && held.achievements() == achievements) {
            return held.list();
        }
        List<ObjectiveDef> steps = new ArrayList<>();
        quests.forKind(TrackObjectives.PICKS).forEach(entry -> steps.add(entry.objective()));
        achievements.forKind(TrackObjectives.PICKS).forEach(entry -> steps.add(entry.objective()));
        Patterns read = new Patterns(quests, achievements, patternsOf(steps));
        lastRead = read;
        return read.list();
    }

    /**
     * The distinct patterns {@code steps} name (pure): each step's {@code Target} and every {@code Targets} entry as
     * written, compared without regard to case, and {@link TrackObjectives#PICKS_ALL} for a step naming none.
     */
    @Nonnull
    static List<String> patternsOf(@Nonnull Collection<ObjectiveDef> steps) {
        Map<String, String> distinct = new LinkedHashMap<>();
        for (ObjectiveDef step : steps) {
            if (!step.hasTarget()) {
                add(distinct, TrackObjectives.PICKS_ALL);
                continue;
            }
            add(distinct, step.target());
            for (String target : step.targets()) {
                add(distinct, target);
            }
        }
        return List.copyOf(distinct.values());
    }

    private static void add(@Nonnull Map<String, String> distinct, @Nullable String pattern) {
        if (pattern != null && !pattern.isBlank()) {
            distinct.putIfAbsent(pattern.trim().toLowerCase(Locale.ROOT), pattern.trim());
        }
    }

    /** The patterns read off one pair of indexes. */
    private record Patterns(@Nonnull ObjectiveIndex quests, @Nonnull ObjectiveIndex achievements,
            @Nonnull List<String> list) {
    }
}
