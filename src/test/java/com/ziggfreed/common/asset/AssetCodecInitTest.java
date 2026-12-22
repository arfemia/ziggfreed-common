package com.ziggfreed.common.asset;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.achievement.asset.AchievementAsset;
import com.ziggfreed.common.achievement.asset.AchievementCategoryAsset;
import com.ziggfreed.common.achievement.asset.AchievementGeneratorAsset;
import com.ziggfreed.common.achievement.asset.AchievementMilestoneAsset;
import com.ziggfreed.common.almanac.AlmanacComponent;
import com.ziggfreed.common.almanac.asset.AlmanacActionsAsset;
import com.ziggfreed.common.almanac.asset.AlmanacEntryAsset;
import com.ziggfreed.common.almanac.asset.AlmanacNoteAsset;
import com.ziggfreed.common.almanac.asset.AlmanacRecordAsset;
import com.ziggfreed.common.almanac.asset.AlmanacRollAsset;
import com.ziggfreed.common.almanac.asset.AlmanacStatAsset;
import com.ziggfreed.common.almanac.page.AlmanacDestinations;
import com.ziggfreed.common.board.asset.BoardAsset;
import com.ziggfreed.common.board.asset.BoardSlotAsset;
import com.ziggfreed.common.board.asset.BountyAsset;
import com.ziggfreed.common.calendar.asset.CalendarEventAsset;
import com.ziggfreed.common.calendar.asset.CalendarSpawnAsset;
import com.ziggfreed.common.calendar.asset.WindowRules;
import com.ziggfreed.common.calendar.attendance.CalendarAttendanceComponent;
import com.ziggfreed.common.commerce.asset.CostAsset;
import com.ziggfreed.common.commerce.asset.RerollAsset;
import com.ziggfreed.common.commerce.asset.RotationAsset;
import com.ziggfreed.common.commerce.asset.SelectionAsset;
import com.ziggfreed.common.commerce.asset.SlotAsset;
import com.ziggfreed.common.commerce.fold.CommerceDestinations;
import com.ziggfreed.common.currency.asset.CurrencyAsset;
import com.ziggfreed.common.dialogue.state.DialogueFlagScope;
import com.ziggfreed.common.dialogue.state.DialogueMemory;
import com.ziggfreed.common.dialogue.state.DialogueOnce;
import com.ziggfreed.common.dialogue.schema.DialogueSelector;
import com.ziggfreed.common.dialogue.schema.DialogueStart;
import com.ziggfreed.common.dialogue.asset.DialogueExtensionAsset;
import com.ziggfreed.common.dialogue.asset.DialogueFragmentAsset;
import com.ziggfreed.common.dialogue.asset.DialogueOptionThemeAsset;
import com.ziggfreed.common.dialogue.asset.ZcDialogueAsset;
import com.ziggfreed.common.encounter.asset.EncounterBindingAsset;
import com.ziggfreed.common.encounter.asset.EncounterParticipationAsset;
import com.ziggfreed.common.encounter.asset.EncounterRuleAsset;
import com.ziggfreed.common.entity.overhead.OverheadIndicatorAsset;
import com.ziggfreed.common.objectives.indicator.QuestIndicatorAsset;
import com.ziggfreed.common.quest.asset.QuestIndicatorSpec;
import com.ziggfreed.common.factor.DerivedFactorAsset;
import com.ziggfreed.common.factor.FactorCondition;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.feedback.moment.FeedbackMomentAsset;
import com.ziggfreed.common.instance.claims.RewardChestAsset;
import com.ziggfreed.common.instance.hub.HubDistrictAsset;
import com.ziggfreed.common.instance.reward.DropRarityAsset;
import com.ziggfreed.common.instance.dungeon.DungeonAsset;
import com.ziggfreed.common.instance.dungeon.layout.asset.DungeonLayoutAsset;
import com.ziggfreed.common.instance.dungeon.omen.DungeonOmenAsset;
import com.ziggfreed.common.instance.dungeon.layout.asset.DungeonRoomAsset;
import com.ziggfreed.common.instance.effect.BandedEffectAsset;
import com.ziggfreed.common.instance.leaderboard.LeaderboardLayoutAsset;
import com.ziggfreed.common.instance.leaderboard.statboard.StatPeriodAsset;
import com.ziggfreed.common.instance.leaderboard.statboard.RecordGroupAsset;
import com.ziggfreed.common.instance.leaderboard.statboard.StatSectionAsset;
import com.ziggfreed.common.instance.portal.PortalDungeonAsset;
import com.ziggfreed.common.instance.preset.InstancePresetAsset;
import com.ziggfreed.common.loot.LootGrants;
import com.ziggfreed.common.loot.LootRef;
import com.ziggfreed.common.loot.LootableAsset;
import com.ziggfreed.common.loot.Roll;
import com.ziggfreed.common.loot.reward.RewardKindAsset;
import com.ziggfreed.common.loot.stamp.RollPoolAsset;
import com.ziggfreed.common.loot.stamp.StampSpec;
import com.ziggfreed.common.loot.stamp.StatRollEntry;
import com.ziggfreed.common.loot.trigger.BonusRowAsset;
import com.ziggfreed.common.npc.NpcDestinations;
import com.ziggfreed.common.npc.NpcIdentityAsset;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementAsset;
import com.ziggfreed.common.npc.placement.runtime.PlacedNpcComponent;
import com.ziggfreed.common.objectives.store.ZigProgressComponent;
import com.ziggfreed.common.objectives.settings.ProgressionSettingsAsset;
import com.ziggfreed.common.entity.look.ZigLookComponent;
import com.ziggfreed.common.objectives.bonus.BonusRowGeneratorAsset;
import com.ziggfreed.common.objectives.look.LookAsset;
import com.ziggfreed.common.objectives.title.MarkAsset;
import com.ziggfreed.common.objectives.title.TitleAsset;
import com.ziggfreed.common.objectives.title.TitleGeneratorAsset;
import com.ziggfreed.common.party.PartySettingsAsset;
import com.ziggfreed.common.party.board.PartyBoardAsset;
import com.ziggfreed.common.party.board.PartyNoteAsset;
import com.ziggfreed.common.playerstats.PlayerStatsComponent;
import com.ziggfreed.common.playerstats.asset.StatAsset;
import com.ziggfreed.common.playerstats.asset.StatSourceAsset;
import com.ziggfreed.common.progress.asset.ContentRewardsAsset;
import com.ziggfreed.common.progress.asset.GeneratorAxisAsset;
import com.ziggfreed.common.progress.asset.GeneratorRowAsset;
import com.ziggfreed.common.progress.asset.ObjectiveLeafAsset;
import com.ziggfreed.common.progress.asset.RewardEntryAsset;
import com.ziggfreed.common.progress.gate.GateClause;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.quest.asset.QuestAsset;
import com.ziggfreed.common.quest.asset.QuestCategoryAsset;
import com.ziggfreed.common.quest.asset.QuestGeneratorAsset;
import com.ziggfreed.common.quest.asset.QuestObjectiveAsset;
import com.ziggfreed.common.reputation.asset.ReputationAsset;
import com.ziggfreed.common.settings.NotificationRules;
import com.ziggfreed.common.settings.PlayerSettingsAsset;
import com.ziggfreed.common.settings.SurfaceRules;
import com.ziggfreed.common.settings.TrackerRules;
import com.ziggfreed.common.shop.asset.PoolSlotAsset;
import com.ziggfreed.common.shop.asset.ShopEntryAsset;
import com.ziggfreed.common.shop.asset.ShopEntryGeneratorAsset;
import com.ziggfreed.common.shop.asset.ShopPoolAsset;
import com.ziggfreed.common.shop.asset.StorefrontAsset;
import com.ziggfreed.common.stats.gearset.GearSetAsset;
import com.ziggfreed.common.stats.gearset.StatModifierSpec;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.usegate.UseGateAsset;
import com.ziggfreed.common.usegate.UseGateOn;
import com.ziggfreed.common.grant.StatGrant;
import com.ziggfreed.common.damage.weakspot.WeakSpotSettingsAsset;
import com.ziggfreed.common.proc.CounterAsset;
import com.ziggfreed.common.proc.HeldEffectAsset;
import com.ziggfreed.common.proc.ProcAction;
import com.ziggfreed.common.proc.ProcAsset;
import com.ziggfreed.common.stats.condition.ConditionalStatAsset;
import com.ziggfreed.common.stats.condition.EffectFamilyAsset;
import com.ziggfreed.common.track.ZigTrackReward;
import com.ziggfreed.common.track.pick.PickOptionAsset;
import com.ziggfreed.common.track.asset.SlotRow;
import com.ziggfreed.common.track.pick.TrackPickAsset;
import com.ziggfreed.common.track.pick.TrackPickGeneratorAsset;
import com.ziggfreed.common.track.pick.TrackPickRespecAsset;
import com.ziggfreed.common.track.stance.TrackStanceAsset;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackCategoryAsset;
import com.ziggfreed.common.track.asset.TrackCurveAsset;
import com.ziggfreed.common.track.boost.BoostAsset;
import com.ziggfreed.common.track.boost.BoostSettingsAsset;
import com.ziggfreed.common.track.boost.ZigBoostReward;
import com.ziggfreed.common.track.source.SourceRow;
import com.ziggfreed.common.track.gain.TrackSettingsAsset;
import com.ziggfreed.common.track.price.TrackPriceAsset;
import com.ziggfreed.common.track.source.DiminishKeyAsset;
import com.ziggfreed.common.pack.PackFloorAsset;
import com.ziggfreed.common.track.source.TrackSourceAsset;
import com.ziggfreed.common.track.source.TrackSourceGeneratorAsset;
import com.ziggfreed.common.track.world.TrackRules;
import com.ziggfreed.common.track.world.TrackWorldRuleAsset;
import com.ziggfreed.common.pvp.PvpRuleAsset;
import com.ziggfreed.common.pvp.PvpRules;
import com.ziggfreed.common.match.When;
import com.ziggfreed.common.ui.hud.panel.HudPanelAsset;
import com.ziggfreed.common.ui.hud.panel.HudRowAsset;
import com.ziggfreed.common.ui.hud.panel.HudSpotAsset;
import com.ziggfreed.common.ui.hud.panel.HudSpotCutout;
import com.ziggfreed.common.ui.hud.panel.HudSpotGap;
import com.ziggfreed.common.ui.hud.panel.HudSpotPosition;
import com.ziggfreed.common.ui.hud.statbar.StatBarAsset;
import com.ziggfreed.common.ui.hud.statbar.StatBarPlacement;
import com.ziggfreed.common.resource.StatPoolAsset;
import com.ziggfreed.common.ui.hud.card.HudCardAsset;
import com.ziggfreed.common.ui.form.OwnerFormAsset;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.world.WeightedPrefabPlacementAsset;
import com.ziggfreed.common.world.gather.BlockFamilyAsset;
import com.ziggfreed.common.world.gather.GatherRulesAsset;
import com.ziggfreed.common.world.gather.GatherShapeAsset;
import com.ziggfreed.common.world.pocket.PocketAsset;
import com.ziggfreed.common.world.WorldSelector;
import com.ziggfreed.common.worldmap.GatewayAsset;

/**
 * Forces each common framework asset CODEC to static-initialize, so a lower-case first
 * letter on any {@code KeyedCodec} field name (which the engine's {@code KeyedCodec}
 * constructor rejects at static init) fails the build here instead of at server start.
 * Mirrors hyMMO's {@code AssetCodecInitTest}. Every framework store registered by
 * {@code FrameworkAssetRegistrar} has its CODEC referenced here.
 */
class AssetCodecInitTest {

    @Test
    void instancePresetAssetCodecInitializes() {
        assertNotNull(InstancePresetAsset.CODEC, "InstancePresetAsset.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void dialogueAssetCodecsInitialize() {
        assertNotNull(ZcDialogueAsset.CODEC, "ZcDialogueAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(DialogueFragmentAsset.CODEC,
                "DialogueFragmentAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(DialogueExtensionAsset.CODEC,
                "DialogueExtensionAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(DialogueSelector.CODEC, "the Dialogues selector codec must static-init (PascalCase keys)");
        // The conversation's own leaf codecs are not stores, but a lower-case key in one would fail
        // at a conversation's decode rather than here, which is far later and much harder to place.
        assertNotNull(DialogueStart.Variant.CODEC,
                "the Pick variant codec must static-init (PascalCase keys)");
        assertNotNull(DialogueStart.Variant.WEIGHT_CODEC,
                "a variant's number-or-formula weight codec must static-init");
        assertNotNull(DialogueStart.QuestRow.CODEC,
                "the Start quest-row codec must static-init (PascalCase keys)");
        assertNotNull(DialogueStart.QuestBeat.CODEC, "the quest-row beat codec must static-init");
        assertNotNull(DialogueFlagScope.CODEC,
                "the per-world scope codec must static-init (PascalCase keys)");
        assertNotNull(DialogueOnce.CODEC, "the Once codec must static-init (PascalCase keys)");
        assertNotNull(DialogueMemory.CODEC, "the Memories codec must static-init (PascalCase keys)");
    }

    @Test
    void encounterBindingAssetCodecInitializes() {
        assertNotNull(EncounterBindingAsset.CODEC, "EncounterBindingAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(EncounterBindingAsset.Subject.CODEC, "the Subject group codec must static-init");
        assertNotNull(EncounterBindingAsset.Participation.CODEC, "the Participation group codec must static-init");
        assertNotNull(EncounterBindingAsset.Scale.CODEC, "the Scale group codec must static-init");
        assertNotNull(EncounterBindingAsset.Timing.CODEC, "the Timing group codec must static-init");
        assertNotNull(EncounterBindingAsset.Loot.CODEC, "the Loot group codec must static-init");
        assertNotNull(EncounterBindingAsset.Leaderboard.CODEC, "the Leaderboard group codec must static-init");
        assertNotNull(EncounterBindingAsset.Progression.CODEC, "the Progression group codec must static-init");
        assertNotNull(EncounterBindingAsset.Feedback.CODEC, "the Feedback group codec must static-init");
        assertNotNull(EncounterBindingAsset.Discovery.CODEC, "the Discovery group codec must static-init");
    }

    @Test
    void hudBarCodecsInitialize() {
        assertNotNull(HudRowAsset.CODEC, "HudRowAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(HudPanelAsset.CODEC, "HudPanelAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(HudSpotAsset.CODEC, "HudSpotAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(HudSpotPosition.CODEC, "the shared Position group codec must static-init");
        assertNotNull(HudSpotGap.CODEC, "the shared Gap group codec must static-init");
        assertNotNull(HudSpotCutout.CODEC, "the shared Cutout group codec must static-init");
        assertNotNull(HudCardAsset.CODEC, "HudCardAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(StatBarAsset.CODEC, "StatBarAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(StatBarPlacement.CODEC, "the stat bar's Placement group codec must static-init");
        assertNotNull(StatPoolAsset.CODEC, "StatPoolAsset.CODEC (the stat pools' owner entries) must static-init");
    }

    @Test
    void playerSettingsCodecsInitialize() {
        assertNotNull(PlayerSettingsAsset.CODEC, "PlayerSettingsAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(SurfaceRules.CODEC, "the shared Show and Spot group codec must static-init");
        assertNotNull(SurfaceRules.ShowRule.CODEC, "the Show group codec must static-init");
        assertNotNull(SurfaceRules.SpotRule.CODEC, "the Spot group codec must static-init");
        assertNotNull(TrackerRules.CODEC, "the QuestTracker group codec must static-init (PascalCase keys)");
        assertNotNull(NotificationRules.CODEC, "the Notifications group codec must static-init");
        assertNotNull(NotificationRules.LevelRule.CODEC, "the Level group codec must static-init");
    }

    @Test
    void progressionSettingsCodecsInitialize() {
        assertNotNull(ProgressionSettingsAsset.CODEC, "ProgressionSettingsAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(ProgressionSettingsAsset.QuestRules.CODEC, "the Quests group codec must static-init");
    }

    @Test
    void overheadAndQuestIndicatorCodecsInitialize() {
        assertNotNull(OverheadIndicatorAsset.CODEC, "OverheadIndicatorAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(QuestIndicatorAsset.CODEC, "QuestIndicatorAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(QuestIndicatorSpec.CODEC, "the Indicator block codec must static-init");
        assertNotNull(QuestIndicatorSpec.Situation.CODEC, "the per-situation group codec must static-init");
        assertNotNull(QuestIndicatorSpec.Overhead.CODEC, "the Overhead group codec must static-init");
        assertNotNull(QuestIndicatorSpec.MapMark.CODEC, "the Map group codec must static-init");
        assertNotNull(QuestIndicatorSpec.Repeatable.CODEC, "the Repeatable group codec must static-init");
        assertNotNull(QuestIndicatorAsset.Pointer.CODEC, "the Pointer group codec must static-init");
    }

    @Test
    void gearSetCodecsInitialize() {
        assertNotNull(GearSetAsset.CODEC, "GearSetAsset.CODEC must static-init (PascalCase keys)");
        // The tier and its modifier leaf are embedded rather than stored, so a lower-case key in
        // either would fail at a pack author's decode instead of at this build.
        assertNotNull(GearSetAsset.Tier.CODEC, "GearSetAsset.Tier.CODEC must static-init (PascalCase keys)");
        assertNotNull(StatModifierSpec.CODEC, "StatModifierSpec.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void useGateCodecsInitialize() {
        assertNotNull(UseGateAsset.CODEC, "UseGateAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(UseGateOn.CODEC, "UseGateOn.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void trackCodecsInitialize() {
        assertNotNull(TrackAsset.CODEC, "TrackAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(TrackAsset.Points.CODEC, "the Points group codec must static-init");
        assertNotNull(TrackAsset.Mirror.CODEC, "the Mirror group codec must static-init");
        assertNotNull(TrackAsset.Prestige.CODEC, "the Prestige group codec must static-init");
        assertNotNull(TrackAsset.Unlock.CODEC, "the Unlocks row codec must static-init");
        assertNotNull(TrackCurveAsset.CODEC, "TrackCurveAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(TrackCurveAsset.Piece.CODEC, "the Pieces row codec must static-init");
        assertNotNull(TrackCurveAsset.Hybrid.CODEC, "the Hybrid group codec must static-init");
        assertNotNull(TrackCurveAsset.Beyond.CODEC, "the Beyond group codec must static-init");
        assertNotNull(TrackCurveAsset.Tier.CODEC, "the Tiers entry codec must static-init");
        assertNotNull(TrackCategoryAsset.CODEC, "TrackCategoryAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(TrackCategoryAsset.Prestige.CODEC, "the category's Prestige group codec must static-init");
        // The native reward Type registers into the engine's own reward codec, so a lower-case key in it
        // would fail inside an owner's Server/Rewards file instead of at this build.
        assertNotNull(ZigTrackReward.CODEC, "ZigTrackReward.CODEC must static-init (PascalCase keys)");
        assertNotNull(TrackAsset.Gain.CODEC, "the Gain group codec must static-init");
        assertNotNull(TrackAsset.Rested.CODEC, "the Rested group codec must static-init");
        assertNotNull(When.CODEC, "the shared When group codec must static-init (PascalCase keys)");
        assertNotNull(TrackSourceAsset.CODEC, "TrackSourceAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(TrackSourceGeneratorAsset.CODEC,
                "TrackSourceGeneratorAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(AchievementGeneratorAsset.CODEC,
                "AchievementGeneratorAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(TitleGeneratorAsset.CODEC, "TitleGeneratorAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(BonusRowGeneratorAsset.CODEC,
                "BonusRowGeneratorAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(SourceRow.CODEC, "the source row codec must static-init");
        assertNotNull(DiminishKeyAsset.CODEC, "DiminishKeyAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(PackFloorAsset.CODEC, "PackFloorAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(TrackPriceAsset.CODEC, "TrackPriceAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(TrackSettingsAsset.CODEC, "TrackSettingsAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(TrackSettingsAsset.Idle.CODEC, "the track settings' Idle group codec must static-init");
        assertNotNull(TrackWorldRuleAsset.CODEC, "TrackWorldRuleAsset.CODEC must static-init (PascalCase keys)");
        // The native gameplay config group registers into the engine's own Plugin codec, so a lower-case key in
        // it would fail inside a world's gameplay config instead of at this build.
        assertNotNull(TrackRules.CODEC, "TrackRules.CODEC must static-init (PascalCase keys)");
        assertNotNull(PvpRuleAsset.CODEC, "PvpRuleAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(PvpRules.CODEC, "PvpRules.CODEC must static-init (PascalCase keys)");
        assertNotNull(TrackRules.GainRules.CODEC, "the Gain rules group codec must static-init");
        assertNotNull(TrackRules.GrantRules.CODEC, "the Grants rules group codec must static-init");
        assertNotNull(TrackPickAsset.CODEC, "TrackPickAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(TrackPickAsset.Group.CODEC, "the pick's Groups row codec must static-init");
        assertNotNull(TrackPickAsset.Cost.CODEC, "the pick's Cost group codec must static-init");
        assertNotNull(TrackPickAsset.Repeat.CODEC, "the pick's Repeat group codec must static-init");
        assertNotNull(TrackPickAsset.Where.CODEC, "the pick's Where group codec must static-init");
        assertNotNull(TrackPickAsset.Stance.CODEC, "the pick's Stance group codec must static-init");
        assertNotNull(TrackStanceAsset.CODEC, "TrackStanceAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(TrackStanceAsset.Kind.CODEC, "the stance's Kinds entry codec must static-init");
        assertNotNull(TrackStanceAsset.Fee.CODEC, "the stance's Hold and Break group codec must static-init");
        assertNotNull(TrackPickAsset.Scaling.CODEC, "the pick's Cost.Scaling group codec must static-init");
        assertNotNull(TrackPickRespecAsset.CODEC, "TrackPickRespecAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(TrackPickRespecAsset.Refund.CODEC, "the respec's Refund group codec must static-init");
        assertNotNull(SlotRow.CODEC, "the shared slot row codec must static-init");
        assertNotNull(TrackPickGeneratorAsset.CODEC,
                "TrackPickGeneratorAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(TrackAsset.Tree.CODEC, "the track's Tree group codec must static-init");
        assertNotNull(PickOptionAsset.CODEC, "PickOptionAsset.CODEC must static-init (PascalCase keys)");
        // The grant kind registers into the grant union every pick reads, so a lower-case key in it would fail
        // inside a pack's pick instead of at this build.
        assertNotNull(StatGrant.CODEC, "StatGrant.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void boostCodecsInitialize() {
        assertNotNull(BoostAsset.CODEC, "BoostAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(BoostAsset.Tracks.CODEC, "the Tracks group codec must static-init");
        assertNotNull(BoostAsset.Stack.CODEC, "the Stack group codec must static-init");
        assertNotNull(BoostSettingsAsset.CODEC, "BoostSettingsAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(BoostSettingsAsset.Limits.CODEC, "the Limits group codec must static-init");
        // The native reward Type registers into the engine's own reward codec, so a lower-case key in it would
        // fail inside an owner's Server/Rewards file instead of at this build. The ZigBoost interaction Type's
        // codec class-inits the engine's Interaction, which throws outside a live server, so the boot checks it.
        assertNotNull(ZigBoostReward.CODEC, "ZigBoostReward.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void ownerFormCodecsInitialize() {
        assertNotNull(OwnerFormAsset.CODEC, "OwnerFormAsset.CODEC must static-init (PascalCase keys)");
        // The section, field and choice groups are embedded rather than stored, so a lower-case key in one would
        // fail at a form's decode instead of at this build.
        assertNotNull(OwnerFormAsset.Section.CODEC, "the Sections entry codec must static-init");
        assertNotNull(OwnerFormAsset.Field.CODEC, "the Fields entry codec must static-init");
        assertNotNull(OwnerFormAsset.Choice.CODEC, "the Choices entry codec must static-init");
        assertNotNull(OwnerFormAsset.Entries.CODEC, "the Entries group's codec must static-init");
    }

    @Test
    void weakSpotCodecsInitialize() {
        assertNotNull(WeakSpotSettingsAsset.CODEC, "WeakSpotSettingsAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(WeakSpotSettingsAsset.Head.CODEC, "the Head group codec must static-init");
        assertNotNull(WeakSpotSettingsAsset.Backstab.CODEC, "the Backstab group codec must static-init");
        assertNotNull(WeakSpotSettingsAsset.Windows.CODEC, "the Windows group codec must static-init");
        assertNotNull(WeakSpotSettingsAsset.Text.CODEC, "the CombatText group codec must static-init");
    }

    @Test
    void conditionalStatCodecsInitialize() {
        assertNotNull(ConditionalStatAsset.CODEC, "ConditionalStatAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(ConditionalStatAsset.Hit.CODEC, "the Hit group codec must static-init");
        assertNotNull(ConditionalStatAsset.PerFoe.CODEC, "the PerFoe group codec must static-init");
        assertNotNull(ConditionalStatAsset.Pays.CODEC, "the Pays group codec must static-init");
        assertNotNull(ConditionalStatAsset.Damage.CODEC, "the Pays.Damage group codec must static-init");
        assertNotNull(EffectFamilyAsset.CODEC, "EffectFamilyAsset.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void calendarCodecsInitialize() {
        assertNotNull(CalendarEventAsset.CODEC, "CalendarEventAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(CalendarEventAsset.Window.CODEC, "the Window group codec must static-init");
        assertNotNull(CalendarEventAsset.Presentation.CODEC, "the Presentation group codec must static-init");
        assertNotNull(CalendarEventAsset.Herald.CODEC, "the Herald group codec must static-init");
        assertNotNull(CalendarEventAsset.HeraldLine.CODEC, "the herald line codec must static-init");
        assertNotNull(WindowRules.CODEC, "the Window Rule union must static-init");
        assertNotNull(WindowRules.Fixed.CODEC, "the Fixed rule codec must static-init");
        assertNotNull(WindowRules.Easter.CODEC, "the Easter rule codec must static-init");
        assertNotNull(WindowRules.Weekday.CODEC, "the Weekday rule codec must static-init");
        assertNotNull(WindowRules.Monthly.CODEC, "the Monthly rule codec must static-init");
        assertNotNull(WindowRules.Weekly.CODEC, "the Weekly rule codec must static-init");
        assertNotNull(WindowRules.Span.CODEC, "the Runs span codec must static-init");
        assertNotNull(WindowRules.Span.LIST, "the Runs list codec must static-init");
        assertNotNull(WindowRules.YearDays.CODEC, "the Years entry codec must static-init");
        assertNotNull(CalendarSpawnAsset.CODEC, "CalendarSpawnAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(CalendarAttendanceComponent.CODEC,
                "CalendarAttendanceComponent.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void titleAssetCodecInitializes() {
        assertNotNull(TitleAsset.CODEC, "TitleAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(MarkAsset.CODEC, "MarkAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(LookAsset.CODEC, "LookAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(ZigLookComponent.CODEC, "ZigLookComponent.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void reputationCodecsInitialize() {
        assertNotNull(ReputationAsset.CODEC, "ReputationAsset.CODEC must static-init (PascalCase keys)");
        // The groups are embedded rather than stored, so a lower-case key in one would fail at a pack
        // author's decode instead of at this build.
        assertNotNull(ReputationAsset.RankName.CODEC, "the rank name codec must static-init");
        assertNotNull(ReputationAsset.Kill.CODEC, "the kill row codec must static-init");
        assertNotNull(ReputationAsset.Beyond.CODEC, "the Beyond group codec must static-init");
    }

    @Test
    void statCodecsInitialize() {
        assertNotNull(StatAsset.CODEC, "StatAsset.CODEC must static-init (PascalCase keys)");
        // A From entry is embedded rather than stored, so a lower-case key in it would fail at a pack
        // author's decode instead of at this build.
        assertNotNull(StatSourceAsset.CODEC, "the From entry codec must static-init");
        assertNotNull(PlayerStatsComponent.CODEC, "PlayerStatsComponent.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void encounterParticipationAssetCodecInitializes() {
        assertNotNull(EncounterParticipationAsset.CODEC,
                "EncounterParticipationAsset.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void encounterRuleAssetCodecInitializes() {
        assertNotNull(EncounterRuleAsset.CODEC, "EncounterRuleAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(EncounterRuleAsset.Match.CODEC, "the Match group codec must static-init");
    }

    @Test
    void bandedEffectAssetCodecInitializes() {
        assertNotNull(BandedEffectAsset.CODEC, "BandedEffectAsset.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void weightedPrefabPlacementAssetCodecInitializes() {
        assertNotNull(WeightedPrefabPlacementAsset.CODEC, "WeightedPrefabPlacementAsset.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void gatewayAssetCodecInitializes() {
        assertNotNull(GatewayAsset.CODEC, "GatewayAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(GatewayAsset.Into.CODEC, "the Into group codec must static-init (PascalCase keys)");
    }

    @Test
    void leaderboardLayoutAssetCodecInitializes() {
        assertNotNull(LeaderboardLayoutAsset.CODEC, "LeaderboardLayoutAsset.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void statBoardCodecsInitialize() {
        assertNotNull(StatPeriodAsset.CODEC, "StatPeriodAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(StatSectionAsset.CODEC, "StatSectionAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(RecordGroupAsset.CODEC, "RecordGroupAsset.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void portalDungeonCodecsInitialize() {
        assertNotNull(PortalDungeonAsset.CODEC, "PortalDungeonAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(PortalDungeonAsset.Complete.CODEC, "the Complete group codec must static-init");
    }

    @Test
    void rewardChestCodecsInitialize() {
        assertNotNull(RewardChestAsset.CODEC, "RewardChestAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(RewardChestAsset.Look.CODEC, "the Look group codec must static-init");
        assertNotNull(RewardChestAsset.Open.CODEC, "the Open group codec must static-init");
        assertNotNull(RewardChestAsset.Contents.CODEC, "the Contents group codec must static-init");
        assertNotNull(RewardChestAsset.Banner.CODEC, "the Banner group codec must static-init");
        assertNotNull(RewardChestAsset.Text.CODEC, "the Text group codec must static-init");
        assertNotNull(RewardChestAsset.Despawn.CODEC, "the Despawn group codec must static-init");
    }

    @Test
    void hubDistrictCodecsInitialize() {
        assertNotNull(HubDistrictAsset.CODEC, "HubDistrictAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(HubDistrictAsset.Lot.CODEC, "the Lot group codec must static-init");
        assertNotNull(HubDistrictAsset.Prefab.CODEC, "the Prefab group codec must static-init");
        assertNotNull(HubDistrictAsset.Anchor.CODEC, "the Anchor entry codec must static-init");
        assertNotNull(HubDistrictAsset.Marker.CODEC, "the Marker group codec must static-init");
    }

    @Test
    void dropRarityCodecInitializes() {
        assertNotNull(DropRarityAsset.CODEC, "DropRarityAsset.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void partySettingsAssetCodecInitializes() {
        assertNotNull(PartySettingsAsset.CODEC, "PartySettingsAsset.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void partyBoardCodecsInitialize() {
        assertNotNull(PartyBoardAsset.CODEC, "PartyBoardAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(PartyBoardAsset.Announce.CODEC, "the Announce group codec must static-init");
        assertNotNull(PartyBoardAsset.Notices.CODEC, "the Notices group codec must static-init");
        assertNotNull(PartyNoteAsset.CODEC, "PartyNoteAsset.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void dungeonCodecsInitialize() {
        assertNotNull(DungeonAsset.CODEC, "DungeonAsset.CODEC must static-init (PascalCase keys)");
        // The groups are embedded rather than stored, so a lower-case key in one would fail at a pack
        // author's decode instead of at this build.
        assertNotNull(DungeonAsset.Share.CODEC, "the Share group codec must static-init");
        assertNotNull(DungeonAsset.Area.CODEC, "the Area group codec must static-init");
        assertNotNull(DungeonAsset.Run.CODEC, "the Run group codec must static-init");
        assertNotNull(DungeonAsset.Copy.CODEC, "the Copy group codec must static-init");
        assertNotNull(DungeonAsset.Text.CODEC, "the Text group codec must static-init");
        assertNotNull(DungeonAsset.Tier.CODEC, "the Tier group codec must static-init");
        assertNotNull(DungeonAsset.Omens.CODEC, "the Omens group codec must static-init");
        assertNotNull(DungeonAsset.Seed.CODEC, "the Seed group codec must static-init");
        assertNotNull(DungeonOmenAsset.CODEC, "DungeonOmenAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(DungeonOmenAsset.Effects.CODEC, "the Mobs and Players group codec must static-init");
        assertNotNull(DungeonOmenAsset.Text.CODEC, "the omen's Text group codec must static-init");
    }

    @Test
    void dungeonLayoutCodecsInitialize() {
        assertNotNull(DungeonRoomAsset.CODEC, "DungeonRoomAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(DungeonRoomAsset.Bounds.CODEC, "the Box group codec must static-init");
        assertNotNull(DungeonRoomAsset.Door.CODEC, "the Doors item codec must static-init");
        assertNotNull(DungeonRoomAsset.Depth.CODEC, "the Depth group codec must static-init");
        assertNotNull(DungeonRoomAsset.Keep.CODEC, "the Keep group codec must static-init");
        assertNotNull(DungeonLayoutAsset.CODEC, "DungeonLayoutAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(DungeonLayoutAsset.Rooms.CODEC, "the Rooms group codec must static-init");
        assertNotNull(DungeonLayoutAsset.Stratum.CODEC, "the Strata item codec must static-init");
        assertNotNull(DungeonLayoutAsset.Count.CODEC, "the Count group codec must static-init");
        assertNotNull(DungeonLayoutAsset.Beat.CODEC, "the Path item codec must static-init");
        assertNotNull(DungeonLayoutAsset.Links.CODEC, "the Links group codec must static-init");
        assertNotNull(DungeonLayoutAsset.Branch.CODEC, "the Branches item codec must static-init");
        assertNotNull(DungeonLayoutAsset.Bounds.CODEC, "the Bounds group codec must static-init");
    }

    @Test
    void worldSelectorCodecInitializes() {
        // The embeddable Where group codec is not a store, but a consumer asset embeds it, so a
        // lower-case key here would fail at that consumer's decode instead of at this build.
        assertNotNull(WorldSelector.CODEC, "WorldSelector.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void npcPlacementCodecsInitialize() {
        assertNotNull(NpcPlacementAsset.CODEC, "NpcPlacementAsset.CODEC must static-init (PascalCase keys)");
        // The shared leaf codecs are not stores, but the asset embeds them, so a lower-case key
        // there would fail at that asset's decode instead of at this build.
        assertNotNull(Destination.CODEC, "Destination.CODEC must static-init");
        assertNotNull(NpcDestinations.Dialogue.CODEC,
                "the seeded Dialogue destination's codec must static-init (PascalCase keys)");
        assertNotNull(NpcDestinations.Quests.CODEC,
                "the seeded Quests destination's codec must static-init (PascalCase keys)");
        assertNotNull(FactorCondition.CODEC, "FactorCondition.CODEC must static-init (PascalCase keys)");
        assertNotNull(FactorCondition.codec("ziggfreedcommon:placement_factors"),
                "the dropdown-bearing FactorCondition codec factory must static-init too");
        assertNotNull(PlacedNpcComponent.CODEC, "PlacedNpcComponent.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void standaloneProgressComponentCodecInitializes() {
        assertNotNull(ZigProgressComponent.CODEC,
                "ZigProgressComponent.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void npcIdentityAssetCodecInitializes() {
        assertNotNull(NpcIdentityAsset.CODEC, "NpcIdentityAsset.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void dialogueOptionThemeAssetCodecInitializes() {
        assertNotNull(DialogueOptionThemeAsset.CODEC, "DialogueOptionThemeAsset.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void feedbackMomentCodecsInitialize() {
        assertNotNull(FeedbackMomentAsset.CODEC, "FeedbackMomentAsset.CODEC must static-init (PascalCase keys)");
        // The four groups and their shared line leaf are embedded, so a lower-case key at any level
        // would fail at a consumer's decode instead of at this build.
        assertNotNull(FeedbackMomentAsset.Line.CODEC, "FeedbackMomentAsset.Line.CODEC must static-init (PascalCase keys)");
        assertNotNull(FeedbackMomentAsset.Toast.CODEC, "FeedbackMomentAsset.Toast.CODEC must static-init (PascalCase keys)");
        assertNotNull(FeedbackMomentAsset.Broadcast.CODEC, "FeedbackMomentAsset.Broadcast.CODEC must static-init (PascalCase keys)");
        assertNotNull(FeedbackMomentAsset.Sound.CODEC, "FeedbackMomentAsset.Sound.CODEC must static-init (PascalCase keys)");
        assertNotNull(FeedbackMomentAsset.Command.CODEC, "FeedbackMomentAsset.Command.CODEC must static-init (PascalCase keys)");
        assertNotNull(FeedbackMomentAsset.Variant.CODEC, "FeedbackMomentAsset.Variant.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void derivedFactorCodecsInitialize() {
        assertNotNull(DerivedFactorAsset.CODEC, "DerivedFactorAsset.CODEC must static-init (PascalCase keys)");
        // The formula group is embedded rather than stored, at three nesting levels, so a lower-case
        // key at any of them would fail at a consumer's decode instead of at this build.
        assertNotNull(FactorFormula.CODEC, "FactorFormula.CODEC must static-init (PascalCase keys)");
        assertNotNull(FactorFormula.Term.CODEC, "FactorFormula.Term.CODEC must static-init (PascalCase keys)");
        assertNotNull(FactorFormula.Clamp.CODEC, "FactorFormula.Clamp.CODEC must static-init (PascalCase keys)");
        assertNotNull(FactorFormula.codec(EditorDataSets.FACTORS),
                "the dropdown-bearing FactorFormula codec factory must static-init too");
    }

    @Test
    void questCodecsInitialize() {
        assertNotNull(QuestAsset.CODEC, "QuestAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(QuestGeneratorAsset.CODEC, "QuestGeneratorAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(QuestCategoryAsset.CODEC, "QuestCategoryAsset.CODEC must static-init (PascalCase keys)");
        // The nested groups and the two leaf types are embedded rather than stored, so a lower-case
        // key in any of them would fail at a consumer's decode instead of at this build.
        assertNotNull(ContentTextAsset.CODEC, "ContentTextAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(QuestAsset.Listing.CODEC, "QuestAsset.Listing.CODEC must static-init (PascalCase keys)");
        assertNotNull(QuestAsset.Flow.CODEC, "QuestAsset.Flow.CODEC must static-init (PascalCase keys)");
        assertNotNull(QuestAsset.Repeat.CODEC, "QuestAsset.Repeat.CODEC must static-init (PascalCase keys)");
        assertNotNull(QuestAsset.Repeat.Reset.CODEC,
                "QuestAsset.Repeat.Reset.CODEC must static-init (PascalCase keys)");
        assertNotNull(QuestAsset.Npc.CODEC, "QuestAsset.Npc.CODEC must static-init (PascalCase keys)");
        assertNotNull(QuestObjectiveAsset.CODEC, "QuestObjectiveAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(RewardEntryAsset.CODEC, "RewardEntryAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(GateClause.CODEC, "GateClause.CODEC must static-init (PascalCase keys)");
        assertNotNull(GateSpec.CODEC, "GateSpec.CODEC must static-init (PascalCase keys)");
        assertNotNull(GeneratorAxisAsset.CODEC,
                "GeneratorAxisAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(GeneratorRowAsset.CODEC, "GeneratorRowAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(ObjectiveLeafAsset.CODEC,
                "ObjectiveLeafAsset.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void commerceGroupCodecsInitialize() {
        // Shared by every commerce type and embedded rather than stored, so a lower-case key in any
        // of them would fail at a storefront's or a board's decode instead of at this build.
        assertNotNull(CostAsset.CODEC, "CostAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(CostAsset.ItemCostAsset.CODEC,
                "CostAsset.ItemCostAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(RotationAsset.CODEC, "RotationAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(SelectionAsset.CODEC, "SelectionAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(SlotAsset.CODEC, "SlotAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(RerollAsset.CODEC, "RerollAsset.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void currencyAssetCodecsInitialize() {
        assertNotNull(CurrencyAsset.CODEC, "CurrencyAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(CurrencyAsset.Backing.CODEC,
                "CurrencyAsset.Backing.CODEC must static-init (PascalCase keys)");
        assertNotNull(CurrencyAsset.OnDeath.CODEC,
                "CurrencyAsset.OnDeath.CODEC must static-init (PascalCase keys)");
        assertNotNull(CurrencyAsset.Decay.CODEC, "CurrencyAsset.Decay.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void shopCodecsInitialize() {
        assertNotNull(StorefrontAsset.CODEC, "StorefrontAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(ShopPoolAsset.CODEC, "ShopPoolAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(PoolSlotAsset.CODEC, "PoolSlotAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(ShopEntryAsset.CODEC, "ShopEntryAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(ShopEntryGeneratorAsset.CODEC,
                "ShopEntryGeneratorAsset.CODEC must static-init (PascalCase keys)");
        // The nested groups are embedded rather than stored, so a lower-case key in any of them would
        // fail at an offer's decode instead of at this build.
        assertNotNull(ShopEntryAsset.Listing.CODEC,
                "ShopEntryAsset.Listing.CODEC must static-init (PascalCase keys)");
        assertNotNull(ShopEntryAsset.Limits.CODEC,
                "ShopEntryAsset.Limits.CODEC must static-init (PascalCase keys)");
        assertNotNull(ShopEntryAsset.PoolMembership.CODEC,
                "ShopEntryAsset.PoolMembership.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void commerceDestinationCodecsInitialize() {
        // Neither is a store, but a placement, a conversation option and a block all embed one, so a
        // lower-case key here would fail at that content's decode instead of at this build.
        assertNotNull(CommerceDestinations.Shop.CODEC,
                "the seeded Shop destination's codec must static-init (PascalCase keys)");
        assertNotNull(CommerceDestinations.Board.CODEC,
                "the seeded Board destination's codec must static-init (PascalCase keys)");
    }

    @Test
    void almanacCodecsInitialize() {
        // The Almanac's page store, its stat line, its per-player record and its destination: a
        // lower-case key at any of them would fail at a pack author's decode instead of at this build.
        assertNotNull(AlmanacEntryAsset.CODEC, "AlmanacEntryAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(AlmanacStatAsset.CODEC, "AlmanacStatAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(AlmanacComponent.CODEC, "AlmanacComponent.CODEC must static-init (PascalCase keys)");
        assertNotNull(AlmanacDestinations.Almanac.CODEC, "the Almanac destination codec must static-init");
        // The record parts a page's Sections may place (a standing page's among them).
        assertNotNull(AlmanacRollAsset.CODEC, "AlmanacRollAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(AlmanacRecordAsset.CODEC, "AlmanacRecordAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(AlmanacNoteAsset.CODEC, "AlmanacNoteAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(AlmanacActionsAsset.CODEC, "AlmanacActionsAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(AlmanacActionsAsset.Entry.CODEC,
                "AlmanacActionsAsset.Entry.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void boardCodecsInitialize() {
        assertNotNull(BoardAsset.CODEC, "BoardAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(BoardSlotAsset.CODEC, "BoardSlotAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(BountyAsset.CODEC, "BountyAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(BountyAsset.Listing.CODEC,
                "BountyAsset.Listing.CODEC must static-init (PascalCase keys)");
        assertNotNull(BountyAsset.BoardMembership.CODEC,
                "BountyAsset.BoardMembership.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void achievementCodecsInitialize() {
        assertNotNull(AchievementAsset.CODEC, "AchievementAsset.CODEC must static-init (PascalCase keys)");
        // The nested groups are embedded rather than stored, so a lower-case key in either would fail
        // at a consumer's decode instead of at this build.
        assertNotNull(AchievementAsset.Listing.CODEC,
                "AchievementAsset.Listing.CODEC must static-init (PascalCase keys)");
        assertNotNull(AchievementAsset.Scoring.CODEC,
                "AchievementAsset.Scoring.CODEC must static-init (PascalCase keys)");
        assertNotNull(AchievementCategoryAsset.CODEC,
                "AchievementCategoryAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(AchievementMilestoneAsset.CODEC,
                "AchievementMilestoneAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(ContentRewardsAsset.CODEC,
                "ContentRewardsAsset.CODEC must static-init (PascalCase keys)");
    }
    @Test
    void lootCodecsInitialize() {
        assertNotNull(LootableAsset.CODEC, "LootableAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(RollPoolAsset.CODEC, "RollPoolAsset.CODEC must static-init (PascalCase keys)");
        // The roll model nests five levels deep and every level is embedded rather than stored, so a
        // lower-case key at any of them would fail at a pack author's decode instead of at this build.
        assertNotNull(Roll.CODEC, "Roll.CODEC must static-init (PascalCase keys)");
        assertNotNull(Roll.Ladder.CODEC, "Roll.Ladder.CODEC must static-init (PascalCase keys)");
        assertNotNull(Roll.Ladder.Floor.CODEC, "Roll.Ladder.Floor.CODEC must static-init (PascalCase keys)");
        assertNotNull(LootGrants.CODEC, "LootGrants.CODEC must static-init (PascalCase keys)");
        assertNotNull(LootGrants.Item.CODEC, "LootGrants.Item.CODEC must static-init (PascalCase keys)");
        assertNotNull(LootGrants.Reward.CODEC, "LootGrants.Reward.CODEC must static-init (PascalCase keys)");
        assertNotNull(LootRef.CODEC, "LootRef.CODEC must static-init (PascalCase keys)");
        assertNotNull(StampSpec.CODEC, "StampSpec.CODEC must static-init (PascalCase keys)");
        assertNotNull(StampSpec.Picks.CODEC, "StampSpec.Picks.CODEC must static-init (PascalCase keys)");
        assertNotNull(StampSpec.Caps.CODEC, "StampSpec.Caps.CODEC must static-init (PascalCase keys)");
        assertNotNull(StampSpec.Budget.CODEC, "StampSpec.Budget.CODEC must static-init (PascalCase keys)");
        assertNotNull(StatRollEntry.CODEC, "StatRollEntry.CODEC must static-init (PascalCase keys)");
        assertNotNull(StatRollEntry.Points.CODEC, "StatRollEntry.Points.CODEC must static-init (PascalCase keys)");
        // The dropdown-bearing factories build a second codec tree; a key typo could hide in either.
        assertNotNull(Roll.codec(EditorDataSets.FACTORS),
                "the dropdown-bearing Roll codec factory must static-init too");
        assertNotNull(StampSpec.codec(EditorDataSets.FACTORS),
                "the dropdown-bearing StampSpec codec factory must static-init too");
    }

    @Test
    void bonusRowAssetCodecInitializes() {
        assertNotNull(BonusRowAsset.CODEC, "BonusRowAsset.CODEC must static-init (PascalCase keys)");
    }

    @Test
    void gatherCodecsInitialize() {
        assertNotNull(BlockFamilyAsset.CODEC, "BlockFamilyAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(BlockFamilyAsset.Selector.CODEC, "BlockFamilyAsset.Selector.CODEC must static-init");
        assertNotNull(PocketAsset.CODEC, "PocketAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(GatherShapeAsset.CODEC, "GatherShapeAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(GatherShapeAsset.Origin.CODEC, "GatherShapeAsset.Origin.CODEC must static-init");
        assertNotNull(GatherShapeAsset.Shape.CODEC, "GatherShapeAsset.Shape.CODEC must static-init");
        assertNotNull(GatherShapeAsset.Offset.CODEC, "GatherShapeAsset.Offset.CODEC must static-init");
        assertNotNull(GatherShapeAsset.Canopy.CODEC, "GatherShapeAsset.Canopy.CODEC must static-init");
        assertNotNull(GatherShapeAsset.Keep.CODEC, "GatherShapeAsset.Keep.CODEC must static-init");
        assertNotNull(GatherShapeAsset.Regrow.CODEC, "GatherShapeAsset.Regrow.CODEC must static-init");
        assertNotNull(GatherRulesAsset.CODEC, "GatherRulesAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(GatherRulesAsset.TallTree.CODEC, "GatherRulesAsset.TallTree.CODEC must static-init");
        assertNotNull(GatherRulesAsset.Rhythm.CODEC, "GatherRulesAsset.Rhythm.CODEC must static-init");
        assertNotNull(GatherRulesAsset.Shaped.CODEC, "GatherRulesAsset.Shaped.CODEC must static-init");
    }

    @Test
    void procCodecsInitialize() {
        assertNotNull(ProcAsset.CODEC, "ProcAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(ProcAsset.Cooldown.CODEC, "ProcAsset.Cooldown.CODEC must static-init");
        assertNotNull(ProcAsset.Seek.CODEC, "ProcAsset.Seek.CODEC must static-init");
        assertNotNull(ProcAsset.Ability.CODEC, "ProcAsset.Ability.CODEC must static-init");
        assertNotNull(ProcAsset.Effect.CODEC, "ProcAsset.Effect.CODEC must static-init");
        assertNotNull(ProcAction.Area.CODEC, "ProcAction.Area.CODEC must static-init");
        assertNotNull(ProcAction.Push.CODEC, "ProcAction.Push.CODEC must static-init");
        assertNotNull(ProcAction.Taunt.CODEC, "ProcAction.Taunt.CODEC must static-init");
        assertNotNull(ProcAction.CODEC, "ProcAction.CODEC must static-init");
        assertNotNull(ProcAction.ApplyEffect.CODEC, "ProcAction.ApplyEffect.CODEC must static-init");
        assertNotNull(ProcAction.RemoveEffect.CODEC, "ProcAction.RemoveEffect.CODEC must static-init");
        assertNotNull(ProcAction.ChangeStat.CODEC, "ProcAction.ChangeStat.CODEC must static-init");
        assertNotNull(ProcAction.CounterChange.CODEC, "ProcAction.CounterChange.CODEC must static-init");
        assertNotNull(ProcAction.RunInteraction.CODEC, "ProcAction.RunInteraction.CODEC must static-init");
        assertNotNull(ProcAction.Heal.CODEC, "ProcAction.Heal.CODEC must static-init");
        assertNotNull(ProcAction.Soak.CODEC, "ProcAction.Soak.CODEC must static-init");
        assertNotNull(ProcAction.GuardCost.CODEC, "ProcAction.GuardCost.CODEC must static-init");
        assertNotNull(CounterAsset.CODEC, "CounterAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(CounterAsset.Decay.CODEC, "CounterAsset.Decay.CODEC must static-init");
        assertNotNull(CounterAsset.PerStack.CODEC, "CounterAsset.PerStack.CODEC must static-init");
        assertNotNull(CounterAsset.OnFoe.CODEC, "CounterAsset.OnFoe.CODEC must static-init");
        assertNotNull(CounterAsset.Weakness.CODEC, "CounterAsset.Weakness.CODEC must static-init");
        assertNotNull(HeldEffectAsset.CODEC, "HeldEffectAsset.CODEC must static-init (PascalCase keys)");
        assertNotNull(HeldEffectAsset.Reach.CODEC, "HeldEffectAsset.Reach.CODEC must static-init");
    }

    @Test
    void rewardKindCodecsInitialize() {
        assertNotNull(RewardKindAsset.CODEC, "RewardKindAsset.CODEC must static-init (PascalCase keys)");
        // The parameter declaration is a nested group rather than a store of its own, so a lower-case
        // key there would fail at an author's decode instead of at this build.
        assertNotNull(RewardKindAsset.Param.CODEC,
                "RewardKindAsset.Param.CODEC must static-init (PascalCase keys)");
    }

    /**
     * A reward kind is the one framework type where registering the store is only half the wiring.
     * The decoded files land in {@code RewardKindConfig}, and nothing there is payable until
     * {@code RewardKindFold} turns it into a registered handler - so a registrar that registers the
     * store and forgets the fold produces a server where every authored kind decodes cleanly, appears
     * in the config, and pays out nothing. That failure is silent at boot and only shows up as a
     * reward a player never received, which is why it is pinned here rather than left to review.
     */
    @Test
    void theRewardKindStoreIsFoldedAndNotJustRegistered() throws IOException {
        Path registrar = Path.of("src", "main", "java", "com", "ziggfreed", "common", "asset",
                "FrameworkAssetRegistrar.java");
        assertTrue(Files.isRegularFile(registrar), "missing root source: " + registrar.toAbsolutePath());
        String source = Files.readString(registrar, StandardCharsets.UTF_8);

        assertTrue(source.contains("RewardKindAsset.class"),
                "the RewardKinds store must be registered like every other framework type");
        assertTrue(source.contains("RewardKindFold.foldInto"),
                "an authored kind that is never folded decodes fine and pays out nothing");
    }
}
