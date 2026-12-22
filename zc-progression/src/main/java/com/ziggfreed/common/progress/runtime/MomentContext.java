package com.ziggfreed.common.progress.runtime;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The one place a produced moment becomes the question a factor is asked: the asker's own context (the player, the
 * store) with what the moment's {@link MomentPayload} knows laid over it ({@link MomentPayload#describe}). A step's
 * {@code While} on both engines and on a native objective's task, and a bonus row's {@code Requires}, chance and rolls,
 * all build it here, so a reading such as "the blow that killed" answers the same wherever it is asked, and a new
 * payload is described once.
 *
 * <p>World thread, inside the moment; the context built holds live handles and is never kept.
 */
@Internal
public final class MomentContext {

    private MomentContext() {
    }

    /**
     * {@code asker} with {@code payload}'s leaves laid over it, and the store's own world where the asker named none
     * (a reading about a block's surroundings looks there). {@code asker} itself for a moment with no payload. A
     * payload that throws costs its own leaves, never the question.
     */
    @Nonnull
    public static FactorContext over(@Nonnull FactorContext asker, @Nullable MomentPayload payload) {
        if (payload == null) {
            return asker;
        }
        try {
            FactorContext.Builder question = asker.toBuilder();
            if (asker.world() == null) {
                question.world(worldOf(asker.store()));
            }
            payload.describe(question);
            return question.build();
        } catch (Throwable t) {
            SafeLog.warn("[progression] a " + payload.getClass().getSimpleName()
                    + " could not say what its moment is about, so conditions read the player alone: "
                    + t.getMessage());
            return asker;
        }
    }

    /** The world {@code store} belongs to, or null when it cannot be read (a test's store). */
    @Nullable
    private static World worldOf(@Nullable Store<EntityStore> store) {
        try {
            return store == null ? null : store.getExternalData().getWorld();
        } catch (Throwable t) {
            return null;
        }
    }
}
