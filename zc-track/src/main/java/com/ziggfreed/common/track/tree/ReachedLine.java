package com.ziggfreed.common.track.tree;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;

/**
 * When a track's level was reached, in words that stay true tomorrow (digest 228, the Road's "You reached level 52
 * today"): today, yesterday, a few days ago, then a plain date (the month and the day as numbers, each locale ordering
 * them in its own line), then "over a year ago". Counted in whole calendar days of the server's zone, read from the
 * stored time at every paint, so the words move on at midnight and read the same after a restart. Pure: a unit JVM
 * holds its day edges.
 */
final class ReachedLine {

    /** Which words a reached time takes. */
    enum When {
        TODAY,
        YESTERDAY,
        /** Two to six days ago: "3 days ago". */
        DAYS,
        /** A week to a year ago: the month and the day. */
        DATE,
        /** More than a year ago: the date alone would leave the year out. */
        LONG_AGO
    }

    /** A reached time as its line reads it: its words, the whole days since, and its month and day of the month. */
    record Day(@Nonnull When when, int days, int month, int dayOfMonth) {
    }

    /** From this many days ago the line names the date. */
    static final int DATE_FROM = 7;

    /** From this many days ago the line says it was over a year ago. */
    static final int YEAR_DAYS = 365;

    private ReachedLine() {
    }

    /** How long ago {@code atMs} was at {@code nowMs}, in whole calendar days of {@code zone} (a clock set back: today). */
    @Nonnull
    static Day dayOf(long atMs, long nowMs, @Nonnull ZoneId zone) {
        LocalDate at = Instant.ofEpochMilli(atMs).atZone(zone).toLocalDate();
        LocalDate now = Instant.ofEpochMilli(nowMs).atZone(zone).toLocalDate();
        long days = Math.max(0L, ChronoUnit.DAYS.between(at, now));
        When when = days == 0L ? When.TODAY : days == 1L ? When.YESTERDAY : days < DATE_FROM ? When.DAYS
                : days < YEAR_DAYS ? When.DATE : When.LONG_AGO;
        return new Day(when, (int) Math.min(Integer.MAX_VALUE, days), at.getMonthValue(), at.getDayOfMonth());
    }

    /**
     * "You reached level {@code level} today" and its siblings for a level reached at {@code atMs}; null when no time
     * is on record ({@code atMs} 0).
     */
    @Nullable
    static Message of(int level, long atMs, long nowMs, @Nonnull ZoneId zone) {
        if (atMs <= 0L) {
            return null;
        }
        Day day = dayOf(atMs, nowMs, zone);
        return switch (day.when()) {
            case TODAY -> TreeText.line("road.reached.today", level);
            case YESTERDAY -> TreeText.line("road.reached.yesterday", level);
            case DAYS -> TreeText.line("road.reached.days", level, day.days());
            case DATE -> TreeText.line("road.reached.on", level, day.month(), day.dayOfMonth());
            case LONG_AGO -> TreeText.line("road.reached.long", level);
        };
    }
}
