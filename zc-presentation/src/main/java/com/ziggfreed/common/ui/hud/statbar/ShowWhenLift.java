package com.ziggfreed.common.ui.hud.statbar;

import java.util.LinkedHashMap;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;

/**
 * The one number a bar's {@code ShowWhen} gate holds that an owner tunes: how full the bar's stat may be before the bar
 * hides, the {@code Max} of the gate's {@code hytale:stat_percent} condition (a pool bar that shows only while the pool
 * is being spent). The gate itself (which conditions, how they combine) is the pack's and stays in its file; this lift
 * reads the first such condition wherever it sits in the block ({@code Factors}, or inside {@code AnyOf} and
 * {@code AllOf}) as {@value #PATH}, and a write puts the block back as it reads now with that one {@code Max} changed.
 * A bar whose gate holds no such condition shows no value and refuses a write.
 */
public final class ShowWhenLift implements OwnerLift {

    /** The form path of the percent. */
    public static final String PATH = "ShowWhenPercent";

    private static final String GATE = "ShowWhen";
    private static final String FACTOR = "hytale:stat_percent";

    @Override
    public void lift(@Nonnull JsonObject entry) {
        JsonObject condition = find(OwnerLifts.objectAt(entry, GATE));
        JsonElement max = condition == null ? null : condition.get("Max");
        if (max != null && max.isJsonPrimitive() && max.getAsJsonPrimitive().isNumber()) {
            OwnerLifts.put(entry, PATH, new JsonPrimitive(max.getAsDouble()));
        }
    }

    @Override
    public boolean owns(@Nonnull String path) {
        return PATH.equals(path);
    }

    @Override
    @Nonnull
    public Map<String, Object> lower(@Nonnull String path, @Nullable Object value, @Nonnull Entry entry) {
        Map<String, Object> out = new LinkedHashMap<>();
        String text = value == null ? "" : String.valueOf(value).trim();
        if (text.isEmpty()) {
            out.put(GATE, null);
            return out;
        }
        double percent;
        try {
            percent = Double.parseDouble(text);
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("is not a number");
        }
        if (!(percent >= 0.0 && percent <= 100.0)) {
            throw new IllegalArgumentException("is a percent from 0 to 100");
        }
        JsonObject gate = OwnerLifts.objectAt(entry.inForce(), GATE);
        JsonObject copy = gate == null ? null : gate.deepCopy();
        JsonObject condition = find(copy);
        if (condition == null) {
            throw new IllegalArgumentException("has no stat percent condition in its gate to change");
        }
        condition.add("Max", new JsonPrimitive(percent));
        Object block = OwnerLifts.javaValue(copy);
        JsonObject below = OwnerLifts.objectAt(entry.below(), GATE);
        out.put(GATE, below != null && below.equals(copy) ? null : block);
        return out;
    }

    /** The first {@code hytale:stat_percent} condition in {@code gate} (depth first), or null. */
    @Nullable
    static JsonObject find(@Nullable JsonObject gate) {
        if (gate == null) {
            return null;
        }
        JsonObject hit = inRows(gate.get("Factors"));
        if (hit != null) {
            return hit;
        }
        for (String group : new String[] {"AllOf", "AnyOf"}) {
            JsonElement rows = gate.get(group);
            if (rows != null && rows.isJsonArray()) {
                for (JsonElement row : rows.getAsJsonArray()) {
                    if (row.isJsonObject()) {
                        JsonObject found = find(row.getAsJsonObject());
                        if (found != null) {
                            return found;
                        }
                    }
                }
            }
        }
        JsonElement not = gate.get("Not");
        return not != null && not.isJsonObject() ? find(not.getAsJsonObject()) : null;
    }

    @Nullable
    private static JsonObject inRows(@Nullable JsonElement factors) {
        if (factors == null || !factors.isJsonArray()) {
            return null;
        }
        JsonArray rows = factors.getAsJsonArray();
        for (JsonElement row : rows) {
            if (row.isJsonObject()) {
                JsonElement name = row.getAsJsonObject().get("Factor");
                if (name != null && name.isJsonPrimitive() && FACTOR.equalsIgnoreCase(name.getAsString())) {
                    return row.getAsJsonObject();
                }
            }
        }
        return null;
    }
}
