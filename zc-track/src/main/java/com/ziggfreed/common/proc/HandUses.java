package com.ziggfreed.common.proc;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector4d;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.InteractionChainData;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionChain;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.event.InteractionChainStartEvent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.ziggfreed.common.entity.Allies;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.world.BlockOps;
import com.ziggfreed.common.world.ChunkSections;
import com.ziggfreed.common.world.growth.FarmingStates;
import com.ziggfreed.common.world.gather.BlockFamilyConfig;

/**
 * The HandUse moment's one producer: a player's own press of the use key (or the secondary press) starting its chain,
 * heard at the engine's {@code InteractionChainStartEvent} through {@link ProcSystems.ChainStarts}, before the game's
 * own use runs. The press is read off the chain the client started: the block it aims at (a filler cell read as its
 * block's base cell, as the engine reads it) and the entity, each only within {@value #REACH} blocks of the holder, and
 * the stack in hand. While its procs run the press is {@link #answering()}, so a proc's {@code Use} group matches it
 * ({@link #matches}) and a chain a proc runs aims at its block ({@link #aim}); a proc that ran on it with
 * {@code Consume} keeps it from the game's own use (the chain start is cancelled, the client told). Only a chain the
 * player's own input started counts (a server chain, a mod's, never does). World thread.
 */
public final class HandUses {

    /** How far from the holder a press may reach a block or an entity, in blocks (the engine's own use reach). */
    static final double REACH = 6.0;

    /** One press being answered: what it aims at and what the hand holds. */
    public static final class Press {

        @Nonnull private final InteractionType type;
        @Nullable private final Ref<EntityStore> entity;
        @Nullable private final BlockPosition block;
        @Nullable private final String blockId;
        @Nullable private final String heldId;
        @Nullable private final Vector4d hitLocation;
        private boolean consumed;
        private int heldQuantity;
        @Nullable private ItemContainer heldContainer;
        private short heldSlot;

        Press(@Nonnull InteractionType type, @Nullable Ref<EntityStore> entity, @Nullable BlockPosition block,
                @Nullable String blockId, @Nullable String heldId, @Nullable Vector4d hitLocation) {
            this.type = type;
            this.entity = entity;
            this.block = block;
            this.blockId = blockId;
            this.heldId = heldId;
            this.hitLocation = hitLocation;
        }

        /** The input pressed. */
        @Nonnull
        public InteractionType type() {
            return type;
        }

        /** The one the press aims at within reach, or null. */
        @Nullable
        public Ref<EntityStore> entity() {
            return entity;
        }

        /** The block the press aims at within reach (its base cell), or null. */
        @Nullable
        public BlockPosition block() {
            return block;
        }

        /** That block's id (a state reads under its own id), or null with no block. */
        @Nullable
        public String blockId() {
            return blockId;
        }

        /** The held item's id, or null for an empty hand. */
        @Nullable
        public String heldId() {
            return heldId;
        }

        /** Where the press met what it aims at, or null when the client named no point. */
        @Nullable
        public Vector4d hitLocation() {
            return hitLocation;
        }
    }

    private static final ThreadLocal<Press> ANSWERING = new ThreadLocal<>();

    private HandUses() {
    }

    /** The press whose HandUse procs are running now, or null: a proc action reads what it aims at here. */
    @Nullable
    public static Press answering() {
        return ANSWERING.get();
    }

    /**
     * A player's chain started (an uncancelled start the engine is about to run): when it is their own press of a key
     * a live HandUse proc listens for, fire the moment, and cancel the start when a proc that ran consumes it. Returns
     * true when it cancelled the start.
     */
    static boolean chainStarted(@Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder, @Nonnull InteractionChainStartEvent event) {
        InteractionChain chain = event.getChain();
        InteractionType type = event.getType();
        if (chain.getChainId() < 0 || (type != InteractionType.Use && type != InteractionType.Secondary)
                || !Procs.listens(ProcTrigger.HAND_USE)) {
            return false;
        }
        Press press = read(store, commandBuffer, holder, chain, event.getContext(), type);
        if (press == null) {
            return false;
        }
        ANSWERING.set(press);
        try {
            Procs.fire(new ProcMoment(ProcTrigger.HAND_USE, store, commandBuffer, holder, press.entity, null, 0.0,
                    press.blockId));
        } finally {
            ANSWERING.remove();
        }
        if (press.consumed) {
            event.setCancelled(true);
            return true;
        }
        return false;
    }

    /** The press a chain start is, read off what its client sent; null when it cannot be read. */
    @Nullable
    private static Press read(@Nonnull Store<EntityStore> store, @Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull InteractionChain chain, @Nullable InteractionContext context,
            @Nonnull InteractionType type) {
        InteractionChainData data = chain.getChainData();
        Vector3d at = Nearby.positionOf(accessor, holder);
        if (at == null) {
            return null;
        }
        Ref<EntityStore> entity = null;
        if (data != null && data.entityId >= 0) {
            Ref<EntityStore> found = store.getExternalData().getRefFromNetworkId(data.entityId);
            Vector3d there = found == null || !found.isValid() || found.equals(holder) ? null
                    : Nearby.positionOf(accessor, found);
            if (there != null && there.distanceSquared(at) <= REACH * REACH) {
                entity = found;
            }
        }
        BlockPosition block = null;
        String blockId = null;
        if (data != null && data.blockPosition != null) {
            BlockPosition raw = data.blockPosition;
            double dx = raw.x + 0.5 - at.x;
            double dy = raw.y + 0.5 - at.y;
            double dz = raw.z + 0.5 - at.z;
            if (dx * dx + dy * dy + dz * dz <= (REACH + 1.0) * (REACH + 1.0)) {
                World world = store.getExternalData().getWorld();
                ChunkStore chunks = world == null ? null : world.getChunkStore();
                if (chunks != null) {
                    block = baseCell(chunks, raw);
                    blockId = block == null ? null : BlockOps.blockItemIdAt(chunks, block.x, block.y, block.z);
                    if (blockId == null || "Empty".equalsIgnoreCase(blockId)) {
                        block = null;
                        blockId = null;
                    }
                }
            }
        }
        ItemStack held = context == null ? null : context.getHeldItem();
        String heldId = held == null || held.isEmpty() ? null : held.getItemId();
        Vector4d hit = null;
        if (data != null && data.hitLocation != null) {
            hit = new Vector4d(data.hitLocation.x(), data.hitLocation.y(), data.hitLocation.z(), 1.0);
        }
        Press press = new Press(type, entity, block, blockId, heldId, hit);
        if (held != null && !held.isEmpty()) {
            press.heldQuantity = held.getQuantity();
            press.heldContainer = context.getHeldItemContainer();
            press.heldSlot = context.getHeldItemSlot();
        }
        return press;
    }

    /** The base cell of the block at {@code raw} (a filler cell names its block's), or null when unread. */
    @Nullable
    private static BlockPosition baseCell(@Nonnull ChunkStore chunks, @Nonnull BlockPosition raw) {
        BlockSection section = ChunkSections.component(chunks, raw.x, raw.y, raw.z, BlockSection.getComponentType());
        if (section == null) {
            return null;
        }
        int filler = section.getFiller(raw.x, raw.y, raw.z);
        if (filler == FillerBlockUtil.NO_FILLER) {
            return raw;
        }
        return new BlockPosition(raw.x - FillerBlockUtil.unpackX(filler), raw.y - FillerBlockUtil.unpackY(filler),
                raw.z - FillerBlockUtil.unpackZ(filler));
    }

    /**
     * Does the press being answered pass {@code use}: the press it names, the hand, the block and the one aimed at?
     * A moment that is no HandUse, or a HandUse proc with no {@code Use} group, never passes.
     */
    static boolean matches(@Nullable ProcUse use, @Nonnull ProcMoment moment,
            @Nonnull ComponentAccessor<EntityStore> accessor) {
        boolean handUse = moment.trigger() == ProcTrigger.HAND_USE;
        if (use == null) {
            return !handUse;
        }
        Press press = answering();
        if (!handUse || press == null || press.type != use.press()) {
            return false;
        }
        ProcUse.Hand hand = use.hand();
        if (hand != null && !hand.holds(press.heldId)) {
            return false;
        }
        if (hand != null && hand.take() > 0 && press.heldQuantity < hand.take()) {
            return false;
        }
        ProcUse.Block block = use.block();
        if (block != null) {
            if (press.blockId == null || press.entity != null) {
                return false;
            }
            boolean named = !block.ids().isEmpty() && ProcAsset.namesId(block.ids(), press.blockId);
            boolean family = !block.families().isEmpty() && BlockFamilyConfig.getInstance()
                    .holdsAny(block.families().toArray(new String[0]), press.blockId);
            if (!named && !family) {
                return false;
            }
            String stage = block.stage();
            if (block.rawStage() != null && stage == null) {
                return false; // an unknown word never reads as "any stage" (the audit names it)
            }
            if (stage != null && !atStage(stage, moment, press)) {
                return false;
            }
        }
        ProcUse.Entity entity = use.entity();
        if (entity != null) {
            if (press.entity == null || !press.entity.isValid()) {
                return false;
            }
            Boolean ally = entity.ally();
            if (ally != null && Allies.areAllies(accessor, moment.holder(), press.entity) != ally) {
                return false;
            }
        }
        return true;
    }

    /** Is the block the press aims at at {@code stage} (Growing or Ready), as a sense's Where.Stage reads it? */
    private static boolean atStage(@Nonnull String stage, @Nonnull ProcMoment moment, @Nonnull Press press) {
        BlockPosition at = press.block;
        World world = moment.store().getExternalData().getWorld();
        if (at == null || world == null) {
            return false;
        }
        return SenseAsset.Where.GROWING.equals(stage) == FarmingStates.growing(world, at.x, at.y, at.z);
    }

    /** A HandUse proc of {@code use} ran on the press being answered: it goes no further when the proc consumes it. */
    static void ran(@Nullable ProcUse use) {
        Press press = answering();
        if (press != null && use != null && use.consumes()) {
            press.consumed = true;
        }
        if (press != null && use != null && use.hand() != null && use.hand().take() > 0
                && press.heldContainer != null && press.heldQuantity >= use.hand().take()) {
            try {
                press.heldContainer.removeItemStackFromSlot(press.heldSlot, use.hand().take());
                press.heldQuantity -= use.hand().take();
            } catch (Throwable t) {
                Procs.failed("the items a HandUse takes", t);
            }
        }
    }

    /**
     * Aim a chain a proc runs while a press is answered at what the press aims at: its block (the chain's target
     * block) and the point it met (the chain's hit location), so a step in it acts there (a block lit, a crop grown).
     * Nothing outside a press.
     */
    static void aim(@Nonnull InteractionContext context) {
        Press press = answering();
        if (press == null) {
            return;
        }
        if (press.block != null) {
            context.getMetaStore().putMetaObject(Interaction.TARGET_BLOCK, press.block);
        }
        if (press.hitLocation != null) {
            context.getMetaStore().putMetaObject(Interaction.HIT_LOCATION, press.hitLocation);
        } else if (press.block != null) {
            context.getMetaStore().putMetaObject(Interaction.HIT_LOCATION,
                    new Vector4d(press.block.x + 0.5, press.block.y + 0.5, press.block.z + 0.5, 1.0));
        }
    }
}
