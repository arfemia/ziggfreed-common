package com.ziggfreed.common.world.gather;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;

/**
 * The block break step: runs a {@code Step} gather shape ({@link GatherShapeAsset}, {@code "On": "Step"}) at the
 * chain's point, breaking its blocks as the chain's owner would by hand:
 *
 * <pre>{@code
 * { "Type": "ZigGatherShape", "Shape": "My_Blast_Mining" }
 * }</pre>
 *
 * <p>The point is the block the chain hit, else the block the chain's entity stands in (a thrown bomb's, as it bursts;
 * a player's own, for a slam). The breaker is the chain's owner (the player who threw the bomb), else its entity, and
 * only a player breaks: each block through the world's break permission (the Forgotten Temple's environment included),
 * the engine's own break call with the player, so its break event fires (a claim or protection mod refuses there, and
 * a block-break reward or skill pays as for a hand break), and the shape's own tools ({@code BreakAs}), drops
 * ({@code Drops}) and rows ({@code Rows}). It runs on the world thread after the chain's tick, outside any system's
 * tick, and always resolves Finished.
 */
public final class ZigGatherShapeInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigGatherShape";

    @Nullable
    protected String shape;

    /** Lazy holder: an eager codec would class-init {@code Interaction}, which throws outside a live server. */
    private static final class Holder {
        static final BuilderCodec<ZigGatherShapeInteraction> CODEC = BuilderCodec.builder(
                        ZigGatherShapeInteraction.class, ZigGatherShapeInteraction::new,
                        SimpleInstantInteraction.CODEC)
                .documentation("Runs a Step gather shape at the chain's point (the block it hit, else the block its "
                        + "entity stands in), breaking its blocks as the chain's owner would by hand.")
                .appendInherited(new KeyedCodec<>("Shape", Codec.STRING),
                        (i, v) -> i.shape = v, i -> i.shape, (i, p) -> i.shape = p.shape)
                .documentation("The gather shape to run (Server/ZiggfreedCommon/GatherShapes), one whose On is "
                        + "Step.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigGatherShapeInteraction> getCODEC() {
        return Holder.CODEC;
    }

    /** The shape named, or null when none was. */
    @Nullable
    public String shapeId() {
        return shape == null || shape.isBlank() ? null : shape;
    }

    /** Only the server breaks blocks. */
    @Override
    protected void simulateFirstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        // Server tick only.
    }

    @Override
    protected void firstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        try {
            String id = shapeId();
            CommandBuffer<EntityStore> buffer = ctx.getCommandBuffer();
            Ref<EntityStore> entity = ctx.getEntity();
            if (id != null && buffer != null && entity != null && entity.isValid()) {
                Ref<EntityStore> owner = ctx.getOwningEntity();
                Ref<EntityStore> breaker = owner != null && owner.isValid() ? owner : entity;
                Vector3i point = pointOf(ctx, buffer, entity);
                World world = buffer.getExternalData().getWorld();
                if (point != null && world != null) {
                    Store<EntityStore> store = buffer.getStore();
                    world.execute(() -> {
                        if (breaker.isValid()) {
                            GatherShapes.runStep(store, breaker, id, point);
                        }
                    });
                }
            }
        } catch (Throwable t) {
            SafeLog.fine("[gather] a block break step could not run: " + t.getMessage());
        }
        ctx.getState().state = InteractionState.Finished;
    }

    /** The block the chain hit, else the block its entity stands in; null when neither is known. */
    @Nullable
    private static Vector3i pointOf(@Nonnull InteractionContext ctx, @Nonnull CommandBuffer<EntityStore> buffer,
            @Nonnull Ref<EntityStore> entity) {
        BlockPosition hit = ctx.getTargetBlock();
        if (hit != null) {
            return new Vector3i(hit.x, hit.y, hit.z);
        }
        TransformComponent transform = buffer.getComponent(entity, TransformComponent.getComponentType());
        Vector3d at = transform == null ? null : transform.getPosition();
        return at == null ? null
                : new Vector3i((int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z));
    }
}
