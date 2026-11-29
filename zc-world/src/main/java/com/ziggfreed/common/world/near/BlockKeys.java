package com.ziggfreed.common.world.near;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.TreeSet;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.world.BlockOps;

/**
 * The one reading of "does this block match these keys" the block conditions share: zc-core's {@link MatchKey}s (a
 * name pattern, an {@code ItemTag:} or a {@code BlockFamily:} key), each asked of the block as it stands and of its
 * base block behind a state variant ({@link BlockOps#baseItemIdOf}), so a crop at any stage and a trap baited or full
 * read as their block does. A key list naming nothing matches nothing.
 */
public final class BlockKeys {

    private BlockKeys() {
    }

    /** The keys {@code authored} names, parsed once; blanks dropped. */
    @Nonnull
    public static List<MatchKey> parse(@Nullable String[] authored) {
        List<MatchKey> out = new ArrayList<>();
        if (authored != null) {
            for (String one : authored) {
                if (one != null && !one.isBlank()) {
                    out.add(MatchKey.parse(one));
                }
            }
        }
        return List.copyOf(out);
    }

    /** One spelling of {@code keys} whatever their order or casing, for a cache or a watch keyed by them. */
    @Nonnull
    public static String signature(@Nonnull List<MatchKey> keys) {
        TreeSet<String> folded = new TreeSet<>();
        for (MatchKey key : keys) {
            folded.add(key.foldKey());
        }
        return String.join(",", folded);
    }

    /** Does the block {@code blockId} (as the cell holds it) match one of {@code keys}? */
    public static boolean matches(@Nonnull List<MatchKey> keys, @Nullable String blockId) {
        if (blockId == null || blockId.isBlank() || keys.isEmpty()) {
            return false;
        }
        String base = BlockOps.baseItemIdOf(blockId);
        return matches(keys, blockId, base);
    }

    /** Does {@code blockId} or its {@code baseId} match one of {@code keys}? Pure over the keys' own reads. */
    static boolean matches(@Nonnull List<MatchKey> keys, @Nonnull String blockId, @Nonnull String baseId) {
        String lower = blockId.toLowerCase(Locale.ROOT);
        String baseLower = baseId.toLowerCase(Locale.ROOT);
        boolean same = lower.equals(baseLower);
        for (MatchKey key : keys) {
            if (key.matches(blockId, lower) || (!same && key.matches(baseId, baseLower))) {
                return true;
            }
        }
        return false;
    }
}
