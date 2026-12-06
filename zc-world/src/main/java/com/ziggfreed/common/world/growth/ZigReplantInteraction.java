package com.ziggfreed.common.world.growth;

import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.builtin.adventure.farming.states.FarmingBlock;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.block.BlockModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.interaction.type.InteractionCtx;
import com.ziggfreed.common.interaction.type.InteractionOutcome;
import com.ziggfreed.common.inventory.InventoryUtil;
import com.ziggfreed.common.world.SectionBlockCursor;

/**
 * Replant from the bag: after a harvest, the harvested block goes back to its planted (or baited) stage with the seed or
 * bait taken from the user's bag, one each, and nothing happens without one. At the chain's target block (a proc's
 * harvest moment's place), and up to {@code More} other blocks of the same kind within {@code Radius} of it.
 *
 * <ul>
 *   <li>A farming block still standing is set to stage {@code Stage} of {@code StageSet} (its starting set when
 *       unwritten), as the engine's own {@code ChangeFarmingStage} sets a bait, taking one {@code Item} (unwritten: the
 *       block's own seed, {@link PlantSeeds}); one already in that set is left alone.</li>
 *   <li>A cell the harvest left empty is planted again with the seed of what grew there a moment ago, taken from the
 *       bag ({@link Planting}: the native place path, as the user).</li>
 * </ul>
 *
 * <pre>{@code
 * { "Type": "ZigReplant", "Item": "Tool_Trap_Bait", "StageSet": "Baited", "More": 1, "Radius": 2 }
 * }</pre>
 *
 * <p>Runs in a world task once the harvest has landed (the engine sets a harvested block to its after-harvest stage
 * after its drops, which is when a harvest moment's chain starts), so the chain itself resolves at once; it resolves
 * Failed only with no world, place or user.
 */
public final class ZigReplantInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigReplant";

    @Nullable protected String item;
    @Nullable protected String stageSet;
    @Nullable protected Integer stage;
    @Nullable protected Integer more;
    @Nullable protected Integer radius;
    @Nullable protected Boolean placedByUser;

    /** Lazy holder: an eager codec would class-init {@code Interaction}, which throws outside a live server. */
    private static final class Holder {
        static final BuilderCodec<ZigReplantInteraction> CODEC = BuilderCodec.builder(
                        ZigReplantInteraction.class, ZigReplantInteraction::new, SimpleInstantInteraction.CODEC)
                .appendInherited(new KeyedCodec<>("Item", Codec.STRING, false),
                        (i, v) -> i.item = v, i -> i.item, (i, p) -> i.item = p.item)
                .metadata(EditorSchema.assetRef(Item.class))
                .documentation("What one replant takes from the bag, by item id (a bait). The block's own seed when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("StageSet", Codec.STRING, false),
                        (i, v) -> i.stageSet = v, i -> i.stageSet, (i, p) -> i.stageSet = p.stageSet)
                .documentation("The growth stage set a standing block goes back to (a trap's Baited). Its starting "
                        + "set when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Stage", Codec.INTEGER, false),
                        (i, v) -> i.stage = v, i -> i.stage, (i, p) -> i.stage = p.stage)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("The stage of that set it goes back to. 0, the first, when unauthored.").add()
                .appendInherited(new KeyedCodec<>("More", Codec.INTEGER, false),
                        (i, v) -> i.more = v, i -> i.more, (i, p) -> i.more = p.more)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("How many more blocks of the same kind within Radius are replanted too, nearest first, "
                        + "each taking its own. 0 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Radius", Codec.INTEGER, false),
                        (i, v) -> i.radius = v, i -> i.radius, (i, p) -> i.radius = p.radius)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("How far from the harvested block the More are found, in blocks, up to 16.").add()
                .appendInherited(new KeyedCodec<>("PlacedByUser", Codec.BOOLEAN, false),
                        (i, v) -> i.placedByUser = v, i -> i.placedByUser, (i, p) -> i.placedByUser = p.placedByUser)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("Take the More only among blocks the user placed.").add()
                .build();
    }

    /** The codec, built on first call. Only registration invokes this. */
    @Nonnull
    public static BuilderCodec<ZigReplantInteraction> getCODEC() {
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
        InteractionOutcome.guard(ctx, TYPE_NAME, () -> {
            Ref<EntityStore> user = InteractionCtx.owner(ctx);
            World world = InteractionCtx.world(ctx);
            Vector3i center = GrowthTargets.center(ctx, user);
            if (world == null || center == null || user == null) {
                return false;
            }
            UUID owner = GrowthTargets.ownerId(ctx, user);
            // After the harvest has landed: the engine resets a harvested block to its after-harvest stage only once
            // its drops are given, which is when a harvest moment's chain starts.
            world.execute(() -> replant(world, user, center, owner));
            return true;
        });
    }

    /** The world task: the harvested cell, then up to {@code More} of its kind around it. */
    private void replant(@Nonnull World world, @Nonnull Ref<EntityStore> user, @Nonnull Vector3i center,
            @Nullable UUID owner) {
        if (!user.isValid()) {
            return;
        }
        String kind = replantOne(world, user, center.x, center.y, center.z);
        int extra = more == null ? 0 : Math.max(0, more);
        if (kind == null || extra <= 0) {
            return;
        }
        List<int[]> others = GrowthTargets.farmBlocksAround(world, center, radius == null ? 0 : radius,
                GrowthTargets.keys(new String[] {kind}), Boolean.TRUE.equals(placedByUser), owner);
        for (int[] cell : others) {
            if (extra <= 0) {
                break;
            }
            if ((cell[0] != center.x || cell[1] != center.y || cell[2] != center.z)
                    && replantOne(world, user, cell[0], cell[1], cell[2]) != null) {
                extra--;
            }
        }
    }

    /** Replant the one cell; the kind replanted (its base block id), or null when nothing was. */
    @Nullable
    private String replantOne(@Nonnull World world, @Nonnull Ref<EntityStore> user, int x, int y, int z) {
        int index = SectionBlockCursor.of(world).blockId(x, y, z);
        if (index == BlockType.EMPTY_ID) {
            String was = JustBroken.at(world.getWorldConfig().getUuid(), x, y, z);
            PlantSeeds.Seed seed = PlantSeeds.ofBlock(was);
            if (seed == null) {
                return null;
            }
            return Planting.plant(world, user, seed, x, y, z, 0, true) != null ? seed.blockKey() : null;
        }
        BlockType type = BlockType.getAssetMap().getAsset(index);
        if (type == null || type.getFarming() == null || alreadyIn(world, x, y, z)) {
            return null;
        }
        String base = PlantSeeds.baseKey(type);
        String taking = takes(base);
        Store<EntityStore> entities = user.getStore();
        if (taking == null || InventoryUtil.take(entities, user, taking, 1) < 1) {
            return null;
        }
        if (!FarmStages.setStage(world, x, y, z, stageSet, stage == null ? 0 : stage)) {
            InventoryUtil.give(entities, user, taking, 1);
            return null;
        }
        return base;
    }

    /** What one replant of a block of {@code base} takes: the authored item, else the block's own seed. */
    @Nullable
    private String takes(@Nonnull String base) {
        if (item != null && !item.isBlank()) {
            return item.trim();
        }
        PlantSeeds.Seed seed = PlantSeeds.ofBlock(base);
        return seed == null ? null : seed.itemId();
    }

    /** Whether the block already stands in the stage set it would go back to (a trap still baited). */
    private boolean alreadyIn(@Nonnull World world, int x, int y, int z) {
        if (stageSet == null || stageSet.isBlank()) {
            return false;
        }
        try {
            Store<ChunkStore> chunks = world.getChunkStore().getStore();
            Ref<ChunkStore> section = world.getChunkStore().getChunkSectionReferenceAtBlock(x, y, z);
            Ref<ChunkStore> block = section == null ? null : BlockModule.getBlockEntity(chunks, section, x, y, z);
            FarmingBlock farming = block == null ? null : chunks.getComponent(block, FarmingBlock.getComponentType());
            return farming != null && stageSet.trim().equalsIgnoreCase(farming.getCurrentStageSet());
        } catch (Throwable t) {
            return false;
        }
    }
}
