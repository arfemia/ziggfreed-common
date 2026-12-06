package com.ziggfreed.common.stats.condition;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.Modifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier;
import com.ziggfreed.common.grant.StatGrant;

/**
 * The proof the hit and heal group converts (B283's C6), on one candidate as the stat-count draft lists it: Foe
 * Lore's "more damage against Undead" ({@code Damage_VsUndead}, Max 50 in its conditional file). A fixture pick
 * granting the old stat (three ranks of 5, one tree or four) pays at a hit what the conditional fold pays today
 * (its value, held to the file's {@code Max}, only when the target meets the file's {@code Target}); the same pick
 * written as {@code DamageBonus} bound {@code While} {@code ZigOnHit} with the file's {@code Target} and a
 * {@code Shared} of the file's {@code Max} pays exactly that through the bound hit term: the same on an Undead foe,
 * nothing on a Trork, held at 50 for four trees, nothing on a hit its holder deals itself. Fixture picks and a fixture
 * file, never the shipped ones.
 */
class ActScopedHitProofTest {

    private static final int DAMAGE_BONUS = 7;

    /** The conditional file as the library ships it for the family (its words cut). */
    private static final String OLD_FILE = """
            { "Target": [ { "Id": "ZigFoeFamily", "Groups": [ "Zig_Foe_Undead" ] } ], "Max": 50,
              "Pays": { "Damage": {} } }
            """;

    /** One rank of today's pick. */
    private static final String OLD_GRANT = "{ \"Stat\": \"Damage_VsUndead\", \"Add\": 5 }";

    /** One rank of the converted pick: the shared stat bound to the hit, the file's Target and Max carried. */
    private static final String NEW_GRANT = """
            { "Stat": "DamageBonus", "Add": 5,
              "While": [ { "Id": "ZigOnHit", "Target": [ { "Id": "ZigFoeFamily", "Groups": [ "Zig_Foe_Undead" ] } ],
                           "Shared": { "Id": "Foe_Undead", "Max": 50 } } ] }
            """;

    @BeforeAll
    static void registerTheConditions() {
        ActScopedConditionTest.registerTheConditions();
    }

    @Test
    void oneTreesRanksPayTheSameOnAnUndeadFoe_andNothingOnAnotherFamily() throws IOException {
        assertSame(1, 3);
    }

    @Test
    void fourTreesPayTheSameHeldAtTheFamilysFifty() throws IOException {
        assertSame(4, 3);
    }

    @Test
    void neitherFormPaysOnAHitItsHolderDealsItself() throws IOException {
        ConditionalStatAsset file = oldFile();
        List<BoundGrants.Entry> converted = converted(1, 3);
        // Today a self-hit asks the target's family, which a player is not in; the converted form never asks.
        assertEquals(0.0, today(file, oldValue(1, 3), null), 1e-9);
        assertEquals(0.0, convertedPays(converted, ActScopedConditionTest.hit("Zig_Foe_Undead", true)), 1e-9);
    }

    /** The two forms agree on an Undead foe, a Trork and a hit with no known family, for {@code trees} trees. */
    private static void assertSame(int trees, int ranks) throws IOException {
        ConditionalStatAsset file = oldFile();
        double value = oldValue(trees, ranks);
        List<BoundGrants.Entry> converted = converted(trees, ranks);
        for (String family : new String[] {"Zig_Foe_Undead", "Zig_Foe_Trork", null}) {
            double today = today(file, value, family);
            double after = convertedPays(converted, ActScopedConditionTest.hit(family, false));
            assertEquals(today, after, 1e-9, trees + " tree(s), a foe of " + family);
        }
        assertEquals(Math.min(5.0 * ranks * trees, 50.0), today(file, value, "Zig_Foe_Undead"), 1e-9,
                "the old form's own reading, to show the comparison is not of two zeros");
    }

    /** What the conditional fold pays today on a hit: its value held to Max, only when the Target holds. */
    private static double today(@Nonnull ConditionalStatAsset file, double value, String targetFamily) {
        boolean meets = targetFamily != null && ActScopedConditionTest.hit(targetFamily, false)
                .targetMeets(file.targetConditions());
        return meets ? ConditionalStats.paidAt(value, 1.0, file.max()) : 0.0;
    }

    /** What the bound hit term pays the converted entries on {@code hit}, through the hit condition's own answer. */
    private static double convertedPays(@Nonnull List<BoundGrants.Entry> entries,
            @Nonnull ZigOnHitCondition.HitView hit) {
        return BoundGrants.hitSum(entries, (stat, id) -> stat == DAMAGE_BONUS, conditions -> {
            for (Condition condition : conditions) {
                if (condition instanceof ZigOnHitCondition onHit && !onHit.answer(hit)) {
                    return false;
                }
            }
            return true;
        }, System.nanoTime());
    }

    /** The old stat's value: each tree's pick held at {@code ranks}, every rank its Add. */
    private static double oldValue(int trees, int ranks) throws IOException {
        StatGrant rank = ActScopedConditionTest.grant(OLD_GRANT);
        return rank.add() * ranks * trees;
    }

    /** The converted pick's bound modifiers, one per tree (a pick's ranks written as one amount, as the writer does). */
    @Nonnull
    private static List<BoundGrants.Entry> converted(int trees, int ranks) throws IOException {
        List<BoundGrants.Entry> out = new ArrayList<>();
        for (int tree = 0; tree < trees; tree++) {
            StatGrant rank = ActScopedConditionTest.grant(NEW_GRANT);
            out.add(new BoundGrants.Entry(BoundGrants.MODIFIER_PREFIX + "tree" + tree + ":foe_lore", DAMAGE_BONUS,
                    rank.stat(), new StaticModifier(Modifier.ModifierTarget.MAX,
                            StaticModifier.CalculationType.ADDITIVE, (float) (rank.add() * ranks)),
                    rank.whileConditions()));
        }
        return out;
    }

    @Nonnull
    private static ConditionalStatAsset oldFile() throws IOException {
        return ConditionalStatAsset.CODEC.decodeJsonAsset(RawJsonReader.fromJsonString(OLD_FILE),
                new AssetExtraInfo<>(new AssetExtraInfo.Data(ConditionalStatAsset.class, "Damage_VsUndead", null)));
    }
}
