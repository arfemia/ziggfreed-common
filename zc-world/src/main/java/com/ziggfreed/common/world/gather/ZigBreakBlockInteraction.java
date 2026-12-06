package com.ziggfreed.common.world.gather;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemTool;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.BreakBlockInteraction;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkGrid;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.BlockAsk;

/**
 * The game's own block break ({@code BreakBlock}), which also lets a gather shape's {@code BreakAs} name a tool a
 * player's hit strikes as when what they hold cannot break the block (a weapon, an empty hand):
 *
 * <pre>{@code
 * { "Type": "ZigBreakBlock", "Next": "Trigger_Explosion_State_Generic" }
 * }</pre>
 *
 * <p>The library writes it in place of the game's step in the two block hits every swing runs ({@code Block_Break},
 * the hand's and a tool's, and {@code Block_Break_Adventure}, a weapon's), so it plays exactly as the game's step
 * wherever no shape answers. Where one does ({@link GatherShapes#breakAsFor}), the hit goes through the engine's own
 * block damage with the player as the breaker and the named tool's specs: the engine's damage event, where a claim or
 * protection mod refuses, the block's environment rule (the Forgotten Temple's), its health, drop and break event all
 * stay the game's. Nothing is held for that hit (the engine refuses a weapon any tool power), so no durability is
 * charged; a shape's {@code Instant} still breaks it in one hit through the gather step.
 */
public class ZigBreakBlockInteraction extends BreakBlockInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigBreakBlock";

    /** Lazy holder: an eager codec would class-init {@code Interaction}, which throws outside a live server. */
    private static final class Holder {
        static final BuilderCodec<ZigBreakBlockInteraction> CODEC = BuilderCodec.builder(
                        ZigBreakBlockInteraction.class, ZigBreakBlockInteraction::new, BreakBlockInteraction.CODEC)
                .documentation("The game's BreakBlock, which also lets a gather shape's BreakAs name a tool the "
                        + "player's hit strikes as when what they hold cannot break the block.")
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigBreakBlockInteraction> getCODEC() {
        return Holder.CODEC;
    }

    /**
     * Update 8 hands the step the chunk grid holding the block, its position local to that grid. A shape answers only
     * on the world's own grid, where every library read (the shapes, the placed-block ledger, {@link BlockAsk}) keys
     * on world positions; a block on a moving grid takes the game's own step.
     */
    @Override
    protected void interactWithBlock(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull InteractionType type, @Nonnull InteractionContext context, @Nullable ItemStack heldItemStack,
            @Nonnull ChunkGrid chunkGrid, @Nonnull Vector3i targetBlock, @Nonnull CooldownHandler cooldownHandler) {
        if (!harvest && !softOnly && chunkGrid.isMainChunkGrid()
                && brokeAs(world, commandBuffer, context, heldItemStack, targetBlock)) {
            return;
        }
        super.interactWithBlock(world, commandBuffer, type, context, heldItemStack, chunkGrid, targetBlock,
                cooldownHandler);
    }

    /**
     * Strike the block as a {@code BreakAs} shape's tool, when the hit is a player's in survival, the world lets the
     * block be broken, what they hold could not break it, and a shape answers. True when it did.
     */
    private boolean brokeAs(@Nonnull World world, @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull InteractionContext context, @Nullable ItemStack held, @Nonnull Vector3i target) {
        try {
            Ref<EntityStore> ref = context.getEntity();
            if (ref == null || !ref.isValid()) {
                return false;
            }
            Player player = commandBuffer.getComponent(ref, Player.getComponentType());
            if (player == null || player.getGameMode() == GameMode.Creative) {
                return false;
            }
            Ref<EntityStore> owner = context.getOwningEntity();
            Ref<EntityStore> breaker = owner != null && owner.isValid() ? owner : ref;
            ChunkStore chunkStore = world.getChunkStore();
            Ref<ChunkStore> section = chunkStore.getChunkSectionReferenceAtBlock(target.x, target.y, target.z);
            if (section == null || !section.isValid()) {
                return false;
            }
            BlockSection blocks = chunkStore.getStore().getComponent(section, BlockSection.getComponentType());
            BlockType blockType = blocks == null ? null
                    : BlockType.getAssetMap().getAsset(blocks.get(target.x, target.y, target.z));
            if (blockType == null || blockType.getId() == null
                    || !world.getGameplayConfig().getWorldConfig().isBlockBreakingAllowed(blockType)
                    || ToolTier.dropFor(held, blockType, false) != null) {
                // Nothing to break, the world forbids it, or the hand breaks it itself: the game's own step runs.
                return false;
            }
            Store<EntityStore> store = commandBuffer.getStore();
            ItemTool tool = GatherShapes.breakAsFor(store, breaker, blockType.getId(), target);
            if (tool == null) {
                return false;
            }
            BlockAsk.Refusal refusal = BlockAsk.ask(world, breaker, commandBuffer, BlockAsk.Act.BREAK, blockType,
                    target.x, target.y, target.z, true);
            if (refusal.refuses()) {
                // The family's one check (the Forgotten Temple, a claim the player may not build in): the shape's tool
                // never strikes, the player is told why, and the game's own step runs (which cannot break it either).
                BlockAsk.tell(commandBuffer, breaker, refusal);
                return false;
            }
            BlockHarvestUtils.performBlockDamage(breaker, ref, target, null, tool, toolId, matchTool, 1.0F,
                    SetBlockSettings.NONE, false, section, commandBuffer, chunkStore.getStore());
            return true;
        } catch (Throwable t) {
            SafeLog.fine("[gather] a hit could not break as a shape's tool: " + t.getMessage());
            return false;
        }
    }
}
