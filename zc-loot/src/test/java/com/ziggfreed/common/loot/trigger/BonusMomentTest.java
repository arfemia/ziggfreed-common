package com.ziggfreed.common.loot.trigger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Set;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.loot.reward.MomentItems;

/** How a bonus moment is spelled in a row, and which collectors its pass carries. */
class BonusMomentTest {

    @Test
    void eachMomentIsSpelledTheWayARowWritesIt() {
        assertEquals("BreakBlock", BonusMoment.BREAK_BLOCK.token());
        assertEquals("KillMob", BonusMoment.KILL_MOB.token());
        assertEquals("PickupItem", BonusMoment.PICKUP_ITEM.token());
        assertEquals("WorkStation", BonusMoment.WORK_STATION.token());
        assertEquals("BreakBlock, KillMob, PickupItem, WorkStation", BonusMoment.tokens());
    }

    @Test
    void caseAndUnderscoresAreForgiven() {
        assertEquals(BonusMoment.PICKUP_ITEM, BonusMoment.parse("PickupItem"));
        assertEquals(BonusMoment.PICKUP_ITEM, BonusMoment.parse("Pickup_Item"));
        assertEquals(BonusMoment.KILL_MOB, BonusMoment.parse(" killmob "));
        assertEquals(BonusMoment.BREAK_BLOCK, BonusMoment.parse("BREAK_BLOCK"));
        assertEquals(BonusMoment.WORK_STATION, BonusMoment.parse("work_station"));
    }

    @Test
    void anythingElseNamesNoMoment() {
        assertNull(BonusMoment.parse(null));
        assertNull(BonusMoment.parse(""));
        assertNull(BonusMoment.parse("  _ "));
        assertNull(BonusMoment.parse("Sneeze"));
    }

    @Test
    void onlyAHarvestCarriesTheCopyCollector() {
        assertEquals(Set.of(MomentItems.class), BonusMoment.PICKUP_ITEM.carries());
        assertEquals(Set.of(), BonusMoment.BREAK_BLOCK.carries());
        assertEquals(Set.of(), BonusMoment.KILL_MOB.carries());
        assertEquals(Set.of(), BonusMoment.WORK_STATION.carries());
        assertEquals(Set.of(), BonusMoment.WORK_STATION.libraryCarries(), "a station names no stack and stands no chest");
    }
}
