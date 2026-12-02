package com.ziggfreed.common.owner;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/**
 * The one lift for "a number or a switch on each existing row of a list" ({@link OwnerLift}): a list of rows an owner
 * file keeps whole (a lootable's {@code Rolls}, a pool's {@code Entries}, a gear set's {@code Bonuses}) reads to a form
 * at ONE path as a list of words, one for each leaf an owner may retune on each row, and a write puts the whole list
 * back, each row as the layer under the owner writes it with only those leaves changed.
 *
 * <p>A word is {@code <n> <label>:<key>=<value>}: {@code n} is the row's place in the list from 1, {@code label} a
 * short read-only description of the row (what it pays), {@code key} the leaf's own name for a form and {@code value} a
 * number or {@code on} or {@code off}. On a write only {@code n}, {@code key} and {@code value} count. A word naming a
 * row or a leaf the rows do not have, or a value that does not read, refuses the write and nothing is written. Rows are
 * never added, taken out or reordered here (which rows a list holds is the pack's own file); words that read as the
 * layer under the owner's rows take the owner's list out, so the list follows the packs again, and so does a Reset.
 *
 * <p>The words never hold a comma, since a list field splits on commas.
 */
public final class OwnerRowLeaves {

    /** What a leaf holds. */
    public enum Kind {
        /** A number, written in the type the leaf already has (a whole number stays whole). */
        NUMBER,
        /** On or off, written as true or false. */
        SWITCH
    }

    /**
     * One leaf of a row an owner may retune.
     *
     * @param key      its name in a word
     * @param path     its dotted path inside the row ({@code Chance.Base})
     * @param kind     number or switch
     * @param fallback what a row reads when it holds none ({@code 100.0} for a chance, {@code true} for a switch), or
     *                 null to leave the leaf out of the row's words
     */
    public record Leaf(@Nonnull String key, @Nonnull String path, @Nonnull Kind kind, @Nullable Object fallback) {
    }

    /** What an owner may retune on each row of one list. */
    public interface Rows {

        /** A short description of {@code row} for its words (may be empty). */
        @Nonnull
        String label(@Nonnull JsonObject row);

        /** The leaves of {@code row} an owner may retune. */
        @Nonnull
        List<Leaf> leaves(@Nonnull JsonObject row);
    }

    private OwnerRowLeaves() {
    }

    /** The lift reading the list at {@code listPath} of an entry as words at {@code formPath}. */
    @Nonnull
    public static OwnerLift of(@Nonnull String formPath, @Nonnull String listPath, @Nonnull Rows rows) {
        return OwnerLifts.words(formPath, entry -> read(entry, listPath, rows),
                (words, entry) -> lower(words, listPath, rows, entry));
    }

    /** The words of {@code entry}'s list at {@code listPath}; null when it holds none. Pure. */
    @Nullable
    static List<String> read(@Nonnull JsonObject entry, @Nonnull String listPath, @Nonnull Rows rows) {
        JsonArray list = listAt(entry, listPath);
        if (list == null) {
            return null;
        }
        List<String> out = new ArrayList<>();
        for (int i = 0; i < list.size(); i++) {
            if (!list.get(i).isJsonObject()) {
                continue;
            }
            JsonObject row = list.get(i).getAsJsonObject();
            String label = tidy(rows.label(row));
            for (Leaf leaf : rows.leaves(row)) {
                String shown = safe(leaf.key()) ? shown(row, leaf) : null;
                if (shown != null) {
                    out.add((i + 1) + (label.isEmpty() ? "" : " " + label) + ":" + leaf.key() + "=" + shown);
                }
            }
        }
        return out;
    }

    /**
     * The leaves a write of {@code words} puts in the file: the whole list at {@code listPath} with the words' values
     * set, or the owner's list out for a Reset or for words that read as the layer under the owner's rows. Pure.
     *
     * @throws IllegalArgumentException for a word that does not read, names a row or leaf that is not there, or a
     *                                  decimal over a whole-number leaf, so nothing is written
     */
    @Nonnull
    static Map<String, Object> lower(@Nullable List<String> words, @Nonnull String listPath, @Nonnull Rows rows,
            @Nonnull OwnerLift.Entry entry) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (words == null || words.isEmpty()) {
            out.put(listPath, null);
            return out;
        }
        JsonArray below = listAt(entry.below(), listPath);
        boolean fromPacks = below != null && below.size() > 0;
        // The owner's own list is what the words were read from, so it is what a write starts from; the packs' rows
        // only decide whether the owner's list can be taken out again. Never the folded entry (it carries
        // contributed and sourced rows the owner's file must not hold).
        JsonArray owned = listAt(entry.owner(), listPath);
        JsonArray source = owned != null && !owned.isEmpty() ? owned : below;
        if (source == null || source.isEmpty()) {
            throw new IllegalArgumentException("there are no rows here to change: the rows are in the pack's own file");
        }
        JsonArray made = source.deepCopy();
        boolean changed = false;
        for (String word : words) {
            Word w = parse(word);
            if (w.row < 1 || w.row > made.size() || !made.get(w.row - 1).isJsonObject()) {
                throw new IllegalArgumentException("'" + word + "' names row " + w.row + ", and the list has "
                        + made.size() + " (rows are added in the pack's own file)");
            }
            JsonObject row = made.get(w.row - 1).getAsJsonObject();
            if (w.label != null && !w.label.isEmpty() && !w.label.equals(tidy(rows.label(row)))) {
                throw new IllegalArgumentException("'" + word + "': row " + w.row + " is not '" + w.label
                        + "' any more, so nothing was written; open the screen again");
            }
            Leaf leaf = null;
            for (Leaf candidate : rows.leaves(row)) {
                if (candidate.key().equalsIgnoreCase(w.key)) {
                    leaf = candidate;
                    break;
                }
            }
            if (leaf == null) {
                throw new IllegalArgumentException("'" + word + "': row " + w.row + " has no '" + w.key + "'");
            }
            JsonElement before = at(row, leaf.path());
            JsonElement typed = typed(w, leaf, before, word);
            if (before == null ? !sameAsFallback(typed, leaf) : !same(before, typed)) {
                set(row, leaf.path(), typed);
                changed = true;
            }
        }
        // Words that read as the layer under the owner's rows leave nothing to write: the list follows the packs again.
        out.put(listPath, fromPacks && same(made, below) ? null : OwnerLifts.javaValue(made));
        return out;
    }

    // ==================== internals ====================

    private record Word(int row, String label, String key, String value) {
    }

    private static Word parse(@Nonnull String word) {
        int eq = word.lastIndexOf('=');
        int colon = eq < 0 ? -1 : word.lastIndexOf(':', eq);
        if (eq < 0 || colon < 0) {
            throw new IllegalArgumentException("'" + word + "' is not a row, a name, an equals sign and a value, such "
                    + "as 1:Chance=25");
        }
        String head = word.substring(0, colon).trim();
        int space = head.indexOf(' ');
        String number = space < 0 ? head : head.substring(0, space);
        int row;
        try {
            row = Integer.parseInt(number.trim());
        } catch (NumberFormatException bad) {
            throw new IllegalArgumentException("'" + word + "' does not start with a row number");
        }
        String key = word.substring(colon + 1, eq).trim();
        String value = word.substring(eq + 1).trim();
        if (key.isEmpty() || value.isEmpty()) {
            throw new IllegalArgumentException("'" + word + "' has no name or no value");
        }
        String label = space < 0 ? "" : head.substring(space + 1).trim();
        return new Word(row, label, key, value);
    }

    @Nonnull
    private static JsonElement typed(@Nonnull Word w, @Nonnull Leaf leaf, @Nullable JsonElement before,
            @Nonnull String word) {
        if (leaf.kind() == Kind.SWITCH) {
            String v = w.value.toLowerCase(Locale.ROOT);
            if (v.equals("on") || v.equals("true") || v.equals("yes")) {
                return new JsonPrimitive(true);
            }
            if (v.equals("off") || v.equals("false") || v.equals("no")) {
                return new JsonPrimitive(false);
            }
            throw new IllegalArgumentException("'" + word + "' needs on or off after the equals sign");
        }
        double number;
        try {
            number = Double.parseDouble(w.value);
        } catch (NumberFormatException bad) {
            throw new IllegalArgumentException("'" + word + "' does not end in a number");
        }
        if (!Double.isFinite(number)) {
            throw new IllegalArgumentException("'" + word + "' does not end in a number");
        }
        boolean whole = before != null && before.isJsonPrimitive() && before.getAsJsonPrimitive().isNumber()
                && !before.getAsString().contains(".") && !before.getAsString().toLowerCase(Locale.ROOT).contains("e");
        if (whole) {
            if (number != Math.rint(number)) {
                throw new IllegalArgumentException("'" + word + "' must be a whole number");
            }
            return new JsonPrimitive((long) number == (int) number ? (Number) (int) number : (Number) (long) number);
        }
        return new JsonPrimitive(number);
    }

    /** Do two row lists read alike, every number within a float's widening? */
    private static boolean same(@Nonnull JsonArray a, @Nonnull JsonArray b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!sameDeep(a.get(i), b.get(i))) {
                return false;
            }
        }
        return true;
    }

    private static boolean sameDeep(@Nonnull JsonElement a, @Nonnull JsonElement b) {
        if (a.isJsonObject() && b.isJsonObject()) {
            JsonObject x = a.getAsJsonObject();
            JsonObject y = b.getAsJsonObject();
            if (!x.keySet().equals(y.keySet())) {
                return false;
            }
            for (String k : x.keySet()) {
                if (!sameDeep(x.get(k), y.get(k))) {
                    return false;
                }
            }
            return true;
        }
        if (a.isJsonArray() && b.isJsonArray()) {
            return same(a.getAsJsonArray(), b.getAsJsonArray());
        }
        return same(a, b);
    }

    private static boolean sameAsFallback(@Nonnull JsonElement typed, @Nonnull Leaf leaf) {
        Object fallback = leaf.fallback();
        if (fallback == null) {
            return false;
        }
        if (fallback instanceof Boolean b) {
            return typed.getAsBoolean() == b;
        }
        return fallback instanceof Number n && typed.getAsDouble() == n.doubleValue();
    }

    @Nullable
    private static String shown(@Nonnull JsonObject row, @Nonnull Leaf leaf) {
        JsonElement value = at(row, leaf.path());
        if (value == null) {
            Object fallback = leaf.fallback();
            if (fallback == null) {
                return null;
            }
            return fallback instanceof Boolean b ? (b ? "on" : "off") : OwnerLifts.text(new JsonPrimitive((Number) fallback));
        }
        if (leaf.kind() == Kind.SWITCH) {
            return value.isJsonPrimitive() && value.getAsJsonPrimitive().isBoolean() && !value.getAsBoolean()
                    ? "off" : "on";
        }
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isNumber()
                && !(value.getAsNumber() instanceof Integer) && !(value.getAsNumber() instanceof Long)) {
            // A float leaf encodes as a double that carries its widening noise: show seven digits.
            double d = value.getAsDouble();
            if (Double.isFinite(d)) {
                return new java.math.BigDecimal(d).round(new java.math.MathContext(7)).stripTrailingZeros()
                        .toPlainString();
            }
        }
        return OwnerLifts.text(value);
    }

    /** A leaf key a word can carry: no colon, equals sign, comma, dot or space. */
    private static boolean safe(@Nonnull String key) {
        return !key.isEmpty() && key.indexOf(':') < 0 && key.indexOf('=') < 0 && key.indexOf(',') < 0
                && key.indexOf('.') < 0 && key.indexOf(' ') < 0;
    }

    /** Two JSON values as equal as a float's widening allows: numbers within a millionth of each other. */
    private static boolean same(@Nonnull JsonElement a, @Nonnull JsonElement b) {
        if (a.isJsonPrimitive() && b.isJsonPrimitive() && a.getAsJsonPrimitive().isNumber()
                && b.getAsJsonPrimitive().isNumber()) {
            double x = a.getAsDouble();
            double y = b.getAsDouble();
            return Math.abs(x - y) <= 1e-6 * Math.max(1.0, Math.max(Math.abs(x), Math.abs(y)));
        }
        return a.equals(b);
    }

    /** The element at a dotted path inside {@code root}; a numeric part indexes an array. Null when absent. */
    @Nullable
    static JsonElement at(@Nonnull JsonElement root, @Nonnull String path) {
        JsonElement cursor = root;
        for (String part : path.split("\\.")) {
            if (cursor == null) {
                return null;
            }
            if (cursor.isJsonObject()) {
                cursor = cursor.getAsJsonObject().get(part);
            } else if (cursor.isJsonArray() && isIndex(part)) {
                int i = Integer.parseInt(part);
                cursor = i < cursor.getAsJsonArray().size() ? cursor.getAsJsonArray().get(i) : null;
            } else {
                return null;
            }
        }
        return cursor == null || cursor.isJsonNull() ? null : cursor;
    }

    /** Set {@code value} at a dotted path inside {@code row}, objects made on the way; a numeric part indexes an array. */
    static void set(@Nonnull JsonObject row, @Nonnull String path, @Nonnull JsonElement value) {
        String[] parts = path.split("\\.");
        JsonElement cursor = row;
        for (int i = 0; i < parts.length - 1; i++) {
            JsonElement next;
            if (cursor.isJsonArray()) {
                next = cursor.getAsJsonArray().get(Integer.parseInt(parts[i]));
            } else {
                JsonObject object = cursor.getAsJsonObject();
                next = object.get(parts[i]);
                if (next == null || !(next.isJsonObject() || next.isJsonArray())) {
                    next = new JsonObject();
                    object.add(parts[i], next);
                }
            }
            cursor = next;
        }
        String last = parts[parts.length - 1];
        if (cursor.isJsonArray()) {
            cursor.getAsJsonArray().set(Integer.parseInt(last), value);
        } else {
            cursor.getAsJsonObject().add(last, value);
        }
    }

    private static boolean isIndex(@Nonnull String part) {
        return !part.isEmpty() && part.chars().allMatch(Character::isDigit);
    }

    @Nullable
    private static JsonArray listAt(@Nullable JsonObject entry, @Nonnull String listPath) {
        JsonElement found = OwnerLifts.elementAt(entry, listPath);
        return found != null && found.isJsonArray() ? found.getAsJsonArray() : null;
    }

    /** A label as a word may carry it: no comma, colon or equals sign, one line. */
    @Nonnull
    static String tidy(@Nullable String label) {
        if (label == null) {
            return "";
        }
        return label.replace(',', ' ').replace(':', ' ').replace('=', ' ').replaceAll("\\s+", " ").trim();
    }
}
