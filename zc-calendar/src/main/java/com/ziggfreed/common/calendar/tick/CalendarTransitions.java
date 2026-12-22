package com.ziggfreed.common.calendar.tick;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

import javax.annotation.Nonnull;

import com.ziggfreed.common.occurrence.Occurrence;
import com.ziggfreed.common.util.Internal;

/** What changed between two looks at the calendar. Pure. */
@Internal
public final class CalendarTransitions {

    private CalendarTransitions() {
    }

    /**
     * Runs present only {@code now} start; runs present only {@code before} end; a different run of the event
     * (the next of its year, or another year's) ends the one before and starts itself; a run whose days moved
     * is the same run. An end is a switch-off when {@code enabled} now says no for its event.
     */
    @Nonnull
    public static CalendarTick diff(@Nonnull Map<String, Occurrence> before, @Nonnull Map<String, Occurrence> now,
            @Nonnull Predicate<String> enabled, long nowMs, boolean booting) {
        List<CalendarTick.Ended> ended = new ArrayList<>();
        for (Map.Entry<String, Occurrence> previous : before.entrySet()) {
            Occurrence current = now.get(previous.getKey());
            if (current == null || !current.sameRun(previous.getValue())) {
                ended.add(new CalendarTick.Ended(previous.getValue(), !enabled.test(previous.getKey())));
            }
        }
        List<CalendarTick.Started> started = new ArrayList<>();
        for (Map.Entry<String, Occurrence> current : now.entrySet()) {
            Occurrence previous = before.get(current.getKey());
            if (previous == null || !previous.sameRun(current.getValue())) {
                started.add(new CalendarTick.Started(current.getValue(), booting));
            }
        }
        return new CalendarTick(nowMs, booting, now.keySet(), started, ended);
    }

    /**
     * {@code runs} with the conditions' turn added: an event live by a condition that is live {@code now} but was not
     * {@code before} rose; one that was but is not lapsed, switched off when {@code switchedOn} now says no.
     */
    @Nonnull
    public static CalendarTick withConditions(@Nonnull CalendarTick runs, @Nonnull Set<String> before,
            @Nonnull Set<String> now, @Nonnull Predicate<String> switchedOn) {
        List<CalendarTick.Lapsed> lapsed = new ArrayList<>();
        for (String id : before) {
            if (!now.contains(id)) {
                lapsed.add(new CalendarTick.Lapsed(id, !switchedOn.test(id)));
            }
        }
        List<String> rose = new ArrayList<>();
        for (String id : now) {
            if (!before.contains(id)) {
                rose.add(id);
            }
        }
        return new CalendarTick(runs.nowMs(), runs.booting(), runs.live(), runs.started(), runs.ended(), now, rose,
                lapsed);
    }
}
