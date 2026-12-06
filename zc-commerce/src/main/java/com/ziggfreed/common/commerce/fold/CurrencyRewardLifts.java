package com.ziggfreed.common.commerce.fold;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.ziggfreed.common.currency.asset.CurrencyAsset;
import com.ziggfreed.common.currency.asset.CurrencyConfig;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;

/**
 * How an owner form reads and writes what a list of reward entries pays into wallets: the {@link CurrencyRewardKind}
 * rows of the list at {@code rowsPath} ({@code Prestige.Rewards}) read as one amount per wallet at
 * {@code <formPath>.<CurrencyId without underscores>} ({@code Prestige.RewardCurrencies.LifeEssence}), a plain whole
 * number. A write sets that wallet's row's {@code Amount} (adding the row when none pays that wallet, taking it out at
 * 0), keeps every other row as it reads now, and writes the whole list, since an owner's list replaces the packs' whole;
 * a list that then reads exactly as without the owner's word, or a Reset that puts the packs' amount back, takes the
 * owner's list out, so the entry follows the packs again. Every other kind of row stays in the file.
 */
public final class CurrencyRewardLifts {

    private static final String KIND = "Kind";
    private static final String PARAMS = "Params";
    private static final String CURRENCY = "Currency";
    private static final String CURRENCY_LEGACY = "CurrencyId";
    private static final String AMOUNT = "Amount";

    private CurrencyRewardLifts() {
    }

    /** The lift of the wallet rows of the reward list at {@code rowsPath}, read at {@code formPath}. */
    @Nonnull
    public static OwnerLift at(@Nonnull String rowsPath, @Nonnull String formPath) {
        String prefix = formPath + ".";
        return new OwnerLift() {
            @Override
            public void lift(@Nonnull JsonObject entry) {
                JsonArray rows = rowsAt(entry, rowsPath);
                if (rows == null) {
                    return;
                }
                JsonObject amounts = new JsonObject();
                for (JsonElement row : rows) {
                    String wallet = walletOf(row);
                    if (wallet != null && !amounts.has(OwnerLifts.spelling(wallet))) {
                        amounts.add(OwnerLifts.spelling(wallet), new JsonPrimitive(amountOf(row)));
                    }
                }
                OwnerLifts.put(entry, formPath, amounts);
            }

            @Override
            public boolean owns(@Nonnull String path) {
                return path.startsWith(prefix) && path.length() > prefix.length() && path.indexOf('.', prefix.length()) < 0;
            }

            @Override
            @Nonnull
            public Map<String, Object> lower(@Nonnull String path, @Nullable Object value, @Nonnull Entry entry) {
                String written = path.substring(prefix.length());
                JsonArray below = rowsAt(entry.below(), rowsPath);
                JsonArray inForce = rowsAt(entry.inForce(), rowsPath);
                String wallet = walletNamed(written, inForce, below);
                JsonElement under = rowFor(below, wallet);
                long amount = value == null ? (under == null ? 0L : amountOf(under)) : whole(value);
                List<Object> next = written(inForce == null ? new JsonArray() : inForce, wallet, amount, under);
                Map<String, Object> out = new LinkedHashMap<>();
                out.put(rowsPath, sameRows(next, below) ? null : next);
                return out;
            }
        };
    }

    /**
     * {@code rows} as plain values the owner file's writer takes, the row paying {@code wallet} set to {@code amount}
     * (added at the end when none does, as a copy of {@code template} where one is given, the packs' row with every
     * leaf it writes, else a plain wallet row; left out at 0 or less), every other row as it reads. Pure.
     */
    @Nonnull
    static List<Object> written(@Nonnull JsonArray rows, @Nonnull String wallet, long amount,
            @Nullable JsonElement template) {
        List<Object> out = new ArrayList<>();
        boolean found = false;
        for (JsonElement row : rows) {
            if (row == null || !row.isJsonObject()) {
                continue;
            }
            String paid = walletOf(row);
            if (paid != null && paid.equalsIgnoreCase(wallet)) {
                if (found || amount <= 0L) {
                    continue;
                }
                found = true;
                out.add(withAmount(row.getAsJsonObject(), amount));
                continue;
            }
            out.add(OwnerLifts.javaValue(row));
        }
        if (!found && amount > 0L) {
            if (template != null && template.isJsonObject()) {
                out.add(withAmount(template.getAsJsonObject(), amount));
            } else {
                Map<String, Object> params = new LinkedHashMap<>();
                params.put(CURRENCY, wallet);
                params.put(AMOUNT, Long.toString(amount));
                Map<String, Object> row = new LinkedHashMap<>();
                row.put(KIND, CurrencyRewardKind.KIND);
                row.put(PARAMS, params);
                out.add(row);
            }
        }
        return out;
    }

    /** A copy of the wallet row {@code row} paying {@code amount}, every other leaf it writes kept, as a plain value. */
    @Nonnull
    private static Object withAmount(@Nonnull JsonObject row, long amount) {
        JsonObject copy = row.deepCopy();
        JsonObject params = copy.has(PARAMS) && copy.get(PARAMS).isJsonObject()
                ? copy.getAsJsonObject(PARAMS) : new JsonObject();
        removeIgnoringCase(params, AMOUNT);
        params.addProperty(AMOUNT, Long.toString(amount));
        copy.add(PARAMS, params);
        return OwnerLifts.javaValue(copy);
    }

    /** The wallet a reward row pays, as it spells it, or null for a row of another kind or naming none. */
    @Nullable
    static String walletOf(@Nullable JsonElement row) {
        if (row == null || !row.isJsonObject()) {
            return null;
        }
        JsonObject object = row.getAsJsonObject();
        String kind = OwnerLifts.text(getIgnoringCase(object, KIND));
        if (kind == null || !kind.trim().equalsIgnoreCase(CurrencyRewardKind.KIND)) {
            return null;
        }
        JsonElement params = getIgnoringCase(object, PARAMS);
        if (params == null || !params.isJsonObject()) {
            return null;
        }
        String wallet = OwnerLifts.text(getIgnoringCase(params.getAsJsonObject(), CURRENCY));
        if (wallet == null || wallet.isBlank()) {
            wallet = OwnerLifts.text(getIgnoringCase(params.getAsJsonObject(), CURRENCY_LEGACY));
        }
        return wallet == null || wallet.isBlank() ? null : wallet.trim();
    }

    /** The whole amount a wallet row pays, 0 when it writes none that reads. */
    static long amountOf(@Nonnull JsonElement row) {
        JsonElement params = row.isJsonObject() ? getIgnoringCase(row.getAsJsonObject(), PARAMS) : null;
        String text = params == null || !params.isJsonObject() ? null
                : OwnerLifts.text(getIgnoringCase(params.getAsJsonObject(), AMOUNT));
        if (text == null) {
            return 0L;
        }
        try {
            return Math.max(0L, (long) Double.parseDouble(text.trim()));
        } catch (NumberFormatException notANumber) {
            return 0L;
        }
    }

    /** The wallet id {@code written} (spelled without underscores) names: a row's spelling, else a loaded wallet's. */
    @Nonnull
    private static String walletNamed(@Nonnull String written, @Nullable JsonArray inForce, @Nullable JsonArray below) {
        for (JsonArray rows : new JsonArray[] {inForce, below}) {
            if (rows == null) {
                continue;
            }
            for (JsonElement row : rows) {
                String wallet = walletOf(row);
                if (wallet != null && OwnerLifts.spelling(wallet).equalsIgnoreCase(written)) {
                    return wallet;
                }
            }
        }
        for (CurrencyAsset currency : CurrencyConfig.getInstance().all().values()) {
            String id = currency == null ? null : currency.getId();
            if (id != null && OwnerLifts.spelling(id).equalsIgnoreCase(written)) {
                return id;
            }
        }
        return written;
    }

    /** The row of {@code rows} paying {@code wallet}, or null. */
    @Nullable
    private static JsonElement rowFor(@Nullable JsonArray rows, @Nonnull String wallet) {
        if (rows == null) {
            return null;
        }
        for (JsonElement row : rows) {
            String paid = walletOf(row);
            if (paid != null && paid.equalsIgnoreCase(wallet)) {
                return row;
            }
        }
        return null;
    }

    /** Do {@code next} and {@code below} hold the same rows paying the same, in order? Pure. */
    static boolean sameRows(@Nonnull List<Object> next, @Nullable JsonArray below) {
        List<Object> under = new ArrayList<>();
        if (below != null) {
            for (JsonElement row : below) {
                if (row != null && row.isJsonObject()) {
                    under.add(OwnerLifts.javaValue(row));
                }
            }
        }
        return canon(next).equals(canon(under));
    }

    /**
     * A plain value in one comparable form: map keys in lower case and sorted, a number or a number written as text
     * as its plain digits ({@code "3"}, {@code 3} and {@code 3.0} alike), any other text as written.
     */
    @Nullable
    private static Object canon(@Nullable Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> out = new TreeMap<>();
            for (Map.Entry<?, ?> leaf : map.entrySet()) {
                out.put(String.valueOf(leaf.getKey()).toLowerCase(Locale.ROOT), canon(leaf.getValue()));
            }
            return out;
        }
        if (value instanceof List<?> list) {
            List<Object> out = new ArrayList<>(list.size());
            for (Object item : list) {
                out.add(canon(item));
            }
            return out;
        }
        if (value instanceof Number || value instanceof String) {
            try {
                return new BigDecimal(String.valueOf(value).trim()).stripTrailingZeros().toPlainString();
            } catch (NumberFormatException notANumber) {
                return value;
            }
        }
        return value;
    }

    @Nullable
    private static JsonArray rowsAt(@Nullable JsonObject entry, @Nonnull String path) {
        JsonElement rows = entry == null ? null : OwnerLifts.elementAt(entry, path);
        return rows != null && rows.isJsonArray() ? rows.getAsJsonArray() : null;
    }

    @Nullable
    private static JsonElement getIgnoringCase(@Nonnull JsonObject object, @Nonnull String key) {
        JsonElement exact = object.get(key);
        if (exact != null) {
            return exact;
        }
        for (Map.Entry<String, JsonElement> leaf : object.entrySet()) {
            if (leaf.getKey().equalsIgnoreCase(key)) {
                return leaf.getValue();
            }
        }
        return null;
    }

    private static void removeIgnoringCase(@Nonnull JsonObject object, @Nonnull String key) {
        for (String leaf : new ArrayList<>(object.keySet())) {
            if (leaf.equalsIgnoreCase(key)) {
                object.remove(leaf);
            }
        }
    }

    /** A form's value as a whole number of 0 or more; a value that does not read refuses the write. */
    private static long whole(@Nonnull Object value) {
        if (value instanceof Number number) {
            double raw = number.doubleValue();
            if (raw != Math.rint(raw)) {
                throw new IllegalArgumentException("'" + value + "' is not a whole number");
            }
            return Math.max(0L, number.longValue());
        }
        try {
            return Math.max(0L, Long.parseLong(String.valueOf(value).trim()));
        } catch (NumberFormatException notAWholeNumber) {
            throw new IllegalArgumentException("'" + value + "' is not a whole number");
        }
    }
}
