package com.ziggfreed.common.stats.page;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.loot.stamp.StatGroups;
import com.ziggfreed.common.loot.stamp.StatWords;
import com.ziggfreed.common.stats.StatIndexCache;
import com.ziggfreed.common.ui.ZigPage;
import com.ziggfreed.common.ui.kit.DetailBindings;
import com.ziggfreed.common.ui.kit.DetailBlock;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.DetailPainter;
import com.ziggfreed.common.ui.kit.DetailToggle;
import com.ziggfreed.common.ui.kit.DetailView;
import com.ziggfreed.common.ui.kit.PickTile;
import com.ziggfreed.common.ui.kit.PickTilePainter;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.SegmentPainter;
import com.ziggfreed.common.ui.kit.Tone;
import com.ziggfreed.common.ui.menu.MenuFrame;
import com.ziggfreed.common.ui.menu.MenuRail;
import com.ziggfreed.common.ui.menu.MenuSlot;
import com.ziggfreed.common.ui.menu.ZigMenu;
import com.ziggfreed.common.ui.route.DestinationContext;
import com.ziggfreed.common.ui.route.Destinations;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.util.WarnOnce;

/**
 * Your Stats: what a player's stats are and what gives them. Health, stamina and mana across the top, the groups under
 * them, then every other stat something gives as a tile on the left and the picked one read on the right: its cap in
 * both numbers, everything that gives it, and, dimmed, what would and does not now, each saying what turns it on. It
 * paints what {@link StatPageSources} lists and knows no stat, group or giver itself.
 *
 * <p>Picking a tile answers in place, so the grid keeps its scroll; picking a group is another list and reopens. A giver
 * with a page of its own opens it, and Back returns here to the same stat, which this page's fields keep. Every
 * {@code handleDataEvent} exit opens a page, closes this one, repaints it or sends an empty answer.
 */
public final class StatsPage extends ZigPage<StatsEventData> {

    private static final String TEMPLATE = "Pages/ZigStatsPage.ui";
    private static final String VITALS = "#StatsVitals";
    private static final String GROUPS = "#StatsGroups";
    private static final String GRID = "#StatsGrid";
    private static final String GRID_NOTE = "#StatsNote";
    private static final String DETAIL = "#Page";

    /** The first segment: every group. */
    private static final String ALL = "all";

    /** Drawn for a stat or a giver with no picture of its own. */
    private static final Picture STAND_IN = Picture.texture("UI/Custom/Common/Glyphs/Star.png");

    private static final WarnOnce FAILURES = new WarnOnce();

    /** The stats a link asked to see first. */
    @Nonnull private final List<String> first;

    /** The entry being read, by id; null before the first paint. */
    @Nullable private String picked;

    @Nonnull private String group = ALL;

    /** The rail this build painted. */
    @Nonnull private MenuRail rail = MenuRail.EMPTY;

    /** The large tiles the live document holds, by id; null until a build has painted them. */
    @Nullable private List<String> vitalsPainted;

    /** The givers the live document lists, in the order their taps are numbered. */
    @Nonnull private List<StatPageRow> givers = List.of();

    public StatsPage(@Nonnull PlayerRef playerRef, @Nonnull List<String> first) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, StatsEventData.CODEC);
        // A retired id asks for the stat that took its place, as the sheet reads it.
        this.first = first.stream().map(StatIndexCache::currentId).toList();
        this.picked = this.first.size() == 1 ? this.first.get(0) : null;
    }

    /** What one paint shows. */
    private record Shown(@Nonnull List<StatPageEntry> vitals, @Nonnull List<String> groups,
            @Nonnull List<StatPageEntry> grid, boolean anyStat, @Nullable StatPageEntry read) {
    }

    @Override
    protected void buildPage(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd,
            @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        vitalsPainted = null;
        try {
            ZigMenu.appendThemed(cmd, TEMPLATE, MenuFrame.RAIL, "#RightPanel");
            events.addEventBinding(CustomUIEventBindingType.Activating, "#CloseButton", EventData.of("Action", "close"));
            cmd.set("#StatsTitle.TextSpans", StatPageText.line("title"));
            cmd.set("#StatsLead.TextSpans", StatPageText.line("lead"));
            rail = ZigMenu.paint(cmd, events, store, ref, store.getComponent(ref, Player.getComponentType()),
                    MenuSlot.STATS.id(), false);
            Shown shown = read(store, ref);
            List<SegmentPainter.Segment> segments = new ArrayList<>();
            for (String one : shown.groups()) {
                segments.add(new SegmentPainter.Segment(
                        one.equals(ALL) ? StatPageText.line("group.all") : StatGroups.title(one), one.equals(group),
                        false, event("group", one)));
            }
            SegmentPainter.row(cmd, events, GROUPS, segments, MenuFrame.BODY_WIDTH);
            cmd.set(GROUPS + ".Visible", shown.groups().size() > 1);
            PickTilePainter.large(cmd, events, VITALS, tiles(shown.vitals()), StatsPage::pick);
            paintBody(cmd, events, shown);
            vitalsPainted = ids(shown.vitals());
        } catch (Throwable t) {
            // A build must not throw: a reading that fails leaves the page as far as it got.
            SafeLog.warn("[stats] the Your Stats page could not be built", t);
        }
    }

    /** The picked tile lit, its numbers as they stand now, and the page beside the grid; the groups stay as built. */
    @Override
    protected boolean repaintInPlace(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        if (vitalsPainted == null) {
            return false;
        }
        Shown shown = read(store, ref);
        if (!vitalsPainted.equals(ids(shown.vitals()))) {
            return false;
        }
        PickTilePainter.repaintLarge(cmd, VITALS, tiles(shown.vitals()));
        paintBody(cmd, events, shown);
        return true;
    }

    /** The grid and the reading page, each cleared inside its own scroll group, so a build and a repaint read alike. */
    private void paintBody(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull Shown shown) {
        PickTilePainter.grid(cmd, events, GRID, tiles(shown.grid()), StatsPage::pick);
        cmd.set(GRID_NOTE + ".Visible", !shown.anyStat());
        if (!shown.anyStat()) {
            cmd.set(GRID_NOTE + ".TextSpans", StatPageText.line("where"));
        }
        StatPageEntry read = shown.read();
        cmd.set(DETAIL + ".Visible", read != null);
        if (read == null) {
            givers = List.of();
            return;
        }
        List<StatPageRow> numbered = new ArrayList<>();
        DetailPainter.paint(cmd, events, DETAIL, view(read, numbered), new DetailBindings() {
            @Override
            public EventData line(DetailBlock b, DetailLine l) {
                return event("giver", l.selectId());
            }

            @Override
            public EventData toggle(DetailToggle t) {
                return null;
            }
        }, playerRef);
        givers = List.copyOf(numbered);
    }

    /** Everything the sources list now, sorted; settles the group and the entry being read on ones that are there. */
    @Nonnull
    private Shown read(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        List<StatPageEntry> all = StatPageSources.entries(new StatPageSource.Ask(store, ref, picked));
        String there = StatPicks.read(ids(all), picked, first, StatWords::isShown);
        if (there != null && all.stream().noneMatch(entry -> entry.is(there))) {
            // One a link asked for that nothing gives: a source lists it once it is the one being read.
            all = StatPageSources.entries(new StatPageSource.Ask(store, ref, there));
        }
        List<StatPageEntry> vitals = new ArrayList<>();
        for (String id : SheetEntries.VITALS) {
            all.stream().filter(entry -> entry.is(id)).findFirst().ifPresent(vitals::add);
        }
        List<StatPageEntry> rest = new ArrayList<>(all);
        rest.removeAll(vitals);
        // Those a link asked for, then group by group, what counts before what waits, what is no stat (a track, whose
        // page opens the stats behind it) before the stats, and ids that start alike together.
        rest.sort(Comparator.comparingInt((StatPageEntry entry) -> asked(entry))
                .thenComparing(StatPageEntry::group, StatGroups.ORDER)
                .thenComparing(entry -> entry.state() == StatPageEntry.State.IDLE)
                .thenComparing(entry -> StatWords.isShown(entry.id()))
                .thenComparing(StatPageEntry::id, String.CASE_INSENSITIVE_ORDER));
        List<String> groups = new ArrayList<>();
        groups.add(ALL);
        rest.stream().map(StatPageEntry::group).distinct().sorted(StatGroups.ORDER).forEach(groups::add);
        if (!groups.contains(group)) {
            group = ALL;
        }
        List<StatPageEntry> grid = group.equals(ALL) ? rest
                : rest.stream().filter(entry -> entry.group().equals(group)).toList();

        StatPageEntry read = all.stream().filter(entry -> entry.is(there)).findFirst().orElse(null);
        if (read == null && first.size() == 1 && first.get(0).equalsIgnoreCase(picked)) {
            // The one stat a link asked for is none this page shows: it says so, and never prints the id.
            read = StatPageEntry.of(picked, StatGroups.OTHER, StatPageText.line("unlisted"), () -> StatPageDetail.EMPTY);
        }
        if (read == null) {
            read = !vitals.isEmpty() ? vitals.get(0) : rest.isEmpty() ? null : rest.get(0);
        }
        picked = read == null ? null : read.id();
        // Another source's entry (a track) is no stat, so it does not stand for one.
        return new Shown(vitals, groups, grid, rest.stream().anyMatch(entry -> StatWords.isShown(entry.id())), read);
    }

    /** Where a link asked for {@code entry}, or past them all. */
    private int asked(@Nonnull StatPageEntry entry) {
        for (int i = 0; i < first.size(); i++) {
            if (entry.is(first.get(i))) {
                return i;
            }
        }
        return first.size();
    }

    @Nonnull
    private List<PickTile> tiles(@Nonnull List<StatPageEntry> entries) {
        List<PickTile> out = new ArrayList<>();
        for (StatPageEntry entry : entries) {
            Message state = switch (entry.state()) {
                case CAPPED -> StatPageText.line("state.capped");
                case IDLE -> StatPageText.line("state.idle");
                case PLAIN -> null;
            };
            boolean idle = entry.state() == StatPageEntry.State.IDLE;
            out.add(new PickTile(entry.id(), entry.line(), entry.picture().or(STAND_IN), state,
                    idle ? Tone.BLOCKED : Tone.COLLECT, idle, entry.is(picked)));
        }
        return out;
    }

    /** The reading page of {@code read}; each giver a tap answers is added to {@code numbered} and carries its number. */
    @Nonnull
    private DetailView view(@Nonnull StatPageEntry read, @Nonnull List<StatPageRow> numbered) {
        StatPageDetail detail;
        String empty = "nothing";
        try {
            detail = Objects.requireNonNull(read.detail().get(), "its detail answered null");
        } catch (Throwable t) {
            FAILURES.warn(read.id(), "[stats] what gives '" + read.id() + "' could not be read, so the Your Stats page "
                    + "shows its number alone", t);
            detail = StatPageDetail.EMPTY;
            empty = "unread";
        }
        List<DetailBlock> blocks = new ArrayList<>();
        for (StatPageDetail.Section section : detail.sections()) {
            blocks.add(new DetailBlock(section.id(), section.title(), null,
                    section.rows().stream().map(line(section.dimmed(), numbered)).toList()));
        }
        return new DetailView(read.picture().or(STAND_IN), read.line(),
                detail.notes().isEmpty() ? null : Msg.lines(detail.notes()), null, List.of(), null, null, null,
                blocks.isEmpty() && detail.notes().isEmpty() ? StatPageText.line(empty) : null, blocks, List.of(), null);
    }

    @Nonnull
    private static Function<StatPageRow, DetailLine> line(boolean dimmed, @Nonnull List<StatPageRow> numbered) {
        return row -> {
            String number = null;
            if (row.answers()) {
                number = String.valueOf(numbered.size());
                numbered.add(row);
            }
            return DetailLine.of(row.picture().or(STAND_IN), row.name()).withCount(row.figure()).withSub(row.sub())
                    .withSelect(number).withDimmed(dimmed);
        };
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull StatsEventData data) {
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player == null) {
            answer();
            return;
        }
        if (rail.handle(data.menu, store, ref, player, this::answer)) {
            return;
        }
        switch (data.action == null ? "" : data.action) {
            case "pick" -> {
                picked = data.target;
                refresh(ref, store);
            }
            case "group" -> {
                group = data.target == null ? ALL : data.target;
                player.getPageManager().openCustomPage(ref, store, this); // REOPEN-OK: another group is another list
            }
            case "giver" -> tapped(data.target, ref, store, player);
            case "close" -> player.getPageManager().setPage(ref, store, Page.None);
            default -> answer();
        }
    }

    /** A giver's row pressed: the screen it opens, or the other stat it reads. */
    private void tapped(@Nullable String number, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull Player player) {
        StatPageRow row = null;
        for (int i = 0; i < givers.size(); i++) {
            if (String.valueOf(i).equals(number)) {
                row = givers.get(i);
            }
        }
        if (row == null) {
            answer();
        } else if (row.opens() == null) {
            picked = row.shows();
            refresh(ref, store);
        } else if (!Destinations.open(row.opens(), DestinationContext.of(store, ref, player))) {
            answer();
        }
    }

    /** An empty update, for an event nothing opened or closed for: the client always hears back. */
    private void answer() {
        sendUpdate(new UICommandBuilder(), new UIEventBuilder(), false);
    }

    @Nonnull
    private static EventData pick(@Nonnull PickTile tile) {
        return event("pick", tile.id());
    }

    @Nonnull
    private static EventData event(@Nonnull String action, @Nonnull String target) {
        return EventData.of("Action", action).append("Target", target);
    }

    @Nonnull
    private static List<String> ids(@Nonnull List<StatPageEntry> entries) {
        return entries.stream().map(StatPageEntry::id).toList();
    }
}
