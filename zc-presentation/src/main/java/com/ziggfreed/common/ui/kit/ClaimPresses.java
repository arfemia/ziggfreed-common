package com.ziggfreed.common.ui.kit;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import com.ziggfreed.common.ui.toast.ToastSpec;
import com.ziggfreed.common.util.SafeLog;

/**
 * The one way a page that shows a waiting Claim beside what it pays (a track's road, whose cache rows are its unlocks'
 * Claims, M428) collects it in place: the Claims tab's own press, which hands the Claim over through its bag guard,
 * keeps the rest waiting and words what landed. A module below the Claims tab cannot reach it, so the tab's module
 * installs its press here at setup ({@code zc-instance}'s bootstrap), the way the trainer fills a track's trainer seam.
 * Unfilled, nothing collects here ({@link #offered} false), and a page points the player to the Claims tab instead (a
 * track's page says where the Claim waits).
 */
public final class ClaimPresses {

    /** Collect one Claim for the player behind {@code ref}. World thread. */
    @FunctionalInterface
    public interface Press {

        /**
         * Take {@code player}'s Claim {@code claimId} and hand it over, answering the toast that says what landed (null
         * when there was nothing to take: a stale page, a second press).
         */
        @Nullable
        ToastSpec collect(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull UUID player,
                @Nonnull String claimId);
    }

    private static volatile Press press;

    private ClaimPresses() {
    }

    /** Install the Claims tab's press (null takes it away). Once, at setup. */
    public static void install(@Nullable Press installed) {
        press = installed;
    }

    /** Is a press installed, so a page can offer Collect in place? */
    public static boolean offered() {
        return press != null;
    }

    /**
     * Collect {@code claimId} for {@code player} through the installed press: its toast, or null when there is no press,
     * nothing to take, or the press failed (logged), so the Claim still waits on the Claims tab.
     */
    @Nullable
    public static ToastSpec collect(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull UUID player, @Nonnull String claimId) {
        Press installed = press;
        if (installed == null) {
            return null;
        }
        try {
            return installed.collect(ref, store, player, claimId);
        } catch (Throwable t) {
            SafeLog.warn("[claims] a Claim could not be collected in place; it waits on the Claims tab", t);
            return null;
        }
    }
}
