package com.ziggfreed.common.stats.condition;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.ProjectileComponent;
import com.hypixel.hytale.server.core.modules.entity.component.ModelComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCalculatorSystems;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.projectile.config.StandardPhysicsProvider;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.damage.DamageCauseIds;

/**
 * The reads a hit-aware condition asks of a hit a projectile dealt ({@code ZigBounced}, {@code ZigBlast}): the
 * projectile behind it, how often it bounced, whether the hit is its blast and where the blast went off.
 *
 * <p>A blast is the engine's own explosion: a projectile's {@code Explode} (a thrown bomb going off on its fuse or on
 * what it struck) deals each entity in reach a damage whose source names the projectile ({@code ProjectileSource}),
 * built by the explosion itself, so it carries no interaction calculator, and of the explosion's own cause, never the
 * engine's {@code Projectile} cause (which a projectile striking a creature deals). The projectile still stands while
 * its blast resolves (its chain removes it after the {@code Explode}), so its place is where the blast went off.
 *
 * <p>Public for the procs' {@code Ground} action, which places a zone where a blast went off, and for a consumer that
 * asks which projectile landed a hit ({@link #projectileId}).
 */
public final class ProjectileHits {

    private ProjectileHits() {
    }

    /** The projectile that dealt {@code damage}, or null for a hit no projectile dealt (or one already gone). */
    @Nullable
    static Ref<EntityStore> projectileOf(@Nonnull Damage damage) {
        if (!(damage.getSource() instanceof Damage.ProjectileSource source)) {
            return null;
        }
        Ref<EntityStore> projectile = source.getProjectile();
        return projectile != null && projectile.isValid() ? projectile : null;
    }

    /**
     * The id of the projectile that dealt {@code damage}: its projectile asset's, else, for one launched from a
     * {@code ProjectileConfig} (which keeps no id of its own), the model the config gave it, as a thrown
     * {@code Weapon_Bomb} wears {@code Bomb}. Null for a hit no projectile dealt, or one whose projectile is gone or
     * names nothing. Never throws.
     */
    @Nullable
    public static String projectileId(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Damage damage) {
        Ref<EntityStore> projectile = projectileOf(damage);
        if (projectile == null) {
            return null;
        }
        try {
            ProjectileComponent component = accessor.getComponent(projectile, ProjectileComponent.getComponentType());
            String id = component != null ? component.getProjectileAssetName() : null;
            if (id == null || id.isBlank()) {
                ModelComponent worn = accessor.getComponent(projectile, ModelComponent.getComponentType());
                id = worn != null && worn.getModel() != null ? worn.getModel().getModelAssetId() : null;
            }
            return id == null || id.isBlank() ? null : id.trim();
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Is {@code damage} a shot of the engine's older launch ({@code LaunchProjectile}, whose projectile alone carries a
     * {@link ProjectileComponent}) striking a foe, never its blast? Such a hit notes neither the chain that dealt it
     * nor the one that launched it. Never throws.
     */
    static boolean isOlderShot(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Damage damage) {
        Ref<EntityStore> projectile = projectileOf(damage);
        if (projectile == null) {
            return false;
        }
        try {
            return accessor.getComponent(projectile, ProjectileComponent.getComponentType()) != null
                    && !isBlast(damage);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Is {@code damage} a projectile's blast (see the class doc)? Never throws. */
    public static boolean isBlast(@Nonnull Damage damage) {
        try {
            if (!(damage.getSource() instanceof Damage.ProjectileSource)) {
                return false;
            }
            if (damage.getIfPresentMetaObject(DamageCalculatorSystems.DAMAGE_SEQUENCE) != null) {
                return false;
            }
            return !isProjectileCause(DamageCause.getAssetMap().getAsset(damage.getDamageCauseIndex()));
        } catch (Throwable t) {
            return false;
        }
    }

    /** The engine's own projectile-strike cause's id. */
    private static final String PROJECTILE_CAUSE = DamageCauseIds.PROJECTILE;

    /** Is {@code cause} the engine's own projectile-strike cause? */
    static boolean isProjectileCause(@Nullable DamageCause cause) {
        return cause != null && PROJECTILE_CAUSE.equalsIgnoreCase(cause.getId());
    }

    /** Where the blast behind {@code damage} went off (its projectile's place), or null when it cannot tell. */
    @Nullable
    public static Vector3d burstPoint(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Damage damage) {
        Ref<EntityStore> projectile = projectileOf(damage);
        if (projectile == null) {
            return null;
        }
        try {
            return Nearby.positionOf(accessor, projectile);
        } catch (Throwable t) {
            return null;
        }
    }

    /** How many times the projectile behind {@code damage} bounced (0 for none, or a hit no projectile dealt). */
    static int bounces(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Damage damage) {
        Ref<EntityStore> projectile = projectileOf(damage);
        if (projectile == null) {
            return 0;
        }
        try {
            StandardPhysicsProvider physics = accessor.getComponent(projectile,
                    StandardPhysicsProvider.getComponentType());
            return physics == null ? 0 : Math.max(0, physics.getBounces());
        } catch (Throwable t) {
            return 0;
        }
    }
}
