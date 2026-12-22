package com.ziggfreed.common.track.pick;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.commerce.asset.CostAsset;
import com.ziggfreed.common.commerce.fold.CommerceEngines;
import com.ziggfreed.common.commerce.fold.CommerceFold;
import com.ziggfreed.common.cost.Cost;
import com.ziggfreed.common.cost.CostEngine;
import com.ziggfreed.common.cost.ItemCost;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.track.PickState;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackRecord;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * What a pick service charges (a pick's own {@code Cost.Price}, a saved build's swap, a respec), through the library's
 * one price: the authored
 * {@link CostAsset}, folded by {@link CommerceFold#cost} and checked, drained and refunded by
 * {@link CommerceEngines#costs()}, so it is payable in whatever wallet or item the owner names (R733, R736). Refund
 * the receipt a charge hands back, never the price. A stance's hold and release fees charge through it too
 * ({@code stance.Stances}), and a kind respec's fee and what it gives back ({@link #give}). World thread.
 */
@Internal
public final class PickPayments {

    /** A charge that went through: who paid and what was really taken, to give back if the write fails. */
    public record Paid(@Nullable Subject subject, @Nonnull CostEngine.Receipt receipt) {

        /** Nothing was charged (a free price). */
        public static final Paid FREE = new Paid(null, CostEngine.Receipt.FREE);

        /** Give back what this charge took. */
        public void refund() {
            if (subject == null || !receipt.ok() || receipt.paid().isFree()) {
                return;
            }
            try {
                CommerceEngines.costs().refund(subject, receipt);
            } catch (Throwable t) {
                SafeLog.warn("[track] a refund of " + subject.name() + "'s payment could not be made: "
                        + t.getMessage());
            }
        }
    }

    private PickPayments() {
    }

    /**
     * Charge {@code price} to the player at {@code ref}: {@link Paid#FREE} for a free price, the charge when it went
     * through, null when it cannot be paid (nothing taken).
     *
     * @param source what the price is for, named in a line about a bad price
     */
    @Nullable
    public static Paid charge(@Nonnull Ref<EntityStore> ref, @Nonnull CostAsset price, @Nonnull String source) {
        return charge(ref, CommerceFold.cost(price, source), source);
    }

    /**
     * What a respec of {@code def} costs the climb {@code record}: its {@code Respec.Cost} (else its category's, else
     * free), paid {@link TrackDef#respecTimes} times at the climb's best level, so a price written to scale with the
     * level does (R665), less the percent its owned picks' {@code RespecDiscount} adds up to ({@link #respecDiscount}),
     * free at 100.
     */
    @Nonnull
    static Cost respecPrice(@Nonnull TrackDef def, @Nonnull TrackRecord record) {
        int percent = respecDiscount(TrackPicks.onTrack(def.id()), record.picks());
        Cost full = times(CommerceFold.cost(def.respecCost(), "the respec of " + def.id()),
                def.respecTimes(def.best(record)));
        return discounted(full, percent);
    }

    /**
     * The percent a respec of the track costs less for the picks of {@code onTrack} that {@code state} owns: each one's
     * {@code RespecDiscount}, added up, 100 at most. Pure.
     */
    static int respecDiscount(@Nonnull Collection<TrackPicks.PickDef> onTrack, @Nonnull PickState state) {
        int percent = 0;
        for (TrackPicks.PickDef pick : onTrack) {
            int off = pick.asset().respecDiscount();
            if (off > 0 && state.count(pick.id()) > 0) {
                percent = Math.min(100, percent + off);
            }
        }
        return percent;
    }

    /**
     * {@code cost} with {@code percent} off: every wallet amount and item count scaled down and rounded up, so a price
     * paid once is cheaper too and anything still owed stays at least 1; free at 100, as written at 0 or less; its
     * Combine kept. Pure.
     */
    @Nonnull
    static Cost discounted(@Nonnull Cost cost, int percent) {
        if (percent <= 0 || cost.isFree()) {
            return cost;
        }
        if (percent >= 100) {
            return Cost.FREE;
        }
        Map<String, Long> currencies = new LinkedHashMap<>();
        cost.currencies().forEach((id, amount) -> currencies.put(id, share(amount, percent)));
        List<ItemCost> items = new ArrayList<>();
        for (ItemCost item : cost.items()) {
            items.add(item.withCount((int) Math.min(Integer.MAX_VALUE, share(item.count(), percent))));
        }
        return Cost.of(cost.combine(), currencies, items, null);
    }

    /** {@code amount} less {@code percent} (1 to 99), rounded up: what is left to pay of it. */
    private static long share(long amount, int percent) {
        if (amount <= 0L) {
            return amount;
        }
        long left = 100L - percent;
        // Divide first where the product could pass a long, which only an amount near the top of one reaches.
        return amount > Long.MAX_VALUE / 100L ? (amount / 100L) * left + 1L : (amount * left + 99L) / 100L;
    }

    /** {@code cost} paid {@code times} times: every wallet amount and item count multiplied, its Combine kept. */
    @Nonnull
    static Cost times(@Nonnull Cost cost, int times) {
        if (times <= 1 || cost.isFree()) {
            return cost;
        }
        Map<String, Long> currencies = new LinkedHashMap<>();
        cost.currencies().forEach((id, amount) -> currencies.put(id, multiply(amount, times)));
        List<ItemCost> items = new ArrayList<>();
        for (ItemCost item : cost.items()) {
            items.add(item.withCount((int) Math.min(Integer.MAX_VALUE, multiply(item.count(), times))));
        }
        return Cost.of(cost.combine(), currencies, items, null);
    }

    private static long multiply(long amount, int times) {
        try {
            return Math.multiplyExact(amount, (long) times);
        } catch (ArithmeticException e) {
            return Long.MAX_VALUE;
        }
    }

    /**
     * Could the player at {@code ref} pay {@code cost} now, read without charging: true for a free price, false when
     * they cannot be read. What a page's status reads before a press charges.
     */
    public static boolean canPay(@Nonnull Ref<EntityStore> ref, @Nonnull Cost cost) {
        if (cost.isFree()) {
            return true;
        }
        try {
            Subject subject = subjectOf(ref);
            return subject != null && CommerceEngines.costs().canPay(subject, cost);
        } catch (Throwable t) {
            SafeLog.fine("[track] whether a player can pay a price could not be read: " + t.getMessage());
            return false;
        }
    }

    /**
     * What the player at {@code ref} still lacks to pay {@code cost} ({@link CostEngine#unpaid}), read without
     * charging: what a refusal for it says is missing. Free when they can pay it, it is free, or they cannot be read
     * (the refusal then says only that it cannot be paid).
     */
    @Nonnull
    public static Cost unpaid(@Nonnull Ref<EntityStore> ref, @Nonnull Cost cost) {
        if (cost.isFree()) {
            return Cost.FREE;
        }
        try {
            Subject subject = subjectOf(ref);
            return subject == null ? Cost.FREE : CommerceEngines.costs().unpaid(subject, cost);
        } catch (Throwable t) {
            SafeLog.fine("[track] what a player still lacks of a price could not be read: " + t.getMessage());
            return Cost.FREE;
        }
    }

    /**
     * {@link #unpaid(Ref, Cost)} for the player {@code player} where they are live here: what a page ticks a price's
     * parts against ({@code CommerceChips.priceLines(price, unpaid, names)}) and what its refusal says is missing.
     * Free when the price is, or they are not live here.
     */
    @Nonnull
    public static Cost unpaid(@Nonnull UUID player, @Nonnull Cost cost) {
        Ref<EntityStore> ref = cost.isFree() ? null : PlayerAccess.liveRef(player);
        return ref == null ? Cost.FREE : unpaid(ref, cost);
    }

    /** {@link #charge(Ref, CostAsset, String)} for a price already folded. */
    @Nullable
    public static Paid charge(@Nonnull Ref<EntityStore> ref, @Nonnull Cost cost, @Nonnull String source) {
        if (cost.isFree()) {
            return Paid.FREE;
        }
        try {
            Subject subject = subjectOf(ref);
            if (subject == null) {
                return null;
            }
            CostEngine.Receipt receipt = CommerceEngines.costs().drain(subject, cost);
            return receipt.ok() ? new Paid(subject, receipt) : null;
        } catch (Throwable t) {
            SafeLog.warn("[track] the price of " + source + " could not be charged: " + t.getMessage());
            return null;
        }
    }

    /**
     * Hand {@code cost} to the player at {@code ref} (what a kind respec gives back), every wallet amount and item
     * through the library's one price engine ({@code CostEngine.refund}, an item into the bag with the rest at the
     * player's feet): true when it was handed over or was free, false when the player cannot be read (nothing given).
     *
     * @param source what it is for, named in a line when it cannot be handed over
     */
    public static boolean give(@Nonnull Ref<EntityStore> ref, @Nonnull Cost cost, @Nonnull String source) {
        if (cost.isFree()) {
            return true;
        }
        try {
            Subject subject = subjectOf(ref);
            if (subject == null) {
                return false;
            }
            CommerceEngines.costs().refund(subject, cost);
            return true;
        } catch (Throwable t) {
            SafeLog.warn("[track] what " + source + " gives back could not be handed over: " + t.getMessage());
            return false;
        }
    }

    /** The paying subject the player at {@code ref} is, or null when they cannot be read. */
    @Nullable
    private static Subject subjectOf(@Nonnull Ref<EntityStore> ref) {
        Store<EntityStore> store = ref.getStore();
        return Subject.of(store.getComponent(ref, PlayerRef.getComponentType()),
                store.getComponent(ref, Player.getComponentType()));
    }
}
