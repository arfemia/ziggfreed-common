package com.ziggfreed.common.instance.dungeon;

import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Transform;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.prefab.PrefabStore;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.spawn.ISpawnProvider;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.instance.dungeon.gen.GeneratedRuns;
import com.ziggfreed.common.instance.dungeon.gen.ZigDungeonWorldGenProvider;
import com.ziggfreed.common.instance.dungeon.layout.Cell;
import com.ziggfreed.common.instance.dungeon.layout.LayoutPlan;
import com.ziggfreed.common.instance.dungeon.tier.DungeonTiers;
import com.ziggfreed.common.instance.world.CopyKey;
import com.ziggfreed.common.instance.world.InstanceWorlds;
import com.ziggfreed.common.party.Party;
import com.ziggfreed.common.party.ZcParty;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The one way into a dungeon: the gate, a place from the router, the copy spawned or joined, the area pasted
 * while the player loads, and the teleport. {@code /zigdungeon enter} runs it ({@link #enterAlone}), and so does
 * every way in a player takes ({@link #enterWithParty}: a block's {@code ZigEnterDungeon}, a placement's or a
 * conversation's {@code Dungeon} destination), so every one keeps the same rules.
 *
 * <p><b>The steps</b>, on the entering player's current world thread:
 * <ol>
 *   <li>the dungeon is loaded and open (switched on, in season), its prefab is shipped (a generated dungeon's
 *       layout plan loaded instead), and its audit finds no ERROR ({@link DungeonValidator#entryErrors});</li>
 *   <li>the player is in no area and on the way into none;</li>
 *   <li>on a player's way in, a tier ({@code Tier}) is open to their party: every member standing in their world has
 *       cleared the dungeon its own {@code Tier.Opens} names ({@code tier/DungeonTiers}), else
 *       {@link Result#TIER_LOCKED};</li>
 *   <li>a player who would open an area for their party holds one of the cost's keys
 *       ({@link DungeonEntryCost#heldKey}), which pays it with nothing spent, or can pay the dungeon's
 *       {@code EntryCost} ({@link DungeonEntryCost#lacking}); one following into the area their party holds is not
 *       asked. With the
 *       cost's {@code Confirm} on, that player gets its confirm screen instead ({@link DungeonEntryPrompt},
 *       {@link Result#PROMPTED}), and the screen's button runs these steps again with no second screen;</li>
 *   <li>the router reserves a place, filed with {@link AreaMembers} as one step; a place in the area the party
 *       already holds ({@link CopyRouter.Kind#HELD}) is free, any other is the party's new area and must be paid
 *       for (or opened with a key), so a party that lost its area since the first check is asked again here;</li>
 *   <li>a new copy is spawned through {@code InstanceWorlds.spawn}, its config step setting the area-aware
 *       spawn provider over the copy's {@link AreaLayout}; or the copy is joined, live or still spawning;</li>
 *   <li>the cost is spent ({@link DungeonEntryCost#spend}), the last step before the teleport, so every refusal
 *       above spends nothing, a teleport the engine refuses gives it back on the spot, and a copy or paste that
 *       fails once the loading screen has begun gives it back as a Claim ({@link DungeonEntryCost#refundAsClaim});</li>
 *   <li>the player goes through the engine's loading teleport with a future that completes once the copy is up
 *       and their area pasted ({@link Areas#prepare}), landing at their area's entry point, with their own
 *       return point where they stood. A generated dungeon's copy is opened with zc's world generator, the
 *       party's run is laid out and registered with it instead of a paste ({@link GeneratedRuns#open}, the
 *       router's {@code Placement.run} saying which), and the player lands where the copy's spawn provider says
 *       once it is ready (the run's entry room).</li>
 * </ol>
 *
 * <p><b>Who pays.</b> Every way a player takes ({@link #enterWithParty}, {@link #enter}) charges the cost;
 * {@link #enterAlone}, the admin's, never does.
 *
 * <p><b>A copy still spawning takes parties.</b> The router fills only copies it is told are live, so the
 * router asks through {@link #PROBE}, which also counts a copy this class is still spawning: a party arriving
 * during a copy's first spawn waits on that spawn instead of opening another copy.
 */
@Internal
public final class DungeonEntry {

    private static final String LOG = "[dungeon] ";

    /** What an attempt to enter came to. */
    public enum Result {
        /** The player is on the way into {@link Outcome#area()}. */
        SENT,
        /** No dungeon of that id is loaded. */
        UNKNOWN,
        /** The dungeon is switched off or out of season. */
        CLOSED,
        /** The dungeon names no prefab. */
        NO_PREFAB,
        /** No loaded pack ships the dungeon's prefab. */
        MISSING_PREFAB,
        /** The dungeon is generated and no loaded file defines its layout plan ({@code Area.Layout}). */
        MISSING_LAYOUT,
        /** The dungeon's audit finds an ERROR in it ({@link DungeonValidator#entryErrors}); the log names it. */
        AUDIT_ERROR,
        /** The player is already on the way into an area. */
        ON_THE_WAY,
        /** The player is already in an area. */
        INSIDE,
        /** The party's area is full. */
        FULL,
        /** The copy the router chose closed before the player could be sent. */
        COPY_GONE,
        /** The copy could not be opened, or the engine refused the teleport. */
        FAILED,
        /**
         * The player would open an area for their party and holds too few of what the dungeon's
         * {@code EntryCost} asks for ({@link Outcome#unpaid()} names each item and how many more); nothing was
         * reserved or spent.
         */
        CANNOT_PAY,
        /**
         * The player would open an area for their party and the dungeon's {@code EntryCost.Confirm} is on: its
         * confirm screen is open ({@link DungeonEntryPrompt}), nothing is reserved or spent, and the screen's button
         * enters ({@link Outcome#unpaid()} names what they hold too few of, if anything). Not a refusal: nothing to
         * tell the player.
         */
        PROMPTED,
        /**
         * The dungeon is a tier the player's party has not opened: some member standing with them has not cleared the
         * dungeon its {@code Tier.Opens} names ({@code tier/DungeonTiers}; {@link Outcome#prefab()} names it).
         * Nothing was reserved or spent.
         */
        TIER_LOCKED
    }

    /**
     * An attempt's answer: what came of it, the dungeon and its prefab id when known (for
     * {@link Result#MISSING_LAYOUT}, the layout plan's id; for {@link Result#TIER_LOCKED}, the dungeon the party must
     * clear next), the area reserved when sent,
     * and for {@link Result#CANNOT_PAY} what the player still lacks: each item they hold too few of, with how many
     * more ({@link DungeonEntryCost#unpaid}); empty for every other answer.
     */
    public record Outcome(@Nonnull Result result, @Nullable DungeonAsset dungeon, @Nullable String prefab,
            @Nullable CopyKey area, @Nonnull List<DungeonEntryCost.Item> unpaid) {

        public Outcome {
            unpaid = unpaid == null ? List.of() : List.copyOf(unpaid);
        }

        /** An answer that names no unpaid item. */
        public Outcome(@Nonnull Result result, @Nullable DungeonAsset dungeon, @Nullable String prefab,
                @Nullable CopyKey area) {
            this(result, dungeon, prefab, area, List.of());
        }
    }

    /** A copy being spawned now: the spawn's future, and the layout it opens with. */
    private record Opening(@Nonnull CompletableFuture<World> world, @Nonnull AreaLayout layout) {
    }

    /** Every copy being spawned through here, by lower-cased world name. */
    private static final Map<String, Opening> OPENING = new ConcurrentHashMap<>();

    /** The router's questions, answered by the server, with a copy still spawning here counted as live. */
    public static final CopyRouter.WorldProbe PROBE = new OpeningAware();

    private DungeonEntry() {
    }

    /**
     * Send {@code player} into dungeon {@code dungeonId} as party {@code partyKey} ({@link CopyRouter#partyKey}),
     * charging the dungeon's {@code EntryCost} when they open an area for that party.
     * Run on the player's current world thread; {@code ref} and {@code store} are theirs there.
     */
    @Nonnull
    public static Outcome enter(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull PlayerRef player, @Nonnull World from, @Nonnull String dungeonId, @Nonnull String partyKey) {
        return enter(ref, store, player, from, dungeonId, partyKey, false, true, true);
    }

    /**
     * Send {@code player} into dungeon {@code dungeonId} alone: a party of one, given an empty area even where the
     * dungeon's areas are not party-locked (where later parties may still be put in with them), and never charged
     * the dungeon's {@code EntryCost}. The admin's way in.
     */
    @Nonnull
    public static Outcome enterAlone(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull PlayerRef player, @Nonnull World from, @Nonnull String dungeonId) {
        return enter(ref, store, player, from, dungeonId, CopyRouter.partyKey(null, player.getUuid()), true, false,
                false);
    }

    /**
     * Send {@code player} into dungeon {@code dungeonId} with their party: the area their zc party ({@link ZcParty})
     * holds there, or a new one, so members who walk in one after the other land together; a player in no party is
     * a party of one, so a seasonal dungeon stays soloable. Only the members who walk in are routed, and only those
     * on the way or inside count against an area ({@link CopyRouter}): a member who is offline (nothing drops them
     * from the party) neither enters nor holds a place. The way in for a player: the member who opens the party's
     * area pays the dungeon's {@code EntryCost}, and the members who follow into it while it is held pay nothing.
     *
     * <p>Run on the player's current world thread. {@code accessor} is their store, or the command buffer of the
     * system they are in (an interaction chain's), since the teleport writes components and a store refuses that
     * while one of its systems runs.
     */
    @Nonnull
    public static Outcome enterWithParty(@Nonnull Ref<EntityStore> ref,
            @Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull PlayerRef player, @Nonnull World from,
            @Nonnull String dungeonId) {
        return enter(ref, accessor, player, from, dungeonId, partyKeyOf(player), false, true, true);
    }

    /**
     * {@link #enterWithParty} for a player who has just confirmed the dungeon's confirm screen
     * ({@link DungeonEntryPrompt}): every check runs again, and the cost is spent with no second screen.
     */
    @Nonnull
    static Outcome enterConfirmed(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull PlayerRef player, @Nonnull World from, @Nonnull String dungeonId) {
        return enter(ref, store, player, from, dungeonId, partyKeyOf(player), false, true, false);
    }

    /** The key {@code player}'s party files its areas under: their zc party, else a party of one. */
    @Nonnull
    private static String partyKeyOf(@Nonnull PlayerRef player) {
        UUID uuid = player.getUuid();
        Party party = ZcParty.service().partyOf(uuid);
        return CopyRouter.partyKey(party == null ? null : party.id(), uuid);
    }

    @Nonnull
    private static Outcome enter(@Nonnull Ref<EntityStore> ref, @Nonnull ComponentAccessor<EntityStore> store,
            @Nonnull PlayerRef player, @Nonnull World from, @Nonnull String dungeonId, @Nonnull String partyKey,
            boolean emptyArea, boolean charge, boolean confirmScreen) {
        String id = dungeonId.trim().toLowerCase(Locale.ROOT);
        DungeonAsset dungeon = id.isEmpty() ? null : DungeonConfig.getInstance().resolve(id);
        if (dungeon == null) {
            return new Outcome(Result.UNKNOWN, null, null, null);
        }
        if (!dungeon.isOpen()) {
            return new Outcome(Result.CLOSED, dungeon, null, null);
        }
        // A generated dungeon needs its layout plan, never its prefab (it ignores Area.Prefab).
        LayoutPlan plan = dungeon.generated() ? dungeon.layoutPlan() : null;
        String prefabId = dungeon.generated() ? null : dungeon.prefabPath();
        Path prefab = null;
        if (dungeon.generated() && plan == null) {
            return new Outcome(Result.MISSING_LAYOUT, dungeon, dungeon.layoutId(), null);
        }
        if (!dungeon.generated()) {
            if (prefabId == null) {
                return new Outcome(Result.NO_PREFAB, dungeon, null, null);
            }
            prefab = findPrefab(prefabId);
            if (prefab == null) {
                return new Outcome(Result.MISSING_PREFAB, dungeon, prefabId, null);
            }
        }
        Cell bounds = plan == null ? LayoutPlan.DEFAULT_BOUNDS : plan.bounds();
        if (!DungeonValidator.entryErrors(id, dungeon).isEmpty()) {
            return new Outcome(Result.AUDIT_ERROR, dungeon, prefabId, null);
        }
        UUID uuid = player.getUuid();
        AreaMembers.Standing standing = AreaMembers.shared().standing(uuid);
        if (standing == AreaMembers.Standing.ON_THE_WAY) {
            return new Outcome(Result.ON_THE_WAY, dungeon, prefabId, null);
        }
        if (standing == AreaMembers.Standing.PRESENT) {
            return new Outcome(Result.INSIDE, dungeon, prefabId, null);
        }
        // A tier the party has not opened: every member standing here must have cleared the tier it rests on. The
        // admin's way in (no charge) is never asked.
        if (charge) {
            String behind = DungeonTiers.lockedBehind(dungeon, ref, ref.getStore(), uuid);
            if (behind != null) {
                return new Outcome(Result.TIER_LOCKED, dungeon, behind, null);
            }
        }
        // The cost, asked up front of a player who would open an area for their party, so one who cannot pay is
        // refused with nothing reserved; a key they hold pays it with nothing spent. With the dungeon's confirm
        // screen on, the screen asks instead (showing the key when one pays), and its button comes back through here
        // with no second screen. A member following into the area the party holds is not asked.
        List<DungeonEntryCost.Item> cost = charge ? dungeon.entryCostItems() : List.of();
        List<String> keys = cost.isEmpty() ? List.of() : dungeon.entryCostKeys();
        if (!cost.isEmpty() && !CopyRouter.shared().holdsOpenArea(partyKey, id, PROBE)) {
            String key = DungeonEntryCost.heldKey(store, ref, keys);
            List<DungeonEntryCost.Item> unpaid = key != null ? List.of() : DungeonEntryCost.unpaid(store, ref, cost);
            if (confirmScreen && dungeon.entryCostConfirm()) {
                DungeonEntryPrompt.open(ref, store, player, from, dungeon, id, cost, key);
                return new Outcome(Result.PROMPTED, dungeon, prefabId, null, unpaid);
            }
            if (!unpaid.isEmpty()) {
                return new Outcome(Result.CANNOT_PAY, dungeon, prefabId, null, unpaid);
            }
        }

        long now = System.currentTimeMillis();
        CompletableFuture<World> ready = new CompletableFuture<>();
        CopyRouter.Rules rules = dungeon.routerRules(id, bounds);
        if (emptyArea && !rules.partyLocked()) {
            rules = new CopyRouter.Rules(rules.dungeon(), rules.areasPerCopy(), rules.maxPlayers(), true,
                    rules.emptyCloseMs(), rules.maxRunsPerArea());
        }
        CopyRouter.Placement placement = AreaMembers.shared().reserve(partyKey, uuid, rules, now, PROBE, ready);
        if (placement == null) {
            return new Outcome(Result.ON_THE_WAY, dungeon, prefabId, null);
        }
        CopyKey area = placement.area();
        if (area == null) {
            return new Outcome(Result.FULL, dungeon, prefabId, null);
        }
        // The router's answer is the one that counts: a place in the area the party holds is free, any other is the
        // party's new area, paid for by this player unless they hold a key, which opens it with nothing spent. A
        // party whose area freed since the check above is asked here, and a player who cannot pay gives the place
        // straight back (the ticker settles it).
        boolean opens = !cost.isEmpty() && placement.kind() != CopyRouter.Kind.HELD;
        String key = opens ? DungeonEntryCost.heldKey(store, ref, keys) : null;
        boolean pays = opens && key == null;
        if (pays) {
            List<DungeonEntryCost.Item> unpaid = DungeonEntryCost.unpaid(store, ref, cost);
            if (!unpaid.isEmpty()) {
                ready.completeExceptionally(new IllegalStateException(uuid + " cannot pay the entry cost of "
                        + dungeon.getId()));
                return new Outcome(Result.CANNOT_PAY, dungeon, prefabId, null, unpaid);
            }
        }

        // The place is reserved and filed: from here, anything that throws fails it at once, rather than leaving
        // the player "on the way" until the ticker's limit.
        Transform here;
        AreaLayout layout;
        try {
            here = standingAt(ref, store, player);
            CompletableFuture<World> copy;
            if (placement.opensCopy()) {
                layout = AreaLayout.of(id, dungeon, bounds);
                copy = open(dungeon, area.world(), from, here, layout);
            } else {
                Opening opening = OPENING.get(area.world());
                World live = opening == null ? LiveWorlds.world(area.world()) : null;
                if (opening == null && (live == null || !live.isAlive())) {
                    ready.completeExceptionally(new IllegalStateException("the copy " + area.world() + " is gone"));
                    return new Outcome(Result.COPY_GONE, dungeon, prefabId, area);
                }
                copy = opening != null ? opening.world() : CompletableFuture.completedFuture(live);
                layout = opening != null ? opening.layout() : layoutOf(live, id, dungeon);
            }

            AreaLayout areas = layout;
            int run = placement.run();
            Path pasted = prefab;
            copy.thenCompose(world -> prepare(world, area, run, areas, dungeon, prefabId, pasted)
                            .thenApply(ignored -> world))
                    .whenComplete((world, error) -> {
                        if (error != null) {
                            ready.completeExceptionally(error);
                        } else {
                            ready.complete(world);
                        }
                    });
        } catch (Throwable t) {
            SafeLog.warn(LOG + uuid + " could not be sent into " + area.world() + " area " + area.area(), t);
            ready.completeExceptionally(t);
            return new Outcome(Result.FAILED, dungeon, prefabId, area);
        }
        if (ready.isCompletedExceptionally()) {
            // The copy was refused outright (its name taken, its template unreadable): the engine's loading
            // teleport would lift the player out of their world only to put them back. The ticker gives the
            // place up.
            return new Outcome(Result.FAILED, dungeon, prefabId, area);
        }
        // Spent last, on the same step as the check: every refusal above has spent nothing.
        if (pays && !DungeonEntryCost.spend(store, ref, cost)) {
            ready.completeExceptionally(new IllegalStateException(uuid + " cannot pay the entry cost of "
                    + dungeon.getId()));
            List<DungeonEntryCost.Item> unpaid = DungeonEntryCost.unpaid(store, ref, cost);
            return new Outcome(Result.CANNOT_PAY, dungeon, prefabId, null, unpaid.isEmpty() ? cost : unpaid);
        }
        try {
            // A generated run's arrival is known only once it is laid out: the engine asks the copy's spawn provider
            // for it when the copy is ready (AreaSpawnProvider, from the run the lane registered).
            InstanceWorlds.teleportIn(ref, store, ready, here, dungeon.generated() ? null : layout.arrival(area.area()));
        } catch (Throwable t) {
            SafeLog.warn(LOG + player.getUuid() + " could not be sent into " + area.world() + " area " + area.area(), t);
            if (pays) {
                DungeonEntryCost.refund(store, ref, cost);
            }
            ready.completeExceptionally(t);
            return new Outcome(Result.FAILED, dungeon, prefabId, area);
        }
        if (pays) {
            SafeLog.info(LOG + uuid + " paid the entry cost " + cost + " to open " + area.world() + " area "
                    + area.area() + " for their party");
            // The player is in the loading screen now: a copy or paste that fails from here on gives the cost back
            // as a Claim, since they may be anywhere by the time it is known.
            String paidFor = dungeon.getId() == null ? id : dungeon.getId();
            String nameKey = dungeon.nameKey();
            ready.whenComplete((world, error) -> {
                if (error != null) {
                    DungeonEntryCost.refundAsClaim(uuid, paidFor, nameKey, cost, error);
                }
            });
        } else if (key != null) {
            SafeLog.info(LOG + uuid + " opened " + area.world() + " area " + area.area() + " for their party with"
                    + " the key " + key + ", which they keep");
        }
        return new Outcome(Result.SENT, dungeon, prefabId, area);
    }

    /** The path of a prefab a loaded pack ships under {@code Server/Prefabs/}, or null. */
    @Nullable
    static Path findPrefab(@Nonnull String prefabId) {
        try {
            return PrefabStore.get().findAssetPrefabPath(prefabId);
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * Make {@code area} of the copy ready for its arriving party: a generated dungeon's run laid out and registered
     * ({@link GeneratedRuns#open}), else the area's prefab pasted ({@link Areas#prepare}).
     */
    @Nonnull
    private static CompletableFuture<Void> prepare(@Nonnull World world, @Nonnull CopyKey area, int run,
            @Nonnull AreaLayout layout, @Nonnull DungeonAsset dungeon, @Nullable String prefabId,
            @Nullable Path prefab) {
        if (dungeon.generated()) {
            return GeneratedRuns.open(world, area, run, layout, dungeon);
        }
        if (prefabId == null || prefab == null) {
            return CompletableFuture.failedFuture(new IllegalStateException("the dungeon " + dungeon.getId()
                    + " has no prefab to paste"));
        }
        return Areas.shared().prepare(world, area, layout, prefabId, prefab);
    }

    /**
     * Spawn copy {@code worldName} of {@code dungeon}, its spawn provider over {@code layout}, and a generated
     * dungeon's world generator whatever its template names.
     */
    @Nonnull
    private static CompletableFuture<World> open(@Nonnull DungeonAsset dungeon, @Nonnull String worldName,
            @Nonnull World from, @Nonnull Transform returnPoint, @Nonnull AreaLayout layout) {
        boolean generated = dungeon.generated();
        CompletableFuture<World> spawn = InstanceWorlds.spawn(dungeon.templateId(), worldName, from, returnPoint,
                dungeon.emptyCloseSeconds(), config -> {
                    AreaSpawnProvider.install(config, layout);
                    if (generated) {
                        ZigDungeonWorldGenProvider.install(config);
                    }
                });
        Opening opening = new Opening(spawn, layout);
        OPENING.put(worldName, opening);
        spawn.whenComplete((world, error) -> OPENING.remove(worldName, opening));
        return spawn;
    }

    /** A live copy's layout, from the spawn provider it opened with, else the dungeon's as it stands now. */
    @Nonnull
    private static AreaLayout layoutOf(@Nonnull World copy, @Nonnull String id, @Nonnull DungeonAsset dungeon) {
        ISpawnProvider provider = copy.getWorldConfig().getSpawnProvider();
        return provider instanceof AreaSpawnProvider areas ? areas.layout() : AreaLayout.of(id, dungeon);
    }

    /** Where the player stands now: their return point, and a new copy's. */
    @Nonnull
    private static Transform standingAt(@Nonnull Ref<EntityStore> ref, @Nonnull ComponentAccessor<EntityStore> store,
            @Nonnull PlayerRef player) {
        TransformComponent at = store.getComponent(ref, TransformComponent.getComponentType());
        return at != null ? new Transform(at.getTransform()) : new Transform(player.getTransform());
    }

    /** {@link LiveWorlds}, with a copy still spawning here counted as live and held. */
    private static final class OpeningAware implements CopyRouter.WorldProbe {

        @Override
        public boolean isLive(@Nonnull String world) {
            return opening(world) || LiveWorlds.INSTANCE.isLive(world);
        }

        @Override
        public boolean isRegistered(@Nonnull String world) {
            return opening(world) || LiveWorlds.INSTANCE.isRegistered(world);
        }

        @Override
        public double tickAverageMs(@Nonnull String world) {
            return LiveWorlds.INSTANCE.tickAverageMs(world);
        }

        private static boolean opening(@Nonnull String world) {
            return OPENING.containsKey(world.trim().toLowerCase(Locale.ROOT));
        }
    }
}
