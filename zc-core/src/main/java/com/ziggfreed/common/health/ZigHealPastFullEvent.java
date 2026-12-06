package com.ziggfreed.common.health;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.event.IEvent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * A heal someone gives carried more than the one healed had room for: {@link HealthUtil#heal(Store, Ref, Ref, float)}
 * was asked to heal {@code target} with {@code healer} as its giver, and the heal (raised by the healer's healing
 * power) found less room under the target's maximum health than it carried. {@code amount} is the part past full,
 * what the heal carried less the room it found (all of it on a target already at full health). Fired once per heal,
 * as it lands and before the health moves, after the heal's {@link ZigHealGivenEvent} when it also restored some.
 * A heal with no giver (a drain, a regeneration, a full restore) fires none. The healer may be the target (a self-heal).
 *
 * <p>Nothing here asks what hurt the one healed: the part past full restores nothing, so it pays no healing credit and
 * feeds no reader of heals given. A reader that turns it into something for the one healed (a ward) gives the healer
 * nothing by it.
 *
 * <p>Dispatched synchronously on the world thread that healed, inside whatever system or interaction asked for the
 * heal, so a listener reads and writes only that world's entities and never blocks.
 */
public final class ZigHealPastFullEvent implements IEvent<Void> {

    @Nonnull private final Store<EntityStore> store;
    @Nonnull private final Ref<EntityStore> healer;
    @Nonnull private final Ref<EntityStore> target;
    private final float amount;
    @Nullable private final String source;
    private final boolean overTime;

    public ZigHealPastFullEvent(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> healer,
            @Nonnull Ref<EntityStore> target, float amount, @Nullable String source, boolean overTime) {
        this.store = store;
        this.healer = healer;
        this.target = target;
        this.amount = amount;
        this.source = source;
        this.overTime = overTime;
    }

    /** The store both entities live in, the world the heal lands in. */
    @Nonnull
    public Store<EntityStore> store() {
        return store;
    }

    /** Who gives the heal. */
    @Nonnull
    public Ref<EntityStore> healer() {
        return healer;
    }

    /** Who is healed (the healer, on a self-heal). */
    @Nonnull
    public Ref<EntityStore> target() {
        return target;
    }

    /** The part of the heal past full: above 0, what the heal carried less the room the target had. */
    public float amount() {
        return amount;
    }

    /** What raised the heal, as its giver names it ({@link ZigHealGivenEvent#source}); null when it named nothing. */
    @Nullable
    public String source() {
        return source;
    }

    /**
     * Is this one tick of a heal over time ({@link ZigHealGivenEvent#overTime})? Its part past full is healing past
     * full all the same; a reader that must not answer every tick reads it, or keeps a wait of its own.
     */
    public boolean overTime() {
        return overTime;
    }

    /** Is this a heal the healer gives themselves? */
    public boolean selfHeal() {
        return healer == target
                || (healer.getIndex() == target.getIndex() && healer.getStore() == target.getStore());
    }
}
