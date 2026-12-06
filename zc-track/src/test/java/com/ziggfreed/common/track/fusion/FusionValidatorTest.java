package com.ziggfreed.common.track.fusion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.validation.Finding;
import com.ziggfreed.common.validation.Severity;

/**
 * The fusion audit's pure core: each finding an owner reads, a WARNING naming the fusion, and nothing for a fusion
 * that keeps every rule.
 */
class FusionValidatorTest {

    private static final Set<String> PARTS = Set.of("your_leap", "your_strike", "your_bolt");
    private static final Set<String> CASTABLE = Set.of("your_leap", "your_strike", "your_bolt", "your_spin");
    private static final Set<String> ROOTS = Set.of("Your_Burst");

    @Test
    void aFusionKeepingEveryRuleSaysNothing() {
        FusionAsset good = FusionAsset.of("Your_Fusion", new String[] {"Your_Leap", "Your_Strike"}, 450L,
                new FusionAsset.Effect[] {FusionAsset.Effect.of("Your_Spin", null, 350),
                        FusionAsset.Effect.of(null, "Your_Burst", 450)}, null, null, null);
        assertTrue(audit(List.of(good)).isEmpty(), () -> audit(List.of(good)).toString());
    }

    @Test
    void eachBrokenRuleIsOneWarningNamingTheFusion() {
        List<Finding> out = audit(List.of(
                FusionAsset.of("Not_A_Pair", new String[] {"Your_Leap"}, null, null, null, null, null),
                FusionAsset.of("Unknown_Part", new String[] {"Your_Leap", "Their_Axe"}, null, null, null, null, null),
                FusionAsset.of("First", new String[] {"Your_Bolt", "Your_Strike"}, null, null, null, null, null),
                FusionAsset.of("Second", new String[] {"Your_Bolt", "Your_Strike"}, null, null, null, null, null),
                FusionAsset.of("Effects", new String[] {"Your_Strike", "Your_Bolt"}, null, new FusionAsset.Effect[] {
                        FusionAsset.Effect.of(null, null, 0), FusionAsset.Effect.of("Your_Spin", "Your_Burst", 0),
                        FusionAsset.Effect.of("Their_Spin", null, 0), FusionAsset.Effect.of(null, "No_Root", 0)},
                        null, null, null)));
        assertEquals(List.of(
                "Not_A_Pair " + FusionValidator.FUSION_NOT_A_PAIR,
                "Unknown_Part " + FusionValidator.FUSION_UNKNOWN_PART,
                "Second " + FusionValidator.FUSION_DUPLICATE_PAIR,
                "Effects " + FusionValidator.FUSION_EMPTY_EFFECT,
                "Effects " + FusionValidator.FUSION_EFFECT_BOTH,
                "Effects " + FusionValidator.FUSION_UNKNOWN_EFFECT,
                "Effects " + FusionValidator.FUSION_UNKNOWN_EFFECT),
                out.stream().map(f -> f.sourceId() + " " + f.code()).toList());
        assertTrue(out.stream().allMatch(f -> f.severity() == Severity.WARNING),
                "a part may belong to a mod this server does not run");
    }

    private static List<Finding> audit(List<FusionAsset> fusions) {
        return FusionValidator.audit(fusions, PARTS::contains, CASTABLE::contains, ROOTS::contains);
    }
}
