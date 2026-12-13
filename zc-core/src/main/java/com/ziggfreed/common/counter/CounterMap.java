package com.ziggfreed.common.counter;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * A bag of named long tallies, and nothing else: no owner, no persistence, no engine types. It is
 * the value half of this package, so anything that already knows WHOSE numbers these are (an entry
 * in a table, a row loaded from a file, a per-subject record behind a {@link CounterStore}) can hold
 * one and get the same arithmetic every other holder gets.
 *
 * <p><b>Two ways to move a tally, and they are not interchangeable.</b> {@link #add} accumulates,
 * which is what "how many times has this happened" wants. {@link #highWater} raises a ceiling, which
 * is what "the best they have ever reached" wants - a run of 5 followed by a run of 4 must leave the
 * tally at 5, not 9. Merging two bags has the same two flavours ({@link #mergeSums} and
 * {@link #mergeHighWater}), so an aggregate across several bags keeps the meaning each key had.
 *
 * <p><b>A key is matched without regard to case, and a write spells it the writer's way.</b>
 * {@code Mob_Kills}, {@code mob_kills} and {@code MOB_KILLS} are one tally: a read under any of them
 * finds it, and a write under any of them replaces it, re-spelled as the writer spelled it. That is
 * what lets a consumer change a key's casing with no migration: a bag loaded from an older save
 * still answers under the new spelling, the entry takes that spelling the next time it is written,
 * and an entry nobody writes again keeps the spelling it was saved under.
 *
 * <p>A key whose value reaches exactly zero is DROPPED rather than stored, so a bag that has been
 * cleared out costs nothing to persist and {@link #isEmpty()} means what it says. Reading an absent
 * key is always {@code 0}, never an error.
 *
 * <p>The backing map is lazily allocated and the field is deliberately plain, so a serializer that
 * walks fields (a JSON store, a file-backed table) round-trips a bag with no adapter.
 *
 * <p>Not thread-safe by itself. A holder that shares one across threads guards it, exactly as it
 * would guard any other mutable value it owns.
 */
public final class CounterMap {

    /** Lazily allocated so an untouched bag carries no map at all. */
    @Nullable private Map<String, Long> values;

    public CounterMap() {
    }

    /** A bag holding a copy of {@code seed}; null, empty, and zero-valued entries are skipped. */
    @Nonnull
    public static CounterMap of(@Nullable Map<String, Long> seed) {
        CounterMap out = new CounterMap();
        if (seed != null && !seed.isEmpty() && asciiKeys(seed)) {
            out.sumIntoEmpty(seed);
        } else {
            out.mergeSums(seed);
        }
        return out;
    }

    /**
     * {@link #mergeSums(Map)} into this bag while it is still empty, every key of {@code seed} ASCII: the same
     * writes in the same order, each finding the spelling it replaces through a lower-cased index instead of
     * {@link #storedKey}'s scan, which made a copy cost the square of its size (a stat board copies a player's
     * whole bag on every write). It answers what the scan answers: a bag filled only through {@link #set} holds
     * at most one spelling of a key, and between two ASCII keys {@code equalsIgnoreCase} is exactly equality
     * of their {@code Locale.ROOT} lower case.
     */
    private void sumIntoEmpty(@Nonnull Map<String, Long> seed) {
        Map<String, String> spelled = new HashMap<>();
        for (Map.Entry<String, Long> entry : seed.entrySet()) {
            String key = entry.getKey();
            Long delta = entry.getValue();
            if (key == null || delta == null || key.isBlank() || delta == 0L) {
                continue;
            }
            String folded = key.toLowerCase(Locale.ROOT);
            String stored = spelled.get(folded);
            long value = (stored == null ? 0L : values.get(stored)) + delta;
            if (value == 0L) {
                if (stored != null) {
                    values.remove(stored);
                    spelled.remove(folded);
                }
                continue;
            }
            if (values == null) {
                values = new LinkedHashMap<>();
            } else if (stored != null && !stored.equals(key)) {
                values.remove(stored);
            }
            values.put(key, value);
            spelled.put(folded, key);
        }
    }

    /** True when every key of {@code seed} that is not null is plain ASCII. */
    private static boolean asciiKeys(@Nonnull Map<String, Long> seed) {
        for (String key : seed.keySet()) {
            if (key == null) {
                continue;
            }
            for (int i = 0; i < key.length(); i++) {
                if (key.charAt(i) >= 0x80) {
                    return false;
                }
            }
        }
        return true;
    }

    /** This tally, or {@code 0} when the key was never touched. */
    public long get(@Nullable String key) {
        String stored = storedKey(key);
        return stored == null ? 0L : values.get(stored);
    }

    /** Add {@code delta} and return the new tally. A zero delta is a no-op. */
    public long add(@Nullable String key, long delta) {
        if (key == null || key.isBlank() || delta == 0L) {
            return get(key);
        }
        return set(key, get(key) + delta);
    }

    /** Add one and return the new tally. */
    public long increment(@Nullable String key) {
        return add(key, 1L);
    }

    /**
     * Write {@code value} outright and return it. Writing {@code 0} removes the key, which is how a
     * tally is reset without leaving an entry behind. A tally already held under another casing of
     * {@code key} is replaced, and takes this spelling.
     */
    public long set(@Nullable String key, long value) {
        if (key == null || key.isBlank()) {
            return 0L;
        }
        String stored = storedKey(key);
        if (value == 0L) {
            if (stored != null) {
                values.remove(stored);
            }
            return 0L;
        }
        if (values == null) {
            values = new LinkedHashMap<>();
        } else if (stored != null && !stored.equals(key)) {
            values.remove(stored);
        }
        values.put(key, value);
        return value;
    }

    /**
     * Raise the tally to {@code value} if that is higher than what is recorded, for a key tracking a
     * BEST rather than a total.
     *
     * @return true only when this call actually raised it
     */
    public boolean highWater(@Nullable String key, long value) {
        if (key == null || key.isBlank() || value <= get(key)) {
            return false;
        }
        set(key, value);
        return true;
    }

    /** Forget one key. Returns true when it was there. */
    public boolean remove(@Nullable String key) {
        String stored = storedKey(key);
        return stored != null && values.remove(stored) != null;
    }

    /** Forget everything. */
    public void clear() {
        if (values != null) {
            values.clear();
        }
    }

    /** Add every tally in {@code other} to this bag - the aggregate for accumulating keys. */
    public void mergeSums(@Nullable CounterMap other) {
        if (other != null) {
            mergeSums(other.values);
        }
    }

    /** {@link #mergeSums(CounterMap)} from a plain map, for a caller assembling deltas by hand. */
    public void mergeSums(@Nullable Map<String, Long> other) {
        if (other == null || other.isEmpty()) {
            return;
        }
        for (Map.Entry<String, Long> entry : other.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                add(entry.getKey(), entry.getValue());
            }
        }
    }

    /** Keep the HIGHER of the two tallies for every key - the aggregate for best-ever keys. */
    public void mergeHighWater(@Nullable CounterMap other) {
        if (other == null || other.values == null) {
            return;
        }
        for (Map.Entry<String, Long> entry : other.values.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                highWater(entry.getKey(), entry.getValue());
            }
        }
    }

    /** Every tally, as an unmodifiable snapshot, each key spelled as it is stored. */
    @Nonnull
    public Map<String, Long> all() {
        return values == null ? Map.of() : Map.copyOf(values);
    }

    /** Every key that currently holds a tally, spelled as stored. */
    @Nonnull
    public Set<String> keys() {
        return values == null ? Set.of() : Set.copyOf(values.keySet());
    }

    /** How many keys hold a tally. */
    public int size() {
        return values == null ? 0 : values.size();
    }

    public boolean isEmpty() {
        return size() == 0;
    }

    /** An independent copy, for a caller handing a bag out without handing over the ability to edit it. */
    @Nonnull
    public CounterMap copy() {
        return of(values);
    }

    /**
     * The spelling {@code key} is held under, or null when no tally matches it. An exact hit is the
     * common case and costs one lookup; a hit under another casing is found by a scan of the keys.
     * That scan is the price of keeping the backing map a plain one: a comparator-ordered map would
     * not survive a field-walking serializer's round trip, and a bag has to answer the same however
     * it was loaded.
     */
    @Nullable
    private String storedKey(@Nullable String key) {
        if (values == null || key == null) {
            return null;
        }
        if (values.containsKey(key)) {
            return key;
        }
        for (String candidate : values.keySet()) {
            if (candidate.equalsIgnoreCase(key)) {
                return candidate;
            }
        }
        return null;
    }

    @Override
    public String toString() {
        return "CounterMap" + all();
    }
}
