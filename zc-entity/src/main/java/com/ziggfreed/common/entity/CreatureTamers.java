package com.ziggfreed.common.entity;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.event.events.ecs.UseEntityEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.ziggfreed.common.stats.condition.ZigFoeFamilyCondition;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The library's record of who tamed a game animal, the default answer of zc-core's {@code CreatureOwners} (asked after
 * every mod that keeps companions), so a server running the library alone knows whose tamed animals are whose. The
 * game tames an animal when a player uses it holding what it likes: the animal's role becomes a tamed one
 * ({@value #TAMED_GROUP}, the game's {@code Tamed_*} roles), the engine taking the animal out and putting it back with
 * its new role. So {@link Uses} notes each player's use of a creature (the engine's {@code UseEntityEvent}, kept
 * {@value #USE_WINDOW_MILLIS} ms, in memory), and {@link Tamed} stamps {@link ZigTamerComponent} with that player on a
 * creature put back in a tamed role with no tamer yet whom a player used within that time. A creature loaded from a
 * save keeps the tamer it was saved with; one tamed before the library ran, or with no use seen, has none, until a
 * player's care claims it (zc-track's {@code CareClaims}: the first feed, harvest or breeding of such an animal by a
 * player who may build where it stands writes that player here through {@link #record}, the one write taming makes).
 */
@Internal
public final class CreatureTamers {

    /** The NPC group of the game's tamed animals (its {@code Tamed_*} roles); a pack adds its own roles to it. */
    public static final String TAMED_GROUP = "Zig_Tamed";

    /** How long after a player's use a creature turning tame counts as tamed by them. */
    static final long USE_WINDOW_MILLIS = 5000L;

    /** One player's use of one creature: who, and when. */
    private record Use(@Nonnull UUID player, long atMillis) {
    }

    /** The latest use of each creature, by its entity id; transient and single-process by design. */
    private static final Map<UUID, Use> USES = new ConcurrentHashMap<>();

    private CreatureTamers() {
    }

    /** The default owner source: the tamer saved on the creature, or null. World thread; never throws. */
    @Nullable
    public static UUID tamerOf(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> creature) {
        ComponentType<EntityStore, ZigTamerComponent> type = ZigTamerComponent.TYPE;
        if (type == null || !creature.isValid()) {
            return null;
        }
        try {
            ZigTamerComponent record = accessor.getComponent(creature, type);
            return record == null ? null : record.tamer();
        } catch (Throwable t) {
            return null;
        }
    }

    /** Is {@code creature} in a tamed role ({@value #TAMED_GROUP})? World thread; never throws. */
    public static boolean inTamedRole(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> creature) {
        return ZigFoeFamilyCondition.inGroup(accessor, creature, TAMED_GROUP);
    }

    /**
     * Does {@code creature} carry a tamer record at all, readable or not? A record that cannot be read is still one, so
     * nothing writes over it. True when it cannot be told (no type registered, a read that throws), so a caller about to
     * write stays its hand. World thread; never throws.
     */
    public static boolean hasRecord(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> creature) {
        ComponentType<EntityStore, ZigTamerComponent> type = ZigTamerComponent.TYPE;
        if (type == null || !creature.isValid()) {
            return true;
        }
        try {
            return accessor.getComponent(creature, type) != null;
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * Write {@code tamer} as {@code creature}'s tamer at {@code atMillis}: the one write of the record, the one a taming
     * makes and the one a claim by care makes, so both read the same everywhere. Through {@code accessor}: a system's
     * command buffer inside a tick, the live store in a world task. False when no type is registered. World thread.
     */
    public static boolean record(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> creature,
            @Nonnull UUID tamer, long atMillis) {
        ComponentType<EntityStore, ZigTamerComponent> type = ZigTamerComponent.TYPE;
        if (type == null) {
            return false;
        }
        accessor.putComponent(creature, type, new ZigTamerComponent(tamer, atMillis));
        return true;
    }

    /** Whom a use of the creature {@code id} at {@code nowMillis} names as its tamer, or null. Pure over the notes. */
    @Nullable
    static UUID recentUser(@Nonnull UUID id, long nowMillis) {
        Use use = USES.get(id);
        if (use == null) {
            return null;
        }
        if (nowMillis - use.atMillis() > USE_WINDOW_MILLIS) {
            USES.remove(id, use);
            return null;
        }
        return use.player();
    }

    /** Note that {@code player} used the creature {@code id} at {@code nowMillis}, dropping notes past their time. */
    static void noteUse(@Nonnull UUID id, @Nonnull UUID player, long nowMillis) {
        if (USES.size() > 256) {
            USES.values().removeIf(use -> nowMillis - use.atMillis() > USE_WINDOW_MILLIS);
        }
        USES.put(id, new Use(player, nowMillis));
    }

    /** Forget every note (a test). */
    static void resetForTests() {
        USES.clear();
    }

    /** A player's use of a creature (the engine's own event, after the use ran): noted for {@link Tamed}. */
    public static final class Uses extends EntityEventSystem<EntityStore, UseEntityEvent.Post> {

        public Uses() {
            super(UseEntityEvent.Post.class);
        }

        @Nullable
        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull UseEntityEvent.Post event) {
            try {
                Ref<EntityStore> target = event.getTargetEntity();
                if (ZigTamerComponent.TYPE == null || target == null || !target.isValid()
                        || commandBuffer.getComponent(target, NPCComponent.getComponentType()) == null
                        || commandBuffer.getComponent(target, ZigTamerComponent.TYPE) != null) {
                    return;
                }
                PlayerRef player = commandBuffer.getComponent(chunk.getReferenceTo(index), PlayerRef.getComponentType());
                UUIDComponent id = commandBuffer.getComponent(target, UUIDComponent.getComponentType());
                if (player != null && id != null && id.getUuid() != null) {
                    noteUse(id.getUuid(), player.getUuid(), System.currentTimeMillis());
                }
            } catch (Throwable t) {
                SafeLog.fine("[creatures] noting a use of a creature failed: " + t.getMessage());
            }
        }
    }

    /**
     * A creature put back in a tamed role (the engine's role change re-adds it, as a load) with no tamer yet: the
     * player who used it within {@value #USE_WINDOW_MILLIS} ms is stamped as its tamer.
     */
    public static final class Tamed extends RefSystem<EntityStore> {

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return NPCComponent.getComponentType();
        }

        @Override
        public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            try {
                ComponentType<EntityStore, ZigTamerComponent> type = ZigTamerComponent.TYPE;
                if (type == null || USES.isEmpty() || commandBuffer.getComponent(ref, type) != null) {
                    return;
                }
                UUIDComponent id = commandBuffer.getComponent(ref, UUIDComponent.getComponentType());
                long now = System.currentTimeMillis();
                UUID tamer = id == null || id.getUuid() == null ? null : recentUser(id.getUuid(), now);
                if (tamer == null || !inTamedRole(commandBuffer, ref)) {
                    return;
                }
                USES.remove(id.getUuid());
                record(commandBuffer, ref, tamer, now);
            } catch (Throwable t) {
                SafeLog.fine("[creatures] recording a tamer failed: " + t.getMessage());
            }
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        }
    }
}
