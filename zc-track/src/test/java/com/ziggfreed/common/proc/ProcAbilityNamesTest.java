package com.ziggfreed.common.proc;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.Test;

/** Which names a hit answers a proc's {@code Ability.Names} with: the ability that dealt it, and the one it spent. */
class ProcAbilityNamesTest {

    @Test
    void aHitOfOneAbilityThatSpentAnother_answersForEither() {
        assertTrue(asking("Long_Shot").matches(null, "long_shot", "heavy_blow"), "the ability that dealt it");
        assertTrue(asking("Heavy_Blow").matches(null, "long_shot", "heavy_blow"), "the ability whose hit it spent");
        assertTrue(asking("Heavy_Blow").matches(null, null, "heavy_blow"), "a plain attack that spent one");
        assertFalse(asking("Other").matches(null, "long_shot", "heavy_blow"));
    }

    @Test
    void aHitWithNeither_answersForNone() {
        assertFalse(asking("Long_Shot").matches(null, null, null));
        assertFalse(asking("Heavy_Blow").matches("Some_Root", null, null));
    }

    @Nonnull
    private static ProcAsset.Ability asking(@Nonnull String name) {
        ProcAsset.Ability ability = new ProcAsset.Ability();
        ability.names = new String[] {name};
        return ability;
    }
}
