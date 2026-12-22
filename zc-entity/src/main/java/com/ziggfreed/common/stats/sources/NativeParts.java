package com.ziggfreed.common.stats.sources;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.gameplay.BrokenPenalties;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemArmor;
import com.hypixel.hytale.server.core.entity.ItemUtils;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entity.damage.ResistanceModifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier.CalculationType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.stats.damage.DamageTypes;
import com.ziggfreed.common.stats.damage.NativeResistance;
import com.ziggfreed.common.stats.sources.SheetMath.Part;
import com.ziggfreed.common.stats.sources.StatContribution.How;
import com.ziggfreed.common.util.LowerKeys;

import it.unimi.dsi.fastutil.ints.Int2ObjectMap;

/**
 * Who stands behind the amounts the game sums without a name, asked of each worn piece and each live effect the way its
 * own steps read them: the stat modifiers it writes under one key for all armour and one for all effects
 * ({@code StatModifiersManager}), the resistance its armour step sums ({@code ArmorDamageReduction}) and the damage its
 * outgoing step does. The sums themselves stay the game's ({@link NativeResistance}, the stat map): these are only
 * parts to set against them. One player at one moment; world thread.
 */
final class NativeParts {

    /** One live effect's percent on the hits of {@code key} and every cause under it, a fraction. */
    private record Outgoing(@Nonnull String giver, @Nonnull DamageCause key, double percent,
            @Nullable Double secondsLeft) {
    }

    private final Map<Integer, Map<CalculationType, List<Part>>> worn = new HashMap<>();
    private final Map<Integer, Map<CalculationType, List<Part>>> effects = new HashMap<>();
    /** By lower-cased cause: each piece's and each effect's resistance, a fraction, the library's own carriers left out. */
    private final Map<String, List<Part>> resistances = new HashMap<>();
    /** By lower-cased cause: what the library's own carriers resist, a fraction. */
    private final Map<String, Double> carried = new HashMap<>();
    private final List<Outgoing> outgoing = new ArrayList<>();
    /** By lower-cased cause: the game's own resistance sum, a fraction, the carriers in it. */
    @Nonnull
    private final Map<String, Double> resistedByGame;

    private NativeParts(@Nonnull Map<String, Double> resistedByGame) {
        this.resistedByGame = resistedByGame;
    }

    /** What stands behind the player at {@code ref} now. */
    @Nonnull
    static NativeParts of(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        NativeParts parts = new NativeParts(NativeResistance.percentsByKey(store, ref));
        parts.readArmour(store, ref);
        parts.readEffects(store, ref);
        return parts;
    }

    /** The worn pieces' parts of the stat at {@code stat} in one shape. */
    @Nonnull
    List<Part> worn(int stat, @Nonnull CalculationType type) {
        return worn.getOrDefault(stat, Map.of()).getOrDefault(type, List.of());
    }

    /** The live effects' parts of the stat at {@code stat} in one shape. */
    @Nonnull
    List<Part> effects(int stat, @Nonnull CalculationType type) {
        return effects.getOrDefault(stat, Map.of()).getOrDefault(type, List.of());
    }

    /**
     * The game's own resistance to {@code type}, whole percent points: each piece's and effect's share and what they
     * leave over of the game's sum, the library's own carriers out of both.
     */
    @Nonnull
    List<StatContribution> resistance(@Nonnull String type) {
        String key = LowerKeys.of(type);
        double whole = resistedByGame.getOrDefault(key, 0.0) - carried.getOrDefault(key, 0.0);
        return SheetMath.split(whole * 100.0, inPoints(resistances.getOrDefault(key, List.of())), How.ADDS_LAST,
                StatContribution.WORN_REST);
    }

    /**
     * What live effects add to {@code type}'s damage, whole percent points, as the game's outgoing step sums it. The
     * game keeps that sum inside the step, on no component and in no call a reader could make, so these rows have no
     * figure of its own to be set against and no remainder: a shape of effect damage a later game adds would be missing
     * here without a trace. An effect keyed on a cause {@code type} sits under is listed here too, but for one whose own
     * bonus stat is loaded, which that stat's line lists, as it does the stat's own reach over the causes under it.
     */
    @Nonnull
    List<StatContribution> damage(@Nonnull String type) {
        DamageCause cause = outgoing.isEmpty() ? null : DamageCause.getAssetMap().getAsset(type);
        List<StatContribution> out = new ArrayList<>();
        if (cause == null) {
            return out;
        }
        for (Outgoing one : outgoing) {
            if (cause.isOrInherits(one.key()) && (type.equalsIgnoreCase(one.key().getId())
                    || DamageTypes.bonusType(one.key().getId()) == null)) {
                out.add(StatContribution.of(one.giver(), one.percent() * 100.0, How.ADDS_LAST)
                        .lasting(one.secondsLeft()));
            }
        }
        return out;
    }

    private void readArmour(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        InventoryComponent.Armor armor = store.getComponent(ref, InventoryComponent.Armor.getComponentType());
        ItemContainer container = armor == null ? null : armor.getInventory();
        if (container == null) {
            return;
        }
        BrokenPenalties penalties = store.getExternalData().getWorld().getGameplayConfig().getItemDurabilityConfig()
                .getBrokenPenalties();
        // The two steps read a broken piece apart: the stats keep the armour share, the resistance loses the weapon one.
        float statsKept = (float) penalties.getArmor(0);
        float resistanceKept = (float) (1 - penalties.getWeapon(0));
        boolean penalised = ItemUtils.canApplyItemStackPenalties(ref, store);
        for (short slot = 0; slot < container.getCapacity(); slot++) {
            ItemStack stack = container.getItemStack(slot);
            ItemArmor piece = ItemStack.isEmpty(stack) ? null : stack.getItem().getArmor();
            if (piece == null) {
                continue;
            }
            String giver = StatContribution.WORN + slot;
            boolean broken = stack.isBroken();
            addStats(worn, piece.getStatModifiers(), giver, stack.getItemId(), broken ? statsKept : 1.0f, null);
            Map<DamageCause, ResistanceModifier[]> resists = piece.getDamageResistanceValues();
            if (resists == null) {
                continue;
            }
            for (Map.Entry<DamageCause, ResistanceModifier[]> entry : resists.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {
                    continue;
                }
                List<Part> parts = resistances.computeIfAbsent(LowerKeys.of(entry.getKey().getId()),
                        k -> new ArrayList<>());
                parts.add(new Part(giver, stack.getItemId(), percentOf(entry.getValue())));
                if (penalised && broken) {
                    // The game takes the penalty off its running sum, so off every piece read before this one too.
                    parts.replaceAll(p -> p.times(resistanceKept));
                }
            }
        }
    }

    private void readEffects(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        EffectControllerComponent controller = store.getComponent(ref, EffectControllerComponent.getComponentType());
        if (controller == null) {
            return;
        }
        for (Int2ObjectMap.Entry<ActiveEntityEffect> entry : controller.getActiveEffects().int2ObjectEntrySet()) {
            EntityEffect effect = EntityEffect.getAssetMap().getAsset(entry.getIntKey());
            if (effect == null || effect.getId() == null) {
                continue;
            }
            String giver = StatContribution.EFFECT + effect.getId();
            boolean hidden = HiddenCarriers.isHidden(effect.getId());
            ActiveEntityEffect live = entry.getValue();
            Double secondsLeft = live.isInfinite() ? null : Double.valueOf(Math.max(0.0, live.getRemainingDuration()));
            if (live.isInfinite() || live.getRemainingDuration() > 0) {
                addStats(effects, effect.getStatModifiers(), giver, null, 1.0f, secondsLeft);
            }
            Map<DamageCause, ResistanceModifier[]> resists = effect.getDamageResistanceValues();
            if (resists != null) {
                resists.forEach((cause, amounts) -> {
                    if (cause == null || amounts == null) {
                        return;
                    }
                    String key = LowerKeys.of(cause.getId());
                    if (hidden) {
                        carried.merge(key, percentOf(amounts), Double::sum);
                    } else {
                        resistances.computeIfAbsent(key, k -> new ArrayList<>())
                                .add(new Part(giver, null, percentOf(amounts), secondsLeft));
                    }
                });
            }
            Map<DamageCause, ResistanceModifier[]> deals = hidden ? null : effect.getOutgoingDamageValues();
            if (deals != null) {
                deals.forEach((cause, amounts) -> {
                    double percent = amounts == null ? 0.0 : percentOf(amounts);
                    if (cause != null && percent != 0.0) {
                        outgoing.add(new Outgoing(giver, cause, percent, secondsLeft));
                    }
                });
            }
        }
    }

    /** One giver's stat modifiers, one part per stat and shape; the game reads every one as on the stat's maximum. */
    private static void addStats(@Nonnull Map<Integer, Map<CalculationType, List<Part>>> into,
            @Nullable Int2ObjectMap<StaticModifier[]> modifiers, @Nonnull String giver, @Nullable String itemId,
            float kept, @Nullable Double secondsLeft) {
        if (modifiers == null) {
            return;
        }
        for (Int2ObjectMap.Entry<StaticModifier[]> entry : modifiers.int2ObjectEntrySet()) {
            Map<CalculationType, Double> sums = new LinkedHashMap<>();
            for (StaticModifier modifier : entry.getValue()) {
                sums.merge(modifier.getCalculationType(), (double) (modifier.getAmount() * kept), Double::sum);
            }
            Map<CalculationType, List<Part>> byType = into.computeIfAbsent(entry.getIntKey(),
                    k -> new EnumMap<>(CalculationType.class));
            sums.forEach((type, amount) -> byType.computeIfAbsent(type, k -> new ArrayList<>())
                    .add(new Part(giver, itemId, amount, secondsLeft)));
        }
    }

    /** The summed percent of {@code amounts}, a fraction; flat points belong to no percent stat. */
    private static double percentOf(@Nonnull ResistanceModifier[] amounts) {
        double percent = 0.0;
        for (ResistanceModifier one : amounts) {
            if (one.getCalculationType() == ResistanceModifier.ResistanceCalculationType.PERCENT) {
                percent += one.getAmount();
            }
        }
        return percent;
    }

    @Nonnull
    private static List<Part> inPoints(@Nonnull List<Part> fractions) {
        List<Part> out = new ArrayList<>(fractions.size());
        for (Part one : fractions) {
            out.add(one.times(100.0));
        }
        return out;
    }
}
