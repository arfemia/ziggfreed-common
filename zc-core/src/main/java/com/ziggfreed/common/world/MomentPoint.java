package com.ziggfreed.common.world;

import java.util.function.BooleanSupplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.ziggfreed.common.util.Internal;

/**
 * The block a moment is about (the block broken, the trap harvested), handed to the entity conditions a site asks at
 * that moment, so a condition can ask about that place instead of about where its holder stands: an entity condition
 * is asked with nothing but its holder ({@code Condition.eval0(accessor, ref, time)}), and this is how a moment's
 * place reaches it. A site asking a moment's {@code Holder} conditions (a bonus row's, a proc's) wraps the ask in
 * {@link #holds}; a condition with an {@code AtMoment} knob reads {@link #current} and falls back to its holder where
 * none is set, so the same condition reads the holder in a held effect or a bound grant, and the moment's block in a
 * bonus row or a proc.
 *
 * <p>One thread's value, set only for the length of one ask and restored after it (asks nest), never left behind.
 * World thread, as every ask is. The point is in the holder's own world.
 */
@Internal
public final class MomentPoint {

    private static final ThreadLocal<Vector3i> CURRENT = new ThreadLocal<>();

    private MomentPoint() {
    }

    /**
     * Ask {@code ask} with {@code point} as the moment's block: a copy of it, so the caller's vector may move after.
     * A null point asks with none set, so a condition reads its holder. The previous point is put back afterwards,
     * whatever the ask does.
     */
    public static boolean holds(@Nullable Vector3i point, @Nonnull BooleanSupplier ask) {
        Vector3i previous = CURRENT.get();
        if (point == null) {
            CURRENT.remove();
        } else {
            CURRENT.set(new Vector3i(point.x, point.y, point.z));
        }
        try {
            return ask.getAsBoolean();
        } finally {
            if (previous == null) {
                CURRENT.remove();
            } else {
                CURRENT.set(previous);
            }
        }
    }

    /** The block the moment being asked about is at, or null outside such an ask. Never hand it on: copy it. */
    @Nullable
    public static Vector3i current() {
        return CURRENT.get();
    }
}
