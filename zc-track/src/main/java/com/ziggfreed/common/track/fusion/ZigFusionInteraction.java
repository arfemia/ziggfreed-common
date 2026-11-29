package com.ziggfreed.common.track.fusion;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.protocol.WaitForDataFrom;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.interaction.type.InteractionCtx;
import com.ziggfreed.common.interaction.type.InteractionOutcome;

/**
 * The library's own press of a fusion: casts the fusion in the player's {@code Slot}th slot that holds one (1 for
 * the first, in slot order), as a native interaction Type any item's chain names, through {@link Fusions#castSlot}
 * (the fused cost paid, the fused cooldown kept in memory, then the chain). For a server whose fusions fuse the game's
 * own interactions; a mod with its own ability buttons casts its fused abilities through those instead.
 *
 * <pre>{@code
 * "Interactions": { "Secondary": { "Interactions": [ { "Type": "ZigFusion", "Slot": 1 } ] } }
 * }</pre>
 *
 * <p>Resolves Failed, telling the player why, when there is no such fusion, it is not ready or it cannot be paid for;
 * deciding that needs the server's answer, hence {@link WaitForDataFrom#Server}.
 */
public final class ZigFusionInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigFusion";

    @Nullable
    private Integer slot;

    /** Lazy holder: an eager codec would class-init {@code Interaction}, which throws outside a live server. */
    private static final class Holder {
        static final BuilderCodec<ZigFusionInteraction> CODEC = BuilderCodec.builder(
                        ZigFusionInteraction.class, ZigFusionInteraction::new, SimpleInstantInteraction.CODEC)
                .appendInherited(new KeyedCodec<>("Slot", Codec.INTEGER, false),
                        (o, v) -> o.slot = v, o -> o.slot, (o, p) -> o.slot = p.slot)
                .documentation("Which of the player's fusions to cast: 1 for the first slot holding one, in slot "
                        + "order (a track's slots by number, the tracks in their own order). 1 when unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration invokes this. */
    @Nonnull
    public static BuilderCodec<ZigFusionInteraction> getCODEC() {
        return Holder.CODEC;
    }

    /** This Type can resolve Failed, so the client waits for the server's state. */
    @Nonnull
    @Override
    public WaitForDataFrom getWaitForDataFrom() {
        return WaitForDataFrom.Server;
    }

    /** Only the server casts. */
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
            PlayerRef player = InteractionCtx.player(ctx, user);
            if (player == null || user == null) {
                return false;
            }
            Fusions.Result result = Fusions.castSlot(user.getStore(), user, slot == null ? 1 : slot);
            if (!result.done()) {
                player.sendMessage(FusionText.refusal(result.status()));
            }
            return result.done();
        });
    }
}
