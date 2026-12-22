package com.ziggfreed.common.stats.condition;

import java.time.Instant;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.hypixel.hytale.server.npc.role.support.MarkedEntitySupport;
import com.ziggfreed.common.entity.CreatureOwners;
import com.ziggfreed.common.entity.CreatureTamers;
import com.ziggfreed.common.entity.RoleParameters;
import com.ziggfreed.common.util.Internal;

/**
 * An entity condition: is the entity a wild creature the game itself lets a player tame, and calm toward the one
 * asking? It holds on a creature whose role turns on the game's own taming switch ({@value #TAMEABLE}, read off its
 * role's files through {@link RoleParameters}, so a mod's animal opts in with the same line in its own role file), that
 * nobody has tamed or keeps (in no tamed role, {@link CreatureTamers#inTamedRole}, and owned by no player,
 * {@link CreatureOwners#isOwned}: a companion, a summon, another player's animal), and that is busy with no one else:
 * its target is nobody or the one asking ({@link HitTargets#asker}: the holder of a lead, which asks its conditions for
 * the holder; a wild cow trotting after the food in their hand counts), and it is not hostile toward the one asking (a
 * provoked boar charging them is not one), as the game itself tames only a creature not hostile to the player. With no
 * one asking, its target must be nobody. The game's own wild livestock meet it; a tamed animal, a hostile creature and a
 * creature no taming switch names never do. Registered into the engine's entity condition map as {@value #TYPE_NAME}
 * (R700).
 *
 * <pre>{@code
 * "Lead": { "Creatures": true, "Radius": { "Base": 12 }, "Conditions": [ { "Id": "ZigTameable" } ] }
 * }</pre>
 */
@Internal
public final class ZigTameableCondition extends Condition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigTameable";

    /** The game's own taming switch on a creature role ({@code Template_Animal_Neutral}'s parameter). */
    public static final String TAMEABLE = "IsTameable";

    private static final class Holder {
        static final BuilderCodec<ZigTameableCondition> CODEC = BuilderCodec.builder(
                        ZigTameableCondition.class, ZigTameableCondition::new, Condition.BASE_CODEC)
                .documentation("Holds on a wild creature the game lets a player tame (its role turns on IsTameable), "
                        + "that nobody has tamed or keeps, busy with no one but the one asking and not hostile toward "
                        + "them. Inverse: on any other entity.")
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigTameableCondition> codec() {
        return Holder.CODEC;
    }

    /**
     * Make the engine's entity conditions know this kind when nothing has registered it yet: a consumer's file read
     * before setup (a unit-test JVM, which never runs setup) still decodes. Idempotent.
     */
    public static void ensureKnown() {
        if (Condition.CODEC.getCodecFor(TYPE_NAME) == null) {
            Condition.CODEC.register(TYPE_NAME, ZigTameableCondition.class, codec());
        }
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        return wildAndCalm(componentAccessor, ref, HitTargets.asker());
    }

    /**
     * Is {@code ref} a wild creature the game lets a player tame, kept by nobody, busy with no one but {@code asker}
     * (nobody when null) and not hostile toward {@code asker}? False for a player, a creature no taming switch names,
     * and when it cannot tell. World thread; never throws.
     */
    public static boolean wildAndCalm(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nullable Ref<EntityStore> asker) {
        try {
            if (!ref.isValid()) {
                return false;
            }
            NPCComponent npc = accessor.getComponent(ref, NPCComponent.getComponentType());
            if (npc == null || !RoleParameters.flag(npc.getRoleName(), TAMEABLE)) {
                return false;
            }
            if (CreatureTamers.inTamedRole(accessor, ref) || CreatureOwners.isOwned(accessor, ref)) {
                return false;
            }
            Ref<EntityStore> askerLive = asker != null && asker.isValid() ? asker : null;
            MarkedEntitySupport marked = accessor.getComponent(ref, MarkedEntitySupport.getComponentType());
            Ref<EntityStore> target = marked == null ? null
                    : marked.getMarkedEntityRef(MarkedEntitySupport.DEFAULT_TARGET_SLOT);
            if (target != null && target.isValid() && (askerLive == null || !Nearby.same(target, askerLive))) {
                return false;
            }
            return askerLive == null || !Nearby.hostileToward(accessor, ref, askerLive);
        } catch (Throwable t) {
            return false;
        }
    }
}
