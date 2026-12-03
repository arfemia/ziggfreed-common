package com.ziggfreed.common.proc;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.interaction.type.InteractionCtx;
import com.ziggfreed.common.interaction.type.InteractionOutcome;

/**
 * A step of any interaction chain that gives back its owner's wait of one proc ({@link ProcAsset}): for a chain a proc
 * ran (its {@code RunInteraction}) that finds, after the proc stamped its wait, that it cannot do what the proc is for
 * (a set of blocks that has no ground to stand on), so the owner may try again at once.
 *
 * <pre>{@code
 * { "Type": "ZigProcRefund", "Proc": "Yourpack_Camp" }
 * }</pre>
 *
 * <p>Silent. A proc with no wait running, or a chain no entity owns, changes nothing and resolves Failed.
 */
public final class ZigProcRefundInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigProcRefund";

    @Nullable protected String proc;

    /** Lazy holder: an eager codec would class-init {@code Interaction}, which throws outside a live server. */
    private static final class Holder {
        static final BuilderCodec<ZigProcRefundInteraction> CODEC = BuilderCodec.builder(
                        ZigProcRefundInteraction.class, ZigProcRefundInteraction::new, SimpleInstantInteraction.CODEC)
                .appendInherited(new KeyedCodec<>("Proc", Codec.STRING, false),
                        (i, v) -> i.proc = v, i -> i.proc, (i, p) -> i.proc = p.proc)
                .metadata(EditorSchema.assetRef(ProcAsset.class))
                .documentation("The proc whose wait the chain's owner gets back, by id. Nothing when unauthored.").add()
                .build();
    }

    /** The codec, built on first call. Only registration invokes this. */
    @Nonnull
    public static BuilderCodec<ZigProcRefundInteraction> codec() {
        return Holder.CODEC;
    }

    /** Only the server holds a proc's wait. */
    @Override
    protected void simulateFirstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        // Server tick only.
    }

    @Override
    protected void firstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        InteractionOutcome.guard(ctx, TYPE_NAME, () -> {
            Ref<EntityStore> owner = InteractionCtx.owner(ctx);
            if (owner == null || !owner.isValid() || proc == null || proc.isBlank()) {
                return false;
            }
            CommandBuffer<EntityStore> buffer = InteractionCtx.buffer(ctx);
            UUIDComponent id = buffer == null ? null
                    : buffer.getStore().getComponent(owner, UUIDComponent.getComponentType());
            if (id == null) {
                return false;
            }
            UUID holder = id.getUuid();
            Procs.refundWait(holder, proc.trim());
            return true;
        });
    }
}
