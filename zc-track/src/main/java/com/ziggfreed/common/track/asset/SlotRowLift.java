package com.ziggfreed.common.track.asset;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.util.Internal;

/**
 * How an owner form reads and writes a list of {@link SlotRow}s (a stance's {@code Slots}, a track's
 * {@code Loadouts.Slots}), the ONE spelling every form over slot rows shares: one list of words, a row each, its
 * {@code Id} alone for a row open from the start or {@code Id=Pick} for a row its key pick opens ({@code I},
 * {@code II=Your_Second_Slot_Key}). A write sets the whole list (the field replaces its parent's whole under
 * {@code Parent}), each row keeping the {@code Requires} and the {@code HintKey} the row of its id has now, or takes the
 * owner's list out where the words read as the list under it; a third slot is one more word. A row's {@code Requires}
 * and {@code HintKey} stay in the file.
 */
@Internal
public final class SlotRowLift {

    private SlotRowLift() {
    }

    /** The rows at {@code rowsPath} inside an entry, read as words at {@code formPath}. */
    @Nonnull
    public static OwnerLift at(@Nonnull String rowsPath, @Nonnull String formPath) {
        return OwnerLifts.words(formPath,
                entry -> {
                    JsonElement rows = OwnerLifts.elementAt(entry, rowsPath);
                    return rows != null && rows.isJsonArray() ? words(rows.getAsJsonArray()) : null;
                },
                (words, entry) -> {
                    Map<String, Object> out = new LinkedHashMap<>();
                    if (words == null) {
                        out.put(rowsPath, null);
                        return out;
                    }
                    JsonElement inForce = OwnerLifts.elementAt(entry.inForce(), rowsPath);
                    List<Object> rows = new ArrayList<>();
                    List<String> normal = new ArrayList<>();
                    List<String> seen = new ArrayList<>();
                    for (String word : words) {
                        int eq = word.indexOf('=');
                        String id = (eq < 0 ? word : word.substring(0, eq)).trim();
                        String pick = eq < 0 ? "" : word.substring(eq + 1).trim();
                        if (id.isEmpty() || !id.matches("[A-Za-z0-9_]+") || (eq >= 0 && pick.isEmpty())) {
                            throw new IllegalArgumentException("'" + word + "' is not a slot id, or a slot id, an "
                                    + "equals sign and a pick");
                        }
                        if (seen.contains(id.toUpperCase(Locale.ROOT))) {
                            throw new IllegalArgumentException("names the slot " + id + " twice");
                        }
                        seen.add(id.toUpperCase(Locale.ROOT));
                        Map<String, Object> row = new LinkedHashMap<>();
                        row.put("Id", id);
                        JsonObject kept = rowOf(inForce, id);
                        JsonElement requires = kept == null ? null : kept.get("Requires");
                        if (requires != null && requires.isJsonObject()) {
                            row.put("Requires", OwnerLifts.javaValue(requires));
                        }
                        if (!pick.isEmpty()) {
                            row.put("Pick", pick);
                        }
                        String hint = kept == null ? null : OwnerLifts.text(kept.get("HintKey"));
                        if (hint != null && !hint.isBlank()) {
                            row.put("HintKey", hint.trim());
                        }
                        rows.add(row);
                        normal.add(word(id, pick.isEmpty() ? null : pick));
                    }
                    JsonElement below = OwnerLifts.elementAt(entry.below(), rowsPath);
                    List<String> under = below != null && below.isJsonArray() ? words(below.getAsJsonArray())
                            : List.of();
                    out.put(rowsPath, normal.equals(under) ? null : rows);
                    return out;
                });
    }

    /** A list of rows as words, in order; a row with no id left out. */
    @Nonnull
    private static List<String> words(@Nonnull JsonArray rows) {
        List<String> out = new ArrayList<>();
        for (JsonElement row : rows) {
            if (!row.isJsonObject()) {
                continue;
            }
            String id = OwnerLifts.text(row.getAsJsonObject().get("Id"));
            if (id == null || id.isBlank()) {
                continue;
            }
            String pick = OwnerLifts.text(row.getAsJsonObject().get("Pick"));
            out.add(word(id.trim(), pick == null || pick.isBlank() ? null : pick.trim()));
        }
        return out;
    }

    @Nonnull
    private static String word(@Nonnull String id, @Nullable String pick) {
        return pick == null ? id : id + "=" + pick;
    }

    /** The row of {@code id} (any case) in a list of rows, or null. */
    @Nullable
    private static JsonObject rowOf(@Nullable JsonElement rows, @Nonnull String id) {
        if (rows == null || !rows.isJsonArray()) {
            return null;
        }
        for (JsonElement row : rows.getAsJsonArray()) {
            if (row.isJsonObject()) {
                String written = OwnerLifts.text(row.getAsJsonObject().get("Id"));
                if (written != null && written.trim().equalsIgnoreCase(id)) {
                    return row.getAsJsonObject();
                }
            }
        }
        return null;
    }
}
