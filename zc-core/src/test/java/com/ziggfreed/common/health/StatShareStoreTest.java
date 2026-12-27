package com.ziggfreed.common.health;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * A player who left a round came home at the round's health against their own larger maximum. What they are owed is
 * the share they went in with, it only ever raises them, and a record left by a restart is read back.
 */
class StatShareStoreTest {

    @Test
    void aStatComesBackToItsShareOfTheMaximumItHasNow() {
        float share = StatShareStore.shareOf(450f, 600f);
        assertEquals(450f, StatShareStore.raisedTo(100f, 600f, share), 0.01f);
        assertEquals(600f, StatShareStore.raisedTo(100f, 600f, StatShareStore.shareOf(600f, 600f)), 0.01f);
    }

    @Test
    void aStatIsNeverLoweredAndAnEmptyOneIsNotKept() {
        assertEquals(500f, StatShareStore.raisedTo(500f, 600f, 0.5f), 0.01f);
        assertEquals(40f, StatShareStore.raisedTo(40f, 600f, null), 0.01f);
        assertEquals(0f, StatShareStore.shareOf(0f, 100f));
        assertEquals(0f, StatShareStore.shareOf(5f, 0f));
    }

    @Test
    void aRecordLeftOnDiskIsHeldAfterARestart(@TempDir Path dir) throws Exception {
        UUID player = UUID.randomUUID();
        Files.writeString(dir.resolve("shares.json"),
                "{\"version\":1,\"players\":{\"" + player + "\":{\"Health\":0.75},\"not-a-uuid\":{\"Health\":1.0}}}",
                StandardCharsets.UTF_8);
        StatShareStore store = new StatShareStore("shares");
        store.init(dir);
        assertTrue(store.has(player));
        assertFalse(store.has(UUID.randomUUID()));
    }
}
