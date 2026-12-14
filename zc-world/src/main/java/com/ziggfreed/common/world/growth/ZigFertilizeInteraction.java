package com.ziggfreed.common.world.growth;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.builtin.adventure.farming.states.TilledSoilBlock;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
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
import com.hypixel.hytale.server.core.modules.interaction.interaction.util.InteractionValidation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockComponentSection;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.ziggfreed.common.asset.EditorSchema;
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
 * { "Type": "FertilizeSoil",
 *   "Next": { "Type": "ZigFertilize", "Next": { "Type": "ModifyInventory", ... } },
 *   "Failed": { "Type": "ZigFertilize", "AlreadyFertilized": true, "Next": { "Type": "ModifyInventory", ... } } }
 * }</pre>
 *
 * <p>After the game's step it always resolves Finished, so the chain's next step spends the one use the game spends,
 * however many blocks it covered: a user who meets no rule fertilizes the one block, as the game does. The game's step
 * refuses a block that is fertilized already (and so spends nothing); in its {@code Failed} branch this step, written
 * with {@code AlreadyFertilized}, spreads anyway around a block in the user's reach that is fertilized tilled soil as
 * the game reads its target (a crop's soil beneath it counts), and resolves Finished, spending one use, only when it
 * fertilized at least one other block. Every other refusal (no block, out of reach, no soil) spreads nothing and spends
 * nothing. The library's copy of the game's {@code Fertilizer_Use} runs it.
 */
public final class ZigFertilizeInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigFertilize";

    @Nullable protected Boolean alreadyFertilized;

    /** Lazy holder: an eager codec would class-init {@code Interaction}, which throws outside a live server. */
    private static final class Holder {
        static final BuilderCodec<ZigFertilizeInteraction> CODEC = BuilderCodec.builder(
                        ZigFertilizeInteraction.class, ZigFertilizeInteraction::new, SimpleInstantInteraction.CODEC)
                .appendInherited(new KeyedCodec<>("AlreadyFertilized", Codec.BOOLEAN, false),
                        (i, v) -> i.alreadyFertilized = v, i -> i.alreadyFertilized,
                        (i, p) -> i.alreadyFertilized = p.alreadyFertilized)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("For this step in the Failed branch of the game's FertilizeSoil, which refuses soil "
                        + "that is fertilized already: the square spreads only around a block in the user's reach that "
                        + "is fertilized tilled soil (a crop's soil beneath it counts, as the game reads its target), and "
                        + "the step fails, so the chain's next step spends nothing, unless it fertilized at least one "
                        + "other block. Off when unauthored: the step follows the game's own fertilize and always "
                        + "succeeds.").add()
                .build();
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
        boolean afterRefusal = Boolean.TRUE.equals(alreadyFertilized);
        int[] fertilized = new int[1];
        try {
            Ref<EntityStore> user = InteractionCtx.owner(ctx);
            World world = InteractionCtx.world(ctx);
            CommandBuffer<EntityStore> buffer = InteractionCtx.buffer(ctx);
            BlockPosition target = ctx.getTargetBlock();
            if (user != null && world != null && buffer != null && target != null
                    && (!afterRefusal || aimsAtFertilizedSoil(ctx, world, buffer, target))) {
                spread(world, user, buffer, target.x, target.y, target.z, fertilized);
            }
        } catch (Throwable t) {
            SafeLog.warn("[growth] " + TYPE_NAME + " could not spread the fertilizer", t);
        } finally {
            if (!afterRefusal || fertilized[0] > 0) {
                // The use happened (the game's own step fertilized its block, or this one fertilized another): the
                // chain goes on to spend it.
                InteractionOutcome.finished(ctx);
            } else {
                // The game refused the block and nothing else was fertilized: the chain spends nothing.
                InteractionOutcome.failed(ctx);
            }
        }
    }

    /**
     * Fertilize every tilled block of the user's square around the target but the target and the ones already
     * fertilized, counting each one fertilized into {@code fertilized[0]}.
     */
    private static void spread(@Nonnull World world, @Nonnull Ref<EntityStore> user,
            @Nonnull CommandBuffer<EntityStore> buffer, int x, int y, int z, @Nonnull int[] fertilized) {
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
                    // The game's own step has done the target (or found it fertilized already).
                    continue;
                }
                BlockAsk.Refusal refusal = fertilize(world, user, buffer, x + dx, y, z + dz, fertilized);
                if (refusal.refuses() && !told) {
                    BlockAsk.tell(buffer, user, refusal);
                    told = true;
                }
            }
        }
    }

    /**
     * Fertilize the tilled soil at the column: at {@code y}, else under it, counting it into {@code fertilized[0]} when
     * it was. Answers the one check's refusal when it refused the cell, else {@link BlockAsk.Refusal#NONE} (fertilized,
     * or nothing to fertilize there).
     */
    @Nonnull
    private static BlockAsk.Refusal fertilize(@Nonnull World world, @Nonnull Ref<EntityStore> user,
            @Nonnull CommandBuffer<EntityStore> buffer, int x, int y, int z, @Nonnull int[] fertilized) {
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
        fertilized[0]++;
        return BlockAsk.Refusal.NONE;
    }

    /**
     * In the game's {@code Failed} branch: was the target refused only for being fertilized already? True when it is
     * within the user's reach by the game's own block check ({@code InteractionValidation}, as the game's step asks it)
     * and is fertilized tilled soil as the game's {@code FertilizeSoil} reads its target ({@link #fertilizedSoilAt}).
     * Read only.
     */
    private static boolean aimsAtFertilizedSoil(@Nonnull InteractionContext ctx, @Nonnull World world,
            @Nonnull CommandBuffer<EntityStore> buffer, @Nonnull BlockPosition target) {
        Ref<EntityStore> entity = InteractionCtx.firingEntity(ctx);
        if (entity == null) {
            return false;
        }
        // The game's own step asks with the chain's held item and the raw contact block, else the target.
        BlockPosition contact = ctx.getTargetBlockRaw();
        if (!InteractionValidation.canEntityInteractWithBlock(entity, buffer, ctx.getHeldItem(), target,
                contact != null ? contact : target)) {
            return false;
        }
        return fertilizedSoilAt(world, target.x, target.y, target.z);
    }

    /**
     * Is the block at the cell fertilized tilled soil, read as the game's {@code FertilizeSoil} reads its target: the
     * cell's own tilled soil, else, when the cell holds a farming block (a crop), the tilled soil beneath it? Read only:
     * nothing is created or changed.
     */
    private static boolean fertilizedSoilAt(@Nonnull World world, int x, int y, int z) {
        ChunkStore chunks = world.getChunkStore();
        Store<ChunkStore> store = chunks.getStore();
        Ref<ChunkStore> section = chunks.getChunkSectionReferenceAtBlock(x, y, z);
        BlockSection blocks = sectionBlocks(store, section);
        BlockComponentSection components = blocks == null ? null
                : store.getComponent(section, BlockComponentSection.getComponentType());
        if (components == null) {
            return false;
        }
        int index = ChunkUtil.indexBlock(x, y, z);
        BlockType type = BlockType.getAssetMap().getAsset(blocks.get(index));
        if (type == null) {
            return false;
        }
        TilledSoilBlock soil = tilledSoilOf(store, components, index);
        if (soil == null) {
            if (!BlockEntity.declaresComponent(type, FarmingBlock.getComponentType())) {
                return false;
            }
            int belowY = y - 1;
            if (ChunkUtil.chunkCoordinate(belowY) != ChunkUtil.chunkCoordinate(y)) {
                section = chunks.getChunkSectionReferenceAtBlock(x, belowY, z);
                blocks = sectionBlocks(store, section);
                components = blocks == null ? null
                        : store.getComponent(section, BlockComponentSection.getComponentType());
                if (components == null) {
                    return false;
                }
            }
            index = ChunkUtil.indexBlock(x, belowY, z);
            if (BlockType.getAssetMap().getAsset(blocks.get(index)) == null) {
                return false;
            }
            soil = tilledSoilOf(store, components, index);
        }
        return soil != null && soil.isFertilized();
    }

    /** The game's tilled soil on the cell's block entity, or null when the cell has none. */
    @Nullable
    private static TilledSoilBlock tilledSoilOf(@Nonnull Store<ChunkStore> store,
            @Nonnull BlockComponentSection components, int index) {
        Ref<ChunkStore> entity = components.getBlockReference(index);
        return entity == null || !entity.isValid() ? null
                : store.getComponent(entity, TilledSoilBlock.getComponentType());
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
