package com.ziggfreed.common.world.temp;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.match.NamePattern;
import com.ziggfreed.common.util.Internal;

/**
 * What a temporary block swap takes and what it puts in its place, and how far around its centre it reaches: one
 * group an asset embeds under the key {@code Swap} (a proc's {@code SwapBlocks} action, a held effect's
 * {@code SwapBlocks} group, the {@code ZigSwapBlocks} interaction Type), run through {@link BlockSwaps#around}.
 *
 * <pre>{@code
 * "Swap": { "Fluids": [ "Water*" ], "To": "Rock_Ice", "Surface": true, "Radius": 1.5, "Down": 1 }
 * "Swap": { "Fluids": [ "Lava*" ], "To": "Rock_Magma_Cooled", "Radius": 1.5, "Down": 1 }
 * "Swap": { "Families": [ "Stone", "Soil" ], "To": "Empty", "Radius": 0, "Up": 1, "Max": 2 }
 * }</pre>
 *
 * <p>A cell is taken when it holds a fluid {@code Fluids} names (its block air) or its block is a full solid block
 * in a family {@code Families} names; {@code To} goes in its place ({@code Empty} opens it), and the cell comes back as
 * it was once the swap's time is up (see {@link BlockSwaps}). The cells reached are those whose middle lies within
 * {@code Radius} of the centre's column on the level, from {@code Down} layers below the centre's cell to {@code Up}
 * above it, nearest first, at most {@code Max}.
 */
@Internal
public final class BlockSwap {

    /** The block that opens a cell: the engine's own empty key. */
    public static final String EMPTY = BlockType.EMPTY_KEY;

    /** The level reach unless written, in blocks. */
    public static final double DEFAULT_RADIUS = 1.0;

    /** The farthest level reach, whatever {@code Radius} says. */
    public static final double RADIUS_CAP = 4.0;

    /** The most layers above or below the centre's cell, whatever {@code Up} and {@code Down} say. */
    public static final int LAYER_CAP = 4;

    /** How many cells one swap changes unless written. */
    public static final int DEFAULT_MAX = 9;

    /** The most cells one swap ever changes, whatever {@code Max} says. */
    public static final int MAX_CAP = 64;

    @Nullable protected String[] fluids;
    @Nullable protected String[] families;
    @Nullable protected String to;
    @Nullable protected Boolean surface;
    @Nullable protected Double radius;
    @Nullable protected Integer down;
    @Nullable protected Integer up;
    @Nullable protected Integer max;

    public static final BuilderCodec<BlockSwap> CODEC = BuilderCodec.builder(BlockSwap.class, BlockSwap::new)
            .appendInherited(new KeyedCodec<>("Fluids", Codec.STRING_ARRAY, false),
                    (o, v) -> o.fluids = v, o -> o.fluids, (o, p) -> o.fluids = p.fluids)
            .documentation("Fluids a cell may hold to be swapped, by fluid id as a name pattern (\"Water*\" takes "
                    + "Water, Water_Source and Water_Finite; \"Lava*\" the lava). Only a cell whose block is air is "
                    + "read this way. Case is ignored. None when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Families", Codec.STRING_ARRAY, false),
                    (o, v) -> o.families = v, o -> o.families, (o, p) -> o.families = p.families)
            .documentation("Block families (Server/ZiggfreedCommon/BlockFamilies) by id: a cell whose block is in one "
                    + "of them is swapped, but only a full solid block (never a chest, a door, a plant or a slab). "
                    + "Case is ignored. None when unauthored.").add()
            .appendInherited(new KeyedCodec<>("To", Codec.STRING, false),
                    (o, v) -> o.to = v, o -> o.to, (o, p) -> o.to = p.to)
            .metadata(EditorSchema.assetRef(BlockType.class))
            .documentation("The block put in each cell taken, by block id; Empty opens the cell (a passage). Empty "
                    + "when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Surface", Codec.BOOLEAN, false),
                    (o, v) -> o.surface = v, o -> o.surface, (o, p) -> o.surface = p.surface)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True: only a cell with no fluid in the cell above it is taken (the top of a pool, never "
                    + "the water under it). False when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Radius", Codec.DOUBLE, false),
                    (o, v) -> o.radius = v, o -> o.radius, (o, p) -> o.radius = p.radius)
            .metadata(EditorSchema.defaultValue(DEFAULT_RADIUS))
            .documentation("How far from the centre's column, on the level, a cell's middle may lie, in blocks, never "
                    + "past 4 (0: the centre's column alone). 1 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Down", Codec.INTEGER, false),
                    (o, v) -> o.down = v, o -> o.down, (o, p) -> o.down = p.down)
            .metadata(EditorSchema.defaultValue(0L))
            .documentation("How many layers below the centre's own cell are reached too, never past 4 (1: the "
                    + "ground under someone's feet). 0 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Up", Codec.INTEGER, false),
                    (o, v) -> o.up = v, o -> o.up, (o, p) -> o.up = p.up)
            .metadata(EditorSchema.defaultValue(0L))
            .documentation("How many layers above the centre's own cell are reached too, never past 4 (1: a passage "
                    + "two blocks tall). 0 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Max", Codec.INTEGER, false),
                    (o, v) -> o.max = v, o -> o.max, (o, p) -> o.max = p.max)
            .metadata(EditorSchema.defaultValue((long) DEFAULT_MAX))
            .documentation("The most cells one swap changes, nearest the centre first, never past 64. 9 when "
                    + "unauthored.").add()
            .build();

    public BlockSwap() {
    }

    /** Java-side factory; sets the same fields the codec fills. */
    @Nonnull
    public static BlockSwap of(@Nullable String[] fluids, @Nullable String[] families, @Nullable String to,
            boolean surface, double radius, int down, int up, int max) {
        BlockSwap swap = new BlockSwap();
        swap.fluids = fluids;
        swap.families = families;
        swap.to = to;
        swap.surface = surface;
        swap.radius = radius;
        swap.down = down;
        swap.up = up;
        swap.max = max;
        return swap;
    }

    /** The block put in a cell taken; {@link #EMPTY} when unauthored or blank. */
    @Nonnull
    public String to() {
        return to == null || to.isBlank() ? EMPTY : to.trim();
    }

    /** Does the swap open its cells (its {@code To} is air)? */
    public boolean opens() {
        return EMPTY.equalsIgnoreCase(to());
    }

    /** The block families named, as written; empty, never null. */
    @Nonnull
    public String[] families() {
        return families == null ? new String[0] : families;
    }

    /** Does it name a fluid or a family at all? */
    public boolean takesAnything() {
        return (fluids != null && fluids.length > 0) || (families != null && families.length > 0);
    }

    /** Is a fluid {@code fluidId} (any casing) one {@code Fluids} names? Pure; false for none or a blank id. */
    public boolean takesFluid(@Nullable String fluidId) {
        if (fluids == null || fluidId == null || fluidId.isBlank()) {
            return false;
        }
        String lower = fluidId.trim().toLowerCase(Locale.ROOT);
        for (String pattern : fluids) {
            if (pattern != null && !pattern.isBlank() && NamePattern.parse(pattern.trim()).matches(lower)) {
                return true;
            }
        }
        return false;
    }

    public boolean surface() {
        return Boolean.TRUE.equals(surface);
    }

    /** The level reach in blocks, held to [0, {@value #RADIUS_CAP}]. */
    public double radius() {
        return radius == null || !Double.isFinite(radius) ? DEFAULT_RADIUS
                : Math.max(0.0, Math.min(RADIUS_CAP, radius));
    }

    public int down() {
        return down == null ? 0 : Math.max(0, Math.min(LAYER_CAP, down));
    }

    public int up() {
        return up == null ? 0 : Math.max(0, Math.min(LAYER_CAP, up));
    }

    public int max() {
        return Math.max(0, Math.min(MAX_CAP, max == null ? DEFAULT_MAX : max));
    }

    /**
     * The cells reached around {@code centre}: every cell from {@link #down()} layers below the centre's cell to
     * {@link #up()} above it whose middle lies within {@link #radius()} of the centre on the level (the centre's own
     * column always), nearest the centre first (the level distance, then the layers nearest the centre's own). The
     * caller stops at {@link #max()} cells changed. Pure, so a test reads it with no world.
     */
    @Nonnull
    public List<Vector3i> cells(@Nonnull Vector3d centre) {
        int cx = (int) Math.floor(centre.x);
        int cy = (int) Math.floor(centre.y);
        int cz = (int) Math.floor(centre.z);
        double reach = radius();
        int span = (int) Math.ceil(reach);
        List<double[]> found = new ArrayList<>();
        for (int dx = -span; dx <= span; dx++) {
            for (int dz = -span; dz <= span; dz++) {
                double mx = cx + dx + 0.5 - centre.x;
                double mz = cz + dz + 0.5 - centre.z;
                double level = Math.sqrt(mx * mx + mz * mz);
                if (level > reach && !(dx == 0 && dz == 0)) {
                    continue;
                }
                for (int dy = -down(); dy <= up(); dy++) {
                    found.add(new double[] {cx + dx, cy + dy, cz + dz, dx == 0 && dz == 0 ? -1.0 : level,
                            Math.abs(dy)});
                }
            }
        }
        found.sort(Comparator.<double[]>comparingDouble(c -> c[3]).thenComparingDouble(c -> c[4]));
        List<Vector3i> out = new ArrayList<>(found.size());
        for (double[] c : found) {
            out.add(new Vector3i((int) c[0], (int) c[1], (int) c[2]));
        }
        return out;
    }
}
