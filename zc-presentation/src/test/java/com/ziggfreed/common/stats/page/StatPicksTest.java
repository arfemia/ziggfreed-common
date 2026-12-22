package com.ziggfreed.common.stats.page;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.Set;

import javax.annotation.Nullable;

import org.junit.jupiter.api.Test;

/** A link into the Your Stats page lands on the first stat it named that the page lists, the vitals included. */
class StatPicksTest {

    private static final List<String> LISTED = List.of("Health", "Stamina", "Mana", "CritChance");

    /** Every stat the page may show, given or not. */
    private static final Set<String> SHOWN = Set.of("Health", "Stamina", "Mana", "CritChance", "Lifesteal", "MoveSpeed");

    @Nullable
    private static String read(@Nullable String picked, String... asked) {
        return StatPicks.read(LISTED, picked, List.of(asked), SHOWN::contains);
    }

    @Test
    void aLinkReadsTheFirstStatItNamedThatIsListed() {
        assertEquals("Stamina", read(null, "Stamina", "CritChance"));
        assertEquals("Stamina", read(null, "Stamina", "Mana"));
        assertEquals("CritChance", read(null, "Lifesteal", "critchance", "Mana"));
        assertNull(read(null));
    }

    @Test
    void withNoneListedALinkReadsTheFirstThePageMayShow() {
        assertEquals("Lifesteal", read(null, "SignatureCharges", "Lifesteal", "MoveSpeed"));
        assertNull(read(null, "SignatureCharges", "Ammo"), "the page's own fallback");
        assertNull(read("GoneSince", "Lifesteal", "MoveSpeed"), "never once the player has picked");
    }

    @Test
    void whatThePlayerPickedStandsOverWhatTheLinkNamed() {
        assertEquals("Mana", read("Mana", "Stamina"));
        assertEquals("Stamina", read("GoneSince", "Stamina"));
    }
}
