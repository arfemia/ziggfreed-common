package com.ziggfreed.common.spawn;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Set;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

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
 * <p>One definition of "where a role is found" folds every source: the two native ones above and any a module
 * registers ({@link #registerSource}; the calendar registers its event spawns, which the engine only learns of while
 * the event runs). Each source gives {@link Rule}s (environments and a weight per role), so a role's places read the
 * same whichever source named them, and {@link #origins} says which source and rule gave each one.
 *
 * <p>One reading per role, cached and rebuilt on the next read after any such asset loads or is removed
 * ({@link #install}): each rule lists environments and the roles that spawn in them with a weight (taken as the
 * share of its own rule, since the engine reads a weight relative to its file), and an environment id names its place
 * ({@link SpawnPlaceNames#chain}). A sentence takes the commonest places ({@link SpawnPlaceNames#CAP}), each shown by
 * its {@code found.place.<word>} lang key (the library ships the game's own places; a pack's lang file adds or
 * rewords one), joined by the {@code found.join.*} keys. A place with no key is left out; a creature with no spawn
 * data, or none of whose places has a key, reads the {@code found.none} line, so the sentence still reads right.
 *
 * <p>Thread: the stores' maps are plain hash maps behind read-only views whose writes happen under the store's lock
 * but whose reads take none, so a build copies a view and, if the copy throws, tries again; a build that began before
 * an invalidation never publishes ({@link ReadingCache}: the generation check and the publish share one lock), so a
 * stale reading is never kept. The finished reading is immutable and published through a volatile field, so any
 * thread (world, command, page) may ask.
 */
public final class SpawnPlaces {

    /** One spawn rule from any source: the environments it names and the weight of each role in it. */
    public record Rule(@Nonnull String source, @Nonnull String name, @Nonnull List<String> environments,
            @Nonnull Map<String, Double> weights, @Nullable String event) {
    }

    /** A place a module reads spawn rules from; {@link #rules} may throw when its store is not up yet (read again). */
    public interface Source {

        /** The source's name, shown by the admin reading. */
        @Nonnull
        String name();

        /** A copy of every rule the source holds now. */
        @Nonnull
        List<Rule> rules();
    }

    /** One reason a place is named for a role: the rule that said so and the role's share of that rule's weight. */
    public record Origin(@Nonnull String role, @Nonnull String place, @Nonnull String source, @Nonnull String rule,
            @Nullable String event, double share) {
    }

    /** One environment a role spawns in: the place words its id reads as, and where that came from. */
    private record Seen(@Nonnull List<String> chain, double share, @Nonnull String source, @Nonnull String rule,
            @Nullable String event) {
    }

    /** The no-place line's authored key (a pack's lang file may reword it). */
    private static final String NONE_KEY = "found.none";

    private static final ReadingCache<Map<String, List<Seen>>> CACHE = new ReadingCache<>();

    private static final List<Source> SOURCES = new CopyOnWriteArrayList<>();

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

    /**
     * Add a source of spawn rules (one of the same name is replaced). The module that registers it calls
     * {@link #invalidate} whenever its rules change.
     */
    public static void registerSource(@Nonnull Source source) {
        SOURCES.removeIf(old -> old.name().equals(source.name()));
        SOURCES.add(source);
        invalidate();
    }

    /** Drop the cached reading (a spawn asset changed). */
    public static void invalidate() {
        CACHE.invalidate();
    }

    /**
     * Why each place of {@code roles} is named: one entry per rule and environment, for the places a lang key names,
     * in the order of the roles asked. The one reading both {@link #places} and the admin verb are made from.
     */
    @Nonnull
    public static List<Origin> origins(@Nonnull List<String> roles) {
        // One entry per role, place and rule: several environments of one rule that read as one place add up.
        Map<String, Origin> out = new LinkedHashMap<>();
        Map<String, List<Seen>> all = snapshot();
        for (String role : roles) {
            for (Map.Entry<String, List<Seen>> named : matching(all, role)) {
                for (Seen seen : named.getValue()) {
                    for (String word : seen.chain()) {
                        if (ContentKeys.known(SpawnPlaceNames.PLACE_KEY + word)) {
                            out.merge(named.getKey() + '|' + word + '|' + seen.source() + '|' + seen.rule(),
                                    new Origin(named.getKey(), word, seen.source(), seen.rule(), seen.event(),
                                            seen.share()),
                                    (a, b) -> new Origin(a.role(), a.place(), a.source(), a.rule(), a.event(),
                                            a.share() + b.share()));
                            break;
                        }
                    }
                }
            }
        }
        return new ArrayList<>(out.values());
    }

    /**
     * The readings {@code role} names: that role, or, when it ends in {@code *}, every role that starts with what
     * comes before it ({@code Scarak*} is the whole Scarak family, as a bounty's {@code Scarak} target counts it).
     */
    @Nonnull
    private static List<Map.Entry<String, List<Seen>>> matching(@Nonnull Map<String, List<Seen>> all,
            @Nonnull String role) {
        String wanted = role.toLowerCase(Locale.ROOT);
        List<Map.Entry<String, List<Seen>>> out = new ArrayList<>();
        if (wanted.endsWith("*")) {
            String prefix = wanted.substring(0, wanted.length() - 1);
            all.entrySet().stream().filter(e -> e.getKey().startsWith(prefix))
                    .sorted(Map.Entry.comparingByKey()).forEach(out::add);
        } else if (all.containsKey(wanted)) {
            out.add(Map.entry(wanted, all.get(wanted)));
        }
        return out;
    }

    /**
     * The place keys ({@code plains}, {@code glacial}) of {@code roles}, commonest first, de-duplicated and capped, only
     * those a lang key names.
     */
    @Nonnull
    public static List<String> places(@Nonnull List<String> roles) {
        Map<String, Double> weight = new LinkedHashMap<>();
        for (Origin origin : origins(roles)) {
            weight.merge(origin.place(), origin.share(), Double::sum);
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
        RuntimeException last = null;
        for (int attempt = 0; attempt < 4; attempt++) {
            try {
                return CACHE.get(SpawnPlaces::build);
            } catch (RuntimeException copyRaced) {
                // A store was written mid-copy (or is not up yet): copy again.
                last = copyRaced;
            }
        }
        SafeLog.warn("[spawn] could not read the spawn assets: " + (last == null ? "" : last.getMessage()));
        return Map.of();
    }

    @Nonnull
    private static Map<String, List<Seen>> build() {
        List<Rule> rules = new ArrayList<>();
        readNative("world spawns", new ArrayList<NPCSpawn>(WorldNPCSpawn.getAssetMap().getAssetMap().values()), rules);
        readNative("beacon spawns", new ArrayList<NPCSpawn>(BeaconNPCSpawn.getAssetMap().getAssetMap().values()), rules);
        // A source's rule that the engine's own store already holds under its id (the calendar writes its rules there
        // while it runs) is the same rule: it counts once, as the engine's.
        Set<String> held = new HashSet<>();
        for (Rule rule : rules) {
            held.add(rule.name().toLowerCase(Locale.ROOT));
        }
        for (Source source : SOURCES) {
            for (Rule rule : source.rules()) {
                // Files naming one rule are one rule (the first read stands for them).
                if (held.add(rule.name().toLowerCase(Locale.ROOT))) {
                    rules.add(rule);
                }
            }
        }
        Map<String, List<Seen>> out = new HashMap<>();
        for (Rule rule : rules) {
            fold(rule, out);
        }
        Map<String, List<Seen>> frozen = new HashMap<>();
        out.forEach((role, seen) -> frozen.put(role, List.copyOf(seen)));
        return Map.copyOf(frozen);
    }

    private static void readNative(@Nonnull String source, @Nonnull Collection<NPCSpawn> spawns,
            @Nonnull List<Rule> into) {
        for (NPCSpawn spawn : spawns) {
            RoleSpawnParameters[] npcs = spawn.getNPCs();
            String[] environments = spawn.getEnvironments();
            if (npcs == null || environments == null) {
                continue;
            }
            Map<String, Double> weights = new LinkedHashMap<>();
            for (RoleSpawnParameters npc : npcs) {
                if (npc != null && npc.getId() != null) {
                    weights.merge(npc.getId(), (double) npc.getWeight(), Double::sum);
                }
            }
            into.add(new Rule(source, spawn.getId(), List.of(environments), weights, null));
        }
    }

    /** Each role's weight taken as its share of its own rule. */
    private static void fold(@Nonnull Rule rule, @Nonnull Map<String, List<Seen>> into) {
        double total = 0;
        for (double weight : rule.weights().values()) {
            total += weight;
        }
        if (total <= 0) {
            return;
        }
        for (Map.Entry<String, Double> npc : rule.weights().entrySet()) {
            List<Seen> list = into.computeIfAbsent(npc.getKey().toLowerCase(Locale.ROOT), k -> new ArrayList<>());
            for (String environment : rule.environments()) {
                List<String> chain = SpawnPlaceNames.chain(environment);
                if (!chain.isEmpty()) {
                    list.add(new Seen(chain, npc.getValue() / total, rule.source(), rule.name(), rule.event()));
                }
            }
        }
    }
}
