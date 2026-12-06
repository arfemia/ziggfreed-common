package com.ziggfreed.common.proc;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.effect.DamageOverTime;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorContributions;

/**
 * The readings of a damage over time on the context's target (a proc's moment target, or each one an {@code Area}
 * reaches), contributed once at setup so every factor vocabulary resolves them; each takes as Param the id of a
 * damage-over-time effect (one authoring its own {@code DamageCalculator}, as zc-effects' {@link DamageOverTime} puts
 * on; any other such effect reads as one stack of a cap of one):
 * <ul>
 *   <li>{@value #STACKS}: its stacks on the target now, 0 when it is not on;</li>
 *   <li>{@value #TO_FULL}: the stacks it still lacks of its cap (0 when it is full), no reading when it is not on, so
 *       a gate asking it fails on a target without it;</li>
 *   <li>{@value #TICK}: the damage one tick of it deals now (its stacks times its strength a stack, before the
 *       target's resistances and the owner's outgoing bonuses), 0 when it is not on: a {@code Strike} weighing it by
 *       3 deals three ticks' worth at once.</li>
 * </ul>
 * No reading with no target or no store. They move outside every moment (a tick, a landing, an ending), so no gate
 * keeps a verdict over them. World thread.
 */
final class DotFactors {

    /** {@code ziggfreedcommon:dot_stacks}: the stacks of the damage over time Param names on the context's target. */
    public static final String STACKS = "ziggfreedcommon:dot_stacks";

    /** {@code ziggfreedcommon:dot_stacks_to_full}: the stacks it still lacks of its cap. */
    public static final String TO_FULL = "ziggfreedcommon:dot_stacks_to_full";

    /** {@code ziggfreedcommon:dot_tick}: the damage one tick of it deals now. */
    public static final String TICK = "ziggfreedcommon:dot_tick";

    private DotFactors() {
    }

    /** Claim the readings process-wide. */
    public static void contribute() {
        FactorContributions.register(STACKS, Procs.OWNER, DotFactors::stacks);
        FactorContributions.register(TO_FULL, Procs.OWNER, DotFactors::toFull);
        FactorContributions.register(TICK, Procs.OWNER, DotFactors::tick);
    }

    @Nullable
    static Double stacks(@Nonnull FactorContext context) {
        if (!readable(context)) {
            return null;
        }
        ActiveEntityEffect active = active(context);
        return active == null ? 0.0 : (double) DamageOverTime.stacksOf(active);
    }

    @Nullable
    static Double toFull(@Nonnull FactorContext context) {
        if (!readable(context)) {
            return null;
        }
        ActiveEntityEffect active = active(context);
        return active == null ? null
                : (double) Math.max(0, DamageOverTime.capOf(active) - DamageOverTime.stacksOf(active));
    }

    @Nullable
    static Double tick(@Nonnull FactorContext context) {
        if (!readable(context)) {
            return null;
        }
        ActiveEntityEffect active = active(context);
        return active == null ? 0.0
                : (double) DamageOverTime.tickDamage(active,
                        EntityEffect.getAssetMap().getAsset(active.getEntityEffectIndex()));
    }

    /** Is there a Param, a store and a target to read? */
    private static boolean readable(@Nonnull FactorContext context) {
        String effect = context.param();
        return effect != null && !effect.isBlank() && context.store() != null && context.target() != null;
    }

    @Nullable
    private static ActiveEntityEffect active(@Nonnull FactorContext context) {
        Store<EntityStore> store = context.store();
        Ref<EntityStore> target = context.target();
        return store == null ? null : DamageOverTime.activeOn(store, target, context.param());
    }
}
