package com.ziggfreed.common.loot.trigger;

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
 * The rows kind over the bonus rows' real codec: editing one roll writes the list whole and every leaf of every other
 * roll (conditions, a chance with factors, a ladder, grants with commands and rewards) survives as written.
 */
class BonusRowRowsWriteTest {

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
        BonusRowConfig.getInstance().mergePackLayer(Map.of());
    }

    @Test
    void editingOneRollLosesNoLeafOfAnyOtherRoll() throws Exception {
        Path file = dir.resolve("bonus-rows.json");
        BonusRowAsset asset = OwnerLayerReader.decodeOver("test", JsonParser.parseString(
                "{\"When\":{\"Kind\":\"KillMob\",\"Match\":\"*\"},\"Loot\":{\"Rolls\":[" + RICH
                        + ",{\"Grants\":{\"DropLists\":[\"B\"]}}]}}"), "Row", BonusRowAsset.class, BonusRowAsset.CODEC,
                null, null, file, "row");
        assertNotNull(asset);
        BonusRowConfig config = BonusRowConfig.getInstance();
        config.mergePackLayer(Map.of("row", asset));
        OwnerFileBinding binding = OwnerFileBinding.keyedStore("test/bonus-rows.json", () -> file, config,
                BonusRowAsset.CODEC, () -> { });
        OwnerFileBinding rows = OwnerRows.over(binding, "Loot.Rolls");
        assertTrue(rows.putEntry("Row_02", Map.of("Chance.Base", 12.0)));
        JsonArray list = JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject()
                .getAsJsonObject("Row").getAsJsonObject("Loot").getAsJsonArray("Rolls");
        assertEquals(JsonParser.parseString(RICH), list.get(0));
    }
}
