package com.ziggfreed.common.track.fusion;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.track.TrackKey;

/**
 * What a player keeps in their fusion slots: per slot, the two parts fused there, in the order they cast. Immutable,
 * replaced whole by every write ({@link Fusions}), kept through the track store's fusion seam
 * ({@code TrackStore.fusions}). A row whose slot has since closed (an admin lowered the rank) is kept, unread, until it
 * opens again, so nothing a player fused is lost.
 */
public final class HeldFusions {

    /** Nothing fused anywhere. */
    public static final HeldFusions EMPTY = new HeldFusions(List.of());

    /** One slot's fusion: the slot's key ({@code <track>/<n>}, lower case) and the two parts as fused, lower case. */
    public record Held(@Nonnull String slot, @Nonnull String first, @Nonnull String second) {

        public Held {
            slot = TrackKey.normalize(slot);
            first = TrackKey.normalize(first);
            second = TrackKey.normalize(second);
        }
    }

    @Nonnull
    private final List<Held> rows;

    public HeldFusions(@Nonnull List<Held> rows) {
        List<Held> kept = new ArrayList<>(rows.size());
        for (Held row : rows) {
            if (row != null && !row.slot().isEmpty() && !row.first().isEmpty() && !row.second().isEmpty()
                    && kept.stream().noneMatch(k -> k.slot().equals(row.slot()))) {
                kept.add(row);
            }
        }
        this.rows = List.copyOf(kept);
    }

    /** Every row, in the order written. */
    @Nonnull
    public List<Held> rows() {
        return rows;
    }

    public boolean isEmpty() {
        return rows.isEmpty();
    }

    /** The row of slot {@code slot} (any case), or null when it holds nothing. */
    @Nullable
    public Held in(@Nullable String slot) {
        String key = TrackKey.normalize(slot);
        for (Held row : rows) {
            if (row.slot().equals(key)) {
                return row;
            }
        }
        return null;
    }

    /** This record with slot {@code slot} holding {@code first} then {@code second}, replacing what it held. */
    @Nonnull
    public HeldFusions with(@Nonnull String slot, @Nonnull String first, @Nonnull String second) {
        List<Held> next = new ArrayList<>(rows.size() + 1);
        String key = TrackKey.normalize(slot);
        boolean placed = false;
        for (Held row : rows) {
            if (row.slot().equals(key)) {
                next.add(new Held(key, first, second));
                placed = true;
            } else {
                next.add(row);
            }
        }
        if (!placed) {
            next.add(new Held(key, first, second));
        }
        return new HeldFusions(next);
    }

    /** This record with slot {@code slot} emptied; this one when it held nothing. */
    @Nonnull
    public HeldFusions without(@Nullable String slot) {
        Held gone = in(slot);
        if (gone == null) {
            return this;
        }
        List<Held> next = new ArrayList<>(rows);
        next.remove(gone);
        return next.isEmpty() ? EMPTY : new HeldFusions(next);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof HeldFusions other && other.rows.equals(rows);
    }

    @Override
    public int hashCode() {
        return rows.hashCode();
    }
}
