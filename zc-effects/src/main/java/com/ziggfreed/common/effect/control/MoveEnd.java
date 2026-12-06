package com.ziggfreed.common.effect.control;

import javax.annotation.Nonnull;

import org.joml.Vector3d;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * When a move has ended: the one check a leap's landing and a dash's settle both ask, so "the creature has come to
 * rest" is written once. One {@code MoveEnd} follows one creature through one move and is asked every tick with the
 * time since the move began ({@link #ended}). A move has ended when its creature is gone or has no position, when the
 * time passes {@code capMs}, or, once at least {@code minMs} has passed, when every knob it was given holds: it is on
 * the ground (when {@code onGround}), and it has moved less than {@code stillBlocks} for {@code stillTicks} ticks in a
 * row (when {@code stillTicks} is above 0; a creature with no position to read has ended). A leap asks
 * for the ground and no stillness, a dash for stillness and no ground; each is the same rule with its own knobs.
 * With {@code stillTicks} 0 it keeps nothing between calls, so one instance serves any number of creatures; with stillness asked it follows one creature. World thread.
 */
public final class MoveEnd {

    private final double minMs;
    private final double capMs;
    private final boolean onGround;
    private final int stillTicks;
    private final double stillBlocks;

    private Vector3d last;
    private int still;

    /**
     * @param minMs       the least a move lasts, so the creature has left the ground before it is read
     * @param capMs       the most it lasts: past it the move has ended wherever the creature is
     * @param onGround    whether the creature must stand on the ground to have ended
     * @param stillTicks  how many ticks in a row it must have moved less than {@code stillBlocks}; 0 asks no stillness
     * @param stillBlocks the most a tick may move it and still count as still, in blocks
     */
    public MoveEnd(double minMs, double capMs, boolean onGround, int stillTicks, double stillBlocks) {
        this.minMs = minMs;
        this.capMs = capMs;
        this.onGround = onGround;
        this.stillTicks = Math.max(0, stillTicks);
        this.stillBlocks = stillBlocks;
    }

    /**
     * Has {@code creature}'s move ended, {@code elapsedMs} after it began? Call every tick: stillness is counted across
     * calls. A creature that is gone, or has no position to read when stillness is asked, has ended.
     */
    public boolean ended(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> creature,
            double elapsedMs) {
        if (!creature.isValid() || elapsedMs >= capMs) {
            return true;
        }
        if (stillTicks > 0) {
            Vector3d now = CreatureHold.positionOf(accessor, creature);
            if (now == null) {
                return true;
            }
            follow(now);
        }
        return decide(elapsedMs, !onGround || CreatureHold.onGround(accessor, creature));
    }

    /** Count one tick at {@code now}: still when it moved less than {@code stillBlocks} since the last. */
    private void follow(@Nonnull Vector3d now) {
        Vector3d before = last;
        last = new Vector3d(now);
        still = before != null && before.distance(now) < stillBlocks ? still + 1 : 0;
    }

    /** The rule past the cap and the gone creature, on what this tick read: pure over the counts it has kept. */
    boolean decide(double elapsedMs, boolean grounded) {
        return elapsedMs >= minMs && grounded && still >= stillTicks;
    }
}
