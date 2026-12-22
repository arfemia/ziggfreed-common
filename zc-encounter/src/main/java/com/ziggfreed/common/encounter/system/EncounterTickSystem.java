package com.ziggfreed.common.encounter.system;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.builtin.encountermanager.EncounterManager;
import com.hypixel.hytale.builtin.encountermanager.EncounterManagerSystems;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatsModule;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.spawning.SpawnLineage;
import com.ziggfreed.common.encounter.asset.EncounterBindingAsset;
import com.ziggfreed.common.encounter.asset.EncounterBindingConfig;
import com.ziggfreed.common.encounter.event.Encounters;
import com.ziggfreed.common.encounter.event.ResetReason;
import com.ziggfreed.common.encounter.payout.EncounterDiscovery;
import com.ziggfreed.common.encounter.run.AddScaling;
import com.ziggfreed.common.encounter.run.DamageStep;
import com.ziggfreed.common.encounter.run.EncounterChunkHold;
import com.ziggfreed.common.encounter.run.EncounterLifecycle;
import com.ziggfreed.common.encounter.run.EncounterMembership;
import com.ziggfreed.common.encounter.run.EncounterRun;
import com.ziggfreed.common.encounter.run.EncounterRuns;
import com.ziggfreed.common.encounter.run.EncounterScaling;
import com.ziggfreed.common.encounter.run.EncounterSubjects;
import com.ziggfreed.common.encounter.run.EncounterWaves;
import com.ziggfreed.common.encounter.run.ZigEncounterRun;
import com.ziggfreed.common.encounter.seam.RunScale;
import com.ziggfreed.common.encounter.validate.EncounterScripts;
import com.ziggfreed.common.encounter.wave.WaveDamage;
import com.ziggfreed.common.encounter.wave.WaveRamp;
import com.ziggfreed.common.encounter.wave.WaveRules;
import com.ziggfreed.common.util.EntityIdentifierUtil;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * Once per tick per encounter entity, AFTER the engine's own tick has run the script: re-resolve
 * the subject and the members and refresh the hot indexes (the encounter's spawn lineage among
 * them), seed the party, credit presence, apply or reconcile the health scale, scale the adds its
 * spawners raised since the last tick, hold its chunk section and its subject's ticking while the fight
 * is open (or owned and still waiting for its party), watch for a wipe or a timeout, and move the map
 * marker. Nothing here decides the fight; it reads what the engine decided.
 *
 * <p>Not parallel: members are player entities that may stand in two overlapping fights at once,
 * which is the same reason the engine's own member tick is serial.
 */
@Internal
public final class EncounterTickSystem extends EntityTickingSystem<EntityStore> {

    private final Set<Dependency<EntityStore>> dependencies = Set.of(
            new SystemDependency<>(Order.AFTER, EncounterManagerSystems.TickSystem.class));

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return EncounterManager.getComponentType();
    }

    @Nonnull
    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return dependencies;
    }

    @Override
    public boolean isParallel(int archetypeChunkSize, int taskCount) {
        return false;
    }

    @Override
    public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk,
            @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        try {
            EncounterManager manager = archetypeChunk.getComponent(index, EncounterManager.getComponentType());
            if (manager == null || !manager.isBuilt() || manager.getEncounterId() == null) {
                return;
            }
            ZigEncounterRun run = ZigEncounterRun.TYPE == null ? null
                    : archetypeChunk.getComponent(index, ZigEncounterRun.TYPE);
            if (run == null || run.isEnded()) {
                return;
            }
            String encounterId = manager.getEncounterId();
            EncounterBindingAsset row = EncounterBindingConfig.getInstance().forEncounter(encounterId);
            if (row != null && !row.isEnabled()) {
                return;
            }
            Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
            long now = System.currentTimeMillis();
            SpawnLineage lineage = archetypeChunk.getComponent(index, SpawnLineage.getComponentType());
            tickOne(store, ref, run, encounterId, row, dt, now, lineage == null ? null : lineage.getLineageId());
        } catch (Throwable t) {
            SafeLog.warn(Encounters.LOG_PREFIX + " tick failed", t);
        }
    }

    private static void tickOne(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull ZigEncounterRun run, @Nonnull String encounterId, @Nullable EncounterBindingAsset row,
            float dt, long now, @Nullable String lineageId) {
        UUID worldUuid = EncounterLifecycle.worldUuid(store);
        run.bindWorld(worldUuid);
        if (!EncounterRuns.isTracked(run.runId()) && worldUuid != null) {
            EncounterRuns.track(run, worldUuid, encounterId, ref);
        }

        // The subject, re-resolved every tick through the script's own slot.
        Ref<EntityStore> subject = EncounterSubjects.resolve(store, ref, row == null ? null : row.getSubject(),
                row != null);
        if (subject != null && !run.hasSubject()) {
            UUID subjectUuid = EncounterSubjects.uuidOf(store, subject);
            if (subjectUuid != null) {
                String mobId = EntityIdentifierUtil.getMobId(store, subject);
                run.bindSubject(subjectUuid, mobId, now);
                SafeLog.info(Encounters.LOG_PREFIX + " subject bound run=" + EncounterRun.shortId(run.runId())
                        + " encounter=" + encounterId + " mob=" + (mobId == null ? "?" : mobId));
            }
        }
        EncounterRuns.indexSubject(run.runId(), subject);

        // The members: the engine's roster, plus whoever the spawn call seeded, plus, once the run is won, every
        // player its defeat credited, so a GrantReward after the defeat pays them wherever they stand.
        EncounterMembership.stampSeeded(store, ref, run);
        EncounterMembership.stampCredited(store, ref, run);
        List<Ref<EntityStore>> memberRefs = EncounterRuns.memberRefs(store, ref);
        int alive = 0;
        boolean counting = run.isEngaged() && !run.isConcluded();
        for (Ref<EntityStore> member : memberRefs) {
            PlayerRef player = store.getComponent(member, PlayerRef.getComponentType());
            if (player == null || player.getUuid() == null) {
                continue;
            }
            run.noteMember(player.getUuid(), player.getUsername());
            if (store.getComponent(member, DeathComponent.getComponentType()) == null) {
                alive++;
            }
            if (counting) {
                EncounterRuns.LEDGER.creditPresence(run.runId(), player.getUuid(), player.getUsername(), dt);
            }
        }
        EncounterRuns.indexMembers(run.runId(), memberRefs);
        // The encounter's own lineage, which the engine copies onto everything its spawners raise.
        EncounterRuns.indexLineage(run.runId(), lineageId);

        // An engage the script never announces: the subject bound and the grace ran out.
        if (!run.isEngaged() && !run.isConcluded() && run.hasSubject()
                && !EncounterScripts.authorsEngaged(encounterId)) {
            int grace = row == null || row.getTiming() == null
                    ? EncounterBindingAsset.Timing.DEFAULT_ENGAGE_GRACE_SECONDS : row.getTiming().engageGraceSeconds();
            if (now - run.subjectBoundAtMs() >= Math.max(0, grace) * 1000L) {
                EncounterLifecycle.engage(store, ref, run, encounterId, "grace");
            }
        }

        // The run's step (a dungeon tier's), asked once per run, so the subject's scale and the adds read it.
        if (!run.isConcluded()) {
            EncounterScaling.runScaleOf(store, ref, run);
        }

        // The health scale: once at the bind, again after each phase.
        if (subject != null && !run.isConcluded()) {
            scale(store, subject, run, row, memberRefs);
        }

        // An endless wave run's rules, asked of its dungeon once a second; the halt the moment its run ends.
        EncounterWaves.refresh(store, ref, run, encounterId, now);

        // The adds the encounter's spawners raised since the last tick, each scaled once.
        scaleAdds(store, run, row, subject, memberRefs);

        // The section hold. An OPEN fight holds its chunk section ticking so the two guards below are
        // measured by this tick and never cut short by a sleeping section; a fight someone OWNS (a round's,
        // spawned at its arena while the party is still elsewhere) holds it from the spawn, so the encounter
        // waits at its anchor for them instead of being unloaded, and its run (owner, difficulty, party,
        // multiplier, none of it saved with the chunk) lost, seconds after it rose. The subject can stand in
        // another section than the encounter entity, and since Update 7 each section sleeps on its own timer,
        // so its section is held too. Neither call wakes anything, so this system may make them.
        if (!run.isConcluded() && (run.isEngaged() || run.ownerKey() != null)) {
            EncounterChunkHold.holdTicking(store, ref);
            if (subject != null) {
                EncounterChunkHold.holdTicking(store, subject);
            }
        }

        // A wipe, or a run that outlived its budget.
        if (run.isEngaged() && !run.isConcluded()) {
            EncounterBindingAsset.Timing timing = row == null ? null : row.getTiming();
            int wipeGrace = timing == null ? EncounterBindingAsset.Timing.DEFAULT_WIPE_GRACE_SECONDS : timing.wipeGraceSeconds();
            int maxRun = timing == null ? EncounterBindingAsset.Timing.DEFAULT_MAX_RUN_SECONDS : timing.maxRunSeconds();
            if (alive == 0) {
                run.markEmptySince(now);
                if (now - run.emptySinceMs() >= Math.max(0, wipeGrace) * 1000L) {
                    EncounterLifecycle.wipe(store, ref, run, encounterId, run.allKnownMembersDead());
                }
            } else {
                run.markOccupied();
            }
            if (!run.isConcluded() && maxRun > 0 && run.elapsedMs(now) >= maxRun * 1000L) {
                EncounterLifecycle.reset(store, ref, run, encounterId, ResetReason.TIMEOUT, true);
                return;
            }
        }

        EncounterDiscovery.follow(store, ref, run, row, now);
    }

    private static void scale(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> subject,
            @Nonnull ZigEncounterRun run, @Nullable EncounterBindingAsset row, @Nonnull List<Ref<EntityStore>> memberRefs) {
        EncounterBindingAsset.Scale spec = row == null ? null : row.getScale();
        boolean first = !run.isScaleApplied();
        boolean reconcile = !first && run.needsPhaseReconcile() && (spec == null || spec.reconcileOnPhase());
        if (!first && !reconcile) {
            return;
        }
        if (!statsReady(store, subject)) {
            return; // balancing has not run on the subject yet; try again next tick
        }
        double perPower = spec == null ? EncounterBindingAsset.Scale.DEFAULT_HEALTH_PER_POWER_POINT
                : spec.healthPerPowerPoint();
        double power = EncounterScaling.powerFor(store, subject, memberRefs, perPower);
        int members = EncounterScaling.memberCount(memberRefs, run);
        double factor = EncounterScaling.factor(spec, members, power, EncounterScaling.runMultiplier(run));
        boolean changed = EncounterScaling.apply(store, subject, factor, first);
        RunScale step = run.runScale() == null ? RunScale.NONE : run.runScale();
        boolean damage = DamageStep.apply(store, subject, DamageStep.RUN_KEY, step.damagePercent());
        run.noteScale(factor);
        if (changed || first) {
            SafeLog.info(Encounters.LOG_PREFIX + " scale run=" + EncounterRun.shortId(run.runId()) + " factor="
                    + Math.round(factor * 100.0) / 100.0 + " members=" + members
                    + (power > 0.0 ? " power=" + Math.round(power) : "")
                    + (step.none() ? "" : " run_step=x" + step.health() + (damage ? " damage=+"
                            + step.damagePercent() + "%" : ""))
                    + (first ? " (applied)" : " (reconciled)"));
        }
    }

    /**
     * Scale what the encounter's spawners raised since the last tick (every NPC that took this
     * encounter's lineage, noted by {@code EncounterAddSystem}): once each, by the row's
     * {@code Scale.Adds}, never the subject (checked by reference and by uuid, since an in-place role
     * change reissues the boss's reference). An add whose health is not built yet waits for a later tick.
     *
     * <p>In an endless wave run each add also takes its wave's ramp ({@link WaveRamp}): its health step multiplies
     * the party scale into the one modifier (the engine sums multiplicative modifiers, so a second key would add to
     * the party scale rather than grow it), and its damage step goes on as a modifier of its every-type damage bonus
     * stat ({@link WaveDamage}). The wave is the one standing as the add is scaled, a boss wave's by its return.
     */
    private static void scaleAdds(@Nonnull Store<EntityStore> store, @Nonnull ZigEncounterRun run,
            @Nullable EncounterBindingAsset row, @Nullable Ref<EntityStore> subject,
            @Nonnull List<Ref<EntityStore>> memberRefs) {
        Map<Ref<EntityStore>, Integer> pending = EncounterRuns.takePendingAdds(run.runId());
        if (pending.isEmpty()) {
            return;
        }
        EncounterBindingAsset.AddScale spec = row == null || row.getScale() == null ? null : row.getScale().getAdds();
        int members = EncounterScaling.memberCount(memberRefs, run);
        double perPower = spec == null ? 0.0 : spec.healthPerPowerPoint();
        double party = run.isConcluded() ? 1.0
                : EncounterScaling.addFactor(spec, members, EncounterScaling.powerFor(store, subject, memberRefs, perPower));
        WaveRules.Wave wave = EncounterWaves.standing(run);
        WaveRamp ramp = wave == null || run.endless() == null ? WaveRamp.NONE : run.endless().ramp();
        // The run's step (a dungeon tier's) grows every add as it grows the subject, its damage under a key of its own.
        RunScale runStep = run.isConcluded() || run.runScale() == null ? RunScale.NONE : run.runScale();
        double factor = (wave == null ? party : party * ramp.health(wave)) * runStep.health();
        int damagePercent = wave == null ? 0 : WaveDamage.percentOf(ramp.damage(wave));
        int stepPercent = runStep.damagePercent();
        boolean scales = factor != 1.0 || damagePercent > 0 || stepPercent > 0;
        int scaled = 0;
        for (Map.Entry<Ref<EntityStore>, Integer> waiting : pending.entrySet()) {
            Ref<EntityStore> add = waiting.getKey();
            boolean present = add.isValid();
            boolean isSubject = present && (add.equals(subject)
                    || (run.subjectUuid() != null && run.subjectUuid().equals(EncounterSubjects.uuidOf(store, add))));
            AddScaling.Step step = AddScaling.step(scales, present, isSubject, present && statsReady(store, add),
                    waiting.getValue());
            if (step == AddScaling.Step.APPLY) {
                boolean health = factor != 1.0 && EncounterScaling.applyToAdd(store, add, factor);
                boolean damage = damagePercent > 0 && WaveDamage.apply(store, add, damagePercent);
                boolean stepped = stepPercent > 0 && DamageStep.apply(store, add, DamageStep.RUN_KEY, stepPercent);
                if (health || damage || stepped) {
                    scaled++;
                }
            } else if (step == AddScaling.Step.WAIT) {
                EncounterRuns.requeuePendingAdd(run.runId(), add, waiting.getValue() + 1);
            }
        }
        if (scaled > 0) {
            SafeLog.info(Encounters.LOG_PREFIX + " adds run=" + EncounterRun.shortId(run.runId()) + " scaled="
                    + scaled + " factor=" + Math.round(factor * 100.0) / 100.0 + " members=" + members
                    + (wave == null ? "" : " wave=" + wave.number() + (wave.boss() ? " (boss return "
                            + wave.returns() + ")" : "") + " damage=+" + damagePercent + "%")
                    + (runStep.none() ? "" : " run_step=x" + runStep.health() + " damage=+" + stepPercent + "%"));
        }
    }

    private static boolean statsReady(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> entity) {
        try {
            EntityStatMap stats = store.getComponent(entity, EntityStatsModule.get().getEntityStatMapComponentType());
            return stats != null && stats.get(DefaultEntityStatTypes.getHealth()) != null;
        } catch (Throwable t) {
            return false;
        }
    }
}
