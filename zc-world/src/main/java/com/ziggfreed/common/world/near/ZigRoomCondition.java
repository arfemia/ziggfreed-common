package com.ziggfreed.common.world.near;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.world.SectionBlockCursor;

/**
 * An entity condition: is the entity standing in a closed room with what a home has? The room is the open space round
 * the entity's feet that a bounded flood fill ({@link RoomScan}) finds shut in on every side by solid blocks (walls, a
 * roof, a closed door and window), within {@code Reach} blocks and {@code MaxCells} open cells; a fill that meets sky,
 * a section the server has not loaded, a gap in the walls or more cells than the cap is open (a door block counts as a
 * wall whether it stands open or shut, since the game keeps it solid), and the work is never more
 * than the cap's cells whatever lies round. Every {@code Needs} entry (blocks of a family, tag or name, as
 * {@link ZigBlocksNearCondition}'s {@code Blocks}) must also be found within {@code Within} blocks of the entity.
 * {@code BuiltShare} asks that a share of the room's walls and roof be blocks the entity placed, and {@code OwnNeeds}
 * that the needed blocks be ones it placed (the placed-block ledger's one answer, {@link Ownership}). Registered into
 * the engine's entity condition map as {@value #TYPE_NAME} (R700).
 *
 * <p>Cost: at the default caps a fill reads at most 700 open cells and their 4,200 neighbours, and each need walks a
 * ball of {@code Within}; a holder's answer is kept for {@value #KEEP_MILLIS} ms, so a moment's ask or a held effect's
 * every tick costs one walk a few seconds, and an entity with no room round it ends the fill at its first open face.
 *
 * <pre>{@code
 * { "Id": "ZigRoom", "Within": 8, "BuiltShare": 50, "OwnNeeds": true,
 *   "Needs": [ { "Blocks": [ "BlockFamily:Bed" ] }, { "Blocks": [ "BlockFamily:Light" ] },
 *              { "Blocks": [ "ItemTag:Type=Bench" ] } ] }
 * }</pre>
 */
@Internal
public final class ZigRoomCondition extends Condition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigRoom";

    public static final double DEFAULT_WITHIN = 8.0;
    public static final double MAX_WITHIN = 16.0;
    public static final int DEFAULT_REACH = 10;
    public static final int DEFAULT_MAX_CELLS = 700;

    /** How long a holder's answer is kept before the fill is made again. */
    public static final long KEEP_MILLIS = 3_000L;

    private static final long KEEP_NANOS = KEEP_MILLIS * 1_000_000L;
    private static final int SWEEP_ABOVE = 256;

    /** One thing the room must hold: any block of {@link #blocks}, at least {@link #min} of them. */
    public static final class Need {

        @Nullable
        private String[] blocks;
        @Nullable
        private Integer min;

        public static final BuilderCodec<Need> CODEC = BuilderCodec.builder(Need.class, Need::new)
                .append(new KeyedCodec<>("Blocks", Codec.STRING_ARRAY, false), (n, v) -> n.blocks = v, n -> n.blocks)
                .documentation("Which blocks count: a block family (BlockFamily:Bed), an item tag (ItemTag:Type=Bench) "
                        + "or a name pattern over the block's id, as ZigBlocksNear's Blocks. Nothing counts when "
                        + "unauthored, so the need is never met.")
                .add()
                .append(new KeyedCodec<>("Min", Codec.INTEGER, false), (n, v) -> n.min = v, n -> n.min)
                .metadata(EditorSchema.defaultValue(1L))
                .documentation("The fewest matching blocks. 1 when unauthored.")
                .add()
                .build();

        public Need() {
        }
    }

    /** Whom besides the entity counts as a builder: a {@link RoomBuilders} rule and its parameter. */
    public static final class BuiltBy {

        @Nullable
        private String kind;
        @Nullable
        private String param;

        public static final BuilderCodec<BuiltBy> CODEC = BuilderCodec.builder(BuiltBy.class, BuiltBy::new)
                .append(new KeyedCodec<>("Kind", Codec.STRING, false), (b, v) -> b.kind = v, b -> b.kind)
                .documentation("The kind of builder that counts besides the entity itself: Pick, a player who holds "
                        + "the talent named by Param (Track/Pick). A kind nothing answers counts nobody.")
                .add()
                .append(new KeyedCodec<>("Param", Codec.STRING, false), (b, v) -> b.param = v, b -> b.param)
                .documentation("What the kind asks about (Track/Pick for Pick).")
                .add()
                .build();

        public BuiltBy() {
        }
    }

    @Nullable
    private Need[] needs;
    @Nullable
    private Double within;
    @Nullable
    private Integer reach;
    @Nullable
    private Integer maxCells;
    @Nullable
    private Double builtShare;
    @Nullable
    private Boolean ownNeeds;
    @Nullable
    private BuiltBy builtBy;

    /** Each need's keys, parsed once. */
    @Nullable
    private volatile List<List<MatchKey>> parsedNeeds;

    private final Map<Ref<EntityStore>, long[]> kept = new ConcurrentHashMap<>();

    private static final class Holder {
        static final BuilderCodec<ZigRoomCondition> CODEC = BuilderCodec.builder(ZigRoomCondition.class,
                        ZigRoomCondition::new, Condition.BASE_CODEC)
                .documentation("Holds while the entity stands in a closed room that holds what Needs names.")
                .append(new KeyedCodec<>("Needs", new ArrayCodec<>(Need.CODEC,
                        Need[]::new), false), (c, v) -> c.needs = v, c -> c.needs)
                .documentation("What the room must hold within Within blocks: each entry names blocks and how many. "
                        + "Nothing is asked when unauthored.")
                .add()
                .append(new KeyedCodec<>("Within", Codec.DOUBLE, false), (c, v) -> c.within = v, c -> c.within)
                .metadata(EditorSchema.defaultValue(DEFAULT_WITHIN))
                .documentation("How far from the entity's feet, in blocks, a needed block counts. 8 when unauthored, "
                        + "at most 16.")
                .add()
                .append(new KeyedCodec<>("Reach", Codec.INTEGER, false), (c, v) -> c.reach = v, c -> c.reach)
                .metadata(EditorSchema.defaultValue((long) DEFAULT_REACH))
                .documentation("The farthest the room may run from the entity along any axis, in blocks: a space "
                        + "open further than this (a roof that is sky, a hall that runs on) is no room. 10 when "
                        + "unauthored, at most 16.")
                .add()
                .append(new KeyedCodec<>("MaxCells", Codec.INTEGER, false), (c, v) -> c.maxCells = v,
                        c -> c.maxCells)
                .metadata(EditorSchema.defaultValue((long) DEFAULT_MAX_CELLS))
                .documentation("The most open cells the room may hold: a bigger space is no room. 700 when "
                        + "unauthored, at most 2000.")
                .add()
                .append(new KeyedCodec<>("BuiltShare", Codec.DOUBLE, false), (c, v) -> c.builtShare = v,
                        c -> c.builtShare)
                .documentation("The share, in percent, of the room's walls and roof (not its floor) that must be "
                        + "blocks the entity placed. Not asked when unauthored.")
                .add()
                .append(new KeyedCodec<>("BuiltBy", BuiltBy.CODEC, false), (c, v) -> c.builtBy = v,
                        c -> c.builtBy)
                .documentation("Whom besides the entity counts as the builder for BuiltShare and OwnNeeds: a block "
                        + "placed counts only when a player this rule names placed it (the entity itself only if it passes "
                        + "the rule too), so a guest in a host's room is served and a room nobody of that kind built is not. Only the entity's own blocks count when unauthored.")
                .add()
                .append(new KeyedCodec<>("OwnNeeds", Codec.BOOLEAN, false), (c, v) -> c.ownNeeds = v,
                        c -> c.ownNeeds)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the needed blocks count only when the entity placed them. Every block when "
                        + "unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigRoomCondition> codec() {
        return Holder.CODEC;
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        try {
            World world = accessor.getExternalData().getWorld();
            if (world == null) {
                return false;
            }
            long now = System.nanoTime();
            long[] memo = kept.get(ref);
            if (memo == null || now - memo[1] >= 0L) {
                TransformComponent transform = accessor.getComponent(ref, TransformComponent.getComponentType());
                Vector3d at = transform == null ? null : transform.getPosition();
                if (at == null) {
                    return false;
                }
                boolean holds = inRoom(accessor, ref, world, (int) Math.floor(at.x), (int) Math.floor(at.y),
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

    /** Fill from the open cell nearest the feet and ask what it found. */
    private boolean inRoom(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull World world, int x, int y, int z) {
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        RoomScan.Cells cells = (cx, cy, cz) -> stateOf(cursor.blockIdOrUnseen(cx, cy, cz));
        int[] start = startCell(cells, x, y, z);
        if (start == null) {
            return false;
        }
        BlockScan.Cells owned = ownership(accessor, ref, world);
        double share = builtShare == null ? 0.0 : Math.max(0.0, Math.min(100.0, builtShare));
        RoomScan.Result room = RoomScan.fill(start[0], start[1], start[2], reach == null ? DEFAULT_REACH : reach,
                maxCells == null ? DEFAULT_MAX_CELLS : maxCells, cells, share > 0.0 ? owned : null);
        if (!room.closed()) {
            return false;
        }
        if (share > 0.0 && !RoomScan.builtShare(room.shellOwned(), room.shell(), share)) {
            return false;
        }
        return needsMet(accessor, ref, world, cursor, x, y, z);
    }

    /** The test a cell passes to count as built by the entity, or by a builder {@code BuiltBy} names; null counts all. */
    @Nullable
    private BlockScan.Cells ownership(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull World world) {
        BlockScan.Cells own = Ownership.of(accessor, ref, world, true, null);
        RoomBuilders.Rule rule = builtBy == null ? null : RoomBuilders.of(builtBy.kind);
        return rule == null ? own : Ownership.orBuiltBy(own, world, rule, builtBy.param);
    }

    /** The cell the fill starts from: the feet, else the cell above, else a neighbour, whichever is open first. */
    @Nullable
    private static int[] startCell(@Nonnull RoomScan.Cells cells, int x, int y, int z) {
        int[][] tries = {{0, 0, 0}, {0, 1, 0}, {1, 0, 0}, {-1, 0, 0}, {0, 0, 1}, {0, 0, -1}, {1, 1, 0}, {-1, 1, 0},
            {0, 1, 1}, {0, 1, -1}};
        for (int[] d : tries) {
            if (cells.at(x + d[0], y + d[1], z + d[2]) == RoomScan.OPEN) {
                return new int[] {x + d[0], y + d[1], z + d[2]};
            }
        }
        return null;
    }

    /** Is every need found within reach of the feet? */
    private boolean needsMet(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull World world, @Nonnull SectionBlockCursor cursor, int x, int y, int z) {
        List<List<MatchKey>> wanted = parsed();
        if (needs == null || wanted.isEmpty()) {
            return true;
        }
        double radius = within == null || !Double.isFinite(within) ? DEFAULT_WITHIN
                : Math.max(0.0, Math.min(MAX_WITHIN, within));
        BlockScan.Cells own = Boolean.TRUE.equals(ownNeeds) ? ownership(accessor, ref, world) : null;
        if (own == Ownership.NOBODY) {
            return false;
        }
        BlockScan.Shape ball = new BlockScan.Shape(radius, 0, 0, 0);
        for (int i = 0; i < wanted.size(); i++) {
            List<MatchKey> keys = wanted.get(i);
            Integer min = needs[i] == null ? null : needs[i].min;
            int need = min == null ? 1 : Math.max(0, min);
            if (keys.isEmpty()) {
                return false;
            }
            BlockScan.Found found = BlockScan.walk(x, y, z, ball, cursor::blockId, id -> matches(keys, id), own, null,
                    need, 0, null);
            if (found.count() < need) {
                return false;
            }
        }
        return true;
    }

    private static boolean matches(@Nonnull List<MatchKey> keys, int id) {
        if (id == BlockType.EMPTY_ID || id < 0) {
            return false;
        }
        BlockType type = BlockType.getAssetMap().getAsset(id);
        return type != null && BlockKeys.matches(keys, type.getId());
    }

    /** The fill's reading of a block id: air is open, a solid block is a wall, an unloaded cell is unseen. */
    private static int stateOf(int id) {
        if (id == SectionBlockCursor.UNSEEN) {
            return RoomScan.UNSEEN;
        }
        if (id == BlockType.EMPTY_ID || id < 0) {
            return RoomScan.OPEN;
        }
        BlockType type = BlockType.getAssetMap().getAsset(id);
        return type != null && type.getMaterial() == BlockMaterial.Solid ? RoomScan.SOLID : RoomScan.OPEN;
    }

    @Nonnull
    private List<List<MatchKey>> parsed() {
        List<List<MatchKey>> cached = parsedNeeds;
        if (cached == null) {
            List<List<MatchKey>> built = new ArrayList<>();
            if (needs != null) {
                for (Need need : needs) {
                    built.add(need == null ? List.of() : BlockKeys.parse(need.blocks));
                }
            }
            cached = List.copyOf(built);
            parsedNeeds = cached;
        }
        return cached;
    }
}
