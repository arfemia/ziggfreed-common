package com.ziggfreed.common.spawn;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nonnull;

import com.hypixel.hytale.assetstore.event.LoadedAssetsEvent;
import com.hypixel.hytale.assetstore.event.RemovedAssetsEvent;
import com.hypixel.hytale.assetstore.map.IndexedLookupTableAssetMap;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.hypixel.hytale.server.spawning.assets.spawns.config.BeaconNPCSpawn;
import com.hypixel.hytale.server.spawning.assets.spawns.config.NPCSpawn;
import com.hypixel.hytale.server.spawning.assets.spawns.config.RoleSpawnParameters;
import com.hypixel.hytale.server.spawning.assets.spawns.config.WorldNPCSpawn;
import com.ziggfreed.common.i18n.ContentKeys;
import com.ziggfreed.common.util.SafeLog;

/**
 * Where a creature is found, read from the game's own spawn assets (world spawns, {@code NPC/Spawn/World/**}, and
 * beacon spawns, {@code NPC/Spawn/Beacons/**}, which is where cave and mineshaft creatures mostly live), so a quest
 * line that says where wolves live follows the spawn files and never types the place into a lang value.
 *
 * <p>One reading per role, cached and rebuilt on the next read after any such asset loads or is removed
 * ({@link #install}): each spawn asset lists environments and the roles that spawn in them with a weight (taken as the
 * share of its own file, since the engine reads a weight relative to its file), and an environment id names its place
 * ({@link SpawnPlaceNames#chain}). A sentence takes the commonest places ({@link SpawnPlaceNames#CAP}), each shown by
 * its {@code found.place.<word>} lang key (the library ships the game's own places; a pack's lang file adds or
 * rewords one), joined by the {@code found.join.*} keys. A place with no key is left out; a creature with no spawn
 * data, or none of whose places has a key, reads the {@code found.none} line, so the sentence still reads right.
 *
 * <p>Thread: the stores' maps are plain hash maps behind read-only views whose writes happen under the store's lock
 * but whose reads take none, so a build copies a view and, if the copy throws, tries again; a build that began before
 * an invalidation never publishes (a generation counter), so a stale reading is never kept. The finished reading is
 * immutable and published through a volatile field, so any thread (world, command, page) may ask.
 */
public final class SpawnPlaces {

    /** One environment a role spawns in: the place words its id reads as, and its share of that file's weight. */
    private record Seen(@Nonnull List<String> chain, double weight) {
    }

    /** The no-place line's authored key (a pack's lang file may reword it). */
    private static final String NONE_KEY = "found.none";

    private static final AtomicLong GENERATION = new AtomicLong();

    private static volatile Map<String, List<Seen>> reading;

    private SpawnPlaces() {
    }

    /** Wire the rebuild: any spawn asset load or removal drops the reading, rebuilt on the next ask. */
    public static void install(@Nonnull PluginBase plugin) {
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, WorldNPCSpawn.class,
                (LoadedAssetsEvent<String, WorldNPCSpawn, IndexedLookupTableAssetMap<String, WorldNPCSpawn>> event) ->
                        invalidate());
        plugin.getEventRegistry().register(RemovedAssetsEvent.class, WorldNPCSpawn.class,
                (RemovedAssetsEvent<String, WorldNPCSpawn, IndexedLookupTableAssetMap<String, WorldNPCSpawn>> event) ->
                        invalidate());
        plugin.getEventRegistry().register(LoadedAssetsEvent.class, BeaconNPCSpawn.class,
                (LoadedAssetsEvent<String, BeaconNPCSpawn, IndexedLookupTableAssetMap<String, BeaconNPCSpawn>> event) ->
                        invalidate());
        plugin.getEventRegistry().register(RemovedAssetsEvent.class, BeaconNPCSpawn.class,
                (RemovedAssetsEvent<String, BeaconNPCSpawn, IndexedLookupTableAssetMap<String, BeaconNPCSpawn>> event) ->
                        invalidate());
    }

    /** Drop the cached reading (a spawn asset changed). */
    public static void invalidate() {
        GENERATION.incrementAndGet();
        reading = null;
    }

    /**
     * The place keys ({@code plains}, {@code glacial}) of {@code roles}, commonest first, de-duplicated and capped, only
     * those a lang key names.
     */
    @Nonnull
    public static List<String> places(@Nonnull List<String> roles) {
        Map<String, Double> weight = new LinkedHashMap<>();
        Map<String, List<Seen>> all = snapshot();
        for (String role : roles) {
            for (Seen seen : all.getOrDefault(role.toLowerCase(Locale.ROOT), List.of())) {
                for (String word : seen.chain()) {
                    if (ContentKeys.known(SpawnPlaceNames.PLACE_KEY + word)) {
                        weight.merge(word, seen.weight(), Double::sum);
                        break;
                    }
                }
            }
        }
        return SpawnPlaceNames.ranked(weight, SpawnPlaceNames.CAP);
    }

    /** The sentence part for {@code roles} ({@code "the plains and the glaciers"}), or the {@code found.none} line. */
    @Nonnull
    public static Message message(@Nonnull List<String> roles) {
        return join(places(roles));
    }

    /** {@code places} joined by the {@code found.join.*} keys; none reads {@code found.none}. */
    @Nonnull
    static Message join(@Nonnull List<String> places) {
        if (places.isEmpty()) {
            return ContentKeys.tr(NONE_KEY);
        }
        Message[] named = new Message[places.size()];
        for (int i = 0; i < named.length; i++) {
            named[i] = ContentKeys.tr(SpawnPlaceNames.PLACE_KEY + places.get(i));
        }
        if (named.length == 1) {
            return named[0];
        }
        return ContentKeys.tr(named.length == 2 ? "found.join.two" : "found.join.three", (Object[]) named);
    }

    @Nonnull
    private static Map<String, List<Seen>> snapshot() {
        Map<String, List<Seen>> built = reading;
        if (built != null) {
            return built;
        }
        RuntimeException last = null;
        for (int attempt = 0; attempt < 4; attempt++) {
            long generation = GENERATION.get();
            try {
                built = build();
                if (generation == GENERATION.get()) {
                    reading = built;
                }
                return built;
            } catch (RuntimeException copyRaced) {
                // The store was written mid-copy (or is not up yet): copy again.
                last = copyRaced;
            }
        }
        SafeLog.warn("[spawn] could not read the spawn assets: " + (last == null ? "" : last.getMessage()));
        return Map.of();
    }

    @Nonnull
    private static Map<String, List<Seen>> build() {
        Map<String, List<Seen>> out = new HashMap<>();
        for (WorldNPCSpawn spawn : new ArrayList<>(WorldNPCSpawn.getAssetMap().getAssetMap().values())) {
            read(spawn, out);
        }
        for (BeaconNPCSpawn spawn : new ArrayList<>(BeaconNPCSpawn.getAssetMap().getAssetMap().values())) {
            read(spawn, out);
        }
        Map<String, List<Seen>> frozen = new HashMap<>();
        out.forEach((role, seen) -> frozen.put(role, List.copyOf(seen)));
        return Map.copyOf(frozen);
    }

    private static void read(@Nonnull NPCSpawn spawn, @Nonnull Map<String, List<Seen>> into) {
        RoleSpawnParameters[] npcs = spawn.getNPCs();
        String[] environments = spawn.getEnvironments();
        if (npcs == null || environments == null) {
            return;
        }
        double total = 0;
        for (RoleSpawnParameters npc : npcs) {
            total += npc == null ? 0 : npc.getWeight();
        }
        if (total <= 0) {
            return;
        }
        for (RoleSpawnParameters npc : npcs) {
            if (npc == null || npc.getId() == null) {
                continue;
            }
            List<Seen> list = into.computeIfAbsent(npc.getId().toLowerCase(Locale.ROOT), k -> new ArrayList<>());
            for (String environment : environments) {
                List<String> chain = SpawnPlaceNames.chain(environment);
                if (!chain.isEmpty()) {
                    list.add(new Seen(chain, npc.getWeight() / total));
                }
            }
        }
    }
}
