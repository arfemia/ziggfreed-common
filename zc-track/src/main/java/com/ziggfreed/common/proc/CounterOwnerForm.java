package com.ziggfreed.common.proc;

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
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.util.JsonOverrideWriter;

/**
 * The Counters owner form's binding ({@code Server/ZiggfreedCommon/OwnerForms/Counters.json}, an Entries form over
 * {@code mods/ziggfreedcommon/counters.json}, a row per counter but a skeleton).
 *
 * <p>What one stack adds is a list of rows ({@code PerStack}: a stat, an amount, and the conditions it counts under)
 * that stands whole over the pack's under an owner file, so the form reads it at one path, {@link #STACK_AMOUNTS}, a
 * word per row in the file's order ({@code Stat=amount}), and a write puts the whole list back, each row as the packs
 * write it with only its {@code Amount} changed, so its conditions are kept. A row cannot be added or taken away there
 * (which stats a counter raises is the pack's file), so a list of another length, or a word naming another stat, is
 * refused and nothing is written. Words that read as the packs' list take the owner's list out, so the counter follows
 * the packs again. A Reset does the same.
 *
 * <p>A Reset can leave an empty group in the owner's entry ({@code Decay: {}}); {@link #EMPTY_GROUPS} are taken out
 * after each write, so none of them stands over the pack's group.
 */
public final class CounterOwnerForm {

    /** The form's path for the stack rows' amounts. */
    public static final String STACK_AMOUNTS = "StackAmounts";

    /** The groups an entry's Reset can leave empty, deepest first. */
    static final List<String> EMPTY_GROUPS = List.of("Size", "Decay.After", "Decay.Every", "Decay",
            "OnFoe.Weakness.PerStack", "OnFoe.Weakness", "OnFoe");

    private static final String PER_STACK = "PerStack";

    private CounterOwnerForm() {
    }

    /** The binding of {@code counters.json}, one counter at a time, skeletons left off. */
    @Nonnull
    public static OwnerFileBinding binding() {
        OwnerFileBinding inner = OwnerLifts.keyedStore(ProcOwnerLayers.COUNTERS_BINDING,
                ProcOwnerLayers::countersFile,
                ProcOwnerLayers.listed(CounterConfig.getInstance(), CounterAsset::isAbstract), CounterAsset.CODEC,
                ProcOwnerLayers::reloadCounters, List.of(stackAmounts()));
        return OwnerFileBinding.builder(inner.id(), inner::file)
                .below(inner::below)
                .entries(new OwnerFileBinding.Entries() {
                    @Override
                    @Nonnull
                    public List<String> ids() {
                        return inner.entryIds();
                    }

                    @Override
                    public boolean hasBelow(@Nonnull String id) {
                        return inner.entryHasBelow(id);
                    }

                    @Override
                    @Nullable
                    public org.bson.BsonDocument resolved(@Nonnull String id) {
                        return inner.entry(id);
                    }

                    @Override
                    public boolean accepts(@Nullable String id) {
                        return inner.acceptsEntryId(id);
                    }

                    @Override
                    public boolean put(@Nonnull java.nio.file.Path file, @Nonnull String id,
                            @Nonnull Map<String, Object> leaves) {
                        if (!inner.putEntry(id, leaves)) {
                            return false;
                        }
                        List<String> touched = new ArrayList<>();
                        for (String group : EMPTY_GROUPS) {
                            if (leaves.keySet().stream().anyMatch(k -> k.equals(group) || k.startsWith(group + "."))) {
                                touched.add(group);
                            }
                        }
                        JsonOverrideWriter.pruneEmptyGroups(file, id, touched);
                        return true;
                    }

                    @Override
                    public boolean remove(@Nonnull java.nio.file.Path file, @Nonnull String id) {
                        return inner.removeEntry(id);
                    }
                })
                .view(inner::ownerView)
                .reload(inner::reload)
                .build();
    }

    private static OwnerLift stackAmounts() {
        return OwnerLifts.words(STACK_AMOUNTS, CounterOwnerForm::amountWords, CounterOwnerForm::lowerAmounts);
    }

    /** An entry's stack rows as words, {@code Stat=amount}; null when it has none. */
    @Nullable
    static List<String> amountWords(@Nonnull JsonObject entry) {
        JsonElement rows = OwnerLifts.elementAt(entry, PER_STACK);
        if (rows == null || !rows.isJsonArray()) {
            return null;
        }
        List<String> out = new ArrayList<>();
        for (JsonElement row : rows.getAsJsonArray()) {
            if (!row.isJsonObject()) {
                continue;
            }
            JsonObject one = row.getAsJsonObject();
            String stat = OwnerLifts.text(one.get("Stat"));
            String amount = OwnerLifts.text(one.get("Amount"));
            out.add((stat == null ? "" : stat) + "=" + (amount == null ? "0" : amount));
        }
        return out;
    }

    private static Map<String, Object> lowerAmounts(@Nullable List<String> words, @Nonnull OwnerLift.Entry entry) {
        return lower(words, entry.below(), entry.inForce());
    }

    /**
     * The leaves a write of {@code words} puts in the file: the whole {@code PerStack} list, each row of the packs'
     * (else of {@code inForce}, for a counter only the owner's file holds) with only its {@code Amount} set from the
     * word at its place; the owner's list out for a Reset or for words that read as the packs' list. Pure.
     *
     * @throws IllegalArgumentException for a word whose number is not a number, a word naming another stat than its
     *                                  row's, or a list that is not one word for each row, so nothing is written
     */
    @Nonnull
    static Map<String, Object> lower(@Nullable List<String> words, @Nonnull JsonObject below,
            @Nonnull JsonObject inForce) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (words == null || words.isEmpty()) {
            out.put(PER_STACK, null);
            return out;
        }
        JsonElement packs = OwnerLifts.elementAt(below, PER_STACK);
        boolean fromPacks = packs != null && packs.isJsonArray() && packs.getAsJsonArray().size() > 0;
        JsonElement rows = fromPacks ? packs : OwnerLifts.elementAt(inForce, PER_STACK);
        JsonArray have = rows != null && rows.isJsonArray() ? rows.getAsJsonArray() : new JsonArray();
        if (have.size() != words.size()) {
            throw new IllegalArgumentException("needs one amount for each of the " + have.size()
                    + " stats a stack raises, in order: which stats a counter raises is in the pack's own file");
        }
        List<Object> list = new ArrayList<>();
        boolean changed = false;
        for (int i = 0; i < words.size(); i++) {
            String word = words.get(i);
            int eq = word.lastIndexOf('=');
            String number = word.substring(eq + 1).trim();
            double amount;
            try {
                amount = Double.parseDouble(number);
            } catch (NumberFormatException bad) {
                throw new IllegalArgumentException("'" + word + "' does not end in a number");
            }
            if (!Double.isFinite(amount)) {
                throw new IllegalArgumentException("'" + word + "' does not end in a number");
            }
            Object plain = OwnerLifts.javaValue(have.get(i));
            Map<String, Object> row = new LinkedHashMap<>();
            if (plain instanceof Map<?, ?> map) {
                map.forEach((key, value) -> row.put(String.valueOf(key), value));
            }
            String stat = String.valueOf(row.getOrDefault("Stat", ""));
            String named = eq > 0 ? word.substring(0, eq).trim() : "";
            if (!named.isEmpty() && !named.toLowerCase(Locale.ROOT).equals(stat.toLowerCase(Locale.ROOT))) {
                throw new IllegalArgumentException("'" + named + "' is not the stat of row " + (i + 1) + ", which is '"
                        + stat + "': which stats a counter raises is in the pack's own file");
            }
            Object before = row.get("Amount");
            if (!(before instanceof Number prior) || Double.compare(prior.doubleValue(), amount) != 0) {
                changed = true;
            }
            row.put("Amount", amount);
            list.add(row);
        }
        // Words that read as the packs' own rows leave nothing to write: the counter follows the packs again.
        out.put(PER_STACK, fromPacks && !changed ? null : list);
        return out;
    }
}
