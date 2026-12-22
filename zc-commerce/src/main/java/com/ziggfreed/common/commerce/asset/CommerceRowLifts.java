package com.ziggfreed.common.commerce.asset;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.util.Internal;

/**
 * How an owner form reads and writes the lists of rows commerce content holds, each as one list of words (zc-core's
 * {@link OwnerLifts#words}), the ONE spelling every commerce form shares:
 * <ul>
 *   <li>{@link #slots}: a board's or a shelf's {@code Slots}, a row a word: {@code Easy}, {@code Normal=2},
 *       {@code Hard=1?} (the band or tier, a count after an equals sign, a trailing question mark for a slot that may
 *       stay empty; {@code *} for a row naming no band or tier). A row keeps every other leaf it has now (its
 *       {@code Requires}) while its band or tier stays the same.</li>
 *   <li>{@link #boardRows}: a contract's {@code Boards}, a row a word: {@code Daily:Hard=2} (the board, the band, the
 *       weight; band and weight may be left off). A row keeps its {@code AcceptRequires} while its board and band stay.</li>
 *   <li>{@link #rewardAmounts}: the {@code Amount} each row of a reward list pays, a word {@code Kind=Amount} per row
 *       that has one, in row order. Rows cannot be added, removed or reordered here; that stays in the file.</li>
 * </ul>
 * A write sets the whole list (an owner's list replaces the packs' whole), or takes the owner's list out where the words
 * read as the list under it, so the entry follows the packs again.
 */
@Internal
public final class CommerceRowLifts {

    private CommerceRowLifts() {
    }

    /** One kind of row: how a row reads as a word, how a word reads as a row's leaves, what keeps a row's other leaves. */
    private interface RowFormat {
        @Nullable String word(@Nonnull JsonObject row);

        /** The leaves a word names, throwing {@link IllegalArgumentException} for one that does not read. */
        @Nonnull Map<String, Object> leaves(@Nonnull String word);

        /** What identifies a row for carrying its other leaves over (case-folded). */
        @Nonnull String identity(@Nonnull Map<String, Object> leaves);

        /** The leaves of a row that a word does not hold, which a write keeps as the row has them now. */
        @Nonnull List<String> ownLeaves();
    }

    /** A list of rows at {@code rowsPath} read as words at {@code formPath}, written back through {@code format}. */
    @Nonnull
    private static OwnerLift rows(@Nonnull String rowsPath, @Nonnull String formPath, @Nonnull RowFormat format) {
        return OwnerLifts.words(formPath,
                entry -> {
                    JsonElement list = OwnerLifts.elementAt(entry, rowsPath);
                    return list != null && list.isJsonArray() ? wordsOf(list.getAsJsonArray(), format) : null;
                },
                (words, entry) -> {
                    Map<String, Object> out = new LinkedHashMap<>();
                    if (words == null) {
                        out.put(rowsPath, null);
                        return out;
                    }
                    JsonElement inForce = OwnerLifts.elementAt(entry.inForce(), rowsPath);
                    List<Object> rows = new ArrayList<>();
                    Map<String, Integer> seen = new LinkedHashMap<>();
                    for (String word : words) {
                        Map<String, Object> row = new LinkedHashMap<>(format.leaves(word));
                        String identity = format.identity(row);
                        JsonObject kept = rowLike(inForce, identity, seen.merge(identity, 1, Integer::sum) - 1, format);
                        if (kept != null) {
                            for (Map.Entry<String, JsonElement> leaf : kept.entrySet()) {
                                if (!format.ownLeaves().contains(leaf.getKey()) && !row.containsKey(leaf.getKey())) {
                                    row.put(leaf.getKey(), OwnerLifts.javaValue(leaf.getValue()));
                                }
                            }
                        }
                        rows.add(row);
                    }
                    JsonElement below = OwnerLifts.elementAt(entry.below(), rowsPath);
                    List<String> under = below != null && below.isJsonArray()
                            ? wordsOf(below.getAsJsonArray(), format) : List.of();
                    out.put(rowsPath, same(words, under) ? null : rows);
                    return out;
                });
    }

    @Nonnull
    private static List<String> wordsOf(@Nonnull JsonArray list, @Nonnull RowFormat format) {
        List<String> out = new ArrayList<>();
        for (JsonElement row : list) {
            if (row.isJsonObject()) {
                String word = format.word(row.getAsJsonObject());
                if (word != null) {
                    out.add(word);
                }
            }
        }
        return out;
    }

    @Nullable
    private static JsonObject rowLike(@Nullable JsonElement list, @Nonnull String identity, int nth,
            @Nonnull RowFormat format) {
        if (list == null || !list.isJsonArray()) {
            return null;
        }
        for (JsonElement row : list.getAsJsonArray()) {
            if (row.isJsonObject()) {
                Map<String, Object> leaves = new LinkedHashMap<>();
                for (String own : format.ownLeaves()) {
                    JsonElement value = row.getAsJsonObject().get(own);
                    if (value != null) {
                        leaves.put(own, OwnerLifts.javaValue(value));
                    }
                }
                if (format.identity(leaves).equals(identity) && nth-- == 0) {
                    return row.getAsJsonObject();
                }
            }
        }
        return null;
    }

    /** Do two lists of words read alike: case folded, a whole number written 1 or 1.0 the same? */
    private static boolean same(@Nonnull List<String> a, @Nonnull List<String> b) {
        if (a.size() != b.size()) {
            return false;
        }
        for (int i = 0; i < a.size(); i++) {
            if (!norm(a.get(i)).equals(norm(b.get(i)))) {
                return false;
            }
        }
        return true;
    }

    private static String norm(@Nonnull String word) {
        return word.trim().toLowerCase(Locale.ROOT).replaceAll("(\\d)\\.0+(?!\\d)", "$1");
    }

    private static boolean has(@Nullable String text) {
        return text != null && !text.isBlank();
    }

    private static int whole(@Nonnull String word, @Nonnull String raw) {
        try {
            int n = Integer.parseInt(raw.trim());
            if (n < 1) {
                throw new IllegalArgumentException("'" + word + "' needs a count of 1 or more");
            }
            return n;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + word + "' is not a name, an equals sign and a whole count");
        }
    }

    // ==================== slots ====================

    /**
     * The slots at {@code rowsPath} ({@code Slots}) read at {@code formPath}, each row's {@code keyLeaf} ({@code Difficulty}
     * on a board, {@code Tier} on a shelf) its name.
     */
    @Nonnull
    public static OwnerLift slots(@Nonnull String rowsPath, @Nonnull String formPath, @Nonnull String keyLeaf) {
        return rows(rowsPath, formPath, new RowFormat() {
            @Override
            public String word(JsonObject row) {
                String key = OwnerLifts.text(row.get(keyLeaf));
                String count = OwnerLifts.text(row.get("Count"));
                String optional = OwnerLifts.text(row.get("Optional"));
                return (has(key) ? key.trim() : "*") + (has(count) ? "=" + count.trim() : "")
                        + ("true".equalsIgnoreCase(optional) ? "?" : "");
            }

            @Override
            public Map<String, Object> leaves(String word) {
                String text = word.trim();
                boolean optional = text.endsWith("?");
                if (optional) {
                    text = text.substring(0, text.length() - 1).trim();
                }
                int eq = text.indexOf('=');
                String key = (eq < 0 ? text : text.substring(0, eq)).trim();
                if (key.isEmpty()) {
                    throw new IllegalArgumentException("'" + word + "' names no slot");
                }
                Map<String, Object> out = new LinkedHashMap<>();
                if (!key.equals("*")) {
                    out.put(keyLeaf, key);
                }
                if (eq >= 0) {
                    out.put("Count", whole(word, text.substring(eq + 1)));
                }
                if (optional) {
                    out.put("Optional", Boolean.TRUE);
                }
                return out;
            }

            @Override
            public String identity(Map<String, Object> leaves) {
                Object key = leaves.get(keyLeaf);
                return key == null ? "*" : String.valueOf(key).toLowerCase(Locale.ROOT);
            }

            @Override
            public List<String> ownLeaves() {
                return List.of(keyLeaf, "Count", "Optional");
            }
        });
    }

    // ==================== a contract's boards ====================

    /** The {@code Boards} rows of a contract at {@code rowsPath}, read at {@code formPath}. */
    @Nonnull
    public static OwnerLift boardRows(@Nonnull String rowsPath, @Nonnull String formPath) {
        return rows(rowsPath, formPath, new RowFormat() {
            @Override
            public String word(JsonObject row) {
                String board = OwnerLifts.text(row.get("Board"));
                if (!has(board)) {
                    return null;
                }
                String band = OwnerLifts.text(row.get("Difficulty"));
                String weight = OwnerLifts.text(row.get("Weight"));
                return board.trim() + (has(band) ? ":" + band.trim() : "") + (has(weight) ? "=" + weight.trim() : "");
            }

            @Override
            public Map<String, Object> leaves(String word) {
                String text = word.trim();
                int eq = text.indexOf('=');
                String head = (eq < 0 ? text : text.substring(0, eq)).trim();
                int colon = head.indexOf(':');
                String board = (colon < 0 ? head : head.substring(0, colon)).trim();
                String band = colon < 0 ? "" : head.substring(colon + 1).trim();
                if (board.isEmpty()) {
                    throw new IllegalArgumentException("'" + word + "' names no board");
                }
                Map<String, Object> out = new LinkedHashMap<>();
                out.put("Board", board);
                if (!band.isEmpty()) {
                    out.put("Difficulty", band);
                }
                if (eq >= 0) {
                    try {
                        double weight = Double.parseDouble(text.substring(eq + 1).trim());
                        if (!(weight > 0)) {
                            throw new IllegalArgumentException("'" + word + "' needs a weight above 0");
                        }
                        out.put("Weight", weight);
                    } catch (NumberFormatException e) {
                        throw new IllegalArgumentException("'" + word + "' is not a board, an optional band and an "
                                + "optional weight (Daily:Hard=2)");
                    }
                }
                return out;
            }

            @Override
            public String identity(Map<String, Object> leaves) {
                return (String.valueOf(leaves.get("Board")) + ":" + (leaves.get("Difficulty") == null ? ""
                        : String.valueOf(leaves.get("Difficulty")))).toLowerCase(Locale.ROOT);
            }

            @Override
            public List<String> ownLeaves() {
                return List.of("Board", "Difficulty", "Weight");
            }
        });
    }

    // ==================== reward amounts ====================

    /**
     * The {@code Amount} of each row of the reward list at {@code rowsPath} ({@code Rewards.Claim}), read at
     * {@code formPath} as {@code Kind=Amount} words in row order. A write must name the same rows in the same order
     * (an amount changes, a row is never added or taken out), else it is refused; the other leaves of each row stay as
     * they read now, and the whole list is written, since an owner's list replaces the packs' whole.
     */
    @Nonnull
    public static OwnerLift rewardAmounts(@Nonnull String rowsPath, @Nonnull String formPath) {
        Function<JsonObject, String> amountOf = row -> {
            JsonElement params = row.get("Params");
            return params != null && params.isJsonObject()
                    ? OwnerLifts.text(params.getAsJsonObject().get("Amount")) : null;
        };
        return OwnerLifts.words(formPath,
                entry -> {
                    JsonElement list = OwnerLifts.elementAt(entry, rowsPath);
                    return list != null && list.isJsonArray() ? amountWords(list.getAsJsonArray(), amountOf) : null;
                },
                (words, entry) -> {
                    Map<String, Object> out = new LinkedHashMap<>();
                    if (words == null) {
                        out.put(rowsPath, null);
                        return out;
                    }
                    JsonElement inForce = OwnerLifts.elementAt(entry.inForce(), rowsPath);
                    if (inForce == null || !inForce.isJsonArray()) {
                        throw new IllegalArgumentException("there are no rewards here to retune");
                    }
                    List<String> now = amountWords(inForce.getAsJsonArray(), amountOf);
                    if (now.size() != words.size()) {
                        throw new IllegalArgumentException("name the same " + now.size() + " reward(s) as now, one "
                                + "Kind=Amount each; adding or taking out a reward stays in the file");
                    }
                    List<Object> rows = new ArrayList<>();
                    int at = 0;
                    for (JsonElement element : inForce.getAsJsonArray()) {
                        Object row = OwnerLifts.javaValue(element);
                        if (element.isJsonObject() && amountOf.apply(element.getAsJsonObject()) != null
                                && row instanceof Map<?, ?> map) {
                            String word = words.get(at++);
                            int eq = word.indexOf('=');
                            String kind = eq < 0 ? "" : word.substring(0, eq).trim();
                            String amount = eq < 0 ? "" : word.substring(eq + 1).trim();
                            String want = OwnerLifts.text(element.getAsJsonObject().get("Kind"));
                            if (amount.isEmpty() || want == null || !want.trim().equalsIgnoreCase(kind)) {
                                throw new IllegalArgumentException("'" + word + "' is not " + want + "=Amount, in "
                                        + "the order the rewards stand");
                            }
                            @SuppressWarnings("unchecked")
                            Map<String, Object> params = new LinkedHashMap<>((Map<String, Object>) map.get("Params"));
                            params.put("Amount", amount);
                            Map<String, Object> copy = new LinkedHashMap<>();
                            for (Map.Entry<?, ?> leaf : map.entrySet()) {
                                copy.put(String.valueOf(leaf.getKey()), leaf.getValue());
                            }
                            copy.put("Params", params);
                            row = copy;
                        }
                        rows.add(row);
                    }
                    JsonElement below = OwnerLifts.elementAt(entry.below(), rowsPath);
                    List<String> under = below != null && below.isJsonArray()
                            ? amountWords(below.getAsJsonArray(), amountOf) : List.of();
                    out.put(rowsPath, same(words, under) ? null : rows);
                    return out;
                });
    }

    @Nonnull
    private static List<String> amountWords(@Nonnull JsonArray list, @Nonnull Function<JsonObject, String> amountOf) {
        List<String> out = new ArrayList<>();
        for (JsonElement row : list) {
            if (!row.isJsonObject()) {
                continue;
            }
            String amount = amountOf.apply(row.getAsJsonObject());
            String kind = OwnerLifts.text(row.getAsJsonObject().get("Kind"));
            if (has(amount) && has(kind)) {
                out.add(kind.trim() + "=" + amount.trim());
            }
        }
        return out;
    }

    // ==================== a date window ====================

    /**
     * The group at {@code groupPath} ({@code Dates}: a {@code Start} and an {@code End}, each {@code MM-DD}) read at
     * {@code formPath} as one word {@code MM-DD:MM-DD} ({@code 11-20:01-06}), or {@code none} for a group written empty
     * (on sale all year, over a window the packs give). A write sets both days together, since the group is replaced
     * whole, and takes the owner's group out where the word reads as the packs' (a Reset too).
     */
    @Nonnull
    public static OwnerLift dateWindow(@Nonnull String groupPath, @Nonnull String formPath) {
        return OwnerLifts.words(formPath,
                entry -> {
                    JsonObject group = OwnerLifts.objectAt(entry, groupPath);
                    return group == null ? null : List.of(windowWord(group));
                },
                (words, entry) -> {
                    Map<String, Object> out = new LinkedHashMap<>();
                    if (words == null || words.isEmpty()) {
                        out.put(groupPath, null);
                        return out;
                    }
                    String word = words.get(0).trim();
                    JsonObject below = OwnerLifts.objectAt(entry.below(), groupPath);
                    String under = below == null ? null : windowWord(below);
                    if (word.equalsIgnoreCase("none")) {
                        out.put(groupPath, "none".equals(under) ? null : new LinkedHashMap<String, Object>());
                        return out;
                    }
                    String[] days = word.split(":", -1);
                    if (days.length != 2 || !isDay(days[0].trim()) || !isDay(days[1].trim())) {
                        throw new IllegalArgumentException("'" + word + "' is not two days written MM-DD with a colon "
                                + "between (11-20:01-06), or none");
                    }
                    Map<String, Object> group = new LinkedHashMap<>();
                    group.put("Start", days[0].trim());
                    group.put("End", days[1].trim());
                    out.put(groupPath, under != null && under.equals(days[0].trim() + ":" + days[1].trim()) ? null : group);
                    return out;
                });
    }

    @Nonnull
    private static String windowWord(@Nonnull JsonObject group) {
        String start = OwnerLifts.text(group.get("Start"));
        String end = OwnerLifts.text(group.get("End"));
        return has(start) && has(end) ? start.trim() + ":" + end.trim() : "none";
    }

    private static boolean isDay(@Nonnull String text) {
        if (!text.matches("\\d{2}-\\d{2}")) {
            return false;
        }
        int month = Integer.parseInt(text.substring(0, 2));
        int day = Integer.parseInt(text.substring(3));
        return month >= 1 && month <= 12 && day >= 1 && day <= 31;
    }

    // ==================== a rotation's cadence ====================

    private static final List<String> SPAN_UNITS = List.of("Weeks", "Days", "Hours", "Minutes", "Seconds");

    /**
     * The calendar turnover ({@code Rotation.Period}) and the span ({@code Rotation.Every.*}) as the one cadence they are:
     * each is written as typed, and where the packs hold the other it is put aside in the same save, since a rotation
     * holding both turns over by its calendar turnover alone. Typing a span clears the turnover (written empty, which
     * reads as none); picking a turnover zeroes each span unit above 0. A Reset takes the owner's word out as any other.
     */
    @Nonnull
    public static OwnerLift cadence(@Nonnull String rotationPath) {
        String period = rotationPath + ".Period";
        String every = rotationPath + ".Every.";
        return new OwnerLift() {
            @Override
            public void lift(@Nonnull JsonObject entry) {
                // read in place, by the file's own paths
            }

            @Override
            public boolean owns(@Nonnull String path) {
                return path.equals(period)
                        || (path.startsWith(every) && SPAN_UNITS.contains(path.substring(every.length())));
            }

            @Override
            @Nonnull
            public Map<String, Object> lower(@Nonnull String path, @Nullable Object value, @Nonnull Entry entry) {
                Map<String, Object> out = new LinkedHashMap<>();
                out.put(path, value);
                if (value == null) {
                    return out;
                }
                if (path.equals(period)) {
                    if (!String.valueOf(value).isBlank()) {
                        for (String unit : SPAN_UNITS) {
                            if (positive(OwnerLifts.elementAt(entry.inForce(), every + unit))) {
                                out.put(every + unit, 0);
                            }
                        }
                    }
                } else if (value instanceof Number n && n.doubleValue() > 0) {
                    String now = OwnerLifts.text(OwnerLifts.elementAt(entry.inForce(), period));
                    if (has(now)) {
                        out.put(period, "");
                    }
                }
                return out;
            }
        };
    }

    private static boolean positive(@Nullable JsonElement value) {
        String text = OwnerLifts.text(value);
        try {
            return has(text) && Double.parseDouble(text.trim()) > 0;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    // ==================== a contract's lifts ====================

    /**
     * The lifts a contract's owner entries read through: its boards as {@code BoardList}, the amount of each objective
     * step as {@code ObjectiveAmounts} ({@code step=Amount}), and the amount each collected and each instant reward pays
     * as {@code ClaimAmounts} and {@code AutoAmounts}.
     */
    @Nonnull
    public static List<OwnerLift> bountyLifts() {
        return List.of(
                boardRows("Boards", "BoardList"),
                OwnerLifts.mapWords("ObjectiveAmounts", "Objectives", "Amount"),
                rewardAmounts("Rewards.Claim", "ClaimAmounts"),
                rewardAmounts("Rewards.Auto", "AutoAmounts"));
    }
}
