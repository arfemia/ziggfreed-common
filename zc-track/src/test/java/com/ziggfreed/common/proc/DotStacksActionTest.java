package com.ziggfreed.common.proc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;

/**
 * The {@code DotStacks} group decodes as content writes it: an entry naming only it is no empty entry, its {@code From}
 * reads Target in any case and nothing else, and a formula's value turns into whole stacks.
 */
class DotStacksActionTest {

    @Test
    void aDotStacksEntry_decodesItsKeys_andIsNoEmptyEntry() throws IOException {
        ProcAction set = proc("{ \"Trigger\": \"Hit\", \"Actions\": [ { \"DotStacks\": { \"Effect\": \" My_Poison \","
                + " \"Set\": { \"Base\": 2 }, \"Renew\": true } } ] }").actions().get(0);
        DotStacksAction dot = set.dotStacks();
        assertNotNull(dot);
        assertFalse(set.isEmpty(), "an entry naming only DotStacks does something");
        assertEquals("My_Poison", dot.effect(), "the id trimmed");
        assertNotNull(dot.set());
        assertNull(dot.add());
        assertTrue(dot.renew());
        assertFalse(dot.fromTarget());
        assertFalse(dot.changesNothing());
    }

    @Test
    void from_readsTargetInAnyCase_andNothingElse() throws IOException {
        DotStacksAction copy = proc("{ \"Trigger\": \"Hit\", \"Actions\": [ { \"Area\": { \"Around\": \"Target\" },"
                + " \"DotStacks\": { \"Effect\": \"My_Poison\", \"From\": \"target\" } } ] }").actions().get(0)
                .dotStacks();
        assertNotNull(copy);
        assertTrue(copy.fromTarget());
        assertFalse(copy.fromUnknown());
        assertFalse(copy.changesNothing(), "a copy with no Add carries every stack");
        DotStacksAction odd = proc("{ \"Trigger\": \"Hit\", \"Actions\": [ { \"DotStacks\": { \"Effect\": \"X\","
                + " \"From\": \"Holder\" } } ] }").actions().get(0).dotStacks();
        assertNotNull(odd);
        assertFalse(odd.fromTarget());
        assertTrue(odd.fromUnknown());
        assertTrue(odd.changesNothing(), "no Add, Set, Renew or copy changes nothing");
        assertFalse(odd.renew(), "Renew is false unless written");
    }

    @Test
    void aFormulasValue_isWholeStacks() {
        assertEquals(2, DotStacksAction.stacksOf(2.4));
        assertEquals(3, DotStacksAction.stacksOf(2.5));
        assertEquals(-1, DotStacksAction.stacksOf(-1.2), "a negative Add takes stacks away");
        assertEquals(0, DotStacksAction.stacksOf(Double.NaN), "not a number is none");
    }

    private static ProcAsset proc(String json) throws IOException {
        ProcAsset noParent = null;
        return ProcAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), noParent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(ProcAsset.class, "Your_Proc", null)));
    }
}
