package com.ziggfreed.common.world.growth;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.BlockRotation;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RequiredBlockFaceSupport;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.BlockPlaceUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.inventory.InventoryUtil;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.BlockAsk;
import com.ziggfreed.common.world.BuildPermission;
import com.ziggfreed.common.world.ChunkSections;
import com.ziggfreed.common.world.SectionBlockCursor;

/**
 * Plant a seed or sapling for a player in free soil at or near a cell, as the player would plant it by hand: the
 * engine's own place path ({@code BlockPlaceUtils.placeBlock}) with the seed in hand, so the native place event fires
 * (a claim mod or a world rule that cancels it refuses the planting) and the library's own recorder records it as the
 * player's placement in the placed-block ledger; {@link BuildPermission} is asked first, and nothing in hand is used up
 * unless the planting takes the seed from the player's bag ({@code fromBag}: one taken, given back if the planting
 * failed).
 *
 * <p>A spot is free soil when its cell is empty and the block below holds what the planted block's own native support
 * rule asks of the face beneath it (its {@code Support.Down}: a tag such as {@code Type=Soil}, a block, else any solid
 * block). Spots are tried nearest first: the column at the cell, then every column within {@code radius} blocks, each
 * read from the cell's height down to the first block it meets (a sapling falling from a leaf lands on the ground below),
 * at most {@value #DROP} blocks down.
 *
 * <p>World thread, outside any system's tick (a world task).
 */
final class Planting {

    /** How far below the cell a column is read for the ground. */
    static final int DROP = 24;

    private Planting() {
    }

    /**
     * Plant {@code seed} for {@code player} in the nearest free soil at or within {@code radius} blocks of the cell;
     * the spot planted, or null when none was free or every attempt was refused.
     */
    @Nullable
    static Vector3i plant(@Nonnull World world, @Nonnull Ref<EntityStore> player, @Nonnull PlantSeeds.Seed seed,
            int x, int y, int z, int radius, boolean fromBag) {
        return plantScattered(world, player, seed, x, y, z, radius, fromBag, false);
    }

    /** {@link #plant}, trying the columns in a random order when {@code scatter}, so several plantings spread out. */
    @Nullable
    static Vector3i plantScattered(@Nonnull World world, @Nonnull Ref<EntityStore> player,
            @Nonnull PlantSeeds.Seed seed, int x, int y, int z, int radius, boolean fromBag, boolean scatter) {
        BlockType planted = BlockType.getAssetMap().getAsset(seed.blockKey());
        if (planted == null || !player.isValid()) {
            return null;
        }
        Store<EntityStore> entities = player.getStore();
        if (fromBag && InventoryUtil.take(entities, player, seed.itemId(), 1) < 1) {
            return null;
        }
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        List<int[]> columns = columns(Math.max(0, radius));
        if (scatter) {
            Collections.shuffle(columns, ThreadLocalRandom.current());
        }
        for (int[] column : columns) {
            Vector3i spot = groundAt(cursor, x + column[0], y, z + column[1]);
            if (spot == null || !holds(planted, cursor.blockId(spot.x, spot.y - 1, spot.z))) {
                continue;
            }
            if (place(world, player, entities, seed, planted, spot)) {
                return spot;
            }
        }
        if (fromBag) {
            InventoryUtil.give(entities, player, seed.itemId(), 1);
        }
        return null;
    }

    /** Every column offset within {@code radius} blocks, nearest first, the cell's own first. Pure. */
    @Nonnull
    static List<int[]> columns(int radius) {
        List<int[]> out = new ArrayList<>();
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dz = -radius; dz <= radius; dz++) {
                if (dx * dx + dz * dz <= radius * radius) {
                    out.add(new int[] {dx, dz});
                }
            }
        }
        out.sort(Comparator.comparingInt((int[] c) -> c[0] * c[0] + c[1] * c[1])
                .thenComparingInt(c -> c[0]).thenComparingInt(c -> c[1]));
        return out;
    }

    /** The first empty cell above ground in the column, read from {@code fromY} down; null when none is in reach. */
    @Nullable
    private static Vector3i groundAt(@Nonnull SectionBlockCursor cursor, int x, int fromY, int z) {
        boolean open = false;
        for (int y = fromY + 1; y >= fromY - DROP; y--) {
            boolean empty = cursor.blockId(x, y, z) == BlockType.EMPTY_ID;
            if (empty) {
                open = true;
                continue;
            }
            return open ? new Vector3i(x, y + 1, z) : null;
        }
        return null;
    }

    /** Whether the block below a spot holds what {@code planted}'s own support rule asks of the face beneath it. */
    static boolean holds(@Nonnull BlockType planted, int belowIndex) {
        if (belowIndex == BlockType.EMPTY_ID) {
            return false;
        }
        Map<BlockFace, RequiredBlockFaceSupport[]> support = planted.getSupport(0);
        RequiredBlockFaceSupport[] down = support == null ? null : support.get(BlockFace.DOWN);
        if (down == null || down.length == 0) {
            return true;
        }
        BlockType below = BlockType.getAssetMap().getAsset(belowIndex);
        for (RequiredBlockFaceSupport rule : down) {
            if (rule == null || rule.getFluidId() != null) {
                continue;
            }
            if (rule.getBlockTypeId() != null) {
                if (below != null && rule.getBlockTypeId().equalsIgnoreCase(below.getId())) {
                    return true;
                }
                continue;
            }
            if (rule.getTagId() != null) {
                if (BlockType.getAssetMap().getIndexesForTag(rule.getTagIndex()).contains(belowIndex)) {
                    return true;
                }
                continue;
            }
            return true;
        }
        return false;
    }

    /** Put the seed's block down at the spot as the player, through the engine's own place path. */
    private static boolean place(@Nonnull World world, @Nonnull Ref<EntityStore> player,
            @Nonnull Store<EntityStore> entities, @Nonnull PlantSeeds.Seed seed, @Nonnull BlockType planted,
            @Nonnull Vector3i spot) {
        try {
            Player body = entities.getComponent(player, Player.getComponentType());
            GameMode mode = body == null ? null : body.getGameMode();
            // The family's one check's world half (BlockAsk; the Forgotten Temple's config forbids building): the
            // engine's own place event, fired below, is the claim question.
            if (BlockAsk.world(world, mode, BlockAsk.Act.PLACE, planted, spot.x, spot.y, spot.z, true).refuses()) {
                return false;
            }
            ChunkStore chunks = world.getChunkStore();
            Ref<ChunkStore> section = ChunkSections.at(chunks, spot.x, spot.y, spot.z);
            InventoryComponent.Hotbar hotbar = entities.getComponent(player, InventoryComponent.Hotbar.getComponentType());
            ItemContainer container = hotbar != null ? hotbar.getInventory() : null;
            if (section == null || !section.isValid() || container == null) {
                return false;
            }
            int typeIndex = BlockType.getAssetMap().getIndex(planted.getId());
            boolean placed = BlockPlaceUtils.placeBlock(player, new ItemStack(seed.itemId(), 1), seed.blockKey(),
                    container, new Vector3i(0, 1, 0), new Vector3i(spot.x, spot.y, spot.z), new BlockRotation(),
                    (byte) 0, false, section, chunks.getStore(), entities, false, false, false);
            return placed && SectionBlockCursor.of(world).blockId(spot.x, spot.y, spot.z) != BlockType.EMPTY_ID
                    && typeIndex != Integer.MIN_VALUE;
        } catch (Throwable t) {
            SafeLog.fine("[growth] a planting at (" + spot.x + ", " + spot.y + ", " + spot.z + ") failed: "
                    + t.getMessage());
            return false;
        }
    }
}
