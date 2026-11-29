package com.ziggfreed.common.effect.control;

import java.util.List;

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
import com.ziggfreed.common.stats.condition.ConditionalStats;

/**
 * An order to creatures, from any chain (an item's use, an ability's body, a proc's RunInteraction): come to the
 * chain's owner, follow them a while, go home, take this spot as home, stop fleeing, have the creatures near them
 * forget them. Whom it reaches and what it orders are {@link CreatureLeads}' one shape, also a proc's {@code Lead}
 * action. Registered into the engine's interaction map as {@value #TYPE_NAME} (R700).
 *
 * <pre>{@code
 * { "Type": "ZigLead", "Owned": true, "Radius": 24, "Come": true }
 * }</pre>
 */
public final class ZigLeadInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigLead";

    @Nullable protected Boolean target;
    @Nullable protected Boolean owned;
    @Nullable protected Boolean tamed;
    @Nullable protected Double radius;
    @Nullable protected String around;
    @Nullable protected Integer max;
    @Nullable protected Boolean come;
    @Nullable protected Double followSeconds;
    @Nullable protected Boolean home;
    @Nullable protected Boolean markHome;
    @Nullable protected Double calmSeconds;
    @Nullable protected Boolean forget;

    /** Lazy holder: an eager codec would class-init {@code Interaction}, which throws outside a live server. */
    private static final class Holder {
        static final BuilderCodec<ZigLeadInteraction> CODEC = BuilderCodec.builder(
                        ZigLeadInteraction.class, ZigLeadInteraction::new, SimpleInstantInteraction.CODEC)
                .documentation("An order to creatures: the chain's target, the creatures acting for the chain's owner "
                        + "or every tamed one in reach come, follow a while, go home, take a new home, calm down or "
                        + "are forgotten by those around them.")
                .appendInherited(new KeyedCodec<>("Target", Codec.BOOLEAN), (i, v) -> i.target = v, i -> i.target,
                        (i, p) -> i.target = p.target)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the chain's target, when it is a creature. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Owned", Codec.BOOLEAN), (i, v) -> i.owned = v, i -> i.owned,
                        (i, p) -> i.owned = p.owned)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the creatures acting for the chain's owner within Radius (their companions, "
                        + "summons and the animals they tamed). False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Tamed", Codec.BOOLEAN), (i, v) -> i.tamed = v, i -> i.tamed,
                        (i, p) -> i.tamed = p.tamed)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: every tamed creature within Radius, anyone's, the owner's own first. False when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Radius", Codec.DOUBLE), (i, v) -> i.radius = v, i -> i.radius,
                        (i, p) -> i.radius = p.radius)
                .metadata(EditorSchema.defaultValue(CreatureLeads.DEFAULT_RADIUS))
                .documentation("How far Owned and Tamed reach, in blocks, never past 64. 16 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Around", Codec.STRING), (i, v) -> i.around = v, i -> i.around,
                        (i, p) -> i.around = p.around)
                .metadata(EditorSchema.oneOfDocumented(
                        "Holder", "Centred on the chain's owner",
                        "Target", "Centred on the chain's target"))
                .documentation("Where Radius is centred. Holder when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Max", Codec.INTEGER), (i, v) -> i.max = v, i -> i.max,
                        (i, p) -> i.max = p.max)
                .metadata(EditorSchema.defaultValue((long) CreatureLeads.DEFAULT_MAX))
                .documentation("The most it reaches, never past 32. 16 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Come", Codec.BOOLEAN), (i, v) -> i.come = v, i -> i.come,
                        (i, p) -> i.come = p.come)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: each makes its way to the chain's owner (its leash point set at their feet). "
                        + "False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("FollowSeconds", Codec.DOUBLE), (i, v) -> i.followSeconds = v,
                        i -> i.followSeconds, (i, p) -> i.followSeconds = p.followSeconds)
                .metadata(EditorSchema.defaultValue(0.0))
                .documentation("Seconds each keeps following the chain's owner, then goes back to where it was "
                        + "leashed, never past 600. 0 when unauthored: no follow.").add()
                .appendInherited(new KeyedCodec<>("Home", Codec.BOOLEAN), (i, v) -> i.home = v, i -> i.home,
                        (i, p) -> i.home = p.home)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: each goes back to its home, the leash point it had before an order moved it. "
                        + "False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("MarkHome", Codec.BOOLEAN), (i, v) -> i.markHome = v,
                        i -> i.markHome, (i, p) -> i.markHome = p.markHome)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the chain's owner's spot becomes each one's home (its leash point, saved with "
                        + "the creature). False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("CalmSeconds", Codec.DOUBLE), (i, v) -> i.calmSeconds = v,
                        i -> i.calmSeconds, (i, p) -> i.calmSeconds = p.calmSeconds)
                .metadata(EditorSchema.defaultValue(0.0))
                .documentation("Seconds each stops fleeing or charging: its target let go and kept clear, never past "
                        + "600. 0 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Forget", Codec.BOOLEAN), (i, v) -> i.forget = v, i -> i.forget,
                        (i, p) -> i.forget = p.forget)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the creatures near each one stop targeting it and forget it. False when "
                        + "unauthored.").add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigLeadInteraction> getCODEC() {
        return Holder.CODEC;
    }

    /** Whom it reaches, as written. */
    @Nonnull
    CreatureLeads.Reach reach() {
        return new CreatureLeads.Reach(Boolean.TRUE.equals(target), Boolean.TRUE.equals(owned),
                Boolean.TRUE.equals(tamed), radius == null ? CreatureLeads.DEFAULT_RADIUS : radius,
                around != null && around.trim().equalsIgnoreCase("Target"),
                max == null ? CreatureLeads.DEFAULT_MAX : max);
    }

    /** What it orders, as written. */
    @Nonnull
    CreatureLeads.Order order() {
        return new CreatureLeads.Order(Boolean.TRUE.equals(come), followSeconds == null ? 0.0 : followSeconds,
                Boolean.TRUE.equals(home), Boolean.TRUE.equals(markHome), calmSeconds == null ? 0.0 : calmSeconds,
                Boolean.TRUE.equals(forget));
    }

    /** Only the server orders creatures. */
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
            Ref<EntityStore> holder = InteractionCtx.owner(ctx);
            if (buffer == null || holder == null || !holder.isValid()) {
                return false;
            }
            List<Ref<EntityStore>> creatures = CreatureLeads.select(buffer, holder, InteractionCtx.target(ctx),
                    reach(), ConditionalStats.now(buffer));
            CreatureLeads.give(buffer, holder, creatures, order());
            return true;
        });
    }
}
