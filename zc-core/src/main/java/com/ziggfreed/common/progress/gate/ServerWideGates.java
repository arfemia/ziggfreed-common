package com.ziggfreed.common.progress.gate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.factor.FactorCondition;
import com.ziggfreed.common.factor.FactorRegistry;
import com.ziggfreed.common.factor.FactorTraits;
import com.ziggfreed.common.factor.FeatureFlags;
import com.ziggfreed.common.factor.Volatility;
import com.ziggfreed.common.util.Internal;

/**
 * The part of a {@code Requires} block that reads the same for every player on the server: its conditions on a
 * factor that is a property of the server itself, never of the player asking. A factor is that when it is a feature
 * a mod declares ({@link FeatureFlags#isFeatureFactor}: a switch the server has on or off) or when its
 * {@code Factors} files call it {@link Volatility#SERVER} ({@code hytale:mod_installed}). Everything else (a level, a
 * quest, a pick, branch points, a permission, a custom kind) is a player's own and is left out.
 *
 * <p>{@link #partOf} keeps exactly what can shut the block for everyone: the server-wide conditions of the top level
 * and of each {@code AllOf} group; an {@code AnyOf} only when every route keeps a server-wide condition (a route
 * asking only for a player's own things could still open it, so the group is dropped); a {@code Not} group only when
 * every leaf of it is server-wide (a part of one would shut more than the whole). So the part is never stricter than
 * the block: when it fails for one player it fails for everyone, whatever they do. {@link #shuts} is that question.
 *
 * <p>The part is made once per block and kept while {@link FactorRegistry#generation()} stands (a feature declared, a
 * Factors fold), held weakly by the block. Thread-safe.
 */
@Internal
public final class ServerWideGates {

    /** One block's part and the vocabulary clock it was made at; {@code part} null for "asks nothing server-wide". */
    private record Kept(long generation, @Nullable GateSpec part) {
    }

    private static final Map<GateSpec, Kept> KEPT = Collections.synchronizedMap(new WeakHashMap<>());

    private ServerWideGates() {
    }

    /**
     * Does {@code factorId} read the same for every player on this server: a declared feature's factor, or one its
     * {@code Factors} files call {@code Server}? False for blank.
     */
    public static boolean sameForEveryone(@Nullable String factorId) {
        if (factorId == null || factorId.isBlank()) {
            return false;
        }
        return FeatureFlags.isFeatureFactor(factorId) || FactorTraits.of(factorId).volatility() == Volatility.SERVER;
    }

    /**
     * Does {@code spec} shut for every player on this server, whatever they do: its server-wide part
     * ({@link #partOf}) is unmet for {@code query}? False for a block with none.
     */
    public static boolean shuts(@Nullable GateSpec spec, @Nonnull GateQuery query) {
        GateSpec part = partOf(spec);
        return part != null && !StoreGates.passes(part, query);
    }

    /** The server-wide part of {@code spec}, kept per block; null when it asks nothing server-wide. */
    @Nullable
    public static GateSpec partOf(@Nullable GateSpec spec) {
        if (spec == null) {
            return null;
        }
        long generation = FactorRegistry.generation();
        Kept kept = KEPT.get(spec);
        if (kept != null && kept.generation() == generation) {
            return kept.part();
        }
        GateSpec part = build(spec);
        KEPT.put(spec, new Kept(generation, part));
        return part;
    }

    /** The part of {@code spec} as {@link #partOf} reads it, made now (no keeping). */
    @Nullable
    static GateSpec build(@Nonnull GateSpec spec) {
        FactorCondition[] top = serverWide(spec);
        List<GateClause> allOf = new ArrayList<>();
        for (GateClause clause : spec.allOfOrEmpty()) {
            FactorCondition[] kept = clause == null ? null : serverWide(clause);
            if (kept != null) {
                allOf.add(GateClause.of(kept, null, null, null));
            }
        }
        List<GateClause> anyOf = new ArrayList<>();
        for (GateClause route : spec.anyOfOrEmpty()) {
            FactorCondition[] kept = route == null ? null : serverWide(route);
            if (kept == null) {
                // A route asking only for a player's own things could open the group: it shuts nobody for good.
                anyOf.clear();
                break;
            }
            anyOf.add(GateClause.of(kept, null, null, null));
        }
        List<GateClause> not = new ArrayList<>();
        for (GateClause clause : spec.notOrEmpty()) {
            if (clause != null && wholeServerWide(clause)) {
                not.add(GateClause.of(clause.factorsOrEmpty(), null, null, null));
            }
        }
        if (top == null && allOf.isEmpty() && anyOf.isEmpty() && not.isEmpty()) {
            return null;
        }
        return GateSpec.of(top, null, null, null, allOf.isEmpty() ? null : allOf.toArray(GateClause[]::new),
                anyOf.isEmpty() ? null : anyOf.toArray(GateClause[]::new),
                not.isEmpty() ? null : not.toArray(GateClause[]::new));
    }

    /** The server-wide conditions of one group, or null for none. */
    @Nullable
    private static FactorCondition[] serverWide(@Nonnull GateClause clause) {
        List<FactorCondition> out = new ArrayList<>();
        for (FactorCondition condition : clause.factorsOrEmpty()) {
            if (condition != null && !condition.isBlank() && sameForEveryone(condition.getFactor())) {
                out.add(condition);
            }
        }
        return out.isEmpty() ? null : out.toArray(FactorCondition[]::new);
    }

    /** Is every leaf of {@code clause} a server-wide condition (and there is at least one)? */
    private static boolean wholeServerWide(@Nonnull GateClause clause) {
        if (clause.getPermission() != null || clause.questsOrEmpty().length > 0 || !clause.customOrEmpty().isEmpty()) {
            return false;
        }
        FactorCondition[] factors = clause.factorsOrEmpty();
        if (factors.length == 0) {
            return false;
        }
        for (FactorCondition condition : factors) {
            if (condition == null || condition.isBlank() || !sameForEveryone(condition.getFactor())) {
                return false;
            }
        }
        return true;
    }
}
