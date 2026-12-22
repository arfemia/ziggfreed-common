package com.ziggfreed.common.instance.claims;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.ziggfreed.common.loot.diminish.DiminishSpec;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.util.Internal;

/**
 * The Reward Chests owner form's binding ({@code Server/ZiggfreedCommon/OwnerForms/Reward_Chests.json}, an Entries
 * form over {@code mods/ziggfreedcommon/reward-chests.json}, a row per chest file). Every path is the chest's own leaf
 * but the two diminishing groups ({@code Contents.Diminish} and {@code Opener.Diminish}). A group's steps are a list of
 * numbers and its window a word, and the group stands whole over the layer under it, so a half written alone would
 * reset the other: the binding lifts each group to two plain paths, {@code <Group>.DiminishSteps} (numbers as words)
 * and {@code <Group>.DiminishWindow}, and a write of either writes the whole group, the other half as it reads now
 * (carried, so a save that changes both keeps both typed values). A
 * Reset takes the owner's whole group out. Pure over a JSON tree: {@link #lower} is the tested rule.
 */
@Internal
public final class RewardChestForm {

    /** The owner file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + RewardChestOwnerLayers.FILE;

    /** The groups that hold a {@code Diminish}: the chest's own contents and its opener's reward. */
    private static final List<String> GROUPS = List.of("Contents", "Opener");

    private static final String STEPS = "DiminishSteps";
    private static final String WINDOW = "DiminishWindow";

    private RewardChestForm() {
    }

    /** The binding of {@code reward-chests.json}, edited one chest at a time. */
    @Nonnull
    public static OwnerFileBinding binding() {
        List<OwnerLift> lifts = new ArrayList<>();
        for (String group : GROUPS) {
            lifts.add(diminishLift(group));
        }
        return OwnerLifts.keyedStore(BINDING, RewardChestOwnerLayers::file, RewardChestConfig.getInstance(),
                RewardChestAsset.CODEC, RewardChestOwnerLayers::reload, lifts);
    }

    /** The lift of one group's {@code Diminish} to {@code <Group>.DiminishSteps} and {@code <Group>.DiminishWindow}, for any store that keeps one (a dungeon's {@code Rewards}). */
    public static OwnerLift diminishLift(@Nonnull String group) {
        return new OwnerLift() {
            @Override
            public void lift(@Nonnull JsonObject entry) {
                JsonObject diminish = OwnerLifts.objectAt(entry, group + ".Diminish");
                if (diminish == null) {
                    return;
                }
                JsonElement steps = diminish.get("Steps");
                if (steps != null && steps.isJsonArray()) {
                    JsonArray words = new JsonArray();
                    for (JsonElement step : steps.getAsJsonArray()) {
                        String text = OwnerLifts.text(step);
                        if (text != null) {
                            words.add(text);
                        }
                    }
                    OwnerLifts.put(entry, group + "." + STEPS, words);
                }
                String window = OwnerLifts.text(diminish.get("Window"));
                if (window != null) {
                    OwnerLifts.put(entry, group + "." + WINDOW, new JsonPrimitive(window));
                }
            }

            @Override
            public boolean owns(@Nonnull String path) {
                return path.equals(group + "." + STEPS) || path.equals(group + "." + WINDOW);
            }

            @Override
            @Nonnull
            public Map<String, Object> lower(@Nonnull String path, @Nullable Object value, @Nonnull Entry entry) {
                return RewardChestForm.lower(group, path.endsWith("." + STEPS), value, entry.inForce());
            }
        };
    }

    /**
     * The leaves a write of one half of a group's diminishing returns puts in the file: the whole group, the half not
     * written taken from {@code inForce} (the chest as it reads now), or the owner's whole group out for a Reset (null
     * or empty value). Pure.
     *
     * @param steps true when the written half is the steps, false for the window
     * @throws IllegalArgumentException for a step that is no number of 0 or more, or a window that is neither Daily,
     *                                  Weekly nor a span such as 10m, so nothing is written
     */
    @Nonnull
    static Map<String, Object> lower(@Nonnull String group, boolean steps, @Nullable Object value,
            @Nonnull JsonObject inForce) {
        Map<String, Object> out = new LinkedHashMap<>();
        String base = group + ".Diminish";
        List<Double> numbers = null;
        String window = null;
        if (steps) {
            List<String> words = OwnerLifts.wordsOf(value);
            if (words.isEmpty()) {
                out.put(base, null);
                return out;
            }
            numbers = DiminishSpec.parseStepWords(words);
            if (numbers.size() != words.size()) {
                throw new IllegalArgumentException("every step is a number of 0 or more");
            }
            window = OwnerLifts.text(OwnerLifts.elementAt(inForce, base + ".Window"));
        } else {
            window = value == null ? "" : String.valueOf(value).trim();
            if (window.isEmpty()) {
                out.put(base, null);
                return out;
            }
            if (DiminishSpec.Window.byWord(window) == null && DiminishSpec.spanMs(window) <= 0L) {
                throw new IllegalArgumentException("the window is Daily, Weekly or a span such as 10m");
            }
            JsonElement now = OwnerLifts.elementAt(inForce, base + ".Steps");
            if (now != null && now.isJsonArray()) {
                numbers = new ArrayList<>();
                for (JsonElement step : now.getAsJsonArray()) {
                    numbers.add(step.getAsDouble());
                }
            }
        }
        // The half typed is the write; the other half is carried, giving way to the same save's own write of it.
        if (numbers != null) {
            Object list = new ArrayList<Object>(numbers);
            out.put(base + ".Steps", steps ? list : new OwnerLift.Carry(list));
        }
        if (window != null) {
            out.put(base + ".Window", steps ? new OwnerLift.Carry(window) : window);
        }
        return out;
    }
}
