package com.ziggfreed.common.proc;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.damage.onhit.ZigCritEvent;
import com.ziggfreed.common.effect.landing.EffectLandings;
import com.ziggfreed.common.health.RecentHostileDamage;
import com.ziggfreed.common.health.ZigHealGivenEvent;
import com.ziggfreed.common.health.ZigHealPastFullEvent;
import com.ziggfreed.common.progress.runtime.Moment;
import com.ziggfreed.common.progress.runtime.MomentListener;
import com.ziggfreed.common.track.source.ExactAmountPayload;
import com.ziggfreed.common.track.source.HarvestPayload;
import com.ziggfreed.common.track.source.SpotPayload;
import com.ziggfreed.common.track.source.TrackSources;
import com.ziggfreed.common.track.source.VictimPayload;
import com.ziggfreed.common.track.source.ZigCreatureReleasedEvent;
import com.ziggfreed.common.world.gather.ZigGatherShapeDoneEvent;
import com.ziggfreed.common.world.growth.ZigFarmBlockReadyEvent;

/**
 * The triggers that ride the library's own moments, a library-default {@link MomentListener}: a player's hit on a
 * creature ({@code DEAL_DAMAGE}: Hit, and SprintHit while they sprint; the creature struck is watched for a landing,
 * {@link ThrownLandings}), a kill ({@code KILL_ENTITY}, its amount the overkill {@link KillBlows} reads), a block broken
 * ({@code BREAK_BLOCK}) and a harvest ({@code PICKUP_ITEM}). A hit counts for the player who struck it, never for an
 * owner a turret's hit was credited to; it also puts the foe struck under the one landing watch, read every tick a
 * while ({@code EffectLandings.watch}, for {@link EffectWatch}). World thread, inside the producer's own dispatch. A
 * heal given (HealGiven) rides zc-core's
 * one heal the same way, through its native event ({@link #onHealGiven}).
 */
final class ProcMoments implements MomentListener {

    /** The one instance, registered at library-default rank. */
    public static final ProcMoments INSTANCE = new ProcMoments();

    /** The library's kill, break, harvest and consume kinds, as their producers fire them. */
    static final String KILL_KIND = "KILL_ENTITY";
    static final String BREAK_KIND = "BREAK_BLOCK";
    static final String HARVEST_KIND = "PICKUP_ITEM";
    static final String PLACE_KIND = "PLACE_BLOCK";
    static final String CONSUME_KIND = "CONSUME_ITEM";

    /**
     * The library moment a block-break or harvest proc is answering on this thread, so a {@code RerollBonus} can hand
     * that same moment to the bonus rows again; null outside one.
     */
    private static final ThreadLocal<Moment> ANSWERING = new ThreadLocal<>();

    private ProcMoments() {
    }

    @Override
    public void react(@Nonnull Moment moment) {
        String kind = moment.kindId();
        if (TrackSources.DEAL_DAMAGE.equalsIgnoreCase(kind)) {
            onHit(moment);
        } else if (KILL_KIND.equalsIgnoreCase(kind)) {
            if (Procs.listens(ProcTrigger.KILL)) {
                VictimPayload victim = moment.payload(VictimPayload.class);
                Ref<EntityStore> slain = victim == null ? null : victim.victimRef();
                Damage blow = KillBlows.blow(moment.store(), slain);
                // A kill a proc's Strike landed is no moment for any proc, so a strike carries nothing further.
                if (ProcMarks.struck(blow)) {
                    return;
                }
                fire(moment, ProcTrigger.KILL, slain, null, KillBlows.overkill(blow), null, moment.target(), null);
            }
        } else if (BREAK_KIND.equalsIgnoreCase(kind)) {
            if (Procs.listens(ProcTrigger.BLOCK_BREAK)) {
                answering(moment, () -> fire(moment, ProcTrigger.BLOCK_BREAK, null, null,
                        Math.max(1L, moment.amount()), moment.target(), moment.target(), spotOf(moment)));
            }
        } else if (PLACE_KIND.equalsIgnoreCase(kind)) {
            if (Procs.listens(ProcTrigger.BLOCK_PLACE)) {
                fire(moment, ProcTrigger.BLOCK_PLACE, null, null, 1.0, null, moment.target(), spotOf(moment));
            }
        } else if (HARVEST_KIND.equalsIgnoreCase(kind)) {
            if (Procs.listens(ProcTrigger.HARVEST)) {
                HarvestPayload harvest = moment.payload(HarvestPayload.class);
                String block = harvest == null ? null : harvest.harvestedBlock();
                String subject = block == null || block.isBlank() ? moment.target() : block;
                answering(moment, () -> fire(moment, ProcTrigger.HARVEST, null, null,
                        Math.max(1L, moment.amount()), null, subject, spotOf(moment)));
            }
        } else if (CONSUME_KIND.equalsIgnoreCase(kind) && Procs.listens(ProcTrigger.CONSUME)) {
            fire(moment, ProcTrigger.CONSUME, null, null, Math.max(1L, moment.amount()), null, moment.target(), null);
        }
    }

    /** Run {@code fire} with {@code moment} as the one a {@code RerollBonus} hands back to the bonus rows. */
    private static void answering(@Nonnull Moment moment, @Nonnull Runnable fire) {
        Moment outer = ANSWERING.get();
        ANSWERING.set(moment);
        try {
            fire.run();
        } finally {
            if (outer == null) {
                ANSWERING.remove();
            } else {
                ANSWERING.set(outer);
            }
        }
    }

    /** The library moment a block-break or harvest proc is answering on this thread, or null outside one. */
    @Nullable
    static Moment answering() {
        return ANSWERING.get();
    }

    /** Where {@code moment} happened, when its payload names a place ({@link SpotPayload}); null otherwise. */
    @Nullable
    private static Vector3i spotOf(@Nonnull Moment moment) {
        SpotPayload spot = moment.payload(SpotPayload.class);
        Vector3i at = spot == null ? null : spot.spot();
        return at == null ? null : new Vector3i(at);
    }

    private static void onHit(@Nonnull Moment moment) {
        boolean hit = Procs.listens(ProcTrigger.HIT);
        boolean sprint = Procs.listens(ProcTrigger.SPRINT_HIT);
        boolean watch = !ProcConfig.getInstance().watched(true).isEmpty();
        boolean thrown = Procs.listens(ProcTrigger.THROWN_LANDING);
        if (!hit && !sprint && !watch && !thrown) {
            return;
        }
        HitPayload payload = moment.payload(HitPayload.class);
        if (payload == null) {
            return;
        }
        Damage damage = payload.damage();
        Ref<EntityStore> striker = damage.getSource() instanceof Damage.EntitySource source ? source.getRef() : null;
        if (striker == null || striker != moment.ref()) {
            return;
        }
        ExactAmountPayload exact = moment.payload(ExactAmountPayload.class);
        double amount = exact == null ? moment.amount() : exact.exactAmount();
        Ref<EntityStore> victim = payload.victimRef();
        if (watch) {
            EffectLandings.watch(victim, System.nanoTime());
        }
        if (thrown && !ProcMarks.fromProc(damage)) {
            ThrownLandings.launched(moment.ref(), victim, System.nanoTime());
        }
        if (hit) {
            fire(moment, ProcTrigger.HIT, victim, damage, amount, null, null, null);
        }
        if (sprint && sprinting(moment)) {
            fire(moment, ProcTrigger.SPRINT_HIT, victim, damage, amount, null, null, null);
        }
    }

    private static boolean sprinting(@Nonnull Moment moment) {
        try {
            MovementStatesComponent states = moment.store().getComponent(moment.ref(),
                    MovementStatesComponent.getComponentType());
            MovementStates now = states == null ? null : states.getMovementStates();
            return now != null && now.sprinting;
        } catch (Throwable t) {
            return false;
        }
    }

    private static void fire(@Nonnull Moment moment, @Nonnull ProcTrigger trigger,
            @Nullable Ref<EntityStore> target, @Nullable Damage damage,
            double amount, @Nullable String blockId, @Nullable String subjectId, @Nullable Vector3i spot) {
        Procs.fire(new ProcMoment(trigger, moment.store(), moment.commandBuffer(), moment.ref(), target, damage, amount,
                blockId, null, null, null, 0.0, null, null, null, subjectId, spot));
    }

    /**
     * A critical hit landed (zc-entity's crit step): the attacker's Crit procs, with the step's command buffer. Only a
     * player's crit runs any ({@link Procs#fire}). Never throws.
     */
    static void onCrit(@Nonnull ZigCritEvent event) {
        try {
            Procs.crit(event.store(), event.commandBuffer(), event.attacker(), event.target(), event.damage());
        } catch (Throwable t) {
            Procs.failed("a critical hit", t);
        }
    }

    /**
     * A gather shape finished for a player (zc-world's {@code ZigGatherShapeDoneEvent}): a ShapeDone moment for them,
     * about the shape (its id what a proc's {@code Match} reads), its amount the blocks it took, its place the block it
     * started from. World thread, outside any system's tick. Never throws.
     */
    static void onShapeDone(@Nonnull ZigGatherShapeDoneEvent event) {
        try {
            if (!Procs.listens(ProcTrigger.SHAPE_DONE) || !event.player().isValid()) {
                return;
            }
            Procs.fire(ProcMoment.about(ProcTrigger.SHAPE_DONE, event.store(), event.commandBuffer(), event.player(),
                    event.blocks(), event.originBlockId(), event.shapeId(), event.origin()));
        } catch (Throwable t) {
            Procs.failed("a gather shape finished", t);
        }
    }

    /**
     * A farming block a player placed came ready (zc-world's {@code ZigFarmBlockReadyEvent}): a Ripened moment for
     * that player while they stand in the block's world, about the block (its id what a proc's {@code Match} reads),
     * at its place. Nothing for a placer who is offline or in another world. World thread. Never throws.
     */
    static void onFarmBlockReady(@Nonnull ZigFarmBlockReadyEvent event) {
        try {
            if (!Procs.listens(ProcTrigger.RIPENED)) {
                return;
            }
            PlayerRef placer = Universe.get().getPlayer(event.placerId());
            World world = event.world();
            if (placer == null || world.getWorldConfig() == null
                    || !world.getWorldConfig().getUuid().equals(placer.getWorldUuid())) {
                return;
            }
            Ref<EntityStore> ref = placer.getReference();
            if (ref == null || !ref.isValid()) {
                return;
            }
            Procs.fire(ProcMoment.about(ProcTrigger.RIPENED, ref.getStore(), null, ref, 1.0, event.blockId(),
                    event.blockId(), event.position()));
        } catch (Throwable t) {
            Procs.failed("a farming block come ready", t);
        }
    }

    /**
     * A player set free a creature an item stands up (zc-track's {@code ZigCreatureReleasedEvent}: one born into the
     * world, or one let go with no body by a {@code TakeHeld} release): a Release moment for that player while they
     * stand in that world, about the creature (its role what a proc's {@code Match} reads, the creature its target,
     * none for a release with no body), at the block it stood up in or was let go at. Nothing for a player who is
     * offline or in another world. World thread. Never throws.
     */
    static void onCreatureReleased(@Nonnull ZigCreatureReleasedEvent event) {
        try {
            if (!Procs.listens(ProcTrigger.RELEASE)) {
                return;
            }
            PlayerRef player = Universe.get().getPlayer(event.playerId());
            World world = event.world();
            if (player == null || world.getWorldConfig() == null
                    || !world.getWorldConfig().getUuid().equals(player.getWorldUuid())) {
                return;
            }
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid()) {
                return;
            }
            // A creature let go with no body (a TakeHeld release) names none: the moment is about its role alone.
            Ref<EntityStore> creature = event.creatureId() == null ? null
                    : ref.getStore().getExternalData().getRefFromUUID(event.creatureId());
            Vector3i spot = new Vector3i((int) Math.floor(event.position().x), (int) Math.floor(event.position().y),
                    (int) Math.floor(event.position().z));
            Procs.fire(new ProcMoment(ProcTrigger.RELEASE, ref.getStore(), null, ref,
                    creature != null && creature.isValid() ? creature : null, null, 1.0, null, null, null, null,
                    0.0, null, null, null, event.roleId(), spot));
        } catch (Throwable t) {
            Procs.failed("a creature stood up from an item", t);
        }
    }

    /**
     * A heal a player gives is landing (zc-core's {@code ZigHealGivenEvent}, fired by the one heal): a HealGiven
     * moment for the healer, about the one healed (no one on a self-heal), its amount what the heal restores. A heal a
     * proc's own actions gave runs once that proc is done ({@link Procs#fire}). A tick of a heal over time is no
     * moment ({@code ZigHealGivenEvent.overTime}): it still earns healing credit, but a knack answering heals given
     * never hears every tick of a running heal. One rule for every heal, on oneself, another player or a creature
     * acting for one (R1291): it is a moment only for what the hits of creatures and enemy players took off the one
     * healed in the last ten seconds, drawn from its hostile record (zc-core's {@code RecentHostileDamage.drawHostile},
     * held to what it is missing, apart from the healing credit), its amount that share: a fall, drowning, fire, a
     * hurt of the healed one's own or of the healer's heals for nothing a knack hears, so no heal-given talent is
     * farmed, while a healer in a PvP fight keeps every one. World thread, inside the heal.
     */
    static void onHealGiven(@Nonnull ZigHealGivenEvent event) {
        try {
            if (event.overTime() || !Procs.listens(ProcTrigger.HEAL_GIVEN) || !event.healer().isValid()) {
                return;
            }
            double amount = RecentHostileDamage.drawHostile(event.store(), event.healer(), event.target(),
                    event.amount());
            if (!(amount > 0.0)) {
                return;
            }
            Ref<EntityStore> target = event.selfHeal() ? null : event.target();
            Procs.fire(new ProcMoment(ProcTrigger.HEAL_GIVEN, event.store(), null, event.healer(), target, null,
                    amount, null));
        } catch (Throwable t) {
            Procs.failed("a heal given", t);
        }
    }

    /**
     * A heal a player gives carries more than the one healed has room for (zc-core's {@code ZigHealPastFullEvent},
     * fired by the one heal): a HealPastFull moment for the healer, about the one healed (the healer on a self-heal, so
     * what it does lands on whoever the heal reached), its amount the part past full. It asks nothing of what hurt them
     * (R1291's hostile record gates heals given, not this): the part past full restores nothing and pays no healing
     * credit, so a knack answering it gives the one healed something (a ward) and the healer nothing to farm. A heal a
     * proc's own actions gave runs once that proc is done ({@link Procs#fire}). A tick of a heal over time counts too,
     * since its part past full is healing past full as much as an instant heal's: a knack that must not answer every
     * tick keeps its own wait (a per-target one, once a second). World thread, inside the heal.
     */
    static void onHealPastFull(@Nonnull ZigHealPastFullEvent event) {
        try {
            if (!Procs.listens(ProcTrigger.HEAL_PAST_FULL) || !event.healer().isValid()
                    || !event.target().isValid() || !(event.amount() > 0f)) {
                return;
            }
            Procs.fire(new ProcMoment(ProcTrigger.HEAL_PAST_FULL, event.store(), null, event.healer(), event.target(),
                    null, event.amount(), null));
        } catch (Throwable t) {
            Procs.failed("a heal past full", t);
        }
    }
}
