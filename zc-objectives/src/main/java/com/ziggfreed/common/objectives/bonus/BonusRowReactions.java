package com.ziggfreed.common.objectives.bonus;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.ecs.InteractivelyPickupItemEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.command.CommandRunner;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorRegistry;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.i18n.NativeNames;
import com.ziggfreed.common.instance.claims.SpoilsChests;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.loot.FactorSnapshot;
import com.ziggfreed.common.loot.LootCues;
import com.ziggfreed.common.loot.reward.ChestSite;
import com.ziggfreed.common.loot.reward.LootRewardKinds;
import com.ziggfreed.common.loot.trigger.BonusChance;
import com.ziggfreed.common.loot.trigger.BonusMoment;
import com.ziggfreed.common.loot.trigger.BonusPasses;
import com.ziggfreed.common.loot.trigger.BonusRow;
import com.ziggfreed.common.loot.trigger.BonusRowAsset;
import com.ziggfreed.common.loot.trigger.BonusRowConfig;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.match.NamePattern;
import com.ziggfreed.common.objectives.producer.BlockBreakPayload;
import com.ziggfreed.common.objectives.producer.HarvestedBlock;
import com.ziggfreed.common.objectives.producer.MobKillPayload;
import com.ziggfreed.common.objectives.producer.PickupPayload;
import com.ziggfreed.common.objectives.producer.WorkStationPayload;
import com.ziggfreed.common.objectives.producer.ZigBlockBreakProducer;
import com.ziggfreed.common.objectives.producer.ZigMobKillProducer;
import com.ziggfreed.common.objectives.producer.ZigPickupProducer;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.progress.runtime.Moment;
import com.ziggfreed.common.progress.runtime.MomentListener;
import com.ziggfreed.common.progress.runtime.MomentPayload;
import com.ziggfreed.common.stats.condition.ConditionalStats;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.subject.PlayerRefSubjectHandle;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.proc.Procs;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.MomentPoint;
import com.ziggfreed.common.world.gather.BreakItems;
import com.ziggfreed.common.world.gather.ShapeDrops;
import com.ziggfreed.common.world.gather.GatherStatSources;
import com.ziggfreed.common.world.gather.GatherYields;
import com.ziggfreed.common.world.gather.ShapedBreaks;

/**
 * The library's bonus rows on every produced break, hand harvest, kill and piece of station work: a
 * {@link MomentListener} that reads only the library's own table ({@link BonusRowConfig}), never a consumer's.
 *
 * <p>No gate beyond the row's own: the producers already skip what the player placed and credit a
 * kill to a player only. Each group's row covering the target pays ({@link BonusRowConfig#answers}), so
 * a mod's rows in a group of their own pay beside every other group's. A row with no {@code Chance}
 * always fires; its odds are its rolls'. A break's and a hand harvest's row adds the player's gathering
 * yield ({@link GatherYields}) to a {@code Chance} it writes, and a kill's the killer's kill yield
 * ({@link KillYields}), unless it sets {@code AddsYield} false, so yield raises a find's odds and never
 * rolls a second time. The pass pays through the moment's own quest subject (the runtime's, so a
 * consumer's notification preferences reach a cue toast), or a subject over the player reference when
 * the runtime has none. A harvest's pass waits for one world task past the engine's own give and
 * re-reads the event there. A break's row is asked with the block in its question
 * ({@code FactorContext.blockId}), a harvest's with the stack, a kill's with the victim, a station's with the worker
 * alone. Station work takes no yield, and what it finds goes to the worker.
 *
 * <p>A kill's and a break's pass carries a {@link ChestSite} ({@code BonusMoment.libraryCarries}): a
 * {@code Reward_Chest} reward it rolls stands that reward chest where the corpse lay or the block was, for the
 * player the moment credited alone ({@link SpoilsChests#stand}, under a fresh key), and the chest holds what its
 * own file's {@code Contents} rolls for them. Collected, never handed over (M428). A break's pass carries what the
 * block breaks into ({@link BreakItems}), so a {@code Moment_Item} reward hands over another of it, as a harvest's
 * hands over another of the harvested stack.
 *
 * <p>A pass that handed something over ({@code BonusPasses.Outcome.handedOver}: a pass that only moved a counter did
 * not) is announced by the one lucky find note ({@link BonusFindNotes}, R915), under the row's own {@code FindKey}
 * headline where it writes one, unless a roll's {@code Cue} already announced it or its find is a reward chest, which stands for itself.
 */
public final class BonusRowReactions implements MomentListener {

    /** The one instance; it holds no state. */
    public static final BonusRowReactions INSTANCE = new BonusRowReactions();

    /** What every pass this listener runs is labelled with, before the row's id. */
    public static final String SOURCE_PREFIX = "bonusrow:";

    /** A library row with no Chance always fires: the odds are its rolls'. */
    static final double UNWRITTEN_CHANCE = 1.0;

    /** The vocabulary a row reads before the wiring root installs the loot one: contributed ids only. */
    private static final FactorRegistry CONTRIBUTIONS_ONLY = new FactorRegistry("bonus-rows");

    private BonusRowReactions() {
    }

    @Override
    public void react(@Nonnull Moment moment) {
        List<BonusRow> rows = rowsFor(moment);
        if (rows.isEmpty()) {
            return;
        }
        pass(moment, rows);
    }

    /**
     * Roll {@code moment}'s rows again, {@code times} more times, each through its own {@code Requires} and chance: a
     * proc's {@code RerollBonus} (zc-track's {@code BonusRerolls}, filled at setup with this). Only rows of
     * {@code groups} when it names any (any case). A moment no row answers rolls nothing. World thread, inside the
     * moment's own dispatch.
     */
    public static void rollAgain(@Nonnull Moment moment, @Nonnull List<String> groups, int times) {
        List<BonusRow> rows = rowsFor(moment);
        if (!groups.isEmpty()) {
            List<BonusRow> kept = new ArrayList<>(rows.size());
            for (BonusRow row : rows) {
                for (String group : groups) {
                    if (group.equalsIgnoreCase(row.group())) {
                        kept.add(row);
                        break;
                    }
                }
            }
            rows = kept;
        }
        if (rows.isEmpty()) {
            return;
        }
        for (int i = 0; i < times; i++) {
            pass(moment, rows);
        }
    }

    /** One pass over {@code rows} (every row answering the moment, the first row's kind deciding the moment's). */
    private static void pass(@Nonnull Moment moment, @Nonnull List<BonusRow> rows) {
        BonusMoment kind = rows.get(0).moment();
        try {
            switch (kind) {
                case BREAK_BLOCK -> onBreak(moment, rows, moment.payload(BlockBreakPayload.class));
                case KILL_MOB -> onKill(moment, rows, moment.payload(MobKillPayload.class));
                case PICKUP_ITEM -> onPickup(moment, rows, moment.payload(PickupPayload.class));
                case WORK_STATION -> onWork(moment, rows);
            }
        } catch (Throwable t) {
            SafeLog.warn("Bonus rows for '" + moment.target() + "' failed: " + t.getMessage());
        }
    }

    // ==================== the decision, read before any world handle ====================

    /** The bonus moment a produced kind is, or null for a kind no bonus row answers to. */
    @Nullable
    static BonusMoment momentFor(@Nonnull String kindId) {
        return switch (kindId) {
            case ZigBlockBreakProducer.KIND -> BonusMoment.BREAK_BLOCK;
            case ZigMobKillProducer.KIND -> BonusMoment.KILL_MOB;
            case ZigPickupProducer.KIND -> BonusMoment.PICKUP_ITEM;
            case WorkStationPayload.KIND -> BonusMoment.WORK_STATION;
            default -> null;
        };
    }

    /** The producer's own record a moment must carry before this listener pays it. */
    @Nonnull
    static Class<? extends MomentPayload> payloadOf(@Nonnull BonusMoment moment) {
        return switch (moment) {
            case BREAK_BLOCK -> BlockBreakPayload.class;
            case KILL_MOB -> MobKillPayload.class;
            case PICKUP_ITEM -> PickupPayload.class;
            case WORK_STATION -> WorkStationPayload.class;
        };
    }

    /**
     * The rows this moment pays, one per group, the shared group's first: none for a kind no bonus moment answers
     * to, a moment fired without its producer's own record, or no row covering the target; a group whose answer is
     * a hole pays nothing. Reads no world handle.
     */
    @Nonnull
    static List<BonusRow> rowsFor(@Nonnull Moment moment) {
        BonusMoment kind = momentFor(moment.kindId());
        if (kind == null || moment.payload(payloadOf(kind)) == null) {
            return List.of();
        }
        List<BonusRow> answers = BonusRowConfig.getInstance().answers(kind, moment.target());
        if (answers.isEmpty()) {
            return List.of();
        }
        List<BonusRow> paying = new ArrayList<>(answers.size());
        for (BonusRow row : answers) {
            if (!row.handsNothingOver()) {
                paying.add(row);
            }
        }
        return paying;
    }

    /** The first row this moment pays ({@link #rowsFor}), or null when it pays none. Reads no world handle. */
    @Nullable
    static BonusRow rowFor(@Nonnull Moment moment) {
        List<BonusRow> rows = rowsFor(moment);
        return rows.isEmpty() ? null : rows.get(0);
    }

    // ==================== the four moments ====================

    private static void onBreak(@Nonnull Moment moment, @Nonnull List<BonusRow> rows,
            @Nonnull BlockBreakPayload payload) {
        CommandBuffer<EntityStore> buffer = moment.commandBuffer();
        // A further block a gather shape breaks for the player rolls only where that shape lets its blocks roll.
        if (buffer == null || !ShapedBreaks.rowsAllowed()) {
            return;
        }
        Store<EntityStore> store = moment.store();
        BreakBlockEvent event = payload.event();
        Vector3i block = event.getTargetBlock();
        // The block's place rides the question, so a reading about its surroundings (its tree) can look there.
        FactorContext about = context(store, moment.ref(), null, null, moment.target()).toBuilder().blockPos(block)
                .world(worldOf(store)).build();
        double yield = GatherYields.percentFor(store, moment.ref(), GatherStatSources.On.BREAK, moment.target());
        // What the block breaks into, the stack a Moment_Item hands another of; null for a drop list alone.
        ItemStack broken = BreakItems.of(event.getItemInHand(), event.getBlockType());
        // A drop shape's own break may send its finds straight to the bag (zc-world's ShapeDrops).
        Player bagger = ShapeDrops.findsToBag() ? store.getComponent(moment.ref(), Player.getComponentType()) : null;
        Subject subject = null;
        for (BonusRow row : rows) {
            if (!holderHolds(row, store, moment.ref(), block)
                    || !fires(row, about, row.addsYield() ? yield : 0.0)) {
                continue;
            }
            if (subject == null) {
                subject = subjectOf(moment);
            }
            String sourceId = SOURCE_PREFIX + row.sourceId();
            ChestSite chests = new ChestSite();
            BonusPasses.Outcome pass = BonusPasses.run(bagger != null ? BonusPasses.atHarvester(moment.ref(), bagger)
                            : BonusPasses.atBlock(store, buffer, block),
                    BonusRowConfig.getInstance().rolls().resolved(row), new FactorSnapshot(factors(), about),
                    ThreadLocalRandom.current()::nextDouble, broken, subject.withFacets(chests), CommandRunner.CONSOLE,
                    placeholders(subject, "block", moment.target()), sourceId, SafeLog::warn);
            LootCues.presentAll(pass.result().getCues(), subject, sourceId);
            standChest(chests, store, moment.ref(), new Vector3d(block.x + 0.5, block.y, block.z + 0.5),
                    NativeNames.targetNameMsg(moment.target()), "block=" + moment.target(), sourceId);
            announce(store, moment.ref(), row, pass, chests);
            finds(store, buffer, moment.ref(), pass, block);
        }
    }

    /** Tell the procs each cue a paid roll of {@code pass} carried (a relic find): BonusFind moments, at {@code spot}. */
    private static void finds(@Nonnull Store<EntityStore> store, @Nullable CommandBuffer<EntityStore> buffer,
            @Nullable Ref<EntityStore> player, @Nonnull BonusPasses.Outcome pass, @Nullable Vector3i spot) {
        if (player == null || !player.isValid()) {
            return;
        }
        try {
            for (String cue : pass.result().getCues()) {
                if (cue != null && !cue.isBlank()) {
                    Procs.bonusFind(store, buffer, player, cue, spot);
                }
            }
        } catch (Throwable t) {
            SafeLog.warn("A bonus find's procs failed: " + t.getMessage());
        }
    }

    private static void onKill(@Nonnull Moment moment, @Nonnull List<BonusRow> rows,
            @Nonnull MobKillPayload payload) {
        CommandBuffer<EntityStore> buffer = moment.commandBuffer();
        if (buffer == null) {
            return;
        }
        Store<EntityStore> store = moment.store();
        Ref<EntityStore> victim = payload.victimRef();
        FactorContext about = context(store, moment.ref(), victim, null, null);
        double yield = KillYields.percentFor(store, moment.ref());
        Subject subject = null;
        Vector3d corpse = null;
        for (BonusRow row : rows) {
            if (!holderHolds(row, store, moment.ref(), null) || !fires(row, about, row.addsYield() ? yield : 0.0)) {
                continue;
            }
            if (subject == null) {
                subject = subjectOf(moment);
                // Where the corpse lies, read before the first pass hands anything over.
                corpse = positionOf(store, victim);
            }
            String sourceId = SOURCE_PREFIX + row.sourceId();
            ChestSite chests = new ChestSite();
            BonusPasses.Outcome pass = BonusPasses.run(BonusPasses.atCorpse(store, buffer, victim),
                    BonusRowConfig.getInstance().rolls().resolved(row), new FactorSnapshot(factors(), about),
                    ThreadLocalRandom.current()::nextDouble, null, subject.withFacets(chests), CommandRunner.CONSOLE,
                    killPlaceholders(subject, moment.target(), moment.qualifier()), sourceId, SafeLog::warn);
            LootCues.presentAll(pass.result().getCues(), subject, sourceId);
            if (corpse != null) {
                standChest(chests, store, moment.ref(), corpse, NativeNames.entityNameMsg(moment.target()),
                        "mob=" + moment.target(), sourceId);
            } else if (chests.first() != null) {
                SafeLog.warn("Bonus row '" + row.sourceId() + "' paid a reward chest, but the kill left no place to "
                        + "stand it, so none goes up");
            }
            announce(store, moment.ref(), row, pass, chests);
        }
    }

    // ==================== a reward chest the pass collected ====================

    /**
     * Stand the reward chest a kill's or a break's pass collected ({@code Reward_Chest}, the first file it named) at
     * {@code at}, credited to the player the moment credited alone, under a fresh key: zc-instance's
     * {@link SpoilsChests#stand}, which rolls the chest file's own contents for them and raises it at that Claim. A
     * second file the pass collected is left out, with a line. Nothing for a pass that collected none.
     */
    private static void standChest(@Nonnull ChestSite chests, @Nonnull Store<EntityStore> store,
            @Nullable Ref<EntityStore> player, @Nonnull Vector3d at, @Nonnull Message sourceName,
            @Nonnull String source, @Nonnull String sourceId) {
        String chest = chests.first();
        if (chest == null) {
            return;
        }
        try {
            if (chests.chests().size() > 1) {
                SafeLog.info("Bonus row '" + sourceId + "' collected " + chests.chests().size() + " reward chests in "
                        + "one pass; one pass stands one, so only '" + chest + "' goes up");
            }
            PlayerRef playerRef = player == null ? null : PlayerAccess.playerRef(store, player);
            UUID credited = playerRef == null ? null : playerRef.getUuid();
            World world = store.getExternalData().getWorld();
            if (credited == null || world == null) {
                SafeLog.warn("Bonus row '" + sourceId + "' paid the reward chest '" + chest + "', but no player or "
                        + "world could be read, so none goes up");
                return;
            }
            SpoilsChests.stand(SpoilsChests.Stand.of(chest, SpoilsChests.newKey(), world.getWorldConfig().getUuid(),
                    at, Set.of(credited), sourceName, source));
        } catch (Throwable t) {
            SafeLog.warn("Bonus row '" + sourceId + "' could not stand the reward chest '" + chest + "'", t);
        }
    }

    /** The world {@code store} belongs to, or null when it cannot be read (a test's store). */
    @Nullable
    private static World worldOf(@Nonnull Store<EntityStore> store) {
        try {
            return store.getExternalData().getWorld();
        } catch (Throwable t) {
            return null;
        }
    }

    /** Where {@code entity} stands, copied; null when it cannot be read. */
    @Nullable
    private static Vector3d positionOf(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> entity) {
        try {
            if (!entity.isValid()) {
                return null;
            }
            TransformComponent transform = store.getComponent(entity, TransformComponent.getComponentType());
            return transform == null ? null : new Vector3d(transform.getPosition());
        } catch (Throwable t) {
            return null;
        }
    }

    private static void onPickup(@Nonnull Moment moment, @Nonnull List<BonusRow> rows,
            @Nonnull PickupPayload payload) {
        Store<EntityStore> store = moment.store();
        Ref<EntityStore> ref = moment.ref();
        Subject subject = subjectOf(moment);
        String target = moment.target();
        InteractivelyPickupItemEvent event = payload.event();
        HarvestedBlock harvested = payload.harvested();
        BonusPasses.afterHarvest(store, () -> runPickup(store, ref, rows, event, subject, target, harvested));
    }

    /** The deferred harvest passes, on the world thread after the engine's own give. */
    private static void runPickup(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull List<BonusRow> rows, @Nonnull InteractivelyPickupItemEvent event, @Nonnull Subject subject,
            @Nonnull String target, @Nullable HarvestedBlock harvested) {
        try {
            ItemStack harvest = BonusPasses.harvestOf(event);
            if (harvest == null || !ref.isValid()) {
                return;
            }
            Player player = store.getComponent(ref, Player.getComponentType());
            if (player == null) {
                return;
            }
            Vector3i spot = harvested == null ? null : harvested.spot();
            // The harvested block's place rides the question too, so a reading about it (its field) can look there.
            FactorContext about = context(store, ref, null, harvest, null).toBuilder().blockPos(spot)
                    .world(worldOf(store)).build();
            double yield = GatherYields.percentFor(store, ref, GatherStatSources.On.HARVEST, target);
            for (BonusRow row : rows) {
                try {
                    if (!harvestedPasses(row, harvested) || !holderHolds(row, store, ref, spot)
                            || !fires(row, about, row.addsYield() ? yield : 0.0)) {
                        continue;
                    }
                    String sourceId = SOURCE_PREFIX + row.sourceId();
                    BonusPasses.Outcome pass = BonusPasses.run(BonusPasses.atHarvester(ref, player),
                            BonusRowConfig.getInstance().rolls().resolved(row), new FactorSnapshot(factors(), about),
                            ThreadLocalRandom.current()::nextDouble, harvest, subject, CommandRunner.CONSOLE,
                            placeholders(subject, "item", target), sourceId, SafeLog::warn);
                    LootCues.presentAll(pass.result().getCues(), subject, sourceId);
                    announce(store, ref, row, pass, null);
                    finds(store, null, ref, pass, spot);
                } catch (Throwable t) {
                    SafeLog.warn("Bonus row '" + row.sourceId() + "' harvest pass failed: " + t.getMessage());
                }
            }
        } catch (Throwable t) {
            SafeLog.warn("Bonus rows for the harvest of '" + target + "' failed: " + t.getMessage());
        }
    }

    /**
     * A finished piece of work at a station: the moment names a player and the station's id and nothing else (no block,
     * no stack, no victim), it takes no yield, and what a row finds goes to the worker as a harvest's does.
     */
    private static void onWork(@Nonnull Moment moment, @Nonnull List<BonusRow> rows) {
        Store<EntityStore> store = moment.store();
        Ref<EntityStore> ref = moment.ref();
        if (ref == null || !ref.isValid()) {
            return;
        }
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player == null) {
            return;
        }
        FactorContext about = context(store, ref, null, null, null).toBuilder().world(worldOf(store)).build();
        Subject subject = null;
        for (BonusRow row : rows) {
            if (!holderHolds(row, store, ref, null) || !fires(row, about, 0.0)) {
                continue;
            }
            if (subject == null) {
                subject = subjectOf(moment);
            }
            String sourceId = SOURCE_PREFIX + row.sourceId();
            BonusPasses.Outcome pass = BonusPasses.run(BonusPasses.atHarvester(ref, player),
                    BonusRowConfig.getInstance().rolls().resolved(row), new FactorSnapshot(factors(), about),
                    ThreadLocalRandom.current()::nextDouble, null, subject, CommandRunner.CONSOLE,
                    placeholders(subject, "station", moment.target()), sourceId, SafeLog::warn);
            LootCues.presentAll(pass.result().getCues(), subject, sourceId);
            announce(store, ref, row, pass, null);
            finds(store, moment.commandBuffer(), ref, pass, null);
        }
    }

    // ==================== shared by the four ====================

    /**
     * Whether {@code row}'s {@code Holder} conditions hold on the player, asked with the moment's block as the moment's
     * point (zc-core's {@code MomentPoint}, so a condition reading the moment's place reads that block). A row writing
     * none passes; a player who cannot be read fails a row that writes some.
     */
    private static boolean holderHolds(@Nonnull BonusRow row, @Nullable Store<EntityStore> store,
            @Nullable Ref<EntityStore> player, @Nullable Vector3i point) {
        Condition[] conditions = BonusRowConfig.getInstance().holderOf(row.sourceId());
        if (conditions.length == 0) {
            return true;
        }
        if (store == null || player == null || !player.isValid()) {
            return false;
        }
        return MomentPoint.holds(point,
                () -> Nearby.allHold(store, player, conditions, ConditionalStats.now(store)));
    }

    /**
     * Whether a harvest's block passes {@code row}'s {@code Harvested} filter: its block, its state, how long it sat
     * full. A row writing none passes; a harvest that names no block fails a row that writes one.
     */
    static boolean harvestedPasses(@Nonnull BonusRow row, @Nullable HarvestedBlock harvested) {
        BonusRowAsset.Harvested wanted = BonusRowConfig.getInstance().harvestedOf(row.sourceId());
        if (wanted == null) {
            return true;
        }
        if (harvested == null) {
            return false;
        }
        if (!wanted.match().isEmpty()) {
            MatchKey key = MatchKey.parse(wanted.match());
            String block = harvested.block();
            if (!key.matches(block, block.toLowerCase(Locale.ROOT))) {
                return false;
            }
        }
        if (!wanted.state().isEmpty()) {
            String state = harvested.state();
            if (state == null || !NamePattern.parse(wanted.state()).matches(state.toLowerCase(Locale.ROOT))) {
                return false;
            }
        }
        Double least = wanted.minFullSeconds();
        return least == null || harvested.fullSeconds() >= least;
    }

    /**
     * Whether {@code row} fires for the moment: its own {@code Requires}, then its chance, with {@code yieldPercent}
     * points (a break's or a harvest's gathering yield, {@link GatherYields}; a kill's kill yield, {@link KillYields};
     * none for a row that takes no yield) added to a chance the row writes.
     */
    private static boolean fires(@Nonnull BonusRow row, @Nonnull FactorContext about, double yieldPercent) {
        // The row's own Requires first, every condition (its mod presence was decided at the fold): a
        // player it refuses takes no chance draw. The loot vocabulary answers first for its own ids. A row with
        // no live Requires builds no query.
        GateSpec live = BonusRowConfig.getInstance().liveRequiresOf(row.sourceId());
        if (live != null
                && !StoreGates.passes(live, GateQuery.builder().context(about).local(factors()).build())) {
            return false;
        }
        double chance = BonusChance.fraction(row.chance(), UNWRITTEN_CHANCE, yieldPercent, factors(), about,
                row.sourceId(), SafeLog::warn);
        return BonusChance.fires(chance, ThreadLocalRandom.current()::nextDouble);
    }

    /**
     * The lucky find note for a pass of {@code row} that handed something over ({@link BonusFindNotes}): the items that
     * landed, at least one, under the row's own {@code FindKey} headline where it writes one. Not for a pass whose rolls presented a {@code Cue} (the find announced itself) or that stood a reward
     * chest (the chest is its own announcement).
     */
    private static void announce(@Nullable Store<EntityStore> store, @Nullable Ref<EntityStore> player,
            @Nonnull BonusRow row, @Nonnull BonusPasses.Outcome pass, @Nullable ChestSite chests) {
        if (!pass.handedOver()
                || !pass.result().getCues().isEmpty()
                || (chests != null && chests.first() != null)) {
            return;
        }
        PlayerRef playerRef = store == null || player == null ? null : PlayerAccess.playerRef(store, player);
        String findKey = BonusRowConfig.getInstance().findKeyOf(row.sourceId());
        BonusFindNotes.announce(playerRef, row.moment(), pass.landed(), findKey == null ? null : Msg.key(findKey),
                null, null, null);
    }

    /** The loot vocabulary the rolling kinds read, or contributed ids only before the root installs one. */
    @Nonnull
    static FactorRegistry factors() {
        FactorRegistry installed = LootRewardKinds.installedFactors();
        return installed != null ? installed : CONTRIBUTIONS_ONLY;
    }

    /** The question a row's odds and rolls are asked: the player, a kill's victim, a harvest's stack, a break's block. */
    @Nonnull
    static FactorContext context(@Nullable Store<EntityStore> store, @Nullable Ref<EntityStore> player,
            @Nullable Ref<EntityStore> victim, @Nullable ItemStack item, @Nullable String blockId) {
        FactorContext.Builder ctx = FactorContext.builder().store(store).item(item).blockId(blockId);
        if (player != null && player.isValid()) {
            ctx.subject(player);
        }
        if (victim != null && victim.isValid()) {
            ctx.target(victim);
        }
        return ctx.build();
    }

    /** The moment's own quest subject, or a subject over the player reference when it has none. */
    @Nonnull
    static Subject subjectOf(@Nonnull Moment moment) {
        Subject quest = moment.questSubject();
        if (quest != null) {
            return quest;
        }
        PlayerRef playerRef = PlayerAccess.playerRef(moment.store(), moment.ref());
        String username = playerRef == null ? null : playerRef.getUsername();
        return PlayerRefSubjectHandle.subjectFor(playerRef, username == null ? "" : username);
    }

    /** A row's command placeholders: {@code {player}} and the moment's own key. */
    @Nonnull
    static Map<String, String> placeholders(@Nonnull Subject subject, @Nonnull String key, @Nonnull String value) {
        Map<String, String> out = new LinkedHashMap<>();
        out.put("player", subject.name());
        out.put(key, value);
        return out;
    }

    /** The kill row's placeholder for the kill's qualifier, the tier a mod attributes to the killed mob. */
    static final String TIER = "tier";

    /**
     * A kill row's command placeholders: {@code {player}}, {@code {mob}} and {@code {tier}}, the qualifier the kill
     * carries (the first registered {@code KillQualifier}'s answer for the victim, such as a difficulty tier a
     * companion mod attributes to the mobs it scales), blank for an unqualified kill rather than left standing.
     */
    @Nonnull
    static Map<String, String> killPlaceholders(@Nonnull Subject subject, @Nonnull String mob,
            @Nullable String qualifier) {
        Map<String, String> out = placeholders(subject, "mob", mob);
        out.put(TIER, qualifier == null ? "" : qualifier);
        return out;
    }
}
