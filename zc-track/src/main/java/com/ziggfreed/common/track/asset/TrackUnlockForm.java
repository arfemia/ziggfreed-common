package com.ziggfreed.common.track.asset;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonArray;
import org.bson.BsonBoolean;
import org.bson.BsonDocument;
import org.bson.BsonDouble;
import org.bson.BsonInt32;
import org.bson.BsonInt64;
import org.bson.BsonString;
import org.bson.BsonValue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.hypixel.hytale.codec.ExtraInfo;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.util.JsonOverrideWriter;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The binding of the tracks' owner file ({@code mods/ziggfreedcommon/tracks.json}, edited one track at a time by the
 * Respec Prices form and the Unlock Levels form, {@code OwnerForms/Track_Unlocks.json}).
 *
 * <p>A track's unlock rows sit in its {@code Unlocks} list, which a form's dotted paths cannot reach, and an owner
 * entry's rows merge by key over the packs' ({@code TrackAsset.Unlock#over}). So the binding lifts the rows to two lists
 * of words and writes back only what an owner changed:
 * <ul>
 *   <li>{@link #UNLOCK_LIST}, a word a row: its key, {@code =}, then the levels it pays at, split by spaces, with
 *       {@code every N} for a row paying at every multiple of N ({@code level_500=500}, {@code points=every 15},
 *       {@code at_2=2 5 every 4});</li>
 *   <li>{@link #COMMAND_LIST}, a word a command one of the rows pays: the row's key, {@code =}, then the command line
 *       ({@code level_500=/say {player} reached level 500}). The form shows and saves it for a server
 *       operator alone (its field's own {@code Requires}, as every command on an owner screen, R1188), so a permission
 *       to change settings is never a way to write a console command.</li>
 * </ul>
 * Both are lifted in each track as it reads now ({@code Entries.resolved}, so {@code Having: UnlockList} lists the
 * tracks with rows), in the value without the owner's word ({@link #below}) and in the owner's file as the form reads it
 * ({@link #view}). Their writers ({@link #levelsWritten}, {@link #commandsWritten}) change the owner's own rows and
 * nothing else: a row whose levels a word changes is written as its key (its {@code Id}, so its record stands) and the
 * levels; a row a word puts back to the levels under the owner's word loses the owner's levels; a row whose commands
 * change is written with every reward it pays now, its commands replaced; a row no word changes, and every leaf the
 * owner wrote by hand, stays as it is; a row left with nothing but its key leaves the file. So an update to a track's
 * rewards still reaches every row the owner never touched.
 *
 * <p>A track another track names as its {@code Parent} reads as {@link #PARENT_NAME_KEY} in the list ({@link #UNLOCK_NAME}):
 * a change to its rows reaches every track under it at once (the parent refold, {@link TrackConfig#refoldBelowOwner}),
 * while a row a track under it writes for itself still wins there.
 */
public final class TrackUnlockForm {

    /** A track's unlock rows as one list of words, as the form names them. */
    public static final String UNLOCK_LIST = "UnlockList";

    /** The commands a track's rows pay, as one list of words, as the form names them. */
    public static final String COMMAND_LIST = "CommandList";

    /** The key a track's entry is named by on the form: its title, or {@link #PARENT_NAME_KEY} for a parent. */
    public static final String UNLOCK_NAME = "UnlockName";

    /** What a track other tracks take their rows from is called on the form. */
    public static final String PARENT_NAME_KEY = "ziggfreedcommon.track.form.unlocks.parent";

    /** The word before a row's Every step. */
    static final String EVERY = "every";

    private static final String UNLOCKS = "Unlocks";
    private static final String ID = "Id";
    private static final String AT = "At";
    private static final String EVERY_KEY = "Every";
    private static final String REWARDS = "Rewards";
    private static final String KIND = "Kind";
    private static final String PARAMS = "Params";
    private static final String COMMAND_KIND = "Command";
    private static final String COMMAND_PARAM = "Command";

    /**
     * The groups of a track's owner entry a form's Reset can leave empty, deepest first, taken out after each write
     * (a bare {@code Gain.Rested} switches a rested pool on with its defaults).
     */
    static final List<String> EMPTY_GROUPS = List.of("Respec.Cost.Currencies", "Respec.Cost", "Respec", "Points",
            "Gain.Rested", "Gain");

    /**
     * The groups of {@code groups} this write's leaves ({@code written}, dotted paths) sit in or under: only those are
     * pruned, so a group an owner wrote empty by hand is left alone by a save that never touched it.
     */
    @Nonnull
    static List<String> touched(@Nonnull List<String> groups, @Nonnull java.util.Collection<String> written) {
        List<String> out = new ArrayList<>();
        for (String group : groups) {
            for (String leaf : written) {
                if (leaf.equals(group) || leaf.startsWith(group + ".")) {
                    out.add(group);
                    break;
                }
            }
        }
        return out;
    }

    private TrackUnlockForm() {
    }

    /**
     * The binding of {@code tracks.json}, edited one track at a time: the keyed store's binding with {@code lifts} over
     * it ({@link OwnerFileBinding#keyedStore}: a swap price's currencies, a build's slot rows), and the unlock rows'
     * lists of words on top. Every other path reads and writes through the lifted binding.
     */
    @Nonnull
    public static OwnerFileBinding binding(@Nonnull List<OwnerLift> lifts) {
        TrackConfig config = TrackConfig.getInstance();
        OwnerFileBinding.Entries store = OwnerFileBinding.entriesOf(config, TrackAsset.CODEC);
        OwnerFileBinding lifted = OwnerFileBinding.keyedStore(TrackOwnerLayers.BINDING, TrackOwnerLayers::file,
                config, TrackAsset.CODEC, TrackOwnerLayers::reload, lifts);
        OwnerFileBinding.Below plain = lifted::below;
        return OwnerFileBinding.builder(TrackOwnerLayers.BINDING, TrackOwnerLayers::file)
                .below((entry, path) -> below(entry, path, plain))
                .entries(new OwnerFileBinding.Entries() {
                    @Override
                    @Nonnull
                    public List<String> ids() {
                        return store.ids();
                    }

                    @Override
                    public boolean hasBelow(@Nonnull String id) {
                        return store.hasBelow(id);
                    }

                    @Override
                    @Nullable
                    public BsonDocument resolved(@Nonnull String id) {
                        BsonDocument doc = store.resolved(id);
                        TrackAsset track = config.resolve(id.trim());
                        if (doc != null && track != null && !track.unlocks().isEmpty()) {
                            doc.put(UNLOCK_LIST, strings(rowWords(track.unlocks())));
                            doc.put(COMMAND_LIST, strings(commandWords(encodedRows(track))));
                            String name = isParent(config, id) ? PARENT_NAME_KEY : track.titleKey();
                            if (name != null) {
                                doc.put(UNLOCK_NAME, new BsonString(name));
                            }
                        }
                        return doc;
                    }

                    @Override
                    public boolean accepts(@Nullable String id) {
                        return store.accepts(id);
                    }

                    @Override
                    public boolean put(@Nonnull Path file, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
                        Map<String, Object> written = written(config, id, leaves, ownerRows(file, id));
                        if (written == null || !lifted.putEntry(id, written)) {
                            return false;
                        }
                        // A Reset can leave a group empty that changes meaning: a rested pool switches on once its
                        // group is written, and a price group stands whole over the pack's. Take those out.
                        JsonOverrideWriter.pruneEmptyGroups(file, id, touched(EMPTY_GROUPS, written.keySet()));
                        return true;
                    }

                    @Override
                    public boolean remove(@Nonnull Path file, @Nonnull String id) {
                        return store.remove(file, id);
                    }
                })
                .view(root -> view(lifted.ownerView(root)))
                .reload(TrackOwnerLayers::reload)
                .build();
    }

    /** A leaf without the owner's word: the lifted rows read off the track under the owner, else the plain leaf. */
    @Nullable
    static Object below(@Nullable String entry, @Nonnull String path, @Nonnull OwnerFileBinding.Below plain) {
        if (entry == null || entry.isBlank()) {
            return null;
        }
        if (UNLOCK_LIST.equals(path) || COMMAND_LIST.equals(path)) {
            TrackAsset track = TrackConfig.getInstance().resolveBelowOwner(entry.trim());
            if (track == null) {
                return null;
            }
            return UNLOCK_LIST.equals(path) ? rowWords(track.unlocks()) : commandWords(encodedRows(track));
        }
        return plain.read(entry, path);
    }

    /**
     * The owner's file as the form reads it: each entry's own {@code Unlocks} lifted into the two lists of words, the
     * levels of each row that writes levels and the commands of each row that writes what it pays.
     */
    @Nonnull
    static JsonObject view(@Nonnull JsonObject root) {
        for (Map.Entry<String, JsonElement> track : root.entrySet()) {
            if (OwnerFiles.isReservedKey(track.getKey()) || !track.getValue().isJsonObject()) {
                continue;
            }
            JsonObject entry = track.getValue().getAsJsonObject();
            JsonElement rows = entry.get(UNLOCKS);
            if (rows == null || !rows.isJsonArray()) {
                continue;
            }
            JsonArray levels = new JsonArray();
            JsonArray commands = new JsonArray();
            for (JsonElement row : rows.getAsJsonArray()) {
                if (row == null || !row.isJsonObject()) {
                    continue;
                }
                JsonObject one = row.getAsJsonObject();
                String key = keyOf(one);
                if (one.has(AT) || one.has(EVERY_KEY)) {
                    levels.add(rowWord(key, levelsOf(one.get(AT)), wholeOf(one.get(EVERY_KEY))));
                }
                JsonElement rewards = one.get(REWARDS);
                if (rewards != null && rewards.isJsonArray()) {
                    for (String command : commandsOf(plain(rewards))) {
                        commands.add(key + "=" + command);
                    }
                }
            }
            entry.add(UNLOCK_LIST, levels);
            entry.add(COMMAND_LIST, commands);
        }
        return root;
    }

    /**
     * {@code given} as the store's writer takes it: {@link #UNLOCK_LIST} and {@link #COMMAND_LIST} turned into the
     * owner's own {@code Unlocks} rows with only what they change ({@link #levelsWritten}, {@link #commandsWritten}),
     * taken out (null) when no row is left; a list given as null (a Reset) puts every row's levels, or commands, back to
     * what the track reads without the owner's word. Every other leaf as given. Null, writing nothing, when the track
     * is not in force.
     *
     * @param ownerRows the rows the owner's file writes for the track now, as plain values
     */
    @Nullable
    static Map<String, Object> written(@Nonnull TrackConfig config, @Nonnull String id,
            @Nonnull Map<String, Object> given, @Nonnull List<Map<String, Object>> ownerRows) {
        Map<String, Object> out = new LinkedHashMap<>(given);
        boolean levels = out.containsKey(UNLOCK_LIST);
        boolean commands = out.containsKey(COMMAND_LIST);
        if (!levels && !commands) {
            return out;
        }
        Object levelWords = out.remove(UNLOCK_LIST);
        Object commandWords = out.remove(COMMAND_LIST);
        TrackAsset inForce = config.resolve(id.trim());
        TrackAsset below = config.resolveBelowOwner(id.trim());
        if (inForce == null) {
            return null;
        }
        List<Map<String, Object>> rows = ownerRows;
        if (levels) {
            Map<String, Levels> wanted = levelWords == null ? levelsByKey(below) : parse(wordsOf(levelWords));
            rows = levelsWritten(rows, wanted, levelsByKey(below), levelsByKey(inForce).keySet());
        }
        if (commands) {
            BsonArray belowRows = below == null ? new BsonArray() : encodedRows(below);
            BsonArray inForceRows = encodedRows(inForce);
            Map<String, List<String>> wanted;
            if (commandWords == null) {
                // A Reset puts each row's commands back to the rows under the owner's word; a row only the owner's file
                // has (no row under it to go back to) keeps the commands it runs.
                Map<String, List<String>> back = commandsByKey(commandWords(belowRows));
                Set<String> under = levelsByKey(below).keySet();
                for (Map.Entry<String, List<String>> now : commandsByKey(commandWords(inForceRows)).entrySet()) {
                    if (!under.contains(now.getKey())) {
                        back.put(now.getKey(), now.getValue());
                    }
                }
                wanted = back;
            } else {
                wanted = commandsByKey(wordsOf(commandWords));
            }
            rows = commandsWritten(rows, inForceRows, belowRows, wanted);
        }
        out.put(UNLOCKS, rows.isEmpty() ? null : new ArrayList<Object>(rows));
        return out;
    }

    /** One row's levels as a word names them: the levels it pays at, and its Every step (0 for none). */
    record Levels(@Nonnull int[] at, int every) {

        @Override
        public boolean equals(Object other) {
            return other instanceof Levels that && every == that.every && Arrays.equals(sorted(at), sorted(that.at));
        }

        @Override
        public int hashCode() {
            return 31 * Arrays.hashCode(sorted(at)) + every;
        }

        @Nonnull
        private static int[] sorted(@Nonnull int[] levels) {
            int[] copy = levels.clone();
            Arrays.sort(copy);
            return copy;
        }
    }

    /** Every row as a word ({@link #rowWord}), in the track's own order. Pure. */
    @Nonnull
    static List<String> rowWords(@Nonnull List<TrackAsset.Unlock> rows) {
        List<String> out = new ArrayList<>(rows.size());
        for (TrackAsset.Unlock row : rows) {
            if (row != null) {
                out.add(rowWord(row.key(), row.atLevels(), row.every()));
            }
        }
        return out;
    }

    /** A row as a word: {@code key=levels}, the levels ascending and split by spaces, then {@code every N}. Pure. */
    @Nonnull
    static String rowWord(@Nonnull String key, @Nonnull int[] at, int every) {
        StringBuilder out = new StringBuilder(key).append('=');
        int[] levels = at.clone();
        Arrays.sort(levels);
        boolean first = true;
        for (int level : levels) {
            if (level >= 1) {
                out.append(first ? "" : " ").append(level);
                first = false;
            }
        }
        if (every > 0) {
            out.append(first ? "" : " ").append(EVERY).append(' ').append(every);
        }
        return out.toString();
    }

    /**
     * The words as rows by key: each split at its first {@code =}, the key read as a row's key is spelt (lower-cased,
     * every character but a letter, a digit, {@code _} and {@code -} as {@code _}), the right side whole numbers of 1
     * or more split by spaces and {@code every N}; a word that does not read is passed over, and nothing after the
     * {@code =} pays at no level. Pure.
     */
    @Nonnull
    static Map<String, Levels> parse(@Nonnull List<String> words) {
        Map<String, Levels> out = new LinkedHashMap<>();
        for (String raw : words) {
            String word = raw == null ? "" : raw.trim();
            int eq = word.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = keyChars(word.substring(0, eq).trim());
            Levels levels = levelsWord(word.substring(eq + 1).trim());
            if (!key.isEmpty() && levels != null) {
                out.put(key, levels);
            }
        }
        return out;
    }

    /** The right side of a word as levels, or null when a part of it does not read. */
    @Nullable
    private static Levels levelsWord(@Nonnull String text) {
        List<Integer> at = new ArrayList<>();
        int every = 0;
        String[] parts = text.isEmpty() ? new String[0] : text.split("\\s+");
        for (int i = 0; i < parts.length; i++) {
            if (EVERY.equalsIgnoreCase(parts[i])) {
                Integer step = i + 1 < parts.length ? whole(parts[i + 1]) : null;
                if (step == null || step < 1) {
                    return null;
                }
                every = step;
                i++;
                continue;
            }
            Integer level = whole(parts[i]);
            if (level == null || level < 1) {
                return null;
            }
            at.add(level);
        }
        int[] levels = new int[at.size()];
        for (int i = 0; i < levels.length; i++) {
            levels[i] = at.get(i);
        }
        return new Levels(levels, every);
    }

    /** Every row of {@code track} (a switched-off one too) by key, with its levels; empty for none. Pure. */
    @Nonnull
    static Map<String, Levels> levelsByKey(@Nullable TrackAsset track) {
        Map<String, Levels> out = new LinkedHashMap<>();
        if (track == null) {
            return out;
        }
        for (BsonValue value : encodedRows(track)) {
            if (value != null && value.isDocument()) {
                BsonDocument row = value.asDocument();
                out.put(keyOf(row), new Levels(levelsOf(row.get(AT)), wholeOf(row.get(EVERY_KEY))));
            }
        }
        return out;
    }

    /**
     * The owner's rows once the levels {@code wanted} names are in (by key): a row whose levels differ from
     * {@code below} (the rows without the owner's word) carries them, written as its key and its levels; one whose
     * levels match {@code below} loses the levels the owner wrote; a key no row of the track has ({@code known}: the
     * rows in force) is passed over, since the form adds and takes out no row. Every other row, and every other leaf of
     * a row (what it pays, its switch), stays exactly as the owner wrote it; a row left with nothing but its key goes.
     * Pure: {@code ownerRows} is not changed.
     */
    @Nonnull
    static List<Map<String, Object>> levelsWritten(@Nonnull List<Map<String, Object>> ownerRows,
            @Nonnull Map<String, Levels> wanted, @Nonnull Map<String, Levels> below, @Nonnull Set<String> known) {
        List<Map<String, Object>> out = copyRows(ownerRows);
        for (Map.Entry<String, Levels> word : wanted.entrySet()) {
            String key = word.getKey();
            Map<String, Object> row = rowOf(out, key);
            if (row == null && !known.contains(key)) {
                continue;
            }
            if (word.getValue().equals(below.get(key))) {
                if (row != null) {
                    row.remove(AT);
                    row.remove(EVERY_KEY);
                }
                continue;
            }
            if (row == null) {
                row = new LinkedHashMap<>();
                row.put(ID, key);
                out.add(row);
            }
            row.put(ID, key);
            List<Object> at = new ArrayList<>();
            for (int level : Levels.sorted(word.getValue().at())) {
                at.add(level);
            }
            if (at.isEmpty()) {
                row.remove(AT);
            } else {
                row.put(AT, at);
            }
            if (word.getValue().every() > 0) {
                row.put(EVERY_KEY, word.getValue().every());
            } else {
                row.remove(EVERY_KEY);
            }
        }
        return withoutBareRows(out);
    }

    /**
     * The owner's rows once each row of {@code inForce} (the rows as they read now, encoded) pays the commands
     * {@code wanted} names for its key, in order (none named: no command): a row whose commands change is written with
     * every other reward it pays now and the commands wanted, a command already paid keeping the rest of its reward
     * (who it runs as, its name); a row whose rewards come out as {@code below}'s (the rows without the owner's word)
     * loses the rewards the owner wrote. A row whose commands are as wanted, and a key no row of the track has, is
     * passed over; every other leaf stays as the owner wrote it, and a row left with nothing but its key goes. Pure.
     */
    @Nonnull
    static List<Map<String, Object>> commandsWritten(@Nonnull List<Map<String, Object>> ownerRows,
            @Nonnull BsonArray inForce, @Nonnull BsonArray below, @Nonnull Map<String, List<String>> wanted) {
        List<Map<String, Object>> out = copyRows(ownerRows);
        Map<String, List<Object>> belowRewards = rewardsByKey(below);
        for (BsonValue value : inForce) {
            if (value == null || !value.isDocument()) {
                continue;
            }
            BsonDocument doc = value.asDocument();
            String key = keyOf(doc);
            List<Object> now = rewardsOf(doc);
            List<String> want = wanted.getOrDefault(key, List.of());
            if (want.equals(commandsOf(now))) {
                continue;
            }
            List<Object> rewards = new ArrayList<>();
            for (Object reward : now) {
                if (!isCommand(reward)) {
                    rewards.add(reward);
                }
            }
            for (String command : want) {
                rewards.add(commandReward(now, command));
            }
            Map<String, Object> row = rowOf(out, key);
            if (sameRewards(rewards, belowRewards.get(key))) {
                if (row != null) {
                    row.remove(REWARDS);
                }
                continue;
            }
            if (row == null) {
                row = new LinkedHashMap<>();
                out.add(row);
            }
            row.put(ID, key);
            row.put(REWARDS, rewards);
        }
        return withoutBareRows(out);
    }

    /** Every command the rows pay, as words ({@code key=command}), in the rows' order. Pure. */
    @Nonnull
    static List<String> commandWords(@Nonnull BsonArray rows) {
        List<String> out = new ArrayList<>();
        for (BsonValue value : rows) {
            if (value != null && value.isDocument()) {
                String key = keyOf(value.asDocument());
                for (String command : commandsOf(rewardsOf(value.asDocument()))) {
                    out.add(key + "=" + command);
                }
            }
        }
        return out;
    }

    /** Command words as each row's commands, by key, in order: each split at its first {@code =}. Pure. */
    @Nonnull
    static Map<String, List<String>> commandsByKey(@Nonnull List<String> words) {
        Map<String, List<String>> out = new LinkedHashMap<>();
        for (String raw : words) {
            String word = raw == null ? "" : raw.trim();
            int eq = word.indexOf('=');
            if (eq <= 0) {
                continue;
            }
            String key = keyChars(word.substring(0, eq).trim());
            String command = word.substring(eq + 1).trim();
            if (!key.isEmpty() && !command.isEmpty()) {
                out.computeIfAbsent(key, k -> new ArrayList<>()).add(command);
            }
        }
        return out;
    }

    /** The command lines of the {@code Command} rewards among {@code rewards} (plain values), in order. Pure. */
    @Nonnull
    static List<String> commandsOf(@Nullable Object rewards) {
        List<String> out = new ArrayList<>();
        if (rewards instanceof List<?> list) {
            for (Object reward : list) {
                String command = isCommand(reward) ? paramOf(reward, COMMAND_PARAM) : null;
                if (command != null) {
                    out.add(command.trim());
                }
            }
        }
        return out;
    }

    /** Do two plain reward lists pay the same: each reward's kind (any case) and its params, in order? */
    static boolean sameRewards(@Nonnull List<Object> rewards, @Nullable List<Object> other) {
        if (other == null || rewards.size() != other.size()) {
            return false;
        }
        for (int i = 0; i < rewards.size(); i++) {
            if (!rewardShape(rewards.get(i)).equals(rewardShape(other.get(i)))) {
                return false;
            }
        }
        return true;
    }

    /** A plain reward as what it pays: its kind lower-cased and its params by lower-cased name, as text. */
    @Nonnull
    private static List<Object> rewardShape(@Nullable Object reward) {
        if (!(reward instanceof Map<?, ?> map)) {
            return List.of(String.valueOf(reward));
        }
        Map<String, String> params = new TreeMap<>();
        if (map.get(PARAMS) instanceof Map<?, ?> written) {
            written.forEach((name, value) -> params.put(String.valueOf(name).toLowerCase(Locale.ROOT),
                    String.valueOf(value)));
        }
        return List.of(String.valueOf(map.get(KIND)).trim().toLowerCase(Locale.ROOT), params);
    }

    /** Is {@code reward} (a plain value) a {@code Command} reward? */
    private static boolean isCommand(@Nullable Object reward) {
        return reward instanceof Map<?, ?> map && map.get(KIND) != null
                && COMMAND_KIND.equalsIgnoreCase(String.valueOf(map.get(KIND)).trim());
    }

    /** The {@code Params} leaf {@code name} (any case) of a plain reward, as text, or null. */
    @Nullable
    private static String paramOf(@Nonnull Object reward, @Nonnull String name) {
        if (reward instanceof Map<?, ?> map && map.get(PARAMS) instanceof Map<?, ?> params) {
            for (Map.Entry<?, ?> param : params.entrySet()) {
                if (name.equalsIgnoreCase(String.valueOf(param.getKey())) && param.getValue() != null) {
                    return String.valueOf(param.getValue());
                }
            }
        }
        return null;
    }

    /** The reward running {@code command}: one {@code now} already pays as written, else a new plain Command reward. */
    @Nonnull
    private static Object commandReward(@Nonnull List<Object> now, @Nonnull String command) {
        for (Object reward : now) {
            String line = isCommand(reward) ? paramOf(reward, COMMAND_PARAM) : null;
            if (line != null && line.trim().equals(command)) {
                return reward;
            }
        }
        Map<String, Object> params = new LinkedHashMap<>();
        params.put(COMMAND_PARAM, command);
        Map<String, Object> reward = new LinkedHashMap<>();
        reward.put(KIND, COMMAND_KIND);
        reward.put(PARAMS, params);
        return reward;
    }

    /** What each encoded row pays ({@code Rewards}, plain), by key. */
    @Nonnull
    private static Map<String, List<Object>> rewardsByKey(@Nonnull BsonArray rows) {
        Map<String, List<Object>> out = new LinkedHashMap<>();
        for (BsonValue value : rows) {
            if (value != null && value.isDocument()) {
                out.put(keyOf(value.asDocument()), rewardsOf(value.asDocument()));
            }
        }
        return out;
    }

    /** An encoded row's {@code Rewards} as plain values; empty for none. */
    @Nonnull
    private static List<Object> rewardsOf(@Nonnull BsonDocument row) {
        Object rewards = plain(row.get(REWARDS));
        List<Object> out = new ArrayList<>();
        if (rewards instanceof List<?> list) {
            out.addAll(list);
        }
        return out;
    }

    /** {@code track}'s whole {@code Unlocks} list as the codec writes it (a switched-off row included). */
    @Nonnull
    static BsonArray encodedRows(@Nonnull TrackAsset track) {
        BsonValue encoded = TrackAsset.CODEC.encode(track, new ExtraInfo());
        BsonValue rows = encoded != null && encoded.isDocument() ? encoded.asDocument().get(UNLOCKS) : null;
        return rows != null && rows.isArray() ? rows.asArray() : new BsonArray();
    }

    /** Is {@code id} the {@code Parent} some pack track's file names? */
    static boolean isParent(@Nonnull TrackConfig config, @Nonnull String id) {
        String wanted = id.trim();
        for (TrackAsset track : config.packLayer().values()) {
            String parent = track == null ? null : track.parentId();
            if (parent != null && parent.equalsIgnoreCase(wanted)) {
                return true;
            }
        }
        return false;
    }

    /** The rows the owner's file writes for {@code id} now (any case), as plain values; empty for none. */
    @Nonnull
    private static List<Map<String, Object>> ownerRows(@Nonnull Path file, @Nonnull String id) {
        JsonObject root = OwnerLayerReader.readEntries("track", file);
        List<Map<String, Object>> out = new ArrayList<>();
        if (root == null) {
            return out;
        }
        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            if (!entry.getKey().trim().equalsIgnoreCase(id.trim()) || !entry.getValue().isJsonObject()) {
                continue;
            }
            Object rows = plain(entry.getValue().getAsJsonObject().get(UNLOCKS));
            if (rows instanceof List<?> list) {
                for (Object row : list) {
                    if (row instanceof Map<?, ?> map) {
                        out.add(stringKeyed(map));
                    }
                }
            }
        }
        return out;
    }

    /** Deep enough copies of the owner's rows that a writer may change their leaves. */
    @Nonnull
    private static List<Map<String, Object>> copyRows(@Nonnull List<Map<String, Object>> rows) {
        List<Map<String, Object>> out = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            out.add(new LinkedHashMap<>(row));
        }
        return out;
    }

    /** The row of {@code rows} whose key is {@code key}, or null. */
    @Nullable
    private static Map<String, Object> rowOf(@Nonnull List<Map<String, Object>> rows, @Nonnull String key) {
        for (Map<String, Object> row : rows) {
            if (key.equals(keyOfPlain(row))) {
                return row;
            }
        }
        return null;
    }

    /** {@code rows} less each row holding nothing but its key. */
    @Nonnull
    private static List<Map<String, Object>> withoutBareRows(@Nonnull List<Map<String, Object>> rows) {
        List<Map<String, Object>> out = new ArrayList<>(rows.size());
        for (Map<String, Object> row : rows) {
            Set<String> leaves = new LinkedHashSet<>(row.keySet());
            leaves.remove(ID);
            leaves.removeIf(leaf -> leaf.startsWith("$"));
            if (!leaves.isEmpty()) {
                out.add(row);
            }
        }
        return out;
    }

    /** A plain row's key, as {@link TrackAsset.Unlock#key()} spells it. */
    @Nonnull
    private static String keyOfPlain(@Nonnull Map<String, Object> row) {
        BsonDocument levels = new BsonDocument();
        Object id = row.get(ID);
        if (id != null) {
            levels.put(ID, new BsonString(String.valueOf(id)));
        }
        int[] at = levelsOf(row.get(AT));
        if (at.length > 0) {
            BsonArray list = new BsonArray();
            for (int level : at) {
                list.add(new BsonInt32(level));
            }
            levels.put(AT, list);
        }
        int every = wholeOf(row.get(EVERY_KEY));
        if (every > 0) {
            levels.put(EVERY_KEY, new BsonInt32(every));
        }
        return TrackAsset.Unlock.CODEC.decode(levels, new ExtraInfo()).key();
    }

    /** An encoded row's key, as {@link TrackAsset.Unlock#key()} spells it. */
    @Nonnull
    static String keyOf(@Nonnull BsonDocument row) {
        BsonDocument levels = new BsonDocument();
        for (String leaf : List.of(ID, AT, EVERY_KEY)) {
            BsonValue value = row.get(leaf);
            if (value != null) {
                levels.put(leaf, value);
            }
        }
        return TrackAsset.Unlock.CODEC.decode(levels, new ExtraInfo()).key();
    }

    /** A row of the owner's file's key, as {@link TrackAsset.Unlock#key()} spells it. */
    @Nonnull
    private static String keyOf(@Nonnull JsonObject row) {
        Object plainRow = plain(row);
        return plainRow instanceof Map<?, ?> map ? keyOfPlain(stringKeyed(map)) : "";
    }

    /** The whole numbers of 1 or more a value lists (a JSON array, a BSON array or a plain list), in order. */
    @Nonnull
    static int[] levelsOf(@Nullable Object value) {
        List<Integer> out = new ArrayList<>();
        if (value instanceof JsonElement json && json.isJsonArray()) {
            for (JsonElement item : json.getAsJsonArray()) {
                if (item != null && item.isJsonPrimitive() && item.getAsJsonPrimitive().isNumber()) {
                    out.add(item.getAsInt());
                }
            }
        } else if (value instanceof BsonValue bson && bson.isArray()) {
            for (BsonValue item : bson.asArray()) {
                if (item != null && item.isNumber()) {
                    out.add(item.asNumber().intValue());
                }
            }
        } else if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Number number) {
                    out.add(number.intValue());
                }
            }
        }
        return out.stream().filter(level -> level >= 1).mapToInt(Integer::intValue).toArray();
    }

    /** A whole number a value holds (a JSON or BSON number, or a plain one), else 0. */
    static int wholeOf(@Nullable Object value) {
        if (value instanceof JsonElement json && json.isJsonPrimitive() && json.getAsJsonPrimitive().isNumber()) {
            return Math.max(0, json.getAsInt());
        }
        if (value instanceof BsonValue bson && bson.isNumber()) {
            return Math.max(0, bson.asNumber().intValue());
        }
        if (value instanceof Number number) {
            return Math.max(0, number.intValue());
        }
        return 0;
    }

    /** An encoded document as the plain map the owner file's writer takes, its null leaves left out. */
    @Nonnull
    static Map<String, Object> plainDocument(@Nonnull BsonDocument document) {
        Map<String, Object> out = new LinkedHashMap<>();
        for (Map.Entry<String, BsonValue> leaf : document.entrySet()) {
            Object plain = plain(leaf.getValue());
            if (plain != null) {
                out.put(leaf.getKey(), plain);
            }
        }
        return out;
    }

    /**
     * An encoded value (BSON) or a value of the owner's file (JSON) as the plain values the owner file's writer takes:
     * maps, lists, strings, numbers (a whole number as an Integer or a Long), booleans; null for a null.
     */
    @Nullable
    static Object plain(@Nullable Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof JsonElement json) {
            return plainJson(json);
        }
        if (!(value instanceof BsonValue bson) || bson.isNull()) {
            return null;
        }
        if (bson.isDocument()) {
            return plainDocument(bson.asDocument());
        }
        if (bson.isArray()) {
            List<Object> out = new ArrayList<>();
            for (BsonValue item : bson.asArray()) {
                Object plain = plain(item);
                if (plain != null) {
                    out.add(plain);
                }
            }
            return out;
        }
        if (bson instanceof BsonString string) {
            return string.getValue();
        }
        if (bson instanceof BsonInt32 number) {
            return number.getValue();
        }
        if (bson instanceof BsonInt64 number) {
            return number.getValue();
        }
        if (bson instanceof BsonDouble number) {
            return number.getValue();
        }
        if (bson instanceof BsonBoolean bool) {
            return bool.getValue();
        }
        return null;
    }

    @Nullable
    private static Object plainJson(@Nonnull JsonElement json) {
        if (json.isJsonNull()) {
            return null;
        }
        if (json.isJsonObject()) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> leaf : json.getAsJsonObject().entrySet()) {
                Object plain = leaf.getValue() == null ? null : plainJson(leaf.getValue());
                if (plain != null) {
                    out.put(leaf.getKey(), plain);
                }
            }
            return out;
        }
        if (json.isJsonArray()) {
            List<Object> out = new ArrayList<>();
            for (JsonElement item : json.getAsJsonArray()) {
                Object plain = item == null ? null : plainJson(item);
                if (plain != null) {
                    out.add(plain);
                }
            }
            return out;
        }
        JsonPrimitive primitive = json.getAsJsonPrimitive();
        if (primitive.isBoolean()) {
            return primitive.getAsBoolean();
        }
        if (primitive.isNumber()) {
            double number = primitive.getAsDouble();
            if (number == Math.rint(number) && !primitive.getAsString().contains(".")
                    && !primitive.getAsString().toLowerCase(Locale.ROOT).contains("e")) {
                long whole = primitive.getAsLong();
                return whole >= Integer.MIN_VALUE && whole <= Integer.MAX_VALUE ? (Object) (int) whole : whole;
            }
            return number;
        }
        return primitive.getAsString();
    }

    /** {@code map} with its keys as text. */
    @Nonnull
    private static Map<String, Object> stringKeyed(@Nonnull Map<?, ?> map) {
        Map<String, Object> out = new LinkedHashMap<>();
        map.forEach((key, value) -> out.put(String.valueOf(key), value));
        return out;
    }

    @Nonnull
    private static BsonArray strings(@Nonnull List<String> words) {
        BsonArray out = new BsonArray();
        for (String word : words) {
            out.add(new BsonString(word));
        }
        return out;
    }

    /** {@code raw} as a row's key is spelt ({@link TrackAsset.Unlock#keyChars}). */
    @Nonnull
    private static String keyChars(@Nonnull String raw) {
        return TrackAsset.Unlock.keyChars(raw);
    }

    @Nullable
    private static Integer whole(@Nonnull String text) {
        try {
            return Integer.parseInt(text.trim());
        } catch (NumberFormatException notAWholeNumber) {
            return null;
        }
    }

    @Nonnull
    private static List<String> wordsOf(@Nonnull Object value) {
        List<String> out = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item != null) {
                    out.add(String.valueOf(item));
                }
            }
        } else {
            out.addAll(Arrays.asList(String.valueOf(value).split(",")));
        }
        return out;
    }
}
