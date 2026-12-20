package com.ziggfreed.common.feedback;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.SoundCategory;
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.universe.world.SoundUtil;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.AssetIndexCache;
import com.ziggfreed.common.util.SafeLog;

/**
 * The native pickup cue for a PROGRAMMATIC item grant that never went through a real ground-item
 * pickup (round-5, 2026-07-22, lifted here per the maintainer's common-lift amendment): the
 * {@code SFX_Player_Pickup_Item} sound the ENGINE's own {@code Player#notifyPickupItem} plays (source:
 * {@code reference/shared-source/release/.../entity/entities/Player.java:498-529}), which players
 * already associate with "I received something". A notice that should read like a genuine pickup
 * goes through zc-loot's {@code GroundSpillSinks.noticeLikePickup}.
 *
 * <p>World-thread only (touches the {@link Store} and writes packets); every entry point is
 * try-guarded so a missing component / invalid ref / engine throw never escapes into the caller.
 */
public final class PickupMimic {

    /**
     * The native pickup cue's asset id ({@code reference/shared-source/release}'s own {@code
     * TempAssetIdUtil.SOUND_EVENT_PLAYER_PICKUP_ITEM} constant value - referenced here as a plain
     * data literal, NOT via that engine class, which is {@code @Deprecated(forRemoval = true)} in
     * its entirety; resolved through the SAME non-deprecated {@link AssetIndexCache} seam {@code
     * sound.Sound3D} already uses, never the deprecated {@code TempAssetIdUtil.getSoundEventIndex}).
     */
    private static final String SOUND_EVENT_PLAYER_PICKUP_ITEM = "SFX_Player_Pickup_Item";

    private static final AssetIndexCache<SoundEvent> PICKUP_SFX_INDEX = AssetIndexCache.of(
            SOUND_EVENT_PLAYER_PICKUP_ITEM, id -> SoundEvent.getAssetMap().getIndex(id));

    private PickupMimic() {
    }

    /**
     * The native pickup CUE alone, with no feed entry: for a grant whose notice lands somewhere
     * other than the notification feed (a HUD row, a page) and only wants to sound like a pickup.
     * 3D at {@code position} when given, else 2D. Never throws.
     */
    public static void playPickupSfx(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nullable Vector3d position) {
        try {
            int idx = PICKUP_SFX_INDEX.resolve();
            if (idx == AssetIndexCache.UNRESOLVED) {
                return;
            }
            if (position != null) {
                SoundUtil.playSoundEvent3dToPlayer(ref, idx, SoundCategory.UI, position, store);
            } else {
                SoundUtil.playSoundEvent2d(ref, idx, SoundCategory.UI, store);
            }
        } catch (Throwable t) {
            warn("sfx", t);
        }
    }

    private static void warn(@Nonnull String op, @Nonnull Throwable t) {
        SafeLog.fine("PickupMimic." + op + " failed: " + t.getMessage());
    }
}
