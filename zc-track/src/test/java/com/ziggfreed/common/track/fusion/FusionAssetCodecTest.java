package com.ziggfreed.common.track.fusion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;

/**
 * A fusion file decodes through the store's own codec: every group and leaf the file shape names, the shipped sample
 * included (switched off, two game interactions, the prestige rank it opens at), and a file with fewer leaves reads the
 * rest as the settings' answer.
 */
class FusionAssetCodecTest {

    private static final String EXAMPLE = "/Server/ZiggfreedCommon/Fusions/ZiggfreedCommon/Zc_Fusion_Example.json";

    @Test
    void everyLeafDecodes() throws IOException {
        FusionAsset fusion = decode("Your_Fusion", "{ \"Enabled\": true,"
                + " \"Text\": { \"TitleKey\": \"yourmod.fusion.name\", \"FlavorKey\": \"yourmod.fusion.desc\" },"
                + " \"Icon\": \"Weapon_Sword_Iron\", \"Order\": 3,"
                + " \"Parts\": [ \"Your_Leap\", \"Your_Strike\" ], \"GapMs\": 450,"
                + " \"Effects\": [ { \"Cast\": \"Your_Spin\", \"AtMs\": 350 }, { \"Interaction\": \"Your_Root\" } ],"
                + " \"Cost\": { \"ExtraPercent\": 5 }, \"Cooldown\": { \"ExtraPercent\": 20, \"Ms\": 9000 },"
                + " \"Requires\": { \"Factors\": [ { \"Factor\": \"ziggfreedcommon:track_prestige\","
                + " \"Param\": \"Your_Track\", \"Min\": 2 } ] } }");
        assertTrue(fusion.isEnabled());
        assertEquals("yourmod.fusion.name", fusion.titleKey());
        assertEquals("yourmod.fusion.desc", fusion.flavorKey());
        assertEquals("Weapon_Sword_Iron", fusion.icon());
        assertEquals(3, fusion.order());
        assertEquals(List.of("your_leap", "your_strike"), fusion.parts(), "parts read lower case, in cast order");
        assertEquals("your_leap", fusion.first());
        assertEquals("your_strike", fusion.second());
        assertEquals(450L, fusion.gapMs());
        assertEquals(2, fusion.effects().size());
        assertEquals("your_spin", fusion.effects().get(0).cast());
        assertEquals(350L, fusion.effects().get(0).atMs());
        assertEquals("Your_Root", fusion.effects().get(1).interaction(), "a game id keeps its case");
        assertEquals(0L, fusion.effects().get(1).atMs(), "an effect writing no time runs at the press");
        assertEquals(5.0, fusion.costPercent());
        assertEquals(20.0, fusion.cooldownPercent());
        assertEquals(9000L, fusion.cooldownFloorMs());
        assertNotNull(fusion.requires());
    }

    @Test
    void anUnwrittenLeafReadsAsTheSettings() throws IOException {
        FusionAsset fusion = decode("Your_Fusion", "{ \"Parts\": [ \"Your_Leap\", \"Your_Strike\" ] }");
        assertTrue(fusion.isEnabled(), "switched on unless written off");
        assertNull(fusion.gapMs(), "the settings' wait");
        assertNull(fusion.costPercent(), "the settings' cost share");
        assertNull(fusion.cooldownPercent(), "the settings' cooldown share");
        assertEquals(0L, fusion.cooldownFloorMs());
        assertTrue(fusion.effects().isEmpty());
        assertNull(fusion.requires());

        assertFalse(decode("Your_Fusion", "{ \"Parts\": [ \"Your_Leap\", \"your_leap\" ] }").hasPair(),
                "one part twice is no pair");
        assertFalse(decode("Your_Fusion", "{ \"Parts\": [ \"Your_Leap\" ] }").hasPair(), "one part is no pair");
        assertNull(decode("Your_Fusion", "{ \"Parts\": [ \"A\", \"B\", \"C\" ] }").first(), "three is no pair");
    }

    @Test
    void theShippedSampleIsOffAndFusesTwoGameInteractions() throws IOException {
        FusionAsset example = decode("Zc_Fusion_Example", read(EXAMPLE));
        assertFalse(example.isEnabled(), "the sample ships switched off");
        assertTrue(example.hasPair());
        assertNotNull(example.titleKey());
        assertNotNull(example.requires(), "it opens at a prestige rank");
        assertTrue(example.cooldownFloorMs() > 0L, "game interactions keep no cooldown, so the sample sets one");
    }

    private static FusionAsset decode(String id, String json) throws IOException {
        FusionAsset noParent = null;
        return FusionAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), noParent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(FusionAsset.class, id, null)));
    }

    private static String read(String path) throws IOException {
        try (InputStream in = FusionAssetCodecTest.class.getResourceAsStream(path)) {
            assertNotNull(in, path + " ships");
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
