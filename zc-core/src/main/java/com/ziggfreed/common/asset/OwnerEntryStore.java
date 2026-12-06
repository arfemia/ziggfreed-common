package com.ziggfreed.common.asset;

import java.nio.file.Path;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.util.JsonOverrideWriter;

/**
 * A store an in-game editor writes one entry at a time through its id-keyed owner file
 * ({@code mods/ziggfreedcommon/<x>.json}): every entry in force, each as it reads now and as it reads under the
 * owner's word, the id pattern an owner may name, and the store's own entry writer. Every keyed config is one
 * ({@link AbstractKeyedAssetConfig}); a store that folds its own way (an offer store expanding generators, an
 * achievement store minting yearly copies) answers the same questions over its own last fold, so one owner form
 * binding serves both (zc-core's {@code OwnerFileBinding.keyedStore}).
 *
 * @param <T> the resolved value an entry reads as
 */
public interface OwnerEntryStore<T> {

    /** Every entry in force, by lower-cased id: a fresh snapshot, safe to iterate. */
    @Nonnull
    Map<String, T> all();

    /** The entry {@code id} names as it reads now (the owner's word included), or null when there is none. */
    @Nullable
    T resolve(@Nonnull String id);

    /** The entry {@code id} names as it reads without the owner's word for it, or null when no layer under holds it. */
    @Nullable
    T resolveBelowOwner(@Nonnull String id);

    /** May an owner name {@code id} for an entry of the owner file (the store's id pattern)? */
    boolean acceptsOwnerEntryId(@Nullable String id);

    /**
     * Write {@code leaves} (dotted paths inside one entry, a null value removing its leaf) into {@code ownerFile}'s
     * entry for {@code id}; false, the file left as it was, when the id is refused or the write failed. The caller
     * reads the file back.
     */
    boolean putOwnerLeaves(@Nonnull Path ownerFile, @Nonnull String id, @Nonnull Map<String, Object> leaves);

    /**
     * {@link #putOwnerLeaves(Path, String, Map)} and {@code fileLeaves} (dotted paths from the file's root, each under
     * a reserved {@code $} key): one write where the store writes through {@link AbstractKeyedAssetConfig#putOwnerLeavesIn},
     * else the entry first and the file's leaves after it.
     */
    default boolean putOwnerLeaves(@Nonnull Path ownerFile, @Nonnull String id, @Nonnull Map<String, Object> leaves,
            @Nonnull Map<String, Object> fileLeaves) {
        return putOwnerLeaves(ownerFile, id, leaves)
                && (fileLeaves.isEmpty() || JsonOverrideWriter.setLeaves(ownerFile, fileLeaves));
    }

    /** Take {@code ownerFile}'s whole entry for {@code id} out; true when nothing is left under the id. */
    boolean removeOwnerEntry(@Nonnull Path ownerFile, @Nonnull String id);
}
