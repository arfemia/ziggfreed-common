package com.ziggfreed.common.world;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.DrawType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.gather.BlockFamilyConfig;
import com.ziggfreed.common.world.placed.PlacedBlockLedger;

/**
 * One block of a family turned into another for good, for a player: the natural full block nearest a point, within a
 * radius, becomes {@code to} and stays that. It is a change a player's talent makes, so every candidate asks
 * {@link BlockAsk} first (the instance, the world's rules for the block put down and the block taken away, then a
 * claim), and a cell any of them refuses is passed over; only a natural block (never one a player placed, by the
 * placed-block ledger) and only a full solid cube is taken, never a chest, a door, a plant or a slab. The turned block
 * is recorded in the ledger as the player's own placement, so its break pays no progress or loot (the ledger's guard),
 * and it breaks and drops as any block of its kind does.
 *
 * <p>Two steps so a caller can refuse before it spends: {@link #find} reads and asks with no side effect, {@link #turn}
 * writes the cell {@link #find} chose. World thread; {@link #turn} outside any system's tick.
 */
@Internal
public final class BlockTurns {

    /** The most candidate cells {@link #find} asks the claim question of, nearest first, so a wall of claims costs a few asks. */
    static final int ASK_LIMIT = 8;

    /** The answer of {@link #find}: the cell chosen, or why none was. */
    public record Found(@Nullable Vector3i cell, @Nonnull BlockAsk.Refusal refusal) {

        /** Was a cell chosen? */
        public boolean found() {
            return cell != null;
        }
    }

    private BlockTurns() {
    }

    /**
     * The nearest cell within {@code radius} blocks of {@code centre} (never the centre itself) that holds a natural
     * full block of one of {@code families} and that {@link BlockAsk} lets {@code player} change into {@code to}.
     * {@link Found#cell} is null when none does: {@link Found#refusal} then is the first refusal met, or
     * {@link BlockAsk.Refusal#NONE} when no such block stands there at all. Nothing is written.
     */
    @Nonnull
    public static Found find(@Nullable World world, @Nonnull Ref<EntityStore> player,
            @Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Vector3i centre, @Nonnull String[] families,
            @Nonnull String to, int radius, boolean allowInInstance) {
        int toIndex = BlockType.getAssetMap().getIndex(to);
        BlockType toType = toIndex == Integer.MIN_VALUE ? null : BlockType.getAssetMap().getAsset(toIndex);
        if (world == null || toType == null || radius <= 0 || families.length == 0) {
            return new Found(null, BlockAsk.Refusal.NONE);
        }
        BlockAsk.Refusal first = BlockAsk.Refusal.NONE;
        try {
            SectionBlockCursor cursor = SectionBlockCursor.of(world);
            UUID worldId = world.getWorldConfig().getUuid();
            PlacedBlockLedger ledger = PlacedBlockLedger.getInstance();
            BlockFamilyConfig config = BlockFamilyConfig.getInstance();
            List<Vector3i> cells = new ArrayList<>();
            for (Vector3i cell : within(centre, radius)) {
                int id = cursor.blockId(cell.x, cell.y, cell.z);
                if (id == BlockType.EMPTY_ID || id == toIndex) {
                    continue;
                }
                BlockType held = BlockType.getAssetMap().getAsset(id);
                if (held != null && fullBlock(held) && config.holdsAny(families, held.getId())
                        && !ledger.wasPlaced(worldId, cell.x, cell.y, cell.z)) {
                    cells.add(cell);
                }
            }
            int asked = 0;
            for (Vector3i cell : cells) {
                if (asked++ >= ASK_LIMIT) {
                    break;
                }
                BlockType held = BlockType.getAssetMap().getAsset(cursor.blockId(cell.x, cell.y, cell.z));
                BlockAsk.Refusal refusal = refusalFor(world, player, entities, toType, held, cell, allowInInstance);
                if (!refusal.refuses()) {
                    return new Found(cell, BlockAsk.Refusal.NONE);
                }
                if (!first.refuses()) {
                    first = refusal;
                }
            }
        } catch (Throwable t) {
            SafeLog.warn("[turn] a block turn could not be read: " + t.getMessage());
        }
        return new Found(null, first);
    }

    /**
     * Turn the cell {@link #find} chose into {@code to}, for {@code player}, when it still holds a natural full block of
     * {@code families}; record it as their placement. False when the cell changed since, or the engine refused the write.
     * World thread, outside any system's tick.
     */
    public static boolean turn(@Nullable World world, @Nonnull Ref<EntityStore> player,
            @Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Vector3i cell, @Nonnull String[] families,
            @Nonnull String to) {
        if (world == null || !player.isValid()) {
            return false;
        }
        try {
            int id = SectionBlockCursor.of(world).blockId(cell.x, cell.y, cell.z);
            BlockType held = id == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(id);
            UUID worldId = world.getWorldConfig().getUuid();
            PlacedBlockLedger ledger = PlacedBlockLedger.getInstance();
            if (held == null || !fullBlock(held) || !BlockFamilyConfig.getInstance().holdsAny(families, held.getId())
                    || ledger.wasPlaced(worldId, cell.x, cell.y, cell.z)) {
                return false;
            }
            if (!BlockOps.setBlock(world.getChunkStore(), cell.x, cell.y, cell.z, to)) {
                return false;
            }
            UUIDComponent who = entities.getComponent(player, UUIDComponent.getComponentType());
            if (who != null) {
                ledger.trackPlacement(who.getUuid(), worldId, cell.x, cell.y, cell.z);
            }
            return true;
        } catch (Throwable t) {
            SafeLog.warn("[turn] a block turn at (" + cell.x + ", " + cell.y + ", " + cell.z + ") failed: "
                    + t.getMessage());
            return false;
        }
    }

    /** The one check for turning the {@code held} block at the cell into {@code toType}: the new block, then the old. */
    @Nonnull
    private static BlockAsk.Refusal refusalFor(@Nonnull World world, @Nonnull Ref<EntityStore> player,
            @Nonnull ComponentAccessor<EntityStore> entities, @Nonnull BlockType toType, @Nullable BlockType held,
            @Nonnull Vector3i cell, boolean allowInInstance) {
        BlockAsk.Refusal refusal = BlockAsk.ask(world, player, entities, BlockAsk.Act.PLACE, toType, cell.x, cell.y,
                cell.z, allowInInstance);
        if (!refusal.refuses()) {
            refusal = BlockAsk.world(world, null, BlockAsk.Act.BREAK, held, cell.x, cell.y, cell.z, allowInInstance);
        }
        return refusal;
    }

    /**
     * Turn one named cell into {@code to} for {@code player}: when it holds a natural full block of one of
     * {@code families} (not already {@code to}, never one a player placed) and {@link BlockAsk} lets the player change
     * it, as {@link #find} asks for each candidate. A cell the check refuses, or that holds something else, is left
     * as it is: false, with nothing written and nothing said. World thread, outside any system's tick.
     */
    public static boolean turnAt(@Nullable World world, @Nonnull Ref<EntityStore> player,
            @Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Vector3i cell, @Nonnull String[] families,
            @Nonnull String to, boolean allowInInstance) {
        int toIndex = BlockType.getAssetMap().getIndex(to);
        BlockType toType = toIndex == Integer.MIN_VALUE ? null : BlockType.getAssetMap().getAsset(toIndex);
        if (world == null || toType == null || families.length == 0 || !player.isValid()) {
            return false;
        }
        try {
            int id = SectionBlockCursor.of(world).blockId(cell.x, cell.y, cell.z);
            BlockType held = id == BlockType.EMPTY_ID || id == toIndex ? null : BlockType.getAssetMap().getAsset(id);
            if (held == null || !fullBlock(held) || !BlockFamilyConfig.getInstance().holdsAny(families, held.getId())
                    || PlacedBlockLedger.getInstance().wasPlaced(world.getWorldConfig().getUuid(), cell.x, cell.y,
                            cell.z)
                    || refusalFor(world, player, entities, toType, held, cell, allowInInstance).refuses()) {
                return false;
            }
            return turn(world, player, entities, cell, families, to);
        } catch (Throwable t) {
            SafeLog.warn("[turn] a block turn at (" + cell.x + ", " + cell.y + ", " + cell.z + ") could not be read: "
                    + t.getMessage());
            return false;
        }
    }

    /** Every cell within {@code radius} blocks of {@code centre} but the centre, nearest first. Pure. */
    @Nonnull
    static List<Vector3i> within(@Nonnull Vector3i centre, int radius) {
        List<Vector3i> out = new ArrayList<>();
        int limit = radius * radius;
        for (int dx = -radius; dx <= radius; dx++) {
            for (int dy = -radius; dy <= radius; dy++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    int d = dx * dx + dy * dy + dz * dz;
                    if (d > 0 && d <= limit) {
                        out.add(new Vector3i(centre.x + dx, centre.y + dy, centre.z + dz));
                    }
                }
            }
        }
        out.sort(Comparator.comparingInt(c -> {
            int dx = c.x - centre.x;
            int dy = c.y - centre.y;
            int dz = c.z - centre.z;
            return dx * dx + dy * dy + dz * dz;
        }));
        return out;
    }

    /** Is the block a full solid cube (never a chest, a door, a plant or a slab)? */
    private static boolean fullBlock(@Nonnull BlockType type) {
        DrawType draw = type.getDrawType();
        return type.getMaterial() == BlockMaterial.Solid && (draw == DrawType.Cube || draw == DrawType.CubeWithModel);
    }
}
