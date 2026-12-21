package com.ziggfreed.common.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import java.util.function.Function;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.server.core.Message;

/**
 * The plain reading a {@code String}-only sink gets has to be the text the player would read, not
 * the key the author typed.
 *
 * <p>The failure this pins was shipped: an achievement icon's hover name flattened its title down
 * to {@code <mod>.achievement.<id>.title}, a search for the title matched nothing, and A-Z sorted
 * by key. The decision core is driven over an explicit catalogue (a plain map), because whether an
 * engine catalogue exists is an environment fact, not the rule under test; the no-catalogue degrade
 * is pinned separately through the public entry point, which is exactly the state a unit JVM is in.
 */
class PlainTextTest {

    private static final Function<String, String> CATALOGUE = Map.ofEntries(
            Map.entry("fixture.go_to", "Go to {0}"),
            Map.entry("fixture.defeat", "Defeat {0} {1}"),
            Map.entry("fixture.npc.wren", "Ranger Wren"),
            Map.entry("ziggfreedcommon.fmt.cat", "{0}{1}"),
            Map.entry("fixture.bonus", "+{0, number}% damage"),
            Map.entry("fixture.bare", "{0}"),
            Map.entry("fixture.typed", "{0, number}"),
            Map.entry("fixture.minutes", "{0, number} {0, plural, one {minute} other {minutes}} of play"),
            Map.entry("fixture.places", "{0, plural, one {one place} other {{0, number} places}}"),
            Map.entry("ziggfreedcommon.fmt.decimal", "{0, number}.{1}"),
            Map.entry("ziggfreedcommon.fmt.decimal.negative", "-{0, number}.{1}"))::get;

    @Test
    void rawTextAndChildrenPassThrough() {
        Message value = Msg.join(Msg.raw("First"), Msg.raw(" Steps"));

        assertEquals("First Steps", PlainText.render(value.getFormattedMessage(), CATALOGUE));
    }

    @Test
    void aTranslationResolvesToItsAuthoredValue() {
        Message value = Msg.key("fixture.npc.wren");

        assertEquals("Ranger Wren", PlainText.render(value.getFormattedMessage(), CATALOGUE));
    }

    /** The shipped bug: a nested-Message argument has to land in the slot, not vanish. */
    @Test
    void aMessageParamFillsItsSlot() {
        Message value = Msg.key("fixture.go_to", Msg.key("fixture.npc.wren"));

        assertEquals("Go to Ranger Wren", PlainText.render(value.getFormattedMessage(), CATALOGUE));
    }

    /** Counts and names together: a scalar as written, a nested name resolved. */
    @Test
    void scalarAndMessageParamsFillTogether() {
        Message value = Msg.key("fixture.defeat", 12, Msg.raw("Zombies"));

        assertEquals("Defeat 12 Zombies", PlainText.render(value.getFormattedMessage(), CATALOGUE));
    }

    /** A {@code Msg.cat} composite is nested fold nodes; the reading has to walk them whole. */
    @Test
    void aCatCompositeReadsWhole() {
        Message value = Msg.key("fixture.go_to",
                Msg.cat(Msg.key("fixture.npc.wren"), Msg.raw(" of the Wilds")));

        assertEquals("Go to Ranger Wren of the Wilds",
                PlainText.render(value.getFormattedMessage(), CATALOGUE));
    }

    /**
     * The shipped bug (Dec 21): a double bound as the engine's double printed {@code +8.000%} and
     * {@code 5.000 minutes}, three decimals whatever the value. A number now reads with only the
     * digits it has, whole or not, under a typed slot as under a bare one.
     */
    @Test
    void aNumberReadsWithOnlyTheDigitsItHas() {
        assertEquals("+8% damage", read(Msg.key("fixture.bonus", 8.0)));
        assertEquals("+2.5% damage", read(Msg.key("fixture.bonus", 2.5)));
        assertEquals("+2.05% damage", read(Msg.key("fixture.bonus", 2.05)));
        assertEquals("+1.235% damage", read(Msg.key("fixture.bonus", 1.23456)), "three places at most");
        assertEquals("+-0.5% damage", read(Msg.key("fixture.bonus", -0.5)), "a negative keeps its sign");
        assertEquals("+0% damage", read(Msg.key("fixture.bonus", -0.0001)), "no minus on a rounded zero");
        assertEquals("Defeat 2.5 Zombies", read(Msg.key("fixture.defeat", 2.5f, Msg.raw("Zombies"))));
    }

    /**
     * The binder's own promises (the stat renderer's tests held them until Dec 21): a negative keeps its minus, whole
     * or not; a value that rounds to nothing reads 0, never -0; and a String sink reads the digits the client prints,
     * the same in a bare slot as in a typed one, a whole double exactly as the same long.
     */
    @Test
    void aNegativeKeepsItsSignAndAStringSinkReadsWhatTheClientPrints() {
        assertEquals("-2.5", read(Msg.key("fixture.typed", -2.5)));
        assertEquals("-3", read(Msg.key("fixture.typed", -3.0)));
        assertEquals("0", read(Msg.key("fixture.typed", -0.0004)), "never -0");
        assertEquals("+0% damage", read(Msg.key("fixture.bonus", 0.0)));
        for (double v : new double[] {8.0, 2.5, -2.5, 0.25, 1234.5, -0.0001, 15000.0}) {
            assertEquals(read(Msg.key("fixture.bare", v)), read(Msg.key("fixture.typed", v)),
                    "a bare slot and a typed one print the same for " + v);
        }
        for (long n : new long[] {0, 1, -3, 15, 15000}) {
            assertEquals(read(Msg.key("fixture.typed", n)), read(Msg.key("fixture.typed", (double) n)),
                    "a whole double reads as its long: " + n);
        }
    }

    /**
     * A plural picks its option as the client does (the param's text read as a whole number, a fraction as 0, so
     * {@code other} in English) and prints only that option: never the number where the word belongs ("2.5 2.5").
     */
    @Test
    void aPluralPicksItsOptionAndNeverPrintsTheNumberTwice() {
        assertEquals("2.5 minutes of play", read(Msg.key("fixture.minutes", 2.5)));
        assertEquals("1 minute of play", read(Msg.key("fixture.minutes", 1.0)));
        assertEquals("15 minutes of play", read(Msg.key("fixture.minutes", 15.0)));
        assertEquals("1 minute of play", read(Msg.key("fixture.minutes", 1)));
        assertEquals("0 minutes of play", read(Msg.key("fixture.minutes", 0L)));
        assertEquals("one place", read(Msg.key("fixture.places", 1)));
        assertEquals("3 places", read(Msg.key("fixture.places", 3)), "an option's own slot is filled too");
    }

    private static String read(Message value) {
        return PlainText.render(value.getFormattedMessage(), CATALOGUE);
    }

    /**
     * An id the catalogue does not carry contributes the id itself - the traceable degrade - and a
     * slot nothing bound stays literal, exactly as the client leaves it.
     */
    @Test
    void anUnknownKeyDegradesToTheKeyAndAnUnboundSlotStaysLiteral() {
        assertEquals("fixture.unshipped",
                PlainText.render(Msg.key("fixture.unshipped").getFormattedMessage(), CATALOGUE));
        assertEquals("Go to {0}",
                PlainText.render(Msg.key("fixture.go_to").getFormattedMessage(), CATALOGUE));
    }

    /** The public entry point in a JVM with no engine catalogue: the old degrade, never a throw. */
    @Test
    void noCatalogueDegradesEveryTranslationToItsId() {
        assertEquals("", PlainText.of(null));
        assertEquals("fixture.go_to x2",
                PlainText.of(Msg.join(Msg.key("fixture.go_to", Msg.raw("nowhere")),
                        Msg.raw(" x2"))));
    }
}
