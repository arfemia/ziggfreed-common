package com.ziggfreed.common.spawn;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.i18n.ContentArgs;

/** The pure half of the spawn-place reading: an environment id's place words, the ranking and cap, the token's parts. */
class SpawnPlaceNamesTest {

    @Test
    void chain_dropsEnvAndZone_andFallsBackToTheParentWord() {
        assertEquals(List.of("glacial"), SpawnPlaceNames.chain("Env_Zone3_Glacial"));
        assertEquals(List.of("caves_volcanic_t3", "caves_volcanic", "caves"),
                SpawnPlaceNames.chain("Env_Zone3_Caves_Volcanic_T3"));
        assertEquals(List.of("plains"), SpawnPlaceNames.chain("Env_Zone1_Plains"));
        assertTrue(SpawnPlaceNames.chain(null).isEmpty());
        assertTrue(SpawnPlaceNames.chain("").isEmpty());
    }

    @Test
    void ranked_isCommonestFirst_tieByWord_andCapped() {
        Map<String, Double> weights = new LinkedHashMap<>();
        weights.put("plains", 5.0);
        weights.put("mountains", 10.0);
        weights.put("glacial", 5.0);
        weights.put("tundra", 1.0);
        assertEquals(List.of("mountains", "glacial", "plains"), SpawnPlaceNames.ranked(weights, SpawnPlaceNames.CAP));
        assertEquals(List.of("mountains"), SpawnPlaceNames.ranked(weights, 1));
        assertTrue(SpawnPlaceNames.ranked(Map.of(), 3).isEmpty());
    }

    @Test
    void roles_trimsDropsBlanksAndRepeats() {
        assertEquals(List.of("Wolf_Black", "Wolf_White"), SpawnPlaceNames.roles(" Wolf_Black, ,wolf_black,Wolf_White "));
        assertTrue(SpawnPlaceNames.roles(null).isEmpty());
    }

    @Test
    void foundToken_isLive_andABareTokenReadsAsNone() {
        assertTrue(ContentArgs.isLive("@found:Wolf_Black"));
        assertFalse(ContentArgs.isLive("@key:skill.swords"));
        assertFalse(ContentArgs.isLive(null));
        assertNull(ContentArgs.nested("@found:"));
    }

    @Test
    void whenAndZoneTokens_areWordsOfTheSharedGrammar() {
        assertTrue(ContentArgs.isLive("@when:Wolf_Black"));
        assertNull(ContentArgs.nested("@when:"));
        assertNull(ContentArgs.nested("@zone:"));
        // A zone word is answered by the shared grammar itself, so a consumer's lookup never sees it as a literal.
        assertTrue(ContentArgs.nested("@zone:Emerald_Wilds") != null);
    }

    @Test
    void classify_readsTheHoursAFileStates_andSaysNothingElse() {
        assertEquals(SpawnPlaceNames.Time.DAY, SpawnPlaceNames.classify(6.0, 18.0));
        assertEquals(SpawnPlaceNames.Time.NIGHT, SpawnPlaceNames.classify(19.0, 5.0));
        assertEquals(SpawnPlaceNames.Time.ANY, SpawnPlaceNames.classify(0.0, 24.0));
        assertEquals(SpawnPlaceNames.Time.ANY, SpawnPlaceNames.classify(6.0, 24.0));
        assertEquals(SpawnPlaceNames.Time.ANY, SpawnPlaceNames.classify(null, null));
    }

    @Test
    void agreed_isSaidOnlyWhenEveryRuleAgrees() {
        assertEquals(SpawnPlaceNames.Time.NIGHT,
                SpawnPlaceNames.agreed(List.of(SpawnPlaceNames.Time.NIGHT, SpawnPlaceNames.Time.NIGHT)));
        assertEquals(SpawnPlaceNames.Time.ANY,
                SpawnPlaceNames.agreed(List.of(SpawnPlaceNames.Time.NIGHT, SpawnPlaceNames.Time.ANY)));
        assertEquals(SpawnPlaceNames.Time.ANY,
                SpawnPlaceNames.agreed(List.of(SpawnPlaceNames.Time.NIGHT, SpawnPlaceNames.Time.DAY)));
        assertEquals(SpawnPlaceNames.Time.ANY, SpawnPlaceNames.agreed(List.of()));
    }

    @Test
    void byHours_saysEachPlaceWithItsOwnHoursOnlyWhereTheyDiffer() {
        // A creature with a night rule in some places and an all-day rule in another (R1281).
        Map<String, SpawnPlaceNames.Time> hours = new LinkedHashMap<>();
        hours.put("forests", SpawnPlaceNames.Time.ANY);
        hours.put("autumn", SpawnPlaceNames.Time.NIGHT);
        hours.put("plains", SpawnPlaceNames.Time.NIGHT);
        List<SpawnPlaceNames.HoursGroup> groups =
                SpawnPlaceNames.byHours(List.of("forests", "autumn", "plains"), hours);
        assertEquals(2, groups.size(), "two hours, two groups");
        assertEquals(SpawnPlaceNames.Time.ANY, groups.get(0).time(), "in the order the first place comes");
        assertEquals(List.of("forests"), groups.get(0).places());
        assertEquals(List.of("autumn", "plains"), groups.get(1).places(), "places keep their order in a group");

        hours.put("forests", SpawnPlaceNames.Time.NIGHT);
        assertEquals(1, SpawnPlaceNames.byHours(List.of("forests", "autumn", "plains"), hours).size(),
                "places that agree are one group, so the time is said once");
        assertEquals(SpawnPlaceNames.Time.ANY, SpawnPlaceNames.byHours(List.of("caves"), hours).get(0).time(),
                "a place no rule gave hours reads as any hour");
        assertTrue(SpawnPlaceNames.byHours(List.of(), hours).isEmpty());

        // Each group is capped on its own, so a place kept to other hours is never cut for a commoner one.
        hours.put("forests", SpawnPlaceNames.Time.ANY);
        hours.put("tundra", SpawnPlaceNames.Time.ANY);
        List<SpawnPlaceNames.HoursGroup> capped =
                SpawnPlaceNames.byHours(List.of("forests", "autumn", "plains", "tundra"), hours, 1);
        assertEquals(List.of("forests"), capped.get(0).places());
        assertEquals(List.of("autumn"), capped.get(1).places());
    }

    @Test
    void splitByZone_namesAZoneOnlyWhereOnePlaceKeepsDifferentHoursInDifferentZones() {
        assertEquals("zone3", SpawnPlaceNames.zoneOf("Env_Zone3_Forests"));
        assertNull(SpawnPlaceNames.zoneOf("Env_Sewers"), "an id with no zone tier names none");
        assertEquals("forests", SpawnPlaceNames.placeOf(SpawnPlaceNames.zoned("forests", "zone3")));
        assertEquals("zone3", SpawnPlaceNames.zoneOfEntry(SpawnPlaceNames.zoned("forests", "zone3")));
        assertNull(SpawnPlaceNames.zoneOfEntry("forests"));

        Map<String, Map<String, List<SpawnPlaceNames.Time>>> times = new LinkedHashMap<>();
        times.put("forests", Map.of("zone1", List.of(SpawnPlaceNames.Time.NIGHT),
                "zone3", List.of(SpawnPlaceNames.Time.ANY)));
        times.put("plains", Map.of("zone1", List.of(SpawnPlaceNames.Time.NIGHT),
                "zone2", List.of(SpawnPlaceNames.Time.NIGHT)));
        times.put("tundra", Map.of("zone3", List.of(SpawnPlaceNames.Time.ANY)));
        assertEquals(Set.of("forests"), SpawnPlaceNames.splitByZone(times, zone -> true),
                "only the place whose zones keep different hours is said with its zones");
        assertTrue(SpawnPlaceNames.splitByZone(times, zone -> !"zone3".equals(zone)).isEmpty(),
                "a zone no word names leaves the place whole");
        times.put("caves", Map.of("", List.of(SpawnPlaceNames.Time.NIGHT), "zone1", List.of(SpawnPlaceNames.Time.DAY)));
        assertFalse(SpawnPlaceNames.splitByZone(times, zone -> true).contains("caves"),
                "an environment with no zone tier cannot be named by its zone");
    }
}
