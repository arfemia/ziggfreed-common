package com.ziggfreed.common.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Map;

import org.bson.BsonDocument;
import org.junit.jupiter.api.Test;

/**
 * The number a sentence quotes from a file ({@link AssetNumbers}): a sum over places in files, a field its file does
 * not write taken from the {@code Parent}'s as the engine inherits it, and nothing at all where a part of it cannot be
 * read.
 */
class AssetNumbersTest {

    private static final Map<String, String> FILES = Map.of(
            "Test/Moves/Spin", "{\"Parent\": \"Any_Move\", \"Hits\": [{\"Angle\": 30}, {\"Angle\": 45}], "
                    + "\"Pull\": {\"Force\": 6}, \"Next\": {\"0\": \"Quick\", \"0.8\": \"Full\"}, \"Name\": \"Spin\"}",
            "Test/Moves/Any_Move", "{\"RunTime\": 2, \"Hits\": [{\"Angle\": 5, \"Reach\": 9}], "
                    + "\"Pull\": {\"Force\": 1, \"Radius\": 4}}",
            "Test/Moves/Loop", "{\"Parent\": \"Loop\"}",
            "Test/Moves/Chain", "{\"Steps\": [{\"Marks\": [\"Two\"], \"Next\": {\"Time\": 8}, "
                    + "\"Failed\": {\"Marks\": [\"One\"], \"Next\": {\"Time\": 6}, \"Failed\": {\"Time\": 4}}}, "
                    + "{\"Mark\": \"Two\", \"Radius\": 3}], \"Twice\": [{\"Mark\": \"A\"}, {\"Mark\": \"A\"}], "
                    + "\"Factors\": [{\"Param\": \"A/B.C\", \"Weight\": 0.5}, {\"Param\": \"D\", \"Weight\": 2}]}",
            "test/procs.json/Riposte", "{\"Cooldown\": {\"Seconds\": {\"Base\": 12, \"Factors\": []}}}");

    private static Double read(String sum) {
        return AssetNumbers.read(sum, (store, id) -> {
            String file = FILES.get(store + "/" + id);
            return file == null ? null : BsonDocument.parse(file);
        });
    }

    @Test
    void aPlaceReadsItsNumberAListsByItsPlaceAndAFormulasBase() {
        assertEquals(45.0, read("Test/Moves/Spin.Hits.1.Angle"));
        assertEquals(12.0, read("test/procs.json/Riposte.Cooldown.Seconds"));
        assertEquals(0.8, read("Test/Moves/Spin.Next[Full]"), "the key a value stands under");
    }

    @Test
    void aStepNamedByWhatItHoldsIsFoundWhereverItStands() {
        assertEquals(8.0, read("Test/Moves/Chain.Steps[Marks=Two].Next.Time"));
        assertEquals(6.0, read("Test/Moves/Chain.Steps[Marks=One].Next.Time"), "however deep");
        assertEquals(4.0, read("Test/Moves/Chain.Steps[Marks=Two].Failed[Marks=One].Failed.Time"));
        assertEquals(0.5, read("Test/Moves/Chain.Factors[Param=A/B.C].Weight"), "a dot in brackets parts no step");
        assertEquals(3.0, read("Test/Moves/Chain.Steps.Radius"), "the one entry that writes the field");
        for (String place : new String[] {"Twice[Mark=A].Time", "Steps[Marks=None].Next.Time", "Factors.Weight"}) {
            assertNull(read("Test/Moves/Chain." + place), place + ": none, or more than one");
        }
    }

    @Test
    void whatAnOwnerWroteOverAFileIsReadFirstAndOverThatFileAlone() {
        AssetNumbers.Source files = new AssetNumbers.Source() {
            @Override
            public BsonDocument read(String store, String id) {
                return BsonDocument.parse(FILES.get(store + "/" + id));
            }

            @Override
            public BsonDocument owner(String store, String id) {
                return switch (id) {
                    case "Spin" -> BsonDocument.parse("{\"Pull\": {\"Force\": 9}}");
                    case "Any_Move" -> BsonDocument.parse("{\"RunTime\": 50}");
                    default -> null;
                };
            }
        };
        assertEquals(9.0, AssetNumbers.read("Test/Moves/Spin.Pull.Force", files));
        assertEquals(4.0, AssetNumbers.read("Test/Moves/Spin.Pull.Radius", files), "a field the owner left alone");
        assertEquals(2.0, AssetNumbers.read("Test/Moves/Spin.RunTime", files), "the Parent as its pack writes it");
        assertEquals(50.0, AssetNumbers.read("Test/Moves/Any_Move.RunTime", files));
    }

    @Test
    void aFieldAFileLeavesOutIsItsParentsButAListIsTakenWhole() {
        assertEquals(2.0, read("Test/Moves/Spin.RunTime"));
        assertEquals(4.0, read("Test/Moves/Spin.Pull.Radius"), "an object is inherited field by field");
        assertEquals(6.0, read("Test/Moves/Spin.Pull.Force"));
        assertNull(read("Test/Moves/Spin.Hits.0.Reach"), "a list the file writes is its own");
    }

    @Test
    void aSumIsWorkedOutInTheUsualOrderToTwoPlaces() {
        assertEquals(7.0, read("1 + Test/Moves/Spin.Pull.Force * Test/Moves/Spin.RunTime / 2"));
        assertEquals(14.0, read("( 1 + Test/Moves/Spin.Pull.Force ) * 2"));
        assertEquals(1.0, read("6 - 3 - 2"));
        assertEquals(0.33, read("1 / 3"));
    }

    @Test
    void whatCannotBeReadIsNoNumberNeverAZero() {
        for (String sum : new String[] {"", "Test/Moves/None.RunTime", "Test/Moves/Spin.Pul.Force",
                "Test/Moves/Spin.Hits.7.Angle", "Test/Moves/Spin.Name", "Test/Moves/Spin.Next[None]",
                "Test/Moves/Spin", "Test/Moves/Loop.RunTime", "1 +", "( 1 + 2", "1 2", "1 / 0"}) {
            assertNull(read(sum), sum);
        }
    }
}
