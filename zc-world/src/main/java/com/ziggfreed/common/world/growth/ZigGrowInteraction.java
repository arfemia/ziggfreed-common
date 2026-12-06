package com.ziggfreed.common.world.growth;

import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.interaction.type.InteractionCtx;
import com.ziggfreed.common.interaction.type.InteractionOutcome;
import com.ziggfreed.common.match.MatchKey;

/**
 * A growth jump: farming blocks (a crop, a sapling, a trap) grow on, as the engine's own growth would move them
 * ({@link FarmStages}): a whole stage or several, straight to the last, or a share of the stage they stand in credited
 * to their growth clock. At the chain's target block (a proc's moment's place), else the cell the user stands in, and
 * every farming block within {@code Radius} of it, nearest first, at most {@code MaxBlocks}.
 *
 * <pre>{@code
 * { "Type": "ZigGrow", "Radius": 8, "ToLast": true, "PlacedByUser": true, "Match": [ "BlockFamily:Crop" ] }
 * }</pre>
 *
 * <p>Resolves Failed when nothing grew, so a chain's {@code Next} (a sound, a cost) runs only for a jump that took.
 */
public final class ZigGrowInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigGrow";

    @Nullable protected Integer radius;
    @Nullable protected Integer stages;
    @Nullable protected Boolean toLast;
    @Nullable protected Double share;
    @Nullable protected Boolean placedByUser;
    @Nullable protected Boolean oncePerBlock;
    @Nullable protected String memory;
    @Nullable protected String[] match;
    @Nullable protected Integer maxBlocks;

    /** Lazy holder: an eager codec would class-init {@code Interaction}, which throws outside a live server. */
    private static final class Holder {
        static final BuilderCodec<ZigGrowInteraction> CODEC = BuilderCodec.builder(
                        ZigGrowInteraction.class, ZigGrowInteraction::new, SimpleInstantInteraction.CODEC)
                .appendInherited(new KeyedCodec<>("Radius", Codec.INTEGER, false),
                        (i, v) -> i.radius = v, i -> i.radius, (i, p) -> i.radius = p.radius)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("How far from the target block (else the user) blocks grow, in blocks, up to 16. 0 "
                        + "grows the target block alone.").add()
                .appendInherited(new KeyedCodec<>("Stages", Codec.INTEGER, false),
                        (i, v) -> i.stages = v, i -> i.stages, (i, p) -> i.stages = p.stages)
                .metadata(EditorSchema.defaultValue(1L))
                .documentation("How many growth stages each block jumps. 1 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("ToLast", Codec.BOOLEAN, false),
                        (i, v) -> i.toLast = v, i -> i.toLast, (i, p) -> i.toLast = p.toLast)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("Jump straight to the last stage: a crop ripe, a sapling a full grown tree.").add()
                .appendInherited(new KeyedCodec<>("Share", Codec.DOUBLE, false),
                        (i, v) -> i.share = v, i -> i.share, (i, p) -> i.share = p.share)
                .documentation("Grow each block by this percent of the stage it stands in (10 is a tenth of a "
                        + "stage's growth time), through the engine's own growth, in place of a whole-stage jump.")
                .add()
                .appendInherited(new KeyedCodec<>("PlacedByUser", Codec.BOOLEAN, false),
                        (i, v) -> i.placedByUser = v, i -> i.placedByUser, (i, p) -> i.placedByUser = p.placedByUser)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("Grow only blocks the user planted (the placed-block ledger's answer).").add()
                .appendInherited(new KeyedCodec<>("OncePerBlock", Codec.BOOLEAN, false),
                        (i, v) -> i.oncePerBlock = v, i -> i.oncePerBlock, (i, p) -> i.oncePerBlock = p.oncePerBlock)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("Each block grows from this jump once: it remembers it (by Memory) until a new block "
                        + "is placed in its cell.").add()
                .appendInherited(new KeyedCodec<>("Memory", Codec.STRING, false),
                        (i, v) -> i.memory = v, i -> i.memory, (i, p) -> i.memory = p.memory)
                .metadata(EditorSchema.defaultValue(TYPE_NAME))
                .documentation("The name OncePerBlock remembers a block by, so two jumps can each happen once. "
                        + "ZigGrow when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Match", new ArrayCodec<>(Codec.STRING, String[]::new), false),
                        (i, v) -> i.match = v, i -> i.match, (i, p) -> i.match = p.match)
                .documentation("Which blocks grow: block ids, name patterns or set keys (BlockFamily:Sapling, "
                        + "ItemTag:Family=Crop). Every farming block when unauthored.").add()
                .appendInherited(new KeyedCodec<>("MaxBlocks", Codec.INTEGER, false),
                        (i, v) -> i.maxBlocks = v, i -> i.maxBlocks, (i, p) -> i.maxBlocks = p.maxBlocks)
                .metadata(EditorSchema.defaultValue(64L))
                .documentation("The most blocks one run grows, nearest first. 64 when unauthored.").add()
                .build();
    }

    /** The codec, built on first call. Only registration invokes this. */
    @Nonnull
    public static BuilderCodec<ZigGrowInteraction> getCODEC() {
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
            if (world == null || center == null) {
                return false;
            }
            UUID owner = GrowthTargets.ownerId(ctx, user);
            boolean own = Boolean.TRUE.equals(placedByUser);
            MatchKey[] keys = GrowthTargets.keys(match);
            List<int[]> cells = GrowthTargets.farmBlocksAround(world, center, radius == null ? 0 : radius, keys, own,
                    owner);
            return grow(world, cells) > 0;
        });
    }

    /** Grow each cell as authored, at most {@code MaxBlocks}; how many grew. */
    private int grow(@Nonnull World world, @Nonnull List<int[]> cells) {
        int cap = maxBlocks == null ? 64 : Math.max(0, maxBlocks);
        boolean once = Boolean.TRUE.equals(oncePerBlock);
        String key = memory == null || memory.isBlank() ? TYPE_NAME : memory.trim();
        int grew = 0;
        for (int[] cell : cells) {
            if (grew >= cap) {
                break;
            }
            int x = cell[0];
            int y = cell[1];
            int z = cell[2];
            if (once && Boolean.TRUE.equals(GrowthMarks.read(world, x, y, z, m -> m.hasSpent(key), Boolean.FALSE))) {
                continue;
            }
            boolean took = share != null && share > 0.0
                    ? FarmStages.creditShare(world, x, y, z, share)
                    : FarmStages.jump(world, x, y, z, stages == null ? 1 : stages, Boolean.TRUE.equals(toLast)) >= 0;
            if (!took) {
                continue;
            }
            grew++;
            if (once) {
                GrowthMarks.write(world, x, y, z, m -> m.spend(key));
            }
        }
        return grew;
    }
}
