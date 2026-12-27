package com.ziggfreed.common.health;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.Gson;
import com.google.gson.JsonObject;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.RecordFile;
import com.ziggfreed.common.util.SafeLog;

/**
 * A durable per-player record of how full a player's stats stood before a minigame borrowed them, each as a share
 * of its own maximum: the companion of {@code inventory.InventorySnapshotStore}. Taking a player's gear away lowers
 * their maxima and the engine cuts the values down to fit; giving the gear back raises only the maxima. So a mode
 * {@link #capture}s before it takes anything, and {@link #restoreAndClear}s once the player is home and their gear
 * is back on.
 *
 * <p>The maxima follow the gear on the entity's NEXT stat pass, so restore in a later world task than the one that
 * gave the gear back, never in the same one.
 *
 * <p>What is kept is every stat that starts full or draws its room from gear and is not empty: one whose asset's
 * initial value is not under its own maximum (health, mana, stamina, oxygen, ammunition and any a mod adds in that
 * shape). A counter that starts at nothing and fills through play is left alone. Restoring only ever raises.
 *
 * <p>The record is written to disk before {@link #capture} returns and dropped only once it was applied, so a crash,
 * a disconnect or a restart in between leaves it for the player's next arrival. Thread-safe over its own memory;
 * {@link #capture} and {@link #restoreAndClear} read the entity, so they run on its world thread.
 */
public final class StatShareStore {

    private final String fileName;
    private final Gson gson = new Gson();
    private final ConcurrentHashMap<UUID, Map<String, Float>> shares = new ConcurrentHashMap<>();
    private final RecordFile file;

    /** The file's leaves; the record file adds its {@code version}. */
    private static final class Dto {
        /** Player id, then stat id, then the share of its maximum it stood at. */
        Map<String, Map<String, Float>> players;
    }

    public StatShareStore(@Nonnull String name) {
        this.fileName = name.endsWith(".json") ? name : name + ".json";
        this.file = RecordFile.builder("health", "the saved stat shares in " + fileName, new RecordFile.Body() {
                    @Override
                    @Nonnull
                    public JsonObject write() {
                        return writeDoc();
                    }

                    @Override
                    public void read(@Nonnull JsonObject doc, int version) {
                        readDoc(doc);
                    }

                    @Override
                    public void forget() {
                        shares.clear();
                    }
                })
                .lostWrite("a crash may lose how full a player's stats stood")
                .build();
    }

    /** Resolve the file under {@code dataDir} and load any record left over from a crash or restart. */
    public void init(@Nullable Path dataDir) {
        if (dataDir != null) {
            file.persistTo(dataDir.resolve(fileName), null);
        }
    }

    /** Whether a record is held for {@code uuid}. */
    public boolean has(@Nonnull UUID uuid) {
        return shares.containsKey(uuid);
    }

    /**
     * Record how full {@code uuid}'s stats stand, on disk before this returns. A record already held is kept: it was
     * never given back, so what the player shows now is what an earlier mode left them. World thread only.
     */
    public void capture(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull UUID uuid) {
        if (shares.containsKey(uuid)) {
            return;
        }
        Map<String, Float> taken = new LinkedHashMap<>();
        EntityStatMap stats = store.getComponent(ref, EntityStatMap.getComponentType());
        if (stats != null) {
            for (int i = 0; i < stats.size(); i++) {
                EntityStatValue value = stats.get(i);
                EntityStatType type = EntityStatType.getAssetMap().getAsset(i);
                if (value == null || type == null || type.getInitialValue() < type.getMax()) {
                    continue;
                }
                float share = shareOf(value.get(), value.getMax());
                if (share > 0f) {
                    taken.put(type.getId(), share);
                }
            }
        }
        if (!taken.isEmpty()) {
            shares.put(uuid, taken);
            file.writeNow();
        }
    }

    /**
     * Raise each recorded stat to its share of the maximum it has now, then drop the record. A stat already above
     * that keeps its value, and one no installed mod defines any more is passed over. World thread only, in a later
     * task than the one that gave the gear back.
     *
     * @return true if a record was held and applied; false with none held, or no stats on the entity to raise yet
     */
    public boolean restoreAndClear(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
                                   @Nonnull UUID uuid) {
        Map<String, Float> held = shares.get(uuid);
        if (held == null) {
            return false;
        }
        EntityStatMap stats = store.getComponent(ref, EntityStatMap.getComponentType());
        if (stats == null) {
            return false;
        }
        for (Map.Entry<String, Float> entry : held.entrySet()) {
            try {
                int index = EntityStatType.getAssetMap().getIndex(entry.getKey());
                EntityStatValue value = index < 0 ? null : stats.get(index);
                if (value == null) {
                    continue;
                }
                float raised = raisedTo(value.get(), value.getMax(), entry.getValue());
                if (raised > value.get()) {
                    stats.maxStatValue(index, raised);
                }
            } catch (Throwable t) {
                SafeLog.warn("[health] could not give " + entry.getKey() + " back to " + uuid + ": " + t.getMessage());
            }
        }
        forget(uuid);
        return true;
    }

    /** Drop {@code uuid}'s record unapplied (they died at home first, so the respawn fills them). */
    public void forget(@Nonnull UUID uuid) {
        if (shares.remove(uuid) != null) {
            file.writeNow();
        }
    }

    /** How full {@code value} stands against {@code max}, 0 to 1; 0 for an empty stat or one with no room. */
    static float shareOf(float value, float max) {
        return value > 0f && max > 0f ? Math.min(1f, value / max) : 0f;
    }

    /** What a stat at {@code value} of {@code max} stands at once raised to {@code share} of it: never lower than now. */
    static float raisedTo(float value, float max, @Nullable Float share) {
        if (share == null || !(share > 0f) || !(max > 0f)) {
            return value;
        }
        return Math.max(value, Math.min(1f, share) * max);
    }

    private void readDoc(@Nonnull JsonObject doc) {
        Dto dto = gson.fromJson(doc, Dto.class);
        shares.clear();
        if (dto == null || dto.players == null) {
            return;
        }
        for (Map.Entry<String, Map<String, Float>> e : dto.players.entrySet()) {
            if (e.getValue() == null || e.getValue().isEmpty()) {
                continue;
            }
            try {
                shares.put(UUID.fromString(e.getKey()), new LinkedHashMap<>(e.getValue()));
            } catch (IllegalArgumentException ignored) {
                // skip a malformed uuid key
            }
        }
    }

    @Nonnull
    private JsonObject writeDoc() {
        Dto dto = new Dto();
        dto.players = new HashMap<>();
        for (Map.Entry<UUID, Map<String, Float>> e : shares.entrySet()) {
            dto.players.put(e.getKey().toString(), e.getValue());
        }
        return gson.toJsonTree(dto).getAsJsonObject();
    }
}
