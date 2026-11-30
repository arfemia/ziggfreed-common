package com.ziggfreed.common.track.source;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Which kinds the kill and hit switches govern: the library's own, a mod's registered, and nothing else. */
class TrackSourceKindsTest {

    @Test
    void theLibraryNamesAKillAndAHitAndAModAddsItsOwn() {
        assertTrue(TrackSourceKinds.isKill("kill_entity"));
        assertTrue(TrackSourceKinds.isHit("DEAL_DAMAGE"));
        assertFalse(TrackSourceKinds.isKill("Test_Mod_Hit"));
        TrackSourceKinds.hit("Test_Mod_Hit");
        assertTrue(TrackSourceKinds.isHit("TEST_MOD_HIT"));
        assertFalse(TrackSourceKinds.isKill("BREAK_BLOCK"));
        assertFalse(TrackSourceKinds.isHit("BREAK_BLOCK"));
    }

    @Test
    void aKindThatIsNeitherAlwaysPays() {
        assertTrue(TrackSourceKinds.pays("BREAK_BLOCK"));
        assertTrue(TrackSourceKinds.pays(null));
    }
}
