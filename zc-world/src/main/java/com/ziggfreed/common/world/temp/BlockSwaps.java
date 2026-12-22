package com.ziggfreed.common.world.temp;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.spatial.SpatialResource;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.DrawType;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.EntityModule;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.ChunkSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.BlockAsk;
import com.ziggfreed.common.world.BlockOps;
import com.ziggfreed.common.world.BreakPermission;
import com.ziggfreed.common.world.BuildPermission;
import com.ziggfreed.common.world.ChunkSections;
import com.ziggfreed.common.world.SectionBlockCursor;
import com.ziggfreed.common.world.gather.BlockFamilyConfig;
import com.ziggfreed.common.world.placed.PlacedBlockLedger;
import com.ziggfreed.common.world.record.BlockRecordSection;

/**
 * Temporary block swaps: what a cell holds (a fluid, or a full block of a family) traded for another block, or for
 * air, for a while, then put back as it was, dropping nothing. The record is the temporary blocks' own
 * ({@link TempBlock}, one store with {@link TempBlocks}), saved with the chunk and swept by {@link TempBlockSystem}, so
 * a swap comes back across a restart too.
 *
 * <p><b>Asked like a player's own placement</b>, through the family's one check ({@link BlockAsk}). A cell is swapped
 * for a player only where the world and its environment let them build ({@link BuildPermission}; the Forgotten
 * Temple's config forbids it), and, for a cell whose block it takes away, break that block ({@link BreakPermission});
 * never in an instance unless the caller allows it; and only once the native place event fired for the cell as the
 * player went uncancelled ({@link BlockAsk#claimRefuses}), so a claim mod or a world rule refusing a placement there
 * refuses the swap. A cell a creature or a player stands in never takes a block.
 *
 * <p><b>It gives nothing back.</b> A block put in is marked in the placed-block ledger as a placement and as spared, as
 * a temporary block is, so breaking it pays nothing and drops nothing; a block taken away is removed bare. The fluid a
 * cell held is cleared the moment the block goes in (the engine would clear a fluid inside a full block on its next
 * tick anyway) and the cells around it woken, the engine's own after a fluid edit.
 *
 * <p><b>It comes back.</b> When its time is up the cell takes its old block (and rotation) and its old fluid (and
 * level) again, the fluid ticking as a bucket's does, while the cell still holds the swap's block, or holds nothing
 * (the swap's block was broken: what the cell held still comes back); a cell anything else stands in now is left alone
 * and its record forgotten. It never comes back while a creature or a player stands in the cell or right on top of it,
 * so a passage never closes on anyone and a floor never melts from under them: it waits, read again each sweep. A cell
 * swapped again by a swap putting in the same block has its time topped up.
 *
 * <p><b>World-thread only, outside any system's tick</b> (the place event and the writes): a caller inside an
 * interaction or a system defers onto {@code world.execute}.
 */
@Internal
public final class BlockSwaps {

    /** How far from a cell's middle, on the level, a body's feet may stand and still be in or on the cell. */
    static final double BODY_REACH = 0.8;

    /** How far below a cell a body's feet may stand and still reach into it (a two-block-tall body). */
    static final double BODY_HEIGHT = 1.9;

    /** How far above a cell's floor a body's feet may stand and still be standing on it. */
    static final double STANDING_ON = 1.5;

    private BlockSwaps() {
    }

    /**
     * Swap every cell {@code swap} reaches around {@code centre} for {@code placer}, for {@code lifeMs}, nearest first,
     * at most its {@code Max} changed (a cell whose time was topped up counts). Answers how many cells were swapped or
     * topped up. World-thread only, outside any system's tick.
     */
    public static int around(@Nullable World world, @Nonnull Ref<EntityStore> placer,
            @Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Vector3d centre, @Nonnull BlockSwap swap,
            long lifeMs, boolean allowInInstance) {
        if (world == null || !swap.takesAnything() || swap.max() <= 0) {
            return 0;
        }
        if (!allowInInstance && TempBlocks.isInstance(world)) {
            return 0;
        }
        int changed = 0;
        for (Vector3i cell : swap.cells(centre)) {
            TempBlocks.Outcome outcome = swap(world, placer, entities, cell.x, cell.y, cell.z, swap, lifeMs,
                    allowInInstance);
            if (outcome == TempBlocks.Outcome.PLACED || outcome == TempBlocks.Outcome.EXTENDED) {
                changed++;
                if (changed >= swap.max()) {
                    break;
                }
            }
        }
        return changed;
    }

    /**
     * Swap the one cell for {@code placer}, for {@code lifeMs}: see the class javadoc for what is asked first. A cell
     * this same swap's block already stands in by an earlier swap has its time topped up ({@code EXTENDED}).
     */
    @Nonnull
    public static TempBlocks.Outcome swap(@Nullable World world, @Nonnull Ref<EntityStore> placer,
            @Nonnull ComponentAccessor<EntityStore> entities, int x, int y, int z, @Nonnull BlockSwap swap,
            long lifeMs, boolean allowInInstance) {
        BlockRecordSection.Handle<TempBlock> h = TempBlocks.handle();
        if (world == null || h == null || !h.isRegistered() || !placer.isValid()) {
            return TempBlocks.Outcome.FAILED;
        }
        try {
            if (!allowInInstance && TempBlocks.isInstance(world)) {
                return TempBlocks.Outcome.INSTANCE;
            }
            String toKey = swap.to();
            int toIndex = BlockType.getAssetMap().getIndex(toKey);
            BlockType toType = toIndex == Integer.MIN_VALUE ? null : BlockType.getAssetMap().getAsset(toIndex);
            if (toType == null) {
                return TempBlocks.Outcome.FAILED;
            }
            ChunkStore chunks = world.getChunkStore();
            Ref<ChunkStore> section = ChunkSections.at(chunks, x, y, z);
            if (section == null || !section.isValid()) {
                return TempBlocks.Outcome.UNLOADED;
            }
            Store<ChunkStore> chunkStore = chunks.getStore();
            long now = System.currentTimeMillis();
            TempBlock existing = h.get(chunkStore, section, x, y, z);
            if (existing != null) {
                if (existing.isSwap() && toKey.equalsIgnoreCase(String.valueOf(existing.getBlock()))
                        && standing(world, existing, x, y, z) != Standing.TAKEN) {
                    if (existing.extendTo(now + Math.max(0L, lifeMs))) {
                        h.markDirty(chunkStore, section);
                    }
                    return TempBlocks.Outcome.EXTENDED;
                }
                return TempBlocks.Outcome.NOT_MATCHED;
            }
            BlockSection blocks = chunkStore.getComponent(section, BlockSection.getComponentType());
            FluidSection fluids = chunkStore.getComponent(section, FluidSection.getComponentType());
            if (blocks == null) {
                return TempBlocks.Outcome.UNLOADED;
            }
            int blockId = blocks.get(x, y, z);
            if (blockId == toIndex) {
                return TempBlocks.Outcome.NOT_MATCHED;
            }
            int fluidId = fluids != null ? fluids.getFluidId(x, y, z) : Fluid.EMPTY_ID;
            String fluidKey = fluidKey(fluidId);
            int fluidLevel = fluids != null && fluidKey != null ? fluids.getFluidLevel(x, y, z) : 0;
            BlockType held = null;
            if (blockId == BlockType.EMPTY_ID) {
                if (!swap.takesFluid(fluidKey)) {
                    return TempBlocks.Outcome.NOT_MATCHED;
                }
            } else {
                held = BlockType.getAssetMap().getAsset(blockId);
                if (held == null || !fullBlock(held) || blocks.getFiller(x, y, z) != FillerBlockUtil.NO_FILLER
                        || !BlockFamilyConfig.getInstance().holdsAny(swap.families(), held.getId())) {
                    return TempBlocks.Outcome.NOT_MATCHED;
                }
            }
            if (swap.surface() && fluidAbove(chunks, x, y, z)) {
                return TempBlocks.Outcome.NOT_MATCHED;
            }
            if (!TempBlocks.supported(SectionBlockCursor.of(world), toType, x, y, z)) {
                // The swap's block names a Support the game would not find met there: it would pop off and drop its item.
                return TempBlocks.Outcome.UNSUPPORTED;
            }
            // The family's one check (BlockAsk): the world's rule for the block put down and for the block taken away,
            // then (once no body stands in the way) the claim question.
            GameMode mode = gameModeOf(entities, placer);
            BlockAsk.Refusal refusal = BlockAsk.world(world, mode, BlockAsk.Act.PLACE, toType, x, y, z,
                    allowInInstance);
            if (!refusal.refuses() && held != null) {
                refusal = BlockAsk.world(world, mode, BlockAsk.Act.BREAK, held, x, y, z, allowInInstance);
            }
            if (refusal.refuses()) {
                return TempBlocks.outcomeOf(refusal);
            }
            if (!swap.opens() && occupied(world.getEntityStore().getStore(), x, y, z, false)) {
                return TempBlocks.Outcome.OCCUPIED;
            }
            if (BlockAsk.claimRefuses(entities, placer, x, y, z, RotationTuple.NONE)) {
                return TempBlocks.Outcome.REFUSED;
            }
            int rotation = held != null ? blocks.getRotationIndex(x, y, z) : RotationTuple.NONE_INDEX;
            if (!BlockOps.setBlock(chunks, x, y, z, toKey, RotationTuple.NONE_INDEX)
                    && SectionBlockCursor.of(world).blockId(x, y, z) != toIndex) {
                return TempBlocks.Outcome.REFUSED;
            }
            TempBlocks.decorateAfterSwap(world, toType, x, y, z);
            if (fluidKey != null && fluids != null && !swap.opens()) {
                fluids.setFluid(x, y, z, Fluid.EMPTY_ID, (byte) 0);
                wake(chunkStore, section, blocks, x, y, z);
            }
            UUID placerId = uuidOf(entities, placer);
            if (!swap.opens()) {
                UUID worldId = world.getWorldConfig().getUuid();
                PlacedBlockLedger ledger = PlacedBlockLedger.getInstance();
                if (placerId != null) {
                    ledger.trackPlacement(placerId, worldId, x, y, z);
                }
                ledger.markSpared(worldId, x, y, z, toType);
            }
            TempBlock record = h.ensureAndGet(chunkStore, section, x, y, z);
            if (record != null) {
                record.setSwap(toKey, now + Math.max(0L, lifeMs), placerId != null ? placerId.toString() : null,
                        x, y, z, held != null ? held.getId() : null, rotation,
                        swap.opens() ? null : fluidKey, fluidLevel);
                h.markDirty(chunkStore, section);
            }
            return TempBlocks.Outcome.PLACED;
        } catch (Throwable t) {
            SafeLog.warn("[temp] a block swap at (" + x + ", " + y + ", " + z + ") could not be made: "
                    + t.getMessage());
            return TempBlocks.Outcome.FAILED;
        }
    }

    /** Where a swap's cell stands now. */
    enum Standing {
        /** The swap's own block still stands there (or, for an opening, the cell is still open). */
        OURS,
        /** The swap's block was broken and the cell holds nothing: what it held still comes back. */
        EMPTIED,
        /** Something else stands there now: the record is forgotten and the cell left alone. */
        TAKEN
    }

    /** Read where a swap's cell stands now. */
    @Nonnull
    static Standing standing(@Nonnull World world, @Nonnull TempBlock record, int x, int y, int z) {
        String block = record.getBlock();
        int typeIndex = block == null ? Integer.MIN_VALUE : BlockType.getAssetMap().getIndex(block);
        BlockType type = typeIndex == Integer.MIN_VALUE ? null : BlockType.getAssetMap().getAsset(typeIndex);
        if (type == null) {
            return Standing.TAKEN;
        }
        int now = SectionBlockCursor.of(world).blockId(x, y, z);
        if (typeIndex == BlockType.EMPTY_ID) {
            return now == BlockType.EMPTY_ID ? Standing.OURS : Standing.TAKEN;
        }
        if (now == typeIndex) {
            UUID worldId = world.getWorldConfig().getUuid();
            return PlacedBlockLedger.getInstance().isSpared(worldId, x, y, z, type) ? Standing.OURS : Standing.TAKEN;
        }
        return now == BlockType.EMPTY_ID ? Standing.EMPTIED : Standing.TAKEN;
    }

    /**
     * The sweep's read of one swap's cell at {@code nowMs} ({@link Long#MAX_VALUE}: now, whatever its time): forgotten
     * when something else stands there, put back when due and nobody stands in or on it. True when the cell was put
     * back. World-thread only, outside any system's tick.
     */
    static boolean visit(@Nonnull World world, @Nonnull BlockRecordSection.Handle<TempBlock> h,
            @Nonnull Store<ChunkStore> chunkStore, @Nonnull Ref<ChunkStore> section, @Nonnull TempBlock record,
            int x, int y, int z, long nowMs) {
        Standing standing = standing(world, record, x, y, z);
        if (standing == Standing.TAKEN) {
            h.remove(chunkStore, section, x, y, z);
            return false;
        }
        if (nowMs != Long.MAX_VALUE && !record.dueAt(nowMs)) {
            return false;
        }
        if (occupied(world.getEntityStore().getStore(), x, y, z, true)) {
            return false;
        }
        ChunkStore chunks = world.getChunkStore();
        String restore = record.getRestore();
        String back = restore != null ? restore : BlockSwap.EMPTY;
        int backIndex = BlockType.getAssetMap().getIndex(back);
        if (backIndex == Integer.MIN_VALUE) {
            back = BlockSwap.EMPTY;
            backIndex = BlockType.EMPTY_ID;
        }
        if (!BlockOps.setBlock(chunks, x, y, z, back, restore != null ? record.getRestoreRotation()
                : RotationTuple.NONE_INDEX) && SectionBlockCursor.of(world).blockId(x, y, z) != backIndex) {
            SafeLog.fine("[temp] a swapped block at (" + x + ", " + y + ", " + z
                    + ") did not come back; the next sweep tries again");
            return false;
        }
        String fluid = record.getRestoreFluid();
        if (fluid != null) {
            int fluidId = Fluid.getAssetMap().getIndex(fluid);
            FluidSection fluids = chunkStore.getComponent(section, FluidSection.getComponentType());
            BlockSection blocks = chunkStore.getComponent(section, BlockSection.getComponentType());
            if (fluidId != Integer.MIN_VALUE && fluidId != Fluid.EMPTY_ID && fluids != null && blocks != null) {
                fluids.setFluid(x, y, z, fluidId, (byte) Math.max(1, record.getRestoreFluidLevel()));
                wake(chunkStore, section, blocks, x, y, z);
            }
        }
        h.remove(chunkStore, section, x, y, z);
        String block = record.getBlock();
        if (block != null && !BlockSwap.EMPTY.equalsIgnoreCase(block)) {
            UUID worldId = world.getWorldConfig().getUuid();
            PlacedBlockLedger ledger = PlacedBlockLedger.getInstance();
            ledger.clearSpared(worldId, x, y, z);
            String placer = record.getPlacer();
            ledger.consumePlacement(placer != null ? UUID.fromString(placer) : new UUID(0L, 0L), worldId, x, y, z);
        }
        return true;
    }

    /**
     * Does a creature or a player stand in the cell (its body reaching into it), or, with {@code orOnTop}, right on
     * top of it? Read off the engine's own spatial lists of players and creatures.
     */
    static boolean occupied(@Nonnull ComponentAccessor<EntityStore> entities, int x, int y, int z, boolean orOnTop) {
        Vector3d middle = new Vector3d(x + 0.5, y + 0.5, z + 0.5);
        List<Ref<EntityStore>> found = new ArrayList<>();
        try {
            collect(entities.getResource(EntityModule.get().getPlayerSpatialResourceType()), middle, found);
            collect(entities.getResource(NPCPlugin.get().getNpcSpatialResource()), middle, found);
        } catch (Throwable t) {
            SafeLog.fine("[temp] who stands near a swapped block could not be read: " + t.getMessage());
            return false;
        }
        double top = orOnTop ? y + STANDING_ON : y + 1.0;
        for (Ref<EntityStore> ref : found) {
            if (ref == null || !ref.isValid()) {
                continue;
            }
            TransformComponent transform = entities.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null) {
                continue;
            }
            Vector3d feet = transform.getPosition();
            if (Math.abs(feet.x - middle.x) < BODY_REACH && Math.abs(feet.z - middle.z) < BODY_REACH
                    && feet.y > y - BODY_HEIGHT && feet.y < top) {
                return true;
            }
        }
        return false;
    }

    private static void collect(@Nullable SpatialResource<Ref<EntityStore>, EntityStore> tree,
            @Nonnull Vector3d middle, @Nonnull List<Ref<EntityStore>> into) {
        if (tree != null) {
            tree.getSpatialStructure().collect(middle, BODY_HEIGHT + 1.0, into);
        }
    }

    /** Wake the cells around one whose fluid changed, so the fluid flows or recedes: the engine's own after an edit. */
    private static void wake(@Nonnull Store<ChunkStore> chunkStore, @Nonnull Ref<ChunkStore> section,
            @Nonnull BlockSection blocks, int x, int y, int z) {
        ChunkSection chunkSection = chunkStore.getComponent(section, ChunkSection.getComponentType());
        if (chunkSection != null) {
            BlockOperations.updateBlockArea(chunkStore.getExternalData(), chunkSection, blocks, x, y, z);
        } else {
            blocks.setTicking(x, y, z, true);
        }
    }

    /** Does the cell above hold a fluid? False when it cannot be read. */
    private static boolean fluidAbove(@Nonnull ChunkStore chunks, int x, int y, int z) {
        FluidSection above = ChunkSections.component(chunks, x, y + 1, z, FluidSection.getComponentType());
        return above != null && above.getFluidId(x, y + 1, z) != Fluid.EMPTY_ID;
    }

    /** Is the block a full solid cube (never a chest, a door, a plant or a slab)? */
    static boolean fullBlock(@Nonnull BlockType type) {
        DrawType draw = type.getDrawType();
        return type.getMaterial() == BlockMaterial.Solid && (draw == DrawType.Cube || draw == DrawType.CubeWithModel);
    }

    @Nullable
    private static String fluidKey(int fluidId) {
        if (fluidId == Fluid.EMPTY_ID) {
            return null;
        }
        Fluid fluid = Fluid.getAssetMap().getAsset(fluidId);
        return fluid != null ? fluid.getId() : null;
    }

    @Nullable
    private static GameMode gameModeOf(@Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Ref<EntityStore> ref) {
        try {
            Player player = entities.getComponent(ref, Player.getComponentType());
            return player != null ? player.getGameMode() : null;
        } catch (Throwable t) {
            return null;
        }
    }

    @Nullable
    private static UUID uuidOf(@Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Ref<EntityStore> ref) {
        try {
            UUIDComponent id = entities.getComponent(ref, UUIDComponent.getComponentType());
            return id != null ? id.getUuid() : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
