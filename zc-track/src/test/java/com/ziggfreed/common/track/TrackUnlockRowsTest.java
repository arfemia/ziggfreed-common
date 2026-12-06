package com.ziggfreed.common.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.curve.CurveTable;
import com.ziggfreed.common.validation.Finding;
import com.ziggfreed.common.validation.Severity;

/**
 * A track's {@code Unlocks} as a ladder one parent track writes for every track under it: a child keeps the parent's
 * rows and retunes or adds a row by its name (the leaves it writes over the parent row's), a row switched off pays
 * nothing and is no next reward, and {@code {Track}} in a reward's leaf stands for the paying track's id.
 */
class TrackUnlockRowsTest {

    private static final String PARENT = "{ \"Unlocks\": ["
            + " { \"Id\": \"cache_25\", \"At\": [ 25 ], \"Rewards\": [ { \"Kind\": \"Item\","
            + " \"Params\": { \"Item\": \"Your_Cache\", \"Count\": \"1\" } } ] },"
            + " { \"Id\": \"cape\", \"At\": [ 100 ], \"Rewards\": [ { \"Kind\": \"Item\","
            + " \"Params\": { \"Item\": \"Cape_{Track}\", \"Count\": \"1\" } } ] } ] }";

    @Test
    void aChildKeepsItsParentsLadderAndRetunesOneRowByName() throws IOException {
        TrackAsset parent = decode("Your_Skill_Base", null, PARENT);
        TrackAsset child = decode("Your_Skill", parent, "{ \"Parent\": \"Your_Skill_Base\", \"Unlocks\": ["
                + " { \"Id\": \"Cape\", \"At\": [ 90 ] },"
                + " { \"Id\": \"level_10\", \"At\": [ 10 ], \"Rewards\": [ { \"Kind\": \"Item\","
                + " \"Params\": { \"Item\": \"Your_Bar\", \"Count\": \"2\" } } ] } ] }");

        assertEquals(List.of("cache_25", "cape", "level_10"), keys(child), "the parent's rows, then the new one");
        TrackAsset.Unlock cape = child.unlocks().get(1);
        assertEquals(90, cape.nextLevelAfter(0), "the leaf the child writes wins");
        assertEquals("Cape_{Track}", cape.rewards().get(0).param("Item"), "the leaf it leaves out is the parent's");
        assertEquals(List.of("cache_25", "cape"), keys(parent), "the parent itself is untouched");
    }

    @Test
    void aTrackWritingNoUnlocksTakesItsParentsWhole() throws IOException {
        TrackAsset parent = decode("Your_Skill_Base", null, PARENT);
        TrackAsset child = decode("Your_Other_Skill", parent, "{ \"Parent\": \"Your_Skill_Base\" }");
        assertEquals(keys(parent), keys(child));
    }

    @Test
    void aRowSwitchedOffPaysNothingAndIsNoNextReward() throws IOException {
        TrackAsset parent = decode("Your_Skill_Base", null, PARENT);
        TrackAsset child = decode("Your_Skill", parent, "{ \"Parent\": \"Your_Skill_Base\", \"Unlocks\": ["
                + " { \"Id\": \"cape\", \"Enabled\": false } ] }");

        assertEquals(List.of("cache_25"), keys(child), "a row switched off is left out of every pass");
        assertEquals(25, child.nextUnlockAbove(10));
        assertEquals(0, child.nextUnlockAbove(25), "nothing left above the last row that pays");
        assertEquals(100, parent.nextUnlockAbove(25));
    }

    @Test
    void theTrackTokenStandsForThePayingTrack() {
        RewardSpec spec = RewardSpec.of("Item", Map.of("Item", "Cape_{Track}", "Count", "1"));
        RewardSpec filled = TrackUnlocks.filled(spec, "Mining");
        assertEquals("Cape_Mining", filled.param("Item"), "as the track's file spells its id");
        assertEquals("1", filled.param("Count"));
        RewardSpec plain = RewardSpec.of("Item", Map.of("Item", "Your_Cache"));
        assertSame(plain, TrackUnlocks.filled(plain, "Mining"), "a reward with no token is kept as it is");
    }

    @Test
    void theNameTokenStandsForWhatThePayingTrackIsCalled() {
        RewardSpec spec = RewardSpec.of("Command", Map.of("Command", "say {player} reached {TrackName} 25 ({Track})"));
        int[] asked = {0};
        RewardSpec filled = TrackUnlocks.filled(spec, "Your_Track_Two", () -> {
            asked[0]++;
            return "Your Second Track";
        });
        assertEquals("say {player} reached Your Second Track 25 (Your_Track_Two)", filled.param("Command"),
                "the name as its source says it, the id as written, every other placeholder left for the reward");
        assertEquals(1, asked[0], "the name is read once a reward");
        RewardSpec plain = RewardSpec.of("Item", Map.of("Item", "Your_Cache"));
        assertSame(plain, TrackUnlocks.filled(plain, "Mining", () -> {
            throw new AssertionError("a reward naming no track reads no name");
        }));
    }

    @Test
    void aFilledItemNoPackLoadsIsLeftOutAndNamedByTheAudit() throws IOException {
        TrackAsset parent = decode("Your_Skill_Base", null, PARENT);
        TrackAsset child = decode("Your_Skill", parent, "{ \"Parent\": \"Your_Skill_Base\" }");

        RewardSpec cape = TrackUnlocks.filled(child.unlocks().get(1).rewards().get(0), child.getId());
        assertEquals("Cape_Your_Skill", TrackUnlocks.missingItem(cape, id -> false), "a definite no is named");
        assertNull(TrackUnlocks.missingItem(cape, id -> null), "a check that cannot answer names nothing");
        assertNull(TrackUnlocks.missingItem(cape, id -> true));

        List<Finding> findings = TrackValidator.auditFilledItems(List.of(child), id -> !id.startsWith("Cape_"));
        assertEquals(1, findings.size(), "the cape row, the one whose filled item does not load: " + findings);
        assertEquals(TrackValidator.UNLOCK_ITEM_NOT_LOADED, findings.get(0).code());
        assertEquals(Severity.WARNING, findings.get(0).severity());

        TrackAsset off = decode("Your_Skill", parent, "{ \"Parent\": \"Your_Skill_Base\", \"Unlocks\": ["
                + " { \"Id\": \"cape\", \"Enabled\": false } ] }");
        assertEquals(List.of(), TrackValidator.auditFilledItems(List.of(off), id -> false),
                "a row switched off is no finding, and an authored item (no token) is not this audit's");
    }

    @Test
    void aRowWrittenOverItsParentRowKeepsTheParentsAuto() throws IOException {
        TrackAsset parent = decode("Your_Skill_Base", null, "{ \"Unlocks\": ["
                + " { \"Id\": \"rank\", \"At\": [ 50 ], \"Auto\": [ { \"Kind\": \"Title\","
                + " \"Params\": { \"Title\": \"Your_Title\" } } ] } ] }");
        TrackAsset child = decode("Your_Skill", parent, "{ \"Parent\": \"Your_Skill_Base\", \"Unlocks\": ["
                + " { \"Id\": \"rank\", \"At\": [ 60 ] } ] }");

        TrackAsset.Unlock rank = child.unlocks().get(0);
        assertEquals(60, rank.nextLevelAfter(0), "the leaf the child writes wins");
        assertEquals(1, rank.autoRewards().size(), "the Auto it leaves out is the parent row's");
        assertEquals("Your_Title", rank.autoRewards().get(0).param("Title"));
    }

    /**
     * R641: a prestige starts the climb again but never lowers the best level the rows pay against, nor a row's
     * mark, so climbing back past a rung pays it nothing again; a row whose mark stands below the climb still pays.
     */
    @Test
    void aPrestigedClimbBackPastARungPaysItNothingAgain() throws IOException {
        TrackAsset parent = decode("Your_Skill_Base", null, "{ \"Unlocks\": ["
                + " { \"Id\": \"cache_25\", \"At\": [ 25 ] }, { \"Id\": \"cape\", \"At\": [ 100 ] } ] }");
        TrackAsset track = decode("Your_Skill", parent, "{ \"Parent\": \"Your_Skill_Base\" }");
        TrackDef def = new TrackDef(track, LADDER_CURVE);
        UUID player = UUID.randomUUID();

        TrackRecord atHundred = new TrackRecord(LADDER_CURVE.floorOf(100), 0.0, 100, 0, Map.of());
        TrackRecord paid = TrackUnlocks.plan(player, null, def, atHundred, def.best(atHundred)).record();
        assertEquals(25, paid.paidThrough("cache_25"));
        assertEquals(100, paid.paidThrough("cape"));

        // As TrackService.prestige leaves the record: best kept, the climb started again, the marks untouched.
        TrackRecord prestiged = paid.withBest(def.best(paid)).withValue(def.start(), 0.0).withPrestige(1)
                .withPrestigedFrom(paid.value());
        TrackRecord climbedBack = prestiged.withValue(LADDER_CURVE.floorOf(30), 0.0);
        assertEquals(30, def.level(climbedBack));
        assertEquals(100, def.best(climbedBack), "the best level a prestige never lowers");
        TrackUnlocks.Plan again = TrackUnlocks.plan(player, null, def, climbedBack, def.best(climbedBack));
        assertEquals(climbedBack, again.record(), "no mark moves, so no rung pays twice");
        assertEquals(List.of(), again.owed());

        TrackRecord unmarked = new TrackRecord(climbedBack.value(), 0.0, climbedBack.best(), 1, Map.of());
        assertEquals(25, TrackUnlocks.plan(player, null, def, unmarked, def.best(unmarked)).record()
                .paidThrough("cache_25"), "a rung with no mark is paid against the best level (the control)");
    }

    private static final CurveTable LADDER_CURVE = CurveTable.build(
            List.of(CurveTable.Piece.hybrid(300, 200, 200)), 0L, List.of());

    private static List<String> keys(TrackAsset track) {
        List<String> out = new ArrayList<>();
        for (TrackAsset.Unlock row : track.unlocks()) {
            out.add(row.key());
        }
        return out;
    }

    private static TrackAsset decode(String id, @Nullable TrackAsset parent, String json) throws IOException {
        return TrackAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), parent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, id,
                        parent == null ? null : parent.getId())));
    }
}
