package com.ziggfreed.common.proc;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.modules.time.WorldTimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.ziggfreed.common.effect.control.CreatureLeads;
import com.ziggfreed.common.entity.Allies;
import com.ziggfreed.common.entity.CreatureOwners;
import com.ziggfreed.common.event.NativeEventSeam;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.factor.FactorRegistry;
import com.ziggfreed.common.factor.HytaleFactors;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.stats.CeilingTags;
import com.ziggfreed.common.stats.MirroredStats;
import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.stats.StatIndexCache;
import com.ziggfreed.common.stats.condition.BoundGrants;
import com.ziggfreed.common.stats.condition.ConditionalStatAsset;
import com.ziggfreed.common.progress.runtime.Moment;
import com.ziggfreed.common.stats.condition.ConditionalStats;
import com.ziggfreed.common.stats.condition.FirstHits;
import com.ziggfreed.common.stats.condition.HitAwareCondition;
import com.ziggfreed.common.stats.condition.HitReads;
import com.ziggfreed.common.stats.condition.HitTargets;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.stats.condition.ZigCrouchingCondition;
import com.ziggfreed.common.stats.condition.ZigMovingCondition;
import com.ziggfreed.common.stats.damage.TypedDamageBonuses;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.MomentPoint;

/**
 * The proc runtime ({@link ProcAsset}): a moment comes in ({@link #fire}), every live proc answering its trigger is
 * asked, cheapest first, whether it runs (its {@code Requires} of the holder, the moment's amount, the hit's reads, the
 * holder's and target's conditions, its wait, its chance, its strength), and each that does runs its actions
 * ({@link ProcActions}) and starts its wait. The counters a moment clears are emptied first. Players only; world
 * thread; never throws into the producer.
 *
 * <p><b>Numbers.</b> A proc's chance, strength and wait, and a counter's size, are formulas over the factor
 * vocabulary (a talent's rank through {@code ziggfreedcommon:track_pick}, a stat through {@code hytale:stat}), and the
 * library's bounded families raise them for every proc at once, so gear and buffs reach them too (R757, R758):
 * {@value #CHANCE_STAT} (percent points on a rolled chance), {@value #STRENGTH_STAT} (percent on the strength),
 * {@value #COOLDOWN_CUT_STAT} (percent off a wait, held at the cap its file's {@code ZigCeiling} tag names) and
 * {@value #COUNTER_SIZE_STAT} (percent on a counter's size). Each reads off its stat's maximum.
 *
 * <p><b>A hit the holder dealt</b> (Hit, Crit, SprintHit, Finisher; {@code ProcMoment.dealt}). A {@code Holder}
 * condition that is a {@link HitAwareCondition} (a consumer's "while this weapon counts") answers for that hit, so a
 * proc counts on a hit that earns a weapon's credit with another item in hand (R945); every other condition, and every
 * other moment, reads the holder as it stands. Each family above adds the holder's bound grants on it that are off but
 * hold on that hit ({@code BoundGrants.hitPoints}).
 *
 * <p><b>Crit and Finisher.</b> {@link ProcTrigger#CRIT} answers zc-entity's crit step (its {@code ZigCritEvent}, heard
 * by {@link ProcMoments} and handed to {@link #crit}), the one critical roll every attacker takes (R865). The library
 * counts no combo, so {@link ProcTrigger#FINISHER} fires only when a consumer that decides one says it closed
 * ({@link #finisher}); on a server with none, those procs never run.
 *
 * <p>No proc runs inside another proc's actions (a guard per thread), and a hit a proc dealt itself (an effect it put
 * on, a chain it ran: {@link ProcMarks}) is no moment for any proc or counter clear, so content can never build a proc
 * that sets itself off.
 */
public final class Procs {

    /** The owner the library's proc readings and moment reaction are registered under. */
    public static final String OWNER = "ziggfreedcommon";

    /** Whole percent points added to every rolled proc chance. */
    public static final String CHANCE_STAT = "ProcChance";

    /** Whole percent points added to every proc's strength. */
    public static final String STRENGTH_STAT = "ProcStrength";

    /** Whole percent points cut from every proc's wait; its file names the cap it is held to. */
    public static final String COOLDOWN_CUT_STAT = "ProcCooldownCut";

    /** Whole percent points added to every counter's size. */
    public static final String COUNTER_SIZE_STAT = "CounterSize";

    /** The cooldown-cut cap when {@value #COOLDOWN_CUT_STAT}'s file names none: the library's shipped number. */
    static final double FALLBACK_COOLDOWN_CUT_MAX = 50.0;

    /** How {@value #COOLDOWN_CUT_STAT} is held, for a page ({@link StatHolds}): as {@link ProcCooldowns} holds it. */
    @Nonnull
    static StatHolds.Reader cooldownCutHold() {
        return StatHolds.alone(COOLDOWN_CUT_STAT, StatHolds.EVERYWHERE, 0.0, stats -> Math.max(0.0, Math.min(100.0,
                CeilingTags.ceilingOf(COOLDOWN_CUT_STAT, FALLBACK_COOLDOWN_CUT_MAX))));
    }

    /** How often a holder's pass reads its counters, held effects and crouch again: four times a second. */
    public static final long PASS_EVERY_NANOS = 250_000_000L;

    /** How many foes a {@code Seek} asks before it gives up. */
    private static final int SEEK_LIMIT = 8;

    /** The vocabulary a proc's numbers and gates read first: the engine readings (stats, the held item). */
    private static final FactorRegistry FACTORS = factors();

    /** Per thread: how deep inside a proc's actions it is ([0]), and whether it is running the moments held back ([1]). */
    private static final ThreadLocal<int[]> DEPTH = ThreadLocal.withInitial(() -> new int[2]);

    /** Per thread: the moments a proc's own actions raised (a heal it gave), run once it is done. */
    private static final ThreadLocal<List<ProcMoment>> LATER = ThreadLocal.withInitial(ArrayList::new);

    /** The most moments held back for after one proc run. */
    private static final int LATER_CAP = 16;

    private static final AtomicBoolean FAILURE_WARNED = new AtomicBoolean();

    /** One holder's pass: when it is read next, and since when it has stood crouched and still (-1 while not). */
    private static final class PassState {
        long nextNanos;
        long crouchSince = -1L;
        /** Per proc id, the crouch (its start) a OncePerCrouch proc last ran in. */
        final Map<String, Long> crouchFired = new java.util.HashMap<>();
    }

    private static final Map<Ref<EntityStore>, PassState> PASSES = new ConcurrentHashMap<>();

    private Procs() {
    }

    private static FactorRegistry factors() {
        FactorRegistry registry = new FactorRegistry("procs");
        HytaleFactors.registerInto(registry, OWNER);
        return registry;
    }

    // ==================== The moments ====================

    /** How many procs ran their actions on this thread, ever: a producer compares it before and after a fire. */
    private static final ThreadLocal<int[]> RAN = ThreadLocal.withInitial(() -> new int[1]);

    /** The id of the proc whose actions run on this thread now (one slot). */
    private static final ThreadLocal<String[]> RUNNING = ThreadLocal.withInitial(() -> new String[1]);

    /** The number of procs that have run their actions on this thread; a producer that fired a moment reads it before and after to learn whether any proc ran. */
    static int ranCount() {
        return RAN.get()[0];
    }

    /** Does any live proc answer {@code trigger}, or any counter clear on it? One lookup; a producer asks it first. */
    public static boolean listens(@Nonnull ProcTrigger trigger) {
        return !ProcConfig.getInstance().forTrigger(trigger).isEmpty()
                || !CounterConfig.getInstance().clearedBy(trigger).isEmpty();
    }

    /**
     * A moment happened to the player {@code moment.holder()}: empty the counters it clears, then run every proc
     * answering it that passes. World thread. A consumer with a moment of one of these kinds the library does not
     * produce itself fires it here (its own dodge, its own guard). Never throws.
     */
    public static void fire(@Nonnull ProcMoment moment) {
        int[] depth = DEPTH.get();
        if (depth[0] > 0) {
            // Inside a proc's actions no proc runs; a heal those actions gave is still a heal given, so it runs once
            // that proc is done (never one a held-back moment's own actions raise).
            if (depth[1] == 0 && runsAfter(moment.trigger())) {
                List<ProcMoment> later = LATER.get();
                if (later.size() < LATER_CAP) {
                    later.add(moment);
                }
            }
            return;
        }
        fireNow(moment, depth);
        List<ProcMoment> later = LATER.get();
        if (depth[1] != 0 || later.isEmpty()) {
            return;
        }
        List<ProcMoment> held = List.copyOf(later);
        later.clear();
        depth[1] = 1;
        try {
            for (ProcMoment next : held) {
                fireNow(next, depth);
            }
        } finally {
            depth[1] = 0;
            LATER.get().clear();
        }
    }

    /** Is a moment a proc's actions raise held back and run once that proc is done (else dropped)? */
    static boolean runsAfter(@Nonnull ProcTrigger trigger) {
        return trigger == ProcTrigger.HEAL_GIVEN || trigger == ProcTrigger.HEAL_PAST_FULL;
    }

    /** One moment's run: its clears, then every proc answering it. */
    private static void fireNow(@Nonnull ProcMoment moment, @Nonnull int[] depth) {
        List<ProcConfig.Def> procs = ProcConfig.getInstance().forTrigger(moment.trigger());
        List<CounterConfig.Def> clears = CounterConfig.getInstance().clearedBy(moment.trigger());
        if ((procs.isEmpty() && clears.isEmpty()) || ProcMarks.fromProc(moment.damage())) {
            return;
        }
        depth[0]++;
        try {
            Ref<EntityStore> holder = moment.holder();
            if (!holder.isValid() || moment.accessor().getComponent(holder, PlayerRef.getComponentType()) == null) {
                return;
            }
            Counters.clearOn(moment, clears);
            Asked asked = new Asked(moment);
            for (ProcConfig.Def def : procs) {
                try {
                    run(def, moment, asked);
                } catch (Throwable t) {
                    failed("running the proc '" + def.key() + "'", t);
                }
            }
        } catch (Throwable t) {
            failed("a " + moment.trigger().id() + " moment", t);
        } finally {
            depth[0]--;
        }
    }

    /**
     * A critical hit landed: the player {@code attacker}'s hit {@code damage} on {@code target} was critical. Called
     * for every crit zc-entity's crit step rolls (through its {@code ZigCritEvent}); a consumer never calls it for a
     * crit of its own, since the library's roll is the one roll (R865). World thread, from the damage step; pass its
     * command buffer.
     */
    public static void crit(@Nonnull Store<EntityStore> store, @Nullable CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> attacker, @Nullable Ref<EntityStore> target, @Nonnull Damage damage) {
        if (!listens(ProcTrigger.CRIT)) {
            return;
        }
        fire(new ProcMoment(ProcTrigger.CRIT, store, commandBuffer, attacker, target, damage, damage.getAmount(),
                null));
    }

    /**
     * A bonus row's roll that names a {@code cue} paid the player {@code holder} (a relic find, a rare drop): a
     * BonusFind moment about that cue, at {@code spot} when the find came from a block. World thread, from zc-objectives'
     * bonus passes; pass the command buffer when there is one.
     */
    public static void bonusFind(@Nonnull Store<EntityStore> store, @Nullable CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder, @Nonnull String cue, @Nullable Vector3i spot) {
        if (!listens(ProcTrigger.BONUS_FIND)) {
            return;
        }
        fire(ProcMoment.about(ProcTrigger.BONUS_FIND, store, commandBuffer, holder, 1.0, null, cue, spot));
    }

    /**
     * The seam a consumer that decides combos calls when one closes: the player {@code attacker}'s hit {@code damage}
     * on {@code target} was the finishing hit of a combo (the last swing of a chain). World thread, from the
     * consumer's damage step; pass its command buffer. The library counts no combo itself, so on a server with no
     * consumer calling this Finisher procs never run.
     */
    public static void finisher(@Nonnull Store<EntityStore> store, @Nullable CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> attacker, @Nullable Ref<EntityStore> target, @Nonnull Damage damage) {
        if (!listens(ProcTrigger.FINISHER)) {
            return;
        }
        fire(new ProcMoment(ProcTrigger.FINISHER, store, commandBuffer, attacker, target, damage, damage.getAmount(),
                null));
    }

    /**
     * The seam a consumer that casts abilities of its own calls when one of the player {@code holder}'s casts truly
     * goes off (past its cost and its checks), naming it {@code ability}: a Cast moment a proc's {@code Ability.Names}
     * can ask for. World thread, from the consumer's cast step; pass its command buffer when it has one. A consumer
     * that calls this for the casts its own keys start says so through {@link ProcAbilities.Namer#castsItself}, so the
     * chain those keys start never counts as a second cast.
     */
    public static void cast(@Nonnull Store<EntityStore> store, @Nullable CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder, @Nullable String ability) {
        cast(store, commandBuffer, holder, ability, 0.0);
    }

    /**
     * {@link #cast(Store, CommandBuffer, Ref, String)} naming the stamina the cast spent ({@code cost}, after every
     * cut; 0 when it cost nothing or another pool paid it): {@link #cast(Store, CommandBuffer, Ref, String, String,
     * double)} with the pool {@link ProcMoment#STAMINA}.
     */
    public static void cast(@Nonnull Store<EntityStore> store, @Nullable CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder, @Nullable String ability, double cost) {
        cast(store, commandBuffer, holder, ability, ProcMoment.STAMINA, cost);
    }

    /**
     * {@link #cast(Store, CommandBuffer, Ref, String)} naming what the cast spent ({@code cost}, after every cut; 0
     * when it cost nothing) and the stat it was drawn from ({@code costStat}, an entity stat id; null reads as
     * {@link ProcMoment#STAMINA}): the moment's cost, as a block's is. A {@code ChangeStat} with {@code ByCost} gives
     * back a share of it only to that same stat (a talent that makes a cast free), and a counter's {@code ByCost} keeps
     * only stamina, so a refund only ever gives back what was spent from the pool it pays into.
     */
    public static void cast(@Nonnull Store<EntityStore> store, @Nullable CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder, @Nullable String ability, @Nullable String costStat, double cost) {
        if (!listens(ProcTrigger.CAST)) {
            return;
        }
        fire(new ProcMoment(ProcTrigger.CAST, store, commandBuffer, holder, null, null, 1.0, null, null,
                ability == null || ability.isBlank() ? null : ability.trim(), null,
                Double.isFinite(cost) && cost > 0.0 ? cost : 0.0, null, pool(costStat)));
    }

    /** A moment's pool as a producer names it: trimmed, null for none (which reads as stamina). */
    @Nullable
    private static String pool(@Nullable String costStat) {
        return costStat == null || costStat.isBlank() ? null : costStat.trim();
    }

    /**
     * The seam a consumer with a dodge of its own calls as one of the player {@code holder}'s dodges goes off (past
     * its cost and its checks, as a cast does): a Dodge moment, the same one the game's own dodge answers once its
     * effect lands. The consumer has proven the dodge itself, so nothing waits for an effect: the moment fires now,
     * and any Dodged moment one of its dodge's foes' hits makes arrives after it. World thread; pass the command buffer
     * when there is one.
     */
    public static void dodge(@Nonnull Store<EntityStore> store, @Nullable CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder) {
        dodge(store, commandBuffer, holder, 0.0);
    }

    /**
     * {@link #dodge(Store, CommandBuffer, Ref)} naming the stamina the dodge spent ({@code cost}, after every cut; 0
     * when it cost nothing or another pool paid it): {@link #dodge(Store, CommandBuffer, Ref, String, double)} with
     * the pool {@link ProcMoment#STAMINA}.
     */
    public static void dodge(@Nonnull Store<EntityStore> store, @Nullable CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder, double cost) {
        dodge(store, commandBuffer, holder, ProcMoment.STAMINA, cost);
    }

    /**
     * {@link #dodge(Store, CommandBuffer, Ref)} naming what the dodge spent ({@code cost}, after every cut; 0 when it
     * cost nothing) and the stat it was drawn from ({@code costStat}; null reads as {@link ProcMoment#STAMINA}): the
     * moment's cost, as a block's is. A {@code ChangeStat} with {@code ByCost} gives back a share of it to that same
     * stat only, and a {@code Counter} with {@code ByCost} keeps the stamina it cost for a later moment, so a knack
     * gives back the dodge's own cost (or a share of it), and nothing for a dodge another pool paid.
     */
    public static void dodge(@Nonnull Store<EntityStore> store, @Nullable CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder, @Nullable String costStat, double cost) {
        if (!listens(ProcTrigger.DODGE)) {
            return;
        }
        fire(new ProcMoment(ProcTrigger.DODGE, store, commandBuffer, holder, null, null, 1.0, null, null, null, null,
                Double.isFinite(cost) && cost > 0.0 ? cost : 0.0, null, pool(costStat)));
    }

    /**
     * The seam a consumer that throws a creature through means of its own (a grab and toss, a lift) calls as the
     * player {@code holder} lets {@code target} fly: it is watched for its landing as a creature their hit or a proc's
     * push sent up is, and its landing is the holder's ThrownLanding. A hit of theirs already counts, so a throw that
     * strikes needs no call. World thread.
     */
    public static void thrown(@Nonnull Ref<EntityStore> holder, @Nonnull Ref<EntityStore> target) {
        try {
            ThrownLandings.launched(holder, target, System.nanoTime());
        } catch (Throwable t) {
            failed("a creature thrown", t);
        }
    }

    /**
     * The seam a mod that runs work for a player (a station, a bench that keeps working while nobody is there) calls as
     * that work reaches a point the player {@code holder} should hear of: a WorkNotice moment of {@code kind}, about the
     * work {@code workId} (its subject, so a proc's {@code Match} names the work it hears, a station's id), its amount
     * the pieces still waiting ({@code left}, 0 for work that keeps no queue), at the work's block {@code (x, y, z)} in
     * the holder's world (its spot, so {@code Notice.Within} and a {@code Notify} read it). Nothing is raised by the
     * library itself; a mod that has nobody to tell (an offline owner, one in another world) calls nothing. World thread
     * of the holder's world; pass the command buffer when there is one.
     */
    public static void workNotice(@Nonnull Store<EntityStore> store, @Nullable CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder, @Nonnull WorkNotice kind, @Nullable String workId, int left, int x, int y,
            int z) {
        if (!listens(ProcTrigger.WORK_NOTICE) || !holder.isValid()) {
            return;
        }
        try {
            ProcMoment moment = new ProcMoment(ProcTrigger.WORK_NOTICE, store, commandBuffer, holder, null, null,
                    Math.max(0, left), null, null, null, null, 0.0, null, null, null,
                    workId == null || workId.isBlank() ? null : workId.trim(), new Vector3i(x, y, z));
            WorkNotice.answer(kind, () -> fire(moment));
        } catch (Throwable t) {
            failed("a work notice", t);
        }
    }

    /**
     * Does a WorkNotice pass the proc's {@code Notice}: its kind one of those named, the pieces still waiting inside
     * {@code MaxLeft} and {@code MinLeft}, and the holder within {@code Within} blocks of the work's block (each a
     * formula read of the holder)? Every other moment passes; a proc asking a Notice of another moment never runs.
     */
    private static boolean noticePasses(@Nonnull ProcAsset proc, @Nonnull ProcMoment moment,
            @Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull FactorContext context) {
        WorkNotice.Filter filter = proc.notice();
        if (filter == null) {
            return true;
        }
        if (moment.trigger() != ProcTrigger.WORK_NOTICE || !filter.counts(WorkNotice.answering())) {
            return false;
        }
        Double max = filter.maxLeft() == null ? null : evaluate(filter.maxLeft(), context);
        Double min = filter.minLeft() == null ? null : evaluate(filter.minLeft(), context);
        Double within = filter.within() == null ? null : evaluate(filter.within(), context);
        double distanceSquared = -1.0;
        Vector3i spot = moment.spot();
        if (within != null && spot != null) {
            Vector3d at = Nearby.positionOf(accessor, moment.holder());
            if (at != null) {
                double dx = at.x - (spot.x + 0.5);
                double dy = at.y - (spot.y + 0.5);
                double dz = at.z - (spot.z + 0.5);
                distanceSquared = dx * dx + dy * dy + dz * dz;
            }
        }
        return WorkNotice.numbersPass((int) Math.round(moment.amount()), distanceSquared, max, min, within);
    }

    /**
     * The seam a mod that keeps animals calls as the player {@code holder} cares for {@code animal}: fed, harvested or
     * petted it, or bred it (once for each parent of a breeding): an AnimalCare moment about that animal, its amount the
     * animal's maximum health (so a {@code Heal} with {@code ByAmount} heals a share of it). The game's own feeding,
     * harvest and petting are heard by the library ({@link AnimalCares}). One care of one animal by one holder counts
     * once within {@value #CARE_REPEAT_MILLIS} ms, whoever told it first, so a mod hearing the game's own feeding
     * never makes it count twice. The care is announced once as {@link ZigAnimalCareEvent} (zc-objectives' moment,
     * which track sources pay XP on, heard on every server) and then answered by the AnimalCare procs. World thread, the
     * animal in the holder's world; pass the command buffer when there is one.
     */
    public static void animalCare(@Nonnull Store<EntityStore> store, @Nullable CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder, @Nonnull Ref<EntityStore> animal, @Nonnull AnimalCare care) {
        animalCare(store, commandBuffer, holder, animal, care, null);
    }

    /**
     * {@link #animalCare(Store, CommandBuffer, Ref, Ref, AnimalCare)} that also names the item the care was done with
     * ({@code itemId}: the food a Feed was, read by a proc's {@code Match} as the moment's subject); null names none.
     */
    public static void animalCare(@Nonnull Store<EntityStore> store, @Nullable CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder, @Nonnull Ref<EntityStore> animal, @Nonnull AnimalCare care,
            @Nullable String itemId) {
        boolean procs = listens(ProcTrigger.ANIMAL_CARE);
        boolean announced = CARE_EVENTS.listening(ZigAnimalCareEvent.class);
        if ((!procs && !announced) || !holder.isValid() || !animal.isValid() || holder.equals(animal)) {
            return;
        }
        try {
            if (!firstCare(holder, animal, care, System.nanoTime())) {
                return;
            }
            ComponentAccessor<EntityStore> accessor = commandBuffer != null ? commandBuffer : store;
            if (announced) {
                NPCComponent npc = accessor.getComponent(animal, NPCComponent.getComponentType());
                String role = npc == null ? null : npc.getRoleName();
                CARE_EVENTS.fire("animal care", ZigAnimalCareEvent.class,
                        () -> new ZigAnimalCareEvent(store, holder, animal, care, role));
            }
            if (!procs) {
                return;
            }
            EntityStatMap stats = accessor.getComponent(animal, EntityStatMap.getComponentType());
            EntityStatValue health = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
            double max = health == null ? 0.0 : health.getMax();
            fire(new ProcMoment(ProcTrigger.ANIMAL_CARE, store, commandBuffer, holder, animal, null,
                    Double.isFinite(max) && max > 0.0 ? max : 0.0, null, null, null, null, 0.0, null, null, null,
                    itemId == null || itemId.isBlank() ? null : itemId, null, care));
        } catch (Throwable t) {
            failed("an animal's care", t);
        }
    }

    /** Where a care's announcement goes (the engine bus): {@link ZigAnimalCareEvent}. */
    public static final NativeEventSeam CARE_EVENTS = new NativeEventSeam("[procs]");

    /** Is anything hearing an animal's care (an AnimalCare proc, or a listener on {@link ZigAnimalCareEvent})? */
    static boolean caresHeard() {
        return listens(ProcTrigger.ANIMAL_CARE) || CARE_EVENTS.listening(ZigAnimalCareEvent.class);
    }

    /** How long one care of one animal by one holder counts once, in milliseconds. */
    static final long CARE_REPEAT_MILLIS = 2000L;

    /** The most recent cares kept per holder, so a care told by two mods a moment apart is still one. */
    static final int CARES_KEPT = 4;

    /** One care a holder gave: the animal, the care, and when. */
    private record CareSeen(@Nonnull Ref<EntityStore> animal, @Nonnull AnimalCare care, long nanos) {
    }

    /** Each holder's latest cares, newest last, for {@link #CARE_REPEAT_MILLIS}; dropped when the holder leaves. */
    private static final Map<Ref<EntityStore>, Deque<CareSeen>> CARES = new ConcurrentHashMap<>();

    /**
     * Is this the first time {@code holder} gave {@code animal} this {@code care} within {@link #CARE_REPEAT_MILLIS}?
     * Notes it when so. A Feed and the Tame it brought are two cares, each counted once.
     */
    static boolean firstCare(@Nonnull Ref<EntityStore> holder, @Nonnull Ref<EntityStore> animal,
            @Nonnull AnimalCare care, long nanos) {
        Deque<CareSeen> seen = CARES.computeIfAbsent(holder, h -> new ArrayDeque<>());
        synchronized (seen) {
            seen.removeIf(old -> nanos - old.nanos() >= CARE_REPEAT_MILLIS * 1_000_000L);
            for (CareSeen old : seen) {
                if (old.care() == care && old.animal().equals(animal)) {
                    return false;
                }
            }
            seen.addLast(new CareSeen(animal, care, nanos));
            while (seen.size() > CARES_KEPT) {
                seen.pollFirst();
            }
            return true;
        }
    }

    /**
     * The seam a consumer that took the player {@code holder}'s ability key calls when it hands a press back to the
     * move the key displaced (the held item's own, a slotted rune's), just before it runs that move's {@code root} as
     * a server chain: that chain counts as the player's own press, so its Cast is proven like any other (it finished,
     * or still runs half a second on), never on the press alone. World thread.
     */
    public static void handBack(@Nonnull Ref<EntityStore> holder, @Nullable String root) {
        if (root == null || root.isBlank() || !listens(ProcTrigger.CAST)) {
            return;
        }
        try {
            MoveProofs.handBack(holder, root, System.nanoTime());
        } catch (Throwable t) {
            failed("a press handed back", t);
        }
    }

    /**
     * Is a chain of {@code type} one a proc ran? Every chain a proc's {@code RunInteraction} starts runs as one label
     * (the engine's own server-run {@code EntityStatEffect}), so a consumer's step inside it (an ability cast it starts)
     * asks this and keeps its own moments from feeding a proc again: a cast a proc made is never a Cast for a proc, so
     * no proc can set itself off through one. Any thread; null is no proc's.
     */
    public static boolean ranByProc(@Nullable InteractionType type) {
        return type != null && type == ProcActions.CHAIN_TYPE;
    }

    /**
     * What every proc answering one moment asks its {@code Requires} with: the moment's context about its own target
     * ({@link #context}) and the gate question over it, each built once, on the first proc that asks, and shared by
     * the rest. Both are immutable and a pure function of the moment (a record) and its store's world, and a verdict is
     * never kept by the question it was asked with ({@code CompiledGate} keeps by player epoch, and never for a question
     * carrying a local vocabulary, which this one does), so a shared one reads exactly as one built per proc. A Hit
     * moment is answered by every Hit proc (356 shipped by the MMO, none with a {@code Match}), so this is that many
     * fewer of each.
     */
    private static final class Asked {

        @Nonnull private final ProcMoment moment;
        @Nullable private FactorContext context;
        @Nullable private GateQuery query;

        Asked(@Nonnull ProcMoment moment) {
            this.moment = moment;
        }

        @Nonnull
        FactorContext context() {
            FactorContext built = context;
            if (built == null) {
                built = Procs.context(moment, moment.target());
                context = built;
            }
            return built;
        }

        /** Does {@code live} pass for the moment's player? Null (nothing to ask) passes, as {@link #gatePasses}. */
        boolean passes(@Nullable GateSpec live) {
            if (live == null) {
                return true;
            }
            GateQuery built = query;
            if (built == null) {
                built = GateQuery.builder().context(context()).local(FACTORS).build();
                query = built;
            }
            return StoreGates.passes(live, built);
        }
    }

    /** One proc on one moment. */
    private static void run(@Nonnull ProcConfig.Def def, @Nonnull ProcMoment moment, @Nonnull Asked asked) {
        ProcAsset proc = def.asset();
        // What the moment is about, by id: the cheapest ask, before any gate or condition.
        String itemId = moment.subjectId();
        if (moment.trigger() == ProcTrigger.HARVEST) {
            Moment harvest = ProcMoments.answering();
            if (harvest != null && harvest.target() != null) {
                itemId = harvest.target(); // the item the harvest picked, whatever block it came from
            }
        }
        if (!proc.matchesSubject(moment.subjectId(), itemId)) {
            return;
        }
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        Ref<EntityStore> holder = moment.holder();
        FactorContext context = asked.context();
        if (!(proc.guests() && moment.trigger() == ProcTrigger.WOKE) && !asked.passes(proc.liveRequires())) {
            return;
        }
        Double minAmount = proc.minAmount();
        if (minAmount != null && moment.amount() < minAmount) {
            return;
        }
        if (!effectPasses(proc, moment) || !hitPasses(proc, moment, accessor) || !movePasses(proc, moment, accessor)
                || !comingPasses(proc, moment, accessor) || !blockPasses(proc, moment, accessor)
                || !thrownPasses(proc, moment, accessor) || !projectilePasses(proc, moment)
                || !ownPasses(proc, moment) || !HandUses.matches(proc.use(), moment, accessor)
                || !carePasses(proc, moment) || !noticePasses(proc, moment, accessor, context)) {
            return;
        }
        Instant now = ConditionalStats.now(accessor);
        // On a hit the holder dealt, a hit-aware Holder condition answers for that hit (R945); else as it stands.
        Damage dealt = moment.dealt();
        // A moment about a place asks its Holder conditions with that block as the moment's point (zc-core's
        // MomentPoint), so a condition about the moment's place (the traps beside the one harvested) reads it.
        Condition[] holderConditions = proc.holderConditions();
        if (holderConditions.length > 0 && !MomentPoint.holds(moment.spot(),
                () -> HitAwareCondition.allHold(accessor, holder, holderConditions, dealt, now))) {
            return;
        }
        if (proc.companionConditions().length > 0) {
            Ref<EntityStore> companion = moment.trigger() == ProcTrigger.COMPANION_HIT ? moment.attacker() : null;
            if (companion == null || !companion.isValid()
                    || !Nearby.allHold(accessor, companion, proc.companionConditions(), now)) {
                return;
            }
        }
        UUID holderId = FirstHits.idOf(accessor, holder);
        if (holderId == null) {
            return;
        }
        ProcAsset.Cooldown cooldown = proc.cooldown();
        boolean perTarget = cooldown != null && cooldown.perTarget();
        long nanos = System.nanoTime();
        Ref<EntityStore> target = moment.target();
        ProcAsset.Seek seek = proc.seek();
        if (target == null && seek != null) {
            target = seekTarget(accessor, holder, proc, holderId, def.key(), perTarget, now, nanos);
            if (target == null) {
                return;
            }
            context = context(moment, target);
        } else if (proc.targetConditions().length > 0) {
            if (target == null || !target.isValid()
                    || !HitTargets.allHoldAbout(accessor, target, holder, proc.targetConditions(), now)) {
                return;
            }
        }
        if (!ProcCooldowns.ready(holderId, def.key(), perTarget ? target : null, nanos)) {
            return;
        }
        PassState crouchState = proc.oncePerCrouch() && moment.trigger() == ProcTrigger.CROUCH_STILL
                ? PASSES.get(holder) : null;
        if (proc.oncePerCrouch() && moment.trigger() == ProcTrigger.CROUCH_STILL) {
            Long last = crouchState == null ? null : crouchState.crouchFired.get(def.key());
            if (crouchState == null || crouchState.crouchSince < 0L
                    || (last != null && last == crouchState.crouchSince)) {
                return; // already ran in this crouch
            }
        }
        boolean gameWait = cooldown != null && cooldown.gameHours() != null;
        String clockWorld = gameWait ? clockWorld(moment.store()) : null;
        Long gameMillis = gameWait ? gameMillis(moment.store()) : null;
        if (gameWait && !ProcCooldowns.gameReady(holderId, def.key(), perTarget ? target : null, clockWorld,
                gameMillis)) {
            return;
        }
        if (!rolls(proc, accessor, holder, context, dealt)) {
            return;
        }
        double strength = proc.strength() == null ? 1.0 : evaluate(proc.strength(), context);
        if (!(strength > 0.0)) {
            return;
        }
        strength *= 1.0 + statPoints(accessor, holder, STRENGTH_STAT, dealt) / 100.0;
        if (!(strength > 0.0)) {
            return;
        }
        String[] running = RUNNING.get();
        String before = running[0];
        running[0] = def.key();
        boolean did;
        try {
            did = ProcActions.run(proc, moment.about(target), strength, context);
        } finally {
            running[0] = before;
        }
        if (did) {
            RAN.get()[0]++; // a refused proc did nothing, so it is no run a caller counts (ranCount)
        }
        if (moment.trigger() == ProcTrigger.HAND_USE && did) {
            HandUses.ran(proc.use());
        }
        if (crouchState != null) {
            // Ran (or was refused) in this crouch: a refusal is told once, not on every pass of a held crouch.
            crouchState.crouchFired.put(def.key(), crouchState.crouchSince);
        }
        if (!did) {
            return; // an action was refused (a recall with no mark): nothing was done, so no wait is stamped
        }
        if (cooldown != null && cooldown.seconds() != null) {
            double seconds = evaluate(cooldown.seconds(), context);
            ProcCooldowns.stamp(holderId, def.key(), perTarget ? target : null, nanos, seconds,
                    statPoints(accessor, holder, COOLDOWN_CUT_STAT, dealt),
                    CeilingTags.ceilingOf(COOLDOWN_CUT_STAT, FALLBACK_COOLDOWN_CUT_MAX));
        }
        if (gameWait) {
            double hours = evaluate(cooldown.gameHours(), context);
            ProcCooldowns.stampGame(holderId, def.key(), perTarget ? target : null, clockWorld, gameMillis, hours,
                    statPoints(accessor, holder, COOLDOWN_CUT_STAT, dealt),
                    CeilingTags.ceilingOf(COOLDOWN_CUT_STAT, FALLBACK_COOLDOWN_CUT_MAX));
        }
    }

    /**
     * Give back the wait the proc {@code procId} stamped for the player {@code holder} (the proc's own, not a
     * per-target one): for a step the proc ran whose refusal came only after the wait was stamped (a cast that found no
     * ground, a stand that lost its footing in the world task). Never extends a wait; nothing for a proc with none.
     */
    public static void refundWait(@Nonnull UUID holder, @Nonnull String procId) {
        ProcCooldowns.unstamp(holder, procId.toLowerCase(Locale.ROOT));
    }

    /** The id (lower-cased) of the proc whose actions run on this thread now, or null. */
    @Nullable
    static String runningProc() {
        return RUNNING.get()[0];
    }

    /** The world whose game clock a wait in {@code store} is kept on, by name; null when it cannot be read. */
    @Nullable
    static String clockWorld(@Nonnull Store<EntityStore> store) {
        try {
            World world = store.getExternalData().getWorld();
            return world == null ? null : world.getName();
        } catch (Throwable t) {
            return null;
        }
    }

    /** {@code store}'s world's game clock, in milliseconds; null when it has none to read. */
    @Nullable
    static Long gameMillis(@Nonnull Store<EntityStore> store) {
        try {
            WorldTimeResource time = store.getResource(WorldTimeResource.getResourceType());
            Instant game = time == null ? null : time.getGameTime();
            return game == null ? null : game.toEpochMilli();
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Does the moment's hit pass the proc's {@code Hit} group and {@code Like}, read as the hit's attacker dealt it?
     * {@code OverTime} is false unless written. A proc that asks either of a moment that carries no hit never runs.
     */
    private static boolean hitPasses(@Nonnull ProcAsset proc, @Nonnull ProcMoment moment,
            @Nonnull ComponentAccessor<EntityStore> accessor) {
        ConditionalStatAsset.Hit hit = proc.hit();
        Damage damage = moment.damage();
        if (damage == null || !moment.trigger().struck()) {
            return proc.like() == null && (hit == null || hit.isEmpty());
        }
        // A coming hit (a burn tick that would kill as well as a blow) asks OverTime only when it is written.
        Boolean overTimeWanted = hit == null ? null : hit.overTime();
        if ((overTimeWanted != null || !moment.trigger().incoming())
                && Boolean.TRUE.equals(overTimeWanted) != HitReads.isOverTime(damage)) {
            return false;
        }
        // A hit the holder took from themselves (their own blast) names no attacker on the moment: it is theirs.
        Ref<EntityStore> attacker = moment.trigger().taken() && moment.target() == null && ownHit(moment)
                ? moment.holder() : moment.attacker();
        Ref<EntityStore> struck = moment.trigger().taken() ? moment.holder() : moment.target();
        if (hit != null && !hit.isEmpty()) {
            boolean attributed = attacker != null && attacker.isValid();
            // A hit no entity dealt (a fall, a burn) meets only a group asking what such a hit answers (its cause,
            // its fall's height).
            if (attributed ? !HitReads.meets(accessor, attacker, struck, damage, hit)
                    : !HitReads.meetsWithoutAttacker(accessor, struck, damage, hit)) {
                return false;
            }
        }
        String like = proc.like();
        if (like != null) {
            if (attacker == null || !attacker.isValid()) {
                return false;
            }
            DamageCause cause = DamageCause.getAssetMap().getAsset(damage.getDamageCauseIndex());
            return TypedDamageBonuses.countsOn(accessor, attacker, damage, cause == null ? null : cause.getId(), like);
        }
        return true;
    }

    /**
     * Does the move behind the moment pass the proc's {@code Ability} group? A cast reads the root its chain started
     * from and the ability its consumer named; a hit reads the root of the attacker's chain that dealt it
     * ({@link ChainRoots}), the ability a consumer names for it and the one whose readied hit it spent
     * ({@link ProcAbilities}). A proc that asks it of a moment that names no move never runs.
     */
    private static boolean movePasses(@Nonnull ProcAsset proc, @Nonnull ProcMoment moment,
            @Nonnull ComponentAccessor<EntityStore> accessor) {
        ProcAsset.Ability ability = proc.ability();
        if (ability == null) {
            return true;
        }
        ProcTrigger trigger = moment.trigger();
        if (trigger == ProcTrigger.CAST) {
            return ability.matches(moment.root(), moment.ability());
        }
        Damage damage = moment.damage();
        if (!trigger.struck() || damage == null) {
            return false;
        }
        Ref<EntityStore> attacker = moment.attacker();
        String root = ability.roots().isEmpty() ? null : ChainRoots.rootOf(attacker, damage);
        boolean byName = !ability.names().isEmpty();
        String named = byName ? ProcAbilities.hitAbility(accessor, attacker, damage) : null;
        String spent = byName ? ProcAbilities.spentAbility(accessor, attacker, damage) : null;
        if (!ability.skipKinds().isEmpty()) {
            String kind = ProcAbilities.hitKind(accessor, attacker, damage);
            if (kind != null && ability.skipKinds().stream().anyMatch(k -> k.equalsIgnoreCase(kind))) {
                return false;
            }
        }
        return ability.matches(root, named, spent);
    }

    /**
     * Does a coming hit pass the proc's {@code LeavesUnder} (it would drop the one it lands on from above that share of
     * their health to it or under; 0: it would kill them) and, on an ally's, its {@code AllyRadius}? On an ItemWore,
     * {@code LeavesUnder} asks whether this wear took the piece from above that share of its durability to it or under
     * ({@link ItemCares#fellUnder}), so it answers once per crossing. Every other moment passes; a proc asking
     * {@code LeavesUnder} of any other moment never runs.
     */
    private static boolean comingPasses(@Nonnull ProcAsset proc, @Nonnull ProcMoment moment,
            @Nonnull ComponentAccessor<EntityStore> accessor) {
        ProcTrigger trigger = moment.trigger();
        Double under = proc.leavesUnder();
        if (!trigger.incoming()) {
            // On an ItemWore it reads the piece's durability share: this wear took it from above to it or under.
            return under == null || (trigger == ProcTrigger.ITEM_WORE && ItemCares.fellUnder(under));
        }
        Ref<EntityStore> struck = moment.struck();
        Damage damage = moment.damage();
        if (struck == null || !struck.isValid() || damage == null || damage.isCancelled()) {
            return false;
        }
        if (trigger == ProcTrigger.ALLY_HIT_INCOMING) {
            if (!allyKindPasses(proc.allyKinds(), accessor, moment.holder(), struck)) {
                return false;
            }
            Vector3d holderAt = Nearby.positionOf(accessor, moment.holder());
            Vector3d allyAt = Nearby.positionOf(accessor, struck);
            double reach = proc.allyRadius();
            if (holderAt == null || allyAt == null || holderAt.distanceSquared(allyAt) > reach * reach) {
                return false;
            }
        }
        if (under == null) {
            return true;
        }
        EntityStatMap stats = accessor.getComponent(struck, EntityStatMap.getComponentType());
        EntityStatValue health = stats == null ? null : stats.get(DefaultEntityStatTypes.getHealth());
        return health != null && dropsUnder(health.get(), health.getMin(), health.getMax(), damage.getAmount(), under);
    }

    /**
     * Is the one an AllyHitIncoming is about of a kind the proc's {@code Ally} group counts: a player while it counts
     * players, a creature acting for the holder while it counts the owned, any tamed creature while it counts the
     * tamed?
     */
    private static boolean allyKindPasses(@Nonnull ProcAsset.AllyKinds kinds,
            @Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull Ref<EntityStore> struck) {
        if (accessor.getComponent(struck, PlayerRef.getComponentType()) != null) {
            return kinds.players();
        }
        if (kinds.tamed() && Nearby.isTamed(accessor, struck)) {
            return true;
        }
        if (kinds.friends() && Allies.actsForFriend(accessor, holder, struck, Allies.pvpOn(accessor))) {
            return true; // the one friendly-creature rule: the holder's own or an ally's
        }
        return kinds.owned() && CreatureOwners.ownedBy(accessor, struck, holder);
    }

    /**
     * Would a hit of {@code hit} (rounded to whole points, as the engine lands it) drop health at {@code current},
     * between {@code min} and {@code max}, from above {@code percent} of the maximum to it or under? A percent of 0 or
     * less asks whether it would kill (health at its minimum or under). Pure.
     */
    static boolean dropsUnder(double current, double min, double max, double hit, double percent) {
        double after = current - Math.round(hit);
        if (!(percent > 0.0)) {
            return current > min && after <= min;
        }
        double line = Math.max(min, max * percent / 100.0);
        return current > line && after <= line;
    }

    /**
     * Does a block pass the proc's {@code WouldBreakGuard}: its stamina cost more than the holder has left (the
     * guard's own drain would take it under nothing, which breaks it), or not? Every other moment passes; a proc
     * asking it of a moment that is no block never runs.
     */
    private static boolean blockPasses(@Nonnull ProcAsset proc, @Nonnull ProcMoment moment,
            @Nonnull ComponentAccessor<EntityStore> accessor) {
        Boolean wanted = proc.wouldBreakGuard();
        if (wanted == null) {
            return true;
        }
        if (moment.trigger() != ProcTrigger.BLOCKED) {
            return false;
        }
        EntityStatMap stats = accessor.getComponent(moment.holder(), EntityStatMap.getComponentType());
        EntityStatValue stamina = stats == null ? null : stats.get(DefaultEntityStatTypes.getStamina());
        return stamina != null && breaksGuard(stamina.get(), moment.cost()) == wanted;
    }

    /** Would a block costing {@code cost} stamina, with {@code stamina} left, break the guard? Pure. */
    static boolean breaksGuard(double stamina, double cost) {
        return cost > 0.0 && stamina - cost < 0.0;
    }

    /**
     * Does a ThrownLanding pass the proc's {@code Thrown} group: the creature that landed (the moment's target) in
     * water or not, on another creature or not, read where it lands? Every other moment passes; a proc asking it of
     * another moment never runs.
     */
    private static boolean thrownPasses(@Nonnull ProcAsset proc, @Nonnull ProcMoment moment,
            @Nonnull ComponentAccessor<EntityStore> accessor) {
        ProcAsset.Thrown thrown = proc.thrown();
        if (thrown == null) {
            return true;
        }
        if (moment.trigger() == ProcTrigger.PROJECTILE_MISS) {
            // A missed projectile came down on no creature; in water or not is read where it landed.
            ProjectileMisses.Answer answer = ProjectileMisses.answer();
            if (answer == null || Boolean.TRUE.equals(thrown.onCreature())) {
                return false;
            }
            return thrown.inWater() == null || thrown.inWater() == answer.inWater();
        }
        Ref<EntityStore> landed = moment.target();
        if ((moment.trigger() != ProcTrigger.THROWN_LANDING && moment.trigger() != ProcTrigger.THROWN_IMPACT)
                || landed == null || !landed.isValid()) {
            return false;
        }
        if (thrown.inWater() != null && thrown.inWater() != ThrownLandings.inWater(accessor, landed)) {
            return false;
        }
        if (thrown.onCreature() == null) {
            return true;
        }
        // An impact says what it struck as it is answered; a landing reads who stands where it came down.
        Boolean impact = moment.trigger() == ProcTrigger.THROWN_IMPACT ? ThrownLandings.impactOnCreature() : null;
        return thrown.onCreature() == (impact != null ? impact
                : ThrownLandings.onCreature(accessor, moment.holder(), landed));
    }

    /**
     * Does a hit the holder took pass the proc's {@code OwnHit}: one they dealt themselves (their own blast or fire), or
     * one another dealt? Every proc that asks nothing passes; one asking it of a moment carrying no hit taken never runs.
     */
    private static boolean ownPasses(@Nonnull ProcAsset proc, @Nonnull ProcMoment moment) {
        Boolean wanted = proc.ownHit();
        if (wanted == null) {
            return true;
        }
        return moment.trigger().taken() && moment.damage() != null && ownHit(moment) == wanted;
    }

    /** Is the moment's hit one the holder dealt themselves (its source is the holder)? */
    static boolean ownHit(@Nonnull ProcMoment moment) {
        Damage damage = moment.damage();
        return damage != null && damage.getSource() instanceof Damage.EntitySource source
                && Nearby.same(source.getRef(), moment.holder());
    }

    /**
     * Does a ProjectileMiss pass the proc's {@code Projectiles}: the projectile it is about one of those named? Every
     * other moment passes; a proc naming projectiles on another moment never runs.
     */
    private static boolean projectilePasses(@Nonnull ProcAsset proc, @Nonnull ProcMoment moment) {
        List<String> wanted = proc.projectiles();
        if (wanted.isEmpty()) {
            return true;
        }
        return moment.trigger() == ProcTrigger.PROJECTILE_MISS && ProcAsset.namesId(wanted, moment.projectile());
    }

    /**
     * Does an AnimalCare pass the proc's {@code Care}: the care it is one of those named? Every other moment passes; a
     * proc naming cares on another moment never runs.
     */
    private static boolean carePasses(@Nonnull ProcAsset proc, @Nonnull ProcMoment moment) {
        if (proc.care().isEmpty()) {
            return true;
        }
        return moment.trigger() == ProcTrigger.ANIMAL_CARE && proc.caresFor(moment.care());
    }

    /**
     * Does an effect moment's effect pass the proc's {@code Effect} group (on the same side, named by id or family)?
     * Every other moment passes. An effect proc naming no effect never runs.
     */
    private static boolean effectPasses(@Nonnull ProcAsset proc, @Nonnull ProcMoment moment) {
        if (!moment.trigger().aboutEffect()) {
            return true;
        }
        ProcAsset.Effect wanted = proc.effect();
        ProcMoment.EffectSeen seen = moment.effect();
        if (wanted == null || seen == null || wanted.onFoe() != seen.onFoe()) {
            return false;
        }
        return EffectWatch.matches(wanted, seen.id(), EntityEffect.getAssetMap().getIndex(seen.id()));
    }

    /** The nearest foe within the proc's {@code Seek} radius that meets its Target conditions and is off its wait. */
    @Nullable
    private static Ref<EntityStore> seekTarget(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull ProcAsset proc, @Nonnull UUID holderId, @Nonnull String key,
            boolean perTarget, @Nonnull Instant now, long nanos) {
        ProcAsset.Seek seek = proc.seek();
        if (seek == null) {
            return null;
        }
        for (Ref<EntityStore> foe : Nearby.foesWithin(accessor, holder, seek.radius(), proc.targetConditions(), now,
                SEEK_LIMIT)) {
            if (!perTarget || ProcCooldowns.ready(holderId, key, foe, nanos)) {
                return foe;
            }
        }
        return null;
    }

    /** Does the proc's chance come up? Always with no {@code Chance}; never at 0 or less. */
    private static boolean rolls(@Nonnull ProcAsset proc, @Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull FactorContext context, @Nullable Damage dealt) {
        if (proc.chance() == null) {
            return true;
        }
        double chance = evaluate(proc.chance(), context);
        if (!(chance > 0.0)) {
            return false;
        }
        chance += statPoints(accessor, holder, CHANCE_STAT, dealt);
        return chance >= 100.0 || ThreadLocalRandom.current().nextDouble() * 100.0 < chance;
    }

    // ==================== The holder pass ====================

    /**
     * The holder pass, every tick for every living player: the moves waiting for their proof and a guard going up
     * ({@link MoveProofs}), the creatures they threw into the air ({@link ThrownLandings}) and the attack delays waiting
     * for a creature to be free ({@link AttackDelays}) each tick; then, a few times a second
     * ({@value #PASS_EVERY_NANOS} ns), the counters' sweep and decay, the held effects, the foes they run into
     * ({@link Bumps}), and the crouch a {@code CrouchStill} proc answers (its amount the seconds held). The effect
     * moments are zc-effects' one landing
     * watch's ({@link EffectWatch}). World thread; never throws.
     */
    static void holderPass(@Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder) {
        try {
            long nanos = System.nanoTime();
            MoveProofs.check(store, commandBuffer, holder, nanos);
            GuardBreaks.check(store, commandBuffer, holder, nanos);
            ThrownLandings.check(store, commandBuffer, holder, nanos);
            AttackDelays.check(commandBuffer, holder, nanos);
            AnimalCares.check(store, commandBuffer, holder, nanos);
            AnimalPaces.check(store, holder, nanos);
            PassState state = PASSES.computeIfAbsent(holder, r -> new PassState());
            if (nanos < state.nextNanos) {
                return;
            }
            state.nextNanos = nanos + PASS_EVERY_NANOS;
            ProcMoment self = new ProcMoment(ProcTrigger.CROUCH_STILL, store, commandBuffer, holder, null, null, 0.0,
                    null);
            FactorContext context = context(self, null);
            Counters.pass(commandBuffer, holder, context, nanos);
            HeldEffects.pass(commandBuffer, holder, context, ConditionalStats.now(store), nanos);
            Lights.sweep(commandBuffer, holder, nanos);
            Senses.tick(store, commandBuffer, holder, context, nanos);
            Bumps.check(store, commandBuffer, holder, nanos);
            if (!listens(ProcTrigger.CROUCH_STILL)) {
                state.crouchSince = -1L;
                return;
            }
            if (!crouchedStill(commandBuffer, holder)) {
                state.crouchSince = -1L;
                return;
            }
            if (state.crouchSince < 0L) {
                state.crouchSince = nanos;
            }
            // The crouch is about the water cell at the holder's feet, when they stand in water: its spot.
            Vector3d feet = Nearby.positionOf(commandBuffer, holder);
            Vector3i water = feet != null && ProjectileMisses.inWater(store, feet)
                    ? new Vector3i((int) Math.floor(feet.x), (int) Math.floor(feet.y + 0.05), (int) Math.floor(feet.z))
                    : null;
            fire(ProcMoment.about(ProcTrigger.CROUCH_STILL, store, commandBuffer, holder,
                    (nanos - state.crouchSince) / 1_000_000_000.0, null, null, water));
        } catch (Throwable t) {
            failed("a holder pass", t);
        }
    }

    /** Is the player crouched and standing still (their client's horizontal speed under a walk)? */
    static boolean crouchedStill(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref) {
        if (!ZigCrouchingCondition.crouching(accessor, ref)) {
            return false;
        }
        Velocity velocity = accessor.getComponent(ref, Velocity.getComponentType());
        Vector3d v = velocity == null ? null : velocity.getClientVelocity();
        return v == null || Math.sqrt(v.x * v.x + v.z * v.z) < ZigMovingCondition.DEFAULT_MIN_SPEED;
    }

    /** Forget everything kept about {@code ref} (it left its store): as a holder and as a target. */
    static void forget(@Nonnull Ref<EntityStore> ref) {
        PASSES.remove(ref);
        Counters.forget(ref);
        Counters.targetGone(ref);
        ProcCooldowns.forgetTarget(ref);
        MoveProofs.forget(ref);
        ChainRoots.forget(ref);
        HeldEffects.forget(ref);
        Senses.forget(ref);
        Lights.forget(ref);
        GuardBreaks.forget(ref);
        ThrownLandings.forget(ref);
        ProjectileMisses.forget(ref);
        AttackDelays.forget(ref);
        Bumps.forget(ref);
        ProcSystems.MoveEdges.forget(ref);
        WokeSystem.forget(ref);
        CreatureLeads.forget(ref);
        CARES.remove(ref);
        AnimalCares.forget(ref);
        AnimalPaces.forget(ref);
    }

    // ==================== The reads every part shares ====================

    /** The factor context a proc's gates and numbers are read in: the holder as subject, about {@code target}. */
    @Nonnull
    static FactorContext context(@Nonnull ProcMoment moment, @Nullable Ref<EntityStore> target) {
        World world = null;
        try {
            world = moment.store().getExternalData().getWorld();
        } catch (Throwable ignored) {
            // A store with no world (a test): read without one.
        }
        return FactorContext.builder().store(moment.store()).subject(moment.holder()).world(world).target(target)
                .blockId(moment.blockId()).blockPos(moment.spot()).build();
    }

    /** Does {@code live} pass for the context's player? Null (nothing to ask) passes. */
    static boolean gatePasses(@Nullable GateSpec live, @Nonnull FactorContext context) {
        return live == null || StoreGates.passes(live, GateQuery.builder().context(context).local(FACTORS).build());
    }

    /** A formula's value in {@code context}; 0 when it is not a number. Never throws. */
    static double evaluate(@Nonnull FactorFormula formula, @Nonnull FactorContext context) {
        try {
            double value = formula.evaluate(FACTORS, context);
            return Double.isFinite(value) ? value : 0.0;
        } catch (Throwable t) {
            return 0.0;
        }
    }

    /**
     * A stat's reading off its maximum, where gear, effects and picks raise it (a retired id's one successor,
     * {@code StatIndexCache.resolveCurrent}); 0 when it is not there. A stat its owner mirrors from a record
     * ({@link MirroredStats}: a level, a track's mirror) reads that record instead, so a held effect's "stat above 0"
     * on one asks the real value and no gear line on it counts.
     */
    static double statPoints(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull String statId) {
        try {
            MirroredStats.Claim mirrored = MirroredStats.claimOf(statId);
            if (mirrored != null) {
                Double real = MirroredStats.readAt(mirrored, ref, statId);
                return real == null || !Double.isFinite(real) ? 0.0 : real;
            }
            int index = StatIndexCache.resolveCurrent(statId);
            if (index == StatIndexCache.UNRESOLVED) {
                return 0.0;
            }
            EntityStatMap stats = accessor.getComponent(ref, EntityStatMap.getComponentType());
            EntityStatValue value = stats == null ? null : stats.get(index);
            double max = value == null ? 0.0 : value.getMax();
            return Double.isFinite(max) ? max : 0.0;
        } catch (Throwable t) {
            return 0.0;
        }
    }

    /**
     * {@link #statPoints(ComponentAccessor, Ref, String)} on a moment: on a hit {@code ref} dealt ({@code dealt}, else
     * null), with its bound grants on the stat that are off but hold on that hit ({@code BoundGrants.hitPoints}, R945).
     */
    static double statPoints(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull String statId, @Nullable Damage dealt) {
        double points = statPoints(accessor, ref, statId);
        return dealt == null ? points : points + BoundGrants.hitPoints(accessor, ref, statId, dealt);
    }

    /** Name a failure once at WARN, then at FINE. */
    static void failed(@Nonnull String what, @Nonnull Throwable t) {
        if (FAILURE_WARNED.compareAndSet(false, true)) {
            SafeLog.warn("[proc] " + what + " failed (named once): " + t);
        } else {
            SafeLog.fine("[proc] " + what + " failed: " + t.getMessage());
        }
    }
}
