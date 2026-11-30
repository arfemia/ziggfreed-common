package com.ziggfreed.common.world.pocket;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;

/**
 * A pocket's container: the engine's own, saved by the engine's own codec (its {@code Capacity} and {@code Items}
 * leaves, so a save reads as any container's), plus one answer to a refusal. While a window shows it, a slot that
 * refuses an add (a slot past the pocket's size, or every slot of a pocket its player may only take out of) runs
 * {@link #onRefused}, which sends the window and the player's bag again, so a move the client predicted snaps back.
 * The refusals are the engine's own filters, set by {@link Pockets} at each open and never saved.
 */
final class PocketContainer extends SimpleItemContainer {

    /** The engine's container codec, the same keys, decoding into this class. */
    static final BuilderCodec<PocketContainer> CODEC = BuilderCodec
            .builder(PocketContainer.class, PocketContainer::new, SimpleItemContainer.CODEC)
            .build();

    /** Set while a window is open on it; run on the world thread whenever a slot refuses an add. Never saved. */
    @Nullable
    transient volatile Runnable onRefused;

    PocketContainer() {
    }

    PocketContainer(short capacity) {
        super(capacity);
    }

    /** A copy holding the same stacks (the record's deep copy for a save). */
    PocketContainer(@Nonnull SimpleItemContainer other) {
        super(other);
    }

    @Override
    protected boolean cantAddToSlot(short slot, ItemStack itemStack, ItemStack slotItemStack) {
        boolean refused = super.cantAddToSlot(slot, itemStack, slotItemStack);
        Runnable resync = onRefused;
        if (refused && resync != null) {
            resync.run();
        }
        return refused;
    }

    @Nonnull
    @Override
    public PocketContainer clone() {
        return new PocketContainer(this);
    }
}
