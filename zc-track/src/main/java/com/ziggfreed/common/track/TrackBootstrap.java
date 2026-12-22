package com.ziggfreed.common.track;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

import javax.annotation.Nonnull;

import com.hypixel.hytale.assetstore.AssetMap;
import com.hypixel.hytale.assetstore.event.LoadedAssetsEvent;
import com.hypixel.hytale.assetstore.map.IndexedLookupTableAssetMap;
import com.hypixel.hytale.builtin.rewards.asset.RewardAsset;
import com.hypixel.hytale.server.core.asset.type.gameplay.GameplayConfig;
import com.hypixel.hytale.server.core.event.events.BootEvent;
import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.event.EventRegistry;
import com.hypixel.hytale.server.core.event.events.permissions.GroupPermissionChangeEvent;
import com.hypixel.hytale.server.core.event.events.permissions.PlayerGroupEvent;
import com.hypixel.hytale.server.core.event.events.permissions.PlayerPermissionChangeEvent;
import com.hypixel.hytale.server.core.event.events.player.AddPlayerToWorldEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.event.events.player.RemovedPlayerFromWorldEvent;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.hypixel.hytale.server.core.modules.i18n.event.MessagesUpdated;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.cast.WorldEvictors;
import com.ziggfreed.common.loot.diminish.DiminishSpec;
import com.ziggfreed.common.loot.reward.RewardChips;
import com.ziggfreed.common.loot.reward.RewardKinds;
import com.ziggfreed.common.commerce.asset.CostLifts;
import com.ziggfreed.common.commerce.fold.CurrencyRewardLifts;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.progress.ObjectiveTargetNames;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.stats.sources.StatSheet;
import com.ziggfreed.common.track.asset.SlotRowLift;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.track.asset.TrackCurveForm;
import com.ziggfreed.common.track.asset.TrackUnlockForm;
import com.ziggfreed.common.track.boost.BoostBootstrap;
import com.ziggfreed.common.track.boost.BoostText;
import com.ziggfreed.common.track.command.ZigTrackCommand;
import com.ziggfreed.common.track.fusion.FusionBootstrap;
import com.ziggfreed.common.track.gain.ActivityWatch;
import com.ziggfreed.common.track.gain.GainPlans;
import com.ziggfreed.common.track.gain.TrackGainStatLabels;
import com.ziggfreed.common.track.gain.TrackGainStatTypes;
import com.ziggfreed.common.track.gain.TrackGainStats;
import com.ziggfreed.common.track.gain.TrackSettingsAsset;
import com.ziggfreed.common.track.gain.ZigOnGainCondition;
import com.ziggfreed.common.track.lamp.TrackLampRewardKind;
import com.ziggfreed.common.track.lamp.ZigTrackLampInteraction;
import com.ziggfreed.common.track.pick.PickClaims;
import com.ziggfreed.common.track.pick.PickRewardKind;
import com.ziggfreed.common.track.pick.PickService;
import com.ziggfreed.common.track.pick.TrackPickAsset;
import com.ziggfreed.common.track.pick.TrackPickConfig;
import com.ziggfreed.common.track.pick.TrackPickOwnerLayers;
import com.ziggfreed.common.track.pick.TrackPickRespecAsset;
import com.ziggfreed.common.track.pick.TrackPickRespecConfig;
import com.ziggfreed.common.track.prestige.PrestigeBootstrap;
import com.ziggfreed.common.track.price.TrackPriceAsset;
import com.ziggfreed.common.track.price.TrackPriceConfig;
import com.ziggfreed.common.track.price.TrackPriceOwnerLayers;
import com.ziggfreed.common.track.source.DiminishKeyAsset;
import com.ziggfreed.common.track.source.DiminishKeyConfig;
import com.ziggfreed.common.track.source.ItemSpawnedMobs;
import com.ziggfreed.common.track.stance.StanceDestinations;
import com.ziggfreed.common.track.stance.StanceLifts;
import com.ziggfreed.common.track.stance.TrackStanceAsset;
import com.ziggfreed.common.track.stance.TrackStanceConfig;
import com.ziggfreed.common.track.source.SourceBatch;
import com.ziggfreed.common.track.source.TrackSourceForm;
import com.ziggfreed.common.track.source.TrackSourceReactions;
import com.ziggfreed.common.track.tree.PickGivers;
import com.ziggfreed.common.track.tree.PickNumbers;
import com.ziggfreed.common.track.tree.TreeDestinations;
import com.ziggfreed.common.track.world.TrackRules;
import com.ziggfreed.common.track.world.TrackWorldRuleForm;
import com.ziggfreed.common.track.world.TrackWorldRules;
import com.ziggfreed.common.ui.form.OwnerFormAudits;
import com.ziggfreed.common.ui.form.OwnerFormPreviews;
import com.ziggfreed.common.ui.kit.LedgerContributions;
import com.ziggfreed.common.usegate.ItemLevelTags;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.world.growth.FertilizerReachConfig;

/**
 * Registers the track module at library setup, called once from the wiring root's {@code setup()}: the
 * per-player record and the connect hook that attaches it, the readings, the Track and Pick reward kinds and how they
 * read, the native {@code ZigTrack} reward Type, the {@code ZigOnGain} act condition,
 * how the two track objective kinds name their targets, the editor's list of tracks, the settle at every ready,
 * the {@code /zigtrack} family and the once-at-boot log of broken track files; the native {@code ZigTrackRules}
 * gameplay config group, the track sources' reaction on the produced moments, the gain plans' epoch hooks, the
 * picks waiting on the Claims tab, the undo window's close at a departure, the World Rules and Level Curves owner forms'
 * bindings, audit and preview, and the boosts ({@code boost.BoostBootstrap}). The twelve stores (tracks, curves, categories, sources, world rules, picks, pick
 * generators, pick options, stances, pick respecs, boosts, boost settings) are registered with the other framework stores. Registration only
 * ({@code RootRegistrationOnlyTest}).
 */
@Internal
public final class TrackBootstrap {

    /** The editor dataset of track ids: a track reading's Param, a reward's Track. */
    public static final String TRACKS_DATA_SET = "ziggfreedcommon:tracks";

    private TrackBootstrap() {
    }

    /** The owner the track sources' reaction is registered under, at library-default rank. */
    public static final String OWNER = "ziggfreedcommon";

    /** Everything the module registers, in order. */
    public static void install(@Nonnull JavaPlugin plugin) {
        // The per-player record, before any world loads, and its connect hook. The player store over it ships
        // filled (TrackStores).
        TrackComponent.register(plugin.getEntityStoreRegistry());
        TrackComponent.install(plugin);
        registerVocabulary();
        registerNativeReward(plugin);
        registerNativeCondition(plugin);
        registerNativeWorldRules(plugin);
        registerHooks(plugin);
        registerGrowth(plugin);
        registerPicks(plugin);
        registerOwnerForms();
        // The boosts: the Boost gain factor, their tiles, the native ZigBoost Type, the server's boosts read back at
        // boot and /zigboost (their two stores are registered with the other framework stores).
        BoostBootstrap.install(plugin);
        // Prestige's surfaces: each player's highest mark (menus, leaderboards, the nameplate) and the notice when a
        // climb reaches the level of its next prestige.
        PrestigeBootstrap.install(plugin);
        // Fusion slots (each prestige rank opens one): the native ZigFusion Type, the Fusions form's binding and the
        // line a prestige adds about the slot it opens.
        FusionBootstrap.install(plugin);
    }

    /** At the library's {@code shutdown()}: the gain stats' tooltip pack let go on a plugin unload. */
    public static void shutdown() {
        TrackGainStatLabels.release();
    }

    /**
     * The owner menu's World Rules and Level Curves forms ({@code OwnerForms/Track_World_Rules.json},
     * {@code Track_Curves.json}): the two owner files' bindings, the world rules' audit the form counts and the curves'
     * milestone preview; and tracks.json, edited one track at a time ({@link TrackUnlockForm}: its unlock rows lifted
     * to words for the Unlock Levels form, {@code Track_Unlocks.json}; the Respec Prices form, {@code Track_Respec.json};
     * the Combined Tracks form, {@code Track_Derived.json}; and the Saved Builds form, {@code Track_Builds.json}: its
     * slot rows read as words, its swap price through {@link CostLifts}; and what each prestige rank pays into a wallet,
     * {@code Prestige.RewardCurrencies.<Wallet>}, through {@link CurrencyRewardLifts}). The picks' and the stances' screens:
     * track-picks.json (Pick Prices, a price read through {@link CostLifts}), track-pick-respecs.json (Kind Respecs: its
     * fee and its refund shares by currency), track-stances.json (Stances, {@link StanceLifts}). Not guarded: a failed
     * registration throws here, at setup.
     */
    private static void registerOwnerForms() {
        OwnerFileBindings.register(TrackWorldRuleForm.binding());
        OwnerFormAudits.register(TrackWorldRuleForm.AUDIT, TrackValidator::auditWorldRules);
        OwnerFileBindings.register(TrackCurveForm.binding());
        OwnerFormPreviews.register(TrackCurveForm.PREVIEW, TrackCurveForm::preview);
        List<OwnerLift> builds = new ArrayList<>(CostLifts.at("Loadouts.SwapCost"));
        builds.add(SlotRowLift.at("Loadouts.Slots", "Loadouts.SlotList"));
        // The Respec Prices screen's price: wallets and items, in the one price spelling every form shares.
        builds.addAll(CostLifts.at("Respec.Cost"));
        builds.add(CurrencyRewardLifts.at("Prestige.Rewards", "Prestige.RewardCurrencies"));
        OwnerFileBindings.register(TrackUnlockForm.binding(builds));
        OwnerFileBindings.register(OwnerFileBinding.keyedStore(TrackPickOwnerLayers.BINDING,
                TrackPickOwnerLayers::file, TrackPickConfig.getInstance(), TrackPickAsset.CODEC,
                TrackPickOwnerLayers::reload, CostLifts.at("Cost.Price")));
        List<OwnerLift> respecs = new ArrayList<>(CostLifts.at("Cost"));
        respecs.add(CostLifts.currencies("Refund.Currencies"));
        OwnerFileBindings.register(OwnerFileBinding.keyedStore(TrackPickRespecConfig.BINDING,
                TrackPickRespecConfig::file, TrackPickRespecConfig.getInstance(), TrackPickRespecAsset.CODEC,
                TrackPickRespecConfig::reloadOwnerLayer, respecs));
        OwnerFileBindings.register(OwnerFileBinding.keyedStore(TrackStanceConfig.BINDING, TrackStanceConfig::file,
                TrackStanceConfig.getInstance(), TrackStanceAsset.CODEC, TrackStanceConfig::reloadOwnerLayer,
                StanceLifts.all()));
        // The XP pace's screens (SK10): the price table (Track_Prices), the diminishing keys (Diminish_Keys), the
        // track settings' idle minutes (Track_Settings) and the sources (Track_Sources: rows, soft gates, stand time,
        // diminishing returns).
        OwnerFileBindings.register(OwnerFileBinding.keyedStore(TrackPriceOwnerLayers.BINDING,
                TrackPriceOwnerLayers::file, TrackPriceConfig.getInstance(), TrackPriceAsset.CODEC,
                TrackPriceOwnerLayers::reload));
        OwnerFileBindings.register(OwnerFileBinding.keyedStore(DiminishKeyConfig.BINDING, DiminishKeyConfig::file,
                DiminishKeyConfig.getInstance(), DiminishKeyAsset.CODEC, DiminishKeyConfig::reloadOwnerLayer));
        OwnerFileBindings.register(OwnerFileBinding.keyedStore(TrackSettingsAsset.BINDING,
                TrackSettingsAsset.Config::file, TrackSettingsAsset.Config.getInstance(), TrackSettingsAsset.CODEC,
                TrackSettingsAsset.Config::reloadOwnerLayer));
        OwnerFileBindings.register(TrackSourceForm.binding());
    }

    /**
     * A world's track rules, into the engine's own gameplay config as a {@code Plugin} group
     * ({@code Plugin.ZigTrackRules}), before any gameplay config decodes, so a world's own config sets them (R695).
     * Not guarded, as the reward Type is not: a failed registration throws here, at setup (R700).
     */
    private static void registerNativeWorldRules(@Nonnull JavaPlugin plugin) {
        plugin.getCodecRegistry(GameplayConfig.PLUGIN_CODEC).register(TrackRules.class, TrackRules.ID,
                TrackRules.CODEC);
    }

    /**
     * Growth: the track sources on every produced moment (at library-default rank, so a consumer's reaction stacks
     * beside it), the gain plans' epoch on a world change, a departure and every permission change (each concrete
     * event the engine dispatches, since the bus delivers a listener only the exact class it registered for), the
     * world rules read again when the gameplay configs load, and a frequent source's sums carried out of a world a
     * player leaves. Not guarded: a failed registration throws here, at setup.
     */
    private static void registerGrowth(@Nonnull JavaPlugin plugin) {
        ProgressionRuntime.defaults(OWNER).momentListener(TrackSourceReactions.INSTANCE);
        EventRegistry events = plugin.getEventRegistry();
        events.registerGlobal(AddPlayerToWorldEvent.class, GainPlans::onWorldChange);
        events.registerGlobal(PlayerReadyEvent.class, GainPlans::onPlayerReady);
        events.register(PlayerDisconnectEvent.class, GainPlans::onDisconnect);
        events.register(PlayerPermissionChangeEvent.PermissionsAdded.class, GainPlans::onPlayerPermissions);
        events.register(PlayerPermissionChangeEvent.PermissionsRemoved.class, GainPlans::onPlayerPermissions);
        events.register(PlayerPermissionChangeEvent.GroupAdded.class, GainPlans::onPlayerPermissions);
        events.register(PlayerPermissionChangeEvent.GroupRemoved.class, GainPlans::onPlayerPermissions);
        events.register(PlayerGroupEvent.Added.class, GainPlans::onPlayerPermissions);
        events.register(PlayerGroupEvent.Removed.class, GainPlans::onPlayerPermissions);
        events.register(GroupPermissionChangeEvent.Added.class, GainPlans::onGroupPermissions);
        events.register(GroupPermissionChangeEvent.Removed.class, GainPlans::onGroupPermissions);
        events.register(LoadedAssetsEvent.class, GameplayConfig.class,
                (LoadedAssetsEvent<String, GameplayConfig, AssetMap<String, GameplayConfig>> event) ->
                        TrackWorldRules.invalidate());
        // The Bonus factor resolves the gain stats when a plan is built, so a stat loaded later (a pack's
        // TrackGain_<Track>, a mod's runtime stat) builds every plan again; and a grant's family is its stat's tag,
        // read at the rebuild, so every online player's grants are rebuilt too.
        events.register(LoadedAssetsEvent.class, EntityStatType.class,
                (LoadedAssetsEvent<String, EntityStatType, IndexedLookupTableAssetMap<String, EntityStatType>> event) ->
                        statsLoaded(event.getLoadedAssets().keySet()));
        plugin.getEventRegistry().registerGlobal(RemovedPlayerFromWorldEvent.class, SourceBatch::onLeftWorld);
        plugin.getEventRegistry().register(PlayerDisconnectEvent.class, SourceBatch::onDisconnect);
        // The anti-abuse watches (SK10): each player's moves, looks and interactions for the Idle factor (zc-core's
        // PlayerActivity), and the creatures an item such as a spawn egg stands up, which SkipSpawnerMobs pays
        // nothing for.
        plugin.getEntityStoreRegistry().registerSystem(new ActivityWatch.Sight());
        plugin.getEntityStoreRegistry().registerSystem(new ActivityWatch.Started());
        plugin.getEntityStoreRegistry().registerSystem(new ItemSpawnedMobs.Born());
        events.register(PlayerDisconnectEvent.class, ActivityWatch::onDisconnect);
        WorldEvictors.registerEvictor(ItemSpawnedMobs::forgetWorld);
    }

    /**
     * A stat load: every compiled gain plan built again, every online player's grants rebuilt, and the made gain stats
     * made again where {@code statIds} name one they are shown as.
     */
    private static void statsLoaded(@Nonnull Collection<String> statIds) {
        TrackGainStatTypes.statsLoaded(statIds);
        GainPlans.invalidateAll();
        TrackDerived.rebuildAllOnline();
    }

    /**
     * Picks: the picks waiting listed on the Claims tab, a departing player's undo window closed, the
     * {@code Track_Tree} destination that opens a track's tree page and the {@code Track_Stance} one that opens the
     * stance page (before any asset decodes). The three pick
     * stores are registered with the other framework stores; the grants rebuild at every ready settle
     * ({@link TrackLogin}). Not guarded: a failed registration throws here, at setup.
     */
    private static void registerPicks(@Nonnull JavaPlugin plugin) {
        LedgerContributions.contribute(LedgerContributions.CLAIMS, PickClaims.INSTANCE);
        plugin.getEventRegistry().register(PlayerDisconnectEvent.class, PickService::onDisconnect);
        TreeDestinations.register();
        StanceDestinations.register();
    }

    /**
     * The plugin-free half: the readings, the mirror stats' claim (a track's mirror reads its climb, never the stat's
     * fold, {@link TrackMirrors}), the grants a world's rules withhold (zc-entity's {@code StatSheet} lists them as off
     * here), how the gain stats are held ({@code StatHolds}), what gives a stat or a gain by name and the tracks on the
     * Your Stats page ({@link GainEntries}), the reward kind and its chip, the objective target names, and the track
     * lookup the {@code ZigLevel} item tag asks (zc-entity's {@code ItemLevelTags}), so a tag naming a track this
     * server does not run asks nothing. Not guarded: a failed registration throws here, at setup, rather than as a
     * reading or a reward kind an owner's file names and nothing answers later.
     */
    public static void registerVocabulary() {
        TrackFactors.contribute();
        TrackMirrors.claim();
        StatSheet.registerWithheld(TrackDerived.OWNER, TrackDerived::withheldFrom);
        StatHolds.register("track gain", TrackGainStats.hold());
        PickGivers.register(TreeDestinations.OWNER);
        GainGivers.register(OWNER);
        GainEntries.register(OWNER);
        ItemLevelTags.trackLookup(TrackAliases::readable);
        TrackRewardKind.registerInto(RewardKinds.shared());
        RewardChips.contribute(TrackRewardKind.chips());
        TrackLampRewardKind.registerInto(RewardKinds.shared());
        RewardChips.contribute(TrackLampRewardKind.chips());
        PickRewardKind.registerInto(RewardKinds.shared());
        RewardChips.contribute(PickRewardKind.chips());
        ObjectiveTargetNames.register(TrackObjectives.LEVEL, TrackObjectives::levelTargetName);
        ObjectiveTargetNames.register(TrackObjectives.TIER, TrackObjectives::tierTargetName);
        ObjectiveTargetNames.register(TrackObjectives.PICKS, TrackObjectives::picksTargetName);
        BoostBootstrap.registerVocabulary();
        // A pick's line quoting how far a fertilizer reach rule's square goes (zc-world's growth store).
        TrackText.argSource(FertilizerReachConfig.WORD, FertilizerReachConfig::word);
        // Any content line naming the saved build a key opens, by its number, read off the track's Loadouts.Slots.
        TrackText.argSource(PickService.BUILD_WORD, PickService::buildWord);
        // Any content line naming a length of time, written in seconds.
        TrackText.argSource(BoostText.TIME_WORD, BoostText::timeWord);
    }

    /**
     * The native reward Type, into the engine's own reward codec, so a {@code Server/Rewards} file pays a climb.
     * Not guarded: a failed registration throws here, at setup, rather than as an unknown Type inside an owner's
     * pack later (R700).
     */
    private static void registerNativeReward(@Nonnull JavaPlugin plugin) {
        plugin.getCodecRegistry(RewardAsset.CODEC).register(ZigTrackReward.TYPE, ZigTrackReward.class,
                ZigTrackReward.CODEC);
        // The lamp's Type, into the engine's own interaction codec, so an item's chain opens a lamp's picker.
        plugin.getCodecRegistry(Interaction.CODEC).register(ZigTrackLampInteraction.TYPE_NAME,
                ZigTrackLampInteraction.class, ZigTrackLampInteraction.getCODEC());
    }

    /**
     * The act condition of a gain ({@code ZigOnGain}), into the engine's own entity condition codec before any grant
     * decodes, so a grant scoped to one track's gains is authored inline in its {@code While}. Not guarded: a failed
     * registration throws here, at setup (R700).
     */
    private static void registerNativeCondition(@Nonnull JavaPlugin plugin) {
        plugin.getCodecRegistry(Condition.CODEC).register(ZigOnGainCondition.TYPE_NAME, ZigOnGainCondition.class,
                ZigOnGainCondition.codec());
    }

    /** The hooks and the {@code /zigtrack} family. Not guarded: a failed registration throws here, at setup. */
    private static void registerHooks(@Nonnull JavaPlugin plugin) {
        EditorDataSets.live(plugin.getEventRegistry(), TRACKS_DATA_SET, TrackConfig.getInstance()::ids);
        EditorDataSets.fixed(plugin.getEventRegistry(), DiminishSpec.WINDOW_DATA_SET, DiminishSpec.SUGGESTED_WINDOWS);
        plugin.getEventRegistry().registerGlobal(PlayerReadyEvent.class, TrackLogin::onPlayerReady);
        plugin.getEventRegistry().register(BootEvent.class, event -> TrackValidator.logErrorsOnce());
        // Late, after every module's own boot fold (a reputation's track): the tracks' own gain stats and their line.
        plugin.getEventRegistry().register(EventPriority.LATE, BootEvent.class, event -> TrackGainStatTypes.onBoot());
        // The picks' numbers: read once everything has loaded, and again off the paint whenever a store or a text moves.
        AbstractKeyedAssetConfig.onAnyStoreReplaced(PickNumbers::refresh);
        plugin.getEventRegistry().register(EventPriority.LAST, BootEvent.class, event -> PickNumbers.onBoot());
        plugin.getEventRegistry().register(MessagesUpdated.class, event -> PickNumbers.refresh());
        plugin.getCommandRegistry().registerCommand(new ZigTrackCommand());
    }
}
