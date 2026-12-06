package com.ziggfreed.common.party;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The party settings' owner layer: an entry in {@code party.json} is decoded over the pack's own answer, so one leaf
 * keeps the rest; a re-read drops the last one; and the owner form's binding writes a leaf the next read picks up.
 */
class PartySettingsOwnerLayersTest {

    private static final String PACK = "{ \"MaxSize\": 5, \"InviteTimeoutSeconds\": 90, \"OwnerOnlyInvite\": true }";

    @TempDir
    Path dir;

    @BeforeEach
    void foldThePack() throws IOException {
        PartySettingsOwnerLayers.setDirectory(dir);
        PartySettingsAsset pack = PartySettingsAsset.CODEC.decodeAndInheritJsonAsset(
                RawJsonReader.fromJsonString(PACK), null,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(PartySettingsAsset.class, "ZiggfreedCommon", null)));
        PartySettingsAssets.getInstance().mergePackLayer(Map.of("ziggfreedcommon", pack));
        PartySettingsConfig.getInstance().mergePackLayer(Map.of("ziggfreedcommon", pack.toConfig()));
    }

    @AfterEach
    void clear() {
        PartySettingsOwnerLayers.setDirectory(OwnerFiles.DIRECTORY);
        PartySettingsAssets.getInstance().mergePackLayer(Map.of());
        PartySettingsAssets.getInstance().mergeOwnerLayer(Map.of());
        PartySettingsConfig.getInstance().mergePackLayer(Map.of());
        PartySettingsConfig.getInstance().mergeOwnerLayer(Map.of());
    }

    private static PartyConfig inForce() {
        return PartySettingsConfig.getInstance().resolveOrDefault(ZcParty.GAME_ID, new PartyConfig(1, 0, false));
    }

    @Test
    void anOwnerLeafKeepsTheRestOfThePacksAnswerAndAReReadDropsIt() throws IOException {
        Files.writeString(dir.resolve(PartySettingsOwnerLayers.FILE),
                "{ \"ZiggfreedCommon\": { \"MaxSize\": 8 } }", StandardCharsets.UTF_8);
        PartySettingsOwnerLayers.reload();
        assertEquals(new PartyConfig(8, 90, true), inForce(), "the owner's size, the packs' timeout and switch");

        Files.delete(dir.resolve(PartySettingsOwnerLayers.FILE));
        PartySettingsOwnerLayers.reload();
        assertEquals(new PartyConfig(5, 90, true), inForce(), "without the file the pack answers again");
    }

    @Test
    void theBindingWritesALeafTheNextReadPicksUp() {
        OwnerFileBinding binding = PartySettingsOwnerLayers.binding();
        assertEquals(5, ((Number) binding.below("ZiggfreedCommon", "MaxSize")).intValue(),
                "the Default shown is the pack's");
        assertTrue(binding.write(Map.of("ZiggfreedCommon.OwnerOnlyInvite", false)));
        binding.reload();
        assertFalse(inForce().ownerOnlyInvite());
        assertEquals(5, inForce().maxSize());
    }
}
