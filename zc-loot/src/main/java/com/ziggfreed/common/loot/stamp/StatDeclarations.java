package com.ziggfreed.common.loot.stamp;

import java.util.Locale;
import java.util.Map;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * What a stat's files say of it past its numbers, read in one place for {@link StatPictures}, {@link StatGroups} and
 * {@link StatWords}: the {@code StatDisplays} file a server or a pack wrote for it, and a tag or a switch in the stat's
 * own file. Which of them wins is the asker's.
 */
@Internal
public final class StatDeclarations {

    private StatDeclarations() {
    }

    /** What {@code read} answers of {@code statId}'s {@code StatDisplays} file, or null with no file. */
    @Nullable
    static <T> T authored(@Nonnull String statId, @Nonnull Function<StatDisplayAsset, T> read) {
        try {
            StatDisplayAsset file = StatDisplayConfig.getInstance().resolve(statId.toLowerCase(Locale.ROOT));
            return file == null ? null : read.apply(file);
        } catch (Throwable t) {
            // A page asks while it is built; a config not loaded yet is a miss, never a fault.
            return null;
        }
    }

    /** The first value of the loaded stat's {@code tag} (its Parent's merged in), or null. */
    @Nullable
    public static String tag(@Nonnull String statId, @Nonnull String tag) {
        try {
            EntityStatType type = EntityStatType.getAssetMap().getAsset(statId);
            AssetExtraInfo.Data data = type == null ? null : EntityStatType.CODEC.getData(type);
            Map<String, String[]> tags = data == null ? null : data.getRawTags();
            String[] values = tags == null ? null : tags.get(tag);
            return values == null || values.length == 0 ? null : values[0];
        } catch (Throwable t) {
            SafeLog.fine("[stat] a stat's " + tag + " tag could not be read: " + t.getMessage());
            return null;
        }
    }

    /** Does the loaded stat's own file keep it off item tooltips ({@code HideFromTooltip}, its Parent's included)? */
    static boolean hiddenFromTooltips(@Nonnull String statId) {
        try {
            EntityStatType type = EntityStatType.getAssetMap().getAsset(statId);
            // The asset has no getter for it; what it sends the client carries it, and the asset keeps that built.
            return type != null && type.toPacket().hideFromTooltip;
        } catch (Throwable t) {
            SafeLog.fine("[stat] whether a stat is hidden from tooltips could not be read: " + t.getMessage());
            return false;
        }
    }
}
