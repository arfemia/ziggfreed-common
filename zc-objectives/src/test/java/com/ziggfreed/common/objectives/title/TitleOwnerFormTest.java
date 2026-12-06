package com.ziggfreed.common.objectives.title;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.ziggfreed.common.owner.OwnerFileBinding;

/**
 * The Titles owner form's binding: it lists every real title and never a skeleton another title stands on (its
 * {@code Abstract}), and it lets a form write both of the file's own switches and no other {@code $} key.
 */
class TitleOwnerFormTest {

    @AfterEach
    void clearFold() {
        TitleConfig.getInstance().mergePackLayer(Map.of());
        TitleConfig.getInstance().mergeOwnerLayer(Map.of());
    }

    @Test
    void theListingLeavesOutASkeletonAndKeepsTheTitlesOnIt() throws Exception {
        TitleAsset skeleton = TitleAssetTest.title("{ \"Abstract\": true, \"Order\": 5 }", "Yours_Founders");
        Map<String, TitleAsset> layer = new LinkedHashMap<>();
        layer.put("yours_founders", skeleton);
        layer.put("yours_founders_i", TitleAssetTest.title("{ \"Parent\": \"Yours_Founders\" }", "Yours_Founders_I",
                skeleton));
        layer.put("yours_plain", TitleAssetTest.title("{}", "Yours_Plain"));
        TitleConfig.getInstance().mergePackLayer(layer);

        Set<String> listed = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        listed.addAll(TitleOwnerForm.binding().entryIds());
        assertFalse(listed.contains("yours_founders"), "a skeleton is never listed: " + listed);
        assertTrue(listed.contains("yours_founders_i"), "a title standing on it is: " + listed);
        assertTrue(listed.contains("yours_plain"), listed.toString());
    }

    @Test
    void bothFileSwitchesAreTheFormsAndNoOtherDollarKey() {
        OwnerFileBinding binding = TitleOwnerForm.binding();
        assertEquals(List.of(TitleOwnerLayers.CHAT_KEY, TitleOwnerLayers.AUTO_SHOW_KEY), binding.reservedKeys());
        assertTrue(binding.reservesPath(TitleOwnerLayers.CHAT_KEY));
        assertTrue(binding.reservesPath(TitleOwnerLayers.AUTO_SHOW_KEY));
        assertFalse(binding.reservesPath("$SchemaVersion"));
        assertEquals(Boolean.TRUE, binding.below(null, TitleOwnerLayers.AUTO_SHOW_KEY), "on while unwritten");
        assertEquals(Boolean.FALSE, binding.below(null, TitleOwnerLayers.CHAT_KEY), "off while unwritten");
    }
}
