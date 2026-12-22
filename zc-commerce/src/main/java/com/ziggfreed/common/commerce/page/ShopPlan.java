package com.ziggfreed.common.commerce.page;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;

import com.ziggfreed.common.progress.gate.GateRefusal;
import com.ziggfreed.common.progress.gate.RefusalLines;
import com.ziggfreed.common.quest.LockReasons;
import com.ziggfreed.common.shop.asset.StorefrontAsset;
import com.ziggfreed.common.ui.kit.KitText;
import com.ziggfreed.common.util.Internal;

/**
 * What a storefront's page shows one buyer, and where: the pure plan {@link ZigShopPage} paints from, so which row goes
 * where, in what order, under which head and with which words is assertable without a client.
 *
 * <p><b>What he can buy reads first, exactly as it always has.</b> The page's runs (its rotating shelves, then its
 * standing catalogue by category, {@link ShopSections}) keep their order and their rows, a row he owns among them; only
 * a standing row behind a requirement he has not met leaves its category. A storefront with no such row is planned
 * exactly as before: the same runs, the same rows, the same count, no Locked head and no extra filter.
 *
 * <p><b>What he cannot buy yet waits below, out of the way, grouped by what opens it.</b> One Locked head with its
 * count, then one group per requirement, headed by that requirement in the shared lock line every locked surface
 * reads ({@link LockReasons#line(GateRefusal)}: "Requires Mining level 30", "Requires Friendly with the Hallowed"). A
 * requirement on a reading with a bound (a level, a count) is one group for that reading, however many bounds its rows
 * ask (a skill's five shelf rows at levels 30 to 195 are one group), its rows in the order their bounds open, headed by
 * the nearest, its meta how far he is ("27 / 30"). A group at least half way there ({@link #CLOSE}) reads first, the
 * nearest first; the rest follow in the storefront's own order. A row locked for several reasons sits under the first
 * one the engine asks and counts the others ({@link Row#alsoNeeds}), which its tile says. A rotating shelf keeps its
 * locked rows in their slots: it is a few slots on a clock, never a wall (a row kept off the page while locked, below,
 * leaves its shelf too).
 *
 * <p><b>Only what can open is listed.</b> The rows come from what the page lists already, which leaves out an offer
 * switched off, out of its season or its dates, or hidden by a feature, so nothing here brings one back. A locked row
 * whose offer writes {@code Listing.RequirePrerequisites} is not listed until it opens, and neither is any locked row
 * of a storefront whose {@code LockedRows.Show} is false. A row he owns (a lifetime limit spent) stays where it was,
 * even when its requirement has shut again, since he holds it.
 *
 * <p><b>Out of the way, never hidden away.</b> The Locked head opens or folds at one press, and starts as the storefront
 * says ({@code LockedRows.StartOpen}); open, it shows its first {@code LockedRows.Preview} groups and a "Show N more" row
 * for the rest. Choosing the Locked run in the filter shows every group, open. Two filter entries join the run filter
 * only while there are locked rows: Can buy now (the rows he can buy this moment) and Locked.
 */
@Internal
public final class ShopPlan {

    /** How far along a group's reading must be to read before the storefront's own order: half way. */
    static final double CLOSE = 0.5;

    private ShopPlan() {
    }

    // ==================== inputs ====================

    /** One run of rows the page draws, as {@link ShopSections} orders it: what it is and its offers, in order. */
    public record Run(@Nonnull ShopSections.Kind kind, @Nonnull String id, @Nonnull List<String> offerIds) {

        public Run {
            Objects.requireNonNull(kind, "kind");
            Objects.requireNonNull(id, "id");
            offerIds = List.copyOf(offerIds);
        }
    }

    /**
     * What stands between the buyer and one offer, as the page read it from the engine: whether he can buy it this
     * moment, whether he owns it (its lifetime limit spent), whether a requirement refused it, whether its offer keeps
     * it off the page while it is locked, and the unmet requirements in the order the engine asks them.
     */
    public record Status(boolean ready, boolean owned, boolean gated, boolean hideWhileLocked,
            @Nonnull List<GateRefusal> refusals) {

        /** Buyable now, nothing in the way. */
        public static final Status READY = new Status(true, false, false, false, List.of());

        /** Out of reach for a reason that is no requirement (short, no room, a daily limit). */
        public static final Status OUT_OF_REACH = new Status(false, false, false, false, List.of());

        public Status {
            refusals = refusals == null ? List.of() : List.copyOf(refusals);
        }

        /** Behind a requirement he has not met, and not his already. */
        public boolean locked() {
            return gated && !owned;
        }

        /**
         * Kept off every list until it opens, by the offer's own word ({@code Listing.RequirePrerequisites}): locked, and
         * marked so. The one rule the storefront and a trainer's offer list both read ({@link ShopStatuses}).
         */
        public boolean hiddenUntilOpen() {
            return locked() && hideWhileLocked;
        }
    }

    /** The storefront's say ({@code LockedRows}): list locked rows, start their head open, groups before Show more. */
    public record Settings(boolean show, boolean startOpen, int preview) {

        /** What an unauthored storefront says. */
        public static final Settings DEFAULT = of(StorefrontAsset.LockedRows.DEFAULT);

        @Nonnull
        public static Settings of(@Nonnull StorefrontAsset.LockedRows rows) {
            return new Settings(rows.show(), rows.startOpen(), rows.preview());
        }
    }

    /**
     * The buyer's choices this visit: the two filters, and his own word on the Locked head (null until he presses it)
     * and its Show more row.
     */
    public record View(@Nonnull String runFilter, @Nonnull String kindFilter, @Nullable Boolean open,
            boolean expanded) {

        /** Fresh: both filters on All, the head as the storefront says. */
        public static final View FRESH = new View(ShopSections.FILTER_ALL, ShopSections.FILTER_ALL, null, false);
    }

    // ==================== outputs ====================

    /** How far a group's reading has come: what he has, and the bound that opens the group's first row. */
    public record Progress(long current, long target) {

        /** {@code current} over {@code target}, 0 to 1. */
        public double fraction() {
            return target <= 0 ? 0.0 : Math.max(0.0, Math.min(1.0, (double) current / (double) target));
        }
    }

    /** One locked row in its group: the offer, and how many more unmet requirements it has beside its group's. */
    public record Row(@Nonnull String offerId, int alsoNeeds) {
    }

    /**
     * One group of locked rows: what opens them ({@code head}, the first row's first unmet requirement with its reading
     * left out, since {@code progress} carries it), how far he is, and its rows.
     */
    public record Group(@Nonnull String key, @Nonnull GateRefusal head, @Nullable Progress progress,
            @Nonnull List<Row> rows) {

        public Group {
            rows = List.copyOf(rows);
        }

        /** The group's head, the requirement in the shared lock line ("Requires Mining level 30"). */
        @Nonnull
        public Message heading() {
            return LockReasons.line(head);
        }

        /** How far he is ("27 / 30"), or null for a requirement with no reading to count. */
        @Nullable
        public Message meta() {
            return progress == null ? null : KitText.count(progress.current(), progress.target());
        }

        /** At least half way there: reads before the storefront's own order. */
        public boolean close() {
            return progress != null && progress.fraction() >= CLOSE;
        }
    }

    /**
     * The Locked head and what is under it: its groups in order (cut to the page's tile ceiling), how many locked rows
     * there are in all (its count), whether it is open, how many groups show before the Show more row, and how many rows
     * that row holds back (0 shows no row).
     */
    public record Locked(@Nonnull List<Group> groups, int rows, boolean open, int shownGroups, int hiddenRows) {

        public Locked {
            groups = List.copyOf(groups);
        }
    }

    /**
     * Everything the page draws apart from filters: the runs that keep rows once the locked ones left ({@code drawable},
     * which the run filter offers), the locked groups, and whether there are any.
     */
    public record Layout(@Nonnull List<Run> drawable, @Nonnull List<Group> groups, int lockedRows,
            @Nonnull Settings settings) {

        public Layout {
            drawable = List.copyOf(drawable);
            groups = List.copyOf(groups);
        }

        /** Are there locked rows to show? What adds Can buy now and Locked to the run filter. */
        public boolean hasLocked() {
            return lockedRows > 0;
        }

        /** Does nothing at all reach the page (every row hidden while locked)? */
        public boolean isEmpty() {
            return drawable.isEmpty() && groups.isEmpty();
        }
    }

    /**
     * The page as one buyer sees it under his filters: the runs drawn ({@code runs}), the Locked head (null when it is
     * not drawn), the line that says nothing can be bought now but something is locked below, how many rows the drawn
     * runs hold (the count line's "N for sale"), every row painted in paint order ({@code orderedIds}: a selection he
     * made survives while its row is among them), and the rows of those he can see ({@code selectable}, leaving out a
     * folded head's and the groups its Show more row holds back), which a fresh selection opens on.
     */
    public record Plan(@Nonnull List<Run> runs, @Nullable Locked locked, boolean nothingToBuy, int forSale,
            @Nonnull List<String> orderedIds, @Nonnull List<String> selectable, boolean lockedOnly) {

        public Plan {
            runs = List.copyOf(runs);
            orderedIds = List.copyOf(orderedIds);
            selectable = List.copyOf(selectable);
        }
    }

    // ==================== the plan ====================

    /**
     * The layout of one storefront for one buyer: the runs with their locked standing rows taken out (a run left
     * empty is dropped), and those rows grouped by what opens them, in reading order.
     *
     * @param runs   the page's runs in order (shelves, then the standing catalogue by category)
     * @param status what stands between the buyer and each offer, by offer id; a row it answers null for is buyable
     */
    @Nonnull
    public static Layout layout(@Nonnull List<Run> runs, @Nonnull Function<String, Status> status,
            @Nonnull Settings settings) {
        List<Run> drawable = new ArrayList<>(runs.size());
        Map<String, Building> groups = new LinkedHashMap<>();
        int order = 0;
        int locked = 0;
        for (Run run : runs) {
            List<String> kept = new ArrayList<>(run.offerIds().size());
            for (String id : run.offerIds()) {
                Status s = statusOf(status, id);
                if (!s.locked()) {
                    kept.add(id);
                    continue;
                }
                if (s.hiddenUntilOpen() || !settings.show()) {
                    // Secret until it opens, by the offer's own word or the storefront's.
                    continue;
                }
                if (run.kind() == ShopSections.Kind.SHELF) {
                    // A shelf is a few slots on a clock: its locked row keeps its slot and its countdown.
                    kept.add(id);
                    continue;
                }
                List<GateRefusal> refusals = s.refusals().isEmpty() ? List.of(GateRefusal.ANY_OF) : s.refusals();
                GateRefusal first = refusals.get(0);
                String key = groupKey(first);
                groups.computeIfAbsent(key, k -> new Building(k)).add(id, first, alsoNeeds(refusals), order++);
                locked++;
            }
            if (!kept.isEmpty()) {
                drawable.add(kept.size() == run.offerIds().size() ? run : new Run(run.kind(), run.id(), kept));
            }
        }
        List<Group> built = new ArrayList<>(groups.size());
        for (Building b : groups.values()) {
            built.add(b.build());
        }
        built.sort(groupOrder(groups));
        return new Layout(drawable, built, locked, settings);
    }

    /**
     * The page under the buyer's filters. A run filter naming one run keeps that run alone; Can buy now
     * ({@link ShopSections#FILTER_BUYABLE}) keeps the rows he can buy this moment, in their runs, and no Locked head;
     * Locked ({@link ShopSections#FILTER_LOCKED}) keeps only the Locked head, open with every group. The kind filter keeps
     * the rotating or the standing stock, the Locked rows counting as standing. Rows past {@code maxTiles}, the page's
     * one ceiling, are cut from the Locked groups the way the page cuts its runs, and the head still counts them.
     */
    @Nonnull
    public static Plan view(@Nonnull Layout layout, @Nonnull Function<String, Status> status, @Nonnull View view,
            int maxTiles) {
        String runFilter = CommerceText.normalize(view.runFilter());
        boolean lockedOnly = layout.hasLocked() && ShopSections.FILTER_LOCKED.equals(runFilter);
        boolean buyableOnly = layout.hasLocked() && ShopSections.FILTER_BUYABLE.equals(runFilter);
        String runPick = lockedOnly || buyableOnly ? ShopSections.FILTER_ALL : view.runFilter();

        List<Run> runs = new ArrayList<>();
        List<String> orderedIds = new ArrayList<>();
        if (!lockedOnly) {
            for (Run run : layout.drawable()) {
                if (!ShopSections.runMatches(run.kind(), run.id(), runPick, view.kindFilter())) {
                    continue;
                }
                Run shown = buyableOnly ? readyOnly(run, status) : run;
                if (shown == null) {
                    continue;
                }
                runs.add(shown);
                orderedIds.addAll(shown.offerIds());
            }
        }
        int forSale = orderedIds.size();
        List<String> selectable = new ArrayList<>(orderedIds);

        Locked locked = null;
        boolean standingKept = !ShopSections.KIND_ROTATING.equals(CommerceText.normalize(view.kindFilter()));
        boolean allRuns = CommerceText.normalize(runPick).isEmpty()
                || ShopSections.FILTER_ALL.equals(CommerceText.normalize(runPick));
        if (layout.hasLocked() && standingKept && allRuns && !buyableOnly) {
            int budget = Math.max(0, maxTiles - Math.min(forSale, maxTiles));
            locked = lockedSection(layout, view, lockedOnly || runs.isEmpty(), lockedOnly, budget);
            for (int g = 0; g < locked.groups().size(); g++) {
                boolean seen = locked.open() && g < locked.shownGroups();
                for (Row row : locked.groups().get(g).rows()) {
                    orderedIds.add(row.offerId());
                    if (seen) {
                        selectable.add(row.offerId());
                    }
                }
            }
        }
        boolean nothingToBuy = locked != null && runs.isEmpty() && !lockedOnly;
        return new Plan(runs, locked, nothingToBuy, forSale, orderedIds, selectable, lockedOnly);
    }

    /** {@link #layout} then {@link #view}, for a caller with both in hand. */
    @Nonnull
    public static Plan of(@Nonnull List<Run> runs, @Nonnull Function<String, Status> status,
            @Nonnull Settings settings, @Nonnull View view, int maxTiles) {
        return view(layout(runs, status, settings), status, view, maxTiles);
    }

    /**
     * The identity rows share a group under: one reading of a named factor with a lower bound (or with an upper one) is
     * one group whatever bound each row asks, so a skill's whole shelf reads under its level; every other requirement
     * groups by what its line says ({@link RefusalLines#dedupeKey(GateRefusal)}: a quest by the quest, a rank by the
     * rank, every requirement no file names into the one generic group).
     */
    @Nonnull
    static String groupKey(@Nonnull GateRefusal refusal) {
        if (isReading(refusal)) {
            return "reading:" + lower(refusal.factorId()) + "@" + lower(refusal.param())
                    + (refusal.min() != null ? ">" : "<");
        }
        return RefusalLines.dedupeKey(refusal);
    }

    // ==================== helpers ====================

    /** A factor bound a file names, on a reading that is no membership: the kind a group can count along. */
    private static boolean isReading(@Nonnull GateRefusal refusal) {
        return refusal.kind() == GateRefusal.Kind.FACTOR && refusal.factorId() != null
                && !refusal.factorId().isBlank() && !RefusalLines.isMemberFactor(refusal.factorId())
                && (refusal.min() != null || refusal.max() != null) && RefusalLines.isSpecific(refusal);
    }

    /** How many more unmet requirements beside the first, each counted once by what its line says. */
    private static int alsoNeeds(@Nonnull List<GateRefusal> refusals) {
        Set<String> seen = new LinkedHashSet<>();
        for (GateRefusal refusal : refusals) {
            if (refusal != null) {
                seen.add(RefusalLines.dedupeKey(refusal));
            }
        }
        return Math.max(0, seen.size() - 1);
    }

    /** How far a requirement's reading has come, or null when it counts nothing (a presence check, no reading). */
    @Nullable
    static Progress progressOf(@Nonnull GateRefusal refusal) {
        if (!isReading(refusal) || refusal.min() == null || refusal.value() == null) {
            return null;
        }
        double target = refusal.min();
        double current = refusal.value();
        if (!Double.isFinite(target) || !Double.isFinite(current) || target <= 1.0 || target != Math.floor(target)
                || current >= target) {
            return null;
        }
        return new Progress((long) Math.max(0.0, Math.floor(current)), (long) target);
    }

    /** {@code refusal} with the reading it resolved left out: a head names the requirement, its meta the progress. */
    @Nonnull
    private static GateRefusal withoutReading(@Nonnull GateRefusal refusal) {
        if (refusal.value() == null) {
            return refusal;
        }
        return new GateRefusal(refusal.kind(), refusal.factorId(), refusal.param(), refusal.min(), refusal.max(), null,
                refusal.questId(), refusal.customKindId(), refusal.children());
    }

    /**
     * The Locked head under the buyer's word: open as he last pressed it, else as the storefront says, else open when
     * nothing stands above it ({@code nothingAbove}: no run drawn, or the Locked run chosen), since then it folds away
     * nothing; every group showing under the Locked run or once he pressed Show more. The head and its count are drawn
     * even when the runs above already fill the page's tile ceiling and no group fits under it: the count still says
     * what is locked, and the Locked run shows it.
     */
    @Nonnull
    private static Locked lockedSection(@Nonnull Layout layout, @Nonnull View view, boolean nothingAbove,
            boolean lockedOnly, int budget) {
        List<Group> cut = new ArrayList<>();
        int left = budget;
        for (Group group : layout.groups()) {
            if (left <= 0) {
                break;
            }
            List<Row> rows = group.rows().subList(0, Math.min(group.rows().size(), left));
            left -= rows.size();
            cut.add(rows.size() == group.rows().size() ? group
                    : new Group(group.key(), group.head(), group.progress(), rows));
        }
        Settings settings = layout.settings();
        boolean open = lockedOnly || (view.open() != null ? view.open() : settings.startOpen() || nothingAbove);
        int shown = lockedOnly || view.expanded() || settings.preview() <= 0
                ? cut.size() : Math.min(cut.size(), settings.preview());
        int hidden = 0;
        for (int g = shown; g < cut.size(); g++) {
            hidden += cut.get(g).rows().size();
        }
        return new Locked(cut, layout.lockedRows(), open, shown, hidden);
    }

    /** A run with only the rows he can buy this moment, or null when none is left. */
    @Nullable
    private static Run readyOnly(@Nonnull Run run, @Nonnull Function<String, Status> status) {
        List<String> ready = new ArrayList<>(run.offerIds().size());
        for (String id : run.offerIds()) {
            if (statusOf(status, id).ready()) {
                ready.add(id);
            }
        }
        if (ready.isEmpty()) {
            return null;
        }
        return ready.size() == run.offerIds().size() ? run : new Run(run.kind(), run.id(), ready);
    }

    @Nonnull
    private static Status statusOf(@Nonnull Function<String, Status> status, @Nonnull String id) {
        Status s = status.apply(id);
        return s == null ? Status.READY : s;
    }

    /**
     * Close groups first, the nearest first; then the storefront's own order, by each group's first row. Ties keep
     * the storefront's order.
     */
    @Nonnull
    private static Comparator<Group> groupOrder(@Nonnull Map<String, Building> building) {
        return Comparator.comparingInt((Group g) -> g.close() ? 0 : 1)
                .thenComparingDouble(g -> g.close() ? -g.progress().fraction() : 0.0)
                .thenComparingInt(g -> building.get(g.key()).firstOrder);
    }

    @Nonnull
    private static String lower(@Nullable String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }

    /** A group while its rows are gathered: each row with the requirement it sits under and its place in the shop. */
    private static final class Building {

        private record Entry(@Nonnull String offerId, @Nonnull GateRefusal first, int alsoNeeds, int order) {
        }

        @Nonnull private final String key;
        private final List<Entry> entries = new ArrayList<>();
        private int firstOrder = Integer.MAX_VALUE;

        Building(@Nonnull String key) {
            this.key = key;
        }

        void add(@Nonnull String offerId, @Nonnull GateRefusal first, int alsoNeeds, int order) {
            entries.add(new Entry(offerId, first, alsoNeeds, order));
            firstOrder = Math.min(firstOrder, order);
        }

        /** The rows in the order their bounds open (a lower Min first, a higher Max first), then the shop's order. */
        @Nonnull
        Group build() {
            List<Entry> sorted = new ArrayList<>(entries);
            sorted.sort(Comparator.comparingDouble((Entry e) -> boundRank(e.first())).thenComparingInt(Entry::order));
            List<Row> rows = new ArrayList<>(sorted.size());
            for (Entry entry : sorted) {
                rows.add(new Row(entry.offerId(), entry.alsoNeeds()));
            }
            GateRefusal nearest = sorted.get(0).first();
            return new Group(key, withoutReading(nearest), progressOf(nearest), rows);
        }

        private static double boundRank(@Nonnull GateRefusal refusal) {
            if (!isReading(refusal)) {
                return 0.0;
            }
            if (refusal.min() != null) {
                return refusal.min();
            }
            return refusal.max() == null ? 0.0 : -refusal.max();
        }
    }
}
