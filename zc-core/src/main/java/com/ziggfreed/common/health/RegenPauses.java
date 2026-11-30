package com.ziggfreed.common.health;

import java.time.Instant;
import java.util.Collections;
import java.util.HashSet;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.RegeneratingValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.hypixel.hytale.server.core.modules.entitystats.asset.modifier.RegeneratingModifier;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * A stat's regeneration paused while an effect is worn: an effect whose own native {@code Tags} carry {@value #TAG}
 * names the stats that stop refilling on their own for as long as it lasts, a timed effect pausing them for its
 * duration and an endless one while it is worn. Per-asset data rides the asset (R751), so a mod opts its effect in
 * with one line in its own file:
 *
 * <pre>{@code
 * "Tags": { "ZigRegenPause": [ "Mana" ] }
 * }</pre>
 *
 * <p>{@link StatRegenSystem} reads it every tick. The library's own refill ({@code Regen_Health}, {@code Regen_Mana})
 * simply is not paid for a paused stat. The game's own refill (the stat asset's {@code Regenerating} rules) cannot be
 * switched off from outside, so for a paused stat the system takes back, each tick, what those rules would give that
 * tick ({@link #nativeRefill}): the stat holds where it stood, give or take the one step a rule adds between two of
 * its intervals. Spending is untouched, and anything that gives the stat back directly (a heal, a potion, a proc's
 * stat change) still does.
 */
public final class RegenPauses {

    /** The effect tag naming the stats whose regeneration it pauses. */
    public static final String TAG = "ZigRegenPause";

    private RegenPauses() {
    }

    /**
     * The stats {@code ref} wears a pause for (lower-cased stat ids), empty when none. World thread; never throws: an
     * entity whose effects cannot be read pauses nothing.
     */
    @Nonnull
    static Set<String> pausedStats(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref) {
        try {
            EffectControllerComponent ctrl = accessor.getComponent(ref, EffectControllerComponent.getComponentType());
            if (ctrl == null || ctrl.getActiveEffects().isEmpty()) {
                return Collections.emptySet();
            }
            Set<String> out = null;
            for (ActiveEntityEffect active : ctrl.getActiveEffects().values()) {
                EntityEffect effect = EntityEffect.getAssetMap().getAsset(active.getEntityEffectIndex());
                AssetExtraInfo.Data data = effect == null ? null : EntityEffect.CODEC.getData(effect);
                Set<String> stats = statsOf(data == null ? null : data.getRawTags());
                if (!stats.isEmpty()) {
                    if (out == null) {
                        out = new HashSet<>();
                    }
                    out.addAll(stats);
                }
            }
            return out == null ? Collections.emptySet() : out;
        } catch (Throwable ignored) {
            return Collections.emptySet();
        }
    }

    /** The stat ids an effect's raw tag map pauses: its {@value #TAG} values, lower-cased, blanks dropped. Pure. */
    @Nonnull
    static Set<String> statsOf(@Nullable Map<String, String[]> rawTags) {
        if (rawTags == null || rawTags.isEmpty()) {
            return Collections.emptySet();
        }
        Set<String> out = null;
        for (Map.Entry<String, String[]> entry : rawTags.entrySet()) {
            if (entry.getKey() == null || !entry.getKey().equalsIgnoreCase(TAG) || entry.getValue() == null) {
                continue;
            }
            for (String value : entry.getValue()) {
                if (value != null && !value.isBlank()) {
                    if (out == null) {
                        out = new HashSet<>();
                    }
                    out.add(value.trim().toLowerCase(Locale.ROOT));
                }
            }
        }
        return out == null ? Collections.emptySet() : out;
    }

    /**
     * What the stat's own regeneration rules give over {@code dt} seconds, averaged: each rule that raises the stat and
     * whose conditions hold for {@code ref} adds its amount (a share of the stat's range for a percentage rule, times
     * every modifier that holds) once an interval. 0 for a stat with no rule. World thread; never throws.
     */
    static float nativeRefill(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant now, @Nonnull EntityStatValue value, float dt) {
        try {
            RegeneratingValue[] rules = value.getRegeneratingValues();
            if (rules == null || rules.length == 0) {
                return 0f;
            }
            double total = 0.0;
            for (RegeneratingValue rule : rules) {
                EntityStatType.Regenerating regen = rule.getRegenerating();
                if (regen.getAmount() <= 0f || !(regen.getInterval() > 0f)
                        || !Condition.allConditionsMet(accessor, ref, now, regen)) {
                    continue;
                }
                double step = regen.getRegenType() == EntityStatType.Regenerating.RegenType.PERCENTAGE
                        ? regen.getAmount() * (value.getMax() - value.getMin())
                        : regen.getAmount();
                RegeneratingModifier[] modifiers = regen.getModifiers();
                if (modifiers != null) {
                    for (RegeneratingModifier modifier : modifiers) {
                        step *= modifier.getModifier(accessor, ref, now);
                    }
                }
                total += perSecond(step, regen.getInterval()) * dt;
            }
            return (float) total;
        } catch (Throwable ignored) {
            return 0f;
        }
    }

    /** A step added once every {@code interval} seconds, as an amount a second; 0 for anything unusable. Pure. */
    static double perSecond(double step, double interval) {
        if (!(step > 0.0) || !(interval > 0.0) || !Double.isFinite(step) || !Double.isFinite(interval)) {
            return 0.0;
        }
        return step / interval;
    }
}
