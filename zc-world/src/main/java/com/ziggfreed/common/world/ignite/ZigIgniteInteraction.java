package com.ziggfreed.common.world.ignite;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector4d;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.interaction.type.InteractionCtx;
import com.ziggfreed.common.interaction.type.InteractionOutcome;
import com.ziggfreed.common.util.SafeLog;

/**
 * Lights the lights that are out around where the chain acts ({@link BlockIgnites}): its target block (a press's block,
 * which a hand use hands its chain), else its hit location (where a spell struck or landed), else the entity it
 * targets, else the one running it. Each cell changes from a world task once the step has run; it never holds the
 * chain, and a step that lights nothing simply did nothing.
 *
 * <pre>{@code
 * { "Type": "ZigIgnite", "Radius": 2 }
 * }</pre>
 */
public final class ZigIgniteInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigIgnite";

    @Nullable protected Double radius;
    @Nullable protected Boolean skipTarget;

    private static final class Holder {
        static final BuilderCodec<ZigIgniteInteraction> CODEC = BuilderCodec.builder(
                        ZigIgniteInteraction.class, ZigIgniteInteraction::new, SimpleInstantInteraction.CODEC)
                .appendInherited(new KeyedCodec<>("Radius", Codec.DOUBLE),
                        (i, v) -> i.radius = v, i -> i.radius, (i, p) -> i.radius = p.radius)
                .metadata(EditorSchema.defaultValue(0.0))
                .documentation("How far around the point lights are lit, in blocks, never past 6. 0 when unauthored: "
                        + "the one block the chain aims at (or the cell its point lies in).")
                .add()
                .appendInherited(new KeyedCodec<>("SkipTarget", Codec.BOOLEAN),
                        (i, v) -> i.skipTarget = v, i -> i.skipTarget, (i, p) -> i.skipTarget = p.skipTarget)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the block the chain aims at is left as it is, only the lights around it lit (a "
                        + "hand's touch, whose own use already turns that one on or off). False when unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration invokes this. */
    @Nonnull
    public static BuilderCodec<ZigIgniteInteraction> getCODEC() {
        return Holder.CODEC;
    }

    /** Only the server changes blocks. */
    @Override
    protected void simulateFirstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        // Server tick only.
    }

    @Override
    protected void firstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        Ref<EntityStore> igniter = InteractionCtx.owner(ctx);
        World world = InteractionCtx.world(ctx);
        Vector3d centre = igniter == null ? null : centreOf(ctx, igniter);
        if (world == null || centre == null) {
            InteractionOutcome.skip(ctx);
            return;
        }
        double reach = radius == null ? 0.0 : radius;
        boolean skip = Boolean.TRUE.equals(skipTarget) && aimsAtBlock(ctx);
        world.execute(() -> {
            try {
                BlockIgnites.around(world, igniter, centre, reach, skip);
            } catch (Throwable t) {
                SafeLog.warn("[ignite] " + TYPE_NAME + " could not light its blocks: " + t.getMessage());
            }
        });
        InteractionOutcome.finished(ctx);
    }

    /** Does the chain aim at a block of its own (a press's)? */
    private static boolean aimsAtBlock(@Nonnull InteractionContext ctx) {
        try {
            return ctx.getMetaStore().getMetaObject(Interaction.TARGET_BLOCK) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /** The chain's target block, else its hit location, else its target's feet, else the runner's. */
    @Nullable
    private static Vector3d centreOf(@Nonnull InteractionContext ctx, @Nonnull Ref<EntityStore> igniter) {
        try {
            BlockPosition block = ctx.getMetaStore().getMetaObject(Interaction.TARGET_BLOCK);
            if (block != null) {
                return new Vector3d(block.x + 0.5, block.y + 0.5, block.z + 0.5);
            }
            Vector4d at = ctx.getMetaStore().getMetaObject(Interaction.HIT_LOCATION);
            if (at != null) {
                return new Vector3d(at.x, at.y, at.z);
            }
        } catch (Throwable t) {
            SafeLog.fine("[ignite] " + TYPE_NAME + ": the chain's point could not be read: " + t.getMessage());
        }
        Ref<EntityStore> target = InteractionCtx.target(ctx);
        Vector3d there = target != null ? InteractionCtx.position(ctx, target) : null;
        return there != null ? there : InteractionCtx.position(ctx, igniter);
    }
}
