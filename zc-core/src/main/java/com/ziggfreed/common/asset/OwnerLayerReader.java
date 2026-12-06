package com.ziggfreed.common.asset;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.JsonAsset;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.factor.ModGates;
import com.ziggfreed.common.util.OwnerFiles;
import com.ziggfreed.common.util.SafeLog;

/**
 * The ONE reader of a server owner's id-keyed override file ({@code mods/ziggfreedcommon/<x>.json})
 * into a keyed config's owner layer, shared by every domain that keeps such a file.
 *
 * <p>The shape every such file has is a map from an id to the leaves that id should read
 * differently, and every reader wants the same four rules: drop the previous owner layer FIRST so a
 * re-read never compounds one override on another; decode each entry AGAINST the pack layer's own
 * answer for that id, through the very same codec the pack file uses, so one leaf keeps the rest
 * and an author needs no second schema; treat a {@code $}-prefixed top-level key as file-level
 * documentation or marker rather than an entry ({@link OwnerFiles}); and refuse a newer
 * {@code $SchemaVersion} whole rather than misread it. A malformed entry costs that entry and one
 * line naming it, never the file; a malformed file costs its overrides, never the server.
 *
 * <p>Read AFTER the pack layer has merged: an owner entry has nothing to inherit from until the
 * packs have landed, which is why every caller runs from its store's own load event rather than
 * from setup.
 *
 * <p><b>Owner files follow the mod gate.</b> An entry whose id the last gated pack fold refused
 * ({@link AbstractKeyedAssetConfig#packModGateRefused}) goes with that file, before it is even decoded,
 * whatever it writes; and a gated store's caller passes its {@code missingMod} read, so an entry whose
 * own {@code Requires} gates on a missing mod takes its whole id out, exactly as a gated pack file would
 * (M295's ruling): the pack's version and the jar default under that id answer nothing, and the id reads
 * as refused ({@link AbstractKeyedAssetConfig#mergeOwnerLayer(Map, Map)}), so the owner's restriction is
 * never undone by a pack that ships the id ungated. Neither names the entry anywhere: the store logs one
 * counted line per missing mod under its contract label ({@code ModGates.reportOwnerOverrides}).
 */
public final class OwnerLayerReader {

    private OwnerLayerReader() {
    }

    /**
     * Read one owner file and replace {@code config}'s owner layer with what it says, for a store whose
     * files carry no mod gate of their own. An override of a pack file a gated fold refused still goes.
     *
     * @param logTag   the calling domain's log prefix, e.g. {@code "commerce"} or {@code "encounter"}
     * @param file     the owner file to read; a missing file is the common case and says nothing
     * @param noun     what one entry is CALLED in a line written for the server owner reading the log
     */
    public static <T extends JsonAsset<String>> void apply(@Nonnull String logTag, @Nonnull Path file,
            @Nonnull Class<T> assetClass, @Nonnull AssetBuilderCodec<String, T> codec,
            @Nonnull AbstractKeyedAssetConfig<T> config, @Nonnull String noun) {
        apply(logTag, file, assetClass, codec, config, noun, asset -> null);
    }

    /**
     * Read one owner file and replace {@code config}'s owner layer with what it says, following the mod
     * gate: an entry overriding a refused pack file is dropped, one whose own {@code Requires} names a
     * missing mod takes its whole id out of the store, and each is counted in the store's owner drop line.
     *
     * @param missingMod the store's read of a decoded entry's top-level {@code Requires} (its
     *                   {@code missingMod} helper): the mod that keeps it out, or null when it loads here
     */
    public static <T extends JsonAsset<String>> void apply(@Nonnull String logTag, @Nonnull Path file,
            @Nonnull Class<T> assetClass, @Nonnull AssetBuilderCodec<String, T> codec,
            @Nonnull AbstractKeyedAssetConfig<T> config, @Nonnull String noun,
            @Nonnull Function<T, String> missingMod) {
        apply(logTag, file, assetClass, codec, config, noun, missingMod, UnaryOperator.identity());
    }

    /**
     * {@link #apply(String, Path, Class, AssetBuilderCodec, AbstractKeyedAssetConfig, String, Function)} for a store
     * whose entries are filed under an id that may have moved: {@code idOf} answers the id an entry's key (trimmed,
     * lower-cased) is filed under now, so a store keyed by stat id files an override written under a renamed stat's
     * old id as the new id's (zc-entity's {@code StatIndexCache.currentId}). Every other rule is the same.
     *
     * @param idOf the id an owner key names in the store today; identity for a store whose ids never move
     */
    public static <T extends JsonAsset<String>> void apply(@Nonnull String logTag, @Nonnull Path file,
            @Nonnull Class<T> assetClass, @Nonnull AssetBuilderCodec<String, T> codec,
            @Nonnull AbstractKeyedAssetConfig<T> config, @Nonnull String noun,
            @Nonnull Function<T, String> missingMod, @Nonnull UnaryOperator<String> idOf) {

        // Drop the previous layer FIRST: every entry below resolves its own base out of the pack
        // layer, and leaving the last read's answers in place would stack one override on another.
        config.mergeOwnerLayer(Map.of());

        Layer<T> read = read(logTag, file, assetClass, codec, config::resolveBelowOwner, config.packModGateRefused(),
                missingMod, idOf, noun);
        if (read == null) {
            return;
        }
        config.mergeOwnerLayer(read.entries(), read.gatedOut());
        ModGates.reportOwnerOverrides(config.modGateStore(), read.dropped());
    }

    /**
     * What one read of an owner file found: each entry decoded over the layer under it (under that entry's own spelling,
     * {@link #spelledAs}), by lower-cased id; the ids an
     * entry gated on a missing mod takes out whole, each to that mod; and the missing mod of every entry the mod gate
     * dropped, one per entry, for the store's owner drop line ({@code ModGates.reportOwnerOverrides}).
     */
    public record Layer<T>(@Nonnull Map<String, T> entries, @Nonnull Map<String, String> gatedOut,
            @Nonnull List<String> dropped) {
    }

    /**
     * Read one owner file over a store that folds its own way ({@link OwnerEntryStore}, an offer store expanding
     * generators, an achievement store minting yearly copies): the same four rules as {@link #apply}, each entry
     * decoded over what {@code below} answers for its id (null for an id only the owner's file holds, which stands on
     * its own), nothing merged. The caller lays the entries over its fold, takes the {@code gatedOut} ids out whole and
     * reports {@code dropped} under its own label.
     *
     * @param below   the entry an id reads as under the owner's word, or null
     * @param refused the ids the store's last gated fold refused (lower-cased), each to its missing mod: an entry over
     *                one goes with it
     * @return null when the file is missing, blank, malformed or of a newer schema (nothing in force)
     */
    @Nullable
    public static <T extends JsonAsset<String>> Layer<T> read(@Nonnull String logTag, @Nonnull Path file,
            @Nonnull Class<T> assetClass, @Nonnull AssetBuilderCodec<String, T> codec,
            @Nonnull Function<String, T> below, @Nonnull Map<String, String> refused,
            @Nonnull Function<T, String> missingMod, @Nonnull String noun) {
        return read(logTag, file, assetClass, codec, below, refused, missingMod, UnaryOperator.identity(), noun);
    }

    @Nullable
    private static <T extends JsonAsset<String>> Layer<T> read(@Nonnull String logTag, @Nonnull Path file,
            @Nonnull Class<T> assetClass, @Nonnull AssetBuilderCodec<String, T> codec,
            @Nonnull Function<String, T> below, @Nonnull Map<String, String> refused,
            @Nonnull Function<T, String> missingMod, @Nonnull UnaryOperator<String> idOf, @Nonnull String noun) {
        JsonObject root = readEntries(logTag, file);
        if (root == null) {
            return null;
        }
        Layer<T> layer = decodeEntries(logTag, root, file, assetClass, codec, below, refused, missingMod, idOf,
                id -> true, noun);
        if (!layer.entries().isEmpty()) {
            SafeLog.info("[" + logTag + "] " + file + ": " + layer.entries().size() + " " + noun
                    + " override(s) in force");
        }
        return layer;
    }

    /**
     * The owner file's entries as written, for a store that decodes them in more than one pass
     * ({@link #decodeEntries}): null when the file is missing, blank, malformed or of a newer schema.
     */
    @Nullable
    public static JsonObject readEntries(@Nonnull String logTag, @Nonnull Path file) {
        JsonObject root = readObject(logTag, file);
        return root == null || !OwnerFiles.schemaReadable(root, logTag, file) ? null : root;
    }

    /**
     * Decode the entries of {@code root} (an owner file {@link #readEntries} read) whose lower-cased id {@code takes},
     * each over what {@code below} answers for it, by {@link #read}'s rules; nothing logged but a skipped entry. A store
     * whose generated entries decode over its own entries (an offer generator over an offer an owner retuned) decodes
     * the entries its generators read first, then the rest over what they wrote.
     */
    @Nonnull
    public static <T extends JsonAsset<String>> Layer<T> decodeEntries(@Nonnull String logTag,
            @Nonnull JsonObject root, @Nonnull Path file, @Nonnull Class<T> assetClass,
            @Nonnull AssetBuilderCodec<String, T> codec, @Nonnull Function<String, T> below,
            @Nonnull Map<String, String> refused, @Nonnull Function<T, String> missingMod,
            @Nonnull Predicate<String> takes, @Nonnull String noun) {
        return decodeEntries(logTag, root, file, assetClass, codec, below, refused, missingMod,
                UnaryOperator.identity(), takes, noun);
    }

    @Nonnull
    private static <T extends JsonAsset<String>> Layer<T> decodeEntries(@Nonnull String logTag,
            @Nonnull JsonObject root, @Nonnull Path file, @Nonnull Class<T> assetClass,
            @Nonnull AssetBuilderCodec<String, T> codec, @Nonnull Function<String, T> below,
            @Nonnull Map<String, String> refused, @Nonnull Function<T, String> missingMod,
            @Nonnull UnaryOperator<String> idOf, @Nonnull Predicate<String> takes, @Nonnull String noun) {
        Map<String, T> layer = new LinkedHashMap<>();
        Map<String, String> gatedOut = new LinkedHashMap<>();
        List<String> dropped = new ArrayList<>();
        for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
            String key = entry.getKey();
            if (OwnerFiles.isReservedKey(key)) {
                continue; // $Comment, $SchemaVersion and friends are file-level, not entries
            }
            String id = idOf.apply(key.trim().toLowerCase(Locale.ROOT)).toLowerCase(Locale.ROOT);
            if (!takes.test(id)) {
                continue;
            }
            if (refused.containsKey(id)) {
                dropped.add(refused.get(id)); // an override goes with the pack file the mod gate refused
                continue;
            }
            T base = below.apply(id);
            T decoded = decodeOver(logTag, entry.getValue(), spelledAs(base, id), assetClass, codec, base, null, file,
                    noun);
            if (decoded == null) {
                continue;
            }
            String missing = missingMod.apply(decoded);
            if (missing != null) {
                // Gated on a mod this server lacks: the whole id goes, the pack's own version included,
                // exactly as a gated pack file would.
                gatedOut.put(id, missing);
                dropped.add(missing);
                continue;
            }
            layer.put(id, decoded);
        }
        return new Layer<>(layer, gatedOut, dropped);
    }

    /** One entry, decoded against whatever the packs already say about its id, under that pack entry's spelling. */
    @Nullable
    public static <T extends JsonAsset<String>> T decode(@Nonnull String logTag, @Nullable JsonElement body,
            @Nonnull String id, @Nonnull Class<T> assetClass, @Nonnull AssetBuilderCodec<String, T> codec,
            @Nonnull AbstractKeyedAssetConfig<T> config, @Nonnull Path file, @Nonnull String noun) {
        T base = config.resolveBelowOwner(id);
        return decodeOver(logTag, body, spelledAs(base, id), assetClass, codec, base, null, file, noun);
    }

    /**
     * The id an owner entry keyed {@code id} (lower-cased) decodes under: the spelling of the entry it decodes over
     * ({@code base}, the pack's {@code Old_Mill}) where that is the same id read without case, so an audit line, a log
     * line and a screen name it as the pack does, with or without the owner's word; else {@code id} as it always was
     * (an id only the owner's file holds). Ids are still matched without case everywhere: the layer stays keyed by the
     * lower-cased id, and a save or an owner file holding the lower-cased spelling resolves as before. Pure.
     */
    @Nonnull
    static String spelledAs(@Nullable JsonAsset<String> base, @Nonnull String id) {
        String own = base == null ? null : base.getId();
        return own != null && own.trim().equalsIgnoreCase(id) ? own.trim() : id;
    }

    /**
     * One entry, decoded over {@code base} (null: it stands on its own) through the store's own codec, leaf by leaf,
     * exactly as a pack child over its {@code Parent}.
     *
     * @param parentKey the {@code Parent} the decoded value records (a store whose audit reads a file's parent passes
     *                  its base's own); null records the entry's own id over a base, none without one
     */
    @Nullable
    public static <T extends JsonAsset<String>> T decodeOver(@Nonnull String logTag, @Nullable JsonElement body,
            @Nonnull String id, @Nonnull Class<T> assetClass, @Nonnull AssetBuilderCodec<String, T> codec,
            @Nullable T base, @Nullable String parentKey, @Nonnull Path file, @Nonnull String noun) {

        if (body == null || !body.isJsonObject()) {
            SafeLog.warn("[" + logTag + "] " + file + ": the " + noun + " override '" + id
                    + "' is not a block of settings, so it was skipped");
            return null;
        }
        try {
            AssetExtraInfo.Data data = new AssetExtraInfo.Data(assetClass, id,
                    base == null ? null : parentKey != null ? parentKey : id);
            return codec.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(body.toString()), base,
                    new AssetExtraInfo<>(data));
        } catch (Exception e) {
            SafeLog.warn("[" + logTag + "] " + file + ": the " + noun + " override '" + id
                    + "' could not be read, so it was skipped: " + e.getMessage());
            return null;
        }
    }

    /**
     * The file as a JSON object, or null when there is nothing usable to read. A missing file is the
     * common case and says nothing; a malformed one warns and is left exactly as the owner wrote it.
     */
    @Nullable
    public static JsonObject readObject(@Nonnull String logTag, @Nonnull Path file) {
        try {
            if (!Files.exists(file)) {
                return null;
            }
            String body = Files.readString(file, StandardCharsets.UTF_8);
            if (body.isBlank()) {
                return null;
            }
            JsonElement root = JsonParser.parseString(body);
            if (root == null || !root.isJsonObject()) {
                SafeLog.warn("[" + logTag + "] " + file + " is not a block of entries keyed by id, so "
                        + "nothing in it is in force");
                return null;
            }
            return root.getAsJsonObject();
        } catch (Exception e) {
            SafeLog.warn("[" + logTag + "] could not read " + file + ", so nothing in it is in force: "
                    + e.getMessage());
            return null;
        }
    }
}
