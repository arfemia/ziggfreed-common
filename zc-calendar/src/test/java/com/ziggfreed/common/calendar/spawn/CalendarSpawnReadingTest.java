package com.ziggfreed.common.calendar.spawn;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.spawn.SpawnPlaces;

/** A calendar spawn file reads as the engine's own rule body: environments and a weight per role, plus its event. */
class CalendarSpawnReadingTest {

    @Test
    void readsEnvironmentsRolesAndEvent() {
        SpawnPlaces.Rule rule = CalendarSpawnReading.rule("fair_rabbits", "spring_fair", """
                { "Environments": ["Env_Zone1_Plains", "Env_Zone1_Forests"],
                  "NPCs": [ { "Id": "Rabbit_A", "Weight": 3 }, { "Id": "Rabbit_B", "Weight": 1 } ] }""");
        assertNotNull(rule);
        assertEquals("calendar spawns", rule.source());
        assertEquals("spring_fair", rule.event());
        assertEquals(2, rule.environments().size());
        assertEquals(3.0, rule.weights().get("Rabbit_A"));
    }

    @Test
    void aBodyWithNoEnvironmentOrRoleReadsAsNothing() {
        assertNull(CalendarSpawnReading.rule("x", null, "{ \"NPCs\": [ { \"Id\": \"A\", \"Weight\": 1 } ] }"));
        assertNull(CalendarSpawnReading.rule("x", null, "{ \"Environments\": [\"Env_Zone1_Plains\"] }"));
        assertNull(CalendarSpawnReading.rule("x", null, "not json"));
    }
}
