package com.ziggfreed.common.proc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * Which hit an effect's tick answers for. Tagged {@code engine-items}: it builds real engine {@code Damage} and
 * effects.
 */
@Tag("engine-items")
class HitCreditTest {

    private final Ref<EntityStore> holder = new Ref<>(null);
    private final Ref<EntityStore> foe = new Ref<>(null);

    @Test
    void anEffectNoProcNotedKeepsTheHitThatWasLastAsItLanded() {
        ActiveEntityEffect poison = effectOf(holder);
        hit("daggers");
        HitCredit.seen(foe, poison);
        hit("sword");
        HitCredit.seen(foe, poison);

        assertEquals(new HitCredit.PutOn(List.of("daggers"), null), HitCredit.putOnBy(tickOf(holder, poison)));
        assertEquals(List.of("sword"), HitCredit.lastBlow(holder, foe));
    }

    @Test
    void aHitCreditedAfterItsProcRanStillReadsAndAnotherOwnersReapplyTakesItOver() {
        ActiveEntityEffect burn = effectOf(holder);
        Damage blow = damage();
        HitCredit.putOn(burn, holder, blow, "Fire");
        HitCredit.keep(blow, List.of("fire"));
        hit("sword");
        HitCredit.seen(foe, burn);
        assertEquals(new HitCredit.PutOn(List.of("fire"), "Fire"), HitCredit.putOnBy(tickOf(holder, burn)));

        Ref<EntityStore> other = new Ref<>(null);
        burn.setOwner(other);
        assertNull(HitCredit.putOnBy(tickOf(other, burn)), "the first holder's hit is not the second's");
        assertNull(HitCredit.putOnBy(blow), "a direct hit is no effect's tick");
    }

    private void hit(String words) {
        Damage hit = damage();
        HitCredit.keep(hit, List.of(words));
        HitCredit.landed(hit, holder, foe);
    }

    private static ActiveEntityEffect effectOf(Ref<EntityStore> owner) {
        ActiveEntityEffect effect = new ActiveEntityEffect("Test_Burn", 1, 5f, true, null, false);
        effect.setOwner(owner);
        return effect;
    }

    private static Damage tickOf(Ref<EntityStore> owner, ActiveEntityEffect effect) {
        return new Damage(new Damage.EntityEffectSource(owner, effect), Integer.MAX_VALUE, 1.0f);
    }

    private static Damage damage() {
        return new Damage(new Damage.EnvironmentSource("test"), Integer.MAX_VALUE, 1.0f);
    }
}
