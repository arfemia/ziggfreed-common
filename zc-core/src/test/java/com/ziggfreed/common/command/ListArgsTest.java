package com.ziggfreed.common.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.server.core.command.system.ParseResult;
import com.hypixel.hytale.server.core.command.system.ParserContext;
import com.hypixel.hytale.server.core.command.system.Tokenizer;

/**
 * A list typed into one command argument, through the engine's own tokenizer: {@code --arg2=first,second}, the form
 * every usage line teaches, once reached its command as {@code first} alone.
 */
class ListArgsTest {

    private static final List<String> PAIR = List.of("Ice_Bolt", "Fireball");

    /** What the engine hands a list argument for {@code typed}: every piece it cut the value into. */
    private static List<String> pieces(String typed) {
        String line = "mmoability fuse --arg1=ice/1 --arg2=" + typed;
        ParseResult result = new ParseResult();
        List<String> tokens = Tokenizer.parseArguments(line, result);
        assertNotNull(tokens, line);
        ParserContext context = ParserContext.of(tokens, line, result);
        assertFalse(result.failed(), line);
        return context.getOptionalArgs().stream().filter(arg -> "arg2".equals(arg.getKey()))
                .flatMap(arg -> arg.getValue().stream()).flatMap(List::stream).toList();
    }

    @Test
    void theTaughtCommaFormReadsWhole() {
        assertEquals(PAIR, ListArgs.items(pieces("Ice_Bolt,Fireball")));
        assertEquals(PAIR, ListArgs.items(pieces("Ice_Bolt, Fireball")));
    }

    @Test
    void theFormsTheEngineLeavesWholeReadTheSame() {
        assertEquals(PAIR, ListArgs.items(pieces("\"Ice_Bolt,Fireball\"")));
        assertEquals(PAIR, ListArgs.items(pieces("Ice_Bolt+Fireball")));
        assertEquals(PAIR, ListArgs.items(pieces("Ice_Bolt|Fireball")));
    }

    @Test
    void doubleQuotesComeOffEveryEntry() {
        assertEquals(PAIR, ListArgs.items(pieces("\"Ice_Bolt\",\"Fireball\"")));
        // A required argument keeps its quotes through the engine.
        assertEquals(PAIR, ListArgs.items(List.of("\"Ice_Bolt,Fireball\"")));
        assertEquals(List.of("Dark Arts", "Combat"), ListArgs.items(pieces(ListArgs.quoted("Dark Arts,Combat"))));
    }

    @Test
    void blanksAndATrailingCommaAreNoEntries() {
        assertEquals(PAIR, ListArgs.items(Arrays.asList(" Ice_Bolt ", "", "Fireball", null)));
        assertEquals(List.of(), ListArgs.items(null));
        for (String nothing : List.of("\" \"", "+", "\",\"", "\"\"")) {
            assertEquals(List.of(), ListArgs.items(pieces(nothing)), nothing);
        }
    }

    @Test
    void anEntryOfSeveralWordsOutsideQuotesIsSeen() {
        assertTrue(ListArgs.cutsAnEntry("zigtrack lamp --category=Dark Arts,Combat --picks=2"));
        assertTrue(ListArgs.cutsAnEntry("zigtrack lamp --category=Dark Arts , Combat"), "as the engine re-spaces it");
        assertTrue(ListArgs.cutsAnEntry("zigtrack lamp --category=Dark Arts,Light Arts"));
        assertTrue(ListArgs.cutsAnEntry("bulksetxp all 0 --targets=A\" B , C"), "typed A\\\" B,C: unreadable, so refused");
        assertFalse(ListArgs.cutsAnEntry("zigtrack lamp --category=\"Dark Arts,Combat\" --picks=2"));
        assertFalse(ListArgs.cutsAnEntry("zigtrack lamp --category=Combat , Magic --picks=2"));
        assertFalse(ListArgs.cutsAnEntry("zigtrack lamp --category=Combat,"));
    }

    @Test
    void aSingleValueKeepsItsText() {
        assertEquals("swords/1", ListArgs.text(pieces("swords/1")));
        assertEquals("a+b", ListArgs.text(pieces("a+b")));
        assertNull(ListArgs.text(null));
    }
}
