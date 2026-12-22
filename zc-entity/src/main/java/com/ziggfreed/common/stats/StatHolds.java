package com.ziggfreed.common.stats;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.ToDoubleFunction;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.stats.damage.TypedDamageBonuses;
import com.ziggfreed.common.util.WarnOnce;

/**
 * How the readers of a stat hold it, for a page that says how much of it counts: whether it counts at all where its
 * holder stands, the least and the most a reader takes, and the stats it adds to it before that one cap
 * ({@code GatherSpeed_Rock} beside {@code GatherSpeed}, a damage type's bonus beside the every-type one). The class that
 * enforces a hold declares it, once, beside the line that enforces it and from the same constants, ceiling call and
 * switch ({@link #register}, from its module's bootstrap), so whoever shows a stat keeps no list of its own; a mod
 * declares its own stat's the same way.
 *
 * <p>A stat nobody declares is read whole, under the cap its own file writes ({@link CeilingTags#writtenCeiling}).
 * A declared hold stands instead of that reading, so its ceiling is the one its reader uses.
 *
 * <p><b>For a page or a command, never a hit</b>: a read asks every declared family and allocates. The readers
 * themselves never come here. World thread.
 */
public final class StatHolds {

    /**
     * The gate of a stat whose reader asks no switch: it counts wherever its holder stands. Written out, so a hold says
     * that its reader was looked at.
     */
    public static final TypedDamageBonuses.Gate EVERYWHERE = (accessor, holder) -> true;

    /** How one family holds the stats it reads. It may throw: the family then says nothing on that read. */
    @FunctionalInterface
    public interface Reader {

        /**
         * How this family holds {@code statId} (any case) on {@code holder} now, or null when it is not one of the
         * family's stats.
         */
        @Nullable
        Hold holdOf(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
                @Nonnull EntityStatMap stats, @Nonnull String statId);

        /**
         * {@link #holdOf} for many stats of one holder at one moment: a family whose answer needs a walk that is the
         * same for every stat makes it once here, the first time a stat needs it.
         */
        @Nonnull
        default Function<String, Hold> on(@Nonnull ComponentAccessor<EntityStore> accessor,
                @Nonnull Ref<EntityStore> holder, @Nonnull EntityStatMap stats) {
            return statId -> holdOf(accessor, holder, stats, statId);
        }
    }

    /** Another stat every reading of a stat adds to it under the one cap, and what it reads there now. */
    public record Share(@Nonnull String statId, double points) {

        public Share {
            Objects.requireNonNull(statId, "statId");
        }
    }

    /**
     * How one stat is held on one entity now. A plain value, made with {@link #of} and the methods that answer a copy
     * with one thing more: its components may grow, so nothing outside this class calls the constructor.
     *
     * @param points     what the reader takes of the stat before any cap: its maximum on the entity, unless the reader
     *                   multiplies it (a stat paid per foe) or a rule of its own keeps it off (0)
     * @param allowed    whether the reader lets it count at all where the entity stands (the switch the reader asks)
     * @param floor      the least that counts of the stat and {@code with} together, negative infinity for none
     * @param ceiling    the most that counts of the stat and {@code with} together, null for none (infinity is none)
     * @param ownCeiling the most of the stat alone, where it has one of its own beside {@code ceiling} (a conditional
     *                   stat's {@code Max}), null for none
     * @param with       the stats every reading of this one adds to it before {@code ceiling}, those reading 0 left out;
     *                   a stat only some readings add (a block family's, on the base stat's line) is not one
     * @param resists    the damage type whose resistance the game sums itself (worn armour, effects) and lets take its
     *                   room under {@code ceiling} first, or null when nothing does
     */
    public record Hold(double points, boolean allowed, double floor, @Nullable Double ceiling,
            @Nullable Double ownCeiling, @Nonnull List<Share> with, @Nullable String resists) {

        public Hold {
            ceiling = orNone(ceiling);
            ownCeiling = orNone(ownCeiling);
            with = List.copyOf(with);
        }

        /** {@code points} read alone, whole, where {@code allowed}. */
        @Nonnull
        public static Hold of(double points, boolean allowed) {
            return new Hold(points, allowed, Double.NEGATIVE_INFINITY, null, null, List.of(), null);
        }

        /** The same, {@code least} at the least and {@code most} at the most (null or infinity for no end). */
        @Nonnull
        public Hold within(double least, @Nullable Double most) {
            return new Hold(points, allowed, least, most, ownCeiling, with, resists);
        }

        /** The same, itself never past {@code most} (null or infinity for no end) before anything is added to it. */
        @Nonnull
        public Hold aloneAtMost(@Nullable Double most) {
            return new Hold(points, allowed, floor, ceiling, most, with, resists);
        }

        /** The same with {@code shares} added to it before its ceiling. */
        @Nonnull
        public Hold beside(@Nonnull List<Share> shares) {
            return new Hold(points, allowed, floor, ceiling, ownCeiling, shares, resists);
        }

        /** The same, the game's own resistance to {@code type} (null for none) taking its room first. */
        @Nonnull
        public Hold resisting(@Nullable String type) {
            return new Hold(points, allowed, floor, ceiling, ownCeiling, with, type);
        }

        @Nullable
        private static Double orNone(@Nullable Double most) {
            return most != null && most == Double.POSITIVE_INFINITY ? null : most;
        }

        /** The most of the stat alone that could count, infinity for no end. */
        private double most() {
            return Math.min(ceiling == null ? Double.POSITIVE_INFINITY : ceiling,
                    ownCeiling == null ? Double.POSITIVE_INFINITY : ownCeiling);
        }
    }

    /** One declared family; {@code decides} for one whose hold stands over every other's. */
    private record Family(@Nonnull String name, @Nonnull Reader reader, boolean decides) {
    }

    /** By family name. */
    private static final Map<String, Family> FAMILIES = new ConcurrentSkipListMap<>();

    private static final WarnOnce FAILURES = new WarnOnce();

    private StatHolds() {
    }

    /** Declare how {@code family} holds its stats; the same family again replaces it. Set at setup. */
    public static void register(@Nonnull String family, @Nonnull Reader reader) {
        FAMILIES.put(family, new Family(family, reader, false));
        FAILURES.forget(family);
    }

    /**
     * {@link #register} for a family whose stats each have a file saying when they pay (the conditional stats): its hold
     * stands over any other's, so a family claiming every stat of a prefix never speaks for one that waits on its own
     * conditions.
     */
    public static void registerDeciding(@Nonnull String family, @Nonnull Reader reader) {
        FAMILIES.put(family, new Family(family, reader, true));
        FAILURES.forget(family);
    }

    /**
     * A stat held alone: {@code floor} at the least, {@code ceiling} at the most, where {@code gate} lets it count: the
     * very switch its reader asks ({@link #EVERYWHERE} for a reader that asks none).
     */
    @Nonnull
    public static Reader alone(@Nonnull String statId, @Nonnull TypedDamageBonuses.Gate gate, double floor,
            @Nonnull ToDoubleFunction<EntityStatMap> ceiling) {
        return family(statId, member -> false, gate, floor, ceiling);
    }

    /**
     * A base stat and the stats summed with it before one cap, where {@code gate} lets them count (as {@link #alone}):
     * each one {@code members} names is always read beside {@code base}, and {@code base} is read on its own where none
     * of them counts. A {@code ceiling} that answers positive infinity is none.
     */
    @Nonnull
    public static Reader family(@Nonnull String base, @Nonnull Predicate<String> members,
            @Nonnull TypedDamageBonuses.Gate gate, double floor, @Nonnull ToDoubleFunction<EntityStatMap> ceiling) {
        return (accessor, holder, stats, statId) -> {
            boolean isBase = base.equalsIgnoreCase(statId);
            if (!isBase && !members.test(statId)) {
                return null;
            }
            return Hold.of(TypedDamageBonuses.readMax(stats, statId), gate.allows(accessor, holder))
                    .within(floor, ceiling.applyAsDouble(stats))
                    .beside(isBase ? List.of() : sharesOf(stats, List.of(base), statId));
        };
    }

    /** {@code statIds} as shares: each one off 0 on {@code stats}, {@code except} (any case) left out. */
    @Nonnull
    public static List<Share> sharesOf(@Nonnull EntityStatMap stats, @Nonnull Iterable<String> statIds,
            @Nullable String except) {
        List<Share> out = new ArrayList<>();
        for (String id : statIds) {
            double points = id.equalsIgnoreCase(except) ? 0.0 : TypedDamageBonuses.readMax(stats, id);
            if (points != 0.0) {
                out.add(new Share(id, points));
            }
        }
        return out;
    }

    /**
     * How each stat is held on {@code holder} now, asked by its id, never null: the declared hold, else the stat whole
     * under the cap its file writes. Where two families read one stat, a deciding one's ({@link #registerDeciding}), then
     * one that counts before one a switch keeps off, then the lower ceiling. Ask one of these for every stat of one
     * paint: what a family walks for all its stats it walks once. World thread, not kept past the moment; a family that
     * throws says nothing, named once and then at FINE.
     */
    @Nonnull
    public static Function<String, Hold> on(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull EntityStatMap stats) {
        return new Now(accessor, holder, stats);
    }

    /** Every family opened on one holder at one moment. */
    private static final class Now implements Function<String, Hold> {

        private record Open(@Nonnull Family family, @Nonnull Function<String, Hold> holds) {
        }

        private final EntityStatMap stats;
        /** The deciding families first. */
        private final List<Open> open = new ArrayList<>();

        Now(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
                @Nonnull EntityStatMap stats) {
            this.stats = stats;
            for (Family family : FAMILIES.values()) {
                try {
                    open.add(new Open(family, family.reader().on(accessor, holder, stats)));
                } catch (Throwable t) {
                    sayFailed(family, "its stats", t);
                }
            }
            open.sort(Comparator.comparing(one -> !one.family().decides()));
        }

        @Nonnull
        @Override
        public Hold apply(@Nonnull String statId) {
            Hold best = null;
            for (Open one : open) {
                Hold hold = ask(one, statId);
                if (hold != null && one.family().decides()) {
                    return hold;
                }
                if (hold != null && (best == null || holdsTighter(hold, best))) {
                    best = hold;
                }
            }
            return best != null ? best : Hold.of(TypedDamageBonuses.readMax(stats, statId), true)
                    .within(Double.NEGATIVE_INFINITY, CeilingTags.writtenCeiling(statId));
        }

        @Nullable
        private static Hold ask(@Nonnull Open one, @Nonnull String statId) {
            try {
                return one.holds().apply(statId);
            } catch (Throwable t) {
                sayFailed(one.family(), statId, t);
                return null;
            }
        }

        private static void sayFailed(@Nonnull Family family, @Nonnull String what, @Nonnull Throwable t) {
            FAILURES.warn(family.name(), "[stats] how '" + family.name() + "' holds " + what
                    + " could not be read, so its cap is left out", t);
        }
    }

    /** Does {@code one} say more of what counts than {@code other}? */
    private static boolean holdsTighter(@Nonnull Hold one, @Nonnull Hold other) {
        if (one.allowed() != other.allowed()) {
            return one.allowed();
        }
        return one.most() < other.most();
    }
}
