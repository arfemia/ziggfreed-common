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

    /** The binding of {@code npc-placements.json}, edited one placement at a time. */
    @Nonnull
    public static OwnerFileBinding binding() {
        NpcPlacementConfig config = NpcPlacementConfig.getInstance();
        OwnerFileBinding.Entries plain = OwnerFileBinding.entriesOf(config, NpcPlacementAsset.CODEC);
        return OwnerFileBinding.builder(BINDING, () -> NpcPlacementOverrides.getInstance().getFile())
                .below(OwnerFileBinding.belowFrom(config, NpcPlacementAsset.CODEC))
                .entries(new OwnerFileBinding.Entries() {
                    @Override
                    @Nonnull
                    public List<String> ids() {
                        return plain.ids();
                    }

                    @Override
                    public boolean hasBelow(@Nonnull String id) {
                        return plain.hasBelow(id);
                    }

                    @Override
                    @Nullable
                    public BsonDocument resolved(@Nonnull String id) {
                        return plain.resolved(id);
                    }

                    @Override
                    public boolean accepts(@Nullable String id) {
                        return plain.accepts(id);
                    }

                    @Override
                    public boolean put(@Nonnull Path file, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
                        if (!plain.put(file, id, leaves)) {
                            return false;
                        }
                        List<String> touched = new ArrayList<>();
                        for (String group : EMPTY_GROUPS) {
                            if (leaves.keySet().stream().anyMatch(leaf -> leaf.startsWith(group + "."))) {
                                touched.add(group);
                            }
                        }
                        JsonOverrideWriter.pruneEmptyGroups(file, id, touched);
                        return true;
                    }

                    @Override
                    public boolean remove(@Nonnull Path file, @Nonnull String id) {
                        return plain.remove(file, id);
                    }
                })
                .reload(() -> {
                    NpcPlacementOverrides overrides = NpcPlacementOverrides.getInstance();
                    overrides.load();
                    overrides.applyOwnerLayer();
                    sweepEveryWorld();
                })
                .build();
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
