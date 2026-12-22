package com.ziggfreed.common.stats.sources;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.DefaultModifiers;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.Modifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier.CalculationType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.entity.EntityBootstrap;
import com.ziggfreed.common.grant.Placed;
import com.ziggfreed.common.grant.StatGrantWriter;
import com.ziggfreed.common.stats.EquipStatBridge;
import com.ziggfreed.common.stats.EquippedSnapshot;
import com.ziggfreed.common.stats.MirroredStats;
import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.stats.StatHolds.Hold;
import com.ziggfreed.common.stats.StatIndexCache;
import com.ziggfreed.common.stats.condition.ActConditions;
import com.ziggfreed.common.stats.condition.ActShare;
import com.ziggfreed.common.stats.condition.BoundGrants;
import com.ziggfreed.common.stats.condition.ConditionalStats;
import com.ziggfreed.common.stats.damage.DamageResistances;
import com.ziggfreed.common.stats.damage.DamageTypes;
import com.ziggfreed.common.stats.damage.TypedDamageBonuses;
import com.ziggfreed.common.stats.sources.SheetMath.Counted;
import com.ziggfreed.common.stats.sources.StatContribution.How;
import com.ziggfreed.common.stats.sources.StatContribution.State;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.util.WarnOnce;

/**
 * What gives a player each stat: the one read-only reader of it, for a page or a command. For every stat on the
 * player it answers a {@link StatLine}: the base, the game's own total, the ceiling, what counts, and each giver with
 * its amount, its place in the game's sum and whether it counts now ({@link StatContribution}).
 *
 * <p><b>The total is the game's</b>, read off the player's stat map (and, on a damage type's bonus or resistance, off
 * the game's own sums beside it), never a sum made here; the givers are found by reading who wrote what, and whatever
 * they do not reach is a row of its own, so the rows always add up to it. The game keeps all worn armour under one key
 * and all live effects under another: those two are split by asking each piece and each effect ({@link NativeParts}).
 * Nothing here knows a giver or a stat by name: a mod's own stat, modifier key, damage type or effect is on the sheet
 * the day it is on the player.
 *
 * <p><b>What counts</b> is what applies where the stat's own reader reads it, one number with what that reader adds to
 * the stat ({@link StatLine#counts}): the class that caps a stat, floors it, sums it with another before one cap or
 * switches it off in a world declares that ({@link StatHolds}), so nothing here names a cap.
 *
 * <p><b>What does not count now</b> is on the sheet too: a bound grant waiting on its conditions, one that pays only on
 * an act or a hit ({@link BoundGrants#heldBy}), one a world rule took off the player ({@link #registerWithheld}),
 * every giver of a stat whose reader is switched off where the player stands (a damage bonus, a crit, lifesteal in a
 * world of plain combat; tool care in creative mode), and every giver of a conditional stat whose own conditions do not
 * hold ({@link ConditionalStats#standingOf}). A conditional stat that asks something of the hit or its target (a frozen
 * foe) counts here: its name is its scope, as a damage type's is.
 *
 * <p><b>Left out</b>: a stat claimed as a reading of something else ({@link MirroredStats}: its climb answers it, never
 * its fold), a modifier on a stat's minimum, a flat resistance or flat outgoing damage (points belong to no percent
 * stat), and a native resistance keyed on a damage cause with no resistance stat of its own, such as the parent
 * {@code Elemental}: the game multiplies it in as a step of its own, on a hit of that cause and on a child type's only
 * where a worn piece resists that child too, so it is no part of any type's percent and is added to none. A page that
 * wants it reads {@code NativeResistance}. What a consumer's route adds to a hit beside another stat is on that stat's
 * own line and in no {@link StatLine#sharedWith}, since only some hits sum them.
 *
 * <p>The engine carries a damage bonus and a resistance as whole percents, so a part of one may round away on a hit.
 *
 * <p><b>World thread</b> of the player, the one a page builds on. Called off it the sheet is {@link #EMPTY} and says so
 * once in the log, as it is for a player who left. What somebody else registered and throws costs its own part alone,
 * named once: a withheld owner its rows, a hidden carrier its answer, a family its hold, a grant's condition the share it
 * names, a stat that cannot be read its line. The game's own reads of what the player wears are no such part
 * ({@link NativeParts}): the totals of the damage types rest on them and on which effects only carry a stat, so a sheet
 * without them would state wrong numbers, and it is empty instead. It walks every stat and allocates a value a row:
 * build one per paint, never one a tick or a hit.
 */
@Internal
public final class StatSheet {

    /** Nothing: no player, or nothing that could be read. */
    public static final StatSheet EMPTY = new StatSheet(List.of());

    /**
     * The grants a holder of them keeps off the player at {@code ref} because the world they stand in switches them
     * off, as it would hand them to their writer: nothing else could say they exist. World thread.
     */
    @FunctionalInterface
    public interface Withheld {
        @Nonnull
        List<Placed> from(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref);
    }

    private static final Map<String, Withheld> WITHHELD = new ConcurrentSkipListMap<>();

    /** What a withheld owner's failure is named under, before the owner. */
    private static final String WITHHELD_KEY = "withheld:";

    private static final WarnOnce FAILURES = new WarnOnce();

    @Nonnull
    private final Map<String, StatLine> byStat;

    private StatSheet(@Nonnull List<StatLine> lines) {
        Map<String, StatLine> out = new LinkedHashMap<>();
        for (StatLine line : lines) {
            out.put(line.statId().toLowerCase(Locale.ROOT), line);
        }
        this.byStat = out;
    }

    /**
     * Say which grants {@code owner} (the owner its grants are written under) withholds from a player in this world;
     * the same owner again replaces it. Set at setup by whoever filters grants by world before writing them.
     */
    public static void registerWithheld(@Nonnull String owner, @Nonnull Withheld withheld) {
        WITHHELD.put(owner, withheld);
        FAILURES.forget(WITHHELD_KEY + owner);
    }

    /** The player at {@code ref} now. World thread; never throws ({@link #EMPTY} when it cannot answer). */
    @Nonnull
    public static StatSheet of(@Nullable Ref<EntityStore> ref) {
        try {
            if (ref == null || !ref.isValid()) {
                return EMPTY;
            }
            Store<EntityStore> store = ref.getStore();
            if (!store.isInThread()) {
                FAILURES.warn("thread", "[stats] a stat sheet was asked for off its player's world thread; it reads "
                        + "empty", new IllegalStateException("on " + Thread.currentThread().getName()));
                return EMPTY;
            }
            EntityStatMap stats = store.getComponent(ref, EntityStatMap.getComponentType());
            return stats == null ? EMPTY : new StatSheet(new Reading(store, ref, stats).lines());
        } catch (Throwable t) {
            FAILURES.warn("sheet", "[stats] a stat sheet could not be read; it reads empty", t);
            return EMPTY;
        }
    }

    /** Every stat on the player, in the order the game holds them ({@link StatLine#given} says which something gives). */
    @Nonnull
    public List<StatLine> lines() {
        return List.copyOf(byStat.values());
    }

    /** The line of {@code statId} (any case; a retired id reads its successor), or null for one not on the sheet. */
    @Nullable
    public StatLine line(@Nullable String statId) {
        return statId == null ? null : byStat.get(StatIndexCache.currentId(statId).toLowerCase(Locale.ROOT));
    }

    /** One read of one player: what every line needs, gathered once. */
    private static final class Reading {
        private final Store<EntityStore> store;
        private final Ref<EntityStore> ref;
        private final EntityStatMap stats;
        private final NativeParts parts;
        private final Function<String, Hold> holds;
        private final EquippedSnapshot on;
        @Nullable
        private final EquipStatBridge bridge;
        /** Each bound grant by the key it is written under. */
        private final Map<String, BoundGrants.Held> bound = new HashMap<>();
        /** What is not on the player's stat map, by stat. */
        private final Map<Integer, List<StatContribution>> away = new HashMap<>();
        /** Each share the player's bound grants name, by its key, at the smallest limit any writes. */
        private final Map<String, StatContribution.Shared> shares = new HashMap<>();

        Reading(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull EntityStatMap stats) {
            this.store = store;
            this.ref = ref;
            this.stats = stats;
            this.parts = NativeParts.of(store, ref);
            this.holds = StatHolds.on(store, ref, stats);
            this.on = EquipStatBridge.equippedSnapshot(store, ref);
            this.bridge = EntityBootstrap.equipStatBridge();
            for (BoundGrants.Held held : BoundGrants.heldBy(ref)) {
                bound.put(held.key(), held);
                ActShare share = shareOf(held.conditions());
                if (share != null) {
                    shares.merge(share.key(), new StatContribution.Shared(share.id(), share.max()),
                            (a, b) -> new StatContribution.Shared(a.id(), Math.min(a.max(), b.max())));
                }
            }
            WITHHELD.forEach(this::readWithheld);
        }

        /** One owner's withheld grants; one that throws is left out, the rest of the sheet read as it is. */
        private void readWithheld(@Nonnull String owner, @Nonnull Withheld withheld) {
            try {
                for (StatGrantWriter.Amount one : StatGrantWriter.amountsOf(owner, withheld.from(store, ref))) {
                    away.computeIfAbsent(one.stat(), k -> new ArrayList<>()).add(StatContribution.of(one.key(),
                            one.amount(), How.ADDS).boundTo(one.conditions(), one.holdSeconds())
                            .standing(State.OFF_HERE, false).sharing(sharedBy(one.conditions())));
                }
            } catch (Throwable t) {
                FAILURES.warn(WITHHELD_KEY + owner, "[stats] what '" + owner
                        + "' withholds in this world could not be read, so a stat sheet leaves it out", t);
            }
        }

        /** Every line; a stat whose givers or line cannot be read is left out, the rest of the sheet read as it is. */
        @Nonnull
        List<StatLine> lines() {
            Set<String> onStat = new HashSet<>();
            Map<Integer, List<StatContribution>> written = new HashMap<>();
            for (int i = 0; i < stats.size(); i++) {
                try {
                    written.put(i, written(i, onStat));
                } catch (Throwable t) {
                    sayLeftOut(i, t);
                }
            }
            for (BoundGrants.Held held : bound.values()) {
                if (!onStat.contains(held.key()) && held.modifier().getTarget() == Modifier.ModifierTarget.MAX) {
                    State state = held.standing() == BoundGrants.Standing.ON_ACT ? State.ON_ACT : State.WAITING;
                    away.computeIfAbsent(held.stat(), k -> new ArrayList<>()).add(boundBy(held, state, false));
                }
            }
            List<StatLine> out = new ArrayList<>();
            for (int i = 0; i < stats.size(); i++) {
                try {
                    EntityStatValue value = written.containsKey(i) ? stats.get(i) : null;
                    EntityStatType type = value == null ? null : EntityStatType.getAssetMap().getAsset(i);
                    if (type != null && !type.isUnknown() && MirroredStats.claimOf(type.getId()) == null) {
                        out.add(line(i, type, value.getMax(), written.get(i)));
                    }
                } catch (Throwable t) {
                    sayLeftOut(i, t);
                }
            }
            return out;
        }

        private static void sayLeftOut(int stat, @Nonnull Throwable t) {
            EntityStatType type = EntityStatType.getAssetMap().getAsset(stat);
            String id = type == null ? "#" + stat : type.getId();
            FAILURES.warn("stat:" + id, "[stats] " + id + " could not be read, so a stat sheet leaves its line out", t);
        }

        @Nonnull
        private StatLine line(int stat, @Nonnull EntityStatType type, double own,
                @Nonnull List<StatContribution> written) {
            String id = type.getId();
            String resists = DamageResistances.typeOfStat(id);
            String deals = bonusTypeOf(id);
            List<StatContribution> beside = resists != null ? parts.resistance(resists)
                    : deals != null ? parts.damage(deals) : List.of();
            double given = sumOf(beside);
            Hold hold = holds.apply(id);
            double taken = hold.resists() == null ? 0.0 : sumOf(parts.resistance(hold.resists()));

            List<StatContribution> all = new ArrayList<>(written);
            StatContribution rest = SheetMath.rest(type.getMax(), own, written);
            if (rest != null) {
                all.add(rest);
            }
            all.addAll(away.getOrDefault(stat, List.of()));
            ConditionalStats.Standing standing = ConditionalStats.standingOf(ref, id);
            all = new ArrayList<>(SheetMath.standing(all, standing));
            if (!hold.allowed()) {
                all.replaceAll(StatContribution::offHere);
            }
            all.addAll(beside);
            all.sort(SheetMath.ORDER);
            double total = own + given;
            sayRemainders(id, total, all);

            boolean hasGiver = all.stream().anyMatch(one -> one.inTotal() && one.state() == State.COUNTING);
            Counted counted = SheetMath.counted(hold, taken, given, hasGiver);
            return new StatLine(id, type.getMax(), total, counted.counts(), counted.capped(),
                    SheetMath.held(hold, given, standing), hold.ceiling(), hold.ownCeiling(),
                    hold.allowed() ? hold.with() : List.of(), all);
        }

        /**
         * Say at FINE what no giver was found for, so a split that parts from the game's own sum (a new game version's
         * way of reading a broken piece, say) leaves a trace beside its row.
         */
        private static void sayRemainders(@Nonnull String statId, double total, @Nonnull List<StatContribution> rows) {
            for (StatContribution row : rows) {
                if (SheetMath.isRest(row)) {
                    SafeLog.fine("[stats] the sheet found no giver for " + row.amount() + " of " + statId + "'s " + total
                            + " (" + row.giver() + ")");
                }
            }
        }

        private static double sumOf(@Nonnull List<StatContribution> rows) {
            double sum = 0.0;
            for (StatContribution row : rows) {
                sum += row.amount();
            }
            return sum;
        }

        /** What is on the stat map at {@code stat}, each writer's own; its bound grants' keys are added to {@code keys}. */
        @Nonnull
        private List<StatContribution> written(int stat, @Nonnull Set<String> keys) {
            List<StatContribution> out = new ArrayList<>();
            EntityStatValue value = stats.get(stat);
            Map<String, Modifier> modifiers = value == null ? null : value.getModifiers();
            EntityStatType type = modifiers == null ? null : EntityStatType.getAssetMap().getAsset(stat);
            if (type == null) {
                return out;
            }
            Map<String, Modifier> ofOtherShapes = new LinkedHashMap<>();
            modifiers.forEach((key, modifier) -> {
                if (modifier == null || modifier.getTarget() != Modifier.ModifierTarget.MAX) {
                    return;
                }
                if (modifier instanceof StaticModifier plain) {
                    addWritten(out, stat, key, plain, keys);
                } else {
                    ofOtherShapes.put(key, modifier);
                }
            });
            // The game runs a modifier of another shape on the finished sum, one after another.
            float running = (float) SheetMath.fold(type.getMax(), out);
            for (Map.Entry<String, Modifier> other : ofOtherShapes.entrySet()) {
                float after = other.getValue().apply(running);
                out.add(StatContribution.of(other.getKey(), after - running, How.ADDS_LAST));
                running = after;
            }
            return out;
        }

        private void addWritten(@Nonnull List<StatContribution> out, int stat, @Nonnull String key,
                @Nonnull StaticModifier modifier, @Nonnull Set<String> keys) {
            CalculationType type = modifier.getCalculationType();
            How how = howOf(modifier);
            if (key.equals(type.createKey(DefaultModifiers.ARMOR))) {
                out.addAll(SheetMath.split(modifier.getAmount(), parts.worn(stat, type), how,
                        StatContribution.WORN_REST));
                return;
            }
            if (key.equals(type.createKey(DefaultModifiers.EFFECT))) {
                out.addAll(SheetMath.split(modifier.getAmount(), parts.effects(stat, type), how,
                        StatContribution.EFFECT_REST));
                return;
            }
            BoundGrants.Held held = bound.get(key);
            if (held != null && held.stat() == stat) {
                keys.add(key);
                out.add(boundBy(held, State.COUNTING, true));
            } else if (modifier.getAmount() != 0.0f || how == How.MULTIPLIES) {
                out.add(StatContribution.of(giverOf(key), modifier.getAmount(), how).fromItem(itemOf(key)));
            }
        }

        @Nonnull
        private StatContribution boundBy(@Nonnull BoundGrants.Held held, @Nonnull State state, boolean inTotal) {
            return given(held).standing(state, inTotal).sharing(sharedBy(held.conditions()));
        }

        /** The share {@code conditions} name, as the smallest limit the player's grants naming it write; null for none. */
        @Nullable
        private StatContribution.Shared sharedBy(@Nonnull List<Condition> conditions) {
            ActShare share = shareOf(conditions);
            return share == null ? null : shares.getOrDefault(share.key(),
                    new StatContribution.Shared(share.id(), share.max()));
        }

        /** The item the game or the library's bridge wrote {@code key} for, or null for another writer's. */
        @Nullable
        private String itemOf(@Nonnull String key) {
            if (key.startsWith(DefaultModifiers.WEAPON_MODIFIER_PREFIX)) {
                return on.heldItemId();
            }
            if (key.startsWith(DefaultModifiers.UTILITY_MODIFIER_PREFIX)) {
                return on.offhandItemId();
            }
            return bridge == null ? null : bridge.itemOfKey(key, on);
        }
    }

    /**
     * The bound grant {@code held} as one that counts: its giver, spelled as the sheet's own rows spell it, its amount
     * and what it is bound to. For a reader of {@link BoundGrants.Held} beside a sheet (the grants that paid on an act).
     */
    @Nonnull
    public static StatContribution given(@Nonnull BoundGrants.Held held) {
        return StatContribution.of(giverOf(held.key()), held.modifier().getAmount(), howOf(held.modifier()))
                .boundTo(held.conditions(), held.holdSeconds());
    }

    /** {@code key} as its giver reads it: a bound grant's without the runtime prefix. */
    @Nonnull
    private static String giverOf(@Nonnull String key) {
        return BoundGrants.writesKey(key) ? key.substring(BoundGrants.MODIFIER_PREFIX.length()) : key;
    }

    @Nonnull
    private static How howOf(@Nonnull StaticModifier modifier) {
        return modifier.getCalculationType() == CalculationType.MULTIPLICATIVE ? How.MULTIPLIES : How.ADDS;
    }

    /** The damage type {@code statId} raises, or null when it is no type's own bonus stat. */
    @Nullable
    private static String bonusTypeOf(@Nonnull String statId) {
        String prefix = TypedDamageBonuses.PERCENT_PREFIX;
        return statId.regionMatches(true, 0, prefix, 0, prefix.length())
                ? DamageTypes.bonusType(statId.substring(prefix.length())) : null;
    }

    /**
     * The share {@code conditions} name ({@link ActConditions#shareOf}), a limit on what several grants pay together, or
     * null for none. Each condition is asked alone: a mod's own that throws names no share, so its grant keeps its row.
     */
    @Nullable
    static ActShare shareOf(@Nonnull List<Condition> conditions) {
        for (Condition condition : conditions) {
            try {
                ActShare share = ActConditions.shareOf(new Condition[] {condition});
                if (share != null) {
                    return Double.isInfinite(share.max()) ? null : share;
                }
            } catch (Throwable t) {
                String kind = condition.getClass().getName();
                FAILURES.warn("share:" + kind, "[stats] the share a grant's condition " + kind
                        + " names could not be read, so a stat sheet lists the grant without one", t);
            }
        }
        return null;
    }
}
