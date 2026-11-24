package com.ziggfreed.common.pack;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.hypixel.hytale.common.semver.Semver;
import com.ziggfreed.common.pack.PackFloorRule.Standing;
import com.ziggfreed.common.pack.PackFloors.Candidate;
import com.ziggfreed.common.pack.PackFloors.Decision;
import com.ziggfreed.common.pack.PackFloors.Outcome;

/**
 * Whether a companion pack stays out: the version rule (a pre-release of the floor counts as it, an unreadable
 * version is below it, an unwritten floor decides nothing), the owner's switch, the chain the engine forces (a pack
 * requiring a left-out one goes too, unless a code mod is in the chain) and the standing a left-out pack keeps; and
 * the seam the decision reads at setup, a floor file in a pack's own layer decoded with the store's codec.
 */
class PackFloorDecisionTest {

    private static final String COMPANION = "Some:Companion";

    /** 3.0.0-rc.1. */
    private static final Semver RC = new Semver(3, 0, 0, new String[] {"rc", "1"}, null);

    @Test
    void theVersionRule() {
        Semver floor = Semver.fromString("3.0.0");
        assertEquals(Standing.BELOW_FLOOR, PackFloorRule.standing(true, Semver.fromString("2.2.1"), floor));
        assertEquals(Standing.CURRENT, PackFloorRule.standing(true, Semver.fromString("3.0.0"), floor));
        assertEquals(Standing.CURRENT, PackFloorRule.standing(true, RC, floor),
                "a pre-release of the floor counts as the floor");
        assertEquals(Standing.CURRENT, PackFloorRule.standing(true, Semver.fromString("4.1.0"), floor));
        assertEquals(Standing.BELOW_FLOOR, PackFloorRule.standing(true, null, floor),
                "a version that cannot be read is below: nothing says it works with the mod");
        assertEquals(Standing.ABSENT, PackFloorRule.standing(false, null, floor));
        assertEquals(Standing.UNKNOWN, PackFloorRule.standing(true, Semver.fromString("1.0.0"), null),
                "no floor decides nothing");
        assertNull(PackFloorRule.parse("not a version"));
        assertNull(PackFloorRule.parse(" "));
        assertTrue(PackFloorRule.leavesOut(Standing.BELOW_FLOOR, true));
        assertFalse(PackFloorRule.leavesOut(Standing.BELOW_FLOOR, false), "the owner's switch keeps it in");
        assertFalse(PackFloorRule.leavesOut(Standing.CURRENT, true));
    }

    @Test
    void aPackBelowItsFloorIsLeftOutWithEveryPackThatRequiresIt() {
        List<Decision> decided = PackFloors.decide(rows(PackFloorAsset.of("Floor", COMPANION, "3.0.0", null)), List.of(
                zip(COMPANION, "2.2.1"),
                new Candidate("Some:Addon", Semver.fromString("1.0.0"), "addon.zip", List.of("some:companion"), false),
                new Candidate("Some:Other", Semver.fromString("1.0.0"), "other.zip", List.of(), false)));

        assertEquals(2, decided.size(), decided.toString());
        assertEquals(Outcome.LEFT_OUT, decided.get(0).outcome());
        assertEquals("2.2.1", decided.get(0).version());
        assertEquals("3.0.0", decided.get(0).floor());
        assertEquals(Outcome.LEFT_OUT_WITH, decided.get(1).outcome(), "the engine refuses a pack missing a required one");
        assertEquals(COMPANION, decided.get(1).because());
    }

    @Test
    void theOwnersSwitchAndACodeModKeepItIn() {
        List<Decision> switchedOff = PackFloors.decide(rows(PackFloorAsset.of("Floor", COMPANION, "3.0.0", false)),
                List.of(zip(COMPANION, "2.2.1")));
        assertEquals(Outcome.RUNS_SWITCHED_OFF, switchedOff.get(0).outcome());
        assertFalse(switchedOff.get(0).leftOut());

        List<Decision> codeMod = PackFloors.decide(rows(PackFloorAsset.of("Floor", COMPANION, "3.0.0", null)), List.of(
                new Candidate(COMPANION, Semver.fromString("2.2.1"), "companion.jar", List.of(), true)));
        assertEquals(Outcome.RUNS_CANNOT, codeMod.get(0).outcome(), "a code mod's Java would run without its assets");

        List<Decision> neededByCode = PackFloors.decide(rows(PackFloorAsset.of("Floor", COMPANION, "3.0.0", null)),
                List.of(zip(COMPANION, "2.2.1"),
                        new Candidate("Some:Mod", Semver.fromString("1.0.0"), "mod.jar", List.of(COMPANION), true)));
        assertEquals(1, neededByCode.size());
        assertEquals(Outcome.RUNS_CANNOT, neededByCode.get(0).outcome());
        assertEquals("Some:Mod", neededByCode.get(0).because());
    }

    /**
     * A pack this start left out reads below its floor though the engine lists it no more: a consumer that refunds a
     * companion's holdings when it is absent must never act on one only waiting for its update.
     */
    @Test
    void aPackLeftOutBelowItsFloorStaysBelowItAndIsNeverReadAsAbsent() {
        PackFloorAsset row = PackFloorAsset.of("Floor", COMPANION, "3.0.0", null);
        Decision out = PackFloors.decide(rows(row), List.of(zip(COMPANION, "2.2.1"))).get(0);
        assertEquals(Standing.BELOW_FLOOR, PackFloors.standingOf(row, out, false, null));

        Decision onlyAsADependent = new Decision("Floor", COMPANION, "3.1.0", null, "3.0.0", null, null,
                Outcome.LEFT_OUT_WITH, "Some:Base");
        assertEquals(Standing.UNKNOWN, PackFloors.standingOf(row, onlyAsADependent, false, null),
                "out though at its floor: decide nothing");
        assertEquals(Standing.ABSENT, PackFloors.standingOf(row, null, false, null));
        assertEquals(Standing.CURRENT, PackFloors.standingOf(row, null, true, Semver.fromString("3.0.0")));
    }

    @Test
    void aPackAtItsFloorAnAbsentOneOrAnUnwrittenFloorDecidesNothing() {
        assertTrue(PackFloors.decide(rows(PackFloorAsset.of("Floor", COMPANION, "3.0.0", null)),
                List.of(new Candidate(COMPANION, RC, "companion.zip", List.of(), false))).isEmpty());
        assertTrue(PackFloors.decide(rows(PackFloorAsset.of("Floor", COMPANION, "3.0.0", null)),
                List.of(zip("Some:Other", "1.0.0"))).isEmpty());
        assertTrue(PackFloors.decide(rows(PackFloorAsset.of("Floor", COMPANION, "three", null)),
                List.of(zip(COMPANION, "1.0.0"))).isEmpty());
    }

    /** The setup read: a floor file in a pack's layer, at the store's own path, decoded with its codec. */
    @Test
    void aFloorFileInAPacksLayerIsReadAsTheStoreReadsIt(@TempDir Path root) throws IOException {
        Path dir = root.resolve("Server").resolve("ZiggfreedCommon").resolve("PackFloors").resolve("SomeMod");
        Files.createDirectories(dir);
        Files.writeString(dir.resolve("Some_Companion.json"), "{ \"Pack\": \"Some:Companion\", \"Floor\": \"3.0.0\", "
                + "\"Title\": \"somemod.packs.companion\", \"LeaveOut\": false }", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("Broken.json"), "{ \"Floor\": ", StandardCharsets.UTF_8);
        Files.writeString(dir.resolve("Notes.txt"), "not a floor", StandardCharsets.UTF_8);

        Map<String, PackFloorAsset> rows = new LinkedHashMap<>();
        PackFloors.readRows(root, "Some:Mod", rows);

        assertEquals(List.of("some_companion"), List.copyOf(rows.keySet()), "a broken file decides nothing");
        PackFloorAsset row = rows.get("some_companion");
        assertNotNull(row);
        assertEquals(COMPANION, row.pack());
        assertEquals("3.0.0", row.floor().toString());
        assertEquals("somemod.packs.companion", row.title());
        assertFalse(row.leavesOut());
        assertTrue(PackFloors.decode("Unwritten", "{ \"Pack\": \"A:B\", \"Floor\": \"1.0.0\" }").leavesOut(),
                "a floor leaves out unless written false");
    }

    private static Map<String, PackFloorAsset> rows(PackFloorAsset... rows) {
        Map<String, PackFloorAsset> out = new LinkedHashMap<>();
        for (PackFloorAsset row : rows) {
            out.put(row.getId().toLowerCase(Locale.ROOT), row);
        }
        return out;
    }

    private static Candidate zip(String name, String version) {
        return new Candidate(name, Semver.fromString(version), name.replace(':', '-') + ".zip", List.of(), false);
    }
}
