package com.ziggfreed.common.calendar.spawn;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.ziggfreed.common.calendar.CalendarRuntime;
import com.ziggfreed.common.calendar.asset.CalendarSpawnAsset;
import com.ziggfreed.common.calendar.asset.CalendarSpawnConfig;
import com.ziggfreed.common.spawn.SpawnPlaces;
import com.ziggfreed.common.util.Internal;

/**
 * The calendar's spawn files as a source of {@link SpawnPlaces}: each file's body is the engine's own world-spawn rule,
 * so it is read the way the engine's files are (environments, and a weight per role), and a role only an event
 * spawns still says where it is found. Each rule carries the event it rides, so the admin reading names it.
 */
@Internal
public final class CalendarSpawnReading implements SpawnPlaces.Source {

    /** The name the admin reading shows for this source. */
    public static final String NAME = "calendar spawns";

    @Override
    @Nonnull
    public String name() {
        return NAME;
    }

    @Override
    @Nonnull
    public List<SpawnPlaces.Rule> rules() {
        Collection<CalendarSpawnAsset> files;
        synchronized (CalendarRuntime.service().lock()) {
            files = new ArrayList<>(CalendarSpawnConfig.getInstance().all().values());
        }
        List<SpawnPlaces.Rule> out = new ArrayList<>();
        for (CalendarSpawnAsset file : files) {
            // Named by its Rule id, the id the engine's store holds it under once the calendar has written it, so the
            // reading counts it once however it reaches it.
            SpawnPlaces.Rule rule = rule(file.ruleId(), file.eventId(), file.spawnJson());
            if (rule != null) {
                out.add(rule);
            }
        }
        return out;
    }

    /** One file's rule, or null when its body names no environment or role (pure: no store). */
    @Nullable
    static SpawnPlaces.Rule rule(@Nullable String id, @Nullable String event, @Nullable String spawnJson) {
        if (id == null || spawnJson == null) {
            return null;
        }
        JsonElement parsed;
        try {
            parsed = JsonParser.parseString(spawnJson);
        } catch (RuntimeException notJson) {
            return null;
        }
        if (!parsed.isJsonObject()) {
            return null;
        }
        JsonObject body = parsed.getAsJsonObject();
        List<String> environments = new ArrayList<>();
        for (JsonElement environment : array(body, "Environments")) {
            if (environment.isJsonPrimitive()) {
                environments.add(environment.getAsString());
            }
        }
        Map<String, Double> weights = new LinkedHashMap<>();
        for (JsonElement npc : array(body, "NPCs")) {
            if (!npc.isJsonObject() || !npc.getAsJsonObject().has("Id") || !npc.getAsJsonObject().has("Weight")) {
                continue;
            }
            JsonObject row = npc.getAsJsonObject();
            try {
                weights.merge(row.get("Id").getAsString(), row.get("Weight").getAsDouble(), Double::sum);
            } catch (RuntimeException unreadable) {
                // A row the engine would refuse: left out of the reading.
            }
        }
        if (environments.isEmpty() || weights.isEmpty()) {
            return null;
        }
        return new SpawnPlaces.Rule(NAME, id, List.copyOf(environments), Map.copyOf(weights), event, hours(body));
    }

    /** The rule's {@code DayTimeRange} as hours of the day, or null when it states none. */
    @Nullable
    private static double[] hours(@Nonnull JsonObject body) {
        JsonArray range = array(body, "DayTimeRange");
        if (range.size() < 2) {
            return null;
        }
        try {
            return new double[] { range.get(0).getAsDouble(), range.get(1).getAsDouble() };
        } catch (RuntimeException unreadable) {
            return null;
        }
    }

    @Nonnull
    private static JsonArray array(@Nonnull JsonObject body, @Nonnull String key) {
        JsonElement found = body.get(key);
        return found != null && found.isJsonArray() ? found.getAsJsonArray() : new JsonArray();
    }
}
