package com.ziggfreed.common.asset;

import javax.annotation.Nonnull;

import com.hypixel.hytale.assetstore.event.LoadedAssetsEvent;
import com.hypixel.hytale.assetstore.event.RemovedAssetsEvent;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.IndexedLookupTableAssetMap;
import com.hypixel.hytale.builtin.adventure.reputation.assets.ReputationGroup;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.event.events.BootEvent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.ziggfreed.common.ZiggfreedCommonPlugin;
import com.ziggfreed.common.camera.CameraSequenceAsset;
import com.ziggfreed.common.damage.HitTags;
import com.ziggfreed.common.damage.weakspot.WeakSpotSettingsAsset;
import com.ziggfreed.common.damage.weakspot.WeakSpotSettingsConfig;
import com.ziggfreed.common.effect.ground.GroundZoneAsset;
import com.ziggfreed.common.effect.ground.GroundZoneConfig;
import com.ziggfreed.common.objectives.duel.DuelAsset;
import com.ziggfreed.common.objectives.duel.DuelConfig;
import com.ziggfreed.common.objectives.held.HeldUnlockAsset;
import com.ziggfreed.common.objectives.held.HeldUnlockConfig;
import com.ziggfreed.common.proc.CounterAsset;
import com.ziggfreed.common.proc.CounterConfig;
import com.ziggfreed.common.proc.HeldEffectAsset;
import com.ziggfreed.common.proc.HeldEffectConfig;
import com.ziggfreed.common.proc.ProcAsset;
import com.ziggfreed.common.proc.ProcConfig;
import com.ziggfreed.common.proc.ProcOwnerLayers;
import com.ziggfreed.common.proc.SenseAsset;
import com.ziggfreed.common.proc.SenseConfig;
import com.ziggfreed.common.stats.condition.ConditionalStatAsset;
import com.ziggfreed.common.stats.condition.ConditionalStatConfig;
import com.ziggfreed.common.stats.condition.ControlKindAsset;
import com.ziggfreed.common.stats.condition.ControlKindConfig;
import com.ziggfreed.common.stats.condition.ControlSettingsAsset;
import com.ziggfreed.common.stats.condition.ControlSettingsConfig;
import com.ziggfreed.common.stats.condition.EffectFamilyAsset;
import com.ziggfreed.common.stats.condition.EffectFamilyConfig;
import com.ziggfreed.common.dialogue.style.DialogueOptionThemeConfig;
import com.ziggfreed.common.dialogue.asset.DialogueAssetStore;
import com.ziggfreed.common.dialogue.asset.DialogueExtensionAsset;
import com.ziggfreed.common.dialogue.asset.DialogueFragmentAsset;
import com.ziggfreed.common.dialogue.asset.DialogueOptionThemeAsset;
import com.ziggfreed.common.dialogue.asset.ZcDialogueAsset;
import com.ziggfreed.common.encounter.asset.EncounterBindingAsset;
import com.ziggfreed.common.encounter.asset.EncounterBindingConfig;
import com.ziggfreed.common.encounter.asset.EncounterOwnerLayers;
import com.ziggfreed.common.encounter.asset.EncounterParticipationAsset;
import com.ziggfreed.common.encounter.asset.EncounterParticipationConfig;
import com.ziggfreed.common.encounter.asset.EncounterRuleAsset;
import com.ziggfreed.common.encounter.asset.EncounterRuleConfig;
import com.ziggfreed.common.encounter.power.PlayerPowerAsset;
import com.ziggfreed.common.encounter.power.PlayerPowerConfig;
import com.ziggfreed.common.factor.DerivedFactorAsset;
import com.ziggfreed.common.factor.DerivedFactorConfig;
import com.ziggfreed.common.instance.arena.ArenaDefinitionAsset;
import com.ziggfreed.common.instance.arena.ArenaDefinitionConfig;
import com.ziggfreed.common.instance.claims.RewardChestAsset;
import com.ziggfreed.common.instance.claims.RewardChestConfig;
import com.ziggfreed.common.instance.claims.RewardChestOwnerLayers;
import com.ziggfreed.common.instance.dungeon.DungeonAsset;
import com.ziggfreed.common.instance.dungeon.DungeonConfig;
import com.ziggfreed.common.instance.dungeon.DungeonOwnerLayers;
import com.ziggfreed.common.instance.dungeon.layout.asset.DungeonLayoutAsset;
import com.ziggfreed.common.instance.dungeon.layout.asset.DungeonLayoutConfig;
import com.ziggfreed.common.instance.dungeon.layout.asset.DungeonRoomAsset;
import com.ziggfreed.common.instance.dungeon.layout.asset.DungeonRoomConfig;
import com.ziggfreed.common.instance.dungeon.omen.DungeonOmenAsset;
import com.ziggfreed.common.instance.dungeon.omen.DungeonOmenConfig;
import com.ziggfreed.common.instance.effect.BandedEffectAsset;
import com.ziggfreed.common.instance.effect.BandedEffectConfig;
import com.ziggfreed.common.instance.hub.HubDistrictAsset;
import com.ziggfreed.common.instance.hub.HubDistrictConfig;
import com.ziggfreed.common.instance.hub.HubDistrictOwnerLayers;
import com.ziggfreed.common.instance.leaderboard.LeaderboardLayoutAsset;
import com.ziggfreed.common.instance.leaderboard.LeaderboardLayoutConfig;
import com.ziggfreed.common.instance.leaderboard.statboard.RecordGroupAsset;
import com.ziggfreed.common.instance.leaderboard.statboard.RecordGroupConfig;
import com.ziggfreed.common.instance.leaderboard.statboard.StatPeriodAsset;
import com.ziggfreed.common.instance.leaderboard.statboard.StatPeriodConfig;
import com.ziggfreed.common.instance.leaderboard.statboard.StatPeriodOwnerLayers;
import com.ziggfreed.common.instance.leaderboard.statboard.StatSectionAsset;
import com.ziggfreed.common.instance.leaderboard.statboard.StatSectionConfig;
import com.ziggfreed.common.instance.portal.PortalDungeonAsset;
import com.ziggfreed.common.instance.portal.PortalDungeonConfig;
import com.ziggfreed.common.instance.preset.InstancePresetAsset;
import com.ziggfreed.common.instance.preset.InstancePresetConfig;
import com.ziggfreed.common.loot.LootableAsset;
import com.ziggfreed.common.loot.LootableConfig;
import com.ziggfreed.common.loot.LootableOwnerLayers;
import com.ziggfreed.common.loot.reward.RewardKindAsset;
import com.ziggfreed.common.loot.reward.RewardKindConfig;
import com.ziggfreed.common.loot.reward.RewardKindFold;
import com.ziggfreed.common.loot.reward.RewardKinds;
import com.ziggfreed.common.instance.reward.DropRarityAsset;
import com.ziggfreed.common.instance.reward.DropRarityConfig;
import com.ziggfreed.common.instance.reward.DropRarityOwnerLayers;
import com.ziggfreed.common.loot.stamp.RollPoolAsset;
import com.ziggfreed.common.loot.stamp.RollPoolConfig;
import com.ziggfreed.common.loot.stamp.RollPoolOwnerLayers;
import com.ziggfreed.common.loot.stamp.StatDisplayAsset;
import com.ziggfreed.common.loot.stamp.StatDisplayConfig;
import com.ziggfreed.common.loot.trigger.BonusRowAsset;
import com.ziggfreed.common.loot.trigger.BonusRowConfig;
import com.ziggfreed.common.loot.trigger.BonusRowOwnerLayers;
import com.ziggfreed.common.npc.NpcIdentityAsset;
import com.ziggfreed.common.npc.NpcIdentityConfig;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementAsset;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementConfig;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementOverrides;
import com.ziggfreed.common.objectives.hud.TrackedQuestHuds;
import com.ziggfreed.common.party.PartySettingsAsset;
import com.ziggfreed.common.party.PartySettingsAssets;
import com.ziggfreed.common.party.PartySettingsConfig;
import com.ziggfreed.common.party.PartySettingsOwnerLayers;
import com.ziggfreed.common.party.board.PartyBoardAsset;
import com.ziggfreed.common.party.board.PartyBoardConfig;
import com.ziggfreed.common.party.board.PartyNoteAsset;
import com.ziggfreed.common.party.board.PartyNoteConfig;
import com.ziggfreed.common.board.asset.BoardAsset;
import com.ziggfreed.common.board.asset.BoardAssetStore;
import com.ziggfreed.common.board.asset.BoardConfig;
import com.ziggfreed.common.board.asset.BountyAsset;
import com.ziggfreed.common.board.asset.BountyOwnerLayer;
import com.ziggfreed.common.calendar.CalendarContent;
import com.ziggfreed.common.calendar.asset.CalendarEventAsset;
import com.ziggfreed.common.calendar.asset.CalendarSpawnAsset;
import com.ziggfreed.common.commerce.fold.CommerceCatalogs;
import com.ziggfreed.common.commerce.fold.CommerceOwnerLayers;
import com.ziggfreed.common.currency.asset.CurrencyAsset;
import com.ziggfreed.common.currency.asset.CurrencyConfig;
import com.ziggfreed.common.shop.asset.StorefrontAsset;
import com.ziggfreed.common.shop.asset.ShopAssetStore;
import com.ziggfreed.common.shop.asset.ShopConfig;
import com.ziggfreed.common.shop.asset.ShopEntryAsset;
import com.ziggfreed.common.shop.asset.ShopEntryGeneratorAsset;
import com.ziggfreed.common.shop.asset.ShopPoolAsset;
import com.ziggfreed.common.shop.asset.ShopPoolConfig;
import com.ziggfreed.common.achievement.asset.AchievementAsset;
import com.ziggfreed.common.achievement.asset.AchievementAssetStore;
import com.ziggfreed.common.achievement.asset.AchievementCategoryAsset;
import com.ziggfreed.common.achievement.asset.AchievementGeneratorAsset;
import com.ziggfreed.common.achievement.asset.AchievementCategoryConfig;
import com.ziggfreed.common.achievement.asset.AchievementMilestoneAsset;
import com.ziggfreed.common.achievement.asset.AchievementMilestoneConfig;
import com.ziggfreed.common.almanac.asset.AlmanacEntryAsset;
import com.ziggfreed.common.almanac.asset.AlmanacEntryConfig;
import com.ziggfreed.common.almanac.asset.AlmanacOwnerLayers;
import com.ziggfreed.common.feedback.moment.FeedbackMomentAsset;
import com.ziggfreed.common.feedback.moment.FeedbackMomentConfig;
import com.ziggfreed.common.quest.asset.QuestAsset;
import com.ziggfreed.common.entity.overhead.OverheadIndicatorAsset;
import com.ziggfreed.common.entity.overhead.OverheadIndicatorConfig;
import com.ziggfreed.common.objectives.indicator.QuestIndicatorAsset;
import com.ziggfreed.common.objectives.indicator.QuestIndicatorConfig;
import com.ziggfreed.common.objectives.indicator.QuestIndicatorOwnerLayers;
import com.ziggfreed.common.objectives.runtime.ProgressionDefaults;
import com.ziggfreed.common.objectives.settings.ProgressionSettingsAsset;
import com.ziggfreed.common.objectives.settings.ProgressionSettingsConfig;
import com.ziggfreed.common.objectives.settings.ProgressionSettingsOwnerLayers;
import com.ziggfreed.common.objectives.look.LookAsset;
import com.ziggfreed.common.objectives.look.LookConfig;
import com.ziggfreed.common.objectives.look.LookOwnerLayers;
import com.ziggfreed.common.objectives.bonus.BonusRowGeneratorAsset;
import com.ziggfreed.common.objectives.bonus.BonusRowGenerators;
import com.ziggfreed.common.objectives.title.MarkAsset;
import com.ziggfreed.common.objectives.title.MarkConfig;
import com.ziggfreed.common.objectives.title.MarkOwnerLayers;
import com.ziggfreed.common.objectives.title.TitleAsset;
import com.ziggfreed.common.objectives.title.TitleConfig;
import com.ziggfreed.common.objectives.title.TitleGeneratorAsset;
import com.ziggfreed.common.objectives.title.TitleOwnerLayers;
import com.ziggfreed.common.progress.asset.GeneratorRowAsset;
import com.ziggfreed.common.progress.asset.GeneratorRowConfig;
import com.ziggfreed.common.progress.asset.GeneratorRows;
import com.ziggfreed.common.progress.asset.ObjectiveKindAsset;
import com.ziggfreed.common.progress.asset.ObjectiveKindConfig;
import com.ziggfreed.common.progress.asset.ObjectiveKindFold;
import com.ziggfreed.common.playerstats.StatsSwitch;
import com.ziggfreed.common.playerstats.asset.StatAsset;
import com.ziggfreed.common.playerstats.asset.StatConfig;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.quest.asset.QuestAssetStore;
import com.ziggfreed.common.quest.asset.QuestCategoryAsset;
import com.ziggfreed.common.quest.asset.QuestCategoryConfig;
import com.ziggfreed.common.quest.asset.QuestGeneratorAsset;
import com.ziggfreed.common.recipe.RecipeIndex;
import com.ziggfreed.common.reputation.ReputationTracks;
import com.ziggfreed.common.reputation.asset.ReputationAsset;
import com.ziggfreed.common.reputation.asset.ReputationConfig;
import com.ziggfreed.common.reputation.asset.ReputationOwnerLayers;
import com.ziggfreed.common.settings.PlayerSettingsAsset;
import com.ziggfreed.common.settings.PlayerSettingsConfig;
import com.ziggfreed.common.settings.PlayerSettingsOwnerLayers;
import com.ziggfreed.common.stats.gearset.GearSetAsset;
import com.ziggfreed.common.stats.gearset.GearSetConfig;
import com.ziggfreed.common.stats.gearset.GearSetOwnerLayers;
import com.ziggfreed.common.stats.gearset.GearSets;
import com.ziggfreed.common.usegate.ItemLevelTags;
import com.ziggfreed.common.usegate.UseGateAsset;
import com.ziggfreed.common.usegate.UseGateConfig;
import com.ziggfreed.common.usegate.UseGateOwnerLayers;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackCategoryAsset;
import com.ziggfreed.common.track.asset.TrackCategoryConfig;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.track.asset.TrackCurveAsset;
import com.ziggfreed.common.track.asset.TrackCurveConfig;
import com.ziggfreed.common.track.asset.TrackCurveOwnerLayers;
import com.ziggfreed.common.track.asset.TrackOwnerLayers;
import com.ziggfreed.common.track.boost.BoostAsset;
import com.ziggfreed.common.track.boost.BoostConfig;
import com.ziggfreed.common.track.boost.BoostOwnerLayers;
import com.ziggfreed.common.track.boost.BoostSettingsAsset;
import com.ziggfreed.common.track.boost.BoostSettingsConfig;
import com.ziggfreed.common.track.pick.PickOptionAsset;
import com.ziggfreed.common.track.pick.PickOptionConfig;
import com.ziggfreed.common.track.pick.TrackPickAsset;
import com.ziggfreed.common.track.pick.TrackPickConfig;
import com.ziggfreed.common.track.pick.TrackPickGeneratorAsset;
import com.ziggfreed.common.track.pick.TrackPickGenerators;
import com.ziggfreed.common.track.pick.TrackPickOwnerLayers;
import com.ziggfreed.common.track.pick.TrackPickRespecAsset;
import com.ziggfreed.common.track.pick.TrackPickRespecConfig;
import com.ziggfreed.common.track.gain.TrackSettingsAsset;
import com.ziggfreed.common.track.price.TrackPriceAsset;
import com.ziggfreed.common.track.price.TrackPriceConfig;
import com.ziggfreed.common.track.price.TrackPriceOwnerLayers;
import com.ziggfreed.common.track.source.DiminishKeyAsset;
import com.ziggfreed.common.track.source.DiminishKeyConfig;
import com.ziggfreed.common.pack.PackFloorAsset;
import com.ziggfreed.common.pack.PackFloorConfig;
import com.ziggfreed.common.track.fusion.FusionAsset;
import com.ziggfreed.common.track.fusion.FusionConfig;
import com.ziggfreed.common.track.stance.TrackStanceAsset;
import com.ziggfreed.common.track.stance.TrackStanceConfig;
import com.ziggfreed.common.track.source.TrackSourceAsset;
import com.ziggfreed.common.track.source.TrackSourceConfig;
import com.ziggfreed.common.track.source.TrackSourceGeneratorAsset;
import com.ziggfreed.common.track.source.TrackSourceOwnerLayers;
import com.ziggfreed.common.pvp.PvpRuleAsset;
import com.ziggfreed.common.pvp.PvpRuleConfig;
import com.ziggfreed.common.track.world.TrackWorldRuleAsset;
import com.ziggfreed.common.track.world.TrackWorldRuleConfig;
import com.ziggfreed.common.ui.hud.panel.HudOwnerLayers;
import com.ziggfreed.common.ui.hud.panel.HudPanelAsset;
import com.ziggfreed.common.ui.hud.panel.HudPanelConfig;
import com.ziggfreed.common.ui.hud.panel.HudPanels;
import com.ziggfreed.common.ui.hud.panel.HudRowAsset;
import com.ziggfreed.common.ui.hud.panel.HudRowConfig;
import com.ziggfreed.common.ui.hud.panel.HudSpotAsset;
import com.ziggfreed.common.ui.hud.panel.HudSpotConfig;
import com.ziggfreed.common.ui.hud.statbar.StatBarAsset;
import com.ziggfreed.common.ui.hud.statbar.StatBarConfig;
import com.ziggfreed.common.ui.hud.statbar.StatBarOwnerLayers;
import com.ziggfreed.common.ui.hud.card.HudCardAsset;
import com.ziggfreed.common.ui.hud.card.HudCardConfig;
import com.ziggfreed.common.ui.hud.card.HudCardOwnerLayers;
import com.ziggfreed.common.ui.form.OwnerFormAsset;
import com.ziggfreed.common.ui.form.OwnerFormConfig;
import com.ziggfreed.common.ui.form.OwnerFormOwnerLayers;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.WeightedPrefabPlacementAsset;
import com.ziggfreed.common.world.WeightedPrefabPlacementConfig;
import com.ziggfreed.common.world.gather.BlockFamilyAsset;
import com.ziggfreed.common.world.gather.BlockFamilyConfig;
import com.ziggfreed.common.world.gather.BlockFamilyOwnerLayers;
import com.ziggfreed.common.world.gather.GatherRulesAsset;
import com.ziggfreed.common.world.gather.GatherRulesConfig;
import com.ziggfreed.common.world.building.BuildRuleAsset;
import com.ziggfreed.common.world.building.BuildRuleConfig;
import com.ziggfreed.common.world.gather.GatherShapeAsset;
import com.ziggfreed.common.world.gather.GatherShapeConfig;
import com.ziggfreed.common.world.gather.GatherShapeOwnerLayers;
import com.ziggfreed.common.world.growth.FertilizerReachAsset;
import com.ziggfreed.common.world.growth.FertilizerReachConfig;
import com.ziggfreed.common.world.growth.RegrowthAsset;
import com.ziggfreed.common.world.growth.RegrowthConfig;
import com.ziggfreed.common.world.guide.GuideSettingsAsset;
import com.ziggfreed.common.world.guide.GuideSettingsConfig;
import com.ziggfreed.common.world.pocket.PocketAsset;
import com.ziggfreed.common.world.pocket.PocketConfig;
import com.ziggfreed.common.worldmap.GatewayAsset;
import com.ziggfreed.common.worldmap.GatewayConfig;
import com.ziggfreed.common.worldmap.PortalGateways;

/**
 * The ONE registrar for ziggfreed-common's framework asset stores, called once from
 * {@link ZiggfreedCommonPlugin#setup()}. Common OWNS these stores: it registers each
 * asset class exactly once at {@code Server/ZiggfreedCommon/<Type>/} and wires the
 * single {@code LoadedAssetsEvent} merge listener that folds the loaded entries into the
 * common config singletons. A consumer mod (Kweebec, a future dungeon) authors JSON into
 * those paths and READS the resolved config back; it must NOT re-register these classes
 * (Hytale's {@code AssetRegistry} keys stores by class and throws on a duplicate).
 *
 * <p>Common ships neutral DEFAULT content for these stores where a bare server would otherwise
 * get nothing, and a consumer overrides it BY ID: there is no add/replace pack-control gate, a
 * later pack's same-id file simply wins (last-pack-wins by id, and packs load in manifest
 * dependency order, so a consumer that lists this library as a dependency loads after it). The
 * first such store is {@code FeedbackMoments}: one file per moment the library's own engines
 * announce, so a quest completing on a bare server still draws a notice, and a consumer's
 * {@code Quest_Completed.json} replaces the library's outright. {@code DialogueOptionTheme} is
 * the older instance of the same rule (the neutral look per option kind, so a page renders
 * before anyone authors a theme). Both ride the jar's own asset pack, so an owner overrides
 * either by dropping a same-id file. Everything else in these stores is consumer pack JSON.
 *
 * <p><b>REGISTRATION ONLY (build-enforced).</b> This registrar reaches into every domain, which is
 * exactly why it must never grow a decision: whatever lands here is unreachable from any module's
 * own tests and welds the domains together through the back door. A store registration, its merge
 * listener, and the id/order wiring that pairs them are the whole remit; anything that has to
 * CHOOSE belongs in the owning module behind a seam. {@code RootRegistrationOnlyTest} fails the
 * build on a loop, a {@code switch} or an {@code else} here; a try/catch guard, a
 * null-or-early-return {@code if}, and a null-defaulting ternary all pass. The escape hatch is
 * {@code // ROOT-LOGIC-OK: <reason>} with a real reason.
 */
@Internal
public final class FrameworkAssetRegistrar {

    private FrameworkAssetRegistrar() {
    }

    /** Register every framework store + its merge listener. Call once from {@code setup()}. */
    public static void registerAll(@Nonnull JavaPlugin plugin) {
        // --- Dialogue fragments (Pattern A) - one group of repeated lines per file, named by any
        //     screen with IncludeOptions, so a farewell or an open-the-menu row is written once for
        //     the whole server. Common ships no fragment CONTENT; every entry is consumer pack JSON.
        //     They load BEFORE Dialogues because a conversation splices the groups it names as it is
        //     read, and a group that is not there yet would silently drop its lines. ---
        AssetStoreRegistrar.registerStore(DialogueFragmentAsset.class,
                new DefaultAssetMap<String, DialogueFragmentAsset>(), DialogueFragmentAsset.TYPE_ROOT,
                DialogueFragmentAsset::getId, DialogueFragmentAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, DialogueFragmentAsset.class,
                (LoadedAssetsEvent<String, DialogueFragmentAsset, DefaultAssetMap<String, DialogueFragmentAsset>> ev) ->
                        DialogueAssetStore.getInstance().mergeFragments(
                                AssetMergeAdapter.layer(ev.getAssetMap(), (id, a) -> a.getGroup())));
        plugin.getEventRegistry().register(RemovedAssetsEvent.class, DialogueFragmentAsset.class,
                (RemovedAssetsEvent<String, DialogueFragmentAsset, DefaultAssetMap<String, DialogueFragmentAsset>> ev) ->
                        DialogueAssetStore.getInstance().mergeFragments(
                                AssetMergeAdapter.layer(ev.getAssetMap(), (id, a) -> a.getGroup())));

        // --- Dialogue extensions (Pattern A) - the ONE store that puts lines into other
        //     conversations: each file names the conversations (or every one) and the screens its
        //     lines land on. They load BEFORE Dialogues for the same reason fragments do, and a
        //     reload re-splices every conversation already in circulation. ---
        AssetStoreRegistrar.registerStore(DialogueExtensionAsset.class,
                new DefaultAssetMap<String, DialogueExtensionAsset>(), DialogueExtensionAsset.TYPE_ROOT,
                DialogueExtensionAsset::getId, DialogueExtensionAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, DialogueExtensionAsset.class,
                (LoadedAssetsEvent<String, DialogueExtensionAsset, DefaultAssetMap<String, DialogueExtensionAsset>> ev) ->
                        DialogueAssetStore.getInstance().mergeExtensions(
                                AssetMergeAdapter.layer(ev.getAssetMap(), (id, a) -> a.toExtension(id))));
        plugin.getEventRegistry().register(RemovedAssetsEvent.class, DialogueExtensionAsset.class,
                (RemovedAssetsEvent<String, DialogueExtensionAsset, DefaultAssetMap<String, DialogueExtensionAsset>> ev) ->
                        DialogueAssetStore.getInstance().mergeExtensions(
                                AssetMergeAdapter.layer(ev.getAssetMap(), (id, a) -> a.toExtension(id))));

        // --- Dialogues (Pattern A) - one authored conversation per file, with native Parent
        //     inheritance and a per-screen merge, so a child conversation restates one screen and
        //     keeps the rest. Common ships no dialogue CONTENT; every entry is consumer pack JSON,
        //     and every consumer reads the whole folder back via DialogueAssetStore.dialogues(). ---
        AssetStoreRegistrar.registerStore(ZcDialogueAsset.class,
                new DefaultAssetMap<String, ZcDialogueAsset>(), "ZiggfreedCommon/Dialogues",
                ZcDialogueAsset::getId, ZcDialogueAsset.CODEC,
                new Class<?>[]{DialogueFragmentAsset.class, DialogueExtensionAsset.class});
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, ZcDialogueAsset.class,
                (LoadedAssetsEvent<String, ZcDialogueAsset, DefaultAssetMap<String, ZcDialogueAsset>> ev) ->
                        DialogueAssetStore.getInstance().merge(
                                AssetMergeAdapter.layer(ev.getAssetMap(), (id, a) -> a)));

        // --- Instance presets (the cross-cutting preset layer, relocated to common-owned). ---
        AssetStoreRegistrar.registerStore(InstancePresetAsset.class,
                new DefaultAssetMap<String, InstancePresetAsset>(), "ZiggfreedCommon/Instances",
                InstancePresetAsset::getId, InstancePresetAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, InstancePresetAsset.class,
                (LoadedAssetsEvent<String, InstancePresetAsset, DefaultAssetMap<String, InstancePresetAsset>> ev) ->
                        InstancePresetConfig.getInstance().mergePackLayer(
                                AssetMergeAdapter.layer(ev.getAssetMap(), (id, a) -> a.toPreset(id))));

        // --- Lootables (Pattern A) - named, reusable conditional loot tables anything can reference
        //     by id, including the score-tiered pools an instance preset names. Common ships no loot
        //     CONTENT; every table is consumer pack JSON. Like every store whose files carry a
        //     Requires, it folds through AssetMergeAdapter.gate under its own store name: a file gated
        //     on a missing mod is dropped, and the drop is one counted line per store per mod. ---
        AssetStoreRegistrar.registerStore(LootableAsset.class,
                new DefaultAssetMap<String, LootableAsset>(), LootableAsset.TYPE_ROOT,
                LootableAsset::getId, LootableAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, LootableAsset.class,
                (LoadedAssetsEvent<String, LootableAsset, DefaultAssetMap<String, LootableAsset>> ev) -> {
                    LootableConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(
                            LootableConfig.MOD_GATE_STORE, ev.getAssetMap(),
                            t -> GateSpec.missingMod(t.requires())));
                    LootableOwnerLayers.reload();
                });

        // --- Roll pools (Pattern A) - named, reusable stat-roll tables a stamp draws from. ---
        AssetStoreRegistrar.registerStore(RollPoolAsset.class,
                new DefaultAssetMap<String, RollPoolAsset>(), RollPoolAsset.TYPE_ROOT,
                RollPoolAsset::getId, RollPoolAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, RollPoolAsset.class,
                (LoadedAssetsEvent<String, RollPoolAsset, DefaultAssetMap<String, RollPoolAsset>> ev) -> {
                    RollPoolConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    RollPoolOwnerLayers.reload();
                });

        // --- Drop rarities (Pattern A) - the rarity bands a reward reads as from its drop's chance, one
        //     file per item quality id with its AtMostPercent; zc-loot ships the five vanilla qualities
        //     (instance/reward/DropRarity reads them). Owner layer mods/ziggfreedcommon/drop-rarities.json,
        //     read here once the packs have landed. No top-level Requires. ---
        AssetStoreRegistrar.registerStore(DropRarityAsset.class,
                new DefaultAssetMap<String, DropRarityAsset>(), DropRarityAsset.TYPE_ROOT,
                DropRarityAsset::getId, DropRarityAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, DropRarityAsset.class,
                (LoadedAssetsEvent<String, DropRarityAsset, DefaultAssetMap<String, DropRarityAsset>> ev) -> {
                    DropRarityConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    DropRarityOwnerLayers.reload();
                });

        // --- Bonus rows (Pattern A) - the library's moment-keyed bonus table: one row per file, a
        //     BreakBlock, KillMob, PickupItem or WorkStation moment plus a name pattern, a percent
        //     Chance and a Loot block, rolled on every block a player breaks, every hand harvest,
        //     every kill credited to a player and every piece of work a mod's station reports. The
        //     library ships none; the bonus row generators below write more under them. Owner layer
        //     mods/ziggfreedcommon/bonus-rows.json, re-read whenever this store loads. ---
        AssetStoreRegistrar.registerStore(BonusRowAsset.class,
                new DefaultAssetMap<String, BonusRowAsset>(), BonusRowAsset.TYPE_ROOT,
                BonusRowAsset::getId, BonusRowAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, BonusRowAsset.class,
                (LoadedAssetsEvent<String, BonusRowAsset, DefaultAssetMap<String, BonusRowAsset>> ev) -> {
                    BonusRowConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(BonusRowConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), r -> GateSpec.missingMod(r.requires())));
                    BonusRowOwnerLayers.reload();
                });

        // --- Stat displays (Pattern A) - what ONE stat is CALLED on a stamped item. Most stats need
        //     no file: the default naming reads the client's own itemTooltip label first, so a stat
        //     the game (or a mod) already names is named correctly with nothing authored. A file is
        //     for wording or colouring a stat that would otherwise read badly, and it outranks
        //     whatever a mod registered in code, so a server can correct any stat's wording. ---
        AssetStoreRegistrar.registerStore(StatDisplayAsset.class,
                new DefaultAssetMap<String, StatDisplayAsset>(), StatDisplayAsset.TYPE_ROOT,
                StatDisplayAsset::getId, StatDisplayAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, StatDisplayAsset.class,
                (LoadedAssetsEvent<String, StatDisplayAsset, DefaultAssetMap<String, StatDisplayAsset>> ev) ->
                        StatDisplayConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap())));

        // --- Objective kinds (Pattern A) - one kind of quest or achievement step written as a file:
        //     what it counts and how, what its target names, the sentence it reads as and the picture
        //     beside it, all in ONE place. Unlike a reward kind, a file here MERGES over whatever code
        //     registered the same id, leaf by leaf: a file usually means to state one fact about a
        //     kind, so an unmentioned leaf is not an instruction. Folding is part of the SAME listener
        //     for the same reason it is there - it must run after every Java registration and after
        //     the layers resolve. ---
        AssetStoreRegistrar.registerStore(ObjectiveKindAsset.class,
                new DefaultAssetMap<String, ObjectiveKindAsset>(), ObjectiveKindAsset.TYPE_ROOT,
                ObjectiveKindAsset::getId, ObjectiveKindAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, ObjectiveKindAsset.class,
                (LoadedAssetsEvent<String, ObjectiveKindAsset, DefaultAssetMap<String, ObjectiveKindAsset>> ev) -> {
                    ObjectiveKindConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    ObjectiveKindFold.foldInto(ProgressionRuntime.objectiveKinds());
                });

        // --- Overhead indicators (Pattern A) - what ONE overhead state looks like: the picture that
        //     floats over an entity's head when a consumer shows that state to a viewer. The state id
        //     is the filename; a consumer names the state, a pack or an owner decides the look. No
        //     owner file: a look is overridden by id, the way a feedback moment is. ---
        AssetStoreRegistrar.registerStore(OverheadIndicatorAsset.class,
                new DefaultAssetMap<String, OverheadIndicatorAsset>(), OverheadIndicatorAsset.TYPE_ROOT,
                OverheadIndicatorAsset::getId, OverheadIndicatorAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, OverheadIndicatorAsset.class,
                (LoadedAssetsEvent<String, OverheadIndicatorAsset, DefaultAssetMap<String, OverheadIndicatorAsset>> ev) ->
                        OverheadIndicatorConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap())));

        // --- Quest indicators (Pattern A) - the GLOBAL word on whether a quest situation at a
        //     character shows an overhead cue or a map marker, and which state it shows: one file,
        //     Default.json, a pack overrides by id and the owner file merges over per leaf. A quest
        //     and a step narrow it further from inside their own files. The owner layer is read from
        //     the same load event, since an owner entry has nothing to inherit from until the packs
        //     have landed. ---
        AssetStoreRegistrar.registerStore(QuestIndicatorAsset.class,
                new DefaultAssetMap<String, QuestIndicatorAsset>(), QuestIndicatorAsset.TYPE_ROOT,
                QuestIndicatorAsset::getId, QuestIndicatorAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, QuestIndicatorAsset.class,
                (LoadedAssetsEvent<String, QuestIndicatorAsset, DefaultAssetMap<String, QuestIndicatorAsset>> ev) -> {
                    QuestIndicatorConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    QuestIndicatorOwnerLayers.reload();
                });

        // --- Reward kinds (Pattern A) - a reward KIND written as a file: a declared parameter
        //     schema plus one console command line, so a server with an admin command it wants paid
        //     out as a reward needs no plugin to say so. Folding is part of the SAME listener on
        //     purpose. The fold has to run after every Java registration (a consumer's setup() is
        //     long over by the time assets load) and after the layers resolve, and splitting it into
        //     a second listener for the same event would leave that order to listener registration
        //     order. JSON WINS here: an authored id replaces a Java-registered one, loudly, once. ---
        AssetStoreRegistrar.registerStore(RewardKindAsset.class,
                new DefaultAssetMap<String, RewardKindAsset>(), RewardKindAsset.TYPE_ROOT,
                RewardKindAsset::getId, RewardKindAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, RewardKindAsset.class,
                (LoadedAssetsEvent<String, RewardKindAsset, DefaultAssetMap<String, RewardKindAsset>> ev) -> {
                    RewardKindConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    RewardKindFold.foldInto(RewardKinds.shared());
                });

        // --- Banded effects (Pattern A) - the codec face of EffectBand/EffectBandLadder. ---
        AssetStoreRegistrar.registerStore(BandedEffectAsset.class,
                new DefaultAssetMap<String, BandedEffectAsset>(), "ZiggfreedCommon/BandedEffects",
                BandedEffectAsset::getId, BandedEffectAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, BandedEffectAsset.class,
                (LoadedAssetsEvent<String, BandedEffectAsset, DefaultAssetMap<String, BandedEffectAsset>> ev) ->
                        BandedEffectConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap())));

        // --- Weighted prefab placements (Pattern A). ---
        AssetStoreRegistrar.registerStore(WeightedPrefabPlacementAsset.class,
                new DefaultAssetMap<String, WeightedPrefabPlacementAsset>(), "ZiggfreedCommon/PrefabPlacements",
                WeightedPrefabPlacementAsset::getId, WeightedPrefabPlacementAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, WeightedPrefabPlacementAsset.class,
                (LoadedAssetsEvent<String, WeightedPrefabPlacementAsset, DefaultAssetMap<String, WeightedPrefabPlacementAsset>> ev) ->
                        WeightedPrefabPlacementConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap())));

        // --- Block families (Pattern A) - a named family of blocks (ore, stone, the hardest woods, the cheap
        //     building blocks thrift may spare), matched on the block item's native tags or id, which the
        //     gather and thrift steps read stats for by name and a gather shape names. The library ships the
        //     families its own stats name. Owner layer mods/ziggfreedcommon/block-families.json, re-read
        //     whenever this store loads. No top-level Requires. An item load or removal re-reads every
        //     block's tags. ---
        AssetStoreRegistrar.registerStore(BlockFamilyAsset.class,
                new DefaultAssetMap<String, BlockFamilyAsset>(), BlockFamilyAsset.TYPE_ROOT,
                BlockFamilyAsset::getId, BlockFamilyAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, BlockFamilyAsset.class,
                (LoadedAssetsEvent<String, BlockFamilyAsset, DefaultAssetMap<String, BlockFamilyAsset>> ev) -> {
                    BlockFamilyConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    BlockFamilyOwnerLayers.reload();
                });

        // --- Gather shapes (Pattern A) - what more a player's break or harvest takes for a player who meets
        //     its Requires (a vein, a tree, a row of crops), every further block through the engine's own
        //     break or harvest. The library ships none. Owner layer mods/ziggfreedcommon/gather-shapes.json,
        //     re-read whenever this store loads. A top-level Requires follows the mod gate. ---
        AssetStoreRegistrar.registerStore(GatherShapeAsset.class,
                new DefaultAssetMap<String, GatherShapeAsset>(), GatherShapeAsset.TYPE_ROOT,
                GatherShapeAsset::getId, GatherShapeAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, GatherShapeAsset.class,
                (LoadedAssetsEvent<String, GatherShapeAsset, DefaultAssetMap<String, GatherShapeAsset>> ev) -> {
                    GatherShapeConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(GatherShapeConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), s -> GateSpec.missingMod(s.requires())));
                    GatherShapeOwnerLayers.reload();
                });

        // --- Building rules (Pattern A) - what a player's placements do beyond the one block for a player who meets
        //     a rule's Requires (a shape, crumbling, mirrors, air placing, blueprints, a measure, a turn, a guard, a
        //     mark), every further block through the engine's own place path from the bag. The library ships the
        //     scaffold's crumbling. Owner layer mods/ziggfreedcommon/build-rules.json, re-read whenever this store
        //     loads. A top-level Requires follows the mod gate. ---
        AssetStoreRegistrar.registerStore(BuildRuleAsset.class,
                new DefaultAssetMap<String, BuildRuleAsset>(), BuildRuleAsset.TYPE_ROOT,
                BuildRuleAsset::getId, BuildRuleAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, BuildRuleAsset.class,
                (LoadedAssetsEvent<String, BuildRuleAsset, DefaultAssetMap<String, BuildRuleAsset>> ev) -> {
                    BuildRuleConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(BuildRuleConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), r -> GateSpec.missingMod(r.requires())));
                    BuildRuleConfig.reloadOwner();
                });

        // --- Gather rules (Pattern A) - the gather steps' own numbers no stat carries: when a tree is tall, the
        //     break chain's window and step cap, the shaped-placement flow. The library ships Default.json. Owner
        //     file mods/ziggfreedcommon/gather-rules.json, re-read on this same event. No top-level Requires. ---
        AssetStoreRegistrar.registerStore(GatherRulesAsset.class,
                new DefaultAssetMap<String, GatherRulesAsset>(), GatherRulesAsset.TYPE_ROOT,
                GatherRulesAsset::getId, GatherRulesAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, GatherRulesAsset.class,
                (LoadedAssetsEvent<String, GatherRulesAsset, DefaultAssetMap<String, GatherRulesAsset>> ev) -> {
                    GatherRulesConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    GatherRulesConfig.reloadOwner();
                });

        // --- Regrowth (Pattern A) - a wild plant a player picked grows back sooner for them, per rule (Requires,
        //     Match, Percent). The library ships none. Owner layer mods/ziggfreedcommon/regrowth.json, re-read on
        //     this same event. A top-level Requires follows the mod gate. ---
        AssetStoreRegistrar.registerStore(RegrowthAsset.class,
                new DefaultAssetMap<String, RegrowthAsset>(), RegrowthAsset.TYPE_ROOT,
                RegrowthAsset::getId, RegrowthAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, RegrowthAsset.class,
                (LoadedAssetsEvent<String, RegrowthAsset, DefaultAssetMap<String, RegrowthAsset>> ev) -> {
                    RegrowthConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(RegrowthConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), s -> GateSpec.missingMod(s.requires())));
                    RegrowthConfig.reloadOwner();
                });

        // --- FertilizerReach (Pattern A) - one use of the game's fertilizer covers a square, per rule (Requires,
        //     Across), read by the ZigFertilize step the library's Fertilizer_Use runs. The library ships none. Owner
        //     layer mods/ziggfreedcommon/fertilizer-reach.json, re-read on this same event. A top-level Requires
        //     follows the mod gate. ---
        AssetStoreRegistrar.registerStore(FertilizerReachAsset.class,
                new DefaultAssetMap<String, FertilizerReachAsset>(), FertilizerReachAsset.TYPE_ROOT,
                FertilizerReachAsset::getId, FertilizerReachAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, FertilizerReachAsset.class,
                (LoadedAssetsEvent<String, FertilizerReachAsset, DefaultAssetMap<String, FertilizerReachAsset>> ev) -> {
                    FertilizerReachConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(
                            FertilizerReachConfig.MOD_GATE_STORE, ev.getAssetMap(),
                            s -> GateSpec.missingMod(s.requires())));
                    FertilizerReachConfig.reloadOwner();
                });

        // --- Pockets (Pattern A) - a small container each player has of their own that opens anywhere (Size,
        //     Requires, TitleKey, Icon). The library ships none. Owner layer mods/ziggfreedcommon/pockets.json, re-read on
        //     this same event. A top-level Requires follows the mod gate. ---
        AssetStoreRegistrar.registerStore(PocketAsset.class,
                new DefaultAssetMap<String, PocketAsset>(), PocketAsset.TYPE_ROOT,
                PocketAsset::getId, PocketAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, PocketAsset.class,
                (LoadedAssetsEvent<String, PocketAsset, DefaultAssetMap<String, PocketAsset>> ev) -> {
                    PocketConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(PocketConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), s -> GateSpec.missingMod(s.requires())));
                    PocketConfig.reloadOwner();
                });

        // --- Guide settings (Pattern A) - the ground guides' and buried caches' bounds and switches (how far a
        //     guide may reach and how long it lasts, how far a cache may be buried). The library ships Default.json.
        //     Owner file mods/ziggfreedcommon/guide-settings.json, re-read on this same event. No top-level
        //     Requires. ---
        AssetStoreRegistrar.registerStore(GuideSettingsAsset.class,
                new DefaultAssetMap<String, GuideSettingsAsset>(), GuideSettingsAsset.TYPE_ROOT,
                GuideSettingsAsset::getId, GuideSettingsAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, GuideSettingsAsset.class,
                (LoadedAssetsEvent<String, GuideSettingsAsset, DefaultAssetMap<String, GuideSettingsAsset>> ev) -> {
                    GuideSettingsConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    GuideSettingsConfig.reloadOwner();
                });

        // --- Gateways: where the way into another world stands, so a tracked quest whose character
        //     stands elsewhere points at the nearest way there (worldmap/Gateways). The base game's
        //     portals are read at boot into the defaults layer; files layer over them. No top-level
        //     Requires. ---
        AssetStoreRegistrar.registerStore(GatewayAsset.class,
                new DefaultAssetMap<String, GatewayAsset>(), GatewayAsset.TYPE_ROOT,
                GatewayAsset::getId, GatewayAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, GatewayAsset.class,
                (LoadedAssetsEvent<String, GatewayAsset, DefaultAssetMap<String, GatewayAsset>> ev) ->
                        GatewayConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap())));
        plugin.getEventRegistry().register(BootEvent.class, event -> PortalGateways.ensureDerived());

        // --- Leaderboard layout (Pattern A). ---
        AssetStoreRegistrar.registerStore(LeaderboardLayoutAsset.class,
                new DefaultAssetMap<String, LeaderboardLayoutAsset>(), "ZiggfreedCommon/Leaderboard",
                LeaderboardLayoutAsset::getId, LeaderboardLayoutAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, LeaderboardLayoutAsset.class,
                (LoadedAssetsEvent<String, LeaderboardLayoutAsset, DefaultAssetMap<String, LeaderboardLayoutAsset>> ev) ->
                        LeaderboardLayoutConfig.getInstance().mergePackLayer(
                                AssetMergeAdapter.layer(ev.getAssetMap(), (id, a) -> a.toLayout(id))));

        // --- Stat board periods and sections (Pattern A) - the windows Records ranks over and the tabs of
        //     columns it shows. The library ships All_Time, Weekly and Monthly, and the Combat, Gathering
        //     and Adventure sections (zc-instance's resources); a consumer's same-id file wins by pack
        //     order. A server owner retunes a period or adds a range in mods/ziggfreedcommon/stats.json,
        //     read here once the packs have landed. ---
        AssetStoreRegistrar.registerStore(StatPeriodAsset.class,
                new DefaultAssetMap<String, StatPeriodAsset>(), StatPeriodAsset.TYPE_ROOT,
                StatPeriodAsset::getId, StatPeriodAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, StatPeriodAsset.class,
                (LoadedAssetsEvent<String, StatPeriodAsset, DefaultAssetMap<String, StatPeriodAsset>> ev) -> {
                    StatPeriodConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    StatPeriodOwnerLayers.reload();
                });
        AssetStoreRegistrar.registerStore(StatSectionAsset.class,
                new DefaultAssetMap<String, StatSectionAsset>(), StatSectionAsset.TYPE_ROOT,
                StatSectionAsset::getId, StatSectionAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, StatSectionAsset.class,
                (LoadedAssetsEvent<String, StatSectionAsset, DefaultAssetMap<String, StatSectionAsset>> ev) ->
                        StatSectionConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap())));

        // --- Records groups (Pattern A) - the segments a Records split sorts its things into (the Bosses tab's
        //     Seasonal, Dungeon, World, Minigame and Deepworks, zc-instance's resources); a pack adds one by
        //     shipping a file, and a same-id file wins by pack order. ---
        AssetStoreRegistrar.registerStore(RecordGroupAsset.class,
                new DefaultAssetMap<String, RecordGroupAsset>(), RecordGroupAsset.TYPE_ROOT,
                RecordGroupAsset::getId, RecordGroupAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, RecordGroupAsset.class,
                (LoadedAssetsEvent<String, RecordGroupAsset, DefaultAssetMap<String, RecordGroupAsset>> ev) ->
                        RecordGroupConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap())));

        // --- Portal dungeons (Pattern A) - the game's own portal dungeons whose visits count as dungeon runs
        //     (zc-instance's The_Deepworks); a same-id file wins by pack order. ---
        AssetStoreRegistrar.registerStore(PortalDungeonAsset.class,
                new DefaultAssetMap<String, PortalDungeonAsset>(), PortalDungeonAsset.TYPE_ROOT,
                PortalDungeonAsset::getId, PortalDungeonAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, PortalDungeonAsset.class,
                (LoadedAssetsEvent<String, PortalDungeonAsset, DefaultAssetMap<String, PortalDungeonAsset>> ev) ->
                        PortalDungeonConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap())));

        // --- Arena definitions (Pattern A) - spatial layout (team spawns / objectives / pickups). ---
        AssetStoreRegistrar.registerStore(ArenaDefinitionAsset.class,
                new DefaultAssetMap<String, ArenaDefinitionAsset>(), "ZiggfreedCommon/Arenas",
                ArenaDefinitionAsset::getId, ArenaDefinitionAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, ArenaDefinitionAsset.class,
                (LoadedAssetsEvent<String, ArenaDefinitionAsset, DefaultAssetMap<String, ArenaDefinitionAsset>> ev) ->
                        ArenaDefinitionConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap())));

        // --- Party settings (Pattern A). ---
        AssetStoreRegistrar.registerStore(PartySettingsAsset.class,
                new DefaultAssetMap<String, PartySettingsAsset>(), "ZiggfreedCommon/Party",
                PartySettingsAsset::getId, PartySettingsAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, PartySettingsAsset.class,
                (LoadedAssetsEvent<String, PartySettingsAsset, DefaultAssetMap<String, PartySettingsAsset>> ev) -> {
                    PartySettingsAssets.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    PartySettingsConfig.getInstance().mergePackLayer(
                            AssetMergeAdapter.layer(ev.getAssetMap(), (id, a) -> a.toConfig()));
                    PartySettingsOwnerLayers.reload();
                });

        // --- Party board settings (Pattern A) - the server's one word on its party boards: a notice's announcement
        //     (the board's own line to everyone online, the owner's command lines) and how long a notice stays up.
        //     The library ships Default.json. Owner file mods/ziggfreedcommon/party-board.json, re-read on this same
        //     event. No top-level Requires. ---
        AssetStoreRegistrar.registerStore(PartyBoardAsset.class,
                new DefaultAssetMap<String, PartyBoardAsset>(), PartyBoardAsset.TYPE_ROOT,
                PartyBoardAsset::getId, PartyBoardAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, PartyBoardAsset.class,
                (LoadedAssetsEvent<String, PartyBoardAsset, DefaultAssetMap<String, PartyBoardAsset>> ev) -> {
                    PartyBoardConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    PartyBoardConfig.reloadOwner();
                });

        // --- Party notes (Pattern A) - one set note a poster may add to a party board's notice per file. The library
        //     ships three; a mod adds its own in its own jar. Owner file mods/ziggfreedcommon/party-notes.json, re-read on
        //     this same event. No top-level Requires. ---
        AssetStoreRegistrar.registerStore(PartyNoteAsset.class,
                new DefaultAssetMap<String, PartyNoteAsset>(), PartyNoteAsset.TYPE_ROOT,
                PartyNoteAsset::getId, PartyNoteAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, PartyNoteAsset.class,
                (LoadedAssetsEvent<String, PartyNoteAsset, DefaultAssetMap<String, PartyNoteAsset>> ev) -> {
                    PartyNoteConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    PartyNoteConfig.reloadOwner();
                });

        // --- Dungeons (Pattern A) - one dungeon per file: the native template its copies start from, the
        //     prefab pasted into each party's area, how many parties share a copy, and how a run ends. The
        //     library ships none, only the void template a dungeon copies by default. Owner layer
        //     mods/ziggfreedcommon/dungeons.json, read here once the packs have landed. No top-level
        //     Requires. ---
        AssetStoreRegistrar.registerStore(DungeonAsset.class,
                new DefaultAssetMap<String, DungeonAsset>(), DungeonAsset.TYPE_ROOT,
                DungeonAsset::getId, DungeonAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, DungeonAsset.class,
                (LoadedAssetsEvent<String, DungeonAsset, DefaultAssetMap<String, DungeonAsset>> ev) -> {
                    DungeonConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    DungeonOwnerLayers.reload();
                });

        // --- Dungeon rooms and layouts (Pattern A) - the procedural layout's data: a room per file (its prefab
        //     pool, box, door sockets, roles, depth range and needs; the engine's own Tags) and a layout plan per
        //     file (the beats of a run's path, its connectors, branches, strata and bounds), which the pure
        //     generator in instance/dungeon/layout/ reads. The library ships none yet. No owner layer, no
        //     top-level Requires. ---
        AssetStoreRegistrar.registerStore(DungeonRoomAsset.class,
                new DefaultAssetMap<String, DungeonRoomAsset>(), DungeonRoomAsset.TYPE_ROOT,
                DungeonRoomAsset::getId, DungeonRoomAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, DungeonRoomAsset.class,
                (LoadedAssetsEvent<String, DungeonRoomAsset, DefaultAssetMap<String, DungeonRoomAsset>> ev) ->
                        DungeonRoomConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap())));
        AssetStoreRegistrar.registerStore(DungeonLayoutAsset.class,
                new DefaultAssetMap<String, DungeonLayoutAsset>(), DungeonLayoutAsset.TYPE_ROOT,
                DungeonLayoutAsset::getId, DungeonLayoutAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, DungeonLayoutAsset.class,
                (LoadedAssetsEvent<String, DungeonLayoutAsset, DefaultAssetMap<String, DungeonLayoutAsset>> ev) ->
                        DungeonLayoutConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap())));

        // --- Dungeon omens (Pattern A) - a run modifier per file: the game's own effects on a run's creatures or
        //     players, and a switch a room's logic reads (ziggfreedcommon:dungeon_omen). A dungeon's Omens draws a
        //     weekly set from them. The library ships none. No owner layer, no top-level Requires. ---
        AssetStoreRegistrar.registerStore(DungeonOmenAsset.class,
                new DefaultAssetMap<String, DungeonOmenAsset>(), DungeonOmenAsset.TYPE_ROOT,
                DungeonOmenAsset::getId, DungeonOmenAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, DungeonOmenAsset.class,
                (LoadedAssetsEvent<String, DungeonOmenAsset, DefaultAssetMap<String, DungeonOmenAsset>> ev) ->
                        DungeonOmenConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap())));

        // --- Reward chests (Pattern A) - what a chest a reward source stands is: its look, who opens it, what it
        //     holds of its own, how it shows it, its banner, its words and when it goes. The library ships
        //     Zc_Spoils_Chest (the boss chest a binding row's Spoils names by default) and Zc_Reward_Chest (the
        //     neutral chest a Reward_Chest reward stands), zc-instance's resources. Owner layer
        //     mods/ziggfreedcommon/reward-chests.json, read here once the packs have landed. No top-level
        //     Requires. ---
        AssetStoreRegistrar.registerStore(RewardChestAsset.class,
                new DefaultAssetMap<String, RewardChestAsset>(), RewardChestAsset.TYPE_ROOT,
                RewardChestAsset::getId, RewardChestAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, RewardChestAsset.class,
                (LoadedAssetsEvent<String, RewardChestAsset, DefaultAssetMap<String, RewardChestAsset>> ev) -> {
                    RewardChestConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    RewardChestOwnerLayers.reload();
                });

        // --- Hub districts (Pattern A) - one district of the temple hub per file: the fixed lot it stands on, its
        //     prefabs and floor, its named spots, its map marker. Every hub copy is laid out from them as it opens.
        //     The library ships the Concourse and the two scaffolding placeholders, zc-instance's resources. Owner
        //     layer mods/ziggfreedcommon/hub-districts.json, read here once the packs have landed. A top-level
        //     Requires follows the mod gate. ---
        AssetStoreRegistrar.registerStore(HubDistrictAsset.class,
                new DefaultAssetMap<String, HubDistrictAsset>(), HubDistrictAsset.TYPE_ROOT,
                HubDistrictAsset::getId, HubDistrictAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, HubDistrictAsset.class,
                (LoadedAssetsEvent<String, HubDistrictAsset, DefaultAssetMap<String, HubDistrictAsset>> ev) -> {
                    HubDistrictConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(
                            HubDistrictConfig.MOD_GATE_STORE, ev.getAssetMap(), d -> GateSpec.missingMod(d.requires())));
                    HubDistrictOwnerLayers.reload();
                });

        // --- Camera sequences - a short camera move per file (keyframes from an origin the caller gives),
        //     played through the engine's native camera sequence by camera/CameraSequences; a dungeon's
        //     Area.IntroCamera names one. Read straight from the store, so no fold and no owner layer. ---
        AssetStoreRegistrar.registerStore(CameraSequenceAsset.class,
                new DefaultAssetMap<String, CameraSequenceAsset>(), CameraSequenceAsset.TYPE_ROOT,
                CameraSequenceAsset::getId, CameraSequenceAsset.CODEC, null);

        // --- Dialogue option theme (Pattern A) - the data-driven look per option style kind. Common
        //     ships the neutral defaults as its own pack (DialogueOptionTheme/*.json); a consumer pack
        //     or owner overrides a kind by dropping the same-id file, and the DialogueOptionStyle enum
        //     stays only as the fail-closed fallback. ---
        AssetStoreRegistrar.registerStore(DialogueOptionThemeAsset.class,
                new DefaultAssetMap<String, DialogueOptionThemeAsset>(), "ZiggfreedCommon/DialogueOptionTheme",
                DialogueOptionThemeAsset::getId, DialogueOptionThemeAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, DialogueOptionThemeAsset.class,
                (LoadedAssetsEvent<String, DialogueOptionThemeAsset, DefaultAssetMap<String, DialogueOptionThemeAsset>> ev) ->
                        DialogueOptionThemeConfig.getInstance().mergePackLayer(
                                AssetMergeAdapter.layer(ev.getAssetMap(), (id, a) -> a.toTheme())));

        // --- NPC placements (Pattern A) - "put this NPC here, in these worlds, under these
        //     conditions". Common ships no placement content; every entry is consumer pack JSON.
        //     The merge clears the reconciler's per-world debounce (NpcPlacementConfig does it
        //     from mergePackLayer), so a reload takes effect on the next sweep instead of waiting
        //     for a world to be entered fresh. ---
        AssetStoreRegistrar.registerStore(NpcPlacementAsset.class,
                new DefaultAssetMap<String, NpcPlacementAsset>(), "ZiggfreedCommon/NpcPlacements",
                NpcPlacementAsset::getId, NpcPlacementAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, NpcPlacementAsset.class,
                (LoadedAssetsEvent<String, NpcPlacementAsset, DefaultAssetMap<String, NpcPlacementAsset>> ev) -> {
                    NpcPlacementConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(
                            NpcPlacementConfig.MOD_GATE_STORE, ev.getAssetMap(),
                            p -> NpcPlacementAsset.Requires.missingMod(p.getRequires())),
                            AssetMergeAdapter.layer(ev.getAssetMap()));
                    // The owner file's own placements land HERE rather than at setup, for the same
                    // reason the commerce owner layers do: an owner entry is decoded against
                    // whatever the packs already say about that id, so it has nothing to inherit
                    // from until the pack layer has landed.
                    NpcPlacementOverrides.getInstance().applyOwnerLayer();
                });

        // --- NPC identities (Pattern A) - the OVERLAY on top of the naming convention: aliases, one
        //     character across two roles, a rename. Most NPCs need no file here at all, because a
        //     character's id defaults to its role id in lower case and a placed NPC is already its
        //     placement's id. Merging drops the resolved identity index (NpcIdentityConfig does it
        //     from mergePackLayer), so a reload is visible on the next lookup. ---
        AssetStoreRegistrar.registerStore(NpcIdentityAsset.class,
                new DefaultAssetMap<String, NpcIdentityAsset>(), NpcIdentityAsset.TYPE_ROOT,
                NpcIdentityAsset::getId, NpcIdentityAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, NpcIdentityAsset.class,
                (LoadedAssetsEvent<String, NpcIdentityAsset, DefaultAssetMap<String, NpcIdentityAsset>> ev) ->
                        NpcIdentityConfig.getInstance().mergePackLayer(
                                AssetMergeAdapter.layer(ev.getAssetMap())));

        // --- Derived factors (Pattern A) - a factor id DEFINED as a formula over other factors
        //     and/or NAMED for every surface that explains a requirement on it, with no Java. A
        //     defining file's id IS the factor id; a naming overlay targets one through its Factor
        //     leaf. No cache to invalidate: a registry that adopts a derived id keeps a provider
        //     that re-reads DerivedFactorConfig every call, and FactorNames walks the fold per
        //     question, so a re-import lands on the next resolve and a dropped file goes straight
        //     back to failing closed. A file's top-level Requires follows the mod gate (since 2.5.3):
        //     a factor it keeps out is absent on purpose, failing closed with no finding and no warning. ---
        AssetStoreRegistrar.registerStore(DerivedFactorAsset.class,
                new DefaultAssetMap<String, DerivedFactorAsset>(), "ZiggfreedCommon/Factors",
                DerivedFactorAsset::getId, DerivedFactorAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, DerivedFactorAsset.class,
                (LoadedAssetsEvent<String, DerivedFactorAsset, DefaultAssetMap<String, DerivedFactorAsset>> ev) ->
                        DerivedFactorConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(
                                DerivedFactorConfig.MOD_GATE_STORE, ev.getAssetMap(),
                                f -> GateSpec.missingMod(f.requires()))));

        // --- Feedback moments (Pattern A) - what this server DOES when one lifecycle moment
        //     happens: a toast, a server banner, a jingle, a command. The asset id IS the moment id
        //     (Quest_Completed, Achievement_Unlocked, ...). The library ships a neutral default file
        //     for each moment its own engines announce (zc-presentation's resources); a consumer's
        //     same-id file replaces it by pack order, and a moment nobody authored does nothing. No
        //     cache to invalidate: the engine resolves through the config on every moment, so a
        //     re-import lands on the next one. ---
        AssetStoreRegistrar.registerStore(FeedbackMomentAsset.class,
                new DefaultAssetMap<String, FeedbackMomentAsset>(), FeedbackMomentAsset.TYPE_ROOT,
                FeedbackMomentAsset::getId, FeedbackMomentAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, FeedbackMomentAsset.class,
                (LoadedAssetsEvent<String, FeedbackMomentAsset, DefaultAssetMap<String, FeedbackMomentAsset>> ev) ->
                        FeedbackMomentConfig.getInstance().mergePackLayer(
                                AssetMergeAdapter.layer(ev.getAssetMap())));

        // --- HUD rows (Pattern A) - an OPTIONAL override for one row on a shared HUD
        //     panel: the Source names the row as the owning mod moves it, and every other leaf (name
        //     key, picture, colour, order, linger, Enabled) is authored only to differ from what that
        //     mod said. Rows exist without files; the library ships none. Owner layer
        //     mods/ziggfreedcommon/hud-rows.json, re-read on the same event the encounter owner files
        //     are; every online panel repaints so a reload lands live. ---
        AssetStoreRegistrar.registerStore(HudRowAsset.class,
                new DefaultAssetMap<String, HudRowAsset>(), HudRowAsset.TYPE_ROOT,
                HudRowAsset::getId, HudRowAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, HudRowAsset.class,
                (LoadedAssetsEvent<String, HudRowAsset, DefaultAssetMap<String, HudRowAsset>> ev) -> {
                    HudRowConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    HudOwnerLayers.reloadRows();
                    HudPanels.repaintAllOnline();
                });

        // --- HUD spots (Pattern A) - a named spot a panel can sit at: corner, offsets,
        //     how the rows spread there, and which panels offer it (the quest tracker among them). The
        //     library ships three bar spots and two tracker spots (zc-presentation's resources); a pack
        //     adds a spot by dropping one more file and every picker offers it. Owner layer
        //     mods/ziggfreedcommon/hud-spots.json; a reload repaints every online panel, which
        //     re-anchors it as it draws, and re-anchors every tracker. ---
        AssetStoreRegistrar.registerStore(HudSpotAsset.class,
                new DefaultAssetMap<String, HudSpotAsset>(), HudSpotAsset.TYPE_ROOT,
                HudSpotAsset::getId, HudSpotAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, HudSpotAsset.class,
                (LoadedAssetsEvent<String, HudSpotAsset, DefaultAssetMap<String, HudSpotAsset>> ev) -> {
                    HudSpotConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    HudOwnerLayers.reloadSpots();
                    HudPanels.repaintAllOnline();
                    TrackedQuestHuds.repositionAllOnline();
                });

        // --- HUD panels (Pattern A) - the panel the rows are drawn on: on/off, the spot it names
        //     (with inline nudges over it), how many at once. The library ships Activity_Ledger.json and
        //     World_Bars.json (zc-presentation's resources) so a bare server has working panels; a
        //     consumer's same-id file replaces one by pack order. Owner layer
        //     mods/ziggfreedcommon/hud-panels.json, which the HUD settings page writes too; a
        //     reload repaints every online panel, which re-anchors it as it draws. ---
        AssetStoreRegistrar.registerStore(HudPanelAsset.class,
                new DefaultAssetMap<String, HudPanelAsset>(), HudPanelAsset.TYPE_ROOT,
                HudPanelAsset::getId, HudPanelAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, HudPanelAsset.class,
                (LoadedAssetsEvent<String, HudPanelAsset, DefaultAssetMap<String, HudPanelAsset>> ev) -> {
                    HudPanelConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    HudOwnerLayers.reloadPanels();
                    HudPanels.repaintAllOnline();
                });

        // --- Stat bars (Pattern A) - one bar a player sees per file: the stat it shows, its name and colour, where it
        //     sits (beside another HUD, or standing at a corner) and when it shows. The library ships none; a mod
        //     or pack adds a bar for any stat by dropping one file. Owner layer mods/ziggfreedcommon/stat-bars.json
        //     (the Stat Bars screen); a reload pushes every online player's bars whole on their next paint. ---
        AssetStoreRegistrar.registerStore(StatBarAsset.class,
                new DefaultAssetMap<String, StatBarAsset>(), StatBarAsset.TYPE_ROOT,
                StatBarAsset::getId, StatBarAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, StatBarAsset.class,
                (LoadedAssetsEvent<String, StatBarAsset, DefaultAssetMap<String, StatBarAsset>> ev) -> {
                    StatBarConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    StatBarOwnerLayers.reload();
                });

        // --- HUD cards (Pattern A) - the ONE shared look every HUD card this family draws reads:
        //     the colour and the transparency of the card's frame, as one hex that multiplies the
        //     shipped patch. The library ships Default.json (zc-presentation's resources) with the
        //     identity value; a consumer's same-id file wins by pack order. Owner layer
        //     mods/ziggfreedcommon/hud-cards.json; a reload repaints every online bar panel and
        //     every tracker, which re-read the record as they draw (RPG Stations' summary reads it
        //     on its next push). ---
        AssetStoreRegistrar.registerStore(HudCardAsset.class,
                new DefaultAssetMap<String, HudCardAsset>(), HudCardAsset.TYPE_ROOT,
                HudCardAsset::getId, HudCardAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, HudCardAsset.class,
                (LoadedAssetsEvent<String, HudCardAsset, DefaultAssetMap<String, HudCardAsset>> ev) -> {
                    HudCardConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    HudCardOwnerLayers.reload();
                    HudPanels.repaintAllOnline();
                    TrackedQuestHuds.repaintAllOnline();
                });

        // --- Player settings (Pattern A) - the owner's defaults and locks over every player's own
        //     choices that are not a HUD panel's: the quest tracker's show and spot, the quest and
        //     achievement notification level. The library ships Default.json (zc-presentation's
        //     resources); a consumer's same-id file wins by pack order. Owner layer
        //     mods/ziggfreedcommon/player-settings.json; a reload repaints every online bar panel and
        //     re-anchors every tracker, which re-read the record as they draw. ---
        AssetStoreRegistrar.registerStore(PlayerSettingsAsset.class,
                new DefaultAssetMap<String, PlayerSettingsAsset>(), PlayerSettingsAsset.TYPE_ROOT,
                PlayerSettingsAsset::getId, PlayerSettingsAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, PlayerSettingsAsset.class,
                (LoadedAssetsEvent<String, PlayerSettingsAsset, DefaultAssetMap<String, PlayerSettingsAsset>> ev) -> {
                    PlayerSettingsConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    PlayerSettingsOwnerLayers.reload();
                    HudPanels.repaintAllOnline();
                    TrackedQuestHuds.repositionAllOnline();
                });

        // --- Quests (Pattern A) - one authored quest per file, with native Parent inheritance and a
        //     per-objective-id merge, so a child quest retunes one step and keeps its siblings.
        //     Common ships no quest CONTENT; every entry is consumer pack JSON. The shared publish
        //     (ProgressionDefaults.publishAssetContent) folds the whole store into the one runtime,
        //     and a hot re-import asks it to run again once this boot has published, so a pack
        //     dropped in while the server is up reaches the engine with no consumer listener. Owner
        //     layer mods/ziggfreedcommon/quests/<Id>.json, ONE quest per file in this same shape
        //     (QuestOwnerLayers): a same-id file merges over the shipped quest leaf by leaf, a new
        //     id stands alone; the fold itself re-reads the folder, so this same republish, the
        //     boot publish and /zigprogress reload all pick it up with no listener of its own. ---
        AssetStoreRegistrar.registerStore(QuestAsset.class,
                new DefaultAssetMap<String, QuestAsset>(), "ZiggfreedCommon/Quests",
                QuestAsset::getId, QuestAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, QuestAsset.class,
                (LoadedAssetsEvent<String, QuestAsset, DefaultAssetMap<String, QuestAsset>> ev) -> {
                    QuestAssetStore.getInstance().mergeQuests(AssetMergeAdapter.gate(QuestAssetStore.MOD_GATE_STORE,
                            ev.getAssetMap(), q -> GateSpec.missingMod(q.getRequires())));
                    ProgressionDefaults.republishAssetContent();
                });

        // --- Generator rows (Pattern A) - the members of a roster any generator walks, one file a row in
        //     a Set (an axis naming "ziggfreedcommon:rows" with Filter.Set), owner file
        //     mods/ziggfreedcommon/generator-rows.json keyed by row id. Loaded BEFORE every generator
        //     store, so a family reads its rows at its first expansion; a later fold of the rows (a pack
        //     re-imported, the owner file read again) settles them, re-expanding each store below whose
        //     generators walked a set that moved. ---
        AssetStoreRegistrar.registerStore(GeneratorRowAsset.class,
                new DefaultAssetMap<String, GeneratorRowAsset>(), GeneratorRowAsset.TYPE_ROOT,
                GeneratorRowAsset::getId, GeneratorRowAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, GeneratorRowAsset.class,
                (LoadedAssetsEvent<String, GeneratorRowAsset, DefaultAssetMap<String, GeneratorRowAsset>> ev) -> {
                    GeneratorRowConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    GeneratorRowConfig.reloadOwner();
                });
        GeneratorRows.onRefold(QuestGeneratorAsset.class, ProgressionDefaults::republishAssetContent);
        GeneratorRows.onRefold(ShopEntryGeneratorAsset.class, CommerceCatalogs::refreshShops);
        Runnable pickRefold = () -> {
            TrackPickConfig.getInstance().mergeGenerators(TrackPickConfig.getInstance().generators());
            TrackPickOwnerLayers.reload();
        };
        GeneratorRows.onRefold(TrackPickGeneratorAsset.class, pickRefold);
        // A generator's Lock walks its rows as its own spec: a move of them lays the locks again with the picks.
        GeneratorRows.onRefold(TrackPickGenerators.LockSpec.class, pickRefold);
        GeneratorRows.onRefold(TrackSourceGeneratorAsset.class, () -> {
            TrackSourceConfig.getInstance().mergeGenerators(TrackSourceConfig.getInstance().generators());
            TrackSourceOwnerLayers.reload();
        });

        // --- Bonus row generators (Pattern A) - a family of bonus rows from one file (one per member of a
        //     roster), through zc-progression's GeneratorCore. Loaded AFTER the bonus rows, because each generated row
        //     is decoded against its Base (a switched-off skeleton) out of the row files, and after the generator rows
        //     an axis may walk; the generated rows fold under the files (a file of a generated id wins) and go through
        //     the rows' own mod gate, then the owner file is re-read over both. ---
        AssetStoreRegistrar.registerStore(BonusRowGeneratorAsset.class,
                new DefaultAssetMap<String, BonusRowGeneratorAsset>(), BonusRowGeneratorAsset.TYPE_ROOT,
                BonusRowGeneratorAsset::getId, BonusRowGeneratorAsset.CODEC,
                new Class<?>[]{BonusRowAsset.class, GeneratorRowAsset.class});
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, BonusRowGeneratorAsset.class,
                (LoadedAssetsEvent<String, BonusRowGeneratorAsset,
                        DefaultAssetMap<String, BonusRowGeneratorAsset>> ev) -> {
                    BonusRowGenerators.load(AssetMergeAdapter.layer(ev.getAssetMap()));
                    BonusRowOwnerLayers.reload();
                });
        GeneratorRows.onRefold(BonusRowGeneratorAsset.class, () -> {
            BonusRowGenerators.refold();
            BonusRowOwnerLayers.reload();
        });

        // --- Quest generators (Pattern A) - "the same quest, once per ore" as one file. They are
        //     loaded AFTER the quests they inherit from, because expansion resolves each generated
        //     child against its Base out of the quest store, and after the generator rows an axis may
        //     walk. The republish after them is the one that sees everything on a re-import; the one
        //     after the quests costs an idempotent fold. ---
        AssetStoreRegistrar.registerStore(QuestGeneratorAsset.class,
                new DefaultAssetMap<String, QuestGeneratorAsset>(), "ZiggfreedCommon/QuestGenerators",
                QuestGeneratorAsset::getId, QuestGeneratorAsset.CODEC,
                new Class<?>[]{QuestAsset.class, GeneratorRowAsset.class});
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, QuestGeneratorAsset.class,
                (LoadedAssetsEvent<String, QuestGeneratorAsset, DefaultAssetMap<String, QuestGeneratorAsset>> ev) -> {
                    QuestAssetStore.getInstance().mergeGenerators(AssetMergeAdapter.layer(ev.getAssetMap()));
                    ProgressionDefaults.republishAssetContent();
                });

        // --- Achievements (Pattern A) - one authored achievement per file, with native Parent
        //     inheritance. Common ships no achievement CONTENT; every entry is consumer pack JSON.
        //     The same shared publish folds this store beside the quests, and a hot re-import asks
        //     it to run again on the same terms, so an achievement file dropped in while the
        //     server is up reaches the engine too. It loads after the calendar events, so a
        //     yearly achievement's Occurrence finds its event on the first fold. ---
        AssetStoreRegistrar.registerStore(AchievementAsset.class,
                new DefaultAssetMap<String, AchievementAsset>(), "ZiggfreedCommon/Achievements",
                AchievementAsset::getId, AchievementAsset.CODEC,
                new Class<?>[]{CalendarEventAsset.class});
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, AchievementAsset.class,
                (LoadedAssetsEvent<String, AchievementAsset, DefaultAssetMap<String, AchievementAsset>> ev) -> {
                    AchievementAssetStore.getInstance().merge(AssetMergeAdapter.gate(
                            AchievementAssetStore.MOD_GATE_STORE, ev.getAssetMap(),
                            a -> GateSpec.missingMod(a.getRequires())));
                    ProgressionDefaults.republishAssetContent();
                });

        // --- Achievement generators (Pattern A) - a family of achievements from one file (one per member of a
        //     roster: each tier of a ladder), through zc-progression's GeneratorCore. Loaded AFTER the
        //     achievements, because each generated one is decoded against its Base out of the achievement files,
        //     and after the generator rows an axis may walk. The store expands them at every fold, under the files
        //     (a file of a generated id wins) and the owner's word, so the shared publish after them sees the
        //     family, and a move of their rows republishes it. ---
        AssetStoreRegistrar.registerStore(AchievementGeneratorAsset.class,
                new DefaultAssetMap<String, AchievementGeneratorAsset>(), AchievementGeneratorAsset.TYPE_ROOT,
                AchievementGeneratorAsset::getId, AchievementGeneratorAsset.CODEC,
                new Class<?>[]{AchievementAsset.class, GeneratorRowAsset.class});
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, AchievementGeneratorAsset.class,
                (LoadedAssetsEvent<String, AchievementGeneratorAsset, DefaultAssetMap<String, AchievementGeneratorAsset>> ev) -> {
                    AchievementAssetStore.getInstance().mergeGenerators(AssetMergeAdapter.layer(ev.getAssetMap()));
                    ProgressionDefaults.republishAssetContent();
                });
        AchievementAssetStore.getInstance().axisValues(CommerceCatalogs::axisValues);
        GeneratorRows.onRefold(AchievementGeneratorAsset.class, ProgressionDefaults::republishAssetContent);

        // --- Achievement categories (Pattern A) - the presentation half of the shared
        //     Listing.Category leaf: where a grouping label sits, what illustrates it, what it is
        //     called, and the order its subcategories read in. Every leaf is nullable, so a pack
        //     that only wants a different icon ships a file carrying nothing else. ---
        AssetStoreRegistrar.registerStore(AchievementCategoryAsset.class,
                new DefaultAssetMap<String, AchievementCategoryAsset>(), AchievementCategoryAsset.TYPE_ROOT,
                AchievementCategoryAsset::getId, AchievementCategoryAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, AchievementCategoryAsset.class,
                (LoadedAssetsEvent<String, AchievementCategoryAsset, DefaultAssetMap<String, AchievementCategoryAsset>> ev) ->
                        AchievementCategoryConfig.getInstance().mergePackLayer(
                                AssetMergeAdapter.layer(ev.getAssetMap())));

        // --- Quest categories (Pattern A) - the same presentation for a quest's Listing.Category:
        //     where the category sorts, what illustrates it, what it is called and its accent. Every
        //     leaf is nullable, and a category no file describes still lists. ---
        AssetStoreRegistrar.registerStore(QuestCategoryAsset.class,
                new DefaultAssetMap<String, QuestCategoryAsset>(), QuestCategoryAsset.TYPE_ROOT,
                QuestCategoryAsset::getId, QuestCategoryAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, QuestCategoryAsset.class,
                (LoadedAssetsEvent<String, QuestCategoryAsset, DefaultAssetMap<String, QuestCategoryAsset>> ev) ->
                        QuestCategoryConfig.getInstance().mergePackLayer(
                                AssetMergeAdapter.layer(ev.getAssetMap())));

        // --- Achievement milestones (Pattern A) - the points ladder: a reward for reaching a
        //     running TOTAL rather than for any one achievement. The Threshold inside a file is its
        //     identity, so two files naming one number are one rung whatever they are called. The
        //     ladder is published by the same shared publish, so a re-import republishes it too. ---
        AssetStoreRegistrar.registerStore(AchievementMilestoneAsset.class,
                new DefaultAssetMap<String, AchievementMilestoneAsset>(), AchievementMilestoneAsset.TYPE_ROOT,
                AchievementMilestoneAsset::getId, AchievementMilestoneAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, AchievementMilestoneAsset.class,
                (LoadedAssetsEvent<String, AchievementMilestoneAsset, DefaultAssetMap<String, AchievementMilestoneAsset>> ev) -> {
                    AchievementMilestoneConfig.getInstance().mergePackLayer(
                            AssetMergeAdapter.layer(ev.getAssetMap()));
                    ProgressionDefaults.republishAssetContent();
                });

        // --- Almanac pages (Pattern A) - what the Almanac shows for one seasonal event beyond what the
        //     calendar already says (its name and picture, its yearly keepsake, and the tallies it
        //     keeps; the FILE name is the calendar event id), or a standing page no season answers for
        //     ("Standing": true). Common ships one example standing page, switched off; every other page
        //     is pack JSON. A top-level Requires follows the mod gate. Owner layer
        //     mods/ziggfreedcommon/almanac.json, whose $Enabled key is the Almanac's kill switch (also
        //     read once at setup by AlmanacBootstrap). ---
        AssetStoreRegistrar.registerStore(AlmanacEntryAsset.class,
                new DefaultAssetMap<String, AlmanacEntryAsset>(), AlmanacEntryAsset.TYPE_ROOT,
                AlmanacEntryAsset::getId, AlmanacEntryAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, AlmanacEntryAsset.class,
                (LoadedAssetsEvent<String, AlmanacEntryAsset, DefaultAssetMap<String, AlmanacEntryAsset>> ev) -> {
                    AlmanacEntryConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(
                            AlmanacEntryConfig.MOD_GATE_STORE, ev.getAssetMap(), p -> GateSpec.missingMod(p.requires())));
                    AlmanacOwnerLayers.reload();
                });

        // --- Currencies (Pattern A) - one wallet per file: what backs it, what it is worth at most,
        //     and how it wears away. The merge also re-reads the server owner's own
        //     mods/ziggfreedcommon/currencies.json, which is why it runs HERE rather than at setup:
        //     an owner entry is decoded against whatever the packs already say about that id, so it
        //     has nothing to inherit from until the pack layer has landed. ---
        AssetStoreRegistrar.registerStore(CurrencyAsset.class,
                new DefaultAssetMap<String, CurrencyAsset>(), CurrencyAsset.TYPE_ROOT,
                CurrencyAsset::getId, CurrencyAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, CurrencyAsset.class,
                (LoadedAssetsEvent<String, CurrencyAsset, DefaultAssetMap<String, CurrencyAsset>> ev) -> {
                    CurrencyConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(CurrencyConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), c -> GateSpec.missingMod(c.getRequires())));
                    CommerceOwnerLayers.reloadCurrencies();
                });

        // --- Shops (Pattern A) - the storefront PAGE: what it is called, which wallets its header
        //     shows, the order its shelves read in. What is for sale is a file per offer naming it,
        //     so adding one thing to a shop never means editing the shop. Owner layer
        //     mods/ziggfreedcommon/shops.json, re-read on the same event and for the same reason. ---
        AssetStoreRegistrar.registerStore(StorefrontAsset.class,
                new DefaultAssetMap<String, StorefrontAsset>(), StorefrontAsset.TYPE_ROOT,
                StorefrontAsset::getId, StorefrontAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, StorefrontAsset.class,
                (LoadedAssetsEvent<String, StorefrontAsset, DefaultAssetMap<String, StorefrontAsset>> ev) -> {
                    ShopConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(ShopConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), s -> GateSpec.missingMod(s.getRequires())));
                    CommerceOwnerLayers.reloadShops();
                });

        // --- ShopPools (Pattern A) - one rotating shelf inside a storefront: its cadence, how it
        //     draws, the shape of one rotation, and what a reroll costs. ---
        AssetStoreRegistrar.registerStore(ShopPoolAsset.class,
                new DefaultAssetMap<String, ShopPoolAsset>(), ShopPoolAsset.TYPE_ROOT,
                ShopPoolAsset::getId, ShopPoolAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, ShopPoolAsset.class,
                (LoadedAssetsEvent<String, ShopPoolAsset, DefaultAssetMap<String, ShopPoolAsset>> ev) -> {
                    ShopPoolConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    CommerceOwnerLayers.reloadShopPools();
                });

        // --- ShopEntries (Pattern A) - one offer per file: a price in exchange for a reward, both in
        //     the library's shared vocabularies. Folding is part of the SAME listener for the reason
        //     the reward kinds are: the catalogue the purchase engine reads is built FROM the store,
        //     and a registrar that merged without rebuilding it would leave every shop showing what
        //     the last load said. ---
        AssetStoreRegistrar.registerStore(ShopEntryAsset.class,
                new DefaultAssetMap<String, ShopEntryAsset>(), ShopEntryAsset.TYPE_ROOT,
                ShopEntryAsset::getId, ShopEntryAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, ShopEntryAsset.class,
                (LoadedAssetsEvent<String, ShopEntryAsset, DefaultAssetMap<String, ShopEntryAsset>> ev) -> {
                    ShopAssetStore.getInstance().mergeEntries(AssetMergeAdapter.gate(ShopAssetStore.MOD_GATE_STORE,
                            ev.getAssetMap(), o -> GateSpec.missingMod(o.getRequires())));
                    CommerceCatalogs.refreshShops();
                });

        // --- ShopEntryGenerators (Pattern A) - "the same packet, once per skill" as one file. They
        //     are loaded AFTER the offers they inherit from, because expansion resolves each
        //     generated child against its Base out of the offer store, and after the generator
        //     rows an axis may walk. ---
        AssetStoreRegistrar.registerStore(ShopEntryGeneratorAsset.class,
                new DefaultAssetMap<String, ShopEntryGeneratorAsset>(), ShopEntryGeneratorAsset.TYPE_ROOT,
                ShopEntryGeneratorAsset::getId, ShopEntryGeneratorAsset.CODEC,
                new Class<?>[]{ShopEntryAsset.class, GeneratorRowAsset.class});
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, ShopEntryGeneratorAsset.class,
                (LoadedAssetsEvent<String, ShopEntryGeneratorAsset, DefaultAssetMap<String, ShopEntryGeneratorAsset>> ev) -> {
                    ShopAssetStore.getInstance().mergeGenerators(AssetMergeAdapter.layer(ev.getAssetMap()));
                    CommerceCatalogs.refreshShops();
                });

        // --- Boards (Pattern A) - the NOTICE a rotating set of contracts is posted on: how often the
        //     postings change, what shape one takes, and what a player has to be before they may take
        //     the heavier work. Owner layer mods/ziggfreedcommon/boards.json. ---
        AssetStoreRegistrar.registerStore(BoardAsset.class,
                new DefaultAssetMap<String, BoardAsset>(), BoardAsset.TYPE_ROOT,
                BoardAsset::getId, BoardAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, BoardAsset.class,
                (LoadedAssetsEvent<String, BoardAsset, DefaultAssetMap<String, BoardAsset>> ev) -> {
                    BoardConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(BoardConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), b -> GateSpec.missingMod(b.getRequires())));
                    CommerceOwnerLayers.reloadBoards();
                });

        // --- Bounties (Pattern A) - one contract per file, reusing the quest schema's own groups,
        //     plus the boards it may be posted on. Publishing to the shared quest runtime is part of
        //     the SAME listener for the reason the shop fold is: a bounty IS a quest only once the
        //     runtime has heard of it, and a board can draw a contract it cannot accept until then.
        //     Published as this library's own layer under its own SLICE (CommerceCatalogs.
        //     CONTRACTS_SLICE), so a consumer's outranks it exactly as every other library default
        //     does, and its own reload replaces only the contracts rather than the shared quest
        //     store's own fold, which publishes the same owner's default slice. ---
        AssetStoreRegistrar.registerStore(BountyAsset.class,
                new DefaultAssetMap<String, BountyAsset>(), BountyAsset.TYPE_ROOT,
                BountyAsset::getId, BountyAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, BountyAsset.class,
                (LoadedAssetsEvent<String, BountyAsset, DefaultAssetMap<String, BountyAsset>> ev) -> {
                    BoardAssetStore.getInstance().merge(AssetMergeAdapter.gate(BoardAssetStore.MOD_GATE_STORE,
                            ev.getAssetMap(), b -> GateSpec.missingMod(b.getRequires())));
                    BountyOwnerLayer.reload();
                    CommerceCatalogs.publishBounties();
                });

        // --- Encounter bindings (Pattern A) - what the server owes for a native encounter script it
        //     does not describe: credit rules, health scale, loot, feedback moments, a map marker. The
        //     fight itself is the engine's own Server/EncounterManager script. Owner layer
        //     mods/ziggfreedcommon/encounters.json, re-read on the same event and for the same reason
        //     the commerce owner files are. ---
        AssetStoreRegistrar.registerStore(EncounterBindingAsset.class,
                new DefaultAssetMap<String, EncounterBindingAsset>(), EncounterBindingAsset.TYPE_ROOT,
                EncounterBindingAsset::getId, EncounterBindingAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, EncounterBindingAsset.class,
                (LoadedAssetsEvent<String, EncounterBindingAsset, DefaultAssetMap<String, EncounterBindingAsset>> ev) -> {
                    EncounterBindingConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    EncounterOwnerLayers.reloadBindings();
                });

        // --- Encounter participation rules (Pattern A) - how credit for a fight is shared out, matched
        //     per subject mob id and per world; the library ships the match-all default. Owner layer
        //     mods/ziggfreedcommon/encounter-participation.json. ---
        AssetStoreRegistrar.registerStore(EncounterParticipationAsset.class,
                new DefaultAssetMap<String, EncounterParticipationAsset>(), EncounterParticipationAsset.TYPE_ROOT,
                EncounterParticipationAsset::getId, EncounterParticipationAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, EncounterParticipationAsset.class,
                (LoadedAssetsEvent<String, EncounterParticipationAsset, DefaultAssetMap<String, EncounterParticipationAsset>> ev) -> {
                    EncounterParticipationConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    EncounterOwnerLayers.reloadParticipation();
                });

        // --- Encounter rules (Pattern A) - a creature whose kill counts as a boss fight, matched by
        //     its exact NPC role id; the library ships the rows for the engine's own bar-less fights.
        //     Owner layer mods/ziggfreedcommon/encounter-rules.json. ---
        AssetStoreRegistrar.registerStore(EncounterRuleAsset.class,
                new DefaultAssetMap<String, EncounterRuleAsset>(), EncounterRuleAsset.TYPE_ROOT,
                EncounterRuleAsset::getId, EncounterRuleAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, EncounterRuleAsset.class,
                (LoadedAssetsEvent<String, EncounterRuleAsset, DefaultAssetMap<String, EncounterRuleAsset>> ev) -> {
                    EncounterRuleConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    EncounterOwnerLayers.reloadRules();
                });

        // --- Gear sets (Pattern A) - one SET per file: its members, and the tiers of stat
        //     modifiers and the look each conjunction of worn / held / offhand minimums pays. The
        //     engine hangs on the equip bridge, so nothing here ticks. No loadsAfter: a set names
        //     items, stat channels and effects by id and resolves them at recompute, never at load.
        //     Owner layer mods/ziggfreedcommon/gear-sets.json, re-read on this same event for the
        //     usual reason; the derived item-to-sets index is dropped and every online player is
        //     run through the bridge again, so a reload lands on whoever is wearing the set now. ---
        AssetStoreRegistrar.registerStore(GearSetAsset.class,
                new DefaultAssetMap<String, GearSetAsset>(), GearSetAsset.TYPE_ROOT,
                GearSetAsset::getId, GearSetAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, GearSetAsset.class,
                (LoadedAssetsEvent<String, GearSetAsset, DefaultAssetMap<String, GearSetAsset>> ev) -> {
                    GearSetConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(GearSetConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), s -> GateSpec.missingMod(s.requires())));
                    GearSetOwnerLayers.reload();
                    GearSets.onContentChanged();
                });

        // --- Use gates (Pattern A) - one gate per file: the Held, Worn, Block and Mob name patterns it is
        //     about, the Group its patterns compete in, and the Requires a player must meet to break, hit or
        //     wear what it names. The library ships none. Like every store whose files carry a Requires, it
        //     folds through the reporting mod gate. Owner layer mods/ziggfreedcommon/use-gates.json, re-read on
        //     this same event; the config drops its derived index on every merge. ---
        AssetStoreRegistrar.registerStore(UseGateAsset.class,
                new DefaultAssetMap<String, UseGateAsset>(), UseGateAsset.TYPE_ROOT,
                UseGateAsset::getId, UseGateAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, UseGateAsset.class,
                (LoadedAssetsEvent<String, UseGateAsset, DefaultAssetMap<String, UseGateAsset>> ev) -> {
                    UseGateConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(UseGateConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), g -> GateSpec.missingMod(g.requires())));
                    UseGateOwnerLayers.reload();
                });
        // The ZigLevel item tag (zc-entity's ItemLevelTags) reads the ENGINE's item store, never one of ours: an
        // item load or removal marks it, and the next ask reads the tags again from the engine's own tag index.
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, Item.class,
                (LoadedAssetsEvent<String, Item, DefaultAssetMap<String, Item>> ev) -> ItemLevelTags.markDirty());
        plugin.getEventRegistry().register(RemovedAssetsEvent.class, Item.class,
                (RemovedAssetsEvent<String, Item, DefaultAssetMap<String, Item>> ev) -> ItemLevelTags.markDirty());
        // A block family is matched on its blocks' item tags, so an item load or removal re-reads them too.
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, Item.class,
                (LoadedAssetsEvent<String, Item, DefaultAssetMap<String, Item>> ev) ->
                        BlockFamilyConfig.getInstance().itemsChanged());
        plugin.getEventRegistry().register(RemovedAssetsEvent.class, Item.class,
                (RemovedAssetsEvent<String, Item, DefaultAssetMap<String, Item>> ev) ->
                        BlockFamilyConfig.getInstance().itemsChanged());

        // --- Calendar events (Pattern A) - one event that comes round every year per file: its
        //     window (Start and End month-days, both in), the year it first ran, the zone its days are
        //     counted in, what it is called and what the herald says. Owner file
        //     mods/ziggfreedcommon/calendar.json ($Enabled switches every event off; an entry retunes or
        //     switches off one), re-read on this same event: CalendarContent folds both layers under the
        //     calendar's lock and asks the calendar to look again. ---
        AssetStoreRegistrar.registerStore(CalendarEventAsset.class,
                new DefaultAssetMap<String, CalendarEventAsset>(), CalendarEventAsset.TYPE_ROOT,
                CalendarEventAsset::getId, CalendarEventAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, CalendarEventAsset.class,
                (LoadedAssetsEvent<String, CalendarEventAsset, DefaultAssetMap<String, CalendarEventAsset>> ev) -> {
                    CalendarContent.reloadEvents(AssetMergeAdapter.layer(ev.getAssetMap()));
                    // A calendar load or reload moves which yearly achievement copies exist (and a
                    // publish that ran before the calendar loaded minted none), so re-mint them.
                    ProgressionDefaults.republishAssetContent();
                });

        // --- Calendar spawns (Pattern A) - a native world-spawn rule an event writes while it runs and
        //     retires to zero weight when no running event owns it. No owner file. ---
        AssetStoreRegistrar.registerStore(CalendarSpawnAsset.class,
                new DefaultAssetMap<String, CalendarSpawnAsset>(), CalendarSpawnAsset.TYPE_ROOT,
                CalendarSpawnAsset::getId, CalendarSpawnAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, CalendarSpawnAsset.class,
                (LoadedAssetsEvent<String, CalendarSpawnAsset, DefaultAssetMap<String, CalendarSpawnAsset>> ev) ->
                        CalendarContent.reloadSpawns(AssetMergeAdapter.layer(ev.getAssetMap())));

        // --- Titles (Pattern A) - one TITLE per file: whether it is on offer, what it is called and
        //     where it sorts in the picker. A player earns one through the Title reward kind or
        //     /zigtitle grant and chooses which one shows. Owner layer mods/ziggfreedcommon/titles.json,
        //     re-read on this same event for the usual reason. ---
        AssetStoreRegistrar.registerStore(TitleAsset.class,
                new DefaultAssetMap<String, TitleAsset>(), TitleAsset.TYPE_ROOT,
                TitleAsset::getId, TitleAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, TitleAsset.class,
                (LoadedAssetsEvent<String, TitleAsset, DefaultAssetMap<String, TitleAsset>> ev) -> {
                    TitleConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    TitleOwnerLayers.reload();
                });

        // --- Title generators (Pattern A) - a family of titles from one file (one per member of a roster: each
        //     tier of a ladder), through zc-progression's GeneratorCore. Loaded AFTER the titles, because each
        //     generated title is decoded against its Base (a skeleton title) out of the title files, and after
        //     the generator rows an axis may walk; the generated titles fold under the files (a file of a
        //     generated id wins), then the owner file is re-read over both. ---
        AssetStoreRegistrar.registerStore(TitleGeneratorAsset.class,
                new DefaultAssetMap<String, TitleGeneratorAsset>(), TitleGeneratorAsset.TYPE_ROOT,
                TitleGeneratorAsset::getId, TitleGeneratorAsset.CODEC,
                new Class<?>[]{TitleAsset.class, GeneratorRowAsset.class});
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, TitleGeneratorAsset.class,
                (LoadedAssetsEvent<String, TitleGeneratorAsset, DefaultAssetMap<String, TitleGeneratorAsset>> ev) -> {
                    TitleConfig.getInstance().mergeGenerators(AssetMergeAdapter.layer(ev.getAssetMap()));
                    TitleOwnerLayers.reload();
                });
        TitleConfig.getInstance().axisValues(CommerceCatalogs::axisValues);
        GeneratorRows.onRefold(TitleGeneratorAsset.class, () -> {
            TitleConfig.getInstance().refoldGenerators();
            TitleOwnerLayers.reload();
        });
        // --- Marks (Pattern A) - one MARK per file: the short sign a player shows after their name above their
        //     head, in menus and in chat, its look per surface, its name for the picker, where it sorts, whether
        //     it is on offer. A player gets one through the Mark reward kind or /zigmark grant and chooses which
        //     one shows in the title picker. Like every store whose files carry a Requires, it folds through the
        //     reporting mod gate. Owner layer mods/ziggfreedcommon/marks.json (its $Show switches say where marks
        //     show), re-read on this same event for the usual reason. ---
        AssetStoreRegistrar.registerStore(MarkAsset.class,
                new DefaultAssetMap<String, MarkAsset>(), MarkAsset.TYPE_ROOT,
                MarkAsset::getId, MarkAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, MarkAsset.class,
                (LoadedAssetsEvent<String, MarkAsset, DefaultAssetMap<String, MarkAsset>> ev) -> {
                    MarkConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(MarkConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), m -> GateSpec.missingMod(m.requires())));
                    MarkOwnerLayers.reload();
                });
        // --- Looks (Pattern A) - one LOOK per file: how everyone around a player sees them, owned for good and
        //     worn one at a time, nothing to do with a title. The file holds only its name, where it sorts, whether
        //     it is on offer and its Requires; what it draws is a HeldEffects file gated on the
        //     ziggfreedcommon:look_worn factor. A player gets one through the Look reward kind or /ziglook grant and
        //     wears it from the title picker. Folds through the reporting mod gate like every store whose files
        //     carry a Requires. Owner layer mods/ziggfreedcommon/looks.json ($AutoWear says whether a new look is
        //     worn at once), re-read on this same event for the usual reason. ---
        AssetStoreRegistrar.registerStore(LookAsset.class,
                new DefaultAssetMap<String, LookAsset>(), LookAsset.TYPE_ROOT,
                LookAsset::getId, LookAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, LookAsset.class,
                (LoadedAssetsEvent<String, LookAsset, DefaultAssetMap<String, LookAsset>> ev) -> {
                    LookConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(LookConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), l -> GateSpec.missingMod(l.requires())));
                    LookOwnerLayers.reload();
                });

        // --- Reputations (Pattern A) - zc's companion to a native ReputationGroup of the same id (the
        //     file name, any case): what it is called, its picture, the stat gear moves it by, its cap,
        //     its rank names, its kill standing and the payout past the top rank. The library ships none.
        //     Owner file mods/ziggfreedcommon/reputation.json ($Enabled switches the module off; an entry
        //     retunes or switches off one), re-read on this same event for the usual reason. Each fold builds
        //     the reputations' tracks and curves again (zc-reputation's ReputationTracks; it also runs at boot,
        //     once the native groups and ranks are in). Loads after the native groups (when the game's reputation
        //     plugin runs) and before the items and effects, in every pack: each native group gets its own gain stat
        //     (TrackGain_<Id>, zc-track's TrackGainStatTypes, made as the groups load), which a pack's gear and meals
        //     name as they decode. ---
        AssetStoreRegistrar.registerStore(ReputationAsset.class,
                new DefaultAssetMap<String, ReputationAsset>(), ReputationAsset.TYPE_ROOT,
                ReputationAsset::getId, ReputationAsset.CODEC, AssetStoreRegistrar.ifRegistered(ReputationGroup.class),
                new Class<?>[]{Item.class, EntityEffect.class});
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, ReputationAsset.class,
                (LoadedAssetsEvent<String, ReputationAsset, DefaultAssetMap<String, ReputationAsset>> ev) -> {
                    ReputationConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    ReputationOwnerLayers.reload();
                    ReputationTracks.refresh();
                });

        // --- Track curves (Pattern A) - one level curve per file, which tracks share by id: its pieces, what lies
        //     past the top, its tier names. The library ships Skill_Hybrid (and the sample track's curve). Owner
        //     file mods/ziggfreedcommon/track-curves.json, re-read on this same event; every fold drops the
        //     tabulated curves (TrackCurveConfig). ---
        AssetStoreRegistrar.registerStore(TrackCurveAsset.class,
                new DefaultAssetMap<String, TrackCurveAsset>(), TrackCurveAsset.TYPE_ROOT,
                TrackCurveAsset::getId, TrackCurveAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, TrackCurveAsset.class,
                (LoadedAssetsEvent<String, TrackCurveAsset, DefaultAssetMap<String, TrackCurveAsset>> ev) -> {
                    TrackCurveConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    TrackCurveOwnerLayers.reload();
                });

        // --- Track categories (Pattern A) - one category tracks file under per file: the shared category leaves
        //     and the prestige build its tracks default to. The library ships Combat, Gathering and Crafting. No
        //     owner file. ---
        AssetStoreRegistrar.registerStore(TrackCategoryAsset.class,
                new DefaultAssetMap<String, TrackCategoryAsset>(), TrackCategoryAsset.TYPE_ROOT,
                TrackCategoryAsset::getId, TrackCategoryAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, TrackCategoryAsset.class,
                (LoadedAssetsEvent<String, TrackCategoryAsset, DefaultAssetMap<String, TrackCategoryAsset>> ev) ->
                        TrackCategoryConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap())));

        // --- Tracks (Pattern A, gated) - one track per file: its name, category, curve, cap, mirror stat,
        //     prestige setting and unlock rows. A file may gate on a mod through its top-level Requires. The
        //     library ships one sample track, switched off. Owner file mods/ziggfreedcommon/tracks.json, re-read
        //     on this same event, which then counts the unlock rows the mod gate leaves out. No loadsAfter: a
        //     track names its curve and category by id and resolves them at read time. Loads before the items and
        //     effects in every pack: each track's fold makes its own gain stat (TrackGain_<Track>, zc-track's
        //     TrackGainStatTypes), which a pack's gear and meals name as they decode. ---
        AssetStoreRegistrar.registerStore(TrackAsset.class,
                new DefaultAssetMap<String, TrackAsset>(), TrackAsset.TYPE_ROOT,
                TrackAsset::getId, TrackAsset.CODEC, null, new Class<?>[]{Item.class, EntityEffect.class});
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, TrackAsset.class,
                (LoadedAssetsEvent<String, TrackAsset, DefaultAssetMap<String, TrackAsset>> ev) -> {
                    TrackConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(TrackConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), t -> GateSpec.missingMod(t.requires())));
                    TrackOwnerLayers.reload();
                });

        // --- Track sources (Pattern A, gated) - what a moment pays onto a track: a track id, a When (an objective
        //     kind, a target pattern, a qualifier) and Rows by name pattern, any pack adding rows to anyone's
        //     track. A file may gate on a mod through its top-level Requires. The library ships none. Owner file
        //     mods/ziggfreedcommon/track-sources.json, re-read on this same event. No loadsAfter: a source names
        //     its track by id and the index folds at first ask. ---
        AssetStoreRegistrar.registerStore(TrackSourceAsset.class,
                new DefaultAssetMap<String, TrackSourceAsset>(), TrackSourceAsset.TYPE_ROOT,
                TrackSourceAsset::getId, TrackSourceAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, TrackSourceAsset.class,
                (LoadedAssetsEvent<String, TrackSourceAsset, DefaultAssetMap<String, TrackSourceAsset>> ev) -> {
                    TrackSourceConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(
                            TrackSourceConfig.MOD_GATE_STORE, ev.getAssetMap(), s -> GateSpec.missingMod(s.requires())));
                    TrackSourceOwnerLayers.reload();
                });

        // --- Track source generators (Pattern A) - a family of track sources from one file (one per member of a
        //     roster: each school's hits, each healer's heals), through zc-progression's GeneratorCore. Loaded
        //     AFTER the sources, because each generated source is decoded against its Base out of the source store
        //     (and after the generator rows an axis may walk); the generated sources fold under the hand-written
        //     ones (a file of a generated id wins), then the owner file is re-read over both. ---
        AssetStoreRegistrar.registerStore(TrackSourceGeneratorAsset.class,
                new DefaultAssetMap<String, TrackSourceGeneratorAsset>(), TrackSourceGeneratorAsset.TYPE_ROOT,
                TrackSourceGeneratorAsset::getId, TrackSourceGeneratorAsset.CODEC,
                new Class<?>[]{TrackSourceAsset.class, GeneratorRowAsset.class});
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, TrackSourceGeneratorAsset.class,
                (LoadedAssetsEvent<String, TrackSourceGeneratorAsset, DefaultAssetMap<String, TrackSourceGeneratorAsset>> ev) -> {
                    TrackSourceConfig.getInstance().mergeGenerators(AssetMergeAdapter.layer(ev.getAssetMap()));
                    TrackSourceOwnerLayers.reload();
                });

        // --- Diminishing keys (Pattern A) - what a track source's Diminish.Key counts its moments per: the
        //     target, the qualifier, the victim, the station, a cell of the world, any mix. The library ships
        //     Cell16, Position, Target, Station and Victim. Owner file mods/ziggfreedcommon/diminish-keys.json,
        //     re-read on this same event. A source names its key by id, read at each moment. ---
        AssetStoreRegistrar.registerStore(DiminishKeyAsset.class,
                new DefaultAssetMap<String, DiminishKeyAsset>(), DiminishKeyAsset.TYPE_ROOT,
                DiminishKeyAsset::getId, DiminishKeyAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, DiminishKeyAsset.class,
                (LoadedAssetsEvent<String, DiminishKeyAsset, DefaultAssetMap<String, DiminishKeyAsset>> ev) -> {
                    DiminishKeyConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    DiminishKeyConfig.reloadOwnerLayer();
                });

        // --- Pack floors (Pattern A) - the oldest version of a companion pack a mod works with, one file
        //     per pack it outgrew; a pack below its floor is left out as the server starts (PackFloors,
        //     which reads these same files from every pack before any loads). This fold keeps the Pack
        //     Floors screen on what the files say now. Owner file mods/ziggfreedcommon/pack-floors.json,
        //     re-read on this same event. ---
        AssetStoreRegistrar.registerStore(PackFloorAsset.class,
                new DefaultAssetMap<String, PackFloorAsset>(), PackFloorAsset.TYPE_ROOT,
                PackFloorAsset::getId, PackFloorAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, PackFloorAsset.class,
                (LoadedAssetsEvent<String, PackFloorAsset, DefaultAssetMap<String, PackFloorAsset>> ev) -> {
                    PackFloorConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    PackFloorConfig.reloadOwnerLayer();
                });

        // --- XP prices (Pattern A) - the one price table a reward priced in minutes of play reads: each row's
        //     minutes, and the level they are priced at. The library ships the common rows (quests, board jobs,
        //     dungeon clears, achievements). Owner file mods/ziggfreedcommon/track-prices.json, re-read on this
        //     same event. A reward names its row by id, read when it is earned. ---
        AssetStoreRegistrar.registerStore(TrackPriceAsset.class,
                new DefaultAssetMap<String, TrackPriceAsset>(), TrackPriceAsset.TYPE_ROOT,
                TrackPriceAsset::getId, TrackPriceAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, TrackPriceAsset.class,
                (LoadedAssetsEvent<String, TrackPriceAsset, DefaultAssetMap<String, TrackPriceAsset>> ev) -> {
                    TrackPriceConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    TrackPriceOwnerLayers.reload();
                });

        // --- Track settings (Pattern A) - the server's one word on how every track's gains are paid (when a
        //     player counts as idle). The library ships Default.json. Owner file
        //     mods/ziggfreedcommon/track-settings.json, re-read on this same event; every merge builds the gain
        //     plans again. ---
        AssetStoreRegistrar.registerStore(TrackSettingsAsset.class,
                new DefaultAssetMap<String, TrackSettingsAsset>(), TrackSettingsAsset.TYPE_ROOT,
                TrackSettingsAsset::getId, TrackSettingsAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, TrackSettingsAsset.class,
                (LoadedAssetsEvent<String, TrackSettingsAsset, DefaultAssetMap<String, TrackSettingsAsset>> ev) -> {
                    TrackSettingsAsset.Config.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    TrackSettingsAsset.Config.reloadOwnerLayer();
                });

        // --- Track world rules (Pattern A) - track rules for the worlds a pattern names (Where), for what a
        //     world's own gameplay config (Plugin.ZigTrackRules, the native home, which wins where both apply)
        //     cannot say. The library ships none. Owner file mods/ziggfreedcommon/track-world-rules.json, re-read
        //     on this same event. ---
        AssetStoreRegistrar.registerStore(TrackWorldRuleAsset.class,
                new DefaultAssetMap<String, TrackWorldRuleAsset>(), TrackWorldRuleAsset.TYPE_ROOT,
                TrackWorldRuleAsset::getId, TrackWorldRuleAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, TrackWorldRuleAsset.class,
                (LoadedAssetsEvent<String, TrackWorldRuleAsset, DefaultAssetMap<String, TrackWorldRuleAsset>> ev) -> {
                    TrackWorldRuleConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    TrackWorldRuleConfig.reloadOwnerLayer();
                });

        // --- PvP rules (Pattern A) - what a kill between players counts for in the worlds a Where names (assists,
        //     what credits nothing, the repeat guard, bounties), for what a world's own gameplay config
        //     (Plugin.ZigPvp, the native home, which wins where both apply) cannot say; a pack adds a PvP mode by
        //     one file. The library ships Default (every world). Owner file mods/ziggfreedcommon/pvp-rules.json,
        //     re-read on this same event. ---
        AssetStoreRegistrar.registerStore(PvpRuleAsset.class,
                new DefaultAssetMap<String, PvpRuleAsset>(), PvpRuleAsset.TYPE_ROOT,
                PvpRuleAsset::getId, PvpRuleAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, PvpRuleAsset.class,
                (LoadedAssetsEvent<String, PvpRuleAsset, DefaultAssetMap<String, PvpRuleAsset>> ev) -> {
                    PvpRuleConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    PvpRuleConfig.reloadOwner();
                });

        // --- Track picks (Pattern A, gated) - one pick per file, the one shape every choice, Mastery node, trainer
        //     offer and prestige perk is: its track, its choice groups or its cost and repeat, its Requires,
        //     prerequisites, spend cap, Where and grants. A file may gate on a mod through its top-level Requires.
        //     The library ships the sample track's one pick. Owner file mods/ziggfreedcommon/track-picks.json,
        //     re-read on this same event. No loadsAfter: a pick names its track and options by id and the
        //     picks fold at first ask. ---
        AssetStoreRegistrar.registerStore(TrackPickAsset.class,
                new DefaultAssetMap<String, TrackPickAsset>(), TrackPickAsset.TYPE_ROOT,
                TrackPickAsset::getId, TrackPickAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, TrackPickAsset.class,
                (LoadedAssetsEvent<String, TrackPickAsset, DefaultAssetMap<String, TrackPickAsset>> ev) -> {
                    TrackPickConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(
                            TrackPickConfig.MOD_GATE_STORE, ev.getAssetMap(), p -> GateSpec.missingMod(p.requires())));
                    TrackPickOwnerLayers.reload();
                });

        // --- Track pick generators (Pattern A) - a family of picks from one file (the node every tree repeats, a
        //     branch's single-stat rows), through zc-progression's GeneratorCore. Loaded AFTER the picks, because
        //     each generated pick is decoded against its Base out of the pick store (and after the generator rows an
        //     axis may walk); the generated picks fold under the hand-written ones (a file of a generated id wins),
        //     then the owner file is re-read over both. ---
        AssetStoreRegistrar.registerStore(TrackPickGeneratorAsset.class,
                new DefaultAssetMap<String, TrackPickGeneratorAsset>(), TrackPickGeneratorAsset.TYPE_ROOT,
                TrackPickGeneratorAsset::getId, TrackPickGeneratorAsset.CODEC,
                new Class<?>[]{TrackPickAsset.class, GeneratorRowAsset.class});
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, TrackPickGeneratorAsset.class,
                (LoadedAssetsEvent<String, TrackPickGeneratorAsset, DefaultAssetMap<String, TrackPickGeneratorAsset>> ev) -> {
                    TrackPickConfig.getInstance().mergeGenerators(AssetMergeAdapter.layer(ev.getAssetMap()));
                    TrackPickOwnerLayers.reload();
                });

        // --- Track pick options (Pattern A) - one option a choice may offer per file, shared by every pick naming
        //     it: its name, the levels it is offered at and its grants as a template the naming pick's Vars fill.
        //     The library ships the sample pick's three. Owner file mods/ziggfreedcommon/track-pick-options.json,
        //     re-read on this same event. ---
        AssetStoreRegistrar.registerStore(PickOptionAsset.class,
                new DefaultAssetMap<String, PickOptionAsset>(), PickOptionAsset.TYPE_ROOT,
                PickOptionAsset::getId, PickOptionAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, PickOptionAsset.class,
                (LoadedAssetsEvent<String, PickOptionAsset, DefaultAssetMap<String, PickOptionAsset>> ev) -> {
                    PickOptionConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    TrackPickOwnerLayers.reloadOptions();
                });

        // --- Track stances (Pattern A) - one stance per file: picks owned for good that count only while their face
        //     is held in one of its slots: the slot rows, the per-kind caps and what holding a face adds, the hold
        //     and release fees, Where, and the budget. The library ships none. Owner file
        //     mods/ziggfreedcommon/track-stances.json, re-read on this same event. No loadsAfter: a stance names its
        //     slot keys by pick id and the picks name their stance, each read live. ---
        AssetStoreRegistrar.registerStore(TrackStanceAsset.class,
                new DefaultAssetMap<String, TrackStanceAsset>(), TrackStanceAsset.TYPE_ROOT,
                TrackStanceAsset::getId, TrackStanceAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, TrackStanceAsset.class,
                (LoadedAssetsEvent<String, TrackStanceAsset, DefaultAssetMap<String, TrackStanceAsset>> ev) -> {
                    TrackStanceConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    TrackStanceConfig.reloadOwnerLayer();
                });

        // --- Track pick respecs (Pattern A) - one respec of a kind of pick per file: the kind it clears on every
        //     track (ResetsAs), the picks it keeps, the share of each wallet it gives back, its fee and Where. The
        //     library ships one sample, switched off. Owner file mods/ziggfreedcommon/track-pick-respecs.json, re-read
        //     on this same event. No loadsAfter: a respec names picks by pattern and is read when it is bought. ---
        AssetStoreRegistrar.registerStore(TrackPickRespecAsset.class,
                new DefaultAssetMap<String, TrackPickRespecAsset>(), TrackPickRespecAsset.TYPE_ROOT,
                TrackPickRespecAsset::getId, TrackPickRespecAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, TrackPickRespecAsset.class,
                (LoadedAssetsEvent<String, TrackPickRespecAsset, DefaultAssetMap<String, TrackPickRespecAsset>> ev) -> {
                    TrackPickRespecConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    TrackPickRespecConfig.reloadOwnerLayer();
                });

        // --- Fusions (Pattern A) - one authored fusion per file: two abilities fused into one on one button in a
        //     fusion slot (each prestige rank opens one), their cast order, the wait before the second, the fused
        //     effects, the cost and cooldown shares over the larger part, and the Requires a pair opens at. The
        //     library ships one sample, switched off. Owner file mods/ziggfreedcommon/fusions.json, re-read on this
        //     same event. No loadsAfter: a fusion names its parts by the owning mod's ids, read when it is fused. ---
        AssetStoreRegistrar.registerStore(FusionAsset.class,
                new DefaultAssetMap<String, FusionAsset>(), FusionAsset.TYPE_ROOT,
                FusionAsset::getId, FusionAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, FusionAsset.class,
                (LoadedAssetsEvent<String, FusionAsset, DefaultAssetMap<String, FusionAsset>> ev) -> {
                    FusionConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    FusionConfig.reloadOwnerLayer();
                });

        // --- Boosts (Pattern A, gated) - one boost per file: the tracks it lifts (by id, by category, or All),
        //     its percent, whose it is, how long a start runs or that it stands, how it stacks with itself, its
        //     tile and its season. A file may gate on a mod through its top-level Requires. The library ships
        //     none. Owner file mods/ziggfreedcommon/boosts.json, re-read on this same event. No loadsAfter: a
        //     boost names its tracks and categories by id and matches them at compile time. ---
        AssetStoreRegistrar.registerStore(BoostAsset.class,
                new DefaultAssetMap<String, BoostAsset>(), BoostAsset.TYPE_ROOT,
                BoostAsset::getId, BoostAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, BoostAsset.class,
                (LoadedAssetsEvent<String, BoostAsset, DefaultAssetMap<String, BoostAsset>> ev) -> {
                    BoostConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(BoostConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), b -> GateSpec.missingMod(b.requires())));
                    BoostOwnerLayers.reload();
                });

        // --- Boost settings (Pattern A) - the server's one word on how boosts add up and how many may run:
        //     the summed cap (+200% unless written), HighestOnly, and the personal and server limits. The library
        //     ships Default.json. Owner file mods/ziggfreedcommon/boost-settings.json, re-read on this same
        //     event. ---
        AssetStoreRegistrar.registerStore(BoostSettingsAsset.class,
                new DefaultAssetMap<String, BoostSettingsAsset>(), BoostSettingsAsset.TYPE_ROOT,
                BoostSettingsAsset::getId, BoostSettingsAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, BoostSettingsAsset.class,
                (LoadedAssetsEvent<String, BoostSettingsAsset, DefaultAssetMap<String, BoostSettingsAsset>> ev) -> {
                    BoostSettingsConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    BoostOwnerLayers.reloadSettings();
                });

        // --- Player power (Pattern A) - how the library reads a player's power while no mod fills the player power
        //     seam: a base, the keyed inputs (factor readings with weights) and the scale it is held on. The library
        //     ships Default.json (worn gear). Owner file mods/ziggfreedcommon/player-power.json, re-read on this same
        //     event. ---
        AssetStoreRegistrar.registerStore(PlayerPowerAsset.class,
                new DefaultAssetMap<String, PlayerPowerAsset>(), PlayerPowerAsset.TYPE_ROOT,
                PlayerPowerAsset::getId, PlayerPowerAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, PlayerPowerAsset.class,
                (LoadedAssetsEvent<String, PlayerPowerAsset, DefaultAssetMap<String, PlayerPowerAsset>> ev) -> {
                    PlayerPowerConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    PlayerPowerConfig.reloadOwner();
                });

        // --- Progression settings (Pattern A) - the server's one word on the shared quest engine: how many quests a
        //     player may carry at once (Quests.MaxActive, 0 for no limit), read live by the engine. The library ships
        //     Default.json. Owner file mods/ziggfreedcommon/progression.json, re-read on this same event. ---
        AssetStoreRegistrar.registerStore(ProgressionSettingsAsset.class,
                new DefaultAssetMap<String, ProgressionSettingsAsset>(), ProgressionSettingsAsset.TYPE_ROOT,
                ProgressionSettingsAsset::getId, ProgressionSettingsAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, ProgressionSettingsAsset.class,
                (LoadedAssetsEvent<String, ProgressionSettingsAsset, DefaultAssetMap<String, ProgressionSettingsAsset>> ev) -> {
                    ProgressionSettingsConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    ProgressionSettingsOwnerLayers.reload();
                });

        // --- Weak spot settings (Pattern A) - the server's one word on where a hit is a weak spot: the head box
        //     and its margin, the backstab arc, the vanilla effects that open a window (an effect of a mod's own
        //     carries the ZigWeakSpot tag in its own file instead) and the combat text. The library ships
        //     Default.json. Owner file mods/ziggfreedcommon/weak-spots.json, re-read on this same event. ---
        AssetStoreRegistrar.registerStore(WeakSpotSettingsAsset.class,
                new DefaultAssetMap<String, WeakSpotSettingsAsset>(), WeakSpotSettingsAsset.TYPE_ROOT,
                WeakSpotSettingsAsset::getId, WeakSpotSettingsAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, WeakSpotSettingsAsset.class,
                (LoadedAssetsEvent<String, WeakSpotSettingsAsset, DefaultAssetMap<String, WeakSpotSettingsAsset>> ev) -> {
                    WeakSpotSettingsConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    WeakSpotSettingsConfig.reloadOwner();
                });

        // --- Owner forms (Pattern A, gated) - one in-game editor for one owner file per file: the file it edits (by
        //     the id the mod reading it registered), the entry, its settings in headed sections with their kinds,
        //     words, bounds and choices, and its tile on the owner menu. A file may gate on a mod through its
        //     top-level Requires. The track module ships the boost settings form. Owner file
        //     mods/ziggfreedcommon/owner-forms.json, re-read on this same event. No loadsAfter: a form names its file by
        //     id and reads it at open. ---
        AssetStoreRegistrar.registerStore(OwnerFormAsset.class,
                new DefaultAssetMap<String, OwnerFormAsset>(), OwnerFormAsset.TYPE_ROOT,
                OwnerFormAsset::getId, OwnerFormAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, OwnerFormAsset.class,
                (LoadedAssetsEvent<String, OwnerFormAsset, DefaultAssetMap<String, OwnerFormAsset>> ev) -> {
                    OwnerFormConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(OwnerFormConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), f -> GateSpec.missingMod(f.requires())));
                    OwnerFormOwnerLayers.reload();
                });

        // --- Effect families (Pattern A) - one family of effects a conditional stat or an effect stat names as one
        //     (Burning, Slowed, Hindered) per file: the game's own effects it lists and the families it includes;
        //     a mod's own effect joins through its ZigEffectFamily tag in its own file. The library ships its
        //     families. Owner file mods/ziggfreedcommon/effect-families.json, re-read on this same event. ---
        AssetStoreRegistrar.registerStore(EffectFamilyAsset.class,
                new DefaultAssetMap<String, EffectFamilyAsset>(), EffectFamilyAsset.TYPE_ROOT,
                EffectFamilyAsset::getId, EffectFamilyAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, EffectFamilyAsset.class,
                (LoadedAssetsEvent<String, EffectFamilyAsset, DefaultAssetMap<String, EffectFamilyAsset>> ev) -> {
                    EffectFamilyConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    EffectFamilyConfig.reloadOwner();
                });

        // --- Kinds of control (Pattern A) - one kind of crowd control per file (Stun, Hold, Slow, a pack's own):
        //     how every control of it lands on a foe (stopped by immunity, shorter on repeat, building immunity, its
        //     longest hold) and what a boss or an elite takes of it. The library ships its twelve. Owner file
        //     mods/ziggfreedcommon/control-kinds.json, re-read on this same event. ---
        AssetStoreRegistrar.registerStore(ControlKindAsset.class,
                new DefaultAssetMap<String, ControlKindAsset>(), ControlKindAsset.TYPE_ROOT,
                ControlKindAsset::getId, ControlKindAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, ControlKindAsset.class,
                (LoadedAssetsEvent<String, ControlKindAsset, DefaultAssetMap<String, ControlKindAsset>> ev) -> {
                    ControlKindConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    ControlKindConfig.reloadOwner();
                });

        // --- Crowd control settings (Pattern A) - the server's one word on crowd control as a whole: the Immunity a
        //     landing of a kind that ramps adds, and what a fixed control skips. The library ships Default.json.
        //     Owner file mods/ziggfreedcommon/control-settings.json, re-read on this same event. ---
        AssetStoreRegistrar.registerStore(ControlSettingsAsset.class,
                new DefaultAssetMap<String, ControlSettingsAsset>(), ControlSettingsAsset.TYPE_ROOT,
                ControlSettingsAsset::getId, ControlSettingsAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, ControlSettingsAsset.class,
                (LoadedAssetsEvent<String, ControlSettingsAsset, DefaultAssetMap<String, ControlSettingsAsset>> ev) -> {
                    ControlSettingsConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    ControlSettingsConfig.reloadOwner();
                });

        // --- Conditional stats (Pattern A) - what makes one native entity stat a conditional one (R757): the
        //     conditions asked of its holder, its target and the hit, and what it pays into (a damage percent, a
        //     healing percent, a fold onto other stats). The library ships its own families' files; a consumer
        //     ships its own. Owner file mods/ziggfreedcommon/conditional-stats.json, re-read on this same event;
        //     every merge rebuilds the runtime's view. ---
        AssetStoreRegistrar.registerStore(ConditionalStatAsset.class,
                new DefaultAssetMap<String, ConditionalStatAsset>(), ConditionalStatAsset.TYPE_ROOT,
                ConditionalStatAsset::getId, ConditionalStatAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, ConditionalStatAsset.class,
                (LoadedAssetsEvent<String, ConditionalStatAsset, DefaultAssetMap<String, ConditionalStatAsset>> ev) -> {
                    ConditionalStatConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    ConditionalStatConfig.reloadOwner();
                });

        // --- Procs (Pattern A) - what a moment does for a player who meets the file's Requires (a talent, a held
        //     item): its trigger, its filters, its chance, strength and wait, and its actions (an effect on or off, a
        //     stat moved, a counter changed, a chain run). The library ships none. Owner file
        //     mods/ziggfreedcommon/procs.json, re-read on this same event. A top-level Requires follows the mod gate. ---
        AssetStoreRegistrar.registerStore(ProcAsset.class,
                new DefaultAssetMap<String, ProcAsset>(), ProcAsset.TYPE_ROOT,
                ProcAsset::getId, ProcAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, ProcAsset.class,
                (LoadedAssetsEvent<String, ProcAsset, DefaultAssetMap<String, ProcAsset>> ev) -> {
                    ProcConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(ProcConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), p -> GateSpec.missingMod(p.requires())));
                    ProcOwnerLayers.reloadProcs();
                });

        // --- Counters (Pattern A) - the stacks a player builds and spends (Flow, Rage), filled and emptied by procs:
        //     their size, decay, what clears them, what keeps them, what each stack gives and the effect that shows
        //     them. The library ships none. Owner file mods/ziggfreedcommon/counters.json, re-read on this same event.
        //     A top-level Requires follows the mod gate. ---
        AssetStoreRegistrar.registerStore(CounterAsset.class,
                new DefaultAssetMap<String, CounterAsset>(), CounterAsset.TYPE_ROOT,
                CounterAsset::getId, CounterAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, CounterAsset.class,
                (LoadedAssetsEvent<String, CounterAsset, DefaultAssetMap<String, CounterAsset>> ev) -> {
                    CounterConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(CounterConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), c -> GateSpec.missingMod(c.requires())));
                    ProcOwnerLayers.reloadCounters();
                });

        // --- Held effects (Pattern A) - a native effect a player wears with no end while a pick, a stat or a
        //     condition says so. The library ships none. Owner file mods/ziggfreedcommon/held-effects.json, re-read on
        //     this same event. A top-level Requires follows the mod gate. ---
        AssetStoreRegistrar.registerStore(HeldEffectAsset.class,
                new DefaultAssetMap<String, HeldEffectAsset>(), HeldEffectAsset.TYPE_ROOT,
                HeldEffectAsset::getId, HeldEffectAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, HeldEffectAsset.class,
                (LoadedAssetsEvent<String, HeldEffectAsset, DefaultAssetMap<String, HeldEffectAsset>> ev) -> {
                    HeldEffectConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(HeldEffectConfig.MOD_GATE_STORE,
                            ev.getAssetMap(), h -> GateSpec.missingMod(h.requires())));
                    ProcOwnerLayers.reloadHeldEffects();
                });

        // --- Senses (Pattern A) - what a proc's Sense action or a held effect's Sense shows one player alone (blocks,
        //     creatures, items, a point), and how. The library ships none. No top-level Requires: the proc or held
        //     effect running it carries the gate. Owner file mods/ziggfreedcommon/senses.json, re-read on this event. ---
        AssetStoreRegistrar.registerStore(SenseAsset.class,
                new DefaultAssetMap<String, SenseAsset>(), SenseAsset.TYPE_ROOT,
                SenseAsset::getId, SenseAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, SenseAsset.class,
                (LoadedAssetsEvent<String, SenseAsset, DefaultAssetMap<String, SenseAsset>> ev) -> {
                    SenseConfig.getInstance().mergePackLayer(AssetMergeAdapter.layer(ev.getAssetMap()));
                    ProcOwnerLayers.reloadSenses();
                });

        // --- Ground zones (Pattern A) - what a ZigGround deployable does once placed: a field's effects on who
        //     stands in it, a mine's burst and link, its owner's cap, its life, each a formula read off the owner as it
        //     is placed. The library ships none. Files may carry a top-level Requires, so it folds through the
        //     reporting mod gate. Owner layer mods/ziggfreedcommon/ground-zones.json, re-read on this same event. ---
        AssetStoreRegistrar.registerStore(GroundZoneAsset.class,
                new DefaultAssetMap<String, GroundZoneAsset>(), GroundZoneAsset.TYPE_ROOT,
                GroundZoneAsset::getId, GroundZoneAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, GroundZoneAsset.class,
                (LoadedAssetsEvent<String, GroundZoneAsset, DefaultAssetMap<String, GroundZoneAsset>> ev) -> {
                    GroundZoneConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(
                            GroundZoneConfig.MOD_GATE_STORE, ev.getAssetMap(), z -> GateSpec.missingMod(z.requires())));
                    GroundZoneConfig.reloadOwner();
                });

        // --- Held unlocks (Pattern A) - the recipes (the game's own KnowledgeRequired ones), flairs and titles a
        //     player holds while a file's Requires holds (a talent, a quest, a trainer's lesson). The library ships
        //     none. Files may carry a top-level Requires, so it folds through the reporting mod gate. Owner layer
        //     mods/ziggfreedcommon/held-unlocks.json, re-read on this same event; every online player is read again
        //     after the fold. ---
        AssetStoreRegistrar.registerStore(HeldUnlockAsset.class,
                new DefaultAssetMap<String, HeldUnlockAsset>(), HeldUnlockAsset.TYPE_ROOT,
                HeldUnlockAsset::getId, HeldUnlockAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, HeldUnlockAsset.class,
                (LoadedAssetsEvent<String, HeldUnlockAsset, DefaultAssetMap<String, HeldUnlockAsset>> ev) -> {
                    HeldUnlockConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(
                            HeldUnlockConfig.MOD_GATE_STORE, ev.getAssetMap(),
                            held -> GateSpec.missingMod(held.requires())));
                    HeldUnlockConfig.reloadOwner();
                });

        // --- Duels (Pattern A) - the kinds of duel a player may challenge another to (who may, which hits count,
        //     how long, how far apart, the health the beaten one keeps). The library ships none. Files may carry a
        //     top-level Requires, so it folds through the reporting mod gate. Owner layer
        //     mods/ziggfreedcommon/duels.json, re-read on this same event. ---
        AssetStoreRegistrar.registerStore(DuelAsset.class,
                new DefaultAssetMap<String, DuelAsset>(), DuelAsset.TYPE_ROOT,
                DuelAsset::getId, DuelAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, DuelAsset.class,
                (LoadedAssetsEvent<String, DuelAsset, DefaultAssetMap<String, DuelAsset>> ev) -> {
                    DuelConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(
                            DuelConfig.MOD_GATE_STORE, ev.getAssetMap(),
                            duel -> GateSpec.missingMod(duel.requires())));
                    DuelConfig.reloadOwner();
                });

        // --- Stats (Pattern A) - one stat the player stat store keeps per file, keyed by the file name
        //     (the tally key every player's record files it under): its name, what its number means, how
        //     it reads, the moments it counts, its breakdown and who it counts for. The library ships its own
        //     (Mob_Kills, Deaths, ...) in its jar, and a consumer ships the stats it feeds. Files may carry a
        //     top-level Requires, so it folds through the reporting mod gate. Owner file
        //     mods/ziggfreedcommon/stats.json, whose $Enabled is the store's switch (also read once at
        //     setup by StatsBootstrap), re-read on this same event; its other entries are the board's. ---
        AssetStoreRegistrar.registerStore(StatAsset.class,
                new DefaultAssetMap<String, StatAsset>(), StatAsset.TYPE_ROOT,
                StatAsset::getId, StatAsset.CODEC, null);
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, StatAsset.class,
                (LoadedAssetsEvent<String, StatAsset, DefaultAssetMap<String, StatAsset>> ev) -> {
                    StatConfig.getInstance().mergePackLayer(AssetMergeAdapter.gate(
                            StatConfig.MOD_GATE_STORE, ev.getAssetMap(),
                            stat -> GateSpec.missingMod(stat.requires())));
                    StatsSwitch.reload();
                });

        // --- The native recipe index (zc-entity) - not a store of ours: a read-side index over the
        //     ENGINE's CraftingRecipe store, built on first read. It is dropped on every recipe and
        //     item load and removal (an item reload reloads the recipes authored inside it), so the
        //     next read sees the engine's complete asset map and every consumer's derived cache sees
        //     the generation move. ---
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, CraftingRecipe.class,
                (LoadedAssetsEvent<String, CraftingRecipe, DefaultAssetMap<String, CraftingRecipe>> ev) ->
                        RecipeIndex.live().invalidate());
        plugin.getEventRegistry().register(RemovedAssetsEvent.class, CraftingRecipe.class,
                (RemovedAssetsEvent<String, CraftingRecipe, DefaultAssetMap<String, CraftingRecipe>> ev) ->
                        RecipeIndex.live().invalidate());
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, Item.class,
                (LoadedAssetsEvent<String, Item, DefaultAssetMap<String, Item>> ev) ->
                        RecipeIndex.live().invalidate());
        plugin.getEventRegistry().register(RemovedAssetsEvent.class, Item.class,
                (RemovedAssetsEvent<String, Item, DefaultAssetMap<String, Item>> ev) ->
                        RecipeIndex.live().invalidate());

        // --- Hit tags (zc-core) - not a store of ours either: a read-side index over the ENGINE's
        //     Interaction and EntityEffect stores (each damage node's and each effect's calculator to
        //     its native Tags), built on the first read after it is marked dirty. Every interaction
        //     load and removal marks it (an item or root-interaction reload reloads the interactions
        //     authored inside it); an effect load or removal marks it only when a tagged effect is
        //     involved, so the runtime effects a grid writes during play cost no rebuild. ---
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, Interaction.class,
                (LoadedAssetsEvent<String, Interaction, IndexedLookupTableAssetMap<String, Interaction>> ev) ->
                        HitTags.markDirty());
        plugin.getEventRegistry().register(RemovedAssetsEvent.class, Interaction.class,
                (RemovedAssetsEvent<String, Interaction, IndexedLookupTableAssetMap<String, Interaction>> ev) ->
                        HitTags.markDirty());
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, EntityEffect.class,
                (LoadedAssetsEvent<String, EntityEffect, IndexedLookupTableAssetMap<String, EntityEffect>> ev) ->
                        HitTags.effectsLoaded(ev.getLoadedAssets()));
        plugin.getEventRegistry().register(RemovedAssetsEvent.class, EntityEffect.class,
                (RemovedAssetsEvent<String, EntityEffect, IndexedLookupTableAssetMap<String, EntityEffect>> ev) ->
                        HitTags.effectsRemoved(ev.getRemovedAssets()));

        SafeLog.info("ZiggfreedCommon framework stores registered (DialogueFragments, DialogueExtensions, Dialogues, Instances, "
                        + "Lootables, RollPools, DropRarities (owner file mods/ziggfreedcommon/drop-rarities.json), "
                        + "BonusRows (owner file mods/ziggfreedcommon/bonus-rows.json), BonusRowGenerators, "
                        + "StatDisplays, RewardKinds, BandedEffects, PrefabPlacements, Gateways, Leaderboard, "
                        + "Arenas, Party (owner file mods/ziggfreedcommon/party.json), PartyBoard (owner file mods/ziggfreedcommon/party-board.json), PartyNotes (owner file mods/ziggfreedcommon/party-notes.json), "
                        + "Dungeons (owner file mods/ziggfreedcommon/dungeons.json), DungeonRooms, "
                        + "DungeonLayouts, DungeonOmens, "
                        + "RewardChests (owner file mods/ziggfreedcommon/reward-chests.json), "
                        + "NpcPlacements, NpcIdentities, Factors, FeedbackMoments, HudRows, HudSpots, HudPanels, HudCards, "
                        + "StatBars (owner file mods/ziggfreedcommon/stat-bars.json), "
                        + "PlayerSettings (owner file mods/ziggfreedcommon/player-settings.json), "
                        + "GeneratorRows (owner file mods/ziggfreedcommon/generator-rows.json), "
                        + "Quests (owner folder mods/ziggfreedcommon/quests/), QuestGenerators, QuestCategories, "
                        + "Achievements (owner file mods/ziggfreedcommon/achievements.json), AchievementCategories, "
                        + "AchievementMilestones, Almanac (owner file mods/ziggfreedcommon/almanac.json), "
                        + "Currencies, Shops, ShopPools, ShopEntries (owner file mods/ziggfreedcommon/shop-entries.json), "
                        + "ShopEntryGenerators, Boards, Bounties, Encounters, EncounterParticipation, "
                        + "CalendarEvents (owner file mods/ziggfreedcommon/calendar.json), CalendarSpawns, "
                        + "GearSets (owner file mods/ziggfreedcommon/gear-sets.json), "
                        + "UseGates (owner file mods/ziggfreedcommon/use-gates.json), "
                        + "Titles (owner file mods/ziggfreedcommon/titles.json), "
                        + "Marks (owner file mods/ziggfreedcommon/marks.json), "
                        + "Looks (owner file mods/ziggfreedcommon/looks.json), "
                        + "Reputations (owner file mods/ziggfreedcommon/reputation.json), "
                        + "TrackCurves (owner file mods/ziggfreedcommon/track-curves.json), TrackCategories, "
                        + "Tracks (owner file mods/ziggfreedcommon/tracks.json), "
                        + "TrackSources (owner file mods/ziggfreedcommon/track-sources.json), TrackSourceGenerators, "
                        + "DiminishKeys (owner file mods/ziggfreedcommon/diminish-keys.json), "
                        + "PackFloors (owner file mods/ziggfreedcommon/pack-floors.json), "
                        + "TrackPrices (owner file mods/ziggfreedcommon/track-prices.json), "
                        + "TrackSettings (owner file mods/ziggfreedcommon/track-settings.json), "
                        + "TrackWorldRules (owner file mods/ziggfreedcommon/track-world-rules.json), "
                        + "PvpRules (owner file mods/ziggfreedcommon/pvp-rules.json), "
                        + "TrackPicks (owner file mods/ziggfreedcommon/track-picks.json), TrackPickGenerators, "
                        + "TrackPickOptions (owner file mods/ziggfreedcommon/track-pick-options.json), "
                        + "TrackStances (owner file mods/ziggfreedcommon/track-stances.json), "
                        + "TrackPickRespecs (owner file mods/ziggfreedcommon/track-pick-respecs.json), "
                        + "Fusions (owner file mods/ziggfreedcommon/fusions.json), "
                        + "Boosts (owner file mods/ziggfreedcommon/boosts.json), "
                        + "BoostSettings (owner file mods/ziggfreedcommon/boost-settings.json), "
                        + "PlayerPower (owner file mods/ziggfreedcommon/player-power.json), "
                        + "ProgressionSettings (owner file mods/ziggfreedcommon/progression.json), "
                        + "WeakSpotSettings (owner file mods/ziggfreedcommon/weak-spots.json), "
                        + "OwnerForms (owner file mods/ziggfreedcommon/owner-forms.json), "
                        + "GatherRules (owner file mods/ziggfreedcommon/gather-rules.json), "
                        + "EffectFamilies (owner file mods/ziggfreedcommon/effect-families.json), "
                        + "ConditionalStats (owner file mods/ziggfreedcommon/conditional-stats.json), "
                        + "Procs (owner file mods/ziggfreedcommon/procs.json), "
                        + "Counters (owner file mods/ziggfreedcommon/counters.json), "
                        + "HeldEffects (owner file mods/ziggfreedcommon/held-effects.json), "
                        + "Senses (owner file mods/ziggfreedcommon/senses.json), "
                        + "Stats (owner file mods/ziggfreedcommon/stats.json)).");
    }
}
