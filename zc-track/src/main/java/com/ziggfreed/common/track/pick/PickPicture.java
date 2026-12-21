package com.ziggfreed.common.track.pick;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.grant.Grant;
import com.ziggfreed.common.grant.StatGrant;
import com.ziggfreed.common.icon.IconSpec;
import com.ziggfreed.common.inventory.ItemIds;
import com.ziggfreed.common.loot.stamp.StatPictures;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackCategoryAsset;
import com.ziggfreed.common.track.asset.TrackCategoryConfig;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.ui.kit.Picture;

/**
 * A pick's picture, the one reading every surface that draws a pick asks (a tree's node and detail pane, a choice's
 * cards, the compare view, the stance page, the Claims tab, a trainer's lists, a reward that teaches it): the first of
 * these the server pictures. Its own {@code Icon}; the picture of a stat its grants raise ({@link StatPictures}: the
 * game's own for Health and Stamina, a damage type's for its bonus or resistance); an item a consumer names for it
 * ({@link PickPictures}: the ability it teaches or changes); its branch's icon; its track's icon; its track's
 * category's icon. With none of them, the kit's star ({@link #NONE}), so a pick always draws. A new pick needs nothing
 * to be pictured; its own {@code Icon} overrides all of it.
 */
public final class PickPicture {

    /** What a pick draws when nothing it names is pictured: the kit's star, which every server ships with the kit. */
    public static final Picture NONE = Picture.texture("UI/Custom/Common/Glyphs/Star.png");

    /** What the reading reads; every default is the server's own, so a fixture overrides only what it fixes. */
    public interface Reads {

        /** The pick file {@code pickId} names, or null for one the fold lacks. */
        @Nullable
        default TrackPickAsset asset(@Nonnull String pickId) {
            return PickPicture.asset(pickId);
        }

        /** The picture standing for the stat {@code statId} ({@link StatPictures}), or null for none that ships. */
        @Nullable
        default Picture statPicture(@Nullable String statId) {
            IconSpec icon = StatPictures.of(statId);
            return icon == null ? null : Picture.of(icon);
        }

        /** The items a consumer names for the pick ({@link PickPictures}), best first; empty for none. */
        @Nonnull
        default List<String> pickPictures(@Nonnull String pickId) {
            return PickPictures.of(pickId);
        }

        /** Does the server picture {@code itemId}: an item it has, with a picture of its own? */
        default boolean pictured(@Nullable String itemId) {
            return ItemIds.iconPath(itemId) != null;
        }

        /** The switched-on track {@code trackId} names (any case), or null for none. */
        @Nullable
        default TrackAsset track(@Nullable String trackId) {
            return trackId == null ? null : TrackConfig.getInstance().live(trackId);
        }

        /** The item standing for the category {@code categoryId} names, or null for none. */
        @Nullable
        default String categoryIcon(@Nullable String categoryId) {
            TrackCategoryAsset category = categoryId == null ? null
                    : TrackCategoryConfig.getInstance().category(categoryId);
            return category == null ? null : category.getIcon();
        }
    }

    /** The server's own reading. */
    public static final Reads LIVE = new Reads() {
    };

    private PickPicture() {
    }

    /** {@code pickId}'s picture on this server; the star for an unknown pick. */
    @Nonnull
    public static Picture of(@Nullable String pickId) {
        return of(LIVE, pickId);
    }

    /** {@code pickId}'s picture as {@code reads} answers; the star when nothing is pictured. */
    @Nonnull
    public static Picture of(@Nonnull Reads reads, @Nullable String pickId) {
        Picture found = derived(reads, pickId, false);
        return found == null ? NONE : found.or(NONE);
    }

    /**
     * The item standing for {@code pickId}, for a surface that draws only an item (a reward chip): the same reading,
     * passing over a stat's texture; null when no step names an item the server pictures.
     */
    @Nullable
    public static String item(@Nullable String pickId) {
        Picture found = derived(LIVE, pickId, true);
        return found == null ? null : found.itemId();
    }

    /** The pick file {@code pickId} names: the pick on a switched-on track, else as authored; null for none. */
    @Nullable
    public static TrackPickAsset asset(@Nullable String pickId) {
        if (pickId == null || pickId.isBlank()) {
            return null;
        }
        TrackPicks.PickDef def = TrackPicks.pick(pickId);
        if (def == null) {
            def = TrackPicks.authored().get(TrackKey.normalize(pickId));
        }
        return def == null ? null : def.asset();
    }

    /** The first step {@code reads} pictures for {@code pickId} (an item only, when {@code itemsOnly}), or null. */
    @Nullable
    private static Picture derived(@Nonnull Reads reads, @Nullable String pickId, boolean itemsOnly) {
        TrackPickAsset asset = pickId == null || pickId.isBlank() ? null : reads.asset(pickId);
        if (asset == null) {
            return null;
        }
        if (reads.pictured(asset.icon())) {
            return Picture.item(asset.icon());
        }
        for (Grant grant : asset.grants()) {
            Picture stat = grant instanceof StatGrant raised ? reads.statPicture(raised.stat()) : null;
            if (stat != null && (!itemsOnly || stat.itemId() != null)) {
                return stat;
            }
        }
        for (String item : reads.pickPictures(pickId)) {
            if (reads.pictured(item)) {
                return Picture.item(item);
            }
        }
        TrackAsset track = reads.track(asset.trackId());
        if (track == null) {
            return null;
        }
        TrackAsset.Branch branch = track.branch(asset.branch());
        String[] steps = {branch == null ? null : branch.icon(), track.icon(), reads.categoryIcon(track.category())};
        for (String item : steps) {
            if (reads.pictured(item)) {
                return Picture.item(item);
            }
        }
        return null;
    }
}
