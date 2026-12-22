package com.ziggfreed.common.objectives.duel;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.Internal;

/**
 * A KIND OF DUEL, written as content: {@code Server/ZiggfreedCommon/Duels/<Owner>/<Id>.json}. A player who meets its
 * {@code Requires} (a talent's {@code ziggfreedcommon:track_pick}) may challenge another player to it
 * ({@code /zigduel challenge}); once the other accepts, the two fighters' hits on each other go through even where
 * the world's PvP is off (zc-entity's {@code PvpLetThrough}), each only while its attacker meets the kind's
 * {@code Attacker} conditions (fists alone, a sword in hand), and the hit that would take one of them below
 * {@code Leave} health leaves them at it instead and ends the duel, the other the winner. It ends too when they
 * stand more than {@code Reach} blocks apart, after {@code Seconds}, when one yields, dies or leaves.
 *
 * <pre>{@code
 * // Server/ZiggfreedCommon/Duels/MyMod/My_Fist_Duel.json
 * {
 *   "Title": "mymod.duel.fists",
 *   "Requires": { "Factors": [ { "Factor": "ziggfreedcommon:track_pick", "Param": "Unarmed/My_Prizefighter", "Min": 1 } ] },
 *   "Attacker": [ { "Id": "MyFistsCondition" } ]
 * }
 * }</pre>
 *
 * <p>A later-loaded pack's same-id file replaces it whole, and the server owner's {@code mods/ziggfreedcommon/duels.json}
 * merges over it leaf by leaf (the Duels screen). A file gated on a missing mod through a plain top-level
 * {@code hytale:mod_installed} is dropped at load.
 */
@Internal
public final class DuelAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, DuelAsset>> {

    /** Where these files live. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/Duels";

    /** How long a duel lasts when its file writes no {@code Seconds}. */
    public static final double DEFAULT_SECONDS = 180.0;

    /** How far apart its fighters may stand when its file writes no {@code Reach}. */
    public static final double DEFAULT_REACH = 32.0;

    /** The health a beaten fighter keeps when its file writes no {@code Leave}. */
    public static final double DEFAULT_LEAVE = 1.0;

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable protected Boolean enabled;
    @Nullable protected String name;
    @Nullable protected GateSpec requires;
    @Nullable protected Condition[] attacker;
    @Nullable protected Double seconds;
    @Nullable protected Double reach;
    @Nullable protected Double leave;
    @Nullable private volatile GateSpec live;
    private volatile boolean lifted;

    public static final AssetBuilderCodec<String, DuelAsset> CODEC = AssetBuilderCodec.builder(
                    DuelAsset.class,
                    DuelAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Set false to switch it off: nobody may challenge with it, and a duel of it already "
                    + "running ends. True when unauthored. The owner file is the place to flip it.").add()
            .appendInherited(new KeyedCodec<>("Title", Codec.STRING, false),
                    (a, v) -> a.name = v, a -> a.name, (a, p) -> a.name = p.name)
            .documentation("A lang key naming the duel in the challenge (\"a fist fight\"). The library's plain "
                    + "\"a duel\" when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation(StoreGates.DOCUMENTATION + " Asked of the one who challenges, never of the one who "
                    + "accepts.").add()
            .appendInherited(new KeyedCodec<>("Attacker", new ArrayCodec<>(Condition.CODEC, Condition[]::new), false),
                    (a, v) -> a.attacker = v, a -> a.attacker, (a, p) -> a.attacker = p.attacker)
            .documentation("Entity conditions every one of which must hold on a fighter for their hit on the other "
                    + "to go through (fists alone, a weapon in hand); a hit that fails them is refused as the "
                    + "world's PvP refuses it. Every hit when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Seconds", Codec.DOUBLE, false),
                    (a, v) -> a.seconds = v, a -> a.seconds, (a, p) -> a.seconds = p.seconds)
            .metadata(EditorSchema.defaultValue(DEFAULT_SECONDS))
            .documentation("How long a duel of it lasts before it ends with no winner, in seconds, 10 to 3600. 180 "
                    + "when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Reach", Codec.DOUBLE, false),
                    (a, v) -> a.reach = v, a -> a.reach, (a, p) -> a.reach = p.reach)
            .metadata(EditorSchema.defaultValue(DEFAULT_REACH))
            .documentation("How far apart, in blocks, the two may stand to challenge and to keep fighting, 4 to "
                    + "256; further apart (or in two worlds) the duel ends with no winner. 32 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Leave", Codec.DOUBLE, false),
                    (a, v) -> a.leave = v, a -> a.leave, (a, p) -> a.leave = p.leave)
            .metadata(EditorSchema.defaultValue(DEFAULT_LEAVE))
            .documentation("The health the beaten fighter keeps: the hit that would take them below it leaves "
                    + "them at it and ends the duel. At least 1. 1 when unauthored.").add()
            .build();

    public DuelAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    /** Whether it is switched on; unauthored means yes. */
    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    /** The lang key naming it, or null for the library's own word. */
    @Nullable
    public String nameKey() {
        return name == null || name.isBlank() ? null : name.trim();
    }

    /** The {@code Requires} block as authored, or null. */
    @Nullable
    public GateSpec requires() {
        return requires;
    }

    /** What of {@code Requires} is asked of the challenger (mod presence decided at load), or null for nothing. */
    @Nullable
    public GateSpec liveRequires() {
        if (!lifted) {
            live = StoreGates.live(requires);
            lifted = true;
        }
        return live;
    }

    /** The conditions a fighter's hit asks of them, or null for none. */
    @Nullable
    public Condition[] attacker() {
        return attacker;
    }

    /** How long a duel of it lasts, in seconds, held to 10 to 3600. */
    public double seconds() {
        return clamp(seconds, DEFAULT_SECONDS, 10.0, 3600.0);
    }

    /** How far apart its fighters may stand, in blocks, held to 4 to 256. */
    public double reach() {
        return clamp(reach, DEFAULT_REACH, 4.0, 256.0);
    }

    /** The health a beaten fighter keeps, at least 1. */
    public double leave() {
        return clamp(leave, DEFAULT_LEAVE, 1.0, Double.MAX_VALUE);
    }

    private static double clamp(@Nullable Double value, double fallback, double min, double max) {
        double v = value == null || !Double.isFinite(value) ? fallback : value;
        return Math.max(min, Math.min(max, v));
    }

    @Nonnull
    @Override
    public String toString() {
        return "DuelAsset{" + id + "}";
    }
}
