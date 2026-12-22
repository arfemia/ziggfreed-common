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
import com.ziggfreed.common.util.Internal;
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
@Internal
public final class SpawnPlaces {

    /** One spawn rule from any source: the environments it names and the weight of each role in it. */
    public record Rule(@Nonnull String source, @Nonnull String name, @Nonnull List<String> environments,
            @Nonnull Map<String, Double> weights, @Nullable String event, @Nullable double[] hours) {

        /** A rule that states no hours (the whole day). */
        public Rule(@Nonnull String source, @Nonnull String name, @Nonnull List<String> environments,
                @Nonnull Map<String, Double> weights, @Nullable String event) {
            this(source, name, environments, weights, event, null);
        }
    }

    /** What a build reads: each role's places, and the time every rule naming it keeps it to. */
    private record Reading(@Nonnull Map<String, List<Seen>> places,
            @Nonnull Map<String, List<SpawnPlaceNames.Time>> times) {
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

    /**
     * One environment a role spawns in: the place words its id reads as, where that came from, its rule's hours, and
     * the zone tier its id names ({@link SpawnPlaceNames#zoneOf}, null for none).
     */
    private record Seen(@Nonnull List<String> chain, double share, @Nonnull String source, @Nonnull String rule,
            @Nullable String event, @Nonnull SpawnPlaceNames.Time time, @Nullable String zone) {
    }

    /** The no-place line's authored key (a pack's lang file may reword it). */
    private static final String NONE_KEY = "found.none";

    private static final ReadingCache<Reading> CACHE = new ReadingCache<>();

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
        Map<String, List<Seen>> all = snapshot().places();
        for (String role : roles) {
            for (Map.Entry<String, List<Seen>> named : matching(all, role)) {
                for (Seen seen : named.getValue()) {
                    String word = placeWord(seen);
                    if (word != null) {
                        out.merge(named.getKey() + '|' + word + '|' + seen.source() + '|' + seen.rule(),
                                new Origin(named.getKey(), word, seen.source(), seen.rule(), seen.event(),
                                        seen.share()),
                                (a, b) -> new Origin(a.role(), a.place(), a.source(), a.rule(), a.event(),
                                        a.share() + b.share()));
                    }
                }
            }
        }
        return new ArrayList<>(out.values());
    }

    /** The place an environment reads as: the first word of its chain a lang key names, or null for none. */
    @Nullable
    private static String placeWord(@Nonnull Seen seen) {
        for (String word : seen.chain()) {
            if (ContentKeys.known(SpawnPlaceNames.PLACE_KEY + word)) {
                return word;
            }
        }
        return null;
    }

    /**
     * The readings {@code role} names: that role, or, when it ends in {@code *}, every role that starts with what
     * comes before it ({@code Scarak*} is the whole Scarak family, as a bounty's {@code Scarak} target counts it).
     */
    @Nonnull
    private static <V> List<Map.Entry<String, V>> matching(@Nonnull Map<String, V> all, @Nonnull String role) {
        String wanted = role.toLowerCase(Locale.ROOT);
        List<Map.Entry<String, V>> out = new ArrayList<>();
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

    /**
     * When {@code roles} appear, read from the {@code DayTimeRange} of every spawn rule that names them (the world and
     * beacon spawns, and any source's rules): day or night only when every rule agrees, else {@code ANY}.
     */
    @Nonnull
    public static SpawnPlaceNames.Time time(@Nonnull List<String> roles) {
        Map<String, List<SpawnPlaceNames.Time>> all = snapshot().times();
        List<SpawnPlaceNames.Time> seen = new ArrayList<>();
        for (String role : roles) {
            for (Map.Entry<String, List<SpawnPlaceNames.Time>> named : matching(all, role)) {
                seen.addAll(named.getValue());
            }
        }
        return SpawnPlaceNames.agreed(seen);
    }

    /**
     * The sentence part for when {@code roles} appear, to follow a place: {@code ", by day"} or {@code ", at night"}
     * (the {@code found.when.*} keys), and an empty text when their rules span the whole day or disagree.
     */
    @Nonnull
    public static Message whenMessage(@Nonnull List<String> roles) {
        SpawnPlaceNames.Time time = time(roles);
        return time == SpawnPlaceNames.Time.ANY ? Message.raw("")
                : ContentKeys.tr(SpawnPlaceNames.WHEN_KEY + time.name().toLowerCase(Locale.ROOT));
    }

    /** The sentence part for {@code roles} ({@code "the plains and the glaciers"}), or the {@code found.none} line. */
    @Nonnull
    public static Message message(@Nonnull List<String> roles) {
        return join(places(roles));
    }

    /**
     * The places of {@code roles} a lang key names, commonest first, each with the hours every rule naming one of those
     * roles in that place agrees on ({@link SpawnPlaceNames#agreed}: day or night, else {@code ANY}), grouped by those
     * hours ({@link SpawnPlaceNames#byHours}), each group capped at {@link SpawnPlaceNames#CAP}. When every place keeps
     * the same hours this is one group holding exactly {@link #places}; when they split, a place kept to other hours is
     * never cut for a commoner one of the same hours (a creature's all-day tundra beside its night-only forests). A
     * place word whose zones keep different hours ({@link SpawnPlaceNames#splitByZone}: a night rule in one zone's
     * forests, an all-day rule in another's) is an entry a zone ({@code forests@zone3}, worded "the forests of the
     * Whisperfrost Frontiers" by {@code found.zoned} and the {@code found.zone} keys), each with its own hours and share.
     */
    @Nonnull
    public static List<SpawnPlaceNames.HoursGroup> hourGroups(@Nonnull List<String> roles) {
        // Each place word, to each zone tier it is seen in ("" for none), to the hours and the summed share there.
        Map<String, Map<String, List<SpawnPlaceNames.Time>>> times = new HashMap<>();
        Map<String, Map<String, Double>> shares = new HashMap<>();
        Map<String, List<Seen>> all = snapshot().places();
        for (String role : roles) {
            for (Map.Entry<String, List<Seen>> named : matching(all, role)) {
                for (Seen seen : named.getValue()) {
                    String word = placeWord(seen);
                    if (word != null) {
                        String zone = seen.zone() == null ? "" : seen.zone();
                        times.computeIfAbsent(word, k -> new HashMap<>())
                                .computeIfAbsent(zone, k -> new ArrayList<>()).add(seen.time());
                        shares.computeIfAbsent(word, k -> new HashMap<>()).merge(zone, seen.share(), Double::sum);
                    }
                }
            }
        }
        // A word whose zones keep different hours is said once a zone ("the forests of the Emerald Wilds"); any other
        // word stays whole with the hours all its rules agree on.
        Set<String> split = SpawnPlaceNames.splitByZone(times,
                zone -> ContentKeys.known(SpawnPlaceNames.ZONE_KEY + zone));
        Map<String, SpawnPlaceNames.Time> hours = new HashMap<>();
        Map<String, Double> weight = new LinkedHashMap<>();
        for (Map.Entry<String, Map<String, List<SpawnPlaceNames.Time>>> word : times.entrySet()) {
            Map<String, Double> byZone = shares.getOrDefault(word.getKey(), Map.of());
            if (split.contains(word.getKey())) {
                for (Map.Entry<String, List<SpawnPlaceNames.Time>> zone : word.getValue().entrySet()) {
                    String entry = SpawnPlaceNames.zoned(word.getKey(), zone.getKey());
                    hours.put(entry, SpawnPlaceNames.agreed(zone.getValue()));
                    weight.put(entry, byZone.getOrDefault(zone.getKey(), 0.0));
                }
            } else {
                List<SpawnPlaceNames.Time> every = new ArrayList<>();
                word.getValue().values().forEach(every::addAll);
                hours.put(word.getKey(), SpawnPlaceNames.agreed(every));
                double sum = 0.0;
                for (double share : byZone.values()) {
                    sum += share;
                }
                weight.put(word.getKey(), sum);
            }
        }
        List<SpawnPlaceNames.HoursGroup> groups =
                SpawnPlaceNames.byHours(SpawnPlaceNames.ranked(weight, Integer.MAX_VALUE), hours, SpawnPlaceNames.CAP);
        // Places that all keep the same hours read exactly as places() names them.
        return groups.size() <= 1 ? SpawnPlaceNames.byHours(places(roles), hours) : groups;
    }

    /**
     * Where {@code roles} are found, each place said with its own hours when their rules give the places different
     * hours (R1281: "the autumn woods and the plains at night, and in the forests at any hour", the
     * {@code found.hours.*} keys, a line reading it after "in"); when every place keeps the same hours, exactly
     * {@link #message}, and {@link #whenAfterPlaces} says the time. The place half of a line that names both.
     */
    @Nonnull
    public static Message messageWithHours(@Nonnull List<String> roles) {
        List<SpawnPlaceNames.HoursGroup> groups = hourGroups(roles);
        if (groups.size() <= 1) {
            return message(roles);
        }
        Message[] parts = new Message[Math.min(groups.size(), 3)];
        for (int i = 0; i < parts.length; i++) {
            SpawnPlaceNames.HoursGroup group = groups.get(i);
            parts[i] = ContentKeys.tr(SpawnPlaceNames.HOURS_KEY + group.time().name().toLowerCase(Locale.ROOT),
                    join(group.places()));
        }
        return ContentKeys.tr(SpawnPlaceNames.HOURS_KEY + (parts.length == 2 ? "two" : "three"), (Object[]) parts);
    }

    /**
     * The time half of a line that names both where and when {@code roles} appear ({@code "in {0}{1}"}): empty when
     * {@link #messageWithHours} already said each place with its own hours, else {@link #whenMessage}.
     */
    @Nonnull
    public static Message whenAfterPlaces(@Nonnull List<String> roles) {
        return hourGroups(roles).size() > 1 ? Message.raw("") : whenMessage(roles);
    }

    /** {@code places} joined by the {@code found.join.*} keys; none reads {@code found.none}. */
    @Nonnull
    static Message join(@Nonnull List<String> places) {
        if (places.isEmpty()) {
            return ContentKeys.tr(NONE_KEY);
        }
        Message[] named = new Message[places.size()];
        for (int i = 0; i < named.length; i++) {
            named[i] = placeMessage(places.get(i));
        }
        if (named.length == 1) {
            return named[0];
        }
        return ContentKeys.tr(named.length == 2 ? "found.join.two" : "found.join.three", (Object[]) named);
    }

    /**
     * One entry of a reading in words: a place word's {@code found.place} line, or, for a place said with its zone
     * ({@code forests@zone3}), {@code found.zoned} over that line and the zone's {@code found.zone} line ("the forests
     * of the Whisperfrost Frontiers").
     */
    @Nonnull
    private static Message placeMessage(@Nonnull String entry) {
        String zone = SpawnPlaceNames.zoneOfEntry(entry);
        Message place = ContentKeys.tr(SpawnPlaceNames.PLACE_KEY + SpawnPlaceNames.placeOf(entry));
        return zone == null ? place
                : ContentKeys.tr(SpawnPlaceNames.ZONED_KEY, place, ContentKeys.tr(SpawnPlaceNames.ZONE_KEY + zone));
    }

    @Nonnull
    private static Reading snapshot() {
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
        return new Reading(Map.of(), Map.of());
    }

    @Nonnull
    private static Reading build() {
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
        Map<String, List<SpawnPlaceNames.Time>> times = new HashMap<>();
        for (Rule rule : rules) {
            fold(rule, out, times);
        }
        Map<String, List<Seen>> frozen = new HashMap<>();
        out.forEach((role, seen) -> frozen.put(role, List.copyOf(seen)));
        Map<String, List<SpawnPlaceNames.Time>> frozenTimes = new HashMap<>();
        times.forEach((role, seen) -> frozenTimes.put(role, List.copyOf(seen)));
        return new Reading(Map.copyOf(frozen), Map.copyOf(frozenTimes));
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
            double[] range = spawn.getDayTimeRange();
            // The engine keeps the hours as a share of the day (a file's 6 to 18 is held as 0.25 to 0.75).
            double[] hours = range == null || range.length < 2 ? null
                    : new double[] { range[0] * NPCSpawn.HOURS_PER_DAY, range[1] * NPCSpawn.HOURS_PER_DAY };
            into.add(new Rule(source, spawn.getId(), List.of(environments), weights, null, hours));
        }
    }

    /** Each role's weight taken as its share of its own rule. */
    private static void fold(@Nonnull Rule rule, @Nonnull Map<String, List<Seen>> into,
            @Nonnull Map<String, List<SpawnPlaceNames.Time>> times) {
        double total = 0;
        for (double weight : rule.weights().values()) {
            total += weight;
        }
        if (total <= 0) {
            return;
        }
        SpawnPlaceNames.Time time = rule.hours() == null || rule.hours().length < 2 ? SpawnPlaceNames.Time.ANY
                : SpawnPlaceNames.classify(rule.hours()[0], rule.hours()[1]);
        for (Map.Entry<String, Double> npc : rule.weights().entrySet()) {
            times.computeIfAbsent(npc.getKey().toLowerCase(Locale.ROOT), k -> new ArrayList<>()).add(time);
            List<Seen> list = into.computeIfAbsent(npc.getKey().toLowerCase(Locale.ROOT), k -> new ArrayList<>());
            for (String environment : rule.environments()) {
                List<String> chain = SpawnPlaceNames.chain(environment);
                if (!chain.isEmpty()) {
                    list.add(new Seen(chain, npc.getValue() / total, rule.source(), rule.name(), rule.event(), time,
                            SpawnPlaceNames.zoneOf(environment)));
                }
            }
        }
    }
}
