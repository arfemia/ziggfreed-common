package com.ziggfreed.common.world.mend;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.interaction.type.InteractionCtx;
import com.ziggfreed.common.interaction.type.InteractionOutcome;
import com.ziggfreed.common.util.SafeLog;

/**
 * Mends the item in the hand of the one running the chain (the active hotbar slot): {@code Share} of its full
 * durability plus {@code Amount} points, never past full, through the engine's own durability write
 * ({@link MendHeld}). An item with no durability, or one already whole, is left alone and the step fails (so a
 * chain's {@code Failed} branch can answer it).
 *
 * <pre>{@code
 * { "Type": "ZigMendHeld", "Share": 0.05 }   // a twentieth of its durability back
 * }</pre>
 */
public final class ZigMendHeldInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigMendHeld";

    @Nullable protected Double share;
    @Nullable protected Double amount;

    private static final class Holder {
        static final BuilderCodec<ZigMendHeldInteraction> CODEC = BuilderCodec.builder(
                        ZigMendHeldInteraction.class, ZigMendHeldInteraction::new, SimpleInstantInteraction.CODEC)
                .appendInherited(new KeyedCodec<>("Share", Codec.DOUBLE),
                        (i, v) -> i.share = v, i -> i.share, (i, p) -> i.share = p.share)
                .metadata(EditorSchema.defaultValue(0.0))
                .documentation("The share of the item's full durability given back, 0 to 1 (0.05 is a twentieth). "
                        + "0 when unauthored.")
                .add()
                .appendInherited(new KeyedCodec<>("Amount", Codec.DOUBLE),
                        (i, v) -> i.amount = v, i -> i.amount, (i, p) -> i.amount = p.amount)
                .metadata(EditorSchema.defaultValue(0.0))
                .documentation("Durability points given back beside the share. 0 when unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration invokes this. */
    @Nonnull
    public static BuilderCodec<ZigMendHeldInteraction> getCODEC() {
        return Holder.CODEC;
    }

    /** Only the server writes the item; a simulated pass would mend twice. */
    @Override
    protected void simulateFirstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        // Server tick only.
    }

    @Override
    protected void firstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        Ref<EntityStore> holder = InteractionCtx.owner(ctx);
        CommandBuffer<EntityStore> buffer = ctx.getCommandBuffer();
        if (holder == null || !holder.isValid() || buffer == null) {
            InteractionOutcome.skip(ctx);
            return;
        }
        try {
            double mended = MendHeld.mend(buffer, holder, share == null ? 0.0 : share, amount == null ? 0.0 : amount);
            if (mended > 0.0) {
                InteractionOutcome.finished(ctx);
            } else {
                InteractionOutcome.failed(ctx);
            }
        } catch (Throwable t) {
            SafeLog.warn("[mend] " + TYPE_NAME + " could not mend the held item: " + t.getMessage());
            InteractionOutcome.failed(ctx);
        }
    }
}
