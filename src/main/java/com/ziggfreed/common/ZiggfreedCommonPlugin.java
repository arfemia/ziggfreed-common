package com.ziggfreed.common;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.logger.HytaleLogger;
import com.hypixel.hytale.server.core.event.events.BootEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.plugin.JavaPluginInit;
import com.ziggfreed.common.almanac.AlmanacBootstrap;
import com.ziggfreed.common.almanac.AlmanacTitles;
import com.ziggfreed.common.authoring.AuthoringBootstrap;
import com.ziggfreed.common.almanac.asset.AlmanacValidator;
import com.ziggfreed.common.asset.AssetStoreWriter;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchemaAudit;
import com.ziggfreed.common.asset.FrameworkAssetRegistrar;
import com.ziggfreed.common.asset.PackRangeAudit;
import com.ziggfreed.common.board.asset.BoardConfig;
import com.ziggfreed.common.calendar.CalendarBootstrap;
import com.ziggfreed.common.calendar.asset.CalendarEventValidator;
import com.ziggfreed.common.commerce.CommerceComponent;
import com.ziggfreed.common.commerce.asset.CommerceEditorDataSets;
import com.ziggfreed.common.commerce.command.ZigCommerceCommand;
import com.ziggfreed.common.commerce.fold.CommerceAudit;
import com.ziggfreed.common.commerce.fold.CommerceCatalogs;
import com.ziggfreed.common.commerce.fold.CommerceDefaults;
import com.ziggfreed.common.commerce.fold.CommerceDestinations;
import com.ziggfreed.common.commerce.fold.CommerceEngines;
import com.ziggfreed.common.commerce.fold.CurrencyRewardKind;
import com.ziggfreed.common.commerce.page.CommercePages;
import com.ziggfreed.common.commerce.page.CurrencyChipReading;
import com.ziggfreed.common.commerce.page.CommerceStepIcons;
import com.ziggfreed.common.content.ServerContentBootstrap;
import com.ziggfreed.common.progress.gate.GateBootstrap;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.currency.asset.CurrencyConfig;
import com.ziggfreed.common.damage.onhit.Crits;
import com.ziggfreed.common.damage.onhit.OnHitBootstrap;
import com.ziggfreed.common.damage.pvp.PvpHitBootstrap;
import com.ziggfreed.common.damage.weakspot.WeakSpotBootstrap;
import com.ziggfreed.common.damage.weakspot.WeakSpotSettingsConfig;
import com.ziggfreed.common.effect.NativeEffectUtil;
import com.ziggfreed.common.effect.buff.BuffBootstrap;
import com.ziggfreed.common.effect.control.ControlBootstrap;
import com.ziggfreed.common.effect.ground.GroundBootstrap;
import com.ziggfreed.common.objectives.duel.DuelBootstrap;
import com.ziggfreed.common.objectives.held.HeldUnlockBootstrap;
import com.ziggfreed.common.effect.warcry.WarCryBootstrap;
import com.ziggfreed.common.effect.costume.CostumeBootstrap;
import com.ziggfreed.common.effect.duration.DurationBootstrap;
import com.ziggfreed.common.effect.landing.LandingBootstrap;
import com.ziggfreed.common.effect.movement.MovementBootstrap;
import com.ziggfreed.common.effect.outgoing.OutgoingBootstrap;
import com.ziggfreed.common.effect.resist.ResistBootstrap;
import com.ziggfreed.common.effect.sync.StatSyncBootstrap;
import com.ziggfreed.common.health.HealCreditBootstrap;
import com.ziggfreed.common.health.RegenBootstrap;
import com.ziggfreed.common.encounter.EncounterBootstrap;
import com.ziggfreed.common.encounter.seam.EncounterSeams;
import com.ziggfreed.common.encounter.validate.EncounterAudit;
import com.ziggfreed.common.entity.EntityBootstrap;
import com.ziggfreed.common.entity.overhead.OverheadIndicators;
import com.ziggfreed.common.instance.InstanceBootstrap;
import com.ziggfreed.common.instance.claims.RewardChestValidator;
import com.ziggfreed.common.instance.dungeon.DungeonValidator;
import com.ziggfreed.common.instance.hub.HubAnchors;
import com.ziggfreed.common.instance.hub.HubStanding;
import com.ziggfreed.common.instance.hub.HubValidator;
import com.ziggfreed.common.factor.DerivedFactorConfig;
import com.ziggfreed.common.factor.FactorRegistry;
import com.ziggfreed.common.factor.HytaleFactors;
import com.ziggfreed.common.feedback.moment.FeedbackEngine;
import com.ziggfreed.common.gearset.GearSetNoticeBridge;
import com.ziggfreed.common.loot.LootOwnerBootstrap;
import com.ziggfreed.common.loot.LootAudit;
import com.ziggfreed.common.loot.LootCues;
import com.ziggfreed.common.loot.LootEditorDataSets;
import com.ziggfreed.common.loot.LootFactors;
import com.ziggfreed.common.loot.command.ZigLootCommand;
import com.ziggfreed.common.loot.drops.LootDropsBootstrap;
import com.ziggfreed.common.loot.reward.DroplistRewardKind;
import com.ziggfreed.common.loot.reward.FeetDropOverflow;
import com.ziggfreed.common.loot.reward.LootRewardKinds;
import com.ziggfreed.common.loot.reward.LootablePreview;
import com.ziggfreed.common.loot.reward.ChestSite;
import com.ziggfreed.common.loot.reward.MomentItems;
import com.ziggfreed.common.loot.reward.RewardChips;
import com.ziggfreed.common.loot.reward.RewardKinds;
import com.ziggfreed.common.loot.stamp.StackStatsStamper;
import com.ziggfreed.common.loot.stamp.StampFactors;
import com.ziggfreed.common.loot.stamp.StamperRegistry;
import com.ziggfreed.common.match.MatchBootstrap;
import com.ziggfreed.common.npc.NpcBootstrap;
import com.ziggfreed.common.npc.NpcDestinations;
import com.ziggfreed.common.npc.NpcIdentities;
import com.ziggfreed.common.npc.NpcIdentityConfig;
import com.ziggfreed.common.npc.placement.admin.NpcPlacementAdminPages;
import com.ziggfreed.common.npc.placement.anchor.AnchorPosition;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementConfig;
import com.ziggfreed.common.npc.placement.registry.AnchorResolverRegistry;
import com.ziggfreed.common.npc.placement.registry.PlacementFactorRegistry;
import com.ziggfreed.common.objectives.admin.KillDropsAdminPages;
import com.ziggfreed.common.objectives.admin.ProgressionAdminPages;
import com.ziggfreed.common.objectives.admin.UseGateAdminPages;
import com.ziggfreed.common.objectives.authoring.AchievementEditorBootstrap;
import com.ziggfreed.common.objectives.authoring.QuestEditorBootstrap;
import com.ziggfreed.common.objectives.bonus.BonusRowBootstrap;
import com.ziggfreed.common.objectives.producer.BlockMomentBootstrap;
import com.ziggfreed.common.objectives.book.ObjectiveBookBootstrap;
import com.ziggfreed.common.objectives.calendar.CalendarSweepBootstrap;
import com.ziggfreed.common.objectives.dialogue.DialogueAudit;
import com.ziggfreed.common.objectives.dialogue.DialogueBootstrap;
import com.ziggfreed.common.objectives.flair.FlairBootstrap;
import com.ziggfreed.common.objectives.hytale.NativeObjectivesBootstrap;
import com.ziggfreed.common.objectives.interaction.ProgressInteractionsBootstrap;
import com.ziggfreed.common.objectives.look.LookBootstrap;
import com.ziggfreed.common.objectives.look.LookValidator;
import com.ziggfreed.common.objectives.runtime.ProgressionBootstrap;
import com.ziggfreed.common.objectives.runtime.ProgressionDefaults;
import com.ziggfreed.common.objectives.settings.ObjectivesSettingsBootstrap;
import com.ziggfreed.common.objectives.title.MarkValidator;
import com.ziggfreed.common.objectives.title.TitleBootstrap;
import com.ziggfreed.common.objectives.title.TitleValidator;
import com.ziggfreed.common.objectives.title.ZigTitles;
import com.ziggfreed.common.objectives.trainer.TrainerAudit;
import com.ziggfreed.common.objectives.trainer.TrainerBootstrap;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.pack.PackFloorBootstrap;
import com.ziggfreed.common.party.board.PartyBoardValidator;
import com.ziggfreed.common.playerstats.StatsBootstrap;
import com.ziggfreed.common.playerstats.asset.StatValidator;
import com.ziggfreed.common.proc.ProcBootstrap;
import com.ziggfreed.common.proc.ProcValidator;
import com.ziggfreed.common.progress.asset.ProgressEditorDataSets;
import com.ziggfreed.common.repair.RepairBootstrap;
import com.ziggfreed.common.reputation.ReputationBootstrap;
import com.ziggfreed.common.reputation.ReputationValidator;
import com.ziggfreed.common.reward.CostumeRewardKind;
import com.ziggfreed.common.reward.EffectRewardKind;
import com.ziggfreed.common.rotation.SelectionStrategies;
import com.ziggfreed.common.rune.RuneBootstrap;
import com.ziggfreed.common.settings.PlayerSettings;
import com.ziggfreed.common.settings.page.CombatSettings;
import com.ziggfreed.common.settings.page.SettingsBootstrap;
import com.ziggfreed.common.stats.page.StatsPageBootstrap;
import com.ziggfreed.common.shop.asset.ShopConfig;
import com.ziggfreed.common.commerce.fold.CommerceOwnerBindings;
import com.ziggfreed.common.shop.asset.ShopEntryOwnerLayer;
import com.ziggfreed.common.shop.asset.ShopPoolConfig;
import com.ziggfreed.common.stats.StatTypeCeiling;
import com.ziggfreed.common.stats.EntityOwnerBootstrap;
import com.ziggfreed.common.stats.condition.ConditionBootstrap;
import com.ziggfreed.common.stats.condition.ConditionalStatValidator;
import com.ziggfreed.common.stats.gearset.GearSetValidator;
import com.ziggfreed.common.stats.gearset.GearSets;
import com.ziggfreed.common.stats.gearset.ZigGearSetPiecesChangedEvent;
import com.ziggfreed.common.stats.gearset.ZigGearSetTierChangedEvent;
import com.ziggfreed.common.usegate.UseGateValidator;
import com.ziggfreed.common.usegate.ZigUseGateRefusedEvent;
import com.ziggfreed.common.usegate.notice.UseGateNoticeBridge;
import com.ziggfreed.common.track.TrackBootstrap;
import com.ziggfreed.common.track.TrackValidator;
import com.ziggfreed.common.ui.hud.panel.HudPanels;
import com.ziggfreed.common.ui.hud.panel.HudSpotAsset;
import com.ziggfreed.common.ui.hud.panel.HudSpotConfig;
import com.ziggfreed.common.ui.hud.statbar.StatBarBootstrap;
import com.ziggfreed.common.ui.hud.command.ZigHudCommand;
import com.ziggfreed.common.ui.form.OwnerFormValidator;
import com.ziggfreed.common.ui.kit.ZigKitCommand;
import com.ziggfreed.common.ui.menu.command.ZigMenuCommand;
import com.ziggfreed.common.ui.owner.OwnerMenu;
import com.ziggfreed.common.ui.owner.OwnerMenuBootstrap;
import com.ziggfreed.common.ui.owner.OwnerText;
import com.ziggfreed.common.ui.owner.OwnerTile;
import com.ziggfreed.common.ui.route.RouteBootstrap;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.RetiredLibrarySettings;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.util.ZigScheduler;
import com.ziggfreed.common.validation.BootAudit;
import com.ziggfreed.common.world.BlockRulesBootstrap;
import com.ziggfreed.common.world.building.BuildBootstrap;
import com.ziggfreed.common.world.gather.GatherBootstrap;
import com.ziggfreed.common.world.gather.GatherOwnerBootstrap;
import com.ziggfreed.common.world.cache.BuriedCacheRewardKind;
import com.ziggfreed.common.world.growth.GrowthBootstrap;
import com.ziggfreed.common.world.growth.MomentSeedRewardKind;
import com.ziggfreed.common.world.guide.GuideBootstrap;
import com.ziggfreed.common.world.near.NearBootstrap;
import com.ziggfreed.common.pvp.PvpBootstrap;
import com.ziggfreed.common.spawn.SpawnBootstrap;
import com.ziggfreed.common.world.placed.PlacedBlockBootstrap;
import com.ziggfreed.common.world.stash.BlockStashBootstrap;
import com.ziggfreed.common.world.ignite.IgniteBootstrap;
import com.ziggfreed.common.world.mend.MendBootstrap;
import com.ziggfreed.common.world.pull.PullBootstrap;
import com.ziggfreed.common.world.pocket.PocketBootstrap;
import com.ziggfreed.common.world.recall.RecallBootstrap;
import com.ziggfreed.common.world.temp.TempBlocksBootstrap;

/**
 * Entry point for Ziggfreed Common, a shared, mod-agnostic Hytale utility mod.
 *
 * <p>It ships a set of stateless, config-free primitives ({@code sound/}, {@code camera/},
 * {@code util/}, {@code feedback/}, {@code ui/}) lifted from the MMO Skill Tree mod and the Kweebec
 * Nightmare minigame so that standalone Ziggfreed minigames (and eventually the MMO) can consume
 * one battle-tested implementation instead of re-deriving it per mod, PLUS the reusable
 * instance-experience framework (dialogues, instance presets, leaderboard layout, party settings,
 * multi-phase bosses, banded effects, encounter rules, prefab placements). There is NO MMO config,
 * no per-player component, and no Perfect Utils coupling here - the only dependency is the Hytale
 * server jar.
 *
 * <p>The static primitives register nothing (a consumer calls them directly), and the library's own
 * registrations live in per-module bootstraps this class calls in one authoritative order:
 * {@code GateBootstrap} + {@code MatchBootstrap} (zc-core), {@code LootDropsBootstrap} (zc-loot),
 * {@code EntityBootstrap} (zc-entity), {@code NpcBootstrap} (zc-dialogue),
 * {@code PlacedBlockBootstrap} + {@code BlockStashBootstrap} + {@code BlockRulesBootstrap} (zc-world), {@code CalendarBootstrap}
 * (zc-calendar), {@code ProgressionBootstrap} + {@code DialogueBootstrap} + {@code BonusRowBootstrap}
 * + {@code CalendarSweepBootstrap} + {@code ObjectiveBookBootstrap} + {@code TrainerBootstrap} (zc-objectives), and
 * {@code AlmanacBootstrap} (zc-almanac), {@code ReputationBootstrap} (zc-reputation), {@code TrackBootstrap}
 * and {@code ProcBootstrap} (zc-track) and {@code StatsBootstrap} (zc-stats). Each bootstrap lives in
 * the module that already sees
 * everything its phase wires, so the phase can be read and reasoned about without standing up the
 * whole plugin. What remains a ROOT-OWNED body is only what no single module can host, each phase
 * pinned by a specific line:
 * <ul>
 *   <li>{@link #registerDestinations()} - {@code NpcDestinations} alone is zc-dialogue's, but
 *       {@code CommerceDestinations.register()} pins the pair here: nothing in the library depends
 *       on zc-commerce, and commerce may never import dialogue (the reverse-edge ban in
 *       zc-commerce's build file), so no module can seed both;</li>
 *   <li>{@link FrameworkAssetRegistrar#registerAll} - the framework asset stores, owned at
 *       {@code Server/ZiggfreedCommon/<Type>/} exactly once; its registrations span the commerce,
 *       dialogue, progression and instance domains at once, and only this wiring root sees all of
 *       them;</li>
 *   <li>{@link #registerEditorDataSets()} - the Asset Editor pick lists; pinned by its
 *       {@code CommerceEditorDataSets} datasets (currencies, shops, shop pools, boards, selection
 *       types), which sit beside loot, progression and factor datasets no module could reach
 *       together with them;</li>
 *   <li>{@link #registerLootVocabulary()} - pinned by
 *       {@code EffectRewardKind.registerInto(RewardKinds.shared())}: {@link EffectRewardKind} and
 *       {@link CostumeRewardKind} live in this root module because the loot layer may never see the
 *       effect module, and no module can see the root;</li>
 *   <li>{@link #registerCommerce()} - pinned by
 *       {@code CommerceEngines.installGates(ProgressionDefaults::gateEvaluator)}: nothing in the
 *       library depends on zc-commerce, so no module sees commerce and objectives together;</li>
 *   <li>{@link #registerGearSetSeams()} - pinned by {@code GearSets.effects(NativeEffectUtil::apply,
 *       NativeEffectUtil::remove, NativeEffectUtil::has)} and by {@code gearset/GearSetNoticeBridge}: the gear-set engine
 *       (zc-entity) may never see the native-effect primitive (zc-effects) nor the feedback engine
 *       (zc-presentation), so the root fills its effect seam and answers its native events with the
 *       {@code Gear_Set_Tier} and {@code Gear_Set_Piece} moments; that bridge is a root file and
 *       decides nothing.</li>
 * </ul>
 * Both of the last two stay WHOLE rather than being split so an orphan line could move: the one
 * pinned line documents the constraint better than a phase scattered across two files would.
 *
 * <p><b>REGISTRATION ONLY (build-enforced).</b> This class registers, wires and populates; it never
 * DECIDES. The wiring root is the one place in the library where an edge between any two modules is
 * legal, so it will absorb any awkward dependency offered to it - and logic that settles here is
 * logic no module can be tested or reasoned about without standing up the whole plugin. When a
 * choice has to be made, it belongs in the module that owns it, behind a seam this class fills.
 * {@code RootRegistrationOnlyTest} fails the build on a loop, a {@code switch} or an {@code else}
 * here AND in every module's {@code *Bootstrap} - the rule follows registration code wherever it
 * lives; a try/catch guard, a null-or-early-return {@code if}, and a null-defaulting ternary all
 * pass. The escape hatch is {@code // ROOT-LOGIC-OK: <reason>} with a real reason, and reaching for
 * it should feel like a defeat.
 */
@Internal
public class ZiggfreedCommonPlugin extends JavaPlugin {

    /**
     * The library's logger, kept here as a convenience for anything already holding the plugin
     * class. It is the very same handle as {@link CommonLog#LOGGER} (same name, same backend), so
     * either route prints identical lines. Library code logs through {@code util.SafeLog} instead,
     * which needs no reference to the plugin entry point and never throws in a unit JVM.
     */
    public static final HytaleLogger LOGGER = CommonLog.LOGGER;

    private static ZiggfreedCommonPlugin instance;

    @Nonnull
    public static ZiggfreedCommonPlugin getInstance() {
        return instance;
    }

    public ZiggfreedCommonPlugin(@Nonnull JavaPluginInit init) {
        super(init);
        instance = this;
        SafeLog.info("ZiggfreedCommon initializing...");
    }

    @Override
    protected void setup() {
        // The family's scheduler thread first, so every setup phase and every consumer after it can schedule.
        ZigScheduler.start();
        // Settings this release no longer reads come out of the owner's files once, before anything reads one.
        RetiredLibrarySettings.run();
        // A companion pack older than a mod's floor for it is left out now, the earliest point the engine allows:
        // every pack in the mods folder is registered and none has loaded yet.
        PackFloorBootstrap.install(this);

        // Seed the shared destination vocabulary before the stores whose assets embed it, so no
        // read can reach a half-built vocabulary.
        registerDestinations();

        // Register the framework asset stores ONCE (common owns them at
        // Server/ZiggfreedCommon/<Type>/). The stateless static primitives still register
        // nothing - a consumer calls them directly.
        FrameworkAssetRegistrar.registerAll(this);

        registerEditorDataSets();
        // The gate epochs a kept requirement verdict is checked against: the boot that starts keeping, a
        // departing player, every permission change.
        GateBootstrap.install(this);
        // The shared matcher's ItemTag: and NpcGroup: keys: an item, NPC group or role load moves their answers, so a
        // track source or bonus row reads the assets as they stand.
        MatchBootstrap.install(this);
        registerLootVocabulary();
        // Our loot tables inside native drop lists: the ZigLootable container Type, before any drop list decodes.
        LootDropsBootstrap.install(this);
        registerLootCommand();
        registerCommerce();
        NpcBootstrap.setupPlacementEngine(this);
        DialogueBootstrap.registerActiveObjectiveHeader();
        EntityBootstrap.registerPerformerIdentity(this);
        EntityBootstrap.registerCreatureTamers(this);
        EntityBootstrap.registerCreatureActions();
        EntityBootstrap.registerFlairs(this);
        FlairBootstrap.registerFlairRewards(this);
        EntityBootstrap.registerTitles(this);
        TitleBootstrap.registerTitles(this);
        EntityBootstrap.registerLooks(this);
        LookBootstrap.registerLooks(this);
        NpcBootstrap.setupTalkCredit(this);
        NpcBootstrap.registerWorldLifecycle(this);
        EntityBootstrap.registerPlayerIdentity(this);
        EntityBootstrap.registerOverheadIndicators(this);
        // What makes a stamped stat real: the equip bridge turns a held / worn / offhand stack's
        // stored entries into modifiers on the entity, and takes them off again with the item. It is
        // installed here so a server running this library and nothing else still gets working
        // stamped gear; a consumer hangs its own post-apply work on the installed instance rather
        // than installing a second one, which would double every bonus.
        EntityBootstrap.installEquipStatBridge(this);
        // Set bonuses hang on that same bridge: one post-apply listener, never a fourth trigger.
        EntityBootstrap.installGearSets(this);
        // What a page calls those, and the effects on a player: each engine that writes a stat names itself once.
        EntityBootstrap.registerStatGivers();
        // Per-type damage bonuses: gear raising DamageBonus_<Type> stats hits harder with that type, through
        // hidden native outgoing-damage effects kept in step every tick (summed with Enrage as vanilla sums
        // it), and the per-hit route step for the lines a consumer keys on how a hit was dealt.
        EntityBootstrap.installTypedDamageBonuses(this);
        OutgoingBootstrap.install(this);
        // Use gates: a break, a hit or a piece of armor a gate refuses does not happen, and the player is told
        // why. The cancels register here, before the progression producers that order themselves after them.
        EntityBootstrap.installUseGates(this);
        registerUseGateNotice();
        // The grant kinds a pick (and later a class or a perk) pays: Stat, a native stat modifier, into the
        // native grant union before any asset decodes.
        EntityBootstrap.registerGrants(this);
        // Weak spots: the hit step (a headshot, a backstab, a foe in a stun, a freeze or a launch, a foe low enough)
        // and the ZigGrounded condition that ends Zig_Airborne on landing, before any asset decodes; it orders itself
        // after the use gate and the route step above.
        WeakSpotBootstrap.install(this);
        // The repair kit page over the game's own ItemRepair id: RepairKeep and RepairSpare, before any asset decodes.
        RepairBootstrap.install(this);
        // Crits and lifesteal (R865, R866): the crit step right after the weak spot's, for any attacker raising
        // CritChance, and the lifesteal step once a hit is applied, for any attacker raising Lifesteal.
        OnHitBootstrap.install(this);
        // PvP hits (SK18): a disarmed attacker's hits cancelled and its tagged chains refused, and a player's hit on
        // another player cut by the victim's PvpResist and PvpKnockbackResist, after the crit step.
        PvpHitBootstrap.install(this);
        // Conditional stats (R757): the library's entity conditions into the engine's condition map, the holder pass,
        // the first-hit record and the damage and healing terms a conditional stat pays through, before any asset
        // decodes and after the route step it adds to.
        ConditionBootstrap.install(this);
        // The one stat-to-effect pass every carrier takes (players every tick, creatures a few times a second, R860),
        // ordered after the conditional holder pass registered just above: the outgoing, resistance and movement
        // families each add their channel to it from their own bootstrap.
        StatSyncBootstrap.install(this);
        registerGearSetSeams();
        CostumeBootstrap.registerCostumes(this);
        // Crowd control: the ZigStun, ZigTaunt, ZigAggroDrop and ZigAggroSuppress Types before any asset decodes,
        // and the per-world aggro windows with their attitude provider and sweep.
        ControlBootstrap.install(this);
        // Ground zones: the ZigGround deployable config, the ZigPlaceGround Type and the ZigInGround condition, before
        // any spawner, chain or condition decodes.
        GroundBootstrap.install(this);
        // Held unlocks: the recipes, flairs and titles a player holds while a file's Requires holds, kept at their
        // ready settle and every gate move.
        HeldUnlockBootstrap.install(this);
        // Duels: a consented one-on-one fight where the world's PvP is off, ending before anyone falls.
        DuelBootstrap.install(this);
        // War cries: a creature wearing an effect tagged ZigWarCry shouts and rallies the foes round it.
        WarCryBootstrap.install(this);
        // Timed buffs on the native buff bar: the per-player slot record (unconditional, so a saved one
        // always reads back) and the ready and respawn refreshes, inert until a consumer registers a source.
        BuffBootstrap.install(this);
        // Rune lines a mod opens on the game's rune screen: the per-player record of the supports socketed in each,
        // registered before any world loads so a save carrying it reads back, and its connect hook.
        RuneBootstrap.install(this);
        // Per-type damage resistance: gear raising DamageResist_<Type> stats takes less of that type,
        // through a hidden native resistance effect kept in step with the stat every tick.
        ResistBootstrap.install(this);
        // The one landing watch (an effect landing, refreshed or ended, on every living carrier), and effect length by
        // stats as its first reader: an effect family's Duration rule (a stat of whoever put the effect on, one of
        // whoever carries it) and a kind of control's longest hold, read as each effect lands.
        LandingBootstrap.install(this);
        DurationBootstrap.install(this);
        // Speed and knockback: gear raising MoveSpeed or KnockbackResist moves the player faster or shrugs off
        // knockback, through one hidden native effect per channel kept in step with the stat every tick.
        MovementBootstrap.install(this);
        // Health and mana regeneration: the Regen_Health and Regen_Mana stats paid every tick, health paused for
        // 15 seconds after a hit.
        RegenBootstrap.install(this);
        // Pools an owner tunes: a ZigOwnerPool-tagged stat (Energy) takes the owner's maximum and refill from
        // stat-pools.json onto the native stat at every stat load, and the file is bound for the Stat Pools screen.
        EntityBootstrap.installStatPools(this);
        // Recent hostile damage: what creatures' hits took from each player in the last ten seconds, the most a heal
        // given there is credited for (healing XP, a quest's health healed), forgotten at death and departure.
        HealCreditBootstrap.install(this);
        PlacedBlockBootstrap.setupPlacedBlockLedger(this);
        BlockStashBootstrap.registerBlockStash(this);
        // Temporary blocks (a wall of cover put down through the engine's own place path): their per-block record,
        // registered before any world loads, and the sweep that crumbles each one when its time is up.
        TempBlocksBootstrap.install(this);
        // Recalls (home to the bed or the spawn, or to a mark): the saved marks record, before any world loads, and
        // the ZigRecall Type.
        RecallBootstrap.install(this);
        // Pockets (a player's own small container that opens anywhere): the saved record, before any world loads, the
        // Pocket destination, and the Claims tab's rows for a pocket its player can no longer use.
        PocketBootstrap.install(this);
        // The ZigMendHeld Type: durability given back to the item in hand, through the engine's own write.
        MendBootstrap.install(this);
        // Whose a loose item is (a player's drop or death spill), which every item pull asks first.
        PullBootstrap.install(this);
        // The ZigIgnite Type: lights that are out (a block in its Off state) turned back on.
        IgniteBootstrap.install(this);
        // A gameplay config's ZigBlockRules group (CreativeOnlyBreaking, which zc's dungeon config writes)
        // registers before any gameplay config decodes, with the systems that enforce it.
        BlockRulesBootstrap.registerBlockRules(this);
        // The gather and build steps (block speed, tool care, thrift, growth, the gather shapes), ordered after
        // the block rules' refusals they read.
        GatherBootstrap.install(this);
        // The block conditions (ZigBlocksNear, ZigAwayFromRecentBreaks) into the engine's condition map before any
        // asset decodes, and the forgetting of a departing player's remembered breaks.
        NearBootstrap.install(this);
        // The growth pieces (the ZigGrow, ZigPlant and ZigReplant Types, the growth marks on the chunk sections, the
        // tree readings, the farming watch behind a block come ready) and the ground guides and buried caches (the
        // ZigGroundGuide Type, the cache record, the dig), each before any asset decodes and any world loads.
        GrowthBootstrap.install(this);
        GuideBootstrap.install(this);
        // The building rules (shapes, crumbling, mirrors, air placing, blueprints, turns, the guard, the mark) and
        // the builder's square's Type, ordered after thrift, whose spare a laid block reads.
        BuildBootstrap.install(this);
        // The PvP ledger (SK18): the Plugin.ZigPvp group before any gameplay config decodes, the per-player record,
        // the hit tally, the death's credits and bounties, the ZigGrudge condition and the PvP readings.
        PvpBootstrap.install(this);
        // Where a creature is found (the @found: text argument): the reading rebuilds when a spawn asset loads.
        SpawnBootstrap.install(this);
        // The yearly calendar declares its feature switches, its two readings and the occurrence slot
        // here, before the progression runtime is set up over content that gates on them.
        CalendarBootstrap.install(this);
        CalendarSweepBootstrap.registerPlacementSweeps(this);
        CalendarSweepBootstrap.registerBoostTiles();
        CalendarSweepBootstrap.registerHubRefresh();
        ProgressionBootstrap.setupProgressionRuntime(this);
        ProgressInteractionsBootstrap.registerProgressInteractions(this);
        // Hytale's own Objectives count the library's moments and pay through its reward kinds: the ZigMoment task
        // and the ZigRewards and ZigTrack completions, registered once the Objectives plugin has set up (the
        // manifest's OptionalDependencies), proved, and fed by a library-default moment listener.
        NativeObjectivesBootstrap.registerObjectiveTypes(this);
        ProgressionBootstrap.registerFeedbackMoments();
        BonusRowBootstrap.registerReactions();
        BonusRowBootstrap.registerDropCredit(this);
        BonusRowBootstrap.registerFindNotes(this);
        BonusRowBootstrap.registerOwnerFile();
        LootOwnerBootstrap.registerOwnerFiles();
        EntityOwnerBootstrap.registerOwnerFiles();
        GatherOwnerBootstrap.registerOwnerFiles();
        // What a break and a harvest remember about their blocks: the harvest's block (its state, place and time
        // full) read off the engine's use of it, and each break offered to the recent-break memory.
        BlockMomentBootstrap.install(this);
        DialogueBootstrap.registerDialogueVocabulary();
        DialogueBootstrap.registerDialogueMemories(this);
        DialogueBootstrap.registerDialogueAudit(this);
        ProgressionBootstrap.registerQuestListHost();
        ObjectiveBookBootstrap.registerMenu();
        ObjectivesSettingsBootstrap.registerSections();
        ObjectivesSettingsBootstrap.registerOwnerFiles();
        EncounterBootstrap.install(this);
        registerEncounterSeams();
        InstanceBootstrap.installEncounterLeaderboard(this);
        InstanceBootstrap.registerRecords();
        InstanceBootstrap.installStatBoard();
        InstanceBootstrap.installClaims(this);
        InstanceBootstrap.installSpoils(this);
        InstanceBootstrap.registerParty(this);
        InstanceBootstrap.registerDungeons(this);
        // The temple hub: its world generator Type, the Instance and Overworld destinations its doors open, and its
        // map markers as a copy starts; then the seams only this root can fill (the placement engine's hub spots).
        InstanceBootstrap.registerHub(this);
        registerHubSeams();
        // The dungeon room kit: the ZigCheckpoint and ZigRunMilestone trigger-volume effects, before any volume or
        // prefab decodes, and the death count a run's results read.
        InstanceBootstrap.registerRoomKit(this);
        InstanceBootstrap.registerPortalDungeons(this);
        // The shared progress-bar panels on every player: a row is created by the mod that reports
        // a value moved and dressed by what it said, and this only attaches the panels and takes
        // them down again. What a player said about their own HUD, and the page and command that
        // say it, are registered right after, beside the panels they move.
        HudPanels.install(this);
        // The stat bars: one bar per file under StatBars/ for any stat the game draws no bar for (a pool such as
        // Energy), attached to every player at ready, read and repainted a few times a second.
        StatBarBootstrap.install(this);
        registerHudSettings();
        registerMenu();
        registerKitGallery();
        // The owner menu (/zigadmin): its command, the library's section and its owner screens' tiles; every owner
        // form joins on its own from its store, and a consumer adds its section and tiles at its own setup.
        registerOwnerMenu();
        // The Settings tab: its destination, its tab on the rail after Records, and the library's own
        // Notifications and Combat sections. zc-objectives fills the quest tracker and title sections from its own
        // bootstrap; a consumer adds its sections with ZigSettings.consumer.
        SettingsBootstrap.registerPage();
        // Your Stats: its destination, its tab on the rail after Achievements, and the player's stats as its first source;
        // another module lists something beside them with StatPageSources.register.
        StatsPageBootstrap.registerPage();
        registerCritWordSeams();
        // The Almanac: its per-player record and connect hook, the owner's switch and its feature, its
        // destination, its moment counter and the /zigalmanac family. Its page store is registered with
        // the other framework stores.
        AlmanacBootstrap.install(this);
        // A page's roll names a title by the title store's own name, which lives where the titles do.
        AlmanacTitles.nameWith(ZigTitles::nameOf);
        // Reputation: the per-player record of Beyond rewards waiting and its connect hook, the owner's switch,
        // the two readings, the Reputation reward kind, the kill table on the shared moment stream, the rank
        // check at login, and the once-at-boot log of broken reputation files. Its companion store is
        // registered with the other framework stores.
        ReputationBootstrap.install(this);
        // Tracks: the per-player record of every climb and its connect hook, the player store every read and
        // write goes through, the four readings, the Track reward kind and the native ZigTrack reward Type, the
        // track objective names, the settle at every ready and the /zigtrack family. Its three stores are
        // registered with the other framework stores.
        TrackBootstrap.install(this);
        // Procs, counters and held effects (zc-track's proc/): the systems behind a hit taken or blocked, the player's
        // own dodge, guard and cast, a landing and a crouch held still; the reaction on the hit, kill, break and harvest
        // moments; the counters' reading; the holder pass. Their three stores are registered with the other framework
        // stores.
        ProcBootstrap.install(this);
        // Trainers: the trainer page's parts (a placement's Trainer.Sections read against them), the Trainer
        // destination and the native ZigOpenTrainer interaction Type before any asset decodes, and zc-track's
        // PickTrainers seam filled from the placement store, so a pick whose trainers are off is learned on its track.
        TrainerBootstrap.install(this);
        // The player stat store: the per-player record, registered before any world loads so it reads
        // off entities saved carrying it, and its connect hook; the owner's switch, the moment counter,
        // the death and playtime systems, the board's ready re-sync, the library's default counter
        // source and the /zigstats family. Its stat file store is registered with the other framework
        // stores.
        StatsBootstrap.install(this);
        // The server content pack (mods/ServerContent), where every in-game editor saves: found or made here, its
        // typed words registered before the start's catalogue load, the /zigpack family, and its load order kept
        // after every other pack at boot. A pack made this session registers at start().
        ServerContentBootstrap.install(this);
        // The authoring kit every in-game editor builds on: the ZigAuthoringTool interaction Type the creative
        // Authoring Tools tab's tools run (registered before any item decodes), the Inspect Tool and its wizard, and
        // /zigauthor. The tab, the tools and their root interaction are assets zc-presentation ships.
        AuthoringBootstrap.install(this);
        // The ZigOpen interaction Type (zc-presentation's ui/route), registered before any asset decodes: a block, a pad
        // or an item opens any destination a mod registered, in the same words a placement's press-F writes. The temple
        // hub's pads are zc-instance assets that run it.
        RouteBootstrap.install(this);
        // The quest editor on that kit: the Quest wizard and the Quest Tool, which the progression admin page and
        // /zigauthor open too. Its tool item is an asset zc-objectives ships.
        QuestEditorBootstrap.install();
        // The achievement editor on the same kit: the Achievement wizard and the Achievement Tool, which the
        // progression admin page and /zigauthor open too. Its tool item is an asset zc-objectives ships.
        AchievementEditorBootstrap.install();
        // The once-at-boot checks (the boot audit a headless dev boot asks for), on BootEvent: every
        // store has folded and every mod has registered its vocabulary by then.
        registerBootChecks();

        SafeLog.info("ZiggfreedCommon setup complete (framework stores + shared primitives available).");
    }

    /**
     * Seed the two destinations every server has - a conversation and a character's quest list - into
     * the shared routing vocabulary.
     *
     * <p>It runs in {@code setup()} because a file naming a destination {@code Type} nothing has
     * registered fails to load, and assets are read only after every plugin's setup has returned.
     * Both belong to common rather than to a consumer: the library owns the dialogue engine, and the
     * quest list routes to whatever quest UI registered a host, which is nothing to wire where none
     * did.
     */
    private void registerDestinations() {
        try {
            NpcDestinations.register();
            CommerceDestinations.register();
        } catch (Throwable t) {
            SafeLog.warn("[destination] could not seed the generic destinations", t);
        }
    }

    /**
     * Serve the Asset Editor pick lists for the fields that name a FACTOR id, so an author picks a
     * factor from the vocabulary actually present on this server rather than typing one.
     *
     * <p>Both datasets answer the same union - the process-wide placement vocabulary plus every
     * asset-defined factor - because that union is the whole of what common can enumerate from
     * here. A factor a mod registers into its OWN per-consumer registry appears once that mod also
     * claims it in the shared placement facade, which is the only place the ids are process-wide.
     * The dropdown is a convenience either way: a hand-written JSON never passes through the editor,
     * so the validators stay the real check, and a free-typed id still resolves.
     */
    private void registerEditorDataSets() {
        EditorDataSets.live(getEventRegistry(), EditorDataSets.PLACEMENT_FACTORS,
                ZiggfreedCommonPlugin::factorVocabulary);
        EditorDataSets.live(getEventRegistry(), LootEditorDataSets.LOOTABLES,
                LootEditorDataSets::lootableIds);
        EditorDataSets.live(getEventRegistry(), LootEditorDataSets.ROLL_POOLS,
                LootEditorDataSets::rollPoolIds);
        EditorDataSets.live(getEventRegistry(), EditorDataSets.FACTORS,
                ZiggfreedCommonPlugin::factorVocabulary);
        // The objective and reward kinds: the one shared vocabulary of each (a kind a mod registers, or a
        // kind file that folds, is listed with nothing more to do) plus any private registry a consumer
        // advertises. The reward list is served once, under the one id the loot layer and the progression
        // rows both name.
        EditorDataSets.live(getEventRegistry(), ProgressEditorDataSets.OBJECTIVE_KINDS,
                ProgressEditorDataSets::objectiveKindIds);
        EditorDataSets.live(getEventRegistry(), ProgressEditorDataSets.REWARD_KINDS,
                ProgressEditorDataSets::rewardKindIds);
        // The character ids a quest's giver, its hand-in and a talk step name, off every character file and
        // placement, so an author picks the NPC that offers a quest.
        EditorDataSets.live(getEventRegistry(), EditorDataSets.NPC_IDS, NpcIdentities::allDeclaredNpcIds);
        // Every asset type's loaded ids (ziggfreedcommon:ids/<Type>), the suggestions a step's Target offers, where
        // a name pattern or a set key must stay typeable.
        EditorDataSets.serveAssetIds(getEventRegistry());
        // The commerce pick lists answer off the folded content itself, so an author picks a wallet,
        // a storefront, a shelf or a board that this server genuinely has - and a pack loaded later
        // simply widens the next answer.
        EditorDataSets.live(getEventRegistry(), CommerceEditorDataSets.CURRENCIES,
                CurrencyConfig.getInstance()::ids);
        EditorDataSets.live(getEventRegistry(), CommerceEditorDataSets.SHOPS,
                ShopConfig.getInstance()::ids);
        EditorDataSets.live(getEventRegistry(), CommerceEditorDataSets.SHOP_POOLS,
                ShopPoolConfig.getInstance()::ids);
        EditorDataSets.live(getEventRegistry(), CommerceEditorDataSets.BOARDS,
                BoardConfig.getInstance()::ids);
        EditorDataSets.live(getEventRegistry(), CommerceEditorDataSets.SELECTION_TYPES,
                SelectionStrategies::types);
        // A panel's Placement is picked from the spots any layer authored, so an author never
        // retypes a spot id; a pack loaded later simply widens the next answer.
        EditorDataSets.live(getEventRegistry(), HudSpotAsset.EDITOR_DATA_SET,
                HudSpotConfig.getInstance()::ids);
    }

    /** Every factor id an author can name here: registered placement providers plus derived assets. */
    @Nonnull
    private static Collection<String> factorVocabulary() {
        Set<String> ids = new TreeSet<>(PlacementFactorRegistry.registeredIds());
        ids.addAll(DerivedFactorConfig.getInstance().definedIds());
        return ids;
    }

    /**
     * The loot vocabulary a bare server starts with: the three framework reward kinds, the droplist
     * kind (a native drop table rolled onto the ground), the moment-item kind (another of the stack a
     * pass is about, collected by that pass), the reward-chest kind (a reward chest the pass stands where
     * its kill or break happened, collected by that pass), the effect and costume kinds (registered from up here
     * because the loot layer must never see the effect module), the stack-metadata stamper every
     * stamp writes through until a richer mod replaces it, and the default overflow policy - an item
     * reward that does not fit the bag drops on the ground at the player's feet through the one
     * tick-safe spawn seam ({@link FeetDropOverflow}), so a full inventory means a pickup, not a
     * lost reward. Each is a DEFAULT: a consumer's own registration, made in its setup after this
     * one, replaces it.
     *
     * <p>These are the JAVA half of the vocabulary. Kinds written as files
     * ({@code Server/ZiggfreedCommon/RewardKinds/}) join the same table from
     * {@link FrameworkAssetRegistrar}, once the stores have loaded and every consumer's own setup has
     * had its say - which is what lets an owner's file take a kind over from the mod that shipped it.
     *
     * <p>The two rolling kinds ({@code Lootable} and {@code Stamped_Item}) also need the READ
     * vocabulary their gates and chances are written against, or every one of those gates fails
     * closed and a rolled reward pays out only its ungated rolls. They are pointed at a registry
     * carrying the portable {@code hytale:} standard library plus the two instance readings a run's
     * score and outcome are asked through, so a table authored anywhere on the server resolves the
     * same ids it would inside a run.
     */
    private void registerLootVocabulary() {
        LootRewardKinds.registerInto(RewardKinds.shared());
        DroplistRewardKind.registerInto(RewardKinds.shared());
        MomentItems.registerInto(RewardKinds.shared());
        MomentSeedRewardKind.registerInto(RewardKinds.shared());
        BuriedCacheRewardKind.registerInto(RewardKinds.shared());
        ChestSite.registerInto(RewardKinds.shared());
        EffectRewardKind.registerInto(RewardKinds.shared());
        CostumeRewardKind.registerInto(RewardKinds.shared());
        LootRewardKinds.factors(lootFactorVocabulary());
        LootRewardKinds.overflow(new FeetDropOverflow());
        // A Lootable reward reads as its table (named by its id when it authors no name) and lists what it
        // pays on hover, unless the table sets PlainBundle; an unknown table reads as the generic bundle.
        RewardChips.contributeDescriber(LootablePreview.describer());
        StamperRegistry.register(new StackStatsStamper());
        // The stamped points an item carries, as a factor every vocabulary on the server resolves:
        // read through whichever stamper is active, and answered only where a moment carries an item.
        StampFactors.contribute();
        // What an authored Cue MEANS, for every consumer at once: the cue id IS the FeedbackMoment
        // id. This wiring lives here rather than in either module because loot and presentation are
        // sibling modules that cannot see each other, and this root is the one place that sees both.
        // The mapping is the identity, so a table writes "Cue": "X", a FeedbackMoments/X.json says
        // what X does, and nothing anywhere needs Java. A consumer wanting something richer replaces
        // the presenter; a cue nobody authored a moment for does nothing, which is the feedback
        // engine's own rule.
        LootCues.register((cueId, subject, sourceId) -> FeedbackEngine.fire(cueId, subject, Map.of()));
    }

    /**
     * The factor vocabulary a rolled reward reads through: the portable engine readings about the
     * receiving player, plus the two instance readings ({@code instance_score} / {@code instance_win}),
     * which answer only where the asking moment carried a run outcome and stay unanswerable - so
     * fail-closed - everywhere else.
     */
    @Nonnull
    private static FactorRegistry lootFactorVocabulary() {
        FactorRegistry registry = new FactorRegistry("loot");
        HytaleFactors.registerInto(registry, LootFactors.OWNER);
        LootFactors.registerInto(registry, LootFactors.OWNER);
        return registry;
    }

    /**
     * The economy a bare server starts with: the per-player component its state is kept on, the
     * component-backed store over it, the currency engine over whatever wallets the packs authored,
     * the reward kind that pays one, and the admin command family that drives all of them.
     *
     * <p>The component TYPE is registered here and unconditionally, because a component type
     * registered after a world has loaded cannot be read off entities saved carrying it - whether a
     * consumer ends up installing its own store is a question that cannot wait for. Attaching one is
     * conditional, and that decision belongs to the module (see {@code CommerceDefaults}).
     *
     * <p>The kind is UNPREFIXED and registered from up here for the same reason the effect kind is:
     * the loot layer sits underneath everything that pays out and must never reach sideways into a
     * domain, so it keeps a hole where a wallet grant would be and this layer - which can see both
     * ends - fills it.
     *
     * <p>The commands belong to the library because the module that owns an engine owns the commands
     * that drive it: every verb reads and writes through the same catalogues, currency engine and
     * state store the pages and the payouts use. A consumer wanting its own spelling registers an
     * alias that calls through, never a second implementation. Their permission nodes are derived
     * and enforced by the engine itself, so no check is written anywhere in the family.
     *
     * <p>The chip reading is contributed beside the kind for the same reason the kind is registered
     * here: a {@code Currency} reward reads as its wallet's own name and icon on every surface at
     * once, so no reward ever authors a display key for a wallet that already knows what it is
     * called.
     *
     * <p>The gate seam is filled with the evaluator the progression runtime's defaults build, so a
     * shop lock and a quest lock answer one {@code Requires} block the same way. It is a supplier
     * read per gate: a consumer that installs its own evaluator at its own setup replaces this one,
     * and until the defaults have registered the seam answers its fail-closed default.
     *
     * <p>The content audit runs once per boot at first player ready, like the placement audit and
     * for the same reason: its checks ask other stores and open registries whether an id exists, and
     * only by then have every store folded and every mod's {@code setup()} run. A headless dev boot's
     * {@code BootAudit} switch claims that same once-per-boot pass at {@code BootEvent} instead.
     *
     * <p>Installing the defaults here is safe rather than a clobber because every consumer declares
     * this library as a dependency, so the server loads it first and a consumer that keeps this state
     * itself replaces both in its own {@code setup()}.
     */
    /**
     * What a player has chosen for their own screen, and the verbs that change it: the per-player
     * {@code PlayerSettingsComponent} (a spot and a Show per surface, the switch over every bar panel, the
     * notification level), registered here BEFORE any world loads so it reads off entities saved carrying
     * it (2.1.0's HUD preferences included), and the {@code /zighud} family.
     */
    private void registerHudSettings() {
        try {
            PlayerSettings.install(this);
            getCommandRegistry().registerCommand(new ZigHudCommand());
        } catch (Throwable t) {
            SafeLog.warn("[hud] HUD settings wiring failed", t);
        }
    }

    /**
     * {@code /ziggui}, the shared menu's way in for every player. The menu's tabs are filled by the
     * modules that own their screens (their bootstraps, called in this setup); a consumer adds its own
     * section at its own setup.
     */
    private void registerMenu() {
        try {
            getCommandRegistry().registerCommand(new ZigMenuCommand());
        } catch (Throwable t) {
            SafeLog.warn("[menu] /ziggui could not be registered", t);
        }
    }

    /**
     * {@code /zigkit}, the page kit's owner verbs: {@code gallery} opens the kit gallery, every piece of the kit in
     * every state on the band and on the panel frame, behind the engine's own node for the verb.
     */
    private void registerKitGallery() {
        try {
            getCommandRegistry().registerCommand(new ZigKitCommand());
        } catch (Throwable t) {
            SafeLog.warn("[kit] /zigkit could not be registered", t);
        }
    }

    /**
     * The owner menu, {@code /zigadmin}: zc-presentation's bootstrap registers the command, the library's section and
     * its own HUD layout tile; the tiles of the library's other owner screens are wired here, the one place that sees
     * their modules (the progression switches, the use gates and the kill drops in zc-objectives, the NPC placements in
     * zc-dialogue).
     * Each opens through its page's own audience seam, which defaults to the owner audience.
     */
    private void registerOwnerMenu() {
        try {
            OwnerMenuBootstrap.install(this);
            OwnerMenu.add(OwnerTile.screen(OwnerMenu.LIBRARY, "ziggfreedcommon:progression",
                            OwnerText.line("tile.progression.title"),
                            viewer -> ProgressionAdminPages.open(viewer.store(), viewer.ref(), viewer.player()))
                    .order(10).line(OwnerText.line("tile.progression.line")).icon("Objective_Bounty"));
            OwnerMenu.add(OwnerTile.screen(OwnerMenu.LIBRARY, "ziggfreedcommon:use_gates",
                            OwnerText.line("tile.usegates.title"),
                            viewer -> UseGateAdminPages.open(viewer.store(), viewer.ref(), viewer.player()))
                    .order(20).line(OwnerText.line("tile.usegates.line")).icon("Tool_Pickaxe_Iron"));
            OwnerMenu.add(OwnerTile.screen(OwnerMenu.LIBRARY, "ziggfreedcommon:npc_placements",
                            OwnerText.line("tile.placements.title"),
                            viewer -> NpcPlacementAdminPages.open(viewer.store(), viewer.ref(), viewer.player()))
                    .order(30).line(OwnerText.line("tile.placements.line")).icon("Furniture_Crude_Sign"));
            OwnerMenu.add(OwnerTile.screen(OwnerMenu.LIBRARY, "ziggfreedcommon:kill_drops",
                            OwnerText.line("tile.killdrops.title"),
                            viewer -> KillDropsAdminPages.open(viewer.store(), viewer.ref(), viewer.player()))
                    .order(40).line(OwnerText.line("tile.killdrops.line")).icon("Deco_Bone_Pile"));
        } catch (Throwable t) {
            SafeLog.warn("[owner] the owner menu could not be registered", t);
        }
    }

    /**
     * The {@code /zigloot} family, whose {@code validate} verb audits every loaded loot table against
     * the reward kinds this server pays. On demand only, never a boot pass outside a headless dev boot's
     * {@code BootAudit} switch ({@link #registerBootChecks()}): a consumer that audits the tables at its
     * own boot already prints every line, and a second pass would double them.
     */
    private void registerLootCommand() {
        try {
            getCommandRegistry().registerCommand(new ZigLootCommand());
        } catch (Throwable t) {
            SafeLog.warn("[loot] loot command wiring failed", t);
        }
    }

    private void registerCommerce() {
        try {
            CommerceComponent.register(getEntityStoreRegistry());
            CommerceDefaults.install(this);
            CurrencyRewardKind.registerInto(RewardKinds.shared());
            RewardChips.contribute(CurrencyChipReading.source());
            // A step about a wallet or a board is drawn with that wallet's or board's own icon. The
            // kind's file says which a step is about; only this module knows what either looks like.
            // Registered at LIBRARY-DEFAULT rank: CommercePages.OWNER is this library's own name, and
            // registering it as a consumer here would lock that name into consumer rank for every
            // other module publishing under it too (the shared quest fold and the bounty contracts
            // both publish as this same owner), turning what should be a silently-outranked default
            // into a same-rank clash with an actual consumer mod.
            ProgressionRuntime.defaults(CommercePages.OWNER).iconSource(CommerceStepIcons.source());
            CommerceEngines.installGates(ProgressionDefaults::gateEvaluator);
            // The offers' owner file (shop-entries.json), edited one offer at a time on the Shop Offers screen and
            // folded again after each write.
            OwnerFileBindings.register(ShopEntryOwnerLayer.binding(CommerceCatalogs::refreshShops));
            CommerceOwnerBindings.all().forEach(OwnerFileBindings::register);
            getCommandRegistry().registerCommand(new ZigCommerceCommand());
            getEventRegistry().registerGlobal(PlayerReadyEvent.class,
                    event -> CommerceAudit.runLateAudit());
        } catch (Throwable t) {
            SafeLog.warn("[commerce] economy wiring failed", t);
        }
    }

    /**
     * The questions the encounter module cannot answer alone, each answered by the progression
     * runtime that already owns the answer: who a non-player attacker acts for (the composed kill
     * attribution every kill producer asks) and who a player IS to the engines that pay and notify
     * them (the registered subject source, so a consumer's own handle and its notification
     * preferences reach an encounter payout exactly as they reach a quest payout). Each is read LIVE
     * at the moment of asking, because a consumer registers its own parts in its own setup, after
     * this one. An offline participant needs no answer: every encounter payout is a Claim, which
     * waits for them. Pinned here because the
     * encounter module may never import the progression modules: this root is the one place that
     * sees both. The party-power seam has no library answer and stays for a companion to fill.
     * The same root hands the encounter audit the placement engine's role references (which
     * placement stands which role), so a script named after a placed role is reported by the
     * placement that names it.
     */
    private void registerEncounterSeams() {
        try {
            EncounterSeams.fillAttribution((store, attackerRef) ->
                    ProgressionRuntime.killAttribution().actsFor(store, attackerRef));
            EncounterSeams.fillSubjectSource((store, ref) -> ProgressionRuntime.subjects().questSubject(store, ref));
            EncounterAudit.addRoleNameSource("placement", NpcPlacementConfig.getInstance()::rolesByPlacement);
        } catch (Throwable t) {
            SafeLog.warn("[encounter] seam wiring failed", t);
        }
    }

    /**
     * The hub's named spots span two modules that cannot see each other: an NPC placement (zc-dialogue) stands on a
     * spot of a hub district (zc-instance) through the {@code ziggfreedcommon:hub} anchor provider, which the root
     * registers as a plain type adapter over {@code HubAnchors.resolve} and {@code whyAbsent}, and the hub audit
     * reads which placements stand on hub spots, and whether each is switched on, off the placement store. Neither
     * side decides anything here.
     */
    private void registerHubSeams() {
        try {
            AnchorResolverRegistry.register(HubAnchors.PROVIDER, HubAnchors.OWNER,
                    new AnchorResolverRegistry.AnchorResolver() {
                        @Nonnull
                        @Override
                        public List<AnchorPosition> resolve(@Nonnull AnchorResolverRegistry.AnchorRequest request) {
                            return HubAnchors.resolve(request.world(), request.params()).stream()
                                    .map(spot -> new AnchorPosition(AnchorPosition.AnchorKind.CUSTOM,
                                            HubAnchors.instanceId(spot), spot.x(), spot.y(), spot.z(), spot.yaw()))
                                    .toList();
                        }

                        @Nullable
                        @Override
                        public String whyAbsent(@Nonnull AnchorResolverRegistry.AnchorRequest request) {
                            return HubAnchors.whyAbsent(request.world(), request.params());
                        }
                    });
            HubValidator.placementAnchors(() -> NpcPlacementConfig.getInstance().customAnchorParams(HubAnchors.PROVIDER));
            HubValidator.placementSwitchedOn(NpcPlacementConfig.getInstance()::isSwitchedOn);
            HubValidator.placementWaitsOnDistrict((placement, district) ->
                    NpcPlacementConfig.getInstance().waitsOnReading(placement, HubStanding.FACTOR, district));
        } catch (Throwable t) {
            SafeLog.warn("[hub] the hub's spots could not be handed to the placement engine", t);
        }
    }

    /**
     * The critical hit word (R896) spans two modules that cannot see each other: the crit step (zc-entity) asks each
     * attacker's own Settings switch (zc-presentation), and the Settings tab offers that switch only while the owner's
     * {@code CritText} is on.
     */
    private void registerCritWordSeams() {
        try {
            Crits.installWordRule(PlayerSettings::critWord);
            CombatSettings.installOffered(() -> WeakSpotSettingsConfig.getInstance().settings().critTextEnabled());
        } catch (Throwable t) {
            SafeLog.warn("[crit] the critical hit word's seams failed", t);
        }
    }

    /**
     * What the gear-set engine cannot do alone: put a tier's {@code Effect} on, take it off and look
     * for it on the entity (the native-effect primitive lives in zc-effects, which zc-entity may
     * never import), and turn a tier flip or a piece going on into a notice (the feedback engine
     * lives in zc-presentation, likewise out of reach).
     * The root fills the effect seam with the primitive's three method references and hangs the
     * notice bridge on the engine's two native events; both sides keep their module boundary.
     */
    private void registerGearSetSeams() {
        try {
            GearSets.effects(NativeEffectUtil::apply, NativeEffectUtil::remove, NativeEffectUtil::has);
            getEventRegistry().registerGlobal(ZigGearSetTierChangedEvent.class, GearSetNoticeBridge::onTierChanged);
            getEventRegistry().registerGlobal(ZigGearSetPiecesChangedEvent.class, GearSetNoticeBridge::onPiecesChanged);
        } catch (Throwable t) {
            SafeLog.warn("[gearset] seam wiring failed", t);
        }
    }

    /**
     * What the use-gate engine cannot do alone: tell a refused player why (the feedback engine lives in
     * zc-presentation, out of zc-entity's reach). The root hangs the notice bridge on the engine's refusal event.
     */
    private void registerUseGateNotice() {
        try {
            getEventRegistry().registerGlobal(ZigUseGateRefusedEvent.class, UseGateNoticeBridge::onRefused);
        } catch (Throwable t) {
            SafeLog.warn("[usegate] the refusal notice could not be wired", t);
        }
    }

    /**
     * What runs once the server has booted. Here, the content audits a headless boot asks for through
     * {@code BootAudit.ENV}: commerce (claiming the same once-per-boot flag as the first player's pass),
     * loot, gear sets, calendar events and their spawns, titles (the walk that builds the progression
     * runtime first, so no Title reward goes unchecked), Almanac pages, stats and the board sections that
     * name them, derived factors, NPC identities,
     * NPC placements (claiming the first join's once-per-boot run, as commerce does), dungeons, reward chests, the hub's
     * districts, the party board's settings and notes, the
     * conversations (claiming the first join's run too, as placements do), reputations and tracks (whose own
     * boot hooks then stand down, so an error prints once); and, always,
     * the once-per-boot warning for a loaded pack whose ziggfreed-common range this version fails
     * ({@code PackRangeAudit}). Whether to run the audits is {@code BootAudit}'s to decide; this only
     * wires the event. Pinned here because no module sees commerce, loot, the gear-set validator and the
     * other audits together.
     */
    private void registerBootChecks() {
        try {
            getEventRegistry().register(BootEvent.class, event -> PackRangeAudit.warnOnce(getManifest()));
            getEventRegistry().register(BootEvent.class, event -> BootAudit.runIfAsked(List.of(
                    new BootAudit.Pass(CommerceAudit.LOG_LABEL, CommerceAudit::claimLateFindings),
                    new BootAudit.Pass(LootAudit.LOG_LABEL, LootAudit::auditAll),
                    new BootAudit.Pass(GearSetValidator.LOG_LABEL, GearSetValidator::audit),
                    new BootAudit.Pass(UseGateValidator.LOG_LABEL, UseGateValidator::audit),
                    new BootAudit.Pass(CalendarEventValidator.LOG_LABEL, CalendarEventValidator::audit),
                    new BootAudit.Pass(TitleValidator.LOG_LABEL, TitleValidator::auditForcingBuild),
                    new BootAudit.Pass(MarkValidator.LOG_LABEL, MarkValidator::auditForcingBuild),
                    new BootAudit.Pass(LookValidator.LOG_LABEL, LookValidator::auditForcingBuild),
                    new BootAudit.Pass(AlmanacValidator.LOG_LABEL, AlmanacValidator::audit),
                    new BootAudit.Pass(StatValidator.LOG_LABEL, StatValidator::audit),
                    new BootAudit.Pass(DerivedFactorConfig.LOG_LABEL, () -> DerivedFactorConfig.getInstance().audit()),
                    new BootAudit.Pass(NpcIdentityConfig.LOG_LABEL, () -> NpcIdentityConfig.getInstance().audit()),
                    new BootAudit.Pass(NpcPlacementConfig.LOG_LABEL,
                            () -> NpcPlacementConfig.getInstance().claimLateFindings()),
                    new BootAudit.Pass(DungeonValidator.LOG_LABEL, DungeonValidator::audit),
                    new BootAudit.Pass(RewardChestValidator.LOG_LABEL, RewardChestValidator::audit),
                    new BootAudit.Pass(HubValidator.LOG_LABEL, HubValidator::audit),
                    new BootAudit.Pass(PartyBoardValidator.LOG_LABEL, PartyBoardValidator::audit),
                    new BootAudit.Pass(DialogueAudit.LOG_LABEL, DialogueAudit::claimLateFindings),
                    new BootAudit.Pass(ReputationValidator.LOG_LABEL, ReputationValidator::audit),
                    new BootAudit.Pass(TrackValidator.LOG_LABEL, TrackValidator::audit),
                    new BootAudit.Pass(TrainerAudit.LOG_LABEL, TrainerAudit::claimLateFindings),
                    new BootAudit.Pass(ConditionalStatValidator.LOG_LABEL, ConditionalStatValidator::audit),
                    new BootAudit.Pass(StatTypeCeiling.LOG_LABEL, StatTypeCeiling::audit),
                    new BootAudit.Pass(ProcValidator.LOG_LABEL, ProcValidator::audit),
                    new BootAudit.Pass(OwnerFormValidator.LOG_LABEL, OwnerFormValidator::audit),
                    new BootAudit.Pass(EditorSchemaAudit.LOG_LABEL, () -> EditorSchemaAudit.audit(List.of(
                            ProgressEditorDataSets.OBJECTIVE_KINDS, ProgressEditorDataSets.REWARD_KINDS,
                            EditorDataSets.assetIds("BlockType"), EditorDataSets.assetIds("Item"),
                            EditorDataSets.assetIds("NPCRole")))))));
        } catch (Throwable t) {
            SafeLog.warn("[boot] the boot checks could not be registered", t);
        }
    }

    @Override
    protected void start() {
        // A server content pack made at this setup registers now, after the asset pass, so the Asset Editor lists it.
        ServerContentBootstrap.start();
    }

    @Override
    protected void shutdown() {
        // The scheduler stops first (every consumer has shut down before the library), so a debounced
        // write one of the steps below asks for finds no thread and writes at once rather than waiting.
        // The debounces it dropped are written by their owners below: the titles here, the Almanac's
        // totals and the boards in their own steps.
        ZigScheduler.shutdown();
        EntityBootstrap.shutdown();
        // The text pack's zip is let go on a plugin unload (never on a server stop: the engine closes it then).
        ServerContentBootstrap.shutdown();
        // The tracks' gain stat rows pack likewise.
        TrackBootstrap.shutdown();
        CalendarBootstrap.shutdown();
        // The Almanac's server totals and the encounter board are written by a 3-second debounce the
        // server may never run before it exits, so the last counts and defeats are written here; every
        // player has left and every world has shut down by now, so nothing is counted after it.
        AlmanacBootstrap.shutdown();
        InstanceBootstrap.shutdown();
        // Nothing to write for placements: each one rides its own chunk's save, so a restart finds
        // them exactly where it left them without this plugin persisting anything of its own.
        AssetStoreWriter.shutdown();
        // Overhead markers are never persisted either; what goes here is only the per-world tables.
        OverheadIndicators.shutdown();
        SafeLog.info("ZiggfreedCommon shutdown complete.");
    }
}
