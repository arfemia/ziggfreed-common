package com.ziggfreed.common.ui.menu;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Function;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.protocol.packets.interface_.CustomPage;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommand;
import com.hypixel.hytale.protocol.packets.interface_.CustomUICommandType;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.ziggfreed.common.icon.IconSpec;
import com.ziggfreed.common.ui.kit.CollectionTile;
import com.ziggfreed.common.ui.kit.LedgerBindings;
import com.ziggfreed.common.ui.kit.LedgerModel;
import com.ziggfreed.common.ui.kit.LedgerPainter;
import com.ziggfreed.common.ui.kit.LedgerRow;
import com.ziggfreed.common.ui.kit.LedgerSection;
import com.ziggfreed.common.ui.kit.Mark;
import com.ziggfreed.common.ui.kit.MetaGlyph;
import com.ziggfreed.common.ui.kit.PaintedBeforePagelag;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.Pill;
import com.ziggfreed.common.ui.kit.Progress;
import com.ziggfreed.common.ui.kit.RowAccent;
import com.ziggfreed.common.ui.kit.RowSize;
import com.ziggfreed.common.ui.kit.SegmentPainter;
import com.ziggfreed.common.ui.kit.Stat;
import com.ziggfreed.common.ui.kit.StatPainter;
import com.ziggfreed.common.ui.kit.StripCell;
import com.ziggfreed.common.ui.kit.StripPainter;
import com.ziggfreed.common.ui.kit.TilePainter;
import com.ziggfreed.common.ui.kit.Tone;
import com.ziggfreed.common.ui.kit.TrackTile;
import com.ziggfreed.common.ui.kit.WareTile;
import com.ziggfreed.common.ui.toast.ToastRenderer;

/**
 * The page-click cost harness (PAGELAG): what one fresh open of a menu page costs the server to paint and what it puts
 * on the wire, measured on the real painters with page-sized models and no client. A menu or filter click on most
 * player pages is a fresh open, so each scenario is a piece every such open sends (the menu rail, the toast, a page's
 * list or tiles at the size a live page shows). It prints, per scenario: the commands by kind, the bindings, the
 * uncompressed size of the {@code CustomPage} packet the engine would send ({@link CustomPage#computeSize()}), and the
 * paint time on the server (the median of many runs after a warm-up, in a C1-only test JVM, so slower than a live
 * server's; compare before and after, not with a live server). The two tile paints PAGELAG changed run beside their
 * earlier form ({@code ui.kit.PaintedBeforePagelag}), every scenario timed in interleaved rounds, so a before and an
 * after are read in one JVM at one moment. The same report goes to {@code build/page-cost/presentation.txt}.
 *
 * <p>It asserts no number: a timing is the machine's, and a count moves whenever a page's design does. It is a
 * measuring tool for the next round of this work, run with the module's {@code engineItemTest} (a
 * {@link UICommandBuilder}'s static init reaches the engine's item codec, which needs the engine's log manager).
 */
@Tag("engine-items")
class PageOpenCostHarnessTest {

    private static final int WARM = 60;
    private static final int RUNS = 200;

    private static final String TEX = "UI/Custom/Pages/Memories/MissingIcon.png";

    @AfterEach
    void clear() {
        ZigMenu.clearForTests();
    }

    @Test
    void measure() throws IOException {
        List<String> lines = new ArrayList<>();
        lines.add(String.format(Locale.ROOT, "%-34s %6s %6s %6s %6s %6s %9s %9s",
                "scenario", "cmds", "append", "set", "clear", "binds", "bytes", "paint_us"));
        Scenario rail = new Scenario("rail (15 rows, default palette)", PageOpenCostHarnessTest::rail);
        Scenario toast = new Scenario("toast, idle", (cmd, events) -> ToastRenderer.applyIdle(cmd));
        Scenario skillsBefore = new Scenario("skills menu body, before PAGELAG",
                (cmd, events) -> skillsBody(cmd, events, true));
        Scenario skills = new Scenario("skills menu body (27 tiles)", (cmd, events) -> skillsBody(cmd, events, false));
        Scenario quests = new Scenario("quest log list (26 rows)", PageOpenCostHarnessTest::questList);
        Scenario achievements = new Scenario("achievements overview (24 tiles)",
                PageOpenCostHarnessTest::achievementTiles);
        Scenario shopBefore = new Scenario("shop wares, before PAGELAG", (cmd, events) -> shopWares(cmd, events, true));
        Scenario shop = new Scenario("shop wares (60 tiles)", (cmd, events) -> shopWares(cmd, events, false));
        List<Scenario> parts = List.of(rail, toast, skillsBefore, skills, quests, achievements, shopBefore, shop);
        measureInterleaved(parts);
        for (Scenario s : parts) {
            lines.add(s.result.line(s.name));
        }
        lines.add("");
        lines.add("fresh opens, the pieces summed (each page's own fixed sets left out):");
        lines.add(sum("Skills menu filter click, before", rail, skillsBefore, toast));
        lines.add(sum("Skills menu filter click", rail, skills, toast));
        lines.add(sum("Quest log filter click", rail, quests, toast));
        lines.add(sum("Achievements overview click", rail, achievements, toast));
        lines.add(sum("Shop filter click, before", shopBefore, toast));
        lines.add(sum("Shop filter click", shop, toast));
        lines.add(sum("any rail page, rail+toast only", rail, toast));
        String report = String.join(System.lineSeparator(), lines);
        System.out.println(report);
        Path out = Path.of("build", "page-cost", "presentation.txt");
        Files.createDirectories(out.getParent());
        Files.writeString(out, report + System.lineSeparator(), StandardCharsets.UTF_8);
    }

    // ==================== the scenarios ====================

    /**
     * The rail a menu page paints for the MMO: its Skills heading and six tabs (Skills with its points line), the rule,
     * then the library's seven tabs (the Almanac with its season line); the Skills tab selected; zc's default palette.
     */
    private static void rail(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events) {
        ZigMenu.clearForTests();
        IconSpec icon = IconSpec.ofTexture(TEX);
        for (MenuSlot slot : MenuSlot.values()) {
            MenuEntry entry = slot.entry(Message.translation("ziggfreedcommon.menu.tab." + slot.id()), icon,
                    new ZigMenuTest.Probe(), viewer -> true);
            if (slot == MenuSlot.ALMANAC) {
                entry = entry.withSubline(viewer -> new MenuSubline(
                        Message.translation("ziggfreedcommon.almanac.rail.season"), icon));
            }
            ZigMenu.fill(slot, entry);
        }
        List<MenuEntry> mmo = new ArrayList<>();
        for (String id : List.of("mmo.overview", "mmo.class", "mmo.abilities", "mmo.boosts", "mmo.mastery",
                "mmo.admin")) {
            MenuEntry entry = new MenuEntry(id, Message.translation("mmoskilltree.ui.menu.tab." + id), icon,
                    new ZigMenuTest.Probe(), viewer -> true);
            if (id.equals("mmo.overview")) {
                entry = entry.withSubline(viewer -> new MenuSubline(
                        Message.translation("mmoskilltree.ui.skills.rail").param("0", 12), null));
            }
            mmo.add(entry);
        }
        MenuSection section = new MenuSection(Message.translation("mmoskilltree.ui.menu.section.skills"), mmo);
        ZigMenu.consumer(() -> MenuDeps.builder().section(section).build());
        ZigMenu.paint(cmd, events, ZigMenuTest.VIEWER, "mmo.overview", true);
    }

    /**
     * The Skills menu's body: three figures, the filters (six segments), the level ladder (eight rungs), and 27 skill
     * tiles under five category headings, each tile with its ten-level strip (a level spent, the level stood on, one
     * waiting, the rest ahead) and a tooltip.
     */
    private static void skillsBody(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, boolean before) {
        for (String figure : List.of("#FigureTotal", "#FigurePoints", "#FigureCaches")) {
            StatPainter.paint(cmd, figure, new Stat(Message.raw("12"), Message.translation("ui.skills.figure"),
                    Tone.COLLECT));
        }
        cmd.clear("#Filters");
        for (int i = 0; i < 6; i++) {
            SegmentPainter.append(cmd, events, "#Filters", Message.translation("ui.skills.filter." + i), i == 0,
                    false, i == 2, EventData.of("Action", "filter").append("Filter", "c" + i));
        }
        List<StripCell> rungs = new ArrayList<>();
        for (int i = 0; i < 8; i++) {
            rungs.add(new StripCell(i < 3 ? StripCell.Kind.COLLECTED : StripCell.Kind.CACHE_AHEAD, null, null,
                    Message.raw(Integer.toString(i * 25)), Message.translation("ui.skills.ladder.pays"), i == 3));
        }
        StripPainter.ladder(cmd, "#Ladder", rungs);
        cmd.clear("#Sections");
        int[] perCategory = {8, 6, 6, 4, 3};
        int skill = 0;
        for (int c = 0; c < perCategory.length; c++) {
            String grid = TilePainter.section(cmd, "#Sections", c, Message.translation("ui.skills.category." + c),
                    Message.raw("Level 140"));
            List<TrackTile> tiles = new ArrayList<>();
            for (int i = 0; i < perCategory[c]; i++, skill++) {
                tiles.add(new TrackTile("skill" + skill, Picture.texture(TEX),
                        Message.translation("mmoskilltree.skill.name." + skill),
                        Message.translation("ui.skills.tile.xp").param("0", 45).param("1", 31),
                        Message.raw("30"), new Progress(450, 1000), strip(),
                        Message.translation("ui.kit.span").param("0", 21).param("1", 30),
                        skill % 3 == 0 ? Message.translation("ui.skills.tile.points").param("0", 2) : null,
                        skill % 3 == 0 ? Tone.COLLECT : Tone.NEUTRAL,
                        skill % 7 == 0 ? Pill.of(Message.translation("ui.prestige.pill"), Tone.AVAILABLE) : null,
                        false));
            }
            Function<TrackTile, EventData> binding = tile -> EventData.of("Action", "tile").append("Skill", tile.id());
            Function<TrackTile, Message> tooltip = tile -> Message.translation("ui.prestige.next");
            if (before) {
                PaintedBeforePagelag.trackTiles(cmd, events, grid, tiles, binding, tooltip);
            } else {
                TilePainter.trackTiles(cmd, events, grid, tiles, binding, tooltip);
            }
        }
    }

    @Nonnull
    private static List<StripCell> strip() {
        List<StripCell> cells = new ArrayList<>(10);
        for (int i = 0; i < 10; i++) {
            StripCell.Kind kind = i < 7 ? StripCell.Kind.SPENT : i == 7 ? StripCell.Kind.HERE
                    : i == 8 ? StripCell.Kind.WAITING : StripCell.Kind.AHEAD;
            cells.add(StripCell.of(kind));
        }
        return cells;
    }

    /** The Quest log's list: three open sections (12, 8 and 6 quests), standard rows with meta, state and progress. */
    private static void questList(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events) {
        List<LedgerSection> sections = new ArrayList<>();
        int[] sizes = {12, 8, 6};
        int q = 0;
        for (int s = 0; s < sizes.length; s++) {
            List<LedgerRow> rows = new ArrayList<>();
            for (int r = 0; r < sizes[s]; r++, q++) {
                rows.add(new LedgerRow("quest" + q, Message.translation("quests.title." + q),
                        Message.translation("ziggfreedcommon.book.row.meta").param("0", "Kweebec Elder"),
                        Picture.texture(TEX), q % 4 == 0 ? Tone.COLLECT : Tone.ACTIVE,
                        Message.translation("ziggfreedcommon.book.state." + (q % 4 == 0 ? "collect" : "active")),
                        null, new Progress(q % 5, 5), q % 6 == 0 ? Mark.TRACKED : Mark.NONE, false,
                        MetaGlyph.NONE, RowAccent.TONE));
            }
            sections.add(new LedgerSection("section" + s, Message.translation("ziggfreedcommon.book.section." + s),
                    rows, true));
        }
        LedgerPainter.paint(cmd, events, "#List", LedgerModel.of(sections), Set.of(), "quest0", BINDINGS,
                RowSize.STANDARD, null);
    }

    /** The Achievements overview's category tiles: 24, a third complete, the rest underway, two new. */
    private static void achievementTiles(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events) {
        List<CollectionTile> tiles = new ArrayList<>();
        for (int i = 0; i < 24; i++) {
            boolean complete = i % 3 == 0;
            tiles.add(new CollectionTile("cat" + i, Message.translation("achievements.category." + i),
                    Message.translation("ui.kit.count").param("0", 12).param("1", 40), Picture.texture(TEX),
                    new Progress(12, 40), complete, null, i % 5 == 0 ? "#c8a25a" : null, i < 2));
        }
        TilePainter.collection(cmd, events, "#Tiles", tiles, tile -> EventData.of("Action", "tile")
                .append("Id", tile.id()));
    }

    /** A shop's wares: two runs of 30, a price on each, a few short, a pill on some. */
    private static void shopWares(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, boolean before) {
        cmd.clear("#Runs");
        for (int run = 0; run < 2; run++) {
            String grid = TilePainter.section(cmd, "#Runs", run, Message.translation("shop.run." + run), null);
            List<WareTile> tiles = new ArrayList<>();
            for (int i = 0; i < 30; i++) {
                tiles.add(new WareTile("w" + run + "_" + i, Message.translation("items.ware." + i + ".name"),
                        Picture.texture(TEX), Picture.texture(TEX), Message.raw(Integer.toString(10 + i)),
                        i % 7 == 0, i % 9 == 0 ? Pill.of(Message.translation("shop.pill.limit"), Tone.WAITING) : null,
                        false, false, null, run == 0 && i == 0));
            }
            Function<WareTile, EventData> binding = tile -> EventData.of("Action", "select").append("Id", tile.id());
            if (before) {
                PaintedBeforePagelag.wares(cmd, events, grid, tiles, binding);
            } else {
                TilePainter.wares(cmd, events, grid, tiles, binding);
            }
        }
    }

    private static final LedgerBindings BINDINGS = new LedgerBindings() {
        @Override
        public EventData row(LedgerSection s, LedgerRow r) {
            return EventData.of("Action", "select").append("Id", r.id());
        }

        @Override
        public EventData section(LedgerSection s) {
            return EventData.of("Action", "section").append("Id", s.id());
        }

        @Override
        public EventData showMore(LedgerSection s) {
            return EventData.of("Action", "more").append("Id", s.id());
        }
    };

    // ==================== measuring ====================

    private record Result(int commands, int appends, int sets, int clears, int bindings, int bytes, double micros) {

        @Nonnull
        String line(@Nonnull String name) {
            return String.format(Locale.ROOT, "%-34s %6d %6d %6d %6d %6d %9d %9.1f", name, commands, appends, sets,
                    clears, bindings, bytes, micros);
        }
    }

    /**
     * Time every scenario in rounds, each round running each once in turn, so a before and an after (and every piece)
     * see the same machine at the same moment: a busy neighbour slows them all alike, never one alone.
     */
    private static void measureInterleaved(@Nonnull List<Scenario> scenarios) {
        for (int i = 0; i < WARM + RUNS; i++) {
            for (Scenario s : scenarios) {
                s.runOnce(i - WARM);
            }
        }
        for (Scenario s : scenarios) {
            s.finish();
        }
    }

    private static final class Scenario {
        final String name;
        final BiConsumer<UICommandBuilder, UIEventBuilder> paint;
        final long[] times = new long[RUNS];
        UICommandBuilder last;
        UIEventBuilder lastEvents;
        Result result;

        Scenario(@Nonnull String name, @Nonnull BiConsumer<UICommandBuilder, UIEventBuilder> paint) {
            this.name = name;
            this.paint = paint;
        }

        /** One paint, timed into run {@code at} (a warm-up below 0). */
        void runOnce(int at) {
            UICommandBuilder cmd = new UICommandBuilder();
            UIEventBuilder events = new UIEventBuilder();
            long start = System.nanoTime();
            paint.accept(cmd, events);
            // What the engine does with the builders once a build returns (PageManager.openCustomPage).
            CustomUICommand[] commands = cmd.getCommands();
            events.getEvents();
            long took = System.nanoTime() - start;
            if (at >= 0) {
                times[at] = took;
            }
            if (commands.length < 0) {
                throw new AssertionError();
            }
            last = cmd;
            lastEvents = events;
        }

        void finish() {
            Arrays.sort(times);
            CustomUICommand[] commands = last.getCommands();
            int appends = 0;
            int sets = 0;
            int clears = 0;
            for (CustomUICommand command : commands) {
                if (command.type == CustomUICommandType.Append) {
                    appends++;
                } else if (command.type == CustomUICommandType.Set) {
                    sets++;
                } else if (command.type == CustomUICommandType.Clear) {
                    clears++;
                }
            }
            int bindings = lastEvents.getEvents().length;
            int bytes = new CustomPage("harness", true, true, CustomPageLifetime.CanDismiss, commands,
                    lastEvents.getEvents()).computeSize();
            result = new Result(commands.length, appends, sets, clears, bindings, bytes, times[RUNS / 2] / 1000.0);
        }
    }

    @Nonnull
    private static String sum(@Nonnull String name, @Nonnull Scenario... parts) {
        int commands = 0;
        int appends = 0;
        int sets = 0;
        int clears = 0;
        int bindings = 0;
        int bytes = 0;
        double micros = 0;
        for (Scenario s : parts) {
            Result r = s.result;
            commands += r.commands;
            appends += r.appends;
            sets += r.sets;
            clears += r.clears;
            bindings += r.bindings;
            bytes += r.bytes;
            micros += r.micros;
        }
        return new Result(commands, appends, sets, clears, bindings, bytes, micros).line(name);
    }
}
