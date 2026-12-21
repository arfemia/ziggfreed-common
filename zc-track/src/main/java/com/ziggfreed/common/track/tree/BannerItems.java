package com.ziggfreed.common.track.tree;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.inventory.ItemIds;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.source.SourceRow;
import com.ziggfreed.common.track.source.TrackSourceAsset;
import com.ziggfreed.common.track.source.TrackSourceConfig;
import com.ziggfreed.common.ui.page.PlateComposition;

/**
 * The items a track's banner pictures under a Plate it shares (its category's), in the order they take the Plate's
 * places ({@code ComposedPlate}): the track's own {@code PlateItems} when the server pictures any of them; else what
 * the track itself names, so a track that writes nothing still shows pictures of its own: its branches' pictures (by
 * their order), then the items its sources name outright (a row keyed on one item, not a pattern or a set), the ones a
 * player reaches later and that pay more first, then the track's own picture. Empty when none of that is pictured, so
 * the Plate's own pictures stand.
 */
final class BannerItems {

    /** A row key naming one item outright once its edge stars are dropped: letters, digits and underscores. */
    private static final Pattern ONE_ITEM = Pattern.compile("[A-Za-z0-9_]+");

    private BannerItems() {
    }

    /** {@link #of} over the folded sources and the server's own pictures. */
    @Nonnull
    static List<String> live(@Nonnull TrackAsset track) {
        return of(track, TrackSourceConfig.getInstance().files().values(), item -> ItemIds.iconPath(item) != null);
    }

    /**
     * The items {@code track}'s banner pictures, best first and each once, capped at the most a plate draws; only the
     * ones {@code pictured} answers for. Pure over its inputs.
     */
    @Nonnull
    static List<String> of(@Nonnull TrackAsset track, @Nonnull Iterable<TrackSourceAsset> sources,
            @Nonnull Predicate<String> pictured) {
        List<String> own = keep(track.plateItems(), pictured);
        if (!own.isEmpty()) {
            return own;
        }
        List<String> named = new ArrayList<>();
        List<TrackAsset.Branch> branches = new ArrayList<>(track.branches().values());
        branches.sort(Comparator.comparingInt(TrackAsset.Branch::order));
        for (TrackAsset.Branch branch : branches) {
            named.add(branch.icon());
        }
        named.addAll(sourceItems(TrackKey.normalize(track.getId()), sources));
        named.add(track.icon());
        return keep(named, pictured);
    }

    /** The items {@code trackId}'s live sources key a row on outright, the later and richer rows first. */
    @Nonnull
    private static List<String> sourceItems(@Nonnull String trackId, @Nonnull Iterable<TrackSourceAsset> sources) {
        record Named(String item, int level, double worth) {
        }
        List<Named> rows = new ArrayList<>();
        for (TrackSourceAsset source : sources) {
            if (source == null || source.isAbstract() || !source.isEnabled()
                    || !trackId.equals(TrackKey.normalize(source.trackId()))) {
                continue;
            }
            for (Map.Entry<String, SourceRow> entry : source.rows().entrySet()) {
                SourceRow row = entry.getValue();
                String item = oneItem(entry.getKey());
                if (row == null || item == null || !(row.flat() || row.writesMinutes())) {
                    continue;
                }
                rows.add(new Named(item, row.level(), row.xp() + row.minutes()));
            }
        }
        rows.sort(Comparator.comparingInt(Named::level).reversed()
                .thenComparing(Comparator.comparingDouble(Named::worth).reversed())
                .thenComparing(Named::item));
        List<String> out = new ArrayList<>(rows.size());
        for (Named row : rows) {
            out.add(row.item());
        }
        return out;
    }

    /** The one item a row key names, its edge stars dropped ({@code *Ore_Iron*} names Ore_Iron), or null. */
    @Nullable
    private static String oneItem(@Nullable String key) {
        if (key == null) {
            return null;
        }
        String bare = key.trim();
        int from = 0;
        int to = bare.length();
        while (from < to && bare.charAt(from) == '*') {
            from++;
        }
        while (to > from && bare.charAt(to - 1) == '*') {
            to--;
        }
        String item = bare.substring(from, to);
        return ONE_ITEM.matcher(item).matches() ? item : null;
    }

    /** {@code items} the server pictures, each once (any case), in order, at most a plate's worth. */
    @Nonnull
    private static List<String> keep(@Nonnull List<String> items, @Nonnull Predicate<String> pictured) {
        Set<String> seen = new LinkedHashSet<>();
        List<String> out = new ArrayList<>();
        for (String item : items) {
            if (out.size() >= PlateComposition.MAX_PICTURES) {
                break;
            }
            if (item == null || item.isBlank() || !seen.add(TrackKey.normalize(item))) {
                continue;
            }
            boolean shown;
            try {
                shown = pictured.test(item.trim());
            } catch (Throwable t) {
                shown = false;
            }
            if (shown) {
                out.add(item.trim());
            }
        }
        return List.copyOf(out);
    }
}
