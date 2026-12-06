package com.ziggfreed.common.track.tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.curve.CurveTable;
import com.ziggfreed.common.track.pick.PickService;
import com.ziggfreed.common.track.pick.PickService.Status;
import com.ziggfreed.common.track.pick.TrackPickAsset;
import com.ziggfreed.common.track.pick.TrackTree;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.Pill;
import com.ziggfreed.common.ui.kit.Plate;
import com.ziggfreed.common.ui.kit.Stat;
import com.ziggfreed.common.ui.kit.StripCell;

/**
 * What a stretch of levels gave, read from fixture tracks with no server ({@link LevelEvents}, the one reading the Road
 * and a level-up notice share): a level's point, the talents it opens, a Claim it parked and a trainer's pick it made
 * ready, and the plan's next take; several levels at once pay each point once; a climb started again under a kept
 * build gives nothing it gave before; and a tile's strip is the ten levels the climb stands in.
 */
class LevelEventsTest {

    /** Every name the lookup gives, by pick id, so a test asks for the very Message the reading carries. */
    private final Map<String, Message> names = new HashMap<>();

    private final TrackPageRead.Lookup lookup = new TrackPageRead.Lookup() {
        @Nullable
        @Override
        public TrackPickAsset asset(@Nonnull String pickId) {
            return null;
        }

        @Nonnull
        @Override
        public Message pickName(@Nonnull String pickId) {
            return names.computeIfAbsent(pickId, Message::raw);
        }

        @Nullable
        @Override
        public Message description(@Nonnull String pickId) {
            return null;
        }

        @Nonnull
        @Override
        public Message branchName(@Nonnull TrackAsset track, @Nonnull String branch) {
            return Message.raw(branch);
        }

        @Nullable
        @Override
        public Message trainerName(@Nonnull String placement) {
            return Message.raw(placement);
        }

        @Nonnull
        @Override
        public Message trackName(@Nullable String trackId) {
            return Message.raw(String.valueOf(trackId));
        }

        @Nonnull
        @Override
        public List<DetailLine> priceLines(@Nonnull String pickId, int taken) {
            return List.of();
        }

        @Override
        public boolean free(@Nonnull String pickId, int taken) {
            return true;
        }

        @Nullable
        @Override
        public Plate.Layers plate(@Nonnull TrackAsset track) {
            return null;
        }

        @Nullable
        @Override
        public Stat pointsFigure(@Nonnull TrackAsset track, int spent) {
            return null;
        }

        @Nullable
        @Override
        public Pill badge(int prestige) {
            return null;
        }
    };

    @Test
    void aLevelGivesItsPointItsTalentsItsWaitingClaimItsTrainerPickAndThePlansNext() throws IOException {
        TrackPageRead read = read(30, 30, 30, List.of(cache(30, TrackPageRead.UnlockState.WAITING),
                cache(40, TrackPageRead.UnlockState.AHEAD)), List.of("flow"));
        LevelEvents.Gave gave = LevelEvents.of(read, lookup).gave(29, 30);
        assertEquals(1, gave.points(), "level 30 pays one talent point");
        assertEquals(1, gave.opens().size());
        assertSame(names.get("vanguard"), gave.opens().get(0), "the talent opening at 30, by name");
        assertEquals(1, gave.unlocks().size(), "the cache reached at 30 waits");
        assertTrue(gave.unlocks().get(0).waiting());
        assertEquals(1, gave.trainers().size(), "the trainer's pick opening at 30 is ready to learn");
        assertSame(names.get("flow"), gave.planNext(), "the plan's next take");
        assertEquals(29, gave.pointsLeft(), "every earned point still waits in the fixture");
    }

    @Test
    void severalLevelsAtOnceSayEachPointOnce() throws IOException {
        TrackPageRead read = read(43, 43, 43, List.of(), List.of());
        LevelEvents.Gave gave = LevelEvents.of(read, lookup).gave(40, 43);
        assertEquals(3, gave.points(), "levels 41, 42 and 43 each pay one");
        assertTrue(gave.opens().isEmpty());
        assertNull(gave.planNext(), "no plan, no next take");
        assertEquals(1, LevelEvents.of(read(2, 2, 2, List.of(), List.of()), lookup).gave(0, 2).points(),
                "the first level pays none, the second one");
    }

    @Test
    void aClimbStartedAgainUnderAKeptBuildGivesNothingItGaveBefore() throws IOException {
        TrackPageRead read = read(30, 60, 60, List.of(cache(30, TrackPageRead.UnlockState.WAITING)), List.of());
        LevelEvents.Gave gave = LevelEvents.of(read, lookup).gave(29, 30);
        assertEquals(0, gave.points(), "the kept build holds level 30's point already");
        assertTrue(gave.opens().isEmpty(), "and its talents are open already");
        assertTrue(gave.trainers().isEmpty());
        assertTrue(gave.unlocks().isEmpty(), "an unlock pays once against the best level");
        assertTrue(gave.isEmpty());
    }

    @Test
    void aTilesStripIsTheTenLevelsTheClimbStandsIn() throws IOException {
        TrackPageRead read = read(52, 52, 52, List.of(cache(55, TrackPageRead.UnlockState.AHEAD),
                cache(50, TrackPageRead.UnlockState.WAITING)), List.of());
        LevelEvents events = LevelEvents.of(read, lookup);
        List<StripCell> strip = events.decade();
        assertEquals(10, strip.size());
        assertEquals(51, events.decadeFrom());
        assertEquals(StripCell.Kind.HERE_WAITING, strip.get(1).kind(), "52 is here, its point waiting");
        assertEquals(StripCell.Kind.AHEAD, strip.get(2).kind(), "53 is ahead");
        assertEquals(55, events.nextUnlockLevel(), "the next cache");
        assertEquals(1, events.unlocksWaiting(), "the cache at 50 waits");
        assertEquals(0, events.nextOpensLevel(), "the tree's only opening, at 30, is behind");
        assertEquals(2, events.unlocks().size());
        assertEquals(50, events.unlocks().get(0).level(), "lowest first");
    }

    // ==================== helpers ====================

    /** A climb at {@code level}, picks open to {@code pickLevel}, best {@code best}, every point earned still waiting. */
    @Nonnull
    private TrackPageRead read(int level, int pickLevel, int best, @Nonnull List<TrackPageRead.UnlockStep> unlocks,
            @Nonnull List<String> plan) throws IOException {
        TrackDef def = def();
        TrackTree.Node vanguard = new TrackTree.Node("vanguard", "first", 0, 30, 0, 1, 1, null, List.of(), List.of(),
                List.of(), Status.DONE, List.of());
        TrackTree.View tree = new TrackTree.View(def, level, pickLevel - 1, 0, pickLevel - 1,
                List.of(new TrackTree.Branch("first", 0, List.of(new TrackTree.Row(1, 0, 0, List.of(vanguard))))));
        List<TrackPageRead.TrainerStep> trainers = List.of(
                new TrackPageRead.TrainerStep("rally", 30, false, List.of("trainer")));
        return new TrackPageRead(def, tree, level, pickLevel, best, 0L, 0, pickLevel - 1, 0, pickLevel - 1,
                List.of(), unlocks, trainers, false, false, 0, null, plan, 0, PickService.Loadouts.none(def.id()));
    }

    @Nonnull
    private static TrackPageRead.UnlockStep cache(int level, @Nonnull TrackPageRead.UnlockState state) {
        return new TrackPageRead.UnlockStep("cache", level, "sample:cache:" + level, state, List.of());
    }

    @Nonnull
    private static TrackDef def() throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(TrackAsset.class, "Sample", null);
        TrackAsset asset = TrackAsset.CODEC.decodeJsonAsset(RawJsonReader.fromJsonString(
                "{ \"Cap\": 100, \"Points\": { \"PerLevel\": 1 } }"), new AssetExtraInfo<>(data));
        return new TrackDef(asset, CurveTable.build(List.of(CurveTable.Piece.hybrid(10, 2, 100)), 0, List.of()));
    }
}
