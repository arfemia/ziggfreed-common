package com.ziggfreed.common.track.source;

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

/**
 * Writes a FAMILY of track sources from one file, at {@code Server/ZiggfreedCommon/TrackSourceGenerators/<Owner>/<Id>.json}:
 * one source per member of a roster (each school's hits, each healer's heals) on one skeleton, without a file per
 * member to keep in step.
 *
 * <pre>{@code
 * { "Base": "Yours_Heal_Xp",
 *   "IdPattern": "Yours_{School}_Heal_Xp",
 *   "ForEach": [ { "Source": "ziggfreedcommon:rows", "Filter": { "Set": "Yours_Schools", "Heals": "true" } } ],
 *   "Child": { "Track": "{School}", "When": { "Kind": "HEAL_GIVEN", "Qualifier": "{School}" } } }
 * }</pre>
 *
 * <p><b>It writes ordinary sources, nothing more</b> (zc-progression's {@code GeneratorCore}, the one expander every
 * family-writing store shares): each combination becomes a source file's worth of JSON with {@code Parent} set to its
 * {@code Base}, decoded against that source by the very codec a hand-written child goes through, so its rows merge by
 * key over the Base's. {@code Base} takes tokens too, so a member may sit under a skeleton of its own (the extra rows
 * only it pays). The ids are ordinary source ids: a hand-written file of the same id replaces the generated source
 * (generated sources fold first), and an owner retunes one in {@code track-sources.json} like any other. A generated
 * source is no engine asset, so a hand-written file cannot name one as its {@code Parent}: name the skeleton instead.
 *
 * <p><b>Axes multiply.</b> Two axes of three values write nine sources; walk one roster (the rows source, so the
 * roster is written once for every family over it) rather than listing members here.
 */
public final class TrackSourceGeneratorAsset
        implements JsonAssetWithMap<String, DefaultAssetMap<String, TrackSourceGeneratorAsset>>, GeneratorSpec {

    /** The store's content path; the folders below it are the author's own grouping. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/TrackSourceGenerators";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private Boolean enabled;
    @Nullable private String base;
    @Nullable private String idPattern;
    @Nullable private GeneratorAxisAsset[] forEach;
    @Nullable private JsonElement child;

    public static final AssetBuilderCodec<String, TrackSourceGeneratorAsset> CODEC = AssetBuilderCodec.builder(
                    TrackSourceGeneratorAsset.class,
                    TrackSourceGeneratorAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id == null ? null : id.toLowerCase(Locale.ROOT),
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether this generator writes its sources at all; unauthored means true. Set false to "
                    + "take the whole family away without deleting the file.").add()
            .appendInherited(new KeyedCodec<>("Base", Codec.STRING, false),
                    (a, v) -> a.base = v, a -> a.base, (a, p) -> a.base = p.base)
            .documentation("The track source every generated source inherits from, by id, usually a skeleton "
                    + "(Abstract) carrying what the family shares: its moment, its rate, its group. It takes {token} "
                    + "placeholders like IdPattern, so a member may sit under a skeleton of its own. A Base nobody "
                    + "ships writes nothing.").add()
            .appendInherited(new KeyedCodec<>("IdPattern", Codec.STRING, false),
                    (a, v) -> a.idPattern = v, a -> a.idPattern, (a, p) -> a.idPattern = p.idPattern)
            .documentation("How each generated source's id is spelled, with {token} placeholders. Include enough "
                    + "tokens to keep every combination distinct. A source id is what an owner's retune in "
                    + "track-sources.json names, so changing the pattern on a live server orphans those entries.").add()
            .appendInherited(new KeyedCodec<>("ForEach",
                            new ArrayCodec<>(GeneratorAxisAsset.CODEC, GeneratorAxisAsset[]::new), false),
                    (a, v) -> a.forEach = v, a -> a.forEach, (a, p) -> a.forEach = p.forEach)
            .documentation("The axes to walk: usually one, the roster's rows (\"Source\": \"ziggfreedcommon:rows\", "
                    + "\"Filter\": { \"Set\": \"<set>\" }, any other Filter key keeping only the rows whose value of "
                    + "that name reads the same). Several axes multiply.").add()
            .appendInherited(new KeyedCodec<>("Child", JsonTreeCodec.object(), false),
                    (a, v) -> a.child = v, a -> a.child, (a, p) -> a.child = p.child)
            .documentation("The source body to write for each combination: a partial track source file in the same "
                    + "shape as a hand-written one, with {token} placeholders wherever the members differ. Its Rows "
                    + "merge by key over the Base's.").add()
            .build();

    public TrackSourceGeneratorAsset() {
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

    /** Does this generator write its sources? Unauthored means true. */
    @Override
    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    /**
     * The Base as written, trimmed, its tokens unfilled (the core fills and lower-cases it per row); null when
     * unauthored.
     */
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
