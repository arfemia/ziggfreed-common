package com.ziggfreed.common.track.stance;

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
import com.ziggfreed.common.commerce.asset.CostLifts;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.track.asset.SlotRowLift;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * How the Stances owner form ({@code OwnerForms/Track_Stances.json}) reads {@code track-stances.json}, whose kinds,
 * budget and slots are the packs' own words: {@value #SLOT_LIST} (the slot rows, {@code I, II=Your_Key}),
 * {@value #KIND_LIST} (each kind's most held at once, {@code Weapon=1}), {@value #HELD_LIST} (what holding one face
 * of a kind adds to a stat, {@code Weapon:Health=-25}), {@value #BUDGET_LIST} (the most a face may add,
 * {@code Health=40}), and the hold and release fees through {@link CostLifts} ({@code Break.Cost.Currencies.LifeEssence},
 * {@code Break.Cost.ItemList}). A budget key also reads at {@code Budget.<key without underscores>} for a form that
 * names one.
 */
@Internal
public final class StanceLifts {

    /** The slot rows as words. */
    public static final String SLOT_LIST = "SlotList";

    /** Each kind's most held at once, as words. */
    public static final String KIND_LIST = "KindList";

    /** What holding one face of a kind adds to a stat, as words. */
    public static final String HELD_LIST = "HeldList";

    /** The most one face may add per stat or family, as words. */
    public static final String BUDGET_LIST = "BudgetList";

    private static final String KINDS = "Kinds";
    private static final String WHILE_HELD = "WhileHeld";

    private StanceLifts() {
    }

    /** Every lift over a stance entry, word lifts before the respelled budget. */
    @Nonnull
    public static List<OwnerLift> all() {
        List<OwnerLift> out = new ArrayList<>();
        out.add(SlotRowLift.at("Slots", SLOT_LIST));
        out.add(OwnerLifts.mapWords(KIND_LIST, KINDS, "Max"));
        out.add(heldGrants());
        out.add(OwnerLifts.mapWords(BUDGET_LIST, "Budget", null));
        out.add(OwnerLifts.respelled("Budget", List::of));
        out.addAll(CostLifts.at("Hold.Cost"));
        out.addAll(CostLifts.at("Break.Cost"));
        return List.copyOf(out);
    }

    /**
     * Each kind's {@code WhileHeld} stat amounts as words {@code Kind:Stat=amount}. A write rebuilds the
     * {@code WhileHeld} list of each kind it names: every grant that is no plain stat amount kept as it reads now, each
     * stat amount the words name set (its other leaves kept), each one they leave out dropped, and a new one added as a
     * plain {@code Add}; a kind whose list then reads as the one under the owner's takes the owner's list out. A kind
     * the words leave out keeps what it adds (write {@code Kind:Stat=0} to stop a cost). A word that is not
     * {@code Kind:Stat=number} refuses the write.
     */
    @Nonnull
    static OwnerLift heldGrants() {
        return OwnerLifts.words(HELD_LIST,
                entry -> {
                    JsonObject kinds = OwnerLifts.objectAt(entry, KINDS);
                    if (kinds == null) {
                        return null;
                    }
                    List<String> out = new ArrayList<>();
                    for (Map.Entry<String, JsonElement> kind : kinds.entrySet()) {
                        if (OwnerFiles.isReservedKey(kind.getKey())) {
                            continue;
                        }
                        JsonArray held = held(kind.getValue());
                        if (held == null) {
                            continue;
                        }
                        for (JsonElement grant : held) {
                            String stat = statOf(grant);
                            String amount = stat == null ? null : OwnerLifts.text(grant.getAsJsonObject().get("Add"));
                            if (amount != null) {
                                out.add(kind.getKey() + ":" + stat + "=" + amount);
                            }
                        }
                    }
                    return out;
                },
                (words, entry) -> {
                    JsonObject ownerKinds = OwnerLifts.objectAt(entry.owner(), KINDS);
                    JsonObject inForceKinds = OwnerLifts.objectAt(entry.inForce(), KINDS);
                    JsonObject belowKinds = OwnerLifts.objectAt(entry.below(), KINDS);
                    Map<String, Object> out = new LinkedHashMap<>();
                    if (words == null) {
                        if (ownerKinds != null) {
                            for (String kind : ownerKinds.keySet()) {
                                if (!OwnerFiles.isReservedKey(kind)) {
                                    out.put(KINDS + "." + kind + "." + WHILE_HELD, null);
                                }
                            }
                        }
                        return out;
                    }
                    Map<String, Map<String, Double>> byKind = new LinkedHashMap<>();
                    for (String word : words) {
                        int colon = word.indexOf(':');
                        int eq = word.lastIndexOf('=');
                        String kind = colon <= 0 ? "" : word.substring(0, colon).trim();
                        String stat = colon < 0 || eq <= colon + 1 ? "" : word.substring(colon + 1, eq).trim();
                        double amount;
                        try {
                            amount = Double.parseDouble(word.substring(eq + 1).trim());
                        } catch (RuntimeException e) {
                            amount = Double.NaN;
                        }
                        if (kind.isEmpty() || stat.isEmpty() || !Double.isFinite(amount)) {
                            throw new IllegalArgumentException("'" + word + "' is not a kind, a colon, a stat, an "
                                    + "equals sign and a number");
                        }
                        String key = keyIn(kind, ownerKinds, inForceKinds, belowKinds);
                        byKind.computeIfAbsent(key, k -> new LinkedHashMap<>()).put(stat, amount);
                    }
                    for (Map.Entry<String, Map<String, Double>> kind : byKind.entrySet()) {
                        String path = KINDS + "." + kind.getKey() + "." + WHILE_HELD;
                        List<Object> list = rebuilt(held(inForceKinds == null ? null : inForceKinds.get(kind.getKey())),
                                kind.getValue());
                        List<Object> under = plain(held(belowKinds == null ? null : belowKinds.get(kind.getKey())));
                        out.put(path, list.equals(under) ? null : list);
                    }
                    if (ownerKinds != null) {
                        for (String kind : ownerKinds.keySet()) {
                            if (!OwnerFiles.isReservedKey(kind) && !byKind.containsKey(kind)
                                    && held(ownerKinds.get(kind)) != null) {
                                out.put(KINDS + "." + kind + "." + WHILE_HELD, null);
                            }
                        }
                    }
                    return out;
                });
    }

    /**
     * {@code inForce}'s grants with the stat amounts set to {@code amounts}: other grants kept in place, a stat amount
     * the map names set (its other leaves kept) and one it leaves out dropped, the rest added at the end as a plain
     * {@code Add}.
     */
    @Nonnull
    private static List<Object> rebuilt(@Nullable JsonArray inForce, @Nonnull Map<String, Double> amounts) {
        List<Object> out = new ArrayList<>();
        Map<String, Double> left = new LinkedHashMap<>(amounts);
        if (inForce != null) {
            for (JsonElement grant : inForce) {
                String stat = statOf(grant);
                boolean amount = stat != null && grant.getAsJsonObject().has("Add");
                String named = amount ? nameIn(stat, left) : null;
                if (!amount || (named == null && nameIn(stat, amounts) != null)) {
                    // Another kind of grant, or a second amount on a stat whose first one the words set: kept as is.
                    out.add(OwnerLifts.javaValue(grant));
                    continue;
                }
                if (named == null) {
                    continue;
                }
                @SuppressWarnings("unchecked")
                Map<String, Object> kept = (Map<String, Object>) OwnerLifts.javaValue(grant);
                if (kept != null) {
                    kept.put("Add", left.remove(named));
                    out.add(kept);
                }
            }
        }
        left.forEach((stat, add) -> {
            Map<String, Object> grant = new LinkedHashMap<>();
            grant.put("Kind", "Stat");
            grant.put("Stat", stat);
            grant.put("Add", add);
            out.add(grant);
        });
        return out;
    }

    /** A list of grants as plain values, for comparing with a rebuilt one; empty for none. */
    @Nonnull
    private static List<Object> plain(@Nullable JsonArray grants) {
        List<Object> out = new ArrayList<>();
        if (grants != null) {
            for (JsonElement grant : grants) {
                Object value = OwnerLifts.javaValue(grant);
                if (value instanceof Map<?, ?> map && map.get("Add") instanceof Number number) {
                    @SuppressWarnings("unchecked")
                    Map<String, Object> typed = (Map<String, Object>) map;
                    typed.put("Add", number.doubleValue());
                }
                out.add(value);
            }
        }
        return out;
    }

    /** A kind's {@code WhileHeld} list, or null when it writes none. */
    @Nullable
    private static JsonArray held(@Nullable JsonElement kind) {
        JsonElement held = kind != null && kind.isJsonObject() ? kind.getAsJsonObject().get(WHILE_HELD) : null;
        return held != null && held.isJsonArray() ? held.getAsJsonArray() : null;
    }

    /** A stat grant's stat id, or null for a grant of another kind. */
    @Nullable
    private static String statOf(@Nullable JsonElement grant) {
        if (grant == null || !grant.isJsonObject()) {
            return null;
        }
        JsonObject object = grant.getAsJsonObject();
        String kind = OwnerLifts.text(object.get("Kind"));
        String stat = OwnerLifts.text(object.get("Stat"));
        return kind != null && "stat".equals(kind.toLowerCase(Locale.ROOT)) && stat != null && !stat.isBlank()
                ? stat : null;
    }

    /** The key {@code written} names in {@code amounts} (any case), or null. */
    @Nullable
    private static String nameIn(@Nonnull String written, @Nonnull Map<String, Double> amounts) {
        for (String key : amounts.keySet()) {
            if (key.equalsIgnoreCase(written)) {
                return key;
            }
        }
        return null;
    }

    /** The kind {@code written} names in the first of {@code maps} that has it (any case), else as written. */
    @Nonnull
    private static String keyIn(@Nonnull String written, @Nullable JsonObject... maps) {
        for (JsonObject map : maps) {
            if (map != null) {
                for (String key : map.keySet()) {
                    if (key.equalsIgnoreCase(written)) {
                        return key;
                    }
                }
            }
        }
        return written;
    }
}
