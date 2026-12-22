package com.ziggfreed.common.world.near;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.world.MomentPoint;

/**
 * An entity condition: is the entity more than {@code Radius} blocks from every one of the last {@code Last} blocks
 * matching {@code Blocks} that it broke ({@link RecentBreaks}: a ring per player, in memory, never saved)? Breaks
 * within {@code MergeWithin} blocks of each other are remembered as one place (a tree felled log by log is one tree),
 * and the newest place is passed over while the point is within {@code MergeWithin} of it (or on its very cell when
 * nothing merges), so the tree in hand never counts against itself, whether its own break is remembered yet or not.
 * With nothing remembered it holds. {@code AtMoment} measures from the block the moment is about
 * ({@link MomentPoint}: the log broken) where the site asking names one, and from the entity's feet everywhere else.
 * A creature remembers no breaks, so it always holds for one. Registered into the engine's entity condition map as
 * {@value #TYPE_NAME} (R700).
 *
 * <p>Cost: at most {@value RecentBreaks#MAX_KEEP} distance checks an ask; a break costs one key match per watch.
 *
 * <pre>{@code
 * { "Id": "ZigAwayFromRecentBreaks", "Blocks": [ "BlockFamily:Log" ], "Last": 20, "Radius": 64,
 *   "MergeWithin": 6, "AtMoment": true }
 * }</pre>
 */
@Internal
public final class ZigAwayFromRecentBreaksCondition extends Condition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigAwayFromRecentBreaks";

    /** How many remembered places count unless written. */
    public static final int DEFAULT_LAST = 20;

    /** How far, in blocks, counts as near unless written. */
    public static final double DEFAULT_RADIUS = 64.0;

    @Nullable
    private String[] blocks;
    @Nullable
    private Integer last;
    @Nullable
    private Double radius;
    @Nullable
    private Double mergeWithin;
    @Nullable
    private Boolean atMoment;

    /** {@link #blocks} parsed once. */
    @Nullable
    private volatile List<MatchKey> keys;

    private static final class Holder {
        static final BuilderCodec<ZigAwayFromRecentBreaksCondition> CODEC = BuilderCodec.builder(
                        ZigAwayFromRecentBreaksCondition.class, ZigAwayFromRecentBreaksCondition::new,
                        Condition.BASE_CODEC)
                .documentation("Holds while the entity is far from every one of the last few matching blocks it "
                        + "broke.")
                .append(new KeyedCodec<>("Blocks", Codec.STRING_ARRAY, false), (c, v) -> c.blocks = v,
                        c -> c.blocks)
                .documentation("Which broken blocks are remembered: a block family (BlockFamily:Log), an item tag "
                        + "(ItemTag:<Tag>) or a name pattern over the block's id. Nothing is remembered when "
                        + "unauthored, so it always holds.")
                .add()
                .append(new KeyedCodec<>("Last", Codec.INTEGER, false), (c, v) -> c.last = v, c -> c.last)
                .metadata(EditorSchema.defaultValue((long) DEFAULT_LAST))
                .documentation("How many of the newest remembered places count. 20 when unauthored, at most 64.")
                .add()
                .append(new KeyedCodec<>("Radius", Codec.DOUBLE, false), (c, v) -> c.radius = v, c -> c.radius)
                .metadata(EditorSchema.defaultValue(DEFAULT_RADIUS))
                .documentation("How far, in blocks, from a remembered place still counts as near it. 64 when "
                        + "unauthored.")
                .add()
                .append(new KeyedCodec<>("MergeWithin", Codec.DOUBLE, false), (c, v) -> c.mergeWithin = v,
                        c -> c.mergeWithin)
                .metadata(EditorSchema.defaultValue(0.0))
                .documentation("Breaks this close, in blocks, to the newest remembered one are the same place (6 "
                        + "makes a tree felled log by log one place), and the newest place is not counted while "
                        + "the entity is this close to it. 0 when unauthored: every break is its own place.")
                .add()
                .append(new KeyedCodec<>("AtMoment", Codec.BOOLEAN, false), (c, v) -> c.atMoment = v,
                        c -> c.atMoment)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: measure from the block the moment is about (the log broken) where the one "
                        + "asking names it, a bonus row's or a proc's Holder conditions, and from the entity's feet "
                        + "everywhere else. False when unauthored.")
                .add()
                .afterDecode(ZigAwayFromRecentBreaksCondition::declareWatch)
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigAwayFromRecentBreaksCondition> codec() {
        return Holder.CODEC;
    }

    /**
     * Tell the break memory what this condition reads, so breaks are remembered before it is first asked: one place
     * more than {@code Last}, for the newest one passed over while the point is at it.
     */
    private void declareWatch() {
        List<MatchKey> parsed = parsed();
        RecentBreaks.watch(RecentBreaks.signature(parsed, merge()), parsed, merge(), lastCount() + 1);
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        try {
            List<MatchKey> parsed = parsed();
            if (parsed.isEmpty()) {
                return true;
            }
            World world = componentAccessor.getExternalData().getWorld();
            PlayerRef player = componentAccessor.getComponent(ref, PlayerRef.getComponentType());
            if (world == null || player == null) {
                return true;
            }
            double px;
            double py;
            double pz;
            Vector3i point = Boolean.TRUE.equals(atMoment) ? MomentPoint.current() : null;
            if (point != null) {
                px = point.x + 0.5;
                py = point.y + 0.5;
                pz = point.z + 0.5;
            } else {
                TransformComponent transform = componentAccessor.getComponent(ref,
                        TransformComponent.getComponentType());
                Vector3d at = transform == null ? null : transform.getPosition();
                if (at == null) {
                    return true;
                }
                px = at.x;
                py = at.y;
                pz = at.z;
            }
            String signature = RecentBreaks.signature(parsed, merge());
            RecentBreaks.watch(signature, parsed, merge(), lastCount() + 1);
            return away(RecentBreaks.recent(player.getUuid(), signature), world.getWorldConfig().getUuid(), px, py,
                    pz, lastCount(), radiusBlocks(), merge());
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Is the point more than {@code radius} from every one of the newest {@code last} spots in {@code newestFirst},
     * passing over the newest while the point lies within {@code mergeWithin} of it (on its cell when nothing merges)?
     * Pure.
     */
    static boolean away(@Nonnull List<RecentBreaks.Spot> newestFirst, @Nonnull UUID world, double px,
            double py, double pz, int last, double radius, double mergeWithin) {
        int start = 0;
        if (!newestFirst.isEmpty()) {
            RecentBreaks.Spot newest = newestFirst.get(0);
            double reach = mergeWithin > 0.0 ? mergeWithin : 0.87;
            if (newest.distanceSquared(world, px, py, pz) <= reach * reach) {
                start = 1;
            }
        }
        double r2 = radius * radius;
        int end = Math.min(newestFirst.size(), start + Math.max(0, last));
        for (int i = start; i < end; i++) {
            if (newestFirst.get(i).distanceSquared(world, px, py, pz) <= r2) {
                return false;
            }
        }
        return true;
    }

    private double merge() {
        return mergeWithin == null || !Double.isFinite(mergeWithin) ? 0.0 : Math.max(0.0, mergeWithin);
    }

    private int lastCount() {
        int wanted = last == null ? DEFAULT_LAST : last;
        return Math.max(1, Math.min(RecentBreaks.MAX_KEEP, wanted));
    }

    private double radiusBlocks() {
        return radius == null || !Double.isFinite(radius) ? DEFAULT_RADIUS : Math.max(0.0, radius);
    }

    @Nonnull
    private List<MatchKey> parsed() {
        List<MatchKey> cached = keys;
        if (cached == null) {
            cached = BlockKeys.parse(blocks);
            keys = cached;
        }
        return cached;
    }
}
