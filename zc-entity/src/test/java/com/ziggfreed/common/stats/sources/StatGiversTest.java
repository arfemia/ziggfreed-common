package com.ziggfreed.common.stats.sources;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.stats.sources.StatContribution.How;

/** Which namer a giver's key reaches ({@link StatGivers}): every page's rows are named through it. */
class StatGiversTest {

    @AfterEach
    void forget() {
        StatGivers.clearForTests();
    }

    private static void claim(String prefix, String as) {
        StatGivers.register(prefix, "test", ask -> Giver.of(new GiverKind(as, "test"), Msg.raw(ask.rest())));
    }

    private static Giver of(String key) {
        return StatGivers.of(StatContribution.of(key, 1.0, How.ADDS), null);
    }

    @Test
    void theLongestPrefixAnswersWithTheRestOfTheKeyAsWritten() {
        claim("mod:", "Short");
        claim("mod:@stacks:", "Long");

        assertEquals("Long", of("mod:@stacks:Fury").kind().id());
        assertEquals("Fury", of("MOD:@stacks:Fury").name().getRawText(), "matched in any case, its rest as written");
        assertEquals("Short", of("mod:swords:edge").kind().id());
    }

    @Test
    void aKeyNobodyNamesIsSomethingElse() {
        claim("mod:", "Short");
        StatGivers.register("mod:quiet:", "test", ask -> null);
        StatGivers.register("broken:", "test", ask -> {
            throw new IllegalStateException("a mod's namer that fails");
        });

        assertEquals(GiverKind.OTHER, of("stranger:7").kind());
        assertNull(of("stranger:7").what(), "it says nothing of itself");
        assertEquals(GiverKind.OTHER, of("broken:7").kind(), "a namer that throws costs its own answer alone");
        assertEquals("Short", of("mod:quiet:7").kind().id(), "one with no answer leaves it to the shorter prefix");
    }

    @Test
    void aSecondRegistrationOfOnePrefixReplacesTheFirst() {
        claim("mod:", "First");
        claim("Mod:", "Second");

        assertEquals("Second", of("mod:7").kind().id());
    }
}
