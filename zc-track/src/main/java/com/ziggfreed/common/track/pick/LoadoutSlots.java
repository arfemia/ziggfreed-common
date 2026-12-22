package com.ziggfreed.common.track.pick;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.asset.SlotRow;
import com.ziggfreed.common.util.Internal;

/**
 * Which saved builds a player may keep on a track, pure: every build from 1 to the track's {@code Loadouts.Max}, and
 * past it one build for each row of its {@code Loadouts.Slots}, in order (the first row numbers build {@code Max + 1},
 * the next {@code Max + 2}), each open while its row is (the shared {@link SlotRow} rule a stance's slots keep, the
 * row's {@code Pick} read on the track, {@code {Track}} its id). So {@code Max} is the one number an owner sets: the
 * rows follow it, and a word naming a build by its number ({@link #openedBy}) follows them. A track writing no rows
 * keeps exactly 1 to {@code Max}, asking nobody anything. A build whose row is not open yet is {@link #closed}, which
 * a page shows as locked while something on the server can still open it. {@code PickService} asks it of a live
 * player.
 */
@Internal
public final class LoadoutSlots {

    /** One saved build a row numbers past {@code Max} that is not open to the player yet: its number and its row. */
    public record Closed(int slot, @Nonnull SlotRow row) {
    }

    private LoadoutSlots() {
    }

    /** The build the row at {@code index} (from 0, in the rows' order) numbers on a track keeping {@code max}. Pure. */
    public static int numberAt(int max, int index) {
        return Math.max(0, max) + index + 1;
    }

    /**
     * The builds the rows number that are not open ({@link #open}), ascending, each with its row, a row nothing on the
     * server can open left out ({@code reachable} false: its key on sale nowhere, or shut for everyone), so a page
     * never shows a build no one can get. Pure.
     */
    @Nonnull
    public static List<Closed> closed(int max, @Nonnull List<SlotRow> rows, @Nullable String trackId,
            @Nonnull Predicate<String> owns, @Nonnull Predicate<GateSpec> passes,
            @Nonnull Predicate<SlotRow> reachable) {
        List<Closed> out = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            SlotRow row = rows.get(i);
            if (!row.opens(trackId, owns, passes) && reachable.test(row)) {
                out.add(new Closed(numberAt(max, i), row));
            }
        }
        return List.copyOf(out);
    }

    /**
     * The builds open, ascending: 1 to {@code max}, then the build each open row numbers ({@link #numberAt}), a row
     * opening on {@code trackId} ({@code owns} asked with a key pick's lower-cased id, {@code passes} with a row's
     * {@code Requires}).
     */
    @Nonnull
    public static List<Integer> open(int max, @Nonnull List<SlotRow> rows, @Nullable String trackId,
            @Nonnull Predicate<String> owns, @Nonnull Predicate<GateSpec> passes) {
        List<Integer> out = new ArrayList<>();
        for (int slot = 1; slot <= max; slot++) {
            out.add(slot);
        }
        for (int i = 0; i < rows.size(); i++) {
            if (rows.get(i).opens(trackId, owns, passes)) {
                out.add(numberAt(max, i));
            }
        }
        return List.copyOf(out);
    }

    /**
     * The saved builds the key pick {@code key} (any case) opens on {@code trackId}: the number of each row naming it
     * ({@link SlotRow#pick(String)}, {@code {Track}} filled), ascending; empty for a key no row names. What a text
     * naming a build by its number reads ({@code PickService.buildWord}), so the words follow {@code max} and the rows.
     * Pure.
     */
    @Nonnull
    public static List<Integer> openedBy(int max, @Nonnull List<SlotRow> rows, @Nullable String trackId,
            @Nullable String key) {
        String wanted = TrackKey.normalize(key);
        List<Integer> out = new ArrayList<>();
        for (int i = 0; i < rows.size() && !wanted.isEmpty(); i++) {
            if (wanted.equals(rows.get(i).pick(trackId))) {
                out.add(numberAt(max, i));
            }
        }
        return List.copyOf(out);
    }

    /** Is the build {@code slot} open: within {@code max}, or numbered by a row that is open? Pure. */
    public static boolean isOpen(int slot, int max, @Nonnull List<SlotRow> rows, @Nullable String trackId,
            @Nonnull Predicate<String> owns, @Nonnull Predicate<GateSpec> passes) {
        if (slot < 1) {
            return false;
        }
        if (slot <= max) {
            return true;
        }
        int index = slot - numberAt(max, 0);
        return index < rows.size() && rows.get(index).opens(trackId, owns, passes);
    }
}
