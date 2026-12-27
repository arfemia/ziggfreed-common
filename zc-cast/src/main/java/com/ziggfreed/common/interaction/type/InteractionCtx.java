package com.ziggfreed.common.interaction.type;

import java.util.UUID;

import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.model.config.Model;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.components.CarriedBlock;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;

/**
 * Null-safe, guarded accessors for the values a custom interaction Type reads out of an {@link
 * InteractionContext}: the firing entity, the chain owner, the Selector-forked target, the
 * command buffer, the held stack, position / eye position / look direction, the world, the
 * player, the entity uuid.
 *
 * <p><b>Owner vs firing entity (engine-verified).</b> A Selector's {@code HitEntity} fork does
 * {@code context.duplicate()} - which carries the ORIGINAL owning/running entity forward
 * unchanged ({@code InteractionContext.java:307-308}) - and then sets the meta-store's target
 * meta, {@code TARGET_ENTITY} among it ({@code SelectInteraction.java:320-327}). So inside a hit leaf, {@link #owner} is the CASTER and
 * {@link #target} is the swept entity. This is the same pair the engine's own {@code
 * DamageEntityInteraction} resolves.
 *
 * <p>Every accessor returns {@code null} rather than throwing: a null context, a missing
 * component, an invalid ref, or any engine throw all degrade to {@code null} plus a guarded
 * FINE. World-thread (component reads).
 */
public final class InteractionCtx {

    /**
     * A standing player's eye height, for an entity whose model gives none. To start a ray at an
     * entity's eye ask {@link #eyeOf} or {@link #eyePosition(InteractionContext, Ref)}, which read its model.
     */
    public static final double DEFAULT_EYE_HEIGHT = 1.6;

    private InteractionCtx() {
    }

    /** The live command buffer for this interaction tick, or null. */
    @Nullable
    public static CommandBuffer<EntityStore> buffer(@Nullable InteractionContext ctx) {
        if (ctx == null) {
            return null;
        }
        try {
            return ctx.getCommandBuffer();
        } catch (Throwable t) {
            SafeLog.fine("[interaction] failed to read command buffer", t);
            return null;
        }
    }

    /** {@code ctx.getEntity()} when valid, else null. */
    @Nullable
    public static Ref<EntityStore> firingEntity(@Nullable InteractionContext ctx) {
        if (ctx == null) {
            return null;
        }
        try {
            Ref<EntityStore> entity = ctx.getEntity();
            return entity != null && entity.isValid() ? entity : null;
        } catch (Throwable t) {
            SafeLog.fine("[interaction] failed to read firing entity", t);
            return null;
        }
    }

    /** {@code ctx.getOwningEntity()} when valid, else {@link #firingEntity}, else null. */
    @Nullable
    public static Ref<EntityStore> owner(@Nullable InteractionContext ctx) {
        if (ctx == null) {
            return null;
        }
        try {
            Ref<EntityStore> owning = ctx.getOwningEntity();
            if (owning != null && owning.isValid()) {
                return owning;
            }
        } catch (Throwable t) {
            SafeLog.fine("[interaction] failed to read owning entity", t);
        }
        return firingEntity(ctx);
    }

    /** {@code ctx.getTargetEntity()} (the {@code TARGET_ENTITY} meta) when valid, else null. */
    @Nullable
    public static Ref<EntityStore> target(@Nullable InteractionContext ctx) {
        if (ctx == null) {
            return null;
        }
        try {
            Ref<EntityStore> target = ctx.getTargetEntity();
            return target != null && target.isValid() ? target : null;
        } catch (Throwable t) {
            SafeLog.fine("[interaction] failed to read target entity", t);
            return null;
        }
    }

    /** The held item stack for this interaction, or null. */
    @Nullable
    public static ItemStack heldItem(@Nullable InteractionContext ctx) {
        if (ctx == null) {
            return null;
        }
        try {
            return ctx.getHeldItem();
        } catch (Throwable t) {
            SafeLog.fine("[interaction] failed to read held item", t);
            return null;
        }
    }

    /**
     * Whether the firing entity is carrying a block right now.
     *
     * <p>Worth asking before reading anything off the held item's interaction map: while a block is
     * carried the engine resolves a pressed input against the carried item's SEPARATE carry map
     * instead, so the ordinary map answers with moves that cannot currently run.
     */
    public static boolean isCarryingBlock(@Nullable InteractionContext ctx) {
        Ref<EntityStore> ref = firingEntity(ctx);
        CommandBuffer<EntityStore> buffer = buffer(ctx);
        if (ref == null || buffer == null) {
            return false;
        }
        try {
            return buffer.getComponent(ref, CarriedBlock.getComponentType()) != null;
        } catch (Throwable t) {
            SafeLog.fine("[interaction] failed to read carried block", t);
            return false;
        }
    }

    /** {@code buffer(ctx).getExternalData().getWorld()}. */
    @Nullable
    public static World world(@Nullable InteractionContext ctx) {
        CommandBuffer<EntityStore> buffer = buffer(ctx);
        if (buffer == null) {
            return null;
        }
        try {
            EntityStore externalData = buffer.getExternalData();
            return externalData != null ? externalData.getWorld() : null;
        } catch (Throwable t) {
            SafeLog.fine("[interaction] failed to resolve world", t);
            return null;
        }
    }

    /**
     * The {@code PlayerRef} COMPONENT on {@code ref} (never the deprecated {@code
     * Player.getPlayerRef()}).
     */
    @Nullable
    public static PlayerRef player(@Nullable InteractionContext ctx, @Nullable Ref<EntityStore> ref) {
        CommandBuffer<EntityStore> buffer = buffer(ctx);
        if (buffer == null || ref == null || !ref.isValid()) {
            return null;
        }
        try {
            return buffer.getComponent(ref, PlayerRef.getComponentType());
        } catch (Throwable t) {
            SafeLog.fine("[interaction] failed to read PlayerRef component", t);
            return null;
        }
    }

    /** The {@code UUIDComponent} uuid on {@code ref}. */
    @Nullable
    public static UUID entityId(@Nullable InteractionContext ctx, @Nullable Ref<EntityStore> ref) {
        CommandBuffer<EntityStore> buffer = buffer(ctx);
        if (buffer == null || ref == null || !ref.isValid()) {
            return null;
        }
        try {
            UUIDComponent component = buffer.getComponent(ref, UUIDComponent.getComponentType());
            return component != null ? component.getUuid() : null;
        } catch (Throwable t) {
            SafeLog.fine("[interaction] failed to read UUIDComponent", t);
            return null;
        }
    }

    /**
     * A DEFENSIVE COPY of {@code TransformComponent.getPosition()} (the engine returns the live
     * vector).
     */
    @Nullable
    public static Vector3d position(@Nullable InteractionContext ctx, @Nullable Ref<EntityStore> ref) {
        return positionOf(buffer(ctx), ref);
    }

    /** {@link #position} through any accessor, for a read made outside a running chain. */
    @Nullable
    public static Vector3d positionOf(@Nullable ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> ref) {
        if (accessor == null || ref == null || !ref.isValid()) {
            return null;
        }
        try {
            TransformComponent transform = accessor.getComponent(ref, TransformComponent.getComponentType());
            if (transform == null) {
                return null;
            }
            Vector3d live = transform.getPosition();
            return live != null ? new Vector3d(live) : null;
        } catch (Throwable t) {
            SafeLog.fine("[interaction] failed to read position", t);
            return null;
        }
    }

    /** {@link #eyeOf} over this interaction's own buffer: where {@code ref}'s eye is now. */
    @Nullable
    public static Vector3d eyePosition(@Nullable InteractionContext ctx, @Nullable Ref<EntityStore> ref) {
        return eyeOf(buffer(ctx), ref);
    }

    /**
     * Where {@code ref}'s eye is now, as a fresh vector: its position raised by its own model's eye height, so
     * a crouching, sliding, sitting or sleeping body looks from where the game puts its eye, one held down by
     * a low ceiling from its crouch, and a creature from its own height. A model that gives no eye height counts
     * as {@link #DEFAULT_EYE_HEIGHT}. Null when the entity is gone or has no position. The one place a ray from
     * an entity's eye takes its start.
     */
    @Nullable
    public static Vector3d eyeOf(@Nullable ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> ref) {
        if (accessor == null || ref == null || !ref.isValid()) {
            return null;
        }
        try {
            TransformComponent transform = accessor.getComponent(ref, TransformComponent.getComponentType());
            Vector3d feet = transform != null ? transform.getPosition() : null;
            if (feet == null) {
                return null;
            }
            ModelComponent component = accessor.getComponent(ref, ModelComponent.getComponentType());
            Model model = component != null ? component.getModel() : null;
            double height = DEFAULT_EYE_HEIGHT;
            if (model != null) {
                MovementStatesComponent movement =
                        accessor.getComponent(ref, MovementStatesComponent.getComponentType());
                MovementStates states = movement != null ? movement.getMovementStates() : null;
                height = eyeHeight(model.getEyeHeight(), model.getEyeHeight(ref, accessor),
                        model.getCrouchOffset(), states != null && states.forcedCrouching);
            }
            return new Vector3d(feet.x, feet.y + height, feet.z);
        } catch (Throwable t) {
            SafeLog.fine("[interaction] failed to read eye position", t);
            return null;
        }
    }

    /**
     * The eye height to use from a model's {@code standing} height and the engine's height for the pose it holds,
     * {@code posed}: that one, never under the feet, or {@link #DEFAULT_EYE_HEIGHT} when the model gives no
     * standing height. A body a low ceiling keeps down ({@code forcedCrouch}) takes the model's own {@code
     * crouchOffset} instead: the engine's body box counts that as a crouch and its eye height does not.
     */
    static double eyeHeight(double standing, double posed, double crouchOffset, boolean forcedCrouch) {
        if (standing <= 0.0) {
            return DEFAULT_EYE_HEIGHT;
        }
        return Math.max(0.0, forcedCrouch ? standing + crouchOffset : posed);
    }

    /**
     * {@link #position} raised by {@code eyeHeight} on Y, a height the caller chooses (a chest). Negative
     * eyeHeight is clamped to 0. For the eye itself use {@link #eyePosition(InteractionContext, Ref)}.
     */
    @Nullable
    public static Vector3d eyePosition(@Nullable InteractionContext ctx, @Nullable Ref<EntityStore> ref, double eyeHeight) {
        Vector3d pos = position(ctx, ref);
        if (pos == null) {
            return null;
        }
        double clamped = Math.max(0.0, eyeHeight);
        pos.y += clamped;
        return pos;
    }

    /**
     * A DEFENSIVE COPY of {@code HeadRotation.getDirection()}; null when the entity has no
     * HeadRotation.
     */
    @Nullable
    public static Vector3d lookDirection(@Nullable InteractionContext ctx, @Nullable Ref<EntityStore> ref) {
        return lookOf(buffer(ctx), ref);
    }

    /** {@link #lookDirection} through any accessor, for a read made outside a running chain. */
    @Nullable
    public static Vector3d lookOf(@Nullable ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> ref) {
        if (accessor == null || ref == null || !ref.isValid()) {
            return null;
        }
        try {
            HeadRotation headRotation = accessor.getComponent(ref, HeadRotation.getComponentType());
            if (headRotation == null) {
                return null;
            }
            Vector3d live = headRotation.getDirection();
            return live != null ? new Vector3d(live) : null;
        } catch (Throwable t) {
            SafeLog.fine("[interaction] failed to read look direction", t);
            return null;
        }
    }
}
