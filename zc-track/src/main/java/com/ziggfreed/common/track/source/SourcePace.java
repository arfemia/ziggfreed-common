package com.ziggfreed.common.track.source;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackService;
import com.ziggfreed.common.track.curve.PaceTable;

/**
 * The one reading of the Pace a source row priced in minutes uses (R609): the Pace of a track's curve, and what a row
 * pays or shows at a level. {@link TrackSourceReactions} pays through it and a consumer's screen (a skill's page, the
 * Almanac, a tooltip) shows through it, so what a row shows is what it pays. A track with no Pace reads {@link PaceTable#NONE}, a consumer's own climb
 * ({@link OwnClimbs}) the Pace it answers, and a track not usable here {@link PaceTable#NONE}: a row priced in minutes there is worth nothing.
 */
public final class SourcePace {

    private SourcePace() {
    }

    /** The Pace of {@code trackId}'s curve, {@link PaceTable#NONE} for a track this server does not have. */
    @Nonnull
    public static PaceTable of(@Nullable String trackId) {
        if (trackId == null || trackId.isBlank()) {
            return PaceTable.NONE;
        }
        TrackDef def = TrackService.def(trackId.trim());
        return def == null ? OwnClimbs.pace(trackId) : def.pace();
    }

    /** What one unit of {@code row}'s moment is worth on {@code trackId} at {@code level} ({@link SourceRow#valueAt}). */
    public static double valueAt(@Nonnull SourceRow row, @Nullable String trackId, int level) {
        return row.valueAt(row.inMinutes() ? of(trackId) : PaceTable.NONE, level);
    }

    /** What {@code row} pays one moment of {@code amount} and {@code maxHealth} on {@code trackId} at {@code level}. */
    public static double payFor(@Nonnull SourceRow row, @Nullable String trackId, int level, double amount,
            double maxHealth) {
        return row.payFor(amount, maxHealth, row.inMinutes() ? of(trackId) : PaceTable.NONE, level);
    }
}
