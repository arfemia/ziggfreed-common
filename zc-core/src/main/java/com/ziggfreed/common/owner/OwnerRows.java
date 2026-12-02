package com.ziggfreed.common.owner;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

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
import com.ziggfreed.common.util.JsonOverrideWriter;
import com.ziggfreed.common.util.OwnerFiles;
import com.ziggfreed.common.util.SafeLog;

/**
 * The rows kind: a list of rows inside the entries of a keyed owner file, edited one row at a time by the ordinary
 * owner form of the Entries shape. {@link #over} derives a binding from a keyed one and the dotted path of an array of
 * objects inside each of its entries; {@link OwnerFileBindings#find} builds it for any id spelt
 * {@code <binding id>#<List.Path>}, so a form is data only.
 *
 * <p><b>Ids.</b> Row k (1 based, as the list reads now) of the entry {@code Epic} is the entry {@code Epic_01} (two
 * digits at least, so the rows sort in order). The form's paths are paths inside the row, and one synthetic path,
 * {@link #POSITION}, moves the row to that place. A typed id naming a parent entry ({@code Epic}) appends a row.
 *
 * <p><b>Writes.</b> An array replaces wholesale in every owner layer, so a row write reads the list in force (the
 * owner's, else the packs'), changes the one row and writes the whole list as the owner's leaf of the parent entry,
 * through the parent's own entry writer, after the parent store's codec has accepted the entry with that list. A
 * null leaf puts the row's path back to the packs' row of the same place (or removes it where the packs have none).
 * Nothing else of the entry or the file moves.
 */
public final class OwnerRows {

    /** Separates the parent binding's id from the list's path in a derived binding's id. */
    public static final char MARK = '#';

    /** The synthetic row path that moves a row to a place in the list (1 is first). */
    public static final String POSITION = "Position";

    private OwnerRows() {
    }

    /** Is {@code binding} one {@link #over} derived? */
    public static boolean isDerived(@Nullable OwnerFileBinding binding) {
        return binding != null && binding.id().indexOf(MARK) > 0;
    }

    /**
     * The derived binding for {@code id} ({@code <binding id>#<List.Path>}) over the keyed binding it names, or null
     * when {@code id} names no list, the parent is not registered or not keyed, or the path is no dotted path.
     */
    @Nullable
    public static OwnerFileBinding derive(@Nonnull String id) {
        int at = id.indexOf(MARK);
        if (at <= 0 || at == id.length() - 1) {
            return null;
        }
        OwnerFileBinding parent = OwnerFileBindings.find(id.substring(0, at));
        String path = id.substring(at + 1).trim();
        if (parent == null || !parent.keyed() || !AbstractKeyedAssetConfig.isOwnerLeafPath(path)) {
            return null;
        }
        return over(parent, path);
    }

    /** The binding of the rows of the list at {@code listPath} inside each entry of the keyed {@code parent}. */
    @Nonnull
    public static OwnerFileBinding over(@Nonnull OwnerFileBinding parent, @Nonnull String listPath) {
        return OwnerFileBinding.builder(parent.id() + MARK + listPath, parent::file)
                .reload(parent::reload)
                .below((entry, path) -> below(parent, listPath, entry, path))
                .entries(new RowEntries(parent, listPath))
                .view(root -> view(root, listPath))
                .build();
    }

    // ==================== reading ====================

    /** The key of the file's top-level reserved object holding each written list's row identity. */
    public static final String IDENTITY_KEY = "$Rows";

    /** The most rows a list may hold, since a row's id carries two digits. */
    public static final int MAX_ROWS = 99;

    /** A row as one entry names it: the parent's id and the row's place (1 based; 0 appends a row). */
    private record Ref(@Nonnull String parent, int index) {
    }

    /**
     * One entry's list as it stands: its rows (the owner's own raw rows when the owner wrote the list, else the rows in
     * force, which are the packs'), and for each row its identity: the 1-based place it has in the packs' list, or 0
     * for a row the owner added.
     */
    private record State(@Nonnull List<JsonObject> rows, @Nonnull List<Integer> identity, boolean ownerWritten) {

        int packPlace(int index) {
            return index >= 1 && index <= identity.size() ? identity.get(index - 1) : 0;
        }
    }

    @Nullable
    private static Ref parse(@Nonnull OwnerFileBinding parent, @Nullable String id) {
        if (id == null || id.isBlank()) {
            return null;
        }
        String trimmed = id.trim();
        // An id that is a parent entry as it stands appends a row to it, even when it ends in _<digits>.
        for (String known : parent.entryIds()) {
            if (known.equalsIgnoreCase(trimmed)) {
                return new Ref(known, 0);
            }
        }
        int us = trimmed.lastIndexOf('_');
        if (us > 0 && us < trimmed.length() - 1 && trimmed.substring(us + 1).chars().allMatch(Character::isDigit)
                && trimmed.length() - us <= 5) {
            String head = trimmed.substring(0, us);
            for (String known : parent.entryIds()) {
                if (known.equalsIgnoreCase(head)) {
                    return new Ref(known, Integer.parseInt(trimmed.substring(us + 1)));
                }
            }
        }
        // Only a parent entry in force takes a row: a typed id naming none is never made into an entry here.
        return null;
    }

    /** The id of the row at 1-based {@code position} of {@code rowId}'s parent, after a move; null when {@code rowId} is no row id. */
    @Nullable
    public static String movedId(@Nonnull String rowId, int position) {
        int us = rowId.lastIndexOf('_');
        if (us <= 0 || position < 1) {
            return null;
        }
        return rowId(rowId.substring(0, us), position);
    }

    /** Does the list of the entry {@code parentId} already hold the most rows an id can name? */
    public static boolean full(@Nonnull OwnerFileBinding derived, @Nonnull String parentId) {
        OwnerFileBinding parent = parentOf(derived);
        String list = listOf(derived);
        return parent != null && list != null && state(parent, parentId, list).rows().size() >= MAX_ROWS;
    }

    @Nullable
    private static OwnerFileBinding parentOf(@Nonnull OwnerFileBinding derived) {
        int at = derived.id().indexOf(MARK);
        return at <= 0 ? null : OwnerFileBindings.find(derived.id().substring(0, at));
    }

    @Nullable
    private static String listOf(@Nonnull OwnerFileBinding derived) {
        int at = derived.id().indexOf(MARK);
        return at <= 0 ? null : derived.id().substring(at + 1);
    }

    @Nonnull
    private static String rowId(@Nonnull String parent, int index) {
        return parent + "_" + String.format(Locale.ROOT, "%02d", index);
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

    /** The owner's file root as written; an empty object when absent, blank or unreadable (the writer refuses those). */
    @Nonnull
    private static JsonObject ownerRoot(@Nonnull OwnerFileBinding parent) {
        try {
            Path file = parent.file();
            if (Files.isRegularFile(file)) {
                String body = Files.readString(file, StandardCharsets.UTF_8);
                if (!body.isBlank()) {
                    JsonElement root = JsonParser.parseString(body);
                    if (root.isJsonObject()) {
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
     * {@code $Comment} too) when the owner's file holds the list, else the rows in force encoded through the store's
     * codec, which are the packs'. The identity is the one the file's {@code $Rows} keeps for those rows, or the
     * place of each row where there is none.
     */
    @Nonnull
    private static State state(@Nonnull OwnerFileBinding parent, @Nonnull String parentId, @Nonnull String listPath) {
        JsonObject root = ownerRoot(parent);
        JsonElement entry = keyed(root, parentId);
        JsonElement list = entry != null && entry.isJsonObject() ? OwnerLifts.elementAt(entry.getAsJsonObject(), listPath)
                : null;
        if (list != null && list.isJsonArray()) {
            List<JsonObject> rows = new ArrayList<>();
            for (JsonElement row : list.getAsJsonArray()) {
                rows.add(row.isJsonObject() ? row.getAsJsonObject().deepCopy() : new JsonObject());
            }
            int packCount = rowsOf(parent.entryBelow(parentId), listPath).size();
            List<Integer> identity = new ArrayList<>();
            JsonElement kept = keyed(root.has(IDENTITY_KEY) && root.get(IDENTITY_KEY).isJsonObject()
                    ? root.getAsJsonObject(IDENTITY_KEY) : null, parentId);
            JsonElement ids = kept != null && kept.isJsonObject() ? OwnerLifts.elementAt(kept.getAsJsonObject(), listPath)
                    : null;
            boolean known = ids != null && ids.isJsonArray() && ids.getAsJsonArray().size() == rows.size();
            for (int k = 0; k < rows.size(); k++) {
                identity.add(known ? ids.getAsJsonArray().get(k).getAsInt() : k < packCount ? k + 1 : 0);
            }
            return new State(rows, identity, true);
        }
        List<JsonObject> rows = rowsOf(parent.entry(parentId), listPath);
        List<Integer> identity = new ArrayList<>();
        int packCount = rowsOf(parent.entryBelow(parentId), listPath).size();
        for (int k = 1; k <= rows.size(); k++) {
            identity.add(k <= packCount ? k : 0);
        }
        return new State(rows, identity, false);
    }

    @Nullable
    private static Object below(@Nonnull OwnerFileBinding parent, @Nonnull String listPath, @Nullable String entry,
            @Nonnull String path) {
        Ref ref = entry == null ? null : parse(parent, entry);
        if (ref == null || ref.index() < 1) {
            return null;
        }
        if (POSITION.equals(path)) {
            return ref.index();
        }
        JsonObject pack = packRow(parent, listPath, ref);
        return pack == null ? null : OwnerLifts.javaValue(OwnerLifts.elementAt(pack, path));
    }

    /** The packs' row the row at {@code ref} is (by its identity), or null for a row the owner added. */
    @Nullable
    private static JsonObject packRow(@Nonnull OwnerFileBinding parent, @Nonnull String listPath, @Nonnull Ref ref) {
        int place = state(parent, ref.parent(), listPath).packPlace(ref.index());
        List<JsonObject> pack = rowsOf(parent.entryBelow(ref.parent()), listPath);
        return place >= 1 && place <= pack.size() ? pack.get(place - 1) : null;
    }

    /** The owner's file as a form reads it: each row of an owner-written list also as the entry {@code <Id>_<nn>}. */
    @Nonnull
    private static JsonObject view(@Nonnull JsonObject root, @Nonnull String listPath) {
        List<Map.Entry<String, JsonElement>> own = new ArrayList<>(root.entrySet());
        for (Map.Entry<String, JsonElement> entry : own) {
            if (OwnerFiles.isReservedKey(entry.getKey()) || !entry.getValue().isJsonObject()) {
                continue;
            }
            JsonElement list = OwnerLifts.elementAt(entry.getValue().getAsJsonObject(), listPath);
            if (list == null || !list.isJsonArray()) {
                continue;
            }
            int k = 1;
            for (JsonElement row : list.getAsJsonArray()) {
                if (row.isJsonObject()) {
                    root.add(rowId(entry.getKey(), k), row);
                }
                k++;
            }
        }
        return root;
    }

    // ==================== writing ====================

    private static boolean writeList(@Nonnull OwnerFileBinding parent, @Nonnull String listPath,
            @Nonnull String parentId, @Nonnull List<JsonObject> rows, @Nonnull List<Integer> identity) {
        if (rows.size() > MAX_ROWS) {
            SafeLog.warn("[owner] " + parent.id() + " " + parentId + " " + listPath + " was not written: a list holds at most "
                    + MAX_ROWS + " rows");
            return false;
        }
        JsonArray array = new JsonArray();
        rows.forEach(array::add);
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
        Object plain = OwnerLifts.javaValue(array);
        leaves.put(listPath, plain == null ? new ArrayList<>() : plain);
        if (!parent.putEntry(parentId, leaves)) {
            return false;
        }
        // Which row is which, kept beside the entry in the file's own reserved object, so a reorder never changes it.
        Map<String, Object> kept = new LinkedHashMap<>();
        kept.put(IDENTITY_KEY + "." + parentId.toLowerCase(Locale.ROOT) + "." + listPath, new ArrayList<Object>(identity));
        if (!JsonOverrideWriter.setLeaves(parent.file(), kept)) {
            SafeLog.warn("[owner] " + parent.id() + " " + parentId + ": the rows were written but not which of them the packs "
                    + "ship, so each is taken by its place");
        }
        return true;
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

    /** The entries of the derived binding: one for each row of each entry of the parent. */
    private static final class RowEntries implements OwnerFileBinding.Entries {

        private final OwnerFileBinding parent;
        private final String listPath;

        RowEntries(@Nonnull OwnerFileBinding parent, @Nonnull String listPath) {
            this.parent = parent;
            this.listPath = listPath;
        }

        @Override
        @Nonnull
        public List<String> ids() {
            List<String> out = new ArrayList<>();
            for (String id : parent.entryIds()) {
                int count = state(parent, id, listPath).rows().size();
                for (int k = 1; k <= count; k++) {
                    out.add(rowId(id, k));
                }
            }
            return out;
        }

        @Override
        public boolean hasBelow(@Nonnull String id) {
            Ref ref = parse(parent, id);
            return ref != null && ref.index() >= 1 && packRow(parent, listPath, ref) != null;
        }

        @Override
        @Nullable
        public BsonDocument resolved(@Nonnull String id) {
            Ref ref = parse(parent, id);
            if (ref == null || ref.index() < 1) {
                return null;
            }
            BsonDocument entry = parent.entry(ref.parent());
            BsonValue list = entry == null ? null : bsonAt(entry, listPath);
            if (list == null || !list.isArray() || ref.index() > list.asArray().size()) {
                return null;
            }
            BsonValue row = list.asArray().get(ref.index() - 1);
            return row.isDocument() ? row.asDocument() : new BsonDocument();
        }

        @Override
        public boolean accepts(@Nullable String id) {
            return parse(parent, id) != null;
        }

        @Override
        public boolean put(@Nonnull Path file, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
            Ref ref = parse(parent, id);
            if (ref == null) {
                return false;
            }
            State now = state(parent, ref.parent(), listPath);
            List<JsonObject> rows = new ArrayList<>(now.rows());
            List<Integer> identity = new ArrayList<>(now.identity());
            JsonObject row;
            int place = ref.index() - 1;
            JsonObject pack = null;
            if (ref.index() == 0) {
                if (rows.size() >= MAX_ROWS) {
                    return false;
                }
                row = new JsonObject();
                rows.add(row);
                identity.add(0);
                place = rows.size() - 1;
            } else if (place < rows.size()) {
                row = rows.get(place);
                pack = packRow(parent, listPath, ref);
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
                Integer who = identity.remove(place);
                rows.add(target, moved);
                identity.add(target, who);
            }
            return writeList(parent, listPath, ref.parent(), rows, identity);
        }

        @Override
        public boolean remove(@Nonnull Path file, @Nonnull String id) {
            Ref ref = parse(parent, id);
            if (ref == null || ref.index() < 1) {
                return false;
            }
            State now = state(parent, ref.parent(), listPath);
            if (ref.index() > now.rows().size()) {
                return false;
            }
            // A row the packs ship is reset, never removed.
            if (now.packPlace(ref.index()) >= 1) {
                return false;
            }
            List<JsonObject> rows = new ArrayList<>(now.rows());
            List<Integer> identity = new ArrayList<>(now.identity());
            rows.remove(ref.index() - 1);
            identity.remove(ref.index() - 1);
            return writeList(parent, listPath, ref.parent(), rows, identity);
        }

        @Override
        @Nullable
        public BsonDocument belowResolved(@Nonnull String id) {
            Ref ref = parse(parent, id);
            if (ref == null || ref.index() < 1) {
                return null;
            }
            JsonObject pack = packRow(parent, listPath, ref);
            return pack == null ? null : BsonDocument.parse(pack.toString());
        }
    }
}
