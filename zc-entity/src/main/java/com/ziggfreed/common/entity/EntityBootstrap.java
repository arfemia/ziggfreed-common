package com.ziggfreed.common.entity;

import javax.annotation.Nonnull;

import com.hypixel.hytale.assetstore.event.LoadedAssetsEvent;
import com.hypixel.hytale.assetstore.map.IndexedLookupTableAssetMap;
import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.server.core.event.events.BootEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.ziggfreed.common.cast.WorldEvictors;
import com.ziggfreed.common.entity.flair.ZigFlairComponent;
import com.ziggfreed.common.entity.look.ZigLookComponent;
import com.ziggfreed.common.entity.overhead.OverheadFollowSystem;
import com.ziggfreed.common.entity.overhead.OverheadIndicators;
import com.ziggfreed.common.entity.overhead.OverheadVisibilityFilter;
import com.ziggfreed.common.entity.performer.PerformerIdentityComponent;
import com.ziggfreed.common.entity.title.ActiveTitles;
import com.ziggfreed.common.entity.title.PendingTitles;
import com.ziggfreed.common.entity.title.ZigMarkComponent;
import com.ziggfreed.common.entity.title.ZigTitleComponent;
import com.ziggfreed.common.grant.Grants;
import com.ziggfreed.common.grant.StatGrant;
import com.ziggfreed.common.grant.StatGrantWriter;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.progress.gate.GateEpochs;
import com.ziggfreed.common.progress.gate.ZigGateEpochMovedEvent;
import com.ziggfreed.common.resource.StatPools;
import com.ziggfreed.common.stats.EquipStatBridge;
import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.stats.damage.DamageResistances;
import com.ziggfreed.common.stats.damage.DamageTypes;
import com.ziggfreed.common.stats.damage.SentOnUndoSystem;
import com.ziggfreed.common.stats.damage.TypedDamageBonusSystem;
import com.ziggfreed.common.stats.damage.TypedDamageBonuses;
import com.ziggfreed.common.stats.gearset.GearSetLifecycleSystems;
import com.ziggfreed.common.stats.gearset.GearSetLooksComponent;
import com.ziggfreed.common.stats.gearset.GearSets;
import com.ziggfreed.common.stats.sources.ItemGivers;
import com.ziggfreed.common.usegate.UseGateBreakSystem;
import com.ziggfreed.common.usegate.UseGateDamageSystem;
import com.ziggfreed.common.usegate.UseGateKeeps;
import com.ziggfreed.common.usegate.UseGateValidator;
import com.ziggfreed.common.usegate.UseGateWornFilter;
import com.ziggfreed.common.util.SafeLog;

/**
 * Registers this module's own per-player state and plumbing at plugin {@code setup()}: the
 * station-performer identity component, the unlocked-flair set with its connect hook, the title
 * record and who shows which, the {@link PlayerIdentityCache} lifecycle listeners, the equip-stat
 * bridge, the gear-set engine that hangs on it with its per-player look record, and the two systems
 * behind the overhead indicators.
 * Ordered phases, each called once from {@code ZiggfreedCommonPlugin.setup()}, which stays the one
 * authority on call ORDER.
 *
 * <p>Every component type here is registered unconditionally and early: a component type
 * registered after a world has loaded cannot be read off entities that were saved carrying it, so
 * none of these can wait to find out whether a consumer brings its own store.
 */
public final class EntityBootstrap {

    /** What the one bridge writes an item's added stats under, and who this module registers as. */
    private static final String BRIDGE_NAMESPACE = "ziggfreedcommon";

    /** The one bridge, installed here so a stamped stat is real on any server running the library. */
    private static volatile EquipStatBridge equipStatBridge;

    private EntityBootstrap() {
    }

    /**
     * Install the ONE {@link EquipStatBridge}, which is what makes a stamped stat mean anything: it
     * turns a held / worn / offhand stack's stored entries into real modifiers on the entity, and
     * takes them off again when the item comes off.
     *
     * <p>It is the library's rather than a consumer's for the same reason the stamper is. A server
     * running the library and a station mod, with no other consumer at all, still stamps items - and
     * a stamp that never becomes a stat would be a number written on an item that does nothing,
     * which is worse than not offering it. One installer also means one set of modifier keys: two
     * would each apply the same stack's entries under their own namespace and double every bonus.
     *
     * <p>A consumer reaches the installed bridge through {@link #equipStatBridge()} to hang its own
     * post-apply work; it must not install a second one, and must not register its own copies of
     * the three trigger systems below.
     */
    public static void installEquipStatBridge(@Nonnull PluginBase plugin) {
        try {
            EquipStatBridge bridge = EquipStatBridge.install(BRIDGE_NAMESPACE);
            equipStatBridge = bridge;
            // The ECS system registry is class-keyed, so the three abstract trigger bases are
            // registered as concrete subclasses here, once, by the library that owns the bridge.
            // A consumer must NOT register its own: a second set would be a second recompute of
            // the same stacks. Active-slot switch, held/armor content change, and offhand content
            // change are the three moments an item can start or stop being worn.
            plugin.getEntityStoreRegistry().registerSystem(
                    new EquipStatBridge.ActiveSlotTrigger(bridge) {});
            plugin.getEntityStoreRegistry().registerSystem(
                    new EquipStatBridge.ContentChangeTrigger(bridge) {});
            plugin.getEntityStoreRegistry().registerSystem(
                    new EquipStatBridge.UtilityContentChangeTrigger(bridge) {});
        } catch (Throwable t) {
            SafeLog.warn("[stats] could not install EquipStatBridge", t);
        }
    }

    /**
     * Who this module's stat givers are to a player (what is worn and held, what was added to an item, gear sets,
     * effects), for every page that lists what raises a stat: {@link ItemGivers}.
     */
    public static void registerStatGivers() {
        ItemGivers.register(BRIDGE_NAMESPACE, BRIDGE_NAMESPACE);
    }

    /** The installed bridge, or null when installation failed. Never install another. */
    @javax.annotation.Nullable
    public static EquipStatBridge equipStatBridge() {
        return equipStatBridge;
    }

    /**
     * Register the library's grant kind, {@code Stat} ({@link StatGrant}, written by {@link StatGrantWriter}), into
     * the native grant union ({@code Grant.CODEC}) through the plugin's codec registry, before any asset decodes, so
     * a file naming it reads from the first load. Not guarded: a failed registration throws here, at setup, rather
     * than as an unknown Kind inside a pack later (R700).
     */
    public static void registerGrants(@Nonnull PluginBase plugin) {
        Grants.register(plugin, StatGrant.KIND, StatGrant.class, StatGrant.CODEC, StatGrantWriter.INSTANCE);
    }

    /**
     * Register the per-type damage bonus hit step ({@link TypedDamageBonusSystem}): a hit a consumer's route source
     * names (through {@link TypedDamageBonuses#registerRouteSource}) takes that source's stats, inside the engine's
     * own outgoing sum. The every-hit percent sources (the library's {@code DamageBonus_<Type>} and
     * {@link TypedDamageBonuses#registerSource}'s) reach a hit through the engine itself, from zc-effects'
     * native outgoing effects. A consumer whose own damage fold must see these orders itself AFTER the
     * system class; it never registers a second one. The damage and resistance types are read off the loaded
     * stat and cause files ({@link DamageTypes}), read again whenever either store loads; the retired flat stats
     * alias onto their type's percent ({@link TypedDamageBonuses#registerRetiredFlatAliases}). Both families say
     * here how they hold their stats, for a page ({@link StatHolds}). Beside it, the step that takes the engine's
     * outgoing sum back off a hit sent on from another ({@link SentOnUndoSystem}). A failed
     * registration rethrows (R700): every route line would be gone.
     */
    public static void installTypedDamageBonuses(@Nonnull PluginBase plugin) {
        try {
            TypedDamageBonuses.registerRetiredFlatAliases();
            plugin.getEventRegistry().register(LoadedAssetsEvent.class, EntityStatType.class,
                    (LoadedAssetsEvent<String, EntityStatType, IndexedLookupTableAssetMap<String, EntityStatType>> ev) ->
                            DamageTypes.invalidate());
            plugin.getEventRegistry().register(LoadedAssetsEvent.class, DamageCause.class,
                    (LoadedAssetsEvent<String, DamageCause, IndexedLookupTableAssetMap<String, DamageCause>> ev) ->
                            DamageTypes.invalidate());
            plugin.getEntityStoreRegistry().registerSystem(new TypedDamageBonusSystem());
            plugin.getEntityStoreRegistry().registerSystem(new SentOnUndoSystem());
            StatHolds.register("damage bonuses", TypedDamageBonuses::holdOf);
            StatHolds.register("damage resistances", DamageResistances::holdOf);
        } catch (Throwable t) {
            throw new IllegalStateException("[stats] could not register the per-type damage bonus step", t);
        }
    }

    /**
     * The pools an owner tunes ({@code resource/StatPools}): every load of the stat store keeps each
     * {@code ZigOwnerPool}-tagged stat's shipped file and writes the owner's maximum and refill onto it, and the owner
     * file {@code mods/ziggfreedcommon/stat-pools.json} is bound for the Stat Pools screen. With no stat tagged it reads
     * nothing and writes nothing.
     */
    public static void installStatPools(@Nonnull PluginBase plugin) {
        try {
            plugin.getEventRegistry().register(LoadedAssetsEvent.class, EntityStatType.class,
                    (LoadedAssetsEvent<String, EntityStatType, IndexedLookupTableAssetMap<String, EntityStatType>> ev) ->
                            StatPools.onStatsLoaded(ev));
            OwnerFileBindings.register(StatPools.binding());
        } catch (Throwable t) {
            SafeLog.warn("[pools] the tunable pools could not be installed, so every pool keeps its file's values", t);
        }
    }

    /**
     * Register the use-gate engine ({@code usegate/}): the break and hit refusals (the hit step ahead of the
     * per-type bonus step, so register it after {@link #installTypedDamageBonuses}), the worn gate hung on each
     * player's armor slots at every player-ready, the kept-gear stamp declared safe to destroy with its item, and
     * the one line at boot that counts the folded gates and the items tagged {@code ZigLevel}. With no use gate
     * authored and no item tagged, a break or a hit pays two volatile reads. Its store (and the item loads that
     * re-read the tags) are registered with the other framework stores; the refusal's notice is the wiring root's,
     * which sees the feedback engine.
     */
    public static void installUseGates(@Nonnull PluginBase plugin) {
        try {
            UseGateKeeps.declareDisposable();
            plugin.getEntityStoreRegistry().registerSystem(new UseGateBreakSystem());
            plugin.getEntityStoreRegistry().registerSystem(new UseGateDamageSystem());
            plugin.getEventRegistry().registerGlobal(PlayerReadyEvent.class, UseGateWornFilter::onPlayerReady);
            plugin.getEventRegistry().register(BootEvent.class, event -> UseGateValidator.logSummary());
        } catch (Throwable t) {
            SafeLog.warn("[usegate] could not install the use-gate engine", t);
        }
    }

    /**
     * Hang the gear-set engine on the installed bridge, right after {@link #installEquipStatBridge}:
     * ONE post-apply listener, never a fourth trigger system, since the bridge already watches every
     * moment an item can start or stop being worn. Plus its lifecycle: a LATE player-ready recompute
     * through the bridge (the hydrate authority, after every earlier listener has attached what it
     * attaches), a recompute after every respawn (the engine clears every effect on death and on
     * respawn, so the set's look is put back), a re-check of a gated set's wearer when their gate epoch
     * moves ({@code ZigGateEpochMovedEvent}), and the ONE eviction of the player's last write, the
     * entity leaving its store for any reason (a disconnect and a world change alike), after which
     * the next recompute is a hydrate. No per-world eviction and no disconnect listener: the removal
     * covers both.
     *
     * <p>FIRST, and before the bridge check so it is unconditional, the per-player look record
     * ({@link GearSetLooksComponent}) is registered and its connect hook hung, which attaches it to
     * every player's holder before the entity joins a store: a component type registered after a
     * world has loaded cannot be read off entities saved carrying it, and the recompute, running
     * inside system ticks, only ever reads and updates an attached one.
     * The effect seam ({@code GearSets.effects}) is filled by the wiring root, which is the one
     * place that sees the native-effect primitive as well.
     */
    public static void installGearSets(@Nonnull PluginBase plugin) {
        try {
            GearSetLooksComponent.register(plugin.getEntityStoreRegistry());
            GearSetLooksComponent.install(plugin);
        } catch (Throwable t) {
            SafeLog.warn("[gearset] could not register the gear-set look record", t);
        }
        try {
            EquipStatBridge bridge = equipStatBridge;
            if (bridge == null) {
                SafeLog.warn("[gearset] no equip bridge is installed, so gear sets pay nothing this boot");
                return;
            }
            GearSets.install(bridge);
            plugin.getEventRegistry().registerGlobal(EventPriority.LATE, PlayerReadyEvent.class, GearSets::onPlayerReady);
            plugin.getEventRegistry().registerGlobal(ZigGateEpochMovedEvent.class, GearSets::onGateEpochMoved);
            GateEpochs.announceWhile(GearSets::anyGatedWearer);
            plugin.getEntityStoreRegistry().registerSystem(new GearSetLifecycleSystems.Respawned());
            plugin.getEntityStoreRegistry().registerSystem(new GearSetLifecycleSystems.Left());
        } catch (Throwable t) {
            SafeLog.warn("[gearset] could not install the gear-set engine", t);
        }
    }

    /**
     * Register the station-performer identity component ({@link PerformerIdentityComponent}), so a
     * server running any performer-driven consumer (RPG Stations today) gets working orphan-reconcile
     * without that consumer having to remember to register another library's component itself. A
     * component registered after a world has loaded cannot be read off entities that were saved
     * carrying it, so this cannot wait for a consumer's own {@code setup()} to decide whether it will.
     */
    public static void registerPerformerIdentity(@Nonnull PluginBase plugin) {
        try {
            PerformerIdentityComponent.register(plugin.getEntityStoreRegistry());
        } catch (Throwable t) {
            SafeLog.warn("[performer] could not register PerformerIdentityComponent", t);
        }
    }

    /**
     * Register the library's record of who tamed a game animal ({@link ZigTamerComponent}, saved on the animal, so it
     * must be registered before any world loads), its two systems ({@link CreatureTamers}) and its answer as zc-core's
     * {@code CreatureOwners} default, asked after every mod that keeps companions.
     */
    public static void registerCreatureTamers(@Nonnull PluginBase plugin) {
        try {
            ZigTamerComponent.register(plugin.getEntityStoreRegistry());
            plugin.getEntityStoreRegistry().registerSystem(new CreatureTamers.Uses());
            plugin.getEntityStoreRegistry().registerSystem(new CreatureTamers.Tamed());
            CreatureOwners.installDefault(CreatureTamers::tamerOf);
            CreatureOwners.contributeFactor();
        } catch (Throwable t) {
            SafeLog.warn("[creatures] the record of tamers could not be registered: no game animal reads as anyone's "
                    + "this boot unless a mod that keeps companions names its owner", t);
        }
    }

    /**
     * Register the creature role action this module adds to the game's NPC vocabulary
     * ({@link BuilderActionZigApplyEffectForOwner#TYPE}: an effect put on a creature's target in the name of the player
     * it acts for), before any role file is read. A failed registration rethrows (R700): a role naming the type would
     * otherwise fail to load.
     */
    public static void registerCreatureActions() {
        try {
            NPCPlugin npc = NPCPlugin.get();
            if (npc == null) {
                throw new IllegalStateException("the NPC plugin is not up");
            }
            npc.registerCoreComponentType(BuilderActionZigApplyEffectForOwner.TYPE,
                    BuilderActionZigApplyEffectForOwner::new);
        } catch (Throwable t) {
            throw new IllegalStateException("[creatures] could not register the creature action "
                    + BuilderActionZigApplyEffectForOwner.TYPE, t);
        }
    }

    /**
     * Register the per-player unlocked-flair set ({@link ZigFlairComponent}) and hang its connect
     * hook, so what a player unlocked is remembered by the library whoever grants it and whoever
     * renders it - the same reasoning as the progress component: per-player state two different
     * mods meet over belongs to the library both already load.
     */
    public static void registerFlairs(@Nonnull PluginBase plugin) {
        try {
            ZigFlairComponent.register(plugin.getEntityStoreRegistry());
            ZigFlairComponent.install(plugin);
        } catch (Throwable t) {
            SafeLog.warn("[flair] could not register ZigFlairComponent", t);
        }
    }

    /**
     * Register the per-player title record ({@link ZigTitleComponent}), read back the persisted
     * record of who shows what ({@code ActiveTitles}) and hang its two hooks: the connect hook
     * attaches the component to every player's holder before the entity joins a store and seeds
     * {@code ActiveTitles} with the shown title, and the disconnect hook writes that record down, so
     * a player who left keeps their title on every row. The library's for the flair reason: the mod
     * that grants a title and the menus that show it are routinely different mods. The mark record
     * ({@link ZigMarkComponent}, what else shows beside a name) registers beside it, its own record with
     * the same hooks, seeding the same process-wide record.
     */
    public static void registerTitles(@Nonnull PluginBase plugin) {
        try {
            ZigTitleComponent.register(plugin.getEntityStoreRegistry());
            ZigTitleComponent.install(plugin);
        } catch (Throwable t) {
            SafeLog.warn("[title] could not register ZigTitleComponent", t);
        }
        try {
            ZigMarkComponent.register(plugin.getEntityStoreRegistry());
            ZigMarkComponent.install(plugin);
        } catch (Throwable t) {
            SafeLog.warn("[mark] could not register ZigMarkComponent", t);
        }
    }

    /**
     * Register the per-player look record ({@link ZigLookComponent}: the looks a player owns and the one they wear) and
     * hang its connect hook, so what a player owns is remembered by the library whoever grants a look and whatever
     * draws it: the flair reasoning again.
     */
    public static void registerLooks(@Nonnull PluginBase plugin) {
        try {
            ZigLookComponent.register(plugin.getEntityStoreRegistry());
            ZigLookComponent.install(plugin);
        } catch (Throwable t) {
            SafeLog.warn("[look] could not register ZigLookComponent", t);
        }
    }

    /**
     * Write the title record and the offline title queue still waiting on their debounce. Called from the
     * library's {@code shutdown()} once its scheduler has stopped: every player's disconnect wrote both, but
     * a change made since (a grant queued for an offline player) waits on a debounce the stop dropped. A
     * stop with nothing new writes nothing, and it never throws.
     */
    public static void shutdown() {
        try {
            ActiveTitles.flush();
            PendingTitles.flush();
        } catch (Throwable t) {
            SafeLog.warn("[title] the title records could not be written at shutdown", t);
        }
    }

    /**
     * Register the two systems behind {@link OverheadIndicators}, the per-viewer picture over an
     * entity's head: the visibility filter, one of the engine's own {@code EntityVisibilityFilter}s so a
     * marker is kept out of every other viewer's set before anything is sent, and the follow pass, one
     * query-less tick per world that repositions, expires and takes down markers on its cadence.
     * Plus the per-world eviction, so an unloading instance world drops its whole table.
     *
     * <p>The library's rather than a consumer's for the usual reason: the ECS system registry is
     * class-keyed, several consumers may show indicators on one server, and two filters would each
     * hide the other's markers from everybody.
     */
    public static void registerOverheadIndicators(@Nonnull PluginBase plugin) {
        try {
            plugin.getEntityStoreRegistry().registerSystem(new OverheadVisibilityFilter());
            plugin.getEntityStoreRegistry().registerSystem(new OverheadFollowSystem());
            WorldEvictors.registerEvictor(OverheadIndicators::onWorldRemoved);
        } catch (Throwable t) {
            SafeLog.warn("[overhead] could not register the overhead indicator systems", t);
        }
    }

    /**
     * Keep {@link PlayerIdentityCache} current. The library owns these two listeners for the same
     * reason it owns the world-lifecycle pair ({@code NpcBootstrap.registerWorldLifecycle}): the
     * cache is common's own primitive, several consumers read it off the world thread, and no
     * consumer can be asked to register another mod's plumbing (nor should two installed consumers
     * each register their own copy).
     */
    public static void registerPlayerIdentity(@Nonnull PluginBase plugin) {
        try {
            plugin.getEventRegistry().registerGlobal(PlayerReadyEvent.class, PlayerIdentityCache::onPlayerReady);
            plugin.getEventRegistry().register(PlayerDisconnectEvent.class, PlayerIdentityCache::onPlayerDisconnect);
        } catch (Throwable t) {
            SafeLog.warn("[identity] could not register the player-identity listeners", t);
        }
    }
}
