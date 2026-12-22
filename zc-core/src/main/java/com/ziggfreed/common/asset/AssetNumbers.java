package com.ziggfreed.common.asset;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonArray;
import org.bson.BsonDocument;
import org.bson.BsonString;
import org.bson.BsonValue;

import com.hypixel.hytale.assetstore.AssetMap;
import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.assetstore.AssetStore;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;

/**
 * A number read out of any asset file the server loaded, for a sentence that quotes one (the {@code @file:} word of
 * {@code ContentArgs}): so a line never carries a typed copy of a number a file holds, and a retune of the file is a
 * retune of the line.
 *
 * <p>What is read is a <b>sum</b>, its parts parted by spaces: numbers, {@code + - * /}, brackets, and <b>places</b>.
 * A place is {@code <store>/<Id>.<path>}:
 * <ul>
 *   <li>{@code <store>} is an owner file's binding id, {@code .json} and all
 *       ({@code ziggfreedcommon/procs.json/Yourmod_Riposte.Cooldown.Seconds}), read as it resolves with the owner's
 *       own edits; else the folder under {@code Server} its asset type loads from
 *       ({@code Entity/Effects/Yourmod_Chill.Duration}, {@code Item/Interactions/...}), read from the file that is
 *       live now, a field it does not write taken from its {@code Parent}'s, under what an owner wrote over it where
 *       the mod that reads that folder keeps such a file ({@link #owned});</li>
 *   <li>{@code <path>} is the field names down to the number, parted by dots. In a list a field's name is the one entry
 *       that writes it ({@code Interactions.Radius}), or an entry goes by its place from 0
 *       ({@code Interactions.0.Radius}). A step {@code <Field>[<Name>=<value>]} is the one object in that field, however
 *       deep, whose {@code <Name>} is that value or a list holding it: {@code Factors[Param=Yourtrack/Yourmod_Pick]},
 *       {@code Body[EntityEffectIds=Yourmod_Mark].Next}. A step {@code <Field>[<value>]} is the key {@code <value>}
 *       stands under in that field, as a number: {@code Next[Yourmod_Full_Draw]} is how long a charge is held for that
 *       shot. A number written as a formula reads its {@code Base}. A name keeps its number when a file is put in
 *       another order, where a place would read whatever moved there.</li>
 * </ul>
 *
 * <pre>{@code "@file:Item/RootInteractions/Yourmod_Spin.Interactions.DurationMs / 1000"}</pre>
 *
 * <p>The answer is rounded to two decimals. A sum with one place that cannot be read (a file not loaded, a field not
 * written, a value that is no number, a name two things answer to) has no answer, never a guess.
 */
public final class AssetNumbers {

    /** What ends the owner file a place names. */
    private static final String OWNER_FILE = ".json/";

    /** How many {@code Parent}s are followed at most, so files naming each other end. */
    private static final int MOST_PARENTS = 16;

    /** What parts a path's steps: a dot, but not one inside a step's brackets. */
    private static final Pattern STEP = Pattern.compile("\\.(?![^\\[]*])");

    /** Where a place's file is read: its document by store and id as a place writes them, null for none. */
    @FunctionalInterface
    public interface Source {
        @Nullable
        BsonDocument read(@Nonnull String store, @Nonnull String id);

        /** What an owner wrote over that file, as written: read first, for what it writes. Null for nothing. */
        @Nullable
        default BsonDocument owner(@Nonnull String store, @Nonnull String id) {
            return null;
        }
    }

    /** The files loaded now. */
    private static final Source LOADED = new Source() {

        @Nullable
        @Override
        public BsonDocument read(@Nonnull String store, @Nonnull String id) {
            return loaded(store, id);
        }

        @Nullable
        @Override
        public BsonDocument owner(@Nonnull String store, @Nonnull String id) {
            Function<String, BsonDocument> owners = OWNED.get(store);
            return owners == null ? null : owners.apply(id);
        }
    };

    /** Each asset folder a mod keeps an owner's file over, and how that file reads by id ({@link #owned}). */
    private static final Map<String, Function<String, BsonDocument>> OWNED = new ConcurrentHashMap<>();

    /** A native file as last read, and the loaded asset it was read for: a reload hands out another one. */
    private record Held(@Nonnull Object asset, @Nonnull BsonDocument file) {
    }

    private static final Map<String, Held> HELD = new ConcurrentHashMap<>();

    private AssetNumbers() {
    }

    /**
     * Say that a mod lets an owner write over the assets of {@code folder} (the folder under {@code Server}, as a place
     * names it) in a file of its own that is no {@link OwnerFileBinding}: {@code owners} hands out what is in force
     * over an id, as the owner wrote it, null for nothing. A field it does not write reads the asset's file. A keyed
     * owner file needs no such line: a place names its binding. Setup; registering again replaces.
     */
    public static void owned(@Nonnull String folder, @Nonnull Function<String, BsonDocument> owners) {
        OWNED.put(folder, owners);
    }

    /** What {@code sum} comes to over the files loaded now, or null when some place in it cannot be read. */
    @Nullable
    public static Double read(@Nonnull String sum) {
        return read(sum, LOADED);
    }

    /** What {@code sum} comes to over the files {@code source} hands out. Pure. */
    @Nullable
    public static Double read(@Nonnull String sum, @Nonnull Source source) {
        String text = sum.trim();
        if (text.isEmpty()) {
            return null;
        }
        Sum parts = new Sum(text.split("\\s+"), source);
        double value = parts.added();
        if (parts.at != parts.words.length || !Double.isFinite(value)) {
            return null;
        }
        // + 0.0: a sum that rounds to a negative nothing reads as 0.
        return Math.round(value * 100.0) / 100.0 + 0.0;
    }

    /** One walk over a sum's parts, left to right; what cannot be read is NaN, which every step carries on. */
    private static final class Sum {

        final String[] words;
        final Source source;
        int at;

        Sum(@Nonnull String[] words, @Nonnull Source source) {
            this.words = words;
            this.source = source;
        }

        double added() {
            double value = multiplied();
            while (at < words.length && (words[at].equals("+") || words[at].equals("-"))) {
                boolean more = words[at++].equals("+");
                double next = multiplied();
                value = more ? value + next : value - next;
            }
            return value;
        }

        private double multiplied() {
            double value = one();
            while (at < words.length && (words[at].equals("*") || words[at].equals("/"))) {
                boolean times = words[at++].equals("*");
                double next = one();
                value = times ? value * next : value / next;
            }
            return value;
        }

        private double one() {
            if (at >= words.length) {
                return Double.NaN;
            }
            String word = words[at++];
            if (word.equals("(")) {
                double value = added();
                return at < words.length && words[at++].equals(")") ? value : Double.NaN;
            }
            return word.indexOf('/') > 0 ? place(word, source) : number(word);
        }
    }

    /** The number at the place {@code word} names, NaN for none. */
    private static double place(@Nonnull String word, @Nonnull Source source) {
        int owner = word.indexOf(OWNER_FILE);
        int slash = owner >= 0 ? owner + OWNER_FILE.length() - 1 : word.lastIndexOf('/', dot(word, 0));
        int dot = dot(word, slash + 1);
        if (slash <= 0 || dot >= word.length() - 1) {
            return Double.NaN;
        }
        String store = word.substring(0, slash);
        String[] steps = STEP.split(word.substring(dot + 1));
        String id = word.substring(slash + 1, dot);
        // Over the named file alone: a file under it as a Parent is inherited as its pack writes it.
        BsonDocument written = source.owner(store, id);
        Double owned = written == null ? null : leaf(written, steps);
        if (owned != null) {
            return owned;
        }
        for (int i = 0; i < MOST_PARENTS && id != null; i++) {
            BsonDocument file = source.read(store, id);
            if (file == null) {
                return Double.NaN;
            }
            Double leaf = leaf(file, steps);
            if (leaf != null) {
                return leaf;
            }
            BsonValue parent = file.get("Parent");
            id = parent != null && parent.isString() ? parent.asString().getValue().trim() : null;
        }
        return Double.NaN;
    }

    /** Where the first dot of {@code word} from {@code from} on is, its length for none. */
    private static int dot(@Nonnull String word, int from) {
        int dot = word.indexOf('.', from);
        return dot < 0 ? word.length() : dot;
    }

    /** A step's field, without what a {@code <Field>[...]} looks up. */
    @Nonnull
    private static String field(@Nonnull String step) {
        int bracket = step.indexOf('[');
        return bracket > 0 && step.endsWith("]") ? step.substring(0, bracket) : step;
    }

    /**
     * The number {@code steps} lead to in {@code file}: NaN for one that cannot be read, null for a field this file
     * leaves to its {@code Parent} (an object is inherited field by field, as the engine does, a list whole).
     */
    @Nullable
    private static Double leaf(@Nonnull BsonDocument file, @Nonnull String[] steps) {
        BsonValue at = file;
        boolean inList = false;
        for (int i = 0; i < steps.length; i++) {
            String field = field(steps[i]);
            if (at.isArray()) {
                inList = true;
                double place = number(field);
                at = Double.isNaN(place) ? only(at.asArray(), field)
                        : place >= 0 && place < at.asArray().size() ? at.asArray().get((int) place) : null;
            } else if (at.isDocument()) {
                at = at.asDocument().get(field);
                if (at == null && !inList) {
                    return null;
                }
            } else {
                at = null;
            }
            if (at == null) {
                return Double.NaN;
            }
            if (field.length() < steps[i].length()) {
                String asked = steps[i].substring(field.length() + 1, steps[i].length() - 1);
                int is = asked.indexOf('=');
                if (is < 0) {
                    return i == steps.length - 1 && at.isDocument() ? keyOf(at.asDocument(), asked) : Double.NaN;
                }
                List<BsonDocument> found = new ArrayList<>();
                named(at, asked.substring(0, is), asked.substring(is + 1), found);
                if (found.size() != 1) {
                    return Double.NaN;
                }
                at = found.get(0);
                inList = true;
            }
        }
        if (at.isDocument()) {
            at = at.asDocument().get("Base");
        }
        return at != null && at.isNumber() ? at.asNumber().doubleValue() : Double.NaN;
    }

    /** What the one entry of {@code list} that writes {@code field} has there; null for none, or for more than one. */
    @Nullable
    private static BsonValue only(@Nonnull BsonArray list, @Nonnull String field) {
        BsonValue found = null;
        for (BsonValue each : list) {
            BsonValue value = each.isDocument() ? each.asDocument().get(field) : null;
            if (value != null && found != null) {
                return null;
            }
            found = value == null ? found : value;
        }
        return found;
    }

    /** Every object in {@code node}, itself included, whose {@code name} is {@code value} or a list holding it. */
    private static void named(@Nonnull BsonValue node, @Nonnull String name, @Nonnull String value,
            @Nonnull List<BsonDocument> out) {
        if (node.isArray()) {
            for (BsonValue each : node.asArray()) {
                named(each, name, value, out);
            }
        } else if (node.isDocument()) {
            BsonDocument object = node.asDocument();
            BsonValue own = object.get(name);
            BsonString asked = new BsonString(value);
            if (asked.equals(own) || own != null && own.isArray() && own.asArray().contains(asked)) {
                out.add(object);
            }
            for (BsonValue each : object.values()) {
                named(each, name, value, out);
            }
        }
    }

    /** The key {@code value} stands under in {@code map}, as a number: NaN for none, or for more than one. */
    private static double keyOf(@Nonnull BsonDocument map, @Nonnull String value) {
        double found = Double.NaN;
        for (Map.Entry<String, BsonValue> entry : map.entrySet()) {
            if (entry.getValue().isString() && entry.getValue().asString().getValue().trim().equals(value)) {
                if (!Double.isNaN(found)) {
                    return Double.NaN;
                }
                found = number(entry.getKey());
            }
        }
        return found;
    }

    private static double number(@Nonnull String word) {
        try {
            return Double.parseDouble(word);
        } catch (NumberFormatException e) {
            return Double.NaN;
        }
    }

    // ==================== the files loaded now ====================

    @Nullable
    private static BsonDocument loaded(@Nonnull String store, @Nonnull String id) {
        if (store.endsWith(".json")) {
            OwnerFileBinding binding = OwnerFileBindings.find(store);
            return binding == null || !binding.keyed() ? null : binding.entry(id);
        }
        for (AssetStore<?, ?, ?> each : AssetRegistry.getStoreMap().values()) {
            if (store.equals(each.getPath())) {
                return file(store, id, each.getAssetMap());
            }
        }
        return null;
    }

    /** The live file of {@code id} as its pack writes it, read once for each load of the asset. */
    @Nullable
    private static BsonDocument file(@Nonnull String store, @Nonnull String id, @Nonnull AssetMap<?, ?> assets) {
        // Every store a folder feeds is keyed by its files' names; one keyed otherwise holds none of them.
        @SuppressWarnings("unchecked")
        AssetMap<Object, ?> byId = (AssetMap<Object, ?>) assets;
        Object asset;
        Path path;
        try {
            asset = byId.getAsset(id);
            path = asset == null ? null : byId.getPath(id);
        } catch (ClassCastException e) {
            return null;
        }
        if (path == null) {
            return null;
        }
        String key = store + "/" + id;
        Held held = HELD.get(key);
        if (held != null && held.asset() == asset) {
            return held.file();
        }
        try {
            BsonDocument read = BsonDocument.parse(Files.readString(path, StandardCharsets.UTF_8));
            HELD.put(key, new Held(asset, read));
            return read;
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }
}
