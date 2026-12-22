package com.ziggfreed.common.effect.movement;

import javax.annotation.Nonnull;

import com.ziggfreed.common.effect.grid.RuntimeEffectGrid;
import com.ziggfreed.common.stats.CeilingTags;
import com.ziggfreed.common.stats.StatHolds;

/**
 * The movement stats (R706) and their bucket arithmetic: {@value #MOVE_SPEED} and {@value #KNOCKBACK_RESIST}, each in
 * whole percent points, each held at the cap its own file names in its {@code ZigCeiling} tag (zc-entity's
 * {@code CeilingTags}). Both ship from zc-entity ({@code Server/Entity/Stats/}); anything that raises a stat raises
 * them (an item's {@code StatModifiers}, an effect's {@code RawStatModifiers}, a pick's grant), and nothing raises a
 * cap. {@link MovementReconciler} carries them to the engine as the native
 * {@code ApplicationEffects.HorizontalSpeedMultiplier} and {@code KnockbackMultiplier}, which only an effect can hold.
 *
 * <p>The client multiplies a player's speed by each active effect's {@code HorizontalSpeedMultiplier} (vanilla's own
 * player slows, the charged bow shot and the ground slam's lock, ride that leaf alone), and the engine multiplies the
 * knockback a hit deals by every active effect's {@code KnockbackMultiplier}
 * ({@code DamageEntityInteraction.calculateKnockbackAndArmorModifiers}), so one effect per channel is the whole
 * contribution and it stacks with vanilla's as vanilla's stack with each other.
 */
public final class MovementStats {

    /** Percent bonus to movement speed, whole points; its file names the most it adds. */
    public static final String MOVE_SPEED = "MoveSpeed";

    /** Percent of knockback shrugged off, whole points; its file names the most it takes off. */
    public static final String KNOCKBACK_RESIST = "KnockbackResist";

    /** Percent bonus to climbing speed, whole points; its file names the most it adds ({@link ClimbSpeeds}). */
    public static final String CLIMB_SPEED = "ClimbSpeed";

    /** The climb cap when {@link #CLIMB_SPEED}'s file names none: the number the library ships in its tag. */
    public static final double DEFAULT_CLIMB_CEILING = 100.0;

    /** The slowest the speed stat makes a player: a tenth of their speed, never a stop. */
    public static final int SPEED_FLOOR = -90;

    /**
     * The highest speed ceiling honoured, whatever a server or an item writes: it bounds the effect catalogue (one
     * asset per whole percent reached) as much as the speed.
     */
    public static final int SPEED_CEILING_LIMIT = 500;

    /** The speed cap when {@link #MOVE_SPEED}'s file names none: the number the library ships in its tag. */
    public static final double DEFAULT_SPEED_CEILING = 100.0;

    /** The knockback cap when {@link #KNOCKBACK_RESIST}'s file names none: the number the library ships in its tag. */
    public static final double DEFAULT_KNOCKBACK_CEILING = 80.0;

    /** The full knockback resistance: no knockback at all. */
    public static final int FULL_KNOCKBACK = 100;

    private MovementStats() {
    }

    /**
     * The whole-percent speed bucket for a {@code MoveSpeed} total, rounded and held to [{@link #SPEED_FLOOR},
     * the ceiling]; the ceiling itself is held to [0, {@link #SPEED_CEILING_LIMIT}]. 0 for a total that is not a
     * number.
     */
    public static int speedBucket(double points, double ceiling) {
        int top = RuntimeEffectGrid.bucketFor(ceiling, 0, SPEED_CEILING_LIMIT);
        return RuntimeEffectGrid.bucketFor(points, SPEED_FLOOR, top);
    }

    /**
     * The whole-percent knockback bucket for a {@code KnockbackResist} total, rounded and held to [0, the ceiling];
     * the ceiling itself is held to [0, {@link #FULL_KNOCKBACK}], so a negative total never adds knockback.
     */
    public static int knockbackBucket(double points, double ceiling) {
        int top = RuntimeEffectGrid.bucketFor(ceiling, 0, FULL_KNOCKBACK);
        return RuntimeEffectGrid.bucketFor(points, 0, top);
    }

    /** How {@value #MOVE_SPEED} is held, for a page ({@link StatHolds}): the most its bucket reaches under its cap. */
    @Nonnull
    static StatHolds.Reader speedHold() {
        return StatHolds.alone(MOVE_SPEED, StatHolds.EVERYWHERE, SPEED_FLOOR, stats -> speedBucket(
                SPEED_CEILING_LIMIT, CeilingTags.ceilingOf(MOVE_SPEED, DEFAULT_SPEED_CEILING)));
    }

    /** How {@value #KNOCKBACK_RESIST} is held, the same way. */
    @Nonnull
    static StatHolds.Reader knockbackHold() {
        return StatHolds.alone(KNOCKBACK_RESIST, StatHolds.EVERYWHERE, 0.0, stats -> knockbackBucket(FULL_KNOCKBACK,
                CeilingTags.ceilingOf(KNOCKBACK_RESIST, DEFAULT_KNOCKBACK_CEILING)));
    }

    /** How {@value #CLIMB_SPEED} is held, the same way ({@link ClimbSpeeds#bucket}). */
    @Nonnull
    static StatHolds.Reader climbHold() {
        return StatHolds.alone(CLIMB_SPEED, StatHolds.EVERYWHERE, ClimbSpeeds.FLOOR, stats -> ClimbSpeeds.bucket(
                ClimbSpeeds.CEILING_LIMIT, CeilingTags.ceilingOf(CLIMB_SPEED, DEFAULT_CLIMB_CEILING)));
    }

    /** The native speed multiplier a speed bucket carries: 20 is 1.2. */
    public static double speedMultiplier(int bucket) {
        return 1.0 + bucket / 100.0;
    }

    /** The native knockback multiplier a knockback bucket carries: 25 is 0.75. */
    public static double knockbackMultiplier(int bucket) {
        return 1.0 - bucket / 100.0;
    }
}
