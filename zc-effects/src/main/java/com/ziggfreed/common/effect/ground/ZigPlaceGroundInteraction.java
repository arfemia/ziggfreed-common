package com.ziggfreed.common.effect.ground;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3fc;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionChain;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.interaction.type.InteractionCtx;
import com.ziggfreed.common.interaction.type.InteractionOutcome;
import com.ziggfreed.common.stats.condition.Nearby;

/**
 * Places a ground zone, mine or trap (a {@code DeployableSpawner}, usually one whose config is
 * {@link ZigGroundConfig}) at the chain's point, owned by the chain's owner:
 *
 * <pre>{@code
 * { "Type": "ZigPlaceGround", "Spawner": "My_Pack_Mine" }
 * }</pre>
 *
 * <p>The point is the chain's hit location (a shot's landing, a pulse's point), else the block it hit, else where the
 * chain's entity stands (a thrown bomb as it bursts). The owner is the chain's owner (the player who threw the bomb),
 * else its entity. A {@code ZigGround} zone whose {@code Requires} or {@code Holder} the owner does not meet places
 * nothing ({@link GroundZones#mayPlace}), silently, and the chain carries on either way; every other rule (the
 * spawner's own {@code MaxLiveCount}, the zone's cap and life) is the deployable's. Always resolves Finished.
 */
public final class ZigPlaceGroundInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigPlaceGround";

    @Nullable
    protected String spawner;

    /** Lazy holder: an eager codec would class-init {@code Interaction}, which throws outside a live server. */
    private static final class Holder {
        static final BuilderCodec<ZigPlaceGroundInteraction> CODEC = BuilderCodec.builder(
                        ZigPlaceGroundInteraction.class, ZigPlaceGroundInteraction::new,
                        SimpleInstantInteraction.CODEC)
                .documentation("Places a ground zone, mine or trap (a DeployableSpawner) at the chain's point, owned "
                        + "by the chain's owner.")
                .appendInherited(new KeyedCodec<>("Spawner", Codec.STRING),
                        (i, v) -> i.spawner = v, i -> i.spawner, (i, p) -> i.spawner = p.spawner)
                .documentation("The DeployableSpawner placed (Server/DeployableSpawners), by id.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigPlaceGroundInteraction> getCODEC() {
        return Holder.CODEC;
    }

    /** The spawner named, or null when none was. */
    @Nullable
    public String spawnerId() {
        return spawner == null || spawner.isBlank() ? null : spawner;
    }

    /** Only the server places. */
    @Override
    protected void simulateFirstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        // Server tick only.
    }

    @Override
    protected void firstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        InteractionOutcome.guard(ctx, TYPE_NAME, () -> {
            CommandBuffer<EntityStore> buffer = InteractionCtx.buffer(ctx);
            Ref<EntityStore> owner = InteractionCtx.owner(ctx);
            if (buffer == null || owner == null || !owner.isValid()) {
                return true;
            }
            GroundZones.place(buffer, owner, spawnerId(), pointOf(ctx, buffer));
            return true;
        });
    }

    /** The chain's hit location, else the centre of the block it hit, else where its entity stands. */
    @Nullable
    private static Vector3d pointOf(@Nonnull InteractionContext ctx, @Nonnull CommandBuffer<EntityStore> buffer) {
        InteractionChain chain = ctx.getChain();
        Vector3fc hit = chain == null || chain.getChainData() == null ? null : chain.getChainData().hitLocation;
        if (hit != null) {
            return new Vector3d(hit.x(), hit.y(), hit.z());
        }
        BlockPosition block = ctx.getTargetBlock();
        if (block != null) {
            return new Vector3d(block.x + 0.5, block.y + 1.0, block.z + 0.5);
        }
        Ref<EntityStore> entity = ctx.getEntity();
        Vector3d at = entity == null || !entity.isValid() ? null : Nearby.positionOf(buffer, entity);
        return at == null ? null : new Vector3d(at);
    }
}
