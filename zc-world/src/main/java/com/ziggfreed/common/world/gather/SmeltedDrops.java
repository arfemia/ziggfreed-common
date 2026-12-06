package com.ziggfreed.common.world.gather;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.protocol.BenchRequirement;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.ziggfreed.common.util.SafeLog;

/**
 * What a bench makes of one item, read from the game's own recipes: a recipe whose bench requirement names the bench
 * and whose one input is that item (by id) makes its primary output, so a gather shape's {@code Drop.Bench} turns an
 * ore into its bar with no list of ours, and a mod's ore with a furnace recipe is covered unasked. Indexed per bench on
 * first ask and dropped whenever recipes load again ({@link #invalidate}); the first recipe in id order answers an
 * item two recipes take. Thread-safe.
 */
public final class SmeltedDrops {

    /** What one recipe makes: {@code in} of the item make {@code out} of {@code itemId}. */
    record Product(@Nonnull String itemId, int in, int out) {
    }

    private static final Map<String, Map<String, Product>> BY_BENCH = new HashMap<>();

    private SmeltedDrops() {
    }

    /** What the bench {@code benchId} makes of {@code itemId}, or null when no recipe of it takes that item alone. */
    @Nullable
    static Product of(@Nonnull String benchId, @Nullable String itemId) {
        if (itemId == null || itemId.isBlank()) {
            return null;
        }
        Map<String, Product> index;
        synchronized (BY_BENCH) {
            index = BY_BENCH.computeIfAbsent(benchId.toLowerCase(Locale.ROOT), SmeltedDrops::build);
        }
        return index.get(itemId.toLowerCase(Locale.ROOT));
    }

    /** Recipes loaded again: every index is built afresh on its next ask. */
    public static void invalidate() {
        synchronized (BY_BENCH) {
            BY_BENCH.clear();
        }
    }

    /** Every single-input recipe of the bench {@code bench} (lower-cased), by its input item id lower-cased. */
    @Nonnull
    private static Map<String, Product> build(@Nonnull String bench) {
        Map<String, Product> out = new HashMap<>();
        try {
            Map<String, CraftingRecipe> recipes = new java.util.TreeMap<>(CraftingRecipe.getAssetMap().getAssetMap());
            for (CraftingRecipe recipe : recipes.values()) {
                Product product = productOf(recipe, bench);
                MaterialQuantity[] input = recipe == null ? null : recipe.getInput();
                if (product != null && input != null && input.length == 1) {
                    out.putIfAbsent(input[0].getItemId().toLowerCase(Locale.ROOT), product);
                }
            }
        } catch (Throwable t) {
            SafeLog.fine("[gather] the recipes of the bench '" + bench + "' could not be read: " + t.getMessage());
        }
        return out;
    }

    /** What {@code recipe} makes at {@code bench} from its one input item, or null when it is no such recipe. */
    @Nullable
    private static Product productOf(@Nullable CraftingRecipe recipe, @Nonnull String bench) {
        if (recipe == null || !atBench(recipe.getBenchRequirement(), bench)) {
            return null;
        }
        MaterialQuantity[] input = recipe.getInput();
        MaterialQuantity output = recipe.getPrimaryOutput();
        if (input == null || input.length != 1 || input[0] == null || output == null) {
            return null;
        }
        String inItem = input[0].getItemId();
        String outItem = output.getItemId();
        if (inItem == null || inItem.isBlank() || outItem == null || outItem.isBlank()) {
            return null;
        }
        return new Product(outItem, Math.max(1, input[0].getQuantity()), Math.max(1, output.getQuantity()));
    }

    /** Does any of {@code requirements} name the bench {@code bench} (lower-cased)? */
    private static boolean atBench(@Nullable BenchRequirement[] requirements, @Nonnull String bench) {
        if (requirements == null) {
            return false;
        }
        for (BenchRequirement requirement : requirements) {
            if (requirement != null && requirement.id != null
                    && requirement.id.toLowerCase(Locale.ROOT).equals(bench)) {
                return true;
            }
        }
        return false;
    }
}
