package com.ziggfreed.common.world.gather;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.builtin.blockphysics.BlockPhysicsUtil;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.BlockAsk;
import com.ziggfreed.common.world.BlockTurns;
import com.ziggfreed.common.world.ChunkSections;
import com.ziggfreed.common.world.SectionBlockCursor;
import com.ziggfreed.common.world.placed.PlacedBlockLedger;
import com.ziggfreed.common.world.temp.TempBlocks;

/**
 * A gather shape's {@code Regrow}: an Area walk that cut a column down, whose highest block was of the {@code Regrow}
 * families (grass), leaves the column's new top, the block just under the cut, as that same block, so ground cut flat
 * keeps its cover. The write is {@link BlockTurns#turnAt}: the one block turn, which asks the family's one check
 * ({@code BlockAsk}) for the cell before it writes, so a cell the Forgotten Temple or a claim refuses stays as the cut
 * left it. Nothing is added: the block under the cut was already there, and the cut drops what it dropped before.
 *
 * <p>A column is regrown only when it was cut whole, from its highest block down to the new top: the walk took every
 * block of it between, the cell above the highest was no block of the walk's own families (the walk did not stop short
 * of the column's top), and nothing stands in the cut cells now.
 *
 * <p>A plant that stood on the column's highest block (a grass tuft, a flower: {@link TempBlocks#softPlant}, one the
 * world grew, never one a player placed) comes down with the cover: moved, never broken. The old one is taken out with
 * no break (no drop, no break event, so nothing pays for it) and the same block, turned as it stood, is set on the
 * column's new top, after {@code BlockAsk} allows both cells, where the game's own support test ({@link
 * BlockPhysicsUtil#testBlockPhysics}) says it stands and every cell it fills is clear. One that cannot stand there is
 * left out and nothing is given for it. A column the cut did not take whole is left as it is, its plant to the game.
 */
final class ShapeRegrow {

    /** How a moved plant's two writes are made: as quietly as a move, the game's own physics told of each. */
    private static final int MOVE_SETTINGS = SetBlockSettings.NO_SEND_PARTICLES | SetBlockSettings.PERFORM_BLOCK_UPDATE;

    private ShapeRegrow() {
    }

    /**
     * A column the cut may regrow: its cut cells' lowest and highest y, the block that was highest, and the plant that
     * stood on it (null when none the cut may move).
     */
    record Column(int x, int z, int lowY, int topY, @Nonnull String top, @Nullable Plant plant) {
    }

    /** A natural plant standing on a column's highest block: its block and how it was turned. */
    record Plant(int blockId, int rotation) {
    }

    /**
     * The columns {@code cells} cut that were topped by a {@code Regrow} family block, read before anything breaks.
     * {@code origin} is the block the player's own swing already took (empty now), counted with its known id.
     */
    @Nonnull
    static List<Column> plan(@Nonnull GatherShapeAsset shape, @Nonnull GatherShapes.Moment moment,
            @Nonnull List<int[]> cells, @Nonnull SectionBlockCursor cursor) {
        GatherShapeAsset.Shape walk = shape.shape();
        GatherShapeAsset.Regrow regrow = walk == null ? null : walk.regrow();
        if (regrow == null || walk.walk() != GatherShapeAsset.Walk.AREA || walk.families().length == 0
                || regrow.families().length == 0 || !GatherShapes.passes(regrow.liveRequires(), moment.context())) {
            return List.of();
        }
        Map<Long, int[]> bounds = new HashMap<>();
        Map<Long, String> highest = new HashMap<>();
        Map<Long, Integer> counts = new HashMap<>();
        Vector3i origin = moment.pos();
        boolean originEmpty = cursor.blockId(origin.x, origin.y, origin.z) == BlockType.EMPTY_ID;
        List<int[]> all = new ArrayList<>(cells);
        if (originEmpty) {
            all.add(new int[] {origin.x, origin.y, origin.z});
        }
        for (int[] cell : all) {
            long key = (((long) cell[0]) << 32) ^ (cell[2] & 0xffffffffL);
            int[] low = bounds.get(key);
            String id = cell[0] == origin.x && cell[1] == origin.y && cell[2] == origin.z && originEmpty
                    ? moment.blockId() : idAt(cursor, cell[0], cell[1], cell[2]);
            if (low == null) {
                bounds.put(key, new int[] {cell[0], cell[2], cell[1], cell[1]});
                highest.put(key, id == null ? "" : id);
            } else {
                low[2] = Math.min(low[2], cell[1]);
                if (cell[1] > low[3]) {
                    low[3] = cell[1];
                    highest.put(key, id == null ? "" : id);
                }
            }
            counts.merge(key, 1, Integer::sum);
        }
        List<Column> out = new ArrayList<>();
        for (Map.Entry<Long, int[]> entry : bounds.entrySet()) {
            int[] b = entry.getValue();
            String top = highest.get(entry.getKey());
            if (top == null || top.isEmpty() || counts.get(entry.getKey()) != b[3] - b[2] + 1
                    || !BlockFamilyConfig.getInstance().holdsAny(regrow.families(), top)) {
                continue;
            }
            int above = cursor.blockId(b[0], b[3] + 1, b[1]);
            if (above != BlockType.EMPTY_ID && GatherShapes.inFamilies(above, walk.families())) {
                continue;
            }
            out.add(new Column(b[0], b[1], b[2], b[3], top, plantAt(moment, above, b[0], b[3] + 1, b[1])));
        }
        return out;
    }

    /** Regrow each planned column whose cut landed: its new top becomes the block that topped it. World thread. */
    static void apply(@Nonnull GatherShapeAsset shape, @Nonnull GatherShapes.Moment moment,
            @Nonnull List<Column> columns, @Nonnull SectionBlockCursor cursor) {
        World world = moment.world();
        if (world == null || columns.isEmpty() || shape.shape() == null) {
            return;
        }
        String[] families = shape.shape().families();
        for (Column column : columns) {
            try {
                if (!cutWhole(cursor, column)) {
                    continue;
                }
                BlockTurns.turnAt(world, moment.ref(), moment.store(),
                        new Vector3i(column.x(), column.lowY() - 1, column.z()), families, column.top(), false);
                if (column.plant() != null) {
                    movePlant(world, moment.ref(), moment.store(), cursor, column);
                }
            } catch (Throwable t) {
                SafeLog.warn("[gather] a regrown column at (" + column.x() + ", " + column.z() + ") failed: "
                        + t.getMessage());
            }
        }
    }

    /** Is every cell the column's cut took empty now? */
    static boolean cutWhole(@Nonnull SectionBlockCursor cursor, @Nonnull Column column) {
        for (int y = column.lowY(); y <= column.topY(); y++) {
            if (cursor.blockId(column.x(), y, column.z()) != BlockType.EMPTY_ID) {
                return false;
            }
        }
        return true;
    }

    /**
     * The plant at the cell above a column's highest block that the cut may move, or null: a soft plant the world grew
     * (never one the placed-block ledger says a player put there), whose own cell is its origin and whose box stays in
     * its column, at and above that cell.
     */
    @Nullable
    private static Plant plantAt(@Nonnull GatherShapes.Moment moment, int id, int x, int y, int z) {
        World world = moment.world();
        UUID worldId = moment.worldId();
        BlockType type = id == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(id);
        if (world == null || worldId == null || type == null || !TempBlocks.softPlant(type)
                || PlacedBlockLedger.getInstance().wasPlaced(worldId, x, y, z)) {
            return null;
        }
        BlockSection blocks = ChunkSections.component(world.getChunkStore(), x, y, z, BlockSection.getComponentType());
        if (blocks == null || blocks.getFiller(x, y, z) != FillerBlockUtil.NO_FILLER) {
            return null;
        }
        int rotation = blocks.getRotationIndex(x, y, z);
        for (int[] cell : TempBlocks.cellsOf(type.getId(), rotation, x, y, z)) {
            if (cell[0] != x || cell[2] != z || cell[1] < y) {
                return null;
            }
        }
        return new Plant(id, rotation);
    }

    /**
     * Move the column's plant from the cell above its old top down onto its new top: both cells asked of {@code
     * BlockAsk} first, the old plant taken out with no break, then the same block set on the new top where the game's
     * own support test says it stands and its cells are clear. Answers whether it went down. World thread.
     */
    private static boolean movePlant(@Nonnull World world, @Nonnull Ref<EntityStore> ref,
            @Nonnull Store<EntityStore> store, @Nonnull SectionBlockCursor cursor, @Nonnull Column column) {
        Plant plant = column.plant();
        int x = column.x();
        int z = column.z();
        int from = column.topY() + 1;
        int to = column.lowY();
        BlockType type = plant == null ? null : BlockType.getAssetMap().getAsset(plant.blockId());
        if (type == null || cursor.blockId(x, from, z) != plant.blockId()) {
            // Gone since the plan (the game's physics, another hand): nothing to move.
            return false;
        }
        if (BlockAsk.ask(world, ref, store, BlockAsk.Act.BREAK, type, x, from, z, true).refuses()
                || BlockAsk.ask(world, ref, store, BlockAsk.Act.PLACE, type, x, to, z, true).refuses()) {
            return false;
        }
        ChunkStore chunks = world.getChunkStore();
        Ref<ChunkStore> fromSection = ChunkSections.at(chunks, x, from, z);
        Ref<ChunkStore> toSection = ChunkSections.at(chunks, x, to, z);
        if (fromSection == null || toSection == null) {
            return false;
        }
        // Taken out, never broken: a set to air drops nothing and fires no break event, so nothing pays for it.
        BlockOperations.setBlock(chunks, fromSection, x, from, z, BlockType.EMPTY_ID, BlockType.EMPTY,
                0, FillerBlockUtil.NO_FILLER, MOVE_SETTINGS);
        if (cursor.blockId(x, from, z) != BlockType.EMPTY_ID) {
            return false;
        }
        for (int[] cell : TempBlocks.cellsOf(type.getId(), plant.rotation(), x, to, z)) {
            if (cursor.blockId(cell[0], cell[1], cell[2]) != BlockType.EMPTY_ID) {
                // Something fills a cell it would take: it is left out, and nothing is given for it.
                return false;
            }
        }
        if (!stands(chunks, type, plant.rotation(), x, to, z)) {
            // The new top cannot hold it: it is left out, and nothing is given for it.
            return false;
        }
        return BlockOperations.setBlock(chunks, toSection, x, to, z, plant.blockId(), type, plant.rotation(),
                FillerBlockUtil.NO_FILLER, MOVE_SETTINGS);
    }

    /** Would the block, turned so, stand at the cell: the game's own support test over the world as it is now. */
    private static boolean stands(@Nonnull ChunkStore chunks, @Nonnull BlockType type, int rotation, int x, int y,
            int z) {
        int result = BlockPhysicsUtil.testBlockPhysics(new Ground(chunks), x, y, z, type, rotation,
                FillerBlockUtil.NO_FILLER);
        return result != BlockPhysicsUtil.DOESNT_SATISFY && result != BlockPhysicsUtil.WAITING_CHUNK;
    }

    /**
     * The world as the game's support test reads it (its own reader's reads, section by section), for a block not yet
     * set: a cell its box will fill takes the block's own turn.
     */
    private record Ground(@Nonnull ChunkStore chunks) implements BlockPhysicsUtil.SupportReader {

        @Override
        public boolean isPositionAvailable(int x, int y, int z) {
            return blocks(x, y, z) != null && fluids(x, y, z) != null;
        }

        @Nullable
        @Override
        public BlockPhysicsUtil.SupportBlock getBlock(int x, int y, int z) {
            BlockSection blocks = blocks(x, y, z);
            FluidSection fluids = fluids(x, y, z);
            if (blocks == null || fluids == null) {
                return null;
            }
            int fluidId = fluids.getFluidId(x, y, z);
            Fluid fluid = Fluid.getAssetMap().getAsset(fluidId);
            if (fluid == null) {
                return null;
            }
            return new BlockPhysicsUtil.SupportBlock(blocks.get(x, y, z), blocks.getRotationIndex(x, y, z),
                    blocks.getFiller(x, y, z), fluidId, fluid);
        }

        @Override
        public int getSupportValue(int x, int y, int z) {
            BlockPhysics physics = ChunkSections.component(chunks, x, y, z, BlockPhysics.getComponentType());
            return physics == null ? 0 : physics.get(x, y, z);
        }

        @Override
        public int getProtrudingFillerRotation(int x, int y, int z, int fallbackRotation) {
            return fallbackRotation;
        }

        @Nullable
        private BlockSection blocks(int x, int y, int z) {
            return ChunkSections.component(chunks, x, y, z, BlockSection.getComponentType());
        }

        @Nullable
        private FluidSection fluids(int x, int y, int z) {
            return ChunkSections.component(chunks, x, y, z, FluidSection.getComponentType());
        }
    }

    @Nullable
    private static String idAt(@Nonnull SectionBlockCursor cursor, int x, int y, int z) {
        int id = cursor.blockId(x, y, z);
        BlockType type = id == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(id);
        return type == null ? null : type.getId();
    }
}
