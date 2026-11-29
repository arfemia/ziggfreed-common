package com.ziggfreed.common.objectives.held;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

class HeldUnlocksTest {

    @Test
    void anIdNoFileNamesIsNeverTaken_andANamedOneGoesWhenNoHoldingFileGivesIt() {
        HeldUnlocks.Sets sets = new HeldUnlocks.Sets(Set.of("crest_a", "crest_b"), Set.of("crest_b"));
        HeldUnlocks.Plan plan = HeldUnlocks.plan(List.of("Crest_A", "Earned_Elsewhere"), sets);
        assertEquals(List.of("crest_b"), plan.gain());
        assertEquals(List.of("Crest_A"), plan.lose(), "only a named id no holding file gives is lost");
    }

    @Test
    void recipesKeepTheEnginesSpellingOfWhatStays_andTheFilesSpellingOfWhatComes() {
        Set<String> known = new HashSet<>(Set.of("Book_Recipe", "Weapon_Arrow_Crude"));
        HeldUnlocks.Sets sets = new HeldUnlocks.Sets(Set.of("weapon_arrow_crude", "weapon_arrow_iron"),
                Set.of("weapon_arrow_crude", "weapon_arrow_iron"));
        assertTrue(HeldUnlocks.apply(known, sets, Map.of("weapon_arrow_iron", "Weapon_Arrow_Iron")));
        assertEquals(Set.of("Book_Recipe", "Weapon_Arrow_Crude", "Weapon_Arrow_Iron"), known);
        assertFalse(HeldUnlocks.apply(known, sets, Map.of()), "a second settle moves nothing");
    }
}
