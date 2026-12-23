package com.ziggfreed.common.proc;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.effect.DamageOverTime;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorContributions;
import com.ziggfreed.common.stats.condition.EffectFamilies;
import com.ziggfreed.common.stats.damage.SentOnHits;

/**
 * What is left of the timed effects on the context's target (a proc's moment target, or each one an {@code Area}
 * reaches), contributed once at setup so every factor vocabulary resolves them. Param names the effects: an effect id,
 * or, when no effect has that id, an effect family (every effect of it the target carries is summed), so
 * {@code Burning} reads every burn at once:
 * <ul>
 *   <li>{@value #SECONDS}: the most time any of them has left, in seconds;</li>
 *   <li>{@value #DAMAGE}: the damage they still have to deal: for each, the damage one tick of it deals now
 *       ({@link DamageOverTime#tickDamage}, the one per-tick rule, before the target's resistances and the owner's
 *       bonuses) times the ticks its time left holds (its time left over the effect's own tick interval, whole ticks;
 *       one that deals its damage once has none left once it is on).</li>
 * </ul>
 * 0 when none is on; no reading with no Param, store or target. An infinite effect has no time left to read and is
 * skipped. They move outside every moment (each tick, a landing, an ending), so no gate keeps a verdict over them.
 * World thread.
 */
final class EffectLeftFactors {

    /** {@code ziggfreedcommon:effect_seconds_left}: the most time the effects Param names have left on the target. */
    public static final String SECONDS = "ziggfreedcommon:effect_seconds_left";

    /** {@code ziggfreedcommon:effect_damage_left}: the damage the effects Param names still have to deal it. */
    public static final String DAMAGE = "ziggfreedcommon:effect_damage_left";

    private EffectLeftFactors() {
    }

    /** Claim the readings process-wide. */
    public static void contribute() {
        FactorContributions.register(SECONDS, Procs.OWNER, EffectLeftFactors::seconds);
        FactorContributions.register(DAMAGE, Procs.OWNER, EffectLeftFactors::damage);
    }

    @Nullable
    static Double seconds(@Nonnull FactorContext context) {
        double most = 0.0;
        Iterable<ActiveEntityEffect> actives = matching(context);
        if (actives == null) {
            return null;
        }
        for (ActiveEntityEffect active : actives) {
            float left = active.getRemainingDuration();
            if (Float.isFinite(left) && left > most) {
                most = left;
            }
        }
        return most;
    }

    @Nullable
    static Double damage(@Nonnull FactorContext context) {
        Iterable<ActiveEntityEffect> actives = matching(context);
        if (actives == null) {
            return null;
        }
        double sum = 0.0;
        for (ActiveEntityEffect active : actives) {
            sum += left(active);
        }
        return sum;
    }

    /**
     * How much of what {@link #damage} reads is an amount already through its owner's side ({@code SentOnHits}: a burn
     * dealing a share of a hit).
     */
    @Nonnull
    static SentOnHits.Share sentOn(@Nonnull FactorContext context) {
        Iterable<ActiveEntityEffect> actives = matching(context);
        if (actives == null) {
            return SentOnHits.Share.NONE;
        }
        double sum = 0.0;
        SentOnHits.Share sent = SentOnHits.Share.NONE;
        for (ActiveEntityEffect active : actives) {
            double left = left(active);
            sent = SentShares.mixed(sum, sent, left, SentOnHits.shareOf(active));
            sum += left;
        }
        return sent;
    }

    /** The damage {@code active} still has to deal; 0 for one that deals none. */
    private static double left(@Nonnull ActiveEntityEffect active) {
        EntityEffect effect = EntityEffect.getAssetMap().getAsset(active.getEntityEffectIndex());
        return effect == null || effect.getDamageCalculator() == null ? 0.0
                : left(DamageOverTime.tickDamage(active, effect), active.getRemainingDuration(),
                        effect.getDamageCalculatorCooldown());
    }

    /**
     * The damage an effect dealing {@code perTick} each {@code interval} seconds still deals with {@code seconds}
     * left: one tick for each whole interval left; nothing for one that deals once ({@code interval} 0 or less), whose
     * hit has landed by the time it is read. Pure.
     */
    static double left(double perTick, double seconds, double interval) {
        if (!(perTick > 0.0) || !(seconds > 0.0) || !(interval > 0.0) || !Double.isFinite(seconds)) {
            return 0.0;
        }
        return Math.floor(seconds / interval + 1e-6) * perTick;
    }

    /**
     * The timed effects on the context's target that Param names (an effect id, else an effect family), or null when
     * there is no Param, store or target to read.
     */
    @Nullable
    private static Iterable<ActiveEntityEffect> matching(@Nonnull FactorContext context) {
        String param = context.param();
        Store<EntityStore> store = context.store();
        Ref<EntityStore> target = context.target();
        if (param == null || param.isBlank() || store == null || target == null || !target.isValid()) {
            return null;
        }
        EffectControllerComponent ctrl = store.getComponent(target, EffectControllerComponent.getComponentType());
        ActiveEntityEffect[] all = ctrl == null ? null : ctrl.getAllActiveEntityEffects();
        if (all == null) {
            return List.of();
        }
        String wanted = param.trim();
        int byId = EntityEffect.getAssetMap().getIndex(wanted);
        List<ActiveEntityEffect> out = new ArrayList<>();
        for (ActiveEntityEffect active : all) {
            if (active == null || active.isInfinite()) {
                continue;
            }
            int index = active.getEntityEffectIndex();
            boolean named = byId != Integer.MIN_VALUE ? index == byId : EffectFamilies.contains(wanted, index);
            if (named) {
                out.add(active);
            }
        }
        return out;
    }
}
