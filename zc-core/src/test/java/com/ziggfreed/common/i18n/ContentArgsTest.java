package com.ziggfreed.common.i18n;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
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

    /**
     * A word a module registers reads on every surface that reads these words (the one registry): its answer binds,
     * a null answer or a source that throws leaves the word to the surface's own lookup and then to the one fallback,
     * so a registered word never reaches a player as written, and such a word is asked again on use.
     */
    @Test
    void aRegisteredWordBindsItsAnswerAndIsAskedAgainOnUse() {
        ContentArgs.source("@argstest:", rest -> switch (rest) {
            case "three" -> 3L;
            case "boom" -> throw new IllegalStateException("a source failing");
            default -> null;
        });
        assertEquals(3L, ContentArgs.nested("@argstest:three"));
        assertNull(ContentArgs.nested("@argstest:none"), "no answer: the surface's own lookup asked next");
        assertNull(ContentArgs.nested("@argstest:boom"), "a failing source costs the word, never the line");
        assertTrue(ContentArgs.isLive("@argstest:three"));
        assertFalse(ContentArgs.isLive("@otherword:three"));
        assertEquals("@otherword:three", ContentArgs.expand(List.of("@otherword:three"), null)[0],
                "a word nothing registered stays as written");

        assertEquals("", ContentArgs.expand(List.of("@argstest:none"), null)[0],
                "a registered word nothing answered reads as nothing, never as written");
        assertEquals("", ContentArgs.expand(List.of("@argstest:boom"), null)[0]);
        assertEquals(2L, ContentArgs.expand(List.of("@argstest:none"), sentinel -> 2L)[0],
                "the surface's own lookup is asked before the fallback");
        assertEquals(10L, ContentArgs.expand(List.of("@notrunning:LogKeep:10"), null)[0],
                "a word of a mod not running quotes the number it ends in");
        assertEquals(10L, ContentArgs.unanswered("@argstest:LogKeep:10"));
        assertNull(ContentArgs.unanswered("plain text"), "plain text is no word");
    }

    @Test
    void aLineToldOnlyWhenEveryWordIsAnsweredIsNoLineWithAGapInIt() {
        ContentArgs.source("@argsgap:", rest -> rest.equals("three") ? 3L : null);
        assertArrayEquals(new Object[] {3L, "plain"},
                ContentArgs.expandAnswered(List.of("@argsgap:three", "plain"), null));
        assertNull(ContentArgs.expandAnswered(List.of("@argsgap:three", "@argsgap:none"), null));
        assertNull(ContentArgs.expandAnswered(List.of(ContentArgs.FILE + "Test/None.Radius"), null),
                "a file nobody loaded");
    }
}
