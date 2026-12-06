package com.ziggfreed.common.world.growth;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.interaction.type.InteractionCtx;
import com.ziggfreed.common.interaction.type.InteractionOutcome;
import com.ziggfreed.common.world.SectionBlockCursor;

/**
 * Plant on a moment: {@code Count} seeds or saplings of the target block's kind (a proc's moment's place: a felled
 * tree's first log, a harvested crop) planted for the user in free soil within {@code Radius} of it, as the user would
 * plant them by hand ({@link Planting}: the native place path, claim and build rules asked, recorded as the user's
 * placement). The kind is the target block's seed or tree sapling ({@link PlantSeeds}), or what stood there a moment ago
 * when the moment took it away, or the authored {@code Seed}.
 *
 * <pre>{@code
 * { "Type": "ZigPlant", "Count": 2, "Radius": 6, "Scatter": true }
 * }</pre>
 *
 * <p>Runs in a world task once the moment has landed; the chain resolves at once, Failed only with no world, place or
 * user.
 */
public final class ZigPlantInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigPlant";

    @Nullable protected Integer count;
    @Nullable protected Integer radius;
    @Nullable protected Boolean scatter;
    @Nullable protected String seed;
    @Nullable protected Boolean fromBag;

    /** Lazy holder: an eager codec would class-init {@code Interaction}, which throws outside a live server. */
    private static final class Holder {
        static final BuilderCodec<ZigPlantInteraction> CODEC = BuilderCodec.builder(
                        ZigPlantInteraction.class, ZigPlantInteraction::new, SimpleInstantInteraction.CODEC)
                .appendInherited(new KeyedCodec<>("Count", Codec.INTEGER, false),
                        (i, v) -> i.count = v, i -> i.count, (i, p) -> i.count = p.count)
                .metadata(EditorSchema.defaultValue(1L))
                .documentation("How many to plant. 1 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Radius", Codec.INTEGER, false),
                        (i, v) -> i.radius = v, i -> i.radius, (i, p) -> i.radius = p.radius)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("How far from the target block a planting may land, in blocks, up to 16. 0 plants in "
                        + "the block's own column.").add()
                .appendInherited(new KeyedCodec<>("Scatter", Codec.BOOLEAN, false),
                        (i, v) -> i.scatter = v, i -> i.scatter, (i, p) -> i.scatter = p.scatter)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("Plant at random spots inside the radius rather than the nearest free soil first, so "
                        + "saplings spread out.").add()
                .appendInherited(new KeyedCodec<>("Seed", Codec.STRING, false),
                        (i, v) -> i.seed = v, i -> i.seed, (i, p) -> i.seed = p.seed)
                .metadata(EditorSchema.assetRef(Item.class))
                .documentation("The seed or sapling planted, by item id, in place of the target block's own.").add()
                .appendInherited(new KeyedCodec<>("FromBag", Codec.BOOLEAN, false),
                        (i, v) -> i.fromBag = v, i -> i.fromBag, (i, p) -> i.fromBag = p.fromBag)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("Take each seed from the user's bag; none there, none planted.").add()
                .build();
    }

    /** The codec, built on first call. Only registration invokes this. */
    @Nonnull
    public static BuilderCodec<ZigPlantInteraction> getCODEC() {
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
            world.execute(() -> plant(world, user, center));
            return true;
        });
    }

    /** The world task: each planting in turn. */
    private void plant(@Nonnull World world, @Nonnull Ref<EntityStore> user, @Nonnull Vector3i center) {
        PlantSeeds.Seed planted = seedFor(world, center);
        if (planted == null) {
            return;
        }
        int r = Math.max(0, Math.min(GrowthTargets.MAX_RADIUS, radius == null ? 0 : radius));
        int n = Math.max(0, Math.min(16, count == null ? 1 : count));
        boolean bag = Boolean.TRUE.equals(fromBag);
        for (int i = 0; i < n && user.isValid(); i++) {
            Planting.plantScattered(world, user, planted, center.x, center.y, center.z, r, bag,
                    Boolean.TRUE.equals(scatter));
        }
    }

    /** The authored seed, else the target block's, else what stood there a moment ago. */
    @Nullable
    private PlantSeeds.Seed seedFor(@Nonnull World world, @Nonnull Vector3i at) {
        if (seed != null && !seed.isBlank()) {
            return PlantSeeds.ofSeedItem(seed.trim());
        }
        int index = SectionBlockCursor.of(world).blockId(at.x, at.y, at.z);
        BlockType type = index == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(index);
        PlantSeeds.Seed own = type == null ? null : PlantSeeds.ofBlock(type.getId());
        if (own != null) {
            return own;
        }
        return PlantSeeds.ofBlock(JustBroken.at(world.getWorldConfig().getUuid(), at.x, at.y, at.z));
    }
}
