package com.ziggfreed.common.world.growth;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.block.BlockEntity;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.ziggfreed.common.interaction.type.InteractionCtx;
import com.ziggfreed.common.interaction.type.InteractionOutcome;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.BlockAsk;

/**
 * Fertilizer that covers more than one block: after the game's own {@code FertilizeSoil} step has fertilized the block
 * the fertilizer was used on, every other tilled block in the square the user's {@link FertilizerReachAsset} rules give
 * them ({@link FertilizerReachConfig#acrossFor}), centred on that block, is fertilized the game's own way: its tilled
 * soil marked fertilized and set ticking with the cell above, so the soil takes the game's fertilized look and growth
 * and keeps them as the game's does. Each cell is found as the game's watering can finds one (tilled soil at the
 * target's height, else the soil under it), and each asks {@code BlockAsk} before it changes (never in the Forgotten
 * Temple, never on a claim the user may not build in). A block already fertilized is left as it is.
 *
 * <pre>{@code
 * { "Type": "FertilizeSoil", "Next": { "Type": "ZigFertilize", "Next": { "Type": "ModifyInventory", ... } } }
 * }</pre>
 *
 * <p>It always resolves Finished, so the chain's next step spends the one use the game spends, however many blocks it
 * covered: a user who meets no rule fertilizes the one block, as the game does. The library's copy of the game's
 * {@code Fertilizer_Use} runs it.
 */
public final class ZigFertilizeInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigFertilize";

    /** Lazy holder: an eager codec would class-init {@code Interaction}, which throws outside a live server. */
    private static final class Holder {
        static final BuilderCodec<ZigFertilizeInteraction> CODEC = BuilderCodec.builder(
                ZigFertilizeInteraction.class, ZigFertilizeInteraction::new, SimpleInstantInteraction.CODEC).build();
    }

    /** The codec, built on first call. Only registration invokes this. */
    @Nonnull
    public static BuilderCodec<ZigFertilizeInteraction> getCODEC() {
        return Holder.CODEC;
    }

    @Nonnull
    @Override
    public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }

    @Override
    protected void simulateFirstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        // Server tick only.
    }

    @Override
    protected void firstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        try {
            Ref<EntityStore> user = InteractionCtx.owner(ctx);
            World world = InteractionCtx.world(ctx);
            CommandBuffer<EntityStore> buffer = InteractionCtx.buffer(ctx);
            BlockPosition target = ctx.getTargetBlock();
            if (user != null && world != null && buffer != null && target != null) {
                spread(world, user, buffer, target.x, target.y, target.z);
            }
        } catch (Throwable t) {
            SafeLog.warn("[growth] " + TYPE_NAME + " could not spread the fertilizer", t);
        } finally {
            // The use happened (the game's own step fertilized its block): the chain goes on to spend it.
            InteractionOutcome.finished(ctx);
        }
    }

    /** Fertilize every tilled block of the user's square around the target but the ones already fertilized. */
    private static void spread(@Nonnull World world, @Nonnull Ref<EntityStore> user,
            @Nonnull CommandBuffer<EntityStore> buffer, int x, int y, int z) {
        int across = FertilizerReachConfig.acrossFor(user, world);
        if (across <= 1) {
            return;
        }
        int before = (across - 1) / 2;
        int after = across - 1 - before;
        boolean told = false;
        for (int dx = -before; dx <= after; dx++) {
            for (int dz = -before; dz <= after; dz++) {
                if (dx == 0 && dz == 0) {
                    // The game's own step has done the target.
                    continue;
                }
                BlockAsk.Refusal refusal = fertilize(world, user, buffer, x + dx, y, z + dz);
                if (refusal.refuses() && !told) {
                    BlockAsk.tell(buffer, user, refusal);
                    told = true;
                }
            }
        }
    }

    /**
     * Fertilize the tilled soil at the column: at {@code y}, else under it. Answers the one check's refusal when it
     * refused the cell, else {@link BlockAsk.Refusal#NONE} (fertilized, or nothing to fertilize there).
     */
    @Nonnull
    private static BlockAsk.Refusal fertilize(@Nonnull World world, @Nonnull Ref<EntityStore> user,
            @Nonnull CommandBuffer<EntityStore> buffer, int x, int y, int z) {
        ChunkStore chunks = world.getChunkStore();
        Store<ChunkStore> store = chunks.getStore();
        int soilY = y;
        Ref<ChunkStore> section = chunks.getChunkSectionReferenceAtBlock(x, soilY, z);
        BlockSection blocks = sectionBlocks(store, section);
        if (blocks == null || tilledSoil(blocks, x, soilY, z) == null) {
            soilY = y - 1;
            if (ChunkUtil.chunkCoordinate(soilY) != ChunkUtil.chunkCoordinate(y)) {
                section = chunks.getChunkSectionReferenceAtBlock(x, soilY, z);
                blocks = sectionBlocks(store, section);
            }
        }
        BlockType soil = blocks == null ? null : tilledSoil(blocks, x, soilY, z);
        BlockComponentSection components = soil == null ? null
                : store.getComponent(section, BlockComponentSection.getComponentType());
        if (components == null) {
            return BlockAsk.Refusal.NONE;
        }
        int index = ChunkUtil.indexBlock(x, soilY, z);
        Ref<ChunkStore> entity = components.getBlockReference(index);
        boolean held = entity != null && entity.isValid();
        if (held) {
            TilledSoilBlock tilled = store.getComponent(entity, TilledSoilBlock.getComponentType());
            if (tilled == null || tilled.isFertilized()) {
                // Already fertilized: left as it is, at no cost.
                return BlockAsk.Refusal.NONE;
            }
        }
        BlockAsk.Refusal refusal = BlockAsk.ask(world, user, buffer, BlockAsk.Act.PLACE, soil, x, soilY, z, true);
        if (refusal.refuses()) {
            return refusal;
        }
        if (!held) {
            entity = BlockEntity.ensureBlockEntity(store, section, components, x, soilY, z, soil,
                    blocks.getFiller(index));
        }
        TilledSoilBlock tilled = entity == null || !entity.isValid() ? null
                : store.getComponent(entity, TilledSoilBlock.getComponentType());
        if (tilled == null || tilled.isFertilized()) {
            return BlockAsk.Refusal.NONE;
        }
        // The game's own fertilize: the soil marked, then woken with the cell above so it takes the fertilized look.
        tilled.setFertilized(true);
        components.markBlockNeedsSaving(index);
        blocks.setTicking(x, soilY, z, true);
        if (ChunkUtil.chunkCoordinate(soilY) == ChunkUtil.chunkCoordinate(soilY + 1)) {
            blocks.setTicking(x, soilY + 1, z, true);
        } else {
            BlockSection above = sectionBlocks(store, chunks.getChunkSectionReferenceAtBlock(x, soilY + 1, z));
            if (above != null) {
                above.setTicking(x, soilY + 1, z, true);
            }
        }
        return BlockAsk.Refusal.NONE;
    }

    @Nullable
    private static BlockSection sectionBlocks(@Nonnull Store<ChunkStore> store, @Nullable Ref<ChunkStore> section) {
        return section == null || !section.isValid() ? null : store.getComponent(section, BlockSection.getComponentType());
    }

    /** The cell's block when it is tilled soil (a whole block whose entity carries the game's tilled soil), else null. */
    @Nullable
    private static BlockType tilledSoil(@Nonnull BlockSection blocks, int x, int y, int z) {
        int index = ChunkUtil.indexBlock(x, y, z);
        if (blocks.getFiller(index) != FillerBlockUtil.NO_FILLER) {
            return null;
        }
        BlockType type = BlockType.getAssetMap().getAsset(blocks.get(index));
        return type != null && BlockEntity.declaresComponent(type, TilledSoilBlock.getComponentType()) ? type : null;
    }
}
