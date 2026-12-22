package com.ziggfreed.common.objectives.book;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.util.Internal;

/**
 * One of the book's tabs, painted inside the shell. The shell owns the frame, the rail, the header band, the
 * toasts and the answer to every event; a tab owns its document (appended into the shell's {@code #TabBody}
 * before {@link #build} runs, its root addressed as {@link BookContext#body()}) and what happens inside it.
 *
 * <p>A tab hears every event first except a close and a consumer's {@code ext} click. Returning true says the
 * tab took it: it answers through the context ({@link BookContext#sendPartial}, {@link BookContext#reopen}) and
 * records any state a partial changed with {@link BookContext#keep}; a tab that returns true without answering
 * is answered with an empty update. Returning false hands the event to the shell, which answers a verb on the
 * same state through {@link BookContext#refresh} (in place through {@link #repaint} where the tab repaints) and
 * every other {@link BookActions} action by reopening on the next state, so a tab need take only what it can show
 * better than that (a selection, a section toggle, a pin, a claim).
 */
@Internal
public interface BookTab {

    /** {@link ObjectiveBookPage#TAB_QUESTS} or {@link ObjectiveBookPage#TAB_ACHIEVEMENTS}. */
    @Nonnull
    String id();

    /** The document the shell appends into {@code #TabBody}, a path under {@code Common/UI/Custom/}. */
    @Nonnull
    String document();

    /** Paint the tab into a full build. Never throws past the shell, which logs and keeps the page. */
    void build(@Nonnull BookContext ctx);

    /** Take {@code action} (true) or hand it to the shell (false). */
    boolean handle(@Nonnull BookContext ctx, @Nonnull String action, @Nonnull ObjectiveBookEventData data);

    /**
     * Paint again, from a fresh read, what changes when the book's holdings change on the same state (a verb: an
     * accept, a collect, a pin, a claim), into {@code ctx}'s builders, which the page base sends as one partial update
     * (zc's {@code ZigPage.refresh}, reached through {@link BookContext#refresh}), so every list keeps its scroll.
     * Only what the last build or partial drew is repainted: a list cleared and appended again inside its own scroll
     * group, never an ancestor of one; every element bound is appended in this same paint; a live control bound once
     * in the build is only painted. It never answers (the context refuses). False when only a build tells the truth
     * (nothing painted yet, another view, a list that emptied): the page then opens again on the same state. The
     * default is false, so a tab that does not repaint is reopened as before.
     */
    default boolean repaint(@Nonnull BookContext ctx) {
        return false;
    }

    /**
     * The tab's search row, relative to its document's root (for example {@code "#Search"}), whose live text
     * every {@link BookContext#binding} carries; null for a tab with none.
     */
    @Nullable
    default String searchRow() {
        return null;
    }
}
