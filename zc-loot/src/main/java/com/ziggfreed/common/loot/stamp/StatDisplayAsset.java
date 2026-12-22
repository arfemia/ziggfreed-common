package com.ziggfreed.common.loot.stamp;

import java.util.Locale;

import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.ziggfreed.common.icon.IconSpec;
import com.ziggfreed.common.util.Internal;

/**
 * What ONE stat is called on a stamped item, written as a file:
 * {@code Server/ZiggfreedCommon/StatDisplays/<StatId>.json}. The FILENAME is the stat id.
 *
 * <pre>{@code
 * // Server/ZiggfreedCommon/StatDisplays/Swing_Speed.json
 * { "Key": "mymod.stats.swing_speed", "Color": "#e0b341" }
 * }</pre>
 *
 * <p>Most stats need no file at all. A stat the client already names is named correctly without one,
 * because the default naming reads the client's own {@code client.itemTooltip.stats.<StatId>} label
 * first. Author a file when a stat needs wording or a colour it would not otherwise get - a stat
 * whose tooltip label reads badly out of context, one the client has no label for, or one a server
 * simply wants worded its own way.
 *
 * <p>Every field is optional and independent. {@code Key} alone renames without touching the
 * colour; {@code Color} alone tints the name the client already gives it; {@code Icon} alone pictures
 * the stat ({@link StatPictures}) and names nothing; {@code Group} alone says where a page lists it
 * ({@link StatGroups}). The key is passed a
 * {@code {value}} argument holding the signed points, so a label reads
 * {@code "Attack Speed {value}"}.
 *
 * <p>Being a file is the point: it wins over whatever a mod registered in code, so a server owner or
 * a pack can correct or translate a stat's wording without waiting on the mod that invented it.
 */
@Internal
public final class StatDisplayAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, StatDisplayAsset>> {

    /** Where these files live, and the id the Asset Editor serves this type's pick list under. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/StatDisplays";
    public static final String EDITOR_DATASET = "ziggfreedcommon:statdisplays";

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private String key;
    @Nullable private String color;
    @Nullable private IconSpec icon;
    @Nullable private String group;

    public static final AssetBuilderCodec<String, StatDisplayAsset> CODEC = AssetBuilderCodec.builder(
                    StatDisplayAsset.class,
                    StatDisplayAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id == null ? null : id.toLowerCase(Locale.ROOT),
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Key", Codec.STRING, false),
                    (a, v) -> a.key = v, a -> a.key, (a, parent) -> a.key = parent.key)
            .documentation("The FULL translation key naming this stat, passed a {value} argument holding the "
                    + "signed points (so the value reads \"Attack Speed {value}\"). Omit to keep whatever name "
                    + "the stat already has.").add()
            .appendInherited(new KeyedCodec<>("Color", Codec.STRING, false),
                    (a, v) -> a.color = v, a -> a.color, (a, parent) -> a.color = parent.color)
            .documentation("A six-digit hex colour for the line, e.g. \"#e0b341\". Omit to leave the line "
                    + "uncoloured.").add()
            .appendInherited(new KeyedCodec<>("Icon", IconSpec.CODEC, false),
                    (a, v) -> a.icon = v, a -> a.icon, (a, parent) -> a.icon = parent.icon)
            .documentation("The picture standing for this stat where a page draws it, such as a talent that "
                    + "raises it: an item's icon, or a Common-rooted texture. It wins over the ZigIcon tag in the "
                    + "stat's own file, so it can picture a stat of the game's or another mod's. Omit to keep the "
                    + "stat's own picture.").add()
            .appendInherited(new KeyedCodec<>("Group", Codec.STRING, false),
                    (a, v) -> a.group = v, a -> a.group, (a, parent) -> a.group = parent.group)
            .documentation("The group the Your Stats page lists this stat under, by its word: Attack, Defense, Body, "
                    + "Gathering, or a word a mod or a pack titled with a ziggfreedcommon.statgroup.<word> line. It wins over "
                    + "the ZigStatGroup tag in the stat's own file, so it can group a stat of the game's or another mod's. "
                    + "Omit to keep the stat's own group; a word with no title reads as Other.").add()
            .build();

    public StatDisplayAsset() {
    }

    /** The stat id this file names, lower-cased from the filename. */
    @Override
    public String getId() {
        return id;
    }

    @Nullable
    public String getKey() {
        return key;
    }

    @Nullable
    public String getColor() {
        return color;
    }

    /** The picture this file names for the stat, or null when it names none. */
    @Nullable
    public IconSpec getIcon() {
        return icon == null || icon.isEmpty() ? null : icon;
    }

    /** The group this file lists the stat under, as written, or null when it names none ({@link StatGroups#of}). */
    @Nullable
    public String getGroup() {
        return group;
    }
}
