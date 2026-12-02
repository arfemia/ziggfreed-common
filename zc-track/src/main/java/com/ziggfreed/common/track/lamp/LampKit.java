package com.ziggfreed.common.track.lamp;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.CombinedItemContainer;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.loot.reward.LootRewardKinds;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.util.SafeLog;

/**
 * The parts of a lamp that are the same whatever it pays and whatever it is picked from, held once: which of a player's
 * stacks is a lamp of the numbers in hand ({@link #holds}, {@link #takeOne}), how many picks a lamp asks for and
 * whether a choice is exactly that many different choosable ones ({@link #required}, {@link #check}), and how a lamp
 * lands in a player's hands ({@link #handOver}). {@link TrackLamps} (minutes into a track) and a consumer's own lamp
 * (a flat amount into its own skills, naming its own pool) both read them, so a lamp is never taken, matched or
 * handed over by a second rule. Pure but for the bag and the delivery; world thread.
 */
public final class LampKit {

    /** Why a choice is no valid set of picks. */
    public enum Refusal {
        /** A pick is not one the lamp offers the player right now. */
        NOT_CHOOSABLE,
        /** The picks are not exactly as many different choices as the lamp asks for. */
        WRONG_COUNT
    }

    private LampKit() {
    }

    /** How many picks the player must make: {@code picks}, or every choice when fewer are open (never a choice nobody can make). */
    public static int required(int picks, int choices) {
        return Math.min(picks, Math.max(0, choices));
    }

    /**
     * Read a choice: each of {@code chosen} must be one of {@code choosable} (any case, trimmed), and they must be
     * exactly {@link #required} different ones. The matched ids, as {@code choosable} spells them, in the order
     * chosen, go into {@code matched}; the refusal comes back, or null when the choice holds.
     */
    @Nullable
    public static Refusal check(@Nonnull List<String> choosable, int picks, @Nonnull List<String> chosen,
            @Nonnull List<String> matched) {
        int required = required(picks, choosable.size());
        Set<String> seen = new LinkedHashSet<>();
        for (String id : chosen) {
            String match = id == null ? null : matchOf(choosable, id);
            if (match == null) {
                return Refusal.NOT_CHOOSABLE;
            }
            seen.add(match);
        }
        if (required <= 0 || seen.size() != required || seen.size() != chosen.size()) {
            return Refusal.WRONG_COUNT;
        }
        matched.addAll(new ArrayList<>(seen));
        return null;
    }

    @Nullable
    private static String matchOf(@Nonnull List<String> choosable, @Nonnull String id) {
        String folded = id.trim().toLowerCase(Locale.ROOT);
        for (String candidate : choosable) {
            if (candidate.toLowerCase(Locale.ROOT).equals(folded)) {
                return candidate;
            }
        }
        return null;
    }

    /** Does the player still carry a stack {@code isLamp} accepts, in the bag the game's pickup fills? */
    public static boolean holds(@Nonnull Player player, @Nonnull Predicate<ItemStack> isLamp) {
        return slotOf(PlayerAccess.combinedBackpackStorageHotbar(player), isLamp) >= 0;
    }

    /** Take one stack {@code isLamp} accepts from the player's bag; false when none is there. */
    public static boolean takeOne(@Nonnull Player player, @Nonnull Predicate<ItemStack> isLamp) {
        CombinedItemContainer bag = PlayerAccess.combinedBackpackStorageHotbar(player);
        short slot = slotOf(bag, isLamp);
        return slot >= 0 && bag.removeItemStackFromSlot(slot, 1).succeeded();
    }

    private static short slotOf(@Nullable CombinedItemContainer bag, @Nonnull Predicate<ItemStack> isLamp) {
        if (bag == null) {
            return -1;
        }
        short capacity = bag.getCapacity();
        for (short slot = 0; slot < capacity; slot++) {
            if (isLamp.test(bag.getItemStack(slot))) {
                return slot;
            }
        }
        return -1;
    }

    /**
     * Hand {@code subject} {@code stack} the way any pickup lands (the game's own pickup notice, where their pickup
     * settings route it, the rest at their feet). How many landed; 0 when none could.
     */
    public static int handOver(@Nonnull Subject subject, @Nonnull ItemStack stack, @Nonnull String source) {
        int landed = 0;
        for (int count : LootRewardKinds.handToPlayer(subject, source, SafeLog::warn).build()
                .spill(List.of(stack)).values()) {
            landed += count;
        }
        return landed;
    }
}
