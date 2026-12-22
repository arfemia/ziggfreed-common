package com.ziggfreed.common.proc;

import java.util.Arrays;
import java.util.List;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.world.pull.ItemPulls;

/**
 * The {@code PullItems} group, one shape in two places: a proc's action (centred on the moment's target, or the
 * holder) and a held effect's group (run every pass while it is on, centred on the holder). The loose items within
 * {@code Radius} come to the holder, who picks them up through the game's own pickup (zc-world's {@link ItemPulls}:
 * only what that pickup would take, once its pickup delay has run out).
 *
 * <pre>{@code
 * "PullItems": { "Radius": { "Base": 4 }, "Around": "Target" }
 * "PullItems": { "Radius": { "Base": 3, "Factors": [ { "Factor": "hytale:stat", "Param": "PickupReach" } ] },
 *                "Items": [ "Ingredient_*_Essence" ] }
 * }</pre>
 */
@Internal
public final class PullItemsStep {

    /** How far around its centre a pull reaches unless written, in blocks. */
    public static final double DEFAULT_RADIUS = 4.0;

    /** The most items one pull moves unless written. */
    public static final int DEFAULT_MAX = 16;

    @Nullable protected FactorFormula radius;
    @Nullable protected Integer max;
    @Nullable protected String around;
    @Nullable protected String[] items;

    public static final BuilderCodec<PullItemsStep> CODEC = BuilderCodec.builder(PullItemsStep.class,
                    PullItemsStep::new)
            .appendInherited(new KeyedCodec<>("Radius", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (o, v) -> o.radius = v, o -> o.radius, (o, p) -> o.radius = p.radius)
            .documentation("How far around its centre loose items are pulled, in blocks, a formula (a talent's rank "
                    + "or a stat may widen it), never past 24. 4 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Max", Codec.INTEGER, false),
                    (o, v) -> o.max = v, o -> o.max, (o, p) -> o.max = p.max)
            .metadata(EditorSchema.defaultValue(DEFAULT_MAX))
            .documentation("The most items one pull moves, the nearest first, never past 64. 16 when unauthored.")
            .add()
            .appendInherited(new KeyedCodec<>("Around", Codec.STRING, false),
                    (o, v) -> o.around = v, o -> o.around, (o, p) -> o.around = p.around)
            .metadata(EditorSchema.oneOfDocumented(
                    "Target", "Centred on the moment's target (the foe a spell struck, the one slain); a moment with "
                            + "none pulls nothing",
                    "Holder", "Centred on the holder"))
            .documentation("Where the pull is centred, for a proc. Target when unauthored; a held effect's group is "
                    + "always centred on its holder.").add()
            .appendInherited(new KeyedCodec<>("Items", Codec.STRING_ARRAY, false),
                    (o, v) -> o.items = v, o -> o.items, (o, p) -> o.items = p.items)
            .documentation("Only these items, by item id, any case, a * matching any run of letters "
                    + "(Ingredient_*_Essence). Every item when unauthored.").add()
            .build();

    public PullItemsStep() {
    }

    @Nullable
    public FactorFormula radius() {
        return radius;
    }

    /** The most items a pull moves, held to [1, the library's cap]. */
    public int max() {
        return max == null ? DEFAULT_MAX : Math.max(1, Math.min(ItemPulls.MAX_CAP, max));
    }

    /** Is the pull centred on the holder (else on the moment's target)? */
    public boolean aroundHolder() {
        return around != null && around.trim().equalsIgnoreCase("Holder");
    }

    /** Is {@code Around} written as neither Target nor Holder? */
    public boolean aroundUnknown() {
        return around != null && !around.isBlank() && !around.trim().equalsIgnoreCase("Target")
                && !around.trim().equalsIgnoreCase("Holder");
    }

    /** Which items it takes, or null for every item. */
    @Nullable
    Predicate<String> accepts() {
        if (items == null || items.length == 0) {
            return null;
        }
        List<String> named = Arrays.asList(items);
        return id -> id != null && ProcAsset.namesId(named, id);
    }

    /** A proc's {@code PullItems}: centred on the moment's target (or with {@code Around} Holder, the holder). */
    static void runForProc(@Nonnull ProcMoment moment, @Nonnull PullItemsStep step, @Nonnull FactorContext context) {
        Ref<EntityStore> centreOn = step.aroundHolder() ? moment.holder() : moment.target();
        if (centreOn == null || !centreOn.isValid()) {
            return;
        }
        run(moment.accessor(), moment.holder(), centreOn, step, context);
    }

    /** A held effect's {@code PullItems}, one pass: centred on the holder. */
    static void runHeld(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull PullItemsStep step, @Nonnull FactorContext context) {
        run(accessor, holder, holder, step, context);
    }

    private static void run(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull Ref<EntityStore> centreOn, @Nonnull PullItemsStep step, @Nonnull FactorContext context) {
        Vector3d at = Nearby.positionOf(accessor, centreOn);
        if (at == null) {
            return;
        }
        double reach = step.radius() == null ? DEFAULT_RADIUS : Procs.evaluate(step.radius(), context);
        if (!Double.isFinite(reach) || reach <= 0.0) {
            return;
        }
        ItemPulls.pull(accessor, holder, new Vector3d(at), reach, step.max(), step.accepts());
    }
}
