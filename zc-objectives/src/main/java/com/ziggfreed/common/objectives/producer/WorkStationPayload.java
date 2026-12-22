package com.ziggfreed.common.objectives.producer;

import com.ziggfreed.common.progress.runtime.MomentPayload;

/**
 * What rides with a {@code WORK_STATION} moment, which only a mod with stations of its own can say happened: its record
 * implements this to say "a player finished one real piece of work at the station the moment targets", once per piece,
 * on the world thread. The library fires no such moment itself; what it knows of one is this marker, so its bonus rows
 * ({@code BonusMoment.WORK_STATION}) answer any mod's stations and never a moment fired by hand without the work.
 */
public interface WorkStationPayload extends MomentPayload {

    /** The objective kind id a station's finished work is fired under. */
    String KIND = "WORK_STATION";
}
