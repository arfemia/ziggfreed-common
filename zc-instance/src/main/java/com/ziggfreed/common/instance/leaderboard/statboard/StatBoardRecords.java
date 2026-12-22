package com.ziggfreed.common.instance.leaderboard.statboard;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.counter.CounterMap;
import com.ziggfreed.common.i18n.ContentKeys;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.instance.leaderboard.Leaderboard;
import com.ziggfreed.common.instance.leaderboard.LeaderboardBucketTab;
import com.ziggfreed.common.instance.leaderboard.LeaderboardEntry;
import com.ziggfreed.common.instance.leaderboard.LeaderboardPageDeps;
import com.ziggfreed.common.instance.leaderboard.LeaderboardSplit;
import com.ziggfreed.common.instance.leaderboard.RecordsBoard;
import com.ziggfreed.common.instance.leaderboard.StatColumnDef;
import com.ziggfreed.common.occurrence.OccurrenceSource;
import com.ziggfreed.common.occurrence.Occurrences;
import com.ziggfreed.common.ui.menu.MenuSlot;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The stat board on Records: its sections as the first row of tabs, each with its own columns, and its
 * periods under them. A section shows only the lines the {@link StatBoardSource} gives a column, a
 * {@code Stat/*} line standing for every line the source names for that stat, at most
 * {@value StatColumnDef#MAX_STAT_COLUMNS}; a section left with none shows no tab; a range shows its tab from
 * the moment it starts; a season shows one tab per run, while it is live and after it ends for as long as
 * the board keeps it; a marked period (the Today tab) shows only on a section whose lines it holds now
 * ({@link #sectionRows}). The page shows the Stats view alone, with no "All" tab on either row, since
 * neither sections nor periods add up. A section split in code ({@link StatSplit}) adds its row of groups and
 * its picker of single things under its tab, and a picked thing's row of variants under that (the Bosses tab's,
 * {@link StatBoardBossFights}: groups of bosses, a boss per pick, its party sizes as variants).
 *
 * <p>A tab reads the period's window at the board's own time ({@link StatClock}) each time the page
 * builds, so a page left open across a turnover reads the new window at its next click. As Records opens,
 * the opener's native readings are set first ({@link #opening}), so their own numbers stand as of now.
 */
@Internal
public final class StatBoardRecords implements RecordsBoard {

    /** The one stat board on Records. */
    public static final StatBoardRecords INSTANCE = new StatBoardRecords();

    /** The board's own season tab name, under {@link StatBoardMessages#PREFIX}, for a season naming none. */
    private static final String SEASON_NAME = "period.season";

    /**
     * The picture of a section tab whose file names no {@code Icon} and belongs to no event that has one: copper
     * bars, a nod to a bar chart, as the Achievements tab's Statistics view is pictured.
     */
    static final String PICTURE = "Ingredient_Bar_Copper";

    /** What separates a split stat from its group in a group's sum key ({@code Kills+BEASTS}). */
    private static final String SUM = "+";

    /**
     * What separates a split stat from a thing of several lines in its fold's key, and the thing from its variant
     * ({@code Encounters_Won~Horseman~2}), so a fold's key is never a group's or a stored line's.
     */
    private static final String FOLD = "~";

    private StatBoardRecords() {
    }

    /**
     * Whether Records has anything to open: the board is on, some section has a column, and the period row holds a
     * tab. Asked on every paint of the menu's rail, so it resolves no split and scans no recorded line, as
     * {@link #deps} does for the open; it answers what {@code deps() != null} would.
     */
    @Override
    public boolean shows() {
        Leaderboard board = StatBoard.board();
        StatBoardSource source = StatBoard.source();
        if (board == null || !source.enabled()) {
            return false;
        }
        boolean column = false;
        for (StatSection section : StatSectionConfig.getInstance().sections()) {
            if (!columnsOf(section, source).isEmpty()) {
                column = true;
                break;
            }
        }
        return column && hasPeriodTab(board);
    }

    /**
     * Whether the period row holds a tab now: a period reading a window (All Time always does), else a season run the
     * row shows ({@link #periodTabs}, which asks the calendar only when no plain period answers).
     */
    private static boolean hasPeriodTab(@Nonnull Leaderboard board) {
        Instant now = StatClock.now();
        for (StatPeriod period : StatPeriodConfig.getInstance().periods()) {
            if (period.marked() == null && period.kind() != PeriodKind.SEASON_RUN && period.readKey(now) != null) {
                return true;
            }
        }
        return !periodTabs(board).isEmpty();
    }

    /** The opener's native readings go on the board first ({@link StatBoard#refresh}). */
    @Override
    public void opening(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        StatBoard.refresh(store, ref);
    }

    @Override
    @Nullable
    public LeaderboardPageDeps deps() {
        Leaderboard board = StatBoard.board();
        StatBoardSource source = StatBoard.source();
        if (board == null || !source.enabled()) {
            return null;
        }
        List<LeaderboardBucketTab> sectionTabs = new ArrayList<>();
        Map<String, List<StatColumnDef>> columns = new LinkedHashMap<>();
        Map<String, String> pictures = new LinkedHashMap<>();
        Map<String, Message> hints = new LinkedHashMap<>();
        OccurrenceSource events = Occurrences.source();
        StatSectionConfig config = StatSectionConfig.getInstance();
        for (StatSection section : config.sections()) {
            List<StatColumnDef> shown = columnsOf(section, source);
            if (!shown.isEmpty()) {
                sectionTabs.add(new LeaderboardBucketTab(section.id(),
                        name(sectionNameKey(section, events), section.id())));
                columns.put(section.id(), shown);
                pictures.put(section.id(), sectionPicture(section, config, events));
                hints.put(section.id(), hint(config.hintKeyOf(section.id())));
            }
        }
        List<LeaderboardBucketTab> periodTabs = periodTabs(board);
        if (sectionTabs.isEmpty() || periodTabs.isEmpty()) {
            return null;
        }
        Map<String, LeaderboardSplit> splits = new LinkedHashMap<>();
        String allTime = allTimeTab(periodTabs);
        for (LeaderboardBucketTab tab : sectionTabs) {
            StatSplit split = config.splitOf(tab.bucketKey());
            LeaderboardSplit shown = split == null ? null
                    : split(split, source, allTime, columns.getOrDefault(tab.bucketKey(), List.of()));
            if (shown != null) {
                splits.put(tab.bucketKey(), shown);
            }
        }
        return new LeaderboardPageDeps(board, sectionTabs, periodTabs, List.of(), StatBoardMessages.INSTANCE,
                (section, period) -> bucketOf(period))
                .withTabsByPrimary(sectionRows(board, sectionTabs))
                .withColumnsByPrimary(columns)
                .withPrimaryPictures(pictures)
                .withPrimaryHints(hints)
                .withSplits(splits)
                .withoutAllTabs()
                .statsOnly()
                .withMenuTab(MenuSlot.RECORDS.id());
    }

    /**
     * A section's split as Records shows it ({@link StatSplit}): each group a choice whose columns fold its things'
     * lines ({@link StatSplit#groupColumns}), each thing a pick whose columns fold its own lines, each of its variants
     * one folding the variant's lines, a line the source gives no column left out, and a group, a thing or a variant
     * left with none hidden; the things of a group with a blank id are offered under the first choice alone. A fold
     * reads each stat's lines its own way ({@link StatBoardSource#combineOf}), and a thing or a variant of one line
     * reads that line as it is. A split naming periodic stats ({@link StatSplit#offAllTime}) ranks them on every
     * period but {@code allTime}, read the same way: on the first choice their totals and then the section's own
     * columns ({@code own}) that count into a window, beside each name the meta figure from All Time. Otherwise it is
     * pinned to {@code allTime} when every split stat holds all-time numbers alone (a gauge), so a week never reads
     * empty. Null when nothing is left, or the groups could not be read.
     */
    @Nullable
    static LeaderboardSplit split(@Nonnull StatSplit split, @Nonnull StatBoardSource source,
                                  @Nullable String allTime, @Nonnull List<StatColumnDef> own) {
        List<StatSplit.Group> groups;
        try {
            groups = split.groups().get();
        } catch (RuntimeException e) {
            SafeLog.warn("[statboard] a section's split could not list its groups, so its tab shows none", e);
            return null;
        }
        if (groups == null || split.columns().isEmpty()) {
            return null;
        }
        StatSplit.Meta meta = split.meta();
        boolean periodic = false;
        List<LeaderboardSplit.Choice> choices = new ArrayList<>();
        List<LeaderboardSplit.Pick> ungrouped = new ArrayList<>();
        for (StatSplit.Group group : groups) {
            if (group == null) {
                continue;
            }
            List<LeaderboardSplit.Pick> picks = new ArrayList<>();
            for (StatSplit.Thing thing : group.things()) {
                LeaderboardSplit.Pick pick = thing == null ? null : pickOf(split, thing, source);
                if (pick != null) {
                    picks.add(pick);
                    periodic |= !pick.periodic().columns().isEmpty();
                }
            }
            if (group.id().isBlank()) {
                // A group with no id has no segment: its things show under the first choice alone.
                ungrouped.addAll(picks);
                continue;
            }
            List<StatColumnDef> sums = groupSums(split.groupColumns(), group, source);
            if (!picks.isEmpty() && !sums.isEmpty()) {
                choices.add(new LeaderboardSplit.Choice(group.id(), group.label(), sums, picks,
                        new LeaderboardSplit.Periodic(groupSums(split.periodic(), group, source),
                                meta == null ? null : groupSum(meta.stat(), null, meta.partsOver(), group, source))));
            }
        }
        if (choices.isEmpty() && ungrouped.isEmpty()) {
            return null;
        }
        List<StatColumnDef> first = firstPeriodic(split.periodic(), own, source);
        if (periodic || !first.isEmpty()) {
            LeaderboardSplit.Periodic firstView = new LeaderboardSplit.Periodic(first,
                    meta == null ? null : columnOf(meta.stat(), source));
            return new LeaderboardSplit(split.allLabel(), split.pickAllLabel(), choices, split.shows(), null,
                    new LeaderboardSplit.Periods(allTime, firstView, meta == null ? null : meta.words()), ungrouped,
                    split.variantAllLabel());
        }
        boolean allTimeOnly = true;
        for (StatSplit.Column column : split.columns()) {
            allTimeOnly &= allTimeOnly(column.stat(), source);
        }
        for (StatSplit.Column column : split.groupColumns()) {
            allTimeOnly &= allTimeOnly(column.stat(), source);
        }
        return new LeaderboardSplit(split.allLabel(), split.pickAllLabel(), choices, split.shows(),
                allTimeOnly ? allTime : null, null, ungrouped, split.variantAllLabel());
    }

    /**
     * {@code thing} as a pick: its columns over its lines, what it shows off All Time over the same lines, and each
     * variant the source gives a column folding the variant's own lines; null when none of its columns has one.
     */
    @Nullable
    private static LeaderboardSplit.Pick pickOf(@Nonnull StatSplit split, @Nonnull StatSplit.Thing thing,
                                                @Nonnull StatBoardSource source) {
        List<StatColumnDef> lines = thingColumns(split.columns(), thing.id(), thing.lines(), source);
        if (lines.isEmpty()) {
            return null;
        }
        List<LeaderboardSplit.Variant> variants = new ArrayList<>();
        for (StatSplit.Variant variant : thing.variants()) {
            if (variant == null || variant.id().isBlank()) {
                continue;
            }
            String name = thing.id() + FOLD + variant.id();
            List<StatColumnDef> own = thingColumns(split.columns(), name, variant.lines(), source);
            if (!own.isEmpty()) {
                variants.add(new LeaderboardSplit.Variant(variant.id(), variant.label(), own,
                        periodicOf(split, name, variant.lines(), source)));
            }
        }
        return new LeaderboardSplit.Pick(thing.id(), thing.label(), lines,
                periodicOf(split, thing.id(), thing.lines(), source), variants);
    }

    /** What a thing or a variant named {@code name} shows off All Time: its periodic columns and its meta, over {@code lines}. */
    @Nonnull
    private static LeaderboardSplit.Periodic periodicOf(@Nonnull StatSplit split, @Nonnull String name,
                                                        @Nonnull List<String> lines, @Nonnull StatBoardSource source) {
        StatSplit.Meta meta = split.meta();
        return new LeaderboardSplit.Periodic(thingColumns(split.periodic(), name, lines, source),
                meta == null ? null : fold(meta.stat(), null, meta.partsOver(), name, lines, source));
    }

    /**
     * The first choice's columns off All Time: each periodic stat's total the source gives a column, under the
     * split's label, then each of the section's own columns whose stat counts into a window (a gauge's would read
     * nothing there). Empty when no periodic stat has a column.
     */
    @Nonnull
    private static List<StatColumnDef> firstPeriodic(@Nonnull List<StatSplit.Column> periodic,
                                                     @Nonnull List<StatColumnDef> own,
                                                     @Nonnull StatBoardSource source) {
        List<StatColumnDef> out = new ArrayList<>();
        for (StatSplit.Column column : periodic) {
            StatColumnDef total = columnOf(column.stat(), source);
            if (total != null) {
                out.add(relabelled(total, column.label()));
            }
        }
        if (out.isEmpty()) {
            return out;
        }
        for (StatColumnDef column : own) {
            String key = column.statKey();
            int slash = key.indexOf('/');
            if (!allTimeOnly(slash < 0 ? key : key.substring(0, slash), source) && !holds(out, key)) {
                out.add(column);
            }
        }
        return out;
    }

    /** Whether {@code columns} already hold one keyed {@code key}. */
    private static boolean holds(@Nonnull List<StatColumnDef> columns, @Nonnull String key) {
        for (StatColumnDef column : columns) {
            if (column.statKey().equals(key)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The columns of a thing or a variant named {@code name}: each stat's {@code lines} the source gives a column,
     * folded ({@link #fold}), under the split's label.
     */
    @Nonnull
    private static List<StatColumnDef> thingColumns(@Nonnull List<StatSplit.Column> stats, @Nonnull String name,
                                                    @Nonnull List<String> lines, @Nonnull StatBoardSource source) {
        List<StatColumnDef> out = new ArrayList<>();
        for (StatSplit.Column column : stats) {
            StatColumnDef folded = fold(column.stat(), column.label(), column.partsOver(), name, lines, source);
            if (folded != null) {
                out.add(folded);
            }
        }
        return out;
    }

    /**
     * Stat {@code stat}'s {@code lines} that the source gives a column, as one column under {@code label} (the lines'
     * own when null): a single line as it is, several folded past {@code partsOver} as the page builds, the stat's own
     * way ({@link #combineOf}), named by the stat and {@code name}; null when none has one.
     */
    @Nullable
    private static StatColumnDef fold(@Nonnull String stat, @Nullable Message label, long partsOver,
                                      @Nonnull String name, @Nonnull List<String> lines,
                                      @Nonnull StatBoardSource source) {
        List<String> parts = new ArrayList<>();
        StatColumnDef format = null;
        for (String line : lines) {
            StatColumnDef column = columnOf(lineOf(stat, line), source);
            if (column != null) {
                parts.add(column.statKey());
                format = column;
            }
        }
        if (format == null) {
            return null;
        }
        if (parts.size() == 1) {
            return label == null ? format : relabelled(format, label);
        }
        // Named by the stat and the thing, a key no stored line can be (no '/' before the thing).
        return StatColumnDef.folding(stat + FOLD + name, label != null ? label : format.label(), format.format(),
                format.ascending(), parts, partsOver, combineOf(stat, source));
    }

    /** A group's columns: each stat's lines over the group's things folded, a stat with none left out. */
    @Nonnull
    private static List<StatColumnDef> groupSums(@Nonnull List<StatSplit.Column> stats, @Nonnull StatSplit.Group group,
                                                 @Nonnull StatBoardSource source) {
        List<StatColumnDef> out = new ArrayList<>();
        for (StatSplit.Column column : stats) {
            StatColumnDef sum = groupSum(column.stat(), column.label(), column.partsOver(), group, source);
            if (sum != null) {
                out.add(sum);
            }
        }
        return out;
    }

    /**
     * Stat {@code stat}'s lines over every line of {@code group}'s things that the source gives a column, folded past
     * {@code partsOver} as the page builds, the stat's own way ({@link #combineOf}: a count's lines summed), under
     * {@code label} (the lines' own when null); null when none has one.
     */
    @Nullable
    private static StatColumnDef groupSum(@Nonnull String stat, @Nullable Message label, long partsOver,
                                          @Nonnull StatSplit.Group group, @Nonnull StatBoardSource source) {
        List<String> parts = new ArrayList<>();
        StatColumnDef format = null;
        for (StatSplit.Thing thing : group.things()) {
            if (thing == null) {
                continue;
            }
            for (String line : thing.lines()) {
                StatColumnDef column = columnOf(lineOf(stat, line), source);
                if (column != null) {
                    parts.add(column.statKey());
                    format = column;
                }
            }
        }
        // Named by the stat and the group, a key no stored line can be (no '/' before the group).
        return format == null ? null : StatColumnDef.folding(stat + SUM + group.id(),
                label != null ? label : format.label(), format.format(), format.ascending(), parts, partsOver,
                combineOf(stat, source));
    }

    /** How {@code stat}'s lines fold, as the source says; a source that throws adds them up. */
    @Nonnull
    private static StatColumnDef.Combine combineOf(@Nonnull String stat, @Nonnull StatBoardSource source) {
        try {
            StatColumnDef.Combine combine = source.combineOf(stat);
            return combine == null ? StatColumnDef.Combine.SUM : combine;
        } catch (RuntimeException e) {
            return StatColumnDef.Combine.SUM;
        }
    }

    /** Stat {@code stat}'s line for {@code thing}. */
    @Nonnull
    private static String lineOf(@Nonnull String stat, @Nonnull String thing) {
        return stat + "/" + thing;
    }

    /** {@code line} under {@code label}, the split's name for its column. */
    @Nonnull
    private static StatColumnDef relabelled(@Nonnull StatColumnDef line, @Nonnull Message label) {
        return new StatColumnDef(line.statKey(), label, line.format(), line.ascending());
    }

    /** Whether the source says {@code stat} holds all-time numbers alone; a source that throws says no. */
    private static boolean allTimeOnly(@Nonnull String stat, @Nonnull StatBoardSource source) {
        try {
            return source.allTimeOnly(stat);
        } catch (RuntimeException e) {
            return false;
        }
    }

    /** The period row's All Time tab (its period's id), or null when the row holds none. */
    @Nullable
    private static String allTimeTab(@Nonnull List<LeaderboardBucketTab> periodTabs) {
        for (StatPeriod period : StatPeriodConfig.getInstance().periods()) {
            if (period.kind() != PeriodKind.ALL_TIME) {
                continue;
            }
            for (LeaderboardBucketTab tab : periodTabs) {
                if (tab.bucketKey().equals(period.id())) {
                    return tab.bucketKey();
                }
            }
        }
        return null;
    }

    /**
     * The item a section's tab is pictured by: its file's {@code Icon}, else, for a section generated for a
     * calendar event, the event's own picture, else {@link #PICTURE}. Read as each page builds, as the name is.
     */
    @Nonnull
    static String sectionPicture(@Nonnull StatSection section, @Nonnull StatSectionConfig config,
                                 @Nonnull OccurrenceSource events) {
        String icon = config.iconOf(section.id());
        if (icon == null && section.event() != null) {
            try {
                String eventIcon = events.icon(section.event());
                icon = eventIcon == null || eventIcon.isBlank() ? null : eventIcon.trim();
            } catch (RuntimeException e) {
                icon = null;
            }
        }
        return icon != null ? icon : PICTURE;
    }

    /**
     * A tab's line on how to get on its board: its section's {@code HintKey} as the client resolves it, else the
     * board's own line, which says anything in the columns counts.
     */
    @Nonnull
    static Message hint(@Nullable String hintKey) {
        return hintKey != null ? Message.translation(ContentKeys.resolved(hintKey)) : StatBoardMessages.hint();
    }

    /**
     * The columns {@code section} shows: each line the source gives one, in the file's order, a
     * {@code Stat/*} line standing for every line the source names for that stat, at most four in all.
     */
    @Nonnull
    private static List<StatColumnDef> columnsOf(@Nonnull StatSection section, @Nonnull StatBoardSource source) {
        List<StatColumnDef> out = new ArrayList<>();
        for (String written : section.lines()) {
            for (String line : linesOf(written, source)) {
                if (out.size() >= StatColumnDef.MAX_STAT_COLUMNS) {
                    return out;
                }
                StatColumnDef column = columnOf(line, source);
                if (column != null) {
                    out.add(column);
                }
            }
        }
        return out;
    }

    /** The lines {@code written} stands for: itself, or for {@code Stat/*} each line the source names now. */
    @Nonnull
    private static List<String> linesOf(@Nonnull String written, @Nonnull StatBoardSource source) {
        String stat = StatSection.everyLineOf(written);
        if (stat == null) {
            return List.of(written);
        }
        try {
            return source.everyLine(stat);
        } catch (RuntimeException e) {
            SafeLog.warn("[statboard] the stat source could not list the lines of '" + written + "', so it shows no"
                    + " column", e);
            return List.of();
        }
    }

    /** The source's column for {@code line}; a source that throws gives it none, and says so. */
    @Nullable
    static StatColumnDef columnOf(@Nonnull String line, @Nonnull StatBoardSource source) {
        try {
            return source.column(line);
        } catch (RuntimeException e) {
            SafeLog.warn("[statboard] the stat source could not describe '" + line + "', so it shows no column", e);
            return null;
        }
    }

    /**
     * The period row: one tab per period that reads a window now, keyed by the period's id so a page left
     * open across a turnover reads the new window, and one per run a season shows, keyed by that run's own
     * bucket, which never moves. Every section shares it; a marked period ({@link StatPeriod#marked}) is never on
     * it ({@link #sectionRows}).
     */
    @Nonnull
    static List<LeaderboardBucketTab> periodTabs(@Nonnull Leaderboard board) {
        return periodTabs(board, null);
    }

    /**
     * Each section's own period row where it differs from the shared one: the shared row with each marked period
     * ({@link StatPeriod#marked}) whose running window holds a line the section marks so ({@link StatSectionConfig#mark}),
     * in the periods' order. A section marking nothing, or holding no such line now, is left out and shows the shared
     * row, as does every section on a server whose marked periods hold nothing.
     */
    @Nonnull
    static Map<String, List<LeaderboardBucketTab>> sectionRows(@Nonnull Leaderboard board,
            @Nonnull List<LeaderboardBucketTab> sectionTabs) {
        Map<String, List<LeaderboardBucketTab>> rows = new LinkedHashMap<>();
        StatSectionConfig config = StatSectionConfig.getInstance();
        for (LeaderboardBucketTab tab : sectionTabs) {
            String section = tab.bucketKey();
            if (config.marksAny(section) && holdsMarked(board, section)) {
                rows.put(section, periodTabs(board, section));
            }
        }
        return rows;
    }

    /** Whether some marked period's running window holds a line {@code section} marks for it. */
    private static boolean holdsMarked(@Nonnull Leaderboard board, @Nonnull String section) {
        Instant now = StatClock.now();
        for (StatPeriod period : StatPeriodConfig.getInstance().periods()) {
            if (period.marked() != null && period.kind() != PeriodKind.SEASON_RUN
                    && holds(board, period.readKey(now), section, period.marked())) {
                return true;
            }
        }
        return false;
    }

    /** Whether bucket {@code bucket} holds a line {@code section} marks with {@code mark}; false for no bucket. */
    private static boolean holds(@Nonnull Leaderboard board, @Nullable String bucket, @Nonnull String section,
            @Nonnull String mark) {
        if (bucket == null) {
            return false;
        }
        StatSectionConfig config = StatSectionConfig.getInstance();
        for (LeaderboardEntry entry : board.forBucket(bucket).values()) {
            CounterMap counters = entry == null ? null : entry.counters;
            if (counters == null) {
                continue;
            }
            for (String key : counters.keys()) {
                if (config.marks(section, key, mark)) {
                    return true;
                }
            }
        }
        return false;
    }

    /**
     * The period row of {@code section} ({@link #periodTabs(Leaderboard)} for null, the shared row): a marked period
     * joins it only when its running window holds a line the section marks for it. A marked season shows no tab.
     */
    @Nonnull
    private static List<LeaderboardBucketTab> periodTabs(@Nonnull Leaderboard board, @Nullable String section) {
        Instant now = StatClock.now();
        OccurrenceSource runs = Occurrences.source();
        Set<String> held = null;
        List<LeaderboardBucketTab> tabs = new ArrayList<>();
        for (StatPeriod period : StatPeriodConfig.getInstance().periods()) {
            if (period.marked() != null) {
                if (section != null && period.kind() != PeriodKind.SEASON_RUN
                        && holds(board, period.readKey(now), section, period.marked())) {
                    tabs.add(new LeaderboardBucketTab(period.id(), name(period.nameKey(), period.id())));
                }
                continue;
            }
            if (period.kind() != PeriodKind.SEASON_RUN) {
                if (period.readKey(now) != null) {
                    tabs.add(new LeaderboardBucketTab(period.id(), name(period.nameKey(), period.id())));
                }
                continue;
            }
            if (held == null) {
                held = board.bucketKeys();
            }
            try {
                for (String bucket : period.readKeys(now, runs, held)) {
                    PeriodWindows.Run run = period.runOf(bucket);
                    if (run != null) {
                        tabs.add(LeaderboardBucketTab.withSpans(bucket, seasonName(period, run, runs)));
                    }
                }
            } catch (RuntimeException e) {
                SafeLog.warn("[statboard] the calendar could not say which runs the season '" + period.id()
                        + "' shows, so it shows none", e);
            }
        }
        return tabs;
    }

    /**
     * The bucket the period tab {@code tab} reads now: a period's running window, or a season's run as it is;
     * empty, which holds nothing, for a period gone since.
     */
    @Nonnull
    static String bucketOf(@Nonnull String tab) {
        for (StatPeriod period : StatPeriodConfig.getInstance().periods()) {
            if (period.id().equals(tab)) {
                String key = period.readKey(StatClock.now());
                return key == null ? "" : key;
            }
            if (period.runOf(tab) != null) {
                return tab;
            }
        }
        return "";
    }

    /**
     * A season tab's name: the period's {@code NameKey} (the library's own when it names none) with the
     * event's name, a translation each player's client resolves, and the year its run belongs to. A run's
     * number never reaches a player, so every run of a year reads as that year. The tab paints it on a rich
     * button's {@code .TextSpans} ({@link LeaderboardBucketTab#withSpans}), the sink that substitutes both.
     */
    @Nonnull
    private static Message seasonName(@Nonnull StatPeriod period, @Nonnull PeriodWindows.Run run,
                                      @Nonnull OccurrenceSource runs) {
        String titleKey = runs.titleKey(run.eventId());
        Message event = titleKey != null ? ContentKeys.tr(titleKey) : Msg.raw(run.eventId());
        String nameKey = period.nameKey() != null ? period.nameKey() : StatBoardMessages.PREFIX + SEASON_NAME;
        // A year is a label, never a quantity: passed as text so no locale groups its digits (as the Almanac does).
        return Msg.key(nameKey, event, Integer.toString(run.year()));
    }

    /**
     * The key a section's tab is named by: its own {@code NameKey}, else, for a section generated for a calendar
     * event (a season page's), the event's title as the calendar has it. Read as each page builds, so a section
     * generated before the calendar loaded its events still takes the event's title. Null when neither is known,
     * and the tab shows the section's id; a calendar that throws counts as not knowing.
     */
    @Nullable
    static String sectionNameKey(@Nonnull StatSection section, @Nonnull OccurrenceSource events) {
        if (section.nameKey() != null || section.event() == null) {
            return section.nameKey();
        }
        try {
            String titleKey = events.titleKey(section.event());
            return titleKey == null || titleKey.isBlank() ? null : titleKey.trim();
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * A tab's name: its key as the client resolves it ({@link ContentKeys#resolved}, so a pack's short key, such
     * as a season page's title a generated section is named by, finds its namespace), or the id when it names none.
     */
    @Nonnull
    private static Message name(@Nullable String nameKey, @Nonnull String id) {
        return nameKey != null ? Message.translation(ContentKeys.resolved(nameKey)) : Message.raw(id);
    }
}
