package com.ziggfreed.common.stats.damage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.stats.damage.SentOnHits.Share;

/**
 * An amount already through the attacker's side takes no attacker-side step twice: the engine's outgoing step undone,
 * every other one passing over the marked part, and a line only a tick can take paid once. Tagged {@code engine-items}:
 * it builds real engine {@code Damage} and effects.
 */
@Tag("engine-items")
class SentOnHitsTest {

    private static final double NEAR = 1e-4;

    private final Ref<EntityStore> attacker = new Ref<>(null);

    @Test
    void theUndoInvertsTheEnginesOrderOfFlatThenPercent() {
        assertEquals(10.0, SentOnHits.undone(engine(10.0, 0.0, 4.0), sums(0.0, 4.0)), NEAR);
        assertEquals(10.0, SentOnHits.undone(engine(10.0, 5.0, 0.5), sums(5.0, 0.5)), NEAR);
        assertEquals(10.0, SentOnHits.undone(engine(10.0, -3.0, -0.4), sums(-3.0, -0.4)), NEAR);
    }

    @Test
    void aStepThatTookTheHitToNothingHasNoInverse() {
        assertEquals(0.0, SentOnHits.undone(0.0, sums(0.0, -1.0)));
        assertEquals(0.0, SentOnHits.undone(engine(10.0, -20.0, 0.0), sums(-20.0, 0.0)));
        assertEquals(7.0, SentOnHits.undone(7.0, sums(2.0, -1.5)));
    }

    @Test
    void theUndoNeverGoesBelowNothing() {
        assertEquals(0.0, SentOnHits.undone(2.0, sums(5.0, 0.0)));
    }

    @Test
    void aMarkedHitKeepsItsAmountThroughEveryStep() {
        Damage share = hit((float) engine(10.0, 5.0, 4.0));
        SentOnHits.mark(share, Share.wholeOf(hit(10f)));
        assertTrue(SentOnHits.whole(share));

        SentOnHits.undoOutgoing(share, sums(5.0, 4.0));
        SentOnHits.multiply(share, 2.0);
        assertEquals(10.0, share.getAmount(), NEAR);
    }

    @Test
    void anOrdinaryHitIsMultipliedAndNeverUndone() {
        Damage plain = hit(50f);
        SentOnHits.undoOutgoing(plain, sums(0.0, 4.0));
        assertEquals(50.0, plain.getAmount(), NEAR);
        SentOnHits.multiply(plain, 2.0);
        assertEquals(100.0, plain.getAmount(), NEAR);
        assertFalse(SentOnHits.carried(plain));
    }

    @Test
    void aFixedAmountAddedToAShareStillTakesEveryStepOnItsOwnPart() {
        // 8 fixed and 24 of a hit: the engine doubled all of it, then a step doubles again.
        Damage mixed = hit((float) engine(32.0, 0.0, 1.0));
        SentOnHits.mark(mixed, new Share(24.0 / 32.0, 0.0));

        SentOnHits.undoOutgoing(mixed, sums(0.0, 1.0));
        assertEquals(24.0 + 16.0, mixed.getAmount(), NEAR);
        SentOnHits.multiply(mixed, 2.0);
        assertEquals(24.0 + 32.0, mixed.getAmount(), NEAR);
        assertFalse(SentOnHits.whole(mixed));
    }

    @Test
    void anEffectsTicksCarryItsMarkUntilItIsSetAnew() {
        ActiveEntityEffect burn = effect();
        SentOnHits.mark(burn, Share.wholeOf(hit(10f)));
        Damage tick = tickOf(burn, (float) engine(10.0, 0.0, 4.0));
        SentOnHits.undoOutgoing(tick, sums(0.0, 4.0));
        SentOnHits.multiply(tick, 2.0);
        assertEquals(10.0, tick.getAmount(), NEAR);

        SentOnHits.mark(burn, Share.NONE);
        assertFalse(SentOnHits.carried(tickOf(burn, 10f)));
    }

    @Test
    void aLineOnlyATickTakesIsPaidOnceWhateverHitTheShareCameFrom() {
        Damage poison = tickOf(effect(), 100f);
        Damage shareOfATick = new Damage(poison.getSource(), Integer.MAX_VALUE, 10f);
        SentOnHits.mark(shareOfATick, Share.wholeOf(poison));
        SentOnHits.addTickOnly(shareOfATick, 0.5);
        assertEquals(10.0, shareOfATick.getAmount(), NEAR, "the ally's tick took it already");

        ActiveEntityEffect burn = effect();
        SentOnHits.mark(burn, Share.wholeOf(hit(100f)));
        Damage tickOfAShare = tickOf(burn, 10f);
        SentOnHits.addTickOnly(tickOfAShare, 0.5);
        assertEquals(15.0, tickOfAShare.getAmount(), NEAR, "the direct hit never could");

        SentOnHits.mark(burn, new Share(0.8, 0.3));
        Damage tickOfBoth = tickOf(burn, 10f);
        SentOnHits.addTickOnly(tickOfBoth, 1.0);
        assertEquals(2.0 + 3.0 + 10.0, tickOfBoth.getAmount(), NEAR, "2 of no hit, 3 of a tick, 5 of a direct hit");
    }

    /** The engine's outgoing step, as it applies its sums. */
    private static double engine(double amount, double flat, double percent) {
        return Math.max(0.0, (amount + flat) * (1.0 + percent));
    }

    private static NativeOutgoing.Sums sums(double flat, double percent) {
        return new NativeOutgoing.Sums(percent, flat);
    }

    private static ActiveEntityEffect effect() {
        return new ActiveEntityEffect("Test_Burn", 1, 5f, true, null, false);
    }

    private Damage hit(float amount) {
        return new Damage(new Damage.EntitySource(attacker), Integer.MAX_VALUE, amount);
    }

    private Damage tickOf(ActiveEntityEffect effect, float amount) {
        return new Damage(new Damage.EntityEffectSource(attacker, effect), Integer.MAX_VALUE, amount);
    }
}
