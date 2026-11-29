package com.ziggfreed.common.entity;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.builtin.deployables.component.DeployableComponent;
import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * Who owns a creature that acts for a player: the one record of a holder's live companions (a summon, a turret, a pet),
 * read by the library's {@code ZigSummonOut} condition and by any step that reaches "your creatures".
 *
 * <p>Two writers fill it. The engine's own deployables (a turret, a totem: anything carrying the native
 * {@link DeployableComponent}) are claimed under their owner by {@link Deployables}, a ref system the library
 * registers, as each enters the store and released as it leaves, so a mod's turret counts with no wiring. A mod's own
 * creature (a summon its ability spawns, a tamed animal another mod keeps) is claimed by that mod through
 * {@link #claim} as it enters the world and released through {@link #release} as it goes; a claim on a creature that
 * left without a release is dropped at the next read ({@link Ref#isValid}). Nothing is saved: a claim lasts while the
 * creature stands in a loaded world.
 *
 * <p>World-thread writes; reads from any thread see a consistent snapshot per owner (concurrent maps).
 */
public final class CreatureOwners {

    /** Owner to the creatures claimed under them. */
    private static final Map<UUID, Set<Ref<EntityStore>>> BY_OWNER = new ConcurrentHashMap<>();

    /** Creature to its owner, for a release that names only the creature. */
    private static final Map<Ref<EntityStore>, UUID> OWNER_OF = new ConcurrentHashMap<>();

    private CreatureOwners() {
    }

    /** Claim {@code creature} as {@code owner}'s, replacing any earlier owner. A null owner claims nothing. */
    public static void claim(@Nonnull Ref<EntityStore> creature, @Nullable UUID owner) {
        if (owner == null) {
            return;
        }
        UUID before = OWNER_OF.put(creature, owner);
        if (before != null && !before.equals(owner)) {
            drop(before, creature);
        }
        BY_OWNER.computeIfAbsent(owner, k -> ConcurrentHashMap.newKeySet()).add(creature);
    }

    /** Release {@code creature} from whoever owned it. Idempotent. */
    public static void release(@Nonnull Ref<EntityStore> creature) {
        UUID owner = OWNER_OF.remove(creature);
        if (owner != null) {
            drop(owner, creature);
        }
    }

    /** The owner {@code creature} is claimed under, or null when none is (or it left the world). */
    @Nullable
    public static UUID ownerOf(@Nullable Ref<EntityStore> creature) {
        if (creature == null) {
            return null;
        }
        UUID owner = OWNER_OF.get(creature);
        if (owner != null && !creature.isValid()) {
            release(creature);
            return null;
        }
        return owner;
    }

    /** The live creatures claimed under {@code owner}, in no order; empty for none. Drops any that left the world. */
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
                OWNER_OF.remove(ref);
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
        OWNER_OF.clear();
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
