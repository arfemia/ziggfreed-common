package com.ziggfreed.common.world.building;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.factor.FactorRegistry;
import com.ziggfreed.common.factor.HytaleFactors;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.SafeLog;

/**
 * The one reading of the building rules ({@link BuildRuleAsset}) for a player: which rules hold for them now (their
 * {@code Requires}), and what a group's leaf reads, the highest-priority holding rule that writes it deciding (see the
 * asset's javadoc). The numbers are {@code FactorFormula}s read for the player and the block. World thread.
 */
public final class BuildRules {

    /** The vocabulary a rule's numbers and gates read first: the engine readings (held item, stats). */
    private static final FactorRegistry FACTORS = factors();

    private BuildRules() {
    }

    private static FactorRegistry factors() {
        FactorRegistry registry = new FactorRegistry("building rules");
        HytaleFactors.registerInto(registry, "ziggfreedcommon");
        return registry;
    }

    /** The context a player's rules read: who, the store, the held stack and the block. */
    @Nonnull
    public static FactorContext context(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nullable ItemStack held, @Nullable String blockId) {
        return FactorContext.builder().store(store).subject(ref).world(store.getExternalData().getWorld()).held(held)
                .blockId(blockId).build();
    }

    /** The rules holding for the player in {@code context}, in weighing order. Empty, never null. */
    @Nonnull
    public static List<BuildRuleAsset> holding(@Nonnull FactorContext context) {
        List<BuildRuleAsset> all = BuildRuleConfig.getInstance().ordered();
        if (all.isEmpty()) {
            return List.of();
        }
        List<BuildRuleAsset> out = new ArrayList<>(2);
        for (BuildRuleAsset rule : all) {
            if (passes(rule.liveRequires(), context)) {
                out.add(rule);
            }
        }
        return out;
    }

    /**
     * The leaf of {@code group} the holding {@code rules} decide for {@code blockId}: the first rule (they come in
     * weighing order) whose group exists, takes the block (a group with no {@code Blocks} reader takes any; with one,
     * its null list takes {@code nullTakesAll}) and writes the leaf. Null when none does.
     */
    @Nullable
    public static <G, T> T leaf(@Nonnull List<BuildRuleAsset> rules, @Nonnull Function<BuildRuleAsset, G> group,
            @Nonnull Function<G, T> leaf, @Nullable Function<G, String[]> blocks, boolean nullTakesAll,
            @Nullable String blockId) {
        for (BuildRuleAsset rule : rules) {
            G g = group.apply(rule);
            if (g == null) {
                continue;
            }
            if (blocks != null && !takes(blocks.apply(g), blockId, nullTakesAll)) {
                continue;
            }
            T value = leaf.apply(g);
            if (value != null) {
                return value;
            }
        }
        return null;
    }

    /** Does any holding rule carry {@code group} for {@code blockId} (as {@link #leaf} takes the block)? */
    public static <G> boolean has(@Nonnull List<BuildRuleAsset> rules, @Nonnull Function<BuildRuleAsset, G> group,
            @Nullable Function<G, String[]> blocks, boolean nullTakesAll, @Nullable String blockId) {
        for (BuildRuleAsset rule : rules) {
            G g = group.apply(rule);
            if (g != null && (blocks == null || takes(blocks.apply(g), blockId, nullTakesAll))) {
                return true;
            }
        }
        return false;
    }

    /** Do the match {@code keys} take {@code id}? A null list takes {@code nullTakesAll}; a null id takes nothing. */
    public static boolean takes(@Nullable String[] keys, @Nullable String id, boolean nullTakesAll) {
        if (keys == null) {
            return nullTakesAll;
        }
        if (id == null || id.isBlank()) {
            return false;
        }
        String lower = id.toLowerCase(Locale.ROOT);
        for (String key : keys) {
            if (key != null && MatchKey.parse(key).matches(id, lower)) {
                return true;
            }
        }
        return false;
    }

    /** {@code formula} read in {@code context}; {@code fallback} when it is null or reads nothing finite. */
    public static double number(@Nullable FactorFormula formula, @Nonnull FactorContext context, double fallback) {
        if (formula == null) {
            return fallback;
        }
        try {
            double value = formula.evaluate(FACTORS, context);
            return Double.isFinite(value) ? value : fallback;
        } catch (Throwable t) {
            SafeLog.fine("[build] a building rule's number could not be read: " + t.getMessage());
            return fallback;
        }
    }

    /** Do all {@code conditions} hold on the player now? None holds trivially; a throw refuses. */
    public static boolean allHold(@Nonnull Condition[] conditions, @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref) {
        if (conditions.length == 0) {
            return true;
        }
        Instant now = Instant.now();
        try {
            for (Condition condition : conditions) {
                if (condition != null && !condition.eval(store, ref, now)) {
                    return false;
                }
            }
            return true;
        } catch (Throwable t) {
            SafeLog.fine("[build] a building rule's condition could not be read: " + t.getMessage());
            return false;
        }
    }

    private static boolean passes(@Nullable GateSpec live, @Nonnull FactorContext context) {
        return live == null || StoreGates.passes(live, GateQuery.builder().context(context).local(FACTORS).build());
    }
}
