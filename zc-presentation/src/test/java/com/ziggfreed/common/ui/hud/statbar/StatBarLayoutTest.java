package com.ziggfreed.common.ui.hud.statbar;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.ziggfreed.common.ui.hud.HudPosition;

/**
 * A bar beside a HUD starts where that HUD's content starts and is as wide as it (or the least width), at every corner,
 * offset, side and stack, and never leaves the HUD's box; a HUD that reports nothing of its own gets a bar over its
 * whole box.
 */
class StatBarLayoutTest {

    private static final int HOST_WIDTH = 400;
    private static final int HOST_HEIGHT = 60;

    @Test
    void aBarStartsAndEndsWithWhatTheHudBesideItShows() {
        for (HudPosition.AnchorEdge edge : HudPosition.AnchorEdge.values()) {
            for (HudPosition.HorizontalEdge horizontal : HudPosition.HorizontalEdge.values()) {
                for (int offset : new int[] {0, 24, 900}) {
                    HudPosition host = new HudPosition(edge, horizontal, offset, offset);
                    for (boolean below : new boolean[] {false, true}) {
                        for (int stacked = 0; stacked < 3; stacked++) {
                            for (int left = 0; left <= HOST_WIDTH; left += 20) {
                                for (int width = 20; left + width <= HOST_WIDTH; width += 20) {
                                    check(StatBarLayout.beside(host, HOST_WIDTH, HOST_HEIGHT, left, width, below, 4,
                                            stacked), host, left, width);
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    private static void check(StatBarLayout.Box box, HudPosition host, int left, int width) {
        String at = host + ", content " + left + "+" + width;
        assertEquals(host.getHorizontalEdge(), box.horizontal(), at + ": the slot is pinned as the HUD is");
        assertEquals(host.getOffsetX(), box.offsetX(), at + ": the slot is pinned as the HUD is");
        assertEquals(HOST_WIDTH, box.width(), at + ": the slot is as wide as the HUD's box");
        assertEquals(Math.max(StatBarLayout.MIN_WIDTH, width), box.barWidth(), at + ": the bar's width");
        assertTrue(box.barLeft() + box.barWidth() <= HOST_WIDTH, at + ": the bar stays in the box");
        if (left + StatBarLayout.MIN_WIDTH <= HOST_WIDTH) {
            assertEquals(left, box.barLeft(), at + ": the bar starts with the content");
        } else {
            assertEquals(HOST_WIDTH, box.barLeft() + box.barWidth(), at + ": out of room, it ends with the box");
        }
    }

    @Test
    void aHudThatReportsItsWholeBoxAndAStandingBarFillTheirSlot() {
        HudPosition at = new HudPosition(HudPosition.AnchorEdge.BOTTOM, HudPosition.HorizontalEdge.RIGHT, 16, 90);
        for (int width : new int[] {100, StatBarLayout.MIN_WIDTH, 328}) {
            StatBarLayout.Box beside = StatBarLayout.beside(at, width, HOST_HEIGHT, 0, width, false, 4, 0);
            assertEquals(0, beside.barLeft());
            assertEquals(width, beside.barWidth());
        }
        StatBarLayout.Box standing = StatBarLayout.standing(at, 240);
        assertEquals(0, standing.barLeft());
        assertEquals(standing.width(), standing.barWidth());
    }
}
