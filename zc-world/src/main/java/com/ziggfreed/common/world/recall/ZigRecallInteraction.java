package com.ziggfreed.common.world.recall;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.interaction.type.InteractionCtx;
import com.ziggfreed.common.interaction.type.InteractionOutcome;

/**
 * Sends the player running the chain home ({@link Recalls}): with no {@code Mark}, to where the game would respawn them
 * (their bed, else the world's spawn); with a {@code Mark}, to that mark of theirs, or with {@code SetMark} it marks
 * where they stand instead. Refused while they fight unless {@code InCombat}; a refusal fails the step (so a cast's
 * cost comes back where its Type refunds a failed step) and tells the player why.
 *
 * <pre>{@code
 * { "Type": "ZigRecall" }                                    // to the bed or the spawn
 * { "Type": "ZigRecall", "Mark": "Cave", "SetMark": true }   // mark this spot
 * { "Type": "ZigRecall", "Mark": "Cave" }                    // back to it
 * }</pre>
 */
public final class ZigRecallInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigRecall";

    @Nullable protected String mark;
    @Nullable protected Boolean setMark;
    @Nullable protected Boolean inCombat;

    private static final class Holder {
        static final BuilderCodec<ZigRecallInteraction> CODEC = BuilderCodec.builder(
                        ZigRecallInteraction.class, ZigRecallInteraction::new, SimpleInstantInteraction.CODEC)
                .appendInherited(new KeyedCodec<>("Mark", Codec.STRING),
                        (i, v) -> i.mark = v, i -> i.mark, (i, p) -> i.mark = p.mark)
                .documentation("A mark of the player's own, by id, any case: the step recalls them to it (in the "
                        + "world they stand in), or with SetMark marks where they stand. Unauthored, the step sends "
                        + "them where the game would respawn them: their bed, else the world's spawn.")
                .add()
                .appendInherited(new KeyedCodec<>("SetMark", Codec.BOOLEAN),
                        (i, v) -> i.setMark = v, i -> i.setMark, (i, p) -> i.setMark = p.setMark)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: mark where the player stands as Mark, over any older mark of that id, instead "
                        + "of recalling them. False when unauthored.")
                .add()
                .appendInherited(new KeyedCodec<>("InCombat", Codec.BOOLEAN),
                        (i, v) -> i.inCombat = v, i -> i.inCombat, (i, p) -> i.inCombat = p.inCombat)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: a recall goes even while the player fights. False when unauthored: it is "
                        + "refused then, and the player told.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration invokes this. */
    @Nonnull
    public static BuilderCodec<ZigRecallInteraction> getCODEC() {
        return Holder.CODEC;
    }

    /** Only the server moves a player; a simulated pass would recall twice. */
    @Override
    protected void simulateFirstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        // Server tick only.
    }

    @Override
    protected void firstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        Ref<EntityStore> player = InteractionCtx.owner(ctx);
        if (player == null || !player.isValid() || ctx.getCommandBuffer() == null) {
            InteractionOutcome.skip(ctx);
            return;
        }
        boolean fighting = Boolean.TRUE.equals(inCombat);
        String markId = mark == null || mark.isBlank() ? null : mark.trim();
        Recalls.Outcome outcome;
        if (markId == null) {
            outcome = Recalls.toRespawn(ctx.getCommandBuffer(), player, fighting);
        } else if (Boolean.TRUE.equals(setMark)) {
            outcome = Recalls.mark(ctx.getCommandBuffer(), player, markId);
        } else {
            outcome = Recalls.toMark(ctx.getCommandBuffer(), player, markId, fighting);
        }
        if (outcome == Recalls.Outcome.SENT || outcome == Recalls.Outcome.MARKED) {
            InteractionOutcome.finished(ctx);
        } else {
            InteractionOutcome.failed(ctx);
        }
    }
}
