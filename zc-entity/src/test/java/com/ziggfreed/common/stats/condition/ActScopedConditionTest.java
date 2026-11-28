package com.ziggfreed.common.stats.condition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.schema.SchemaContext;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.Modifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.grant.StatGrant;

/**
 * The act-scoped conditions as authored and as read: {@code ZigOnHit} and {@code ZigOnHeal} decode inline in a Stat
 * grant's {@code While} (the structural gate), never hold as the holder stands, answer their own act over a fixture hit
 * or heal and no other, and the bound grants' act and hit terms add an act-scoped modifier only when it is off, on the
 * read stat, holding on the act, a share's amounts held to its smallest {@code Max}. The audit names a list that
 * mixes two acts and a stat the act never reads. Untagged: no engine item is built.
 */
class ActScopedConditionTest {

    private static final Ref<EntityStore> REF = new Ref<>((Store<EntityStore>) null, 1);
    private static final int STAT = 3;
    private static final int OTHER_STAT = 4;

    @BeforeAll
    static void registerTheConditions() {
        ZigOnHitCondition.ensureKnown();
        ZigOnHealCondition.ensureKnown();
        if (Condition.CODEC.getCodecFor(ZigFoeFamilyCondition.TYPE_NAME) == null) {
            Condition.CODEC.register(ZigFoeFamilyCondition.TYPE_NAME, ZigFoeFamilyCondition.class,
                    ZigFoeFamilyCondition.codec());
        }
        if (Condition.CODEC.getCodecFor(ZigEffectFamilyCondition.TYPE_NAME) == null) {
            Condition.CODEC.register(ZigEffectFamilyCondition.TYPE_NAME, ZigEffectFamilyCondition.class,
                    ZigEffectFamilyCondition.codec());
        }
    }

    // ==================== the codec ====================

    @Test
    void aHitConditionDecodesInsideAStatGrantsWhile_withEveryGroup() throws IOException {
        StatGrant grant = grant("""
                { "Stat": "DamageBonus", "Add": 5,
                  "While": [ { "Id": "ZigOnHit",
                               "Target": [ { "Id": "ZigFoeFamily", "Groups": [ " Zig_Foe_Undead " ] } ],
                               "Hit": { "Projectile": true, "Crit": false, "MinDistance": 2.5 },
                               "Types": [ " Fire ", "" ],
                               "Shared": { "Id": " Foe_Undead ", "Max": 50 } } ] }
                """);
        assertTrue(grant.bound());
        assertTrue(ActConditions.isActScoped(grant.whileConditions()));
        ZigOnHitCondition onHit = assertInstanceOf(ZigOnHitCondition.class, grant.whileConditions()[0]);
        assertEquals(List.of("Fire"), onHit.types(), "types trimmed, blanks dropped");
        assertEquals(1, onHit.targets().length);
        ZigFoeFamilyCondition family = assertInstanceOf(ZigFoeFamilyCondition.class, onHit.targets()[0]);
        assertEquals(List.of("Zig_Foe_Undead"), family.groupIds());
        ActShare share = ActConditions.shareOf(grant.whileConditions());
        assertNotNull(share);
        assertEquals("foe_undead", share.key(), "a share's name is matched without regard to case");
        assertEquals(50.0, share.max(), 0.0);
        assertEquals(ActCondition.HIT, onHit.actKind());
        assertFalse(onHit.eval(null, REF, Instant.EPOCH), "a hit condition never holds as the holder stands");
        assertNotNull(ZigOnHitCondition.codec().toSchema(new SchemaContext()).getProperties().get("Shared"),
                "the editor lists the share");
    }

    @Test
    void aHealConditionDecodes_neverHoldsAsTheHolderStands_andReadsOnlyHealingPower() throws IOException {
        Condition heal = condition("{ \"Id\": \"ZigOnHeal\", \"OnSelf\": false, \"Inverse\": true }");
        ZigOnHealCondition read = assertInstanceOf(ZigOnHealCondition.class, heal);
        assertFalse(heal.eval(null, REF, Instant.EPOCH), "its Inverse turns only a heal's answer around");
        assertEquals(ActCondition.HEAL, read.actKind());
        assertTrue(read.readsStat("HealingPower"));
        assertFalse(read.readsStat("DamageBonus"), "the healing applier reads one stat");
    }

    // ==================== the hit's answer ====================

    @Test
    void aHitConditionAnswersAHitOfItsKind_neverAHitOnItsOwnDealer_InverseIncluded() {
        ZigOnHitCondition vsUndead = ZigOnHitCondition.of(new Condition[] {family("Zig_Foe_Undead")}, null, null,
                null);
        assertTrue(vsUndead.answer(hit("Zig_Foe_Undead", false)));
        assertFalse(vsUndead.answer(hit("Zig_Foe_Trork", false)), "a foe of another family");
        assertFalse(vsUndead.answer(hit("Zig_Foe_Undead", true)), "a hit its holder deals itself never counts");

        ZigOnHitCondition anyHit = ZigOnHitCondition.of(null, null, null, null);
        assertTrue(anyHit.answer(hit(null, false)), "no knob: every hit but one on oneself");
        assertFalse(anyHit.answer(hit(null, true)));
    }

    @Test
    void aHitConditionAsksTypesThenItsHitGroupThenItsTargets_eachOnlyWhenWritten() {
        ZigOnHitCondition fire = ZigOnHitCondition.of(null, null, new String[] {"Fire"}, null);
        assertTrue(fire.answer(view(false, true, true, conditions -> {
            throw new AssertionError("no Target written, so no target is asked");
        })));
        assertFalse(fire.answer(view(false, false, true, conditions -> true)), "a hit of another type");
    }

    // ==================== the heal's answer ====================

    @Test
    void aHealConditionAnswersAHealOfItsKind_andNoOtherAct() {
        ZigOnHealCondition others = ZigOnHealCondition.of(false, null, null);
        assertTrue(others.matches(false, conditions -> true), "a heal of someone else");
        assertFalse(others.matches(true, conditions -> true), "a heal of oneself");
        ZigOnHealCondition hurt = ZigOnHealCondition.of(null, new Condition[] {family("Zig_Foe_Undead")}, null);
        assertTrue(hurt.matches(true, conditions -> true));
        assertFalse(hurt.matches(false, conditions -> false), "the one healed must meet every Target condition");
        assertFalse(others.holdsOnAct(null, REF, () -> ActCondition.GAIN, Instant.EPOCH), "an act of another kind");
        assertTrue(others.holdsOnAct(null, REF, new HealAct(null, false), Instant.EPOCH),
                "OnSelf alone needs no entity read");
        assertFalse(hurt.holdsOnAct(null, REF, new HealAct(null, true), Instant.EPOCH),
                "a Target with nothing to read it on never holds");
    }

    // ==================== the terms ====================

    @Test
    void anActScopedModifierIsAlwaysOff_andTheActTermPaysOnlyOneOnTheReadStatHoldingThere() {
        Condition[] scoped = {new Scoped(true)};
        BoundGrants.Entry paid = entry("paid", STAT, 4.0f, scoped);
        BoundGrants.Entry elsewhere = entry("other", OTHER_STAT, 9.0f, scoped);
        BoundGrants.Entry plain = entry("plain", STAT, 7.0f, new Condition[] {new Plain()});
        assertTrue(paid.actAware);
        assertFalse(plain.actAware, "a holder-state list is no act-scoped one");
        int[] asked = new int[1];
        double sum = BoundGrants.actSum(List.of(paid, elsewhere, plain), STAT, conditions -> {
            asked[0]++;
            return true;
        }, System.nanoTime());
        assertEquals(4.0, sum, 1e-9, "another stat and a holder-state grant are never paid at an act");
        assertEquals(1, asked[0], "the conditions are asked only of the one modifier the act may pay");
        assertEquals(0.0, BoundGrants.actSum(List.of(paid), STAT, conditions -> false, System.nanoTime()), 1e-9,
                "a modifier whose list does not hold on the act is not paid");
    }

    @Test
    void aSharesAmountsAreHeldToItsSmallestMax_everyOtherAmountAddsWhole() {
        ZigOnHitCondition wide = ZigOnHitCondition.of(null, null, null, ActShare.of("Foe_Undead", 50));
        ZigOnHitCondition narrow = ZigOnHitCondition.of(null, null, null, ActShare.of("FOE_UNDEAD", 40));
        ZigOnHitCondition unshared = ZigOnHitCondition.of(null, null, null, null);
        List<BoundGrants.Entry> entries = List.of(entry("a", STAT, 30f, new Condition[] {wide}),
                entry("b", STAT, 30f, new Condition[] {narrow}), entry("c", STAT, 5f, new Condition[] {unshared}));
        double paid = BoundGrants.hitSum(entries, (stat, id) -> stat == STAT, conditions -> true, System.nanoTime());
        assertEquals(45.0, paid, 1e-9, "60 in the share held to its smallest Max, 40, and 5 outside it");
    }

    @Test
    void aListHoldsOnAnActOnlyWhenItNamesAnActCondition_andEveryConditionHolds() {
        Act act = () -> ActCondition.GAIN;
        assertTrue(ActConditions.holdsOnAct(null, REF, new Condition[] {new Scoped(true), new Plain()}, act,
                Instant.EPOCH, condition -> true));
        assertFalse(ActConditions.holdsOnAct(null, REF, new Condition[] {new Scoped(true), new Plain()}, act,
                Instant.EPOCH, condition -> false), "a standing condition that does not hold");
        assertFalse(ActConditions.holdsOnAct(null, REF, new Condition[] {new Plain()}, act, Instant.EPOCH,
                condition -> true), "a list with no act condition is no act-scoped one");
        assertFalse(ActConditions.holdsOnAct(null, REF, new Condition[] {new Scoped(false)}, act, Instant.EPOCH,
                condition -> true));
    }

    // ==================== the audit ====================

    @Test
    void theAuditNamesTwoActsInOneList_andAStatTheActNeverReads() {
        Condition[] mixed = {ZigOnHitCondition.of(null, null, null, null), ZigOnHealCondition.of(true, null, null)};
        Set<String> codes = codes(ActConditions.audit("HealingPower", mixed));
        assertTrue(codes.contains(ActConditions.ACT_KINDS_MIXED));
        Set<String> unread = codes(ActConditions.audit("DamageBonus",
                new Condition[] {ZigOnHealCondition.of(null, null, null)}));
        assertTrue(unread.contains(ActConditions.ACT_STAT_UNREAD), "the healing applier never reads DamageBonus");
        assertTrue(ActConditions.audit("DamageBonus", new Condition[] {new Plain()}).isEmpty(),
                "a list naming no act condition is not this audit's");
        assertNull(ActConditions.words(new Condition[] {new Plain()}), "no act, no words after the line");
    }

    @Test
    void theAuditNamesAKnobTheStatsReaderNeverSees_andAHoldWithNothingToMeasure() throws IOException {
        Condition crit = condition("{ \"Id\": \"ZigOnHit\", \"Hit\": { \"Crit\": true } }");
        assertTrue(codes(ActConditions.audit("DamageBonus_Fire", new Condition[] {crit}))
                .contains(ActConditions.ACT_NEVER_HOLDS), "the damage step reads before the crit step decides");
        assertTrue(ActConditions.audit("Lifesteal", new Condition[] {crit}).isEmpty(), "lifesteal reads after it");
        Condition[] actOnly = {ZigOnHitCondition.of(null, null, null, null)};
        assertTrue(codes(ActConditions.audit("DamageBonus", actOnly, 2.0)).contains(ActConditions.ACT_NEVER_HOLDS),
                "a hold over a list with no standing condition never starts");
        assertTrue(ActConditions.audit("DamageBonus", new Condition[] {actOnly[0], new Plain()}, 2.0).isEmpty(),
                "a standing condition gives the hold something to measure");
    }

    // ==================== fixtures ====================

    /** A fixture act condition of the gain kind answering every gain as written. */
    private static final class Scoped extends Condition implements ActCondition {
        private final boolean holds;

        Scoped(boolean holds) {
            super(false);
            this.holds = holds;
        }

        @Override
        public boolean eval0(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
                @Nonnull Instant now) {
            return false;
        }

        @Nonnull
        @Override
        public String actKind() {
            return GAIN;
        }

        @Override
        public boolean holdsOnAct(@Nullable ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> holder,
                @Nonnull Act act, @Nonnull Instant now) {
            return holds && GAIN.equals(act.kind());
        }

        @Nonnull
        @Override
        public Message words() {
            return Message.raw("");
        }
    }

    /** A condition that reads only the holder. */
    private static final class Plain extends Condition {
        Plain() {
            super(false);
        }

        @Override
        public boolean eval0(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
                @Nonnull Instant now) {
            return false;
        }
    }

    @Nonnull
    private static BoundGrants.Entry entry(@Nonnull String id, int stat, float amount,
            @Nonnull Condition[] conditions) {
        return new BoundGrants.Entry(BoundGrants.MODIFIER_PREFIX + "test:" + id, stat, "Stat_" + stat,
                new StaticModifier(Modifier.ModifierTarget.MAX, StaticModifier.CalculationType.ADDITIVE, amount),
                conditions);
    }

    @Nonnull
    private static ZigFoeFamilyCondition family(@Nonnull String group) {
        try {
            return (ZigFoeFamilyCondition) condition("{ \"Id\": \"ZigFoeFamily\", \"Groups\": [ \"" + group + "\" ] }");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** A fixture hit on a target of {@code targetFamily} (null: any target), its type and group always met. */
    @Nonnull
    static ZigOnHitCondition.HitView hit(@Nullable String targetFamily, boolean onOwnDealer) {
        return view(onOwnDealer, true, true, conditions -> {
            for (Condition condition : conditions) {
                if (!(condition instanceof ZigFoeFamilyCondition family)
                        || !family.groupIds().contains(targetFamily)) {
                    return false;
                }
            }
            return true;
        });
    }

    @Nonnull
    static ZigOnHitCondition.HitView view(boolean onOwnDealer, boolean ofType, boolean meets,
            @Nonnull Predicate<Condition[]> targetMeets) {
        return new ZigOnHitCondition.HitView() {
            @Override
            public boolean onOwnDealer() {
                return onOwnDealer;
            }

            @Override
            public boolean ofType(@Nonnull List<String> types) {
                return ofType;
            }

            @Override
            public boolean meets(@Nonnull ConditionalStatAsset.Hit group) {
                return meets;
            }

            @Override
            public boolean targetMeets(@Nonnull Condition[] conditions) {
                return targetMeets.test(conditions);
            }
        };
    }

    @Nonnull
    private static Set<String> codes(@Nonnull List<ActConditions.Problem> problems) {
        return problems.stream().map(ActConditions.Problem::code).collect(Collectors.toSet());
    }

    @Nonnull
    static StatGrant grant(@Nonnull String json) throws IOException {
        return StatGrant.CODEC.decodeJson(RawJsonReader.fromJsonString(json), new ExtraInfo());
    }

    @Nonnull
    static Condition condition(@Nonnull String json) throws IOException {
        return Condition.CODEC.decodeJson(RawJsonReader.fromJsonString(json), new ExtraInfo());
    }
}
