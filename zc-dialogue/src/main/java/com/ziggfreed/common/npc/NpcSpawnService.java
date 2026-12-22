package com.ziggfreed.common.npc;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3dc;

import com.hypixel.hytale.component.Holder;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.function.consumer.TriConsumer;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.NPCPlugin;
import com.hypixel.hytale.server.npc.components.NPCComponent;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.Facing;
import com.ziggfreed.common.world.TickingSections;

/**
 * The generic "spawn an NPC role at a position" primitive, lifted config-free from
 * the MMO Skill Tree mod's {@code MmoNpcSpawnService.spawnRole}. {@link #spawnRole}
 * resolves a registered NPC role by name and places it; {@link #resolveSpawnPosition}
 * resolves a world spawn point (falling back to a player's position); {@link #despawn}
 * removes a spawned NPC by UUID.
 *
 * <p>Nothing mod-specific lives here: a consumer (a minigame guide, a hub NPC, a
 * quest giver) supplies the role id + position and, optionally, a {@code postSpawn}
 * callback to record the spawned entity (the MMO records placements; a per-round
 * minigame NPC is fire-and-forget). The NPC's appearance, stationary behavior, and
 * its press-F interaction all live in the role asset; this service only places it.
 *
 * <p><b>Only into a ticking section.</b> Since Update 7 an NPC added into a chunk section that is not
 * ticking is parked on the spot: the engine answers null, the post-spawn never runs, and the NPC comes
 * back on its own once a player walks near, beside any retry (zc-world's {@code TickingSections}). So
 * {@link #spawnRole} wakes a section in memory first and refuses one that is not, never parking an NPC;
 * a caller placing somewhere no player is goes through {@code TickingSections.whenTicking} first.
 *
 * <p><b>World-thread only</b> (inside {@code world.execute(...)}):
 * {@code spawnEntity}/{@code removeEntity} are valid only outside the ECS processing
 * window, which is exactly what the world task queue provides. Every method is
 * try-guarded so a throw never breaks player-ready / chunk load.
 */
@Internal
public final class NpcSpawnService {

    private NpcSpawnService() {
    }

    /**
     * Places {@code role} at {@code position} facing {@code yaw} (a fire-and-forget
     * spawn with no post-spawn recorder). Returns false (logged) when the role is not
     * registered or the spawn fails.
     */
    public static boolean spawnRole(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull String role,
            @Nonnull Vector3dc position, float yaw) {
        return spawnRole(world, store, role, position, yaw, null);
    }

    /**
     * Places {@code role} at {@code position} facing {@code yaw} (DEGREES, as authored), invoking
     * {@code postSpawn} on the world thread with the spawned entity (e.g. to read its
     * {@link UUIDComponent} and record the placement). Returns false (logged) when the
     * role is not registered or the spawn fails.
     *
     * @param postSpawn invoked once with {@code (npcEntity, npcRef, store)} after the
     *                  entity is created, or {@code null} for a fire-and-forget spawn
     */
    public static boolean spawnRole(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull String role,
            @Nonnull Vector3dc position, float yaw,
            @Nullable TriConsumer<NPCComponent, Ref<EntityStore>, Store<EntityStore>> postSpawn) {
        return spawnRole(world, store, role, position, yaw, null, postSpawn);
    }

    /**
     * Places {@code role} at {@code position} facing {@code yaw} (DEGREES, as authored), with BOTH engine spawn hooks
     * exposed: {@code preAdd} runs against the pre-commit {@link Holder} (before the entity enters
     * the store, so an identity component can be attached with no live-ref race) and
     * {@code postSpawn} runs against the committed ref (so the entity's own uuid can be read).
     *
     * <p>The 6-argument overload above is this one with a null {@code preAdd}, so a caller that
     * only records the spawned uuid is unchanged.
     *
     * @param preAdd    invoked with {@code (npcEntity, holder, store)} before the entity is added,
     *                  or {@code null}
     * @param postSpawn invoked with {@code (npcEntity, npcRef, store)} after the entity is created,
     *                  or {@code null} for a fire-and-forget spawn
     */
    public static boolean spawnRole(@Nonnull World world, @Nonnull Store<EntityStore> store, @Nonnull String role,
            @Nonnull Vector3dc position, float yaw,
            @Nullable TriConsumer<NPCComponent, Holder<EntityStore>, Store<EntityStore>> preAdd,
            @Nullable TriConsumer<NPCComponent, Ref<EntityStore>, Store<EntityStore>> postSpawn) {
        if (role.isBlank()) {
            return false;
        }
        NPCPlugin npc = NPCPlugin.get();
        if (npc == null || !npc.hasRoleName(role)) {
            warn("[NpcSpawn] NPC role '" + role + "' not registered - skipping spawn");
            return false;
        }
        int idx = npc.getIndex(role);
        if (idx < 0) {
            return false;
        }

        if (!TickingSections.ensureTicking(world, position.x(), position.y(), position.z())) {
            warn("[NpcSpawn] not spawning role '" + role + "' at (" + Math.round(position.x()) + ","
                    + Math.round(position.y()) + "," + Math.round(position.z()) + "): its chunk section is not"
                    + " loaded, and an NPC added into a section that is not ticking is parked (place it through"
                    + " TickingSections.whenTicking)");
            return false;
        }

        Rotation3f rotation = spawnRotation(yaw);
        try {
            var result = npc.spawnEntity(store, idx, position, rotation, null, preAdd, postSpawn);
            if (result == null) {
                warn("[NpcSpawn] spawnEntity returned null for role " + role);
                return false;
            }
            return true;
        } catch (Exception e) {
            warn("[NpcSpawn] failed to spawn role '" + role + "': " + e.getMessage());
            return false;
        }
    }

    /**
     * Pure: an authored facing in DEGREES (a placement's or anchor's {@code Yaw}) as the radians the
     * engine reads a {@link Rotation3f} in. The engine's own {@code SpawnNpcEffect} converts the same way.
     */
    public static float yawRadians(float degrees) {
        return Facing.yawRadians(degrees);
    }

    /** Pure: the spawn rotation for an authored yaw in degrees (pitch and roll 0). */
    @Nonnull
    public static Rotation3f spawnRotation(float yawDegrees) {
        return Facing.rotation(yawDegrees);
    }

    /**
     * The world spawn point (the caller applies any offset) when the world's spawn provider has it at
     * hand, else {@code playerRef}'s current position. Fully generic. World-thread only.
     *
     * <p>It never waits: since Update 7 a spawn point can be a column load away (a provider fitting its
     * point to the ground loads the spawn column first), and this answers now, on the world thread, so
     * a point still loading reads as none and the player's position answers. A caller that must have
     * the spawn point itself asks {@link SpawnPoints#ask} and continues with
     * {@link SpawnPoints#whenLanded}.
     */
    @Nullable
    public static Vector3dc resolveSpawnPosition(@Nonnull World world, @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> playerRef) {
        try {
            var provider = world.getWorldConfig().getSpawnProvider();
            if (provider != null) {
                UUIDComponent uc = store.getComponent(playerRef, UUIDComponent.getComponentType());
                UUID uuid = uc != null ? uc.getUuid() : UUID.randomUUID();
                Vector3dc point = SpawnPoints.now(SpawnPoints.ask(provider, world, uuid));
                if (point != null) {
                    return point;
                }
            }
        } catch (Throwable t) {
            fine("[NpcSpawn] spawn provider failed, falling back to player position: " + t.getMessage());
        }
        try {
            TransformComponent tc = store.getComponent(playerRef, TransformComponent.getComponentType());
            if (tc != null) {
                return tc.getPosition();
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    /** Despawns the entity with {@code uuid} if it's resident. World thread only. */
    public static boolean despawn(@Nonnull Store<EntityStore> store, @Nonnull UUID uuid) {
        try {
            EntityStore es = store.getExternalData();
            Ref<EntityStore> ref = es.getRefFromUUID(uuid);
            if (ref == null || !ref.isValid()) {
                return false;
            }
            store.removeEntity(ref, RemoveReason.REMOVE);
            return true;
        } catch (Exception e) {
            warn("[NpcSpawn] despawn failed: " + e.getMessage());
            return false;
        }
    }

    private static void warn(@Nonnull String msg) {
        SafeLog.warn(msg);
    }

    private static void fine(@Nonnull String msg) {
        SafeLog.fine(msg);
    }
}
