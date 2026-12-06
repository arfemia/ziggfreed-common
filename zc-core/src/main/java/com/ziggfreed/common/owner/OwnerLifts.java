package com.ziggfreed.common.owner;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDocument;
import org.bson.BsonValue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonNull;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.ExtraInfo;

import com.ziggfreed.common.asset.OwnerEntryStore;
import com.ziggfreed.common.util.JsonOverrideWriter;
import com.ziggfreed.common.util.OwnerFiles;
import com.ziggfreed.common.util.SafeLog;

/**
 * The lifts every binding shares ({@link OwnerLift}), and the one binding of a keyed store with lifts over it
 * ({@link #keyedStore}). Two lifts cover every shape a form's dotted paths cannot reach:
 *
 * <ul>
 *   <li>{@link #respelled}: a map whose keys carry underscores (a price's {@code Currencies}, keyed by currency id)
 *       reads to a form under each key spelled without them, so a form names
 *       {@code Cost.Price.Currencies.LifeEssence} as a plain typed field and the write lands under the file's own key
 *       ({@code Life_Essence}): the key the owner's entry, the entry in force or the layer under it already spells,
 *       else one of the ids {@code knownKeys} answers, matched without underscores or case.</li>
 *   <li>{@link #mapWords} and {@link #words}: a map or a list of a pack's own keys (a stance's kinds, a slot's rows, a
 *       row's values) reads as one list of words at a path of its own; each write puts back only what reads otherwise
 *       than under the owner's word, so a word equal to the packs' writes nothing and the rest keep following the
 *       packs.</li>
 * </ul>
 *
 * <p>A form's {@code Entries} paths ({@code Having}, {@code Gate}, {@code Name}) read each entry as the file spells it,
 * never lifted.
 */
public final class OwnerLifts {

    private OwnerLifts() {
    }

    /**
     * The binding of an id-keyed owner file a store reads ({@link OwnerFileBinding#keyedStore}), with {@code lifts}
     * over its entries: the owner's file is read through them ({@link OwnerFileBinding.View}), each Default too, and a
     * write at a lifted path is lowered into the file's own leaves before the store's entry writer writes it. A write
     * a lift refuses writes nothing. With no lifts it is the plain keyed binding.
     */
    @Nonnull
    public static <T> OwnerFileBinding keyedStore(@Nonnull String id, @Nonnull Supplier<Path> file,
            @Nonnull OwnerEntryStore<T> store, @Nonnull Codec<T> codec, @Nonnull Runnable reload,
            @Nonnull List<OwnerLift> lifts) {
        return keyedStore(id, file, store, codec, reload, lifts, List.of());
    }

    /**
     * {@link #keyedStore(String, Supplier, OwnerEntryStore, Codec, Runnable, List)} that also takes out, after each
     * write, the groups of {@code emptyGroups} (dotted paths inside an entry, deepest first) the write touched and left
     * empty ({@link JsonOverrideWriter#pruneEmptyGroups}), so a Reset never leaves an empty group standing over the
     * pack's.
     */
    @Nonnull
    public static <T> OwnerFileBinding keyedStore(@Nonnull String id, @Nonnull Supplier<Path> file,
            @Nonnull OwnerEntryStore<T> store, @Nonnull Codec<T> codec, @Nonnull Runnable reload,
            @Nonnull List<OwnerLift> lifts, @Nonnull List<String> emptyGroups) {
        return keyedStore(id, file, store, codec, reload, lifts, emptyGroups, UnaryOperator.identity());
    }

    /**
     * {@link #keyedStore(String, Supplier, OwnerEntryStore, Codec, Runnable, List)} whose entry writer is wrapped by
     * {@code wrapEntries} after the lifts are in place (a store that must do more after each write, such as tidy a group
     * a Reset left empty, wraps the lowered writer rather than replacing it).
     */
    @Nonnull
    public static <T> OwnerFileBinding keyedStore(@Nonnull String id, @Nonnull Supplier<Path> file,
            @Nonnull OwnerEntryStore<T> store, @Nonnull Codec<T> codec, @Nonnull Runnable reload,
            @Nonnull List<OwnerLift> lifts, @Nonnull UnaryOperator<OwnerFileBinding.Entries> wrapEntries) {
        return keyedStore(id, file, store, codec, reload, lifts, List.of(), wrapEntries);
    }

    @Nonnull
    private static <T> OwnerFileBinding keyedStore(@Nonnull String id, @Nonnull Supplier<Path> file,
            @Nonnull OwnerEntryStore<T> store, @Nonnull Codec<T> codec, @Nonnull Runnable reload,
            @Nonnull List<OwnerLift> lifts, @Nonnull List<String> emptyGroups,
            @Nonnull UnaryOperator<OwnerFileBinding.Entries> wrapEntries) {
        OwnerFileBinding.Builder builder = OwnerFileBinding.builder(id, file).reload(reload);
        OwnerFileBinding.Entries plain = OwnerFileBinding.entriesOf(store, codec);
        if (lifts.isEmpty() && emptyGroups.isEmpty()) {
            return builder.below(OwnerFileBinding.belowFrom(store, codec)).entries(wrapEntries.apply(plain)).build();
        }
        List<OwnerLift> held = List.copyOf(lifts);
        return builder
                .below((entry, path) -> {
                    if (entry == null || entry.isBlank()) {
                        return null;
                    }
                    JsonObject below = encoded(store.resolveBelowOwner(entry.trim()), codec);
                    if (below == null) {
                        return null;
                    }
                    liftAll(held, below);
                    return javaValue(elementAt(below, path));
                })
                .entries(wrapEntries.apply(new OwnerFileBinding.Entries() {
                    @Override
                    @Nonnull
                    public List<String> ids() {
                        return plain.ids();
                    }

                    @Override
                    public boolean hasBelow(@Nonnull String entryId) {
                        return plain.hasBelow(entryId);
                    }

                    @Override
                    @Nullable
                    public BsonDocument resolved(@Nonnull String entryId) {
                        return plain.resolved(entryId);
                    }

                    @Override
                    @Nullable
                    public BsonDocument belowResolved(@Nonnull String entryId) {
                        return plain.belowResolved(entryId);
                    }

                    @Override
                    @Nullable
                    public String refuses(@Nonnull String entryId, @Nonnull BsonDocument candidate) {
                        return plain.refuses(entryId, candidate);
                    }

                    @Override
                    public boolean accepts(@Nullable String entryId) {
                        return plain.accepts(entryId);
                    }

                    @Override
                    public boolean put(@Nonnull Path path, @Nonnull String entryId,
                            @Nonnull Map<String, Object> leaves) {
                        return put(path, entryId, leaves, Map.of());
                    }

                    @Override
                    public boolean put(@Nonnull Path path, @Nonnull String entryId,
                            @Nonnull Map<String, Object> leaves, @Nonnull Map<String, Object> fileLeaves) {
                        Map<String, Object> lowered = lower(held, path, entryId, leaves, store, codec);
                        if (lowered == null || !(fileLeaves.isEmpty() ? plain.put(path, entryId, lowered)
                                : plain.put(path, entryId, lowered, fileLeaves))) {
                            return false;
                        }
                        if (!emptyGroups.isEmpty()) {
                            JsonOverrideWriter.pruneEmptyGroups(path, entryId,
                                    JsonOverrideWriter.touchedGroups(emptyGroups, lowered.keySet()));
                        }
                        return true;
                    }

                    @Override
                    public boolean remove(@Nonnull Path path, @Nonnull String entryId) {
                        return plain.remove(path, entryId);
                    }
                }))
                .view(root -> {
                    for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
                        if (!OwnerFiles.isReservedKey(entry.getKey()) && entry.getValue().isJsonObject()) {
                            liftAll(held, entry.getValue().getAsJsonObject());
                        }
                    }
                    return root;
                })
                .build();
    }

    // ==================== a form's own lifts ====================

    /** The lift type of {@link #formula}, as an owner form's field names it. */
    public static final String FORMULA = "Formula";

    /** The lift type of {@link #formulaWeights}, as an owner form's field names it. */
    public static final String FORMULA_WEIGHTS = "FormulaWeights";

    /**
     * The lift an owner form's field names by type ({@value #FORMULA}, {@value #FORMULA_WEIGHTS}, matched without regard
     * to case) over the formula at {@code leaf} inside an entry, read and written at {@code formPath}; null for a type
     * this library does not know or a blank leaf, which the form's audit names.
     */
    @Nullable
    public static OwnerLift named(@Nullable String type, @Nonnull String formPath, @Nullable String leaf) {
        if (type == null || leaf == null || leaf.isBlank()) {
            return null;
        }
        if (FORMULA_WEIGHTS.equalsIgnoreCase(type.trim())) {
            return formulaWeights(formPath, leaf.trim());
        }
        if (FORMULA.equalsIgnoreCase(type.trim())) {
            return formula(formPath, leaf.trim());
        }
        return null;
    }

    /**
     * {@code binding} as one editor reads it through {@code lifts} its form names on its own fields (zc-presentation's
     * owner form, a field's {@code Lift}), for paths the binding itself does not lift: a rows binding above all
     * ({@link OwnerRows}), whose row is an entry of its own, so a roll's {@code Chance} weights read and write beside its
     * {@code Base} through the very lift a keyed binding names in code. The owner's view lifts each entry; a Default at
     * a path a lift owns is read off the entry under the owner's word, lifted; an entry write lowers each leaf a lift
     * owns (against the owner's entry as written, the entry in force and the one under it) before the binding's own
     * writer takes it, which for a row writes the list whole. Every other read and write is the binding's own. No lifts,
     * or no binding, answers {@code binding} itself.
     */
    @Nullable
    public static OwnerFileBinding withLifts(@Nullable OwnerFileBinding binding, @Nonnull List<OwnerLift> lifts) {
        if (binding == null || lifts.isEmpty()) {
            return binding;
        }
        List<OwnerLift> held = List.copyOf(lifts);
        OwnerFileBinding.Builder builder = OwnerFileBinding.builder(binding.id(), binding::file)
                .reload(binding::reload)
                .writer((file, leaves) -> binding.write(leaves))
                .below((entry, path) -> {
                    if (entry == null || owning(held, path) == null) {
                        return binding.below(entry, path);
                    }
                    JsonObject under = asObject(binding.entryBelow(entry));
                    if (under == null) {
                        return null;
                    }
                    liftAll(held, under);
                    return javaValue(elementAt(under, path));
                })
                .view(root -> {
                    JsonObject seen = binding.ownerView(root);
                    for (Map.Entry<String, JsonElement> entry : seen.entrySet()) {
                        if (!OwnerFiles.isReservedKey(entry.getKey()) && entry.getValue().isJsonObject()) {
                            liftAll(held, entry.getValue().getAsJsonObject());
                        }
                    }
                    return seen;
                });
        for (String key : binding.reservedKeys()) {
            builder.reserved(key);
        }
        if (binding.keyed()) {
            builder.entries(new LiftedEntries(binding, held));
        }
        return builder.build();
    }

    /** A binding's entries with an editor's lifts lowered on each write; every read is the binding's own. */
    private static final class LiftedEntries implements OwnerFileBinding.Entries {

        private final OwnerFileBinding binding;
        private final List<OwnerLift> lifts;

        LiftedEntries(@Nonnull OwnerFileBinding binding, @Nonnull List<OwnerLift> lifts) {
            this.binding = binding;
            this.lifts = lifts;
        }

        @Override
        @Nonnull
        public List<String> ids() {
            return binding.entryIds();
        }

        @Override
        public boolean hasBelow(@Nonnull String id) {
            return binding.entryHasBelow(id);
        }

        @Override
        @Nullable
        public BsonDocument resolved(@Nonnull String id) {
            return binding.entry(id);
        }

        @Override
        @Nullable
        public BsonDocument belowResolved(@Nonnull String id) {
            return binding.entryBelow(id);
        }

        @Override
        @Nullable
        public String refuses(@Nonnull String id, @Nonnull BsonDocument candidate) {
            return binding.entryRefusal(id, candidate);
        }

        @Override
        public boolean accepts(@Nullable String id) {
            return binding.acceptsEntryId(id);
        }

        @Override
        public boolean put(@Nonnull Path file, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
            return put(file, id, leaves, Map.of());
        }

        @Override
        public boolean put(@Nonnull Path file, @Nonnull String id, @Nonnull Map<String, Object> leaves,
                @Nonnull Map<String, Object> fileLeaves) {
            Map<String, Object> lowered = lower(lifts, id, leaves, () -> new OwnerLift.Entry(ownerEntryOf(binding, id),
                    orEmpty(asObject(binding.entry(id))), orEmpty(asObject(binding.entryBelow(id)))));
            return lowered != null && binding.putEntry(id, lowered, fileLeaves);
        }

        @Override
        public boolean remove(@Nonnull Path file, @Nonnull String id) {
            return binding.removeEntry(id);
        }
    }

    /**
     * The owner's own entry for {@code id} as the binding's editor addresses it: a row of a rows binding as its view
     * lists it (the row the owner's list holds), any other binding's entry as the file writes it; empty for none.
     */
    @Nonnull
    private static JsonObject ownerEntryOf(@Nonnull OwnerFileBinding binding, @Nonnull String id) {
        if (!OwnerRows.isDerived(binding)) {
            return ownerEntry(binding.file(), id);
        }
        try {
            return entryIn(binding.ownerView(fileRoot(binding.file())), id);
        } catch (Exception unreadable) {
            return new JsonObject();
        }
    }

    /** A BSON entry as a JSON object, or null for none. */
    @Nullable
    private static JsonObject asObject(@Nullable BsonDocument document) {
        JsonElement json = document == null ? null : json(document);
        return json != null && json.isJsonObject() ? json.getAsJsonObject() : null;
    }

    // ==================== the lifts ====================

    /**
     * The map at {@code mapPath} (inside an entry) read under its keys spelled without underscores
     * ({@link #spelling}); a write at {@code <mapPath>.<Key>}, or at a leaf inside that key's group
     * ({@code Criteria.<Key>.Amount}), lands under the key the file spells: the owner's entry's, the entry in force's or
     * the layer under it's (any case, underscores or none), else the first of {@code knownKeys} (a currency store's
     * ids) that spells alike, else the key as written.
     */
    @Nonnull
    public static OwnerLift respelled(@Nonnull String mapPath, @Nonnull Supplier<? extends Collection<String>> knownKeys) {
        String prefix = mapPath + ".";
        return new OwnerLift() {
            @Override
            public void lift(@Nonnull JsonObject entry) {
                JsonObject map = objectAt(entry, mapPath);
                if (map == null) {
                    return;
                }
                JsonObject spelt = new JsonObject();
                for (Map.Entry<String, JsonElement> key : map.entrySet()) {
                    String spelling = spelling(key.getKey());
                    if (!spelt.has(spelling)) {
                        spelt.add(spelling, key.getValue());
                    }
                }
                put(entry, mapPath, spelt);
            }

            @Override
            public boolean owns(@Nonnull String path) {
                return path.startsWith(prefix) && path.length() > prefix.length();
            }

            @Override
            @Nonnull
            public Map<String, Object> lower(@Nonnull String path, @Nullable Object value, @Nonnull Entry entry) {
                String rest = path.substring(prefix.length());
                int dot = rest.indexOf('.');
                String written = dot < 0 ? rest : rest.substring(0, dot);
                String tail = dot < 0 ? "" : rest.substring(dot);
                String key = matchKey(written, objectAt(entry.owner(), mapPath), objectAt(entry.inForce(), mapPath),
                        objectAt(entry.below(), mapPath));
                if (key == null) {
                    Collection<String> known = knownKeys.get();
                    if (known != null) {
                        for (String candidate : known) {
                            if (candidate != null && spelling(candidate).equalsIgnoreCase(written)) {
                                key = candidate;
                                break;
                            }
                        }
                    }
                }
                Map<String, Object> out = new LinkedHashMap<>();
                out.put(prefix + (key == null ? written : key) + tail, value);
                return out;
            }
        };
    }

    /**
     * The map at {@code mapPath} read as one list of words at {@code formPath}, {@code key=value} for each key, the
     * value its own (or, with a {@code leaf}, the leaf of that name inside each key's group: a kind's {@code Max}).
     * A write puts back each word that reads otherwise than the layer under the owner's (a number typed like the value
     * it replaces, so a whole-number leaf stays whole), takes the owner's word out where a word matches it, and takes
     * out every key the owner's entry writes that the words leave out; a key left out keeps the packs' value. A word
     * that is not {@code key=value}, or a decimal over a whole-number value, refuses the write.
     */
    @Nonnull
    public static OwnerLift mapWords(@Nonnull String formPath, @Nonnull String mapPath, @Nullable String leaf) {
        return words(formPath,
                entry -> {
                    JsonObject map = objectAt(entry, mapPath);
                    if (map == null) {
                        return null;
                    }
                    List<String> out = new ArrayList<>();
                    for (Map.Entry<String, JsonElement> key : map.entrySet()) {
                        if (OwnerFiles.isReservedKey(key.getKey())) {
                            continue; // a $Comment inside the map is the author's note, never a key
                        }
                        JsonElement value = leaf == null ? key.getValue()
                                : key.getValue().isJsonObject() ? key.getValue().getAsJsonObject().get(leaf) : null;
                        String text = text(value);
                        if (text != null) {
                            out.add(key.getKey() + "=" + text);
                        }
                    }
                    return out;
                },
                (words, entry) -> {
                    JsonObject owner = objectAt(entry.owner(), mapPath);
                    JsonObject inForce = objectAt(entry.inForce(), mapPath);
                    JsonObject below = objectAt(entry.below(), mapPath);
                    Map<String, Object> out = new LinkedHashMap<>();
                    if (words == null) {
                        if (leaf == null) {
                            out.put(mapPath, null);
                        } else if (owner != null) {
                            for (String key : owner.keySet()) {
                                if (!OwnerFiles.isReservedKey(key)) {
                                    out.put(mapPath + "." + key + "." + leaf, null);
                                }
                            }
                        }
                        return out;
                    }
                    List<String> kept = new ArrayList<>();
                    for (String word : words) {
                        int eq = word.indexOf('=');
                        String written = eq <= 0 ? "" : word.substring(0, eq).trim();
                        String raw = eq < 0 ? "" : word.substring(eq + 1).trim();
                        if (written.isEmpty() || raw.isEmpty()) {
                            throw new IllegalArgumentException("'" + word + "' is not a key, an equals sign and a value");
                        }
                        String key = matchKey(written, owner, inForce, below);
                        key = key == null ? written : key;
                        String path = mapPath + "." + key + (leaf == null ? "" : "." + leaf);
                        JsonElement under = leafOf(below, key, leaf);
                        JsonElement sample = under != null ? under : leafOf(inForce, key, leaf);
                        Object typed = typedLike(raw, sample);
                        out.put(path, sameValue(typed, under) ? null : typed);
                        kept.add(key.toLowerCase(Locale.ROOT));
                    }
                    if (owner != null) {
                        for (String key : owner.keySet()) {
                            if (!OwnerFiles.isReservedKey(key) && !kept.contains(key.toLowerCase(Locale.ROOT))) {
                                out.put(mapPath + "." + key + (leaf == null ? "" : "." + leaf), null);
                            }
                        }
                    }
                    return out;
                });
    }

    /**
     * One factor formula of an entry ({@code Base} plus weighted {@code Factors} terms, the shape every
     * {@code FactorFormula} leaf writes: a roll's {@code Chance}, a gather shape's {@code Count}, a station's per-worker
     * {@code Within}) as one list of words at {@code formPath}: {@code Base=<n>} and one {@code <name>=<weight>} for each
     * weighted term, a term named by its {@code Param} (else its {@code Factor}). A term the packs do not write cannot be
     * added, since which factor counts is the pack's to name, and a formula no layer writes cannot be started here. The
     * write puts the whole formula back with the changed numbers only when it reads otherwise than the layer under the
     * owner's word; a Reset takes the owner's formula out.
     *
     * @param leaf the dotted path of the formula inside an entry ({@code Work.Carry.Within}, {@code Count})
     */
    @Nonnull
    public static OwnerLift formula(@Nonnull String formPath, @Nonnull String leaf) {
        return words(formPath,
                entry -> {
                    JsonObject formula = objectAt(entry, leaf);
                    if (formula == null) {
                        return null;
                    }
                    List<String> out = new ArrayList<>();
                    String base = text(formula.get("Base"));
                    out.add("Base=" + (base == null ? "0" : base));
                    JsonElement terms = formula.get("Factors");
                    if (terms != null && terms.isJsonArray()) {
                        for (JsonElement term : terms.getAsJsonArray()) {
                            String name = term.isJsonObject() ? termName(term.getAsJsonObject()) : null;
                            if (name != null) {
                                String weight = text(term.getAsJsonObject().get("Weight"));
                                out.add(name + "=" + (weight == null ? "1" : weight));
                            }
                        }
                    }
                    return out;
                },
                (words, entry) -> {
                    Map<String, Object> out = new LinkedHashMap<>();
                    if (words == null || words.isEmpty()) {
                        out.put(leaf, null);
                        return out;
                    }
                    JsonObject own = objectAt(entry.owner(), leaf);
                    JsonObject start = own != null ? own : objectAt(entry.below(), leaf);
                    if (start == null) {
                        throw new IllegalArgumentException("has no " + leaf + " to change: the packs' file starts it");
                    }
                    JsonObject formula = start.deepCopy();
                    for (String word : words) {
                        int eq = word.lastIndexOf('=');
                        String name = eq <= 0 ? "" : word.substring(0, eq).trim();
                        String raw = eq < 0 ? "" : word.substring(eq + 1).trim();
                        if (name.isEmpty() || raw.isEmpty()) {
                            throw new IllegalArgumentException("'" + word
                                    + "' is not Base or a factor's name, an equals sign and a number");
                        }
                        double value = wordNumber(raw, word);
                        if ("Base".equalsIgnoreCase(name)) {
                            formula.add("Base", new JsonPrimitive(value));
                            continue;
                        }
                        JsonObject term = termNamed(formula.get("Factors"), name);
                        if (term == null) {
                            throw new IllegalArgumentException("has no factor named '" + name
                                    + "': a factor can be changed here, not added");
                        }
                        term.add("Weight", new JsonPrimitive(value));
                    }
                    JsonObject below = objectAt(entry.below(), leaf);
                    out.put(leaf, below != null && below.equals(formula) ? null : javaValue(formula));
                    return out;
                });
    }

    /**
     * The weights of a factor formula's terms alone ({@link #formula}'s words without {@code Base}), for a form that
     * edits the {@code Base} as a number field of its own: one {@code <name>=<weight>} word for each weighted term, a
     * write putting back only the {@code Factors} list (so a {@code Base} saved beside it never collides), with the
     * changed weights, when it reads otherwise than the layer under the owner's word. A term cannot be added.
     */
    @Nonnull
    public static OwnerLift formulaWeights(@Nonnull String formPath, @Nonnull String leaf) {
        String factorsPath = leaf + ".Factors";
        return words(formPath,
                entry -> {
                    JsonElement terms = elementAt(entry, factorsPath);
                    if (terms == null || !terms.isJsonArray()) {
                        return null;
                    }
                    List<String> out = new ArrayList<>();
                    for (JsonElement term : terms.getAsJsonArray()) {
                        String name = term.isJsonObject() ? termName(term.getAsJsonObject()) : null;
                        if (name != null) {
                            String weight = text(term.getAsJsonObject().get("Weight"));
                            out.add(name + "=" + (weight == null ? "1" : weight));
                        }
                    }
                    return out.isEmpty() ? null : out;
                },
                (words, entry) -> {
                    Map<String, Object> out = new LinkedHashMap<>();
                    if (words == null || words.isEmpty()) {
                        out.put(factorsPath, null);
                        return out;
                    }
                    JsonElement own = elementAt(entry.owner(), factorsPath);
                    JsonElement start = own != null && own.isJsonArray() ? own : elementAt(entry.below(), factorsPath);
                    if (start == null || !start.isJsonArray()) {
                        throw new IllegalArgumentException("has no factors in " + leaf + " to change: the packs' file "
                                + "names them");
                    }
                    JsonArray terms = start.getAsJsonArray().deepCopy();
                    for (String word : words) {
                        int eq = word.lastIndexOf('=');
                        String name = eq <= 0 ? "" : word.substring(0, eq).trim();
                        String raw = eq < 0 ? "" : word.substring(eq + 1).trim();
                        if (name.isEmpty() || raw.isEmpty()) {
                            throw new IllegalArgumentException("'" + word + "' is not a factor's name, an equals sign "
                                    + "and a number");
                        }
                        JsonObject term = termNamed(terms, name);
                        if (term == null) {
                            throw new IllegalArgumentException("has no factor named '" + name
                                    + "': a factor can be changed here, not added");
                        }
                        term.add("Weight", new JsonPrimitive(wordNumber(raw, word)));
                    }
                    JsonElement below = elementAt(entry.below(), factorsPath);
                    out.put(factorsPath, below != null && below.equals(terms) ? null : javaValue(terms));
                    return out;
                });
    }

    /** A formula term's name: its {@code Param}, else its {@code Factor}. */
    @Nullable
    private static String termName(@Nonnull JsonObject term) {
        String param = text(term.get("Param"));
        if (param != null && !param.isBlank()) {
            return param.trim();
        }
        String factor = text(term.get("Factor"));
        return factor == null || factor.isBlank() ? null : factor.trim();
    }

    /** The term {@code name} names (any case), the live object inside {@code terms}, or null. */
    @Nullable
    private static JsonObject termNamed(@Nullable JsonElement terms, @Nonnull String name) {
        if (terms == null || !terms.isJsonArray()) {
            return null;
        }
        for (JsonElement term : terms.getAsJsonArray()) {
            if (term.isJsonObject()) {
                String own = termName(term.getAsJsonObject());
                if (own != null && own.equalsIgnoreCase(name)) {
                    return term.getAsJsonObject();
                }
            }
        }
        return null;
    }

    private static double wordNumber(@Nonnull String raw, @Nonnull String word) {
        try {
            double value = Double.parseDouble(raw);
            if (!Double.isFinite(value)) {
                throw new NumberFormatException(raw);
            }
            return value;
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("'" + word + "' has '" + raw + "', which is not a number");
        }
    }

    /**
     * A list of words at {@code formPath}: {@code read} lifts an entry to its words (null to add nothing), and
     * {@code write} lowers the words a form wrote (null for a Reset) into the file's leaves, throwing
     * {@link IllegalArgumentException} to refuse the write.
     */
    @Nonnull
    public static OwnerLift words(@Nonnull String formPath, @Nonnull Function<JsonObject, List<String>> read,
            @Nonnull BiFunction<List<String>, OwnerLift.Entry, Map<String, Object>> write) {
        return new OwnerLift() {
            @Override
            public void lift(@Nonnull JsonObject entry) {
                List<String> words;
                try {
                    words = read.apply(entry);
                } catch (RuntimeException e) {
                    return;
                }
                if (words == null) {
                    return;
                }
                JsonArray array = new JsonArray();
                words.forEach(array::add);
                put(entry, formPath, array);
            }

            @Override
            public boolean owns(@Nonnull String path) {
                return formPath.equals(path);
            }

            @Override
            @Nonnull
            public Map<String, Object> lower(@Nonnull String path, @Nullable Object value, @Nonnull Entry entry) {
                Map<String, Object> out = write.apply(value == null ? null : wordsOf(value), entry);
                return out == null ? Map.of() : out;
            }
        };
    }

    // ==================== shared helpers ====================

    /**
     * A map key as a form path may spell it: without its underscores and hyphens ({@code Life_Essence} reads
     * {@code LifeEssence}, {@code kill-entity} reads {@code killentity}).
     */
    @Nonnull
    public static String spelling(@Nonnull String key) {
        return key.replace("_", "").replace("-", "");
    }

    /** A form's value for a list of words (a list, or text split on commas), trimmed, blanks left out. */
    @Nonnull
    public static List<String> wordsOf(@Nullable Object value) {
        List<String> out = new ArrayList<>();
        if (value instanceof List<?> list) {
            for (Object item : list) {
                if (item != null && !String.valueOf(item).isBlank()) {
                    out.add(String.valueOf(item).trim());
                }
            }
        } else if (value != null) {
            for (String part : String.valueOf(value).split(",")) {
                if (!part.isBlank()) {
                    out.add(part.trim());
                }
            }
        }
        return out;
    }

    /** The object at a dotted path inside {@code root}, or null when absent or not an object. */
    @Nullable
    public static JsonObject objectAt(@Nullable JsonObject root, @Nonnull String path) {
        JsonElement found = elementAt(root, path);
        return found != null && found.isJsonObject() ? found.getAsJsonObject() : null;
    }

    /** The element at a dotted path inside {@code root}, or null when absent. */
    @Nullable
    public static JsonElement elementAt(@Nullable JsonObject root, @Nonnull String path) {
        JsonElement cursor = root;
        for (String part : path.split("\\.")) {
            if (cursor == null || !cursor.isJsonObject()) {
                return null;
            }
            cursor = cursor.getAsJsonObject().get(part);
        }
        return cursor == null || cursor.isJsonNull() ? null : cursor;
    }

    /** Set {@code value} at a dotted path inside {@code root}, making the objects on the way. */
    public static void put(@Nonnull JsonObject root, @Nonnull String path, @Nonnull JsonElement value) {
        String[] parts = path.split("\\.");
        JsonObject cursor = root;
        for (int i = 0; i < parts.length - 1; i++) {
            JsonElement next = cursor.get(parts[i]);
            if (next == null || !next.isJsonObject()) {
                JsonObject made = new JsonObject();
                cursor.add(parts[i], made);
                cursor = made;
            } else {
                cursor = next.getAsJsonObject();
            }
        }
        cursor.add(parts[parts.length - 1], value);
    }

    /** A primitive's text as a word shows it ({@code 25}, {@code 1.5}, {@code true}, a string as written), else null. */
    @Nullable
    public static String text(@Nullable JsonElement value) {
        if (value == null || !value.isJsonPrimitive()) {
            return null;
        }
        JsonPrimitive primitive = value.getAsJsonPrimitive();
        if (primitive.isNumber()) {
            Number number = primitive.getAsNumber();
            if (number instanceof Integer || number instanceof Long) {
                return String.valueOf(number);
            }
            double d = number.doubleValue();
            return Double.isFinite(d) ? BigDecimal.valueOf(d).stripTrailingZeros().toPlainString() : null;
        }
        return primitive.getAsString();
    }

    /**
     * A JSON value as the plain value an editor shows and a writer takes: a Boolean, an Integer or a Long for a whole
     * number held as one, a Double for any other number, a String, a List or a Map of those; null for none.
     */
    @Nullable
    public static Object javaValue(@Nullable JsonElement value) {
        if (value == null || value.isJsonNull()) {
            return null;
        }
        if (value.isJsonArray()) {
            List<Object> out = new ArrayList<>();
            for (JsonElement item : value.getAsJsonArray()) {
                Object plain = javaValue(item);
                if (plain != null) {
                    out.add(plain);
                }
            }
            return out;
        }
        if (value.isJsonObject()) {
            Map<String, Object> out = new LinkedHashMap<>();
            for (Map.Entry<String, JsonElement> entry : value.getAsJsonObject().entrySet()) {
                Object plain = javaValue(entry.getValue());
                if (plain != null) {
                    out.put(entry.getKey(), plain);
                }
            }
            return out;
        }
        JsonPrimitive primitive = value.getAsJsonPrimitive();
        if (primitive.isBoolean()) {
            return primitive.getAsBoolean();
        }
        if (primitive.isNumber()) {
            Number number = primitive.getAsNumber();
            if (number instanceof Integer || number instanceof Long || number instanceof Double) {
                return number;
            }
            String spelt = number.toString();
            if (spelt.indexOf('.') < 0 && spelt.indexOf('e') < 0 && spelt.indexOf('E') < 0) {
                long whole = number.longValue();
                return whole == (int) whole ? (Object) (int) whole : (Object) whole;
            }
            return number.doubleValue();
        }
        return primitive.getAsString();
    }

    /** {@code value} encoded through {@code codec} as a JSON object, or null when there is none. */
    @Nullable
    public static <T> JsonObject encoded(@Nullable T value, @Nonnull Codec<T> codec) {
        if (value == null) {
            return null;
        }
        BsonValue encoded = codec.encode(value, new ExtraInfo());
        JsonElement json = json(encoded);
        return json.isJsonObject() ? json.getAsJsonObject() : null;
    }

    /** A BSON value as JSON, each number keeping its own type. */
    @Nonnull
    public static JsonElement json(@Nullable BsonValue value) {
        if (value == null || value.isNull()) {
            return JsonNull.INSTANCE;
        }
        if (value.isDocument()) {
            JsonObject out = new JsonObject();
            for (Map.Entry<String, BsonValue> entry : value.asDocument().entrySet()) {
                out.add(entry.getKey(), json(entry.getValue()));
            }
            return out;
        }
        if (value.isArray()) {
            JsonArray out = new JsonArray();
            for (BsonValue item : value.asArray()) {
                out.add(json(item));
            }
            return out;
        }
        if (value.isBoolean()) {
            return new JsonPrimitive(value.asBoolean().getValue());
        }
        if (value.isInt32()) {
            return new JsonPrimitive(value.asInt32().getValue());
        }
        if (value.isInt64()) {
            return new JsonPrimitive(value.asInt64().getValue());
        }
        if (value.isDouble()) {
            return new JsonPrimitive(value.asDouble().getValue());
        }
        if (value.isString()) {
            return new JsonPrimitive(value.asString().getValue());
        }
        return JsonNull.INSTANCE;
    }

    // ==================== internals ====================

    private static void liftAll(@Nonnull List<OwnerLift> lifts, @Nonnull JsonObject entry) {
        for (OwnerLift lift : lifts) {
            try {
                lift.lift(entry);
            } catch (RuntimeException e) {
                SafeLog.warn("[owner] an owner file entry could not be read the way its form reads it: "
                        + e.getMessage());
            }
        }
    }

    /**
     * {@code leaves} as the file takes them: each one a lift owns lowered through it, the rest as given; null (nothing
     * written) when a lift refuses one.
     */
    @Nullable
    private static <T> Map<String, Object> lower(@Nonnull List<OwnerLift> lifts, @Nonnull Path file,
            @Nonnull String id, @Nonnull Map<String, Object> leaves, @Nonnull OwnerEntryStore<T> store,
            @Nonnull Codec<T> codec) {
        return lower(lifts, id, leaves, () -> new OwnerLift.Entry(ownerEntry(file, id),
                orEmpty(encoded(store.resolve(id.trim()), codec)),
                orEmpty(encoded(store.resolveBelowOwner(id.trim()), codec))));
    }

    /** {@link #lower(List, Path, String, Map, OwnerEntryStore, Codec)} with the entry a lift reads asked of {@code entryOf}. */
    @Nullable
    private static Map<String, Object> lower(@Nonnull List<OwnerLift> lifts, @Nonnull String id,
            @Nonnull Map<String, Object> leaves, @Nonnull Supplier<OwnerLift.Entry> entryOf) {
        Map<String, Object> out = new LinkedHashMap<>();
        OwnerLift.Entry entry = null;
        for (Map.Entry<String, Object> leaf : leaves.entrySet()) {
            OwnerLift lift = owning(lifts, leaf.getKey());
            if (lift == null) {
                out.put(leaf.getKey(), leaf.getValue());
                continue;
            }
            if (entry == null) {
                entry = entryOf.get();
            }
            try {
                for (Map.Entry<String, Object> lowered : lift.lower(leaf.getKey(), leaf.getValue(), entry).entrySet()) {
                    // A carried value never replaces what another leaf wrote at its path, whichever came first.
                    if (!(lowered.getValue() instanceof OwnerLift.Carry) || !out.containsKey(lowered.getKey())) {
                        out.put(lowered.getKey(), lowered.getValue());
                    }
                }
            } catch (IllegalArgumentException refused) {
                SafeLog.warn("[owner] " + id + " was not written: " + leaf.getKey() + " " + refused.getMessage());
                return null;
            }
        }
        // A path that only a carried value reached is written as that value.
        out.replaceAll((path, value) -> OwnerLift.Carry.plain(value));
        return out;
    }

    /** The lift of {@code lifts} that owns {@code path}, the first listed, or null. */
    @Nullable
    private static OwnerLift owning(@Nonnull List<OwnerLift> lifts, @Nonnull String path) {
        for (OwnerLift candidate : lifts) {
            if (candidate.owns(path)) {
                return candidate;
            }
        }
        return null;
    }

    /** The owner's own entry for {@code id} in {@code file} (any case), as written; empty when there is none. */
    @Nonnull
    private static JsonObject ownerEntry(@Nonnull Path file, @Nonnull String id) {
        try {
            if (Files.isDirectory(file)) {
                return folderEntry(file, id);
            }
            return entryIn(fileRoot(file), id);
        } catch (Exception unreadable) {
            // The writer refuses a file it cannot read; an empty entry stands here.
            return new JsonObject();
        }
    }

    /** The owner's file as written, its root object; empty when there is none, or it is blank or not an object. */
    @Nonnull
    private static JsonObject fileRoot(@Nonnull Path file) throws java.io.IOException {
        if (!Files.isRegularFile(file)) {
            return new JsonObject();
        }
        String body = Files.readString(file, StandardCharsets.UTF_8);
        if (body.isBlank()) {
            return new JsonObject();
        }
        JsonElement root = JsonParser.parseString(body);
        return root.isJsonObject() ? root.getAsJsonObject() : new JsonObject();
    }

    /** The entry {@code id} names in {@code root} (any case, never a reserved key); empty when there is none. */
    @Nonnull
    private static JsonObject entryIn(@Nonnull JsonObject root, @Nonnull String id) {
        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            if (!OwnerFiles.isReservedKey(entry.getKey()) && entry.getKey().equalsIgnoreCase(id.trim())
                    && entry.getValue().isJsonObject()) {
                return entry.getValue().getAsJsonObject();
            }
        }
        return new JsonObject();
    }

    /**
     * The owner's entry for {@code id} in an owner FOLDER (one {@code <Id>.json} per entry, the quests'): that file's
     * whole body, found without regard to case; empty when there is none or it is not an object.
     */
    @Nonnull
    private static JsonObject folderEntry(@Nonnull Path folder, @Nonnull String id) throws java.io.IOException {
        String wanted = id.trim() + ".json";
        try (java.util.stream.Stream<Path> files = Files.list(folder)) {
            for (Path candidate : files.toList()) {
                if (Files.isRegularFile(candidate) && candidate.getFileName().toString().equalsIgnoreCase(wanted)) {
                    JsonElement root = JsonParser.parseString(Files.readString(candidate, StandardCharsets.UTF_8));
                    return root.isJsonObject() ? root.getAsJsonObject() : new JsonObject();
                }
            }
        }
        return new JsonObject();
    }

    @Nonnull
    private static JsonObject orEmpty(@Nullable JsonObject value) {
        return value == null ? new JsonObject() : value;
    }

    /** The key of the first of {@code maps} that spells {@code written} alike (underscores and case aside), or null. */
    @Nullable
    private static String matchKey(@Nonnull String written, @Nullable JsonObject... maps) {
        for (JsonObject map : maps) {
            if (map != null) {
                for (String key : map.keySet()) {
                    if (spelling(key).equalsIgnoreCase(spelling(written))) {
                        return key;
                    }
                }
            }
        }
        return null;
    }

    @Nullable
    private static JsonElement leafOf(@Nullable JsonObject map, @Nonnull String key, @Nullable String leaf) {
        JsonElement value = map == null ? null : map.get(key);
        if (leaf != null) {
            value = value != null && value.isJsonObject() ? value.getAsJsonObject().get(leaf) : null;
        }
        return value == null || value.isJsonNull() ? null : value;
    }

    /**
     * {@code raw} typed like {@code sample}: a whole number over a whole-number value (a decimal refused), a decimal
     * over any other number, true or false over a switch, text over text; with no sample, a switch word, a whole
     * number, a decimal or else text.
     */
    @Nonnull
    static Object typedLike(@Nonnull String raw, @Nullable JsonElement sample) {
        Object plain = javaValue(sample);
        if (plain instanceof Boolean) {
            if ("true".equalsIgnoreCase(raw) || "false".equalsIgnoreCase(raw)) {
                return Boolean.parseBoolean(raw.toLowerCase(Locale.ROOT));
            }
            throw new IllegalArgumentException("'" + raw + "' is not true or false");
        }
        if (plain instanceof Integer || plain instanceof Long) {
            try {
                long whole = Long.parseLong(raw);
                return whole == (int) whole ? (Object) (int) whole : (Object) whole;
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("'" + raw + "' is not a whole number");
            }
        }
        if (plain instanceof Number) {
            try {
                double d = Double.parseDouble(raw);
                if (!Double.isFinite(d)) {
                    throw new IllegalArgumentException("'" + raw + "' is not a number");
                }
                return d;
            } catch (NumberFormatException e) {
                throw new IllegalArgumentException("'" + raw + "' is not a number");
            }
        }
        if (plain instanceof String) {
            return raw;
        }
        if ("true".equalsIgnoreCase(raw) || "false".equalsIgnoreCase(raw)) {
            return Boolean.parseBoolean(raw.toLowerCase(Locale.ROOT));
        }
        try {
            long whole = Long.parseLong(raw);
            return whole == (int) whole ? (Object) (int) whole : (Object) whole;
        } catch (NumberFormatException notWhole) {
            try {
                double d = Double.parseDouble(raw);
                return Double.isFinite(d) ? (Object) d : raw;
            } catch (NumberFormatException notNumber) {
                return raw;
            }
        }
    }

    /** Does {@code typed} read as {@code under} (numbers by value, text exactly)? False when there is nothing under. */
    static boolean sameValue(@Nullable Object typed, @Nullable JsonElement under) {
        Object plain = javaValue(under);
        if (typed == null || plain == null) {
            return false;
        }
        if (typed instanceof Number a && plain instanceof Number b) {
            return Double.compare(a.doubleValue(), b.doubleValue()) == 0;
        }
        return typed.equals(plain);
    }
}
