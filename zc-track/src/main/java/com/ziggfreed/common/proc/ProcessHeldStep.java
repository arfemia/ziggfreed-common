package com.ziggfreed.common.proc;

import java.util.Arrays;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.world.process.HeldProcessing;

/**
 * A proc's {@code ProcessHeld} action: the stack in the holder's hand run through a bench's own recipe as
 * if it sat in that bench (zc-world's {@link HeldProcessing}: the game's recipes, never a list), as a world task after
 * the moment. With a HandUse proc it is a smelt or a cook in the hand.
 *
 * <pre>{@code
 * "ProcessHeld": { "Benches": [ "Furnace" ], "Batches": 1 }
 * }</pre>
 */
@Internal
public final class ProcessHeldStep {

    @Nullable protected String[] benches;
    @Nullable protected String[] categories;
    @Nullable protected Integer batches;

    public static final BuilderCodec<ProcessHeldStep> CODEC = BuilderCodec.builder(ProcessHeldStep.class,
                    ProcessHeldStep::new)
            .appendInherited(new KeyedCodec<>("Benches", Codec.STRING_ARRAY, false),
                    (o, v) -> o.benches = v, o -> o.benches, (o, p) -> o.benches = p.benches)
            .documentation("The benches whose recipes the held stack runs through, by the bench id their "
                    + "recipes name (Furnace, Campfire, Builders), any case, the first that has a recipe for it winning. Nothing "
                    + "processed when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Categories", Codec.STRING_ARRAY, false),
                    (o, v) -> o.categories = v, o -> o.categories, (o, p) -> o.categories = p.categories)
            .documentation("Only a recipe in one of these categories of its bench counts (a builder's bench's "
                    + "WoodPlanks), any case. Every recipe of the bench counts when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Batches", Codec.INTEGER, false),
                    (o, v) -> o.batches = v, o -> o.batches, (o, p) -> o.batches = p.batches)
            .metadata(EditorSchema.defaultValue(1))
            .documentation("How many times the recipe runs at most, as the stack holds inputs for (never past 64). 1 "
                    + "when unauthored.").add()
            .build();

    public ProcessHeldStep() {
    }

    @Nonnull
    public List<String> benches() {
        return benches == null ? List.of() : Arrays.asList(benches);
    }

    @Nonnull
    public List<String> categories() {
        return categories == null ? List.of() : Arrays.asList(categories);
    }

    public int batches() {
        return batches == null ? 1 : Math.max(1, Math.min(HeldProcessing.MAX_BATCHES, batches));
    }

    static void runForProc(@Nonnull ProcMoment moment, @Nonnull ProcessHeldStep step) {
        Ref<EntityStore> holder = moment.holder();
        World world = moment.accessor().getExternalData().getWorld();
        List<String> names = step.benches();
        if (world == null || names.isEmpty()) {
            return;
        }
        List<String> categories = step.categories();
        int times = step.batches();
        // The stack and the bag change outside any system's tick.
        world.execute(() -> {
            if (holder.isValid()) {
                HeldProcessing.process(world.getEntityStore().getStore(), holder, names, categories, times);
            }
        });
    }
}
