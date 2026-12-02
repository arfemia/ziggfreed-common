package com.ziggfreed.common.encounter.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerRows;

/**
 * The rows kind over an encounter binding's real codec: editing one defeat roll writes the list whole, every leaf of
 * every other roll survives, and the retired {@code Loot} leaves beside the list are never touched.
 */
class DefeatRollsWriteTest {

    private static final String RICH = "{\"Conditions\":[{\"Factor\":\"hytale:stat\",\"Param\":\"Level_Mining\",\"Min\":5.0}],"
            + "\"Chance\":{\"Base\":5.0,\"Factors\":[{\"Factor\":\"hytale:stat\",\"Param\":\"KillYield\",\"Weight\":0.2}],"
            + "\"Clamp\":{\"Max\":6.0}},"
            + "\"Ladder\":{\"Factors\":[{\"Factor\":\"hytale:stat\",\"Param\":\"KillYield\"}],"
            + "\"Floors\":[{\"Min\":10.0,\"Grants\":{\"Items\":[{\"Item\":\"Ore_Iron\",\"Count\":2}]}}]},"
            + "\"Grants\":{\"DropLists\":[\"Some_List\"],\"Commands\":[\"give {player} x\"],"
            + "\"Rewards\":[{\"Kind\":\"xp\",\"Params\":{\"Skill\":\"mining\"}}]},\"Expected\":true,\"NameKey\":\"k\"}";

    @TempDir
    Path dir;

    @AfterEach
    void clean() {
        EncounterBindingConfig.getInstance().mergePackLayer(Map.of());
    }

    @Test
    void editingOneDefeatRollLosesNoLeafOfAnyOtherRoll() throws Exception {
        Path file = dir.resolve("encounters.json");
        EncounterBindingAsset asset = OwnerLayerReader.decodeOver("test", JsonParser.parseString(
                "{\"EncounterAsset\":\"Some_Script\",\"Loot\":{\"ToKiller\":true,\"OnDefeat\":{\"Rolls\":[" + RICH
                        + ",{\"Grants\":{\"DropLists\":[\"B\"]}}]}}}"), "Fight", EncounterBindingAsset.class,
                EncounterBindingAsset.CODEC, null, null, file, "fight");
        assertNotNull(asset);
        EncounterBindingConfig config = EncounterBindingConfig.getInstance();
        config.mergePackLayer(Map.of("fight", asset));
        OwnerFileBinding binding = OwnerFileBinding.keyedStore("test/encounters.json", () -> file, config,
                EncounterBindingAsset.CODEC, () -> { });
        OwnerFileBinding rows = OwnerRows.over(binding, "Loot.OnDefeat.Rolls");
        assertTrue(rows.putEntry("Fight_02", Map.of("Chance.Base", 12.0)));
        var loot = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject()
                .getAsJsonObject("Fight").getAsJsonObject("Loot");
        JsonArray list = loot.getAsJsonObject("OnDefeat").getAsJsonArray("Rolls");
        assertEquals(JsonParser.parseString(RICH), list.get(0));
        assertTrue(!loot.has("ToKiller"), "the owner's file only holds the list; the pack's retired leaf stays in the pack's file");
    }
}
