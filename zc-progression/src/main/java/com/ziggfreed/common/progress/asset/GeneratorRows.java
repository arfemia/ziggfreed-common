package com.ziggfreed.common.progress.asset;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonPrimitive;
import com.ziggfreed.common.util.SafeLog;

/**
 * The library's own axis source, {@value #SOURCE}: the switched-on {@link GeneratorRowAsset}s of one set, in their
 * {@code Order}, each row binding its {@code Values}. Any generator in any store reads it with
 *
 * <pre>{@code
 * { "Source": "ziggfreedcommon:rows", "Filter": { "Set": "Yours_Schools" } }
 * }</pre>
 *
 * <p>{@link GeneratorCore} answers it itself, before any source a store was handed, so every store that walks axes
 * has it on a server running the library alone and none of them registers it (M513).
 *
 * <p><b>Picking members by value.</b> Every {@code Filter} key beside {@code Set} keeps only the rows whose value of
 * that name reads the same (case ignored; two numbers compared as numbers), so one roster serves a family that only
 * some members have, the switch on the member's own row:
 *
 * <pre>{@code
 * { "Source": "ziggfreedcommon:rows", "Filter": { "Set": "Yours_Schools", "Heals": "true" } }
 * }</pre>
 *
 * <p>A row that writes no value of that name is left out, so a family over a switch takes only the members that say
 * yes.
 *
 * <p><b>The re-fold.</b> A generator's family is written when its store folds, so a row added, retuned or switched
 * off afterwards (a pack re-imported, an owner's edit of {@code generator-rows.json}) has to write the family again.
 * The core notes which sets each generator type walked ({@link #walked}); a store registers how to re-expand its
 * generators once, by generator type ({@link #onRefold}); and {@link #settle}, run after every fold of the rows,
 * re-expands each store that walked a set whose rows moved since the last settle, and no other.
 *
 * <p><b>Rows a mod keeps elsewhere.</b> A set whose members a mod already keeps in a record of its own (rows of a
 * settings screen) is handed over with {@link #provide}: the provided rows follow the set's own files, in the order the
 * provider answers them, so every generator walks them as it walks file rows, and the providing mod runs
 * {@link #settle} after its own record folds, which re-expands each store that walked the set. A provider that throws
 * costs its own rows and one line. The library provides none (M513).
 */
public final class GeneratorRows {

    /** The source id a generator's axis names to walk a set of rows. */
    public static final String SOURCE = "ziggfreedcommon:rows";

    /** The {@code Filter} key naming the set an axis walks. */
    public static final String FILTER_SET = "Set";

    /** Each generator type to the sets (lower-cased) its generators walked. */
    private static final Map<Class<?>, Set<String>> WALKED = new ConcurrentHashMap<>();

    /** Each generator type to how its store expands its generators again. */
    private static final Map<Class<?>, Runnable> REFOLDS = new ConcurrentHashMap<>();

    /** Each provided set (lower-cased) to the mod's rows of it, read at every walk and settle. */
    private static final Map<String, Supplier<List<Map<String, JsonPrimitive>>>> PROVIDED = new ConcurrentHashMap<>();

    private static final Object SETTLE_LOCK = new Object();

    /** Each set (lower-cased) to its rows' bindings at the last settle. Guarded by {@link #SETTLE_LOCK}. */
    @Nonnull
    private static Map<String, List<Map<String, JsonPrimitive>>> settled = Map.of();

    private GeneratorRows() {
    }

    /** Does {@code sourceId} name this source, without regard to case? */
    public static boolean isSource(@Nullable String sourceId) {
        return sourceId != null && SOURCE.equalsIgnoreCase(sourceId.trim());
    }

    /** The set an axis's {@code Filter} names ({@value #FILTER_SET}, the key without regard to case), or null. */
    @Nullable
    public static String setOf(@Nonnull Map<String, String> filter) {
        for (Map.Entry<String, String> entry : filter.entrySet()) {
            if (entry.getKey() != null && FILTER_SET.equalsIgnoreCase(entry.getKey().trim())
                    && entry.getValue() != null && !entry.getValue().isBlank()) {
                return entry.getValue().trim();
            }
        }
        return null;
    }

    /**
     * Every switched-on row of {@code set} (matched without regard to case), lowest {@code Order} first and the row
     * id breaking a tie, each as the tokens it binds; a row binding nothing is left out.
     */
    @Nonnull
    public static List<Map<String, JsonPrimitive>> rows(@Nonnull String set) {
        List<Map<String, JsonPrimitive>> files = rowsOf(GeneratorRowConfig.getInstance().all().values(), set);
        List<Map<String, JsonPrimitive>> provided = provided(set);
        if (provided.isEmpty()) {
            return files;
        }
        List<Map<String, JsonPrimitive>> out = new ArrayList<>(files);
        out.addAll(provided);
        return out;
    }

    /**
     * Hand over {@code set}'s rows from a record the providing mod keeps itself: {@code rows} answers them, each as the
     * tokens it binds, and is asked at every walk and every {@link #settle}. Registered once at setup; a second
     * provider of one set replaces the first. The provider runs {@link #settle} after its record folds.
     */
    public static void provide(@Nonnull String set, @Nonnull Supplier<List<Map<String, JsonPrimitive>>> rows) {
        if (set.isBlank()) {
            return;
        }
        if (PROVIDED.put(set.trim().toLowerCase(Locale.ROOT), rows) != null) {
            SafeLog.warn("[generator] the rows of the set '" + set.trim() + "' were provided twice; the later "
                    + "provider answers for them");
        }
    }

    /** {@code set}'s provided rows (any case), each binding something; empty for none, or a provider that threw. */
    @Nonnull
    private static List<Map<String, JsonPrimitive>> provided(@Nonnull String set) {
        Supplier<List<Map<String, JsonPrimitive>>> provider = PROVIDED.get(set.trim().toLowerCase(Locale.ROOT));
        if (provider == null) {
            return List.of();
        }
        try {
            List<Map<String, JsonPrimitive>> answered = provider.get();
            List<Map<String, JsonPrimitive>> out = new ArrayList<>();
            for (Map<String, JsonPrimitive> row : answered == null ? List.<Map<String, JsonPrimitive>>of() : answered) {
                if (row != null && !row.isEmpty()) {
                    out.add(Collections.unmodifiableMap(new LinkedHashMap<>(row)));
                }
            }
            return out;
        } catch (Throwable t) {
            SafeLog.warn("[generator] the provided rows of the set '" + set.trim() + "' could not be read, so no "
                    + "generator walks them this time: " + t.getMessage());
            return List.of();
        }
    }

    /**
     * {@link #rows} over {@code all} in place of the loaded rows (pure): every switched-on row of {@code set}, lowest
     * {@code Order} first and the row id breaking a tie, each as the tokens it binds. What a consumer reading its own
     * shipped files (a jar's rows, before or without the store) hands {@link GeneratorCore#expand} as its rows.
     */
    @Nonnull
    public static List<Map<String, JsonPrimitive>> rowsOf(@Nonnull Collection<GeneratorRowAsset> all,
            @Nonnull String set) {
        List<GeneratorRowAsset> members = new ArrayList<>();
        for (GeneratorRowAsset row : all) {
            if (row != null && row.isEnabled() && row.inSet(set)) {
                members.add(row);
            }
        }
        members.sort(Comparator.comparingInt(GeneratorRowAsset::order).thenComparing(GeneratorRowAsset::key));
        List<Map<String, JsonPrimitive>> out = new ArrayList<>(members.size());
        for (GeneratorRowAsset row : members) {
            Map<String, JsonPrimitive> bindings = row.bindings();
            if (!bindings.isEmpty()) {
                out.add(bindings);
            }
        }
        return out;
    }

    /**
     * {@code rows} kept to those every {@code filter} key but {@value #FILTER_SET} names (pure): a row stays when its
     * value of that key reads as the filter's (case ignored, trimmed; two numbers compared as numbers), and a row that
     * writes no value of that key goes. A filter naming only the set keeps every row, in order.
     */
    @Nonnull
    public static List<Map<String, JsonPrimitive>> matching(@Nonnull List<Map<String, JsonPrimitive>> rows,
            @Nonnull Map<String, String> filter) {
        Map<String, String> wanted = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : filter.entrySet()) {
            String key = entry.getKey() == null ? "" : entry.getKey().trim();
            if (!key.isEmpty() && !FILTER_SET.equalsIgnoreCase(key) && entry.getValue() != null) {
                wanted.put(key, entry.getValue().trim());
            }
        }
        if (wanted.isEmpty()) {
            return rows;
        }
        List<Map<String, JsonPrimitive>> out = new ArrayList<>();
        for (Map<String, JsonPrimitive> row : rows) {
            boolean keep = true;
            for (Map.Entry<String, String> want : wanted.entrySet()) {
                keep &= valueReads(valueOf(row, want.getKey()), want.getValue());
            }
            if (keep) {
                out.add(row);
            }
        }
        return out;
    }

    /** {@code row}'s value of {@code name}, the name matched without regard to case; null when it writes none. */
    @Nullable
    private static JsonPrimitive valueOf(@Nonnull Map<String, JsonPrimitive> row, @Nonnull String name) {
        JsonPrimitive exact = row.get(name);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<String, JsonPrimitive> entry : row.entrySet()) {
            if (entry.getKey().equalsIgnoreCase(name)) {
                return entry.getValue();
            }
        }
        return null;
    }

    /** Does {@code value} read as {@code wanted}: both numbers and equal, else the same text without regard to case? */
    private static boolean valueReads(@Nullable JsonPrimitive value, @Nonnull String wanted) {
        if (value == null) {
            return false;
        }
        String text = value.getAsString().trim();
        Double mine = number(text);
        Double theirs = number(wanted);
        return mine != null && theirs != null ? Double.compare(mine, theirs) == 0 : text.equalsIgnoreCase(wanted);
    }

    /** {@code text} as a finite number, or null when it is none. */
    @Nullable
    private static Double number(@Nonnull String text) {
        try {
            double read = Double.parseDouble(text);
            return Double.isFinite(read) ? read : null;
        } catch (NumberFormatException notANumber) {
            return null;
        }
    }

    /** Note that a generator of {@code generatorType} walked {@code set}, so a move of its rows re-expands it. */
    static void walked(@Nonnull Class<?> generatorType, @Nonnull String set) {
        WALKED.computeIfAbsent(generatorType, type -> ConcurrentHashMap.newKeySet())
                .add(set.toLowerCase(Locale.ROOT));
    }

    /**
     * How the store of {@code generatorType}'s generators expands them again, run by {@link #settle} when a set one
     * of them walked has moved. Registered once at setup by whoever registers the store; registering a type again
     * replaces its re-fold. A store that never registers one still reads the rows at its own next fold.
     */
    public static void onRefold(@Nonnull Class<? extends GeneratorSpec> generatorType, @Nonnull Runnable refold) {
        REFOLDS.put(generatorType, refold);
    }

    /**
     * Compare every set's rows with the last settle's and re-expand each store whose generators walked a set that
     * moved (a row added, removed, retuned, switched or reordered). Run after every fold of the rows: the pack
     * layer's load and every read of the owner file ({@link GeneratorRowConfig#reloadOwner}). A re-fold that throws
     * costs that store's re-fold and one line, never the others'.
     */
    public static void settle() {
        List<Runnable> due = new ArrayList<>();
        synchronized (SETTLE_LOCK) {
            Map<String, List<Map<String, JsonPrimitive>>> now = bySet();
            Set<String> moved = new HashSet<>(now.keySet());
            moved.addAll(settled.keySet());
            moved.removeIf(set -> Objects.equals(now.get(set), settled.get(set)));
            settled = now;
            if (moved.isEmpty()) {
                return;
            }
            for (Map.Entry<Class<?>, Runnable> refold : REFOLDS.entrySet()) {
                Set<String> walked = WALKED.get(refold.getKey());
                if (walked != null && walked.stream().anyMatch(moved::contains)) {
                    due.add(refold.getValue());
                }
            }
        }
        for (Runnable refold : due) {
            try {
                refold.run();
            } catch (Throwable t) {
                SafeLog.warn("[generator] a store's generators could not be expanded again after their rows "
                        + "moved, so its families keep what they wrote before until it loads again", t);
            }
        }
    }

    /**
     * Re-expand every store that registered a re-fold ({@link #onRefold}), whatever its generators walk: what a
     * consumer runs when a {@code Source} it answers itself moved (a roster a family is written over gained or lost a
     * member, say one a pack adds folding in after the generator stores loaded), since no store can tell which of its
     * families walk that source. A re-fold that throws costs that store's re-fold and one line, never the others'.
     */
    public static void refoldAll() {
        for (Runnable refold : List.copyOf(REFOLDS.values())) {
            try {
                refold.run();
            } catch (Throwable t) {
                SafeLog.warn("[generator] a store's generators could not be expanded again after a source they may "
                        + "walk moved, so its families keep what they wrote before until it loads again", t);
            }
        }
    }

    /** Every set's rows as {@link #rows} answers them, by lower-cased set. */
    @Nonnull
    private static Map<String, List<Map<String, JsonPrimitive>>> bySet() {
        Set<String> sets = new HashSet<>(PROVIDED.keySet());
        for (GeneratorRowAsset row : GeneratorRowConfig.getInstance().all().values()) {
            if (row != null && row.getSet() != null) {
                sets.add(row.getSet().toLowerCase(Locale.ROOT));
            }
        }
        Map<String, List<Map<String, JsonPrimitive>>> out = new LinkedHashMap<>();
        for (String set : sets) {
            out.put(set, rows(set));
        }
        return out;
    }

    /** Forget every walk, re-fold and settle: a test's clean slate. */
    static void forget() {
        synchronized (SETTLE_LOCK) {
            WALKED.clear();
            REFOLDS.clear();
            PROVIDED.clear();
            settled = Map.of();
        }
    }
}
