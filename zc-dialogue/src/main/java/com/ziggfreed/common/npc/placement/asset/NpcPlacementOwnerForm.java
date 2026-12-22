package com.ziggfreed.common.npc.placement.asset;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDocument;

import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.ziggfreed.common.npc.placement.runtime.NpcPlacementReconciler;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.JsonOverrideWriter;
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
@Internal
public final class NpcPlacementOwnerForm {

    /** The owner file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/npc-placements.json";

    private NpcPlacementOwnerForm() {
    }

    /**
     * The groups of a placement's owner entry a form's Reset can leave empty, taken out after each write that touched
     * them: a bare {@code Trainer} block makes a placement a trainer once its pack drops its own.
     */
    static final List<String> EMPTY_GROUPS = List.of("Trainer");

    /**
     * The binding of {@code npc-placements.json}, edited one placement at a time, with a trainer's {@code Takes} lifted
     * to one list of {@code Trainer=Track} words ({@link TakeLift}).
     */
    @Nonnull
    public static OwnerFileBinding binding() {
        NpcPlacementConfig config = NpcPlacementConfig.getInstance();
        return OwnerLifts.keyedStore(BINDING, () -> NpcPlacementOverrides.getInstance().getFile(), config,
                NpcPlacementAsset.CODEC, () -> {
                    NpcPlacementOverrides overrides = NpcPlacementOverrides.getInstance();
                    overrides.load();
                    overrides.applyOwnerLayer();
                    sweepEveryWorld();
                }, List.of(TakeLift.lift()), written -> new OwnerFileBinding.Entries() {
                    @Override
                    @Nonnull
                    public List<String> ids() {
                        return written.ids();
                    }

                    @Override
                    public boolean hasBelow(@Nonnull String id) {
                        return written.hasBelow(id);
                    }

                    @Override
                    @Nullable
                    public BsonDocument resolved(@Nonnull String id) {
                        return written.resolved(id);
                    }

                    @Override
                    public boolean accepts(@Nullable String id) {
                        return written.accepts(id);
                    }

                    @Override
                    public boolean put(@Nonnull Path file, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
                        if (!written.put(file, id, leaves)) {
                            return false;
                        }
                        JsonOverrideWriter.pruneEmptyGroups(file, id,
                                JsonOverrideWriter.touchedGroups(EMPTY_GROUPS, touched(leaves)));
                        return true;
                    }

                    @Override
                    public boolean remove(@Nonnull Path file, @Nonnull String id) {
                        return written.remove(file, id);
                    }
                });
    }

    /** The leaves a write touched as the file spells them: the lifted takes list is the Trainer group's own leaf. */
    private static java.util.Set<String> touched(Map<String, Object> leaves) {
        java.util.Set<String> out = new java.util.LinkedHashSet<>(leaves.keySet());
        if (out.remove(TakeLift.TAKE_LIST)) {
            out.add("Trainer.Takes");
        }
        return out;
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
