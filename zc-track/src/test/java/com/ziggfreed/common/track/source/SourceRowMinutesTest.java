package com.ziggfreed.common.track.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.track.curve.PaceTable;

/** A row priced in minutes pays what it shows, rises with the band, and is never both flat and minutes. */
class SourceRowMinutesTest {

    private static final PaceTable PACE = PaceTable.of(Map.of("1", 16000.0, "30", 38000.0));

    @Test
    void aMinutesRowPaysTheBandAtTheLevelAndShowsTheSame() {
        SourceRow row = SourceRow.ofMinutes(0.5, null, null, null);
        assertTrue(row.inMinutes());
        assertEquals(PACE.worth(0.5, 1), row.payFor(1, 0, PACE, 1), 1e-9);
        assertEquals(row.payFor(1, 0, PACE, 30), row.valueAt(PACE, 30), 1e-9, "what a screen shows is what is paid");
        assertTrue(row.payFor(1, 0, PACE, 30) > row.payFor(1, 0, PACE, 1), "the row rises with the band");
    }

    @Test
    void aFlatRowIsUnchangedAndAsksNoPace() {
        SourceRow row = SourceRow.of(12.0, null, null);
        assertFalse(row.inMinutes());
        assertEquals(12.0, row.payFor(1, 0, PACE, 30), 1e-9);
        assertEquals(12.0, row.payFor(1, 0), 1e-9);
    }

    @Test
    void aPerPointMinutesRowMultipliesTheAmount() {
        SourceRow row = SourceRow.ofMinutes(null, 0.01, null, null);
        assertEquals(PACE.worth(0.01 * 7, 30), row.payFor(7, 0, PACE, 30), 1e-9);
        assertTrue(TrackSourceForm.perPointMinutes(row));
    }

    @Test
    void aRowWritingBothPaysItsFlatAmountAndIsMixed() {
        SourceRow row = SourceRow.ofMinutes(1.0, null, null, null).withDefaultMax(null);
        SourceRow mixed = SourceRow.merged(SourceRow.of(5.0, null, null), 1.0, null);
        assertFalse(row.mixed());
        assertTrue(mixed.mixed());
        assertFalse(mixed.inMinutes());
        assertEquals(5.0, mixed.payFor(1, 0, PACE, 30), 1e-9);
    }

    @Test
    void aMinutesRowKeepsItsMinutesWhenTheSourceCapsIt() {
        SourceRow capped = SourceRow.ofMinutes(0.5, null, null, null).withDefaultMax(10.0);
        assertTrue(capped.inMinutes());
        assertEquals(10.0, capped.max(), 0.0);
    }

    @Test
    void theFormListsMinutesRowsApartFromFlatOnes() {
        Map<String, SourceRow> rows = new LinkedHashMap<>();
        rows.put("*Sprint*", SourceRow.ofMinutes(0.045, null, null, null));
        rows.put("*Swim*", SourceRow.of(20.0, null, null));
        assertEquals(List.of("*Sprint*=0.045"), TrackSourceForm.minuteWords(rows));
        assertEquals(List.of("*Swim*=20"), TrackSourceForm.rowWords(rows));
    }

    @Test
    void anOwnerWordInMinutesWritesAMinutesRowWithoutAFlatLeaf() {
        Map<String, SourceRow> now = Map.of("*Sprint*", SourceRow.ofMinutes(0.045, null, null, 7));
        Map<String, Object> written = TrackSourceForm.changedMinuteRows(
                TrackSourceForm.parseRows(List.of("*Sprint*=0.09@7")), now, now);
        @SuppressWarnings("unchecked")
        Map<String, Object> row = (Map<String, Object>) written.get("*Sprint*");
        assertEquals(0.09, (Double) row.get("Minutes"), 1e-12);
        assertFalse(row.containsKey("Xp"));
        assertEquals(7, row.get("Level"));
    }

    @Test
    void savingOneKindClearsTheOtherEvenWhenThePackHoldsIt() {
        TrackSourceAsset pack = TrackSourceAsset.of("s", "t", null, 5.0, null, null);
        Map<String, Object> leaves = new LinkedHashMap<>();
        leaves.put("Minutes", 2.0);
        TrackSourceForm.exclusiveKinds(leaves, pack);
        assertEquals(0.0, (Double) leaves.get("Xp"), 0.0, "an inherited Xp is written as an explicit 0");
        assertEquals(2.0, (Double) leaves.get("Minutes"), 0.0);

        Map<String, Object> flat = new LinkedHashMap<>();
        flat.put("Xp", 7.0);
        TrackSourceForm.exclusiveKinds(flat, pack);
        assertFalse(flat.containsKey("Minutes"), "nothing to clear where the pack holds no minutes");
    }

    @Test
    void aSaveCarryingBothKindsKeepsTheOneThatMoved() {
        TrackSourceAsset pack = TrackSourceAsset.of("s", "t", null, 5.0, null, null);
        Map<String, Object> leaves = new LinkedHashMap<>();
        leaves.put("Xp", 5.0);
        leaves.put("Minutes", 2.0);
        TrackSourceForm.exclusiveKinds(leaves, pack);
        assertEquals(0.0, (Double) leaves.get("Xp"), 0.0);
        assertEquals(2.0, (Double) leaves.get("Minutes"), 0.0);
    }
}
