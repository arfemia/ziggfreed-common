package com.ziggfreed.common.objectives.producer;

import javax.annotation.Nonnull;

import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.builtin.crafting.component.CraftingManager;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.item.config.CraftingRecipe;
import com.hypixel.hytale.server.core.event.events.ecs.CraftRecipeEvent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * How many crafted units one {@code CraftRecipeEvent.Post} stands for. Every reader of the event counts through
 * here: the event's own {@code getQuantity()} is the size of the whole request, which is not always what that one
 * event made.
 *
 * <p><b>What the engine fires.</b> The crafting player's {@code CraftingManager} fires the event from two places.
 * <ul>
 * <li>An instant craft (a recipe with no craft time at a crafting bench, and anything crafted from the inventory)
 * takes every input at once and fires ONE event for the whole batch, its quantity the batch.</li>
 * <li>A craft queued at a bench (a recipe with a craft time at a crafting bench, and everything made at a
 * structural or diagram bench) runs as a job, which fires one event each time a step of it finishes, every one
 * carrying the job's WHOLE queued quantity. A recipe with a craft time finishes one unit per step, so five queued
 * fire five events of five each. A single-input recipe with no craft time (every structural bench recipe the game
 * ships) takes as many as its inputs allow in one step, the whole batch when the inputs are there, so it fires one
 * event for it.</li>
 * </ul>
 *
 * <p>So an event for a recipe with a craft time, fired while the crafter has a bench open, stands for one unit,
 * and every other event for its quantity, never less than one. The bench test is the crafter's own
 * {@code CraftingManager}: a bench is set on it exactly while a bench window is open, and closing the window
 * cancels the queue, so a queued job only ever finishes with a bench set. A recipe with a craft time crafted from
 * the inventory (which the engine warns against but still crafts at once) therefore counts its whole batch.
 *
 * <p>The event never says how big its step was, so two rarer cases still count wrong. A queued job with no craft
 * time whose recipe has several inputs, or whose inputs run short part way, finishes in more than one step, and
 * each step counts the whole quantity. A bench tier that takes a recipe's whole craft time away (none the game
 * ships) finishes a timed recipe's batch in one step, which counts one.
 */
public final class CraftUnits {

    private CraftUnits() {
    }

    /**
     * The units {@code event} stands for, the crafter being the entity the engine fired it on.
     *
     * @param event   the engine's craft event
     * @param store   the store the crafter lives in
     * @param crafter the entity the event was fired on (the crafting player)
     * @return how many units of the recipe this one event made, at least one
     */
    public static long of(@Nonnull CraftRecipeEvent.Post event, @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> crafter) {
        CraftingRecipe recipe = event.getCraftedRecipe();
        float seconds = recipe == null ? 0f : recipe.getTimeSeconds();
        return of(event.getQuantity(), seconds, seconds > 0f && atBench(store, crafter));
    }

    /**
     * The pure rule behind {@link #of(CraftRecipeEvent.Post, Store, Ref)}: one unit for a recipe with a craft time
     * finished at a bench, else the event's quantity, and a quantity of zero or less is still one thing crafted.
     * Package-visible so the rule is pinned with no store anywhere near it.
     */
    static long of(int quantity, float recipeSeconds, boolean atBench) {
        if (atBench && recipeSeconds > 0f) {
            return 1L;
        }
        return Math.max(1, quantity);
    }

    /** Does the crafter have a bench open (a bench set on their crafting manager)? */
    private static boolean atBench(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> crafter) {
        CraftingPlugin crafting = CraftingPlugin.get();
        if (crafting == null || !crafter.isValid()) {
            return false;
        }
        CraftingManager manager = store.getComponent(crafter, crafting.getCraftingManagerComponentType());
        return manager != null && manager.hasBenchSet();
    }
}
