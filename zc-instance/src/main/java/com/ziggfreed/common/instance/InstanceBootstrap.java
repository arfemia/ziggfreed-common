package com.ziggfreed.common.instance;

import java.util.List;

import javax.annotation.Nonnull;

import com.hypixel.hytale.builtin.triggervolumes.TriggerVolumesPlugin;
import com.hypixel.hytale.builtin.triggervolumes.effect.TriggerCondition;
import com.hypixel.hytale.builtin.triggervolumes.effect.TriggerEffect;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.event.events.player.RemovedPlayerFromWorldEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.hypixel.hytale.server.core.universe.world.events.StartWorldEvent;
import com.hypixel.hytale.server.core.universe.world.spawn.ISpawnProvider;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.IWorldGenProvider;
import com.ziggfreed.common.cast.WorldEvictors;
import com.ziggfreed.common.encounter.asset.EncounterOwnerLayers;
import com.ziggfreed.common.encounter.event.EncounterDefeatedEvent;
import com.ziggfreed.common.encounter.event.EncounterWaveClearedEvent;
import com.ziggfreed.common.encounter.seam.EncounterSeams;
import com.ziggfreed.common.encounter.validate.EncounterAudit;
import com.ziggfreed.common.entity.Allies;
import com.ziggfreed.common.instance.claims.ClaimNotices;
import com.ziggfreed.common.instance.claims.ClaimsDestinations;
import com.ziggfreed.common.instance.claims.ClaimsInPlace;
import com.ziggfreed.common.instance.claims.RewardChestConfig;
import com.ziggfreed.common.instance.claims.RewardChestForm;
import com.ziggfreed.common.instance.claims.SpoilsChest;
import com.ziggfreed.common.instance.claims.SpoilsChestSystems;
import com.ziggfreed.common.instance.claims.SpoilsChests;
import com.ziggfreed.common.instance.claims.ZigOpenSpoilsInteraction;
import com.ziggfreed.common.instance.claims.command.ZigClaimsCommand;
import com.ziggfreed.common.instance.dungeon.AreaMembers;
import com.ziggfreed.common.instance.dungeon.AreaSpawnProvider;
import com.ziggfreed.common.instance.dungeon.DungeonDestinations;
import com.ziggfreed.common.instance.dungeon.DungeonOwnerForm;
import com.ziggfreed.common.instance.dungeon.DungeonRuns;
import com.ziggfreed.common.instance.dungeon.RunDeaths;
import com.ziggfreed.common.instance.dungeon.ZigEnterDungeonInteraction;
import com.ziggfreed.common.instance.dungeon.command.ZigDungeonCommand;
import com.ziggfreed.common.instance.dungeon.gen.DungeonPainters;
import com.ziggfreed.common.instance.dungeon.gen.GeneratedRuns;
import com.ziggfreed.common.instance.dungeon.gen.ZigDungeonWorldGenProvider;
import com.ziggfreed.common.instance.dungeon.kit.ZigCheckpointEffect;
import com.ziggfreed.common.instance.dungeon.kit.ZigFeedbackEffect;
import com.ziggfreed.common.instance.dungeon.kit.ZigHasEffectCondition;
import com.ziggfreed.common.instance.dungeon.kit.ZigRewardChestEffect;
import com.ziggfreed.common.instance.dungeon.kit.ZigRunMilestoneEffect;
import com.ziggfreed.common.instance.dungeon.omen.OmenMobs;
import com.ziggfreed.common.instance.dungeon.omen.RunOmens;
import com.ziggfreed.common.instance.dungeon.tier.RunTiers;
import com.ziggfreed.common.instance.hub.HubDistrictOwnerLayers;
import com.ziggfreed.common.instance.hub.HubMarkers;
import com.ziggfreed.common.instance.hub.HubRefresh;
import com.ziggfreed.common.instance.hub.HubStanding;
import com.ziggfreed.common.instance.hub.ZigHubWorldGenProvider;
import com.ziggfreed.common.instance.leaderboard.EncounterLeaderboardListener;
import com.ziggfreed.common.instance.leaderboard.RecordsDestinations;
import com.ziggfreed.common.instance.leaderboard.command.ZigLeaderboardCommand;
import com.ziggfreed.common.instance.leaderboard.statboard.RecordGroupConfig;
import com.ziggfreed.common.instance.leaderboard.statboard.StatBoard;
import com.ziggfreed.common.instance.leaderboard.statboard.StatBoardBossFights;
import com.ziggfreed.common.instance.leaderboard.statboard.StatBoardDungeons;
import com.ziggfreed.common.instance.leaderboard.statboard.StatBoardRecords;
import com.ziggfreed.common.instance.leaderboard.statboard.StatPeriodForm;
import com.ziggfreed.common.instance.leaderboard.statboard.StatPeriodOwnerLayers;
import com.ziggfreed.common.instance.leaderboard.statboard.StatSectionConfig;
import com.ziggfreed.common.instance.portal.PortalDungeonRuns;
import com.ziggfreed.common.instance.world.TravelDestinations;
import com.ziggfreed.common.interaction.type.InteractionTypeSpec;
import com.ziggfreed.common.interaction.type.InteractionTypes;
import com.ziggfreed.common.loot.claim.ClaimAddedEvent;
import com.ziggfreed.common.loot.claim.ClaimStore;
import com.ziggfreed.common.loot.diminish.DiminishLedger;
import com.ziggfreed.common.loot.pity.PityLedger;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.party.PartyAllies;
import com.ziggfreed.common.party.PartySettingsOwnerLayers;
import com.ziggfreed.common.party.ZcParty;
import com.ziggfreed.common.party.board.PartyBoard;
import com.ziggfreed.common.party.board.PartyBoardDestinations;
import com.ziggfreed.common.party.board.PartyBoardForm;
import com.ziggfreed.common.party.board.PartyNoteConfig;
import com.ziggfreed.common.party.command.ZigPartyCommand;
import com.ziggfreed.common.ui.kit.ClaimPresses;
import com.ziggfreed.common.ui.menu.MenuSlot;
import com.ziggfreed.common.ui.menu.ZigMenu;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The instance module's registration phases, each called as one line from the wiring root's
 * {@code setup()}. Registration only; every decision lives in the module behind it.
 */
@Internal
public final class InstanceBootstrap {

    private InstanceBootstrap() {
    }

    /**
     * Open the frozen encounter leaderboard beside the library's owner files ({@code mods/ziggfreedcommon/},
     * the encounter owner files' folder), which nothing writes any more: the stat store imports its rows
     * once and keeps a fight's records on the stat board; and register {@code /zigleaderboard}, which opens
     * Records' Bosses tab for any player. Each guarded on its own.
     */
    public static void installEncounterLeaderboard(@Nonnull JavaPlugin plugin) {
        try {
            // Before 2.2.0 the board sat in the library's data folder; the first load that finds it
            // only there moves it across.
            EncounterLeaderboardListener.open(EncounterOwnerLayers.directory(), plugin.getDataDirectory());
        } catch (Throwable t) {
            SafeLog.warn("[encounter] the frozen encounter leaderboard could not be opened", t);
        }
        try {
            plugin.getCommandRegistry().registerCommand(new ZigLeaderboardCommand());
        } catch (Throwable t) {
            SafeLog.warn("[encounter] /zigleaderboard could not be registered", t);
        }
    }

    /**
     * Open the stat board ({@code stats-board.json}) beside the library's owner files and put it on
     * Records. It shows nothing until the store that keeps the stats fills its source
     * ({@code StatBoard.setSource}), so until then Records shows no tab. Split the Bosses, Dungeons and Endless Runs
     * sections into their bosses and dungeons, mark the Dungeons section's daily lines (the Today tab's), and hand the
     * encounter audit the records groups a binding row may name.
     */
    public static void installStatBoard() {
        try {
            StatBoard.install(StatPeriodOwnerLayers.directory());
            RecordsDestinations.setBoard(StatBoardRecords.INSTANCE);
        } catch (Throwable t) {
            SafeLog.warn("[statboard] the stat board could not be opened", t);
        }
        try {
            StatSectionConfig.getInstance().split(StatBoardBossFights.SECTION, StatBoardBossFights.split());
            StatSectionConfig.getInstance().split(StatBoardDungeons.SECTION, StatBoardDungeons.split());
            StatSectionConfig.getInstance().mark(StatBoardDungeons.SECTION, StatBoardDungeons::marks);
            StatSectionConfig.getInstance().split(StatBoardDungeons.ENDLESS_SECTION, StatBoardDungeons.endlessSplit());
            EncounterAudit.recordGroups(RecordGroupConfig.getInstance()::has);
        } catch (Throwable t) {
            SafeLog.warn("[statboard] the Bosses and Dungeons tabs could not be split", t);
        }
    }

    /**
     * The Records destination (before any asset decodes) and its tab in the shared menu. Registration only.
     */
    public static void registerRecords() {
        try {
            RecordsDestinations.register();
            ZigMenu.fill(MenuSlot.RECORDS, RecordsDestinations.entry());
        } catch (Throwable t) {
            SafeLog.warn("[encounter] the Records destination and menu tab could not be registered", t);
        }
    }

    /**
     * Claims: open the store of what players have earned and not taken, the ledger of how often each
     * diminishing reward was earned this window, and the ledger of each player's pity misses, all in the library's
     * data folder (each writes on every
     * change, so the stop has nothing to flush); the Claims destination (before any asset decodes) and its tab
     * in the shared menu; the toast when a Claim arrives, the notice at a player's first ready while Claims
     * wait, and its reset at disconnect; and {@code /zigclaims}. Each guarded on its own.
     */
    public static void installClaims(@Nonnull JavaPlugin plugin) {
        try {
            DiminishLedger.shared().init(plugin.getDataDirectory());
            PityLedger.shared().init(plugin.getDataDirectory());
            ClaimStore.shared().init(plugin.getDataDirectory());
        } catch (Throwable t) {
            SafeLog.warn("[claims] the Claims store could not be opened", t);
        }
        try {
            ClaimsDestinations.register();
            ZigMenu.fill(MenuSlot.CLAIMS, ClaimsDestinations.entry());
            ClaimPresses.install(ClaimsInPlace::collect);
        } catch (Throwable t) {
            SafeLog.warn("[claims] the Claims destination and menu tab could not be registered", t);
        }
        try {
            plugin.getEventRegistry().registerGlobal(ClaimAddedEvent.class, ClaimNotices::onAdded);
            plugin.getEventRegistry().registerGlobal(PlayerReadyEvent.class, ClaimNotices::onPlayerReady);
            plugin.getEventRegistry().register(PlayerDisconnectEvent.class, ClaimNotices::onPlayerDisconnect);
        } catch (Throwable t) {
            SafeLog.warn("[claims] the Claims notices could not be registered", t);
        }
        try {
            plugin.getCommandRegistry().registerCommand(new ZigClaimsCommand());
        } catch (Throwable t) {
            SafeLog.warn("[claims] /zigclaims could not be registered", t);
        }
    }

    /**
     * The spoils chest a won boss fight leaves where the boss fell ({@code SpoilsChests}): its saved mark, before any
     * world loads; the upkeep that takes a chest down and the sweep that removes one a restart left behind; the
     * {@code ZigOpenSpoils} interaction Type a
     * chest's Use runs, beside {@code ZigEnterDungeon} and like it before any asset decodes (the shipped root
     * interaction names it); the ears for a boss defeat (where the chest will stand) and a new Claim (the first of a
     * fight's raises it); the world-closing eviction; and the encounter audit handed the reward chests a binding row's
     * {@code Spoils.Chest} may name. Each guarded on its own, except the Type, which throws at setup when it fails
     * to register. The chest files' store registers with the other framework stores. Registration only.
     */
    public static void installSpoils(@Nonnull JavaPlugin plugin) {
        try {
            SpoilsChest.register(plugin.getEntityStoreRegistry());
        } catch (Throwable t) {
            SafeLog.warn("[spoils] the spoils chest's mark could not be registered", t);
        }
        try {
            SpoilsChestSystems.register(plugin.getEntityStoreRegistry());
        } catch (Throwable t) {
            SafeLog.warn("[spoils] the spoils chests' systems could not be registered", t);
        }
        // A Type that fails to register throws, at setup, after its own line (InteractionTypes).
        InteractionTypes.registerAll(plugin, List.of(InteractionTypeSpec.of(ZigOpenSpoilsInteraction.TYPE_NAME,
                ZigOpenSpoilsInteraction.class, ZigOpenSpoilsInteraction::codec)));
        try {
            plugin.getEventRegistry().registerGlobal(EncounterDefeatedEvent.class, SpoilsChests::onDefeated);
            plugin.getEventRegistry().registerGlobal(ClaimAddedEvent.class, SpoilsChests::onClaimAdded);
            WorldEvictors.registerEvictor(SpoilsChests::forgetWorld);
        } catch (Throwable t) {
            SafeLog.warn("[spoils] the spoils chests could not listen for boss defeats and new Claims", t);
        }
        try {
            EncounterAudit.rewardChests(RewardChestConfig.getInstance()::has);
        } catch (Throwable t) {
            SafeLog.warn("[spoils] the encounter audit could not be handed the reward chests", t);
        }
        // The chests' owner file, edited one chest at a time (the Reward Chests form).
        OwnerFileBindings.register(RewardChestForm.binding());
    }

    /**
     * The library's party command, {@code /zigparty}, over its one default party ({@code ZcParty}, built on first
     * use), and that party as the party half of zc-core's ally rule ({@code Allies}). Registration only.
     */
    public static void registerParty(@Nonnull JavaPlugin plugin) {
        try {
            plugin.getCommandRegistry().registerCommand(new ZigPartyCommand());
        } catch (Throwable t) {
            SafeLog.warn("[party] /zigparty could not be registered", t);
        }
        Allies.installGroups(PartyAllies::sameGroup);
        // The owner files the party screens write: the party settings, the board's settings and its notes.
        OwnerFileBindings.register(PartySettingsOwnerLayers.binding());
        OwnerFileBindings.register(PartyBoardForm.binding());
        OwnerFileBindings.register(PartyNoteConfig.binding());
        registerPartyBoard(plugin);
    }

    /**
     * The party board: its {@code PartyBoard} destination (before any asset decodes, so a block, a placement or a
     * conversation naming it loads), the notice taken down as its poster logs off, and the sweep that takes down a
     * notice whose time is up. Its two stores register with the other framework stores. Registration only.
     */
    private static void registerPartyBoard(@Nonnull JavaPlugin plugin) {
        try {
            PartyBoardDestinations.register();
        } catch (Throwable t) {
            SafeLog.warn("[party] the PartyBoard destination could not be registered", t);
        }
        try {
            plugin.getEventRegistry().register(PlayerDisconnectEvent.class, PartyBoard::onPlayerDisconnect);
        } catch (Throwable t) {
            SafeLog.warn("[party] a party board notice will not come down as its poster logs off", t);
        }
        PartyBoard.startSweep();
    }

    /**
     * The dungeons' admin command, {@code /zigdungeon} ({@code list}, {@code status}, {@code close},
     * {@code enter}); the area-aware spawn provider every dungeon copy carries, on the engine's spawn
     * provider codec so a copy's config saves and loads; and a player's two ways in, the {@code ZigEnterDungeon}
     * interaction Type and the {@code Dungeon} destination, both before any asset decodes (an item, block or
     * placement naming either fails to load otherwise); the runs' ear for a boss defeat, which may clear the
     * run of each participant's area; the encounter module's run-tag seam, filled from the runs, so a fight
     * inside an area is filed under the area's run; and an endless run's two ties to its fight, the ear for a wave
     * clear that banks it and the wave seam the fight reads its rules through; a closing copy's eviction, which
     * forgets its generated runs' room logic; and the omens' factor ({@code ziggfreedcommon:dungeon_omen}) with the
     * system that puts a run's omens on each creature it raises. Their stores register with the other framework
     * stores. Registration only.
     */
    public static void registerDungeons(@Nonnull JavaPlugin plugin) {
        try {
            plugin.getCommandRegistry().registerCommand(new ZigDungeonCommand());
        } catch (Throwable t) {
            SafeLog.warn("[dungeon] /zigdungeon could not be registered", t);
        }
        // A Type that fails to register throws, at setup, after its own line: a template naming it would fail to load.
        try {
            plugin.getCodecRegistry(ISpawnProvider.CODEC)
                    .register(AreaSpawnProvider.TYPE, AreaSpawnProvider.class, AreaSpawnProvider.CODEC);
        } catch (RuntimeException | Error e) {
            SafeLog.warn("[dungeon] the dungeon areas' spawn provider could not be registered", e);
            throw e;
        }
        try {
            plugin.getCodecRegistry(IWorldGenProvider.CODEC).register(ZigDungeonWorldGenProvider.TYPE,
                    ZigDungeonWorldGenProvider.class, ZigDungeonWorldGenProvider.CODEC);
        } catch (RuntimeException | Error e) {
            SafeLog.warn("[dungeon] the generated dungeons' world generator Type "
                    + ZigDungeonWorldGenProvider.TYPE + " could not be registered", e);
            throw e;
        }
        DungeonPainters.start();
        try {
            WorldEvictors.registerEvictor(GeneratedRuns::copyClosed);
        } catch (Throwable t) {
            SafeLog.warn("[dungeon] a closing copy's room logic will not be forgotten until its runs end", t);
        }
        // A Type that fails to register throws, at setup, after its own line (InteractionTypes).
        InteractionTypes.registerAll(plugin, List.of(InteractionTypeSpec.of(ZigEnterDungeonInteraction.TYPE_NAME,
                ZigEnterDungeonInteraction.class, ZigEnterDungeonInteraction::codec)));
        try {
            DungeonDestinations.register();
        } catch (Throwable t) {
            SafeLog.warn("[dungeon] the Dungeon destination could not be registered", t);
        }
        try {
            plugin.getEventRegistry().registerGlobal(EncounterDefeatedEvent.class, DungeonRuns::onEncounterDefeated);
        } catch (Throwable t) {
            SafeLog.warn("[dungeon] the dungeon runs could not listen for boss defeats", t);
        }
        try {
            EncounterSeams.fillRunTag(DungeonRuns.shared()::runOf);
        } catch (Throwable t) {
            SafeLog.warn("[dungeon] the encounter run-tag seam could not be filled, so a fight inside a dungeon is "
                    + "filed under no run", t);
        }
        try {
            plugin.getEventRegistry().registerGlobal(EncounterWaveClearedEvent.class, DungeonRuns::onWaveCleared);
            EncounterSeams.fillWaveSource(DungeonRuns.shared()::rulesAt);
        } catch (Throwable t) {
            SafeLog.warn("[dungeon] the endless runs could not be wired, so an endless dungeon raises no wave", t);
        }
        try {
            EncounterSeams.fillRunScale(DungeonRuns.shared()::scaleAt);
        } catch (Throwable t) {
            SafeLog.warn("[dungeon] the encounter run-scale seam could not be filled, so a dungeon tier's boss is no "
                    + "tougher than the tier below", t);
        }
        try {
            EncounterSeams.fillRunDifficulty(DungeonRuns.shared()::difficultyAt);
        } catch (Throwable t) {
            SafeLog.warn("[dungeon] the encounter run-difficulty seam could not be filled, so a dungeon tier's boss "
                    + "pays and counts its daily Claims as the tier below", t);
        }
        try {
            RunOmens.contribute();
            plugin.getEntityStoreRegistry().registerSystem(new OmenMobs());
        } catch (Throwable t) {
            SafeLog.warn("[dungeon] the omens could not be wired, so no room reads an omen and no creature takes one", t);
        }
        try {
            RunTiers.contribute();
        } catch (Throwable t) {
            SafeLog.warn("[dungeon] the dungeon tier reading could not be contributed, so no table steps up by tier", t);
        }
    }

    /**
     * The temple hub: the {@code ZigHub} world generator Type its template names, registered into the engine's own
     * {@code IWorldGenProvider.CODEC} before any world loads, and the {@code Instance} and {@code Overworld}
     * destinations, the doorkeeper's and the hub's doors, before any asset decodes (a failed registration of either
     * throws here, at setup: the template or the conversations naming them would fail to load); a copy's start,
     * which puts its districts' markers on its map and checks its dressings against the season, and a player entering
     * a copy about to close, who is told ({@link HubRefresh}); and the districts' factor
     * ({@code ziggfreedcommon:hub_district}, whether a district stands), which a placement gates on to stand in
     * or out of the temple. The district store registers with the other framework stores. Registration only.
     */
    public static void registerHub(@Nonnull JavaPlugin plugin) {
        try {
            plugin.getCodecRegistry(IWorldGenProvider.CODEC).register(ZigHubWorldGenProvider.TYPE,
                    ZigHubWorldGenProvider.class, ZigHubWorldGenProvider.CODEC);
        } catch (RuntimeException | Error e) {
            SafeLog.warn("[hub] the hub's world generator Type " + ZigHubWorldGenProvider.TYPE
                    + " could not be registered", e);
            throw e;
        }
        // A destination that fails to register throws too: the doorkeeper's and the porter's conversations name both.
        try {
            TravelDestinations.register();
        } catch (RuntimeException | Error e) {
            SafeLog.warn("[hub] the Instance and Overworld destinations could not be registered", e);
            throw e;
        }
        try {
            plugin.getEventRegistry().registerGlobal(StartWorldEvent.class, HubMarkers::onWorldStart);
        } catch (Throwable t) {
            SafeLog.warn("[hub] a hub copy's map markers could not be wired", t);
        }
        // The calendar's tick asks the same question of every open copy (zc-objectives' CalendarSweepBootstrap).
        try {
            plugin.getEventRegistry().registerGlobal(StartWorldEvent.class, HubRefresh::onWorldStart);
            plugin.getEventRegistry().registerGlobal(PlayerReadyEvent.class, HubRefresh::onPlayerReady);
        } catch (Throwable t) {
            SafeLog.warn("[hub] a hub copy's change of dressings could not be wired, so someone entering a copy "
                    + "about to close is not told", t);
        }
        // The districts' owner file, edited one district at a time (the Hub Districts form).
        OwnerFileBindings.register(HubDistrictOwnerLayers.binding());
        // The dungeons' and the record periods' owner files, edited one entry at a time (the Dungeons and Record Periods forms).
        OwnerFileBindings.register(DungeonOwnerForm.binding());
        OwnerFileBindings.register(StatPeriodForm.binding());
        try {
            HubStanding.contribute();
        } catch (Throwable t) {
            SafeLog.warn("[hub] the hub district reading could not be contributed, so nothing gated on a district "
                    + "standing appears", t);
        }
    }

    /**
     * The room kit every dungeon run can use: the {@code ZigCheckpoint} and {@code ZigRunMilestone} trigger-volume
     * effect Types, before any asset decodes (a volume or a prefab naming either loads without it otherwise); the
     * checkpoint's {@code HealEffect} as an entity-effect picker in the in-game trigger-volume inspector, as the
     * engine's own {@code EntityEffect} effect offers one; and the death system a run's results count deaths through.
     * The Types are not guarded: a failed registration throws here, at setup, rather than leaving a room's volumes
     * silently without their effect. Registration only.
     */
    public static void registerRoomKit(@Nonnull JavaPlugin plugin) {
        plugin.getCodecRegistry(TriggerEffect.CODEC).register(ZigCheckpointEffect.TYPE_NAME,
                ZigCheckpointEffect.class, ZigCheckpointEffect.codec());
        plugin.getCodecRegistry(TriggerEffect.CODEC).register(ZigRunMilestoneEffect.TYPE_NAME,
                ZigRunMilestoneEffect.class, ZigRunMilestoneEffect.codec());
        plugin.getCodecRegistry(TriggerEffect.CODEC).register(ZigRewardChestEffect.TYPE_NAME,
                ZigRewardChestEffect.class, ZigRewardChestEffect.codec());
        plugin.getCodecRegistry(TriggerEffect.CODEC).register(ZigFeedbackEffect.TYPE_NAME,
                ZigFeedbackEffect.class, ZigFeedbackEffect.codec());
        plugin.getCodecRegistry(TriggerCondition.CODEC).register(ZigHasEffectCondition.TYPE_NAME,
                ZigHasEffectCondition.class, ZigHasEffectCondition.codec());
        try {
            TriggerVolumesPlugin volumes = TriggerVolumesPlugin.get();
            if (volumes != null) {
                volumes.registerAssetField(ZigCheckpointEffect.TYPE_NAME, ZigCheckpointEffect.HEAL_EFFECT_KEY,
                        "EntityEffect");
                volumes.registerAssetField(ZigHasEffectCondition.TYPE_NAME, ZigHasEffectCondition.EFFECT_KEY,
                        "EntityEffect");
            }
        } catch (Throwable t) {
            SafeLog.warn("[dungeon] the checkpoint's heal picker could not be registered, so the trigger-volume "
                    + "inspector shows a text box for it", t);
        }
        try {
            plugin.getEntityStoreRegistry().registerSystem(new RunDeaths());
        } catch (Throwable t) {
            SafeLog.warn("[dungeon] the dungeon runs' death count could not be registered, so a run's results show "
                    + "no deaths", t);
        }
    }

    /**
     * The game's own portal dungeons counted as dungeon runs ({@code PortalDungeonRuns}): its ears for a player
     * ready in or removed from a world, a boss defeat and a world's removal. Their store registers with the other
     * framework stores. Registration only.
     */
    public static void registerPortalDungeons(@Nonnull JavaPlugin plugin) {
        try {
            PortalDungeonRuns runs = PortalDungeonRuns.shared();
            plugin.getEventRegistry().registerGlobal(PlayerReadyEvent.class, runs::onPlayerReady);
            plugin.getEventRegistry().registerGlobal(RemovedPlayerFromWorldEvent.class, runs::onPlayerRemoved);
            plugin.getEventRegistry().registerGlobal(EncounterDefeatedEvent.class, runs::onDefeated);
            WorldEvictors.registerEvictor(runs::onWorldRemoved);
        } catch (Throwable t) {
            SafeLog.warn("[portal] the portal dungeon runs could not be registered", t);
        }
    }

    /**
     * Write the boards' rows still waiting on their debounce, so a stat counted in the last seconds
     * before a stop is kept, and stop the dungeon areas' member ticker and the default party's invite
     * timers. Called from the library's {@code shutdown()}, which the server
     * runs after it has disconnected every player and shut every world down, so nothing is counted after it.
     * A stop with nothing new writes nothing, and it never throws.
     */
    public static void shutdown() {
        try {
            AreaMembers.shutdown();
        } catch (Throwable t) {
            SafeLog.warn("[dungeon] the area members' ticker could not be stopped", t);
        }
        try {
            DungeonPainters.shutdown();
        } catch (Throwable t) {
            SafeLog.warn("[dungeon] the generated dungeons' painter threads could not be stopped", t);
        }
        try {
            EncounterLeaderboardListener.flushNow();
        } catch (Throwable t) {
            SafeLog.warn("[encounter] the leaderboard could not be written at shutdown", t);
        }
        try {
            StatBoard.flushNow();
        } catch (Throwable t) {
            SafeLog.warn("[statboard] the stat board could not be written at shutdown", t);
        }
        try {
            ZcParty.shutdown();
        } catch (Throwable t) {
            SafeLog.warn("[party] the default party's invite timers could not be stopped", t);
        }
    }
}
