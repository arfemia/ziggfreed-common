package com.ziggfreed.common.proc;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.util.Internal;

/**
 * A sense's far-ground group ({@code Show.Far}): blocks of a block family read well past the 32 blocks the plain
 * {@code Families} scan reaches, up to 128, by a scan that spends only {@code Budget} cell reads on each holder pass
 * (four a second) and carries on where it stopped on the next. It is dropped and begun again where the holder now is
 * when they walk {@code Moved} blocks from where it began, and a finished scan is read again every {@code Rescan} of
 * the sense. Its finds are points: past the sense's {@code Radius} they show as its {@code Trail}, and with
 * {@code Compass} on the viewer's compass and map. The worst case a pass costs is {@code Budget} cell reads (never
 * past {@value #BUDGET_CAP}); a section the world has not loaded is skipped a whole row at a time.
 */
@Internal
public final class SenseFar {

    /** The farthest it reads, in blocks. */
    public static final double REACH_CAP = 128.0;

    /** The reach in blocks unless written. */
    public static final double DEFAULT_REACH = 128.0;

    /** The cell reads one holder pass may spend unless written. */
    public static final int DEFAULT_BUDGET = 16384;

    /** The most cell reads one holder pass ever spends, whatever {@code Budget} says. */
    public static final int BUDGET_CAP = 65536;

    /** The gap between the cells it reads, in blocks, unless written (1 reads every cell). */
    public static final int DEFAULT_STRIDE = 1;

    /** The widest gap between the cells it reads. */
    public static final int STRIDE_CAP = 4;

    /** How far the holder may walk from where a scan began before it is begun again, in blocks, unless written. */
    public static final double DEFAULT_MOVED = 24.0;

    @Nullable protected String[] families;
    @Nullable protected Double reach;
    @Nullable protected Integer budget;
    @Nullable protected Integer stride;
    @Nullable protected Double moved;
    @Nullable protected Boolean followsRadius;

    public static final BuilderCodec<SenseFar> CODEC = BuilderCodec.builder(SenseFar.class, SenseFar::new)
            .appendInherited(new KeyedCodec<>("Families", new ArrayCodec<>(Codec.STRING, String[]::new), false),
                    (o, v) -> o.families = v, o -> o.families, (o, p) -> o.families = p.families)
            .documentation("Block families (Server/ZiggfreedCommon/BlockFamilies) whose blocks it reads far off, the "
                    + "nearest first. None read when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Reach", Codec.DOUBLE, false),
                    (o, v) -> o.reach = v, o -> o.reach, (o, p) -> o.reach = p.reach)
            .metadata(EditorSchema.defaultValue(DEFAULT_REACH))
            .documentation("How far from the holder it reads, in blocks, never past 128. 128 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Budget", Codec.INTEGER, false),
                    (o, v) -> o.budget = v, o -> o.budget, (o, p) -> o.budget = p.budget)
            .metadata(EditorSchema.defaultValue((long) DEFAULT_BUDGET))
            .documentation("The most cells it reads on one holder pass (four a second), the scan carrying on next "
                    + "pass where it stopped, never past 65536. 16384 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Stride", Codec.INTEGER, false),
                    (o, v) -> o.stride = v, o -> o.stride, (o, p) -> o.stride = p.stride)
            .metadata(EditorSchema.defaultValue((long) DEFAULT_STRIDE))
            .documentation("The gap between the cells it reads: 1 reads every cell, 2 every other one in each "
                    + "direction (an eighth of the work, a single lone block can slip past), never past 4. 1 when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("Moved", Codec.DOUBLE, false),
                    (o, v) -> o.moved = v, o -> o.moved, (o, p) -> o.moved = p.moved)
            .metadata(EditorSchema.defaultValue(DEFAULT_MOVED))
            .documentation("How far the holder may walk from where a scan began, in blocks, before it is dropped and "
                    + "begun again where they now stand. 24 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("FollowsRadius", Codec.BOOLEAN, false),
                    (o, v) -> o.followsRadius = v, o -> o.followsRadius, (o, p) -> o.followsRadius = p.followsRadius)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True: how far it reads is the sense's own Radius (a formula, so a talent's rank widens "
                    + "it), held to Reach as the farthest. False when unauthored: Reach alone.").add()
            .build();

    public SenseFar() {
    }

    @Nonnull
    public String[] families() {
        return families == null ? new String[0] : families;
    }

    public double reach() {
        return reach == null || !Double.isFinite(reach) ? DEFAULT_REACH : Math.max(0.0, Math.min(REACH_CAP, reach));
    }

    public int budget() {
        return Math.max(1, Math.min(BUDGET_CAP, budget == null ? DEFAULT_BUDGET : budget));
    }

    public int stride() {
        return Math.max(1, Math.min(STRIDE_CAP, stride == null ? DEFAULT_STRIDE : stride));
    }

    public double moved() {
        return moved == null || !Double.isFinite(moved) ? DEFAULT_MOVED : Math.max(1.0, moved);
    }

    /** Does its reach follow the sense's own radius? */
    public boolean followsRadius() {
        return Boolean.TRUE.equals(followsRadius);
    }

    /** The reach in force: {@link #reach()}, or the sense's {@code radius} where it follows that, never past either. */
    public double reachFor(double radius) {
        return followsRadius() ? Math.max(0.0, Math.min(reach(), radius)) : reach();
    }

    /** Does it read nothing at all? */
    public boolean isEmpty() {
        return families().length == 0;
    }
}
