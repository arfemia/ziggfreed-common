package com.ziggfreed.common.ui.form;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonObject;

/**
 * An owner folder (the quests', one {@code <Id>.json} per entry) reads to a form as one object keyed by file name; a
 * file that is not an object makes the whole read fail, so the form writes nothing over it.
 */
class OwnerFolderReadTest {

    @Test
    void eachJsonFileIsOneEntryUnderItsName(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("Gather_Copper.json"), "{ \"Enabled\": false }");
        Files.writeString(dir.resolve("notes.txt"), "not a quest");
        Files.writeString(dir.resolve("town.json"), "{ \"Repeat\": { \"MaxCompletions\": 2 } }");
        JsonObject root = OwnerFormPlan.readObject(dir);
        assertEquals(2, root.size());
        assertFalse(root.getAsJsonObject("Gather_Copper").get("Enabled").getAsBoolean());
        assertEquals(2, root.getAsJsonObject("town").getAsJsonObject("Repeat").get("MaxCompletions").getAsInt());
    }

    @Test
    void anEmptyOrMissingFolderIsNoEntries(@TempDir Path dir) throws Exception {
        assertTrue(OwnerFormPlan.readObject(dir).isEmpty());
        assertTrue(OwnerFormPlan.readObject(dir.resolve("absent")).isEmpty());
    }

    @Test
    void aFileThatIsNotAnObjectFailsTheRead(@TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("broken.json"), "[1, 2]");
        assertThrows(Exception.class, () -> OwnerFormPlan.readObject(dir));
    }
}
