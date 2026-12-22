package com.ziggfreed.common.progress.asset;

import java.math.BigDecimal;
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
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.util.Internal;

/**
 * The amounts a reward list pays, read by an owner form as one list of words and written back as the whole list.
 * A {@code Rewards} list ({@code Rewards.Claim}, {@code Rewards.Auto}) is one leaf as far as inheritance goes, so an
 * amount cannot be written alone: the lift shows each row that carries an {@code Amount} (or a {@code Count}) as
 * {@code Kind:Target=amount} and, on a write, puts back the list as it reads now with those amounts changed and
 * everything else in each row kept. A row with no amount is not shown and is carried as it is. The words keep the
 * order and the names they were shown with; a word that renames a row, or a list of another length, refuses the write.
 * A write that matches the layer under the owner's word takes the owner's list out instead.
 */
@Internal
public final class RewardAmountLift {

    /** Param keys, in order, whose value names what a row pays, for the word's label. */
    private static final List<String> TARGET_KEYS =
            List.of("Item", "Id", "Track", "Currency", "Stat", "Lootable", "Effect", "Name");

    private RewardAmountLift() {
    }

    /**
     * The lift over the reward list at {@code listPath} (inside an entry, {@code Rewards.Claim}), shown to a form at
     * {@code formPath} (letters and digits only).
     */
    @Nonnull
    public static OwnerLift of(@Nonnull String formPath, @Nonnull String listPath) {
        return OwnerLifts.words(formPath,
                entry -> {
                    JsonArray rows = rowsAt(entry, listPath);
                    return rows == null ? null : words(rows);
                },
                (words, entry) -> {
                    Map<String, Object> out = new LinkedHashMap<>();
                    if (words == null || words.isEmpty()) {
                        out.put(listPath, null);
                        return out;
                    }
                    JsonArray inForce = rowsAt(entry.inForce(), listPath);
                    if (inForce == null) {
                        throw new IllegalArgumentException("has no reward list to change");
                    }
                    JsonArray written = lower(inForce, words);
                    JsonArray below = rowsAt(entry.below(), listPath);
                    if (below != null && below.equals(written)) {
                        out.put(listPath, null);
                    } else {
                        out.put(listPath, OwnerLifts.javaValue(written));
                    }
                    return out;
                });
    }

    /** The words a list reads as: {@code Kind:Target=amount} for each row carrying an amount, in order. */
    @Nonnull
    public static List<String> words(@Nonnull JsonArray rows) {
        List<String> out = new ArrayList<>();
        for (JsonElement row : rows) {
            String key = amountKey(row);
            if (key != null) {
                out.add(label(row.getAsJsonObject()) + "=" + OwnerLifts.text(params(row).get(key)));
            }
        }
        return out;
    }

    /**
     * {@code rows} with each amount replaced by the next word's, as a fresh array.
     *
     * @throws IllegalArgumentException for a word that is not {@code name=amount}, renames its row, holds no number of
     *                                  0 or more (a whole one where the row's is whole), or a list of another length
     */
    @Nonnull
    public static JsonArray lower(@Nonnull JsonArray rows, @Nonnull List<String> words) {
        JsonArray out = rows.deepCopy();
        int next = 0;
        for (JsonElement row : out) {
            String key = amountKey(row);
            if (key == null) {
                continue;
            }
            if (next >= words.size()) {
                throw new IllegalArgumentException("must keep one word for each reward that pays an amount");
            }
            String word = words.get(next++);
            int eq = word.lastIndexOf('=');
            if (eq <= 0 || eq == word.length() - 1) {
                throw new IllegalArgumentException("'" + word + "' is not a name, an equals sign and an amount");
            }
            String name = word.substring(0, eq).trim();
            if (!name.equalsIgnoreCase(label(row.getAsJsonObject()))) {
                throw new IllegalArgumentException("'" + word + "' renames a reward, which only its amount may change");
            }
            JsonObject params = params(row);
            JsonElement before = params.get(key);
            BigDecimal amount;
            try {
                amount = new BigDecimal(word.substring(eq + 1).trim());
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("'" + word + "' has no number after the equals sign");
            }
            if (amount.signum() < 0) {
                throw new IllegalArgumentException("'" + word + "' is under 0");
            }
            String was = OwnerLifts.text(before);
            boolean whole = was != null && was.indexOf('.') < 0;
            if (whole && amount.stripTrailingZeros().scale() > 0) {
                throw new IllegalArgumentException("'" + word + "' must be a whole number, as the reward it changes is");
            }
            boolean quoted = before != null && before.isJsonPrimitive() && before.getAsJsonPrimitive().isString();
            String plain = amount.stripTrailingZeros().toPlainString();
            params.add(key, quoted ? new JsonPrimitive(plain)
                    : whole ? new JsonPrimitive(amount.longValueExact()) : new JsonPrimitive(amount.doubleValue()));
        }
        if (next != words.size()) {
            throw new IllegalArgumentException("must keep one word for each reward that pays an amount");
        }
        return out;
    }

    @Nullable
    private static JsonArray rowsAt(@Nonnull JsonObject entry, @Nonnull String listPath) {
        JsonElement found = OwnerLifts.elementAt(entry, listPath);
        return found != null && found.isJsonArray() ? found.getAsJsonArray() : null;
    }

    @Nonnull
    private static JsonObject params(@Nonnull JsonElement row) {
        JsonElement params = row.getAsJsonObject().get("Params");
        return params != null && params.isJsonObject() ? params.getAsJsonObject() : new JsonObject();
    }

    /** The key of the row's {@code Amount} (else {@code Count}) param when it holds a plain number, else null. */
    @Nullable
    private static String amountKey(@Nonnull JsonElement row) {
        if (!row.isJsonObject()) {
            return null;
        }
        JsonObject params = params(row);
        for (String wanted : List.of("amount", "count")) {
            for (Map.Entry<String, JsonElement> param : params.entrySet()) {
                if (param.getKey().toLowerCase(Locale.ROOT).equals(wanted)) {
                    String text = OwnerLifts.text(param.getValue());
                    if (text != null && isNumber(text)) {
                        return param.getKey();
                    }
                }
            }
        }
        return null;
    }

    private static boolean isNumber(@Nonnull String text) {
        try {
            new BigDecimal(text.trim());
            return true;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /** {@code Kind} or {@code Kind:Target}, with no equals sign or comma in it. */
    @Nonnull
    private static String label(@Nonnull JsonObject row) {
        String kind = OwnerLifts.text(row.get("Kind"));
        StringBuilder label = new StringBuilder(kind == null ? "Reward" : kind);
        JsonObject params = params(row);
        for (String wanted : TARGET_KEYS) {
            for (Map.Entry<String, JsonElement> param : params.entrySet()) {
                String text = OwnerLifts.text(param.getValue());
                if (param.getKey().equalsIgnoreCase(wanted) && text != null && !text.isBlank()) {
                    label.append(':').append(text.trim());
                    return label.toString().replace('=', '_').replace(',', '_');
                }
            }
        }
        return label.toString().replace('=', '_').replace(',', '_');
    }
}
