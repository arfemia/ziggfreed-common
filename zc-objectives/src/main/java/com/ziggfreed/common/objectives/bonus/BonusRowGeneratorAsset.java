package com.ziggfreed.common.objectives.bonus;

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
 * Writes a FAMILY of bonus rows from one file, at {@code Server/ZiggfreedCommon/BonusRowGenerators/<Owner>/<Id>.json}:
 * one row per member of a roster (each ore a pack keeps as rows, each craft) on one skeleton, so what a member finds,
 * how often and where is a value on the member's own row, never a file per member to keep in step.
 *
 * <pre>{@code
 * { "Base": "Yourmod_Find_Base",
 *   "IdPattern": "Yourmod_Find_{Name}",
 *   "ForEach": [ { "Source": "ziggfreedcommon:rows", "Filter": { "Set": "Yourmod_Ores" } } ],
 *   "Child": { "Enabled": true,
 *              "When": { "Kind": "BreakBlock", "Match": "{Ore}" },
 *              "Loot": { "Rolls": [ { "Chance": { "Base": "{Chance}" },
 *                                     "Grants": { "Items": [ { "Item": "{Find}" } ] } } ] } } }
 * }</pre>
 *
 * <p><b>It writes ordinary bonus rows, nothing more</b> (zc-progression's {@code GeneratorCore}, the one expander every
 * family-writing store shares): each combination becomes a row file's worth of JSON with {@code Parent} set to its
 * {@code Base}, a skeleton row carrying what the family shares, decoded against it by the codec a hand-written child
 * goes through. A bonus row has no {@code Abstract}, so a skeleton is a row with {@code "Enabled": false}, and the
 * {@code Child} writes {@code "Enabled": true}. A hand-written file of a generated id replaces the generated row, and
 * an owner retunes one in {@code mods/ziggfreedcommon/bonus-rows.json} like any other.
 *
 * <p>The files live here rather than beside the rows because the expander is zc-progression's, which zc-loot does not
 * see; {@link BonusRowGenerators} hands what they write to the row table as plain rows.
 */
@Internal
public final class BonusRowGeneratorAsset
        implements JsonAssetWithMap<String, DefaultAssetMap<String, BonusRowGeneratorAsset>>, GeneratorSpec {

    /** The store's content path; the folders below it are the author's own grouping. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/BonusRowGenerators";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private Boolean enabled;
    @Nullable private String base;
    @Nullable private String idPattern;
    @Nullable private GeneratorAxisAsset[] forEach;
    @Nullable private JsonElement child;

    public static final AssetBuilderCodec<String, BonusRowGeneratorAsset> CODEC = AssetBuilderCodec.builder(
                    BonusRowGeneratorAsset.class,
                    BonusRowGeneratorAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id == null ? null : id.toLowerCase(Locale.ROOT),
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether this generator writes its rows at all; unauthored means true. Set false to take the "
                    + "whole family away without deleting the file.").add()
            .appendInherited(new KeyedCodec<>("Base", Codec.STRING, false),
                    (a, v) -> a.base = v, a -> a.base, (a, p) -> a.base = p.base)
            .documentation("The bonus row every generated one inherits from, by id: a skeleton with Enabled false "
                    + "carrying what the family shares, which Child switches on. It takes {token} placeholders like "
                    + "IdPattern. A Base nobody ships writes nothing.").add()
            .appendInherited(new KeyedCodec<>("IdPattern", Codec.STRING, false),
                    (a, v) -> a.idPattern = v, a -> a.idPattern, (a, p) -> a.idPattern = p.idPattern)
            .documentation("How each generated row's id is spelled, with {token} placeholders. Include enough tokens "
                    + "to keep every combination distinct. An owner's file names a row by this id, so changing the "
                    + "pattern on a live server leaves the owner's settings on ids nothing writes.").add()
            .appendInherited(new KeyedCodec<>("ForEach",
                            new ArrayCodec<>(GeneratorAxisAsset.CODEC, GeneratorAxisAsset[]::new), false),
                    (a, v) -> a.forEach = v, a -> a.forEach, (a, p) -> a.forEach = p.forEach)
            .documentation("The axes to walk: usually one, the roster's rows (\"Source\": \"ziggfreedcommon:rows\", "
                    + "\"Filter\": { \"Set\": \"<set>\" }, any other Filter key keeping only the rows whose value of "
                    + "that name reads the same). Several axes multiply.").add()
            .appendInherited(new KeyedCodec<>("Child", JsonTreeCodec.object(), false),
                    (a, v) -> a.child = v, a -> a.child, (a, p) -> a.child = p.child)
            .documentation("The row body to write for each combination: a partial BonusRows file in the same shape as a "
                    + "hand-written one, with {token} placeholders wherever the members differ. A key whose tokens "
                    + "fill to nothing is left out with its value, so a block only some members write can sit under "
                    + "a token of its own. A generator naming another as its Parent takes the Child whole unless it "
                    + "writes its own.").add()
            .build();

    public BonusRowGeneratorAsset() {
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

    /** Does this generator write its rows? Unauthored means true. */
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
