package com.ziggfreed.common.proc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.validation.Finding;

/**
 * A proc's {@code TakeHeld} as written in its file: one of the held stack and nothing set free unless written, a count
 * held to 1 to 64, {@code Release} and {@code Then} read, an entry holding it alone not empty, and a {@code Then} the
 * server lacks an error at the boot audit as a {@code RunInteraction}'s is.
 */
class TakeHeldCodecTest {

    private static final ProcValidator.Vocabulary KNOWN = new ProcValidator.Vocabulary(
            id -> false,
            id -> false,
            id -> id.equalsIgnoreCase("Known_Root"),
            id -> false,
            id -> false,
            (track, pick) -> true);

    @Test
    void aBareTakeHeld_takesOneAndSetsNothingFree() throws IOException {
        ProcAction action = proc("{ \"Trigger\": \"CrouchStill\", \"Actions\": [ { \"TakeHeld\": {} } ] }")
                .actions().get(0);
        ProcAction.TakeHeld take = action.takeHeld();
        assertNotNull(take);
        assertEquals(1, take.count());
        assertFalse(take.releases());
        assertNull(take.then());
        assertFalse(action.isEmpty(), "a TakeHeld alone does something");
    }

    @Test
    void aWrittenTakeHeld_readsItsCountReleaseAndThen_theCountHeldInRange() throws IOException {
        ProcAction.TakeHeld take = proc("{ \"Trigger\": \"CrouchStill\", \"Actions\": [ { \"TakeHeld\":"
                + " { \"Count\": 3, \"Release\": true, \"Then\": \"Known_Root\" } } ] }").actions().get(0).takeHeld();
        assertNotNull(take);
        assertEquals(3, take.count());
        assertTrue(take.releases());
        assertEquals("Known_Root", take.then());
        assertEquals(ProcAction.TakeHeld.MAX_COUNT, proc("{ \"Trigger\": \"CrouchStill\", \"Actions\":"
                + " [ { \"TakeHeld\": { \"Count\": 500 } } ] }").actions().get(0).takeHeld().count());
        assertEquals(1, proc("{ \"Trigger\": \"CrouchStill\", \"Actions\":"
                + " [ { \"TakeHeld\": { \"Count\": 0 } } ] }").actions().get(0).takeHeld().count());
    }

    @Test
    void aThenTheServerLacks_isAnError_aKnownOneIsNot() throws IOException {
        ProcAsset missing = proc("{ \"Trigger\": \"CrouchStill\", \"Actions\": [ { \"TakeHeld\":"
                + " { \"Then\": \"Missing_Root\" } } ] }");
        List<Finding> bad = ProcValidator.audit(Map.of("your_proc", missing), Map.of(), Map.of(), KNOWN);
        assertTrue(bad.stream().anyMatch(f -> ProcValidator.UNKNOWN_INTERACTION.equals(f.code())), bad.toString());
        ProcAsset known = proc("{ \"Trigger\": \"CrouchStill\", \"Actions\": [ { \"TakeHeld\":"
                + " { \"Then\": \"Known_Root\" } } ] }");
        List<Finding> good = ProcValidator.audit(Map.of("your_proc", known), Map.of(), Map.of(), KNOWN);
        assertFalse(good.stream().anyMatch(f -> ProcValidator.UNKNOWN_INTERACTION.equals(f.code())), good.toString());
    }

    private static ProcAsset proc(String json) throws IOException {
        ProcAsset noParent = null;
        return ProcAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), noParent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(ProcAsset.class, "Your_Proc", null)));
    }
}
