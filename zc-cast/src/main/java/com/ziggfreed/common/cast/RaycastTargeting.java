package com.ziggfreed.common.cast;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import org.joml.Vector2d;
import org.joml.Vector3d;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.server.core.modules.collision.CollisionMath;
import com.hypixel.hytale.server.core.modules.entity.component.BoundingBox;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.selector.Selector;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * Shared entity-raycast picking for any archetype that wants ray-targeted entity
 * selection (a projectile, a raycast DOT, a mark, a beam, a chain-lightning, ...).
 *
 * <p>One pick, {@link #pick}, with two short forms: {@link #pickClosest} returns the single
 * nearest hit by ray-parameter t, {@link #pickPiercing} returns all hits sorted closest-first
 * (capped by {@code maxHits}). All honor caster exclusion via index match.
 *
 * <p>{@code inflateRadius} only widens the broad-phase {@link Selector} search - the
 * narrow-phase {@link CollisionMath#intersectRayAABB} test is always against the
 * candidate's actual bounding box. Pass {@code 0} when you want a strict ray
 * (single-target picks); pass a damage radius when you want grazing shots to register
 * against entities slightly off-axis.
 *
 * <p><b>Walls.</b> A pick sees through blocks unless {@code stopAtBlocks} is passed as true. Then the
 * ray ends where it first enters a solid block's real shape. An open doorway and the space over a half
 * block or a fence are clear. A closed door, a window and a thin pane stop it, and so do a fence and a
 * ladder: each is one panel the full width of its cell, with no gap between its bars. A shape the ray
 * starts inside never stops it. {@link #clearDistance} is that test on its own, and {@link #reaches}
 * asks it from one point to one entity, for a jump from foe to foe.
 *
 * <p>Stateless static utility; world-thread (reads {@code BoundingBox} +
 * {@code TransformComponent} off the store via the {@link Selector}, and blocks off the world's loaded
 * chunk sections when walls count).
 */
public final class RaycastTargeting {

    /** Two points no further apart than this are the same place, so a body against a block is not behind it. */
    private static final double TOUCHING = 1.0e-6;

    private RaycastTargeting() {}

    /**
     * Single closest entity along the ray, caster excluded. Returns null when
     * nothing intersects. Sees through blocks.
     */
    @Nullable
    public static Ref<EntityStore> pickClosest(@Nonnull Store<EntityStore> store,
                                               @Nonnull Ref<EntityStore> casterRef,
                                               @Nonnull Vector3d eyePos,
                                               @Nonnull Vector3d direction,
                                               double maxDistance) {
        return pickClosest(store, casterRef, eyePos, direction, maxDistance, false);
    }

    /** {@link #pickClosest(Store, Ref, Vector3d, Vector3d, double)}, ending at the first wall when {@code stopAtBlocks}. */
    @Nullable
    public static Ref<EntityStore> pickClosest(@Nonnull Store<EntityStore> store,
                                               @Nonnull Ref<EntityStore> casterRef,
                                               @Nonnull Vector3d eyePos,
                                               @Nonnull Vector3d direction,
                                               double maxDistance,
                                               boolean stopAtBlocks) {
        List<Hit> hits = pick(store, casterRef, eyePos, direction, maxDistance, 0.0, 1, stopAtBlocks).hits();
        return hits.isEmpty() ? null : hits.get(0).ref;
    }

    /**
     * All entity hits along the ray sorted by ray-parameter t ascending, capped
     * at {@code maxHits}. {@code inflateRadius} widens the broad-phase
     * {@link Selector} radius so wide-AABB targets slightly off-axis still
     * become candidates. Sees through blocks: {@link #pick} is the form that can stop at them.
     */
    @Nonnull
    public static List<Hit> pickPiercing(@Nonnull Store<EntityStore> store,
                                         @Nonnull Ref<EntityStore> casterRef,
                                         @Nonnull Vector3d eyePos,
                                         @Nonnull Vector3d direction,
                                         double maxDistance,
                                         double inflateRadius,
                                         int maxHits) {
        return pick(store, casterRef, eyePos, direction, maxDistance, inflateRadius, maxHits, false).hits();
    }

    /**
     * The pick both short forms make, and how far its ray went. With {@code stopAtBlocks} nothing past the
     * first solid block is hit and {@link Pick#reach()} is the distance to that block; without it no block
     * is read and the reach is {@code maxDistance}.
     */
    @Nonnull
    public static Pick pick(@Nonnull Store<EntityStore> store,
                            @Nonnull Ref<EntityStore> casterRef,
                            @Nonnull Vector3d eyePos,
                            @Nonnull Vector3d direction,
                            double maxDistance,
                            double inflateRadius,
                            int maxHits,
                            boolean stopAtBlocks) {
        double reach = stopAtBlocks ? clearDistance(store, eyePos, direction, maxDistance) : maxDistance;
        List<Hit> met = new ArrayList<>();
        if (maxHits <= 0) return new Pick(met, reach);
        Vector2d minMax = new Vector2d();
        // The search covers the whole ray, never only the part before the wall: it finds an entity by where it
        // stands, so a short search would miss a wide body that reaches back over the wall's near side.
        Vector3d searchCenter = new Vector3d(
                eyePos.x + direction.x * maxDistance * 0.5,
                eyePos.y + direction.y * maxDistance * 0.5,
                eyePos.z + direction.z * maxDistance * 0.5);
        double searchRadius = maxDistance * 0.6 + Math.max(0.0, inflateRadius);
        Selector.selectNearbyEntities(store, searchCenter, searchRadius, candidate -> {
            BoundingBox bb = store.getComponent(candidate, BoundingBox.getComponentType());
            if (bb == null) return;
            TransformComponent t = store.getComponent(candidate, TransformComponent.getComponentType());
            if (t == null) return;
            Vector3d ePos = t.getPosition();
            if (CollisionMath.intersectRayAABB(eyePos, direction,
                    ePos.x, ePos.y, ePos.z,
                    bb.getBoundingBox(), minMax)) {
                met.add(new Hit(candidate, minMax.x, ePos.x, ePos.y, ePos.z));
            }
        }, candidate -> candidate.getIndex() != casterRef.getIndex());
        return new Pick(reduce(met, reach, maxHits), reach);
    }

    /** The entities met no further out than {@code reach}, nearest first (a tie keeps the order met), at most {@code maxHits}. */
    @Nonnull
    static List<Hit> reduce(@Nonnull List<Hit> met, double reach, int maxHits) {
        List<Hit> hits = new ArrayList<>(met.size());
        for (Hit hit : met) {
            if (hit.rayT >= 0 && hit.rayT <= reach) {
                hits.add(hit);
            }
        }
        hits.sort(Comparator.comparingDouble(h -> h.rayT));
        return hits.size() > maxHits ? new ArrayList<>(hits.subList(0, maxHits)) : hits;
    }

    /**
     * How far a ray goes from {@code origin} along {@code direction} (a unit vector) before it enters a
     * solid block's real shape; {@code maxDistance} when it meets none. Unlike
     * {@link BlockRaystep#clearDistance} it tests the boxes a block is made of, not whole cells, so use it
     * for what a shot can pass and that one for where a body may stand. A block that is not solid, an
     * unknown block and ground not in memory are clear, and a box the ray starts inside never stops it.
     */
    public static double clearDistance(@Nonnull Store<EntityStore> store,
                                       @Nonnull Vector3d origin,
                                       @Nonnull Vector3d direction,
                                       double maxDistance) {
        return BlockShapeRay.clearDistance(store.getExternalData().getWorld(), origin, direction, maxDistance);
    }

    /**
     * True when a straight line from {@code from} to the middle of {@code target}'s body meets that body
     * before any solid block, by the test {@link #clearDistance} makes. A target with no bounding box is
     * aimed at where it stands. False for a target no longer in the world.
     */
    public static boolean reaches(@Nonnull Store<EntityStore> store,
                                  @Nonnull Vector3d from,
                                  @Nonnull Ref<EntityStore> target) {
        if (!target.isValid()) return false;
        TransformComponent t = store.getComponent(target, TransformComponent.getComponentType());
        if (t == null) return false;
        BoundingBox bb = store.getComponent(target, BoundingBox.getComponentType());
        Vector3d at = t.getPosition();
        Box body = bb == null ? Box.ZERO :bb.getBoundingBox();
        Vector3d direction = new Vector3d(
                at.x + (body.min.x + body.max.x) * 0.5 - from.x,
                at.y + (body.min.y + body.max.y) * 0.5 - from.y,
                at.z + (body.min.z + body.max.z) * 0.5 - from.z);
        double distance = direction.length();
        if (!(distance > TOUCHING)) return true;
        direction.div(distance);
        Vector2d minMax = new Vector2d();
        double bodyAt = CollisionMath.intersectRayAABB(from, direction, at.x, at.y, at.z, body, minMax)
                ? minMax.x : distance;
        return clearDistance(store, from, direction, bodyAt) >= bodyAt - TOUCHING;
    }

    /**
     * What a ray met: the entities hit, nearest first, and {@code reach}, how far the ray went (the
     * distance to the wall that stopped it, or the full distance asked for). A caller that draws the ray
     * ends its line at {@code reach}.
     */
    public record Pick(@Nonnull List<Hit> hits, double reach) {}

    /**
     * One entity hit along the ray. {@code entityX/Y/Z} is the candidate's
     * transform position at pick time - useful for impact SFX placement when
     * the caller doesn't want to recompute from {@code eyePos + direction*rayT}.
     */
    public static final class Hit {
        @Nonnull public final Ref<EntityStore> ref;
        public final double rayT;
        public final double entityX;
        public final double entityY;
        public final double entityZ;

        Hit(@Nonnull Ref<EntityStore> ref, double rayT,
            double entityX, double entityY, double entityZ) {
            this.ref = ref;
            this.rayT = rayT;
            this.entityX = entityX;
            this.entityY = entityY;
            this.entityZ = entityZ;
        }
    }
}
