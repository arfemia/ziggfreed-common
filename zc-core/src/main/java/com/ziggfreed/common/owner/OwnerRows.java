package com.ziggfreed.common.owner;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDocument;
import org.bson.BsonValue;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;
import com.ziggfreed.common.util.SafeLog;

/**
 * The rows kind: a list of rows inside the entries of a keyed owner file, edited one row at a time by the ordinary
 * owner form of the Entries shape. {@link #over} derives a binding from a keyed one and the dotted path of an array of
 * objects inside each of its entries; {@link OwnerFileBindings#find} builds it for any id spelt
 * {@code <binding id>#<List.Path>}, so a form is data only.
 *
 * <p><b>Ids.</b> Row k (1 based, as the list reads now) of the entry {@code Epic} is the entry {@code Epic_01} (two
 * digits at least, so the rows sort in order; three where two would spell another entry's own id, so {@code Tier_002}
 * beside an entry {@code Tier_02}). The form's paths are paths inside the row, and one synthetic path,
 * {@link #POSITION}, moves the row to that place. A typed id naming a parent entry ({@code Epic}) appends a row.
 *
 * <p><b>A map of rows.</b> One segment of the list path may be {@value #EACH_KEY}, every key of the map there: a gear
 * set tier's {@code StatModifiers.*} is a list of rows under each stat. Row k under the key {@code Max_Health} of the
 * entry {@code Kit_01} is {@code Kit_01_Max_Health_01}; a typed {@code Kit_01_Max_Health} appends a row under that key
 * (a new key too, which the store's codec then reads or refuses).
 *
 * <p><b>Nesting.</b> A derived binding is keyed too, so its rows may hold rows of their own:
 * {@code ziggfreedcommon/gear-sets.json#Bonuses#StatModifiers.*} is the stat rows of each tier row of each set. A write
 * at any depth reaches the file as one write of the outermost list.
 *
 * <p><b>Writes.</b> An array replaces wholesale in every owner layer, so a row write reads the list in force (the
 * owner's raw rows, else the packs'), changes the one row and writes the whole list as the owner's leaf of the parent
 * entry, through the parent's own entry writer, after the parent store's codec has accepted the entry with that list.
 * A null leaf puts the row's path back to the packs' row it is (or removes it where that row has none). Nothing else of
 * the entry or the file moves.
 *
 * <p><b>Which row is which.</b> In the same write the file's reserved {@value #IDENTITY_KEY} object keeps, for each
 * written list, each row's place in the packs' list (0 for a row the owner added), a print of that pack row and a
 * print of the list as written ({@code $Rows.<entry>.<List.Path>}: {@code Rows}, {@code Packs}, {@code List}). A list
 * that no longer reads as written (changed by hand) is taken by its places; a pack row that moved is found again by
 * its print; and a pack row that changed or went keeps its place but has no pack row behind it, so its Reset refuses
 * rather than copy another row.
 */
@Internal
public final class OwnerRows {

    /** Separates the parent binding's id from the list's path in a derived binding's id. */
    public static final char MARK = '#';

    /** The synthetic row path that moves a row to a place in the list (1 is first). */
    public static final String POSITION = "Position";

    /** The list path segment that reads every key of the map at that place. */
    public static final String EACH_KEY = "*";

    /** The key of the file's top-level reserved object holding each written list's row identity. */
    public static final String IDENTITY_KEY = "$Rows";

    /** The most rows a list may hold, since a row's id carries two digits. */
    public static final int MAX_ROWS = 99;

    private OwnerRows() {
    }

    /** Is {@code binding} one {@link #over} derived? */
    public static boolean isDerived(@Nullable OwnerFileBinding binding) {
        return binding != null && binding.id().indexOf(MARK) > 0;
    }

    /**
     * The derived binding for {@code id} ({@code <binding id>#<List.Path>}, the binding id itself possibly derived) over
     * the keyed binding it names, or null when {@code id} names no list, the parent is not registered or not keyed, or
     * the path is no dotted path.
     */
    @Nullable
    public static OwnerFileBinding derive(@Nonnull String id) {
        int at = id.lastIndexOf(MARK);
        if (at <= 0 || at == id.length() - 1) {
            return null;
        }
        OwnerFileBinding parent = OwnerFileBindings.find(id.substring(0, at));
        String path = id.substring(at + 1).trim();
        if (parent == null || !parent.keyed() || Shape.of(path) == null) {
            return null;
        }
        return over(parent, path);
    }

    /** The binding of the rows of the list at {@code listPath} inside each entry of the keyed {@code parent}. */
    @Nonnull
    public static OwnerFileBinding over(@Nonnull OwnerFileBinding parent, @Nonnull String listPath) {
        Shape shape = Shape.of(listPath);
        if (shape == null) {
            throw new IllegalArgumentException("not a list path: " + listPath);
        }
        return OwnerFileBinding.builder(parent.id() + MARK + listPath, parent::file)
                .reload(parent::reload)
                .below((entry, path) -> below(parent, shape, entry, path))
                .entries(new RowEntries(parent, shape))
                .view(root -> view(parent, shape, root))
                .build();
    }

    /**
     * The id of the row {@code rowId} moved to 1-based {@code position} of its list (held to the list's length), or
     * null when {@code rowId} is no row of {@code derived}.
     */
    @Nullable
    public static String movedId(@Nonnull OwnerFileBinding derived, @Nonnull String rowId, int position) {
        OwnerFileBinding parent = parentOf(derived);
        Shape shape = shapeOf(derived);
        if (parent == null || shape == null) {
            return null;
        }
        Ref ref = parse(parent, shape, rowId);
        if (ref == null || ref.index() < 1) {
            return null;
        }
        int size = state(parent, ref.parent(), ref.list(shape)).rows().size();
        if (size < 1) {
            return null;
        }
        return rowId(taken(parent), ref.parent(), ref.key(), Math.max(1, Math.min(position, size)));
    }

    /** Does the list {@code typedId} appends to (a parent entry, or a parent's key in a map of rows) hold the most rows? */
    public static boolean full(@Nonnull OwnerFileBinding derived, @Nonnull String typedId) {
        OwnerFileBinding parent = parentOf(derived);
        Shape shape = shapeOf(derived);
        if (parent == null || shape == null) {
            return false;
        }
        Ref ref = parse(parent, shape, typedId);
        return ref != null && state(parent, ref.parent(), ref.list(shape)).rows().size() >= MAX_ROWS;
    }

    @Nullable
    private static OwnerFileBinding parentOf(@Nonnull OwnerFileBinding derived) {
        int at = derived.id().lastIndexOf(MARK);
        return at <= 0 ? null : OwnerFileBindings.find(derived.id().substring(0, at));
    }

    @Nullable
    private static Shape shapeOf(@Nonnull OwnerFileBinding derived) {
        int at = derived.id().lastIndexOf(MARK);
        return at <= 0 ? null : Shape.of(derived.id().substring(at + 1));
    }

    // ==================== the list's shape ====================

    /**
     * Where the rows sit inside an entry: a plain list ({@code mapPath} null), or the list under each key of a map
     * ({@code <mapPath>.*.<tail>}).
     */
    private record Shape(@Nonnull String listPath, @Nullable String mapPath, @Nonnull String tail) {

        @Nullable
        static Shape of(@Nullable String path) {
            if (path == null || path.isBlank()) {
                return null;
            }
            String[] parts = path.trim().split("\\.", -1);
            int star = -1;
            for (int i = 0; i < parts.length; i++) {
                if (EACH_KEY.equals(parts[i])) {
                    if (star >= 0 || i == 0) {
                        return null;
                    }
                    star = i;
                }
            }
            String plain = path.trim().replace(EACH_KEY, "Key");
            if (!AbstractKeyedAssetConfig.isOwnerLeafPath(plain)) {
                return null;
            }
            if (star < 0) {
                return new Shape(path.trim(), null, "");
            }
            return new Shape(path.trim(), String.join(".", Arrays.copyOfRange(parts, 0, star)),
                    String.join(".", Arrays.copyOfRange(parts, star + 1, parts.length)));
        }

        boolean mapped() {
            return mapPath != null;
        }

        /** The list's own path for the map key {@code key} (the plain path for a plain list). */
        @Nonnull
        String list(@Nullable String key) {
            if (mapPath == null || key == null) {
                return listPath;
            }
            return mapPath + "." + key + (tail.isEmpty() ? "" : "." + tail);
        }
    }

    // ==================== reading ====================

    /** A row as one entry names it: the parent's id, the map key (null for a plain list) and the place (0 appends). */
    private record Ref(@Nonnull String parent, @Nullable String key, int index) {

        @Nonnull
        String list(@Nonnull Shape shape) {
            return shape.list(key);
        }
    }

    /** One row's identity: its place in the packs' list (0 for an added row) and that pack row's print (null unknown). */
    private record Ident(int place, @Nullable String print) {
    }

    /**
     * One entry's list as it stands: its rows (the owner's own raw rows when the owner wrote the list, else the packs'),
     * each row's identity, and the packs' rows.
     */
    private record State(@Nonnull List<JsonObject> rows, @Nonnull List<Ident> identity, boolean ownerWritten,
            @Nonnull List<JsonObject> pack) {

        int packPlace(int index) {
            return index >= 1 && index <= identity.size() ? identity.get(index - 1).place() : 0;
        }

        /** The packs' row the row at {@code index} is, or null for an added row or one whose pack row is gone. */
        @Nullable
        JsonObject packRow(int index) {
            if (index < 1 || index > identity.size()) {
                return null;
            }
            Ident ident = identity.get(index - 1);
            if (ident.place() < 1 || ident.place() > pack.size()) {
                return null;
            }
            JsonObject row = pack.get(ident.place() - 1);
            return ident.print() == null || ident.print().equals(print(row)) ? row : null;
        }
    }

    /** The parent entry ids, longest first, so a row id finds the longest parent it starts with. */
    @Nonnull
    private static List<String> parentIds(@Nonnull OwnerFileBinding parent) {
        List<String> ids = new ArrayList<>(parent.entryIds());
        ids.sort((a, b) -> Integer.compare(b.length(), a.length()));
        return ids;
    }

    @Nullable
    private static Ref parse(@Nonnull OwnerFileBinding parent, @Nonnull Shape shape, @Nullable String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        String trimmed = id.trim();
        List<String> parents = parentIds(parent);
        if (!shape.mapped()) {
            // An id that is a parent entry as it stands appends a row to it, even when it ends in _<digits>.
            for (String known : parents) {
                if (known.equalsIgnoreCase(trimmed)) {
                    return new Ref(known, null, 0);
                }
            }
            Suffix suffix = Suffix.of(trimmed);
            if (suffix != null) {
                for (String known : parents) {
                    if (known.equalsIgnoreCase(suffix.head())) {
                        return new Ref(known, null, suffix.index());
                    }
                }
            }
            // Only a parent entry in force takes a row: a typed id naming none is never made into an entry here.
            return null;
        }
        for (String known : parents) {
            if (trimmed.length() <= known.length() + 1 || !trimmed.regionMatches(true, 0, known, 0, known.length())
                    || trimmed.charAt(known.length()) != '_') {
                continue;
            }
            String rest = trimmed.substring(known.length() + 1);
            List<String> keys = keysOf(parent, known, shape);
            for (String key : keys) {
                if (key.equalsIgnoreCase(rest)) {
                    return new Ref(known, key, 0);
                }
            }
            Suffix suffix = Suffix.of(rest);
            if (suffix != null) {
                for (String key : keys) {
                    if (key.equalsIgnoreCase(suffix.head())) {
                        return new Ref(known, key, suffix.index());
                    }
                }
                // A key ending in _<digits> that is no row of a key there: never a new key, so a typo makes nothing.
                continue;
            }
            if (AbstractKeyedAssetConfig.isOwnerEntryId(rest)) {
                return new Ref(known, rest, 0);
            }
        }
        return null;
    }

    /** An id's {@code _<digits>} ending (one to four digits) and what comes before it. */
    private record Suffix(@Nonnull String head, int index) {

        @Nullable
        static Suffix of(@Nonnull String id) {
            int us = id.lastIndexOf('_');
            if (us <= 0 || us == id.length() - 1 || id.length() - us > 5) {
                return null;
            }
            String digits = id.substring(us + 1);
            if (!digits.chars().allMatch(Character::isDigit)) {
                return null;
            }
            return new Suffix(id.substring(0, us), Integer.parseInt(digits));
        }
    }

    /** The keys of the map of rows inside {@code parentId} (each holding a list), as the entry in force and the owner spell them. */
    @Nonnull
    private static List<String> keysOf(@Nonnull OwnerFileBinding parent, @Nonnull String parentId, @Nonnull Shape shape) {
        Set<String> out = new LinkedHashSet<>();
        Set<String> folded = new HashSet<>();
        BsonDocument entry = parent.entry(parentId);
        BsonValue map = entry == null || shape.mapPath() == null ? null : bsonAt(entry, shape.mapPath());
        if (map != null && map.isDocument()) {
            for (Map.Entry<String, BsonValue> e : map.asDocument().entrySet()) {
                if (!OwnerFiles.isReservedKey(e.getKey()) && listUnder(e.getValue(), shape.tail())
                        && folded.add(e.getKey().toLowerCase(Locale.ROOT))) {
                    out.add(e.getKey());
                }
            }
        }
        JsonElement own = keyed(ownerRoot(parent), parentId);
        JsonElement ownMap = own != null && own.isJsonObject() && shape.mapPath() != null
                ? OwnerLifts.elementAt(own.getAsJsonObject(), shape.mapPath()) : null;
        if (ownMap != null && ownMap.isJsonObject()) {
            for (Map.Entry<String, JsonElement> e : ownMap.getAsJsonObject().entrySet()) {
                JsonElement list = shape.tail().isEmpty() ? e.getValue()
                        : e.getValue().isJsonObject() ? OwnerLifts.elementAt(e.getValue().getAsJsonObject(), shape.tail())
                                : null;
                if (!OwnerFiles.isReservedKey(e.getKey()) && list != null && list.isJsonArray()
                        && folded.add(e.getKey().toLowerCase(Locale.ROOT))) {
                    out.add(e.getKey());
                }
            }
        }
        return new ArrayList<>(out);
    }

    private static boolean listUnder(@Nullable BsonValue value, @Nonnull String tail) {
        if (value == null) {
            return false;
        }
        BsonValue list = tail.isEmpty() ? value : value.isDocument() ? bsonAt(value.asDocument(), tail) : null;
        return list != null && list.isArray();
    }

    /** The parent's entry ids, lower-cased, for {@link #rowId}. */
    @Nonnull
    private static Set<String> taken(@Nonnull OwnerFileBinding parent) {
        Set<String> out = new HashSet<>();
        for (String id : parent.entryIds()) {
            out.add(id.toLowerCase(Locale.ROOT));
        }
        return out;
    }

    /**
     * The id of row {@code index} of {@code parentId}'s list (under {@code key} for a map of rows), {@code taken} the
     * parent's own entry ids, lower-cased.
     */
    @Nonnull
    private static String rowId(@Nonnull Set<String> taken, @Nonnull String parentId, @Nullable String key, int index) {
        String head = key == null ? parentId : parentId + "_" + key;
        String two = head + "_" + String.format(Locale.ROOT, "%02d", index);
        // Two digits that would spell another entry's own id (which an exact id always means) become three.
        return taken.contains(two.toLowerCase(Locale.ROOT)) ? head + "_" + String.format(Locale.ROOT, "%03d", index)
                : two;
    }

    /** The rows of the list inside {@code entry}, as JSON, an empty object for an item that is no object (a place kept). */
    @Nonnull
    private static List<JsonObject> rowsOf(@Nullable BsonDocument entry, @Nonnull String listPath) {
        List<JsonObject> out = new ArrayList<>();
        BsonValue found = entry == null ? null : bsonAt(entry, listPath);
        if (found != null && found.isArray()) {
            for (BsonValue item : found.asArray()) {
                JsonElement json = OwnerLifts.json(item);
                out.add(json.isJsonObject() ? json.getAsJsonObject() : new JsonObject());
            }
        }
        return out;
    }

    @Nullable
    private static BsonValue bsonAt(@Nonnull BsonDocument document, @Nonnull String path) {
        BsonValue cursor = document;
        for (String part : path.split("\\.")) {
            if (cursor == null || !cursor.isDocument()) {
                return null;
            }
            cursor = cursor.asDocument().get(part);
        }
        return cursor;
    }

    /** The last owner file read, kept while the file is unchanged on disk (its full-precision time and its size). */
    private record Read(@Nonnull Path file, @Nonnull FileTime modified, long size, @Nonnull JsonObject root) {
    }

    private static volatile Read lastRead;

    /**
     * The owner's file root as an editor of {@code parent}'s entries reads it: as written, or through a derived
     * parent's own view (its rows as entries); an empty object when absent, blank or unreadable (the writer refuses
     * those).
     */
    @Nonnull
    private static JsonObject ownerRoot(@Nonnull OwnerFileBinding parent) {
        JsonObject raw = rawRoot(parent.file());
        return isDerived(parent) ? parent.ownerView(raw) : raw;
    }

    @Nonnull
    private static JsonObject rawRoot(@Nonnull Path file) {
        try {
            if (Files.isRegularFile(file)) {
                FileTime modified = Files.getLastModifiedTime(file);
                long size = Files.size(file);
                Read kept = lastRead;
                if (kept != null && kept.file().equals(file) && kept.modified().equals(modified) && kept.size() == size) {
                    return kept.root().deepCopy();
                }
                String body = Files.readString(file, StandardCharsets.UTF_8);
                if (!body.isBlank()) {
                    JsonElement root = JsonParser.parseString(body);
                    if (root.isJsonObject()) {
                        lastRead = new Read(file, modified, size, root.getAsJsonObject().deepCopy());
                        return root.getAsJsonObject();
                    }
                }
            }
        } catch (Exception unreadable) {
            // an unreadable file is never written over, so an empty root stands here
        }
        return new JsonObject();
    }

    /** The value of {@code root}'s key naming {@code key} without regard to case, or null. */
    @Nullable
    private static JsonElement keyed(@Nullable JsonObject root, @Nonnull String key) {
        if (root == null) {
            return null;
        }
        for (Map.Entry<String, JsonElement> e : root.entrySet()) {
            if (e.getKey().equalsIgnoreCase(key)) {
                return e.getValue();
            }
        }
        return null;
    }

    /**
     * The list of {@code parentId} as it stands: the owner's own raw rows (every leaf as written, an unknown one and a
     * {@code $Comment} too) when the owner's file holds the list, else the packs' rows (the layer under the owner,
     * encoded through the store's codec, so nothing a store adds at read time is taken into the owner's list). Each row's
     * identity is what the file's {@value #IDENTITY_KEY} keeps for the list as written, else its place.
     */
    @Nonnull
    private static State state(@Nonnull OwnerFileBinding parent, @Nonnull String parentId, @Nonnull String listPath) {
        BsonDocument below = parent.entryBelow(parentId);
        List<JsonObject> pack = rowsOf(below, listPath);
        JsonObject root = ownerRoot(parent);
        JsonElement entry = keyed(root, parentId);
        JsonElement list = entry != null && entry.isJsonObject() ? OwnerLifts.elementAt(entry.getAsJsonObject(), listPath)
                : null;
        if (list != null && list.isJsonArray()) {
            List<JsonObject> rows = new ArrayList<>();
            for (JsonElement row : list.getAsJsonArray()) {
                rows.add(row.isJsonObject() ? row.getAsJsonObject().deepCopy() : new JsonObject());
            }
            List<Ident> identity = keptIdentity(rawRoot(parent.file()), parentId, listPath, list.getAsJsonArray());
            if (identity == null) {
                identity = new ArrayList<>();
                for (int k = 0; k < rows.size(); k++) {
                    identity.add(k < pack.size() ? new Ident(k + 1, print(pack.get(k))) : new Ident(0, null));
                }
            }
            return new State(rows, followed(identity, pack), true, pack);
        }
        List<JsonObject> rows = below != null ? pack : rowsOf(parent.entry(parentId), listPath);
        List<Ident> identity = new ArrayList<>();
        for (int k = 0; k < rows.size(); k++) {
            identity.add(k < pack.size() ? new Ident(k + 1, print(pack.get(k))) : new Ident(0, null));
        }
        return new State(rows, identity, false, pack);
    }

    /**
     * What {@value #IDENTITY_KEY} keeps for the list, when it was written with exactly the list the file holds now;
     * null when there is none or the list was changed since (by hand), so each row is taken by its place.
     */
    @Nullable
    private static List<Ident> keptIdentity(@Nonnull JsonObject raw, @Nonnull String parentId, @Nonnull String listPath,
            @Nonnull JsonArray list) {
        JsonElement all = raw.get(IDENTITY_KEY);
        JsonElement mine = all != null && all.isJsonObject() ? keyed(all.getAsJsonObject(), parentId) : null;
        JsonElement kept = mine != null && mine.isJsonObject() ? OwnerLifts.elementAt(mine.getAsJsonObject(), listPath)
                : null;
        if (kept == null || !kept.isJsonObject()) {
            return null;
        }
        JsonObject record = kept.getAsJsonObject();
        JsonElement rows = record.get("Rows");
        JsonElement packs = record.get("Packs");
        JsonElement written = record.get("List");
        if (rows == null || !rows.isJsonArray() || rows.getAsJsonArray().size() != list.size() || written == null
                || !written.isJsonPrimitive() || !written.getAsString().equals(print(list))) {
            return null;
        }
        List<Ident> out = new ArrayList<>();
        for (int k = 0; k < list.size(); k++) {
            JsonElement place = rows.getAsJsonArray().get(k);
            JsonElement print = packs != null && packs.isJsonArray() && k < packs.getAsJsonArray().size()
                    ? packs.getAsJsonArray().get(k) : null;
            out.add(new Ident(place.isJsonPrimitive() ? place.getAsInt() : 0,
                    print != null && print.isJsonPrimitive() ? print.getAsString() : null));
        }
        return out;
    }

    /**
     * Each identity checked against the packs' rows as they read now: kept where the pack row at its place is the one
     * it names, moved to the place of the pack row with its print where the packs moved it, else left at its place with
     * no pack row behind it (the packs changed or took that row).
     */
    @Nonnull
    private static List<Ident> followed(@Nonnull List<Ident> identity, @Nonnull List<JsonObject> pack) {
        List<String> prints = new ArrayList<>(pack.size());
        for (JsonObject row : pack) {
            prints.add(print(row));
        }
        Set<Integer> taken = new HashSet<>();
        List<Ident> out = new ArrayList<>(identity.size());
        for (Ident ident : identity) {
            if (ident.place() >= 1 && ident.place() <= prints.size()
                    && (ident.print() == null || ident.print().equals(prints.get(ident.place() - 1)))) {
                taken.add(ident.place());
            }
        }
        for (Ident ident : identity) {
            if (ident.place() < 1 || ident.print() == null || (ident.place() <= prints.size()
                    && ident.print().equals(prints.get(ident.place() - 1)))) {
                out.add(ident);
                continue;
            }
            int found = -1;
            for (int k = 0; k < prints.size(); k++) {
                if (!taken.contains(k + 1) && ident.print().equals(prints.get(k))) {
                    found = k + 1;
                    break;
                }
            }
            if (found > 0) {
                taken.add(found);
                out.add(new Ident(found, ident.print()));
            } else {
                out.add(ident);
            }
        }
        return out;
    }

    @Nullable
    private static Object below(@Nonnull OwnerFileBinding parent, @Nonnull Shape shape, @Nullable String entry,
            @Nonnull String path) {
        Ref ref = entry == null ? null : parse(parent, shape, entry);
        if (ref == null || ref.index() < 1) {
            return null;
        }
        if (POSITION.equals(path)) {
            return ref.index();
        }
        JsonObject pack = state(parent, ref.parent(), ref.list(shape)).packRow(ref.index());
        return pack == null ? null : OwnerLifts.javaValue(OwnerLifts.elementAt(pack, path));
    }

    /** The owner's file as a form reads it: each row of an owner-written list also as the entry of its row id. */
    @Nonnull
    private static JsonObject view(@Nonnull OwnerFileBinding parent, @Nonnull Shape shape, @Nonnull JsonObject given) {
        JsonObject root = isDerived(parent) ? parent.ownerView(given) : given;
        Set<String> taken = taken(parent);
        List<Map.Entry<String, JsonElement>> own = new ArrayList<>(root.entrySet());
        for (Map.Entry<String, JsonElement> entry : own) {
            if (OwnerFiles.isReservedKey(entry.getKey()) || !entry.getValue().isJsonObject()) {
                continue;
            }
            JsonObject body = entry.getValue().getAsJsonObject();
            if (!shape.mapped()) {
                addRows(taken, root, entry.getKey(), null, OwnerLifts.elementAt(body, shape.listPath()));
                continue;
            }
            JsonElement map = OwnerLifts.elementAt(body, shape.mapPath());
            if (map == null || !map.isJsonObject()) {
                continue;
            }
            for (Map.Entry<String, JsonElement> keyed : map.getAsJsonObject().entrySet()) {
                if (OwnerFiles.isReservedKey(keyed.getKey())) {
                    continue;
                }
                JsonElement list = shape.tail().isEmpty() ? keyed.getValue() : keyed.getValue().isJsonObject()
                        ? OwnerLifts.elementAt(keyed.getValue().getAsJsonObject(), shape.tail()) : null;
                addRows(taken, root, entry.getKey(), keyed.getKey(), list);
            }
        }
        return root;
    }

    private static void addRows(@Nonnull Set<String> taken, @Nonnull JsonObject root, @Nonnull String parentId,
            @Nullable String key, @Nullable JsonElement list) {
        if (list == null || !list.isJsonArray()) {
            return;
        }
        int k = 1;
        for (JsonElement row : list.getAsJsonArray()) {
            if (row.isJsonObject()) {
                root.add(rowId(taken, parentId, key, k), row);
            }
            k++;
        }
    }

    // ==================== prints ====================

    /** A short print of {@code element} read the same way however it was spelt (key order, {@code 1e2}, {@code 100.0}). */
    @Nonnull
    static String print(@Nonnull JsonElement element) {
        StringBuilder text = new StringBuilder();
        canonical(element, text);
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256").digest(text.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                hex.append(String.format(Locale.ROOT, "%02x", hash[i]));
            }
            return hex.toString();
        } catch (Exception e) {
            return Integer.toHexString(text.toString().hashCode());
        }
    }

    private static void canonical(@Nullable JsonElement element, @Nonnull StringBuilder out) {
        if (element == null || element.isJsonNull()) {
            out.append("null");
        } else if (element.isJsonObject()) {
            Map<String, JsonElement> sorted = new TreeMap<>();
            for (Map.Entry<String, JsonElement> e : element.getAsJsonObject().entrySet()) {
                sorted.put(e.getKey(), e.getValue());
            }
            out.append('{');
            for (Map.Entry<String, JsonElement> e : sorted.entrySet()) {
                out.append(new JsonPrimitive(e.getKey())).append(':');
                canonical(e.getValue(), out);
                out.append(',');
            }
            out.append('}');
        } else if (element.isJsonArray()) {
            out.append('[');
            for (JsonElement item : element.getAsJsonArray()) {
                canonical(item, out);
                out.append(',');
            }
            out.append(']');
        } else {
            JsonPrimitive primitive = element.getAsJsonPrimitive();
            if (primitive.isNumber()) {
                try {
                    out.append(new BigDecimal(primitive.getAsString()).stripTrailingZeros().toPlainString());
                } catch (NumberFormatException e) {
                    out.append(primitive.getAsString());
                }
            } else {
                out.append(primitive);
            }
        }
    }

    // ==================== writing ====================

    /**
     * Write {@code rows} as the owner's list at {@code listPath} of {@code parentId}, with their identity, in ONE write
     * of the file together with {@code more} (the reserved leaves of a list nested inside these rows).
     */
    private static boolean writeList(@Nonnull OwnerFileBinding parent, @Nonnull String listPath,
            @Nonnull String parentId, @Nonnull List<JsonObject> rows, @Nonnull List<Ident> identity,
            @Nonnull List<JsonObject> pack, @Nonnull Map<String, Object> more) {
        if (rows.size() > MAX_ROWS) {
            SafeLog.warn("[owner] " + parent.id() + " " + parentId + " " + listPath + " was not written: a list holds at most "
                    + MAX_ROWS + " rows");
            return false;
        }
        JsonArray array = new JsonArray();
        rows.forEach(row -> array.add(row.deepCopy()));
        BsonDocument entry = parent.entry(parentId);
        BsonDocument candidate = entry == null ? new BsonDocument() : entry.clone();
        BsonValue list = BsonDocument.parse("{\"v\":" + array + "}").get("v");
        setBson(candidate, listPath, list);
        String refusal = parent.entryRefusal(parentId, candidate);
        if (refusal != null) {
            SafeLog.warn("[owner] " + parent.id() + " " + parentId + " " + listPath + " was not written: the store refuses a row ("
                    + refusal + ")");
            return false;
        }
        Map<String, Object> leaves = new LinkedHashMap<>();
        leaves.put(listPath, array);
        // Which row is which, kept beside the entry in the file's own reserved object and written in the same write.
        List<Object> places = new ArrayList<>();
        List<Object> prints = new ArrayList<>();
        for (Ident ident : identity) {
            places.add(ident.place());
            prints.add(ident.place() >= 1 && ident.place() <= pack.size() && ident.print() == null
                    ? print(pack.get(ident.place() - 1)) : ident.print() == null ? "" : ident.print());
        }
        Map<String, Object> record = new LinkedHashMap<>();
        record.put("Rows", places);
        record.put("Packs", prints);
        record.put("List", print(array));
        Map<String, Object> fileLeaves = new LinkedHashMap<>(more);
        fileLeaves.put(IDENTITY_KEY + "." + parentId.toLowerCase(Locale.ROOT) + "." + listPath, record);
        return parent.putEntry(parentId, leaves, fileLeaves);
    }

    private static void setBson(@Nonnull BsonDocument root, @Nonnull String path, @Nonnull BsonValue value) {
        String[] parts = path.split("\\.");
        BsonDocument cursor = root;
        for (int i = 0; i < parts.length - 1; i++) {
            BsonValue next = cursor.get(parts[i]);
            if (next == null || !next.isDocument()) {
                BsonDocument made = new BsonDocument();
                cursor.put(parts[i], made);
                cursor = made;
            } else {
                cursor = next.asDocument();
            }
        }
        cursor.put(parts[parts.length - 1], value);
    }

    @Nonnull
    private static JsonElement element(@Nonnull Object value) {
        if (value instanceof JsonElement json) {
            return json.deepCopy();
        }
        if (value instanceof List<?> list) {
            JsonArray array = new JsonArray();
            for (Object item : list) {
                if (item != null) {
                    array.add(element(item));
                }
            }
            return array;
        }
        if (value instanceof Map<?, ?> map) {
            JsonObject object = new JsonObject();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    object.add(String.valueOf(entry.getKey()), element(entry.getValue()));
                }
            }
            return object;
        }
        if (value instanceof Boolean b) {
            return new JsonPrimitive(b);
        }
        if (value instanceof Number n) {
            return new JsonPrimitive(n);
        }
        return new JsonPrimitive(String.valueOf(value));
    }

    /** Take the leaf at {@code path} out of {@code root}, and any group it leaves empty. */
    private static void removeAt(@Nonnull JsonObject root, @Nonnull String path) {
        String[] parts = path.split("\\.");
        JsonObject[] trail = new JsonObject[parts.length];
        JsonObject cursor = root;
        for (int i = 0; i < parts.length - 1; i++) {
            trail[i] = cursor;
            JsonElement next = cursor.get(parts[i]);
            if (next == null || !next.isJsonObject()) {
                return;
            }
            cursor = next.getAsJsonObject();
        }
        cursor.remove(parts[parts.length - 1]);
        for (int i = parts.length - 2; i >= 0; i--) {
            JsonElement group = trail[i].get(parts[i]);
            if (group != null && group.isJsonObject() && group.getAsJsonObject().size() == 0) {
                trail[i].remove(parts[i]);
            } else {
                break;
            }
        }
    }

    /** The entries of the derived binding: one for each row of each list of each entry of the parent. */
    private static final class RowEntries implements OwnerFileBinding.Entries {

        private final OwnerFileBinding parent;
        private final Shape shape;

        RowEntries(@Nonnull OwnerFileBinding parent, @Nonnull Shape shape) {
            this.parent = parent;
            this.shape = shape;
        }

        @Override
        @Nonnull
        public List<String> ids() {
            List<String> out = new ArrayList<>();
            List<String> parents = parent.entryIds();
            Set<String> taken = new HashSet<>();
            parents.forEach(id -> taken.add(id.toLowerCase(Locale.ROOT)));
            for (String id : parents) {
                List<String> keys = shape.mapped() ? keysOf(parent, id, shape) : Collections.<String>singletonList(null);
                for (String key : keys) {
                    int count = state(parent, id, shape.list(key)).rows().size();
                    for (int k = 1; k <= count; k++) {
                        out.add(rowId(taken, id, key, k));
                    }
                }
            }
            return out;
        }

        @Override
        public boolean hasBelow(@Nonnull String id) {
            Ref ref = parse(parent, shape, id);
            return ref != null && ref.index() >= 1 && state(parent, ref.parent(), ref.list(shape)).packRow(ref.index()) != null;
        }

        @Override
        @Nullable
        public BsonDocument resolved(@Nonnull String id) {
            Ref ref = parse(parent, shape, id);
            if (ref == null || ref.index() < 1) {
                return null;
            }
            BsonDocument entry = parent.entry(ref.parent());
            BsonValue list = entry == null ? null : bsonAt(entry, ref.list(shape));
            if (list == null || !list.isArray() || ref.index() > list.asArray().size()) {
                return null;
            }
            BsonValue row = list.asArray().get(ref.index() - 1);
            return row.isDocument() ? row.asDocument() : new BsonDocument();
        }

        @Override
        public boolean accepts(@Nullable String id) {
            return parse(parent, shape, id) != null;
        }

        @Override
        public boolean put(@Nonnull Path file, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
            return put(file, id, leaves, Map.of());
        }

        @Override
        public boolean put(@Nonnull Path file, @Nonnull String id, @Nonnull Map<String, Object> leaves,
                @Nonnull Map<String, Object> fileLeaves) {
            Ref ref = parse(parent, shape, id);
            if (ref == null) {
                return false;
            }
            String list = ref.list(shape);
            State now = state(parent, ref.parent(), list);
            List<JsonObject> rows = new ArrayList<>(now.rows());
            List<Ident> identity = new ArrayList<>(now.identity());
            JsonObject row;
            int place = ref.index() - 1;
            JsonObject pack = null;
            if (ref.index() == 0) {
                if (rows.size() >= MAX_ROWS) {
                    return false;
                }
                row = new JsonObject();
                rows.add(row);
                identity.add(new Ident(0, null));
                place = rows.size() - 1;
            } else if (place < rows.size()) {
                row = rows.get(place);
                pack = now.packRow(ref.index());
            } else {
                return false;
            }
            Integer moveTo = null;
            for (Map.Entry<String, Object> leaf : leaves.entrySet()) {
                String path = leaf.getKey();
                if (POSITION.equals(path)) {
                    if (leaf.getValue() instanceof Number n && n.intValue() >= 1) {
                        moveTo = n.intValue();
                    }
                } else if (leaf.getValue() != null) {
                    OwnerLifts.put(row, path, element(leaf.getValue()));
                } else if (pack == null && now.packPlace(ref.index()) >= 1) {
                    // The packs moved, changed or took this row's own: refuse rather than copy another row's value.
                    SafeLog.warn("[owner] " + id + " in " + parent.id() + " was not reset: the packs no longer ship the row it "
                            + "was, so a Reset of the whole entry is the way back to the packs' list");
                    return false;
                } else {
                    JsonElement packs = pack == null ? null : OwnerLifts.elementAt(pack, path);
                    if (packs != null) {
                        OwnerLifts.put(row, path, packs.deepCopy());
                    } else {
                        removeAt(row, path);
                    }
                }
            }
            if (moveTo != null) {
                int target = Math.min(moveTo - 1, rows.size() - 1);
                JsonObject moved = rows.remove(place);
                Ident who = identity.remove(place);
                rows.add(target, moved);
                identity.add(target, who);
            }
            return writeList(parent, list, ref.parent(), rows, identity, now.pack(), fileLeaves);
        }

        @Override
        public boolean remove(@Nonnull Path file, @Nonnull String id) {
            Ref ref = parse(parent, shape, id);
            if (ref == null || ref.index() < 1) {
                return false;
            }
            String list = ref.list(shape);
            State now = state(parent, ref.parent(), list);
            if (ref.index() > now.rows().size()) {
                return false;
            }
            // A row the packs ship is reset, never removed.
            if (now.packPlace(ref.index()) >= 1) {
                return false;
            }
            List<JsonObject> rows = new ArrayList<>(now.rows());
            List<Ident> identity = new ArrayList<>(now.identity());
            rows.remove(ref.index() - 1);
            identity.remove(ref.index() - 1);
            return writeList(parent, list, ref.parent(), rows, identity, now.pack(), Map.of());
        }

        @Override
        @Nullable
        public BsonDocument belowResolved(@Nonnull String id) {
            Ref ref = parse(parent, shape, id);
            if (ref == null || ref.index() < 1) {
                return null;
            }
            JsonObject pack = state(parent, ref.parent(), ref.list(shape)).packRow(ref.index());
            return pack == null ? null : BsonDocument.parse(pack.toString());
        }
    }
}
