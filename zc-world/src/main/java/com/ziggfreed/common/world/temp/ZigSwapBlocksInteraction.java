package com.ziggfreed.common.world.temp;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector4d;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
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
import com.ziggfreed.common.world.BlockAsk;

/**
 * Swaps the blocks around where a chain landed for a while ({@link BlockSwaps}): at the chain's hit location (the
 * point a shot struck or landed, which a projectile's hit and miss both carry; a press on a block, the point on the
 * face pressed, so a swap meant to take the pressed block reaches it with Down 1 and a Radius of 1), else the entity it
 * targets, else the one running it, for the player running it.
 *
 * <pre>{@code
 * { "Type": "ZigSwapBlocks", "Swap": { "Fluids": [ "Water*" ], "To": "Rock_Ice", "Surface": true, "Radius": 1.5,
 *   "Down": 1 }, "Seconds": 8 }
 * }</pre>
 *
 * <p>It never holds the chain and never fails it: the cells change from a world task once the step has run, each as
 * {@link BlockSwaps} asks (the build rules, a claim, an instance, nobody standing there), and a step that swaps nothing
 * simply did nothing.
 */
public final class ZigSwapBlocksInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigSwapBlocks";

    /** How long a swap lasts unless written, in seconds. */
    public static final double DEFAULT_SECONDS = 6.0;

    /** The longest a swap from this step lasts, whatever {@code Seconds} says. */
    public static final double SECONDS_CAP = 120.0;

    @Nullable protected BlockSwap swap;
    @Nullable protected Double seconds;
    @Nullable protected Boolean inInstances;

    /** Lazy holder: an eager codec would class-init {@code Interaction}, which throws outside a live server. */
    private static final class Holder {
        static final BuilderCodec<ZigSwapBlocksInteraction> CODEC = BuilderCodec.builder(
                        ZigSwapBlocksInteraction.class, ZigSwapBlocksInteraction::new, SimpleInstantInteraction.CODEC)
                .appendInherited(new KeyedCodec<>("Swap", BlockSwap.CODEC),
                        (i, v) -> i.swap = v, i -> i.swap, (i, p) -> i.swap = p.swap)
                .documentation("What the swap takes (Fluids, Families), what it puts in their place (To) and how far "
                        + "around the point it reaches (Radius, Down, Up, Max). Nothing is swapped when unauthored.")
                .add()
                .appendInherited(new KeyedCodec<>("Seconds", Codec.DOUBLE),
                        (i, v) -> i.seconds = v, i -> i.seconds, (i, p) -> i.seconds = p.seconds)
                .metadata(EditorSchema.defaultValue(DEFAULT_SECONDS))
                .documentation("How long the cells stay swapped before they come back as they were, in seconds, never "
                        + "past 120. 6 when unauthored.")
                .add()
                .appendInherited(new KeyedCodec<>("InInstances", Codec.BOOLEAN),
                        (i, v) -> i.inInstances = v, i -> i.inInstances, (i, p) -> i.inInstances = p.inInstances)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: it may swap in an instance world (a dungeon, an event run). False when "
                        + "unauthored: nothing is swapped there.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration invokes this. */
    @Nonnull
    public static BuilderCodec<ZigSwapBlocksInteraction> getCODEC() {
        return Holder.CODEC;
    }

    /** The swap's length in milliseconds, held to [0, {@value #SECONDS_CAP}] seconds. Pure. */
    static long lifeMs(@Nullable Double seconds) {
        double s = seconds == null || !Double.isFinite(seconds) ? DEFAULT_SECONDS : seconds;
        return (long) (Math.max(0.0, Math.min(SECONDS_CAP, s)) * 1000.0);
    }

    /** Only the server changes blocks; a simulated pass would swap twice. */
    @Override
    protected void simulateFirstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        // Server tick only.
    }

    @Override
    protected void firstRun(@Nonnull InteractionType interactionType, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        BlockSwap what = swap;
        Ref<EntityStore> placer = InteractionCtx.owner(ctx);
        World world = InteractionCtx.world(ctx);
        Vector3d centre = what == null || placer == null ? null : centreOf(ctx, placer);
        if (what == null || placer == null || world == null || centre == null) {
            InteractionOutcome.skip(ctx);
            return;
        }
        long life = lifeMs(seconds);
        boolean allowInstance = Boolean.TRUE.equals(inInstances);
        CommandBuffer<EntityStore> buffer = InteractionCtx.buffer(ctx);
        if (buffer != null) {
            // The family's one check (BlockAsk) at the centre, now: in the Forgotten Temple, an instance not allowed, or
            // on a claim the runner may not build in, the swap changes nothing, so the step is skipped and said.
            BlockAsk.Refusal refusal = BlockAsk.ask(world, placer, buffer, BlockAsk.Act.PLACE, null,
                    (int) Math.floor(centre.x), (int) Math.floor(centre.y), (int) Math.floor(centre.z), allowInstance);
            if (refusal.refuses()) {
                BlockAsk.tell(buffer, placer, refusal);
                InteractionOutcome.skip(ctx);
                return;
            }
        }
        // The place event and the block writes run outside any system's tick.
        world.execute(() -> {
            try {
                if (placer.isValid()) {
                    BlockSwaps.around(world, placer, world.getEntityStore().getStore(), centre, what, life,
                            allowInstance);
                }
            } catch (Throwable t) {
                SafeLog.warn("[temp] " + TYPE_NAME + " could not swap its blocks: " + t.getMessage());
            }
        });
        InteractionOutcome.finished(ctx);
    }

    /** The chain's hit location, else its target's feet, else the runner's. */
    @Nullable
    private static Vector3d centreOf(@Nonnull InteractionContext ctx, @Nonnull Ref<EntityStore> placer) {
        try {
            Vector4d at = ctx.getMetaStore().getMetaObject(Interaction.HIT_LOCATION);
            if (at != null) {
                return new Vector3d(at.x, at.y, at.z);
            }
        } catch (Throwable t) {
            SafeLog.fine("[temp] " + TYPE_NAME + ": the hit location could not be read: " + t.getMessage());
        }
        Ref<EntityStore> target = InteractionCtx.target(ctx);
        Vector3d there = target != null ? InteractionCtx.position(ctx, target) : null;
        return there != null ? there : InteractionCtx.position(ctx, placer);
    }
}
