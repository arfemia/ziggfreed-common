package com.ziggfreed.common.track.stance;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.commerce.page.CommerceChips;
import com.ziggfreed.common.cost.Cost;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.progress.gate.GateEvaluator;
import com.ziggfreed.common.progress.gate.GateRefusal;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.RefusalLines;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.asset.SlotRow;
import com.ziggfreed.common.track.pick.PickPicture;
import com.ziggfreed.common.track.pick.PickTrainers;
import com.ziggfreed.common.track.pick.TrackPicks;
import com.ziggfreed.common.track.tree.TreeGrants;
import com.ziggfreed.common.ui.kit.ActionLook;
import com.ziggfreed.common.ui.kit.ActionSlot;
import com.ziggfreed.common.ui.kit.DetailAction;
import com.ziggfreed.common.ui.kit.DetailBlock;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.DetailView;
import com.ziggfreed.common.ui.kit.LedgerModel;
import com.ziggfreed.common.ui.kit.LedgerRow;
import com.ziggfreed.common.ui.kit.LedgerSection;
import com.ziggfreed.common.ui.kit.Mark;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.Pill;
import com.ziggfreed.common.ui.kit.Stat;
import com.ziggfreed.common.ui.kit.Tick;
import com.ziggfreed.common.ui.kit.Tone;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.ui.toast.ToastKind;
import com.ziggfreed.common.ui.toast.ToastSpec;

/**
 * What the stance page shows, read once per build from {@link Stances}: the header (the stance, a line on what it is
 * for, the slots open and the faces held), a tab per stance shown, the shown stance's list (its slots, then a section
 * per kind with the faces the player owns), each row's reading page, and what each of its buttons does. The page
 * paints it and answers every press from it; every press acts through {@link Stances}, which asks every rule again.
 * Also the one place the page document's ids are spelled.
 *
 * <p>The page teaches itself from the stance's own data: a slot's row says what it holds, that it waits for something,
 * or what opens it (its key pick and who teaches it, else its {@code Requires} in the family's one requirement
 * wording); an open slot holding nothing reads the how-to-start steps ({@link StanceGuide}: get a face from whoever
 * teaches the stance's faces, then hold it where the stance is held, with a button opening that trainer's page while
 * there is nothing to hold yet), what is ready to hold, what each kind takes while held and what holding and releasing
 * cost. Every line reads in the stance's own words where it writes them ({@link StanceText#in}).
 */
final class StancePagePlan {

    static final String DOCUMENT = "Pages/ZigTrackStancePage.ui";
    static final String CLOSE = "#CloseButton";
    static final String PIC = "#StancePic";
    static final String NAME = "#StanceName";
    static final String LEAD = "#StanceLead";
    static final String SLOTS = "#SlotsOpen";
    static final String HELD = "#FacesHeld";
    static final String TABS = "#StanceTabs";
    static final String LIST = "#StanceList";
    static final String PAGE = "#Page";
    static final String PAGE_EMPTY = "#PageEmpty";

    /** Before a slot's key, in its row's id. */
    static final String ROW_SLOT = "slot/";

    /** Before a face's pick id, in its row's id. */
    static final String ROW_FACE = "face/";

    private StancePagePlan() {
    }

    /** One tab: a stance's id, its name and its picture. */
    record Tab(@Nonnull String id, @Nonnull Message label, @Nonnull Picture picture) {
    }

    /** What one button does when pressed (World thread): the toast that says how it went. */
    @FunctionalInterface
    interface Press {

        @Nonnull
        ToastSpec press();
    }

    /** One row: its id, its reading page, what each button does, and the words a button that charges reads armed. */
    record Entry(@Nonnull String id, @Nonnull DetailView page, @Nonnull Map<ActionSlot, Press> presses,
                 @Nonnull Map<ActionSlot, Message> confirms) {

        Entry {
            presses = Map.copyOf(presses);
            confirms = Map.copyOf(confirms);
        }

        @Nullable
        Press press(@Nonnull ActionSlot slot) {
            return presses.get(slot);
        }

        @Nullable
        Message confirm(@Nonnull ActionSlot slot) {
            return confirms.get(slot);
        }
    }

    /** The header: the stance's picture, its name, its line, the slots open and the faces held. */
    record Header(@Nonnull Picture picture, @Nonnull Message name, @Nonnull Message lead, @Nonnull Stat slots,
                  @Nonnull Stat held) {
    }

    /** The whole page: the header, the tabs and the one shown, its list, its rows by id, and the row read. */
    record Plan(@Nonnull Header header, @Nonnull List<Tab> tabs, @Nonnull String tab, @Nonnull LedgerModel list,
                @Nonnull Map<String, Entry> entries, @Nullable Entry selected) {

        Plan {
            tabs = List.copyOf(tabs);
            entries = Map.copyOf(entries);
        }
    }

    /**
     * The page for {@code player} over {@code stances} (switched on, in order), at {@code placement} (the trainer the
     * page was opened at, null for none), the stance {@code tab} shown when it is still one of them (else the first)
     * and the row {@code row} read when it still lists it (else its first). Null when there is no stance to show.
     */
    @Nullable
    static Plan of(@Nonnull UUID player, @Nonnull List<TrackStanceAsset> stances, @Nullable String placement,
            @Nullable String tab, @Nullable String row) {
        if (stances.isEmpty()) {
            return null;
        }
        List<Tab> tabs = new ArrayList<>(stances.size());
        TrackStanceAsset shown = stances.get(0);
        for (TrackStanceAsset stance : stances) {
            String id = TrackKey.normalize(stance.getId());
            tabs.add(new Tab(id, StanceText.name(stance), Picture.item(stance.icon())));
            if (id.equals(tab)) {
                shown = stance;
            }
        }
        Read read = new Read(player, shown, placement);
        Map<String, Entry> entries = new LinkedHashMap<>();
        List<LedgerSection> sections = new ArrayList<>();
        read.slots(sections, entries);
        read.faces(sections, entries);
        LedgerModel list = LedgerModel.of(sections);
        Entry selected = entries.get(row);
        if (selected == null && list.firstSelectable() != null) {
            selected = entries.get(list.firstSelectable());
        }
        return new Plan(read.header(), tabs, TrackKey.normalize(shown.getId()), list, entries, selected);
    }

    /** One stance as {@code player} stands in it now, read once per build. */
    private static final class Read {

        @Nonnull private final UUID player;
        @Nonnull private final TrackStanceAsset stance;
        @Nonnull private final String stanceId;
        @Nullable private final String placement;
        @Nonnull private final List<StanceView.HeldFace> live;
        @Nonnull private final List<String> open;
        @Nonnull private final Predicate<String> owns;

        /** The faces the player owns, in pick order, and what a hold of each would answer now. */
        @Nonnull private final List<TrackPicks.PickDef> owned = new ArrayList<>();
        @Nonnull private final Map<String, Stances.Result> holds = new HashMap<>();

        /** The owned faces no rule of the stance keeps from being held now (only the place or the price may). */
        @Nonnull private final List<TrackPicks.PickDef> ready = new ArrayList<>();

        /** Is the page where the stance's faces are held (or is it held anywhere)? */
        private final boolean here;

        @Nonnull private final StanceGuide guide;

        /** The trainers teaching the stance's faces now (placements, once each, in pick order), while the steps show. */
        @Nonnull private final List<String> teachers;

        Read(@Nonnull UUID player, @Nonnull TrackStanceAsset stance, @Nullable String placement) {
            this.player = player;
            this.stance = stance;
            this.stanceId = TrackKey.normalize(stance.getId());
            this.placement = placement;
            this.live = Stances.view(player).faces(stanceId);
            this.open = Stances.openSlots(player, stanceId);
            this.owns = Stances.owner(player);
            this.here = Stances.here(stance, placement);
            for (TrackPicks.PickDef pick : TrackPicks.all().values()) {
                if (!StanceRules.isFaceOf(pick, stanceId) || !owns.test(pick.id())) {
                    continue;
                }
                owned.add(pick);
                Stances.Result hold = slotOf(pick.id()) != null ? Stances.Result.of(Stances.Status.ALREADY_HELD)
                        : Stances.holdCheck(player, stanceId, pick.id(), placement);
                holds.put(pick.id(), hold);
                Stances.Status status = hold.status();
                if (status == Stances.Status.DONE || status == Stances.Status.NOT_HERE
                        || status == Stances.Status.CANNOT_PAY) {
                    ready.add(pick);
                }
            }
            int openEmpty = 0;
            for (String key : open) {
                if (inSlot(key) == null) {
                    openEmpty++;
                }
            }
            int kindFull = (int) holds.values().stream().filter(r -> r.status() == Stances.Status.KIND_FULL).count();
            this.guide = StanceGuide.of(ready.size(), kindFull, live.size(), openEmpty);
            this.teachers = guide.shown() ? teachersOfFaces() : List.of();
        }

        /** {@code line} in the stance's own words, where it writes them. */
        @Nonnull
        private Message say(@Nonnull Message line) {
            return StanceText.in(stance, line);
        }

        @Nonnull
        Header header() {
            String flavor = stance.flavorKey();
            Message lead = flavor != null ? Msg.key(flavor) : say(StanceText.line("page.lead"));
            return new Header(Picture.item(stance.icon()), StanceText.name(stance), lead,
                    new Stat(Msg.num(open.size()), say(StanceText.line("header.slots")), Tone.NEUTRAL),
                    new Stat(Msg.num(live.size()), say(StanceText.line("header.held")),
                            live.isEmpty() ? Tone.NEUTRAL : Tone.ACTIVE));
        }

        /** The face a slot holds that counts, or null. */
        @Nullable
        private StanceView.HeldFace inSlot(@Nonnull String slotKey) {
            for (StanceView.HeldFace face : live) {
                if (face.slotId().equals(slotKey)) {
                    return face;
                }
            }
            return null;
        }

        /** The slot holding {@code faceId} that counts, or null. */
        @Nullable
        private String slotOf(@Nonnull String faceId) {
            for (StanceView.HeldFace face : live) {
                if (face.faceId().equals(faceId)) {
                    return face.slotId();
                }
            }
            return null;
        }

        /** Every trainer teaching a face of the stance now, as placement ids, once each, in pick order. */
        @Nonnull
        private List<String> teachersOfFaces() {
            List<String> out = new ArrayList<>();
            for (TrackPicks.PickDef pick : TrackPicks.all().values()) {
                if (!StanceRules.isFaceOf(pick, stanceId)) {
                    continue;
                }
                for (String at : PickTrainers.of(pick.asset())) {
                    if (!out.contains(at)) {
                        out.add(at);
                    }
                }
            }
            return out;
        }

        /** Who the stance's faces are held at ({@link #who}); null for a stance held anywhere, or none named. */
        @Nullable
        private Message keeper() {
            return who(Stances.trainers(stance));
        }

        // ==================== the slots ====================

        void slots(@Nonnull List<LedgerSection> sections, @Nonnull Map<String, Entry> entries) {
            List<LedgerRow> rows = new ArrayList<>();
            for (SlotRow slot : stance.slots()) {
                StanceView.HeldFace face = inSlot(slot.key());
                boolean isOpen = open.contains(slot.key());
                Message name = StanceText.slotName(stance, slot.key());
                Message meta = face != null ? TrackText.pickName(face.faceId())
                        : isOpen ? say(StanceText.line("slot.meta.empty")) : closedMeta(slot);
                Tone tone = face != null ? Tone.ACTIVE : isOpen ? Tone.AVAILABLE : Tone.BLOCKED;
                Message state = face != null ? say(StanceText.line("state.held"))
                        : isOpen ? say(StanceText.line("state.open")) : say(StanceText.line("state.closed"));
                Picture picture = face == null ? Picture.item(stance.icon()) : facePicture(face.faceId());
                String id = ROW_SLOT + slot.key();
                rows.add(new LedgerRow(id, name, meta, picture, tone, state, null, null, Mark.NONE, !isOpen));
                entries.put(id, slotEntry(id, slot, name, picture, face, isOpen, tone, state));
            }
            sections.add(new LedgerSection("slots", say(StanceText.line("section.slots")), rows, true));
        }

        /**
         * A closed slot's row line: what opens it. Its key pick not owned names that pick and who teaches it; else its
         * {@code Requires}, the one requirement still unmet in the family's wording; else that it is closed.
         */
        @Nonnull
        private Message closedMeta(@Nonnull SlotRow slot) {
            String pick = slot.pick();
            if (pick != null && !owns.test(pick)) {
                Message trainer = teacherOf(pick);
                return trainer != null
                        ? say(StanceText.line("slot.meta.needs.pick.at", TrackText.pickName(pick), trainer))
                        : say(StanceText.line("slot.meta.needs.pick", TrackText.pickName(pick)));
            }
            if (slot.requires() != null) {
                List<GateRefusal> unmet = Stances.unmet(player, slot.requires());
                List<GateRefusal> asks = unmet == null || unmet.isEmpty() ? GateEvaluator.asks(slot.requires()) : unmet;
                if (!asks.isEmpty()) {
                    return RefusalLines.bestLineOf(asks);
                }
            }
            return say(StanceText.line("slot.meta.closed"));
        }

        @Nonnull
        private Entry slotEntry(@Nonnull String id, @Nonnull SlotRow slot, @Nonnull Message name,
                @Nonnull Picture picture, @Nullable StanceView.HeldFace face, boolean isOpen, @Nonnull Tone tone,
                @Nonnull Message state) {
            List<DetailBlock> blocks = new ArrayList<>();
            List<DetailAction> actions = new ArrayList<>();
            Map<ActionSlot, Press> presses = new EnumMap<>(ActionSlot.class);
            Map<ActionSlot, Message> confirms = new EnumMap<>(ActionSlot.class);
            Message hint = null;
            Message lead;
            if (face != null) {
                lead = say(StanceText.line("slot.lead.held", TrackText.pickName(face.faceId())));
                List<DetailLine> costs = lines(TreeGrants.lines(face.whileHeld()));
                if (!costs.isEmpty()) {
                    blocks.add(new DetailBlock("costs", say(StanceText.line("block.costs")), null, costs));
                }
                Stances.Result release = Stances.releaseCheck(player, stanceId, face.faceId(), placement);
                blocks.add(new DetailBlock("release", say(StanceText.line("block.release.price")), null,
                        priceOrFree(Stances.breakPrice(stance), release.unpaid())));
                actions.add(releaseAction(release.status()));
                String faceId = face.faceId();
                presses.put(ActionSlot.DANGER, () -> release(faceId));
                confirmRelease(confirms);
                hint = release.done() ? null : refusal(release);
            } else if (isOpen) {
                lead = say(StanceText.line("slot.lead.empty"));
                if (guide.shown()) {
                    blocks.add(guideBlock());
                    Destination next = guide.learning() && !teachers.isEmpty()
                            ? PickTrainers.pageOf(teachers.get(0)) : null;
                    if (next != null) {
                        actions.add(new DetailAction(ActionSlot.SECONDARY, say(StanceText.line("guide.open")),
                                ActionLook.NORMAL, "guide", next, true, null));
                    }
                }
                if (!ready.isEmpty()) {
                    blocks.add(readyBlock());
                }
                DetailBlock kinds = kindsBlock();
                if (kinds != null) {
                    blocks.add(kinds);
                }
                blocks.add(new DetailBlock("hold", say(StanceText.line("block.hold.price")), null,
                        priceOrFree(Stances.holdPrice(stance), null)));
                blocks.add(new DetailBlock("release", say(StanceText.line("block.release.price")), null,
                        priceOrFree(Stances.breakPrice(stance), null)));
            } else {
                Message description = slot.pick() == null ? null : TrackText.pickDescription(slot.pick());
                lead = description != null ? description : say(StanceText.line("slot.lead.closed"));
                blocks.add(new DetailBlock("opens", say(StanceText.line("block.opens")), null, opens(slot)));
            }
            DetailView page = new DetailView(picture, name, StanceText.name(stance), null, List.of(Pill.of(state,
                    tone)), null, null, null, lead, blocks, actions, hint);
            return new Entry(id, page, presses, confirms);
        }

        /**
         * The how-to-start steps: get a face from whoever teaches the stance's faces, then hold it where the stance is
         * held, each ticked by where the player stands, each with the stance's own line under it where it writes one.
         */
        @Nonnull
        private DetailBlock guideBlock() {
            List<DetailLine> steps = new ArrayList<>(2);
            Message teaches = who(teachers);
            Message learn = guide.otherKind()
                    ? teaches != null ? say(StanceText.line("guide.learn.other.at", teaches))
                            : say(StanceText.line("guide.learn.other"))
                    : teaches != null ? say(StanceText.line("guide.learn.at", teaches))
                            : say(StanceText.line("guide.learn"));
            steps.add(step(learn, guide.learn(), StanceText.optional(stance, "guide.learn.sub")));
            Message keeper = here ? null : keeper();
            Message hold = keeper != null ? say(StanceText.line("guide.hold.at", keeper))
                    : say(StanceText.line("guide.hold"));
            steps.add(step(hold, guide.hold(), StanceText.optional(stance, "guide.hold.sub")));
            Message label = guide.started() ? say(StanceText.line("block.guide.fill"))
                    : say(StanceText.line("block.guide.start"));
            return new DetailBlock("guide", label, null, steps);
        }

        /** The faces ready to hold, each line reading that face when clicked. */
        @Nonnull
        private DetailBlock readyBlock() {
            List<DetailLine> lines = new ArrayList<>(ready.size());
            for (TrackPicks.PickDef face : ready) {
                lines.add(DetailLine.of(facePicture(face.id()), TrackText.pickName(face.id()))
                        .withSelect(ROW_FACE + face.id()));
            }
            return new DetailBlock("ready", say(StanceText.line("block.ready")), null, lines);
        }

        /** What holding a face of each kind takes while held, a bullet per kind and line; null when none takes any. */
        @Nullable
        private DetailBlock kindsBlock() {
            List<DetailLine> lines = new ArrayList<>();
            stance.kinds().forEach((kind, declared) -> {
                for (Message line : TreeGrants.lines(declared.whileHeld())) {
                    lines.add(DetailLine.bullet(StanceText.kindName(stance, kind), line));
                }
            });
            return lines.isEmpty() ? null : new DetailBlock("kinds", say(StanceText.line("block.kinds")), null, lines);
        }

        /**
         * What opens a closed slot: its key pick (and who teaches it), ticked by whether the player owns it, with what
         * that pick itself asks while it is not owned; then the slot's own {@code Requires}. Each need met is ticked
         * done and each unmet one locked.
         */
        @Nonnull
        private List<DetailLine> opens(@Nonnull SlotRow slot) {
            List<DetailLine> lines = new ArrayList<>();
            String pick = slot.pick();
            if (pick != null) {
                Message trainer = teacherOf(pick);
                Message line = trainer != null
                        ? say(StanceText.line("slot.needs.pick.at", TrackText.pickName(pick), trainer))
                        : say(StanceText.line("slot.needs.pick", TrackText.pickName(pick)));
                boolean has = owns.test(pick);
                lines.add(ticked(line, has));
                TrackPicks.PickDef def = TrackPicks.pick(pick);
                if (!has && def != null) {
                    needs(def.asset().liveRequires(), lines);
                }
            }
            needs(slot.requires(), lines);
            if (lines.isEmpty()) {
                lines.add(DetailLine.of(Picture.NONE, say(StanceText.line("slot.needs.none"))));
            }
            return lines;
        }

        /**
         * Every need {@code requires} asks, in the family's one requirement wording, ticked done when met and locked
         * when not (an unmet one in the evaluator's own words, with how far the player has come). A need the player
         * cannot be asked about now reads locked.
         */
        private void needs(@Nullable GateSpec requires, @Nonnull List<DetailLine> into) {
            if (requires == null) {
                return;
            }
            List<GateRefusal> unmet = Stances.unmet(player, requires);
            Map<String, GateRefusal> missing = new LinkedHashMap<>();
            if (unmet != null) {
                for (GateRefusal refusal : unmet) {
                    missing.putIfAbsent(RefusalLines.dedupeKey(refusal), refusal);
                }
            }
            Set<String> seen = new HashSet<>();
            for (GateRefusal ask : GateEvaluator.asks(requires)) {
                String key = RefusalLines.dedupeKey(ask);
                if (!seen.add(key)) {
                    continue;
                }
                GateRefusal refused = missing.get(key);
                if (refused != null) {
                    into.add(ticked(RefusalLines.line(refused), false));
                } else {
                    into.add(ticked(RefusalLines.line(ask), unmet != null));
                }
            }
            // An unmet need the asks did not spell the same way still reads, never hidden behind a tick.
            missing.forEach((key, refusal) -> {
                if (seen.add(key)) {
                    into.add(ticked(RefusalLines.line(refusal), false));
                }
            });
        }

        // ==================== the faces ====================

        void faces(@Nonnull List<LedgerSection> sections, @Nonnull Map<String, Entry> entries) {
            Map<String, List<TrackPicks.PickDef>> byKind = new LinkedHashMap<>();
            for (String kind : stance.kinds().keySet()) {
                byKind.put(kind, new ArrayList<>());
            }
            List<TrackPicks.PickDef> other = new ArrayList<>();
            for (TrackPicks.PickDef pick : owned) {
                List<TrackPicks.PickDef> into = pick.asset().stanceKind() == null ? null
                        : byKind.get(pick.asset().stanceKind());
                (into == null ? other : into).add(pick);
            }
            byKind.forEach((kind, faces) -> {
                if (!faces.isEmpty()) {
                    sections.add(kindSection(kind, faces, entries));
                }
            });
            if (!other.isEmpty()) {
                sections.add(section("faces", say(StanceText.line("section.faces")), other, entries));
            }
        }

        @Nonnull
        private LedgerSection kindSection(@Nonnull String kind, @Nonnull List<TrackPicks.PickDef> faces,
                @Nonnull Map<String, Entry> entries) {
            TrackStanceAsset.Kind declared = stance.kind(kind);
            int held = 0;
            for (StanceView.HeldFace face : live) {
                if (kind.equals(face.kind())) {
                    held++;
                }
            }
            Message name = StanceText.kindName(stance, kind);
            Message label = declared == null || declared.max() == Integer.MAX_VALUE
                    ? say(StanceText.line("section.kind", name, held))
                    : say(StanceText.line("section.kind.capped", name, held, declared.max()));
            return section("kind/" + kind, label, faces, entries);
        }

        @Nonnull
        private LedgerSection section(@Nonnull String id, @Nonnull Message label,
                @Nonnull List<TrackPicks.PickDef> faces, @Nonnull Map<String, Entry> entries) {
            List<LedgerRow> rows = new ArrayList<>(faces.size());
            for (TrackPicks.PickDef face : faces) {
                String slot = slotOf(face.id());
                Stances.Result hold = slot != null ? Stances.Result.of(Stances.Status.ALREADY_HELD)
                        : holds.getOrDefault(face.id(), Stances.Result.of(Stances.Status.UNKNOWN));
                Tone tone = slot != null ? Tone.ACTIVE : hold.done() ? Tone.AVAILABLE : Tone.NEUTRAL;
                Message state = slot != null ? say(StanceText.line("state.held"))
                        : say(StanceText.line("state.not_held"));
                Message meta = slot != null
                        ? say(StanceText.line("face.meta.held", StanceText.slotName(stance, slot)))
                        : say(StanceText.line("face.meta.not_held"));
                String rowId = ROW_FACE + face.id();
                rows.add(new LedgerRow(rowId, TrackText.pickName(face.id()), meta, facePicture(face.id()), tone,
                        state, null, null, Mark.NONE, false));
                entries.put(rowId, faceEntry(rowId, face, slot, hold, tone, state));
            }
            return new LedgerSection(id, label, rows, true);
        }

        @Nonnull
        private Entry faceEntry(@Nonnull String id, @Nonnull TrackPicks.PickDef face, @Nullable String slot,
                @Nonnull Stances.Result hold, @Nonnull Tone tone, @Nonnull Message state) {
            String kind = face.asset().stanceKind();
            TrackStanceAsset.Kind declared = kind == null ? null : stance.kind(kind);
            List<DetailBlock> blocks = new ArrayList<>();
            List<DetailLine> gives = new ArrayList<>();
            for (TrackPicks.PickDef step : stepsOf(face.id())) {
                gives.addAll(lines(TreeGrants.lines(step.asset().grants())));
            }
            if (gives.isEmpty()) {
                gives.add(DetailLine.of(Picture.NONE, say(StanceText.line("face.gives.none"))));
            }
            blocks.add(new DetailBlock("gives", say(StanceText.line("block.gives")), null, gives));
            List<DetailLine> costs = lines(TreeGrants.lines(declared == null ? List.of() : declared.whileHeld()));
            if (!costs.isEmpty()) {
                blocks.add(new DetailBlock("costs", say(StanceText.line("block.costs")), null, costs));
            }
            String faceId = face.id();
            Stances.Result release = slot != null ? Stances.releaseCheck(player, stanceId, faceId, placement) : null;
            // Each price ticked part by part while the player is short of the press it pays for.
            blocks.add(new DetailBlock("hold", say(StanceText.line("block.hold.price")), null,
                    priceOrFree(Stances.holdPrice(stance), slot == null ? hold.unpaid() : null)));
            blocks.add(new DetailBlock("release", say(StanceText.line("block.release.price")), null,
                    priceOrFree(Stances.breakPrice(stance), release == null ? null : release.unpaid())));
            List<DetailAction> actions = new ArrayList<>();
            Map<ActionSlot, Press> presses = new EnumMap<>(ActionSlot.class);
            Map<ActionSlot, Message> confirms = new EnumMap<>(ActionSlot.class);
            Message hint;
            if (release != null) {
                actions.add(releaseAction(release.status()));
                presses.put(ActionSlot.DANGER, () -> release(faceId));
                confirmRelease(confirms);
                hint = release.done() ? null : refusal(release);
            } else {
                actions.add(new DetailAction(ActionSlot.PRIMARY, say(StanceText.line("action.hold")),
                        ActionLook.NORMAL, "hold", null, hold.done(), null));
                presses.put(ActionSlot.PRIMARY, () -> hold(faceId));
                if (!Stances.holdPrice(stance).isFree()) {
                    confirms.put(ActionSlot.PRIMARY, say(StanceText.line("hold.confirm")));
                }
                hint = hold.done() ? null : reason(hold, kind);
            }
            Message meta = kind == null ? StanceText.name(stance) : StanceText.kindName(stance, kind);
            DetailView page = new DetailView(facePicture(faceId), TrackText.pickName(faceId), meta, null,
                    List.of(Pill.of(state, tone)), null, null, null, TrackText.pickDescription(faceId), blocks,
                    actions, hint);
            return new Entry(id, page, presses, confirms);
        }

        /** The face and every step of it the player owns, the face first. */
        @Nonnull
        private List<TrackPicks.PickDef> stepsOf(@Nonnull String faceId) {
            List<TrackPicks.PickDef> out = new ArrayList<>();
            TrackPicks.PickDef own = TrackPicks.pick(faceId);
            if (own != null) {
                out.add(own);
            }
            for (TrackPicks.PickDef pick : TrackPicks.all().values()) {
                if (pick != own && faceId.equals(pick.asset().stanceFace()) && stanceId.equals(pick.asset().stanceId())
                        && owns.test(pick.id())) {
                    out.add(pick);
                }
            }
            return out;
        }

        /** Why a hold is refused: a kind full names the kind, every other answer {@link #refusal}. */
        @Nonnull
        private Message reason(@Nonnull Stances.Result result, @Nullable String kind) {
            if (result.status() == Stances.Status.KIND_FULL && kind != null) {
                return say(StanceText.line("refused.kind.named", StanceText.kindName(stance, kind)));
            }
            return refusal(result);
        }

        /**
         * Why a hold or a release is refused, in the stance's words: away from where it is done names the trainer it
         * is done at, a price the player cannot pay what they still lack of it ({@link Stances.Result#unpaid}), every
         * other answer the one refusal wording.
         */
        @Nonnull
        private Message refusal(@Nonnull Stances.Result result) {
            if (result.status() == Stances.Status.NOT_HERE) {
                Message keeper = keeper();
                if (keeper != null) {
                    return say(StanceText.line("refused.here.at", keeper));
                }
            }
            return say(TrackText.refusal(result));
        }

        @Nonnull
        private DetailAction releaseAction(@Nonnull Stances.Status status) {
            return new DetailAction(ActionSlot.DANGER, say(StanceText.line("action.release")), ActionLook.DANGER,
                    "release", null, status == Stances.Status.DONE, null);
        }

        /** A release that charges arms on its first press and pays on the second. */
        private void confirmRelease(@Nonnull Map<ActionSlot, Message> confirms) {
            if (!Stances.breakPrice(stance).isFree()) {
                confirms.put(ActionSlot.DANGER, say(StanceText.line("release.confirm")));
            }
        }

        @Nonnull
        private ToastSpec hold(@Nonnull String faceId) {
            Stances.Result result = Stances.hold(player, stanceId, faceId, placement);
            TrackPicks.PickDef face = TrackPicks.pick(faceId);
            return result.done()
                    ? ToastSpec.of(ToastKind.SUCCESS, say(StanceText.line("toast.held", TrackText.pickName(faceId),
                            StanceText.slotName(stance, result.slotId()))))
                    : ToastSpec.of(ToastKind.WARNING, reason(result,
                            face == null ? null : face.asset().stanceKind()));
        }

        @Nonnull
        private ToastSpec release(@Nonnull String faceId) {
            Stances.Result result = Stances.release(player, stanceId, faceId, placement);
            return result.done()
                    ? ToastSpec.of(ToastKind.SUCCESS, say(StanceText.line("toast.released",
                            TrackText.pickName(faceId))))
                    : ToastSpec.of(ToastKind.WARNING, refusal(result));
        }
    }

    /** Who teaches the pick {@code pickId} now ({@link #who}); null for none named. */
    @Nullable
    private static Message teacherOf(@Nonnull String pickId) {
        TrackPicks.PickDef pick = TrackPicks.pick(pickId);
        return pick == null ? null : who(PickTrainers.of(pick.asset()));
    }

    /**
     * Who the trainers at {@code placements} are, as one name a line nests: the one named, two named as either, more
     * as the first two or another; null when none is named. Every line naming a trainer reads it here.
     */
    @Nullable
    private static Message who(@Nonnull List<String> placements) {
        List<Message> names = PickTrainers.namesOf(placements);
        return switch (names.size()) {
            case 0 -> null;
            case 1 -> names.get(0);
            case 2 -> StanceText.line("who.either", names.get(0), names.get(1));
            default -> StanceText.line("who.more", names.get(0), names.get(1));
        };
    }

    /** The picture of the face {@code faceId}: its pick's picture ({@link PickPicture}). */
    @Nonnull
    private static Picture facePicture(@Nonnull String faceId) {
        return PickPicture.of(faceId);
    }

    /** Plain lines, one per message. */
    @Nonnull
    private static List<DetailLine> lines(@Nonnull List<Message> messages) {
        List<DetailLine> out = new ArrayList<>(messages.size());
        for (Message line : messages) {
            out.add(DetailLine.of(Picture.NONE, line));
        }
        return out;
    }

    /**
     * A price's lines, or the one line saying it is free; each part ticked met or short against {@code unpaid}, what the
     * player still lacks of it, when there is one.
     */
    @Nonnull
    private static List<DetailLine> priceOrFree(@Nonnull Cost price, @Nullable Cost unpaid) {
        List<DetailLine> lines = CommerceChips.priceLines(price, unpaid, null);
        return lines.isEmpty() ? List.of(DetailLine.of(Picture.NONE, StanceText.line("price.free"))) : lines;
    }

    /** A need ticked met or locked. */
    @Nonnull
    private static DetailLine ticked(@Nonnull Message text, boolean met) {
        return new DetailLine(Picture.NONE, text, null, null, met ? Tick.DONE : Tick.LOCKED, null, false);
    }

    /** A how-to-start step: its words, its tick, and the line under it (null for none). */
    @Nonnull
    private static DetailLine step(@Nonnull Message text, @Nonnull Tick tick, @Nullable Message sub) {
        return new DetailLine(Picture.NONE, text, null, null, tick, null, false).withSub(sub);
    }
}
