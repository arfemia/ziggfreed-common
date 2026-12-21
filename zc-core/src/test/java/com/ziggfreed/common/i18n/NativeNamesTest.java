package com.ziggfreed.common.i18n;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Set;
import java.util.function.Predicate;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.server.core.Message;

/**
 * Tests for the parts of this class a unit JVM can reach: {@link NativeNames#prettify}, and the
 * key ladders through their probe-injectable overloads, driven here by a plain set of keys instead
 * of a live {@code I18nModule}.
 *
 * <p>The rung ABOVE those ladders, where the item asset names itself, is not reachable here: it
 * reads the engine's item asset store, which no unit JVM stands up, so it reads as "no item" and
 * every case below falls through to the key conventions. Matching this codebase's established
 * discipline for engine-touching resolution, that rung is verified against a running server.
 */
class NativeNamesTest {

    @Test
    void prettify_underscoresBecomeSpacedTitleCase() {
        assertEquals("Ore Adamantite", NativeNames.prettify("Ore_Adamantite"));
    }

    @Test
    void prettify_preservesExistingIntraWordCasing() {
        assertEquals("Trork Chieftain", NativeNames.prettify("Trork_Chieftain"));
    }

    @Test
    void prettify_singleLowercaseWord_capitalizesFirstLetterOnly() {
        assertEquals("Zombie", NativeNames.prettify("zombie"));
    }

    @Test
    void prettify_nullOrEmpty_returnsEmpty() {
        assertEquals("", NativeNames.prettify(null));
        assertEquals("", NativeNames.prettify(""));
    }

    /** A probe that answers for exactly the keys named, so a ladder's order is observable. */
    private static Predicate<String> catalogOf(String... keys) {
        return Set.of(keys)::contains;
    }

    @Test
    void itemNameMsg_prefersTheNativeItemNamespace() {
        Message m = NativeNames.itemNameMsg("Ore_Adamantite",
                catalogOf("server.items.Ore_Adamantite.name", "items.Ore_Adamantite.name"));
        assertEquals("server.items.Ore_Adamantite.name", m.getMessageId());
    }

    @Test
    void itemNameMsg_fallsToTheModItemNamespaceWhenTheNativeOneIsAbsent() {
        Message m = NativeNames.itemNameMsg("Ore_Adamantite", catalogOf("items.Ore_Adamantite.name"));
        assertEquals("items.Ore_Adamantite.name", m.getMessageId());
    }

    @Test
    void itemNameMsg_prettifiesWhenNoKeyResolves() {
        Message m = NativeNames.itemNameMsg("Ore_Adamantite", catalogOf());
        assertNull(m.getMessageId());
        assertEquals("Ore Adamantite", m.getRawText());
    }

    @Test
    void itemNameMsg_blankIdReadsAsEmptyText() {
        Message m = NativeNames.itemNameMsg("  ", catalogOf("server.items.  .name"));
        assertEquals("", m.getRawText());
    }

    /**
     * A unit JVM stands up no block store, so the engine's link reads as unknown here and this case runs the spelled-id
     * fallback (the block read off the state's own {@code _State_Definitions_} path). The engine link itself is driven
     * by {@code BlockStatesTest} with the link handed in, and proved in game.
     */
    @Test
    void itemNameMsg_namesABlockStateByItsBlock() {
        Message m = NativeNames.itemNameMsg("*Plant_Crop_Wheat_Block_State_Definitions_StageFinal",
                catalogOf("server.items.Plant_Crop_Wheat_Block.name"));
        assertEquals("server.items.Plant_Crop_Wheat_Block.name", m.getMessageId(),
                "a grown crop reads by its block's name, never as a generated id spelled out");
    }

    @Test
    void aBlockStateWithNoNameNeverSpellsTheEnginesId() {
        String state = "*Gone_Mod_Lamp_State_Definitions_On";
        for (Message m : new Message[] {NativeNames.itemNameMsg(state, catalogOf()),
                NativeNames.targetNameMsg(state, catalogOf())}) {
            assertNull(m.getMessageId());
            assertEquals("Gone Mod Lamp", m.getRawText(),
                    "the fallback spells out the block, without the engine's prefix or its State Definitions path");
        }
    }

    @Test
    void aGeneratedIdThatIsNoBlockStateIsSpelledOutAsBefore() {
        for (String id : new String[] {"*Foo_*", "*Container_Bucket_State_Filled_Water"}) {
            String before = NativeNames.prettify(id);
            for (Message m : new Message[] {NativeNames.itemNameMsg(id, catalogOf()),
                    NativeNames.targetNameMsg(id, catalogOf())}) {
                assertNull(m.getMessageId());
                assertEquals(before, m.getRawText(), "only a block's state loses the engine's prefix");
            }
        }
        assertEquals("*Foo *", NativeNames.itemNameMsg("*Foo_*", catalogOf()).getRawText());
    }

    @Test
    void targetNameMsg_triesItemFamiliesBeforeCharacterOnes() {
        Message m = NativeNames.targetNameMsg("Trork_Chieftain",
                catalogOf("items.Trork_Chieftain.name", "server.npcRoles.Trork_Chieftain.name"));
        assertEquals("items.Trork_Chieftain.name", m.getMessageId());
    }

    @Test
    void targetNameMsg_reachesTheCharacterFamiliesWhenNoItemNamesTheId() {
        Message m = NativeNames.targetNameMsg("Trork_Chieftain",
                catalogOf("npcs.Trork_Chieftain.name"));
        assertEquals("npcs.Trork_Chieftain.name", m.getMessageId());
    }
}
