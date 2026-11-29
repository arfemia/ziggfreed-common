package com.ziggfreed.common.track.asset;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
import com.hypixel.hytale.codec.ExtraInfo;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The binding of the tracks' owner file ({@code mods/ziggfreedcommon/tracks.json}, edited one track at a time by the
 * Respec Prices form and the Unlock Levels form, {@code OwnerForms/Track_Unlocks.json}).
 *
 * <p>A track's unlock rows sit in its {@code Unlocks} list, which a form's dotted paths cannot reach (an owner entry's
 * rows merge by key over the packs', {@code TrackAsset.Unlock#over}). So the binding lifts the rows to one list of words
 * ({@link #UNLOCK_LIST}), a word a row: its key, {@code =}, then the levels it pays at, split by spaces, with
 * {@code every N} for a row paying at every multiple of N ({@code level_500=500}, {@code points=every 15},
 * {@code at_2=2 5 every 4}). It lifts them in each track as it reads now ({@code Entries.resolved}, so
 * {@code Having: UnlockList} lists the tracks with rows), in the value without the owner's word ({@link #below}) and in
 * the owner's file as the form reads it ({@link #view}). Its writer turns them back ({@link #rowsWritten}): every row
 * as it reads now, the levels of each one a word names changed, its rewards kept, each written with its key as its
 * {@code Id} so a row keeps its record (a row's key is otherwise built from its lowest level, which a change would
 * move, paying it again); a row no word names stays as it is, and a row the form cannot add or take out is never
 * lost. A list that reads exactly as without the owner's word, or a Reset, takes the owner's {@code Unlocks} out, so
 * the track follows the packs again. What a row pays stays in the file. Every other path is the track's own leaf.
 */
public final class TrackUnlockForm {

    /** A track's unlock rows as one list of words, as the form names them. */
    public static final String UNLOCK_LIST = "UnlockList";

    /** The word before a row's Every step. */
    static final String EVERY = "every";

    private static final String UNLOCKS = "Unlocks";
    private static final String ID = "Id";
    private static final String AT = "At";
    private static final String EVERY_KEY = "Every";

    private TrackUnlockForm() {
    }

    /**
     * The binding of {@code tracks.json}, edited one track at a time: the keyed store's binding with {@code lifts} over
     * it ({@link OwnerFileBinding#keyedStore}: a swap price's currencies, a build's slot rows), and the unlock rows'
     * list of words on top. Every path but {@link #UNLOCK_LIST} reads and writes through the lifted binding.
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
                            BsonArray words = new BsonArray();
                            for (String word : rowWords(track.unlocks())) {
                                words.add(new BsonString(word));
                            }
                            doc.put(UNLOCK_LIST, words);
                        }
                        return doc;
                    }

                    @Override
                    public boolean accepts(@Nullable String id) {
                        return store.accepts(id);
                    }

                    @Override
                    public boolean put(@Nonnull Path file, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
                        Map<String, Object> written = written(config, store, id, leaves);
                        return written != null && lifted.putEntry(id, written);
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
        if (UNLOCK_LIST.equals(path)) {
            TrackAsset track = TrackConfig.getInstance().resolveBelowOwner(entry.trim());
            return track == null ? null : rowWords(track.unlocks());
        }
        return plain.read(entry, path);
    }

    /** The owner's file as the form reads it: each entry's own {@code Unlocks} lifted into the list of words. */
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
            JsonArray words = new JsonArray();
            for (JsonElement row : rows.getAsJsonArray()) {
                if (row != null && row.isJsonObject()) {
                    words.add(rowWord(keyOf(row.getAsJsonObject()), levelsOf(row.getAsJsonObject().get(AT)),
                            wholeOf(row.getAsJsonObject().get(EVERY_KEY))));
                }
            }
            entry.add(UNLOCK_LIST, words);
        }
        return root;
    }

    /**
     * {@code given} as the store's writer takes it: {@link #UNLOCK_LIST} turned into the whole {@code Unlocks} list
     * ({@link #rowsWritten}), or taken out (null) when the list reads exactly as without the owner's word or on a
     * Reset; every other leaf as given. Null, writing nothing, when the track is not in force.
     */
    @Nullable
    static Map<String, Object> written(@Nonnull TrackConfig config, @Nonnull OwnerFileBinding.Entries store,
            @Nonnull String id, @Nonnull Map<String, Object> given) {
        Map<String, Object> out = new LinkedHashMap<>(given);
        if (!out.containsKey(UNLOCK_LIST)) {
            return out;
        }
        Object words = out.remove(UNLOCK_LIST);
        if (words == null) {
            out.put(UNLOCKS, null);
            return out;
        }
        BsonDocument inForce = store.resolved(id);
        if (inForce == null) {
            return null;
        }
        BsonValue rows = inForce.get(UNLOCKS);
        List<Object> next = rowsWritten(rows != null && rows.isArray() ? rows.asArray() : new BsonArray(),
                parse(wordsOf(words)));
        TrackAsset below = config.resolveBelowOwner(id.trim());
        out.put(UNLOCKS, below != null && sameLevels(next, below.unlocks()) && sameRewardsAsBelow(rows, below)
                ? null : next);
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

    /**
     * The whole {@code Unlocks} list to write: every row of {@code rows} (the track's rows as they read now, encoded)
     * in order, plain values the owner file's writer takes, each carrying its key as its {@code Id}, and the
     * {@code At} and {@code Every} of each one {@code levels} names (by key) set from it, an empty level list writing
     * none; its rewards and every other leaf kept as they read. Pure.
     */
    @Nonnull
    static List<Object> rowsWritten(@Nonnull BsonArray rows, @Nonnull Map<String, Levels> levels) {
        List<Object> out = new ArrayList<>(rows.size());
        for (BsonValue value : rows) {
            if (value == null || !value.isDocument()) {
                continue;
            }
            BsonDocument row = value.asDocument();
            String key = keyOf(row);
            Map<String, Object> written = plainDocument(row);
            written.put(ID, key);
            Levels wanted = levels.get(key);
            if (wanted != null) {
                List<Object> at = new ArrayList<>();
                for (int level : Levels.sorted(wanted.at())) {
                    at.add(level);
                }
                if (at.isEmpty()) {
                    written.remove(AT);
                } else {
                    written.put(AT, at);
                }
                if (wanted.every() > 0) {
                    written.put(EVERY_KEY, wanted.every());
                } else {
                    written.remove(EVERY_KEY);
                }
            }
            out.add(written);
        }
        return out;
    }

    /** Do the rows {@code next} writes pay at exactly the levels {@code below}'s rows do, row by row, by key? Pure. */
    static boolean sameLevels(@Nonnull List<Object> next, @Nonnull List<TrackAsset.Unlock> below) {
        Map<String, Levels> under = new LinkedHashMap<>();
        for (TrackAsset.Unlock row : below) {
            under.put(row.key(), new Levels(row.atLevels(), row.every()));
        }
        Set<String> seen = new LinkedHashSet<>();
        for (Object item : next) {
            if (!(item instanceof Map<?, ?> row)) {
                return false;
            }
            String key = String.valueOf(row.get(ID));
            seen.add(key);
            Levels now = new Levels(levelsOf(row.get(AT)), wholeOf(row.get(EVERY_KEY)));
            if (!now.equals(under.get(key))) {
                return false;
            }
        }
        return seen.equals(under.keySet());
    }

    /**
     * Do the rows in force pay what the rows without the owner's word pay, row for row ({@code inForce} the encoded
     * rows in force, {@code below} the track under the owner)? Only then may a change that puts every level back take
     * the owner's {@code Unlocks} out without losing a reward an owner wrote there by hand.
     */
    private static boolean sameRewardsAsBelow(@Nullable BsonValue inForce, @Nonnull TrackAsset below) {
        BsonValue under = TrackAsset.CODEC.encode(below, new ExtraInfo());
        BsonValue rowsBelow = under != null && under.isDocument() ? under.asDocument().get(UNLOCKS) : null;
        return rewardsOf(inForce).equals(rewardsOf(rowsBelow));
    }

    /** Each row's key and what it pays ({@code Rewards} and {@code Auto}, encoded), in order. */
    @Nonnull
    private static List<Object> rewardsOf(@Nullable BsonValue rows) {
        List<Object> out = new ArrayList<>();
        if (rows == null || !rows.isArray()) {
            return out;
        }
        for (BsonValue value : rows.asArray()) {
            if (value != null && value.isDocument()) {
                BsonDocument row = value.asDocument();
                out.add(List.of(keyOf(row), String.valueOf(row.get("Rewards")), String.valueOf(row.get("Auto"))));
            }
        }
        return out;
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
        BsonDocument levels = new BsonDocument();
        JsonElement id = row.get(ID);
        if (id != null && id.isJsonPrimitive()) {
            levels.put(ID, new BsonString(id.getAsString()));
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

    /** An encoded value as the plain values the owner file's writer takes: maps, lists, strings, numbers, booleans. */
    @Nullable
    static Object plain(@Nullable BsonValue value) {
        if (value == null || value.isNull()) {
            return null;
        }
        if (value.isDocument()) {
            return plainDocument(value.asDocument());
        }
        if (value.isArray()) {
            List<Object> out = new ArrayList<>();
            for (BsonValue item : value.asArray()) {
                Object plain = plain(item);
                if (plain != null) {
                    out.add(plain);
                }
            }
            return out;
        }
        if (value instanceof BsonString string) {
            return string.getValue();
        }
        if (value instanceof BsonInt32 number) {
            return number.getValue();
        }
        if (value instanceof BsonInt64 number) {
            return number.getValue();
        }
        if (value instanceof BsonDouble number) {
            return number.getValue();
        }
        if (value instanceof BsonBoolean bool) {
            return bool.getValue();
        }
        return null;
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
