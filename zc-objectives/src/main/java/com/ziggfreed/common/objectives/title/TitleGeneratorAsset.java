package com.ziggfreed.common.objectives.title;

import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.codec.JsonTreeCodec;
import com.ziggfreed.common.progress.asset.GeneratorAxisAsset;
import com.ziggfreed.common.progress.asset.GeneratorSpec;
import com.ziggfreed.common.util.Internal;

/**
 * Writes a FAMILY of titles from one file, at {@code Server/ZiggfreedCommon/TitleGenerators/<Owner>/<Id>.json}: one
 * title per member of a roster (each tier of a ladder an owner keeps as rows) on one skeleton, named by one key whose
 * slots the members fill, without a file per member to keep in step.
 *
 * <pre>{@code
 * { "Base": "Yourmod_Champion_Base",
 *   "IdPattern": "Yourmod_Champion_{Tier}",
 *   "ForEach": [ { "Source": "ziggfreedcommon:rows", "Filter": { "Set": "Yourmod_Champion_Tiers" } } ],
 *   "Child": { "Text": { "TitleKey": "yourmod.title.champion", "TextArgs": { "Title": [ "{Tier}" ] } } } }
 * }</pre>
 *
 * <p><b>It writes ordinary titles, nothing more</b> (zc-progression's {@code GeneratorCore}, the one expander every
 * family-writing store shares): each combination becomes a title file's worth of JSON with {@code Parent} set to its
 * {@code Base}, a skeleton ({@code "Abstract": true}) carrying what the family shares, decoded against it by the codec
 * a hand-written child goes through. The ids are ordinary title ids, which a player's titles save: a hand-written file
 * of the same id replaces the generated title, and an owner retunes one in {@code mods/ziggfreedcommon/titles.json}
 * like any other.
 */
@Internal
public final class TitleGeneratorAsset
        implements JsonAssetWithMap<String, DefaultAssetMap<String, TitleGeneratorAsset>>, GeneratorSpec {

    /** The store's content path; the folders below it are the author's own grouping. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/TitleGenerators";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private Boolean enabled;
    @Nullable private String base;
    @Nullable private String idPattern;
    @Nullable private GeneratorAxisAsset[] forEach;
    @Nullable private JsonElement child;

    public static final AssetBuilderCodec<String, TitleGeneratorAsset> CODEC = AssetBuilderCodec.builder(
                    TitleGeneratorAsset.class,
                    TitleGeneratorAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id == null ? null : id.toLowerCase(Locale.ROOT),
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether this generator writes its titles at all; unauthored means true. Set false to take "
                    + "the whole family away without deleting the file (a player who earned one keeps it, unshown).")
            .add()
            .appendInherited(new KeyedCodec<>("Base", Codec.STRING, false),
                    (a, v) -> a.base = v, a -> a.base, (a, p) -> a.base = p.base)
            .documentation("The title every generated one inherits from, by id: a skeleton (Abstract) carrying what the "
                    + "family shares, its words, its order, whether it stays a secret until earned. It takes {token} "
                    + "placeholders like IdPattern. A Base nobody ships writes nothing.").add()
            .appendInherited(new KeyedCodec<>("IdPattern", Codec.STRING, false),
                    (a, v) -> a.idPattern = v, a -> a.idPattern, (a, p) -> a.idPattern = p.idPattern)
            .documentation("How each generated title's id is spelled, with {token} placeholders. Include enough tokens "
                    + "to keep every combination distinct. A title id is saved with every player who earns it, so "
                    + "changing the pattern on a live server leaves those players holding ids nothing writes.").add()
            .appendInherited(new KeyedCodec<>("ForEach",
                            new ArrayCodec<>(GeneratorAxisAsset.CODEC, GeneratorAxisAsset[]::new), false),
                    (a, v) -> a.forEach = v, a -> a.forEach, (a, p) -> a.forEach = p.forEach)
            .documentation("The axes to walk: usually one, the roster's rows (\"Source\": \"ziggfreedcommon:rows\", "
                    + "\"Filter\": { \"Set\": \"<set>\" }, any other Filter key keeping only the rows whose value of "
                    + "that name reads the same). Several axes multiply.").add()
            .appendInherited(new KeyedCodec<>("Child", JsonTreeCodec.object(), false),
                    (a, v) -> a.child = v, a -> a.child, (a, p) -> a.child = p.child)
            .documentation("The title body to write for each combination: a partial title file in the same shape as a "
                    + "hand-written one, with {token} placeholders wherever the members differ (a TextArgs slot, so one "
                    + "key names every member).").add()
            .build();

    public TitleGeneratorAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    @Override
    @Nonnull
    public String generatorId() {
        return id == null ? "" : id;
    }

    /** Does this generator write its titles? Unauthored means true. */
    @Override
    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    /** The Base as written, trimmed, its tokens unfilled; null when unauthored. */
    @Override
    @Nullable
    public String getBase() {
        return base == null || base.isBlank() ? null : base.trim();
    }

    @Override
    @Nullable
    public String getIdPattern() {
        return idPattern;
    }

    @Override
    @Nonnull
    public GeneratorAxisAsset[] axesOrEmpty() {
        return forEach == null ? new GeneratorAxisAsset[0] : forEach;
    }

    /** The authored child body, or null when the generator writes nothing. */
    @Override
    @Nullable
    public JsonObject getChild() {
        return child != null && child.isJsonObject() ? child.getAsJsonObject() : null;
    }
}
