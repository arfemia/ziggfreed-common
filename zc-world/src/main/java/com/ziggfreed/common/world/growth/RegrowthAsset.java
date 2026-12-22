package com.ziggfreed.common.world.growth;

import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.Internal;

/**
 * One regrowth rule: a wild plant a player picked (a farming block nobody placed, which the engine sets growing again
 * after its harvest) grows back {@code Percent} percent faster for that picker, while they stand in its world and meet
 * the rule's {@code Requires}, through the engine's own regrowth (its growth clock credited, as {@code GrowthSpeed} is
 * for a planter). Every rule a picker meets adds up, held at {@code GrowthSpeed}'s cap. One rule per file, the file
 * name its id; the library ships none, and a pack ships its own:
 *
 * <pre>{@code
 * {
 *   "Requires": { "Factors": [ { "Factor": "ziggfreedcommon:track_pick", "Param": "Yourpack/Gentle_Hands", "Min": 1 } ] },
 *   "Match": [ "BlockFamily:Wild_Plant" ],
 *   "Percent": { "Base": 100 }
 * }
 * }</pre>
 *
 * Authored at {@code Server/ZiggfreedCommon/Regrowth/}; the owner layer is {@code mods/ziggfreedcommon/regrowth.json},
 * which the Regrowth screen on {@code /zigadmin} writes.
 */
@Internal
public final class RegrowthAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, RegrowthAsset>> {

    /** Where these are authored. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/Regrowth";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable protected Boolean enabled;
    @Nullable protected GateSpec requires;
    @Nullable protected String[] match;
    @Nullable protected FactorFormula percent;
    @Nullable protected Double forSeconds;
    @Nullable private volatile GateSpec[] live;
    @Nullable private volatile MatchKey[] keys;

    public static final AssetBuilderCodec<String, RegrowthAsset> CODEC = AssetBuilderCodec.builder(
                    RegrowthAsset.class,
                    RegrowthAsset::new,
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
            .appendInherited(new KeyedCodec<>("Match", new ArrayCodec<>(Codec.STRING, String[]::new), false),
                    (a, v) -> a.match = v, a -> a.match, (a, p) -> a.match = p.match)
            .documentation("Which plants it covers: block ids, name patterns or set keys (BlockFamily:, ItemTag:). "
                    + "Every wild farming block when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Percent", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.percent = v, a -> a.percent, (a, p) -> a.percent = p.percent)
            .documentation("How much faster the plant grows back for its picker, in percent (100 is twice as fast), "
                    + "read about the picker. 0 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("ForSeconds", Codec.DOUBLE, false),
                    (a, v) -> a.forSeconds = v, a -> a.forSeconds, (a, p) -> a.forSeconds = p.forSeconds)
            .documentation("How long after the pick the rule keeps counting, in seconds of real time. Until the plant "
                    + "is grown back when unauthored.").add()
            .build();

    public RegrowthAsset() {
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

    /** The part of the rule's {@code Requires} asked of the picker; null when nothing is. */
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
    public FactorFormula percent() {
        return percent;
    }

    /** How long after the pick the rule counts, in milliseconds; {@link Long#MAX_VALUE} when unauthored. */
    public long forMillis() {
        if (forSeconds == null || !Double.isFinite(forSeconds)) {
            return Long.MAX_VALUE;
        }
        return (long) (Math.max(0.0, forSeconds) * 1000.0);
    }

    /** Whether the rule covers the block {@code blockId}: every block when it names none. */
    public boolean covers(@Nonnull String blockId) {
        MatchKey[] parsed = keys;
        if (parsed == null) {
            String[] written = match == null ? new String[0] : match;
            parsed = new MatchKey[written.length];
            for (int i = 0; i < written.length; i++) {
                parsed[i] = MatchKey.parse(written[i]);
            }
            keys = parsed;
        }
        if (parsed.length == 0) {
            return true;
        }
        String lower = blockId.toLowerCase(Locale.ROOT);
        for (MatchKey key : parsed) {
            if (key != null && key.matches(blockId, lower)) {
                return true;
            }
        }
        return false;
    }
}
