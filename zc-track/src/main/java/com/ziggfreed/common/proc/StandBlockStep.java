package com.ziggfreed.common.proc;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.world.temp.TempBlockSets;
import com.ziggfreed.common.world.temp.TempBlocks;

/**
 * A proc's {@code StandBlock} action: stands a block ahead of the holder for {@code Seconds}, theirs alone (a rally
 * banner, a marker post). It goes down through zc-world's {@link TempBlockSets}: the engine's own place path as the
 * holder (the world's building rules, a claim, an instance all asked), only into air, nothing handed back; at most one
 * per holder and {@code Key}, so standing another takes the first away; and it is taken away at its time, when the
 * holder dies or leaves the server. Where the block cannot go (a claim, a world that does not allow building, no room)
 * nothing happens and nothing errors: the rest of the proc's action still runs.
 *
 * <pre>{@code
 * "StandBlock": { "Block": "Furniture_Outlander_Banner", "Seconds": { "Base": 60 }, "Key": "Rally_Banner" }
 * }</pre>
 */
public final class StandBlockStep {

    /** How long the block stands unless written, in seconds. */
    public static final double DEFAULT_SECONDS = 30.0;

    /** The longest it stands, whatever {@code Seconds} says. */
    public static final double SECONDS_CAP = 600.0;

    /** How far ahead of the holder's feet it stands unless written, in blocks. */
    public static final double DEFAULT_AHEAD = 1.0;

    /** The key unless written. */
    public static final String DEFAULT_KEY = "Block";

    @Nullable protected String block;
    @Nullable protected FactorFormula seconds;
    @Nullable protected String key;
    @Nullable protected Double ahead;
    @Nullable protected Boolean inInstances;
    @Nullable protected Boolean needsWall;

    public static final BuilderCodec<StandBlockStep> CODEC = BuilderCodec.builder(StandBlockStep.class,
                    StandBlockStep::new)
            .appendInherited(new KeyedCodec<>("Block", Codec.STRING, false),
                    (o, v) -> o.block = v, o -> o.block, (o, p) -> o.block = p.block)
            .metadata(EditorSchema.assetRef(BlockType.class))
            .documentation("The block that stands, by id. Nothing stands when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Seconds", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (o, v) -> o.seconds = v, o -> o.seconds, (o, p) -> o.seconds = p.seconds)
            .documentation("How long it stands before it crumbles, a formula, in seconds, never past 600. Not scaled "
                    + "by the proc's strength. 30 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Key", Codec.STRING, false),
                    (o, v) -> o.key = v, o -> o.key, (o, p) -> o.key = p.key)
            .documentation("What the holder's block is called: standing another under the same key takes the first "
                    + "away, so a holder has at most one. 'Block' when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Ahead", Codec.DOUBLE, false),
                    (o, v) -> o.ahead = v, o -> o.ahead, (o, p) -> o.ahead = p.ahead)
            .metadata(EditorSchema.defaultValue(DEFAULT_AHEAD))
            .documentation("How many blocks ahead of the holder's feet it stands, along where they face (0 to 4). "
                    + "1 when unauthored: the holder's own cell never takes a block.").add()
            .appendInherited(new KeyedCodec<>("InInstances", Codec.BOOLEAN, false),
                    (o, v) -> o.inInstances = v, o -> o.inInstances, (o, p) -> o.inInstances = p.inInstances)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True: it may stand in an instance world (a dungeon, an event run). False when "
                    + "unauthored: nothing stands there.").add()
            .appendInherited(new KeyedCodec<>("NeedsWall", Codec.BOOLEAN, false),
                    (o, v) -> o.needsWall = v, o -> o.needsWall, (o, p) -> o.needsWall = p.needsWall)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True for a block that hangs on a wall (a banner): it stands only in a free cell at the "
                    + "holder's level with a block to its west or east, tried ahead of the holder first and then "
                    + "around them, and nothing stands where there is none. False when unauthored.").add()
            .build();

    public StandBlockStep() {
    }

    /** The block named, or null. */
    @Nullable
    public String block() {
        return block == null || block.isBlank() ? null : block.trim();
    }

    @Nullable
    public FactorFormula seconds() {
        return seconds;
    }

    /** The key, {@value #DEFAULT_KEY} when unwritten. */
    @Nonnull
    public String key() {
        return key == null || key.isBlank() ? DEFAULT_KEY : key.trim();
    }

    /** Blocks ahead, held to [0, 4]. */
    public double ahead() {
        double a = ahead == null || !Double.isFinite(ahead) ? DEFAULT_AHEAD : ahead;
        return Math.max(0.0, Math.min(4.0, a));
    }

    public boolean needsWall() {
        return Boolean.TRUE.equals(needsWall);
    }

    public boolean inInstances() {
        return Boolean.TRUE.equals(inInstances);
    }

    /** The stand's length in milliseconds for {@code secondsRead}, held to [0, {@value #SECONDS_CAP}] seconds. Pure. */
    static long lifeMs(double secondsRead) {
        double s = Double.isFinite(secondsRead) ? secondsRead : DEFAULT_SECONDS;
        return (long) (Math.max(0.0, Math.min(SECONDS_CAP, s)) * 1000.0);
    }

    /**
     * The cell a block stands in: {@code ahead} blocks along the flat heading {@code (lookX, lookZ)} from the feet at
     * {@code (x, y, z)}, at the feet's level. A look straight up or down faces north (+z). Pure.
     */
    @Nonnull
    static int[] cellAhead(double x, double y, double z, double lookX, double lookZ, double ahead) {
        double len = Math.hypot(lookX, lookZ);
        double hx = len < 1.0E-3 ? 0.0 : lookX / len;
        double hz = len < 1.0E-3 ? 1.0 : lookZ / len;
        return new int[] {(int) Math.floor(x + hx * ahead), (int) Math.floor(y), (int) Math.floor(z + hz * ahead)};
    }

    /**
     * The cells to try, best first: the cell {@code ahead} of the feet, then the eight around the feet's own cell,
     * nearest the first one first. Pure.
     */
    @Nonnull
    static java.util.List<int[]> candidates(double x, double y, double z, double lookX, double lookZ, double ahead) {
        int[] first = cellAhead(x, y, z, lookX, lookZ, ahead);
        java.util.List<int[]> out = new java.util.ArrayList<>();
        out.add(first);
        int fx = (int) Math.floor(x);
        int fz = (int) Math.floor(z);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                int[] cell = {fx + dx, first[1], fz + dz};
                if ((dx != 0 || dz != 0) && (cell[0] != first[0] || cell[2] != first[2])) {
                    out.add(cell);
                }
            }
        }
        out.subList(1, out.size()).sort(java.util.Comparator.comparingInt(
                c -> (c[0] - first[0]) * (c[0] - first[0]) + (c[2] - first[2]) * (c[2] - first[2])));
        return out;
    }

    /** A proc's {@code StandBlock}: ahead of the holder. Placed in a world task, outside any system's tick. */
    static void runForProc(@Nonnull ProcMoment moment, @Nonnull StandBlockStep step, @Nonnull FactorContext context) {
        Ref<EntityStore> holder = moment.holder();
        String blockId = step.block();
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        if (blockId == null || holder == null || !holder.isValid()) {
            return;
        }
        Vector3d feet = Nearby.positionOf(accessor, holder);
        World world = accessor.getExternalData().getWorld();
        UUIDComponent id = accessor.getComponent(holder, UUIDComponent.getComponentType());
        HeadRotation head = accessor.getComponent(holder, HeadRotation.getComponentType());
        if (feet == null || world == null || id == null) {
            return;
        }
        Vector3d look = head == null ? null : head.getDirection();
        java.util.List<int[]> cells = step.needsWall()
                ? candidates(feet.x, feet.y, feet.z, look == null ? 0.0 : look.x, look == null ? 1.0 : look.z,
                        step.ahead())
                : java.util.List.of(cellAhead(feet.x, feet.y, feet.z, look == null ? 0.0 : look.x,
                        look == null ? 1.0 : look.z, step.ahead()));
        long life = lifeMs(step.seconds() == null ? DEFAULT_SECONDS : Procs.evaluate(step.seconds(), context));
        UUID player = id.getUuid();
        String key = step.key();
        boolean allowInstance = step.inInstances();
        world.execute(() -> {
            try {
                if (!holder.isValid()) {
                    return;
                }
                for (int[] cell : cells) {
                    TempBlocks.Outcome outcome = TempBlockSets.stand(world, holder, world.getEntityStore().getStore(),
                            player, key, blockId, cell[0], cell[1], cell[2], life, allowInstance);
                    // Only a cell that cannot take it (nothing whole to stand on or hang from, a body in it, no air)
                    // sends it to the next.
                    if (outcome != TempBlocks.Outcome.UNSUPPORTED && outcome != TempBlocks.Outcome.OCCUPIED
                            && outcome != TempBlocks.Outcome.NOT_AIR) {
                        break;
                    }
                }
            } catch (Throwable t) {
                Procs.failed("a standing block", t);
            }
        });
    }
}
