package com.ziggfreed.common.instance.leaderboard.statboard;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.ziggfreed.common.encounter.asset.OwnerLeafChecks;
import com.ziggfreed.common.owner.OwnerLift;

/** The Record Periods form's typed words are read the way a period reads them, so a refused one writes nothing. */
class StatPeriodFormTest {

    @Test
    void zonesAndDatesAreReadLikeThePeriodReadsThem() {
        assertTrue(StatPeriodForm.isZone("America/New_York"));
        assertFalse(StatPeriodForm.isZone("Mars/Olympus"));
        assertTrue(StatPeriodForm.isDateTime("2026-10-12T00:00"));
        assertFalse(StatPeriodForm.isDateTime("2026-10-12"));
    }

    @Test
    void theCheckedLiftWritesAGoodWordRefusesABadOneAndResetsABlank() {
        OwnerLift lift = OwnerLeafChecks.checked("From", StatPeriodForm::isDateTime, "is not a date");
        OwnerLift.Entry none = new OwnerLift.Entry(new JsonObject(), new JsonObject(), new JsonObject());
        assertEquals(Map.of("From", "2026-10-12T00:00"), lift.lower("From", " 2026-10-12T00:00 ", none));
        assertTrue(lift.lower("From", "", none).containsKey("From"));
        assertEquals(null, lift.lower("From", null, none).get("From"));
        assertThrows(IllegalArgumentException.class, () -> lift.lower("From", "tomorrow", none));
    }
}
