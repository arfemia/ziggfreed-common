package com.ziggfreed.common.npc.placement.registry;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nullable;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementAsset;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementConfig;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementValidator;

/**
 * {@code Replaces}: the leaf decodes and is inherited through {@code Parent}; a placement it names stands down
 * while its holder stands and comes back once the holder does not (switched off, its {@code Requires} failing); a
 * chain resolves from the top and a cycle holds neither down.
 */
class PlacementReplacesTest {

    @BeforeEach
    @AfterEach
    void clear() {
        NpcPlacementConfig.getInstance().mergePackLayer(Map.of());
    }

    private static NpcPlacementAsset decode(String id, String json, @Nullable NpcPlacementAsset parent)
            throws IOException {
        return NpcPlacementAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), parent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(NpcPlacementAsset.class, id,
                        parent == null ? null : parent.getId())));
    }

    private static void load(NpcPlacementAsset... placements) {
        Map<String, NpcPlacementAsset> layer = new LinkedHashMap<>();
        for (NpcPlacementAsset placement : placements) {
            layer.put(placement.getId(), placement);
        }
        NpcPlacementConfig.getInstance().mergePackLayer(layer);
    }

    /** Stands, for these tests: the chain's first four gates as the live chain reads them, then Replaces. */
    private static boolean stands(NpcPlacementAsset placement) {
        return !PlacementGates.decide(placement, null, null).isDenied()
                && PlacementGates.replacedBy(placement.getId(), PlacementReplacesTest::stands) == null;
    }

    @Test
    void theLeafDecodesCanonicalAndIsInherited() throws IOException {
        NpcPlacementAsset runner = decode("Mmo_Hall_Runner",
                "{ \"Replaces\": [ \"Zc_Hub_Doorkeeper\", \" zc_hub_doorkeeper \", \"\", \"Mmo_Hall_Runner\" ] }",
                null);

        assertEquals(List.of("zc_hub_doorkeeper"), runner.getReplaces(),
                "lower-cased, trimmed, each once, blanks dropped, and never the placement's own id");
        assertTrue(NpcPlacementValidator.auditFileLocal(runner).stream()
                        .anyMatch(f -> NpcPlacementValidator.REPLACES_SELF.equals(f.code())),
                "listing its own id is a warning");

        NpcPlacementAsset child = decode("Owner_Runner", "{ \"Enabled\": true }", runner);
        assertEquals(List.of("zc_hub_doorkeeper", "mmo_hall_runner"), child.getReplaces(),
                "a child of another id inherits the parent's list, so it names its parent");

        assertTrue(decode("Plain", "{ }", null).getReplaces().isEmpty(), "unauthored, it holds nothing down");
    }

    @Test
    void theHeldPlacementStandsDownWhileItsHolderStandsAndComesBackWhenItDoesNot() throws IOException {
        NpcPlacementAsset doorkeeper = decode("Zc_Hub_Doorkeeper", "{ }", null);
        NpcPlacementAsset runner = decode("Mmo_Hall_Runner", "{ \"Replaces\": [ \"Zc_Hub_Doorkeeper\" ] }", null);
        load(doorkeeper, runner);

        assertEquals("mmo_hall_runner", PlacementGates.replacedBy("Zc_Hub_Doorkeeper", PlacementReplacesTest::stands));
        assertFalse(stands(doorkeeper));
        assertTrue(stands(runner));

        load(doorkeeper, decode("Mmo_Hall_Runner", "{ \"Enabled\": false }", runner));
        assertNull(PlacementGates.replacedBy("zc_hub_doorkeeper", PlacementReplacesTest::stands),
                "the holder switched off: the held one is back on the next sweep");

        load(doorkeeper, decode("Mmo_Hall_Runner",
                "{ \"Requires\": { \"Factors\": [ { \"Factor\": \"nobody_registered:district\", \"Min\": 1 } ] } }",
                runner));
        assertTrue(stands(doorkeeper), "the holder's Requires failing brings the held one back");

        load(doorkeeper);
        assertTrue(stands(doorkeeper), "with no holder in the pool nothing holds it down");
    }

    @Test
    void aChainResolvesFromTheTopAndACycleHoldsNeitherDown() throws IOException {
        NpcPlacementAsset bottom = decode("Bottom", "{ }", null);
        NpcPlacementAsset middle = decode("Middle", "{ \"Replaces\": [ \"Bottom\" ] }", null);
        NpcPlacementAsset top = decode("Top", "{ \"Replaces\": [ \"Middle\" ] }", null);
        load(bottom, middle, top);

        assertTrue(stands(top));
        assertFalse(stands(middle));
        assertTrue(stands(bottom), "its holder is held down itself, so it stands");

        load(decode("Left", "{ \"Replaces\": [ \"Right\" ] }", null),
                decode("Right", "{ \"Replaces\": [ \"Left\" ] }", null));
        assertNull(PlacementGates.replacedBy("left", PlacementReplacesTest::stands));
        assertNull(PlacementGates.replacedBy("right", PlacementReplacesTest::stands));
    }
}
