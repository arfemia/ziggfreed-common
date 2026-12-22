package com.ziggfreed.common.reputation;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDocument;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.reputation.asset.ReputationAsset;
import com.ziggfreed.common.reputation.asset.ReputationConfig;
import com.ziggfreed.common.reputation.asset.ReputationOwnerLayers;
import com.ziggfreed.common.util.Internal;

/**
 * The Reputations owner form's binding ({@code Server/ZiggfreedCommon/OwnerForms/Reputations.json}, an Entries form over
 * {@code mods/ziggfreedcommon/reputation.json}, a row per reputation). The file's one reserved setting is
 * {@code $Enabled} (every reputation off at once); each reputation's own leaves are its codec's.
 *
 * <p>The kill rows are a list that stands whole over the pack's under {@code Parent} or an owner file, so the form
 * reads them at one path, {@code KillAmounts}, a word per row in the file's order ({@code Group_A+Group_B=25}: the
 * groups it counts and the standing each kill moves), and a write puts the whole list back, each row as it reads now with
 * only its {@code Amount} changed. A row cannot be added or taken away there (which creatures count is the reputation's
 * own file), so a list of another length is refused and nothing is written. A Reset takes the owner's whole list out.
 *
 * <p>A change reads back through the store's own owner read and a rebuild of the reputations' tracks, the way a
 * pack load does, so a cap or a prestige reaches the next gain without a restart.
 */
@Internal
public final class ReputationOwnerForm {

    /** The owner file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + ReputationOwnerLayers.FILE;

    /** The form's path for the kill rows' amounts. */
    static final String KILL_AMOUNTS = "KillAmounts";

    private ReputationOwnerForm() {
    }

    /** The binding of {@code reputation.json}: its {@code $Enabled} switch and each reputation, one at a time. */
    @Nonnull
    public static OwnerFileBinding binding() {
        OwnerFileBinding inner = OwnerLifts.keyedStore(BINDING,
                () -> ReputationOwnerLayers.directory().resolve(ReputationOwnerLayers.FILE),
                ReputationConfig.getInstance(), ReputationAsset.CODEC, ReputationOwnerForm::reload,
                List.of(killAmounts()));
        return withSwitch(inner);
    }

    private static void reload() {
        ReputationOwnerLayers.reload();
        ReputationTracks.refresh();
    }

    /** {@code inner} with the file's {@code $Enabled} setting declared (it reads true unless the file says false). */
    @Nonnull
    static OwnerFileBinding withSwitch(@Nonnull OwnerFileBinding inner) {
        return OwnerFileBinding.builder(inner.id(), inner::file)
                .reserved(ReputationOwnerLayers.GLOBAL_SWITCH)
                .below((entry, path) -> entry != null ? inner.below(entry, path)
                        : ReputationOwnerLayers.GLOBAL_SWITCH.equals(path) ? Boolean.TRUE : null)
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
                    public BsonDocument resolved(@Nonnull String id) {
                        return inner.entry(id);
                    }

                    @Override
                    public boolean accepts(@Nullable String id) {
                        return inner.acceptsEntryId(id);
                    }

                    @Override
                    public boolean put(@Nonnull java.nio.file.Path file, @Nonnull String id,
                            @Nonnull Map<String, Object> leaves) {
                        return inner.putEntry(id, leaves);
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

    private static OwnerLift killAmounts() {
        return OwnerLifts.words(KILL_AMOUNTS, ReputationOwnerForm::amountWords,
                (words, entry) -> lowerAmounts(words, entry.inForce()));
    }

    /** An entry's kill rows as words, {@code Group_A+Group_B=25}; null when it has none. */
    @Nullable
    static List<String> amountWords(@Nonnull JsonObject entry) {
        JsonElement rows = OwnerLifts.elementAt(entry, "Kills");
        if (rows == null || !rows.isJsonArray()) {
            return null;
        }
        List<String> out = new ArrayList<>();
        for (JsonElement row : rows.getAsJsonArray()) {
            if (!row.isJsonObject()) {
                continue;
            }
            JsonObject kill = row.getAsJsonObject();
            List<String> groups = new ArrayList<>();
            JsonElement named = kill.get("NPCGroups");
            if (named != null && named.isJsonArray()) {
                for (JsonElement group : named.getAsJsonArray()) {
                    groups.add(group.getAsString());
                }
            }
            String amount = OwnerLifts.text(kill.get("Amount"));
            out.add(String.join("+", groups) + "=" + (amount == null ? "0" : amount));
        }
        return out;
    }

    /**
     * The leaves a write of {@code words} puts in the file: the whole {@code Kills} list, each row of {@code inForce}
     * (the reputation as it reads now) with only its {@code Amount} set from the word at its place, or the owner's whole
     * list out for a Reset (null words). Pure.
     *
     * @throws IllegalArgumentException for a word whose number is not a whole number, or a list that is not one word
     *                                  for each kill row, so nothing is written
     */
    @Nonnull
    static Map<String, Object> lowerAmounts(@Nullable List<String> words, @Nonnull JsonObject inForce) {
        Map<String, Object> out = new LinkedHashMap<>();
        if (words == null || words.isEmpty()) {
            out.put("Kills", null);
            return out;
        }
        JsonElement rows = OwnerLifts.elementAt(inForce, "Kills");
        JsonArray have = rows != null && rows.isJsonArray() ? rows.getAsJsonArray() : new JsonArray();
        if (have.size() != words.size()) {
            throw new IllegalArgumentException("needs one number for each of the " + have.size()
                    + " kill rows, in order: which creatures count is in the reputation's own file");
        }
        List<Object> list = new ArrayList<>();
        for (int i = 0; i < words.size(); i++) {
            String word = words.get(i);
            String number = word.substring(word.lastIndexOf('=') + 1).trim();
            int amount;
            try {
                amount = Integer.parseInt(number);
            } catch (NumberFormatException bad) {
                throw new IllegalArgumentException("'" + word + "' does not end in a whole number");
            }
            Object plain = OwnerLifts.javaValue(have.get(i));
            Map<String, Object> row = new LinkedHashMap<>();
            if (plain instanceof Map<?, ?> map) {
                map.forEach((key, value) -> row.put(String.valueOf(key), value));
            }
            row.put("Amount", amount);
            list.add(row);
        }
        out.put("Kills", list);
        return out;
    }
}
