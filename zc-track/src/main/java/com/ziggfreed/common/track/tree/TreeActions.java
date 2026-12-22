package com.ziggfreed.common.track.tree;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.ui.kit.ActionSlot;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * How a track's page ({@link TreePage}) answers each event, apart from the page so a unit JVM drives it: every event
 * gets exactly one answer, since a client whose event goes unanswered stays locked. A view, a talent, a road row, a
 * decade, the respec and each of the panel's buttons do their part and then refresh the page on what now stands (a
 * partial update where the page can send one, else a repaint), so a press that throws, or a stale row, still answers
 * and shows the truth; a consumer's button and another page of the window leave for another screen, or repaint when
 * nothing took it; a close closes; anything else (an empty action, one this page never binds) gets an empty update. A
 * player who cannot be read is answered with an empty update too, and an answer that throws falls back to one. The way
 * back is no event of these: the page base ({@code ui/ZigPage}) answers its one Back before a page reads the event.
 *
 * <p>The page's undo window ({@link PickWindow}, kept by its base, {@link PickPage}) closes with the page: on its
 * close, on the client's dismiss, when its way back or a consumer's button opens another screen, and when another page
 * takes its place, but never on its own repaint or refresh, nor a hop to another page of the same window (a way back to
 * one included).
 *
 * <p>A page of the same shape (tabs, a list, a reading page with three buttons) answers through it too: the stance
 * page ({@code stance.StancePage}) does, with {@link TreeEventData} as its event, its host leaving the track page's
 * own steps at their defaults.
 */
@Internal
public final class TreeActions {

    /** The frame's close button. */
    public static final String CLOSE = "close";

    /** A tab's click ({@code Tab} on the event): a page's tab, or a track page's view. */
    public static final String TAB = "tab";

    /** A row's click ({@code Row} on the event): a page's row, or a talent on a track page's board. */
    public static final String SELECT = "select";

    /** The reading page's main button, on whatever row it shows (a track page's Spend). */
    public static final String PRIMARY = "primary";

    /** The reading page's second button (a track page's Undo last). */
    public static final String SECONDARY = "secondary";

    /** The reading page's danger button. */
    public static final String DANGER = "danger";

    /** A road row's action ({@code Row} on the event: the row's id): a point to spend, a reward to collect. */
    public static final String ROAD = "road";

    /** A folded decade's click ({@code Row} on the event: the decade's id): it unfolds, or folds again. */
    public static final String DECADE = "decade";

    /** A track page's respec, armed on its first press. */
    public static final String RESPEC = "respec";

    /** A consumer's button beside the views ({@code Tab} on the event: the button's id): another screen. */
    public static final String BUTTON = "button";

    /**
     * One of a page's own tools ({@code Tab} on the event: which): a track page's plan switch, its plan's spend, the
     * take back of remembered picks, a talent added to or taken out of the plan.
     */
    public static final String TOOL = "tool";

    /**
     * Another page of the same undo window ({@code Tab} on the event: which, and what it reads, as
     * {@code <page>:<id>}): the Choose screen for a choice, Compare for a saved build.
     */
    public static final String OPEN = "open";

    /** Every action that steps on the page and then refreshes it. */
    static final List<String> STEPS = List.of(TAB, SELECT, PRIMARY, SECONDARY, DANGER, ROAD, DECADE, RESPEC, TOOL);

    /** Every action that leaves for another screen. */
    static final List<String> LEAVES = List.of(BUTTON, OPEN);

    /** Every action the page binds. */
    static final List<String> ALL = List.of(CLOSE, TAB, SELECT, PRIMARY, SECONDARY, DANGER, ROAD, DECADE, RESPEC,
            TOOL, BUTTON, OPEN);

    /** What the page does for an event: its steps, and its ways to answer. */
    public interface Host<P> {

        /** The player the event came from, or null when there is none to answer for. */
        @Nullable
        P player();

        /** Show the tab {@code tab}. */
        void tab(@Nonnull P player, @Nonnull String tab);

        /** Read the row {@code row}. */
        void select(@Nonnull P player, @Nonnull String row);

        /** Press the button in {@code slot} on the row the page shows (it may only arm, or raise a toast). */
        void press(@Nonnull P player, @Nonnull ActionSlot slot);

        /** Press the road row {@code row}'s action. Nothing on a page with no road. */
        default void road(@Nonnull P player, @Nonnull String row) {
        }

        /** Fold or unfold the road's decade {@code decade}. Nothing on a page with no road. */
        default void decade(@Nonnull P player, @Nonnull String decade) {
        }

        /** Press the respec (it may only arm, or raise a toast). Nothing on a page with none. */
        default void respec(@Nonnull P player) {
        }

        /** Use the page's own tool {@code tool} ({@link #TOOL}). Nothing on a page with none. */
        default void tool(@Nonnull P player, @Nonnull String tool) {
        }

        /**
         * Leave for another screen (a consumer's {@link #BUTTON} named by {@code tab}, or another page of the window,
         * {@link #OPEN}): true when one took the screen, which is the answer; false repaints. A page with nowhere to go
         * answers false.
         */
        default boolean leave(@Nonnull P player, @Nonnull String action, @Nullable String tab) {
            return false;
        }

        /** Answer a step on what now stands: a partial update where the page can send one, else a repaint. */
        default void refresh(@Nonnull P player) {
            reopen(player);
        }

        /** Repaint the page on what now stands: an answer. */
        void reopen(@Nonnull P player);

        /** Close the page: an answer. */
        void close(@Nonnull P player);

        /** An empty update: an answer that changes nothing. */
        void answer();
    }

    private TreeActions() {
    }

    /** Answer one event on {@code page}, exactly once. Never throws. */
    public static <P> void event(@Nonnull Host<P> page, @Nullable String action, @Nullable String tab,
            @Nullable String row) {
        P player;
        try {
            player = page.player();
        } catch (Throwable t) {
            SafeLog.warn("[tree] the tree page could not read who clicked: " + t.getMessage());
            answer(page);
            return;
        }
        if (player == null) {
            answer(page);
            return;
        }
        String act = action == null ? "" : action.trim();
        try {
            if (CLOSE.equals(act)) {
                page.close(player);
            } else if (LEAVES.contains(act)) {
                if (!leave(page, player, act, tab)) {
                    page.reopen(player);
                }
            } else if (STEPS.contains(act)) {
                step(page, player, act, tab, row);
                page.refresh(player);
            } else {
                page.answer();
            }
        } catch (Throwable t) {
            SafeLog.warn("[tree] the tree page could not answer '" + act + "': " + t.getMessage());
            answer(page);
        }
    }

    /** One step; a tab or a row naming nothing does nothing. A step that throws is logged, never raised. */
    private static <P> void step(@Nonnull Host<P> page, @Nonnull P player, @Nonnull String act,
            @Nullable String tab, @Nullable String row) {
        try {
            switch (act) {
                case TAB -> {
                    if (tab != null && !tab.isBlank()) {
                        page.tab(player, tab.trim());
                    }
                }
                case SELECT -> {
                    if (row != null && !row.isBlank()) {
                        page.select(player, row.trim());
                    }
                }
                case PRIMARY -> page.press(player, ActionSlot.PRIMARY);
                case SECONDARY -> page.press(player, ActionSlot.SECONDARY);
                case DANGER -> page.press(player, ActionSlot.DANGER);
                case ROAD -> {
                    if (row != null && !row.isBlank()) {
                        page.road(player, row.trim());
                    }
                }
                case DECADE -> {
                    if (row != null && !row.isBlank()) {
                        page.decade(player, row.trim());
                    }
                }
                case RESPEC -> page.respec(player);
                case TOOL -> {
                    if (tab != null && !tab.isBlank()) {
                        page.tool(player, tab.trim());
                    }
                }
                default -> {
                }
            }
        } catch (Throwable t) {
            SafeLog.warn("[tree] a step on the tree page failed; the page shows what stands", t);
        }
    }

    /** A leave; one that throws is logged and counts as opening nothing, so the page repaints. */
    private static <P> boolean leave(@Nonnull Host<P> page, @Nonnull P player, @Nonnull String act,
            @Nullable String tab) {
        try {
            return page.leave(player, act, tab == null ? null : tab.trim());
        } catch (Throwable t) {
            SafeLog.warn("[tree] the tree page could not open what was asked; it shows what stands", t);
            return false;
        }
    }

    /** The empty update, its own throw only logged: nothing is left to answer with. */
    private static void answer(@Nonnull Host<?> page) {
        try {
            page.answer();
        } catch (Throwable t) {
            SafeLog.warn("[tree] the tree page could not answer an event: " + t.getMessage());
        }
    }
}
