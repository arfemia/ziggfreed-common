package com.ziggfreed.common.track.fusion;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.track.TrackKey;

/**
 * What a player keeps in their fusion slots: per slot, the two parts fused there, in the order they cast; and which of
 * a consumer's keys names which slot ({@link #keys}). Immutable, replaced whole by every write ({@link Fusions}), kept
 * through the track store's fusion seam ({@code TrackStore.fusions}). A row whose slot has since closed (an admin
 * lowered the rank) is kept, unread, until it opens again, so nothing a player fused is lost.
 *
 * <p><b>Keys.</b> A consumer with keys of its own (a mod's ability keys) binds a key to a SLOT, never to the fusion
 * the slot holds: the key's id (the consumer's own, such as {@code mymod:key_1}, lower case) to the slot's key
 * ({@code <track>/<n>}). The key casts whatever the slot holds at the press, so an owner retuning or switching off the
 * file that named a pair (which moves the pair onto the plain chain's id) never empties the key, and a slot that
 * closes keeps its key, dormant, until it opens again. Fusing into a slot, clearing it or an admin's clear of every
 * slot never touches the keys.
 */
public final class HeldFusions {

    /** Nothing fused anywhere, no key bound. */
    public static final HeldFusions EMPTY = new HeldFusions(List.of(), Map.of());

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

    /** Each bound key's id to the slot it names, both lower case, sorted by key so a save is stable. */
    @Nonnull
    private final Map<String, String> keys;

    public HeldFusions(@Nonnull List<Held> rows) {
        this(rows, Map.of());
    }

    /** {@code rows} and {@code keys} (a key or a slot blank or null left out, the first spelling of a key kept). */
    public HeldFusions(@Nonnull List<Held> rows, @Nonnull Map<String, String> keys) {
        List<Held> kept = new ArrayList<>(rows.size());
        for (Held row : rows) {
            if (row != null && !row.slot().isEmpty() && !row.first().isEmpty() && !row.second().isEmpty()
                    && kept.stream().noneMatch(k -> k.slot().equals(row.slot()))) {
                kept.add(row);
            }
        }
        this.rows = List.copyOf(kept);
        TreeMap<String, String> bound = new TreeMap<>();
        for (Map.Entry<String, String> key : keys.entrySet()) {
            String id = TrackKey.normalize(key.getKey());
            String slot = TrackKey.normalize(key.getValue());
            if (!id.isEmpty() && !slot.isEmpty()) {
                bound.putIfAbsent(id, slot);
            }
        }
        this.keys = Collections.unmodifiableMap(new LinkedHashMap<>(bound));
    }

    /** Every row, in the order written. */
    @Nonnull
    public List<Held> rows() {
        return rows;
    }

    /** Every bound key's id to the slot it names, sorted by key. */
    @Nonnull
    public Map<String, String> keys() {
        return keys;
    }

    /** Nothing fused and no key bound. */
    public boolean isEmpty() {
        return rows.isEmpty() && keys.isEmpty();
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

    /** The slot the key {@code key} (any case) names, open or not, or null when it names none. */
    @Nullable
    public String keyed(@Nullable String key) {
        return keys.get(TrackKey.normalize(key));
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
        return new HeldFusions(next, keys);
    }

    /** This record with slot {@code slot} emptied (its keys kept); this one when it held nothing. */
    @Nonnull
    public HeldFusions without(@Nullable String slot) {
        Held gone = in(slot);
        if (gone == null) {
            return this;
        }
        List<Held> next = new ArrayList<>(rows);
        next.remove(gone);
        return of(next, keys);
    }

    /** This record with every slot emptied and every key kept. */
    @Nonnull
    public HeldFusions withoutRows() {
        return rows.isEmpty() ? this : of(List.of(), keys);
    }

    /** This record with the key {@code key} naming the slot {@code slot}, replacing what it named. */
    @Nonnull
    public HeldFusions withKey(@Nonnull String key, @Nonnull String slot) {
        Map<String, String> next = new LinkedHashMap<>(keys);
        next.put(TrackKey.normalize(key), TrackKey.normalize(slot));
        return new HeldFusions(rows, next);
    }

    /** This record with the key {@code key} naming no slot; this one when it named none. */
    @Nonnull
    public HeldFusions withoutKey(@Nullable String key) {
        String id = TrackKey.normalize(key);
        if (!keys.containsKey(id)) {
            return this;
        }
        Map<String, String> next = new LinkedHashMap<>(keys);
        next.remove(id);
        return of(rows, next);
    }

    @Nonnull
    private static HeldFusions of(@Nonnull List<Held> rows, @Nonnull Map<String, String> keys) {
        return rows.isEmpty() && keys.isEmpty() ? EMPTY : new HeldFusions(rows, keys);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof HeldFusions other && other.rows.equals(rows) && other.keys.equals(keys);
    }

    @Override
    public int hashCode() {
        return rows.hashCode() * 31 + keys.hashCode();
    }
}
