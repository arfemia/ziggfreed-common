package com.ziggfreed.common.track.gain;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.stats.CeilingTags;
import com.ziggfreed.common.stats.StatIndexCache;
import com.ziggfreed.common.stats.condition.BoundGrants;
import com.ziggfreed.common.track.GainCall;
import com.ziggfreed.common.track.GainTerm;

/**
 * The {@value GainFactors#BONUS} factor (R734): the player's gain stats ({@link TrackGainStats}) for the track,
 * summed, held at their cap and paid as {@code 1 + percent / 100}. It sits in the track's {@code Gain.Additive}
 * group unless the track says otherwise, so it adds beside the boosts ({@code bonus + (boost - 1)}) rather than
 * multiplying them.
 *
 * <p>The stats it reads are resolved when the plan is built (the plan is built again on every epoch move, a stat
 * store load among them); their totals are read at each gain, since gear, an effect or a grant can move them at any
 * time with no epoch of their own. The cap is {@value TrackGainStats#GLOBAL_STAT}'s {@code ZigCeiling} tag, read at
 * each gain that has points through {@link CeilingTags}, which keeps it until that stat's file loads again. A gain
 * costs one stat-map lookup and a read per resolved stat. A grant of one of those stats scoped to this track's gains
 * ({@link ZigOnGainCondition}, a {@link GainAct} built with the plan) adds in beside them, under the same cap, for a
 * player holding any act-scoped grant (one map read otherwise). With no player entity (another kind of subject) it
 * compiles to nothing.
 */
final class BonusGainFactor implements GainFactor {

    public static final BonusGainFactor INSTANCE = new BonusGainFactor();

    private BonusGainFactor() {
    }

    @Nonnull
    @Override
    public GainStep compile(@Nonnull GainScope scope) {
        if (scope.ref() == null) {
            // No player entity to read (another kind of subject, or a player not in a world yet, whose plans the
            // ready moves): nothing to say.
            return GainStep.NONE;
        }
        List<String> ids = TrackGainStats.statIdsFor(scope);
        List<Integer> resolved = new ArrayList<>(ids.size());
        List<String> named = new ArrayList<>(ids.size());
        for (String id : ids) {
            int index = StatIndexCache.resolve(id);
            if (index != StatIndexCache.UNRESOLVED && !resolved.contains(index)) {
                resolved.add(index);
                named.add(id);
            }
        }
        if (resolved.isEmpty()) {
            return GainStep.NONE;
        }
        int[] indices = new int[resolved.size()];
        for (int i = 0; i < indices.length; i++) {
            indices[i] = resolved.get(i);
        }
        String[] statIds = named.toArray(new String[0]);
        GainAct act = GainAct.of(scope.trackId(), scope.categoryId());
        return (call, amount) -> amount * multiplierFor(call, indices, statIds, act);
    }

    /**
     * The multiplier the player's stats give right now: each resolved stat's total, plus the grants of it scoped to
     * this gain ({@link ZigOnGainCondition}, read through zc-entity's act term only for a player holding one); 1 when
     * nothing can be read. An explained gain is told each stat's points ({@code statIds} as {@code indices} are), those
     * grants' together, and what the cap took back.
     */
    private static double multiplierFor(@Nonnull GainCall call, @Nonnull int[] indices, @Nonnull String[] statIds,
            @Nonnull GainAct act) {
        Ref<EntityStore> ref = call.ref();
        EntityStatMap stats = statsOf(ref);
        if (stats == null) {
            return 1.0;
        }
        boolean explaining = call.explaining();
        double points = 0.0;
        for (int i = 0; i < indices.length; i++) {
            double own = maxOf(stats, indices[i], 0.0);
            points += own;
            if (explaining && own != 0.0) {
                call.say(GainTerm.adds(GainTerm.STAT + statIds[i], own));
            }
        }
        if (BoundGrants.hasActTerms(ref)) {
            List<BoundGrants.Held> grants = explaining ? new ArrayList<>() : null;
            double onStats = points;
            for (int index : indices) {
                points += BoundGrants.actPoints(ref.getStore(), ref, index, act, grants);
            }
            if (grants != null && !grants.isEmpty()) {
                call.say(GainTerm.adds(GainTerm.BOUND, points - onStats).summing(grants));
            }
        }
        if (points == 0.0) {
            return 1.0;
        }
        double top = CeilingTags.ceilingOf(TrackGainStats.GLOBAL_STAT, TrackGainStats.DEFAULT_CEILING);
        if (explaining) {
            double held = TrackGainStats.held(points, top);
            if (held != points) {
                call.say(GainTerm.held(GainFactors.BONUS, held - points));
            }
        }
        return TrackGainStats.multiplier(points, top);
    }

    private static double maxOf(@Nonnull EntityStatMap stats, int index, double fallback) {
        EntityStatValue value = stats.get(index);
        return value == null ? fallback : value.getMax();
    }

    @Nullable
    private static EntityStatMap statsOf(@Nullable Ref<EntityStore> ref) {
        try {
            return ref == null || !ref.isValid() ? null : ref.getStore().getComponent(ref, EntityStatMap.getComponentType());
        } catch (Throwable t) {
            return null;
        }
    }
}
