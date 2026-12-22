package com.ziggfreed.common.effect;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/** How an effect's points by damage type are told ({@link EffectChanges#folded}): one row where every type agrees. */
class EffectChangesTest {

    private static final List<String> TYPES = List.of("Physical", "Fire", "Ice", "Void");

    @Test
    void theSameAmountOnEveryTypeIsOneRowAndAnyTypeMissingOrApartKeepsThemApart() {
        assertEquals(Map.of("DamageResist", 15.0), EffectChanges.folded(Map.of("DamageResist_Physical", 15.0,
                "DamageResist_Fire", 15.0, "DamageResist_Ice", 15.0, "DamageResist_Void", 15.0), TYPES));
        Map<String, Double> two = Map.of("DamageResist_Physical", 15.0, "DamageResist_Fire", 15.0);
        assertEquals(two, EffectChanges.folded(two, TYPES), "two types of four are not every type");
    }

    @Test
    void moreSingleTypesThanAReaderFollowsAreLeftOutAndOtherStatsStay() {
        assertEquals(Map.of("Mana", 5.0), EffectChanges.folded(Map.of("Mana", 5.0, "DamageBonus_Physical", 1.0,
                "DamageBonus_Fire", 2.0, "DamageBonus_Ice", 3.0, "DamageBonus_Void", 4.0), TYPES));
    }
}
