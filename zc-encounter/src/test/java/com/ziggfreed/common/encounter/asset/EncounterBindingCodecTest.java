package com.ziggfreed.common.encounter.asset;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Duration;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.encounter.ledger.EncounterFeat;

/**
 * The two encounter types' decode contract: what an absent leaf reads as, that {@code Enabled}
 * defaults on, and that an owner overlay decoded against the pack row keeps every leaf it did not
 * mention (the leaf-by-leaf merge every owner file relies on).
 */
public class EncounterBindingCodecTest {

    public static EncounterBindingAsset binding(String json, String id, EncounterBindingAsset parent) throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(EncounterBindingAsset.class, id, parent == null ? null : id);
        return EncounterBindingAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), parent,
                new AssetExtraInfo<>(data));
    }

    public static EncounterParticipationAsset rule(String json, String id) throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(EncounterParticipationAsset.class, id, null);
        return EncounterParticipationAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), null,
                new AssetExtraInfo<>(data));
    }

    @Test
    void anEmptyRowIsEnabledAndBindsItsOwnId() throws IOException {
        EncounterBindingAsset row = binding("{}", "my_boss", null);
        assertTrue(row.isEnabled());
        assertEquals("my_boss", row.encounterAsset());
        assertNull(row.getSubject());
        assertNull(row.getScale());
        assertNull(row.getLoot());
        assertNull(row.getNameKey());
    }

    @Test
    void everyGroupDecodesAndReadsItsDefaultsForAnAbsentLeaf() throws IOException {
        EncounterBindingAsset row = binding("{\"EncounterAsset\": \"Some_Script\", \"Enabled\": false,"
                + " \"Subject\": {\"AnyOccupiedSlot\": true}, \"Scale\": {\"HealthPerMember\": 0.35},"
                + " \"Timing\": {\"WipeGraceSeconds\": 20}, \"Loot\": {\"ToKiller\": true},"
                + " \"Feedback\": {\"Defeated\": \"My_Defeated\"}, \"Discovery\": {\"MapMarker\": true},"
                + " \"Leaderboard\": {\"Bucket\": \"bosses\"}, \"Progression\": {\"Difficulty\": \"hard\"}}", "row", null);
        assertFalse(row.isEnabled());
        assertEquals("Some_Script", row.encounterAsset());
        assertEquals(EncounterBindingAsset.DEFAULT_TARGET_SLOT, row.getSubject().targetSlot());
        assertTrue(row.getSubject().anyOccupiedSlot());
        assertEquals(0.35, row.getScale().healthPerMember(), 1e-9);
        assertEquals(EncounterBindingAsset.Scale.DEFAULT_MAX_HEALTH_MULTIPLIER, row.getScale().maxHealthMultiplier(), 1e-9);
        assertTrue(row.getScale().reconcileOnPhase());
        assertEquals(20, row.getTiming().wipeGraceSeconds());
        assertEquals(EncounterBindingAsset.Timing.DEFAULT_MAX_RUN_SECONDS, row.getTiming().maxRunSeconds());
        assertNull(row.getTiming().rest(), "no rest beyond the script's own timeout when none is authored");
        assertEquals(java.util.List.of("ToKiller"), row.getLoot().retiredLeaves(),
                "a retired leaf is still read from a file, so it can be named once in the log");
        assertEquals("My_Defeated", row.getFeedback().defeated());
        assertEquals(EncounterBindingAsset.DEFAULT_ENGAGED_MOMENT, row.getFeedback().engaged());
        assertTrue(row.getDiscovery().mapMarker());
        assertEquals(EncounterBindingAsset.Discovery.DEFAULT_FOLLOW_SECONDS, row.getDiscovery().followSeconds());
        assertEquals("bosses", row.getLeaderboard().getBucket());
        assertEquals("hard", row.getProgression().getDifficulty());
    }

    @Test
    void theRestIsAnIsoDurationOnTheWorldClockAndSurvivesAnOverlay() throws IOException {
        EncounterBindingAsset pack = binding("{\"Timing\": {\"WipeGraceSeconds\": 45, \"Rest\": \"P1D\"}}", "row", null);
        assertEquals(Duration.ofDays(1), pack.getTiming().rest());
        assertEquals(45, pack.getTiming().wipeGraceSeconds());
        EncounterBindingAsset hours = binding("{\"Timing\": {\"Rest\": \"PT8H\"}}", "hours", null);
        assertEquals(Duration.ofHours(8), hours.getTiming().rest());
        EncounterBindingAsset owner = binding("{\"Timing\": {\"WipeGraceSeconds\": 30}}", "row", pack);
        assertEquals(Duration.ofDays(1), owner.getTiming().rest(), "an overlay that says nothing of the rest keeps it");
        assertEquals(30, owner.getTiming().wipeGraceSeconds());
    }

    @Test
    void thePhaseLootMapIsKeyedByTheScriptsOwnStateName() throws IOException {
        EncounterBindingAsset row = binding("{\"Loot\": {\"OnPhase\": {\"Phase_2\": {\"Lootables\": [\"p2\"]}}}}",
                "row", null);
        assertNotNull(row.getLoot().getOnPhase().get("Phase_2"));
        assertEquals("p2", row.getLoot().getOnPhase().get("Phase_2").getLootables()[0]);
    }

    @Test
    void anOwnerOverlayKeepsEveryLeafItDidNotMention() throws IOException {
        EncounterBindingAsset pack = binding("{\"EncounterAsset\": \"Some_Script\", \"NameKey\": \"my.name\","
                + " \"Scale\": {\"HealthPerMember\": 0.35, \"MaxHealthMultiplier\": 4.0},"
                + " \"Timing\": {\"WipeGraceSeconds\": 20}}", "row", null);
        EncounterBindingAsset owner = binding("{\"Enabled\": false, \"Scale\": {\"HealthPerMember\": 0.5}}", "row", pack);
        assertFalse(owner.isEnabled());
        assertEquals("Some_Script", owner.encounterAsset(), "the script name survived the overlay");
        assertEquals("my.name", owner.getNameKey());
        assertEquals(0.5, owner.getScale().healthPerMember(), 1e-9, "the mentioned leaf changed");
        assertEquals(4.0, owner.getScale().maxHealthMultiplier(), 1e-9, "the unmentioned sibling leaf survived");
        assertEquals(20, owner.getTiming().wipeGraceSeconds(), "an unmentioned group survived whole");
    }

    @Test
    void aParticipationRuleDecodesBareNumbersAndGroupsAlike() throws IOException {
        EncounterParticipationAsset rule = rule("{\"Match\": \"*Warden*\", \"Where\": {\"GameplayConfig\": [\"Grove\"]},"
                + " \"DamageDealt\": 1.0, \"Presence\": {\"Base\": 0.1}, \"MinShare\": 0.05, \"CreditDead\": false}", "r");
        assertEquals("*Warden*", rule.matchOrAll());
        assertEquals("Grove", rule.getWhere().getGameplayConfig()[0]);
        assertEquals(1.0, rule.getDamageDealt().baseOrZero(), 1e-9);
        assertEquals(0.1, rule.getPresence().baseOrZero(), 1e-9);
        assertNull(rule.getDamageTaken());
        assertEquals(0.05, rule.getMinShare(), 1e-9);
        assertFalse(rule.getCreditDead());
        assertTrue(rule.isEnabled());
        assertEquals("*", rule("{}", "bare").matchOrAll());
    }

    @Test
    void theSpecLaysTheOverrideOverTheRuleOverThePosture() throws IOException {
        EncounterParticipationAsset rule = rule("{\"DamageDealt\": 2.0, \"DamageTaken\": 0.5, \"MinShare\": 0.1}", "r");
        EncounterBindingAsset row = binding("{\"Participation\": {\"DamageTaken\": 0.75, \"CreditDead\": false}}", "row", null);
        ParticipationSpec spec = ParticipationSpec.of(rule, row.getParticipation());
        assertEquals(2.0, spec.damageDealt().baseOrZero(), 1e-9, "from the rule");
        assertEquals(0.75, spec.damageTaken().baseOrZero(), 1e-9, "from the override");
        assertEquals(0.1, spec.minShare(), 1e-9, "from the rule");
        assertFalse(spec.creditDead(), "from the override");
        assertTrue(spec.creditDisconnected(), "the posture");
        assertNull(spec.presence(), "nothing authored presence");
        ParticipationSpec bare = ParticipationSpec.of(null, null);
        assertEquals(1.0, bare.weightsFor((f, p) -> null).damageDealt(), 1e-9);
        assertEquals(0.0, bare.weightsFor((f, p) -> null).presence(), 1e-9);
    }

    @Test
    void theAddsWeightDecodesOnTheRuleAndTheRowAndWeighsNothingWhenNeitherWritesIt() throws IOException {
        EncounterParticipationAsset rule = rule("{\"DamageToAdds\": 0.5}", "r");
        assertEquals(0.5, rule.getDamageToAdds().baseOrZero(), 1e-9);
        EncounterBindingAsset row = binding("{\"Participation\": {\"DamageToAdds\": {\"Base\": 2.5}}}", "row", null);
        assertEquals(2.5, row.getParticipation().getDamageToAdds().baseOrZero(), 1e-9);
        assertEquals(2.5, ParticipationSpec.of(rule, row.getParticipation()).weightsFor((f, p) -> null).damageToAdds(),
                1e-9, "the row's own leaf over the rule's");
        assertEquals(0.5, ParticipationSpec.of(rule, null).weightsFor((f, p) -> null).damageToAdds(), 1e-9,
                "the rule's leaf");
        assertNull(ParticipationSpec.of(null, null).damageToAdds(), "nothing authored the adds' weight");
        assertEquals(0.0, ParticipationSpec.of(null, null).weightsFor((f, p) -> null).damageToAdds(), 1e-9,
                "unauthored, damage to the adds weighs nothing");
        EncounterBindingAsset owner = binding("{\"Participation\": {\"Presence\": 2.0}}", "row", row);
        assertEquals(2.5, owner.getParticipation().getDamageToAdds().baseOrZero(), 1e-9,
                "an overlay that says nothing of the adds keeps their weight");
    }

    @Test
    void featsDecodeByNameAndAnOverlayRetunesOneFeatAndKeepsTheRest() throws IOException {
        EncounterBindingAsset pack = binding("{\"Progression\": {\"Difficulty\": \"hard\", \"Feats\": {"
                + "\"Bombs_Only\": {\"Subject\": {\"OnlyHitTags\": [\"yourmod_Bomb\", \"yourmod_Bomb_Burn\"]}},"
                + "\"Blank\": {}}}}", "row", null);
        List<EncounterFeat> feats = pack.getProgression().feats();
        assertEquals(List.of("Bombs_Only", "Blank"), feats.stream().map(EncounterFeat::name).toList(),
                "every feat, in authored order");
        assertEquals(Set.of("yourmod_bomb", "yourmod_bomb_burn"), feats.get(0).subjectHitTags(),
                "the tags, folded so a hit's own spelling never matters");
        assertFalse(feats.get(1).hasCondition(), "a feat that writes no condition sets none");
        assertNull(binding("{}", "bare", null).getProgression(), "nothing authored, no feats");

        EncounterBindingAsset owner = binding("{\"Progression\": {\"Feats\": {"
                + "\"Bombs_Only\": {\"Subject\": {\"OnlyHitTags\": [\"yourmod_Big_Bomb\"]}},"
                + "\"Swift\": {\"Subject\": {\"OnlyHitTags\": [\"yourmod_Arrow\"]}}}}}", "row", pack);
        List<String> names = owner.getProgression().feats().stream().map(EncounterFeat::name).toList();
        assertTrue(names.containsAll(List.of("Bombs_Only", "Blank", "Swift")) && names.size() == 3,
                "an overlay adds a feat by name and keeps the ones it did not mention: " + names);
        assertEquals(Set.of("yourmod_big_bomb"), owner.getProgression().feats().stream()
                .filter(f -> f.name().equals("Bombs_Only")).findFirst().orElseThrow().subjectHitTags(),
                "the mentioned feat's tag list replaces the parent's whole");
        assertEquals("hard", owner.getProgression().getDifficulty(), "the sibling leaf survived");
    }

    @Test
    void theSpoilsGroupDecodesReadsItsDefaultsAndAnOverlayKeepsWhatItDidNotMention() throws IOException {
        EncounterBindingAsset bare = binding("{}", "bare", null);
        assertNull(bare.getSpoils());
        assertTrue(bare.spoilsOrDefault().enabled(), "every bound fight leaves a chest unless its row says not");
        assertEquals(EncounterBindingAsset.Spoils.DEFAULT_PROP, bare.spoilsOrDefault().prop());
        assertEquals(EncounterBindingAsset.Spoils.DEFAULT_LIFETIME_SECONDS, bare.spoilsOrDefault().lifetimeSeconds());

        EncounterBindingAsset pack = binding("{\"Spoils\": {\"Prop\": \"Furniture_Ancient_Chest_Small\","
                + " \"Lifetime\": 120}}", "row", null);
        assertTrue(pack.getSpoils().enabled());
        assertEquals("Furniture_Ancient_Chest_Small", pack.getSpoils().prop());
        assertEquals(120, pack.getSpoils().lifetimeSeconds());
        assertEquals(EncounterBindingAsset.Spoils.DEFAULT_LIFETIME_SECONDS,
                binding("{\"Spoils\": {\"Lifetime\": 0}}", "zero", null).getSpoils().lifetimeSeconds(),
                "a lifetime of nothing reads as the default");

        EncounterBindingAsset owner = binding("{\"Spoils\": {\"Enabled\": false}}", "row", pack);
        assertFalse(owner.getSpoils().enabled(), "the mentioned leaf changed");
        assertEquals("Furniture_Ancient_Chest_Small", owner.getSpoils().prop(), "the unmentioned sibling survived");
        assertEquals(120, owner.getSpoils().lifetimeSeconds());
    }

    @Test
    void theAddsGroupDecodesItsOwnLeavesAndReadsItsDefaults() throws IOException {
        EncounterBindingAsset row = binding("{\"Scale\": {\"HealthPerMember\": 0.35, \"Adds\": {\"HealthPerMember\": 0.2}}}",
                "row", null);
        EncounterBindingAsset.AddScale adds = row.getScale().getAdds();
        assertNotNull(adds);
        assertEquals(0.2, adds.healthPerMember(), 1e-9);
        assertEquals(EncounterBindingAsset.AddScale.DEFAULT_HEALTH_MULTIPLIER, adds.healthMultiplier(), 1e-9);
        assertEquals(EncounterBindingAsset.AddScale.DEFAULT_HEALTH_PER_POWER_POINT, adds.healthPerPowerPoint(), 1e-9);
        assertEquals(EncounterBindingAsset.AddScale.DEFAULT_MAX_HEALTH_MULTIPLIER, adds.maxHealthMultiplier(), 1e-9);
        assertEquals(0.35, row.getScale().healthPerMember(), 1e-9, "the subject's own leaf is untouched");
    }

    @Test
    void theCompanionGroupDecodesBothSwitchesOffUnlessWrittenAndAnOverlayKeepsWhatItDidNotMention()
            throws IOException {
        assertNull(binding("{\"Scale\": {\"HealthPerMember\": 0.35}}", "bare", null).getScale().getCompanion(),
                "a row that writes no Companion group lets a companion scale nothing");
        EncounterBindingAsset.Companion empty = binding("{\"Scale\": {\"Companion\": {}}}", "empty", null)
                .getScale().getCompanion();
        assertNotNull(empty);
        assertFalse(empty.health(), "Health is off unless written");
        assertFalse(empty.damage(), "Damage is off unless written");
        assertFalse(empty.any());

        EncounterBindingAsset pack = binding("{\"Scale\": {\"Companion\": {\"Health\": true, \"Damage\": true}}}",
                "row", null);
        assertTrue(pack.getScale().getCompanion().health());
        assertTrue(pack.getScale().getCompanion().damage());
        assertFalse(pack.getScale().growsSubject(), "a Companion-only Scale grows the subject by none of its own terms");

        EncounterBindingAsset owner = binding("{\"Scale\": {\"Companion\": {\"Damage\": false}}}", "row", pack);
        assertFalse(owner.getScale().getCompanion().damage(), "the mentioned leaf changed");
        assertTrue(owner.getScale().getCompanion().health(), "the unmentioned sibling survived");
        EncounterBindingAsset quiet = binding("{\"Scale\": {\"HealthPerMember\": 0.4}}", "row", pack);
        assertTrue(quiet.getScale().getCompanion().health(), "an overlay that says nothing of the companion keeps it");
        assertTrue(quiet.getScale().growsSubject(), "and its own per-member term now grows the subject too");
    }

    @Test
    void aRowWithoutAddsScalesNoAddAndAnOverlayKeepsTheAddsLeavesItDidNotMention() throws IOException {
        assertNull(binding("{\"Scale\": {\"HealthPerMember\": 0.35}}", "bare", null).getScale().getAdds());
        EncounterBindingAsset pack = binding("{\"Scale\": {\"Adds\": {\"HealthPerMember\": 0.2, \"MaxHealthMultiplier\": 3.0}}}",
                "row", null);
        EncounterBindingAsset owner = binding("{\"Scale\": {\"Adds\": {\"HealthPerMember\": 0.5}}}", "row", pack);
        assertEquals(0.5, owner.getScale().getAdds().healthPerMember(), 1e-9, "the mentioned leaf changed");
        assertEquals(3.0, owner.getScale().getAdds().maxHealthMultiplier(), 1e-9, "the unmentioned sibling survived");
        EncounterBindingAsset quiet = binding("{\"Scale\": {\"HealthPerMember\": 0.4}}", "row", pack);
        assertEquals(0.2, quiet.getScale().getAdds().healthPerMember(), 1e-9,
                "an overlay that says nothing of the adds keeps them");
    }
}
