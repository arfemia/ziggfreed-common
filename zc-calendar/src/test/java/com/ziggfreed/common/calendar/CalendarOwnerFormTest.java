package com.ziggfreed.common.calendar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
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

import com.ziggfreed.common.calendar.asset.CalendarOwnerLayers;
import com.ziggfreed.common.owner.OwnerFileBinding;

/**
 * The Calendar form's binding: the file's {@code $Enabled} is its one reserved setting and reads true unwritten, a typed
 * day that is no real {@code MM-DD} writes nothing, and a real one lands in the event's own entry.
 */
class CalendarOwnerFormTest {

    @TempDir
    Path dir;

    @BeforeEach
    void pointAtTheTempDirectory() {
        CalendarOwnerLayers.setDirectory(dir);
    }

    @AfterEach
    void putTheDirectoryBack() {
        CalendarOwnerLayers.setDirectory(CalendarOwnerLayers.DEFAULT_DIRECTORY);
    }

    private String file() throws IOException {
        Path file = dir.resolve(CalendarOwnerLayers.FILE);
        return Files.exists(file) ? Files.readString(file, StandardCharsets.UTF_8) : "";
    }

    @Test
    void theGlobalSwitchReadsOnUnwrittenAndWritesAtTheRoot() throws IOException {
        OwnerFileBinding binding = CalendarOwnerForm.binding();
        assertEquals(Boolean.TRUE, binding.below(null, "$Enabled"));
        assertTrue(binding.reservesPath("$Enabled"));
        assertTrue(binding.write(Map.of("$Enabled", false)));
        assertTrue(file().contains("\"$Enabled\": false"), file());
        assertFalse(binding.reservesPath("$Other"));
    }

    @Test
    void aDayThatIsNoRealDayWritesNothing() throws IOException {
        OwnerFileBinding binding = CalendarOwnerForm.binding();
        assertFalse(binding.putEntry("Spring_Fair", Map.of("Window.Start", "13-45")));
        assertFalse(binding.putEntry("Spring_Fair", Map.of("Window.End", "5-1")));
        assertEquals("", file());
        assertTrue(binding.putEntry("Spring_Fair", Map.of("Window.Start", "03-01", "Enabled", false)));
        assertTrue(file().contains("03-01"), file());
    }

    @Test
    void badDayNamesTheFirstLeafThatDoesNotRead() {
        assertNull(CalendarOwnerForm.badDay(Map.of("Window.Start", "10-31", "Window.End", "")));
        assertEquals("Window.End", CalendarOwnerForm.badDay(Map.of("Window.End", "02-30")));
        assertEquals("Clock", CalendarOwnerForm.badDay(Map.of("Clock", "Mars/Olympus")));
        assertNull(CalendarOwnerForm.badDay(Map.of("Clock", "Europe/Paris")));
    }
}
