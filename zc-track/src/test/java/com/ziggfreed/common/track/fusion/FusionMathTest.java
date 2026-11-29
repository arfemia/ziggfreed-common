package com.ziggfreed.common.track.fusion;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Set;
import java.util.function.ToDoubleBiFunction;

import org.junit.jupiter.api.Test;

/**
 * The fusion's one composition, as pure logic (R660): the fused cast pays from the pool of the part that waits longer,
 * the larger of the two costs restated there plus the share; it waits the longer cooldown plus the share, never under
 * the floor; and its chain runs the first part at the press, the second after the gap, the effects at their own times.
 * The numbers here are the mechanics' own (a share of 10 over 20 is 22), never a balance.
 */
class FusionMathTest {

    private static final ToDoubleBiFunction<FusionParts.Part, String> NO_RATE = (part, stat) -> Double.NaN;

    @Test
    void theLargerOfTwoInOnePoolPlusTheShare() {
        FusionMath.Composed c = FusionMath.compose(new FusionParts.Part("a", "Energy", 20, 10_000),
                new FusionParts.Part("b", "Energy", 35, 25_000), 10, 10, 0L, NO_RATE);
        assertEquals("Energy", c.costStat());
        assertEquals(35 * 1.1, c.costAmount(), 1e-9, "the larger cost, a tenth more");
        assertEquals(27_500L, c.cooldownMs(), "the longer cooldown, a tenth longer");
        assertEquals(1, c.lead(), "the part that waits longer leads");
    }

    @Test
    void twoPoolsPayFromTheLeadsPoolAtTheOwnersRate() {
        FusionParts.Part bolt = new FusionParts.Part("bolt", "Mana", 20, 7_000);
        FusionParts.Part strike = new FusionParts.Part("strike", "Energy", 35, 15_000);
        // The owning mod restates a cost through its own rate: 20 mana is 20 energy here.
        ToDoubleBiFunction<FusionParts.Part, String> rate = (part, stat) -> part.id().equals("bolt") ? 20.0 : Double.NaN;
        FusionMath.Composed c = FusionMath.compose(bolt, strike, 0, 0, 0L, rate);
        assertEquals("Energy", c.costStat(), "the part that waits longer names the pool");
        assertEquals(35.0, c.costAmount(), 1e-9, "the larger of 35 and 20 restated");

        FusionMath.Composed cannot = FusionMath.compose(new FusionParts.Part("x", "Mana", 90, 15_000),
                new FusionParts.Part("y", "Energy", 20, 10_000), 0, 0, 0L, NO_RATE);
        assertEquals("Mana", cannot.costStat());
        assertEquals(90.0, cannot.costAmount(), 1e-9, "a cost the mod cannot restate counts as nothing");
    }

    @Test
    void aFreeLeadPaysFromTheOtherPartsPool_andTwoFreePartsCostNothing() {
        FusionMath.Composed c = FusionMath.compose(FusionParts.Part.free("root", 30_000),
                new FusionParts.Part("b", "Stamina", 3, 10_000), 10, 0, 0L, NO_RATE);
        assertEquals("Stamina", c.costStat());
        assertEquals(3 * 1.1, c.costAmount(), 1e-9);
        assertEquals(0, c.lead(), "the free part still leads: it waits longer");

        FusionMath.Composed free = FusionMath.compose(FusionParts.Part.free("a", 0L), FusionParts.Part.free("b", 0L),
                10, 10, 0L, NO_RATE);
        assertNull(free.costStat());
        assertFalse(free.costs());
        assertEquals(0L, free.cooldownMs());
    }

    @Test
    void theFloorRaisesTheWaitButNeverLowersIt() {
        assertEquals(8_000L, FusionMath.compose(FusionParts.Part.free("a", 0L), FusionParts.Part.free("b", 1_000L),
                10, 10, 8_000L, NO_RATE).cooldownMs(), "two quick parts wait the floor");
        assertEquals(22_000L, FusionMath.compose(FusionParts.Part.free("a", 20_000L),
                FusionParts.Part.free("b", 1_000L), 10, 10, 8_000L, NO_RATE).cooldownMs(),
                "a floor under the parts' own wait changes nothing");
        assertEquals(20_000L, FusionMath.compose(FusionParts.Part.free("a", 20_000L),
                FusionParts.Part.free("b", 1_000L), -50, -50, 0L, NO_RATE).cooldownMs(),
                "a negative share is none: a fusion never waits less than its longer part");
    }

    @Test
    void theTimelineRunsThePartsThenTheEffectsAtTheirTimes() {
        List<FusionMath.Step> steps = FusionMath.timeline("leap", "strike", 450, List.of(
                FusionAsset.Effect.of("spin", null, 350), FusionAsset.Effect.of(null, "Burst", 450),
                FusionAsset.Effect.of(null, null, 100), FusionAsset.Effect.of("both", "Ignored", 0)));
        assertEquals(List.of(
                new FusionMath.Step(0L, FusionMath.Kind.PART, "leap"),
                new FusionMath.Step(0L, FusionMath.Kind.CAST, "both"),
                new FusionMath.Step(350L, FusionMath.Kind.CAST, "spin"),
                new FusionMath.Step(450L, FusionMath.Kind.PART, "strike"),
                new FusionMath.Step(450L, FusionMath.Kind.INTERACTION, "Burst")), steps,
                "parts lead a tie; an empty effect is left out; one naming both runs its cast");
        assertEquals(450L, FusionMath.lengthMs(steps));
    }

    @Test
    void aPlainChainsIdReadsBackToItsPair() {
        assertEquals("fusion_leap_strike_with_power_strike", Fusion.plainId("Leap_Strike", "Power_Strike"));
        assertTrue(Fusion.isPlainId("Fusion_Leap_Strike_With_Power_Strike"));
        assertFalse(Fusion.isPlainId("fusion_with_x"));
        Set<String> parts = Set.of("leap_strike", "power_strike", "stand_with_me", "bolt");
        assertArrayEquals(new String[] {"leap_strike", "power_strike"},
                Fusion.splitPlainId("fusion_leap_strike_with_power_strike", parts::contains));
        assertArrayEquals(new String[] {"stand_with_me", "bolt"},
                Fusion.splitPlainId(Fusion.plainId("stand_with_me", "bolt"), parts::contains),
                "a part whose own id holds the word still reads");
        assertNull(Fusion.splitPlainId("fusion_leap_strike_with_nothing", parts::contains));
    }
}
