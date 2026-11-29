package com.ziggfreed.common.world.near;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.match.MatchSets;
import com.ziggfreed.common.world.BlockOps;
import com.ziggfreed.common.world.MomentPoint;
import com.ziggfreed.common.world.SectionBlockCursor;
import com.ziggfreed.common.world.gather.RecentPlacements;
import com.ziggfreed.common.world.placed.PlacedBlockLedger;

/**
 * An entity condition: how many blocks near the entity match {@code Blocks} (zc-core {@link MatchKey}s: a block
 * family such as {@code BlockFamily:Log}, an item tag, or a name pattern, asked of each block and of its base block
 * behind a state, {@link BlockKeys})? It counts within {@code Radius} blocks of the entity's feet, or inside a
 * {@code Box} centred on them, and holds while the count is at least {@code Min} and, when written, at most
 * {@code Max}. {@code Own} counts only blocks the entity placed (the placed-block ledger's one answer,
 * {@link PlacedBlockLedger#isPlacedBy}); {@code PlacedWithinSeconds} only blocks it placed that recently (its recent
 * placements, the newest {@value RecentPlacements#HELD} kept, {@link RecentPlacements#placedWithin});
 * {@code MinKinds} also asks for that many different kinds of block among those counted (a kind is a base block, so a
 * crop's stages are one kind). {@code AtMoment} counts round the block the moment is about ({@link MomentPoint}: the
 * trap harvested, the block broken) where the site asking names one, and round the entity everywhere else.
 * Registered into the engine's entity condition map as {@value #TYPE_NAME} (R700).
 *
 * <p>Cost: a ball of radius 12 is about 7,200 cells, 16 about 17,200, each a read off the loaded chunk sections
 * (a cell in a section not in memory reads as air, so nothing is loaded) and an array read of the block's answer,
 * which is worked out once per block type until the match sets move; {@code Own} and {@code PlacedWithinSeconds} ask
 * their record only of a cell that already matched, and the walk stops as soon as the answer is known. A holder's
 * answer is kept for {@value #KEEP_MILLIS} ms, so a held effect or a bound grant asking every tick walks once a
 * second (well under a millisecond at radius 16); a moment's point is walked fresh each ask. {@code Radius} is held
 * at {@value #MAX_RADIUS} and each side of a {@code Box} at {@value #MAX_SIDE}.
 *
 * <pre>{@code
 * { "Id": "ZigBlocksNear", "Blocks": [ "BlockFamily:Log" ], "Radius": 12, "Min": 40 }
 * { "Id": "ZigBlocksNear", "Blocks": [ "BlockFamily:Crop" ], "Radius": 16, "Min": 20, "Own": true }
 * { "Id": "ZigBlocksNear", "Blocks": [ "BlockFamily:Crop" ], "Box": { "Width": 9, "Height": 3, "Depth": 9 },
 *   "MinKinds": 3 }
 * { "Id": "ZigBlocksNear", "Blocks": [ "Tool_Fishing_Trap" ], "Radius": 8, "Min": 5, "AtMoment": true }
 * }</pre>
 */
public final class ZigBlocksNearCondition extends Condition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigBlocksNear";

    /** The radius in blocks unless written. */
    public static final double DEFAULT_RADIUS = 8.0;

    /** The largest radius walked: a ball of 24 is about 58,000 cells. */
    public static final double MAX_RADIUS = 24.0;

    /** The longest side of a box walked. */
    public static final int MAX_SIDE = 49;

    /** How long a holder's answer is kept before the walk is made again. */
    public static final long KEEP_MILLIS = 1_000L;

    private static final long KEEP_NANOS = KEEP_MILLIS * 1_000_000L;

    /** How many holders' answers are kept before the gone ones are swept. */
    private static final int SWEEP_ABOVE = 256;

    /** A block type's answer is not worked out yet; it matched; it did not. */
    private static final byte UNKNOWN = 0;
    private static final byte YES = 1;
    private static final byte NO = 2;

    /** A box of cells centred on the point. */
    public static final class Box {

        @Nullable
        private Integer width;
        @Nullable
        private Integer height;
        @Nullable
        private Integer depth;

        public static final BuilderCodec<Box> CODEC = BuilderCodec.builder(Box.class, Box::new)
                .append(new KeyedCodec<>("Width", Codec.INTEGER, false), (b, v) -> b.width = v, b -> b.width)
                .metadata(EditorSchema.defaultValue(1L))
                .documentation("Cells across, east to west. 1 when unauthored, at most 49.")
                .add()
                .append(new KeyedCodec<>("Height", Codec.INTEGER, false), (b, v) -> b.height = v, b -> b.height)
                .metadata(EditorSchema.defaultValue(1L))
                .documentation("Cells high, centred on the feet. 1 when unauthored, at most 49.")
                .add()
                .append(new KeyedCodec<>("Depth", Codec.INTEGER, false), (b, v) -> b.depth = v, b -> b.depth)
                .metadata(EditorSchema.defaultValue(1L))
                .documentation("Cells across, north to south. 1 when unauthored, at most 49.")
                .add()
                .build();

        public Box() {
        }

        static int side(@Nullable Integer authored) {
            return authored == null ? 1 : Math.max(1, Math.min(MAX_SIDE, authored));
        }
    }

    @Nullable
    private String[] blocks;
    @Nullable
    private Double radius;
    @Nullable
    private Box box;
    @Nullable
    private Integer min;
    @Nullable
    private Integer max;
    @Nullable
    private Integer minKinds;
    @Nullable
    private Boolean own;
    @Nullable
    private Double placedWithinSeconds;
    @Nullable
    private Boolean atMoment;

    /** {@link #blocks} parsed once, on the first read. */
    @Nullable
    private volatile List<MatchKey> keys;

    /** Each block type index's answer to {@link #keys}, kept until the match sets move. */
    private volatile byte[] byBlock = new byte[0];
    private volatile long byBlockGeneration = Long.MIN_VALUE;

    /** Each block type index's kind (its base block's index), worked out once. */
    private final Map<Integer, Integer> kinds = new ConcurrentHashMap<>();

    /** Each holder's last answer (1 holds, 0 not) and when it is read again. */
    private final Map<Ref<EntityStore>, long[]> kept = new ConcurrentHashMap<>();

    private static final class Holder {
        static final BuilderCodec<ZigBlocksNearCondition> CODEC = BuilderCodec.builder(
                        ZigBlocksNearCondition.class, ZigBlocksNearCondition::new, Condition.BASE_CODEC)
                .documentation("Holds while the number of matching blocks near the entity is inside a range.")
                .append(new KeyedCodec<>("Blocks", Codec.STRING_ARRAY, false), (c, v) -> c.blocks = v,
                        c -> c.blocks)
                .documentation("Which blocks count: a block family (BlockFamily:Log), an item tag (ItemTag:<Tag>) or "
                        + "a name pattern over the block's id (Plant_Crop_*), each asked of the block and of its base "
                        + "block behind a state. Nothing counts when unauthored.")
                .add()
                .append(new KeyedCodec<>("Radius", Codec.DOUBLE, false), (c, v) -> c.radius = v, c -> c.radius)
                .metadata(EditorSchema.defaultValue(DEFAULT_RADIUS))
                .documentation("How far from the entity's feet, in blocks, a block counts, in every direction. 8 "
                        + "when unauthored, at most 24. A Box, when written, is walked instead.")
                .add()
                .append(new KeyedCodec<>("Box", Box.CODEC, false), (c, v) -> c.box = v, c -> c.box)
                .documentation("A box of cells centred on the entity's feet to count in instead of the Radius: "
                        + "Width by Height by Depth. The Radius when unauthored.")
                .add()
                .append(new KeyedCodec<>("Min", Codec.INTEGER, false), (c, v) -> c.min = v, c -> c.min)
                .metadata(EditorSchema.defaultValue(1L))
                .documentation("The fewest matching blocks for it to hold. 1 when unauthored; 0 with Max 0 means "
                        + "none near.")
                .add()
                .append(new KeyedCodec<>("Max", Codec.INTEGER, false), (c, v) -> c.max = v, c -> c.max)
                .documentation("The most matching blocks for it to hold. No limit when unauthored.")
                .add()
                .append(new KeyedCodec<>("MinKinds", Codec.INTEGER, false), (c, v) -> c.minKinds = v,
                        c -> c.minKinds)
                .documentation("The fewest different kinds of block among those counted (a crop's stages are one "
                        + "kind). Not asked when unauthored.")
                .add()
                .append(new KeyedCodec<>("Own", Codec.BOOLEAN, false), (c, v) -> c.own = v, c -> c.own)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: count only blocks this entity placed itself (crops it planted, traps it set). "
                        + "Every matching block when unauthored.")
                .add()
                .append(new KeyedCodec<>("PlacedWithinSeconds", Codec.DOUBLE, false),
                        (c, v) -> c.placedWithinSeconds = v, c -> c.placedWithinSeconds)
                .documentation("Count only blocks this entity placed within this many seconds (3600 is the last "
                        + "hour), from its newest 64 placements. Not asked when unauthored.")
                .add()
                .append(new KeyedCodec<>("AtMoment", Codec.BOOLEAN, false), (c, v) -> c.atMoment = v,
                        c -> c.atMoment)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: count round the block the moment is about (the trap harvested, the block "
                        + "broken) where the one asking names it, a bonus row's or a proc's Holder conditions, and "
                        + "round the entity everywhere else. False when unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigBlocksNearCondition> codec() {
        return Holder.CODEC;
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        try {
            World world = componentAccessor.getExternalData().getWorld();
            if (world == null) {
                return false;
            }
            Vector3i point = Boolean.TRUE.equals(atMoment) ? MomentPoint.current() : null;
            if (point != null) {
                return count(componentAccessor, ref, world, point.x, point.y, point.z);
            }
            long now = System.nanoTime();
            long[] memo = kept.get(ref);
            if (memo == null || now - memo[1] >= 0L) {
                TransformComponent transform = componentAccessor.getComponent(ref,
                        TransformComponent.getComponentType());
                Vector3d at = transform == null ? null : transform.getPosition();
                if (at == null) {
                    return false;
                }
                boolean holds = count(componentAccessor, ref, world, (int) Math.floor(at.x), (int) Math.floor(at.y),
                        (int) Math.floor(at.z));
                memo = new long[] {holds ? 1L : 0L, now + KEEP_NANOS};
                if (kept.size() > SWEEP_ABOVE) {
                    kept.keySet().removeIf(r -> !r.isValid());
                }
                kept.put(ref, memo);
            }
            return memo[0] == 1L;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Walk round the cell and answer the bounds. */
    private boolean count(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull World world, int x, int y, int z) {
        List<MatchKey> parsed = parsed();
        int lowest = min == null ? 1 : Math.max(0, min);
        Integer highest = max == null ? null : Math.max(0, max);
        int needKinds = minKinds == null ? 0 : Math.max(0, minKinds);
        if (parsed.isEmpty()) {
            return lowest <= 0 && needKinds <= 0;
        }
        BlockScan.Cells also = ownership(accessor, ref, world);
        if (also == NOBODY) {
            return lowest <= 0 && needKinds <= 0;
        }
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        byte[] answers = answers();
        BlockScan.Found found = BlockScan.walk(x, y, z, shape(), cursor::blockId, id -> matches(answers, id), also,
                needKinds > 0 ? this::kindOf : null, lowest, needKinds, highest);
        return found.count() >= lowest && (highest == null || found.count() <= highest)
                && found.kinds() >= needKinds;
    }

    /** Stands for "ownership was asked of an entity that owns nothing": nothing counts. */
    private static final BlockScan.Cells NOBODY = (x, y, z) -> false;

    /** The ownership test {@code Own} and {@code PlacedWithinSeconds} ask, null when neither is written. */
    @Nullable
    private BlockScan.Cells ownership(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> ref, @Nonnull World world) {
        boolean recent = placedWithinSeconds != null && placedWithinSeconds > 0.0;
        if (!Boolean.TRUE.equals(own) && !recent) {
            return null;
        }
        PlayerRef player = accessor.getComponent(ref, PlayerRef.getComponentType());
        UUID placer = player == null ? null : player.getUuid();
        UUID worldId = world.getWorldConfig().getUuid();
        if (placer == null || worldId == null) {
            return NOBODY;
        }
        if (recent) {
            long windowMs = (long) (placedWithinSeconds * 1000.0);
            long nowMs = System.currentTimeMillis();
            return (cx, cy, cz) -> RecentPlacements.placedWithin(placer, worldId, cx, cy, cz, nowMs, windowMs);
        }
        PlacedBlockLedger ledger = PlacedBlockLedger.getInstance();
        return (cx, cy, cz) -> ledger.isPlacedBy(placer, worldId, cx, cy, cz);
    }

    /** The walk's shape: the box when written, else the ball of the held radius. */
    @Nonnull
    private BlockScan.Shape shape() {
        if (box != null) {
            return new BlockScan.Shape(0.0, Box.side(box.width), Box.side(box.height), Box.side(box.depth));
        }
        double r = radius == null || !Double.isFinite(radius) ? DEFAULT_RADIUS : radius;
        return new BlockScan.Shape(Math.max(0.0, Math.min(MAX_RADIUS, r)), 0, 0, 0);
    }

    /** Does the block type at {@code id} match, from the answers array, working it out the first time? */
    private boolean matches(@Nonnull byte[] answers, int id) {
        if (id == BlockType.EMPTY_ID || id < 0) {
            return false;
        }
        if (id < answers.length && answers[id] != UNKNOWN) {
            return answers[id] == YES;
        }
        BlockType type = BlockType.getAssetMap().getAsset(id);
        boolean yes = type != null && BlockKeys.matches(parsed(), type.getId());
        if (id < answers.length) {
            answers[id] = yes ? YES : NO;
        }
        return yes;
    }

    /** The answers array for the block types loaded now, emptied when the match sets have moved. */
    @Nonnull
    private byte[] answers() {
        long generation = MatchSets.generation();
        int size = BlockType.getAssetMap().getNextIndex();
        byte[] current = byBlock;
        if (generation != byBlockGeneration || current.length < size) {
            current = new byte[Math.max(size, 0)];
            byBlock = current;
            byBlockGeneration = generation;
        }
        return current;
    }

    /** The kind of the block type at {@code id}: its base block's index. */
    private int kindOf(int id) {
        return kinds.computeIfAbsent(id, index -> {
            BlockType type = BlockType.getAssetMap().getAsset(index);
            if (type == null) {
                return index;
            }
            int base = BlockType.getAssetMap().getIndex(BlockOps.baseItemIdOf(type.getId()));
            return base == Integer.MIN_VALUE ? index : base;
        });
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
