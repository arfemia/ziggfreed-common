package com.ziggfreed.common.world.building;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonInt32;
import org.bson.BsonString;
import org.bson.BsonValue;
import org.joml.Vector3i;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.util.ZigScheduler;
import com.ziggfreed.common.world.BlockOps;
import com.ziggfreed.common.world.placed.PlacedBlockLedger;

/**
 * A blueprint: the player's own placed blocks between a builder's square's two marks, saved on the square itself
 * (its stack's {@value #KEY} metadata, one build a square, so it survives a restart and travels with the tool), and
 * raised again anywhere from the player's bag a course (one layer) at a time, turned to face the way the player faces
 * as they raise it. Each block is laid through {@link BagPlacements}, so the world's building rule, a claim mod and
 * the native place event are asked for every one, and a block the bag runs out of is skipped.
 */
@Internal
public final class Blueprints {

    /** The metadata key the saved build rides on the square. */
    public static final String KEY = "ZigBlueprint";

    private static final String LANG = "ziggfreedcommon.build.";

    private Blueprints() {
    }

    /** One saved block: where it sits from the build's lowest corner, its item and its rotation index. */
    public record Cell(int x, int y, int z, @Nonnull String itemId, int rotation) {
    }

    /** A saved build: the way its maker faced when saving (0 +Z, 1 +X, 2 -Z, 3 -X) and its blocks. */
    public record Build(int facing, @Nonnull List<Cell> cells) {
    }

    /**
     * The player's own placed blocks in the box between {@code a} and {@code b}, offsets from its lowest corner. Null
     * when a side is longer than {@code maxSide}. World thread.
     */
    @Nullable
    public static Build collect(@Nonnull World world, @Nonnull UUID player, @Nonnull Vector3i a, @Nonnull Vector3i b,
            int maxSide, int facing) {
        int x0 = Math.min(a.x, b.x);
        int y0 = Math.min(a.y, b.y);
        int z0 = Math.min(a.z, b.z);
        int x1 = Math.max(a.x, b.x);
        int y1 = Math.max(a.y, b.y);
        int z1 = Math.max(a.z, b.z);
        if (x1 - x0 + 1 > maxSide || y1 - y0 + 1 > maxSide || z1 - z0 + 1 > maxSide) {
            return null;
        }
        UUID worldId = world.getWorldConfig().getUuid();
        ChunkStore chunks = world.getChunkStore();
        PlacedBlockLedger ledger = PlacedBlockLedger.getInstance();
        List<Cell> cells = new ArrayList<>();
        for (int y = y0; y <= y1; y++) {
            for (int x = x0; x <= x1; x++) {
                for (int z = z0; z <= z1; z++) {
                    if (!ledger.isPlacedBy(player, worldId, x, y, z)) {
                        continue;
                    }
                    String item = BlockOps.blockItemIdAt(chunks, x, y, z);
                    if (item == null || "Empty".equals(item)) {
                        continue;
                    }
                    Integer rotation = BlockOps.rotationIndexAt(chunks, x, y, z);
                    cells.add(new Cell(x - x0, y - y0, z - z0, BlockOps.baseItemIdOf(item),
                            rotation == null ? 0 : rotation));
                }
            }
        }
        return new Build(facing, cells);
    }

    /** {@code build} as the square's metadata. */
    @Nonnull
    public static BsonDocument write(@Nonnull Build build) {
        BsonArray cells = new BsonArray();
        for (Cell cell : build.cells()) {
            BsonDocument doc = new BsonDocument();
            doc.put("X", new BsonInt32(cell.x()));
            doc.put("Y", new BsonInt32(cell.y()));
            doc.put("Z", new BsonInt32(cell.z()));
            doc.put("Item", new BsonString(cell.itemId()));
            doc.put("Rotation", new BsonInt32(cell.rotation()));
            cells.add(doc);
        }
        BsonDocument out = new BsonDocument();
        out.put("Facing", new BsonInt32(build.facing()));
        out.put("Cells", cells);
        return out;
    }

    /** The build saved on {@code square}, or null when it holds none or it cannot be read. */
    @Nullable
    public static Build read(@Nullable ItemStack square) {
        try {
            // Codec.BSON_DOCUMENT and ItemStack.getMetadata both wait on the engine's component-style metadata.
            // DEPRECATION-KEPT: the engine names no successor for Codec.BSON_DOCUMENT; the one other read of a stack's raw metadata encodes the whole stack through ItemStack.CODEC (zc-entity's ItemReadings).
            BsonDocument doc = square == null ? null : square.getFromMetadataOrNull(KEY, Codec.BSON_DOCUMENT);
            if (doc == null) {
                return null;
            }
            int facing = doc.getInt32("Facing", new BsonInt32(0)).getValue();
            List<Cell> cells = new ArrayList<>();
            for (BsonValue entry : doc.getArray("Cells", new BsonArray())) {
                if (!entry.isDocument()) {
                    continue;
                }
                BsonDocument c = entry.asDocument();
                String item = c.getString("Item", new BsonString("")).getValue();
                if (!item.isBlank()) {
                    cells.add(new Cell(c.getInt32("X").getValue(), c.getInt32("Y").getValue(),
                            c.getInt32("Z").getValue(), item, c.getInt32("Rotation", new BsonInt32(0)).getValue()));
                }
            }
            return new Build(facing, cells);
        } catch (Throwable t) {
            SafeLog.fine("[build] a saved blueprint could not be read: " + t.getMessage());
            return null;
        }
    }

    /**
     * The cells of {@code build} turned by {@code turns} quarter turns (each maps {@code (x, z)} to {@code (z, -x)},
     * the engine's {@code Rotation.Ninety}) and set back on their lowest corner. Pure.
     */
    @Nonnull
    public static List<Cell> turned(@Nonnull Build build, int turns) {
        int k = Math.floorMod(turns, 4);
        List<Cell> out = new ArrayList<>(build.cells().size());
        int minX = Integer.MAX_VALUE;
        int minZ = Integer.MAX_VALUE;
        for (Cell cell : build.cells()) {
            int x = cell.x();
            int z = cell.z();
            for (int i = 0; i < k; i++) {
                int nx = z;
                z = -x;
                x = nx;
            }
            minX = Math.min(minX, x);
            minZ = Math.min(minZ, z);
            out.add(new Cell(x, cell.y(), z, cell.itemId(), turnedRotation(cell.rotation(), k)));
        }
        List<Cell> settled = new ArrayList<>(out.size());
        for (Cell cell : out) {
            settled.add(new Cell(cell.x() - minX, cell.y(), cell.z() - minZ, cell.itemId(), cell.rotation()));
        }
        return settled;
    }

    private static int turnedRotation(int index, int turns) {
        try {
            RotationTuple tuple = RotationTuple.get(index);
            Rotation yaw = tuple.yaw();
            for (int i = 0; i < turns; i++) {
                yaw = yaw.add(Rotation.Ninety);
            }
            return RotationTuple.of(yaw, tuple.pitch(), tuple.roll()).index();
        } catch (Throwable t) {
            return index;
        }
    }

    /**
     * Raise {@code build} for the player with its lowest corner at {@code anchor}, turned from its saved facing to
     * {@code facing}, one course every {@code courseMs}: each course a world task, every block laid from the bag. The
     * player hears how many blocks went down once the last course is done. World thread.
     */
    public static void raise(@Nonnull World world, @Nonnull UUID player, @Nonnull Build build,
            @Nonnull Vector3i anchor, int facing, long courseMs) {
        List<Cell> cells = turned(build, facing - build.facing());
        TreeMap<Integer, List<Cell>> courses = new TreeMap<>();
        for (Cell cell : cells) {
            courses.computeIfAbsent(cell.y(), y -> new ArrayList<>()).add(cell);
        }
        int[] placed = {0};
        int total = cells.size();
        int step = 0;
        for (List<Cell> course : courses.values()) {
            boolean last = step == courses.size() - 1;
            Runnable run = () -> world.execute(() -> {
                placed[0] += layCourse(world, player, anchor, course);
                if (last) {
                    tell(player, Msg.key(LANG + "blueprint.raised", (long) placed[0], (long) total));
                }
            });
            long delay = Math.max(0L, courseMs) * step;
            if (delay == 0L) {
                run.run();
            } else {
                ZigScheduler.schedule(run, delay, TimeUnit.MILLISECONDS);
            }
            step++;
        }
    }

    /** Lay one course from the bag; answers how many blocks went down. World thread. */
    private static int layCourse(@Nonnull World world, @Nonnull UUID player, @Nonnull Vector3i anchor,
            @Nonnull List<Cell> course) {
        PlayerRef owner = Universe.get().getPlayer(player);
        Ref<EntityStore> ref = owner == null ? null : owner.getReference();
        if (ref == null || !ref.isValid() || !world.getWorldConfig().getUuid().equals(owner.getWorldUuid())) {
            return 0;
        }
        int placed = 0;
        for (Cell cell : course) {
            BagPlacements.Outcome outcome = BagPlacements.place(world, ref, world.getEntityStore().getStore(),
                    anchor.x + cell.x(), anchor.y + cell.y(), anchor.z + cell.z(), cell.itemId(),
                    new BagPlacements.Context(1.0, RotationTuple.get(cell.rotation())));
            if (outcome == BagPlacements.Outcome.PLACED) {
                placed++;
            } else if (outcome == BagPlacements.Outcome.NOT_ALLOWED || outcome == BagPlacements.Outcome.REFUSED) {
                return placed;
            }
        }
        return placed;
    }

    static void tell(@Nonnull UUID player, @Nonnull Message line) {
        try {
            PlayerRef ref = Universe.get().getPlayer(player);
            if (ref != null) {
                ref.sendMessage(line);
            }
        } catch (Throwable t) {
            SafeLog.fine("[build] a builder could not be told: " + t.getMessage());
        }
    }
}
