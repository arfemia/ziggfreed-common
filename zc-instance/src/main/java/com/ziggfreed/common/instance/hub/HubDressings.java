package com.ziggfreed.common.instance.hub;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * Which dressings a hub copy wears: a district file with a {@code Dresses} group stands on no lot of its own and is
 * painted over another district, or over the streets. The one rule the painter ({@link HubPlan}) and the season's edge
 * ({@link HubRefresh}) both ask. Pure but for {@link #wornNow}, no engine type.
 *
 * <p><b>The rule.</b> A dressing is worn while what it dresses is there: the streets always are, a district when the
 * layout stands it on a lot. Each target wears one, the first by id without regard to case, as a lot is held, so two
 * seasons that overlap never paint over each other.
 */
final class HubDressings {

    /** The streets' key among the targets; a district's id is never blank. */
    private static final String STREETS = "";

    /**
     * One dressing as its file writes it.
     *
     * @param dressingId  its file's id
     * @param district    the district it is painted over, or null for none
     * @param streets     whether it is painted over the streets, read only when it names no district
     * @param environment the environment a copy wearing it opens in, or null to leave the template's
     */
    record Dressing(@Nonnull String dressingId, @Nullable String district, boolean streets,
                    @Nullable String environment) {

        /** What it dresses, as a key; null when it names nothing. */
        @Nullable
        private String target() {
            return district != null ? key(district) : streets ? STREETS : null;
        }
    }

    private HubDressings() {
    }

    /** The dressings {@code layout} wears out of {@code dressings}, by id. */
    @Nonnull
    static List<Dressing> worn(@Nonnull HubLayout.Result layout, @Nonnull Collection<Dressing> dressings) {
        List<Dressing> ordered = new ArrayList<>(dressings);
        ordered.sort(Comparator.comparing(d -> key(d.dressingId())));
        Set<String> free = new HashSet<>(HubStanding.standingIn(layout));
        free.add(STREETS);
        List<Dressing> out = new ArrayList<>();
        for (Dressing dressing : ordered) {
            String target = dressing.target();
            if (target != null && free.remove(target)) {
                out.add(dressing);
            }
        }
        return List.copyOf(out);
    }

    /** The dressings a copy opening now would wear. */
    @Nonnull
    static List<Dressing> wornNow() {
        HubDistrictConfig config = HubDistrictConfig.getInstance();
        return worn(HubLayout.assign(HubLots.all(), config.claims(true)), config.dressings(true));
    }

    /** The one of {@code worn} over {@code district}, or over the streets for null; null for none. */
    @Nullable
    static Dressing over(@Nonnull List<Dressing> worn, @Nullable String district) {
        String target = district == null ? STREETS : key(district);
        for (Dressing dressing : worn) {
            if (target.equals(dressing.target())) {
                return dressing;
            }
        }
        return null;
    }

    /** Is the dressing {@code dressingId} one of {@code worn}, without regard to case? */
    static boolean wears(@Nonnull List<Dressing> worn, @Nonnull String dressingId) {
        return ids(worn).contains(key(dressingId));
    }

    /** The environment {@code worn} opens a copy in, the first by id that names one; null for the template's own. */
    @Nullable
    static String environment(@Nonnull List<Dressing> worn) {
        for (Dressing dressing : worn) {
            if (dressing.environment() != null) {
                return dressing.environment();
            }
        }
        return null;
    }

    /** Does a copy wearing {@code worn} look other than one wearing {@code now}: other dressings, by id? */
    static boolean differ(@Nonnull List<Dressing> worn, @Nonnull List<Dressing> now) {
        return !ids(worn).equals(ids(now));
    }

    @Nonnull
    private static Set<String> ids(@Nonnull List<Dressing> worn) {
        Set<String> out = new HashSet<>();
        for (Dressing dressing : worn) {
            out.add(key(dressing.dressingId()));
        }
        return out;
    }

    @Nonnull
    private static String key(@Nonnull String id) {
        return id.trim().toLowerCase(Locale.ROOT);
    }
}
