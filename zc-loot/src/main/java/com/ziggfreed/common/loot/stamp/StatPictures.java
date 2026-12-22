package com.ziggfreed.common.loot.stamp;

import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.ziggfreed.common.icon.IconSpec;
import com.ziggfreed.common.icon.Textures;
import com.ziggfreed.common.inventory.ItemIds;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The picture standing for ONE native stat wherever a page draws a stat beside what raises it (a talent that adds
 * Health shows the game's heart). Asked here once, so every surface pictures a stat the same way and a new stat
 * needs no code to be pictured.
 *
 * <p>A stat names its picture in its own file, as a native tag holding an item id or a Common-rooted texture path
 * (a path ends in {@code .png}):
 *
 * <pre>{@code
 * "Tags": { "ZigIcon": [ "Ingredient_Fire_Essence" ] }
 * "Tags": { "ZigIcon": [ "UI/StatusEffects/Burn.png" ] }
 * }</pre>
 *
 * <p>A stat whose file is not one's own to edit (the game's Health, Stamina and Mana, another mod's) is pictured by a
 * {@code StatDisplays} file's {@code Icon} ({@link StatDisplayAsset}), which wins over the tag, the same order its
 * naming follows: what a server or a pack authored outranks what the stat's maker wrote. A picture the server does not
 * ship (an unknown item, an item with no icon, a missing texture) counts as none, so the caller falls back to its own.
 */
@Internal
public final class StatPictures {

    /** The stat tag naming its picture. */
    public static final String TAG = "ZigIcon";

    private StatPictures() {
    }

    /**
     * The picture standing for {@code statId}: its {@code StatDisplays} file's {@code Icon}, else its own
     * {@value #TAG} tag, whichever first names a picture the server ships, as an item or a texture (never both).
     * Null for a blank id, a stat naming no picture, or one whose picture does not ship.
     */
    @Nullable
    public static IconSpec of(@Nullable String statId) {
        if (statId == null || statId.isBlank()) {
            return null;
        }
        String id = statId.trim();
        IconSpec authored = shipped(authored(id));
        return authored != null ? authored : shipped(fromTag(tag(id)));
    }

    /**
     * The picture a {@value #TAG} tag's value names: a texture when it ends in {@code .png}, else an item id; null for
     * a blank value (pure: the seam a unit test drives).
     */
    @Nullable
    static IconSpec fromTag(@Nullable String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.toLowerCase(Locale.ROOT).endsWith(".png") ? IconSpec.ofTexture(trimmed)
                : IconSpec.ofItem(trimmed);
    }

    /** {@code spec} as the one picture that ships, the item first, else its texture; null when neither ships. */
    @Nullable
    private static IconSpec shipped(@Nullable IconSpec spec) {
        if (spec == null) {
            return null;
        }
        if (ItemIds.iconPath(spec.itemId()) != null) {
            return IconSpec.ofItem(spec.itemId());
        }
        return Textures.ships(spec.texturePath()) ? IconSpec.ofTexture(spec.texturePath()) : null;
    }

    @Nullable
    private static IconSpec authored(@Nonnull String statId) {
        try {
            StatDisplayAsset file = StatDisplayConfig.getInstance().resolve(statId.toLowerCase(Locale.ROOT));
            return file == null ? null : file.getIcon();
        } catch (Throwable t) {
            // A page asks while it is built; a config not loaded yet is a miss, never a fault.
            return null;
        }
    }

    /** The first value of the loaded stat's {@value #TAG} tag (its Parent's merged in), or null. */
    @Nullable
    private static String tag(@Nonnull String statId) {
        try {
            EntityStatType type = EntityStatType.getAssetMap().getAsset(statId);
            AssetExtraInfo.Data data = type == null ? null : EntityStatType.CODEC.getData(type);
            Map<String, String[]> tags = data == null ? null : data.getRawTags();
            String[] values = tags == null ? null : tags.get(TAG);
            return values == null || values.length == 0 ? null : values[0];
        } catch (Throwable t) {
            SafeLog.fine("[stat] a stat's picture tag could not be read: " + t.getMessage());
            return null;
        }
    }
}
