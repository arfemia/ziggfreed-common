package com.ziggfreed.common.instance.claims;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The Reward Chests form's lift of a diminishing group: a write of the steps or the window writes the whole group (the
 * half not written as it reads now), a Reset takes the group out, and a word that does not read refuses the write. Pure.
 */
class RewardChestFormTest {

    private static final JsonObject IN_FORCE = JsonParser.parseString(
            "{ \"Contents\": { \"Diminish\": { \"Steps\": [1, 0.5], \"Window\": \"Weekly\" } } }").getAsJsonObject();

    @Test
    void aWriteOfOneHalfWritesTheWholeGroup() {
        Map<String, Object> steps = RewardChestForm.lower("Contents", true, List.of("1", "0.25", "0"), IN_FORCE);
        assertEquals(List.of(1.0, 0.25, 0.0), steps.get("Contents.Diminish.Steps"));
        assertEquals("Weekly", OwnerLift.Carry.plain(steps.get("Contents.Diminish.Window")),
                "the window it already reads");

        Map<String, Object> window = RewardChestForm.lower("Contents", false, " 10m ", IN_FORCE);
        assertEquals("10m", window.get("Contents.Diminish.Window"));
        assertEquals(List.of(1.0, 0.5), OwnerLift.Carry.plain(window.get("Contents.Diminish.Steps")),
                "the steps it already reads");
    }

    @Test
    void anEmptyValueTakesTheOwnersGroupOut() {
        Map<String, Object> reset = RewardChestForm.lower("Opener", true, null, IN_FORCE);
        assertEquals(1, reset.size());
        assertTrue(reset.containsKey("Opener.Diminish"));
        assertNull(reset.get("Opener.Diminish"));
    }

    @Test
    void aWordThatDoesNotReadWritesNothing() {
        assertThrows(IllegalArgumentException.class,
                () -> RewardChestForm.lower("Contents", true, List.of("1", "half"), IN_FORCE));
        assertThrows(IllegalArgumentException.class,
                () -> RewardChestForm.lower("Contents", false, "sometimes", IN_FORCE));
    }

    @Test
    void aSaveThatChangesBothHalvesKeepsBothTypedValues(@TempDir Path dir) throws IOException {
        RewardChestOwnerLayers.setDirectory(dir);
        try {
            RewardChestAsset pack = RewardChestAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(
                    "{ \"Contents\": { \"Diminish\": { \"Steps\": [1, 1], \"Window\": \"Daily\" } } }"), null,
                    new AssetExtraInfo<>(new AssetExtraInfo.Data(RewardChestAsset.class, "Test_Chest", null)));
            RewardChestConfig.getInstance().mergePackLayer(Map.of("test_chest", pack));
            OwnerFileBinding binding = RewardChestForm.binding();

            Map<String, Object> typed = new LinkedHashMap<>();
            typed.put("Contents.DiminishSteps", List.of("1", "0.25"));
            typed.put("Contents.DiminishWindow", "Weekly");
            assertTrue(binding.putEntry("Test_Chest", typed));

            JsonObject diminish = JsonParser.parseString(Files.readString(dir.resolve(RewardChestOwnerLayers.FILE)))
                    .getAsJsonObject().getAsJsonObject("Test_Chest").getAsJsonObject("Contents")
                    .getAsJsonObject("Diminish");
            assertEquals("[1.0,0.25]", diminish.getAsJsonArray("Steps").toString());
            assertEquals("Weekly", diminish.get("Window").getAsString());
        } finally {
            RewardChestConfig.getInstance().mergePackLayer(Map.of());
            RewardChestOwnerLayers.setDirectory(OwnerFiles.DIRECTORY);
        }
    }
}
