package com.ziggfreed.common.loot.reward;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.loot.FactorLookup;
import com.ziggfreed.common.loot.LootEngine;
import com.ziggfreed.common.loot.LootGrants;
import com.ziggfreed.common.loot.LootPool;
import com.ziggfreed.common.loot.Roll;

/**
 * The outlook reads what a pass would pay without rolling: its chance for an item is the chance a real pass over
 * the same tables pays at least one, checked here against a seeded run of {@link LootEngine#rollAndGrant}.
 */
class LootOutlookTest {

    private static Roll chanceRoll(double percent, String item, int count) {
        return Roll.of("Cycle", null, FactorFormula.of(percent, null, null), null, LootGrants.ofItem(item, count), null);
    }

    private static double measured(LootEngine.Resolved resolved, String trigger, String item, int passes) {
        Random random = new Random(7L);
        int hits = 0;
        for (int i = 0; i < passes; i++) {
            LootEngine.Sinks sinks = LootEngine.Sinks.builder().items((id, count) -> count).build();
            LootEngine.Result result = LootEngine.rollAndGrant(resolved.rolls(), resolved.pools(), trigger,
                    FactorLookup.none(), random::nextDouble, sinks);
            if (result.getItems().getOrDefault(item, 0) > 0) {
                hits++;
            }
        }
        return 100.0 * hits / passes;
    }

    @Test
    void twoIndependentRollsOfOneItemCombineAsTheRollsDo() {
        LootEngine.Resolved resolved = new LootEngine.Resolved(
                List.of(chanceRoll(30.0, "Gem", 1), chanceRoll(50.0, "Gem", 2)), List.of());

        double read = LootOutlook.chancePercent(resolved, "Cycle", true, "Gem", FactorLookup.none());

        assertEquals(65.0, read, 1e-6);
        assertEquals(read, measured(resolved, "Cycle", "Gem", 40000), 1.5);
        assertEquals(new LootOutlook.Band(0, 3), LootOutlook.band(resolved, "Cycle", true, "Gem", FactorLookup.none()));
    }

    @Test
    void aSureRollIsInTheLeastOfTheBandAndAtAHundredPercent() {
        LootEngine.Resolved resolved = new LootEngine.Resolved(
                List.of(Roll.of("Cycle", null, null, null, LootGrants.ofItem("Essence", 2), null)), List.of());

        List<LootOutlook.Odds> odds = LootOutlook.odds(resolved, "Cycle", true, FactorLookup.none());

        assertEquals(1, odds.size());
        assertEquals(100.0, odds.get(0).chancePercent(), 1e-6);
        assertEquals(new LootOutlook.Band(2, 2), odds.get(0).band());
    }

    @Test
    void aRollOfAnotherTriggerIsNotRead() {
        Roll other = Roll.of("Completion", null, null, null, LootGrants.ofItem("Essence", 2), null);
        LootEngine.Resolved resolved = new LootEngine.Resolved(List.of(other), List.of());

        assertTrue(LootOutlook.odds(resolved, "Cycle", true, FactorLookup.none()).isEmpty());
    }

    @Test
    void aPoolDrawIsReadAsPicksWithReplacement() {
        LootPool pool = LootPool.of(FactorFormula.of(2.0, null, null), new LootPool.Entry[] {
                LootPool.Entry.of(1.0, null, LootGrants.ofItem("Common", 1)),
                LootPool.Entry.of(3.0, null, LootGrants.ofItem("Rare", 1))});
        LootEngine.Resolved resolved = new LootEngine.Resolved(List.of(), List.of(pool));

        double read = LootOutlook.chancePercent(resolved, null, true, "Common", FactorLookup.none());

        assertEquals(43.75, read, 1e-6);
        assertEquals(read, measured(resolved, null, "Common", 40000), 1.5);
        assertEquals(new LootOutlook.Band(0, 2), LootOutlook.band(resolved, null, true, "Common", FactorLookup.none()));
    }

    @Test
    void theNextFloorCountsOnlyAStepThatPaysTheItemsAsked() {
        Roll.Ladder ladder = Roll.Ladder.of(
                new FactorFormula.Term[] {FactorFormula.Term.of("mymod:luck", null, 1.0)},
                new Roll.Ladder.Floor[] {
                        Roll.Ladder.Floor.of(0.0, LootGrants.ofItem("Common", 1), null),
                        Roll.Ladder.Floor.of(20.0, LootGrants.ofItem("Other", 1), null),
                        Roll.Ladder.Floor.of(40.0, LootGrants.ofItem("Wanted", 1), null)});
        LootEngine.Resolved resolved = new LootEngine.Resolved(
                List.of(Roll.of("Cycle", null, null, ladder, null, null)), List.of());
        FactorLookup luck = (factorId, param) -> 10.0;

        assertEquals(20.0, LootOutlook.nextFloor(resolved, "Cycle", "mymod:luck", null, luck, null), 1e-9);
        assertEquals(40.0, LootOutlook.nextFloor(resolved, "Cycle", "mymod:luck", null, luck,
                id -> "Wanted".equalsIgnoreCase(id)), 1e-9);
    }

    @Test
    void theNextFloorIsOnlyPromisedWhereTheTermsMostLetsAReadingReachIt() {
        Roll.Ladder ladder = Roll.Ladder.of(
                new FactorFormula.Term[] {FactorFormula.Term.of("mymod:luck", null, 1.0, 25.0)},
                new Roll.Ladder.Floor[] {
                        Roll.Ladder.Floor.of(20.0, LootGrants.ofItem("Near", 1), null),
                        Roll.Ladder.Floor.of(40.0, LootGrants.ofItem("Far", 1), null)});
        LootEngine.Resolved resolved = new LootEngine.Resolved(
                List.of(Roll.of("Cycle", null, null, ladder, null, null)), List.of());
        FactorLookup luck = (factorId, param) -> 10.0;

        assertEquals(20.0, LootOutlook.nextFloor(resolved, "Cycle", "mymod:luck", null, luck, null), 1e-9);
        assertNull(LootOutlook.nextFloor(resolved, "Cycle", "mymod:luck", null, luck,
                id -> "Far".equalsIgnoreCase(id)), "a reading past 25 counts as 25, so 40 is never reached");
    }
}
