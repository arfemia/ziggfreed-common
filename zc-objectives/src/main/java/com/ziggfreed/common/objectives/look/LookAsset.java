package com.ziggfreed.common.objectives.look;

import java.util.List;
import java.util.Locale;

import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.progress.gate.FeatureLift;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.util.Internal;

/**
 * One LOOK a player can own and wear: how everyone around them sees them (a glow, a trail, a shimmer), at
 * {@code Server/ZiggfreedCommon/Looks/<Id>.json}. The FILE NAME is the look id, lower-cased; a {@code Look} reward and
 * {@code /ziglook grant} name it. A player owns any number and wears one at a time, or none.
 *
 * <pre>{@code
 * { "Order": 10,
 *   "Text": { "TitleKey": "look.example_glow.name", "FlavorKey": "look.example_glow.flavor" } }
 * }</pre>
 *
 * <p><b>What a look draws</b> is not in this file: a held effect ({@code Server/ZiggfreedCommon/HeldEffects/}) gated on
 * the factor {@code ziggfreedcommon:look_worn} with this look's id as its {@code Param} wears a native effect while the
 * look is worn, so a look may also shine a light or keep up a sense, and any gate can ask whether it is worn. A look is
 * cosmetic: its held effect carries no stats.
 *
 * <p>{@code Enabled: false} takes the look off everyone and out of the list without taking it from anybody.
 * {@code Hidden: true} keeps it out of the count of looks to get until a player owns it. {@code Abstract: true} makes a
 * skeleton other looks take through {@code Parent}: never on offer, never worn. {@code Requires} keeps the file out where
 * a mod it names is missing, hides it where a feature it names is off, and asks the rest of the player when they choose
 * to wear it. The owner layer is {@code mods/ziggfreedcommon/looks.json}.
 */
@Internal
public final class LookAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, LookAsset>> {

    /** Where these are authored. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/Looks";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private Boolean enabled;
    @Nullable private ContentTextAsset text;
    @Nullable private Integer order;
    @Nullable private Boolean hidden;
    @Nullable private GateSpec gate;
    @Nullable private Boolean isAbstract;

    /** The hide-axis conditions of {@code Requires}, lifted on first ask; never encoded. */
    @Nullable private volatile List<FeatureLift.Lifted> lifted;

    public static final AssetBuilderCodec<String, LookAsset> CODEC = AssetBuilderCodec.builder(
                    LookAsset.class,
                    LookAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id == null ? null : id.toLowerCase(Locale.ROOT),
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether the look is on offer on this server; unauthored means true. False takes it off "
                    + "everyone who wears it and out of the list without taking it from anybody: a player who owns it "
                    + "keeps it, and can wear it again once it is back on.")
            .add()
            .appendInherited(new KeyedCodec<>("Text", ContentTextAsset.CODEC, false),
                    (a, v) -> a.text = v, a -> a.text, (a, p) -> a.text = p.text)
            .documentation("What the look is called (TitleKey) and one line about it (FlavorKey), as localization keys, "
                    + "shown in the list of looks, on a reward and in the notice a player gets with it. Unauthored, "
                    + "look.<id>.name and look.<id>.flavor from any loaded lang file name and describe it, and a look "
                    + "nothing names reads as its id spelled out.")
            .add()
            .appendInherited(new KeyedCodec<>("Order", Codec.INTEGER, false),
                    (a, v) -> a.order = v, a -> a.order, (a, p) -> a.order = p.order)
            .metadata(EditorSchema.defaultValue(0L))
            .documentation("Lower sorts first in the list of looks; unauthored means 0, and looks that tie sort by id. "
                    + "Leave gaps (10, 20, 30) so a later look can slot between two.")
            .add()
            .appendInherited(new KeyedCodec<>("Hidden", Codec.BOOLEAN, false),
                    (a, v) -> a.hidden = v, a -> a.hidden, (a, p) -> a.hidden = p.hidden)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("Whether the look stays a secret until a player owns it; unauthored means false. True keeps "
                    + "it out of the count of looks to get until it is theirs.")
            .add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.gate = v, a -> a.gate, (a, p) -> a.gate = p.gate)
            .documentation(StoreGates.DOCUMENTATION + " For a look, a feature condition at the top hides it where "
                    + "that feature is off, and the rest is asked when a player chooses to wear it.")
            .add()
            .append(new KeyedCodec<>("Abstract", Codec.BOOLEAN, false),
                    (a, v) -> a.isAbstract = v, a -> a.isAbstract)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True makes this file a skeleton other looks take their fields from through Parent: never "
                    + "on offer, never worn, never granted. Not inherited.")
            .add()
            .build();

    public LookAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    /** Whether the look is on offer; unauthored means true. */
    public boolean enabled() {
        return enabled == null || enabled;
    }

    /** Its place in the list; unauthored means 0. */
    public int order() {
        return order == null ? 0 : order;
    }

    /** Whether it stays a secret until owned; unauthored means false. */
    public boolean hidden() {
        return hidden != null && hidden;
    }

    /** Whether this file is a skeleton for other looks alone; never inherited. */
    public boolean isAbstract() {
        return isAbstract != null && isAbstract;
    }

    /** The authored text group, or null when the file wrote none. */
    @Nullable
    public ContentTextAsset text() {
        return text;
    }

    /** The file's {@code Requires}, or null. */
    @Nullable
    public GateSpec requires() {
        return gate;
    }

    /**
     * Is the look present now as far as its {@code Requires} hides it: every top-level feature or mod-presence condition
     * on ({@link FeatureLift#liftKnown}, read live, lifted once per decoded file)? Any thread.
     */
    public boolean gateOpen() {
        List<FeatureLift.Lifted> known = lifted;
        if (known == null) {
            known = FeatureLift.liftKnown(gate).lifted();
            lifted = known;
        }
        return FeatureLift.allOn(known);
    }

    /** What of {@code Requires} is asked of a player choosing to wear the look (the rest of the block), or null. */
    @Nullable
    public GateSpec chooseGate() {
        return gate == null ? null : FeatureLift.liftKnown(gate).requires();
    }
}
