package com.ziggfreed.common.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.track.fusion.HeldFusions;
import com.ziggfreed.common.track.stance.HeldStances;

/**
 * The per-player record of climbs, read back through the engine codec a restart reads it with: every leaf of
 * every key (a reserved namespace and run included, and the picks made on a climb) survives, a climb with nothing on
 * record is not saved, a key reads in any case, and a save written with fewer leaves reads the rest as nothing on
 * record.
 */
class TrackComponentCodecTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000042");

    @Test
    void everyClimbRoundTripsThroughTheEngineCodec() throws IOException {
        TrackKey mining = TrackKey.player(PLAYER, "Your_Mining");
        TrackKey seasonal = new TrackKey(TrackKey.Subject.player(PLAYER), "Your_Ruleset", "Your_Mining",
                "Your_Event@2026");
        TrackRecord climbed = new TrackRecord(123_456_789_012L, 0.375, 150, 2,
                Map.of("at_25_50_75", 25, "every_15", 0, "your_cache", 100));
        TrackRecord lost = new TrackRecord(-500L, 0.0, 3, 0, Map.of());
        TrackKey swords = TrackKey.player(PLAYER, "Your_Swords");
        TrackRecord picked = new TrackRecord(9_000L, 0.0, 12, 1, Map.of()).withPicks(new PickState(
                Map.of("your_swords_lines/lines/2", List.of("Your_Edge"),
                        "your_swords_lines/lines/3", List.of("your_keen", "your_edge")),
                Map.of("Your_Whirlwind", 2),
                Map.of("your_swords_lines/lines/4", List.of("your_precision"))));
        TrackComponent record = new TrackComponent();
        record.put(mining, climbed);
        record.put(seasonal, lost);
        record.put(swords, picked);
        record.put(TrackKey.player(PLAYER, "Your_Untouched"), TrackRecord.EMPTY);

        ExtraInfo info = new ExtraInfo();
        TrackComponent restarted = TrackComponent.CODEC.decode(TrackComponent.CODEC.encode(record, info), info);
        assertEquals(climbed, restarted.get(mining), "the value, its fraction, the best, the prestige and the marks");
        assertEquals(lost, restarted.get(seasonal), "a namespaced, seasonal climb is its own entry");
        assertEquals(picked, restarted.get(swords), "the picks made, the takes and what a prestige put aside");
        assertEquals(List.of("your_keen", "your_edge"), restarted.get(swords).picks()
                .chosen("your_swords_lines/lines/3"), "a slot's options keep the order they were chosen in");
        assertEquals(3, restarted.size(), "a climb with nothing on record is not saved");
        assertEquals(climbed, restarted.get(TrackKey.player(PLAYER, "YOUR_MINING")), "a key reads in any case");
        assertEquals(List.of("your_mining", "your_swords"), restarted.defaultTracks());

        TrackComponent fewer = TrackComponent.CODEC.decodeJson(RawJsonReader.fromJsonString(
                "{\"Tracks\": [ { \"Track\": \"Your_Mining\", \"Value\": 10 } ]}"), new ExtraInfo());
        assertEquals(new TrackRecord(10L, 0.0, 0, 0, Map.of()), fewer.get(mining),
                "a leaf the save does not carry reads as nothing on record");

        TrackComponent before = TrackComponent.CODEC.decodeJson(RawJsonReader.fromJsonString("{}"), new ExtraInfo());
        assertEquals(TrackRecord.EMPTY, before.get(mining), "a player saved before the record existed holds nothing");
    }

    /**
     * The one {@code Build} leaf: the order every take was made in, the takes a Remember prestige put aside in order,
     * the saved builds and the build in use all survive a restart, and the leaf reads back from its written shape (a
     * take's count read off the order, a slot's options a string array).
     */
    @Test
    void savedBuildsAndTakeOrderRoundTrip() throws IOException {
        TrackKey swords = TrackKey.player(PLAYER, "Your_Swords");
        PickState.Loadout fencer = new PickState.Loadout(Map.of("your_swords_lines/lines/2", List.of("your_edge")),
                List.of("Your_Keen_Edge", "Your_Keen_Edge", "Your_Flow"));
        PickState state = PickState.EMPTY
                .withTakes("Your_Planted", 1)
                .withTakes("Your_Keen_Edge", 2)
                .withTakes("Your_Planted", 1)
                .withRememberedTakes(List.of("Your_Reaper", "Your_Whirl", "Your_Reaper"))
                .withLoadout(1, fencer)
                .withLoadout(2, new PickState.Loadout(Map.of(), List.of("Your_Planted")))
                .withActiveLoadout(1);
        TrackRecord built = new TrackRecord(9_000L, 0.0, 30, 0, Map.of()).withPicks(state);
        TrackComponent record = new TrackComponent();
        record.put(swords, built);

        ExtraInfo info = new ExtraInfo();
        TrackRecord restarted = TrackComponent.CODEC.decode(TrackComponent.CODEC.encode(record, info), info)
                .get(swords);
        assertEquals(built, restarted, "the takes in order, what a prestige put aside, the builds and the one in use");
        assertEquals(List.of("your_planted", "your_keen_edge", "your_keen_edge", "your_planted"),
                restarted.picks().order(), "every take keeps the order it was made in");
        assertEquals(List.of("your_reaper", "your_whirl", "your_reaper"), restarted.picks().rememberedTakes());
        assertEquals(List.of("your_keen_edge", "your_keen_edge", "your_flow"), restarted.picks().loadout(1).takes(),
                "a saved build keeps its takes in order");
        assertEquals(1, restarted.picks().activeLoadout());

        TrackComponent written = TrackComponent.CODEC.decodeJson(RawJsonReader.fromJsonString(
                "{\"Tracks\": [ { \"Track\": \"Your_Swords\", \"Build\": {"
                        + " \"Choices\": { \"your_swords_lines/lines/2\": [ \"Your_Keen\", \"Your_Edge\" ] },"
                        + " \"Order\": [ \"Your_B\", \"your_swords_lines/lines/2\", \"Your_A\", \"Your_B\" ],"
                        + " \"Remembered\": { \"Takes\": [ \"Your_C\" ] },"
                        + " \"Loadouts\": [ { \"Slot\": 2, \"Order\": [ \"Your_A\" ] } ], \"Active\": 2 } } ]}"),
                new ExtraInfo());
        PickState read = written.get(swords).picks();
        assertEquals(2, read.takesOf("your_b"), "a take's count is read off the order");
        assertEquals(HeldStances.EMPTY, written.stances(), "a save from before stances holds none");
        assertEquals(List.of("your_b", "your_swords_lines/lines/2", "your_a", "your_b"), read.order());
        assertEquals(List.of("your_keen", "your_edge"), read.chosen("your_swords_lines/lines/2"));
        assertEquals(List.of("your_c"), read.rememberedTakes());
        assertEquals(List.of("your_a"), read.loadout(2).takes());
        assertEquals(2, read.activeLoadout());
    }

    /**
     * The player's plan per saved build (the {@code Build} leaf's {@code Plans}, slot 0 while no build is in use)
     * survives a restart in order, a pick once per rank, and reads back from its written shape; the plan read is the
     * build in use's, its places met by the takes made left out.
     */
    @Test
    void plansRoundTripPerBuild() throws IOException {
        TrackKey swords = TrackKey.player(PLAYER, "Your_Swords");
        PickState state = PickState.EMPTY
                .withTakes("Your_Keen_Edge", 1)
                .withPlanAt(0, List.of("Your_Flow"))
                .withPlanAt(1, List.of("Your_Keen_Edge", "Your_Keen_Edge", "Your_Lunge"))
                .withActiveLoadout(1);
        TrackRecord built = new TrackRecord(9_000L, 0.0, 30, 0, Map.of()).withPicks(state);
        TrackComponent record = new TrackComponent();
        record.put(swords, built);

        ExtraInfo info = new ExtraInfo();
        PickState restarted = TrackComponent.CODEC.decode(TrackComponent.CODEC.encode(record, info), info).get(swords)
                .picks();
        assertEquals(state, restarted, "every build's plan, in order");
        assertEquals(List.of("your_keen_edge", "your_keen_edge", "your_lunge"), restarted.plan(),
                "the plan read is the build in use's");
        assertEquals(List.of("your_keen_edge", "your_lunge"), restarted.planLeft(),
                "the first rank of Keen Edge is taken, so its place is met");
        assertEquals(List.of("your_flow"), restarted.withActiveLoadout(0).plan(), "no build in use: slot 0's plan");
        assertEquals(List.of("your_a", "your_a", "your_a"), PickState.planWith(List.of(), "Your_A", 2),
                "a place names its rank: two taken, the third planned after the two met");
        assertEquals(List.of("your_b"), PickState.planWithout(List.of("your_a", "your_b", "your_a"), "YOUR_A"));

        TrackComponent written = TrackComponent.CODEC.decodeJson(RawJsonReader.fromJsonString(
                "{\"Tracks\": [ { \"Track\": \"Your_Swords\", \"Build\": {"
                        + " \"Plans\": [ { \"Slot\": 0, \"Picks\": [ \"Your_A\", \"Your_B\", \"Your_A\" ] } ] } } ]}"),
                new ExtraInfo());
        assertEquals(List.of("your_a", "your_b", "your_a"), written.get(swords).picks().plan());
    }

    /**
     * When a gain last raised a climb's level, the entry's own {@code Reached} leaf ({@code Level}, {@code At}): it
     * survives a restart, reads back from its written shape, answers only for its own level, and a climb with none
     * writes no leaf, so a save from before it reads as nothing reached.
     */
    @Test
    void theLevelAGainReachedAndWhenRoundTrip() throws IOException {
        TrackKey swords = TrackKey.player(PLAYER, "Your_Swords");
        long at = 1_764_000_000_000L;
        TrackRecord reached = new TrackRecord(9_000L, 0.0, 30, 0, Map.of())
                .withReached(new TrackRecord.Reached(30, at));
        TrackComponent record = new TrackComponent();
        record.put(swords, reached);
        ExtraInfo info = new ExtraInfo();
        TrackRecord restarted = TrackComponent.CODEC.decode(TrackComponent.CODEC.encode(record, info), info)
                .get(swords);
        assertEquals(reached, restarted, "the level and the time it was reached");
        assertEquals(at, restarted.reached().at(30));
        assertEquals(0L, restarted.reached().at(31), "another level reads no time");
        assertEquals(reached.reached(), reached.withValue(9_500L, 0.0).withBest(31).reached(),
                "every other change to the climb carries it");

        TrackComponent written = TrackComponent.CODEC.decodeJson(RawJsonReader.fromJsonString(
                "{\"Tracks\": [ { \"Track\": \"Your_Swords\", \"Value\": 10, \"Reached\": { \"Level\": 3, \"At\": 5 } } ]}"),
                new ExtraInfo());
        assertEquals(new TrackRecord.Reached(3, 5L), written.get(swords).reached());

        TrackComponent plain = new TrackComponent();
        plain.put(swords, new TrackRecord(9_000L, 0.0, 30, 0, Map.of()));
        String saved = String.valueOf(TrackComponent.CODEC.encode(plain, new ExtraInfo()));
        assertTrue(!saved.contains("Reached"), "a climb no gain raised writes no leaf: " + saved);
        TrackComponent older = TrackComponent.CODEC.decodeJson(RawJsonReader.fromJsonString(
                "{\"Tracks\": [ { \"Track\": \"Your_Swords\", \"Value\": 10 } ]}"), new ExtraInfo());
        assertTrue(older.get(swords).reached().isNone(), "a save from before the leaf reads as nothing reached");
    }

    /**
     * The faces held in stances, the record's own {@code Stances} leaf beside the climbs: each row survives a restart,
     * reads back from its written shape in any case, a row missing a part is left out, and the climbs beside it are
     * untouched. The record's {@code Version} stays, so an older build reads the save and drops only this leaf.
     */
    @Test
    void heldStancesRoundTripBesideTheClimbs() throws IOException {
        TrackKey track = TrackKey.player(PLAYER, "Your_Track");
        TrackRecord climbed = new TrackRecord(9_000L, 0.0, 30, 0, Map.of()).withPicks(PickState.EMPTY
                .withTakes("Your_Blade_Face", 1));
        HeldStances held = HeldStances.EMPTY.with("Your_Stance", "I", "Your_Blade_Face")
                .with("Your_Stance", "II", "Your_Flame_Face");
        TrackComponent record = new TrackComponent();
        record.put(track, climbed);
        record.stances(held);

        ExtraInfo info = new ExtraInfo();
        TrackComponent restarted = TrackComponent.CODEC.decode(TrackComponent.CODEC.encode(record, info), info);
        assertEquals(held, restarted.stances(), "every held face, in its stance and slot");
        assertEquals(climbed, restarted.get(track), "the climbs beside it untouched");
        assertEquals(1, TrackComponent.VERSION, "a bump would make an older build refuse the whole record");

        TrackComponent written = TrackComponent.CODEC.decodeJson(RawJsonReader.fromJsonString(
                "{\"Stances\": [ { \"Stance\": \"Your_Stance\", \"Slot\": \"II\", \"Face\": \"Your_Flame_Face\" },"
                        + " { \"Stance\": \"Your_Stance\", \"Slot\": \"III\" } ]}"), new ExtraInfo());
        assertEquals(List.of(new HeldStances.Held("your_stance", "ii", "your_flame_face")), written.stances().rows(),
                "read in any case; a row missing its face is left out");
    }

    /**
     * What a player keeps in their fusion slots, the record's own {@code Fusions} leaf beside the climbs: each slot's
     * two parts survive a restart in cast order, read back in any case, a row without its slot or with other than two
     * parts is left out, a save from before it holds none, and the climbs beside it are untouched. A new leaf of this
     * record, never of a consumer's older record, so a rollback to a build that knows no Track record keeps it whole.
     */
    @Test
    void fusionSlotsRoundTripBesideTheClimbs() throws IOException {
        TrackKey track = TrackKey.player(PLAYER, "Your_Track");
        TrackRecord climbed = new TrackRecord(9_000L, 0.0, 101, 1, Map.of());
        HeldFusions held = HeldFusions.EMPTY.with("Your_Track/1", "Your_Leap", "Your_Strike")
                .with("Your_Track/2", "Your_Bolt", "Your_Ball");
        TrackComponent record = new TrackComponent();
        record.put(track, climbed);
        record.fusions(held);

        ExtraInfo info = new ExtraInfo();
        TrackComponent restarted = TrackComponent.CODEC.decode(TrackComponent.CODEC.encode(record, info), info);
        assertEquals(held, restarted.fusions(), "every slot's two parts, in cast order");
        assertEquals(new HeldFusions.Held("your_track/1", "your_leap", "your_strike"),
                restarted.fusions().in("YOUR_TRACK/1"), "a slot reads in any case");
        assertEquals(climbed, restarted.get(track), "the climbs beside it untouched");

        TrackComponent written = TrackComponent.CODEC.decodeJson(RawJsonReader.fromJsonString(
                "{\"Fusions\": [ { \"Slot\": \"Your_Track/1\", \"Parts\": [ \"Your_Leap\", \"Your_Strike\" ] },"
                        + " { \"Slot\": \"Your_Track/2\", \"Parts\": [ \"Your_Bolt\" ] },"
                        + " { \"Parts\": [ \"Your_A\", \"Your_B\" ] } ]}"), new ExtraInfo());
        assertEquals(List.of(new HeldFusions.Held("your_track/1", "your_leap", "your_strike")),
                written.fusions().rows(), "a row with one part or no slot is left out");
        assertEquals(HeldFusions.EMPTY, TrackComponent.CODEC.decodeJson(RawJsonReader.fromJsonString("{}"),
                new ExtraInfo()).fusions(), "a save from before fusions holds none");
        assertEquals(HeldFusions.EMPTY, held.without("your_track/1").without("Your_Track/2"),
                "emptying every slot leaves nothing to save");
    }

    /**
     * A consumer's key bound to a fusion slot ({@code FusionKeys}: the key's id to the slot's {@code <track>/<n>}),
     * the one saved form of a key bound to a fusion (R1253): it survives a restart beside the slots, read in either
     * leaf order, in any case; a key bound to a slot holding nothing is saved alone; a save from before it binds no
     * key; a blank key or slot is left out. A leaf of this record, so a rollback to a build that knows no Track record
     * keeps it whole, and a consumer's own older record never holds it.
     */
    @Test
    void fusionKeysRoundTripBesideTheSlots() throws IOException {
        HeldFusions held = HeldFusions.EMPTY.with("Your_Track/1", "Your_Leap", "Your_Strike")
                .withKey("Your_Mod:Key_1", "Your_Track/1").withKey("your_mod:key_3", "Your_Track/2");
        TrackComponent record = new TrackComponent();
        record.fusions(held);

        ExtraInfo info = new ExtraInfo();
        TrackComponent restarted = TrackComponent.CODEC.decode(TrackComponent.CODEC.encode(record, info), info);
        assertEquals(held, restarted.fusions(), "the slots and the keys bound to them");
        assertEquals("your_track/1", restarted.fusions().keyed("YOUR_MOD:KEY_1"), "a key reads in any case");
        assertEquals("your_track/2", restarted.fusions().keyed("your_mod:key_3"),
                "a key bound to a slot holding nothing is kept");

        HeldFusions keysAlone = HeldFusions.EMPTY.withKey("your_mod:key_2", "your_track/1");
        TrackComponent alone = new TrackComponent();
        alone.fusions(keysAlone);
        assertEquals(keysAlone, TrackComponent.CODEC.decode(TrackComponent.CODEC.encode(alone, info), info).fusions(),
                "a key with nothing fused anywhere is saved alone");

        TrackComponent keysFirst = TrackComponent.CODEC.decodeJson(RawJsonReader.fromJsonString(
                "{\"FusionKeys\": { \"Your_Mod:Key_1\": \"Your_Track/1\", \"Your_Mod:Key_2\": \"\" },"
                        + " \"Fusions\": [ { \"Slot\": \"Your_Track/1\", \"Parts\": [ \"Your_Leap\", \"Your_Strike\" ] } ]}"),
                new ExtraInfo());
        assertEquals(Map.of("your_mod:key_1", "your_track/1"), keysFirst.fusions().keys(),
                "read before the slots, a key stays; a key naming no slot is left out");
        assertEquals(new HeldFusions.Held("your_track/1", "your_leap", "your_strike"),
                keysFirst.fusions().in("your_track/1"), "and the slots read after it keep the key");
        assertEquals(Map.of(), TrackComponent.CODEC.decodeJson(RawJsonReader.fromJsonString(
                "{\"Fusions\": [ { \"Slot\": \"Your_Track/1\", \"Parts\": [ \"A\", \"B\" ] } ]}"),
                new ExtraInfo()).fusions().keys(), "a save from before keys binds none");
    }

    /**
     * A saved counter's stacks ({@code Counters}, the leaf appended after {@code FusionKeys}): each counter's stacks and
     * when they last changed survive a restart beside the climbs and the fusions, an id reads in any case, a counter
     * holding none is not saved, and a save from before the leaf (or one with a row missing its stacks) keeps none.
     */
    @Test
    void savedCountersRoundTripBesideTheRest() throws IOException {
        TrackKey mining = TrackKey.player(PLAYER, "Your_Mining");
        TrackRecord climbed = new TrackRecord(9_000L, 0.0, 12, 0, Map.of());
        TrackComponent record = new TrackComponent();
        record.put(mining, climbed);
        record.fusions(HeldFusions.EMPTY.withKey("Your_Mod:Key_1", "Your_Track/1"));
        record.keepCount("your_daily_tally", 7.0, 1_764_547_200_000L);
        record.keepCount("your_charge", 2.5, 1_764_550_000_000L);
        record.keepCount("your_spent", 0.0, 1_764_550_000_000L);

        ExtraInfo info = new ExtraInfo();
        TrackComponent restarted = TrackComponent.CODEC.decode(TrackComponent.CODEC.encode(record, info), info);
        assertEquals(Map.of("your_daily_tally", new TrackComponent.SavedCount(7.0, 1_764_547_200_000L),
                "your_charge", new TrackComponent.SavedCount(2.5, 1_764_550_000_000L)), restarted.savedCounts(),
                "each counter's stacks and when they last changed; a counter holding none is not saved");
        assertEquals(climbed, restarted.get(mining), "the climbs beside them");
        assertEquals("your_track/1", restarted.fusions().keyed("your_mod:key_1"), "the fusion keys beside them");

        TrackComponent written = TrackComponent.CODEC.decodeJson(RawJsonReader.fromJsonString(
                "{\"Counters\": [ { \"Id\": \"Your_Daily_Tally\", \"Stacks\": 3, \"At\": 5 }, { \"Id\": \"Your_Empty\" } ]}"),
                new ExtraInfo());
        assertEquals(Map.of("your_daily_tally", new TrackComponent.SavedCount(3.0, 5L)), written.savedCounts(),
                "an id reads in any case; a row with no stacks is left out");
        assertEquals(Map.of(), TrackComponent.CODEC.decodeJson(RawJsonReader.fromJsonString(
                "{\"Tracks\": [ { \"Track\": \"Your_Mining\", \"Value\": 10 } ]}"), new ExtraInfo()).savedCounts(),
                "a save from before the leaf keeps no counter");
    }

    /**
     * The value a prestige started a climb again from ({@code PrestigedFrom}), the climb's own leaf: it survives a
     * restart, a climb that never prestiged writes none, a save from before it reads it as nothing held, and a record
     * holding only it is still on record (a copy for an older build is held at it).
     */
    @Test
    void theValueAPrestigeLeftRoundTrips() throws IOException {
        TrackKey mining = TrackKey.player(PLAYER, "Your_Mining");
        TrackKey swords = TrackKey.player(PLAYER, "Your_Swords");
        TrackRecord prestiged = new TrackRecord(40L, 0.5, 101, 1, Map.of("at_25", 100)).withPrestigedFrom(11_500_000L);
        TrackRecord never = new TrackRecord(9_000L, 0.0, 12, 0, Map.of());
        TrackComponent record = new TrackComponent();
        record.put(mining, prestiged);
        record.put(swords, never);

        ExtraInfo info = new ExtraInfo();
        TrackComponent restarted = TrackComponent.CODEC.decode(TrackComponent.CODEC.encode(record, info), info);
        assertEquals(prestiged, restarted.get(mining), "the value a prestige left, beside the climb it started again");
        assertEquals(11_500_000L, restarted.get(mining).prestigedFrom());
        assertEquals(0L, restarted.get(swords).prestigedFrom(), "a climb that never prestiged holds none");

        TrackComponent older = TrackComponent.CODEC.decodeJson(RawJsonReader.fromJsonString(
                "{\"Tracks\": [ { \"Track\": \"Your_Mining\", \"Value\": 40, \"Prestige\": 1 } ]}"), new ExtraInfo());
        assertEquals(0L, older.get(mining).prestigedFrom(), "a save from before the leaf reads it as nothing held");

        assertEquals(false, TrackRecord.EMPTY.withPrestigedFrom(5L).isEmpty(),
                "a record holding only the value a prestige left is still on record");
    }
}
