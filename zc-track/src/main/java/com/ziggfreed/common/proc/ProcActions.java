package com.ziggfreed.common.proc;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.ChangeVelocityType;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.protocol.VelocityThresholdStyle;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.knockback.KnockbackComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSystems;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.splitvelocity.VelocityConfig;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.cast.WorldTasks;
import com.ziggfreed.common.effect.EffectAdds;
import com.ziggfreed.common.effect.control.AggroControl;
import com.ziggfreed.common.effect.control.GuardControl;
import com.ziggfreed.common.effect.control.ControlLanding;
import com.ziggfreed.common.effect.control.CreatureLeads;
import com.ziggfreed.common.effect.ground.GroundZones;
import com.ziggfreed.common.effect.landing.EffectLandings;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.health.HealthUtil;
import com.ziggfreed.common.interaction.NativeChainFire;
import com.ziggfreed.common.instance.reward.NativeLootService;
import com.ziggfreed.common.loot.FactorLookup;
import com.ziggfreed.common.loot.GroundSpillSinks;
import com.ziggfreed.common.loot.LootEngine;
import com.ziggfreed.common.loot.LootRef;
import com.ziggfreed.common.loot.reward.LootRewardKinds;
import com.ziggfreed.common.progress.runtime.Moment;
import com.ziggfreed.common.stats.StatIndexCache;
import com.ziggfreed.common.stats.condition.BossRules;
import com.ziggfreed.common.stats.condition.ConditionalStats;
import com.ziggfreed.common.stats.condition.ControlKind;
import com.ziggfreed.common.stats.condition.EffectFamilies;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.stats.condition.ProjectileHits;
import com.ziggfreed.common.stats.damage.SentOnHits;
import com.ziggfreed.common.world.BlockAsk;
import com.ziggfreed.common.world.SectionBlockCursor;
import com.ziggfreed.common.world.gather.GatherShapes;
import com.ziggfreed.common.world.recall.Recalls;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.util.SafeLog;

/**
 * What a proc does ({@link ProcAction}), each through the engine's own call: an effect put on with the holder as its
 * owner (so its damage and a kill it lands credit them) and this application's damage multiplier; effects taken off
 * by id or effect family; a stat's current value moved (the engine holds it between its bounds); a heal through
 * CommonLib's one heal, the holder its giver; a coming hit lowered before it lands (its amount, or its cancel); a
 * block's stamina cost cut through the engine's own drain multiplier; a projectile's coming hit turned back at its
 * shooter through the engine's own damage; a counter changed; a push or pull through the
 * engine's velocity with the game's own knockback settings (a creature pushed is watched for its landing,
 * {@link ThrownLandings}); a creature taunted onto the
 * holder (zc-effects' {@code AggroControl}); a guard broken; a strike dealt as the holder's own hit through the engine's
 * own damage (a Kill's overkill carried on); a RootInteraction queued on the holder or the target as a server chain. An entry's {@code Area} aims its target groups
 * at each one reached in turn (with an {@code Arc}, those ahead of the holder only). World thread; each action is
 * guarded on its own, so one that fails costs only itself.
 */
final class ProcActions {

    /**
     * The label a proc's own chain runs under: the engine's own label for a chain it runs for a stat's effect, a
     * server chain no input starts, that no other chain blocks or is blocked by and that keeps no default cooldown
     * ({@code InteractionTypeUtils}). Never one of the input types the procs listen to, so a proc's chain never reads
     * as the holder's own dodge, guard or cast, and the damage it deals carries this label, which marks it a proc's
     * own ({@link ProcMarks}).
     */
    static final InteractionType CHAIN_TYPE = InteractionType.EntityStatEffect;

    /** The payout a {@code ReturnThrown} hands over, named in the line a lost pile leaves. */
    private static final String RETURN_SOURCE = "proc:return_thrown";

    /** The payout a {@code GiveBack} hands over, named in the line a lost pile leaves. */
    private static final String GIVE_BACK_SOURCE = "proc:give_back";

    private ProcActions() {
    }

    /**
     * Set by an action that tried and was refused (a recall with no mark, or while the holder fights) while
     * {@link #run} is on this thread: such a proc did nothing, so it stamps none of its waits.
     */
    private static final ThreadLocal<boolean[]> REFUSED = ThreadLocal.withInitial(() -> new boolean[1]);

    /** An action reports it was refused and did nothing, so the proc running it stamps no wait. */
    static void refused() {
        REFUSED.get()[0] = true;
    }

    /**
     * Run every action of {@code proc} on {@code moment} (its target already sought) at {@code strength}, in order,
     * stopping at the first entry an action of which reported it was refused ({@link #refused()}): no later entry runs.
     * False then: the proc did nothing and stamps no wait.
     */
    static boolean run(@Nonnull ProcAsset proc, @Nonnull ProcMoment moment, double strength,
            @Nonnull FactorContext context) {
        boolean[] flag = REFUSED.get();
        flag[0] = false;
        runActions(proc, moment, strength, context);
        boolean did = !flag[0];
        flag[0] = false;
        return did;
    }

    private static void runActions(@Nonnull ProcAsset proc, @Nonnull ProcMoment moment, double strength,
            @Nonnull FactorContext context) {
        // A heal this proc gives names the track its talent sits on, so that track's healing source can pay it.
        String track = proc.track();
        for (ProcAction action : proc.actions()) {
            if (REFUSED.get()[0]) {
                // An earlier entry was refused (it changed nothing as asked): the proc did nothing, so no later entry
                // runs either (a light or a mark beside a block that could not stand), and no wait is stamped.
                return;
            }
            if (action.recall() != null) {
                guarded("Recall", () -> recall(moment, action.recall()));
            }
            // A share taken on is read off the coming hit before a Soak lowers it.
            if (action.takeShare() != null) {
                guarded("TakeShare", () -> takeShare(moment, action.takeShare(), context));
            }
            if (action.soak() != null) {
                guarded("Soak", () -> soak(moment, action.soak(), context));
            }
            if (action.sense() != null) {
                guarded("Sense", () -> Senses.cast(moment, action.sense(), context));
            }
            if (action.light() != null) {
                guarded("Light", () -> {
                    Vector3d at = Lights.pointOf(moment, action.light());
                    if (at != null) {
                        Lights.place(moment, action.light(), context, at);
                    }
                });
            }
            if (action.guardCost() != null) {
                guarded("GuardCost", () -> guardCost(moment, action.guardCost(), context));
            }
            if (action.reflect() != null) {
                guarded("Reflect", () -> reflect(moment, action.reflect(), strength, context));
            }
            if (action.returnThrown() != null) {
                guarded("ReturnThrown", () -> returnThrown(moment, action.returnThrown(), context));
            }
            if (action.giveBack() != null) {
                guarded("GiveBack", () -> giveBack(moment, action.giveBack(), context));
            }
            if (action.dropLoot() != null) {
                guarded("DropLoot", () -> dropLoot(moment, action.dropLoot()));
            }
            if (action.ground() != null && action.ground().spawner() != null) {
                guarded("Ground", () -> ground(moment, action.ground()));
            }
            if (action.gatherShape() != null && action.gatherShape().shape() != null) {
                guarded("GatherShape", () -> gatherShape(moment, action.gatherShape()));
            }
            if (action.standBlock() != null && action.standBlock().block() != null) {
                guarded("StandBlock", () -> StandBlockStep.runForProc(moment, action.standBlock(), context));
            }
            if (action.swapBlocks() != null) {
                guarded("SwapBlocks", () -> SwapBlocksStep.runForProc(moment, action.swapBlocks(), context));
            }
            if (action.turnBlock() != null) {
                guarded("TurnBlock", () -> TurnBlockStep.runForProc(moment, action.turnBlock()));
            }
            if (action.pullItems() != null) {
                guarded("PullItems", () -> PullItemsStep.runForProc(moment, action.pullItems(), context));
            }
            if (action.processHeld() != null) {
                guarded("ProcessHeld", () -> ProcessHeldStep.runForProc(moment, action.processHeld()));
            }
            if (action.rerollBonus() != null) {
                guarded("RerollBonus", () -> rerollBonus(moment, action.rerollBonus(), context));
            }
            if (action.takeHeld() != null) {
                guarded("TakeHeld", () -> HeldTakes.run(moment, action.takeHeld()));
            }
            if (action.notifyGroup() != null) {
                guarded("Notify", () -> notifyHolder(moment, action.notifyGroup()));
            }
            if (action.itemCare() != null) {
                guarded("ItemCare", () -> itemCare(moment, action.itemCare(), context));
            }
            List<Ref<EntityStore>> aims = aims(moment, action.area());
            // Read off the moment as it was fired: aimed at another foe, a Kill no longer names the one its blow slew.
            SentOnHits.Share sentOn = byAmount(action) ? SentShares.ofAmount(moment) : SentOnHits.Share.NONE;
            runSelf(action, moment, strength, context, track);
            Ref<EntityStore> pushFrom = pushOrigin(moment, action.area());
            for (Ref<EntityStore> aim : aims) {
                boolean own = aim == moment.target();
                ProcMoment about = own ? moment : moment.about(aim);
                FactorContext aimContext = own ? context : Procs.context(moment, aim);
                // The moment's own target is the one its hit lands on (the holder's, or on a CompanionHit the
                // creature's); any other aim is not.
                runAimed(action, about, strength, aimContext, track, own ? landing(landingHit(moment)) : null,
                        pushFrom, sentOn);
                if (action.dotStacks() != null) {
                    guarded("DotStacks", () -> DotStacksAction.run(about, aim, moment.target(), action.dotStacks(),
                            aimContext));
                }
            }
            ProcAction.CounterChange change = action.counter();
            if (change != null) {
                CounterConfig.Def def = CounterConfig.getInstance().live(change.of());
                if (action.area() != null && def != null && def.asset().perTarget()) {
                    // A per-foe count changes about each foe the entry reaches, never once about the moment's own.
                    for (Ref<EntityStore> aim : aims) {
                        ProcMoment about = moment.about(aim);
                        guarded("Counter", () -> counter(about, change, sentOn, Procs.context(about, aim)));
                    }
                } else {
                    guarded("Counter", () -> counter(moment, change, sentOn, context));
                }
            }
            ProcAction.RunInteraction run = action.runInteraction();
            if (run != null) {
                if (action.area() == null) {
                    guarded("RunInteraction", () -> runInteraction(moment, run));
                } else {
                    for (Ref<EntityStore> aim : aims) {
                        guarded("RunInteraction", () -> runInteraction(moment.about(aim), run));
                    }
                }
            }
            ProcAction.Lead lead = action.lead();
            if (lead != null) {
                guarded("Lead", () -> lead(moment, lead, context));
            }
        }
    }

    /** Does the entry deal or store a share of the moment's own amount? */
    private static boolean byAmount(@Nonnull ProcAction action) {
        return action.strike() != null && action.strike().byAmount()
                || action.counter() != null && action.counter().byAmount();
    }

    /** An entry's {@code Recall}: zc-world's one recall, run in place; a refusal reports the proc did nothing. */
    private static void recall(@Nonnull ProcMoment moment, @Nonnull ProcAction.Recall recall) {
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        Ref<EntityStore> holder = moment.holder();
        String mark = recall.mark();
        Recalls.Outcome outcome;
        if (mark == null) {
            outcome = Recalls.toRespawn(accessor, holder, recall.inCombat());
        } else if (recall.setMark()) {
            outcome = Recalls.mark(accessor, holder, mark);
        } else {
            outcome = Recalls.toMark(accessor, holder, mark, recall.inCombat());
        }
        if (outcome != Recalls.Outcome.SENT && outcome != Recalls.Outcome.MARKED) {
            refused();
        }
    }

    /** An entry's {@code Lead}: zc-effects' one creature order, whom it reaches chosen there, its numbers read here. */
    private static void lead(@Nonnull ProcMoment moment, @Nonnull ProcAction.Lead lead,
            @Nonnull FactorContext context) {
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        double radius = lead.radius() == null ? CreatureLeads.DEFAULT_RADIUS : Procs.evaluate(lead.radius(), context);
        CreatureLeads.Reach reach = new CreatureLeads.Reach(lead.target(), lead.owned(), lead.tamed(),
                Double.isFinite(radius) ? radius : 0.0, lead.aroundTarget(), lead.max(), lead.creatures(),
                lead.conditions());
        CreatureLeads.Order order = new CreatureLeads.Order(lead.come(), leadSeconds(lead.followSeconds(), context),
                lead.home(), lead.markHome(), leadSeconds(lead.calmSeconds(), context), lead.forget(),
                (int) Math.floor(leadSeconds(lead.pens(), context)));
        CreatureLeads.give(accessor, moment.holder(), CreatureLeads.select(accessor, moment.holder(),
                moment.target(), reach, ConditionalStats.now(accessor)), order);
    }

    /** A seconds or count formula read on the holder; 0 when unwritten or not a finite positive number. */
    private static double leadSeconds(@Nullable FactorFormula formula, @Nonnull FactorContext context) {
        double value = formula == null ? 0.0 : Procs.evaluate(formula, context);
        return Double.isFinite(value) && value > 0.0 ? value : 0.0;
    }

    /** The entry's groups aimed at the holder, once. */
    private static void runSelf(@Nonnull ProcAction action, @Nonnull ProcMoment moment, double strength,
            @Nonnull FactorContext context, @Nullable String track) {
        if (action.removeEffect() != null && action.removeEffect().onSelf()) {
            guarded("RemoveEffect", () -> removeEffect(moment, moment.holder(), action.removeEffect()));
        }
        if (action.applyEffect() != null && action.applyEffect().onSelf()) {
            guarded("ApplyEffect", () -> applyEffect(moment, moment.holder(), action.applyEffect(), strength,
                    context, action.byTalent(), track));
        }
        if (action.changeStat() != null && action.changeStat().onSelf()) {
            guarded("ChangeStat", () -> changeStat(moment, moment.holder(), action.changeStat(), strength, context));
        }
        if (action.heal() != null && action.heal().onSelf()) {
            guarded("Heal", () -> heal(moment, moment.holder(), action.heal(), strength, context, track));
        }
        if (action.push() != null && action.push().onSelf()) {
            // A hit the holder takes lands on the holder, so its own knockback is the one their push rides.
            KnockbackComponent landing = moment.trigger().taken() ? landing(moment.damage()) : null;
            guarded("Push", () -> push(moment, moment.holder(), moment.target(), action.push(), action.byTalent(),
                    context, landing));
        }
        if (action.breakOwnGuard()) {
            // The holder's own guard: a drawback, so no boss rule is asked and no foe's GuardBroke is credited.
            guarded("BreakOwnGuard", () -> breakGuard(moment.accessor(), moment.holder()));
        }
    }

    /**
     * The entry's groups aimed at one target ({@code moment.target()}); {@code landing} is the knockback of the hit the
     * holder dealt it on this moment, or null when no hit of the moment lands on it; {@code sentOn} how much of the
     * moment's amount has been through the holder's side already ({@link SentShares}).
     */
    private static void runAimed(@Nonnull ProcAction action, @Nonnull ProcMoment moment, double strength,
            @Nonnull FactorContext context, @Nullable String track, @Nullable KnockbackComponent landing,
            @Nullable Ref<EntityStore> pushFrom, @Nonnull SentOnHits.Share sentOn) {
        Ref<EntityStore> on = moment.target();
        if (on == null || !on.isValid()) {
            return;
        }
        if (action.removeEffect() != null && !action.removeEffect().onSelf()) {
            guarded("RemoveEffect", () -> removeEffect(moment, on, action.removeEffect()));
        }
        if (action.applyEffect() != null && !action.applyEffect().onSelf()) {
            guarded("ApplyEffect", () -> applyEffect(moment, on, action.applyEffect(), strength, context,
                    action.byTalent(), track));
        }
        if (action.changeStat() != null && !action.changeStat().onSelf()) {
            guarded("ChangeStat", () -> changeStat(moment, on, action.changeStat(), strength, context));
        }
        if (action.heal() != null && !action.heal().onSelf()) {
            guarded("Heal", () -> heal(moment, on, action.heal(), strength, context, track));
        }
        if (action.push() != null && !action.push().onSelf()) {
            guarded("Push", () -> push(moment, on, pushFrom, action.push(), action.byTalent(), context,
                    landing));
        }
        if (action.taunt() != null) {
            guarded("Taunt", () -> taunt(moment, on, action.taunt(), action.byTalent(), context));
        }
        if (action.breakGuard()) {
            guarded("BreakGuard", () -> {
                // An interrupt, a talent's unless the entry writes ByTalent false (R1149: a forgotten setting keeps
                // a boss safe).
                if (BossRules.lands(moment.accessor(), on, ControlKind.INTERRUPT, action.byTalent(), moment.holder())
                        && breakGuard(moment.accessor(), on)) {
                    GuardBreaks.broke(moment.holder(), on, System.nanoTime());
                }
            });
        }
        if (action.strike() != null) {
            guarded("Strike", () -> strike(moment, on, action.strike(), strength, sentOn, context));
        }
        if (action.delayAttack() != null) {
            guarded("DelayAttack", () -> delayAttack(moment, on, action.delayAttack(), action.byTalent(), context));
        }
        if (action.forget() != null) {
            guarded("Forget", () -> forget(moment, on, action.forget(), action.byTalent(), context));
        }
        if (action.turn()) {
            guarded("Turn", () -> turn(moment, on, action.byTalent()));
        }
        if (action.catchGroup() != null) {
            guarded("Catch", () -> CatchItems.take(moment, on, action.catchGroup()));
        }
    }

    /** The seconds a {@code DelayAttack} or {@code Forget} group lasts, never below 0. */
    private static double lapseSeconds(@Nonnull ProcAction.Lapse lapse, @Nonnull FactorContext context) {
        double seconds = lapse.seconds() == null ? ProcAction.Lapse.DEFAULT_SECONDS
                : Procs.evaluate(lapse.seconds(), context);
        return Double.isFinite(seconds) ? Math.max(0.0, seconds) : 0.0;
    }

    /**
     * Delay {@code on}'s next attack ({@code DelayAttack}): an Interrupt to its rules, a talent's unless the entry
     * writes ByTalent false, through {@link AttackDelays}, which waits for it to be free. Never the holder.
     */
    private static void delayAttack(@Nonnull ProcMoment moment, @Nonnull Ref<EntityStore> on,
            @Nonnull ProcAction.Lapse lapse, boolean byTalent, @Nonnull FactorContext context) {
        double seconds = lapseSeconds(lapse, context);
        if (!(seconds > 0.0) || Nearby.same(on, moment.holder())
                || !BossRules.lands(moment.accessor(), on, ControlKind.INTERRUPT, byTalent, moment.holder())) {
            return;
        }
        AttackDelays.delay(moment.accessor(), moment.holder(), on, seconds, System.nanoTime());
    }

    /**
     * Make {@code on} lose track of the holder alone ({@code Forget}): a Decoy to its rules, asked as a talent's unless
     * the entry writes ByTalent false, then zc-effects' one forgetting pin ({@code AggroControl.forgetOne}).
     */
    private static void forget(@Nonnull ProcMoment moment, @Nonnull Ref<EntityStore> on,
            @Nonnull ProcAction.Lapse lapse, boolean byTalent, @Nonnull FactorContext context) {
        double seconds = lapseSeconds(lapse, context);
        if (!(seconds > 0.0)
                || (byTalent && !BossRules.lands(moment.accessor(), on, ControlKind.DECOY, true, moment.holder()))) {
            return;
        }
        AggroControl.forgetOne(moment.accessor(), moment.holder(), on, (float) seconds);
    }

    /**
     * Spin {@code on} to face straight away from the holder ({@code Turn}), its body and head at once through the
     * engine's own rotation snap: a Push to its rules, a talent's unless the entry writes ByTalent false. Never the
     * holder; nothing when the two stand in one spot.
     */
    private static void turn(@Nonnull ProcMoment moment, @Nonnull Ref<EntityStore> on, boolean byTalent) {
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        Ref<EntityStore> holder = moment.holder();
        if (Nearby.same(on, holder) || !BossRules.lands(accessor, on, ControlKind.PUSH, byTalent, holder)) {
            return;
        }
        Vector3d from = Nearby.positionOf(accessor, holder);
        Vector3d at = Nearby.positionOf(accessor, on);
        double[] away = from == null || at == null ? null : level(at.x - from.x, at.z - from.z);
        if (away == null) {
            return;
        }
        Rotation3f facing = Rotation3f.lookAt(new Vector3d(away[0], 0.0, away[1]));
        TransformComponent transform = accessor.getComponent(on, TransformComponent.getComponentType());
        if (transform != null) {
            transform.teleportRotation(new Rotation3f(facing));
        }
        HeadRotation head = accessor.getComponent(on, HeadRotation.getComponentType());
        if (head != null) {
            head.teleportRotation(new Rotation3f(facing));
        }
    }

    /**
     * The holder takes the {@code TakeShare} of the coming hit themselves (an ally's on AllyHitIncoming, their own on
     * HitIncoming): of its damage type, from whoever dealt it (none: the hit's own source), through the engine's own
     * damage, marked a proc's own ({@link #CHAIN_TYPE}) so no proc or counter answers it, and their armor,
     * resistances and death all hold. The coming hit has been through its attacker's side, so the share is marked sent
     * on ({@link SentOnHits}) and nothing of the attacker's changes it again. Never scaled by the proc's strength; a
     * share past 1 is held to 1.
     */
    private static void takeShare(@Nonnull ProcMoment moment, @Nonnull ProcAction.TakeShare group,
            @Nonnull FactorContext context) {
        Damage damage = moment.damage();
        if (!moment.trigger().incoming() || damage == null || damage.isCancelled() || group.share() == null) {
            return;
        }
        double share = Procs.evaluate(group.share(), context);
        double amount = Double.isFinite(share) ? damage.getAmount() * Math.max(0.0, Math.min(1.0, share)) : 0.0;
        if (!(amount > 0.0)) {
            return;
        }
        Damage taken = new Damage(damage.getSource(), damage.getDamageCauseIndex(), (float) amount);
        taken.putMetaObject(Damage.INTERACTION_TYPE, CHAIN_TYPE);
        SentOnHits.mark(taken, SentOnHits.Share.wholeOf(damage));
        DamageSystems.executeDamage(moment.holder(), moment.accessor(), taken);
    }

    // ==================== Who an entry aims at ====================

    /**
     * The targets an entry's target groups aim at: the moment's target alone with no {@code Area}; with one, each
     * foe (or ally) in reach, nearest the centre first (allies with {@code MostHurt}: the hurt ones, most hurt first),
     * held to its {@code Max}.
     */
    @Nonnull
    static List<Ref<EntityStore>> aims(@Nonnull ProcMoment moment, @Nullable ProcAction.Area area) {
        Ref<EntityStore> target = moment.target();
        if (area == null) {
            return target == null || !target.isValid() ? List.of() : List.of(target);
        }
        try {
            ComponentAccessor<EntityStore> accessor = moment.accessor();
            Ref<EntityStore> holder = moment.holder();
            Ref<EntityStore> centreOn = area.aroundTarget() ? target : holder;
            if (centreOn == null || !centreOn.isValid() || area.max() <= 0) {
                return List.of();
            }
            Vector3d centre = Nearby.positionOf(accessor, centreOn);
            if (centre == null) {
                return List.of();
            }
            Instant now = ConditionalStats.now(accessor);
            // One more than Max, so leaving the moment's own target out still reaches Max others; an arc ahead asks
            // every one in reach, since those behind are left out after.
            int ask = area.ahead() ? ProcAction.Area.MAX_CAP : area.max() + (area.skipTarget() ? 1 : 0);
            // The allies are zc-core's one rule (R859), read through the one walk (MostHurt asks the one "who needs a
            // heal" read, the hurt ones alone, the most hurt first); owned and tamed creatures the creature-owner
            // seam's, the holder's own first, an ally or a creature in place of a foe; Creatures every creature in
            // reach, whatever it thinks of the holder.
            List<Ref<EntityStore>> found;
            if (area.friendly()) {
                found = new ArrayList<>();
                if (area.friends()) {
                    if (area.mostHurt()) {
                        // A heal's read: the hurt ones alone, pets as much as players, the most hurt first.
                        found.addAll(Nearby.hurtAlliesAround(accessor, holder, centre, area.radius(),
                                area.conditions(), now, ask, true, true));
                    } else {
                        // The holder's own creatures first, so a full reach never leaves them out for an ally's.
                        found.addAll(Nearby.ownedAround(accessor, holder, centre, area.radius(), area.conditions(),
                                now, ask));
                        addNew(found, Nearby.alliesAround(accessor, holder, centre, area.radius(),
                                area.conditions(), now, ask));
                        addNew(found, Nearby.alliedOwnedAround(accessor, holder, centre, area.radius(),
                                area.conditions(), now, ask));
                        if (area.nearestFirst()) {
                            // One list nearest the centre first, players and creatures together (a heal's "nearest").
                            found.sort(Comparator.comparingDouble(one -> {
                                Vector3d there = Nearby.positionOf(accessor, one);
                                return there == null ? Double.MAX_VALUE : there.distanceSquared(centre);
                            }));
                        }
                    }
                }
                if (area.allies() && !area.friends()) {
                    found.addAll(area.mostHurt()
                            ? Nearby.hurtAlliesAround(accessor, holder, centre, area.radius(), area.conditions(), now,
                                    ask, true)
                            : Nearby.alliesAround(accessor, holder, centre, area.radius(), area.conditions(), now,
                                    ask));
                }
                if (area.owned() || area.tamed()) {
                    addNew(found, Nearby.ownedAround(accessor, holder, centre, area.radius(), area.conditions(), now,
                            ask));
                }
                if (area.tamed()) {
                    addNew(found, Nearby.tamedAround(accessor, holder, centre, area.radius(), area.conditions(), now,
                            ask));
                }
            } else if (area.creatures()) {
                found = Nearby.creaturesAround(accessor, holder, centre, area.radius(), area.conditions(), now, ask);
            } else {
                found = Nearby.foesAround(accessor, holder, centre, area.radius(), area.conditions(), now, ask);
            }
            double[] look = area.ahead() ? levelLook(accessor, holder) : null;
            Vector3d from = look == null ? null : Nearby.positionOf(accessor, holder);
            List<Ref<EntityStore>> out = new ArrayList<>(found.size());
            for (Ref<EntityStore> one : found) {
                if (area.skipTarget() && Nearby.same(one, target)) {
                    continue;
                }
                if (area.ahead() && (look == null || from == null
                        || !withinArc(look, from, Nearby.positionOf(accessor, one), area.arc()))) {
                    continue;
                }
                if (out.size() < area.max()) {
                    out.add(one);
                }
            }
            return out;
        } catch (Throwable t) {
            Procs.failed("finding an area's targets", t);
            return List.of();
        }
    }

    /**
     * Is {@code at} within {@code arcDegrees} across of the level look {@code look} (a unit {x, z}) from {@code from}?
     * One standing on {@code from} itself counts. False for no position. Pure.
     */
    static boolean withinArc(@Nonnull double[] look, @Nonnull Vector3d from, @Nullable Vector3d at,
            double arcDegrees) {
        if (at == null) {
            return false;
        }
        double[] toward = level(at.x - from.x, at.z - from.z);
        if (toward == null) {
            return true;
        }
        double cos = look[0] * toward[0] + look[1] * toward[1];
        return cos >= Math.cos(Math.toRadians(Math.min(360.0, arcDegrees) / 2.0)) - 1e-9;
    }

    // ==================== The groups ====================

    private static void applyEffect(@Nonnull ProcMoment moment, @Nonnull Ref<EntityStore> on,
            @Nonnull ProcAction.ApplyEffect apply, double strength, @Nonnull FactorContext context,
            boolean byTalent, @Nullable String track) {
        String id = apply.effect();
        if (!on.isValid() || id == null) {
            return;
        }
        int index = EntityEffect.getAssetMap().getIndex(id);
        EntityEffect effect = index == AssetMapWithIndexes.NOT_FOUND ? null : EntityEffect.getAssetMap().getAsset(index);
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        EffectControllerComponent controller = effect == null ? null
                : accessor.getComponent(on, EffectControllerComponent.getComponentType());
        if (controller == null) {
            return;
        }
        boolean added;
        boolean onFoe = !Nearby.same(on, moment.holder());
        if (apply.duration() == null && effect.isInfinite()) {
            added = EffectAdds.asAuthored(controller, on, index, effect, accessor);
        } else {
            float seconds = apply.duration() == null ? effect.getDuration()
                    : (float) Math.max(0.0, Procs.evaluate(apply.duration(), context));
            OverlapBehavior overlap = apply.overlap() == null ? effect.getOverlapBehavior() : apply.overlap();
            ProcAction.Control control = apply.control();
            added = onFoe && !effect.isInfinite() && (control != null || EffectFamilies.controlKindMask(index) != 0)
                    ? ControlLanding.land(accessor, on, controlled(moment, id, seconds, overlap, control, byTalent))
                    : controller.addEffect(on, index, effect, seconds, overlap, accessor, moment.holder());
        }
        if (!added) {
            return;
        }
        double multiplier = apply.damageMultiplier() == null ? 1.0 : Procs.evaluate(apply.damageMultiplier(), context);
        ActiveEntityEffect active = controller.getActiveEffects().get(index);
        if (active != null) {
            active.setDamageMultiplier((float) scaledMultiplier(multiplier, strength));
            // An effect dealing a stored share of the holder's own hit deals it as that hit left the holder.
            SentOnHits.mark(active, SentShares.ofFormula(apply.damageMultiplier(), context));
            ProcMarks.markApplied(active);
            HitCredit.putOn(active, moment.holder(), moment.dealt(), track);
        }
        if (onFoe) {
            EffectLandings.watch(on, System.nanoTime());
        }
    }

    /**
     * An ApplyEffect landing a control on a foe (any effect whose families name a kind of control, or one with
     * {@code Control} written), as zc-effects' one landing ({@code ControlLanding}): the foe's rules for the kinds its
     * effect families name, asked as a talent's unless the step says it is the move's own (R1149: {@code Control}'s
     * {@code SpareBossOrElite} where written, else the entry's {@code ByTalent}, true unless written false, so a
     * forgotten setting keeps a boss safe); the foe's immunity, the shrink on repeat and the Immunity ramp by each kind's
     * own rule, which {@code Control}'s {@code Diminish} and {@code Ramp} override where written (never scaled by the
     * proc's strength); a boss or an elite taking it with no owner, so the holder's length stats never reach one.
     */
    @Nonnull
    private static ControlLanding.Landing controlled(@Nonnull ProcMoment moment, @Nonnull String effectId,
            float seconds, @Nonnull OverlapBehavior overlap, @Nullable ProcAction.Control control,
            boolean byTalent) {
        Boolean spare = control == null ? null : control.writtenSpareBossOrElite();
        Double ramp = control == null ? null : control.writtenRamp();
        Boolean perHit = control == null ? null : control.writtenPerHit();
        return ControlLanding.Landing.effect(effectId, ControlLanding.Amount.of(seconds))
                .by(moment.holder())
                .talent(spare != null ? spare : byTalent)
                .overlap(overlap)
                .shrinks(control == null ? null : control.writtenDiminish())
                .perHit(perHit != null ? perHit : moment.trigger().struck())
                .ramp(ramp == null ? null : ControlLanding.Amount.of(ramp));
    }

    private static void removeEffect(@Nonnull ProcMoment moment, @Nonnull Ref<EntityStore> on,
            @Nonnull ProcAction.RemoveEffect remove) {
        if (!on.isValid()) {
            return;
        }
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        EffectControllerComponent controller = accessor.getComponent(on, EffectControllerComponent.getComponentType());
        if (controller == null) {
            return;
        }
        List<String> ids = remove.effects();
        List<String> families = remove.families();
        int left = remove.count();
        for (int index : controller.getActiveEffects().keySet().toIntArray()) {
            if (!matches(index, ids, families)) {
                continue;
            }
            controller.removeEffect(on, index, accessor);
            if (left > 0 && --left == 0) {
                return;
            }
        }
    }

    /** Is the effect at {@code index} one of {@code ids}, or in one of {@code families}? */
    private static boolean matches(int index, @Nonnull List<String> ids, @Nonnull List<String> families) {
        EntityEffect effect = EntityEffect.getAssetMap().getAsset(index);
        String id = effect == null ? null : effect.getId();
        if (id != null) {
            for (String wanted : ids) {
                if (wanted.equalsIgnoreCase(id)) {
                    return true;
                }
            }
        }
        for (String family : families) {
            if (EffectFamilies.contains(family, index)) {
                return true;
            }
        }
        return false;
    }

    private static void changeStat(@Nonnull ProcMoment moment, @Nonnull Ref<EntityStore> on,
            @Nonnull ProcAction.ChangeStat change, double strength, @Nonnull FactorContext context) {
        String stat = change.stat();
        if (!on.isValid() || stat == null || change.amount() == null) {
            return;
        }
        // A write: a retired id changes each successor, at its alias's scale.
        List<StatIndexCache.Landing> landings = StatIndexCache.landingsOf(stat);
        EntityStatMap stats = landings.isEmpty() ? null
                : moment.accessor().getComponent(on, EntityStatMap.getComponentType());
        if (stats == null) {
            return;
        }
        // ByCost gives back only what the moment spent from this same stat (a cast paid in health gives no stamina).
        double authored = Procs.evaluate(change.amount(), context) * (change.byCost() ? moment.costIn(stat) : 1.0)
                * (change.byAmount() ? moment.amount() : 1.0);
        double amount = statAmount(authored, change.scaled(), strength);
        if (amount != 0.0 && Double.isFinite(amount)) {
            for (StatIndexCache.Landing landing : landings) {
                stats.addStatValue(landing.index(), (float) (amount * landing.scale()));
            }
        }
    }

    /**
     * Heal {@code on} through CommonLib's one heal, the holder its giver ({@code HealthUtil.heal}): the authored
     * amount, times the moment's amount when {@code ByAmount}, times the strength unless {@code Scaled} is false, then
     * raised by the holder's healing power as every heal they give is. The heal counts as one the holder gave, so its
     * HealGiven moment runs once this proc is done ({@link Procs#fire}), and it names {@code source}, the proc's own
     * track ({@link ProcAsset#track}), so that track's healing source can pay it.
     */
    private static void heal(@Nonnull ProcMoment moment, @Nonnull Ref<EntityStore> on,
            @Nonnull ProcAction.Heal heal, double strength, @Nonnull FactorContext context, @Nullable String source) {
        if (!on.isValid() || heal.amount() == null) {
            return;
        }
        double amount = Procs.evaluate(heal.amount(), context) * (heal.byAmount() ? moment.amount() : 1.0);
        amount = statAmount(amount, heal.scaled(), strength);
        if (amount > 0.0 && Double.isFinite(amount)) {
            HealthUtil.heal(moment.store(), moment.holder(), on, (float) amount, source);
        }
    }

    /**
     * Lower a coming hit before it lands on the one it would strike ({@link ProcMoment#struck}): the {@code Share}
     * first (paid out of the {@code Onto} stat when written, only as much as it holds), then the {@code Leave} and
     * {@code LeavePercent} floors; a hit lowered to nothing is stopped, and one that cannot leave them as much as the
     * floor asks heals them up to it (CommonLib's heal, with no giver: it is no heal anyone gives).
     */
    private static void soak(@Nonnull ProcMoment moment, @Nonnull ProcAction.Soak soak,
            @Nonnull FactorContext context) {
        Damage damage = moment.damage();
        Ref<EntityStore> struck = moment.struck();
        if (!moment.trigger().incoming() || damage == null || damage.isCancelled() || struck == null
                || !struck.isValid()) {
            return;
        }
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        EntityStatMap stats = accessor.getComponent(struck, EntityStatMap.getComponentType());
        EntityStatValue health = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
        if (health == null) {
            return;
        }
        double hit = damage.getAmount();
        double off = soak.share() == null ? 0.0 : hit * unit(Procs.evaluate(soak.share(), context));
        String onto = soak.onto();
        if (off > 0.0 && onto != null) {
            // A pool, read and spent together: a retired id's one successor (resolveCurrent).
            int index = StatIndexCache.resolveCurrent(onto);
            EntityStatValue pays = index == StatIndexCache.UNRESOLVED ? null : stats.get(index);
            double perPoint = soak.perPoint() == null ? 1.0
                    : Math.max(0.0, Procs.evaluate(soak.perPoint(), context));
            off = pays == null ? 0.0 : paidShare(off, pays.get(), perPoint);
            if (off > 0.0 && perPoint > 0.0) {
                stats.subtractStatValue(index, (float) (off * perPoint));
            }
        }
        double floor = floorOf(soak, context, health.getMax());
        double current = health.get();
        double left = cappedHit(current, Math.max(0.0, hit - off), floor);
        if (Math.round(left) <= 0L) {
            damage.setCancelled(true);
            dropKnockback(moment, damage, struck);
        } else if (left < hit) {
            damage.setAmount((float) left);
        }
        if (Double.isFinite(floor) && current < floor) {
            HealthUtil.heal(moment.store(), struck, (float) (floor - current));
        }
    }

    /**
     * A hit a soak stopped pushes no one: the knockback its interaction put on the one it struck is taken off, as the
     * engine's own cancels take it off ({@code DamageSystems}' incoming-damage switches).
     */
    private static void dropKnockback(@Nonnull ProcMoment moment, @Nonnull Damage damage,
            @Nonnull Ref<EntityStore> struck) {
        CommandBuffer<EntityStore> buffer = moment.commandBuffer();
        if (buffer != null && damage.getIfPresentMetaObject(Damage.KNOCKBACK_COMPONENT) != null) {
            buffer.tryRemoveComponent(struck, KnockbackComponent.getComponentType());
        }
    }

    /** The higher of a soak's floors on one whose maximum health is {@code max}; NaN when it writes neither. */
    private static double floorOf(@Nonnull ProcAction.Soak soak, @Nonnull FactorContext context, double max) {
        double floor = Double.NaN;
        if (soak.leave() != null) {
            floor = Procs.evaluate(soak.leave(), context);
        }
        if (soak.leavePercent() != null) {
            double share = max * Procs.evaluate(soak.leavePercent(), context) / 100.0;
            floor = Double.isNaN(floor) ? share : Math.max(floor, share);
        }
        return Double.isNaN(floor) ? floor : Math.max(0.0, Math.min(max, floor));
    }

    /**
     * What a soak paid out of a stat can take off: {@code wanted}, held to what {@code held} of the stat buys at
     * {@code perPoint} a point (a stat at 0 or below buys nothing; a {@code perPoint} of 0 is free). Pure.
     */
    static double paidShare(double wanted, double held, double perPoint) {
        if (!(wanted > 0.0)) {
            return 0.0;
        }
        if (!(perPoint > 0.0)) {
            return wanted;
        }
        double buys = Math.max(0.0, held) / perPoint;
        return Math.min(wanted, buys);
    }

    /**
     * A coming hit of {@code hit} on one at {@code current} health, held so it leaves them at least {@code floor}
     * (NaN: no floor). The engine rounds a hit to whole points before it lands, so the held hit's rounding never takes
     * them under it. 0 when they are at or under the floor already. Pure.
     */
    static double cappedHit(double current, double hit, double floor) {
        if (!(hit > 0.0)) {
            return 0.0;
        }
        if (Double.isNaN(floor)) {
            return hit;
        }
        double room = Math.floor(current - floor + 1e-9);
        return room <= 0.0 ? 0.0 : Math.min(hit, room);
    }

    /**
     * Spare the holder's guard a share of what this block costs it: the engine's own stamina-drain multiplier on the
     * hit, read by its stamina step after the procs hear the block, cut by {@code Cut} (1 unless written).
     */
    private static void guardCost(@Nonnull ProcMoment moment, @Nonnull ProcAction.GuardCost guard,
            @Nonnull FactorContext context) {
        Damage damage = moment.damage();
        if (damage == null) {
            return;
        }
        Float existing = damage.getIfPresentMetaObject(Damage.STAMINA_DRAIN_MULTIPLIER);
        double base = existing == null ? 1.0 : existing;
        if (moment.trigger() == ProcTrigger.GUARD_HIT) {
            // The holder's hit on a foe's guard: the foe's guard pays a share more, so it breaks sooner.
            double raise = guard.raise() == null ? 0.0 : Procs.evaluate(guard.raise(), context);
            if (raise > 0.0) {
                damage.putMetaObject(Damage.STAMINA_DRAIN_MULTIPLIER, (float) raisedDrain(base, raise));
            }
            return;
        }
        if (moment.trigger() != ProcTrigger.BLOCKED) {
            return;
        }
        double cut = guard.cut() == null ? (guard.raise() == null ? 1.0 : 0.0)
                : unit(Procs.evaluate(guard.cut(), context));
        if (!(cut > 0.0)) {
            return;
        }
        damage.putMetaObject(Damage.STAMINA_DRAIN_MULTIPLIER, (float) cutDrain(base, cut));
    }

    /** A drain multiplier of {@code base} with {@code cut} of it taken off, never below 0. Pure. */
    static double cutDrain(double base, double cut) {
        double held = Double.isFinite(base) ? Math.max(0.0, base) : 1.0;
        return held * (1.0 - unit(cut));
    }

    /**
     * A drain multiplier of {@code base} with {@code raise} of it more, the raise held to
     * [0, {@value ProcAction.GuardCost#MAX_RAISE}]. Pure.
     */
    static double raisedDrain(double base, double raise) {
        double held = Double.isFinite(base) ? Math.max(0.0, base) : 1.0;
        double more = Double.isFinite(raise) ? Math.max(0.0, Math.min(ProcAction.GuardCost.MAX_RAISE, raise)) : 0.0;
        return held * (1.0 + more);
    }

    /** {@code value} held to [0, 1]; 0 when it is not a number. */
    static double unit(double value) {
        return Double.isFinite(value) ? Math.max(0.0, Math.min(1.0, value)) : 0.0;
    }

    private static void counter(@Nonnull ProcMoment moment, @Nonnull ProcAction.CounterChange change,
            @Nonnull SentOnHits.Share sentOn, @Nonnull FactorContext context) {
        CounterConfig.Def def = CounterConfig.getInstance().live(change.of());
        if (def == null) {
            return;
        }
        double add = counterAdd(change.add() == null ? 0.0 : Procs.evaluate(change.add(), context), change.byAmount(),
                moment.amount()) * (change.byCost() ? moment.costIn(ProcMoment.STAMINA) : 1.0);
        double consume = change.consume() == null ? 0.0 : Procs.evaluate(change.consume(), context);
        Counters.change(moment, def, add, change.byAmount() ? sentOn : SentShares.ofFormula(change.add(), context),
                consume, change.clear(), context);
    }

    /**
     * The stacks a counter's add puts on: the authored add, times the moment's amount when {@code byAmount}. Never
     * the proc's strength: a stored share of a hit is spent by an effect whose damage multiplier takes the strength
     * ({@link #scaledMultiplier}), so the strength counts once. Pure.
     */
    static double counterAdd(double add, boolean byAmount, double momentAmount) {
        return byAmount ? add * momentAmount : add;
    }

    /**
     * A stat change's amount: the authored one, times the proc's strength unless the change writes
     * {@code Scaled: false} (a refund of a cost, which must never pay back more than was spent). Pure.
     */
    static double statAmount(double amount, boolean scaled, double strength) {
        return scaled ? amount * strength : amount;
    }

    /** An application's damage multiplier: the authored one times the proc's strength, never below 0. Pure. */
    static double scaledMultiplier(double multiplier, double strength) {
        return Math.max(0.0, multiplier * strength);
    }

    /**
     * The game's own knockback settings, the {@code VelocityConfig} nearly every weapon hit's knockback writes in the
     * game's files (air resistance 0.99, 0.98 when slow; ground resistance 0.94, easing to 0.3 below 3 blocks a
     * second; Linear): a push carrying them moves as a weapon's knockback of the same Force does. Without them the
     * engine takes a velocity as a player's own push (horizontal times (1 - 0.82) x 0.242, about 0.044, then braked
     * hard on the ground), so a Force of 8 moved a creature about 0.03 blocks. Built on first use: the engine's
     * config class reaches its logger as it loads, which a unit-test JVM has none of.
     */
    private static final class GameKnockback {

        static final VelocityConfig SETTINGS = settings();

        private GameKnockback() {
        }

        @Nonnull
        private static VelocityConfig settings() {
            VelocityConfig config = new VelocityConfig();
            config.setAirResistance(0.99f);
            config.setAirResistanceMax(0.98f);
            config.setGroundResistance(0.94f);
            config.setGroundResistanceMax(0.3f);
            config.setThreshold(3.0f);
            config.setStyle(VelocityThresholdStyle.Linear);
            return config;
        }
    }

    /**
     * Where an aimed push comes from: the centre of an Area written around the moment's target (the foes beside a
     * struck ally go away from it), else on a CompanionHit the creature that struck, else the holder.
     */
    @Nullable
    private static Ref<EntityStore> pushOrigin(@Nonnull ProcMoment moment, @Nullable ProcAction.Area area) {
        if (area != null && area.aroundTarget() && moment.target() != null && moment.target().isValid()) {
            return moment.target();
        }
        if (moment.trigger() == ProcTrigger.COMPANION_HIT) {
            Ref<EntityStore> striker = moment.attacker();
            return striker != null && striker.isValid() ? striker : moment.holder();
        }
        return moment.holder();
    }

    /** The hit that lands on the moment's own target: the holder's dealt hit, or on a CompanionHit the creature's. */
    @Nullable
    private static Damage landingHit(@Nonnull ProcMoment moment) {
        return moment.trigger() == ProcTrigger.COMPANION_HIT ? moment.damage() : moment.dealt();
    }

    /**
     * The knockback a hit is about to put on the one it lands on (the engine's own, written by the hit's interaction
     * and turned into a velocity instruction later this tick), or null for no hit, a cancelled one or one with none.
     */
    @Nullable
    private static KnockbackComponent landing(@Nullable Damage damage) {
        return damage == null || damage.isCancelled() ? null : damage.getIfPresentMetaObject(Damage.KNOCKBACK_COMPONENT);
    }

    /**
     * Move {@code on} away from {@code from} along the ground at the push's {@code Force} (negative: toward it), and
     * up at its {@code Up}: one Add instruction on the engine's velocity carrying the game's own knockback settings
     * ({@link GameKnockback}), which a player's client applies and a creature's role scales by its knockback scale, so
     * a Force means what a weapon knockback's Force means in the game's files. When a hit of this moment lands on
     * {@code on} with a knockback of its own that carries velocity settings ({@code landing}), the push is added to
     * that knockback's vector instead: the hit's instruction comes after ours, and a Set (most weapons write one)
     * would wipe a push made beside it. Never a knockback component of its own. Anyone but the holder is moved only
     * where their rules let the kind land ({@link #pushKind}), asked as a talent's unless the entry writes
     * {@code ByTalent} false ({@code byTalent}).
     */
    private static void push(@Nonnull ProcMoment moment, @Nonnull Ref<EntityStore> on,
            @Nullable Ref<EntityStore> from, @Nonnull ProcAction.Push push, boolean byTalent,
            @Nonnull FactorContext context, @Nullable KnockbackComponent landing) {
        if (!on.isValid()) {
            return;
        }
        double force = push.force() == null ? 0.0 : Procs.evaluate(push.force(), context);
        double up = push.up() == null ? 0.0 : Procs.evaluate(push.up(), context);
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        if (!Nearby.same(on, moment.holder())
                && !BossRules.lands(accessor, on, pushKind(force, push.aim()), byTalent, moment.holder())) {
            return;
        }
        double dx = 0.0;
        double dz = 0.0;
        Vector3d blast = null;
        if (push.fromBlast() && !push.aim()) {
            Damage hit = moment.damage();
            blast = hit != null && ProjectileHits.isBlast(hit) ? ProjectileHits.burstPoint(accessor, hit) : null;
        }
        if (force != 0.0 && push.aim()) {
            double[] look = levelLook(accessor, moment.holder());
            if (look != null) {
                dx = look[0] * force;
                dz = look[1] * force;
            }
        } else if (force != 0.0 && (blast != null
                || from != null && from.isValid() && !Nearby.same(on, from))) {
            Vector3d at = Nearby.positionOf(accessor, on);
            Vector3d away = blast != null ? blast : Nearby.positionOf(accessor, from);
            if (at != null && away != null) {
                double x = at.x - away.x;
                double z = at.z - away.z;
                double length = Math.sqrt(x * x + z * z);
                if (length > 1e-4) {
                    dx = x / length * force;
                    dz = z / length * force;
                }
            }
        }
        if (dx == 0.0 && dz == 0.0 && up == 0.0) {
            return;
        }
        boolean moved = false;
        long waitMs = push.delayMs();
        if (waitMs > 0L) {
            // After the wait: the explosion's own knockback (a Set a tick after the blast) is spent, so this Add stays.
            final Vector3d added = new Vector3d(dx, up, dz);
            moved = WorldTasks.later(on, waitMs, store -> {
                Velocity later = store.getComponent(on, Velocity.getComponentType());
                if (later != null) {
                    later.addInstruction(added, GameKnockback.SETTINGS, ChangeVelocityType.Add);
                }
            });
        } else if (landing != null && landing.getVelocityConfig() != null) {
            landing.setVelocity(new Vector3d(landing.getVelocity()).add(dx, up, dz));
            moved = true;
        } else {
            Velocity velocity = accessor.getComponent(on, Velocity.getComponentType());
            if (velocity != null) {
                velocity.addInstruction(new Vector3d(dx, up, dz), GameKnockback.SETTINGS, ChangeVelocityType.Add);
                moved = true;
            }
        }
        if (moved && !Nearby.same(on, moment.holder())) {
            ThrownLandings.launched(moment.holder(), on, System.nanoTime());
        }
    }

    /**
     * The kind of control a push is on the one it moves: a pull when its Force draws them toward the holder (negative,
     * not along the holder's look), else a push (a knockback, a launch, a lift). Pure.
     */
    @Nonnull
    static ControlKind pushKind(double force, boolean aim) {
        return force < 0.0 && !aim ? ControlKind.PULL : ControlKind.PUSH;
    }

    /**
     * Turn a projectile's coming hit on the holder back at its shooter: the shooter takes the {@code Share} of it
     * (times the proc's strength), of the hit's own damage type, as the holder's hit, marked a proc's own
     * ({@link #CHAIN_TYPE}) so no proc or counter answers it; with {@code Stop} the coming hit is stopped. A hit no
     * projectile dealt, or one whose shooter is gone (the engine then names the projectile itself), is left alone.
     */
    private static void reflect(@Nonnull ProcMoment moment, @Nonnull ProcAction.Reflect reflect, double strength,
            @Nonnull FactorContext context) {
        Damage damage = moment.damage();
        CommandBuffer<EntityStore> buffer = moment.commandBuffer();
        if (moment.trigger() != ProcTrigger.HIT_INCOMING || damage == null || damage.isCancelled() || buffer == null
                || !(damage.getSource() instanceof Damage.ProjectileSource source)) {
            return;
        }
        Ref<EntityStore> holder = moment.holder();
        Ref<EntityStore> shooter = source.getRef();
        if (shooter == null || !shooter.isValid() || Nearby.same(shooter, holder)
                || Nearby.same(shooter, source.getProjectile())) {
            return;
        }
        double share = reflect.share() == null ? 1.0 : Math.max(0.0, Procs.evaluate(reflect.share(), context));
        double amount = reflectedAmount(damage.getAmount(), share, strength);
        if (reflect.stop()) {
            damage.setCancelled(true);
            dropKnockback(moment, damage, holder);
        }
        if (!(amount > 0.0)) {
            return;
        }
        Damage back = new Damage(new Damage.EntitySource(holder), damage.getDamageCauseIndex(), (float) amount);
        back.putMetaObject(Damage.INTERACTION_TYPE, CHAIN_TYPE);
        DamageSystems.executeDamage(shooter, buffer, back);
    }

    /**
     * Strike {@code on} as the holder's own hit: the {@code Amount}, times the moment's amount when {@code ByAmount},
     * times the strength unless {@code Scaled} is false, of the {@code Cause}'s type (the moment's own hit's when it
     * writes none, else {@link ProcAction.Strike#DEFAULT_CAUSE}), through the engine's own damage, marked a proc's own
     * ({@link #CHAIN_TYPE}) so no proc or counter answers it, and a strike's own ({@link ProcMarks#markStrike}) so a kill
     * it lands is no Kill moment either. The engine's damage steps all run on it, so it spares nothing a plain hit would
     * not; but what of it is a share of a hit the holder dealt ({@code sentOn} of the moment's amount, else what the
     * formula reads, {@link SentShares}) has taken the holder's bonuses already and takes them no second time
     * ({@link SentOnHits}). The holder is never struck.
     */
    private static void strike(@Nonnull ProcMoment moment, @Nonnull Ref<EntityStore> on,
            @Nonnull ProcAction.Strike strike, double strength, @Nonnull SentOnHits.Share sentOn,
            @Nonnull FactorContext context) {
        Ref<EntityStore> holder = moment.holder();
        if (!on.isValid() || Nearby.same(on, holder) || strike.amount() == null) {
            return;
        }
        double amount = strikeAmount(Procs.evaluate(strike.amount(), context), strike.byAmount(), moment.amount(),
                strike.scaled(), strength);
        int cause = strikeCause(moment, strike);
        if (!(amount > 0.0) || cause == AssetMapWithIndexes.NOT_FOUND) {
            return;
        }
        Damage hit = new Damage(new Damage.EntitySource(holder), cause, (float) amount);
        hit.putMetaObject(Damage.INTERACTION_TYPE, CHAIN_TYPE);
        ProcMarks.markStrike(hit);
        SentOnHits.mark(hit, strike.byAmount() ? sentOn : SentShares.ofFormula(strike.amount(), context));
        DamageSystems.executeDamage(on, moment.accessor(), hit);
    }

    /**
     * What a strike deals: the amount, times the moment's amount when {@code byAmount}, times the strength when
     * {@code scaled}, never below 0. Pure.
     */
    static double strikeAmount(double amount, boolean byAmount, double momentAmount, boolean scaled, double strength) {
        double dealt = statAmount(amount * (byAmount ? momentAmount : 1.0), scaled, strength);
        return Double.isFinite(dealt) ? Math.max(0.0, dealt) : 0.0;
    }

    /** The damage cause index a strike deals: its own Cause, else the moment's hit's, else Physical. */
    private static int strikeCause(@Nonnull ProcMoment moment, @Nonnull ProcAction.Strike strike) {
        String written = strike.cause();
        Damage carried = moment.damage();
        if (written == null && carried != null) {
            return carried.getDamageCauseIndex();
        }
        return DamageCause.getAssetMap().getIndex(written != null ? written : ProcAction.Strike.DEFAULT_CAUSE);
    }

    /** What a reflected hit deals: the coming hit times the share times the proc's strength, never below 0. Pure. */
    static double reflectedAmount(double hit, double share, double strength) {
        double amount = hit * share * strength;
        return Double.isFinite(amount) ? Math.max(0.0, amount) : 0.0;
    }

    /** Add each of {@code more} that {@code into} does not hold yet (a ref holds no equality of its own). */
    private static void addNew(@Nonnull List<Ref<EntityStore>> into, @Nonnull List<Ref<EntityStore>> more) {
        for (Ref<EntityStore> one : more) {
            boolean held = false;
            for (Ref<EntityStore> ref : into) {
                if (Nearby.same(ref, one)) {
                    held = true;
                    break;
                }
            }
            if (!held) {
                into.add(one);
            }
        }
    }

    /**
     * The way {@code ref} looks, level with the ground, as a unit {x, z} (the engine's own look direction off its
     * head rotation); null when it has none or looks straight up or down.
     */
    @Nullable
    static double[] levelLook(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref) {
        try {
            HeadRotation head = accessor.getComponent(ref, HeadRotation.getComponentType());
            Vector3d direction = head == null ? null : head.getDirection();
            return direction == null ? null : level(direction.x, direction.z);
        } catch (Throwable t) {
            return null;
        }
    }

    /** {x, z} made a unit vector; null when it has no length. Pure. */
    @Nullable
    static double[] level(double x, double z) {
        double length = Math.sqrt(x * x + z * z);
        return length > 1e-4 && Double.isFinite(length) ? new double[] {x / length, z / length} : null;
    }

    /**
     * Pin {@code on} onto the holder for the taunt's seconds. A talent's taunt ({@code byTalent}) asks the foe's rules
     * as one first, as {@code AggroControl.tauntOne} asks a caller that adds it as a talent to; the pin itself then
     * asks them as the move's own, so one that shrugs taunts is passed over either way.
     */
    private static void taunt(@Nonnull ProcMoment moment, @Nonnull Ref<EntityStore> on, @Nonnull ProcAction.Taunt taunt,
            boolean byTalent, @Nonnull FactorContext context) {
        double seconds = taunt.seconds() == null ? ProcAction.Taunt.DEFAULT_SECONDS
                : Procs.evaluate(taunt.seconds(), context);
        if (!(seconds > 0.0)) {
            return;
        }
        if (byTalent && !BossRules.lands(moment.accessor(), on, ControlKind.TAUNT, true, moment.holder())) {
            return;
        }
        AggroControl.tauntOne(moment.accessor(), moment.holder(), on, (float) seconds);
    }

    /**
     * Break the guard {@code on} holds up: its block stops at once (the engine's current wielding cleared) and its
     * guard chain is cancelled through the engine's own cancel, so it may raise its guard again on its next press. Not
     * the engine's {@code Stamina_Broken}: that effect is infinite, and only the stamina system takes it off. Answers
     * whether a guard was up to break (a GuardBroke for the holder, on their next pass).
     */
    static boolean breakGuard(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> on) {
        return GuardControl.breakGuard(accessor, on);
    }

    /**
     * Hand the holder back the item the missed projectile being answered was thrown from
     * ({@link ProjectileMisses#answering}), once its wait is over (never sooner than
     * {@link ProjectileMisses#MIN_RETURN_MS}, so the throw's own spend is in), on their world's thread: a holder who
     * left or changed worlds meanwhile is dropped by the wait itself ({@code WorldTasks}), one who is dead gets nothing,
     * and a throw that spent nothing gives nothing ({@link ProjectileMisses.Thrown#claim}).
     */
    private static void returnThrown(@Nonnull ProcMoment moment, @Nonnull ProcAction.ReturnThrown group,
            @Nonnull FactorContext context) {
        ProjectileMisses.Thrown thrown = ProjectileMisses.answering();
        if (thrown == null) {
            return;
        }
        double seconds = group.delay() == null ? 0.0 : Procs.evaluate(group.delay(), context);
        long delayMs = Math.max(ProjectileMisses.MIN_RETURN_MS, Math.round(Math.max(0.0, seconds) * 1000.0));
        Ref<EntityStore> holder = moment.holder();
        WorldTasks.later(holder, delayMs, store -> handBack(store, holder, thrown));
    }

    /**
     * {@code thrown}'s item to the live {@code holder} through the library's one hand-over
     * ({@code LootRewardKinds.handToPlayer}: where their pickup settings send it, with the game's pickup notice, the
     * rest to the overflow policy, by default their feet), the projectile still lying where it landed taken out of
     * the world first; nothing when they are dead or the throw spent nothing.
     */
    private static void handBack(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> holder,
            @Nonnull ProjectileMisses.Thrown thrown) {
        if (store.getComponent(holder, DeathComponent.getComponentType()) != null) {
            return;
        }
        Subject subject = Subject.of(store.getComponent(holder, PlayerRef.getComponentType()),
                store.getComponent(holder, Player.getComponentType()));
        if (subject == null) {
            return;
        }
        ItemStack item = thrown.claim();
        if (item != null) {
            thrown.takeFromWorld(store);
            LootRewardKinds.handToPlayer(subject, RETURN_SOURCE, SafeLog::warn).build().spill(List.of(item));
        }
    }

    /**
     * Hand the holder back one of what the throw behind the moment's projectile spent ({@code GiveBack}): the miss
     * being answered's note on a ProjectileMiss, else the note of the projectile that dealt the moment's hit, or a
     * Kill's killing blow ({@link KillBlows#blow}). A projectile hit no note answers hands back the group's
     * {@code Item} when written. On the holder's world thread after the wait ({@code WorldTasks}), as
     * {@link #returnThrown} does.
     */
    private static void giveBack(@Nonnull ProcMoment moment, @Nonnull ProcAction.GiveBack group,
            @Nonnull FactorContext context) {
        ProjectileMisses.Thrown thrown;
        boolean fromMiss = moment.trigger() == ProcTrigger.PROJECTILE_MISS;
        boolean byProjectile;
        if (fromMiss) {
            ProjectileMisses.Answer answer = ProjectileMisses.answer();
            if (answer == null) {
                return;
            }
            thrown = answer.thrown();
            byProjectile = true;
        } else {
            Damage damage = moment.damage();
            if (damage == null && moment.trigger() == ProcTrigger.KILL) {
                damage = KillBlows.blow(moment.accessor(), moment.target());
            }
            thrown = ProjectileMisses.thrownOf(damage);
            byProjectile = damage != null && damage.getSource() instanceof Damage.ProjectileSource;
        }
        String fallback = group.item();
        if (thrown == null && (fallback == null || !(byProjectile || group.always()))) {
            return;
        }
        double seconds = group.delay() == null ? 0.0 : Procs.evaluate(group.delay(), context);
        long delayMs = Math.max(ProjectileMisses.MIN_RETURN_MS, Math.round(Math.max(0.0, seconds) * 1000.0));
        Ref<EntityStore> holder = moment.holder();
        WorldTasks.later(holder, delayMs, store -> giveBackNow(store, holder, thrown, fallback, fromMiss));
    }

    /**
     * What {@code thrown}'s throw spent (else one of {@code fallback} for a projectile no note answers) to the live
     * {@code holder} through the library's one hand-over, the projectile of a miss taken out of the world first;
     * nothing when they are dead or the throw spent nothing.
     */
    private static void giveBackNow(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> holder,
            @Nullable ProjectileMisses.Thrown thrown, @Nullable String fallback, boolean fromMiss) {
        if (store.getComponent(holder, DeathComponent.getComponentType()) != null) {
            return;
        }
        Subject subject = Subject.of(store.getComponent(holder, PlayerRef.getComponentType()),
                store.getComponent(holder, Player.getComponentType()));
        if (subject == null) {
            return;
        }
        ItemStack item = thrown != null ? thrown.claimSpent() : new ItemStack(fallback, 1);
        if (item == null || item.isEmpty()) {
            return;
        }
        if (fromMiss && thrown != null) {
            thrown.takeFromWorld(store);
        }
        LootRewardKinds.handToPlayer(subject, GIVE_BACK_SOURCE, SafeLog::warn).build().spill(List.of(item));
    }

    /**
     * Roll {@code group}'s loot for the holder and drop it as one pile ({@code DropLoot}): where a ProjectileMiss's
     * projectile landed, else at the moment's target, or the holder with {@code OnSelf}; nothing when there is nowhere
     * to drop it.
     */
    private static void dropLoot(@Nonnull ProcMoment moment, @Nonnull ProcAction.DropLoot group) {
        LootRef loot = group.loot();
        if (loot == null) {
            return;
        }
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        Vector3d at = null;
        if (!group.onSelf() && moment.trigger() == ProcTrigger.PROJECTILE_MISS) {
            ProjectileMisses.Answer answer = ProjectileMisses.answer();
            at = answer == null || answer.at() == null ? null : new Vector3d(answer.at()).add(0.0, 0.5, 0.0);
        }
        if (at == null) {
            Ref<EntityStore> on = group.onSelf() ? moment.holder() : moment.target();
            at = on == null || !on.isValid() ? null : NativeLootService.dropPointOf(accessor, on);
        }
        if (at == null) {
            return;
        }
        Vector3d where = at;
        LootEngine.Resolved resolved = LootEngine.resolve(loot,
                missing -> SafeLog.warn("[proc] DropLoot names the loot table '" + missing + "', which is unknown"));
        if (resolved.rolls().isEmpty() && resolved.pools().isEmpty()) {
            return;
        }
        FactorLookup lookup = LootRewardKinds.lookupAbout(FactorContext.about(moment.store(), moment.holder()));
        LootEngine.Sinks sinks = GroundSpillSinks.at(pile ->
                        NativeLootService.spawnInWorld(accessor, where, Rotation3f.ZERO, new ArrayList<>(pile)))
                .warn(SafeLog::warn).build().into(LootEngine.Sinks.builder()).build();
        LootEngine.rollAndGrant(resolved.rolls(), resolved.pools(), null, lookup, Math::random, sinks);
    }

    /**
     * Place {@code group}'s ground zone for the holder ({@code Ground}): where a ProjectileMiss's projectile came to
     * rest, else where the blast behind the moment's hit went off, else at the moment's target, or the holder with
     * {@code OnSelf}; through zc-effects' one placing, so the zone's own rules hold. Nothing without a command buffer
     * (the engine's deployable is spawned through one) or anywhere to put it.
     */
    private static void ground(@Nonnull ProcMoment moment, @Nonnull ProcAction.Ground group) {
        CommandBuffer<EntityStore> buffer = moment.commandBuffer();
        Ref<EntityStore> holder = moment.holder();
        if (buffer == null || holder == null || !holder.isValid()) {
            return;
        }
        GroundZones.place(buffer, holder, group.spawner(), pointOf(moment, buffer, group.onSelf()));
    }

    /**
     * Run {@code group}'s Step gather shape for the holder ({@code GatherShape}) at the point a {@code Ground} would go
     * down, in a world task once this tick is done (a shape's breaks run outside any system's tick, as the
     * {@code ZigGatherShape} step's do).
     */
    private static void gatherShape(@Nonnull ProcMoment moment, @Nonnull ProcAction.GatherShape group) {
        Ref<EntityStore> holder = moment.holder();
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        World world = moment.store().getExternalData().getWorld();
        Vector3d at = holder == null || !holder.isValid() ? null : pointOf(moment, accessor, group.onSelf());
        if (at == null || world == null) {
            return;
        }
        Vector3i point = new Vector3i((int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z));
        Store<EntityStore> store = moment.store();
        String shape = group.shape();
        // The family's one check (zc-world's BlockAsk) at the point, now, before the proc stamps its waits: in the
        // Forgotten Temple or on a claim the holder may not build in the shape takes nothing, so the step is refused (no
        // wait, no later entry) and the holder told why. The shape asks again for every block it takes.
        int index = SectionBlockCursor.of(world).blockId(point.x, point.y, point.z);
        BlockAsk.Refusal refusal = BlockAsk.ask(world, holder, accessor, BlockAsk.Act.BREAK,
                index == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(index), point.x, point.y, point.z,
                true);
        if (refusal.refuses()) {
            refused();
            BlockAsk.tell(accessor, holder, refusal);
            return;
        }
        world.execute(() -> {
            if (holder.isValid()) {
                GatherShapes.runStep(store, holder, shape, point);
            }
        });
    }

    /**
     * Where a {@code Ground} or a {@code GatherShape} acts: where a ProjectileMiss's projectile came to rest, else where
     * the blast behind the moment's hit went off, else at the moment's target, or the holder with {@code onSelf}; null
     * when there is nowhere.
     */
    @Nullable
    private static Vector3d pointOf(@Nonnull ProcMoment moment, @Nonnull ComponentAccessor<EntityStore> accessor,
            boolean onSelf) {
        Vector3d at = null;
        if (!onSelf && moment.trigger() == ProcTrigger.HAND_USE) {
            // A press at a block acts at that block (the campfire fed, the plot used), not where the holder stands.
            HandUses.Press press = HandUses.answering();
            BlockPosition block = press == null ? null : press.block();
            at = block == null ? null : new Vector3d(block.x + 0.5, block.y, block.z + 0.5);
        }
        if (at == null && !onSelf && moment.trigger() == ProcTrigger.PROJECTILE_MISS) {
            ProjectileMisses.Answer answer = ProjectileMisses.answer();
            at = answer == null || answer.at() == null ? null : new Vector3d(answer.at());
        }
        Damage damage = moment.damage();
        if (at == null && !onSelf && damage != null && ProjectileHits.isBlast(damage)) {
            Vector3d burst = ProjectileHits.burstPoint(accessor, damage);
            at = burst == null ? null : new Vector3d(burst);
        }
        if (at == null && !onSelf && moment.target() == null && moment.spot() != null) {
            // A moment about a place and no creature (a block broken, a find made, a crop come ripe) acts there.
            at = new Vector3d(moment.spot().x + 0.5, moment.spot().y, moment.spot().z + 0.5);
        }
        if (at == null) {
            Ref<EntityStore> on = onSelf ? moment.holder() : moment.target();
            Vector3d there = on == null || !on.isValid() ? null : Nearby.positionOf(accessor, on);
            at = there == null ? null : new Vector3d(there);
        }
        return at;
    }

    private static void runInteraction(@Nonnull ProcMoment moment, @Nonnull ProcAction.RunInteraction run) {
        String id = run.interaction();
        Ref<EntityStore> runner = run.onSelf() ? moment.holder() : moment.target();
        Ref<EntityStore> other = run.onSelf() ? moment.target() : moment.holder();
        if (id == null || runner == null || !runner.isValid()) {
            return;
        }
        Vector3i spot = moment.spot();
        NativeChainFire.fire(moment.store(), runner, id, CHAIN_TYPE, context -> {
            if (other != null && other.isValid()) {
                context.getMetaStore().putMetaObject(Interaction.TARGET_ENTITY, other);
            }
            // A moment about a place (a block broken or harvested, a shape's start, a crop come ready) hands the
            // chain that block, so a block step in it (a regrowth, a replant) works there; a press being answered
            // aims it at what the press aims at.
            if (spot != null) {
                context.getMetaStore().putMetaObject(Interaction.TARGET_BLOCK,
                        new BlockPosition(spot.x, spot.y, spot.z));
            }
            HandUses.aim(context);
        });
    }

    /**
     * The Notify group: a sound to the holder alone, played where they stand (a sound event's own reach is short, so
     * one played at a far place would never be heard), and a compass mark at the moment's place ({@code spot}) for its
     * seconds, keyed by that place so a later notice there keeps the one mark up.
     */
    private static void notifyHolder(@Nonnull ProcMoment moment, @Nonnull ProcAction.Notify group) {
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        Ref<EntityStore> holder = moment.holder();
        Vector3d heardAt = Nearby.positionOf(accessor, holder);
        String sound = group.sound();
        if (sound != null && heardAt != null) {
            int index = SoundEvent.getAssetMap().getIndex(sound);
            if (index != AssetMapWithIndexes.NOT_FOUND) {
                SoundUtil.playSoundEvent3dToPlayer(holder, index, SoundCategory.SFX, heardAt, accessor);
            }
        }
        Vector3i spot = moment.spot();
        SenseAsset.Compass compass = group.compass();
        if (compass == null || spot == null) {
            return;
        }
        Vector3d at = new Vector3d(spot.x + 0.5, spot.y + 0.5, spot.z + 0.5);
        PlayerRef player = accessor.getComponent(holder, PlayerRef.getComponentType());
        World world = moment.store().getExternalData().getWorld();
        if (player == null || player.getUuid() == null || world == null) {
            return;
        }
        long until = System.currentTimeMillis() + (long) (group.seconds() * 1000.0);
        SenseMarks.put(world, player.getUuid(), "notify:" + spot.x + "," + spot.y + "," + spot.z, at.x, at.y, at.z,
                compass.title(), compass.icon(), until);
    }

    /**
     * The ItemCare group on an ItemWore or HandEmptied moment: a hold first (a piece that broke kept at its points),
     * then a refill of the moment's slot from the bag, a worn piece's only once its durability left is at most
     * {@code AtOrBelow} and only with one holding more. Nothing on any other moment.
     */
    private static void itemCare(@Nonnull ProcMoment moment, @Nonnull ProcAction.ItemCare group,
            @Nonnull FactorContext context) {
        ItemCares.Change change = ItemCares.answering();
        if (change == null) {
            return;
        }
        ProcAction.Hold hold = group.hold();
        if (hold != null && moment.trigger() == ProcTrigger.ITEM_WORE) {
            double points = hold.points() == null ? 1.0 : Procs.evaluate(hold.points(), context);
            ItemCares.hold(change, points, hold.daily());
        }
        ProcAction.Refill refill = group.refill();
        if (refill == null) {
            return;
        }
        double below = 0.0;
        if (moment.trigger() == ProcTrigger.ITEM_WORE) {
            below = refill.atOrBelow() == null ? 0.0 : Math.max(0.0, Procs.evaluate(refill.atOrBelow(), context));
            if (ItemCares.share(change.container().getItemStack(change.slot())) > below) {
                return;
            }
        }
        ItemCares.refill(moment.accessor(), moment.holder(), change, refill.kind(), refill.family(), refill.blocks(),
                below);
    }

    /**
     * Roll the bonus rows of the block break or harvest being answered again ({@link ProcMoments#answering}), through
     * zc-objectives' bonus rows ({@link BonusRerolls}), {@code Times} more times. Nothing on any other moment.
     */
    private static void rerollBonus(@Nonnull ProcMoment moment, @Nonnull ProcAction.RerollBonus group,
            @Nonnull FactorContext context) {
        ProcTrigger trigger = moment.trigger();
        if (trigger != ProcTrigger.BLOCK_BREAK && trigger != ProcTrigger.HARVEST) {
            return;
        }
        Moment answering = ProcMoments.answering();
        if (answering == null) {
            return;
        }
        double wanted = group.times() == null ? ProcAction.RerollBonus.DEFAULT_TIMES
                : Procs.evaluate(group.times(), context);
        int times = (int) Math.min(ProcAction.RerollBonus.TIMES_CAP, Math.floor(Math.max(0.0, wanted)));
        if (times > 0) {
            BonusRerolls.rollAgain(answering, group.groups(), times);
        }
    }

    private static void guarded(@Nonnull String what, @Nonnull Runnable action) {
        try {
            action.run();
        } catch (Throwable t) {
            Procs.failed("a proc's " + what, t);
        }
    }
}
