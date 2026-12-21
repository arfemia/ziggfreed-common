package com.ziggfreed.common.npc.placement.registry;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementAsset;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementConfig;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementOverrides;
import com.ziggfreed.common.npc.placement.registry.PlacementGate.GateContext;
import com.ziggfreed.common.npc.placement.registry.PlacementGate.GateVerdict;
import com.ziggfreed.common.npc.placement.runtime.NpcPlacementReconciler;
import com.ziggfreed.common.util.SafeLog;

/**
 * The ordered chain of {@link PlacementGate}s, and the one place "may this stand here" is
 * answered.
 *
 * <p><b>Any deny wins</b>, and the FIRST deny is the one reported, so a diagnostic listing names
 * the most fundamental reason rather than the last one checked. Order therefore matters, and the
 * built-ins run first: the asset's own {@code Enabled} leaf, the server owner's override file, the
 * asset's {@code Season}, its authored {@code Requires}, then whether another placement's
 * {@code Replaces} holds it down. A consumer's veto runs after them.
 *
 * <p><b>Replaces.</b> A placement listing another's id stands that one down in every world where it
 * stands itself: it passes this whole chain there and its {@code Where} names that world. It is decided
 * afresh at each sweep, so the held one comes back as soon as its holder does not stand (switched off by
 * its author or the server owner, out of season, its {@code Requires} failing). Nothing is cached but the
 * index of who lists whom, rebuilt whenever the pool moves. A cycle (two placements listing each other)
 * holds neither down.
 *
 * <p><b>A deny DESPAWNS what is already standing.</b> The gate is not consulted only at placement
 * time: the reconciler asks it about every resident placed NPC too, so disabling one takes effect
 * on the next sweep instead of at the next restart. That is the whole point of an admin kill
 * switch, and it is why {@link NpcPlacementOverrides#setEnabled} forces a sweep after writing.
 *
 * <p>Registration is JVM-global and additive; a guarded gate that throws is treated as ALLOW
 * (a broken third-party veto must not be able to wipe every NPC on the server).
 */
public final class PlacementGates {

    /** Reason key: the asset itself is authored off. */
    public static final String REASON_DISABLED = "placement.denied.disabled";
    /** Reason key: the server owner switched this placement (or everything) off. */
    public static final String REASON_OWNER_OVERRIDE = "placement.denied.owner_override";
    /** Reason key: the placement's {@code Season} is not running. */
    public static final String REASON_SEASON = "placement.denied.season";
    /** Reason key: an authored {@code Requires} condition did not pass. */
    public static final String REASON_REQUIRES = "placement.denied.requires";
    /** Reason key: a placement listing this one in its {@code Replaces} stands in this world. */
    public static final String REASON_REPLACED = "placement.denied.replaced";

    private static final CopyOnWriteArrayList<PlacementGate> GATES = new CopyOnWriteArrayList<>();

    /** Who lists whom in {@code Replaces}, for the pool generation it was read from. */
    private record ReplaceIndex(long generation, @Nonnull Map<String, List<NpcPlacementAsset>> holders) {
    }

    /** The index of the pool as last read; rebuilt when the pool's generation moves. */
    private static volatile ReplaceIndex replaceIndex = new ReplaceIndex(Long.MIN_VALUE, Map.of());

    /** The placements being asked about on this thread, so a cycle of {@code Replaces} ends instead of recursing. */
    private static final ThreadLocal<Set<String>> DECIDING = ThreadLocal.withInitial(HashSet::new);

    static {
        // 1. The asset's own switch: the content author's permanent off.
        GATES.add(ctx -> ctx.placement().isEnabled()
                ? GateVerdict.allow()
                : GateVerdict.deny(REASON_DISABLED));
        // 2. The server owner's override file: the admin's off, which outranks nothing but the
        //    author's own and is checked before any consumer opinion.
        GATES.add(ctx -> NpcPlacementOverrides.getInstance().isEnabled(ctx.placementId())
                ? GateVerdict.allow()
                : GateVerdict.deny(REASON_OWNER_OVERRIDE));
        // 3. The Season leaf: a placement of a calendar event stands only while that event runs, read
        //    live through zc-core's SeasonGate (the reading a <Id>_Live hide gate gets), so the
        //    calendar's forced start and end sweeps move it with nothing cached. A placement listing
        //    Seasons stands while any listed event runs, and its own Season is not read.
        GATES.add(ctx -> ctx.placement().inSeason()
                ? GateVerdict.allow()
                : GateVerdict.deny(REASON_SEASON));
        // 4. The authored Requires block, resolved through the open factor vocabulary. It sits in
        //    the chain rather than beside it so one call answers "may this stand here" completely.
        GATES.add(ctx -> {
            String failed = PlacementFactorRegistry.firstFailure(
                    ctx.placement().getRequires(), ctx.placementId(), ctx.world(), ctx.store());
            return failed == null ? GateVerdict.allow() : GateVerdict.deny(REASON_REQUIRES);
        });
        // 5. Replaces: another placement listing this one stands in the same world, so this one stands
        //    down there, and comes back on the first sweep that the other does not stand.
        GATES.add(ctx -> replacedBy(ctx.placementId(), holder -> standsBeside(holder, ctx)) == null
                ? GateVerdict.allow()
                : GateVerdict.deny(REASON_REPLACED));
    }

    private PlacementGates() {
    }

    /**
     * The id of the first placement, in pool order, that lists {@code placementId} in its {@code Replaces} and
     * stands by {@code stands}; null when none does, or when {@code placementId} is already being asked about further
     * up this thread (a cycle, which holds nothing down). The live gate asks {@link #standsBeside}; a test hands in
     * its own reading, so it needs no world.
     */
    @Nullable
    static String replacedBy(@Nullable String placementId, @Nonnull Predicate<NpcPlacementAsset> stands) {
        if (placementId == null || placementId.isBlank()) {
            return null;
        }
        String held = placementId.trim().toLowerCase(Locale.ROOT);
        List<NpcPlacementAsset> holders = replaceIndex().get(held);
        if (holders == null || holders.isEmpty()) {
            return null;
        }
        Set<String> deciding = DECIDING.get();
        if (!deciding.add(held)) {
            return null;
        }
        try {
            for (NpcPlacementAsset holder : holders) {
                if (stands.test(holder)) {
                    return holder.getId();
                }
            }
            return null;
        } finally {
            deciding.remove(held);
        }
    }

    /** Does {@code holder} stand in the world {@code ctx} asks about: its {@code Where} names it and this chain allows it. */
    private static boolean standsBeside(@Nonnull NpcPlacementAsset holder, @Nonnull GateContext ctx) {
        return NpcPlacementReconciler.matchesWorld(holder, ctx.world())
                && !decide(new GateContext(holder, ctx.world(), ctx.store())).isDenied();
    }

    /** Each held id and the placements listing it, read from the folded pool once per pool generation. */
    @Nonnull
    private static Map<String, List<NpcPlacementAsset>> replaceIndex() {
        NpcPlacementConfig config = NpcPlacementConfig.getInstance();
        long generation = config.generation();
        ReplaceIndex index = replaceIndex;
        if (index.generation() != generation) {
            Map<String, List<NpcPlacementAsset>> holders = new HashMap<>();
            for (NpcPlacementAsset placement : config.all().values()) {
                if (placement == null || placement.getId() == null) {
                    continue;
                }
                for (String held : placement.getReplaces()) {
                    holders.computeIfAbsent(held, key -> new ArrayList<>()).add(placement);
                }
            }
            index = new ReplaceIndex(generation, holders);
            replaceIndex = index;
        }
        return index.holders();
    }

    /**
     * Append a consumer veto to the chain. Runs AFTER the five built-ins, so an owner's off
     * switch is always reported in preference to a domain reason.
     */
    public static void register(@Nullable PlacementGate gate) {
        if (gate != null) {
            GATES.add(gate);
        }
    }

    /** How many gates are in the chain (diagnostics, tests). */
    public static int size() {
        return GATES.size();
    }

    /** Decide for {@code placement} in {@code world}. Never throws. */
    @Nonnull
    public static GateVerdict decide(@Nonnull NpcPlacementAsset placement, @Nullable World world,
            @Nullable Store<EntityStore> store) {
        return decide(new GateContext(placement, world, store));
    }

    /** Decide for a pre-built context (the pure entry point tests drive). */
    @Nonnull
    public static GateVerdict decide(@Nonnull GateContext ctx) {
        for (PlacementGate gate : GATES) {
            GateVerdict verdict;
            try {
                verdict = gate.decide(ctx);
            } catch (Throwable t) {
                // A broken veto must never be able to despawn the server's NPCs.
                SafeLog.warn("[placement] gate failed for '" + ctx.placementId() + "': " + t.getMessage());
                continue;
            }
            if (verdict != null && verdict.isDenied()) {
                return verdict;
            }
        }
        return GateVerdict.allow();
    }

    /**
     * Run an explicit chain against a context. PURE (it consults no registry), which is what makes
     * precedence and any-deny-wins unit-testable without registering anything globally.
     */
    @Nonnull
    public static GateVerdict decideWith(@Nonnull List<PlacementGate> chain, @Nonnull GateContext ctx) {
        for (PlacementGate gate : chain) {
            GateVerdict verdict;
            try {
                verdict = gate.decide(ctx);
            } catch (Throwable t) {
                continue;
            }
            if (verdict != null && verdict.isDenied()) {
                return verdict;
            }
        }
        return GateVerdict.allow();
    }
}
