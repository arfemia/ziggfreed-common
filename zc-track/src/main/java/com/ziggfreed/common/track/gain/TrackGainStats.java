package com.ziggfreed.common.track.gain;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.stats.CeilingTags;
import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.stats.damage.TypedDamageBonuses;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackService;
import com.ziggfreed.common.util.WarnOnce;

/**
 * The gain stats (R734): how much more a player earns on a track from what they wear, eat or picked, read as native
 * entity stats. Three stats, each in whole percent points (10 is
 * +10%) and added together: {@value #GLOBAL_STAT} for every track, {@code CategoryGain_<Category>} for the tracks of
 * one category ({@link #categoryStatFor}) and {@code TrackGain_<Track>} for one track ({@link #statFor}), spelled as
 * the category and the track file are named. A category's line has its own prefix so a track named like its category
 * (a Crafting track in the Crafting category) never shares a stat with every other track there. The library ships
 * {@value #GLOBAL_STAT} (zc-entity's {@code Server/Entity/Stats/}), whose file names the cap on the summed stats in
 * its {@code ZigCeiling} tag (zc-entity's {@code CeilingTags}), and makes every track's own {@code TrackGain_<Track>}
 * and every reputation's ({@link TrackGainStatTypes}), so no track ships a stat file for it; a pack that wants gear to
 * favour a category ships that stat in the same shape, and one nobody ships counts nothing.
 * A reputation's standing reads its own two of this kind ({@code CategoryGain_Reputation} and {@code TrackGain_<Id>})
 * at zc-reputation's writer, never through this factor.
 *
 * <p>A consumer whose older stats already meant "more XP on these tracks" names them as sources
 * ({@link #registerSource}), so its items keep working: their totals add to the same sum, under the same ceiling.
 *
 * <p>{@link BonusGainFactor} is the one reader, as the gain pipeline's {@value GainFactors#BONUS} factor; {@link #held}
 * and {@link #multiplier} are its arithmetic, pure so a test and a page read one rule.
 */
public final class TrackGainStats {

    /** The stat every track's gain reads: whole percent points. */
    public static final String GLOBAL_STAT = "TrackGain";

    /** The per-track stat id prefix: {@code TrackGain_<Track>}. */
    public static final String STAT_PREFIX = "TrackGain_";

    /** The per-category stat id prefix: {@code CategoryGain_<Category>}. */
    public static final String CATEGORY_PREFIX = "CategoryGain_";

    /**
     * The cap on the summed gain stats when {@value #GLOBAL_STAT}'s file names none, whole percent points: the number
     * the library ships in its tag.
     */
    public static final double DEFAULT_CEILING = 1000.0;

    /** The lowest total that counts: at -100 a gain earns nothing, never a loss. */
    public static final double MIN_PERCENT = -100.0;

    /** Each consumer's sources, by owner (one registration per owner; registering again replaces it). */
    private static final Map<String, Function<GainScope, ? extends Collection<String>>> SOURCES =
            new ConcurrentHashMap<>();

    private static final WarnOnce FAILURES = new WarnOnce();

    private TrackGainStats() {
    }

    /** The per-track stat for track {@code id}: {@code TrackGain_<Id>}. */
    @Nonnull
    public static String statFor(@Nonnull String id) {
        return STAT_PREFIX + id.trim();
    }

    /** The per-category stat for category {@code id}: {@code CategoryGain_<Id>}. */
    @Nonnull
    public static String categoryStatFor(@Nonnull String id) {
        return CATEGORY_PREFIX + id.trim();
    }

    /**
     * Name the stats that add to a track's gain beyond the library's own, for each track ({@code stats} answers the
     * stat ids for a track's scope, or an empty list for a track that is not the consumer's), under {@code owner}
     * (registering again under the same owner replaces it). Every compiled gain plan is built again. Setup, or
     * whenever the consumer's roster changes. A blank owner or a null function is ignored.
     */
    public static void registerSource(@Nullable String owner,
            @Nullable Function<GainScope, ? extends Collection<String>> stats) {
        if (owner == null || owner.isBlank() || stats == null) {
            return;
        }
        String key = owner.trim().toLowerCase(Locale.ROOT);
        SOURCES.put(key, stats);
        FAILURES.forget(key);
        GainPlans.invalidateAll();
    }

    /**
     * Every stat id that adds to {@code scope}'s gain, each once in the order the reading is explained: the global
     * stat, the category's, the track's own (made for every track, pooled or not: {@link TrackGainStatTypes}), then
     * each consumer's sources. A source that throws adds nothing, named once until it registers again.
     */
    @Nonnull
    public static List<String> statIdsFor(@Nonnull GainScope scope) {
        Set<String> ids = new LinkedHashSet<>();
        // A track that is not pooled (its Pooled leaf) takes neither the every-track stat nor its category's.
        boolean pooled = scope.def().asset().pooled();
        if (pooled) {
            ids.add(GLOBAL_STAT);
        }
        String category = scope.categoryId();
        if (pooled && category != null && !category.isBlank()) {
            ids.add(categoryStatFor(category));
        }
        String track = scope.def().asset().getId();
        if (track != null && !track.isBlank()) {
            ids.add(statFor(track));
        }
        for (Map.Entry<String, Function<GainScope, ? extends Collection<String>>> source : SOURCES.entrySet()) {
            try {
                Collection<String> named = source.getValue().apply(scope);
                if (named == null) {
                    continue;
                }
                for (String id : named) {
                    if (id != null && !id.isBlank()) {
                        ids.add(id.trim());
                    }
                }
            } catch (Throwable t) {
                FAILURES.warn(source.getKey(), "[track] the gain stat source '" + source.getKey()
                        + "' failed, so it adds nothing", t);
            }
        }
        return new ArrayList<>(ids);
    }

    /**
     * How the gain stats are held, for a page ({@link StatHolds}): a stat is one when a track that runs the
     * {@value GainFactors#BONUS} factor sums it ({@link #statIdsFor}, a consumer's sources in it), beside what every
     * such track sums with it, under the one cap. Null for any other stat, a reputation's own among them (its writer
     * holds those). The tracks are walked once for all the stats of one read, and only when a stat may be one.
     */
    @Nonnull
    public static StatHolds.Reader hold() {
        return new StatHolds.Reader() {

            @Nullable
            @Override
            public StatHolds.Hold holdOf(@Nonnull ComponentAccessor<EntityStore> accessor,
                    @Nonnull Ref<EntityStore> holder, @Nonnull EntityStatMap stats, @Nonnull String statId) {
                return on(accessor, holder, stats).apply(statId);
            }

            @Nonnull
            @Override
            public Function<String, StatHolds.Hold> on(@Nonnull ComponentAccessor<EntityStore> accessor,
                    @Nonnull Ref<EntityStore> holder, @Nonnull EntityStatMap stats) {
                return new Held(accessor, holder, stats);
            }
        };
    }

    /** One read of one player's gain stats. */
    private static final class Held implements Function<String, StatHolds.Hold> {

        private final ComponentAccessor<EntityStore> accessor;
        private final Ref<EntityStore> holder;
        private final EntityStatMap stats;
        /** By lower-cased stat id, what every track summing it sums; null until a stat that may be one asks. */
        @Nullable
        private Map<String, List<String>> summedWith;

        Held(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
                @Nonnull EntityStatMap stats) {
            this.accessor = accessor;
            this.holder = holder;
            this.stats = stats;
        }

        @Nullable
        @Override
        public StatHolds.Hold apply(@Nonnull String statId) {
            if (summedWith == null) {
                if (SOURCES.isEmpty() && !namesGain(statId)) {
                    return null;
                }
                summedWith = new HashMap<>(); // Kept when the walk throws, so it is not walked again for every stat.
                walkTracks(summedWith);
            }
            List<String> beside = summedWith.get(statId.toLowerCase(Locale.ROOT));
            return beside == null ? null : StatHolds.Hold.of(TypedDamageBonuses.readMax(stats, statId), true)
                    .within(MIN_PERCENT, held(Double.MAX_VALUE, CeilingTags.ceilingOf(GLOBAL_STAT, DEFAULT_CEILING)))
                    .beside(StatHolds.sharesOf(stats, beside, statId));
        }

        private void walkTracks(@Nonnull Map<String, List<String>> into) {
            PlayerRef player = accessor.getComponent(holder, PlayerRef.getComponentType());
            if (player == null) {
                return;
            }
            World world = holder.getStore().getExternalData().getWorld();
            for (TrackDef def : TrackService.defs()) {
                if (def.asset().gainFactors().stream().noneMatch(GainFactors.BONUS::equalsIgnoreCase)) {
                    continue;
                }
                List<String> summed = statIdsFor(new GainScope(TrackKey.player(player.getUuid(), def.id()), def, holder,
                        world));
                for (String id : summed) {
                    List<String> before = into.putIfAbsent(id.toLowerCase(Locale.ROOT), new ArrayList<>(summed));
                    if (before != null) {
                        before.retainAll(summed);
                    }
                }
            }
        }
    }

    /** Is {@code statId} spelled as one of the library's own gain stats? */
    private static boolean namesGain(@Nonnull String statId) {
        return GLOBAL_STAT.equalsIgnoreCase(statId)
                || statId.regionMatches(true, 0, STAT_PREFIX, 0, STAT_PREFIX.length())
                || statId.regionMatches(true, 0, CATEGORY_PREFIX, 0, CATEGORY_PREFIX.length());
    }

    /**
     * The total of {@code percentPoints} that counts: held to [{@value #MIN_PERCENT}, {@code ceiling}], the ceiling
     * itself never below {@value #MIN_PERCENT}; a total or a ceiling that is not a number counts as none and as the
     * {@linkplain #DEFAULT_CEILING default} respectively.
     */
    public static double held(double percentPoints, double ceiling) {
        double top = Double.isFinite(ceiling) ? Math.max(MIN_PERCENT, ceiling) : DEFAULT_CEILING;
        double points = Double.isFinite(percentPoints) ? percentPoints : 0.0;
        return Math.max(MIN_PERCENT, Math.min(top, points));
    }

    /** What a gain is multiplied by for {@code percentPoints} of gain stats under {@code ceiling}: 1 plus the held percent. */
    public static double multiplier(double percentPoints, double ceiling) {
        return 1.0 + held(percentPoints, ceiling) / 100.0;
    }
}
