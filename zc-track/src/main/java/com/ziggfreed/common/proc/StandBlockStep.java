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
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.feedback.Notify;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.world.BlockAsk;
import com.ziggfreed.common.world.temp.TempBlockSets;
import com.ziggfreed.common.world.temp.TempBlocks;

/**
 * A proc's {@code StandBlock} action: stands a block ahead of the holder (or, where that cell cannot take it, in the nearest of the cells around them) for {@code Seconds}, theirs alone (a rally
 * banner, a marker post). It goes down through zc-world's {@link TempBlockSets}: the engine's own place path as the
 * holder (the world's building rules, a claim, an instance all asked), only into air (or over a natural soft plant, taken
 * with no drop), only where the game's support physics keeps it standing, nothing handed back; at most one
 * per holder and {@code Key}, so standing another takes the first away; and it is taken away at its time, when the
 * holder dies or leaves the server. Where the holder may not build ({@link BlockAsk}: a claim, a world that does not
 * allow building such as the Forgotten Temple, an instance) nothing is planted or recorded and nothing errors: the rest
 * of the proc's action still runs, its wait is spent, and the holder is told the check's own plain line
 * ({@link BlockAsk#tell}). Where it cannot go for want of solid ground, a solid wall or
 * room the holder is told so and the step is refused, or, found only in the world task, the proc's own wait, already
 * stamped, is given back through {@link Procs#refundWait}.
 *
 * <pre>{@code
 * "StandBlock": { "Block": "Furniture_Human_Ruins_Banner_Double", "Seconds": { "Base": 60 }, "Key": "Rally_Banner" }
 * }</pre>
 */
@Internal
public final class StandBlockStep {

    /** How long the block stands unless written, in seconds. */
    public static final double DEFAULT_SECONDS = 30.0;

    /** The longest it stands, whatever {@code Seconds} says. */
    public static final double SECONDS_CAP = 600.0;

    /** How far ahead of the holder's feet it stands unless written, in blocks. */
    public static final double DEFAULT_AHEAD = 1.0;

    /** The key unless written. */
    public static final String DEFAULT_KEY = "Block";

    /** What the holder reads when a block that hangs on a wall found no whole block to hang from (this module's proc lang). */
    static final String REFUSED_WALL_KEY = "ziggfreedcommon.proc.stand.refused_wall";

    /** What the holder reads when every cell tried held something (a block, a creature) and the block could not stand. */
    static final String REFUSED_ROOM_KEY = "ziggfreedcommon.proc.stand.refused_room";

    /** What the holder reads when a block that stands on the ground found no solid, level ground. */
    static final String REFUSED_GROUND_KEY = "ziggfreedcommon.proc.stand.refused_ground";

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
                    + "holder's level with a whole block (not a plant, a slab or a model) to its west or east, tried "
                    + "ahead of the holder first and then around them; where there is none nothing stands and the "
                    + "holder is told it needs a solid wall. False when unauthored.").add()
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

    /**
     * Does the world alone refuse the block in every cell ({@link TempBlockSets#preview}: each cell either holds no room
     * or offers nothing whole to stand on or hang from)? {@link TempBlocks.Outcome#UNSUPPORTED} when at least one cell
     * lacks support, {@link TempBlocks.Outcome#NOT_AIR} when every cell holds a block, null when a cell would stand or
     * the preview cannot read one, which leaves the answer to the placing itself. Reads only.
     */
    @Nullable
    static TempBlocks.Outcome refusedUpFront(@Nonnull World world, @Nonnull UUID player, @Nonnull String key,
            @Nonnull String blockId, @Nonnull java.util.List<int[]> cells) {
        boolean unsupported = false;
        for (int[] cell : cells) {
            TempBlocks.Outcome outcome = TempBlockSets.preview(world, player, key, blockId, cell[0], cell[1], cell[2]);
            if (outcome == TempBlocks.Outcome.UNSUPPORTED) {
                unsupported = true;
            } else if (outcome != TempBlocks.Outcome.NOT_AIR) {
                return null;
            }
        }
        return unsupported ? TempBlocks.Outcome.UNSUPPORTED : TempBlocks.Outcome.NOT_AIR;
    }

    /**
     * The one check ({@link BlockAsk}) over every candidate cell: {@link BlockAsk.Refusal#NONE} as soon as one cell may
     * take a block for the holder, else the first cell's refusal (then nothing is planted, and the proc runs on). World
     * thread, through the proc's own accessor.
     */
    @Nonnull
    private static BlockAsk.Refusal refusedEverywhere(@Nonnull World world, @Nonnull Ref<EntityStore> holder,
            @Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull java.util.List<int[]> cells,
            boolean allowInstance) {
        BlockAsk.Refusal first = BlockAsk.Refusal.NONE;
        for (int[] cell : cells) {
            BlockAsk.Refusal refusal = BlockAsk.ask(world, holder, accessor, BlockAsk.Act.PLACE, null, cell[0], cell[1],
                    cell[2], allowInstance);
            if (!refusal.refuses()) {
                return BlockAsk.Refusal.NONE;
            }
            if (!first.refuses()) {
                first = refusal;
            }
        }
        return first;
    }

    /**
     * A proc's {@code StandBlock}: ahead of the holder. Where the holder may build in none of the cells
     * ({@link BlockAsk}) nothing is planted and the proc runs on (its mark and light show, its wait is spent), the
     * check's own line said ({@link BlockAsk#tell}: "You can't build here.", "Nothing can be built or broken
     * here."). A block the world alone refuses in every cell for want of support or room is refused at once
     * ({@link ProcActions#refused}, no wait stamped) with its line; otherwise placed in a world task, outside any
     * system's tick, where a refusal for
     * want of support or room that only shows then (a creature in every cell, a change between the two) gives the
     * proc's wait back ({@link Procs#refundWait}) with its line.
     * A cell the holder may not build in is passed over for the next there too. What stays after that: every cell left
     * refused by a claim or the world's rule (the proc ran, as designed) and the light and mark its other entries
     * already showed.
     */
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
        java.util.List<int[]> cells = candidates(feet.x, feet.y, feet.z, look == null ? 0.0 : look.x,
                look == null ? 1.0 : look.z, step.ahead());
        long life = lifeMs(step.seconds() == null ? DEFAULT_SECONDS : Procs.evaluate(step.seconds(), context));
        UUID player = id.getUuid();
        String key = step.key();
        boolean allowInstance = step.inInstances();
        boolean needsWall = step.needsWall();
        BlockAsk.Refusal everywhere = refusedEverywhere(world, holder, accessor, cells, allowInstance);
        if (everywhere.refuses()) {
            // The family's one check (zc-world's BlockAsk), first and now: where the holder may build in none of the
            // cells (the Forgotten Temple, a claim they may not build in, an instance), no block is planted or
            // recorded. The step is no refusal: the proc's other entries (a mark, a light) still run and its wait is
            // spent as for any stand that worked. The check's own plain line says why no block stood (BlockAsk.tell,
            // at most one line every 3 seconds a player), as every other refused build says it.
            BlockAsk.tell(accessor, holder, everywhere);
            return;
        }
        String procKey = Procs.runningProc();
        TempBlocks.Outcome upFront = refusedUpFront(world, player, key, blockId, cells);
        if (upFront != null) {
            // Asked now, before the proc stamps its waits: the world alone says the block can stand in none of the
            // cells, for want of something whole to stand on or hang from, or of room. The step did nothing, so it is
            // refused whole (no wait stamped, no later entry, and its holder may try again at once) and the holder is
            // told what it needs.
            ProcActions.refused();
            PlayerRef told = accessor.getComponent(holder, PlayerRef.getComponentType());
            if (told != null) {
                Notify.warning(told, Message.translation(upFront == TempBlocks.Outcome.NOT_AIR ? REFUSED_ROOM_KEY
                        : needsWall ? REFUSED_WALL_KEY : REFUSED_GROUND_KEY));
            }
            return;
        }
        world.execute(() -> {
            try {
                if (!holder.isValid()) {
                    return;
                }
                boolean unsupported = false;
                boolean stands = false;
                boolean ranOut = true;
                boolean forbidden = false;
                for (int[] cell : cells) {
                    TempBlocks.Outcome outcome = TempBlockSets.stand(world, holder, world.getEntityStore().getStore(),
                            player, key, blockId, cell[0], cell[1], cell[2], life, allowInstance);
                    stands = outcome == TempBlocks.Outcome.PLACED;
                    unsupported = unsupported || outcome == TempBlocks.Outcome.UNSUPPORTED;
                    forbidden = forbidden || outcome == TempBlocks.Outcome.REFUSED
                            || outcome == TempBlocks.Outcome.NOT_ALLOWED || outcome == TempBlocks.Outcome.INSTANCE;
                    // A cell that cannot take it (nothing whole to stand on or hang from, a body in it, no air) or that
                    // the holder may not build in (a claim, the world's rule) sends it to the next, as the one check
                    // before asked whether any cell may take it.
                    if (outcome != TempBlocks.Outcome.UNSUPPORTED && outcome != TempBlocks.Outcome.OCCUPIED
                            && outcome != TempBlocks.Outcome.NOT_AIR && outcome != TempBlocks.Outcome.REFUSED
                            && outcome != TempBlocks.Outcome.NOT_ALLOWED && outcome != TempBlocks.Outcome.INSTANCE) {
                        ranOut = false;
                        break;
                    }
                }
                if (!stands && ranOut && !forbidden) {
                    // Every cell was tried and the block was refused only for want of something solid or of room (a
                    // cell the holder may not build in is the claim's or the world's, R1269: only the mark and the light
                    // show, the wait spent, nothing said): the holder is told what it needs, never left to wonder.
                    if (procKey != null) {
                        // The cells stood when the proc asked and none did when the world task ran (a change between
                        // the two): the stand did nothing, so the proc's wait, already stamped, is given back.
                        Procs.refundWait(player, procKey);
                    }
                    PlayerRef told = world.getEntityStore().getStore().getComponent(holder, PlayerRef.getComponentType());
                    if (told != null) {
                        Notify.warning(told, Message.translation(!unsupported ? REFUSED_ROOM_KEY
                                : needsWall ? REFUSED_WALL_KEY : REFUSED_GROUND_KEY));
                    }
                }
            } catch (Throwable t) {
                Procs.failed("a standing block", t);
            }
        });
    }
}
