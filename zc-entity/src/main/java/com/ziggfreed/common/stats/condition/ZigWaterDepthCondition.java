package com.ziggfreed.common.stats.condition;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntPredicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.section.FluidSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.match.NamePattern;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.world.ChunkSections;
import com.ziggfreed.common.world.MomentPoint;

/**
 * An entity condition about water at the entity: how deep it runs under it ({@code Depth}: the cells of water in its
 * column from its feet, or from the cell right under them when the feet are dry, as for a trap sitting on the water,
 * down to the floor) and how far under the surface it is ({@code Submerged}: the cells of water from its feet up to
 * the surface, its feet's own cell counted). Each is a {@code Min} and {@code Max} in whole blocks, either optional,
 * and each group unwritten asks nothing; with neither written it holds while there is any water there at all.
 * {@code Fluids} names which fluids count (name patterns over the fluid's id, {@code Water*} unless written).
 * {@code AtMoment} reads the block the moment is about ({@link MomentPoint}: the trap harvested, the block broken)
 * where the site asking set one, and the entity's feet everywhere else. Registered into the engine's entity condition
 * map as {@value #TYPE_NAME} (R700).
 *
 * <p>Cost: at most {@value #MAX_WALK} cells read each way, straight off the loaded fluid sections (a cell in a section
 * not in memory reads dry, so nothing is loaded); a holder's answer is kept for a quarter second, the conditional
 * pass's cadence, so a bound grant read every tick walks its column four times a second. A moment's point is read
 * fresh every time.
 *
 * <pre>{@code
 * { "Id": "ZigWaterDepth", "Submerged": { "Min": 7 } }                 // more than 6 blocks under water
 * { "Id": "ZigWaterDepth", "Depth": { "Min": 6 }, "AtMoment": true }   // a catch from water 6 or more deep
 * }</pre>
 */
@Internal
public final class ZigWaterDepthCondition extends Condition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigWaterDepth";

    /** The most cells walked each way: a deeper or taller run reads as this. */
    public static final int MAX_WALK = 64;

    /** The fluids that count unless {@code Fluids} is written. */
    public static final String DEFAULT_FLUIDS = "Water*";

    /** How long a holder's reading is kept, the conditional pass's cadence. */
    static final long KEEP_NANOS = ConditionalStats.EVALUATE_EVERY_NANOS;

    /** How many holders' readings are kept before the gone ones are swept. */
    private static final int SWEEP_ABOVE = 256;

    /** A whole-block band, either end optional. */
    public static final class Range {

        @Nullable
        private Integer min;
        @Nullable
        private Integer max;

        public static final BuilderCodec<Range> CODEC = BuilderCodec.builder(Range.class, Range::new)
                .append(new KeyedCodec<>("Min", Codec.INTEGER, false), (r, v) -> r.min = v, r -> r.min)
                .documentation("The fewest blocks for it to hold. No limit when unauthored.")
                .add()
                .append(new KeyedCodec<>("Max", Codec.INTEGER, false), (r, v) -> r.max = v, r -> r.max)
                .documentation("The most blocks for it to hold. No limit when unauthored.")
                .add()
                .build();

        public Range() {
        }

        /** A band from {@code min} to {@code max}, either null for no limit (a test, a consumer's default). */
        @Nonnull
        public static Range of(@Nullable Integer min, @Nullable Integer max) {
            Range range = new Range();
            range.min = min;
            range.max = max;
            return range;
        }

        /** Is {@code blocks} inside the band? Pure. */
        public boolean contains(int blocks) {
            return (min == null || blocks >= min) && (max == null || blocks <= max);
        }
    }

    @Nullable
    private Range depth;
    @Nullable
    private Range submerged;
    @Nullable
    private String[] fluids;
    @Nullable
    private Boolean atMoment;

    /** {@link #fluids} parsed once, on the first read. */
    @Nullable
    private volatile List<NamePattern> patterns;

    /** Each fluid index's answer to {@link #patterns}; the fluids a server loads are few. */
    private final Map<Integer, Boolean> byFluid = new ConcurrentHashMap<>();

    /** Each holder's last reading: depth, submerged, and when it is read again. */
    private final Map<Ref<EntityStore>, long[]> kept = new ConcurrentHashMap<>();

    private static final class Holder {
        static final BuilderCodec<ZigWaterDepthCondition> CODEC = BuilderCodec.builder(
                        ZigWaterDepthCondition.class, ZigWaterDepthCondition::new, Condition.BASE_CODEC)
                .documentation("Holds while the water at the entity is as deep as written: how deep it runs under "
                        + "the entity (Depth) and how far under the surface the entity is (Submerged), in whole "
                        + "blocks. With neither written, holds while there is any water there.")
                .append(new KeyedCodec<>("Depth", Range.CODEC, false), (c, v) -> c.depth = v, c -> c.depth)
                .documentation("How deep the water runs under the entity: the blocks of water in its column from its "
                        + "feet (or from the block under them when the feet are dry, as for a trap on the water) "
                        + "down to the floor, at most 64. Asks nothing when unauthored.")
                .add()
                .append(new KeyedCodec<>("Submerged", Range.CODEC, false), (c, v) -> c.submerged = v,
                        c -> c.submerged)
                .documentation("How far under the surface the entity is: the blocks of water from its feet up to the "
                        + "surface, its feet's own block counted, at most 64. Asks nothing when unauthored.")
                .add()
                .append(new KeyedCodec<>("Fluids", Codec.STRING_ARRAY, false), (c, v) -> c.fluids = v,
                        c -> c.fluids)
                .documentation("Which fluids count as water, as name patterns over the fluid's id (Water, "
                        + "Water_Source, Water_*). Water* when unauthored.")
                .add()
                .append(new KeyedCodec<>("AtMoment", Codec.BOOLEAN, false), (c, v) -> c.atMoment = v,
                        c -> c.atMoment)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: read the block the moment is about (the trap harvested, the block broken) "
                        + "where the one asking names it, a bonus row's or a proc's Holder conditions, and the "
                        + "entity's feet everywhere else. False when unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigWaterDepthCondition> codec() {
        return Holder.CODEC;
    }

    /** A condition over the two bands, either null for none (a test, a consumer's default). */
    @Nonnull
    public static ZigWaterDepthCondition of(@Nullable Range depth, @Nullable Range submerged) {
        ZigWaterDepthCondition condition = new ZigWaterDepthCondition();
        condition.depth = depth;
        condition.submerged = submerged;
        return condition;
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
                int[] read = read(world.getChunkStore(), point.x, point.y, point.z);
                return holds(read[0], read[1]);
            }
            long now = System.nanoTime();
            long[] memo = kept.get(ref);
            if (memo == null || now - memo[2] >= 0L) {
                Vector3d at = Nearby.positionOf(componentAccessor, ref);
                if (at == null) {
                    return false;
                }
                int[] read = read(world.getChunkStore(), (int) Math.floor(at.x), (int) Math.floor(at.y),
                        (int) Math.floor(at.z));
                memo = new long[] {read[0], read[1], now + KEEP_NANOS};
                if (kept.size() > SWEEP_ABOVE) {
                    kept.keySet().removeIf(r -> !r.isValid());
                }
                kept.put(ref, memo);
            }
            return holds((int) memo[0], (int) memo[1]);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Do {@code depthBlocks} and {@code submergedBlocks} meet every band written? Pure. */
    boolean holds(int depthBlocks, int submergedBlocks) {
        if (depth == null && submerged == null) {
            return depthBlocks > 0;
        }
        return (depth == null || depth.contains(depthBlocks))
                && (submerged == null || submerged.contains(submergedBlocks));
    }

    /** The depth under and the water over the cell at x, y, z, in that order. */
    @Nonnull
    private int[] read(@Nonnull ChunkStore chunks, int x, int y, int z) {
        IntPredicate wet = cellY -> wet(chunks, x, cellY, z);
        int start = wet.test(y) ? y : y - 1;
        return new int[] {run(wet, start, -1, MAX_WALK), run(wet, y, 1, MAX_WALK)};
    }

    /**
     * How many cells in a row hold water, from {@code fromY} one {@code step} at a time, at most {@code limit}. Pure
     * over {@code wet}.
     */
    static int run(@Nonnull IntPredicate wet, int fromY, int step, int limit) {
        int count = 0;
        int y = fromY;
        while (count < limit && wet.test(y)) {
            count++;
            y += step;
        }
        return count;
    }

    /** Does the cell hold a fluid that counts? A cell in a section not in memory reads dry. */
    private boolean wet(@Nonnull ChunkStore chunks, int x, int y, int z) {
        FluidSection section = ChunkSections.component(chunks, x, y, z, FluidSection.getComponentType());
        if (section == null) {
            return false;
        }
        int fluid = section.getFluidId(x, y, z);
        return fluid != Fluid.EMPTY_ID && byFluid.computeIfAbsent(fluid, this::counts);
    }

    /** Does the fluid at {@code index} match a pattern? */
    private boolean counts(int index) {
        Fluid fluid = Fluid.getAssetMap().getAsset(index);
        String id = fluid == null ? null : fluid.getId();
        return id != null && matchesFluid(id);
    }

    /** Does the fluid id {@code id} match one of the patterns? Pure over the patterns. */
    boolean matchesFluid(@Nonnull String id) {
        String lower = id.toLowerCase(Locale.ROOT);
        for (NamePattern pattern : patterns()) {
            if (pattern.matches(lower)) {
                return true;
            }
        }
        return false;
    }

    @Nonnull
    private List<NamePattern> patterns() {
        List<NamePattern> cached = patterns;
        if (cached != null) {
            return cached;
        }
        List<NamePattern> out = new ArrayList<>();
        String[] authored = fluids == null || fluids.length == 0 ? new String[] {DEFAULT_FLUIDS} : fluids;
        for (String one : authored) {
            if (one != null && !one.isBlank()) {
                out.add(NamePattern.parse(one.trim()));
            }
        }
        patterns = List.copyOf(out);
        return patterns;
    }
}
