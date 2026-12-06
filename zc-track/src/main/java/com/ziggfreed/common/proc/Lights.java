package com.ziggfreed.common.proc;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.protocol.ColorLight;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.DespawnComponent;
import com.hypixel.hytale.server.core.modules.entity.component.DynamicLight;
import com.hypixel.hytale.server.core.modules.entity.component.Intangible;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.tracker.NetworkId;
import com.hypixel.hytale.server.core.modules.time.TimeResource;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.stats.condition.Nearby;

/**
 * The lights talents give, each the engine's own {@code DynamicLight} (the light a dropped torch carries), never a
 * block placed: a held effect's {@code Light} shines on its holder while it is on (and, with {@code Reach}, on each
 * ally it reaches, a moment at a time), the brightest of a holder's held lights winning; a proc's {@code Light} sets
 * one at a point for its seconds, on a bare entity of its own (seen by every player near, touching nothing, never
 * saved) that the engine's own despawn takes away. Only a light this class put on a player is ever taken off one, so a
 * light something else gave them stands. World thread.
 */
final class Lights {

    /** How long a light an aura put on an ally lasts unless topped up. */
    static final long REACH_NANOS = 1_500_000_000L;

    /** Each player this class lit, and the light it put on them, with when an ally's lapses (-1: their own). */
    private static final Map<Ref<EntityStore>, Lit> LIT = new ConcurrentHashMap<>();

    private record Lit(@Nonnull ColorLight light, long untilNanos) {
    }

    private Lights() {
    }

    /** The radius {@code spec} shines at for {@code context}'s holder. */
    static double radiusOf(@Nonnull LightSpec spec, @Nonnull FactorContext context) {
        return spec.radius() == null ? LightSpec.DEFAULT_RADIUS : Procs.evaluate(spec.radius(), context);
    }

    /**
     * Settle {@code holder}'s own held light after a held-effect pass: {@code wanted} the brightest any of their held
     * lights asks this pass (null: none), and each of {@code reached} (the allies an aura with a light reached) lit a
     * moment more with {@code reachLight} unless they shine their own.
     */
    static void settle(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nullable ColorLight wanted, @Nonnull List<Ref<EntityStore>> reached, @Nullable ColorLight reachLight,
            long nanos) {
        Lit lit = LIT.get(holder);
        if (wanted != null) {
            if (lit == null || lit.untilNanos() >= 0 || !same(lit.light(), wanted)) {
                if (shine(accessor, holder, wanted, lit != null)) {
                    LIT.put(holder, new Lit(wanted, -1L));
                }
            }
        } else if (lit != null && lit.untilNanos() < 0) {
            darken(accessor, holder);
        }
        if (reachLight == null) {
            return;
        }
        for (Ref<EntityStore> ally : reached) {
            Lit theirs = LIT.get(ally);
            if (theirs != null && theirs.untilNanos() < 0) {
                continue;
            }
            if (theirs == null && accessor.getComponent(ally, DynamicLight.getComponentType()) != null) {
                continue;
            }
            if (theirs == null || !same(theirs.light(), reachLight)) {
                if (!shine(accessor, ally, reachLight, theirs != null)) {
                    continue;
                }
            }
            LIT.put(ally, new Lit(reachLight, nanos + REACH_NANOS));
        }
    }

    /** On {@code ref}'s own holder pass: an ally's light from an aura that stopped reaching them goes out. */
    static void sweep(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref, long nanos) {
        Lit lit = LIT.get(ref);
        if (lit != null && lit.untilNanos() >= 0 && nanos >= lit.untilNanos()) {
            darken(accessor, ref);
        }
    }

    /** Forget an entity that left its store. */
    static void forget(@Nonnull Ref<EntityStore> ref) {
        LIT.remove(ref);
    }

    /**
     * A proc's {@code Light} action: set {@code spec}'s light at {@code at} for its seconds, on a bare entity of its own
     * the engine's despawn takes away. Nothing for a light of no radius or no time.
     */
    static void place(@Nonnull ProcMoment moment, @Nonnull LightSpec spec, @Nonnull FactorContext context,
            @Nonnull Vector3d at) {
        double radius = radiusOf(spec, context);
        double seconds = spec.seconds() == null ? LightSpec.DEFAULT_SECONDS : Procs.evaluate(spec.seconds(), context);
        seconds = Math.min(LightSpec.SECONDS_CAP, seconds);
        if (!(radius > 0.0) || !(seconds > 0.0)) {
            return;
        }
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        TimeResource time = accessor.getResource(TimeResource.getResourceType());
        if (time == null) {
            return;
        }
        Holder<EntityStore> holder = EntityStore.REGISTRY.newHolder();
        holder.addComponent(NetworkId.getComponentType(), new NetworkId(accessor.getExternalData().takeNextNetworkId()));
        holder.addComponent(TransformComponent.getComponentType(),
                new TransformComponent(new Vector3d(at), new Rotation3f(0f, 0f, 0f)));
        holder.addComponent(DynamicLight.getComponentType(), new DynamicLight(spec.light(radius)));
        holder.addComponent(DespawnComponent.getComponentType(), DespawnComponent.despawnInSeconds(time,
                (float) seconds));
        holder.addComponent(Intangible.getComponentType(), Intangible.INSTANCE);
        holder.ensureComponent(UUIDComponent.getComponentType());
        holder.ensureComponent(EntityStore.REGISTRY.getNonSerializedComponentType());
        accessor.addEntity(holder, AddReason.SPAWN);
    }

    /**
     * Where a proc's light at a point goes on {@code moment}: where a missed projectile landed, else the block a hand
     * press was made at, else the target's spot with {@code OnTarget}, else the holder's feet; null when none can be
     * read.
     */
    @Nullable
    static Vector3d pointOf(@Nonnull ProcMoment moment, @Nonnull LightSpec spec) {
        if (moment.trigger() == ProcTrigger.PROJECTILE_MISS) {
            ProjectileMisses.Answer answer = ProjectileMisses.answer();
            if (answer != null && answer.at() != null) {
                return new Vector3d(answer.at()).add(0.0, 0.5, 0.0);
            }
        }
        if (!spec.onTarget() && moment.trigger() == ProcTrigger.HAND_USE) {
            // A press at a block shines at that block (the campfire fed), not at the holder's feet.
            HandUses.Press press = HandUses.answering();
            BlockPosition block = press == null ? null : press.block();
            if (block != null) {
                return new Vector3d(block.x + 0.5, block.y + 1.0, block.z + 0.5);
            }
        }
        Ref<EntityStore> on = spec.onTarget() ? moment.target() : moment.holder();
        Vector3d at = on == null || !on.isValid() ? null : Nearby.positionOf(moment.accessor(), on);
        return at == null ? null : new Vector3d(at).add(0.0, 1.0, 0.0);
    }

    /** Put {@code light} on {@code ref}, over the one this class put there before ({@code replacing}). */
    private static boolean shine(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull ColorLight light, boolean replacing) {
        try {
            DynamicLight current = accessor.getComponent(ref, DynamicLight.getComponentType());
            if (current != null) {
                if (!replacing) {
                    return false;
                }
                current.setColorLight(new ColorLight(light));
                return true;
            }
            accessor.putComponent(ref, DynamicLight.getComponentType(), new DynamicLight(new ColorLight(light)));
            return true;
        } catch (Throwable t) {
            Procs.failed("a held light", t);
            return false;
        }
    }

    /** Take the light this class put on {@code ref} off. */
    private static void darken(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref) {
        LIT.remove(ref);
        try {
            if (accessor.getComponent(ref, DynamicLight.getComponentType()) != null) {
                accessor.tryRemoveComponent(ref, DynamicLight.getComponentType());
            }
        } catch (Throwable t) {
            Procs.failed("a held light going out", t);
        }
    }

    private static boolean same(@Nonnull ColorLight a, @Nonnull ColorLight b) {
        return a.radius == b.radius && a.red == b.red && a.green == b.green && a.blue == b.blue;
    }
}
