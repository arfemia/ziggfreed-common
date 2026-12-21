package com.ziggfreed.common.objectives.trainer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.objectives.book.ObjectiveBookMenu;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackService;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackCategoryConfig;
import com.ziggfreed.common.ui.kit.LedgerRow;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.StepTile;
import com.ziggfreed.common.ui.kit.StripCell;
import com.ziggfreed.common.ui.kit.Tone;
import com.ziggfreed.common.ui.kit.TrackTile;
import com.ziggfreed.common.util.SafeLog;

/**
 * What a trainer's page shows, read once per build: every part its trainer block places (or every registered part)
 * asked for its offers, then each entry filed on a tile, the tile of the track it names (a skill), else its part's own
 * tile, so a skill's lessons, the quests about it and its services read together, and a thing about no skill gets a
 * tile of its own. The skills in the tracks' own order, then the parts' own tiles in the order the parts are laid out;
 * the filter across the top (everything, what is ready now, or one category of skills where the tiles span more than
 * one); and the tile being read: the one the player picked while it is still offered (shown whatever the filter, so a
 * Learn never moves the page off it), else the first with something ready, else the first. The page paints it and
 * answers every click from it, never from a recomputed list. Also the one place the page document's ids are spelled.
 *
 * <p>The grouping ({@link #plan}) is pure: it reads only what each entry says of itself ({@code TrainerEntry.track} and
 * {@code step}) and what a track looks like ({@link Face}), so a new trainer, track, kind of offer or pack lands on its
 * tile with no edit here.
 */
final class TrainerPagePlan {

    static final String DOCUMENT = "Pages/ZigTrainerPage.ui";
    static final String CLOSE = "#CloseButton";
    static final String NAME = "#TrainerName";
    static final String LEAD = "#TrainerLead";
    static final String FILTERS = "#Filters";
    static final String GRID = "#Grid";
    static final String SKILL = "#Skill";
    static final String SKILL_PIC = "#SkillPic";
    static final String SKILL_NAME = "#SkillName";
    static final String SKILL_META = "#SkillMeta";
    static final String CARDS = "#Cards";
    static final String PAGE_EMPTY = "#PageEmpty";

    /** The filter row's room: the grid's column inside its padding ({@code #LeftPanel}, 1030 less 20 and 10). */
    static final int FILTER_ROOM = 1000;

    /**
     * The most steps a tile draws, the kit strip's; a skill with more draws one fewer, from the step before its first
     * one not learned, and says how many it left out.
     */
    static final int STEPS = TrackTile.STRIP_CELLS;

    /** A tile's key: the track it shows, or the part whose entries name no track. */
    static final String TRACK_KEY = "track:";
    static final String PART_KEY = "part:";

    /** What a tile with no picture of its own and none among its entries wears, so a tile is never empty. */
    static final Picture FALLBACK = Picture.item(ObjectiveBookMenu.QUESTS_ICON);

    private TrainerPagePlan() {
    }

    /** The filter across the top: everything, what can be learned now, or one category of skills. */
    record Filter(@Nonnull Kind kind, @Nullable String category) {

        /** What a filter keeps. */
        enum Kind {
            ALL, READY, CATEGORY
        }

        static final Filter EVERYTHING = new Filter(Kind.ALL, null);
        static final Filter READY_NOW = new Filter(Kind.READY, null);

        Filter {
            kind = kind == null ? Kind.ALL : kind;
            category = kind == Kind.CATEGORY ? category : null;
        }

        /** The filter a click names ({@code all}, {@code ready}, or {@code category} with its id); else everything. */
        @Nonnull
        static Filter of(@Nullable String word, @Nullable String category) {
            if ("ready".equals(word)) {
                return READY_NOW;
            }
            if ("category".equals(word) && category != null && !category.isBlank()) {
                return new Filter(Kind.CATEGORY, category);
            }
            return EVERYTHING;
        }

        /** The word a click carries for this filter. */
        @Nonnull
        String word() {
            return switch (kind) {
                case ALL -> "all";
                case READY -> "ready";
                case CATEGORY -> "category";
            };
        }

        /** Whether {@code tile} shows under this filter. */
        boolean admits(@Nonnull Tile tile) {
            return switch (kind) {
                case ALL -> true;
                case READY -> tile.waits();
                case CATEGORY -> category != null && category.equals(tile.category());
            };
        }
    }

    /** What a track looks like on its tile: its name, its picture, its category (null for none), its place in order. */
    record Face(@Nonnull Message name, @Nonnull Picture picture, @Nullable String category, int order) {
    }

    /** One part's offers, in the order the trainer lays its parts out. */
    record Offered(@Nonnull String part, @Nonnull Message label, @Nonnull List<TrainerEntry> entries) {
    }

    /** One part's entries on a tile, in the order its source gave them. */
    record Run(@Nonnull String part, @Nonnull Message label, @Nonnull List<TrainerEntry> entries) {

        Run {
            entries = List.copyOf(entries);
        }
    }

    /**
     * One tile: its key, the track it shows (null for a part's own tile), its name, its picture, its category (null for
     * none), and its entries part by part.
     */
    record Tile(@Nonnull String key, @Nullable String track, @Nonnull Message name, @Nonnull Picture picture,
            @Nullable String category, @Nonnull List<Run> runs) {

        Tile {
            runs = List.copyOf(runs);
        }

        /** Its lessons, the entries drawn as steps, in order. */
        @Nonnull
        List<TrainerEntry> lessons() {
            List<TrainerEntry> out = new ArrayList<>();
            for (Run run : runs) {
                for (TrainerEntry entry : run.entries()) {
                    if (entry.step() != null) {
                        out.add(entry);
                    }
                }
            }
            return out;
        }

        /** Its lessons' steps, in order. */
        @Nonnull
        List<TrainerStep> steps() {
            List<TrainerStep> out = new ArrayList<>();
            for (TrainerEntry lesson : lessons()) {
                out.add(lesson.step());
            }
            return out;
        }

        /** How many of its lessons are ready to learn now. */
        int ready() {
            return (int) steps().stream().filter(TrainerStep::ready).count();
        }

        /** How many of its entries wait to be collected now ({@link TrainerEntry#collects}). */
        int collects() {
            int collects = 0;
            for (Run run : runs) {
                collects += (int) run.entries().stream().filter(TrainerEntry::collects).count();
            }
            return collects;
        }

        /** Whether something on it waits for the player: a lesson ready to learn, or something to collect. */
        boolean waits() {
            return ready() > 0 || collects() > 0;
        }

        /**
         * How many of its lessons the player has: learned as often as they may be, or held at a rank of one learned
         * again and again (an Eternal lesson at rank 3 is learned, though its next rank waits).
         */
        int learned() {
            return (int) steps().stream().filter(step -> step.learned() || step.ranks() > 0).count();
        }

        /** The player's level on its track, as its lessons read it; 0 when none says. */
        int level() {
            int level = 0;
            for (TrainerStep step : steps()) {
                level = Math.max(level, step.level());
            }
            return level;
        }

        /** How many entries it holds in all. */
        int count() {
            int count = 0;
            for (Run run : runs) {
                count += run.entries().size();
            }
            return count;
        }

        /** The entry {@code id} of the part {@code part} on this tile, or null. */
        @Nullable
        TrainerEntry entry(@Nullable String part, @Nullable String id) {
            for (Run run : runs) {
                if (run.part().equals(part)) {
                    for (TrainerEntry entry : run.entries()) {
                        if (entry.id().equals(id)) {
                            return entry;
                        }
                    }
                }
            }
            return null;
        }
    }

    /**
     * The page: every tile in order, the tiles the filter shows (and the one being read), the categories the filter row
     * offers (none when the tiles span fewer than two), the filter in force, and the tile being read (null when none
     * shows).
     */
    record Plan(@Nonnull List<Tile> tiles, @Nonnull List<Tile> shown, @Nonnull List<String> categories,
            @Nonnull Filter filter, @Nullable Tile selected) {

        Plan {
            tiles = List.copyOf(tiles);
            shown = List.copyOf(shown);
            categories = List.copyOf(categories);
        }

        /** The tile whose key is {@code key}, or null. */
        @Nullable
        Tile tile(@Nullable String key) {
            for (Tile tile : tiles) {
                if (tile.key().equals(key)) {
                    return tile;
                }
            }
            return null;
        }

        /** Whether any tile has something ready to learn or to collect. */
        boolean anyReady() {
            for (Tile tile : tiles) {
                if (tile.waits()) {
                    return true;
                }
            }
            return false;
        }
    }

    /** What an entry's confirm is armed under: its part and its id. */
    @Nonnull
    static String key(@Nonnull String part, @Nonnull String id) {
        return part + "/" + id;
    }

    /**
     * The page at {@code at} under {@code filter}, reading the tile {@code selected} when it is still offered: each
     * placed part asked once, each track's face read from its file ({@code TrackService}), the categories in their
     * reading order ({@code TrackCategoryConfig}).
     */
    @Nonnull
    static Plan of(@Nonnull TrainerAt at, @Nonnull Filter filter, @Nullable String selected) {
        List<Offered> offered = new ArrayList<>();
        for (TrainerParts.Placed placed : TrainerParts.placed(at.trainer())) {
            TrainerOffers offers = ask(placed, at);
            if (offers != null && !offers.entries().isEmpty()) {
                offered.add(new Offered(placed.part().name(), offers.label(), offers.entries()));
            }
        }
        Map<String, Integer> order = new HashMap<>();
        List<TrackDef> defs = TrackService.defs();
        for (int i = 0; i < defs.size(); i++) {
            order.putIfAbsent(TrackKey.normalize(defs.get(i).id()), i);
        }
        return plan(offered, track -> face(track, order), TrackCategoryConfig.getInstance()::inReadingOrder, filter,
                selected);
    }

    /** What the track {@code track} looks like on its tile, or null when it is not a usable track. */
    @Nullable
    private static Face face(@Nonnull String track, @Nonnull Map<String, Integer> order) {
        TrackDef def = TrackService.def(track);
        if (def == null) {
            return null;
        }
        TrackAsset asset = def.asset();
        // Lower-cased as the skills' own overview files them, so both read the same categories in the same order.
        String category = TrackKey.normalize(asset.category());
        return new Face(TrackText.name(asset), Picture.item(asset.icon()), category.isEmpty() ? null : category,
                order.getOrDefault(TrackKey.normalize(def.id()), Integer.MAX_VALUE));
    }

    /**
     * The page from what the parts offered, in their order (pure): each entry on the tile of the track it names when
     * {@code faces} knows that track, else on its part's own tile (one per part), an id a part repeats on a tile kept
     * once; the skills ordered by their face's order, then the parts' tiles in first-seen order; the categories the
     * tiles span, ordered by {@code categoryOrder}, offered only when there are two or more; {@code filter} kept unless
     * it names a category no tile has; and the tile read: {@code selected} while it is offered (shown whatever the
     * filter), else the first shown with something ready, else the first shown.
     */
    @Nonnull
    static Plan plan(@Nonnull List<Offered> offered, @Nonnull Function<String, Face> faces,
            @Nonnull Function<Collection<String>, List<String>> categoryOrder, @Nonnull Filter filter,
            @Nullable String selected) {
        Map<String, Building> byKey = new LinkedHashMap<>();
        Map<String, Optional<Face>> known = new HashMap<>();
        for (Offered o : offered) {
            for (TrainerEntry entry : o.entries()) {
                String track = TrackKey.normalize(entry.track());
                Face face = track.isEmpty() ? null
                        : known.computeIfAbsent(track, t -> Optional.ofNullable(faces.apply(t))).orElse(null);
                String key = face != null ? TRACK_KEY + track : PART_KEY + o.part();
                byKey.computeIfAbsent(key, k -> new Building(k, face != null ? track : null, face)).add(o, entry);
            }
        }
        List<Building> built = new ArrayList<>(byKey.values());
        // A stable sort: the skills in their tracks' order, then the parts' own tiles as first seen.
        built.sort(Comparator.comparingInt((Building b) -> b.face == null ? 1 : 0)
                .thenComparingInt(b -> b.face == null ? 0 : b.face.order()));
        List<Tile> tiles = new ArrayList<>(built.size());
        for (Building b : built) {
            tiles.add(b.tile());
        }
        Set<String> present = new LinkedHashSet<>();
        for (Tile tile : tiles) {
            if (tile.category() != null) {
                present.add(tile.category());
            }
        }
        List<String> categories = present.size() > 1 ? categoryOrder.apply(present) : List.of();
        Filter kept = filter.kind() == Filter.Kind.CATEGORY && !categories.contains(filter.category())
                ? Filter.EVERYTHING : filter;
        Tile picked = null;
        for (Tile tile : tiles) {
            if (tile.key().equals(selected)) {
                picked = tile;
            }
        }
        List<Tile> shown = new ArrayList<>();
        for (Tile tile : tiles) {
            if (kept.admits(tile) || tile == picked) {
                shown.add(tile);
            }
        }
        Tile read = picked;
        for (int i = 0; read == null && i < shown.size(); i++) {
            if (shown.get(i).waits()) {
                read = shown.get(i);
            }
        }
        if (read == null && !shown.isEmpty()) {
            read = shown.get(0);
        }
        return new Plan(tiles, shown, categories, kept, read);
    }

    /** The tiles the grid shows, as the kit draws them (pure). */
    @Nonnull
    static List<StepTile> drawn(@Nonnull Plan plan) {
        List<StepTile> out = new ArrayList<>(plan.shown().size());
        for (Tile tile : plan.shown()) {
            out.add(drawn(tile, tile == plan.selected()));
        }
        return out;
    }

    /**
     * One tile as the kit draws it (pure): its picture and name, the line under the name ({@link #sub}), the player's
     * level, its steps (a window of one fewer than the strip holds from the step before the first one not learned when
     * there are more, and how many it left out), its state line, the gold edge while a lesson is ready or something
     * waits to be collected, and a tooltip naming each lesson and where it stands.
     */
    @Nonnull
    static StepTile drawn(@Nonnull Tile tile, boolean selected) {
        List<TrainerEntry> lessons = tile.lessons();
        List<TrainerStep> steps = tile.steps();
        int window = steps.size() > STEPS ? STEPS - 1 : steps.size();
        int from = windowStart(steps, window);
        List<StripCell> cells = new ArrayList<>(window);
        for (int i = from; i < from + window; i++) {
            cells.add(cell(steps.get(i)));
        }
        Message span = window < steps.size() ? TrainerText.line("tile.more", steps.size() - window) : null;
        int level = tile.level();
        Said said = said(tile);
        return new StepTile(tile.key(), tile.picture(), tile.name(), sub(tile), level > 0 ? Msg.num(level) : null,
                cells, span, said.line(), said.tone(), tile.waits(), selected, tooltip(lessons));
    }

    /** The line under a tile's name: how many of its lessons are learned, or how many things it holds. */
    @Nonnull
    static Message sub(@Nonnull Tile tile) {
        List<TrainerStep> steps = tile.steps();
        return steps.isEmpty() ? TrainerText.line("tile.count", tile.count())
                : TrainerText.line("tile.learned", tile.learned(), steps.size());
    }

    /** The line under the read skill's name: the player's level on it, when known, and {@link #sub}. */
    @Nonnull
    static Message meta(@Nonnull Tile tile) {
        int level = tile.level();
        return level > 0 ? TrainerText.line("skill.meta", level, sub(tile)) : sub(tile);
    }

    /** Where a window of {@code window} steps starts: at the step before the first one not learned, inside the steps. */
    static int windowStart(@Nonnull List<TrainerStep> steps, int window) {
        if (window >= steps.size()) {
            return 0;
        }
        int open = steps.size();
        for (int i = 0; i < steps.size(); i++) {
            if (!steps.get(i).learned()) {
                open = i;
                break;
            }
        }
        return Math.max(0, Math.min(open - 1, steps.size() - window));
    }

    /**
     * One step as a strip cell: learned a lit dot; ready the gold wash; not yet a small unlit dot; locked the lock. A
     * lesson learned again and again whose ranks the player holds wears the white edge of "here" instead, gold while its
     * next rank is ready, so a held rank never reads as never learned.
     */
    @Nonnull
    static StripCell cell(@Nonnull TrainerStep step) {
        boolean held = step.ranks() > 0;
        return StripCell.of(switch (step.state()) {
            case LEARNED -> StripCell.Kind.SPENT;
            case READY -> held ? StripCell.Kind.HERE_WAITING : StripCell.Kind.WAITING;
            case LATER -> held ? StripCell.Kind.HERE : StripCell.Kind.AHEAD;
            case LOCKED -> held ? StripCell.Kind.HERE : StripCell.Kind.LOCKED;
        });
    }

    /** A tile's state line and its tone. */
    private record Said(@Nullable Message line, @Nonnull Tone tone) {
    }

    /**
     * What a tile's state line says: how many things wait to be collected, else how many lessons are ready, else that
     * all are learned as often as they may be (a lesson held at a rank with more ranks to come is not), else the next level a lesson opens at, else that more
     * comes later; nothing on a tile with no lessons.
     */
    @Nonnull
    private static Said said(@Nonnull Tile tile) {
        int collects = tile.collects();
        if (collects > 0) {
            return new Said(TrainerText.line("tile.collect", collects), Tone.COLLECT);
        }
        List<TrainerStep> steps = tile.steps();
        if (steps.isEmpty()) {
            return new Said(null, Tone.NEUTRAL);
        }
        int ready = tile.ready();
        if (ready > 0) {
            return new Said(TrainerText.line("tile.ready", ready), Tone.AVAILABLE);
        }
        if (steps.stream().allMatch(TrainerStep::learned)) {
            return new Said(TrainerText.line("tile.done"), Tone.DONE);
        }
        int level = tile.level();
        int next = Integer.MAX_VALUE;
        for (TrainerStep step : steps) {
            if (step.state() == TrainerStep.State.LATER && step.opensAt() > level) {
                next = Math.min(next, step.opensAt());
            }
        }
        return next != Integer.MAX_VALUE ? new Said(TrainerText.line("tile.next", next), Tone.BLOCKED)
                : new Said(TrainerText.line("tile.later"), Tone.NEUTRAL);
    }

    /** Each lesson's name and where it stands, one a line; null with no lessons. */
    @Nullable
    private static Message tooltip(@Nonnull List<TrainerEntry> lessons) {
        if (lessons.isEmpty()) {
            return null;
        }
        List<Message> lines = new ArrayList<>(lessons.size());
        for (TrainerEntry lesson : lessons) {
            LedgerRow row = lesson.row();
            lines.add(row.state() == null ? row.title() : TrainerText.line("tile.step", row.title(), row.state()));
        }
        return Msg.lines(lines);
    }

    /** What {@code placed}'s source offers at {@code at}; a source that throws costs only its own part. */
    @Nullable
    private static TrainerOffers ask(@Nonnull TrainerParts.Placed placed, @Nonnull TrainerAt at) {
        TrainerSource source = TrainerParts.source(placed.part().name());
        if (source == null) {
            return null;
        }
        try {
            return source.offers(at, placed.entry());
        } catch (Throwable t) {
            SafeLog.warn("[trainer] the trainer page's part '" + placed.part().name() + "' could not be read: "
                    + t.getMessage());
            return null;
        }
    }

    /** One tile while the entries are filed: its parts' runs in first-seen order, an id a part repeats kept once. */
    private static final class Building {

        private final String key;
        @Nullable private final String track;
        @Nullable private final Face face;
        private final Map<String, Message> labels = new LinkedHashMap<>();
        private final Map<String, Map<String, TrainerEntry>> runs = new LinkedHashMap<>();

        Building(@Nonnull String key, @Nullable String track, @Nullable Face face) {
            this.key = key;
            this.track = track;
            this.face = face;
        }

        void add(@Nonnull Offered o, @Nonnull TrainerEntry entry) {
            labels.putIfAbsent(o.part(), o.label());
            runs.computeIfAbsent(o.part(), p -> new LinkedHashMap<>()).putIfAbsent(entry.id(), entry);
        }

        /**
         * The tile: a skill's name and picture from its face; a part's own tile named after its one entry, or after
         * the part when it holds more; the picture its face or first entry draws, else {@link #FALLBACK}.
         */
        @Nonnull
        Tile tile() {
            List<Run> list = new ArrayList<>(runs.size());
            List<TrainerEntry> all = new ArrayList<>();
            for (Map.Entry<String, Map<String, TrainerEntry>> run : runs.entrySet()) {
                list.add(new Run(run.getKey(), labels.get(run.getKey()), new ArrayList<>(run.getValue().values())));
                all.addAll(run.getValue().values());
            }
            Message name = face != null ? face.name()
                    : all.size() == 1 ? all.get(0).row().title() : list.get(0).label();
            return new Tile(key, track, name, picture(face == null ? Picture.NONE : face.picture(), all),
                    face == null ? null : face.category(), list);
        }
    }

    /** {@code own} when it draws, else the first of {@code entries}' pictures that does, else {@link #FALLBACK}. */
    @Nonnull
    private static Picture picture(@Nonnull Picture own, @Nonnull List<TrainerEntry> entries) {
        if (!own.isEmpty()) {
            return own;
        }
        for (TrainerEntry entry : entries) {
            if (!entry.row().picture().isEmpty()) {
                return entry.row().picture();
            }
        }
        return FALLBACK;
    }
}
