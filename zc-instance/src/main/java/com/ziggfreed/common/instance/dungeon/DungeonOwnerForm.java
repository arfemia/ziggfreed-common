package com.ziggfreed.common.instance.dungeon;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.ziggfreed.common.instance.claims.RewardChestForm;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.util.Internal;

/**
 * The Dungeons owner form's binding ({@code Server/ZiggfreedCommon/OwnerForms/Dungeons.json}, an Entries form over
 * {@code mods/ziggfreedcommon/dungeons.json}, a row per dungeon or dungeon tier). Every path is the dungeon's own leaf
 * but two groups that stand whole over the layer under them, which the binding lifts to plain paths:
 *
 * <ul>
 *   <li>{@code Rewards.Diminish}: {@code Rewards.DiminishSteps} and {@code Rewards.DiminishWindow}, the reward chest
 *       form's own lift ({@link RewardChestForm#diminishLift}); a write of either writes the whole group.</li>
 *   <li>{@code EntryCost.Items}: {@code EntryCostItems}, a word for each item the way in takes, {@code Item_Id=count}
 *       (a bare id is one), written back as the whole list. A Reset takes the owner's list out.</li>
 * </ul>
 *
 * A change reaches the next run; a copy already open keeps what it opened with.
 */
@Internal
public final class DungeonOwnerForm {

    /** The owner file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + DungeonOwnerLayers.FILE;

    /** The form's path for the entry cost's items. */
    static final String ITEMS = "EntryCostItems";

    private static final Pattern ITEM_ID = Pattern.compile("[A-Za-z0-9_.:-]+");

    private DungeonOwnerForm() {
    }

    /** The binding of {@code dungeons.json}, edited one dungeon at a time. */
    @Nonnull
    public static OwnerFileBinding binding() {
        return OwnerLifts.keyedStore(BINDING, () -> DungeonOwnerLayers.directory().resolve(DungeonOwnerLayers.FILE),
                DungeonConfig.getInstance(), DungeonAsset.CODEC, DungeonOwnerLayers::reload,
                List.of(RewardChestForm.diminishLift("Rewards"),
                        OwnerLifts.words(ITEMS, DungeonOwnerForm::itemWords, (words, entry) -> lowerItems(words))));
    }

    /** An entry's entry-cost items as words, {@code Item_Id=count}; null when it has none. */
    @Nullable
    static List<String> itemWords(@Nonnull JsonObject entry) {
        JsonElement items = OwnerLifts.elementAt(entry, "EntryCost.Items");
        if (items == null || !items.isJsonArray()) {
            return null;
        }
        List<String> out = new ArrayList<>();
        for (JsonElement row : items.getAsJsonArray()) {
            if (!row.isJsonObject()) {
                continue;
            }
            String item = OwnerLifts.text(row.getAsJsonObject().get("Item"));
            String count = OwnerLifts.text(row.getAsJsonObject().get("Count"));
            if (item != null) {
                out.add(item + "=" + (count == null ? "1" : count));
            }
        }
        return out;
    }

    /**
     * The leaves a write of {@code words} puts in the file: the whole {@code EntryCost.Items} list, or the owner's list
     * out for a Reset (null or no words). Pure.
     *
     * @throws IllegalArgumentException for a word that is not an item id, or whose count is not a whole number of 1 or
     *                                  more, so nothing is written
     */
    @Nonnull
    static Map<String, Object> lowerItems(@Nullable List<String> words) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (words == null || words.isEmpty()) {
            out.put("EntryCost.Items", null);
            return out;
        }
        List<Object> rows = new ArrayList<>();
        for (String word : words) {
            int eq = word.indexOf('=');
            String item = (eq < 0 ? word : word.substring(0, eq)).trim();
            String count = eq < 0 ? "1" : word.substring(eq + 1).trim();
            if (!ITEM_ID.matcher(item).matches()) {
                throw new IllegalArgumentException("'" + word + "' does not start with an item id");
            }
            int number;
            try {
                number = Integer.parseInt(count);
            } catch (NumberFormatException bad) {
                throw new IllegalArgumentException("'" + word + "' does not end in a whole number");
            }
            if (number < 1) {
                throw new IllegalArgumentException("'" + word + "' asks for fewer than one");
            }
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("Item", item);
            row.put("Count", number);
            rows.add(row);
        }
        out.put("EntryCost.Items", rows);
        return out;
    }
}
