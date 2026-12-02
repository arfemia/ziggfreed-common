package com.ziggfreed.common.npc.placement.asset;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;

/**
 * How an owner form reads and writes a trainer's {@code Trainer.Takes}: one list of words, {@code Trainer=Track} each
 * (the placement id of the trainer taken over from, an equals sign and a track id), so a trainer taking two skills over
 * writes two words. A write sets the whole list (it replaces its parent's whole), grouping the words back by trainer in
 * the order they first appear, or takes the owner's list out where the words read as the list under it. A word that is
 * not {@code Trainer=Track} refuses the write.
 */
public final class TakeLift {

    /** The words' path in a form. */
    public static final String TAKE_LIST = "TakeList";

    private static final String TAKES = "Trainer.Takes";

    private TakeLift() {
    }

    /** The takes of a placement entry as words at {@value #TAKE_LIST}. */
    @Nonnull
    public static OwnerLift lift() {
        return OwnerLifts.words(TAKE_LIST,
                entry -> {
                    JsonElement takes = OwnerLifts.elementAt(entry, TAKES);
                    return takes != null && takes.isJsonArray() ? words(takes.getAsJsonArray()) : null;
                },
                (words, entry) -> {
                    Map<String, Object> out = new LinkedHashMap<>();
                    if (words == null) {
                        out.put(TAKES, null);
                        return out;
                    }
                    Map<String, List<String>> byTrainer = new LinkedHashMap<>();
                    List<String> normal = new ArrayList<>();
                    for (String word : words) {
                        int eq = word.indexOf('=');
                        String from = eq < 0 ? "" : word.substring(0, eq).trim();
                        String track = eq < 0 ? "" : word.substring(eq + 1).trim();
                        if (!from.matches("[A-Za-z0-9_-]+") || !track.matches("[A-Za-z0-9_-]+")) {
                            throw new IllegalArgumentException("'" + word + "' is not a trainer, an equals sign and a "
                                    + "track");
                        }
                        List<String> tracks = byTrainer.computeIfAbsent(from, k -> new ArrayList<>());
                        if (tracks.stream().noneMatch(track::equalsIgnoreCase)) {
                            tracks.add(track);
                            normal.add(from + "=" + track);
                        }
                    }
                    List<Object> rows = new ArrayList<>();
                    byTrainer.forEach((from, tracks) -> {
                        Map<String, Object> row = new LinkedHashMap<>();
                        row.put("From", from);
                        row.put("Tracks", new ArrayList<Object>(tracks));
                        rows.add(row);
                    });
                    JsonElement below = OwnerLifts.elementAt(entry.below(), TAKES);
                    List<String> under = below != null && below.isJsonArray() ? words(below.getAsJsonArray())
                            : List.of();
                    out.put(TAKES, normal.equals(under) ? null : rows);
                    return out;
                });
    }

    @Nonnull
    private static List<String> words(@Nonnull JsonArray takes) {
        List<String> out = new ArrayList<>();
        for (JsonElement row : takes) {
            if (!row.isJsonObject()) {
                continue;
            }
            String from = OwnerLifts.text(row.getAsJsonObject().get("From"));
            JsonElement tracks = row.getAsJsonObject().get("Tracks");
            if (from == null || from.isBlank() || tracks == null || !tracks.isJsonArray()) {
                continue;
            }
            for (JsonElement track : tracks.getAsJsonArray()) {
                String id = OwnerLifts.text(track);
                if (id != null && !id.isBlank()) {
                    out.add(from.trim() + "=" + id.trim());
                }
            }
        }
        return out;
    }
}
