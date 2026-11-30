package com.ziggfreed.common.objectives.held;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.builtin.crafting.CraftingPlugin;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.data.PlayerConfigData;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.cast.WorldEvictors;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.objectives.flair.FlairUnlocks;
import com.ziggfreed.common.objectives.title.TitleAsset;
import com.ziggfreed.common.objectives.title.TitleConfig;
import com.ziggfreed.common.objectives.title.TitleUnlocks;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.progress.gate.ZigGateEpochMovedEvent;
import com.ziggfreed.common.util.SafeLog;

/**
 * The one keeper of what held unlocks ({@link HeldUnlockAsset}) give: a player holds a recipe, a flair or a title a
 * held unlock names exactly while some switched-on held unlock naming it holds for them. Recipes are written into the
 * engine's own known recipes ({@code PlayerConfigData}, which the engine saves and its bench reads for a
 * {@code KnowledgeRequired} recipe by its primary output) and sent to the client ({@code CraftingPlugin.sendKnownRecipes})
 * only when something moved; flairs and titles through their one writers ({@link FlairUnlocks}, {@link TitleUnlocks}),
 * so their own events and records move as for any grant. An id no held unlock names is never touched, so what a player
 * earned elsewhere stays theirs; an id one names is held only through held unlocks.
 *
 * <p>Read again at a player's ready settle ({@link #onPlayerReady}), whenever their gate epoch moves (a pick taken or
 * undone, a level, a quest: {@link #onGateEpochMoved}, the server epoch reaching everyone) and for everyone online
 * after a fold ({@link #folded}); each read runs on the player's world thread. Nothing runs while none is loaded.
 */
public final class HeldUnlocks {

    /** The players with a read already queued, so a burst of moves rides one. */
    private static final Set<UUID> QUEUED = ConcurrentHashMap.newKeySet();

    private HeldUnlocks() {
    }

    /** Is any held unlock loaded (so a move is worth reading)? */
    public static boolean any() {
        return !HeldUnlockConfig.getInstance().all().isEmpty();
    }

    /** A fold landed: read every online player again. */
    static void folded() {
        try {
            Universe universe = Universe.get();
            if (universe == null) {
                return;
            }
            for (PlayerRef player : universe.getPlayers()) {
                queue(player);
            }
        } catch (Throwable t) {
            // Before the universe is up nothing is online to read.
        }
    }

    /** A player is ready: read their held unlocks on their world thread. */
    public static void onPlayerReady(@Nonnull PlayerReadyEvent event) {
        try {
            Player player = event.getPlayer();
            Ref<EntityStore> ref = event.getPlayerRef();
            World world = player == null ? null : player.getWorld();
            if (world != null && ref != null && any()) {
                world.execute(() -> settle(ref));
            }
        } catch (Throwable t) {
            SafeLog.warn("[held] a player's held unlocks could not be read at ready: " + t.getMessage());
        }
    }

    /** A gate epoch moved: read that player again (everyone online for the server epoch). */
    public static void onGateEpochMoved(@Nonnull ZigGateEpochMovedEvent event) {
        if (!any()) {
            return;
        }
        UUID playerId = event.playerId();
        if (playerId == null) {
            folded();
            return;
        }
        try {
            queue(Universe.get().getPlayer(playerId));
        } catch (Throwable t) {
            // An offline player has nothing to read.
        }
    }

    private static void queue(@Nullable PlayerRef player) {
        if (player == null) {
            return;
        }
        UUID id = player.getUuid();
        if (id == null || !QUEUED.add(id)) {
            return;
        }
        try {
            Ref<EntityStore> ref = player.getReference();
            World world = ref == null || !ref.isValid() ? null : WorldEvictors.worldOf(ref);
            if (world == null || !world.isAlive()) {
                QUEUED.remove(id);
                return;
            }
            world.execute(() -> {
                QUEUED.remove(id);
                settle(ref);
            });
        } catch (Throwable t) {
            QUEUED.remove(id);
        }
    }

    /** What every held unlock names and what the holding ones give, one kind at a time (lower-cased ids). */
    record Sets(@Nonnull Set<String> named, @Nonnull Set<String> held) {
    }

    /**
     * Make the player at {@code ref} hold exactly the named recipes, flairs and titles their held unlocks give now:
     * gain each a holding one names, lose each only ones that no longer hold name. World thread; never throws.
     */
    public static void settle(@Nonnull Ref<EntityStore> ref) {
        try {
            if (!ref.isValid()) {
                return;
            }
            Store<EntityStore> store = ref.getStore();
            Player player = store.getComponent(ref, Player.getComponentType());
            PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
            if (player == null || playerRef == null) {
                return;
            }
            List<HeldUnlockAsset> holding = new ArrayList<>();
            List<HeldUnlockAsset> all = new ArrayList<>(HeldUnlockConfig.getInstance().all().values());
            GateQuery query = GateQuery.builder().context(FactorContext.about(store, ref)).build();
            for (HeldUnlockAsset held : all) {
                if (held != null && held.isEnabled() && StoreGates.passes(held.liveRequires(), query)) {
                    holding.add(held);
                }
            }
            Sets recipes = sets(all, holding, HeldUnlockAsset::recipes);
            if (!recipes.named().isEmpty()) {
                PlayerConfigData data = player.getPlayerConfigData();
                Set<String> known = new HashSet<>(data.getKnownRecipes());
                if (apply(known, recipes, spellings(all, HeldUnlockAsset::recipes))) {
                    data.setKnownRecipes(known);
                    CraftingPlugin.sendKnownRecipes(ref, store);
                }
            }
            Sets flairs = sets(all, holding, HeldUnlockAsset::flairs);
            if (!flairs.named().isEmpty()) {
                Plan plan = plan(FlairUnlocks.unlocked(store, ref), flairs);
                plan.gain().forEach(id -> FlairUnlocks.unlock(store, ref, playerRef, id));
                plan.lose().forEach(id -> FlairUnlocks.revoke(store, ref, playerRef, id));
            }
            Sets titles = sets(all, holding, HeldUnlockAsset::titles);
            if (!titles.named().isEmpty()) {
                Plan plan = plan(TitleUnlocks.unlocked(store, ref), titles);
                // A skeleton title (Abstract, a title family's Base) is never one to hold: it is never granted.
                plan.gain().stream().filter(id -> !skeletonTitle(id))
                        .forEach(id -> TitleUnlocks.unlock(store, ref, playerRef, id));
                plan.lose().forEach(id -> TitleUnlocks.revoke(store, ref, playerRef, id));
            }
        } catch (Throwable t) {
            SafeLog.warn("[held] a player's held unlocks could not be kept: " + t.getMessage());
        }
    }

    /** Is {@code titleId} a skeleton title ({@code Abstract}: a generator's Base, never on offer)? */
    private static boolean skeletonTitle(@Nonnull String titleId) {
        TitleAsset title = TitleConfig.getInstance().resolve(titleId);
        return title != null && title.isAbstract();
    }

    /** What every file names of one kind, and what the holding ones give, lower-cased. Pure. */
    @Nonnull
    static Sets sets(@Nonnull List<HeldUnlockAsset> all, @Nonnull List<HeldUnlockAsset> holding,
            @Nonnull Function<HeldUnlockAsset, List<String>> kind) {
        Set<String> named = new HashSet<>();
        Set<String> held = new HashSet<>();
        for (HeldUnlockAsset one : all) {
            if (one != null) {
                kind.apply(one).forEach(id -> named.add(id.toLowerCase(Locale.ROOT)));
            }
        }
        for (HeldUnlockAsset one : holding) {
            kind.apply(one).forEach(id -> held.add(id.toLowerCase(Locale.ROOT)));
        }
        return new Sets(named, held);
    }

    /** The ids to gain and to lose, in the files' spelling. */
    record Plan(@Nonnull List<String> gain, @Nonnull List<String> lose) {
    }

    /**
     * From what a player has now ({@code have}, any case) and {@code sets}, the ids to gain (held and not had) and to
     * lose (had, named and not held). Pure.
     */
    @Nonnull
    static Plan plan(@Nonnull List<String> have, @Nonnull Sets sets) {
        Set<String> had = new HashSet<>();
        List<String> lose = new ArrayList<>();
        for (String id : have) {
            if (id == null) {
                continue;
            }
            String folded = id.toLowerCase(Locale.ROOT);
            had.add(folded);
            if (sets.named().contains(folded) && !sets.held().contains(folded)) {
                lose.add(id);
            }
        }
        List<String> gain = new ArrayList<>();
        for (String id : sets.held()) {
            if (!had.contains(id)) {
                gain.add(id);
            }
        }
        return new Plan(gain, lose);
    }

    /**
     * Change {@code known} (item ids as the engine keeps them) so it holds every held recipe and none of the named ones
     * outside them, keeping the engine's own spelling of what stays and the files' spelling ({@code spelled}) of what
     * comes; answer whether it moved. Pure.
     */
    static boolean apply(@Nonnull Set<String> known, @Nonnull Sets sets, @Nonnull Map<String, String> spelled) {
        List<String> have = new ArrayList<>(known);
        Plan plan = plan(have, sets);
        plan.lose().forEach(known::remove);
        for (String id : plan.gain()) {
            known.add(spelled.getOrDefault(id, id));
        }
        return !plan.gain().isEmpty() || !plan.lose().isEmpty();
    }

    /** Each lower-cased id of one kind to the spelling its file wrote. Pure. */
    @Nonnull
    static Map<String, String> spellings(@Nonnull List<HeldUnlockAsset> all,
            @Nonnull Function<HeldUnlockAsset, List<String>> kind) {
        Map<String, String> out = new HashMap<>();
        for (HeldUnlockAsset one : all) {
            if (one != null) {
                kind.apply(one).forEach(id -> out.putIfAbsent(id.toLowerCase(Locale.ROOT), id));
            }
        }
        return out;
    }
}
