package com.ziggfreed.common.spawn;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
}
