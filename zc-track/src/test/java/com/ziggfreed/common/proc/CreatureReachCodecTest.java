package com.ziggfreed.common.proc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.effect.grid.RuntimeEffectGrid;
import com.ziggfreed.common.validation.Finding;

/**
 * The creature pieces' shapes, decoded from their files: a held effect's Reach reaching owned and tamed creatures with
 * a Share and a Fetch and no Effect of its own, an AllyHitIncoming's Ally kinds, a CompanionHit's Companion
 * conditions, a Lead order and a stat change by the moment's amount; the audit reads a share-only file as well formed;
 * and the share's runtime effect ids and bodies are the shape the grid writes.
 */
class CreatureReachCodecTest {

    private static final ProcValidator.Vocabulary KNOWN = new ProcValidator.Vocabulary(
            id -> id.equalsIgnoreCase("Known_Effect"),
            id -> id.equalsIgnoreCase("Known_Stat"),
            id -> id.equalsIgnoreCase("Known_Root"),
            id -> false,
            id -> false,
            (track, pick) -> track.equalsIgnoreCase("Pets") && pick.equalsIgnoreCase("Sharp_Teeth"));

    @Test
    void aHeldReach_readsOwnedTamedShareAndFetch_andNeedsNoEffect() throws IOException {
        HeldEffectAsset held = held("{ \"Requires\": { \"Factors\": [ { \"Factor\": \"ziggfreedcommon:track_pick\","
                + " \"Param\": \"Pets/Sharp_Teeth\", \"Min\": 1 } ] },"
                + " \"Reach\": { \"Owned\": true, \"Tamed\": true, \"Self\": false, \"Radius\": 64,"
                + " \"Share\": [ { \"Stat\": \"Known_Stat\", \"Amount\": { \"Base\": 4 } },"
                + " { \"Stat\": \"Known_Stat\", \"Every\": 5, \"Amount\": { \"Base\": 1 } },"
                + " { \"Stat\": \"Known_Stat\", \"Percent\": 50 } ] },"
                + " \"Fetch\": { \"Radius\": { \"Base\": 6 }, \"Every\": 0.25 } }");
        HeldEffectAsset.Reach reach = held.reach();
        assertNotNull(reach);
        assertTrue(reach.owned());
        assertTrue(reach.tamed());
        assertFalse(reach.reachesNoKind());
        assertEquals(3, reach.share().length);
        assertEquals(0, reach.share()[0].everySeconds(), "a raised maximum unless Every is written");
        assertEquals(5, reach.share()[1].everySeconds());
        assertEquals(50.0, reach.share()[2].percent(), 1e-9);
        assertNotNull(held.fetch());
        assertEquals(1.0, held.fetch().every(), 1e-9, "a fetch waits at least a second");
        assertTrue(held.carriesMore());
        List<Finding> findings = ProcValidator.audit(Map.of(), Map.of(), Map.of("sharp_teeth", held), KNOWN);
        assertEquals(List.of(), findings, "a share-only aura names no effect and is well formed");
    }

    @Test
    void aSharedStatTheServerLacks_isAnError() throws IOException {
        HeldEffectAsset held = held("{ \"Requires\": { \"Factors\": [ { \"Factor\": \"ziggfreedcommon:track_pick\","
                + " \"Param\": \"Pets/Sharp_Teeth\", \"Min\": 1 } ] },"
                + " \"Reach\": { \"Owned\": true, \"Share\": [ { \"Stat\": \"Missing_Stat\" } ] } }");
        List<Finding> findings = ProcValidator.audit(Map.of(), Map.of(), Map.of("sharp_teeth", held), KNOWN);
        assertTrue(findings.stream().anyMatch(f -> ProcValidator.UNKNOWN_STAT.equals(f.code())));
    }

    @Test
    void anAllyIncoming_readsItsKinds_andACompanionHitItsCreatureConditions() throws IOException {
        ProcAsset plain = proc("{ \"Trigger\": \"AllyHitIncoming\", \"Actions\": [ { \"Soak\": {} } ] }");
        assertTrue(plain.allyKinds().players(), "players alone unless written");
        assertFalse(plain.allyKinds().creatures());
        ProcAsset creatures = proc("{ \"Trigger\": \"AllyHitIncoming\", \"Ally\": { \"Players\": false,"
                + " \"Owned\": true, \"Tamed\": true }, \"Actions\": [ { \"Soak\": {} } ] }");
        assertFalse(creatures.allyKinds().players());
        assertTrue(creatures.allyKinds().owned());
        assertTrue(creatures.allyKinds().tamed());
        ProcAsset companion = proc("{ \"Trigger\": \"CompanionHit\","
                + " \"Actions\": [ { \"Area\": { \"Owned\": true, \"Tamed\": true },"
                + " \"ChangeStat\": { \"Stat\": \"Known_Stat\", \"ByAmount\": true, \"Amount\": { \"Base\": -0.04 } },"
                + " \"Lead\": { \"Owned\": true, \"Radius\": { \"Base\": 24 }, \"Come\": true,"
                + " \"FollowSeconds\": { \"Base\": 60 }, \"Forget\": true } } ] }");
        assertEquals(ProcTrigger.COMPANION_HIT, companion.trigger());
        ProcAction action = companion.actions().get(0);
        assertNotNull(action.area());
        assertTrue(action.area().owned() && action.area().tamed() && action.area().friendly());
        assertTrue(action.changeStat().byAmount());
        assertNotNull(action.lead());
        assertTrue(action.lead().owned() && action.lead().come() && action.lead().forget());
        assertFalse(action.isEmpty(), "a Lead alone does something");
    }

    @Test
    void aShare_isOneRuntimeEffectPerValue_aRegainItsOwnChannel() {
        assertEquals("Zig_Share_DamageBonus_12", HeldShares.effectId("DamageBonus", 12));
        assertEquals("Zig_Share_Health_Every5_10", HeldShares.effectId("Health" + HeldShares.EVERY_MARK + 5, 10));
        assertEquals(12, HeldShares.valueOf("Zig_Share_DamageBonus_12"));
        assertTrue(HeldShares.stronger(12, 8), "a stronger share is kept");
        assertFalse(HeldShares.stronger(8, 12), "a weaker one is replaced");
        String raised = HeldShares.body(new RuntimeEffectGrid.Bucket("DamageBonus", 12));
        assertTrue(raised.contains("\"RawStatModifiers\"") && raised.contains("\"Target\":\"Max\""));
        String regain = HeldShares.body(new RuntimeEffectGrid.Bucket("Health" + HeldShares.EVERY_MARK + 5, 10));
        assertTrue(regain.contains("\"ValueType\":\"Percent\"") && regain.contains("\"DamageCalculatorCooldown\":5")
                && regain.contains("\"Health\":1.0"), regain);
    }

    private static HeldEffectAsset held(String json) throws IOException {
        HeldEffectAsset noParent = null;
        return HeldEffectAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), noParent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(HeldEffectAsset.class, "Your_Held", null)));
    }

    private static ProcAsset proc(String json) throws IOException {
        ProcAsset noParent = null;
        return ProcAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), noParent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(ProcAsset.class, "Your_Proc", null)));
    }
}
