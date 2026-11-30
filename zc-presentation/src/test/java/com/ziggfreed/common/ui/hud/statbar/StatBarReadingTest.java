package com.ziggfreed.common.ui.hud.statbar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.resource.ResourceCosts;

/**
 * A stat bar's {@code Reading} (the codec leaf and the library's height reading): a file naming a reading decodes it
 * in place of a stat, the library answers {@code ziggfreedcommon:height} in any case, and the height reads as the
 * whole block from the world's floor, its fill against the bar's own scale.
 */
class StatBarReadingTest {

    @Test
    void aBarDecodesItsReadingAndTheLibraryAnswersTheHeight() throws IOException {
        StatBarAsset bar = StatBarAsset.CODEC.decodeJsonAsset(RawJsonReader.fromJsonString(
                "{ \"Reading\": \" ZigGfreedCommon:Height \", \"Label\": \"yourmod.depth\" }"),
                new AssetExtraInfo<>(new AssetExtraInfo.Data(StatBarAsset.class, "Your_Depth", null)));
        assertEquals("ZigGfreedCommon:Height", bar.reading());
        assertNull(bar.stat(), "a reading needs no stat");
        assertTrue(StatBarReadings.known(bar.reading()), "the library answers its height reading, case aside");
        assertFalse(StatBarReadings.known("yourmod:nothing"));

        ResourceCosts.Level level = StatBarReadings.heightAt(42.7);
        assertEquals(42.0, level.value(), "the whole block the player stands at");
        assertEquals(0.0, level.min());
        assertEquals(StatBarReadings.HEIGHT_FULL_AT, level.max());
        assertEquals(42.0 / StatBarReadings.HEIGHT_FULL_AT, level.fraction(), 1e-9);
    }
}
