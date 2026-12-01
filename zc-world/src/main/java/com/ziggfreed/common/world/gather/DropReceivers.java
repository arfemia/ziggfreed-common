package com.ziggfreed.common.world.gather;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;

import javax.annotation.Nonnull;

import org.joml.Vector3i;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;

/**
 * Who may take a block's drops before they reach the bag or the ground: the drop-side seam of a player's break. A mod
 * registers a {@link Receiver} once at setup; a player's hand break of a block (and a gather shape's further blocks)
 * then asks every receiver whether it {@link Receiver#wants} that block, and, when one does, the break is made with no
 * engine drop and what the block breaks into is offered to the receivers in id order
 * ({@link #offer}); each hands back what it did not take, and only that remainder reaches the bag (a shape's {@code
 * Bag}) or the ground, so every stack lands in exactly one place. With no receiver registered, or none that wants the
 * block, nothing here runs and a break is the engine's own. World-thread only: both asks run on the thread making the
 * break.
 */
public final class DropReceivers {

    /** One taker of a break's drops. A receiver must hand back exactly the stacks it did not take. */
    public interface Receiver {

        /**
         * Would this receiver take (some of) the drops of a break of {@code blockId} at {@code pos} by {@code player}?
         * Asked before the break, for every hand break, so it stays a cheap read; a yes makes the break one that
         * hands its drops over instead of spawning them.
         */
        boolean wants(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player, @Nonnull String blockId,
                @Nonnull Vector3i pos);

        /**
         * Take what this receiver can of {@code drops}, and return the stacks it did not take (the same list when it
         * took none, an empty one when it took all). The stacks it took are its to keep; nothing returned may also be
         * kept.
         */
        @Nonnull
        List<ItemStack> receive(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player,
                @Nonnull String blockId, @Nonnull Vector3i pos, @Nonnull List<ItemStack> drops);
    }

    private static final Map<String, Receiver> RECEIVERS = new ConcurrentSkipListMap<>();

    private DropReceivers() {
    }

    /** Register {@code receiver} under {@code id}, replacing the one an earlier call left there (a reload). */
    public static void register(@Nonnull String id, @Nonnull Receiver receiver) {
        RECEIVERS.put(id, receiver);
    }

    /** Remove the receiver registered under {@code id}, if any. */
    public static void unregister(@Nonnull String id) {
        RECEIVERS.remove(id);
    }

    /** Is no receiver registered (so a break is the engine's own)? */
    public static boolean isEmpty() {
        return RECEIVERS.isEmpty();
    }

    /** Does any receiver want the drops of {@code player}'s break of {@code blockId} at {@code pos}? */
    public static boolean wants(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player,
            @Nonnull String blockId, @Nonnull Vector3i pos) {
        if (RECEIVERS.isEmpty()) {
            return false;
        }
        for (Receiver receiver : RECEIVERS.values()) {
            try {
                if (receiver.wants(store, player, blockId, pos)) {
                    return true;
                }
            } catch (Throwable t) {
                SafeLog.fine("[gather] a drop receiver could not answer: " + t.getMessage());
            }
        }
        return false;
    }

    /**
     * Offer {@code drops} to every receiver in turn and answer what none took. A receiver that throws takes nothing
     * of the stacks it was offered, so they pass on whole.
     */
    @Nonnull
    public static List<ItemStack> offer(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player,
            @Nonnull String blockId, @Nonnull Vector3i pos, @Nonnull List<ItemStack> drops) {
        List<ItemStack> left = drops;
        if (RECEIVERS.isEmpty() || left.isEmpty()) {
            return left;
        }
        for (Receiver receiver : RECEIVERS.values()) {
            if (left.isEmpty()) {
                break;
            }
            try {
                List<ItemStack> rest = receiver.receive(store, player, blockId, pos, new ArrayList<>(left));
                left = rest == null ? left : rest;
            } catch (Throwable t) {
                SafeLog.warn("[gather] a drop receiver failed; its offered drops pass on whole: " + t.getMessage());
            }
        }
        return left;
    }
}
