package com.ziggfreed.common.achievement.asset;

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
 * Writes a FAMILY of achievements from one file, at
 * {@code Server/ZiggfreedCommon/AchievementGenerators/<Owner>/<Id>.json}: one achievement per member of a roster (each
 * tier of a ladder an owner keeps as rows) on one skeleton, without a file per member to keep in step.
 *
 * <pre>{@code
 * { "Base": "Yourmod_Champion_Base",
 *   "IdPattern": "Yourmod_Champion_{Tier}",
 *   "ForEach": [ { "Source": "ziggfreedcommon:rows", "Filter": { "Set": "Yourmod_Champion_Tiers" } } ],
 *   "Child": { "Criteria": { "tier": { "Target": "Yourmod_Champion_Tier_{Tier}" } },
 *              "Rewards": { "Auto": [ { "Kind": "Title", "Params": { "Title": "Yourmod_Champion_{Tier}" } } ] } } }
 * }</pre>
 *
 * <p><b>It writes ordinary achievements, nothing more</b> (zc-progression's {@code GeneratorCore}, the one expander
 * every family-writing store shares): each combination becomes an achievement file's worth of JSON with {@code Parent}
 * set to its {@code Base}, decoded against that achievement by the very codec a hand-written child goes through, so its
 * criteria merge by key over the Base's. The ids are ordinary achievement ids, which a player's record saves: a
 * hand-written file of the same id replaces the generated one, and an owner retunes one in
 * {@code mods/ziggfreedcommon/achievements.json} like any other. A generated achievement is no engine asset, so a
 * hand-written file cannot name one as its {@code Parent}: name the skeleton instead.
 *
 * <p><b>Axes multiply.</b> Two axes of three values write nine achievements; walk one roster (the rows source, so the
 * roster is written once for every family over it) rather than listing members here.
 */
@Internal
public final class AchievementGeneratorAsset
        implements JsonAssetWithMap<String, DefaultAssetMap<String, AchievementGeneratorAsset>>, GeneratorSpec {

    /** The store's content path; the folders below it are the author's own grouping. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/AchievementGenerators";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private Boolean enabled;
    @Nullable private String base;
    @Nullable private String idPattern;
    @Nullable private GeneratorAxisAsset[] forEach;
    @Nullable private JsonElement child;

    public static final AssetBuilderCodec<String, AchievementGeneratorAsset> CODEC = AssetBuilderCodec.builder(
                    AchievementGeneratorAsset.class,
                    AchievementGeneratorAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id == null ? null : id.toLowerCase(Locale.ROOT),
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether this generator writes its achievements at all; unauthored means true. Set false to "
                    + "take the whole family away without deleting the file.").add()
            .appendInherited(new KeyedCodec<>("Base", Codec.STRING, false),
                    (a, v) -> a.base = v, a -> a.base, (a, p) -> a.base = p.base)
            .documentation("The achievement every generated one inherits from, by id, usually a skeleton (Abstract) "
                    + "carrying what the family shares: its listing, its scoring, its criterion's kind. It takes "
                    + "{token} placeholders like IdPattern, so a member may sit under a skeleton of its own. A Base "
                    + "nobody ships writes nothing.").add()
            .appendInherited(new KeyedCodec<>("IdPattern", Codec.STRING, false),
                    (a, v) -> a.idPattern = v, a -> a.idPattern, (a, p) -> a.idPattern = p.idPattern)
            .documentation("How each generated achievement's id is spelled, with {token} placeholders. Include enough "
                    + "tokens to keep every combination distinct. An achievement id is saved in every player's "
                    + "record, so changing the pattern on a live server starts each one over.").add()
            .appendInherited(new KeyedCodec<>("ForEach",
                            new ArrayCodec<>(GeneratorAxisAsset.CODEC, GeneratorAxisAsset[]::new), false),
                    (a, v) -> a.forEach = v, a -> a.forEach, (a, p) -> a.forEach = p.forEach)
            .documentation("The axes to walk: usually one, the roster's rows (\"Source\": \"ziggfreedcommon:rows\", "
                    + "\"Filter\": { \"Set\": \"<set>\" }, any other Filter key keeping only the rows whose value of "
                    + "that name reads the same). Several axes multiply.").add()
            .appendInherited(new KeyedCodec<>("Child", JsonTreeCodec.object(), false),
                    (a, v) -> a.child = v, a -> a.child, (a, p) -> a.child = p.child)
            .documentation("The achievement body to write for each combination: a partial achievement file in the "
                    + "same shape as a hand-written one, with {token} placeholders wherever the members differ. Its "
                    + "Criteria merge by key over the Base's.").add()
            .build();

    public AchievementGeneratorAsset() {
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

    /** Does this generator write its achievements? Unauthored means true. */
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
