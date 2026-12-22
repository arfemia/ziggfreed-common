package com.ziggfreed.common.objectives.trainer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.ui.kit.ActionLook;
import com.ziggfreed.common.ui.kit.ActionSlot;
import com.ziggfreed.common.ui.kit.DetailAction;
import com.ziggfreed.common.ui.kit.DetailView;
import com.ziggfreed.common.ui.kit.LedgerRow;
import com.ziggfreed.common.ui.kit.Mark;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.Tone;

/**
 * The trainer page's grouping ({@code TrainerPagePlan.plan}), which reads only what each entry says of itself: every
 * offer lands on exactly one tile, a tile's steps keep their order, a lesson naming no track gets a tile of its own,
 * and the page reads the first skill with something ready (the one the player picked while it is still offered).
 */
class TrainerPagePlanTest {

    private static final Map<String, TrainerPagePlan.Face> FACES = Map.of(
            "mining", new TrainerPagePlan.Face(Message.raw("Mining"), Picture.item("Tool_Pickaxe"), "gathering", 1),
            "woodcutting", new TrainerPagePlan.Face(Message.raw("Woodcutting"), Picture.NONE, "gathering", 0),
            "swords", new TrainerPagePlan.Face(Message.raw("Swords"), Picture.item("Weapon_Sword"), "combat", 2));

    private static final Function<String, TrainerPagePlan.Face> KNOWN = FACES::get;

    private static final Function<Collection<String>, List<String>> SORTED = present -> present.stream().sorted()
            .toList();

    @Test
    void everyOfferLandsOnExactlyOneTile() {
        List<TrainerPagePlan.Offered> offered = List.of(
                new TrainerPagePlan.Offered("Learn", Message.raw("Learn"), List.of(
                        lesson("mine_1", "mining", TrainerStep.State.LEARNED),
                        lesson("wood_1", "Woodcutting", TrainerStep.State.READY),
                        lesson("ghost_1", "ghost", TrainerStep.State.LATER),
                        lesson("mine_2", " MINING ", TrainerStep.State.LATER))),
                new TrainerPagePlan.Offered("Quests", Message.raw("Quests"), List.of(
                        entry("quest_mine", "mining"), entry("quest_any", null))),
                new TrainerPagePlan.Offered("Services", Message.raw("Services"), List.of(entry("reset", null))));

        TrainerPagePlan.Plan plan = TrainerPagePlan.plan(offered, KNOWN, SORTED, TrainerPagePlan.Filter.EVERYTHING,
                null);

        Map<String, Integer> seen = new TreeMap<>();
        for (TrainerPagePlan.Tile tile : plan.tiles()) {
            for (TrainerPagePlan.Run run : tile.runs()) {
                for (TrainerEntry entry : run.entries()) {
                    seen.merge(run.part() + "/" + entry.id(), 1, Integer::sum);
                }
            }
        }
        Map<String, Integer> expected = new TreeMap<>();
        for (TrainerPagePlan.Offered o : offered) {
            for (TrainerEntry entry : o.entries()) {
                expected.put(o.part() + "/" + entry.id(), 1);
            }
        }
        assertEquals(expected, seen, "each offer on one tile, once");
        assertEquals(List.of("track:woodcutting", "track:mining", "part:Learn", "part:Quests", "part:Services"),
                keys(plan.tiles()), "the skills in their tracks' order, then each part's own tile as first offered; a "
                        + "track no file knows files its entry on its part's tile");
        TrainerPagePlan.Tile mining = plan.tile("track:mining");
        assertEquals(List.of("Learn", "Quests"), mining.runs().stream().map(TrainerPagePlan.Run::part).toList(),
                "a skill's quests read beside its lessons, part by part");
    }

    @Test
    void aTilesStepsKeepTheirOrder() {
        List<TrainerEntry> lessons = List.of(
                lesson("mine_1", "mining", TrainerStep.State.LEARNED),
                lesson("mine_2", "mining", TrainerStep.State.READY),
                lesson("mine_3", "mining", TrainerStep.State.LATER),
                lesson("mine_eternal", "mining", TrainerStep.State.LOCKED));
        List<TrainerEntry> mixed = new ArrayList<>(lessons);
        mixed.add(1, entry("mine_offer", "mining"));
        TrainerPagePlan.Plan plan = TrainerPagePlan.plan(
                List.of(new TrainerPagePlan.Offered("Learn", Message.raw("Learn"), mixed)), KNOWN, SORTED,
                TrainerPagePlan.Filter.EVERYTHING, null);

        TrainerPagePlan.Tile mining = plan.tile("track:mining");
        assertEquals(lessons, mining.lessons(), "the lessons as offered; an entry with no step is a card, not a step");
        assertEquals(lessons.stream().map(TrainerEntry::step).toList(), mining.steps());
        assertEquals(1, mining.ready());
        assertEquals(1, mining.learned());
    }

    @Test
    void aLessonWithNoTrackGetsATileOfItsOwn() {
        TrainerEntry lone = lesson("footwork", null, TrainerStep.State.READY);
        TrainerPagePlan.Plan plan = TrainerPagePlan.plan(List.of(
                new TrainerPagePlan.Offered("Learn", Message.raw("Learn"), List.of(
                        lesson("swing", "swords", TrainerStep.State.LEARNED))),
                new TrainerPagePlan.Offered("Drills", Message.raw("Drills"), List.of(lone))), KNOWN, SORTED,
                TrainerPagePlan.Filter.EVERYTHING, null);

        TrainerPagePlan.Tile own = plan.tile("part:Drills");
        assertEquals(List.of(lone), own.lessons());
        assertNull(own.track());
        assertSame(lone.row().title(), own.name(), "a tile holding one entry is named after it");
        assertEquals(lone.row().picture(), own.picture(), "and wears its picture");

        TrainerPagePlan.Plan bare = TrainerPagePlan.plan(List.of(new TrainerPagePlan.Offered("Drills",
                Message.raw("Drills"), List.of(lesson("footwork", null, TrainerStep.State.READY, Picture.NONE)))),
                KNOWN, SORTED, TrainerPagePlan.Filter.EVERYTHING, null);
        assertEquals(TrainerPagePlan.FALLBACK, bare.tiles().get(0).picture(), "a tile is never empty");
    }

    @Test
    void thePageReadsTheFirstSkillWithSomethingReady() {
        List<TrainerPagePlan.Offered> offered = List.of(new TrainerPagePlan.Offered("Learn", Message.raw("Learn"),
                List.of(lesson("wood_1", "woodcutting", TrainerStep.State.LEARNED),
                        lesson("mine_1", "mining", TrainerStep.State.LATER),
                        lesson("swing", "swords", TrainerStep.State.READY))));

        TrainerPagePlan.Plan plan = TrainerPagePlan.plan(offered, KNOWN, SORTED, TrainerPagePlan.Filter.EVERYTHING,
                null);
        assertEquals("track:swords", plan.selected().key(), "the first tile with a lesson ready");
        assertEquals(List.of("combat", "gathering"), plan.categories(), "two categories, so the filter offers both");

        TrainerPagePlan.Plan none = TrainerPagePlan.plan(List.of(new TrainerPagePlan.Offered("Learn",
                Message.raw("Learn"), List.of(lesson("mine_1", "mining", TrainerStep.State.LATER),
                        lesson("wood_1", "woodcutting", TrainerStep.State.LEARNED)))), KNOWN, SORTED,
                TrainerPagePlan.Filter.EVERYTHING, null);
        assertEquals("track:woodcutting", none.selected().key(), "nothing ready: the first tile");
        assertEquals(List.of(), none.categories(), "one category: no category filter");

        TrainerPagePlan.Plan pinned = TrainerPagePlan.plan(offered, KNOWN, SORTED, TrainerPagePlan.Filter.READY_NOW,
                "track:mining");
        assertEquals("track:mining", pinned.selected().key(), "the tile the player picked stays read");
        assertEquals(List.of("track:mining", "track:swords"), keys(pinned.shown()),
                "and stays shown under a filter that would hide it");

        TrainerPagePlan.Plan stale = TrainerPagePlan.plan(offered, KNOWN, SORTED,
                TrainerPagePlan.Filter.of("category", "magic"), "track:gone");
        assertEquals(TrainerPagePlan.Filter.EVERYTHING, stale.filter(), "a category no tile has shows everything");
        assertEquals("track:swords", stale.selected().key(), "a picked tile no longer offered is let go");
    }

    @Test
    void aTileWithSomethingToCollectWaits() {
        List<TrainerPagePlan.Offered> offered = List.of(
                new TrainerPagePlan.Offered("Feats", Message.raw("Feats"), List.of(
                        waiting("feat_mine", "mining"), entry("feat_wood", "woodcutting"))),
                new TrainerPagePlan.Offered("Learn", Message.raw("Learn"), List.of(
                        lesson("wood_1", "woodcutting", TrainerStep.State.LATER),
                        lesson("mine_1", "mining", TrainerStep.State.LATER))));

        TrainerPagePlan.Plan plan = TrainerPagePlan.plan(offered, KNOWN, SORTED, TrainerPagePlan.Filter.READY_NOW,
                null);
        assertEquals(List.of("track:mining"), keys(plan.shown()), "Ready now shows what waits to be collected");
        assertEquals("track:mining", plan.selected().key(), "and the page reads it first");
        assertEquals(1, plan.tile("track:mining").collects());
        assertFalse(plan.tile("track:woodcutting").waits(), "one with nothing to collect waits on its lessons alone");
    }

    @Nonnull
    private static TrainerEntry waiting(@Nonnull String id, @Nonnull String track) {
        Message title = Message.raw(id);
        LedgerRow row = new LedgerRow(id, title, null, Picture.NONE, Tone.COLLECT, null, null, null, Mark.NONE, false);
        DetailView page = new DetailView(Picture.NONE, title, null, null, List.of(), null, null, null, null,
                List.of(), List.of(new DetailAction(ActionSlot.PRIMARY, title, ActionLook.COLLECT, "claim", null, true,
                        null)), null);
        return TrainerEntry.fromAnywhere(row, page, at -> null).withTrack(track);
    }

    @Nonnull
    private static List<String> keys(@Nonnull List<TrainerPagePlan.Tile> tiles) {
        return tiles.stream().map(TrainerPagePlan.Tile::key).toList();
    }

    @Nonnull
    private static TrainerEntry lesson(@Nonnull String id, @Nullable String track, @Nonnull TrainerStep.State state) {
        return lesson(id, track, state, Picture.item("Item_" + id));
    }

    @Nonnull
    private static TrainerEntry lesson(@Nonnull String id, @Nullable String track, @Nonnull TrainerStep.State state,
            @Nonnull Picture picture) {
        return entry(id, track, picture).withStep(new TrainerStep(state, 0, 10, 20));
    }

    @Nonnull
    private static TrainerEntry entry(@Nonnull String id, @Nullable String track) {
        return entry(id, track, Picture.NONE);
    }

    @Nonnull
    private static TrainerEntry entry(@Nonnull String id, @Nullable String track, @Nonnull Picture picture) {
        Message title = Message.raw(id);
        LedgerRow row = new LedgerRow(id, title, null, picture, Tone.NEUTRAL, null, null, null, Mark.NONE, false);
        DetailView page = new DetailView(picture, title, null, null, List.of(), null, null, null, null, List.of(),
                List.of(), null);
        return TrainerEntry.of(row, page, null).withTrack(track);
    }
}
