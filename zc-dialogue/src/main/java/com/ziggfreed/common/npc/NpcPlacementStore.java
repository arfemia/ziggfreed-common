package com.ziggfreed.common.npc;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonObject;
import com.ziggfreed.common.util.RecordFile;
import com.ziggfreed.common.util.SafeLog;

/**
 * Generic file-backed idempotency marker for {@link NpcAutoSpawn}, the config-free,
 * role-keyed lift of kweebec's {@code KweebecGuidePlacementStore}. Where the kweebec
 * store keyed by world alone (one guide per world), this keys by {@code (world, roleKey)}
 * so one store can back several distinct auto-spawned NPCs (a guide AND a clash host) in
 * the same world without colliding. Two things are recorded:
 * <ul>
 *   <li><b>Once-per-(world, roleKey) marker</b> - which (world, roleKey) pairs already
 *       have an NPC, so a <b>server reboot</b> (or a second player joining) never spawns
 *       a duplicate. Spawned NPCs persist natively in the world's entity store, so without
 *       a <b>persisted</b> marker a fresh boot would place ANOTHER NPC beside the saved
 *       one, stacking up one per restart. An in-memory {@code Set} resets every boot and
 *       cannot prevent this.</li>
 *   <li><b>Per-(world, roleKey) NPC UUID</b> - recorded via the spawn callback so a
 *       consumer's debug reposition hatch can despawn the existing NPC (even one from a
 *       prior session) before placing a fresh one.</li>
 * </ul>
 *
 * <p>Persisted to {@code <placementStoreDir>/npc-placements.json}. One store instance per
 * directory (cached by absolute path), so distinct consumers passing distinct dirs each
 * get their own file and never clobber one another. The composite map key is
 * {@code "<world>\0<roleKey>"} (a NUL joiner that cannot appear in a world name or a
 * role key).
 *
 * <p>All mutators are safe to call from the world thread (the spawn path is world-thread
 * only); a change is one small JSON write through zc-core's {@code util/RecordFile} (the
 * engine's atomic write with a {@code .bak}, a {@code version} leaf), so a torn file reads
 * the copy before it rather than loading as no marker at all.
 */
final class NpcPlacementStore {

    /** Joiner for the composite (world, roleKey) key; NUL cannot appear in either part. */
    private static final char KEY_SEP = '\0';

    /** One store per placement dir (by absolute, normalized path), so distinct dirs stay isolated. */
    private static final Map<Path, NpcPlacementStore> INSTANCES = new ConcurrentHashMap<>();

    /**
     * The store for {@code placementStoreDir}, loaded once and cached. A null dir yields an
     * unbacked, in-memory-only store (markers do not survive a reboot); used as a degraded
     * fallback so a missing dir never throws into the caller.
     */
    @Nonnull
    public static NpcPlacementStore forDir(@Nullable Path placementStoreDir) {
        if (placementStoreDir == null) {
            // Unbacked, not cached: a null dir means "best-effort, in-memory only".
            return new NpcPlacementStore(null);
        }
        Path key = normalize(placementStoreDir);
        return INSTANCES.computeIfAbsent(key, NpcPlacementStore::createAndLoad);
    }

    @Nonnull
    private static Path normalize(@Nonnull Path dir) {
        try {
            return dir.toAbsolutePath().normalize();
        } catch (Exception e) {
            return dir;
        }
    }

    @Nonnull
    private static NpcPlacementStore createAndLoad(@Nonnull Path dir) {
        NpcPlacementStore store = new NpcPlacementStore(dir.resolve("npc-placements.json"));
        store.load();
        return store;
    }

    /** Gson root document; unknown keys ignored so future fields stay additive. */
    private static final class Doc {
        List<String> spawnedKeys;
        Map<String, String> uuidByKey;
    }

    @Nullable
    private final Path dataPath;
    private final java.util.Set<String> spawnedKeys = ConcurrentHashMap.newKeySet();
    private final Map<String, UUID> uuidByKey = new ConcurrentHashMap<>();
    private final RecordFile file = RecordFile.builder("NpcAutoSpawn", "the auto-spawn markers", new RecordFile.Body() {
                @Override
                @Nonnull
                public JsonObject write() {
                    Doc doc = new Doc();
                    doc.spawnedKeys = new ArrayList<>(new TreeSet<>(spawnedKeys));
                    doc.uuidByKey = new TreeMap<>();
                    for (Map.Entry<String, UUID> e : uuidByKey.entrySet()) {
                        doc.uuidByKey.put(e.getKey(), e.getValue().toString());
                    }
                    return RecordFile.gson().toJsonTree(doc).getAsJsonObject();
                }

                @Override
                public void read(@Nonnull JsonObject saved, int version) {
                    readDoc(RecordFile.gson().fromJson(saved, Doc.class));
                }

                @Override
                public void forget() {
                    spawnedKeys.clear();
                    uuidByKey.clear();
                }
            })
            .lostWrite("a restart may place a second auto-spawned NPC")
            .build();

    private NpcPlacementStore(@Nullable Path dataPath) {
        this.dataPath = dataPath;
    }

    @Nonnull
    private static String compositeKey(@Nonnull String world, @Nonnull String roleKey) {
        return world + KEY_SEP + roleKey;
    }

    private void load() {
        file.persistTo(dataPath, null);
        if (dataPath != null) {
            info("[NpcAutoSpawn] placements loaded: " + spawnedKeys.size() + " (world, role) marker(s)");
        }
    }

    private void readDoc(@Nullable Doc doc) {
        spawnedKeys.clear();
        uuidByKey.clear();
        if (doc == null) {
            return;
        }
        if (doc.spawnedKeys != null) {
            for (String key : doc.spawnedKeys) {
                if (key != null) {
                    spawnedKeys.add(key);
                }
            }
        }
        if (doc.uuidByKey != null) {
            for (Map.Entry<String, String> e : doc.uuidByKey.entrySet()) {
                if (e.getKey() == null || e.getValue() == null) {
                    continue;
                }
                try {
                    uuidByKey.put(e.getKey(), UUID.fromString(e.getValue()));
                } catch (IllegalArgumentException ignored) {
                    // skip a malformed UUID rather than failing the whole load
                }
            }
        }
    }

    private void save() {
        file.writeNow();
    }

    /** True when {@code (world, roleKey)} already has an NPC (this boot or a persisted prior one). */
    public boolean hasSpawned(@Nonnull String world, @Nonnull String roleKey) {
        return spawnedKeys.contains(compositeKey(world, roleKey));
    }

    /** Marks {@code (world, roleKey)} as having an NPC and persists (no-op if already marked). */
    public void markSpawned(@Nonnull String world, @Nonnull String roleKey) {
        if (spawnedKeys.add(compositeKey(world, roleKey))) {
            save();
        }
    }

    /** Records (and persists) the placed NPC's UUID for {@code (world, roleKey)} (used by a reposition hatch). */
    public void recordUuid(@Nonnull String world, @Nonnull String roleKey, @Nonnull UUID uuid) {
        uuidByKey.put(compositeKey(world, roleKey), uuid);
        save();
    }

    /** The recorded NPC UUID for {@code (world, roleKey)}, or null if none. */
    @Nullable
    public UUID getUuid(@Nonnull String world, @Nonnull String roleKey) {
        return uuidByKey.get(compositeKey(world, roleKey));
    }

    private static void info(@Nonnull String msg) {
        SafeLog.info(msg);
    }
}
