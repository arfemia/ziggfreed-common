package com.ziggfreed.common.objectives.producer;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.server.core.event.events.ecs.InteractivelyPickupItemEvent;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.loot.trigger.BonusPasses;
import com.ziggfreed.common.track.source.HarvestPayload;

/**
 * What rides with a {@code PICKUP_ITEM} moment beyond the item id: the native event, whose
 * {@code ItemStack} is the picked-up stack itself, for a reaction that needs the stack rather than
 * only its id (a bonus roll duplicating what was picked up); and the block the harvest was of
 * ({@link HarvestedBlock}, read by {@link HarvestWatch} as the engine announced it just before its give),
 * which a proc's {@code Harvest} moment, a track source's cell and a bonus row's {@code Harvested} filter read
 * through {@link HarvestPayload}: its block, its state, its place and how long it sat full. A pickup the
 * watch saw no block for names none.
 *
 * @param event     the engine's own pickup event, exactly as {@link ZigPickupProducer} saw it
 * @param harvested the block the harvest was of, or null when none was seen
 */
public record PickupPayload(@Nonnull InteractivelyPickupItemEvent event, @Nullable HarvestedBlock harvested)
        implements HarvestPayload {

    /** A pickup that names no block. */
    public PickupPayload(@Nonnull InteractivelyPickupItemEvent event) {
        this(event, null);
    }

    @Override
    @Nullable
    public Vector3i spot() {
        return harvested == null ? null : new Vector3i(harvested.spot().x, harvested.spot().y, harvested.spot().z);
    }

    @Override
    @Nullable
    public String harvestedBlock() {
        return harvested == null ? null : harvested.block();
    }

    @Override
    @Nullable
    public String harvestedState() {
        return harvested == null ? null : harvested.state();
    }

    @Override
    public double fullSeconds() {
        return harvested == null ? 0.0 : harvested.fullSeconds();
    }

    /** The stack picked up, and the place of the block it was harvested from where there was one. */
    @Override
    public void describe(@Nonnull FactorContext.Builder question) {
        HarvestPayload.super.describe(question);
        question.item(BonusPasses.harvestOf(event));
    }
}
