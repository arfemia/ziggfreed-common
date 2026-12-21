package com.ziggfreed.common.track.tree;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.ui.kit.ActionSlot;

/**
 * The tree page answers every event exactly once, whatever happens on the way: a tab, a row and each of the three
 * buttons do their part and then repaint, a step that throws still repaints, the close button closes, anything else
 * and an event nobody can be read for get an empty update, and a repaint that throws falls back to one. A client whose
 * event goes unanswered stays locked. And the picks made on the page stop being undoable when it goes, by any way but
 * its own repaint or a hop to another page of the same window ({@link PickWindow}, kept by {@link PickPage}).
 */
class TreePageExitsTest {

    /** Every way the page can answer, counted, and every step it took. */
    static class Recorder implements TreeActions.Host<Object> {

        @Nullable Object player = new Object();
        boolean lookupThrows;
        boolean stepThrows;
        boolean reopenThrows;
        boolean leaveOpens;
        boolean leaveThrows;
        int reopens;
        int closes;
        int answers;
        int leaves;
        final List<String> steps = new ArrayList<>();

        int exits() {
            return reopens + closes + answers + leaves;
        }

        @Override
        public void road(@Nonnull Object who, @Nonnull String row) {
            step("road " + row);
        }

        @Override
        public void decade(@Nonnull Object who, @Nonnull String decade) {
            step("decade " + decade);
        }

        @Override
        public void respec(@Nonnull Object who) {
            step("respec");
        }

        @Override
        public void tool(@Nonnull Object who, @Nonnull String tool) {
            step("tool " + tool);
        }

        @Override
        public boolean leave(@Nonnull Object who, @Nonnull String action, @Nullable String tab) {
            if (leaveThrows) {
                throw new IllegalStateException("leave boom");
            }
            steps.add("leave " + action + (tab == null ? "" : " " + tab));
            if (leaveOpens) {
                leaves++;
            }
            return leaveOpens;
        }

        @Nullable
        @Override
        public Object player() {
            if (lookupThrows) {
                throw new IllegalStateException("store gone");
            }
            return player;
        }

        @Override
        public void tab(@Nonnull Object who, @Nonnull String tab) {
            step("tab " + tab);
        }

        @Override
        public void select(@Nonnull Object who, @Nonnull String row) {
            step("select " + row);
        }

        @Override
        public void press(@Nonnull Object who, @Nonnull ActionSlot slot) {
            step("press " + slot);
        }

        private void step(@Nonnull String step) {
            if (stepThrows) {
                throw new IllegalStateException("take boom");
            }
            steps.add(step);
        }

        @Override
        public void reopen(@Nonnull Object who) {
            if (reopenThrows) {
                throw new IllegalStateException("reopen boom");
            }
            reopens++;
        }

        @Override
        public void close(@Nonnull Object who) {
            closes++;
        }

        @Override
        public void answer() {
            answers++;
        }
    }

    @Nonnull
    private static Recorder run(@Nonnull Recorder page, @Nullable String action, @Nullable String tab,
            @Nullable String row) {
        TreeActions.event(page, action, tab, row);
        return page;
    }

    @Test
    void eachStepActsThenRepaintsOnce() {
        assertEquals(List.of("tab branch/guard"),
                run(new Recorder(), TreeActions.TAB, " branch/guard ", null).steps);
        assertEquals(List.of("select node/zc_track_example_tree_stand"),
                run(new Recorder(), TreeActions.SELECT, null, "node/zc_track_example_tree_stand").steps);
        assertEquals(List.of("press PRIMARY"), run(new Recorder(), TreeActions.PRIMARY, null, null).steps);
        assertEquals(List.of("press SECONDARY"), run(new Recorder(), TreeActions.SECONDARY, null, null).steps);
        assertEquals(List.of("press DANGER"), run(new Recorder(), TreeActions.DANGER, null, null).steps);
        for (String action : List.of(TreeActions.TAB, TreeActions.SELECT, TreeActions.PRIMARY,
                TreeActions.SECONDARY, TreeActions.DANGER)) {
            Recorder page = run(new Recorder(), action, "builds", "build/1");
            assertEquals(1, page.reopens, action);
            assertEquals(1, page.exits(), action);
        }
    }

    /**
     * A track page's own steps (a road row's press, a decade folded, the respec) each act and then answer once; a road
     * row or a decade naming nothing does nothing and still answers.
     */
    @Test
    void aTrackPagesStepsActThenAnswerOnce() {
        assertEquals(List.of("road unlock:swords:at_50:50"),
                run(new Recorder(), TreeActions.ROAD, null, " unlock:swords:at_50:50 ").steps);
        assertEquals(List.of("decade 3"), run(new Recorder(), TreeActions.DECADE, null, "3").steps);
        assertEquals(List.of("respec"), run(new Recorder(), TreeActions.RESPEC, null, null).steps);
        assertEquals(List.of("tool planmode"), run(new Recorder(), TreeActions.TOOL, " planmode ", null).steps);
        Recorder toolNamingNothing = run(new Recorder(), TreeActions.TOOL, " ", null);
        assertEquals(List.of(), toolNamingNothing.steps, "a tool naming none does nothing");
        assertEquals(1, toolNamingNothing.exits(), "and still answers once");
        for (String action : List.of(TreeActions.ROAD, TreeActions.DECADE, TreeActions.RESPEC, TreeActions.TOOL)) {
            Recorder page = run(new Recorder(), action, null, "row");
            assertEquals(1, page.reopens, action);
            assertEquals(1, page.exits(), action);
            Recorder empty = run(new Recorder(), action, null, " ");
            assertEquals(1, empty.exits(), action + " naming nothing still answers once");
        }
    }

    /**
     * A step answered in place (a partial update on the Talent tree) is one answer, never a repaint as well; a page that
     * cannot update in place repaints instead, once.
     */
    @Test
    void aStepAnsweredInPlaceIsTheOneAnswer() {
        final int[] updates = {0};
        Recorder inPlace = new Recorder() {
            @Override
            public void refresh(@Nonnull Object who) {
                updates[0]++;
            }
        };
        run(inPlace, TreeActions.SELECT, null, "node");
        assertEquals(1, updates[0]);
        assertEquals(0, inPlace.reopens, "updated in place, never repainted too");
        Recorder fallsBack = run(new Recorder(), TreeActions.PRIMARY, null, null);
        assertEquals(1, fallsBack.reopens, "a page that cannot update in place repaints, once");
    }

    /**
     * A consumer's button and another page of the window leave for another screen: that screen is the answer; when
     * nothing took the screen, or the leave threw, the page repaints, once.
     */
    @Test
    void aConsumersButtonAndAnotherPageOfTheWindowLeaveOrRepaintOnce() {
        for (String action : List.of(TreeActions.BUTTON, TreeActions.OPEN)) {
            Recorder opens = new Recorder();
            opens.leaveOpens = true;
            run(opens, action, " stat_sources ", null);
            assertEquals(1, opens.leaves, action);
            assertEquals(0, opens.reopens, action + ": the screen it opened is the answer");
            assertEquals(1, opens.exits(), action);

            Recorder declined = run(new Recorder(), action, "stat_sources", null);
            assertEquals(1, declined.reopens, action + ": nothing took the screen, so the page repaints");
            assertEquals(1, declined.exits(), action);

            Recorder throwing = new Recorder();
            throwing.leaveThrows = true;
            run(throwing, action, null, null);
            assertEquals(1, throwing.reopens, action + ": a leave that threw repaints");
            assertEquals(1, throwing.exits(), action);
        }
        Recorder named = new Recorder();
        named.leaveOpens = true;
        run(named, TreeActions.BUTTON, " stat_sources ", null);
        assertEquals(List.of("leave button stat_sources"), named.steps, "the button's id, trimmed");
    }

    @Test
    void aTabOrARowNamingNothingStillRepaintsOnce() {
        for (String[] click : new String[][] {{TreeActions.TAB, null, null}, {TreeActions.TAB, " ", null},
                {TreeActions.SELECT, null, null}, {TreeActions.SELECT, null, ""}}) {
            Recorder page = run(new Recorder(), click[0], click[1], click[2]);
            assertEquals(List.of(), page.steps, "a click naming nothing does nothing");
            assertEquals(1, page.reopens);
            assertEquals(1, page.exits());
        }
    }

    @Test
    void aStepThatThrowsStillRepaintsOnce() {
        for (String action : List.of(TreeActions.TAB, TreeActions.SELECT, TreeActions.PRIMARY,
                TreeActions.SECONDARY, TreeActions.DANGER)) {
            Recorder page = new Recorder();
            page.stepThrows = true;
            run(page, action, "builds", "respec");
            assertEquals(1, page.reopens, action);
            assertEquals(1, page.exits(), action);
        }
    }

    @Test
    void aRepaintThatThrowsFallsBackToOneEmptyUpdate() {
        Recorder page = new Recorder();
        page.reopenThrows = true;
        run(page, TreeActions.PRIMARY, null, null);
        assertEquals(List.of("press PRIMARY"), page.steps);
        assertEquals(1, page.answers);
        assertEquals(1, page.exits());
    }

    @Test
    void closeClosesOnceAndStepsNothing() {
        Recorder page = run(new Recorder(), TreeActions.CLOSE, "builds", "respec");
        assertEquals(1, page.closes);
        assertEquals(1, page.exits());
        assertEquals(List.of(), page.steps);
    }

    @Test
    void anythingElseGetsOneEmptyUpdate() {
        for (String action : new String[] {null, "", " ", "no_such_thing", "claim"}) {
            Recorder page = run(new Recorder(), action, "builds", "respec");
            assertEquals(1, page.answers, String.valueOf(action));
            assertEquals(1, page.exits(), String.valueOf(action));
            assertEquals(List.of(), page.steps, String.valueOf(action));
        }
    }

    @Test
    void anEventNobodyCanBeReadForGetsOneEmptyUpdateAndStepsNothing() {
        Recorder none = new Recorder();
        none.player = null;
        run(none, TreeActions.PRIMARY, null, null);
        assertEquals(1, none.answers);
        assertEquals(1, none.exits());
        assertEquals(List.of(), none.steps);

        Recorder throwing = new Recorder();
        throwing.lookupThrows = true;
        run(throwing, TreeActions.SELECT, null, "node/x");
        assertEquals(1, throwing.answers);
        assertEquals(1, throwing.exits());
        assertEquals(List.of(), throwing.steps);
    }

    /**
     * The window the picks made on a track's pages stay undoable in: the engine runs a page's own repaint, and a hop to
     * another page of the same window, as a dismiss of the page they replace, and neither ends it; any other dismiss
     * (a close, the client's own, another page opened over it) does; a repaint or a hop that throws leaves the next
     * dismiss ending it.
     */
    @Test
    void theUndoWindowEndsWhenThePlayerLeavesButNeverOnARepaintOrAHop() {
        AtomicInteger closed = new AtomicInteger();
        PickWindow window = new PickWindow(closed::incrementAndGet);

        window.reopen(window::dismissed);
        assertEquals(0, closed.get(), "a repaint keeps the picks undoable");

        // The Road hops to the Talent tree, which hops to the Choose screen: each hop dismisses the page it replaces.
        window.hop(window::dismissed);
        window.hop(() -> window.reopen(window::dismissed));
        assertEquals(0, closed.get(), "a hop between the window's pages keeps them undoable");

        window.dismissed();
        assertEquals(1, closed.get(), "a close, the client's dismiss or another page ends them");

        assertThrows(IllegalStateException.class, () -> window.reopen(() -> {
            throw new IllegalStateException("reopen boom");
        }));
        assertThrows(IllegalStateException.class, () -> window.hop(() -> {
            throw new IllegalStateException("hop boom");
        }));
        window.dismissed();
        assertEquals(2, closed.get(), "a repaint or a hop that threw leaves the next dismiss ending the window");
    }

    /**
     * Every page that makes picks ends its window through the one base, so none forgets: the base's dismiss is final
     * and goes through the tested window, its repaint and its hop keep it, a new window's end is the server's own undo
     * close, and the tree page sits on the base, repaints through it and answers through {@link TreeActions#event}.
     */
    @Test
    void everyPageThatMakesPicksEndsItsWindowThroughTheBase() throws IOException {
        Path tree = Path.of("src", "main", "java", "com", "ziggfreed", "common", "track", "tree");
        String base = Files.readString(tree.resolve("PickPage.java"), StandardCharsets.UTF_8);
        int dismiss = base.indexOf("public final void onDismiss(");
        assertTrue(dismiss > 0 && base.indexOf("window.dismissed()", dismiss) > dismiss,
                "the base's own dismiss, final, ends the window through the tested PickWindow");
        int repaint = base.indexOf("protected final void repaint(");
        assertTrue(repaint > 0 && base.indexOf("window.reopen(", repaint) > repaint,
                "a page's own repaint keeps the window open");
        int hop = base.indexOf("protected final void hop(");
        assertTrue(hop > 0 && base.indexOf("window.hop(", hop) > hop, "a hop keeps the window open");
        assertTrue(Files.readString(tree.resolve("PickWindow.java"), StandardCharsets.UTF_8)
                .contains("PickService.closeUndo("), "the window's end is the server's own undo close");

        for (String file : List.of("TreePage.java", "TrackChoosePage.java", "TrackComparePage.java")) {
            String page = Files.readString(tree.resolve(file), StandardCharsets.UTF_8);
            assertTrue(page.contains("extends PickPage<"), file + " sits on the base");
            assertTrue(!page.contains("void onDismiss("), file + " leaves its dismiss to the base");
            int handler = page.indexOf("public void handleDataEvent(");
            assertTrue(handler > 0 && page.indexOf("TreeActions.event(", handler) > handler,
                    file + ": handleDataEvent answers through TreeActions.event, the path these tests drive");
            int reopen = page.indexOf("public void reopen(");
            assertTrue(reopen > 0 && page.indexOf("repaint(", reopen) > reopen,
                    file + ": the page's own repaint goes through the base, so it keeps the picks undoable");
            assertTrue(!page.contains("openCustomPage("),
                    file + " never opens a page directly: that would end the undo window of its own picks");
        }
        // The Choose screen and Compare are pages of the track page's window: each joins it and goes back by a hop.
        for (String file : List.of("TrackChoosePage.java", "TrackComparePage.java")) {
            String page = Files.readString(tree.resolve(file), StandardCharsets.UTF_8);
            assertTrue(page.contains("TreeEventData.CODEC, joining)"), file + " joins the window it was opened from");
            assertTrue(page.contains("hop(player, ref, store, new TreePage(") && page.contains("window())"),
                    file + " goes back to the tree by a hop that keeps the window");
        }
        String trackPage = Files.readString(tree.resolve("TreePage.java"), StandardCharsets.UTF_8);
        assertTrue(trackPage.contains("new TrackChoosePage(") && trackPage.contains("new TrackComparePage(")
                && trackPage.contains("hop(player, ref, store, next)"),
                "the track page opens the Choose screen and Compare by a hop, in its window");
    }
}
