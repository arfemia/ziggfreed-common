package com.ziggfreed.common.entity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.builtin.deployables.component.DeployableComponent;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorContributions;
import com.ziggfreed.common.util.SafeLog;

/**
 * Who a creature acts for: the one player whose companion, pet or summon it is, the one answer every module asks (an
 * aura reaching a player's companions, a proc on a companion's hit, a hit about to land on one, an order to them, a
 * heal looking for them). The engine records no owner on a creature, so the answer comes from {@link Source}s: the
 * mods that keep companions each register one under their own id and {@code Order} (lower asked first, then by id), and
 * the library's own record of who tamed a game animal ({@link #installDefault}, filled by zc-entity's
 * {@code CreatureTamers}) is asked last, so a mod that keeps a creature's owner always wins over who tamed it first. The
 * first source that knows answers, so a creature has one owner or none, never two; an owner who is offline or in
 * another world still owns it ({@link #ownerOf}), but has no entity beside it ({@link #ownerIn}), so nothing they hold
 * reaches it until they come back.
 *
 * <p>Before every source the record of claims answers ({@link #claim}, {@link #release}, {@link #owned}): a creature a
 * mod spawned for a player (a summon its ability makes) is claimed by that mod as it enters the world and released as
 * it goes, and the engine's own deployables (a turret, a totem: anything carrying the native
 * {@link DeployableComponent}) are claimed under their owner by {@link Deployables}, a ref system the library
 * registers, so a mod's turret counts with no wiring. A claim on a creature that left without a release is dropped at
 * the next read ({@link Ref#isValid}); nothing is saved.
 *
 * <p>On a server running the library alone the default answers for every game animal a player tamed there; a creature
 * nobody answers for has no owner. A tamed animal still counts as tamed through zc-entity's {@code Zig_Tamed} NPC group
 * whatever answers here.
 *
 * <p>World thread: a source reads the creature's components through the caller's accessor and is cheap (a component
 * read or a map lookup), since an aura asks it of every creature in reach a few times a second. A source never throws
 * past the seam (a throw reads as no answer from it). The claims are concurrent maps: world-thread writes, a consistent
 * snapshot per owner from any thread.
 */
public final class CreatureOwners {

    /** One answer: the player {@code creature} acts for, or null when this source knows none. */
    @FunctionalInterface
    public interface Source {

        /** The owning player's id, or null. World thread; cheap. */
        @Nullable
        UUID ownerOf(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> creature);
    }

    /** One registered source: its id, its place in the asking order, and the source. */
    private record Registered(@Nonnull String id, int order, @Nonnull Source source) {
    }

    private static final Comparator<Registered> ASKING_ORDER = Comparator.comparingInt(Registered::order)
            .thenComparing(r -> r.id().toLowerCase(Locale.ROOT));

    /** The registered sources in asking order; replaced whole on a change, so a reader never sees half a list. */
    private static volatile List<Registered> sources = List.of();

    @Nullable
    private static volatile Source fallback;

    private static final AtomicBoolean FALLBACK_SAID = new AtomicBoolean();

    /** Owner to the creatures claimed under them. */
    private static final Map<UUID, Set<Ref<EntityStore>>> BY_OWNER = new ConcurrentHashMap<>();

    /** A claimed creature to its owner, for a release that names only the creature. */
    private static final Map<Ref<EntityStore>, UUID> CLAIMED = new ConcurrentHashMap<>();

    private CreatureOwners() {
    }

    /** Claim {@code creature} as {@code owner}'s, replacing any earlier claim. A null owner claims nothing. */
    public static void claim(@Nonnull Ref<EntityStore> creature, @Nullable UUID owner) {
        if (owner == null) {
            return;
        }
        UUID before = CLAIMED.put(creature, owner);
        if (before != null && !before.equals(owner)) {
            drop(before, creature);
        }
        BY_OWNER.computeIfAbsent(owner, k -> ConcurrentHashMap.newKeySet()).add(creature);
    }

    /** Release {@code creature}'s claim, whoever held it. Idempotent. */
    public static void release(@Nonnull Ref<EntityStore> creature) {
        UUID owner = CLAIMED.remove(creature);
        if (owner != null) {
            drop(owner, creature);
        }
    }

    /** The owner {@code creature} is claimed under, or null when none is (or it left the world). */
    @Nullable
    public static UUID claimedOwner(@Nullable Ref<EntityStore> creature) {
        if (creature == null) {
            return null;
        }
        UUID owner = CLAIMED.get(creature);
        if (owner != null && !creature.isValid()) {
            release(creature);
            return null;
        }
        return owner;
    }

    /**
     * The live creatures claimed under {@code owner} (a mod's summons, the engine's deployables), in no order; empty for
     * none. Drops any that left the world.
     */
    @Nonnull
    public static List<Ref<EntityStore>> owned(@Nullable UUID owner) {
        Set<Ref<EntityStore>> set = owner == null ? null : BY_OWNER.get(owner);
        if (set == null || set.isEmpty()) {
            return List.of();
        }
        List<Ref<EntityStore>> out = new ArrayList<>(set.size());
        Iterator<Ref<EntityStore>> it = set.iterator();
        while (it.hasNext()) {
            Ref<EntityStore> ref = it.next();
            if (ref.isValid()) {
                out.add(ref);
            } else {
                it.remove();
                CLAIMED.remove(ref);
            }
        }
        if (set.isEmpty()) {
            BY_OWNER.remove(owner, set);
        }
        return out;
    }

    /** Forget every claim (a test, a shutdown). */
    public static void clear() {
        BY_OWNER.clear();
        CLAIMED.clear();
    }

    private static void drop(@Nonnull UUID owner, @Nonnull Ref<EntityStore> creature) {
        Set<Ref<EntityStore>> set = BY_OWNER.get(owner);
        if (set != null) {
            set.remove(creature);
            if (set.isEmpty()) {
                BY_OWNER.remove(owner, set);
            }
        }
    }

    /**
     * Register (or replace) the source under {@code id}, a mod's own namespace, asked at {@code order} (lower first; a
     * mod that keeps companion records of its own registers at 0 or above).
     */
    public static synchronized void register(@Nonnull String id, int order, @Nonnull Source source) {
        List<Registered> next = new ArrayList<>();
        for (Registered one : sources) {
            if (!one.id().equalsIgnoreCase(id)) {
                next.add(one);
            }
        }
        next.add(new Registered(id, order, source));
        next.sort(ASKING_ORDER);
        sources = List.copyOf(next);
    }

    /** Take the source under {@code id} out (a mod shutting down). */
    public static synchronized void unregister(@Nonnull String id) {
        List<Registered> next = new ArrayList<>();
        for (Registered one : sources) {
            if (!one.id().equalsIgnoreCase(id)) {
                next.add(one);
            }
        }
        sources = List.copyOf(next);
    }

    /** Install the library's own answer, asked after every registered source (zc-entity's record of tamers). */
    public static void installDefault(@Nonnull Source source) {
        fallback = source;
    }

    /**
     * The player {@code creature} acts for, or null: none for a player, for a creature no claim and no source knows,
     * and when it cannot be read. A claim answers first, then the sources in asking order, then the default. World
     * thread; never throws.
     */
    @Nullable
    public static UUID ownerOf(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> creature) {
        if (creature == null || !creature.isValid()) {
            return null;
        }
        UUID claimed = claimedOwner(creature);
        if (claimed != null) {
            return claimed;
        }
        try {
            if (accessor.getComponent(creature, PlayerRef.getComponentType()) != null) {
                return null;
            }
        } catch (Throwable t) {
            return null;
        }
        for (Registered one : sources) {
            UUID owner = ask(one.source(), accessor, creature);
            if (owner != null) {
                return owner;
            }
        }
        Source library = fallback;
        if (library == null) {
            if (FALLBACK_SAID.compareAndSet(false, true)) {
                SafeLog.info("[creatures] the library's record of tamers is not installed, so only a mod that keeps "
                        + "companions names a creature's owner");
            }
            return null;
        }
        return ask(library, accessor, creature);
    }

    @Nullable
    private static UUID ask(@Nonnull Source source, @Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> creature) {
        try {
            return source.ownerOf(accessor, creature);
        } catch (Throwable t) {
            SafeLog.fine("[creatures] a creature-owner source failed: " + t.getMessage());
            return null;
        }
    }

    /** Does {@code creature} act for some player? World thread; never throws. */
    public static boolean isOwned(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> creature) {
        return ownerOf(accessor, creature) != null;
    }

    /**
     * Does {@code creature} act for the player at {@code player}? False for the player themself and when either cannot
     * be read. World thread; never throws.
     */
    public static boolean ownedBy(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> creature, @Nonnull Ref<EntityStore> player) {
        UUID owner = ownerOf(accessor, creature);
        if (owner == null || !player.isValid()) {
            return false;
        }
        try {
            PlayerRef ref = PlayerAccess.playerRef(accessor, player);
            return ref != null && owner.equals(ref.getUuid());
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * The owning player's entity in {@code creature}'s own world, or null when it has none, or its owner is offline or
     * stands in another world. World thread; never throws.
     */
    @Nullable
    public static Ref<EntityStore> ownerIn(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> creature) {
        UUID owner = ownerOf(accessor, creature);
        if (owner == null || creature == null) {
            return null;
        }
        try {
            PlayerRef player = Universe.get().getPlayer(owner);
            Ref<EntityStore> ref = player == null ? null : player.getReference();
            return ref != null && ref.isValid() && ref.getStore() == creature.getStore() ? ref : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * {@code ziggfreedcommon:target_owned}: 1 while the context's target is a creature acting for the subject (their
     * companion, summon or an animal they tamed, {@link #ownedBy}), else 0; unanswerable with no live subject. A gate
     * asked about a creature reads it (a sense showing only the holder's own animals).
     */
    public static final String TARGET_OWNED = "ziggfreedcommon:target_owned";

    /** Claim {@value #TARGET_OWNED} process-wide. Once, from setup. */
    public static void contributeFactor() {
        FactorContributions.register(TARGET_OWNED, "ziggfreedcommon", CreatureOwners::targetOwned);
    }

    @Nullable
    static Double targetOwned(@Nonnull FactorContext ctx) {
        Store<EntityStore> store = ctx.store();
        Ref<EntityStore> subject = ctx.subject();
        if (store == null || subject == null || !subject.isValid()) {
            return null;
        }
        Ref<EntityStore> target = ctx.target();
        return target != null && ownedBy(store, target, subject) ? 1.0 : 0.0;
    }

    /** The registered source ids in asking order, for an admin line or a test. */
    @Nonnull
    public static List<String> sourceIds() {
        List<String> out = new ArrayList<>();
        for (Registered one : sources) {
            out.add(one.id());
        }
        return out;
    }

    /** Clear every source, the default and every claim (a test). */
    static synchronized void resetForTests() {
        sources = List.of();
        fallback = null;
        FALLBACK_SAID.set(false);
        clear();
    }

    /**
     * Claims every engine deployable under its owner as it enters the store and releases it as it leaves, so a turret
     * or a totem counts as its owner's creature with no wiring from the mod that deployed it.
     */
    public static final class Deployables extends RefSystem<EntityStore> {

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return DeployableComponent.getComponentType();
        }

        @Override
        public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            try {
                DeployableComponent deployable = store.getComponent(ref, DeployableComponent.getComponentType());
                if (deployable != null) {
                    claim(ref, deployable.getOwnerUUID());
                }
            } catch (Throwable ignored) {
                // A deployable whose owner cannot be read is nobody's creature.
            }
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            release(ref);
        }
    }
}
