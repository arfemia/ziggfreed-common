package com.ziggfreed.common.world.near;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.world.gather.RecentPlacements;
import com.ziggfreed.common.world.placed.PlacedBlockLedger;

/**
 * The one reading of "did this entity place that block" the block conditions share ({@link ZigBlocksNearCondition},
 * {@link ZigRoomCondition}): the placed-block ledger's answer for {@code Own}, or the newest placements' for
 * {@code PlacedWithinSeconds}.
 */
final class Ownership {

    /** Stands for "ownership was asked of an entity that owns nothing": nothing counts. */
    static final BlockScan.Cells NOBODY = (x, y, z) -> false;

    private Ownership() {
    }

    /**
     * The test a cell must pass to count as the entity's own, or null when neither knob is written (every cell
     * counts), or {@link #NOBODY} when the entity cannot place blocks.
     */
    @Nullable
    static BlockScan.Cells of(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull World world, boolean own, @Nullable Double placedWithinSeconds) {
        boolean recent = placedWithinSeconds != null && placedWithinSeconds > 0.0;
        if (!own && !recent) {
            return null;
        }
        PlayerRef player = accessor.getComponent(ref, PlayerRef.getComponentType());
        UUID placer = player == null ? null : player.getUuid();
        UUID worldId = world.getWorldConfig().getUuid();
        if (placer == null || worldId == null) {
            return NOBODY;
        }
        if (recent) {
            long windowMs = (long) (placedWithinSeconds * 1000.0);
            long nowMs = System.currentTimeMillis();
            return (cx, cy, cz) -> RecentPlacements.placedWithin(placer, worldId, cx, cy, cz, nowMs, windowMs);
        }
        PlacedBlockLedger ledger = PlacedBlockLedger.getInstance();
        return (cx, cy, cz) -> ledger.isPlacedBy(placer, worldId, cx, cy, cz);
    }

    /**
     * {@code own} replaced: a cell counts only when the player who placed it (the entity itself included) passes
     * {@code rule} for {@code param} ({@link RoomBuilders}), so a block nobody of that kind placed never counts;
     * {@code own} null (nothing asked) stays null, and a world with no id reads as {@code own}.
     */
    @Nullable
    static BlockScan.Cells orBuiltBy(@Nullable BlockScan.Cells own, @Nonnull World world,
            @Nonnull RoomBuilders.Rule rule, @Nullable String param) {
        UUID worldId = world.getWorldConfig().getUuid();
        if (own == null || worldId == null) {
            return own;
        }
        PlacedBlockLedger ledger = PlacedBlockLedger.getInstance();
        return (cx, cy, cz) -> {
            UUID placer = ledger.placedBy(worldId, cx, cy, cz);
            return placer != null && rule.counts(placer, param);
        };
    }
}
