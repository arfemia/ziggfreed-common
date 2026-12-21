package com.ziggfreed.common.ui;

import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.UUID;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;

/**
 * The way back an open queued on a later task carries ({@link PageBack#later}): a dungeon's gate and its confirm screen
 * open two tasks after the click that asked, and a hop that dropped the way back left the page without its Back. Tagged
 * because a page's class starts the engine's logger.
 */
@Tag("engine-items")
class PageBackLaterTest {

    private static final UUID PLAYER = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID OTHER = UUID.fromString("00000000-0000-0000-0000-000000000002");

    /** A way back told apart by identity alone, so it names no destination. */
    private static PageBack wayBack() {
        return PageBack.to(null);
    }

    @Test
    void anOpenThatHopsTwiceKeepsTheWayBackItWasAskedWith() {
        PageBack asked = wayBack();
        Runnable[] hop = new Runnable[2];
        PageBack.Handoff[] taken = new PageBack.Handoff[1];
        PageBack.handing(asked, PLAYER, () -> hop[0] = PageBack.later(PLAYER,
                () -> hop[1] = PageBack.later(PLAYER, () -> taken[0] = PageBack.take(PLAYER))));
        hop[0].run();
        hop[1].run();
        assertNotNull(taken[0], "the page the second hop builds is handed a way back");
        assertSame(asked, taken[0].back);
        assertNull(PageBack.take(PLAYER), "nothing is left waiting once the open has run");
    }

    @Test
    void askedFromTheWorldOrForAnotherPlayerItCarriesNoWayBack() {
        PageBack.Handoff[] taken = new PageBack.Handoff[1];
        PageBack.later(PLAYER, () -> taken[0] = PageBack.take(PLAYER)).run();
        assertNull(taken[0].back, "asked for from the world: no Back");

        Runnable[] hop = new Runnable[1];
        PageBack.handing(wayBack(), OTHER,
                () -> hop[0] = PageBack.later(PLAYER, () -> taken[0] = PageBack.take(PLAYER)));
        hop[0].run();
        assertNull(taken[0].back, "another player's way back is never taken");
    }
}
