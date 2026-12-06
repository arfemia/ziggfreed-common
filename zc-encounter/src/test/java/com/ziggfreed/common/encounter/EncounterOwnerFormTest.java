package com.ziggfreed.common.encounter;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** The Encounters form's rest after a defeat is held to an ISO-8601 length of time before it is written. */
class EncounterOwnerFormTest {

    @Test
    void aRestIsALengthOfTime() {
        assertTrue(EncounterOwnerForm.isDuration("P1D"));
        assertTrue(EncounterOwnerForm.isDuration("PT8H"));
        assertTrue(EncounterOwnerForm.isDuration("PT0S"));
        assertFalse(EncounterOwnerForm.isDuration("eight hours"));
        assertFalse(EncounterOwnerForm.isDuration("-PT1H"));
    }
}
