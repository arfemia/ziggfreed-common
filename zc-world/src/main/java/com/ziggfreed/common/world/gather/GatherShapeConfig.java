package com.ziggfreed.common.world.gather;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;

/**
 * The {@code defaults < pack < owner} fold of every {@link GatherShapeAsset}, and the shapes each moment asks, in id
 * order (switched-off shapes and shapes naming an unknown moment left out), rebuilt on the first read after any layer
 * merges. Files may gate on a mod through their top-level {@code Requires} (its plain mod presence decided at the
 * fold, the rest asked of the player when the shape would run).
 */
public final class GatherShapeConfig extends AbstractKeyedAssetConfig<GatherShapeAsset> {

    /** The store's mod-gate label, which its drop lines carry. */
    public static final String MOD_GATE_STORE = "GatherShapes";

    private static final GatherShapeConfig INSTANCE = new GatherShapeConfig();

    /** One fold: the live shapes of each moment, in id order. */
    private record Folded(@Nonnull List<GatherShapeAsset> breaks, @Nonnull List<GatherShapeAsset> instants,
            @Nonnull List<GatherShapeAsset> harvests, @Nonnull List<GatherShapeAsset> breakAs,
            @Nonnull Map<String, GatherShapeAsset> steps) {
    record Folded(@Nonnull List<GatherShapeAsset> breaks, @Nonnull List<GatherShapeAsset> instants,
            @Nonnull List<GatherShapeAsset> harvests, @Nonnull List<GatherShapeAsset> drops,
            @Nonnull List<GatherShapeAsset> uses, @Nonnull List<GatherShapeAsset> places,
            @Nonnull List<GatherShapeAsset> marked) {
    }

    private volatile Folded folded;

    private GatherShapeConfig() {
        super(MOD_GATE_STORE);
    }

    @Nonnull
    public static GatherShapeConfig getInstance() {
        return INSTANCE;
    }

    @Override
    public synchronized void loadDefaults(@Nonnull Map<String, GatherShapeAsset> jarDefaults) {
        super.loadDefaults(jarDefaults);
        invalidate();
    }

    @Override
    public synchronized void mergePackLayer(@Nonnull Map<String, GatherShapeAsset> layer) {
        super.mergePackLayer(layer);
        invalidate();
    }

    @Override
    public synchronized void mergeOwnerLayer(@Nonnull Map<String, GatherShapeAsset> layer) {
        super.mergeOwnerLayer(layer);
        invalidate();
    }

    /** The live {@code Break} shapes that take blocks beyond the first, in id order. */
    @Nonnull
    public List<GatherShapeAsset> breakShapes() {
        return folded().breaks();
    }

    /** The live {@code Break} shapes whose first block breaks in one hit, in id order. */
    @Nonnull
    public List<GatherShapeAsset> instantShapes() {
        return folded().instants();
    }

    /** The live {@code Harvest} shapes, in id order. */
    @Nonnull
    public List<GatherShapeAsset> harvestShapes() {
        return folded().harvests();
    }

    /** The live {@code Break} shapes naming tools to break as, in id order. */
    @Nonnull
    public List<GatherShapeAsset> breakAsShapes() {
        return folded().breakAs();
    }

    /** The live {@code Step} shape of id {@code id} (any case), or null when none is live. */
    @Nullable
    public GatherShapeAsset stepShape(@Nullable String id) {
        return id == null ? null : folded().steps().get(id.toLowerCase(Locale.ROOT));
    /** The live {@code Break} shapes that write a {@code Drop} or a {@code Bag}, in id order. */
    @Nonnull
    public List<GatherShapeAsset> dropShapes() {
        return folded().drops();
    }

    /** The live {@code Use} shapes that take cells beyond the first, in id order. */
    @Nonnull
    public List<GatherShapeAsset> useShapes() {
        return folded().uses();
    }

    /** The live {@code Place} shapes that fill cells beyond the first, in id order. */
    @Nonnull
    public List<GatherShapeAsset> placeShapes() {
        return folded().places();
    }

    /** The live shapes walking a {@code Marked} area (whose corners a use press marks), in id order. */
    @Nonnull
    public List<GatherShapeAsset> markedShapes() {
        return folded().marked();
    }

    /** The live shape of id {@code id} (any case), or null. */
    @Nullable
    public GatherShapeAsset live(@Nullable String id) {
        if (id == null) {
            return null;
        }
        GatherShapeAsset shape = resolve(id);
        return shape != null && shape.isEnabled() && shape.moment() != null ? shape : null;
    }

    @Nonnull
    private Folded folded() {
        Folded local = folded;
        if (local == null) {
            local = fold(all());
            folded = local;
        }
        return local;
    }

    /** The shapes of {@code all} each moment asks, in id order. Pure. */
    @Nonnull
    static Folded fold(@Nonnull Map<String, GatherShapeAsset> all) {
        List<GatherShapeAsset> breaks = new ArrayList<>();
        List<GatherShapeAsset> instants = new ArrayList<>();
        List<GatherShapeAsset> harvests = new ArrayList<>();
        List<GatherShapeAsset> breakAs = new ArrayList<>();
        Map<String, GatherShapeAsset> steps = new HashMap<>();
        List<GatherShapeAsset> drops = new ArrayList<>();
        List<GatherShapeAsset> uses = new ArrayList<>();
        List<GatherShapeAsset> places = new ArrayList<>();
        List<GatherShapeAsset> marked = new ArrayList<>();
        for (GatherShapeAsset shape : new TreeMap<>(all).values()) {
            if (shape == null || !shape.isEnabled() || shape.moment() == null) {
                continue;
            }
            boolean walks = shape.shape() != null && shape.shape().walk() != null;
            if (walks && shape.shape().walk() == GatherShapeAsset.Walk.MARKED) {
                marked.add(shape);
            }
            if (shape.moment() == GatherShapeAsset.Moment.STEP) {
                if (shape.getId() != null) {
                    steps.put(shape.getId().toLowerCase(Locale.ROOT), shape);
                }
                continue;
            }
            if (shape.instant()) {
                instants.add(shape);
            }
            if (shape.breakAs().length > 0) {
                breakAs.add(shape);
            }
            if (shape.shape() != null && shape.shape().walk() != null) {
                breaks.add(shape);
            }
        }
        return new Folded(List.copyOf(breaks), List.copyOf(instants), List.copyOf(harvests), List.copyOf(breakAs),
                Map.copyOf(steps));
            switch (shape.moment()) {
                case HARVEST:
                    if (walks) {
                        harvests.add(shape);
                    }
                    break;
                case USE:
                    if (walks) {
                        uses.add(shape);
                    }
                    break;
                case PLACE:
                    if (walks) {
                        places.add(shape);
                    }
                    break;
                case BREAK:
                default:
                    if (shape.instant()) {
                        instants.add(shape);
                    }
                    if (walks) {
                        breaks.add(shape);
                    }
                    if (shape.drop() != null || shape.bag() != null) {
                        drops.add(shape);
                    }
                    break;
            }
        }
        return new Folded(List.copyOf(breaks), List.copyOf(instants), List.copyOf(harvests), List.copyOf(drops),
                List.copyOf(uses), List.copyOf(places), List.copyOf(marked));
    }

    private void invalidate() {
        folded = null;
    }
}
