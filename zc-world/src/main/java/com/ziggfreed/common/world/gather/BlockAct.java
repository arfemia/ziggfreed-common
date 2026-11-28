package com.ziggfreed.common.world.gather;

import java.util.function.BooleanSupplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.stats.condition.Act;
import com.ziggfreed.common.stats.condition.ActCondition;

/**
 * A block a player breaks, harvests or places ({@link ActCondition#BLOCK}), as the gather steps read it: the moment,
 * the block's id (a hand harvest's, the item harvested) and what the moment knows of it, each read only when a
 * condition asks and then kept for the act: whether a player placed the block (the placed-block ledger, a break's
 * question), whether it is a log of a tall tree (a column walk, a break's question) and a placement's shape. A read
 * the moment cannot make (a yield at a break has no position) answers null, which no knob asking it meets. Built once
 * per hit, harvest or placement by the step reading the stats and answered by {@link ZigOnBlockCondition}.
 */
public final class BlockAct implements Act {

    /** The moment of the act. */
    public enum On {
        /** A player broke, or is breaking, a block. */
        BREAK,
        /** A player harvested something by hand. */
        HARVEST,
        /** A player placed a block. */
        PLACE
    }

    @Nonnull
    private final On on;

    @Nonnull
    private final String blockId;

    @Nullable
    private final BooleanSupplier placedRead;

    @Nullable
    private final BooleanSupplier tallTreeRead;

    @Nullable
    private final RecentPlacements.Shape shape;

    @Nullable
    private Boolean placed;

    @Nullable
    private Boolean tallTree;

    private BlockAct(@Nonnull On on, @Nonnull String blockId, @Nullable BooleanSupplier placedRead,
            @Nullable BooleanSupplier tallTreeRead, @Nullable RecentPlacements.Shape shape) {
        this.on = on;
        this.blockId = blockId;
        this.placedRead = placedRead;
        this.tallTreeRead = tallTreeRead;
        this.shape = shape;
    }

    /**
     * A break of {@code blockId}: {@code placed} and {@code tallTree} answer the two block reads when a condition asks
     * (null: the moment cannot tell).
     */
    @Nonnull
    public static BlockAct breaking(@Nonnull String blockId, @Nullable BooleanSupplier placed,
            @Nullable BooleanSupplier tallTree) {
        return new BlockAct(On.BREAK, blockId, placed, tallTree, null);
    }

    /** A hand harvest of {@code itemId}. */
    @Nonnull
    public static BlockAct harvesting(@Nonnull String itemId) {
        return new BlockAct(On.HARVEST, itemId, null, null, null);
    }

    /** A placement of {@code blockId} in {@code shape} (null: the moment cannot tell). */
    @Nonnull
    public static BlockAct placing(@Nonnull String blockId, @Nullable RecentPlacements.Shape shape) {
        return new BlockAct(On.PLACE, blockId, null, null, shape);
    }

    @Nonnull
    @Override
    public String kind() {
        return ActCondition.BLOCK;
    }

    /** The moment. */
    @Nonnull
    public On on() {
        return on;
    }

    /** The block's id (a hand harvest's: the item harvested). */
    @Nonnull
    public String blockId() {
        return blockId;
    }

    /** Was the block placed by a player? Read once, when first asked; null when the moment cannot tell. */
    @Nullable
    public Boolean placed() {
        if (placed == null && placedRead != null) {
            placed = read(placedRead);
        }
        return placed;
    }

    /** Is the block a log of a tall tree? Read once, when first asked; null when the moment cannot tell. */
    @Nullable
    public Boolean tallTree() {
        if (tallTree == null && tallTreeRead != null) {
            tallTree = read(tallTreeRead);
        }
        return tallTree;
    }

    /** A placement's shape, or null for any other moment or one that cannot tell. */
    @Nullable
    public RecentPlacements.Shape shape() {
        return shape;
    }

    private static boolean read(@Nonnull BooleanSupplier supplier) {
        try {
            return supplier.getAsBoolean();
        } catch (Throwable t) {
            return false;
        }
    }
}
