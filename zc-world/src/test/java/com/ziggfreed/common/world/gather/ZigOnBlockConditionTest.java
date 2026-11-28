package com.ziggfreed.common.world.gather;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.grant.StatGrant;
import com.ziggfreed.common.match.MatchSets;
import com.ziggfreed.common.stats.condition.ActCondition;
import com.ziggfreed.common.stats.condition.ActConditions;
import com.ziggfreed.common.stats.condition.HealAct;

/**
 * The act condition of a block ({@code ZigOnBlock}): it decodes inline in a Stat grant's {@code While} (the structural
 * gate), never holds as the holder stands, answers a break, harvest or placement by its block's families, its moment,
 * whether a player placed it, a tall tree and a placement's shape, each world read made only when a knob asks, and
 * holds on no other act; the audit names a family nothing ships, a moment that does not exist and knobs no act can meet
 * together. Then the proof the gather and place group converts (B283's C8) on one candidate as the stat-count draft
 * lists it, {@code GatherSpeed_Ore}: the fixture pick's old stat and the same pick written as {@code GatherSpeed} bound
 * to a break of ore give the speed step the same percent on an ore block and nothing more on stone. The block families
 * are a fixture reader in zc-core's seam; fixture picks, never the shipped ones.
 */
class ZigOnBlockConditionTest {

    private static final Ref<EntityStore> REF = new Ref<>((Store<EntityStore>) null, 1);

    /** The fixture families: which family holds each block. */
    private static final Map<String, Set<String>> FAMILIES = Map.of(
            "ore_iron_stone", Set.of("ore"),
            "rock_stone", Set.of("stone"),
            "wood_oak_trunk", Set.of("log", "wood"));

    private static final String OLD_GRANT = "{ \"Stat\": \"GatherSpeed_Ore\", \"Add\": 15 }";

    private static final String NEW_GRANT = "{ \"Stat\": \"GatherSpeed\", \"Add\": 15, \"While\": [ { \"Id\": "
            + "\"ZigOnBlock\", \"On\": [ \"Break\" ], \"Blocks\": [ \"BlockFamily:Ore\" ] } ] }";

    @BeforeAll
    static void fillTheFamilies() {
        ZigOnBlockCondition.ensureKnown();
        MatchSets.families(MatchSets.reader(
                (block, family) -> FAMILIES.getOrDefault(block.toLowerCase(Locale.ROOT), Set.of())
                        .contains(family.toLowerCase(Locale.ROOT)),
                family -> Set.of("ore", "stone", "log", "wood").contains(family.toLowerCase(Locale.ROOT)),
                () -> 1L));
    }

    @AfterAll
    static void emptyTheFamilies() {
        MatchSets.families(null);
    }

    @Test
    void itDecodesInsideAStatGrantsWhile_andNeverHoldsAsTheHolderStands() throws IOException {
        StatGrant grant = grant(NEW_GRANT);
        ZigOnBlockCondition block = assertInstanceOf(ZigOnBlockCondition.class, grant.whileConditions()[0]);
        assertTrue(ActConditions.isActScoped(grant.whileConditions()));
        assertEquals(ActCondition.BLOCK, block.actKind());
        assertFalse(block.eval(null, REF, Instant.EPOCH));
        assertTrue(block.readsStat("GatherSpeed") && block.readsStat("BuildThrift_Shaped")
                && block.readsStat("GatherYield_Harvesting"), "the gather steps read every line of the three");
        assertFalse(block.readsStat("DamageBonus"));
    }

    @Test
    void itAnswersABlockByFamilyAndMoment_andNoOtherAct() {
        ZigOnBlockCondition ore = ZigOnBlockCondition.of(new String[] {"BlockFamily:Ore"}, new String[] {"Break"},
                null, null, null, null);
        assertTrue(ore.holdsOnAct(null, null, BlockAct.breaking("Ore_Iron_Stone", null, null), Instant.EPOCH));
        assertFalse(ore.holdsOnAct(null, null, BlockAct.breaking("Rock_Stone", null, null), Instant.EPOCH));
        assertFalse(ore.holdsOnAct(null, null, BlockAct.placing("Ore_Iron_Stone", null), Instant.EPOCH),
                "a placement is not a break");
        assertFalse(ore.holdsOnAct(null, null, new HealAct(null, false), Instant.EPOCH), "an act of another kind");

        ZigOnBlockCondition named = ZigOnBlockCondition.of(new String[] {"Rock_*"}, null, null, null, null, null);
        assertTrue(named.holdsOnAct(null, null, BlockAct.placing("Rock_Stone", null), Instant.EPOCH),
                "a name pattern over the block's id, at any moment");
    }

    @Test
    void itMakesAWorldReadOnlyWhenAKnobAsks_andAReadTheMomentCannotMakeMeetsNothing() {
        AtomicInteger reads = new AtomicInteger();
        BlockAct log = BlockAct.breaking("Wood_Oak_Trunk", () -> {
            reads.incrementAndGet();
            return true;
        }, () -> true);
        ZigOnBlockCondition anyLog = ZigOnBlockCondition.of(new String[] {"BlockFamily:Log"}, null, null, null, null,
                null);
        assertTrue(anyLog.holdsOnAct(null, null, log, Instant.EPOCH));
        assertEquals(0, reads.get(), "no Placed knob, no ledger read");

        ZigOnBlockCondition placedLog = ZigOnBlockCondition.of(new String[] {"BlockFamily:Log"}, null, true, null,
                null, null);
        assertTrue(placedLog.holdsOnAct(null, null, log, Instant.EPOCH));
        assertTrue(placedLog.holdsOnAct(null, null, log, Instant.EPOCH));
        assertEquals(1, reads.get(), "read once for the act, then kept");

        ZigOnBlockCondition tall = ZigOnBlockCondition.of(null, null, null, true, null, null);
        assertFalse(tall.holdsOnAct(null, null, BlockAct.breaking("Wood_Oak_Trunk", null, null), Instant.EPOCH),
                "a break with no position cannot tell, so a TallTree knob never holds there");
        ZigOnBlockCondition shaped = ZigOnBlockCondition.of(null, null, null, null, true, null);
        assertTrue(shaped.holdsOnAct(null, null, BlockAct.placing("Rock_Stone",
                new RecentPlacements.Shape(true, false)), Instant.EPOCH));
        assertFalse(shaped.holdsOnAct(null, null, BlockAct.placing("Rock_Stone", RecentPlacements.Shape.NONE),
                Instant.EPOCH));
        assertFalse(shaped.holdsOnAct(null, null, BlockAct.breaking("Rock_Stone", null, null), Instant.EPOCH),
                "a break has no shape");
    }

    @Test
    void anOnNamingNoMomentCountsAtNone_andTheAuditNamesIt() throws IOException {
        Condition typo = condition("{ \"Id\": \"ZigOnBlock\", \"On\": [ \"Brake\" ] }");
        assertFalse(((ActCondition) typo).holdsOnAct(null, null, BlockAct.breaking("Rock_Stone", null, null),
                Instant.EPOCH), "a word no moment has counts at no moment, never at every one");
        assertTrue(codes("GatherSpeed", typo).contains(ActConditions.ACT_UNKNOWN_MOMENT));
        Condition unknown = condition("{ \"Id\": \"ZigOnBlock\", \"Blocks\": [ \"BlockFamily:Nope\" ] }");
        assertTrue(codes("GatherSpeed", unknown).contains(ActConditions.ACT_UNKNOWN_BLOCK_FAMILY));
        Condition never = condition("{ \"Id\": \"ZigOnBlock\", \"TallTree\": true, \"Shaped\": true }");
        assertTrue(codes("GatherSpeed", never).contains(ActConditions.ACT_NEVER_HOLDS));
        assertTrue(codes("GatherSpeed", condition("{ \"Id\": \"ZigOnBlock\", \"Blocks\": [ \"BlockFamily:Ore\" ] }"))
                .isEmpty(), "a family the server has: nothing to say");
    }

    @Test
    void theConvertedOrePickGivesTheSpeedStepTheSamePercentOnOre_andNothingMoreOnStone() throws IOException {
        StatGrant before = grant(OLD_GRANT);
        StatGrant after = grant(NEW_GRANT);
        for (String block : List.of("Ore_Iron_Stone", "Rock_Stone", "Wood_Oak_Trunk")) {
            double today = GatherSpeedSystem.held(todayPercent(before, block), GatherSpeedSystem.FALLBACK_CEILING);
            double converted = GatherSpeedSystem.held(convertedPercent(after, block),
                    GatherSpeedSystem.FALLBACK_CEILING);
            assertEquals(today, converted, 1e-9, "a hit on " + block);
        }
        assertEquals(15.0, todayPercent(before, "Ore_Iron_Stone"), 1e-9,
                "the old form's own reading, so the comparison is not of two zeros");
    }

    /** Today's step: {@code GatherSpeed} and each {@code GatherSpeed_<Family>} whose family holds the block. */
    private static double todayPercent(@Nonnull StatGrant grant, @Nonnull String block) {
        if (grant.stat().equalsIgnoreCase(GatherSpeedSystem.SPEED_STAT)) {
            return grant.add();
        }
        for (String family : FAMILIES.getOrDefault(block.toLowerCase(Locale.ROOT), Set.of())) {
            if (grant.stat().equalsIgnoreCase(GatherSpeedSystem.FAMILY_PREFIX + family)) {
                return grant.add();
            }
        }
        return 0.0;
    }

    /** The converted step: the plain stat, its act-scoped grant counted only where its list holds on the break. */
    private static double convertedPercent(@Nonnull StatGrant grant, @Nonnull String block) {
        if (!grant.stat().equalsIgnoreCase(GatherSpeedSystem.SPEED_STAT)) {
            return 0.0;
        }
        if (!grant.bound()) {
            return grant.add();
        }
        return ActConditions.holdsOnAct(null, null, grant.whileConditions(), BlockAct.breaking(block, null, null),
                Instant.EPOCH, other -> true) ? grant.add() : 0.0;
    }

    @Nonnull
    private static Set<String> codes(@Nonnull String stat, @Nonnull Condition condition) {
        return Set.copyOf(ActConditions.audit(stat, new Condition[] {condition}).stream()
                .map(ActConditions.Problem::code).toList());
    }

    @Nonnull
    private static StatGrant grant(@Nonnull String json) throws IOException {
        return StatGrant.CODEC.decodeJson(RawJsonReader.fromJsonString(json), new ExtraInfo());
    }

    @Nonnull
    private static Condition condition(@Nonnull String json) throws IOException {
        return Condition.CODEC.decodeJson(RawJsonReader.fromJsonString(json), new ExtraInfo());
    }
}
