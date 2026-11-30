package com.ziggfreed.common.util;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * {@link JsonOverrideWriter#pruneEmptyGroups}: a Reset that empties a group leaves it out of the owner's entry, deepest
 * group first, and never touches a group that still holds a leaf or another entry.
 */
class JsonOverridePruneTest {

    @TempDir Path dir;

    private JsonObject read(Path file) throws IOException {
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    @Test
    void anEmptiedGroupGoesWithItsEmptiedParents() throws IOException {
        Path file = dir.resolve("tracks.json");
        Map<String, Object> leaves = new LinkedHashMap<>();
        leaves.put("Mmo_Skill.Gain.Rested.Multiplier", 3.0);
        leaves.put("Mmo_Skill.Cap", 150);
        assertTrue(JsonOverrideWriter.setLeaves(file, leaves));
        assertTrue(JsonOverrideWriter.setLeaf(file, "Mmo_Skill.Gain.Rested.Multiplier", null));
        assertTrue(JsonOverrideWriter.pruneEmptyGroups(file, "mmo_skill", List.of("Gain.Rested", "Gain")));
        JsonObject entry = read(file).getAsJsonObject("Mmo_Skill");
        assertFalse(entry.has("Gain"));
        assertEquals(150, entry.get("Cap").getAsInt());
    }

    @Test
    void aGroupThatStillHoldsALeafStays() throws IOException {
        Path file = dir.resolve("tracks.json");
        Map<String, Object> leaves = new LinkedHashMap<>();
        leaves.put("Mining.Gain.Rested.Multiplier", 3.0);
        leaves.put("Mining.Gain.Rested.PerHour", 10.0);
        leaves.put("Other.Gain.Rested", new LinkedHashMap<String, Object>());
        assertTrue(JsonOverrideWriter.setLeaves(file, leaves));
        assertTrue(JsonOverrideWriter.setLeaf(file, "Mining.Gain.Rested.Multiplier", null));
        assertTrue(JsonOverrideWriter.pruneEmptyGroups(file, "Mining", List.of("Gain.Rested", "Gain")));
        JsonObject root = read(file);
        assertEquals(10.0, root.getAsJsonObject("Mining").getAsJsonObject("Gain").getAsJsonObject("Rested")
                .get("PerHour").getAsDouble());
        // Another entry's empty group is not this entry's to take out.
        assertTrue(root.getAsJsonObject("Other").getAsJsonObject("Gain").has("Rested"));
    }
}
