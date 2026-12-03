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

    @Test
    void aPackReorderIsFollowedByItsPrintAndAPackRowThatChangedRefusesItsReset() throws IOException {
        assertTrue(rows.putEntry("Epic_01", leaf("Chance.Base", 99.0)));
        // the pack moves its two rolls round
        pack.put("Epic", BsonDocument.parse("{\"Name\":\"Epic\",\"Loot\":{\"Rolls\":["
                + "{\"Grants\":{\"DropLists\":[\"B\"]}},"
                + "{\"Chance\":{\"Base\":10.0},\"Grants\":{\"DropLists\":[\"A\"],\"Commands\":[\"say hi {player}\"]},\"Pack\":\"extra\"}]}}"));
        assertTrue(rows.putEntry("Epic_01", leaf("Chance.Base", null)));
        assertEquals(10.0, ownerRows().get(0).getAsJsonObject().getAsJsonObject("Chance").get("Base").getAsDouble(),
                "Reset copies the packs' row this row is, wherever the packs moved it");
        // the pack changes that roll itself: no pack row is this one any more, so its Reset refuses
        pack.put("Epic", BsonDocument.parse("{\"Name\":\"Epic\",\"Loot\":{\"Rolls\":["
                + "{\"Grants\":{\"DropLists\":[\"B\"]}},"
                + "{\"Chance\":{\"Base\":12.0},\"Grants\":{\"DropLists\":[\"A\"]}}]}}"));
        assertTrue(rows.putEntry("Epic_01", leaf("Chance.Base", 50.0)));
        assertFalse(rows.putEntry("Epic_01", leaf("Chance.Base", null)), "no other row's value is copied");
        assertFalse(rows.removeEntry("Epic_01"), "and it stays a row the packs shipped");
    }

    @Test
    void aListChangedByHandIsTakenByItsPlaces() throws IOException {
        assertTrue(rows.putEntry("Epic_02", leaf("Chance.Base", 7.0)));
        JsonObject root = owner();
        JsonArray list = root.getAsJsonObject("Epic").getAsJsonObject("Loot").getAsJsonArray("Rolls");
        JsonElement first = list.remove(0);
        list.add(first);
        Files.writeString(file, root.toString(), StandardCharsets.UTF_8);
        // the kept identity no longer matches the list, so the first row now reads as the packs' first row
        assertEquals(10.0, ((Number) rows.below("Epic_01", "Chance.Base")).doubleValue());
    }

    @Test
    void aRowIdThatWouldSpellAnotherEntryTakesThreeDigits() throws IOException {
        pack.put("Epic_02", BsonDocument.parse("{\"Loot\":{\"Rolls\":[{}]}}"));
        assertEquals(List.of("Epic_01", "Epic_002", "Epic_02_01"), rows.entryIds());
        assertTrue(rows.putEntry("Epic_002", leaf("Chance.Base", 5.0)));
        assertEquals(5.0, ownerRows().get(1).getAsJsonObject().getAsJsonObject("Chance").get("Base").getAsDouble());
        assertEquals("Epic_002", OwnerRows.movedId(rows, "Epic_01", 2));
    }

    @Test
    void aMoveBeyondTheListIsHeldToItsLengthAndAJsonNullIsKept() throws IOException {
        Files.writeString(file, "{\"Epic\":{\"Loot\":{\"Rolls\":[{\"Chance\":{\"Base\":10.0},\"Mark\":null},{}]}}}",
                StandardCharsets.UTF_8);
        assertEquals("Epic_02", OwnerRows.movedId(rows, "Epic_01", 50));
        assertTrue(rows.putEntry("Epic_02", leaf("Chance.Base", 3.0)));
        assertTrue(ownerRows().get(0).getAsJsonObject().has("Mark"), "a null another row wrote is written back");
        assertTrue(ownerRows().get(0).getAsJsonObject().get("Mark").isJsonNull());
    }

    @Test
    void aMapOfRowsUnderARowIsEditedThroughItsParentRowInOneWrite() throws IOException {
        Path sets = dir.resolve("sets.json");
        BsonDocument kit = BsonDocument.parse("{\"Bonuses\":[{\"Pieces\":2,\"While\":[{\"Type\":\"Mine\"}],"
                + "\"StatModifiers\":{\"Armor\":[{\"Amount\":1.0},{\"Amount\":2.0}],\"Speed\":[{\"Amount\":3.0}]}}]}");
        OwnerFileBinding store = OwnerFileBinding.builder("test/sets.json", () -> sets)
                .entries(new OwnerFileBinding.Entries() {
                    @Override
                    @Nonnull
                    public List<String> ids() {
                        return List.of("Kit");
                    }

                    @Override
                    public boolean hasBelow(@Nonnull String id) {
                        return "Kit".equalsIgnoreCase(id);
                    }

                    @Override
                    @Nullable
                    public BsonDocument resolved(@Nonnull String id) {
                        return "Kit".equalsIgnoreCase(id) ? kit : null;
                    }

                    @Override
                    @Nullable
                    public BsonDocument belowResolved(@Nonnull String id) {
                        return resolved(id);
                    }

                    @Override
                    public boolean accepts(@Nullable String id) {
                        return AbstractKeyedAssetConfig.isOwnerEntryId(id);
                    }

                    @Override
                    public boolean put(@Nonnull Path path, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
                        return AbstractKeyedAssetConfig.putOwnerLeavesIn(path, id, leaves);
                    }

                    @Override
                    public boolean put(@Nonnull Path path, @Nonnull String id, @Nonnull Map<String, Object> leaves,
                            @Nonnull Map<String, Object> fileLeaves) {
                        return AbstractKeyedAssetConfig.putOwnerLeavesIn(path, id, leaves, fileLeaves);
                    }

                    @Override
                    public boolean remove(@Nonnull Path path, @Nonnull String id) {
                        return AbstractKeyedAssetConfig.removeOwnerEntryIn(path, id);
                    }
                }).build();
        OwnerFileBinding lines = OwnerRows.over(OwnerRows.over(store, "Bonuses"), "StatModifiers.*");
        assertEquals(List.of("Kit_01_Armor_01", "Kit_01_Armor_02", "Kit_01_Speed_01"), lines.entryIds());
        assertTrue(lines.putEntry("Kit_01_Armor_02", leaf("Amount", 9.0)));
        JsonObject tier = JsonParser.parseString(Files.readString(sets, StandardCharsets.UTF_8)).getAsJsonObject()
                .getAsJsonObject("Kit").getAsJsonArray("Bonuses").get(0).getAsJsonObject();
        assertEquals(9.0, tier.getAsJsonObject("StatModifiers").getAsJsonArray("Armor").get(1).getAsJsonObject()
                .get("Amount").getAsDouble());
        assertEquals(1.0, tier.getAsJsonObject("StatModifiers").getAsJsonArray("Armor").get(0).getAsJsonObject()
                .get("Amount").getAsDouble());
        assertTrue(tier.has("While"), "the tier's conditions are written back as they were");
        assertTrue(lines.putEntry("Kit_01_Luck", leaf("Amount", 4.0)), "a typed tier and stat adds a line");
        assertTrue(lines.entryIds().contains("Kit_01_Luck_01"));
        assertTrue(lines.putEntry("Kit_01_Armor_02", leaf("Amount", null)));
        assertEquals(2.0, ((Number) lines.below("Kit_01_Armor_02", "Amount")).doubleValue());
        assertFalse(lines.removeEntry("Kit_01_Armor_02"), "a line the packs ship is never removed");
        assertTrue(lines.removeEntry("Kit_01_Luck_01"), "a line the owner added is");
    }

    /**
     * A form's field lift over a row (zc-presentation's field {@code Lift}): a roll's {@code Chance} weights read and
     * write as words beside its Base through the keyed forms' own {@link OwnerLifts#formulaWeights}, the list written
     * whole with every other leaf of the row kept, and a Reset puts the packs' weights back.
     */
    @Test
    void aFieldsLiftReadsAndWritesARowsChanceWeightsThroughTheOneFormulaLift() throws IOException {
        pack.put("Lucky", BsonDocument.parse("{\"Loot\":{\"Rolls\":[{\"Chance\":{\"Base\":5.0,\"Factors\":["
                + "{\"Factor\":\"hytale:stat\",\"Param\":\"Luck\",\"Weight\":0.5}]},\"Grants\":{\"DropLists\":[\"L\"]}}]}}"));
        OwnerFileBinding lifted = OwnerLifts.withLifts(rows, List.of(OwnerLifts.formulaWeights("ChanceWeights", "Chance")));
        assertNotNull(lifted);
        assertEquals(List.of("Luck=0.5"), lifted.below("Lucky_01", "ChanceWeights"));
        assertEquals(5.0, ((Number) lifted.below("Lucky_01", "Chance.Base")).doubleValue(), "a plain path is the rows' own");

        assertTrue(lifted.putEntry("Lucky_01", leaf("ChanceWeights", List.of("Luck=0.75"))));
        JsonObject row = owner().getAsJsonObject("Lucky").getAsJsonObject("Loot").getAsJsonArray("Rolls").get(0)
                .getAsJsonObject();
        JsonObject chance = row.getAsJsonObject("Chance");
        assertEquals(0.75, chance.getAsJsonArray("Factors").get(0).getAsJsonObject().get("Weight").getAsDouble());
        assertEquals("Luck", chance.getAsJsonArray("Factors").get(0).getAsJsonObject().get("Param").getAsString());
        assertEquals(5.0, chance.get("Base").getAsDouble(), "the Base stays as the packs ship it");
        assertEquals("L", row.getAsJsonObject("Grants").getAsJsonArray("DropLists").get(0).getAsString());
        assertEquals(List.of("Luck=0.75"), wordsAt(lifted.ownerView(owner()), "Lucky_01"), "the owner's word reads back");

        assertTrue(lifted.putEntry("Lucky_01", leaf("ChanceWeights", null)));
        assertEquals(0.5, owner().getAsJsonObject("Lucky").getAsJsonObject("Loot").getAsJsonArray("Rolls").get(0)
                .getAsJsonObject().getAsJsonObject("Chance").getAsJsonArray("Factors").get(0).getAsJsonObject()
                .get("Weight").getAsDouble(), "a Reset puts the packs' weights back");
        assertFalse(lifted.putEntry("Lucky_01", leaf("ChanceWeights", List.of("Speed=2"))),
                "a factor the packs do not name cannot be added, so nothing is written");
    }

    @Nonnull
    private static List<String> wordsAt(@Nonnull JsonObject view, @Nonnull String id) {
        List<String> out = new ArrayList<>();
        view.getAsJsonObject(id).getAsJsonArray("ChanceWeights").forEach(word -> out.add(word.getAsString()));
        return out;
    }

    private static Map<String, Object> leaf(String path, Object value) {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put(path, value);
        return out;
    }
}
