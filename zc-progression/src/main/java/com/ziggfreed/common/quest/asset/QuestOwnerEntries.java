package com.ziggfreed.common.quest.asset;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.stream.Stream;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerEntryStore;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.progress.asset.RewardAmountLift;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.JsonOverrideWriter;
import com.ziggfreed.common.util.OwnerFiles;
import com.ziggfreed.common.util.SafeLog;

/**
 * The quest owner folder ({@code mods/ziggfreedcommon/quests/<Id>.json}, {@link QuestOwnerLayers}) as an owner form
 * edits it: one entry per quest, written into that quest's own file. The folder reads as one object keyed by file name
 * to a form (zc-presentation's owner form plan), each quest is listed from the loaded and contributed layers laid under
 * the owner's word, and a write goes to that quest's file through {@link JsonOverrideWriter}, which keeps every other
 * leaf the file holds. A quest a generator writes is not listed: an owner file decodes against the loaded layers alone,
 * so a file under a generated id would stand on its own as a new, nearly empty quest. A skeleton ({@code Abstract}) is
 * not listed either, since the quests that inherit it are folded when they load.
 *
 * <p>The in-game quest editor opens only quests the server's own content pack holds (the ones made in game), so a quest
 * a pack ships is tuned here and nowhere else in game; a quest the editor made may be tuned here as well, the owner
 * file laying over what the editor saved.
 *
 * <p>The lifts read what a quest's own paths cannot address: the objectives' amounts as one list of words, the
 * rolling wait and a calendar allowance's window as a number of minutes each (the codec adds a duration's units, so
 * one unit written alone would add to the pack's), and the reward amounts of each list ({@link RewardAmountLift}).
 */
@Internal
public final class QuestOwnerEntries implements OwnerEntryStore<QuestAsset> {

    /** The owner folder's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + QuestOwnerLayers.FOLDER;

    /** The form path of the objectives' amounts, one {@code step=amount} word each. */
    public static final String OBJECTIVE_AMOUNTS = "ObjectiveAmounts";

    /** The form path of the rolling wait in minutes. */
    public static final String COOLDOWN_MINUTES = "Repeat.CooldownMinutes";

    /** The form path of a calendar allowance's window length in minutes. */
    public static final String EVERY_MINUTES = "Repeat.Reset.EveryMinutes";

    /** The form paths of the two reward lists' amounts. */
    public static final String CLAIM_AMOUNTS = "ClaimAmounts";
    public static final String AUTO_AMOUNTS = "AutoAmounts";

    private static final String COOLDOWN = "Repeat.Cooldown";

    private static final String EVERY = "Repeat.Reset.Every";

    /** A quest's repeat rule, the group the Repeats, Resets and Runs forms write inside. */
    private static final String REPEAT = "Repeat";

    /**
     * The groups a form's Reset can leave empty, dotted from the quest file's root (a quest's own file is its entry),
     * deepest first: those inside {@link #REPEAT}, then {@code Repeat} itself.
     */
    static final List<String> REPEAT_GROUPS = List.of(REPEAT + ".Cooldown", EVERY, REPEAT + ".Reset",
            REPEAT + ".PerRun", REPEAT);

    private static final List<String> UNITS = List.of("Weeks", "Days", "Hours", "Minutes", "Seconds");
    private static final long[] UNIT_SECONDS = {604_800L, 86_400L, 3_600L, 60L, 1L};

    /** How long a read of the layers is reused: a listing asks once per quest. */
    private static final long HOLD_MS = 2_000L;

    private static final QuestOwnerEntries INSTANCE = new QuestOwnerEntries();

    private record Snapshot(long at, @Nonnull Map<String, QuestAsset> inForce, @Nonnull Map<String, QuestAsset> below) {
    }

    @Nullable
    private volatile Snapshot snapshot;

    private QuestOwnerEntries() {
    }

    @Nonnull
    public static QuestOwnerEntries getInstance() {
        return INSTANCE;
    }

    /** The folder, as the binding's file. */
    @Nonnull
    public static Path folder() {
        return QuestOwnerLayers.folder();
    }

    /** Forget what was read, so the next ask reads the layers again (after a write). */
    public void forget() {
        snapshot = null;
    }

    /**
     * The binding of the folder, edited one quest at a time; {@code reload} publishes the quest catalogue again after
     * a write.
     */
    @Nonnull
    public static OwnerFileBinding binding(@Nonnull Runnable reload) {
        return OwnerLifts.keyedStore(BINDING, QuestOwnerEntries::folder, INSTANCE, QuestAsset.CODEC, () -> {
            INSTANCE.forget();
            reload.run();
        }, lifts());
    }

    /** The lifts a quest's form reads through. */
    @Nonnull
    public static List<OwnerLift> lifts() {
        return List.of(
                OwnerLifts.mapWords(OBJECTIVE_AMOUNTS, "Objectives", "Amount"),
                cooldownMinutes(),
                minutes(EVERY_MINUTES, EVERY),
                RewardAmountLift.of(CLAIM_AMOUNTS, "Rewards.Claim"),
                RewardAmountLift.of(AUTO_AMOUNTS, "Rewards.Auto"));
    }

    // ==================== the store ====================

    @Nonnull
    private Snapshot read() {
        Snapshot held = snapshot;
        long now = System.currentTimeMillis();
        if (held != null && now - held.at() < HOLD_MS) {
            return held;
        }
        QuestAssetStore store = QuestAssetStore.getInstance();
        Snapshot fresh = new Snapshot(now, store.composedAssets(), store.belowOwner());
        snapshot = fresh;
        return fresh;
    }

    @Override
    @Nonnull
    public Map<String, QuestAsset> all() {
        Map<String, QuestAsset> out = new LinkedHashMap<>();
        read().inForce().forEach((id, quest) -> {
            if (quest != null && !quest.isAbstract()) {
                out.put(id, quest);
            }
        });
        return out;
    }

    @Override
    @Nullable
    public QuestAsset resolve(@Nonnull String id) {
        QuestAsset quest = read().inForce().get(id.trim().toLowerCase(Locale.ROOT));
        return quest == null || quest.isAbstract() ? null : quest;
    }

    @Override
    @Nullable
    public QuestAsset resolveBelowOwner(@Nonnull String id) {
        return read().below().get(id.trim().toLowerCase(Locale.ROOT));
    }

    @Override
    public boolean acceptsOwnerEntryId(@Nullable String id) {
        return AbstractKeyedAssetConfig.isOwnerEntryId(id) && !OwnerFiles.isReservedKey(id);
    }

    @Override
    public boolean putOwnerLeaves(@Nonnull Path ownerFolder, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
        if (!acceptsOwnerEntryId(id)) {
            return false;
        }
        for (String path : leaves.keySet()) {
            if (!AbstractKeyedAssetConfig.isOwnerFileLeafPath(path)) {
                return false;
            }
        }
        Path file = fileOf(ownerFolder, id);
        if (leaves.isEmpty()) {
            return Files.isRegularFile(file) || JsonOverrideWriter.setLeaves(file, new LinkedHashMap<>());
        }
        boolean written = JsonOverrideWriter.setLeaves(file, leaves);
        if (written) {
            pruneRepeat(file, leaves.keySet());
            forget();
        }
        return written;
    }

    /**
     * A Reset can leave a quest's repeat rule an empty group, and a bare group still reads as written: an empty
     * {@code Repeat} makes the quest repeatable once its pack drops its own rule, an empty {@code Reset} or
     * {@code PerRun} gives it an allowance its pack never had. The groups inside {@code Repeat} that this write touched
     * and left empty go ({@link JsonOverrideWriter#pruneEmptyGroups}, deepest first), then {@code Repeat} itself once
     * nothing is left in it: a quest's own file is its entry, so {@code Repeat} sits at the file's root.
     */
    private static void pruneRepeat(@Nonnull Path file, @Nonnull Collection<String> written) {
        List<String> touched = JsonOverrideWriter.touchedGroups(REPEAT_GROUPS, written);
        if (!touched.isEmpty()) {
            JsonOverrideWriter.pruneEmptyGroups(file, touched);
        }
    }

    @Override
    public boolean removeOwnerEntry(@Nonnull Path ownerFolder, @Nonnull String id) {
        if (!acceptsOwnerEntryId(id)) {
            return false;
        }
        Path file = fileOf(ownerFolder, id);
        try {
            Files.deleteIfExists(file);
            forget();
            return true;
        } catch (IOException e) {
            SafeLog.warn("[quest] the owner file " + file + " could not be taken out: " + e.getMessage());
            return false;
        }
    }

    /** The quest's own file in {@code folder} (any casing of its name), else {@code <id>.json} there. */
    @Nonnull
    static Path fileOf(@Nonnull Path folder, @Nonnull String id) {
        String wanted = id.trim() + ".json";
        if (Files.isDirectory(folder)) {
            try (Stream<Path> files = Files.list(folder)) {
                for (Path file : files.toList()) {
                    if (file.getFileName().toString().equalsIgnoreCase(wanted)) {
                        return file;
                    }
                }
            } catch (IOException e) {
                SafeLog.warn("[quest] the owner folder " + folder + " could not be listed: " + e.getMessage());
            }
        }
        return folder.resolve(wanted.toLowerCase(Locale.ROOT));
    }

    // ==================== the minutes lifts ====================

    /** {@code Repeat.Cooldown} as {@value #COOLDOWN_MINUTES} ({@link #minutes}). */
    @Nonnull
    static OwnerLift cooldownMinutes() {
        return minutes(COOLDOWN_MINUTES, COOLDOWN);
    }

    /**
     * A duration group ({@code Weeks}, {@code Days}, {@code Hours}, {@code Minutes}, {@code Seconds}, adding up) at
     * {@code group} as {@code formPath}: the group's units summed to whole minutes. A write puts every unit, the other
     * four at 0, so the pack's own units never add to the typed length; a Reset takes all five out. The rolling wait
     * ({@code Repeat.Cooldown}) and a calendar allowance's window ({@code Repeat.Reset.Every}) both read through it.
     */
    @Nonnull
    static OwnerLift minutes(@Nonnull String formPath, @Nonnull String group) {
        return new OwnerLift() {
            @Override
            public void lift(@Nonnull JsonObject entry) {
                JsonObject units = OwnerLifts.objectAt(entry, group);
                if (units != null) {
                    OwnerLifts.put(entry, formPath, new JsonPrimitive(minutesOf(units)));
                }
            }

            @Override
            public boolean owns(@Nonnull String path) {
                return formPath.equals(path);
            }

            @Override
            @Nonnull
            public Map<String, Object> lower(@Nonnull String path, @Nullable Object value, @Nonnull Entry entry) {
                return lowerMinutes(group, value);
            }
        };
    }

    /** A cooldown group's total in whole minutes (a part of a minute is dropped). */
    static long minutesOf(@Nonnull JsonObject group) {
        long seconds = 0L;
        for (int i = 0; i < UNITS.size(); i++) {
            JsonElement unit = group.get(UNITS.get(i));
            if (unit != null && unit.isJsonPrimitive() && unit.getAsJsonPrimitive().isNumber()) {
                seconds += Math.max(0L, unit.getAsLong()) * UNIT_SECONDS[i];
            }
        }
        return seconds / 60L;
    }

    /** {@link #lowerMinutes} for the rolling wait. Pure. */
    @Nonnull
    static Map<String, Object> lowerCooldown(@Nullable Object value) {
        return lowerMinutes(COOLDOWN, value);
    }

    /**
     * The leaves a typed number of minutes puts in the duration group at {@code group}, or the five units out for a
     * blank (a Reset). Pure.
     *
     * @throws IllegalArgumentException for a value that is no whole number of 0 or more
     */
    @Nonnull
    static Map<String, Object> lowerMinutes(@Nonnull String group, @Nullable Object value) {
        Map<String, Object> out = new LinkedHashMap<>();
        String text = value == null ? "" : String.valueOf(value).trim();
        if (text.isEmpty()) {
            for (String unit : UNITS) {
                out.put(group + "." + unit, null);
            }
            return out;
        }
        long minutes;
        try {
            minutes = (long) Double.parseDouble(text);
            if (minutes < 0L || minutes > Integer.MAX_VALUE || Math.abs(Double.parseDouble(text) - minutes) > 1e-9) {
                throw new NumberFormatException(text);
            }
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("the length is a whole number of minutes, 0 or more");
        }
        for (String unit : UNITS) {
            out.put(group + "." + unit, "Minutes".equals(unit) ? (Object) (int) minutes : (Object) 0);
        }
        return out;
    }
}
