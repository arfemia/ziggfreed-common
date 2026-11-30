package com.ziggfreed.common.encounter.asset;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonObject;
import com.ziggfreed.common.owner.OwnerLift;

/**
 * A typed word an owner form writes as the file's own leaf, held to what the store's codec reads before anything is
 * written ({@link OwnerLift}'s refusal): a duration, a time zone, a date and time. A word the codec would refuse could
 * drop the whole entry, with every other leaf of it, so the lift refuses it first and writes nothing. A blank word is a
 * Reset. Shared by the owner forms of this module and of zc-instance's record periods.
 */
public final class OwnerLeafChecks {

    private OwnerLeafChecks() {
    }

    /**
     * A lift owning the file's real {@code path}: {@code reads} says whether a typed word is one the store reads;
     * {@code problem} finishes the refusal's sentence ("is not ...").
     */
    @Nonnull
    public static OwnerLift checked(@Nonnull String path, @Nonnull Predicate<String> reads, @Nonnull String problem) {
        return new OwnerLift() {
            @Override
            public void lift(@Nonnull JsonObject entry) {
                // The file's own spelling is already the form's path: nothing to add.
            }

            @Override
            public boolean owns(@Nonnull String formPath) {
                return path.equals(formPath);
            }

            @Override
            @Nonnull
            public Map<String, Object> lower(@Nonnull String formPath, @Nullable Object value, @Nonnull Entry entry) {
                String word = value == null ? "" : String.valueOf(value).trim();
                Map<String, Object> out = new LinkedHashMap<>();
                if (word.isEmpty()) {
                    out.put(path, null);
                    return out;
                }
                if (!reads.test(word)) {
                    throw new IllegalArgumentException(problem);
                }
                out.put(path, word);
                return out;
            }
        };
    }
}
