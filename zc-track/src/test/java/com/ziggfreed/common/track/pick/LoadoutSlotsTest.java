package com.ziggfreed.common.track.pick;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.track.PickState;
import com.ziggfreed.common.track.asset.SlotRow;
import com.ziggfreed.common.track.asset.TrackAsset;

/**
 * Saved builds past {@code Loadouts.Max} open on their own row (the shared slot row a stance's slots use), each row the
 * next build in order and {@code {Track}} in its key pick standing for the track's id; a track writing no rows
 * keeps exactly 1 to {@code Max} and asks nobody anything. And {@code ziggfreedcommon:track_picks_taken}'s count: the
 * owned takes of every pick or option a pattern names, {@code *} anywhere in it.
 */
class LoadoutSlotsTest {

    private static final Predicate<String> NOBODY = id -> {
        throw new AssertionError("a track with no rows asks no key");
    };

    private static final Predicate<GateSpec> NO_GATE = spec -> {
        throw new AssertionError("a track with no rows asks no Requires");
    };

    @Test
    void aTrackWithNoRowsKeepsOneToMaxAsBefore() throws IOException {
        TrackAsset track = track("{ \"Loadouts\": { \"Max\": 2 } }");
        List<SlotRow> rows = track.loadouts().slots();
        assertEquals(null, rows, "no Slots written");
        assertEquals(List.of(1, 2), LoadoutSlots.open(2, List.of(), "Your_Track", NOBODY, NO_GATE));
        assertEquals(List.of(), LoadoutSlots.open(0, List.of(), "Your_Track", NOBODY, NO_GATE), "none kept");
        assertTrue(LoadoutSlots.isOpen(2, 2, List.of(), "Your_Track", NOBODY, NO_GATE));
        assertFalse(LoadoutSlots.isOpen(3, 2, List.of(), "Your_Track", NOBODY, NO_GATE));
        assertFalse(LoadoutSlots.isOpen(0, 2, List.of(), "Your_Track", NOBODY, NO_GATE));
    }

    @Test
    void eachRowIsTheNextBuildPastMaxAndShowsLockedOnlyWhileSomethingCanOpenIt() throws IOException {
        TrackAsset track = track("{ \"Loadouts\": { \"Max\": 1, \"Slots\": ["
                + " { \"Id\": \"Shelf\", \"Pick\": \"Shelf_Key_{Track}\", \"HintKey\": \"your.build.shelf.hint\" },"
                + " { \"Id\": \"Prestige\", \"Pick\": \"Prestige_Key_{Track}\" },"
                + " { \"Id\": \"Late\", \"Requires\": { \"Factors\": [ { \"Factor\": \"ziggfreedcommon:track_level\","
                + " \"Param\": \"Your_Track\", \"Min\": 50 } ] } } ] } }");
        List<SlotRow> rows = track.loadouts().slots();
        assertEquals("shelf_key_mining", rows.get(0).pick("Mining"), "{Track} is the track's id");
        assertEquals("shelf_key_{track}", rows.get(0).pick(), "with no track, the key as written");
        assertEquals("your.build.shelf.hint", rows.get(0).hintKey(), "a row's HintKey as written");
        assertEquals(null, rows.get(1).hintKey(), "none written");

        Predicate<String> prestige = "prestige_key_mining"::equals;
        assertEquals(List.of(1), LoadoutSlots.open(1, rows, "Mining", id -> false, spec -> false));
        assertEquals(List.of(1, 3), LoadoutSlots.open(1, rows, "Mining", prestige, spec -> false),
                "the rows number the builds past Max in their order, whichever opens first");
        assertEquals(List.of(1, 2, 3, 4), LoadoutSlots.open(1, rows, "Mining", id -> true, spec -> true));
        assertEquals(List.of(1, 4), LoadoutSlots.open(1, rows, "Woodcutting", "shelf_key_mining"::equals,
                spec -> true), "another track's key is another pick; a row's Requires opens it");
        assertEquals(List.of(1, 2, 4), LoadoutSlots.open(2, rows, "Mining", prestige, spec -> false),
                "Max is the one number: with 2 every row moves up one");
        assertTrue(LoadoutSlots.isOpen(3, 1, rows, "Mining", prestige, spec -> false));
        assertFalse(LoadoutSlots.isOpen(2, 1, rows, "Mining", prestige, spec -> false), "closed without its key");
        assertFalse(LoadoutSlots.isOpen(5, 1, rows, "Mining", id -> true, spec -> true), "no row numbers it");

        List<LoadoutSlots.Closed> all = LoadoutSlots.closed(1, rows, "Mining", id -> false, spec -> false,
                row -> true);
        assertEquals(List.of(2, 3, 4), all.stream().map(LoadoutSlots.Closed::slot).toList());
        assertEquals("your.build.shelf.hint", all.get(0).row().hintKey(), "each closed build carries its row");
        Predicate<SlotRow> noPrestigeSold = row -> !"prestige_key_mining".equals(row.pick("Mining"));
        assertEquals(List.of(2, 4), LoadoutSlots.closed(1, rows, "Mining", id -> false, spec -> false, noPrestigeSold)
                .stream().map(LoadoutSlots.Closed::slot).toList(),
                "a build nothing on the server can open is never shown locked");
        assertEquals(List.of(3, 4), LoadoutSlots.closed(1, rows, "Mining", "shelf_key_mining"::equals,
                spec -> false, row -> true).stream().map(LoadoutSlots.Closed::slot).toList(),
                "an open build is not closed");

        // What a line naming the build a key opens reads: the number of the row naming that key, on that track.
        assertEquals(List.of(2), LoadoutSlots.openedBy(1, rows, "Mining", "SHELF_KEY_MINING"), "any case");
        assertEquals(List.of(3), LoadoutSlots.openedBy(2, rows, "Mining", "Shelf_Key_Mining"), "it follows Max");
        assertEquals(List.of(), LoadoutSlots.openedBy(1, rows, "Mining", "Shelf_Key_Woodcutting"), "another track's");
        assertEquals(List.of(), LoadoutSlots.closed(2, List.of(), "Mining", NOBODY, NO_GATE, row -> {
            throw new AssertionError("a track with no rows asks nothing");
        }), "a track with no rows has nothing closed and asks nobody");
    }

    @Test
    void picksTakenSumsTheOwnedTakesOfEveryIdAPatternNames() {
        PickState state = PickState.EMPTY.withTakes("Your_Swords_Eternal", 3).withTakes("Your_Fire_Eternal", 2)
                .withTakes("Your_Swords_Honed_II", 1).withTakes("Your_Eternal_Flair", 1)
                .withChoice(PickState.slotKey("Your_Choice", "g", 2), List.of("Your_Option_Eternal"));
        assertEquals(3 + 2 + 1, TrackPicks.takenMatching(state, "Your_*_Eternal"),
                "every id the pattern names, a choice's option included");
        assertEquals(1, TrackPicks.takenMatching(state, "YOUR_*_HONED_II"), "any case");
        assertEquals(1, TrackPicks.takenMatching(state, "Your_Choice"), "a choice's own id counts its slots");
        assertEquals(3, TrackPicks.takenMatching(state, "Your_Swords_Eternal"), "a pattern with no star is one id");
        assertEquals(0, TrackPicks.takenMatching(state, "Nobody_*"));
        assertEquals(0, TrackPicks.takenMatching(state, " "), "a blank pattern counts nothing");
    }

    private static TrackAsset track(String json) throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(TrackAsset.class, "Your_Track", null);
        return TrackAsset.CODEC.decodeJsonAsset(RawJsonReader.fromJsonString(json), new AssetExtraInfo<>(data));
    }
}
