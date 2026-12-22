package com.ziggfreed.common.stats;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerEntryStore;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;
import com.ziggfreed.common.util.SafeLog;

/**
 * The server owner's word on the caps stats are held at, at {@code mods/ziggfreedcommon/stat-ceilings.json}: a bare map
 * from a stat id to {@code {"Max": <number>}}, read by {@link CeilingTags} ahead of the {@code ZigCeiling} tag in the
 * stat's own file, so an owner changes a cap on a screen (the PvP resist caps, gather speed, build thrift, movement)
 * without shipping a same-id stat file.
 *
 * <pre>{@code
 * // mods/ziggfreedcommon/stat-ceilings.json
 * { "PvpResist": { "Max": 30 } }
 * }</pre>
 *
 * <p>The stats the screen lists are every loaded stat that writes a {@code ZigCeiling} tag, each beside the number its
 * file names. Read at setup and again after each save; an id no loaded stat names is kept as written.
 */
@Internal
public final class StatCeilings implements OwnerEntryStore<StatCeilings.Cap> {

    /** The owner file. */
    public static final String FILE = "stat-ceilings.json";

    /** The file's id among the owner files an in-game editor may write ({@code OwnerFileBindings}). */
    public static final String BINDING = "ziggfreedcommon/" + FILE;

    private static final StatCeilings INSTANCE = new StatCeilings();

    /** One stat's cap as the screen edits it. */
    public static final class Cap {

        @Nullable private Double max;

        public static final BuilderCodec<Cap> CODEC = BuilderCodec.builder(Cap.class, Cap::new)
                .append(new KeyedCodec<>("Max", Codec.DOUBLE, false), (o, v) -> o.max = v, o -> o.max)
                .documentation("The most the stat may reach, in its own units. Read ahead of the stat file's own "
                        + "ZigCeiling tag.").add()
                .build();

        public Cap() {
        }

        Cap(@Nullable Double max) {
            this.max = max;
        }

        /** The cap, or null for none written. */
        @Nullable
        public Double max() {
            return max;
        }
    }

    /** The owner's caps by lower-cased stat id. */
    private final Map<String, Double> owner = new ConcurrentHashMap<>();

    @Nonnull
    private static volatile Path directory = OwnerFiles.DIRECTORY;

    private StatCeilings() {
    }

    @Nonnull
    public static StatCeilings getInstance() {
        return INSTANCE;
    }

    /** Point the owner file at another directory (a test, or a consumer with its own data dir). */
    public static void setDirectory(@Nonnull Path dir) {
        directory = dir;
    }

    /** The owner file being read. */
    @Nonnull
    public static Path file() {
        return directory.resolve(FILE);
    }

    /** The cap the owner wrote for {@code statId}, or null for none. Any thread. */
    @Nullable
    public static Double ownerCeiling(@Nullable String statId) {
        return statId == null || INSTANCE.owner.isEmpty() ? null : INSTANCE.owner.get(statId.toLowerCase(Locale.ROOT));
    }

    /** (Re)read the owner file. Never throws. */
    public static void reload() {
        Map<String, Double> read = new LinkedHashMap<>();
        try {
            JsonObject root = OwnerLayerReader.readObject("stats", file());
            if (root != null) {
                for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
                    if (OwnerFiles.isReservedKey(entry.getKey()) || !entry.getValue().isJsonObject()) {
                        continue;
                    }
                    JsonElement max = entry.getValue().getAsJsonObject().get("Max");
                    if (max != null && max.isJsonPrimitive() && max.getAsJsonPrimitive().isNumber()
                            && Double.isFinite(max.getAsDouble())) {
                        read.put(entry.getKey().trim().toLowerCase(Locale.ROOT), max.getAsDouble());
                    }
                }
            }
        } catch (RuntimeException e) {
            SafeLog.warn("[stats] stat-ceilings.json could not be read, so no owner cap is in force: " + e.getMessage());
            read.clear();
        }
        INSTANCE.owner.clear();
        INSTANCE.owner.putAll(read);
        if (!read.isEmpty()) {
            SafeLog.info("[stats] stat-ceilings.json: " + read.size() + " stat ceiling override(s) in force");
        }
    }

    /** The binding of the owner file: one stat at a time, the Default each stat file's own tag. */
    @Nonnull
    public static OwnerFileBinding binding() {
        return OwnerLifts.keyedStore(BINDING, StatCeilings::file, INSTANCE, Cap.CODEC, StatCeilings::reload,
                List.of());
    }

    // ==================== the store the screen edits ====================

    /** The stat ids that write a ceiling tag, as each stat spells its id; sorted. */
    @Nonnull
    private static Map<String, String> tagged() {
        Map<String, String> out = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        try {
            var stats = EntityStatType.getAssetMap();
            if (stats != null) {
                for (Map.Entry<String, EntityStatType> entry : stats.getAssetMap().entrySet()) {
                    if (CeilingTags.tagged(entry.getValue())) {
                        out.put(entry.getKey(), entry.getKey());
                    }
                }
            }
        } catch (Throwable t) {
            // a unit-test JVM has no stat store: nothing listed
        }
        return out;
    }

    @Override
    @Nonnull
    public Map<String, Cap> all() {
        Map<String, Cap> out = new LinkedHashMap<>();
        for (String id : tagged().keySet()) {
            Cap cap = resolve(id);
            if (cap != null) {
                out.put(id, cap);
            }
        }
        for (Map.Entry<String, Double> entry : owner.entrySet()) {
            boolean listed = out.keySet().stream().anyMatch(id -> id.equalsIgnoreCase(entry.getKey()));
            if (!listed) {
                out.put(entry.getKey(), new Cap(entry.getValue()));
            }
        }
        return out;
    }

    @Override
    @Nullable
    public Cap resolve(@Nonnull String id) {
        Double written = owner.get(id.toLowerCase(Locale.ROOT));
        if (written != null) {
            return new Cap(written);
        }
        return resolveBelowOwner(id);
    }

    @Override
    @Nullable
    public Cap resolveBelowOwner(@Nonnull String id) {
        Double tag = CeilingTags.tagCeiling(id);
        return tag == null ? null : new Cap(tag);
    }

    @Override
    public boolean acceptsOwnerEntryId(@Nullable String id) {
        return AbstractKeyedAssetConfig.isOwnerEntryId(id);
    }

    @Override
    public boolean putOwnerLeaves(@Nonnull Path ownerFile, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
        return AbstractKeyedAssetConfig.putOwnerLeavesIn(ownerFile, id, leaves);
    }

    @Override
    public boolean removeOwnerEntry(@Nonnull Path ownerFile, @Nonnull String id) {
        return AbstractKeyedAssetConfig.removeOwnerEntryIn(ownerFile, id);
    }
}
