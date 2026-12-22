package com.ziggfreed.common.proc;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.world.BlockAsk;
import com.ziggfreed.common.world.temp.BlockSwap;
import com.ziggfreed.common.world.temp.BlockSwaps;

/**
 * The {@code SwapBlocks} group, one shape in two places: a proc's action (centred on the moment's target, or the
 * holder) and a held effect's group (run every pass while it is on, centred on the holder's feet). It trades the
 * cells its {@code Swap} names for its block for {@code Seconds}, then puts them back as they were, through zc-world's
 * one swap ({@link BlockSwaps}: the build rules, a claim, an instance and anyone standing there all asked there).
 *
 * <pre>{@code
 * "SwapBlocks": { "Swap": { "Fluids": [ "Lava*" ], "To": "Rock_Magma_Cooled", "Radius": 1.5, "Down": 1 },
 *                 "Seconds": { "Base": 8 }, "Around": "Target" }
 * }</pre>
 *
 * <p>The block writes run as a world task after the moment (never inside a system's tick); a cell this same swap
 * already holds has its time topped up, so a held group keeps the cells around its holder swapped while it is on and
 * lets each come back once they move on.
 */
@Internal
public final class SwapBlocksStep {

    /** How long a swap lasts unless written, in seconds. */
    public static final double DEFAULT_SECONDS = 6.0;

    /** The longest a swap lasts, whatever {@code Seconds} says. */
    public static final double SECONDS_CAP = 120.0;

    @Nullable protected BlockSwap swap;
    @Nullable protected FactorFormula seconds;
    @Nullable protected String around;
    @Nullable protected Boolean inInstances;

    public static final BuilderCodec<SwapBlocksStep> CODEC = BuilderCodec.builder(SwapBlocksStep.class,
                    SwapBlocksStep::new)
            .appendInherited(new KeyedCodec<>("Swap", BlockSwap.CODEC, false),
                    (o, v) -> o.swap = v, o -> o.swap, (o, p) -> o.swap = p.swap)
            .documentation("What the swap takes (Fluids, Families), what it puts in their place (To) and how far "
                    + "around its centre it reaches (Radius, Down, Up, Max). Nothing is swapped when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Seconds", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (o, v) -> o.seconds = v, o -> o.seconds, (o, p) -> o.seconds = p.seconds)
            .documentation("How long the cells stay swapped before they come back as they were, a formula, in "
                    + "seconds, never past 120 (a talent's rank may lengthen it). Not scaled by the proc's strength. 6 "
                    + "when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Around", Codec.STRING, false),
                    (o, v) -> o.around = v, o -> o.around, (o, p) -> o.around = p.around)
            .metadata(EditorSchema.oneOfDocumented(
                    "Target", "Centred on the moment's target (the foe struck, the one slain); a moment with none "
                            + "swaps nothing",
                    "Holder", "Centred on the holder's feet"))
            .documentation("Where the swap is centred, for a proc. Target when unauthored; a held effect's group is "
                    + "always centred on its holder.").add()
            .appendInherited(new KeyedCodec<>("InInstances", Codec.BOOLEAN, false),
                    (o, v) -> o.inInstances = v, o -> o.inInstances, (o, p) -> o.inInstances = p.inInstances)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True: it may swap in an instance world (a dungeon, an event run). False when "
                    + "unauthored: nothing is swapped there.").add()
            .build();

    public SwapBlocksStep() {
    }

    @Nullable
    public BlockSwap swap() {
        return swap;
    }

    @Nullable
    public FactorFormula seconds() {
        return seconds;
    }

    /** Is the swap centred on the holder (else on the moment's target)? */
    public boolean aroundHolder() {
        return around != null && around.trim().equalsIgnoreCase("Holder");
    }

    /** Is {@code Around} written as neither Target nor Holder? */
    public boolean aroundUnknown() {
        return around != null && !around.isBlank() && !around.trim().equalsIgnoreCase("Target")
                && !around.trim().equalsIgnoreCase("Holder");
    }

    public boolean inInstances() {
        return Boolean.TRUE.equals(inInstances);
    }

    /** The swap's length in milliseconds for {@code secondsRead}, held to [0, {@value #SECONDS_CAP}] seconds. Pure. */
    static long lifeMs(double secondsRead) {
        double s = Double.isFinite(secondsRead) ? secondsRead : DEFAULT_SECONDS;
        return (long) (Math.max(0.0, Math.min(SECONDS_CAP, s)) * 1000.0);
    }

    /** A proc's {@code SwapBlocks}: centred on the moment's target (or with {@code Around} Holder, the holder). */
    static void runForProc(@Nonnull ProcMoment moment, @Nonnull SwapBlocksStep step, @Nonnull FactorContext context) {
        Ref<EntityStore> centreOn = step.aroundHolder() ? moment.holder() : moment.target();
        if (centreOn == null || !centreOn.isValid()) {
            return;
        }
        Ref<EntityStore> holder = moment.holder();
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        Vector3d at = Nearby.positionOf(accessor, centreOn);
        World world = accessor.getExternalData().getWorld();
        if (holder != null && holder.isValid() && at != null && world != null) {
            // The family's one check (zc-world's BlockAsk) at the centre, now, before the proc stamps its waits: in the
            // Forgotten Temple, an instance not allowed, or on a claim the holder may not build in, the swap changes
            // nothing, so the step is refused (no wait, no later entry) and the holder told why.
            BlockAsk.Refusal refusal = BlockAsk.ask(world, holder, accessor, BlockAsk.Act.PLACE, null,
                    (int) Math.floor(at.x), (int) Math.floor(at.y), (int) Math.floor(at.z), step.inInstances());
            if (refusal.refuses()) {
                ProcActions.refused();
                BlockAsk.tell(accessor, holder, refusal);
                return;
            }
        }
        run(accessor, holder, centreOn, step, context);
    }

    /** A held effect's {@code SwapBlocks}, one pass: centred on the holder's feet. */
    static void runHeld(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull SwapBlocksStep step, @Nonnull FactorContext context) {
        run(accessor, holder, holder, step, context);
    }

    private static void run(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> holder,
            @Nonnull Ref<EntityStore> centreOn, @Nonnull SwapBlocksStep step, @Nonnull FactorContext context) {
        BlockSwap what = step.swap();
        if (what == null || !what.takesAnything()) {
            return;
        }
        Vector3d at = Nearby.positionOf(accessor, centreOn);
        World world = accessor.getExternalData().getWorld();
        if (at == null || world == null) {
            return;
        }
        Vector3d centre = new Vector3d(at);
        long life = lifeMs(step.seconds() == null ? DEFAULT_SECONDS : Procs.evaluate(step.seconds(), context));
        boolean allowInstance = step.inInstances();
        // The place event and the block writes run outside any system's tick.
        world.execute(() -> {
            try {
                if (holder.isValid()) {
                    BlockSwaps.around(world, holder, world.getEntityStore().getStore(), centre, what, life,
                            allowInstance);
                }
            } catch (Throwable t) {
                Procs.failed("a block swap", t);
            }
        });
    }
}
