package com.ziggfreed.common.proc;

import javax.annotation.Nonnull;

import com.hypixel.hytale.event.EventPriority;
import com.hypixel.hytale.server.core.event.events.BootEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.plugin.JavaPlugin;
import com.ziggfreed.common.damage.onhit.ZigCritEvent;
import com.ziggfreed.common.effect.landing.EffectLandings;
import com.ziggfreed.common.health.ZigHealGivenEvent;
import com.ziggfreed.common.health.ZigHealPastFullEvent;
import com.ziggfreed.common.interaction.type.InteractionTypes;
import com.ziggfreed.common.loot.reward.RewardKinds;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.gather.ZigGatherShapeDoneEvent;
import com.ziggfreed.common.track.source.ZigCreatureReleasedEvent;
import com.ziggfreed.common.world.growth.ZigFarmBlockReadyEvent;

/**
 * Registers the proc runtime at library setup, called once from the wiring root's {@code setup()}: the systems behind
 * the triggers the family had no moment for (a jump, a projectile's miss, the health a killing blow took), the holder
 * pass and the forgetting of an entity that left; the reaction
 * on the library's own moments (hit, kill, break, harvest) at library-default rank, on zc-core's heal given and heal
 * past full, on
 * zc-entity's critical hit and on zc-effects' one landing watch (the effect moments, {@link EffectWatch}); the
 * counters' reading; a care's claim of an older tamed animal ({@link CareClaims}); and a departing player's waits
 * forgotten. The three stores (procs, counters, held effects) are registered with the other
 * framework stores. Registration only ({@code RootRegistrationOnlyTest}); a failed system registration throws here,
 * at setup.
 */
@Internal
public final class ProcBootstrap {

    private ProcBootstrap() {
    }

    /** Everything the runtime registers, in order. */
    public static void install(@Nonnull JavaPlugin plugin) {
        plugin.getEntityStoreRegistry().registerSystem(new ProcSystems.Taken());
        plugin.getEntityStoreRegistry().registerSystem(new ProcSystems.Incoming());
        plugin.getEntityStoreRegistry().registerSystem(new CompanionHits.Coming());
        plugin.getEntityStoreRegistry().registerSystem(new CompanionHits.Landed());
        plugin.getEntityStoreRegistry().registerSystem(new ProcSystems.ChainStarts());
        plugin.getEntityStoreRegistry().registerSystem(new ProcSystems.Landing());
        plugin.getEntityStoreRegistry().registerSystem(new ProcSystems.Jump());
        plugin.getEntityStoreRegistry().registerSystem(new ProcSystems.MoveEdges());
        plugin.getEntityStoreRegistry().registerSystem(new WokeSystem());
        plugin.getEntityStoreRegistry().registerSystem(new KillBlows.Stamp());
        plugin.getEntityStoreRegistry().registerSystem(new ProjectileMisses.Left());
        plugin.getEntityStoreRegistry().registerSystem(new ProjectileMisses.ConfigLeft());
        plugin.getEntityStoreRegistry().registerSystem(new ProjectileMisses.Launched());
        plugin.getEntityStoreRegistry().registerSystem(new ProjectileMisses.Landed());
        plugin.getEntityStoreRegistry().registerSystem(new ProjectileMisses.Spent());
        plugin.getEntityStoreRegistry().registerSystem(new ProjectileMisses.Dropped());
        plugin.getEntityStoreRegistry().registerSystem(new ProcSystems.HolderPass());
        plugin.getEntityStoreRegistry().registerSystem(new ProcSystems.Left());
        plugin.getEntityStoreRegistry().registerSystem(new ProcSystems.Died());
        plugin.getEventRegistry().register(PlayerDisconnectEvent.class, ProcCooldowns::onDisconnect);
        plugin.getEventRegistry().register(ZigHealGivenEvent.class, ProcMoments::onHealGiven);
        plugin.getEventRegistry().register(ZigHealPastFullEvent.class, ProcMoments::onHealPastFull);
        plugin.getEventRegistry().register(ZigCritEvent.class, ProcMoments::onCrit);
        plugin.getEventRegistry().register(ZigGatherShapeDoneEvent.class, ProcMoments::onShapeDone);
        plugin.getEventRegistry().register(ZigFarmBlockReadyEvent.class, ProcMoments::onFarmBlockReady);
        plugin.getEventRegistry().register(ZigCreatureReleasedEvent.class, ProcMoments::onCreatureReleased);
        // Claim by care: a tamed animal nobody owns becomes the first carer's where he may build.
        plugin.getEventRegistry().register(ZigAnimalCareEvent.class, CareClaims::onCare);
        // Once the roles are in: prove the read a harvest or lay that pays once more makes (nothing while no mod asks).
        plugin.getEventRegistry().register(EventPriority.LATE, BootEvent.class, event -> LivestockRoles.onBoot());
        EffectLandings.register(EffectWatch.WATCHER);
        EffectLandings.register(HitCredit.WATCHER);
        StatHolds.register("proc cooldown cut", Procs.cooldownCutHold());
        // The Held Effects screen (OwnerForms/Held_Effects.json) writes held-effects.json one effect at a time: each
        // Default read off the store under the owner's layer, each write through the store's own entry writer.
        OwnerFileBindings.register(OwnerFileBinding.keyedStore(ProcOwnerLayers.HELD_EFFECTS_BINDING,
                ProcOwnerLayers::heldEffectsFile,
                HeldEffectConfig.getInstance(), HeldEffectAsset.CODEC, ProcOwnerLayers::reloadHeldEffects));
        // The procs' owner file, edited one proc at a time on the Procs screen (switch, order, chance, strength, wait).
        OwnerFileBindings.register(ProcOwnerLayers.procsBinding());
        // The Senses screen (OwnerForms/Senses.json) writes senses.json one sense at a time; a player leaving takes
        // the compass marks their senses put up.
        OwnerFileBindings.register(OwnerFileBinding.keyedStore(ProcOwnerLayers.SENSES_BINDING,
                ProcOwnerLayers::sensesFile, SenseConfig.getInstance(), SenseAsset.CODEC,
                ProcOwnerLayers::reloadSenses));
        plugin.getEventRegistry().register(PlayerDisconnectEvent.class, Senses::onDisconnect);
        // The counters' owner file, edited one counter at a time on the Counters screen (switch, size, decay, saved,
        // daily, wraps, stack amounts).
        OwnerFileBindings.register(CounterOwnerForm.binding());
        // The Counter reward kind moves a counter from a roll no proc answers (a lootable a station rolls each cycle).
        CounterRewardKind.registerInto(RewardKinds.shared());
        // The chain step that moves a counter (an ability's body spending a saved charge).
        InteractionTypes.register(plugin, ZigCounterInteraction.TYPE_NAME, ZigCounterInteraction.class,
                ZigCounterInteraction.codec());
        // A room's builder, for a ZigRoom naming BuiltBy Pick: a player who holds the talent (Track/Pick) built it.
        RoomBuilderPicks.register();
        // The chain step that gives a proc's wait back (a cast a proc ran, refused after the wait was stamped).
        InteractionTypes.register(plugin, ZigProcRefundInteraction.TYPE_NAME, ZigProcRefundInteraction.class,
                ZigProcRefundInteraction.codec());
        try {
            ProcFactors.contribute();
            DotFactors.contribute();
            EffectLeftFactors.contribute();
            ProgressionRuntime.defaults(Procs.OWNER).momentListener(ProcMoments.INSTANCE);
        } catch (Throwable t) {
            SafeLog.warn("[proc] the procs could not be hung on the produced moments or claim their reading, so no "
                    + "Hit, Kill, BlockBreak or Harvest proc runs this boot", t);
        }
    }
}
