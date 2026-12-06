package com.ziggfreed.common.stats.condition;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.OwnerEntryStore;

/**
 * A keyed store as an owner form sees it when its skeletons ({@code Abstract} files only others inherit from) must
 * stay skeletons: they are not listed, and an owner write under one's id is refused, since an owner entry would make
 * it a live entry ({@code Abstract} and {@code Stat} are never inherited). Every other read and write is the config's.
 */
final class SkeletonFreeStore<T> implements OwnerEntryStore<T> {

    private final AbstractKeyedAssetConfig<T> config;
    private final Predicate<T> skeleton;

    SkeletonFreeStore(@Nonnull AbstractKeyedAssetConfig<T> config, @Nonnull Predicate<T> skeleton) {
        this.config = config;
        this.skeleton = skeleton;
    }

    private boolean isSkeleton(@Nonnull String id) {
        T below = config.resolveBelowOwner(id);
        return below != null && skeleton.test(below);
    }

    @Override
    @Nonnull
    public Map<String, T> all() {
        Map<String, T> out = new LinkedHashMap<>();
        config.all().forEach((id, entry) -> {
            if (entry != null && !skeleton.test(entry)) {
                out.put(id, entry);
            }
        });
        return out;
    }

    @Override
    @Nullable
    public T resolve(@Nonnull String id) {
        return config.resolve(id);
    }

    @Override
    @Nullable
    public T resolveBelowOwner(@Nonnull String id) {
        return config.resolveBelowOwner(id);
    }

    @Override
    public boolean acceptsOwnerEntryId(@Nullable String id) {
        return config.acceptsOwnerEntryId(id) && !isSkeleton(id);
    }

    @Override
    public boolean putOwnerLeaves(@Nonnull Path ownerFile, @Nonnull String id, @Nonnull Map<String, Object> leaves) {
        return !isSkeleton(id) && config.putOwnerLeaves(ownerFile, id, leaves);
    }

    @Override
    public boolean removeOwnerEntry(@Nonnull Path ownerFile, @Nonnull String id) {
        return config.removeOwnerEntry(ownerFile, id);
    }
}
