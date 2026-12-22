package com.ziggfreed.common.proc;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.util.Internal;

/**
 * A sense's drawing group ({@code Show.Draw}): lines and an outline drawn in the world to the viewers alone, with the
 * game's own debug-shape packet sent to each of their connections (no one else is sent it, and the client takes each
 * down by itself when its time is up). A line is a thin box between two points; the outline is the wire box of a saved
 * blueprint where it would stand. Every draw is held to {@value #MAX_SHAPES} shapes and every line to 128 blocks.
 */
@Internal
public final class SenseDraw {

    /** The most shapes one draw sends one viewer, whatever the file lists. */
    public static final int MAX_SHAPES = 16;

    /** The longest a line is drawn, in blocks. */
    public static final double LINE_CAP = 128.0;

    /** The farthest the look is followed to the block a blueprint outline stands on, in blocks. */
    public static final double LOOK_REACH = 8.0;

    /** How thick a line is drawn, in blocks, unless written. */
    public static final double DEFAULT_THICKNESS = 0.06;

    /** The thickest a line is drawn, in blocks. */
    public static final double THICKNESS_CAP = 0.5;

    /** How solid a shape is drawn unless written, from 0 clear to 1 solid. */
    public static final double DEFAULT_OPACITY = 0.5;

    /** The way of drawing that uses the game's debug shapes. */
    public static final String SHAPE = "Shape";

    /** The way of drawing that lays the sense's mark particles along each line. */
    public static final String PARTICLES = "Particles";

    /** The gap between particles unless written, in blocks. */
    public static final double DEFAULT_STEP = 1.0;

    /** The most particles one draw lays for one viewer, whatever the gap says. */
    public static final int MAX_POINTS = 96;

    /** The colour unless written. */
    public static final String DEFAULT_COLOR = "#7fd1ff";

    /**
     * One line: from the anchor back {@code Backward} blocks and forward {@code Forward} blocks along {@code Dir},
     * stopping at the first solid block when {@code ToSolid} (a line down to the ground).
     */
    public static final class Line {
        @Nullable protected Double[] dir;
        @Nullable protected FactorFormula forward;
        @Nullable protected FactorFormula backward;
        @Nullable protected Boolean toSolid;

        public static final BuilderCodec<Line> CODEC = BuilderCodec.builder(Line.class, Line::new)
                .appendInherited(new KeyedCodec<>("Dir", new ArrayCodec<>(Codec.DOUBLE, Double[]::new), false),
                        (o, v) -> o.dir = v, o -> o.dir, (o, p) -> o.dir = p.dir)
                .documentation("The way the line runs as three numbers [x, y, z] (east, up, south): [1, 0, 0] runs "
                        + "east to west, [0, -1, 0] straight down. Read as a direction, whatever its length. Nothing "
                        + "is drawn when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Forward", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.forward = v, o -> o.forward, (o, p) -> o.forward = p.forward)
                .documentation("How many blocks it runs from the anchor along Dir, a formula read with the holder as "
                        + "subject (a talent's rank lengthens it), never past 128. 0 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Backward", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.backward = v, o -> o.backward, (o, p) -> o.backward = p.backward)
                .documentation("How many blocks it runs from the anchor the other way, a formula, never past 128. "
                        + "0 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("ToSolid", Codec.BOOLEAN, false),
                        (o, v) -> o.toSolid = v, o -> o.toSolid, (o, p) -> o.toSolid = p.toSolid)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: each end stops at the first solid block it meets (a plumb line down to the "
                        + "ground). False when unauthored: it runs its whole length.").add()
                .build();

        public Line() {
        }

        /** The unit direction, or null when none is written or it has no length. */
        @Nullable
        public Vector3d direction() {
            if (dir == null || dir.length < 3 || dir[0] == null || dir[1] == null || dir[2] == null) {
                return null;
            }
            Vector3d out = new Vector3d(dir[0], dir[1], dir[2]);
            double length = out.length();
            return Double.isFinite(length) && length > 1.0E-6 ? out.div(length) : null;
        }

        @Nullable
        public FactorFormula forward() {
            return forward;
        }

        @Nullable
        public FactorFormula backward() {
            return backward;
        }

        public boolean toSolid() {
            return Boolean.TRUE.equals(toSolid);
        }
    }

    @Nullable protected Boolean onSpot;
    @Nullable protected Line[] lines;
    @Nullable protected Boolean blueprint;
    @Nullable protected String as;
    @Nullable protected Double step;
    @Nullable protected String color;
    @Nullable protected Double opacity;
    @Nullable protected Double thickness;

    public static final BuilderCodec<SenseDraw> CODEC = BuilderCodec.builder(SenseDraw.class, SenseDraw::new)
            .appendInherited(new KeyedCodec<>("OnSpot", Codec.BOOLEAN, false),
                    (o, v) -> o.onSpot = v, o -> o.onSpot, (o, p) -> o.onSpot = p.onSpot)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True: the lines run from the middle of the block the casting moment is about (the block "
                    + "just placed), fixed where it was. False when unauthored: from the holder's feet, following "
                    + "them.").add()
            .appendInherited(new KeyedCodec<>("Lines", new ArrayCodec<>(Line.CODEC, Line[]::new), false),
                    (o, v) -> o.lines = v, o -> o.lines, (o, p) -> o.lines = p.lines)
            .documentation("The lines drawn. None when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Blueprint", Codec.BOOLEAN, false),
                    (o, v) -> o.blueprint = v, o -> o.blueprint, (o, p) -> o.blueprint = p.blueprint)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True: while the holder holds a builder's square with a saved blueprint, an outline of "
                    + "the box that blueprint would fill where they look (up to 8 blocks away), turned the way they "
                    + "face, as a raise would put it. False when unauthored.").add()
            .appendInherited(new KeyedCodec<>("As", Codec.STRING, false),
                    (o, v) -> o.as = v, o -> o.as, (o, p) -> o.as = p.as)
            .metadata(EditorSchema.defaultValue(SHAPE))
            .documentation("How it is drawn: Shape (the game's debug shapes, thin boxes and wire boxes, which a "
                    + "client may show only to players with debug drawing on) or Particles (the sense's Mark "
                    + "particles laid along each line and box edge, a point every Step blocks, which every client "
                    + "shows). Shape when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Step", Codec.DOUBLE, false),
                    (o, v) -> o.step = v, o -> o.step, (o, p) -> o.step = p.step)
            .metadata(EditorSchema.defaultValue(DEFAULT_STEP))
            .documentation("As Particles: the gap between two particles along a line, in blocks, never under 0.25 "
                    + "and widened so one draw never lays more than 96. 1 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Color", Codec.STRING, false),
                    (o, v) -> o.color = v, o -> o.color, (o, p) -> o.color = p.color)
            .documentation("A #rrggbb colour for everything it draws. A pale blue when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Opacity", Codec.DOUBLE, false),
                    (o, v) -> o.opacity = v, o -> o.opacity, (o, p) -> o.opacity = p.opacity)
            .metadata(EditorSchema.defaultValue(DEFAULT_OPACITY))
            .documentation("How solid it is drawn, 0 clear to 1 solid. 0.5 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Thickness", Codec.DOUBLE, false),
                    (o, v) -> o.thickness = v, o -> o.thickness, (o, p) -> o.thickness = p.thickness)
            .metadata(EditorSchema.defaultValue(DEFAULT_THICKNESS))
            .documentation("How thick a line is, in blocks, never past 0.5. 0.06 when unauthored.").add()
            .build();

    public SenseDraw() {
    }

    public boolean onSpot() {
        return Boolean.TRUE.equals(onSpot);
    }

    @Nonnull
    public Line[] lines() {
        return lines == null ? new Line[0] : lines;
    }

    public boolean blueprint() {
        return Boolean.TRUE.equals(blueprint);
    }

    /** Is it drawn as the sense's mark particles rather than debug shapes? */
    public boolean asParticles() {
        return as != null && PARTICLES.equalsIgnoreCase(as.trim());
    }

    public double step() {
        return step == null || !Double.isFinite(step) ? DEFAULT_STEP : Math.max(0.25, step);
    }

    @Nonnull
    public String color() {
        return color == null || color.isBlank() ? DEFAULT_COLOR : color.trim();
    }

    public float opacity() {
        return opacity == null || !Double.isFinite(opacity) ? (float) DEFAULT_OPACITY
                : (float) Math.max(0.0, Math.min(1.0, opacity));
    }

    public double thickness() {
        return thickness == null || !Double.isFinite(thickness) ? DEFAULT_THICKNESS
                : Math.max(0.01, Math.min(THICKNESS_CAP, thickness));
    }

    /** Does it draw nothing at all? */
    public boolean isEmpty() {
        return lines().length == 0 && !blueprint();
    }
}
