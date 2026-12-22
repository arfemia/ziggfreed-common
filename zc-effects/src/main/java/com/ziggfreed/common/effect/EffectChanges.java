package com.ziggfreed.common.effect;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.protocol.ValueType;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.ApplicationEffects;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.ResistanceModifier;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.Modifier.ModifierTarget;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier;
import com.ziggfreed.common.stats.damage.DamageResistances;
import com.ziggfreed.common.stats.damage.DamageTypes;
import com.ziggfreed.common.stats.damage.TypedDamageBonuses;
import com.ziggfreed.common.util.Internal;

/**
 * How much an {@code EntityEffect} changes its wearer's numbers while it is worn, read off the native asset itself, so
 * a page can say what an effect gives with no number written twice. {@link EffectPresence} answers whether an effect
 * is felt at all; this answers by how much.
 *
 * <p>Damage reads as the library's own percent stats whichever native field keeps it: an effect that raises every
 * {@code DamageResist_<Type>} stat, and one whose native {@code DamageResistance} names every damage type, both read as
 * {@code DamageResist}; a native {@code OutgoingDamage} reads as {@code DamageBonus}. Amounts of the same size on every
 * damage type ({@link DamageTypes#bonusTypes}) are the one change on the every-type stat; otherwise each type is a
 * change of its own, and past {@value #MOST_TYPES} of them there is none (a list nobody reads). The engine matches a
 * resistance by the hit's exact cause and an outgoing change by the cause or any it inherits from, and so does this.
 *
 * <p>Left out, so a page never states them wrong: a flat native resistance or outgoing change, a multiplied stat, a
 * change to a stat's floor, a stat change the effect makes once as it lands, and a speed of 0 (its wearer is held
 * still, which the effect's own name says).
 */
@Internal
public final class EffectChanges {

    /** What an effect moves. */
    public enum Kind {
        /** Points on a stat, a damage bonus or resistance among them, while the effect is worn. */
        STAT,
        /** Points of a stat's value given (or taken) each second. */
        REGAIN,
        /** A percent of a stat's whole range given (or taken) each second. */
        REGAIN_SHARE,
        /** How fast the wearer moves, in percent more (or less). */
        SPEED,
        /** How far the wearer is knocked back, in percent more (or less). */
        KNOCKBACK
    }

    /** One change: its kind, the stat it is about (null for speed and knockback), and its signed amount. */
    public record Change(@Nonnull Kind kind, @Nullable String stat, double amount) {
    }

    /** The most single damage types a bonus or a resistance is told by: past it, a line a type is a list nobody reads. */
    public static final int MOST_TYPES = 3;

    private EffectChanges() {
    }

    /** The start of the stats {@code stat} is one damage type's of ({@code DamageResist_}), or null when it is none. */
    @Nullable
    public static String typeFamily(@Nonnull String stat) {
        for (String prefix : List.of(TypedDamageBonuses.PERCENT_PREFIX, DamageResistances.PREFIX)) {
            if (stat.regionMatches(true, 0, prefix, 0, prefix.length())) {
                return prefix;
            }
        }
        return null;
    }

    /** What wearing the effect {@code effectId} changes, stats first; empty for an id this server lacks. */
    @Nonnull
    public static List<Change> of(@Nullable String effectId) {
        EntityEffect effect = effectId == null || effectId.isBlank() ? null
                : EntityEffect.getAssetMap().getAsset(effectId.trim());
        if (effect == null) {
            return List.of();
        }
        List<Change> out = new ArrayList<>();
        folded(stats(effect), DamageTypes.bonusTypes())
                .forEach((stat, amount) -> out.add(new Change(Kind.STAT, stat, amount)));
        regains(effect, out);
        ApplicationEffects worn = effect.getApplicationEffects();
        if (worn != null) {
            float speed = worn.getHorizontalSpeedMultiplier();
            if (speed > 0.0f && speed != 1.0f) {
                out.add(new Change(Kind.SPEED, null, share(speed)));
            }
            float knockback = worn.getKnockbackMultiplier();
            if (knockback >= 0.0f && knockback != 1.0f) {
                out.add(new Change(Kind.KNOCKBACK, null, share(knockback)));
            }
        }
        return out;
    }

    /** A multiplier as the percent it adds (1.1 is 10, 0.5 is -50). */
    private static double share(float multiplier) {
        return Math.round((multiplier - 1.0) * 1000.0) / 10.0;
    }

    /** Points on each stat while worn, the native damage fields as the library's percent stats. */
    @Nonnull
    private static Map<String, Double> stats(@Nonnull EntityEffect effect) {
        Map<String, Double> out = new LinkedHashMap<>();
        if (effect.getStatModifiers() != null) {
            for (var entry : effect.getStatModifiers().int2ObjectEntrySet()) {
                EntityStatType stat = EntityStatType.getAssetMap().getAsset(entry.getIntKey());
                if (stat == null || entry.getValue() == null) {
                    continue;
                }
                for (StaticModifier modifier : entry.getValue()) {
                    if (modifier.getTarget() == ModifierTarget.MAX
                            && modifier.getCalculationType() == StaticModifier.CalculationType.ADDITIVE) {
                        out.merge(stat.getId(), (double) modifier.getAmount(), Double::sum);
                    }
                }
            }
        }
        for (String type : DamageTypes.resistTypes()) {
            add(out, DamageResistances.PREFIX + type, percent(effect.getDamageResistanceValues(), type, false));
        }
        for (String type : DamageTypes.bonusTypes()) {
            add(out, TypedDamageBonuses.PERCENT_PREFIX + type, percent(effect.getOutgoingDamageValues(), type, true));
        }
        return out;
    }

    private static void add(@Nonnull Map<String, Double> out, @Nonnull String stat, double amount) {
        if (amount != 0.0) {
            out.merge(stat, amount, Double::sum);
        }
    }

    /**
     * The percent {@code modifiers} move a hit of {@code type} by: those keyed on exactly it, and with
     * {@code inherits} on any cause it inherits from.
     */
    private static double percent(@Nullable Map<DamageCause, ResistanceModifier[]> modifiers, @Nonnull String type,
            boolean inherits) {
        DamageCause cause = modifiers == null || modifiers.isEmpty() ? null : DamageCause.getAssetMap().getAsset(type);
        if (cause == null) {
            return 0.0;
        }
        double sum = 0.0;
        for (Map.Entry<DamageCause, ResistanceModifier[]> entry : modifiers.entrySet()) {
            DamageCause key = entry.getKey();
            if (key == null || entry.getValue() == null
                    || !(inherits ? cause.isOrInherits(key) : type.equalsIgnoreCase(key.getId()))) {
                continue;
            }
            for (ResistanceModifier modifier : entry.getValue()) {
                if (modifier.getCalculationType() == ResistanceModifier.ResistanceCalculationType.PERCENT) {
                    sum += modifier.getAmount();
                }
            }
        }
        // The engine keeps the share as a float: read it back as the figure it was written as.
        return Math.round(sum * 10000.0) / 100.0;
    }

    /** The stat changes the engine applies every {@code DamageCalculatorCooldown} seconds, as what a second gives. */
    private static void regains(@Nonnull EntityEffect effect, @Nonnull List<Change> out) {
        float every = effect.getDamageCalculatorCooldown();
        if (effect.getEntityStats() == null || every <= 0.0f) {
            return;
        }
        Kind kind = effect.getValueType() == ValueType.Percent ? Kind.REGAIN_SHARE : Kind.REGAIN;
        for (var entry : effect.getEntityStats().int2FloatEntrySet()) {
            EntityStatType stat = EntityStatType.getAssetMap().getAsset(entry.getIntKey());
            if (stat != null && entry.getFloatValue() != 0.0f) {
                out.add(new Change(kind, stat.getId(), (double) entry.getFloatValue() / every));
            }
        }
    }

    /**
     * {@code rows} (points by stat) with each damage family told as shortly as it is true (pure): the same amount on
     * every one of {@code types} is that amount on the family's every-type stat; amounts that differ stay a row a type,
     * and more than {@link #MOST_TYPES} of those are left out.
     */
    @Nonnull
    static Map<String, Double> folded(@Nonnull Map<String, Double> rows, @Nonnull List<String> types) {
        Map<String, Double> out = new LinkedHashMap<>(rows);
        fold(out, types, TypedDamageBonuses.PERCENT_PREFIX, TypedDamageBonuses.EVERY_TYPE_STAT_ID);
        fold(out, types, DamageResistances.PREFIX, DamageResistances.EVERY_TYPE_STAT_ID);
        out.values().removeIf(amount -> amount == 0.0);
        return out;
    }

    private static void fold(@Nonnull Map<String, Double> rows, @Nonnull List<String> types, @Nonnull String prefix,
            @Nonnull String everyType) {
        Double shared = types.isEmpty() ? null : rows.get(prefix + types.get(0));
        for (String type : types) {
            if (shared != null && !shared.equals(rows.get(prefix + type))) {
                shared = null;
            }
        }
        if (shared != null) {
            for (String type : types) {
                rows.remove(prefix + type);
            }
            rows.merge(everyType, shared, Double::sum);
        }
        List<String> single = rows.keySet().stream().filter(stat -> prefix.equals(typeFamily(stat))).toList();
        if (single.size() > MOST_TYPES) {
            single.forEach(rows::remove);
        }
    }
}
