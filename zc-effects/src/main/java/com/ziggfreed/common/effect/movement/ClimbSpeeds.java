package com.ziggfreed.common.effect.movement;

import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.protocol.MovementSettings;
import com.hypixel.hytale.server.core.entity.entities.player.movement.MovementManager;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.effect.grid.RuntimeEffectGrid;
import com.ziggfreed.common.stats.CeilingTags;
import com.ziggfreed.common.util.SafeLog;

/**
 * The one applier of the {@value MovementStats#CLIMB_SPEED} stat: a player's climbing speed, in whole percent points,
 * held between {@link #FLOOR} and the cap the stat's own file names in its {@code ZigCeiling} tag (zc-entity's
 * {@code CeilingTags}). No effect leaf carries a climb speed, so it rides the player's own movement settings, the
 * native {@code MovementManager}'s, which the client climbs by: the four climb speeds (up and down, sideways, and the
 * two sprinting climbs) are the settings' own values times one plus the percent, sent to the client
 * ({@code MovementManager.update}) only when the percent moves or the engine hands the player new settings.
 *
 * <p>The engine replaces the settings object whenever it resets a player's movement (a world's movement config, a
 * game mode, a mount's config), so the values a fresh object holds are the engine's own and are scaled again; the
 * values this pass wrote are never read back as a base, so a percent never compounds. What it last wrote is kept per
 * player ref in a weak map (transient, single process): a player who leaves takes their entry with them. A creature
 * climbs by its own role, so the stat moves players only.
 */
public final class ClimbSpeeds {

    /** The slowest the stat climbs: a tenth of the speed, never a stop. */
    public static final int FLOOR = -90;

    /** The highest climb cap honoured, whatever a server writes. */
    public static final int CEILING_LIMIT = 500;

    /** What this pass last wrote onto one player's settings: the object, the engine's own values, the percent. */
    record Applied(@Nonnull MovementSettings settings, float climb, float lateral, float upSprint,
                           float downSprint, int bucket) {
    }

    private static final Map<Ref<EntityStore>, Applied> APPLIED = Collections.synchronizedMap(new WeakHashMap<>());

    private ClimbSpeeds() {
    }

    /** The whole-percent climb bucket for a total, rounded and held to [{@link #FLOOR}, the ceiling]. Pure. */
    public static int bucket(double points, double ceiling) {
        int top = RuntimeEffectGrid.bucketFor(ceiling, 0, CEILING_LIMIT);
        return RuntimeEffectGrid.bucketFor(points, FLOOR, top);
    }

    /** The factor a climb bucket carries: 30 is 1.3. Pure. */
    public static float factor(int bucket) {
        return 1.0F + bucket / 100.0F;
    }

    /**
     * The engine's own climb values under {@code settings}, given what this pass last wrote ({@code last}, null for
     * nothing): the values it scaled from while the object is the same one, or while a fresh object still carries
     * exactly what it wrote (a copy of the old settings); otherwise the fresh object's own values. Pure.
     */
    @Nonnull
    static float[] engineValues(@Nonnull MovementSettings settings, @Nullable Applied last) {
        if (last != null && (last.settings() == settings || carriesWritten(settings, last))) {
            return new float[] {last.climb(), last.lateral(), last.upSprint(), last.downSprint()};
        }
        return new float[] {settings.climbSpeed, settings.climbSpeedLateral, settings.climbUpSprintSpeed,
                settings.climbDownSprintSpeed};
    }

    private static boolean carriesWritten(@Nonnull MovementSettings settings, @Nonnull Applied last) {
        float factor = factor(last.bucket());
        return settings.climbSpeed == last.climb() * factor && settings.climbSpeedLateral == last.lateral() * factor
                && settings.climbUpSprintSpeed == last.upSprint() * factor
                && settings.climbDownSprintSpeed == last.downSprint() * factor;
    }

    /** Keeps every player's climb speeds in step with their stat, sending the settings only on a change. */
    public static final class Climbing extends EntityTickingSystem<EntityStore> {

        @Nonnull
        private final Query<EntityStore> query = Query.and(PlayerRef.getComponentType(),
                MovementManager.getComponentType(), EntityStatMap.getComponentType());

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return query;
        }

        @Override
        public boolean isParallel(int archetypeChunkSize, int taskCount) {
            return false;
        }

        @Override
        public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            try {
                Ref<EntityStore> ref = chunk.getReferenceTo(index);
                MovementManager movement = chunk.getComponent(index, MovementManager.getComponentType());
                MovementSettings settings = movement == null ? null : movement.getSettings();
                if (settings == null) {
                    return;
                }
                int bucket = bucket(ThrowSpeeds.points(chunk.getComponent(index, EntityStatMap.getComponentType()),
                        MovementStats.CLIMB_SPEED),
                        CeilingTags.ceilingOf(MovementStats.CLIMB_SPEED, MovementStats.DEFAULT_CLIMB_CEILING));
                Applied last = APPLIED.get(ref);
                boolean same = last != null && last.settings() == settings;
                if (same && last.bucket() == bucket) {
                    return;
                }
                float[] engine = engineValues(settings, last);
                if (!same && bucket == 0 && !carriesWrittenOrNull(settings, last)) {
                    // Fresh settings at the engine's own values and nothing to add: leave them be.
                    APPLIED.remove(ref);
                    return;
                }
                float factor = factor(bucket);
                settings.climbSpeed = engine[0] * factor;
                settings.climbSpeedLateral = engine[1] * factor;
                settings.climbUpSprintSpeed = engine[2] * factor;
                settings.climbDownSprintSpeed = engine[3] * factor;
                APPLIED.put(ref, new Applied(settings, engine[0], engine[1], engine[2], engine[3], bucket));
                PlayerRef player = chunk.getComponent(index, PlayerRef.getComponentType());
                if (player != null) {
                    movement.update(player.getPacketHandler());
                }
            } catch (Throwable t) {
                SafeLog.warn("[climb speed] a player's climb speed could not be set", t);
            }
        }

        private static boolean carriesWrittenOrNull(@Nonnull MovementSettings settings, @Nullable Applied last) {
            return last != null && carriesWritten(settings, last);
        }
    }
}
