package com.ziggfreed.common.progress.runtime;

import javax.annotation.Nonnull;

import com.ziggfreed.common.factor.FactorContext;

/**
 * What a producer knows about a moment beyond the tuple every moment carries: the native event it
 * came off, the entity that died, the recipe that was crafted.
 *
 * <p>It asks nothing of an implementer, on purpose, and is deliberately NOT sealed. The library's
 * own producers each ship one typed record beside them, and a reaction reads the one it needs with
 * an {@code instanceof} pattern; a mod firing a net-new moment through the shared dispatch adds its
 * own record the same way, so a fourth-party reaction to a fourth-party moment gets typed access on
 * equal terms. Some of the library's own records are {@code @Internal}, so a mod reads the ones that are
 * not. A bare {@code Object} would give it nowhere to hang that; a sealed hierarchy would
 * close the surface the open producer registry exists to keep open.
 *
 * <p>Read on the world thread, inside the dispatch that produced it. Nothing here outlives the
 * moment.
 */
public interface MomentPayload {

    /**
     * Lay what this moment knows on {@code question}, the context a factor is asked with: the entity it happened to
     * ({@code target}), the item it is about, the block and its place. Asked through {@link MomentContext} alone, so a
     * step's {@code While} and a bonus row's {@code Requires} hand a factor the same things for the same moment.
     *
     * <p>Lay only what is known, and never the player, the store or the context's own {@code payload}, which are the
     * asker's. A kind whose producer always lays something says so in its {@code Carries}
     * ({@code ObjectiveKind.carries()}). Lays nothing by default.
     */
    default void describe(@Nonnull FactorContext.Builder question) {
    }
}
