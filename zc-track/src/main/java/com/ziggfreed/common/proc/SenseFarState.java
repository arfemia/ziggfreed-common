package com.ziggfreed.common.proc;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.world.World;
import com.ziggfreed.common.world.SectionBlockCursor;
import com.ziggfreed.common.world.gather.BlockFamilyConfig;

/**
 * One running sense's far-ground reading ({@link SenseFar}): the scan in progress, and the finds of the last scan that
 * finished. {@link #step} runs on each holder pass and spends at most the group's {@code Budget} cell reads; a scan the
 * holder walks {@code Moved} blocks from is dropped and begun again where they stand, and a finished one is begun again
 * once the sense's {@code Rescan} has passed. World thread, one holder's own.
 */
final class SenseFarState {

    @Nullable private SenseFarScan scan;
    @Nonnull private List<SenseFarScan.Found> last = List.of();
    private long nextBegin;
    @Nullable private Vector3d lastOrigin;

    /** Spend this pass's budget; a find must also pass {@code keep}, the sense's {@code Where} cell filter. */
    void step(@Nonnull World world, @Nonnull Vector3d feet, @Nonnull SenseFar far, double reach,
            @Nonnull SenseAsset sense, @Nonnull SenseScan.CellFilter keep, long nanos) {
        if (far.isEmpty()) {
            return;
        }
        if (scan != null && scan.origin().distance(feet) > far.moved()) {
            scan = null;
        }
        boolean walkedOn = scan == null && lastOrigin != null && lastOrigin.distance(feet) > far.moved();
        if (scan == null && (nanos >= nextBegin || walkedOn)) {
            scan = new SenseFarScan(feet, reach, far.stride());
        }
        if (scan == null) {
            return;
        }
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        String[] families = far.families();
        BlockFamilyConfig config = BlockFamilyConfig.getInstance();
        scan.step(cursor::blockIdOrUnseen, id -> {
            BlockType type = BlockType.getAssetMap().getAsset(id);
            return type != null && type.getId() != null && config.holdsAny(families, type.getId());
        }, keep, far.budget());
        if (scan.done()) {
            last = scan.result(Math.max(1, sense.maxMarks()));
            lastOrigin = scan.origin();
            scan = null;
            nextBegin = nanos + (long) (sense.rescan() * 1_000_000_000.0);
        }
    }

    /** The last scan's finds still within {@code reach} of {@code feet}, as block centres, nearest first. */
    @Nonnull
    List<Vector3d> finds(@Nonnull Vector3d feet, double reach) {
        List<Vector3d> out = new ArrayList<>();
        for (SenseFarScan.Found f : last) {
            Vector3d at = new Vector3d(f.x() + 0.5, f.y() + 0.5, f.z() + 0.5);
            if (at.distance(feet) <= reach) {
                out.add(at);
            }
        }
        out.sort(java.util.Comparator.comparingDouble(a -> a.distanceSquared(feet)));
        return out;
    }
}
