package com.ziggfreed.common.proc;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.factor.FactorCondition;
import com.ziggfreed.common.progress.gate.GateClause;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.track.TrackFactors;
import com.ziggfreed.common.track.TrackKey;

/**
 * The {@code defaults < pack < owner} fold of every {@link ProcAsset}, and the live procs each trigger asks, in run
 * order (skeletons, switched-off procs and procs naming no known trigger left out), rebuilt on the first read after
 * any layer merges. Files may gate on a mod through their top-level {@code Requires} (its plain mod presence decided
 * at the fold, the rest asked of the player when the moment comes).
 *
 * <p><b>The order contract.</b> The procs answering one moment run by their {@code Order} ({@link ProcAsset#order},
 * lower first, 0 unwritten), and procs of one {@code Order} in the order of their ids compared lower-cased
 * ({@code String} order after a {@code Locale.ROOT} fold), whatever case the files spell them in and whatever order
 * the packs load in, so a file that writes no {@code Order} runs exactly where its id put it: content relies on it (a
 * proc that breaks a freeze runs before every proc that lays one), and {@code ProcOrderTest} pins it.
 */
public final class ProcConfig extends AbstractKeyedAssetConfig<ProcAsset> {

    /** The store's mod-gate label, which its drop lines carry. */
    public static final String MOD_GATE_STORE = "Procs";

    private static final ProcConfig INSTANCE = new ProcConfig();

    /** One live proc: its id (lower-cased, the cooldown's key) and its file. */
    public record Def(@Nonnull String key, @Nonnull ProcAsset asset) {
    }

    /**
     * One fold: the live procs by trigger, whether any asks a move's root (so chain starts are recorded), and the
     * effect groups the effect moments watch on the holder and on the foes they struck.
     */
    record Folded(@Nonnull Map<ProcTrigger, List<Def>> byTrigger, boolean asksRoots,
            @Nonnull List<ProcAsset.Effect> ownWatch, @Nonnull List<ProcAsset.Effect> foeWatch, double allyReach,
            boolean givesBack, double creatureReach, @Nonnull Map<String, List<String>> abilitiesByPick) {
    }

    private volatile Folded folded;

    private ProcConfig() {
        super(MOD_GATE_STORE);
    }

    @Nonnull
    public static ProcConfig getInstance() {
        return INSTANCE;
    }

    @Override
    public synchronized void loadDefaults(@Nonnull Map<String, ProcAsset> jarDefaults) {
        super.loadDefaults(jarDefaults);
        folded = null;
    }

    @Override
    public synchronized void mergePackLayer(@Nonnull Map<String, ProcAsset> layer) {
        super.mergePackLayer(layer);
        folded = null;
    }

    /**
     * The owner's word over the procs, each entry of a proc the packs ship keeping that file's {@code Abstract}
     * ({@link ProcAsset#keepAbstractOf}): a skeleton retuned by its owner entry stays a skeleton and never runs.
     */
    @Override
    public synchronized void mergeOwnerLayer(@Nonnull Map<String, ProcAsset> layer) {
        for (Map.Entry<String, ProcAsset> entry : layer.entrySet()) {
            ProcAsset below = entry.getKey() == null || entry.getValue() == null ? null
                    : resolveBelowOwner(entry.getKey());
            if (below != null) {
                entry.getValue().keepAbstractOf(below);
            }
        }
        super.mergeOwnerLayer(layer);
        folded = null;
    }

    /** The live procs answering {@code trigger}, in run order. Empty, never null. */
    @Nonnull
    public List<Def> forTrigger(@Nonnull ProcTrigger trigger) {
        List<Def> defs = folded().byTrigger().get(trigger);
        return defs == null ? List.of() : defs;
    }

    /** Does any live proc ask which RootInteraction a move came from? */
    public boolean asksRoots() {
        return folded().asksRoots();
    }

    /** The effect groups live effect procs watch: on the foes the holder struck, or on the holder. */
    @Nonnull
    public List<ProcAsset.Effect> watched(boolean onFoe) {
        Folded local = folded();
        return onFoe ? local.foeWatch() : local.ownWatch();
    }

    /** The farthest any live AllyHitIncoming proc asks an ally to stand, in blocks; 0 for none. */
    public double allyReach() {
        return folded().allyReach();
    }

    /** Does any live proc write a GiveBack (so the library notes what each throw spent)? */
    public boolean givesBack() {
        return folded().givesBack();
    }

    /**
     * The farthest any live AllyHitIncoming proc that counts a creature's coming hit ({@code Ally} with Owned or
     * Tamed) asks it to stand, in blocks; 0 for none.
     */
    public double creatureReach() {
        return folded().creatureReach();
    }

    /**
     * The abilities ({@code Ability.Names}, as written) the live procs asking for the pick {@code pickId} (its own id,
     * any case) name: a proc whose {@code Requires} (its top level, or an AllOf or AnyOf group) asks
     * {@code ziggfreedcommon:track_pick} of it. What a talent changes about a consumer's abilities, for a page drawing
     * the talent. Empty for none.
     */
    @Nonnull
    public List<String> abilitiesOfPick(@Nonnull String pickId) {
        List<String> names = folded().abilitiesByPick().get(TrackKey.normalize(pickId));
        return names == null ? List.of() : names;
    }

    /** Add to {@code into} under each pick {@code requires} asks track_pick of the ability names {@code names}. */
    private static void notePicks(@Nullable GateSpec requires, @Nonnull List<String> names,
            @Nonnull Map<String, List<String>> into) {
        if (requires == null || names.isEmpty()) {
            return;
        }
        List<GateClause> clauses = new ArrayList<>();
        clauses.add(requires);
        clauses.addAll(Arrays.asList(requires.allOfOrEmpty()));
        clauses.addAll(Arrays.asList(requires.anyOfOrEmpty()));
        for (GateClause clause : clauses) {
            if (clause == null) {
                continue;
            }
            for (FactorCondition condition : clause.factorsOrEmpty()) {
                String pick = condition == null || !TrackFactors.PICK.equalsIgnoreCase(condition.getFactor()) ? null
                        : TrackFactors.pickId(condition.getParam());
                if (pick == null) {
                    continue;
                }
                List<String> held = into.computeIfAbsent(pick, k -> new ArrayList<>());
                for (String name : names) {
                    if (!held.contains(name)) {
                        held.add(name);
                    }
                }
            }
        }
    }

    @Nonnull
    private Folded folded() {
        Folded local = folded;
        if (local == null) {
            local = foldAll(all());
            folded = local;
        }
        return local;
    }

    /** The live procs of {@code all} by trigger, each list by Order then id (compared lower-cased). Pure. */
    @Nonnull
    static Map<ProcTrigger, List<Def>> fold(@Nonnull Map<String, ProcAsset> all) {
        return foldAll(all).byTrigger();
    }

    @Nonnull
    private static Folded foldAll(@Nonnull Map<String, ProcAsset> all) {
        TreeMap<String, ProcAsset> byId = new TreeMap<>();
        for (Map.Entry<String, ProcAsset> entry : all.entrySet()) {
            if (entry.getKey() != null) {
                byId.put(entry.getKey().trim().toLowerCase(Locale.ROOT), entry.getValue());
            }
        }
        // Order first, lower first; a tie keeps the lower-cased id order (a stable sort over the id-sorted entries).
        List<Map.Entry<String, ProcAsset>> sorted = new ArrayList<>(byId.entrySet());
        sorted.sort(Comparator.comparingInt((Map.Entry<String, ProcAsset> entry) ->
                entry.getValue() == null ? 0 : entry.getValue().order()));
        Map<ProcTrigger, List<Def>> out = new EnumMap<>(ProcTrigger.class);
        boolean asksRoots = false;
        boolean givesBack = false;
        double allyReach = 0.0;
        double creatureReach = 0.0;
        List<ProcAsset.Effect> own = new ArrayList<>();
        List<ProcAsset.Effect> foe = new ArrayList<>();
        Map<String, List<String>> byPick = new HashMap<>();
        for (Map.Entry<String, ProcAsset> entry : sorted) {
            ProcAsset proc = entry.getValue();
            ProcTrigger trigger = proc == null ? null : proc.trigger();
            if (proc == null || proc.isAbstract() || !proc.isEnabled() || trigger == null) {
                continue;
            }
            out.computeIfAbsent(trigger, t -> new ArrayList<>()).add(new Def(entry.getKey(), proc));
            if (trigger == ProcTrigger.ALLY_HIT_INCOMING) {
                if (proc.allyKinds().players()) {
                    allyReach = Math.max(allyReach, proc.allyRadius());
                }
                if (proc.allyKinds().creatures()) {
                    creatureReach = Math.max(creatureReach, proc.allyRadius());
                }
            }
            ProcAsset.Ability ability = proc.ability();
            asksRoots |= ability != null && !ability.roots().isEmpty();
            if (ability != null) {
                notePicks(proc.requires(), ability.names(), byPick);
            }
            givesBack |= proc.actions().stream().anyMatch(action -> action.giveBack() != null);
            ProcAsset.Effect effect = proc.effect();
            if (trigger.aboutEffect() && effect != null) {
                (effect.onFoe() ? foe : own).add(effect);
            }
        }
        Map<ProcTrigger, List<Def>> frozen = new EnumMap<>(ProcTrigger.class);
        for (Map.Entry<ProcTrigger, List<Def>> entry : out.entrySet()) {
            frozen.put(entry.getKey(), List.copyOf(entry.getValue()));
        }
        Map<String, List<String>> picks = new HashMap<>();
        byPick.forEach((pick, names) -> picks.put(pick, List.copyOf(names)));
        return new Folded(frozen, asksRoots, List.copyOf(own), List.copyOf(foe), allyReach, givesBack,
                creatureReach, Map.copyOf(picks));
    }
}
