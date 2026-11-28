package com.ziggfreed.common.almanac.docs;

import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * Fails the build when the committed schema reference ({@code SCHEMA.md} at this module's root) lags the Almanac page
 * and part codecs: zc-progression's {@code SchemaDocDriftTest}, over {@link AlmanacSchemaDocs}.
 *
 * <p>{@link AlmanacSchemaDocs#DOCUMENT}'s {@code render()} is the single source of truth for both the committed file
 * (regenerated with {@code :zc-almanac:generateSchemaDocs}) and this comparison, so the two can never drift from the
 * codecs independently, only from each other, which is exactly what this catches.
 */
class SchemaDocDriftTest {

    private static final Path SCHEMA_FILE = Path.of("SCHEMA.md");

    /** Compares on LF alone, so a checkout handing out platform line endings never fails on what no one wrote. */
    private static String normalized(String text) {
        return text.replace("\r\n", "\n");
    }

    @Test
    void committedSchemaMdMatchesTheLiveCodecs() throws IOException {
        String expected = normalized(AlmanacSchemaDocs.DOCUMENT.render());

        if (!Files.exists(SCHEMA_FILE)) {
            fail("Missing " + SCHEMA_FILE.toAbsolutePath()
                    + " - run `:zc-almanac:generateSchemaDocs` through the lane and commit the result.");
            return;
        }

        String actual = normalized(Files.readString(SCHEMA_FILE, StandardCharsets.UTF_8));
        assertTrue(expected.equals(actual),
                () -> SCHEMA_FILE + " is stale (drifted from the live asset codecs). "
                        + "Run `:zc-almanac:generateSchemaDocs` through the lane and commit the regenerated file.\n"
                        + "Expected length=" + expected.length() + ", committed length=" + actual.length());
    }

    @Test
    void everyRootTypeRendersAtLeastOneField() {
        Map<String, Object> model = AlmanacSchemaDocs.DOCUMENT.renderModel();
        Object types = model.get("types");
        assertTrue(types instanceof Map<?, ?>, "the model renders its types");
        Map<?, ?> rendered = (Map<?, ?>) types;

        assertTrue(rendered.size() == AlmanacSchemaDocs.DOCUMENT.rootTypeNames().size(),
                "expected one rendered entry per registered root type");

        for (String name : AlmanacSchemaDocs.DOCUMENT.rootTypeNames()) {
            Object typeDoc = rendered.get(name);
            assertTrue(typeDoc instanceof Map<?, ?>, name + " did not render");
            Object fields = ((Map<?, ?>) typeDoc).get("fields");
            assertTrue(fields instanceof List<?> list && !list.isEmpty(), name + " rendered zero fields");
        }
    }
}
