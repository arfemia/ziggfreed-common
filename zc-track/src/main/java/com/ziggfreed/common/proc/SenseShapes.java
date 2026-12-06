package com.ziggfreed.common.proc;

import java.util.ArrayList;
import java.util.List;
import java.util.function.IntPredicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Matrix4d;
import org.joml.Quaterniond;
import org.joml.Vector3d;
import org.joml.Vector3f;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.matrix.Matrix4dUtil;
import com.hypixel.hytale.protocol.DebugFlags;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.protocol.DebugShape;
import com.hypixel.hytale.protocol.packets.player.DisplayDebug;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.cast.ModelParticleService;
import com.ziggfreed.common.entity.HeldItemUtil;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.building.Blueprints;
import com.ziggfreed.common.world.building.ZigSquareInteraction;

/**
 * What a sense's {@code Draw} group puts in the world: the shapes of one draw, worked out once and sent to each viewer
 * alone as the game's debug-shape packet that stands for the viewer's own client only {@code seconds} (the draw's
 * interval, a little over), so a sense that ends or a viewer who walks off leaves nothing behind. Never more than
 * {@link SenseDraw#MAX_SHAPES} shapes.
 */
final class SenseShapes {

    /** How much longer than its interval a shape stands on the client, so a redraw lands before it lapses. */
    static final double SLACK_SECONDS = 0.1;

    /** One shape: a thin box between two points, or a wire box. */
    record Shape(@Nonnull Matrix4d matrix, boolean wire, @Nonnull Vector3d a, @Nonnull Vector3d b) {
    }

    private SenseShapes() {
    }

    /**
     * Send every shape of {@code draw} to each viewer. {@code anchor} is where the lines run from (the casting
     * moment's block, else the holder's feet).
     */
    static void draw(@Nonnull Store<EntityStore> store, @Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> holder, @Nonnull List<Ref<EntityStore>> viewers, @Nonnull SenseDraw draw,
            @Nonnull FactorContext context, @Nonnull Vector3d anchor, @Nonnull Vector3d eye,
            @Nonnull SenseScan.Blocks blocks, double seconds, @Nonnull SenseAsset sense) {
        List<Shape> shapes = new ArrayList<>();
        double thickness = draw.thickness();
        for (SenseDraw.Line line : draw.lines()) {
            if (shapes.size() >= SenseDraw.MAX_SHAPES) {
                break;
            }
            Vector3d dir = line.direction();
            if (dir == null) {
                continue;
            }
            double forward = reach(line.forward(), context);
            double backward = reach(line.backward(), context);
            IntPredicate stops = line.toSolid() ? SenseShapes::standable : null;
            Vector3d to = end(blocks, anchor, dir, forward, stops);
            Vector3d from = end(blocks, anchor, new Vector3d(dir).negate(), backward, stops);
            Shape shape = segment(from, to, thickness);
            if (shape != null) {
                shapes.add(shape);
            }
        }
        if (draw.blueprint() && shapes.size() < SenseDraw.MAX_SHAPES) {
            Shape box = blueprintBox(store, holder, eye, blocks);
            if (box != null) {
                shapes.add(box);
            }
        }
        if (shapes.isEmpty()) {
            return;
        }
        if (draw.asParticles()) {
            SenseAsset.Mark mark = sense.mark();
            if (mark != null && mark.particles() != null) {
                particles(store, viewers, shapes, draw, mark, seconds);
            }
            return;
        }
        Vector3f color = color(draw.color());
        float time = (float) (seconds + SLACK_SECONDS);
        float opacity = draw.opacity();
        for (Ref<EntityStore> viewer : viewers) {
            try {
                PlayerRef player = viewer.isValid() ? accessor.getComponent(viewer, PlayerRef.getComponentType()) : null;
                if (player == null) {
                    continue;
                }
                for (Shape shape : shapes) {
                    byte flags = shape.wire() ? DebugFlags.NoSolid : DebugFlags.NoWireframe;
                    player.getPacketHandler().write(new DisplayDebug(DebugShape.Cube,
                            Matrix4dUtil.asFloatData(shape.matrix()), color, time, flags, null, opacity, null));
                }
            } catch (Throwable t) {
                SafeLog.fine("[senses] a drawn shape could not be sent: " + t.getMessage());
            }
        }
    }

    /** Lay the mark's particles along every shape, to each viewer alone, for one interval each. */
    private static void particles(@Nonnull Store<EntityStore> store, @Nonnull List<Ref<EntityStore>> viewers,
            @Nonnull List<Shape> shapes, @Nonnull SenseDraw draw, @Nonnull SenseAsset.Mark mark, double seconds) {
        List<Vector3d> points = pointsOf(shapes, draw.step());
        Color tint = ModelParticleService.tint(mark.color());
        for (Ref<EntityStore> viewer : viewers) {
            List<Ref<EntityStore>> one = List.of(viewer);
            for (Vector3d at : points) {
                ModelParticleService.spawnFor(store, mark.particles(), at, one, mark.scale(), tint, (float) seconds);
            }
        }
    }

    /**
     * The points that stand for {@code shapes}: along each line, and along the twelve edges of each box, one every
     * {@code step} blocks, the gap widened so there are never more than {@link SenseDraw#MAX_POINTS}. Pure.
     */
    @Nonnull
    static List<Vector3d> pointsOf(@Nonnull List<Shape> shapes, double step) {
        List<Vector3d[]> segments = new ArrayList<>();
        for (Shape shape : shapes) {
            if (!shape.wire()) {
                segments.add(new Vector3d[] {shape.a(), shape.b()});
                continue;
            }
            Vector3d lo = shape.a();
            Vector3d hi = shape.b();
            for (int i = 0; i < 4; i++) {
                double p = (i & 1) == 0 ? 0.0 : 1.0;
                double q = (i & 2) == 0 ? 0.0 : 1.0;
                double x = lo.x + p * (hi.x - lo.x);
                double y = lo.y + p * (hi.y - lo.y);
                double yq = lo.y + q * (hi.y - lo.y);
                double z = lo.z + q * (hi.z - lo.z);
                segments.add(new Vector3d[] {new Vector3d(x, yq, lo.z), new Vector3d(x, yq, hi.z)});
                segments.add(new Vector3d[] {new Vector3d(x, lo.y, z), new Vector3d(x, hi.y, z)});
                segments.add(new Vector3d[] {new Vector3d(lo.x, y, z), new Vector3d(hi.x, y, z)});
            }
        }
        double total = 0.0;
        for (Vector3d[] s : segments) {
            total += s[0].distance(s[1]);
        }
        double gap = Math.max(step, total / Math.max(1, SenseDraw.MAX_POINTS - 2 * segments.size()));
        List<Vector3d> out = new ArrayList<>();
        for (Vector3d[] s : segments) {
            double length = s[0].distance(s[1]);
            int n = Math.max(1, (int) Math.floor(length / gap));
            for (int i = 0; i <= n && out.size() < SenseDraw.MAX_POINTS; i++) {
                out.add(new Vector3d(s[0]).lerp(s[1], (double) i / n));
            }
        }
        return out;
    }

    /** Could a player stand on this block id: a block with a body (the engine's Solid material); air, grass, flowers and leaves pass. */
    static boolean standable(int id) {
        if (id == BlockType.EMPTY_ID) {
            return false;
        }
        BlockType type = BlockType.getAssetMap().getAsset(id);
        return type != null && type.getMaterial() == BlockMaterial.Solid;
    }

    private static double reach(@Nullable FactorFormula formula,
            @Nonnull FactorContext context) {
        double value = formula == null ? 0.0 : Procs.evaluate(formula, context);
        return Double.isFinite(value) ? Math.max(0.0, Math.min(SenseDraw.LINE_CAP, value)) : 0.0;
    }

    /**
     * The point {@code length} blocks from {@code from} along {@code dir}, or, with {@code toSolid}, the last open
     * point before the first solid block past the anchor's own cell. Pure over a block source.
     */
    @Nonnull
    static Vector3d end(@Nonnull SenseScan.Blocks blocks, @Nonnull Vector3d from, @Nonnull Vector3d dir, double length,
            @Nullable IntPredicate stopsAt) {
        if (stopsAt == null || !(length > 0.0)) {
            return new Vector3d(from).fma(length, dir);
        }
        int ox = (int) Math.floor(from.x);
        int oy = (int) Math.floor(from.y);
        int oz = (int) Math.floor(from.z);
        Vector3d last = new Vector3d(from);
        for (double t = SenseScan.SIGHT_STEP; t <= length; t += SenseScan.SIGHT_STEP) {
            Vector3d p = new Vector3d(from).fma(t, dir);
            int x = (int) Math.floor(p.x);
            int y = (int) Math.floor(p.y);
            int z = (int) Math.floor(p.z);
            boolean own = x == ox && y == oy && z == oz;
            if (!own && stopsAt.test(blocks.blockId(x, y, z))) {
                return last;
            }
            last = p;
        }
        return new Vector3d(from).fma(length, dir);
    }

    /** A thin box standing for the line {@code from} to {@code to}; null when it has no length. Pure. */
    @Nullable
    static Shape segment(@Nonnull Vector3d from, @Nonnull Vector3d to, double thickness) {
        Vector3d along = new Vector3d(to).sub(from);
        double length = along.length();
        if (!(length > 0.05)) {
            return null;
        }
        Vector3d mid = new Vector3d(from).add(to).mul(0.5);
        Matrix4d matrix = new Matrix4d().translate(mid)
                .rotate(new Quaterniond().rotationTo(new Vector3d(0.0, 0.0, 1.0), along.div(length)))
                .scale(thickness, thickness, length);
        return new Shape(matrix, false, new Vector3d(from), new Vector3d(to));
    }

    /** A wire box from {@code min} to {@code max}. Pure. */
    @Nonnull
    static Shape box(@Nonnull Vector3d min, @Nonnull Vector3d max) {
        Vector3d size = new Vector3d(max).sub(min);
        Vector3d mid = new Vector3d(min).add(max).mul(0.5);
        return new Shape(new Matrix4d().translate(mid).scale(size.x, size.y, size.z), true, new Vector3d(min),
                new Vector3d(max));
    }

    /**
     * The box the blueprint on the builder's square the holder holds would fill, were it raised at the block they look
     * at: its lowest corner on the block above that one, its sides turned for the way the holder faces, exactly as the
     * square's own raise lays it. Null when they hold no such square or look at no block within reach.
     */
    @Nullable
    private static Shape blueprintBox(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> holder,
            @Nonnull Vector3d eye, @Nonnull SenseScan.Blocks blocks) {
        Blueprints.Build build = Blueprints.read(HeldItemUtil.heldStack(store, holder));
        if (build == null || build.cells().isEmpty()) {
            return null;
        }
        HeadRotation head = store.getComponent(holder, HeadRotation.getComponentType());
        Vector3d look = head == null || head.getDirection() == null ? null : new Vector3d(head.getDirection());
        if (look == null || !(look.lengthSquared() > 1.0E-9)) {
            return null;
        }
        look.normalize();
        int[] target = lookedAt(blocks, eye, look, SenseDraw.LOOK_REACH);
        if (target == null) {
            return null;
        }
        int turns = Math.floorMod(ZigSquareInteraction.facingIndex(look) - build.facing(), 4);
        int sx = 0;
        int sy = 0;
        int sz = 0;
        for (Blueprints.Cell cell : Blueprints.turned(build, turns)) {
            sx = Math.max(sx, cell.x() + 1);
            sy = Math.max(sy, cell.y() + 1);
            sz = Math.max(sz, cell.z() + 1);
        }
        Vector3d min = new Vector3d(target[0], target[1] + 1, target[2]);
        return box(min, new Vector3d(min).add(sx, sy, sz));
    }

    /** The cell of the first block along a look within {@code reach}, or null when it meets none. Pure. */
    @Nullable
    static int[] lookedAt(@Nonnull SenseScan.Blocks blocks, @Nonnull Vector3d eye, @Nonnull Vector3d look,
            double reach) {
        for (double t = SenseScan.SIGHT_STEP; t <= reach; t += SenseScan.SIGHT_STEP) {
            Vector3d p = new Vector3d(eye).fma(t, look);
            int x = (int) Math.floor(p.x);
            int y = (int) Math.floor(p.y);
            int z = (int) Math.floor(p.z);
            if (blocks.blockId(x, y, z) != BlockType.EMPTY_ID) {
                return new int[] {x, y, z};
            }
        }
        return null;
    }

    /** A {@code #rrggbb} colour as the packet's 0 to 1 components; the pale blue default when it cannot be read. */
    @Nonnull
    static Vector3f color(@Nullable String hex) {
        try {
            String h = hex == null ? "" : hex.trim();
            if (h.startsWith("#")) {
                h = h.substring(1);
            }
            if (h.length() == 3) {
                h = "" + h.charAt(0) + h.charAt(0) + h.charAt(1) + h.charAt(1) + h.charAt(2) + h.charAt(2);
            }
            int rgb = Integer.parseInt(h, 16);
            return new Vector3f(((rgb >> 16) & 0xFF) / 255f, ((rgb >> 8) & 0xFF) / 255f, (rgb & 0xFF) / 255f);
        } catch (RuntimeException e) {
            return new Vector3f(0.5f, 0.82f, 1f);
        }
    }
}
