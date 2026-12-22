package com.ziggfreed.common.loot.reward;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.command.CommandRunner;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.loot.FactorGate;
import com.ziggfreed.common.loot.FactorLookup;
import com.ziggfreed.common.loot.LootEngine;
import com.ziggfreed.common.loot.LootGrants;
import com.ziggfreed.common.loot.LootPool;
import com.ziggfreed.common.loot.LootRef;
import com.ziggfreed.common.loot.Roll;
import com.ziggfreed.common.loot.RollEvaluator;
import com.ziggfreed.common.progress.gate.GateSpec;

/**
 * What a set of tables COULD pay one player at one moment, read without rolling anything: the same
 * table gates, conditions, chances, ladders and pool weights a pass reads, asked of the moment's lookup
 * through the pass's own functions ({@link RollEvaluator}, {@link FactorGate}, {@link LootPool}), so the
 * answer is the pass's own judgement of this player and this moment, not a second derivation of it.
 * {@link LootablePreview} is the other preview, of a table asked of no one.
 *
 * <p>Four readings, all pure ({@link #findsIn} reads a pass's reward receipt rather than its tables):
 * <ul>
 *   <li>{@link #odds}: every item the tables could pay, each with its {@link Band} and the chance a pass pays
 *       at least one of it (the {@link #chancePercent} reading).</li>
 *   <li>{@link #band}: the least and most of one item the tables pay. A roll whose gates or conditions
 *       refuse, or whose chance reads 0, adds nothing; one at 100 (or with no chance) adds its least to
 *       both ends; any other adds only to the most. A roll adds its own grants and the ladder floor this
 *       moment reaches. An item's {@code Count} is its least and its {@code CountMax} its most; an
 *       {@code Item} reward and a console give count the same; a {@code Lootable} reward adds the band of
 *       the table it names, judged the same way with the trigger it writes (as deep as the reward itself
 *       goes, {@link #MAX_NESTED}), counting toward the least only under a sure outer roll; a pool adds its
 *       picks times its least and most eligible entry. A reward row whose own {@code Requires} refuses, and
 *       a native drop list (which cannot be read ahead), add nothing.</li>
 *   <li>{@link #nextFloor}: the reading one factor would need for a ladder to reach its next floor,
 *       among the ladders that read that factor in rolls this moment could fire (nested tables
 *       included): for each floor above the ladder's present value, the factor's own reading plus the
 *       gap divided by the factor's weight in that ladder, the lowest of them. Null when no such
 *       ladder has a floor left above.</li>
 * </ul>
 * The chance of an item is exact because every roll, every pool and every nested table draws on its own
 * sample: a roll pays the item with its own chance times the chance its grants hold it, so the pass misses
 * the item only when every source misses. A lookup whose answers move between two reads (a live registry)
 * gives a reading that may not match one pass; hand it the pass's snapshot.
 */
public final class LootOutlook {

    /** How deep a {@code Lootable} reward is followed, the same depth the reward itself refuses past. */
    static final int MAX_NESTED = 4;

    private static final double SURE_PERCENT = Roll.MAX_CHANCE_PERCENT;

    private LootOutlook() {
    }

    /** The least and most of one item a set of tables could pay; never negative. */
    public record Band(int least, int most) {

        /** Nothing either way. */
        public static final Band NONE = new Band(0, 0);

        @Nonnull
        Band plus(@Nonnull Band other) {
            return new Band(saturated(least, other.least), saturated(most, other.most));
        }

        @Nonnull
        Band times(int picks) {
            return new Band(saturated((long) least * picks), saturated((long) most * picks));
        }

        /** True when the tables can pay none of the item at all. */
        public boolean isEmpty() {
            return most <= 0;
        }
    }

    /** One item the tables could pay: its band and the chance, in percent, that a pass pays at least one of it. */
    public record Odds(@Nonnull String itemId, double chancePercent, @Nonnull Band band) {
    }

    // ==================== odds ====================

    /**
     * Every item {@code resolved} could pay at this moment, in the order the tables name them, each with its
     * {@link Band} and {@link #chancePercent}. An item the tables can pay but whose every source reads 0 is left out.
     *
     * @param trigger   the trigger the pass asks its rolls (null asks every roll)
     * @param drawPools whether the pass draws the tables' pools (a site's default moment does)
     */
    @Nonnull
    public static List<Odds> odds(@Nonnull LootEngine.Resolved resolved, @Nullable String trigger, boolean drawPools,
            @Nonnull FactorLookup lookup) {
        Map<String, String> names = new LinkedHashMap<>();
        List<LootPool> pools = drawPools ? resolved.pools() : List.of();
        collectItems(resolved.rolls(), pools, trigger, lookup, 0, id -> names.putIfAbsent(key(id), id));
        List<Odds> out = new ArrayList<>();
        for (String itemId : names.values()) {
            Band band = bandOf(resolved.rolls(), pools, trigger, itemId, lookup, 0);
            double chance = percent(missOf(resolved.rolls(), pools, trigger, itemId, lookup, 0));
            if (chance > Roll.MIN_CHANCE_PERCENT || !band.isEmpty()) {
                out.add(new Odds(itemId, chance, band));
            }
        }
        return out;
    }

    /** The chance, in percent, that a pass of {@code resolved} pays at least one {@code itemId}. */
    public static double chancePercent(@Nonnull LootEngine.Resolved resolved, @Nullable String trigger,
            boolean drawPools, @Nonnull String itemId, @Nonnull FactorLookup lookup) {
        return percent(missOf(resolved.rolls(), drawPools ? resolved.pools() : List.of(), trigger, itemId, lookup, 0));
    }

    /** One minus the chance every source misses: the answer a pass would give over many passes. */
    private static double missOf(@Nonnull List<Roll> rolls, @Nonnull List<LootPool> pools, @Nullable String trigger,
            @Nonnull String itemId, @Nonnull FactorLookup lookup, int depth) {
        double miss = 1.0;
        for (Roll roll : rolls) {
            double chance = chanceIfItCanFire(roll, trigger, lookup) / Roll.MAX_CHANCE_PERCENT;
            if (chance <= 0.0) {
                continue;
            }
            Roll.Ladder.Floor floor = RollEvaluator.highestFloor(roll.getLadder(), lookup);
            double top = grantsChance(roll.getGrants(), itemId, lookup, depth);
            double floorChance = floor == null ? 0.0 : grantsChance(floor.getGrants(), itemId, lookup, depth);
            double paid = 1.0 - (1.0 - top) * (1.0 - floorChance);
            miss *= 1.0 - chance * paid;
        }
        for (LootPool pool : pools) {
            miss *= 1.0 - poolChance(pool, itemId, lookup, depth);
        }
        return miss;
    }

    /** The chance one pool's draw pays the item: picks with replacement over its eligible entries, as the draw makes them. */
    private static double poolChance(@Nullable LootPool pool, @Nonnull String itemId, @Nonnull FactorLookup lookup,
            int depth) {
        if (pool == null) {
            return 0.0;
        }
        int picks = pool.pickCount(lookup);
        List<LootPool.Entry> eligible = picks > 0 ? pool.eligible(lookup) : List.of();
        if (eligible.isEmpty()) {
            return 0.0;
        }
        double total = 0.0;
        for (LootPool.Entry entry : eligible) {
            total += entry.effectiveWeight();
        }
        double perPick = 0.0;
        for (LootPool.Entry entry : eligible) {
            double each = total > 0.0 ? entry.effectiveWeight() / total : 1.0 / eligible.size();
            perPick += each * grantsChance(entry.getGrants(), itemId, lookup, depth);
        }
        perPick = Math.max(0.0, Math.min(1.0, perPick));
        return 1.0 - Math.pow(1.0 - perPick, picks);
    }

    /**
     * The chance one grants group pays the item: 1 when it names the item itself, else the chance one of the
     * tables its {@code Lootable} rewards roll does (each rolled on its own sample).
     */
    private static double grantsChance(@Nullable LootGrants grants, @Nonnull String itemId, @Nonnull FactorLookup lookup,
            int depth) {
        if (grants == null) {
            return 0.0;
        }
        double miss = 1.0;
        for (LootGrants.Item item : grants.itemsOrEmpty()) {
            if (itemId.equalsIgnoreCase(item.getItem())) {
                return 1.0;
            }
        }
        for (RewardSpec spec : grants.rewardSpecs()) {
            if (!rewardPays(spec, lookup)) {
                continue;
            }
            if (LootRewardKinds.KIND_LOOTABLE.equalsIgnoreCase(spec.kind())) {
                LootEngine.Resolved table = depth >= MAX_NESTED ? null : nestedTable(spec);
                if (table != null) {
                    String trigger = spec.param("trigger");
                    miss *= missOf(table.rolls(), drawsPools(trigger) ? table.pools() : List.of(), trigger, itemId,
                            lookup, depth + 1);
                }
            } else if (LootRewardKinds.isItemKind(spec.kind()) && itemId.equalsIgnoreCase(LootRewardKinds.itemIdOf(spec))
                    && LootRewardKinds.countOf(spec) > 0) {
                return 1.0;
            }
        }
        String[] commands = grants.getCommands();
        if (commands != null) {
            for (String line : commands) {
                CommandRunner.Give give = line == null || line.isBlank() ? null : CommandRunner.readGive(line);
                if (give != null && itemId.equalsIgnoreCase(give.itemId())) {
                    return 1.0;
                }
            }
        }
        return 1.0 - miss;
    }

    // ==================== the band ====================

    /**
     * The least and most of {@code itemId} that {@code resolved} could pay at this moment.
     *
     * @param trigger   the trigger the pass asks its rolls (null asks every roll)
     * @param drawPools whether the pass draws the tables' pools (a site's default moment does)
     */
    @Nonnull
    public static Band band(@Nonnull LootEngine.Resolved resolved, @Nullable String trigger, boolean drawPools,
            @Nonnull String itemId, @Nonnull FactorLookup lookup) {
        return bandOf(resolved.rolls(), drawPools ? resolved.pools() : List.of(), trigger, itemId, lookup, 0);
    }

    @Nonnull
    private static Band bandOf(@Nonnull List<Roll> rolls, @Nonnull List<LootPool> pools, @Nullable String trigger,
            @Nonnull String itemId, @Nonnull FactorLookup lookup, int depth) {
        Band total = Band.NONE;
        for (Roll roll : rolls) {
            double chance = chanceIfItCanFire(roll, trigger, lookup);
            if (chance <= Roll.MIN_CHANCE_PERCENT) {
                continue;
            }
            Roll.Ladder.Floor floor = RollEvaluator.highestFloor(roll.getLadder(), lookup);
            Band grants = grantsBand(roll.getGrants(), itemId, lookup, depth)
                    .plus(floor == null ? Band.NONE : grantsBand(floor.getGrants(), itemId, lookup, depth));
            boolean sure = chance >= SURE_PERCENT;
            total = total.plus(new Band(sure ? grants.least() : 0, grants.most()));
        }
        for (LootPool pool : pools) {
            total = total.plus(poolBand(pool, itemId, lookup, depth));
        }
        return total;
    }

    /** A pool's picks times its least and most eligible entry; nothing for a pool that draws none. */
    @Nonnull
    private static Band poolBand(@Nullable LootPool pool, @Nonnull String itemId, @Nonnull FactorLookup lookup,
            int depth) {
        if (pool == null) {
            return Band.NONE;
        }
        int picks = pool.pickCount(lookup);
        List<LootPool.Entry> eligible = picks > 0 ? pool.eligible(lookup) : List.of();
        if (eligible.isEmpty()) {
            return Band.NONE;
        }
        int least = Integer.MAX_VALUE;
        int most = 0;
        for (LootPool.Entry entry : eligible) {
            Band each = grantsBand(entry.getGrants(), itemId, lookup, depth);
            least = Math.min(least, each.least());
            most = Math.max(most, each.most());
        }
        return new Band(least, most).times(picks);
    }

    /** What one grants group pays of {@code itemId}: its items, its item rewards and gives, its nested tables. */
    @Nonnull
    private static Band grantsBand(@Nullable LootGrants grants, @Nonnull String itemId, @Nonnull FactorLookup lookup,
            int depth) {
        if (grants == null) {
            return Band.NONE;
        }
        Band total = Band.NONE;
        for (LootGrants.Item item : grants.itemsOrEmpty()) {
            if (itemId.equalsIgnoreCase(item.getItem())) {
                total = total.plus(new Band(item.effectiveCount(), item.effectiveCountMax()));
            }
        }
        for (RewardSpec spec : grants.rewardSpecs()) {
            if (!rewardPays(spec, lookup)) {
                continue;
            }
            if (LootRewardKinds.KIND_LOOTABLE.equalsIgnoreCase(spec.kind())) {
                total = total.plus(nestedBand(spec, itemId, lookup, depth));
            } else if (LootRewardKinds.isItemKind(spec.kind()) && itemId.equalsIgnoreCase(LootRewardKinds.itemIdOf(spec))) {
                int count = LootRewardKinds.countOf(spec);
                total = total.plus(new Band(count, count));
            }
        }
        String[] commands = grants.getCommands();
        if (commands != null) {
            for (String line : commands) {
                CommandRunner.Give give = line == null || line.isBlank() ? null : CommandRunner.readGive(line);
                if (give != null && itemId.equalsIgnoreCase(give.itemId())) {
                    int count = Math.max(1, give.quantity());
                    total = total.plus(new Band(count, count));
                }
            }
        }
        return total;
    }

    /** The band of the table a {@code Lootable} reward rolls, under the trigger it writes. */
    @Nonnull
    private static Band nestedBand(@Nonnull RewardSpec spec, @Nonnull String itemId, @Nonnull FactorLookup lookup,
            int depth) {
        LootEngine.Resolved table = depth >= MAX_NESTED ? null : nestedTable(spec);
        if (table == null) {
            return Band.NONE;
        }
        String trigger = spec.param("trigger");
        return bandOf(table.rolls(), drawsPools(trigger) ? table.pools() : List.of(), trigger, itemId, lookup,
                depth + 1);
    }

    // ==================== the next floor ====================

    /**
     * The reading {@code factorId} (under {@code param}) would need for a ladder in {@code resolved} to
     * reach its next floor at this moment, or null when no ladder that reads it has a floor left above.
     *
     * @param trigger   the trigger the pass asks its rolls (null asks every roll)
     * @param items     when not null, only a floor whose grants pay an item it accepts counts, so a step that pays
     *                  something else is never named
     */
    @Nullable
    public static Double nextFloor(@Nonnull LootEngine.Resolved resolved, @Nullable String trigger,
            @Nonnull String factorId, @Nullable String param, @Nonnull FactorLookup lookup,
            @Nullable Predicate<String> items) {
        Double reading = lookup.resolve(factorId, param);
        double own = reading != null && Double.isFinite(reading) ? reading : 0.0;
        return nextFloorOf(resolved.rolls(), trigger, factorId, param, own, lookup, items, 0);
    }

    @Nullable
    private static Double nextFloorOf(@Nonnull List<Roll> rolls, @Nullable String trigger, @Nonnull String factorId,
            @Nullable String param, double own, @Nonnull FactorLookup lookup, @Nullable Predicate<String> items,
            int depth) {
        Double best = null;
        for (Roll roll : rolls) {
            if (chanceIfItCanFire(roll, trigger, lookup) <= Roll.MIN_CHANCE_PERCENT) {
                continue;
            }
            best = lower(best, ladderNext(roll.getLadder(), factorId, param, own, lookup,
                    floor -> paysAny(floor.getGrants(), lookup, depth, items)));
            best = lower(best, nestedNext(roll.getGrants(), factorId, param, own, lookup, items, depth));
            Roll.Ladder.Floor floor = RollEvaluator.highestFloor(roll.getLadder(), lookup);
            if (floor != null) {
                best = lower(best, nestedNext(floor.getGrants(), factorId, param, own, lookup, items, depth));
            }
        }
        return best;
    }

    /**
     * One ladder's answer: for each floor above its present value, the reading that closes the gap
     * ({@link #readingFor}), the lowest; null when the ladder does not read the factor, a higher reading never
     * climbs it that far, or it has no floor above.
     */
    @Nullable
    static Double ladderNext(@Nullable Roll.Ladder ladder, @Nonnull String factorId, @Nullable String param,
            double own, @Nonnull FactorLookup lookup, @Nonnull Predicate<Roll.Ladder.Floor> floorCounts) {
        if (ladder == null || ladder.getFloors() == null) {
            return null;
        }
        double value = RollEvaluator.ladderValue(ladder, lookup);
        Double best = null;
        for (Roll.Ladder.Floor floor : ladder.getFloors()) {
            if (floor == null) {
                continue;
            }
            double min = floor.effectiveMin();
            if (min > value && floorCounts.test(floor)) {
                best = lower(best, readingFor(ladder.getFactors(), factorId, param, own, min - value));
            }
        }
        return best;
    }

    /**
     * The reading of {@code factorId} (under {@code param}) that adds {@code gap} to what {@code terms} are worth at
     * the reading {@code own}: each term that reads it adds its weight a point until its {@code Most}, and nothing
     * past it. Null when no reading adds that much.
     */
    @Nullable
    private static Double readingFor(@Nullable FactorFormula.Term[] terms, @Nonnull String factorId,
            @Nullable String param, double own, double gap) {
        if (terms == null) {
            return null;
        }
        double at = own;
        double left = gap;
        while (true) {
            double weight = 0.0;
            double until = Double.POSITIVE_INFINITY;
            for (FactorFormula.Term term : terms) {
                if (term != null && !term.isBlank() && factorId.equalsIgnoreCase(term.getFactor())
                        && sameParam(param, term.getParam()) && at < term.mostOrUnlimited()) {
                    weight += term.weightOrDefault();
                    until = Math.min(until, term.mostOrUnlimited());
                }
            }
            if (weight > 0.0 && at + left / weight <= until) {
                return at + left / weight;
            }
            if (Double.isInfinite(until)) {
                return null;
            }
            left -= weight * (until - at);
            at = until;
        }
    }

    private static boolean sameParam(@Nullable String a, @Nullable String b) {
        boolean blankA = a == null || a.isBlank();
        boolean blankB = b == null || b.isBlank();
        return blankA || blankB ? blankA && blankB : a.trim().equalsIgnoreCase(b.trim());
    }

    /** The next floor inside the tables a grants group's {@code Lootable} rewards roll. */
    @Nullable
    private static Double nestedNext(@Nullable LootGrants grants, @Nonnull String factorId, @Nullable String param,
            double own, @Nonnull FactorLookup lookup, @Nullable Predicate<String> items, int depth) {
        if (grants == null || depth >= MAX_NESTED) {
            return null;
        }
        Double best = null;
        for (RewardSpec spec : grants.rewardSpecs()) {
            if (!LootRewardKinds.KIND_LOOTABLE.equalsIgnoreCase(spec.kind()) || !rewardPays(spec, lookup)) {
                continue;
            }
            LootEngine.Resolved table = nestedTable(spec);
            if (table != null) {
                best = lower(best, nextFloorOf(table.rolls(), spec.param("trigger"), factorId, param, own, lookup,
                        items, depth + 1));
            }
        }
        return best;
    }

    // ==================== shared ====================

    /** Whether {@code grants} name an item {@code items} accepts (any item when {@code items} is null). */
    private static boolean paysAny(@Nullable LootGrants grants, @Nonnull FactorLookup lookup, int depth,
            @Nullable Predicate<String> items) {
        if (items == null) {
            return true;
        }
        boolean[] found = {false};
        collectGrantsItems(grants, lookup, depth, id -> found[0] = found[0] || items.test(id));
        return found[0];
    }

    // ==================== finds ====================

    /** One item a nested {@code Lootable} reward handed over as a find, and how many. */
    public record Find(@Nonnull String itemId, int count) {
    }

    /**
     * The finds among a pass's reward receipt: each {@code Item} row a nested {@code Lootable} reward landed
     * ({@code Result.getRewardReceipt}) whose item some roll or pool entry of that table (or a table it rolls in turn)
     * pays and is NOT authored {@code Expected}, so a wage rolled again is not a find. The table is read off the row's
     * {@link RewardSpec#origin()}, the outermost {@code Lootable} reward it came from.
     */
    @Nonnull
    public static List<Find> findsIn(@Nonnull List<RewardSpec> receipt) {
        List<Find> out = new ArrayList<>();
        for (RewardSpec row : receipt) {
            RewardSpec origin = row.origin();
            if (origin == null || !LootRewardKinds.KIND_LOOTABLE.equalsIgnoreCase(origin.kind())
                    || !LootRewardKinds.isItemKind(row.kind())) {
                continue;
            }
            String itemId = LootRewardKinds.itemIdOf(row);
            int count = LootRewardKinds.countOf(row);
            LootEngine.Resolved table = nestedTable(origin);
            if (itemId != null && count > 0 && table != null && paysAsFind(table, itemId, 0)) {
                out.add(new Find(itemId, count));
            }
        }
        return out;
    }

    /** Whether any roll of {@code table} not authored Expected, any pool entry, or a table they roll, can name {@code itemId}. */
    private static boolean paysAsFind(@Nonnull LootEngine.Resolved table, @Nonnull String itemId, int depth) {
        for (Roll roll : table.rolls()) {
            if (roll == null || roll.isExpected()) {
                continue;
            }
            if (grantsName(roll.getGrants(), itemId, depth)) {
                return true;
            }
            Roll.Ladder ladder = roll.getLadder();
            if (ladder != null && ladder.getFloors() != null) {
                for (Roll.Ladder.Floor floor : ladder.getFloors()) {
                    if (floor != null && grantsName(floor.getGrants(), itemId, depth)) {
                        return true;
                    }
                }
            }
        }
        for (LootPool pool : table.pools()) {
            if (pool != null && pool.getEntries() != null) {
                for (LootPool.Entry entry : pool.getEntries()) {
                    if (entry != null && grantsName(entry.getGrants(), itemId, depth)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private static boolean grantsName(@Nullable LootGrants grants, @Nonnull String itemId, int depth) {
        if (grants == null) {
            return false;
        }
        for (LootGrants.Item item : grants.itemsOrEmpty()) {
            if (itemId.equalsIgnoreCase(item.getItem())) {
                return true;
            }
        }
        for (RewardSpec spec : grants.rewardSpecs()) {
            if (LootRewardKinds.KIND_LOOTABLE.equalsIgnoreCase(spec.kind())) {
                LootEngine.Resolved nested = depth >= MAX_NESTED ? null : nestedTable(spec);
                if (nested != null && paysAsFind(nested, itemId, depth + 1)) {
                    return true;
                }
            } else if (LootRewardKinds.isItemKind(spec.kind()) && itemId.equalsIgnoreCase(LootRewardKinds.itemIdOf(spec))) {
                return true;
            }
        }
        return false;
    }

    /** Every item id a pass over these tables could name at this moment, once each, through {@code sink}. */
    private static void collectItems(@Nonnull List<Roll> rolls, @Nonnull List<LootPool> pools, @Nullable String trigger,
            @Nonnull FactorLookup lookup, int depth, @Nonnull Consumer<String> sink) {
        for (Roll roll : rolls) {
            if (chanceIfItCanFire(roll, trigger, lookup) <= Roll.MIN_CHANCE_PERCENT) {
                continue;
            }
            collectGrantsItems(roll.getGrants(), lookup, depth, sink);
            Roll.Ladder.Floor floor = RollEvaluator.highestFloor(roll.getLadder(), lookup);
            if (floor != null) {
                collectGrantsItems(floor.getGrants(), lookup, depth, sink);
            }
        }
        for (LootPool pool : pools) {
            int picks = pool == null ? 0 : pool.pickCount(lookup);
            if (picks > 0) {
                for (LootPool.Entry entry : pool.eligible(lookup)) {
                    collectGrantsItems(entry.getGrants(), lookup, depth, sink);
                }
            }
        }
    }

    private static void collectGrantsItems(@Nullable LootGrants grants, @Nonnull FactorLookup lookup, int depth,
            @Nonnull Consumer<String> sink) {
        if (grants == null) {
            return;
        }
        for (LootGrants.Item item : grants.itemsOrEmpty()) {
            if (item.getItem() != null && !item.getItem().isBlank()) {
                sink.accept(item.getItem());
            }
        }
        for (RewardSpec spec : grants.rewardSpecs()) {
            if (!rewardPays(spec, lookup)) {
                continue;
            }
            if (LootRewardKinds.KIND_LOOTABLE.equalsIgnoreCase(spec.kind())) {
                LootEngine.Resolved table = depth >= MAX_NESTED ? null : nestedTable(spec);
                if (table != null) {
                    String trigger = spec.param("trigger");
                    collectItems(table.rolls(), drawsPools(trigger) ? table.pools() : List.of(), trigger, lookup,
                            depth + 1, sink);
                }
            } else if (LootRewardKinds.isItemKind(spec.kind())) {
                String itemId = LootRewardKinds.itemIdOf(spec);
                if (itemId != null && LootRewardKinds.countOf(spec) > 0) {
                    sink.accept(itemId);
                }
            }
        }
        String[] commands = grants.getCommands();
        if (commands != null) {
            for (String line : commands) {
                CommandRunner.Give give = line == null || line.isBlank() ? null : CommandRunner.readGive(line);
                if (give != null && give.itemId() != null && !give.itemId().isBlank()) {
                    sink.accept(give.itemId());
                }
            }
        }
    }

    /** Whether a reward row's own {@code Requires} lets the moment's player in, as {@code RewardGrants} asks it. */
    private static boolean rewardPays(@Nonnull RewardSpec spec, @Nonnull FactorLookup lookup) {
        GateSpec requires = spec.requires();
        return requires == null || FactorGate.passesGates(new GateSpec[] {requires}, lookup);
    }

    /**
     * The chance {@code roll} fires at this moment, in percent, or 0 when it cannot: a roll that does
     * not answer {@code trigger}, or whose table gates or conditions refuse, never fires. The same steps
     * {@link RollEvaluator#evaluate} takes, with no sample drawn.
     */
    private static double chanceIfItCanFire(@Nullable Roll roll, @Nullable String trigger,
            @Nonnull FactorLookup lookup) {
        if (roll == null || !roll.answersTo(trigger)) {
            return Roll.MIN_CHANCE_PERCENT;
        }
        if (!FactorGate.passesGates(roll.gates(), lookup) || !FactorGate.pass(roll.getConditions(), lookup)) {
            return Roll.MIN_CHANCE_PERCENT;
        }
        return RollEvaluator.effectiveChancePercent(roll, lookup);
    }

    /** The table a {@code Lootable} reward names, as a pass resolves it; null for none or an unknown table. */
    @Nullable
    private static LootEngine.Resolved nestedTable(@Nonnull RewardSpec spec) {
        String tableId = LootRewardKinds.tableIdOf(spec);
        if (tableId.isEmpty()) {
            return null;
        }
        LootEngine.Resolved table = LootEngine.resolve(LootRef.of(new String[] {tableId}, null), null);
        return table.rolls().isEmpty() && table.pools().isEmpty() ? null : table;
    }

    /** Whether a pass asking {@code trigger} draws pools, as {@link LootEngine#select} decides. */
    private static boolean drawsPools(@Nullable String trigger) {
        return trigger == null || Roll.DEFAULT_TRIGGER.equalsIgnoreCase(trigger);
    }

    private static double percent(double miss) {
        double value = (1.0 - miss) * Roll.MAX_CHANCE_PERCENT;
        return Math.max(Roll.MIN_CHANCE_PERCENT, Math.min(Roll.MAX_CHANCE_PERCENT, Math.round(value * 1e9) / 1e9));
    }

    @Nonnull
    private static String key(@Nonnull String itemId) {
        return itemId.toLowerCase(Locale.ROOT);
    }

    @Nullable
    private static Double lower(@Nullable Double a, @Nullable Double b) {
        if (a == null) {
            return b;
        }
        return b == null ? a : Math.min(a, b);
    }

    private static int saturated(int a, int b) {
        return saturated((long) a + b);
    }

    private static int saturated(long value) {
        return (int) Math.max(0L, Math.min(Integer.MAX_VALUE, value));
    }
}
