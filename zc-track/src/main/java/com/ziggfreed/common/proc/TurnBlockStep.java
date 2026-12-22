package com.ziggfreed.common.proc;

import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.world.BlockAsk;
import com.ziggfreed.common.world.BlockTurns;

/**
 * The {@code TurnBlock} group of a proc's action: for a moment about a place (a block broken), one natural block of
 * {@code Families} within {@code Radius} blocks of that place becomes {@code Into} for good, through zc-world's one turn
 * ({@link BlockTurns}: the instance, the world's rules, a claim asked for every candidate, never a block a player
 * placed, recorded as the holder's own placement so its break pays no progress or loot). It is asked now, before the
 * proc stamps its waits: where nothing may be turned (the Forgotten Temple, a claim the holder may not build in) or
 * nothing stands to turn, the step is refused, so the proc spends no wait and no later entry runs, and the holder is told
 * why when a rule refused. The write runs in a world task once this tick is done.
 *
 * <pre>{@code
 * "TurnBlock": { "Families": [ "Stone" ], "Into": "Broken", "Radius": 3 }
 * }</pre>
 */
@Internal
public final class TurnBlockStep {

    /** {@code Into} reads as the block the moment is about (the one just broken). */
    public static final String BROKEN = "Broken";

    /** The farthest {@code Radius} reads, whatever is written. */
    public static final int RADIUS_CAP = 8;

    /** The radius read when none is written. */
    public static final int DEFAULT_RADIUS = 3;

    @Nullable protected String[] families;
    @Nullable protected String into;
    @Nullable protected Integer radius;
    @Nullable protected Boolean inInstances;

    public static final BuilderCodec<TurnBlockStep> CODEC = BuilderCodec.builder(TurnBlockStep.class,
                    TurnBlockStep::new)
            .appendInherited(new KeyedCodec<>("Families", Codec.STRING_ARRAY, false),
                    (o, v) -> o.families = v, o -> o.families, (o, p) -> o.families = p.families)
            .documentation("The block families a block must be of to be turned (Stone), any of which counts. Nothing "
                    + "is turned when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Into", Codec.STRING, false),
                    (o, v) -> o.into = v, o -> o.into, (o, p) -> o.into = p.into)
            .metadata(EditorSchema.defaultValue(BROKEN))
            .documentation("The block it becomes: a block id, or Broken for the block the moment is about (the one "
                    + "just broken). Broken when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Radius", Codec.INTEGER, false),
                    (o, v) -> o.radius = v, o -> o.radius, (o, p) -> o.radius = p.radius)
            .metadata(EditorSchema.defaultValue(DEFAULT_RADIUS))
            .documentation("How many blocks from the moment's place a block may stand to be turned, at most "
                    + RADIUS_CAP + ". One block is turned each time, the nearest the rules allow.").add()
            .appendInherited(new KeyedCodec<>("InInstances", Codec.BOOLEAN, false),
                    (o, v) -> o.inInstances = v, o -> o.inInstances, (o, p) -> o.inInstances = p.inInstances)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True: it may turn a block in an instance world (a dungeon, an event run). False when "
                    + "unauthored: nothing is turned there.").add()
            .build();

    public TurnBlockStep() {
    }

    @Nullable
    public String[] families() {
        return families;
    }

    /** The radius read: written or the default, held to [1, {@value #RADIUS_CAP}]. */
    public int radiusRead() {
        int r = radius == null ? DEFAULT_RADIUS : radius;
        return Math.max(1, Math.min(RADIUS_CAP, r));
    }

    public boolean inInstances() {
        return Boolean.TRUE.equals(inInstances);
    }

    /** The block id it turns into for a moment about {@code broken}; null when none is known. Pure. */
    @Nullable
    String intoFor(@Nullable String broken) {
        String written = into == null ? "" : into.trim();
        if (written.isEmpty() || written.equalsIgnoreCase(BROKEN)) {
            return broken == null || broken.isBlank() ? null : broken;
        }
        return written;
    }

    /** Does the group name a family at all (else it can turn nothing)? */
    public boolean takesAnything() {
        return families != null && families.length > 0;
    }

    /** A proc's {@code TurnBlock}: asked now, written in a world task. */
    static void runForProc(@Nonnull ProcMoment moment, @Nonnull TurnBlockStep step) {
        Ref<EntityStore> holder = moment.holder();
        Vector3i spot = moment.spot();
        String subject = moment.subjectId() != null ? moment.subjectId() : moment.blockId();
        String to = step.intoFor(subject);
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        World world = accessor.getExternalData().getWorld();
        if (holder == null || !holder.isValid() || spot == null || to == null || world == null
                || !step.takesAnything()) {
            ProcActions.refused();
            return;
        }
        String[] families = step.families();
        BlockTurns.Found found = BlockTurns.find(world, holder, accessor, spot, families, to, step.radiusRead(),
                step.inInstances());
        if (!found.found()) {
            // Nothing to turn, or a rule said no: nothing is spent, and a refusal is told once.
            ProcActions.refused();
            if (found.refusal().refuses()) {
                BlockAsk.tell(accessor, holder, found.refusal());
            }
            return;
        }
        Vector3i cell = found.cell();
        world.execute(() -> {
            try {
                if (holder.isValid()) {
                    BlockTurns.turn(world, holder, world.getEntityStore().getStore(), cell, families, to);
                }
            } catch (Throwable t) {
                Procs.failed("a block turn", t);
            }
        });
    }

    @Override
    public String toString() {
        return "TurnBlock" + (families == null ? "[]" : java.util.Arrays.toString(families))
                .toLowerCase(Locale.ROOT);
    }
}
