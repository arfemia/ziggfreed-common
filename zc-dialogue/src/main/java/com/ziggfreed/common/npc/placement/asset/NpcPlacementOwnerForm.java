package com.ziggfreed.common.npc.placement.asset;

import java.util.ArrayList;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.ziggfreed.common.npc.placement.runtime.NpcPlacementReconciler;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.util.SafeLog;

/**
 * {@code mods/ziggfreedcommon/npc-placements.json} as the NPC Placement Details and Trainer Reach owner forms edit it:
 * one entry per placement, written into that placement's body leaves ({@code Limits.MaxPerWorld},
 * {@code Trainer.Reach}), which the placement store decodes over what the packs say about the id, so one leaf keeps the
 * rest. The lower-case {@code enabled} switch of the same entry stays with the NPC Placements page, which writes it; a
 * form never touches it.
 *
 * <p>A write is read again at once ({@link NpcPlacementOverrides#load}, then
 * {@link NpcPlacementOverrides#applyOwnerLayer}) and every live world is swept, as the page and {@code /zignpc place}
 * do, so a placement stands as it now reads without a restart.
 */
public final class NpcPlacementOwnerForm {

    /** The owner file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/npc-placements.json";

    private NpcPlacementOwnerForm() {
    }

    /** The binding of {@code npc-placements.json}, edited one placement at a time. */
    @Nonnull
    public static OwnerFileBinding binding() {
        return OwnerFileBinding.keyedStore(BINDING, () -> NpcPlacementOverrides.getInstance().getFile(),
                NpcPlacementConfig.getInstance(), NpcPlacementAsset.CODEC, () -> {
                    NpcPlacementOverrides overrides = NpcPlacementOverrides.getInstance();
                    overrides.load();
                    overrides.applyOwnerLayer();
                    sweepEveryWorld();
                });
    }

    /** A forced sweep of every live world, as the placement router asks after a write of this file. Never throws. */
    private static void sweepEveryWorld() {
        try {
            Universe universe = Universe.get();
            if (universe == null) {
                return;
            }
            for (World world : new ArrayList<>(universe.getWorlds().values())) {
                if (world.isAlive()) {
                    NpcPlacementReconciler.forceSweep(world, world.getEntityStore().getStore());
                }
            }
        } catch (Throwable t) {
            SafeLog.warn("[placement] could not sweep placements after an owner form changed one: " + t.getMessage());
        }
    }
}
