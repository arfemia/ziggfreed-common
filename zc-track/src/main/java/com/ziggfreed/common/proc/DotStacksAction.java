package com.ziggfreed.common.proc;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.effect.DamageOverTime;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.util.Internal;

/**
 * A proc entry's {@code DotStacks} group: a damage over time's stacks changed on the one an entry aims at (the
 * moment's target, or each one its {@code Area} reaches), through zc-effects' {@link DamageOverTime}, so a talent can
 * thin one, keep it from running out or spread it by data. Without {@code From} it changes the aim's own instance
 * only: {@code Add} then {@code Set} (held between 0 and its cap, 0 taking it off), then {@code Renew} starts its time
 * again from its full length; nothing when it is not on. With {@code From} {@code Target}, the moment's own target's
 * instance (its owner, its strength a stack, its cap and its full length) is put on each one reached, carrying
 * {@code Add} stacks (every stack the source has when unwritten) on top of what that one already holds, held to the
 * cap. Never scaled by the proc's strength: a stack counts, and the strength a stack is the one who put it on's.
 * Its stacks and one tick's damage read back as {@code ziggfreedcommon:dot_stacks}, {@code dot_stacks_to_full} and
 * {@code dot_tick} ({@link DotFactors}).
 *
 * <pre>{@code
 * { "DotStacks": { "Effect": "My_Poison", "Set": { "Base": 2 } } }
 * { "Area": { "Radius": 3, "Around": "Target", "SkipTarget": true },
 *   "DotStacks": { "Effect": "My_Poison", "From": "Target", "Add": { "Base": 2 } } }
 * }</pre>
 */
@Internal
public final class DotStacksAction {

    @Nullable protected String effect;
    @Nullable protected FactorFormula add;
    @Nullable protected FactorFormula set;
    @Nullable protected Boolean renew;
    @Nullable protected String from;

    public static final BuilderCodec<DotStacksAction> CODEC = BuilderCodec.builder(DotStacksAction.class,
                    DotStacksAction::new)
            .appendInherited(new KeyedCodec<>("Effect", Codec.STRING, false),
                    (o, v) -> o.effect = v, o -> o.effect, (o, p) -> o.effect = p.effect)
            .metadata(EditorSchema.assetRef(EntityEffect.class))
            .documentation("The damage over time whose stacks change, by effect id: one authoring its own "
                    + "DamageCalculator. Nothing changes when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Add", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (o, v) -> o.add = v, o -> o.add, (o, p) -> o.add = p.add)
            .documentation("Stacks added, a formula rounded to whole stacks (negative takes some away), held to its "
                    + "cap. With From, the stacks carried over (every stack the source has when unauthored). "
                    + "Nothing added when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Set", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (o, v) -> o.set = v, o -> o.set, (o, p) -> o.set = p.set)
            .documentation("The stacks it is left at after Add, a formula rounded to whole stacks, held to its cap; "
                    + "0 or less takes it off. Not read with From. Left as it is when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Renew", Codec.BOOLEAN, false),
                    (o, v) -> o.renew = v, o -> o.renew, (o, p) -> o.renew = p.renew)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True: its time starts again from its full length (the length it first landed with), "
                    + "its stacks and owner kept, so it never runs out while this keeps happening. False when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("From", Codec.STRING, false),
                    (o, v) -> o.from = v, o -> o.from, (o, p) -> o.from = p.from)
            .metadata(EditorSchema.oneOfDocumented(
                    "Target", "Copied from the moment's own target onto each one the entry reaches (with an Area)"))
            .documentation("Where the damage over time comes from: Target puts the moment's own target's instance "
                    + "onto each one reached. The aim's own instance is changed when unauthored.").add()
            .build();

    public DotStacksAction() {
    }

    /** The effect id as written, or null when unauthored or blank. */
    @Nullable
    public String effect() {
        return effect == null || effect.isBlank() ? null : effect.trim();
    }

    @Nullable
    public FactorFormula add() {
        return add;
    }

    @Nullable
    public FactorFormula set() {
        return set;
    }

    public boolean renew() {
        return Boolean.TRUE.equals(renew);
    }

    /** Is it copied from the moment's own target onto the one reached? */
    public boolean fromTarget() {
        return from != null && from.trim().equalsIgnoreCase("Target");
    }

    /** Is {@code From} written as something other than Target? */
    public boolean fromUnknown() {
        return from != null && !from.isBlank() && !fromTarget();
    }

    /** Does it change nothing as written (no Add, Set or Renew, and no copy)? */
    public boolean changesNothing() {
        return add == null && set == null && !renew() && !fromTarget();
    }

    /**
     * Run it on {@code on}, the one the entry aims at; {@code source} is the moment's own target, read by
     * {@code From}. World thread; the caller guards it.
     */
    static void run(@Nonnull ProcMoment moment, @Nonnull Ref<EntityStore> on, @Nullable Ref<EntityStore> source,
            @Nonnull DotStacksAction dot, @Nonnull FactorContext context) {
        String id = dot.effect();
        if (id == null || !on.isValid()) {
            return;
        }
        ComponentAccessor<EntityStore> accessor = moment.accessor();
        if (dot.fromTarget()) {
            if (source != null && source.isValid() && !source.equals(on)) {
                Integer carried = dot.add() == null ? null : stacksOf(Procs.evaluate(dot.add(), context));
                DamageOverTime.copyOnto(accessor, source, on, id, carried);
            }
            return;
        }
        if (dot.add() != null || dot.set() != null) {
            ActiveEntityEffect active = DamageOverTime.activeOn(accessor, on, id);
            if (active == null) {
                return;
            }
            int stacks = DamageOverTime.stacksOf(active);
            if (dot.add() != null) {
                stacks += stacksOf(Procs.evaluate(dot.add(), context));
            }
            if (dot.set() != null) {
                stacks = stacksOf(Procs.evaluate(dot.set(), context));
            }
            if (DamageOverTime.setStacks(accessor, on, id, stacks) <= 0) {
                return;
            }
        }
        if (dot.renew()) {
            DamageOverTime.renew(accessor, on, id);
        }
    }

    /** A formula's value as whole stacks, rounded; 0 when it is not a number. Pure. */
    static int stacksOf(double value) {
        return Double.isFinite(value) ? (int) Math.round(value) : 0;
    }
}
