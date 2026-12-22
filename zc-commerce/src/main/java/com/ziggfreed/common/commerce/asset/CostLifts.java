package com.ziggfreed.common.commerce.asset;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.ziggfreed.common.currency.asset.CurrencyAsset;
import com.ziggfreed.common.currency.asset.CurrencyConfig;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.util.Internal;

/**
 * How an owner form reads and writes a price ({@link CostAsset}) inside any owner file's entries, the ONE spelling of
 * those paths every form shares (zc-core's {@code OwnerLift}): a price at {@code <path>} reads its wallet amounts
 * at {@code <path>.Currencies.<CurrencyId without underscores>} ({@code Break.Cost.Currencies.LifeEssence}), a plain
 * typed field written under the currency's own id, and its items as one list of words at {@code <path>.ItemList}
 * ({@code Ore_Iron=16, Ingredient_Life_Essence=3}), written as the whole {@code Items} list, or taken out where the
 * words read as the packs' list does. A binding names {@link #at} once per price its entries hold.
 */
@Internal
public final class CostLifts {

    /** Where a price keeps its wallet amounts. */
    public static final String CURRENCIES = "Currencies";

    /** Where a price keeps its items. */
    public static final String ITEMS = "Items";

    /** The list of words a form reads a price's items as. */
    public static final String ITEM_LIST = "ItemList";

    private CostLifts() {
    }

    /** Both lifts of the price at {@code costPath} inside an entry ({@code Cost}, {@code Break.Cost}). */
    @Nonnull
    public static List<OwnerLift> at(@Nonnull String costPath) {
        return List.of(currencies(costPath + "." + CURRENCIES), items(costPath));
    }

    /**
     * The wallet amounts (or shares, as a respec's {@code Refund.Currencies}) at {@code mapPath}, keyed by currency id,
     * read under each id spelled without underscores: a write lands under the id the entry already spells, else any
     * loaded currency's that spells alike.
     */
    @Nonnull
    public static OwnerLift currencies(@Nonnull String mapPath) {
        return OwnerLifts.respelled(mapPath, CostLifts::currencyIds);
    }

    /**
     * The items of the price at {@code costPath}, as words {@code Item_Id=count} at {@code <costPath>.ItemList}: a
     * write sets the whole {@code Items} list (a count of 0 or less leaves an item out), or takes the owner's list out
     * where the words read as the list under it. A word that is no item and a whole count refuses the write.
     */
    @Nonnull
    public static OwnerLift items(@Nonnull String costPath) {
        String itemsPath = costPath + "." + ITEMS;
        return OwnerLifts.words(costPath + "." + ITEM_LIST,
                entry -> {
                    JsonElement items = OwnerLifts.elementAt(entry, itemsPath);
                    return items != null && items.isJsonArray() ? itemWords(items.getAsJsonArray()) : null;
                },
                (words, entry) -> {
                    Map<String, Object> out = new LinkedHashMap<>();
                    if (words == null) {
                        out.put(itemsPath, null);
                        return out;
                    }
                    List<Object> rows = new ArrayList<>();
                    List<String> normal = new ArrayList<>();
                    for (String word : words) {
                        int eq = word.lastIndexOf('=');
                        String item = eq <= 0 ? "" : word.substring(0, eq).trim();
                        int count;
                        try {
                            count = eq < 0 ? 0 : Integer.parseInt(word.substring(eq + 1).trim());
                        } catch (NumberFormatException e) {
                            throw new IllegalArgumentException("'" + word + "' is not an item, an equals sign and a "
                                    + "whole count");
                        }
                        if (item.isEmpty()) {
                            throw new IllegalArgumentException("'" + word + "' names no item");
                        }
                        if (count <= 0) {
                            continue;
                        }
                        Map<String, Object> row = new LinkedHashMap<>();
                        row.put("Item", item);
                        row.put("Count", count);
                        rows.add(row);
                        normal.add(item + "=" + count);
                    }
                    JsonElement below = OwnerLifts.elementAt(entry.below(), itemsPath);
                    List<String> under = below != null && below.isJsonArray() ? itemWords(below.getAsJsonArray())
                            : List.of();
                    out.put(itemsPath, normal.equals(under) ? null : rows);
                    return out;
                });
    }

    /** Every loaded currency's id, as its file spells it. */
    @Nonnull
    private static List<String> currencyIds() {
        List<String> out = new ArrayList<>();
        for (CurrencyAsset currency : CurrencyConfig.getInstance().all().values()) {
            if (currency != null && currency.getId() != null) {
                out.add(currency.getId());
            }
        }
        return out;
    }

    /** An items list as words, {@code Item_Id=count}, in order; a row with no item or no count left out. */
    @Nonnull
    private static List<String> itemWords(@Nonnull JsonArray items) {
        List<String> out = new ArrayList<>();
        for (JsonElement row : items) {
            if (!row.isJsonObject()) {
                continue;
            }
            JsonObject item = row.getAsJsonObject();
            String id = text(item.get("Item"));
            String count = text(item.get("Count"));
            if (id != null && count != null) {
                out.add(id + "=" + count);
            }
        }
        return out;
    }

    @Nullable
    private static String text(@Nullable JsonElement value) {
        String text = OwnerLifts.text(value);
        return text == null || text.isBlank() ? null : text.trim();
    }
}
