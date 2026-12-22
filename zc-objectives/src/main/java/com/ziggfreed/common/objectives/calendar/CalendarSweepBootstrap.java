package com.ziggfreed.common.objectives.calendar;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.calendar.CalendarRuntime;
import com.ziggfreed.common.calendar.event.CalendarEventEndedEvent;
import com.ziggfreed.common.calendar.event.CalendarEventStartedEvent;
import com.ziggfreed.common.instance.hub.HubRefresh;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * Hangs the placement sweep on the calendar's two native events and on its tick (a condition's rise and lapse),
 * and the boost tiles' re-sync and the hub's change of dressings on the calendar's tick. Registration only; every
 * decision lives in {@link CalendarPlacementSweep}, {@link CalendarBoostTiles} and {@link HubRefresh}.
 */
@Internal
public final class CalendarSweepBootstrap {

    private CalendarSweepBootstrap() {
    }

    /**
     * Listen for every calendar start and end on the shared bus, and for every look of the calendar's tick, where a
     * condition rises and lapses with no native event. Call from plugin {@code setup()}, after the calendar module
     * installed: the boot's resumed start fires and the tick starts on {@code BootEvent}, after every setup has
     * returned.
     */
    public static void registerPlacementSweeps(@Nonnull PluginBase plugin) {
        try {
            plugin.getEventRegistry().registerGlobal(CalendarEventStartedEvent.class,
                    CalendarPlacementSweep::onStarted);
            plugin.getEventRegistry().registerGlobal(CalendarEventEndedEvent.class,
                    CalendarPlacementSweep::onEnded);
        } catch (Throwable t) {
            SafeLog.warn("[placement] could not hang the placement sweep on the calendar's events", t);
        }
        try {
            CalendarRuntime.ticker().listen(CalendarPlacementSweep::onTick);
        } catch (Throwable t) {
            SafeLog.warn("[placement] could not hang the placement sweep on the calendar's tick, so a character "
                    + "placed by a Moon or Live event changes only at its world's next sweep", t);
        }
    }

    /**
     * Hear every look of the calendar's tick that began or ended something, a run or a condition, for the open hub
     * copies ({@link HubRefresh}), which wear a season's dressings. Call from plugin {@code setup()}, after the
     * calendar module installed: the tick starts on {@code BootEvent}.
     */
    public static void registerHubRefresh() {
        try {
            CalendarRuntime.ticker().listen(tick -> {
                if (!tick.changed()) {
                    return;
                }
                HubRefresh.onCalendarChange();
            });
        } catch (Throwable t) {
            SafeLog.warn("[hub] could not hang the hub's dressings on the calendar's tick, so an open hub copy keeps "
                    + "a season's look until it empties", t);
        }
    }

    /**
     * Hear every look of the calendar's tick for the boost tiles ({@link CalendarBoostTiles}). Call from plugin
     * {@code setup()}, after the calendar module installed: the tick starts on {@code BootEvent}.
     */
    public static void registerBoostTiles() {
        try {
            CalendarRuntime.ticker().listen(CalendarBoostTiles::onTick);
        } catch (Throwable t) {
            SafeLog.warn("[boost] could not hang the boost tiles on the calendar's tick, so a tile may outlast its "
                    + "season until the player's next refresh", t);
        }
    }
}
