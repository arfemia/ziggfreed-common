package com.ziggfreed.common.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Set;

import org.junit.jupiter.api.Test;

/** The nested key's variant: a slot word nothing answers reads the key's unset line, never a leaked sentinel. */
class ContentArgsTest {

    private static final Set<String> SHIPPED = Set.of("mod.wait.unset");

    @Test
    void anUnansweredSlotReadsTheUnsetVariantWhenTheKeyShipsOne() {
        assertEquals("mod.wait.unset", ContentArgs.keyFor("mod.wait", true, SHIPPED::contains));
    }

    @Test
    void anAnsweredSlotOrAKeyWithNoVariantReadsTheKeyItself() {
        assertEquals("mod.wait", ContentArgs.keyFor("mod.wait", false, SHIPPED::contains));
        assertEquals("mod.other", ContentArgs.keyFor("mod.other", true, SHIPPED::contains));
    }
}
