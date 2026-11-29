package com.ziggfreed.common.stats.condition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * The target-side conditions (SK7h-b1): each decodes from its authored shape and keeps its knobs; the hit-aware ones
 * ({@code ZigHitTarget}, {@code ZigBounced}, {@code ZigBlast}) never hold outside a hit, their {@code Inverse}
 * included; {@code ZigHitTarget} nests the engine map's conditions; the asker a target-side ask names is seen inside the
 * ask and restored after it, so {@code ZigApproaching} with no one asking never holds; and the pure reads behind them
 * (the speed toward the asker, a blast's distance bounds, an off hand's empty or full read).
 */
class HitTargetConditionsTest {

    private static final Ref<EntityStore> HOLDER = new Ref<>((Store<EntityStore>) null, 1);
    private static final Ref<EntityStore> TARGET = new Ref<>((Store<EntityStore>) null, 2);

    /** A condition that notes who was asking each time it was asked, and holds. */
    static final class AskerProbe extends Condition {
        static final List<Ref<EntityStore>> SEEN = new ArrayList<>();
        static final BuilderCodec<AskerProbe> CODEC = BuilderCodec.builder(AskerProbe.class, AskerProbe::new,
                Condition.BASE_CODEC).build();

        @Override
        public boolean eval0(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
                @Nonnull Instant now) {
            SEEN.add(HitTargets.asker());
            return true;
        }
    }

    @BeforeAll
    static void registerTheConditions() {
        ZigHitTargetCondition.ensureKnown();
        ZigOffHandCondition.ensureKnown();
        ZigApproachingCondition.ensureKnown();
        ZigSummonOutCondition.ensureKnown();
        ZigBouncedCondition.ensureKnown();
        ZigBlastCondition.ensureKnown();
        if (Condition.CODEC.getCodecFor("Test_Asker_Probe") == null) {
            Condition.CODEC.register("Test_Asker_Probe", AskerProbe.class, AskerProbe.CODEC);
        }
    }

    @Test
    void zigHitTargetDecodesItsNestedConditions_andNeverHoldsOutsideAHit() throws IOException {
        Condition read = condition("{ \"Id\": \"ZigHitTarget\", \"Conditions\": [ { \"Id\": \"ZigApproaching\", "
                + "\"MinSpeed\": 2 }, { \"Id\": \"ZigOffHand\", \"Items\": [ \"ItemTag:Family=Shield\" ] } ] }");
        ZigHitTargetCondition target = assertInstanceOf(ZigHitTargetCondition.class, read);
        assertNotNull(target.conditions());
        assertEquals(2, target.conditions().length);
        assertEquals(2.0, assertInstanceOf(ZigApproachingCondition.class, target.conditions()[0]).minSpeed(), 1e-9);
        assertInstanceOf(ZigOffHandCondition.class, target.conditions()[1]);
        Condition inverse = condition("{ \"Id\": \"ZigHitTarget\", \"Inverse\": true }");
        assertFalse(read.eval(null, HOLDER, Instant.EPOCH), "with no hit there is no target");
        assertFalse(inverse.eval(null, HOLDER, Instant.EPOCH), "its Inverse turns only a hit's answer around");
    }

    @Test
    void theProjectileReadsNeverHoldOutsideAHit() throws IOException {
        ZigBouncedCondition bounced = assertInstanceOf(ZigBouncedCondition.class,
                condition("{ \"Id\": \"ZigBounced\", \"MinBounces\": 2, \"Inverse\": true }"));
        assertEquals(2, bounced.minBounces());
        assertEquals(1, assertInstanceOf(ZigBouncedCondition.class, condition("{ \"Id\": \"ZigBounced\" }"))
                .minBounces(), "one bounce when unauthored");
        assertFalse(bounced.eval(null, HOLDER, Instant.EPOCH));
        Condition blast = condition("{ \"Id\": \"ZigBlast\", \"MaxDistance\": 1.5, \"MinFoes\": 3, \"Radius\": 4, "
                + "\"Inverse\": true }");
        assertInstanceOf(ZigBlastCondition.class, blast);
        assertFalse(blast.eval(null, HOLDER, Instant.EPOCH));
    }

    @Test
    void aTargetSideAskNamesItsAsker_andRestoresTheOuterOne() throws IOException {
        Condition[] probe = {condition("{ \"Id\": \"Test_Asker_Probe\" }")};
        AskerProbe.SEEN.clear();
        assertNull(HitTargets.asker(), "no one asks outside an ask");
        assertTrue(HitTargets.allHoldAbout(null, TARGET, HOLDER, probe, Instant.EPOCH));
        assertSame(HOLDER, AskerProbe.SEEN.get(0), "the condition asked about the target sees the holder asking");
        assertNull(HitTargets.asker(), "the asker is gone once the ask ends");
        assertTrue(HitTargets.allHoldAbout(null, TARGET, HOLDER, null, Instant.EPOCH), "nothing asked holds");
    }

    @Test
    void zigApproachingNeverHoldsWithNoOneAsking() throws IOException {
        Condition approaching = condition("{ \"Id\": \"ZigApproaching\" }");
        Condition inverse = condition("{ \"Id\": \"ZigApproaching\", \"Inverse\": true }");
        assertEquals(ZigApproachingCondition.DEFAULT_MIN_SPEED,
                assertInstanceOf(ZigApproachingCondition.class, approaching).minSpeed(), 1e-9);
        assertFalse(approaching.eval(null, TARGET, Instant.EPOCH));
        assertFalse(inverse.eval(null, TARGET, Instant.EPOCH), "its Inverse needs someone asking too");
    }

    @Test
    void theSpeedTowardTheAskerIsThePartOfTheVelocityPointedAtThem() {
        assertEquals(3.0, ZigApproachingCondition.speedToward(3.0, 0.0, 10.0, 0.0), 1e-9, "straight at them");
        assertEquals(-3.0, ZigApproachingCondition.speedToward(3.0, 0.0, -10.0, 0.0), 1e-9, "straight away");
        assertEquals(0.0, ZigApproachingCondition.speedToward(0.0, 4.0, 10.0, 0.0), 1e-9, "across their path");
        assertEquals(0.0, ZigApproachingCondition.speedToward(5.0, 5.0, 0.0, 0.0), 1e-9, "on one spot");
    }

    @Test
    void aBlastsDistanceBoundsAreInclusive_andAnUnwrittenOneAsksNothing() {
        assertTrue(ZigBlastCondition.within(1.5, null, 1.5));
        assertFalse(ZigBlastCondition.within(1.6, null, 1.5));
        assertTrue(ZigBlastCondition.within(3.0, 3.0, null));
        assertFalse(ZigBlastCondition.within(2.9, 3.0, null));
        assertTrue(ZigBlastCondition.within(100.0, null, null));
    }

    @Test
    void anOffHandReadsEmptyFullAndAnything() throws IOException {
        ZigOffHandCondition empty = assertInstanceOf(ZigOffHandCondition.class,
                condition("{ \"Id\": \"ZigOffHand\", \"Empty\": true }"));
        ZigOffHandCondition full = assertInstanceOf(ZigOffHandCondition.class,
                condition("{ \"Id\": \"ZigOffHand\", \"Empty\": false }"));
        ZigOffHandCondition anything = assertInstanceOf(ZigOffHandCondition.class,
                condition("{ \"Id\": \"ZigOffHand\" }"));
        assertTrue(empty.holds(null));
        assertFalse(empty.holds("Weapon_Shield_Iron"));
        assertTrue(full.holds("Weapon_Shield_Iron"));
        assertFalse(full.holds(null));
        assertTrue(anything.holds("Weapon_Shield_Iron"), "anything in the off hand when nothing is written");
        assertFalse(anything.holds(null));
    }

    @Test
    void zigSummonOutTakesAtLeastOne() throws IOException {
        assertEquals(1, assertInstanceOf(ZigSummonOutCondition.class,
                condition("{ \"Id\": \"ZigSummonOut\", \"Min\": 0 }")).min());
        assertEquals(2, assertInstanceOf(ZigSummonOutCondition.class,
                condition("{ \"Id\": \"ZigSummonOut\", \"Min\": 2, \"Radius\": 16 }")).min());
    }

    @Nonnull
    private static Condition condition(@Nonnull String json) throws IOException {
        return Condition.CODEC.decodeJson(RawJsonReader.fromJsonString(json), new ExtraInfo());
    }
}
