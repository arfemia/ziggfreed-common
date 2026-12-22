package com.ziggfreed.common.effect.duration;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.function.DoubleUnaryOperator;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.effect.landing.EffectLandings.Clock;
import com.ziggfreed.common.effect.landing.EffectLandings.Put;
import com.ziggfreed.common.effect.landing.EffectLandings.Sight;

/**
 * An effect put on again while it runs (B568, R1511). The engine sets its time left to the new put's plain length on
 * the same instance, and the length pass once read only a time left that had grown as a landing, so a burn lit again
 * early lost its owner's added seconds: casting faster made a lengthening talent worth less. The rule pinned here: an
 * effect a stat may lengthen runs on for the longer of what it had left and the new put's lengthened time, read off the
 * put itself (its time left alone cannot tell one put on as exactly that much was left), and any other effect is the
 * engine's to restart.
 */
class EffectPutOnAgainTest {

    private static final float PLAIN = 3f;
    private static final float ADDED = 3f;
    private static final float LONG = PLAIN + ADDED;
    private static final float CLOSE = 1e-4f;

    private final Clock clock = new Clock();

    /** The engine's overwrite: the time left becomes the put's own length. */
    @Nonnull
    private static Put overwrite(float seconds) {
        return new Put(seconds, 0f, false);
    }

    private float look(@Nullable EffectDurations.Seen last, @Nullable Put put, float remaining, float added) {
        return look(last, put, remaining, added, true);
    }

    private float look(@Nullable EffectDurations.Seen last, @Nullable Put put, float remaining, float added,
            boolean lengthens) {
        return EffectDurations.runsOn(last, new Sight(clock, put), remaining, lengthens, seconds -> seconds + added);
    }

    @Test
    void theFirstPutIsLengthenedOnce_andTickingDownIsNoPut() {
        assertEquals(LONG, look(null, overwrite(PLAIN), PLAIN, ADDED), CLOSE);
        EffectDurations.Seen last = new EffectDurations.Seen(LONG, clock);
        clock.advance(1.0);
        assertEquals(LONG - 1f, look(last, null, LONG - 1f, ADDED), CLOSE, "nothing put it on, so it only ticks");
        assertEquals(LONG, look(last, null, LONG, ADDED), CLOSE, "nor when the engine did not tick its carrier");
    }

    @Test
    void anOverwriteWhileMoreThanItsPlainLengthIsLeft_runsTheLengthenedTimeAgain() {
        EffectDurations.Seen last = new EffectDurations.Seen(LONG, clock);
        clock.advance(2.7);
        assertEquals(LONG, look(last, overwrite(PLAIN), PLAIN, ADDED), CLOSE);
    }

    @Test
    void anOverwriteAsExactlyItsPlainLengthIsLeft_isStillAPut() {
        EffectDurations.Seen last = new EffectDurations.Seen(LONG, clock);
        clock.advance(ADDED);
        assertEquals(LONG, look(last, overwrite(PLAIN), PLAIN, ADDED), CLOSE);
    }

    @Test
    void aWeakerApplier_neverCutsWhatIsLeft_andAStrongerOneLengthensIt() {
        EffectDurations.Seen last = new EffectDurations.Seen(LONG, clock);
        clock.advance(1.0);
        assertEquals(LONG - 1f, look(last, overwrite(PLAIN), PLAIN, 0f), CLOSE, "no stats: what was left stands");
        assertEquals(LONG - 1f, look(last, overwrite(PLAIN), PLAIN, -1f), CLOSE, "nor does one that shortens");
        assertEquals(PLAIN + 9f, look(last, overwrite(PLAIN), PLAIN, 9f), CLOSE);
        clock.advance(ADDED);
        assertEquals(PLAIN, look(last, overwrite(PLAIN), PLAIN, 0f), CLOSE, "less left than the new one: the new one");
    }

    @Test
    void anExtendAddsToWhatIsLeft_andAnIgnoreIsNoPut() {
        EffectDurations.Seen last = new EffectDurations.Seen(LONG, clock);
        clock.advance(2.0);
        float extended = LONG - 2f + PLAIN;
        assertEquals(extended + ADDED, look(last, new Put(extended, 0f, false), extended, ADDED), CLOSE);
        assertEquals(LONG - 2f, look(last, null, LONG - 2f, ADDED), CLOSE);
    }

    @Test
    void takenOffAndPutOnAfresh_owesNothingToWhatWasLeft() {
        EffectDurations.Seen last = new EffectDurations.Seen(LONG, clock);
        clock.advance(1.0);
        assertEquals(PLAIN, look(last, new Put(PLAIN, 0f, true), PLAIN, 0f), CLOSE);
        assertEquals(0f, look(last, null, 0f, ADDED), CLOSE, "one the engine is taking off stays off");
    }

    @Test
    void anAppliersOwnLanding_isNotLengthenedTwice_butAPlainPutOverItIsRead() {
        EffectDurations.Seen marked = EffectDurations.Seen.marked(LONG);
        assertEquals(LONG, look(marked, overwrite(LONG), LONG, ADDED), CLOSE);
        assertEquals(LONG - 0.2f, look(marked, null, LONG - 0.2f, ADDED), CLOSE, "read a slow tick later");
        assertEquals(LONG, look(marked, new Put(PLAIN, LONG, false), PLAIN, 0f), CLOSE,
                "a weaker plain put the same tick keeps the landing's time");
    }

    @Test
    void plainPutsOfOneTick_allGoThroughTheRules_soACarriersCutStillHolds() {
        DoubleUnaryOperator halved = seconds -> seconds / 2.0;
        assertEquals(5f, EffectDurations.runsOn(null, new Sight(clock, new Put(10f, 10f, false)), 10f, true, halved),
                CLOSE, "two puts of one length are one length, cut");
        assertEquals(5f, EffectDurations.runsOn(null, new Sight(clock, new Put(4f, 10f, false)), 4f, true, halved),
                CLOSE, "the longer of the two counts, cut too");
        EffectDurations.Seen last = new EffectDurations.Seen(LONG, clock);
        clock.advance(0.5);
        assertEquals(LONG - 0.5f, EffectDurations.runsOn(last, new Sight(clock, new Put(4f, 10f, false)), 4f, true,
                halved), CLOSE, "what was left is through the rules already, and stands");
        assertEquals(5f, EffectDurations.runsOn(EffectDurations.Seen.marked(2f),
                new Sight(clock, new Put(4f, 10f, false)), 4f, true, halved), CLOSE,
                "a longer plain put over an applier's own landing is no part of that landing");
    }

    @Test
    void aPutReadThisTickAlready_isNotLengthenedTwice() {
        EffectDurations.Seen last = new EffectDurations.Seen(LONG, clock);
        assertEquals(LONG, look(last, new Put(LONG, PLAIN, false), LONG, ADDED), CLOSE);
    }

    @Test
    void aPutTheQueueNoLongerHolds_isReadOffTheTimeItCut() {
        EffectDurations.Seen last = new EffectDurations.Seen(LONG, clock);
        clock.advance(1.0);
        assertEquals(LONG, look(last, null, PLAIN, ADDED), CLOSE);
    }

    @Test
    void aCarrierInAnotherWorld_isMeasuredAgainstNoOtherClock() {
        Clock elsewhere = new Clock();
        elsewhere.advance(500.0);
        EffectDurations.Seen last = new EffectDurations.Seen(LONG, elsewhere);
        assertEquals(LONG - 1f, look(last, overwrite(LONG - 1f), LONG - 1f, ADDED), CLOSE, "carried over, not put on");
    }

    @Test
    void anEffectNoStatLengthens_isTheEnginesToRestart() {
        EffectDurations.Seen last = new EffectDurations.Seen(LONG, clock);
        clock.advance(1.0);
        assertEquals(PLAIN, look(last, overwrite(PLAIN), PLAIN, 0f, false), CLOSE);
    }
}
