package com.ziggfreed.common.world.process;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BenchRequirement;
import com.hypixel.hytale.protocol.ItemResourceType;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.MaterialQuantity;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.loot.reward.LootRewardKinds;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * In-hand processing: the stack in the active hotbar slot run through a processing bench's own recipe as if it sat in
 * that bench (an ore smelted as a furnace smelts it, raw food cooked as a campfire cooks it), read straight off the
 * game's recipes, never a list of ours, so a pack's own furnace recipe counts unasked: a recipe counts when its
 * {@code BenchRequirement} names one of the benches asked (by id, any case, of any bench type) and it takes one
 * input the held item meets, by its item id or by one of its resource types. The input is taken from the held stack
 * and the output handed over through the library's one hand-over ({@code LootRewardKinds.handToPlayer}: where their
 * pickup settings send it, the rest at their feet). No time is waited. World thread, outside any system's tick.
 */
@Internal
public final class HeldProcessing {

    /** The most batches one press runs, whatever a caller asks. */
    public static final int MAX_BATCHES = 64;

    private static final String SOURCE = "held_processing";

    private HeldProcessing() {
    }

    /**
     * Run the held stack through the first recipe of {@code benches} it meets, up to {@code batches} times (as many as
     * the stack holds inputs for). Returns how many batches ran: 0 for an empty hand, no matching recipe, or a throw.
     */
    public static int process(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull List<String> benches, int batches) {
        return process(accessor, holder, benches, List.of(), batches);
    }

    /**
     * As {@link #process(ComponentAccessor, Ref, List, int)}, counting only a recipe that sits in one of
     * {@code categories} of its bench (a builder's bench's WoodPlanks); no category asked counts every recipe.
     */
    public static int process(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull List<String> benches, @Nonnull List<String> categories, int batches) {
        try {
            InventoryComponent.Hotbar hotbar = accessor.getComponent(holder,
                    InventoryComponent.Hotbar.getComponentType());
            ItemStack held = hotbar == null ? null : hotbar.getActiveItem();
            if (held == null || held.isEmpty() || benches.isEmpty()) {
                return 0;
            }
            CraftingRecipe recipe = recipeFor(held.getItemId(), benches, categories);
            MaterialQuantity input = recipe == null ? null : recipe.getInput()[0];
            MaterialQuantity output = recipe == null ? null : recipe.getPrimaryOutput();
            if (input == null || output == null || output.getItemId() == null) {
                return 0;
            }
            int per = Math.max(1, input.getQuantity());
            int runs = Math.min(Math.min(MAX_BATCHES, Math.max(1, batches)), held.getQuantity() / per);
            if (runs <= 0) {
                return 0;
            }
            Subject subject = Subject.of(accessor.getComponent(holder, PlayerRef.getComponentType()),
                    accessor.getComponent(holder, Player.getComponentType()));
            if (subject == null) {
                return 0;
            }
            hotbar.getInventory().removeItemStackFromSlot(hotbar.getActiveSlot(), per * runs);
            int each = Math.max(1, output.getQuantity());
            List<ItemStack> out = new ArrayList<>();
            out.add(new ItemStack(output.getItemId(), each * runs));
            LootRewardKinds.handToPlayer(subject, SOURCE, SafeLog::warn).build().spill(out);
            return runs;
        } catch (Throwable t) {
            SafeLog.warn("[process] the held stack could not be processed", t);
            return 0;
        }
    }

    /**
     * The first loaded recipe of one of {@code benches} (a bench requirement of that id, any case, of any bench type)
     * whose one input {@code itemId} meets, or null. Read fresh off the recipe store each time, so a recipe a pack adds
     * or an owner changes counts at once.
     */
    @Nullable
    public static CraftingRecipe recipeFor(@Nullable String itemId, @Nonnull List<String> benches) {
        return recipeFor(itemId, benches, List.of());
    }

    /** As {@link #recipeFor(String, List)}, counting only a recipe in one of {@code categories} (none: every one). */
    @Nullable
    public static CraftingRecipe recipeFor(@Nullable String itemId, @Nonnull List<String> benches,
            @Nonnull List<String> categories) {
        if (itemId == null) {
            return null;
        }
        Item item = Item.getAssetMap().getAsset(itemId);
        for (CraftingRecipe recipe : CraftingRecipe.getAssetMap().getAssetMap().values()) {
            MaterialQuantity[] inputs = recipe == null ? null : recipe.getInput();
            if (inputs == null || inputs.length != 1 || inputs[0] == null || !atBench(recipe, benches, categories)) {
                continue;
            }
            if (meets(inputs[0], itemId, item)) {
                return recipe;
            }
        }
        return null;
    }

    private static boolean atBench(@Nonnull CraftingRecipe recipe, @Nonnull List<String> benches,
            @Nonnull List<String> categories) {
        BenchRequirement[] needs = recipe.getBenchRequirement();
        if (needs == null) {
            return false;
        }
        for (BenchRequirement need : needs) {
            if (need == null || need.id == null || !inCategory(need, categories)) {
                continue;
            }
            for (String bench : benches) {
                if (bench != null && bench.trim().equalsIgnoreCase(need.id)) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean inCategory(@Nonnull BenchRequirement need, @Nonnull List<String> categories) {
        if (categories.isEmpty()) {
            return true;
        }
        if (need.categories == null) {
            return false;
        }
        for (String have : need.categories) {
            for (String want : categories) {
                if (have != null && want != null && have.equalsIgnoreCase(want.trim())) {
                    return true;
                }
            }
        }
        return false;
    }

    private static boolean meets(@Nonnull MaterialQuantity input, @Nonnull String itemId, @Nullable Item item) {
        if (input.getItemId() != null) {
            return input.getItemId().equalsIgnoreCase(itemId);
        }
        String resource = input.getResourceTypeId();
        if (resource == null || item == null || item.getResourceTypes() == null) {
            return false;
        }
        String wanted = resource.toLowerCase(Locale.ROOT);
        for (ItemResourceType type : item.getResourceTypes()) {
            if (type != null && type.id != null && type.id.toLowerCase(Locale.ROOT).equals(wanted)) {
                return true;
            }
        }
        return false;
    }
}
