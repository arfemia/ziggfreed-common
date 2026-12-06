package com.ziggfreed.common.world.growth;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockPosition;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.interaction.type.InteractionCtx;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.world.SectionBlockCursor;
import com.ziggfreed.common.world.placed.PlacedBlockLedger;

/**
 * Where the growth interaction Types act and on which blocks: the chain's target block (a proc's moment's place, a
 * block the player used), else the cell the chain's owner stands in; the farming blocks around it within a radius,
 * nearest first, filtered by name patterns or set keys ({@code BlockFamily:}, {@code ItemTag:}) and, where asked, to the
 * owner's own placements (the placed-block ledger's placed-by answer).
 */
final class GrowthTargets {

    /** The widest radius a growth Type reads, in blocks. */
    static final int MAX_RADIUS = 16;

    private GrowthTargets() {
    }

    /** The cell the chain acts at: its target block, else the owner's feet; null when neither can be read. */
    @Nullable
    static Vector3i center(@Nonnull InteractionContext ctx, @Nullable Ref<EntityStore> owner) {
        try {
            BlockPosition target = ctx.getTargetBlock();
            if (target != null) {
                return new Vector3i(target.x, target.y, target.z);
            }
        } catch (Throwable t) {
            // no target block: the owner's feet below
        }
        Vector3d at = InteractionCtx.position(ctx, owner);
        return at == null ? null : new Vector3i((int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z));
    }

    /** The owner's uuid, or null. */
    @Nullable
    static UUID ownerId(@Nonnull InteractionContext ctx, @Nullable Ref<EntityStore> owner) {
        return InteractionCtx.entityId(ctx, owner);
    }

    /** Parsed match keys, an empty array for none. */
    @Nonnull
    static MatchKey[] keys(@Nullable String[] written) {
        if (written == null) {
            return new MatchKey[0];
        }
        List<MatchKey> out = new ArrayList<>(written.length);
        for (String w : written) {
            MatchKey key = w == null || w.isBlank() ? null : MatchKey.parse(w.trim());
            if (key != null) {
                out.add(key);
            }
        }
        return out.toArray(new MatchKey[0]);
    }

    /** Whether {@code blockId} passes {@code keys}: every block when there are none. */
    static boolean matches(@Nonnull MatchKey[] keys, @Nonnull String blockId) {
        if (keys.length == 0) {
            return true;
        }
        String lower = blockId.toLowerCase(Locale.ROOT);
        for (MatchKey key : keys) {
            if (key.matches(blockId, lower)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Every farming block within {@code radius} of the center (a sphere), nearest first, the center first: block ids
     * passing {@code keys} (read on the block's base id, its item's block, and its own), and the owner's own placements
     * where {@code ownOnly}.
     */
    @Nonnull
    static List<int[]> farmBlocksAround(@Nonnull World world, @Nonnull Vector3i center, int radius,
            @Nonnull MatchKey[] keys, boolean ownOnly, @Nullable UUID owner) {
        int r = Math.max(0, Math.min(MAX_RADIUS, radius));
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        UUID worldId = world.getWorldConfig().getUuid();
        List<int[]> out = new ArrayList<>();
        for (int dx = -r; dx <= r; dx++) {
            for (int dy = -r; dy <= r; dy++) {
                for (int dz = -r; dz <= r; dz++) {
                    if (dx * dx + dy * dy + dz * dz > r * r) {
                        continue;
                    }
                    int x = center.x + dx;
                    int y = center.y + dy;
                    int z = center.z + dz;
                    int index = cursor.blockId(x, y, z);
                    if (index == BlockType.EMPTY_ID) {
                        continue;
                    }
                    BlockType type = BlockType.getAssetMap().getAsset(index);
                    if (type == null || type.getFarming() == null) {
                        continue;
                    }
                    if (!matches(keys, type.getId()) && !matches(keys, PlantSeeds.baseKey(type))) {
                        continue;
                    }
                    if (ownOnly && (owner == null
                            || !owner.equals(PlacedBlockLedger.getInstance().placedBy(worldId, x, y, z)))) {
                        continue;
                    }
                    out.add(new int[] {x, y, z, dx * dx + dy * dy + dz * dz});
                }
            }
        }
        out.sort(Comparator.comparingInt((int[] c) -> c[3]));
        return out;
    }
}
