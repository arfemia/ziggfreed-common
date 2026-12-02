package com.ziggfreed.common.owner;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDocument;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;

/**
 * The rows kind over a fake keyed store whose owner file is real: a row is an entry, an edit writes the list whole as the
 * owner's raw rows, every other row and leaf survives as written, a row keeps its identity through a move, and a row the
 * packs ship is reset and never removed.
 */
class OwnerRowsTest {

    private static final String LIST = "Loot.Rolls";

    @TempDir
    Path dir;

    private Path file;
    private final Map<String, BsonDocument> pack = new LinkedHashMap<>();
    private String refusal;
    private OwnerFileBinding rows;

    private static final String SHIPPED = "{\"Name\":\"Epic\",\"Loot\":{\"Rolls\":["
            + "{\"Chance\":{\"Base\":10.0},\"Grants\":{\"DropLists\":[\"A\"],\"Commands\":[\"say hi {player}\"]},\"Pack\":\"extra\"},"
            + "{\"Grants\":{\"DropLists\":[\"B\"]}}]}}";

    @BeforeEach
    void setUp() {
        file = dir.resolve("rarities.json");
        pack.put("Epic", BsonDocument.parse(SHIPPED));
        OwnerFileBinding parent = OwnerFileBinding.builder("test/rarities.json", () -> file)
                .entries(new OwnerFileBinding.Entries() {
                    @Override
                    @Nonnull
                    public List<String> ids() {
                        return new ArrayList<>(pack.keySet());
                    }

                    @Override
                    public boolean hasBelow(@Nonnull String id) {
                        return pack.containsKey(id);
                    }

                    @Override
                    @Nullable
                    public BsonDocument resolved(@Nonnull String id) {
                        return pack.get(id);
                    }

                    @Override
                    @Nullable
                    public BsonDocument belowResolved(@Nonnull String id) {
                        return pack.get(id);
                    }

                    @Override
                    @Nullable
                    public String refuses(@Nonnull String id, @Nonnull BsonDocument candidate) {
                        return refusal;
                    }

                    @Override
                    public boolean accepts(@Nullable String id) {
                        return id != null && id.matches("[A-Za-z][A-Za-z0-9_]*");
                    }

                    @Override
                    public boolean put(@Nonnull Path path, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
                        return AbstractKeyedAssetConfig.putOwnerLeavesIn(path, id, leaves);
                    }

                    @Override
                    public boolean remove(@Nonnull Path path, @Nonnull String id) {
                        return AbstractKeyedAssetConfig.removeOwnerEntryIn(path, id);
                    }
                }).build();
        rows = OwnerRows.over(parent, LIST);
        OwnerFileBindings.clearForTests();
        OwnerFileBindings.register(parent);
    }

    private JsonObject owner() throws IOException {
        return JsonParser.parseString(Files.readString(file, StandardCharsets.UTF_8)).getAsJsonObject();
    }

    private JsonArray ownerRows() throws IOException {
        return owner().getAsJsonObject("Epic").getAsJsonObject("Loot").getAsJsonArray("Rolls");
    }

    private static JsonElement packRow(int place) {
        return JsonParser.parseString(SHIPPED).getAsJsonObject().getAsJsonObject("Loot").getAsJsonArray("Rolls")
                .get(place - 1);
    }

    @Test
    void everyRowIsAnEntryNamedByItsParentAndPlace() {
        assertEquals(List.of("Epic_01", "Epic_02"), rows.entryIds());
        assertTrue(rows.entryHasBelow("Epic_02"));
        assertFalse(rows.entryHasBelow("Epic_03"));
        assertNotNull(rows.entry("Epic_01"));
        assertNull(rows.entry("Epic_03"));
        assertEquals(10.0, ((Number) rows.below("Epic_01", "Chance.Base")).doubleValue());
    }

    @Test
    void anEditWritesTheWholeListAndEveryOtherRowSurvives() throws IOException {
        assertTrue(rows.putEntry("Epic_02", leaf("Chance.Base", 25.0)));
        JsonArray list = ownerRows();
        assertEquals(2, list.size());
        assertEquals(packRow(1), list.get(0), "the other row, its commands and an unknown leaf, as the packs ship it");
        assertEquals(25.0, list.get(1).getAsJsonObject().getAsJsonObject("Chance").get("Base").getAsDouble());
        assertEquals("Epic", owner().keySet().iterator().next(), "the entry's other keys and the file's are untouched");
    }

    @Test
    void aSecondEditReadsTheOwnersRawRowsSoALeafTheCodecDoesNotKnowIsKept() throws IOException {
        assertTrue(rows.putEntry("Epic_01", leaf("Chance.Base", 11.0)));
        // the owner (or a pack author) writes a leaf and a comment the form and codec know nothing of
        JsonObject root = owner();
        JsonObject first = root.getAsJsonObject("Epic").getAsJsonObject("Loot").getAsJsonArray("Rolls").get(0)
                .getAsJsonObject();
        first.addProperty("$Comment", "mine");
        first.addProperty("Mystery", 7);
        Files.writeString(file, root.toString(), StandardCharsets.UTF_8);
        assertTrue(rows.putEntry("Epic_02", leaf("Chance.Base", 3.0)));
        JsonObject kept = ownerRows().get(0).getAsJsonObject();
        assertEquals("mine", kept.get("$Comment").getAsString());
        assertEquals(7, kept.get("Mystery").getAsInt());
    }

    @Test
    void aNullLeafPutsTheRowBackToThePacksRowOfItsIdentity() throws IOException {
        assertTrue(rows.putEntry("Epic_01", leaf("Chance.Base", 99.0)));
        assertTrue(rows.putEntry("Epic_01", leaf("Chance.Base", null)));
        assertEquals(10.0, ownerRows().get(0).getAsJsonObject().getAsJsonObject("Chance").get("Base").getAsDouble());
        assertTrue(rows.putEntry("Epic_02", leaf("Chance.Base", 4.0)));
        assertTrue(rows.putEntry("Epic_02", leaf("Chance.Base", null)));
        assertFalse(ownerRows().get(1).getAsJsonObject().has("Chance"), "the packs' row has none, so the leaf and its empty group go");
    }

    @Test
    void aParentIdAppendsAnAddedRowAndAPositionMovesOne() throws IOException {
        assertTrue(rows.putEntry("Epic", leaf("Grants.DropLists", List.of("C"))));
        assertEquals(3, ownerRows().size());
        assertFalse(rows.entryHasBelow("Epic_03"), "an added row is not a pack row");
        assertTrue(rows.putEntry("Epic_03", leaf("Position", 1)));
        assertEquals("C", ownerRows().get(0).getAsJsonObject().getAsJsonObject("Grants").getAsJsonArray("DropLists")
                .get(0).getAsString());
    }

    @Test
    void aPackRowKeepsItsIdentityThroughAMoveSoItIsStillResetAndNeverRemoved() throws IOException {
        assertTrue(rows.putEntry("Epic", leaf("Grants.DropLists", List.of("C"))));
        assertTrue(rows.putEntry("Epic_03", leaf("Position", 1)));
        // now: added C, pack 1, pack 2
        assertFalse(rows.entryHasBelow("Epic_01"), "the added row, now first, is still an added row");
        assertTrue(rows.entryHasBelow("Epic_02"));
        assertTrue(rows.entryHasBelow("Epic_03"));
        assertFalse(rows.removeEntry("Epic_02"), "a row the packs ship is never removed, wherever it sits");
        assertEquals(3, ownerRows().size());
        assertTrue(rows.putEntry("Epic_02", leaf("Chance.Base", 77.0)));
        assertTrue(rows.putEntry("Epic_02", leaf("Chance.Base", null)));
        assertEquals(10.0, ownerRows().get(1).getAsJsonObject().getAsJsonObject("Chance").get("Base").getAsDouble(),
                "Reset reads the packs' first row, not whatever sat at the place");
        assertTrue(rows.removeEntry("Epic_01"));
        assertEquals(2, ownerRows().size());
    }

    @Test
    void aHandWrittenListLongerThanThePacksTreatsItsExtraRowsAsAdded() throws IOException {
        Files.writeString(file, "{\"Epic\":{\"Loot\":{\"Rolls\":[{},{},{\"Grants\":{\"DropLists\":[\"X\"]}}]}}}",
                StandardCharsets.UTF_8);
        assertTrue(rows.entryHasBelow("Epic_02"));
        assertFalse(rows.entryHasBelow("Epic_03"), "no pack row sits behind the third place");
        assertTrue(rows.removeEntry("Epic_03"));
    }

    @Test
    void aRowTheCodecRefusesWritesNothing() {
        refusal = "not a roll";
        assertFalse(rows.putEntry("Epic_01", leaf("Chance.Base", 5.0)));
        assertFalse(Files.exists(file));
    }

    @Test
    void theHundredthRowIsRefusedAndNothingWraps() throws IOException {
        for (int k = 0; k < 97; k++) {
            assertTrue(rows.putEntry("Epic", leaf("Grants.DropLists", List.of("R" + k))));
        }
        assertEquals(99, ownerRows().size());
        assertTrue(OwnerRows.full(rows, "Epic"));
        assertFalse(rows.putEntry("Epic", leaf("Grants.DropLists", List.of("one too many"))));
        assertEquals(99, ownerRows().size());
    }

    @Test
    void anIdNamingNoEntryIsNeverMadeIntoOne() {
        assertFalse(rows.acceptsEntryId("Nope"));
        assertFalse(rows.putEntry("Nope", leaf("Grants.DropLists", List.of("X"))));
        assertFalse(Files.exists(file));
    }

    @Test
    void aFormFileNamingAListIsDerivedFromItsKeyedParent() {
        OwnerFileBinding derived = OwnerFileBindings.find("test/rarities.json#Loot.Rolls");
        assertNotNull(derived);
        assertEquals(List.of("Epic_01", "Epic_02"), derived.entryIds());
        assertNull(OwnerFileBindings.find("test/nothing.json#Loot.Rolls"));
        OwnerFileBindings.clearForTests();
    }

    private static Map<String, Object> leaf(String path, Object value) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put(path, value);
        return out;
    }
}
