package com.ziggfreed.common.loot.stamp;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;

/** A stat always lands in a group a page can title: its file's word, its tag's, else Other. */
class StatGroupsTest {

    private static final Set<String> TITLED = Set.of("attack", "body", "fishing", "other");

    @Test
    void aStatWithNoGroupOrOneNobodyTitledIsOther() {
        assertEquals("other", StatGroups.pick(null, null, TITLED::contains));
        assertEquals("other", StatGroups.pick(" ", "Attac", TITLED::contains));
    }

    @Test
    void theAuthoredWordWinsAndAWordNobodyTitledFallsToTheTag() {
        assertEquals("body", StatGroups.pick("Body", "Attack", TITLED::contains));
        assertEquals("attack", StatGroups.pick("Nonsense", " Attack ", TITLED::contains));
    }

    @Test
    void aGroupAModAddsStandsBetweenTheFirstOnesAndOther() {
        assertEquals(List.of("attack", "body", "fishing", "other"),
                Stream.of("other", "fishing", "body", "attack").sorted(StatGroups.ORDER).toList());
    }
}
