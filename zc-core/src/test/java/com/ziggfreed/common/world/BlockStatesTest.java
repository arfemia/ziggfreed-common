package com.ziggfreed.common.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.UnaryOperator;

import org.junit.jupiter.api.Test;

/**
 * A block state read as its block, through the pure core with the engine's link handed in as a map, since a unit JVM
 * stands up no block store: a state the engine links answers its block, an id that only looks like a state is left
 * alone, a plain block id is unchanged, and a breakdown folds a block's states into one entry. The engine read itself
 * ({@code getDefaultStateKey()}) is proved in game.
 */
class BlockStatesTest {

    private static final String WHEAT = "Plant_Crop_Wheat_Block";
    private static final String GROWN_WHEAT = "*Plant_Crop_Wheat_Block_State_Definitions_StageFinal";
    private static final String YOUNG_WHEAT = "*Plant_Crop_Wheat_Block_State_Definitions_Stage1";

    /** The engine's links as this test's world has them: each state to its block. */
    private static final Map<String, String> LINKS = Map.of(
            GROWN_WHEAT, WHEAT,
            YOUNG_WHEAT, WHEAT,
            "*Bench_Furnace_State_Definitions_Processing", "Bench_Furnace");

    private static Function<String, String> engine(List<String> asked) {
        return id -> {
            asked.add(id);
            return LINKS.get(id);
        };
    }

    @Test
    void aStateTheEngineLinksReadsAsItsBlock() {
        List<String> asked = new ArrayList<>();

        assertEquals(WHEAT, BlockStates.shownAs(GROWN_WHEAT, engine(asked)));
        assertEquals("Bench_Furnace", BlockStates.shownAs("*Bench_Furnace_State_Definitions_Processing", engine(asked)));
        assertEquals(List.of(GROWN_WHEAT, "*Bench_Furnace_State_Definitions_Processing"), asked,
                "the block comes from the engine's own link, asked once per state");
    }

    @Test
    void theEnginesLinkWinsOverTheIdsOwnSpelling() {
        Function<String, String> engine = id -> GROWN_WHEAT.equals(id) ? "Plant_Crop_Wheat_Mod_Block" : null;

        assertEquals("Plant_Crop_Wheat_Mod_Block", BlockStates.shownAs(GROWN_WHEAT, engine),
                "where the engine links a state, the link answers, never a cut of the id");
    }

    @Test
    void aPlainBlockIdIsUnchanged() {
        List<String> asked = new ArrayList<>();

        assertEquals(WHEAT, BlockStates.shownAs(WHEAT, engine(asked)));
        assertEquals("Rock_Stone", BlockStates.shownAs("Rock_Stone", engine(asked)));
        assertTrue(asked.isEmpty(), "an id without the engine's prefix is never a generated state, so nothing is asked");
    }

    @Test
    void anIdThatOnlyLooksLikeAStateIsLeftAlone() {
        List<String> asked = new ArrayList<>();

        assertEquals("Furniture_State_Definitions_Table", BlockStates.shownAs("Furniture_State_Definitions_Table",
                engine(asked)), "the words without the engine's prefix are a plain id that happens to read like one");
        assertEquals("Plant_Crop_Wheat_Stage_4_Burnt", BlockStates.shownAs("Plant_Crop_Wheat_Stage_4_Burnt",
                engine(asked)), "an item named after a stage is its own item");
        assertEquals("*Container_Bucket_State_Filled_Water",
                BlockStates.shownAs("*Container_Bucket_State_Filled_Water", engine(asked)),
                "a generated id with no block-state path (an item's own state) answers itself");
        for (String lookAlike : new String[] {"Furniture_State_Definitions_Table", "Plant_Crop_Wheat_Stage_4_Burnt",
                "*Container_Bucket_State_Filled_Water", "*Foo_*", WHEAT}) {
            assertFalse(BlockStates.isState(lookAlike, engine(asked)), lookAlike + " is no block state");
        }
    }

    @Test
    void aBlockStateIsKnownByTheEnginesLinkOrItsOwnStatePath() {
        assertTrue(BlockStates.isState(GROWN_WHEAT, id -> null), "a state whose mod is gone, by its own path");
        assertTrue(BlockStates.isState("*Mod_Lamp_Lit", id -> "*Mod_Lamp_Lit".equals(id) ? "Mod_Lamp" : null),
                "a state the engine links, whatever its spelling");
        assertFalse(BlockStates.isState(null, id -> null));
    }

    @Test
    void aStateTheEngineDoesNotKnowReadsAsTheBlockItsIdNames() {
        assertEquals("Gone_Mod_Lamp", BlockStates.shownAs("*Gone_Mod_Lamp_State_Definitions_On", id -> null),
                "a state whose mod is gone still reads as its block, never with the engine's prefix or path");
    }

    @Test
    void theEnginesPrefixComesOffForAFallback() {
        assertTrue(BlockStates.isGenerated(GROWN_WHEAT));
        assertFalse(BlockStates.isGenerated(WHEAT));
        assertEquals("Container_Bucket_State_Filled_Water",
                BlockStates.withoutPrefix("*Container_Bucket_State_Filled_Water"));
        assertEquals(WHEAT, BlockStates.withoutPrefix(WHEAT));
    }

    @Test
    void aBreakdownCountsABlocksStatesAsTheBlock() {
        Map<String, Long> stored = new LinkedHashMap<>();
        stored.put("Rock_Stone", 4L);
        stored.put(GROWN_WHEAT, 2L);
        stored.put(WHEAT, 3L);
        stored.put(YOUNG_WHEAT, 1L);
        stored.put(" ", 9L);

        Map<String, Long> folded = BlockStates.fold(stored, id -> BlockStates.shownAs(id, LINKS::get), id -> id);

        assertEquals(Map.of("Rock_Stone", 4L, WHEAT, 6L), folded,
                "wheat broken at any stage is one entry with the counts added; a blank key is left out");
        assertEquals(List.of("Rock_Stone", WHEAT), List.copyOf(folded.keySet()), "in the order each block first appears");
    }

    @Test
    void aRowTakesTheGamesPlainNameWhereItsBlockIsNamedAfterOneState() {
        Map<String, String> names = Map.of(WHEAT, "server.items.Plant_Crop_Wheat_StageFinal.name",
                "Bench_Furnace", "server.items.Bench_Furnace.name", "Plant_Crop_Apple_Block",
                "server.items.Plant_Crop_Apple_StageFinal.name");
        Function<String, Set<String>> states = id -> Set.of("Stage1", "StageFinal", "Processing");
        UnaryOperator<String> plain = id -> BlockStates.plainOf(id, names::get, states,
                key -> "server.items.Plant_Crop_Wheat.name".equals(key) ? "Plant_Crop_Wheat_Item" : null);

        assertEquals("Plant_Crop_Wheat_Item", plain.apply(WHEAT));
        assertEquals("Bench_Furnace", plain.apply("Bench_Furnace"), "a block named for itself keeps its name");
        assertEquals("Plant_Crop_Apple_Block", plain.apply("Plant_Crop_Apple_Block"), "no item has a plain name");
        assertEquals("Rock_Stone", plain.apply("Rock_Stone"), "nor has a block with no item");

        UnaryOperator<String> shown = id -> BlockStates.shownAs(id, LINKS::get);
        Map<String, Long> stored = new LinkedHashMap<>();
        stored.put(WHEAT, 3L);
        stored.put(YOUNG_WHEAT, 1L);
        assertEquals(Map.of("Plant_Crop_Wheat_Item", 4L), BlockStates.fold(stored, shown, plain),
                "young and planted wheat are one row, Wheat");
        assertEquals(Map.of("Plant_Crop_Wheat_Item", 3L), BlockStates.fold(Map.of(WHEAT, 3L), shown, plain),
                "just-planted wheat alone, the plain block id, is Wheat too");
    }
}
