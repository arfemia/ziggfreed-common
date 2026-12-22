package com.ziggfreed.common.objectives.bonus;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.asset.ModGateFold;
import com.ziggfreed.common.factor.ModGates;
import com.ziggfreed.common.loot.trigger.BonusMoment;
import com.ziggfreed.common.loot.trigger.BonusRow;
import com.ziggfreed.common.loot.trigger.BonusRowAsset;
import com.ziggfreed.common.loot.trigger.BonusRowConfig;
import com.ziggfreed.common.loot.trigger.BonusRowOwnerLayers;
import com.ziggfreed.common.progress.asset.GeneratorRowAsset;
import com.ziggfreed.common.progress.asset.GeneratorRowConfig;
import com.ziggfreed.common.progress.asset.GeneratorRows;

/**
 * A family of bonus rows from one file: a roster's row writes an ordinary bonus row over a switched-off skeleton, a
 * hand-written file of its id wins, the owner's file reads over it, a roster row that moves writes it again, and a row
 * gated on a missing mod is refused as a file is.
 */
class BonusRowGeneratorsTest {

    private static final String ABSENT_MOD = "Fixture:NotHere";

    private static final String SKELETON = "{ \"Enabled\": false, \"FindKey\": \"yourmod.find\","
            + " \"When\": { \"Kind\": \"BreakBlock\", \"Match\": \"Nothing\" } }";

    private static final String FINDS = "{ \"Base\": \"Your_Find_Base\", \"IdPattern\": \"Your_Find_{Name}\","
            + " \"ForEach\": [ { \"Source\": \"ziggfreedcommon:rows\", \"Filter\": { \"Set\": \"Your_Ores\" } } ],"
            + " \"Child\": { \"Enabled\": true, \"When\": { \"Match\": \"{Ore}\" }, \"Chance\": { \"Base\": \"{Chance}\" },"
            + " \"{Gate}\": { \"Factors\": [ { \"Factor\": \"hytale:mod_installed\", \"Param\": \"" + ABSENT_MOD
            + "\", \"Min\": 1 } ] },"
            + " \"Loot\": { \"Rolls\": [ { \"Grants\": { \"Commands\": [ \"say {Name}\" ] } } ] } } }";

    @TempDir
    Path ownerDir;

    @BeforeEach
    void aSkeletonAndARoster() throws IOException {
        BonusRowOwnerLayers.setDirectory(ownerDir);
        ModGates.useProbeForTests(param -> param != null && ABSENT_MOD.equals(param.trim()) ? 0.0 : 1.0);
        roster(row("Your_Copper", "Copper", 2));
        files(Map.of("your_find_base", bonusRow("Your_Find_Base", SKELETON)));
    }

    @AfterEach
    void reset() {
        BonusRowGenerators.load(Map.of());
        BonusRowConfig.getInstance().mergePackLayer(new ModGateFold<>(BonusRowConfig.MOD_GATE_STORE, Map.of(), Map.of()));
        BonusRowConfig.getInstance().mergeOwnerLayer(Map.of());
        BonusRowOwnerLayers.setDirectory(BonusRowOwnerLayers.DEFAULT_DIRECTORY);
        GeneratorRowConfig.getInstance().mergePackLayer(Map.of());
        ModGates.useProbeForTests(null);
    }

    @Test
    void aRostersRowWritesAnOrdinaryBonusRowOverASwitchedOffSkeleton() throws IOException {
        generators(FINDS);

        BonusRow copper = BonusRowConfig.getInstance().bestFor(BonusMoment.BREAK_BLOCK, "Ore_Copper_Stone");
        assertNotNull(copper, "the family's row is in the table");
        assertEquals("your_find_copper", copper.sourceId());
        assertEquals(2.0, copper.chance().getBase(), "a value keeps its number type");
        assertEquals("yourmod.find", BonusRowConfig.getInstance().findKeyOf("your_find_copper"),
                "what the skeleton writes is inherited");
        assertNull(BonusRowConfig.getInstance().bestFor(BonusMoment.BREAK_BLOCK, "Nothing"),
                "the skeleton itself never pays");
    }

    @Test
    void aFileOfAGeneratedIdWinsWhicheverLoadsLastAndTheOwnerReadsOverBoth() throws IOException {
        generators(FINDS);
        Map<String, BonusRowAsset> own = new LinkedHashMap<>();
        own.put("your_find_base", bonusRow("Your_Find_Base", SKELETON));
        own.put("your_find_copper", bonusRow("Your_Find_Copper",
                "{ \"When\": { \"Kind\": \"KillMob\", \"Match\": \"Golem\" } }"));
        files(own);
        assertEquals(BonusMoment.KILL_MOB, BonusRowConfig.getInstance().resolve("your_find_copper").moment(),
                "the row files loading again over the generators");
        generators(FINDS);
        assertEquals(BonusMoment.KILL_MOB, BonusRowConfig.getInstance().resolve("your_find_copper").moment(),
                "the generators loading again under the files");

        files(Map.of("your_find_base", bonusRow("Your_Find_Base", SKELETON)));
        Files.writeString(BonusRowOwnerLayers.file(), "{ \"Your_Find_Copper\": { \"Chance\": { \"Base\": 40 } } }",
                StandardCharsets.UTF_8);
        BonusRowOwnerLayers.reload();
        BonusRow retuned = BonusRowConfig.getInstance().bestFor(BonusMoment.BREAK_BLOCK, "Ore_Copper_Stone");
        assertEquals(40.0, retuned.chance().getBase(), "an owner retunes a generated row by its id");
    }

    @Test
    void aRosterRowThatMovesWritesItsBonusRowAgain() throws IOException {
        GeneratorRows.onRefold(BonusRowGeneratorAsset.class, BonusRowGenerators::refold);
        GeneratorRows.settle();
        generators(FINDS);

        roster(row("Your_Copper", "Copper", 7), row("Your_Iron", "Iron", 1));
        GeneratorRows.settle();

        BonusRowConfig config = BonusRowConfig.getInstance();
        assertEquals(7.0, config.bestFor(BonusMoment.BREAK_BLOCK, "Ore_Copper_Stone").chance().getBase());
        assertNotNull(config.bestFor(BonusMoment.BREAK_BLOCK, "Ore_Iron_Stone"), "a member added is a row added");
    }

    @Test
    void aGeneratedRowGatedOnAMissingModIsRefusedAndAFamilyOverARefusedBaseIsSilent() throws IOException {
        roster("{ \"Set\": \"Your_Ores\", \"Values\": { \"Name\": \"Gated\", \"Ore\": \"Ore_Gated_*\", \"Chance\": 1,"
                + " \"Gate\": \"Requires\" } }");
        generators(FINDS);

        BonusRowConfig config = BonusRowConfig.getInstance();
        assertNull(config.resolve("your_find_gated"));
        assertEquals(ABSENT_MOD, config.modGateRefused().get("your_find_gated"), "absent on purpose, and it says so");

        BonusRowGenerators.Expansion refusedBase = BonusRowGenerators.expand(
                new ModGateFold<>(BonusRowConfig.MOD_GATE_STORE, Map.of(), Map.of("your_find_base", ABSENT_MOD)),
                List.of(generator(FINDS)), null);
        assertTrue(refusedBase.rows().isEmpty() && refusedBase.issues().isEmpty());
        BonusRowGenerators.Expansion missingBase = BonusRowGenerators.expand(
                new ModGateFold<>(BonusRowConfig.MOD_GATE_STORE, Map.of(), Map.of()), List.of(generator(FINDS)), null);
        assertFalse(missingBase.issues().isEmpty());
        assertEquals(BonusRowGenerators.UNKNOWN_BONUS_ROW_BASE, missingBase.issues().get(0).code(),
                "a Base nobody ships is named");
    }

    /** A second generator naming the first as its Parent takes its Child and writes only its own axis. */
    @Test
    void aGeneratorInheritsItsParentsChild() throws IOException {
        BonusRowGeneratorAsset parent = generator(FINDS);
        BonusRowGeneratorAsset child = BonusRowGeneratorAsset.CODEC.decodeAndInheritJsonAsset(
                RawJsonReader.fromJsonString("{ \"Parent\": \"Your_Finds\", \"ForEach\": [ { \"Values\": "
                        + "[ { \"Name\": \"Coal\", \"Ore\": \"Ore_Coal_*\", \"Chance\": 3, \"Gate\": \"\" } ] } ] }"),
                parent, new AssetExtraInfo<>(new AssetExtraInfo.Data(BonusRowGeneratorAsset.class, "Your_More_Finds",
                        "Your_Finds")));

        BonusRowGenerators.load(Map.of("your_finds", parent, "your_more_finds", child));

        BonusRowConfig config = BonusRowConfig.getInstance();
        assertNotNull(config.bestFor(BonusMoment.BREAK_BLOCK, "Ore_Coal_Stone"));
        assertNotNull(config.bestFor(BonusMoment.BREAK_BLOCK, "Ore_Copper_Stone"));
    }

    // ==================== fixtures ====================

    private static void files(Map<String, BonusRowAsset> rows) {
        BonusRowConfig.getInstance().mergePackLayer(new ModGateFold<>(BonusRowConfig.MOD_GATE_STORE, rows, Map.of()));
    }

    private static void generators(String json) throws IOException {
        BonusRowGenerators.load(Map.of("your_finds", generator(json)));
    }

    private static void roster(String... rows) throws IOException {
        Map<String, GeneratorRowAsset> layer = new LinkedHashMap<>();
        for (int i = 0; i < rows.length; i++) {
            String id = "your_ore_" + i;
            layer.put(id, GeneratorRowAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(rows[i]), null,
                    new AssetExtraInfo<>(new AssetExtraInfo.Data(GeneratorRowAsset.class, id, null))));
        }
        GeneratorRowConfig.getInstance().mergePackLayer(layer);
    }

    private static String row(String id, String name, int chance) {
        return "{ \"$Comment\": \"" + id + "\", \"Set\": \"Your_Ores\", \"Values\": { \"Name\": \"" + name
                + "\", \"Ore\": \"Ore_" + name + "_*\", \"Chance\": " + chance + ", \"Gate\": \"\" } }";
    }

    private static BonusRowAsset bonusRow(String id, String json) throws IOException {
        return BonusRowAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), null,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(BonusRowAsset.class, id, null)));
    }

    private static BonusRowGeneratorAsset generator(String json) throws IOException {
        return BonusRowGeneratorAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), null,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(BonusRowGeneratorAsset.class, "Your_Finds", null)));
    }
}
