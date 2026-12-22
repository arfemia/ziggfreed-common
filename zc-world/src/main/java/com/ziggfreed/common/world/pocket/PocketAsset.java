package com.ziggfreed.common.world.pocket;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.Internal;

/**
 * One pocket: a small container each player has of their own that opens anywhere, as a window beside their bag
 * ({@link Pockets}), never in the world. One pocket per file, the file name its id (the key a player's saved record
 * files the pocket's items under, so it lasts); the library ships none, and a consumer ships its own:
 *
 * <pre>{@code
 * {
 *   "Requires": { "Factors": [ { "Factor": "ziggfreedcommon:track_pick", "Param": "Yourpack/Deep_Pockets", "Min": 1 } ] },
 *   "Size": 18,
 *   "TitleKey": "yourpack.pocket.deep",
 *   "Icon": "Furniture_Crude_Chest_Small"
 * }
 * }</pre>
 *
 * <p><b>Who may use it.</b> A player who meets {@code Requires} (read whole: a plain mod-presence condition keeps the
 * file out at the fold, the rest is asked of the player each open) opens it and puts things in. A player who does not,
 * or a pocket switched off ({@code Enabled} false), never loses what it holds: it opens for taking out only, from the
 * Claims tab, until it is empty ({@link PocketClaims}).
 *
 * <p><b>Never in a fight, never in a held mode.</b> A pocket opens neither while its player fights (a duel's bout
 * included) unless it writes {@code OpensInFights} true, nor ever while their own bag is held for a mode that took it
 * ({@link Pockets#check}).
 *
 * <p><b>Size.</b> {@code Size} slots (9 when unwritten, 1 to {@link #MAX_SIZE}). A pocket grows when its size grows;
 * when it shrinks, the slots past the new size keep what they hold and only refuse anything new, so nothing is lost.
 *
 * <p>Authored at {@code Server/ZiggfreedCommon/Pockets/}; the owner layer is {@code mods/ziggfreedcommon/pockets.json},
 * which the Pockets screen on {@code /zigadmin} writes.
 */
@Internal
public final class PocketAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, PocketAsset>> {

    /** Where these are authored. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/Pockets";

    /** The size of a pocket that writes none. */
    public static final int DEFAULT_SIZE = 9;

    /** The most slots a pocket may have: the game's largest chest. */
    public static final int MAX_SIZE = 54;

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable protected Boolean enabled;
    @Nullable protected GateSpec requires;
    @Nullable protected Integer size;
    @Nullable protected String name;
    @Nullable protected String icon;
    @Nullable protected Boolean opensInFights;
    @Nullable private volatile GateSpec[] live;

    public static final AssetBuilderCodec<String, PocketAsset> CODEC = AssetBuilderCodec.builder(
                    PocketAsset.class,
                    PocketAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Off: nobody opens the pocket to put things in; what it holds still comes back to its "
                    + "player, from the Claims tab. On when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation(StoreGates.DOCUMENTATION + " A player who does not meet it can only take out what their "
                    + "pocket holds.").add()
            .appendInherited(new KeyedCodec<>("Size", Codec.INTEGER, false),
                    (a, v) -> a.size = v, a -> a.size, (a, p) -> a.size = p.size)
            .metadata(EditorSchema.defaultValue(DEFAULT_SIZE))
            .documentation("How many slots the pocket has, 1 to " + MAX_SIZE + ": 9 is a row, 18 a small chest. A "
                    + "smaller size later keeps what the slots past it hold and only refuses anything new there.")
            .add()
            .appendInherited(new KeyedCodec<>("TitleKey", Codec.STRING, false),
                    (a, v) -> a.name = v, a -> a.name, (a, p) -> a.name = p.name)
            .documentation("The lang key naming the pocket where a player reads it (the Claims tab). The library's "
                    + "own word for a pocket when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Icon", Codec.STRING, false),
                    (a, v) -> a.icon = v, a -> a.icon, (a, p) -> a.icon = p.icon)
            .documentation("The item whose icon pictures the pocket on the Claims tab. A small chest when "
                    + "unauthored.").add()
            .appendInherited(new KeyedCodec<>("OpensInFights", Codec.BOOLEAN, false),
                    (a, v) -> a.opensInFights = v, a -> a.opensInFights, (a, p) -> a.opensInFights = p.opensInFights)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("Does the pocket open while its player is in a fight (a hit dealt or taken within the "
                    + "world's out-of-combat delay, or a duel's bout)? Off when unauthored: a pocket then never opens "
                    + "mid-fight, by any way to it.").add()
            .build();

    public PocketAsset() {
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

    /** The part of {@code Requires} asked of the player; null when nothing is. */
    @Nullable
    public GateSpec liveRequires() {
        GateSpec[] held = live;
        if (held == null) {
            held = new GateSpec[] {StoreGates.live(requires)};
            live = held;
        }
        return held[0];
    }

    /** The slots the pocket has now: {@code Size} held to 1 to {@link #MAX_SIZE}, {@link #DEFAULT_SIZE} unwritten. */
    public int size() {
        return clampSize(size);
    }

    /** {@link #size()}'s rule on a written value, pure. */
    static int clampSize(@Nullable Integer written) {
        if (written == null) {
            return DEFAULT_SIZE;
        }
        return Math.max(1, Math.min(MAX_SIZE, written));
    }

    /** The lang key naming the pocket, or null for the library's own word. */
    @Nullable
    public String name() {
        return name == null || name.isBlank() ? null : name.trim();
    }

    /** The item picturing the pocket, or null for the library's own. */
    @Nullable
    public String icon() {
        return icon == null || icon.isBlank() ? null : icon.trim();
    }

    /** Does it open while its player is in a fight? Off unless written on. */
    public boolean opensInFights() {
        return Boolean.TRUE.equals(opensInFights);
    }

    /** A Java-side pocket (a test); sets the fields the codec fills. */
    @Nonnull
    static PocketAsset of(@Nonnull String id, @Nullable Integer size, @Nullable Boolean enabled) {
        PocketAsset a = new PocketAsset();
        a.id = id;
        a.size = size;
        a.enabled = enabled;
        return a;
    }
}
