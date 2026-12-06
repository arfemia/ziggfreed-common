package com.ziggfreed.common.track.tree;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.track.pick.PickService;

/**
 * One stretch of pages a player makes picks on, which ends when they leave it: the picks made on any of its pages stay
 * undoable ({@link PickService#undo}) until the player leaves the window, never past five minutes ({@code PickUndo}).
 * A page's own repaint ({@link #reopen}) and a hop between the window's pages ({@link #hop}: the Road and the Talent
 * tree, the Choose screen, Compare) keep it open, though the engine runs each as a dismiss of the page they replace;
 * any other dismiss (the close button, the client's own, another page opened over it) ends it through
 * {@link PickService#closeUndo}. Every page that makes picks holds one through {@link PickPage}, so none forgets the
 * close. World thread, like every page event and dismiss.
 */
public final class PickWindow {

    @Nonnull private final Runnable close;
    private int keeping;

    /** A window that ends with {@code close} (a test's counter; a page's is {@link #of}). */
    PickWindow(@Nonnull Runnable close) {
        this.close = close;
    }

    /** A new window for {@code player}: leaving it ends their undo window. */
    @Nonnull
    public static PickWindow of(@Nullable UUID player) {
        return new PickWindow(() -> PickService.closeUndo(player));
    }

    /** Run the page's own repaint: the dismiss it causes keeps the window open. */
    public void reopen(@Nonnull Runnable repaint) {
        keep(repaint);
    }

    /**
     * Open another page of this window in place of the one open ({@code open} builds it with this window): the dismiss
     * of the page it replaces keeps the window open, and the page it opens ends it when the player leaves that one.
     */
    public void hop(@Nonnull Runnable open) {
        keep(open);
    }

    /** A page of the window was dismissed: unless by a repaint or a hop, the player left it, and it ends. */
    public void dismissed() {
        if (keeping == 0) {
            close.run();
        }
    }

    private void keep(@Nonnull Runnable step) {
        keeping++;
        try {
            step.run();
        } finally {
            keeping--;
        }
    }
}
