package com.ziggfreed.common.world.growth;

import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.Internal;

/**
 * One fertilizer reach rule: a player who meets its {@code Requires} fertilizes a square {@code Across} blocks wide
 * with one use of the game's fertilizer, centred on the block they used it on, every tilled block in it fertilized the
 * game's own way ({@link ZigFertilizeInteraction}), for one use of it (aimed at soil fertilized already, the use is
 * spent only when another block of the square was fertilized). A player meeting several
 * rules takes the widest. One rule per file, the file name its id; the library ships none, and a pack ships its own:
 *
 * <pre>{@code
 * {
 *   "Requires": { "Factors": [ { "Factor": "ziggfreedcommon:track_pick", "Param": "Yourpack/Wide_Fertilizer", "Min": 1 } ] },
 *   "Across": { "Base": 3 }
 * }
 * }</pre>
 *
 * Authored at {@code Server/ZiggfreedCommon/FertilizerReach/}; the owner layer is
 * {@code mods/ziggfreedcommon/fertilizer-reach.json}, which the Fertilizer Reach screen on {@code /zigadmin} writes. A
 * talent's line quotes a rule's width through the pick-text word {@code @fertilizer:<rule id>.Across}
 * ({@link FertilizerReachConfig#word}).
 */
@Internal
public final class FertilizerReachAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, FertilizerReachAsset>> {

    /** Where these are authored. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/FertilizerReach";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable protected Boolean enabled;
    @Nullable protected GateSpec requires;
    @Nullable protected FactorFormula across;
    @Nullable private volatile GateSpec[] live;

    public static final AssetBuilderCodec<String, FertilizerReachAsset> CODEC = AssetBuilderCodec.builder(
                    FertilizerReachAsset.class,
                    FertilizerReachAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Off keeps the rule and applies it nowhere. On when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation(StoreGates.DOCUMENTATION).add()
            .appendInherited(new KeyedCodec<>("Across", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.across = v, a -> a.across, (a, p) -> a.across = p.across)
            .documentation("How many blocks across the square one use of fertilizer covers, centred on the block it "
                    + "is used on, read about the player: 3 covers 3 by 3. Held between 1 and "
                    + FertilizerReachConfig.MAX_ACROSS + ". 1 (that block alone, as the game does) when unauthored.")
            .add()
            .build();

    public FertilizerReachAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    /** On unless written off. */
    public boolean enabled() {
        return !Boolean.FALSE.equals(enabled);
    }

    @Nullable
    public GateSpec requires() {
        return requires;
    }

    /** The part of the rule's {@code Requires} asked of the player; null when nothing is. */
    @Nullable
    public GateSpec liveRequires() {
        GateSpec[] held = live;
        if (held == null) {
            held = new GateSpec[] {StoreGates.live(requires)};
            live = held;
        }
        return held[0];
    }

    @Nullable
    public FactorFormula across() {
        return across;
    }
}
