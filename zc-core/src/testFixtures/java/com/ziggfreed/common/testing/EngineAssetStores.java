package com.ziggfreed.common.testing;

import java.lang.reflect.Field;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetMap;
import com.hypixel.hytale.assetstore.AssetStore;
import com.hypixel.hytale.assetstore.AssetUpdateQuery;
import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes;
import com.hypixel.hytale.assetstore.map.CaseInsensitiveHashStrategy;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.IndexedLookupTableAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.event.EventBus;
import com.hypixel.hytale.event.IEventBus;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemQuality;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageCause;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;

import it.unimi.dsi.fastutil.objects.Object2IntOpenCustomHashMap;

/**
 * Swaps an engine asset store in a unit JVM, the way the engine's own tests do it: a store with no
 * event listeners and no file monitoring, swapped into the asset class's private static
 * store slot ({@code ASSET_STORE}, {@code STORE} for the effect class) for the length of one test and
 * put back on {@link Swap#close()}. So the LIVE read paths ({@code Item.getAssetMap()},
 * {@code ItemQuality.getAssetMap()}, {@code EntityStatType.getAssetMap()},
 * {@code EntityEffect.getAssetMap()}) answer from values the test itself authored, with no server and
 * nothing registered process-wide.
 *
 * <p>A module's tests reach it through {@code testImplementation(testFixtures(project(':zc-core')))}.
 * It is the one store swap in the library's tests: a test that needs another engine store seeded adds
 * a factory here, never a store class of its own.
 *
 * <p><b>One leak to know about</b>: {@code StatIndexCache} memoizes every stat id it resolves for
 * the life of the JVM, and its reset hook is package-private to production code, so a channel id
 * seeded here keeps resolving to its seeded index after {@link Swap#close()}. Seed only ids no
 * other test asks about (a {@code Test_}-prefixed id unique to the test).
 *
 * <p>It is used only from tests tagged {@code engine-items}, which run in the {@code engineItemTest}
 * task under the engine's own log manager ({@code gradle/zc-module.gradle}): the engine's
 * {@code AssetStore} constructor asks {@code HytaleLogger} for its logger, which refuses to load
 * under any other manager.
 */
public final class EngineAssetStores {

    /** A swapped store, put back to what the slot held before on {@link #close()}. */
    public interface Swap extends AutoCloseable {
        @Override
        void close();
    }

    private EngineAssetStores() {
    }

    /** An empty Item store: every id reads as the engine's unknown item, which is all a stack's constructor needs. */
    @Nonnull
    public static Swap emptyItems() {
        return install(Item.class,
                new NoOpStore.Builder<>(Item.class, new DefaultAssetMap<String, Item>(), "TestEmptyItems").build());
    }

    /** Quality index {@code i} resolves to {@code byIndex[i]}, and each quality's id to its index. */
    @Nonnull
    public static Swap qualities(@Nonnull ItemQuality... byIndex) {
        String[] ids = new String[byIndex.length];
        for (int i = 0; i < byIndex.length; i++) {
            ids[i] = byIndex[i].getId();
        }
        return install(ItemQuality.class, new NoOpStore.Builder<>(ItemQuality.class,
                new SeededMap<>(ItemQuality[]::new, ids, byIndex), "TestSeeded").build());
    }

    /** Stat channel id {@code idsByIndex[i]} resolves to index {@code i}. No channel asset is needed. */
    @Nonnull
    public static Swap statChannels(@Nonnull String... idsByIndex) {
        return install(EntityStatType.class, new NoOpStore.Builder<>(EntityStatType.class,
                new SeededMap<>(EntityStatType[]::new, idsByIndex, new EntityStatType[0]), "TestSeeded").build());
    }

    /**
     * Stat type {@code byIndex[i]} sits at index {@code i}, resolved by its id too, so a fresh
     * {@code EntityStatMap}'s {@code update()} builds one value per type and its update queue reads each
     * type's {@code isShared()}, as on a server.
     */
    @Nonnull
    public static Swap statTypes(@Nonnull EntityStatType... byIndex) {
        String[] ids = new String[byIndex.length];
        for (int i = 0; i < byIndex.length; i++) {
            ids[i] = byIndex[i].getId();
        }
        return install(EntityStatType.class, new NoOpStore.Builder<>(EntityStatType.class,
                new SeededMap<>(EntityStatType[]::new, ids, byIndex), "TestSeeded").build());
    }

    /**
     * Effect {@code byIndex[i]} sits at index {@code i}, resolved by its id too, so a real
     * {@code EffectControllerComponent} keys and reloads its active effects as on a server. The effect
     * class keeps its store in {@code STORE}, not {@code ASSET_STORE}.
     */
    @Nonnull
    public static Swap effects(@Nonnull EntityEffect... byIndex) {
        String[] ids = new String[byIndex.length];
        for (int i = 0; i < byIndex.length; i++) {
            ids[i] = byIndex[i].getId();
        }
        return install(EntityEffect.class, "STORE", new NoOpStore.Builder<>(EntityEffect.class,
                new SeededMap<>(EntityEffect[]::new, ids, byIndex), "TestSeeded").build());
    }

    /**
     * Stat type {@code byIndex[i]} at index {@code i}, held as a loaded server holds it: an id resolves (any case)
     * through the engine's own case-insensitive hash, and the store's id-to-asset view ({@code getAssetMap()},
     * {@code getAsset(String)}) lists every one, which a roster read off the loaded files needs (zc-entity's
     * {@code DamageTypes}). For a timing harness, whose lookups must cost what a server's do.
     */
    @Nonnull
    public static Swap statTypeCatalog(@Nonnull EntityStatType... byIndex) {
        return install(EntityStatType.class, new NoOpStore.Builder<>(EntityStatType.class,
                new CatalogMap<>(EntityStatType[]::new, byIndex), "TestCatalog").build());
    }

    /** {@link #statTypeCatalog} for damage causes: cause {@code byIndex[i]} at index {@code i}, listed by id. */
    @Nonnull
    public static Swap damageCauseCatalog(@Nonnull DamageCause... byIndex) {
        return install(DamageCause.class, new NoOpStore.Builder<>(DamageCause.class,
                new CatalogMap<>(DamageCause[]::new, byIndex), "TestCatalog").build());
    }

    /** {@link #statTypeCatalog} for effects: effect {@code byIndex[i]} at index {@code i}, listed by id. */
    @Nonnull
    public static Swap effectCatalog(@Nonnull EntityEffect... byIndex) {
        return install(EntityEffect.class, "STORE", new NoOpStore.Builder<>(EntityEffect.class,
                new CatalogMap<>(EntityEffect[]::new, byIndex), "TestCatalog").build());
    }

    @Nonnull
    private static Swap install(@Nonnull Class<?> assetClass, @Nonnull Object store) {
        return install(assetClass, "ASSET_STORE", store);
    }

    @Nonnull
    private static Swap install(@Nonnull Class<?> assetClass, @Nonnull String slotName, @Nonnull Object store) {
        try {
            Field slot = assetClass.getDeclaredField(slotName);
            slot.setAccessible(true);
            Object original = slot.get(null);
            slot.set(null, store);
            return () -> {
                try {
                    slot.set(null, original);
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException(e);
                }
            };
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("cannot swap the " + assetClass.getSimpleName() + " store", e);
        }
    }

    /** An asset map over fixed arrays: an id's index is its position, matched without regard to case. */
    private static final class SeededMap<T extends JsonAssetWithMap<String, IndexedLookupTableAssetMap<String, T>>>
            extends IndexedLookupTableAssetMap<String, T> {

        private final List<String> ids;
        private final T[] assets;

        SeededMap(@Nonnull IntFunction<T[]> arrayProvider, @Nonnull String[] ids, @Nonnull T[] assets) {
            super(arrayProvider);
            this.ids = List.of(ids).stream().map(id -> id.toLowerCase(Locale.ROOT)).toList();
            this.assets = assets.clone();
        }

        @Override
        public int getIndex(String key) {
            int index = key == null ? -1 : ids.indexOf(key.toLowerCase(Locale.ROOT));
            return index < 0 ? AssetMapWithIndexes.NOT_FOUND : index;
        }

        @Override
        public int getIndexOrDefault(String key, int def) {
            int index = getIndex(key);
            return index == AssetMapWithIndexes.NOT_FOUND ? def : index;
        }

        @Nullable
        @Override
        public T getAsset(int index) {
            return index < 0 || index >= assets.length ? null : assets[index];
        }

        /** One past the last seeded asset, the bound a stat map's {@code update()} walks to. */
        @Override
        public int getNextIndex() {
            return assets.length;
        }
    }

    /**
     * An asset map over a fixed array, keyed the way the engine keys one: the id-to-index lookup is the engine's own
     * case-insensitive hash ({@code IndexedLookupTableAssetMap}'s), and every asset sits in the map's id-to-asset view,
     * so {@code getAsset(String)} and {@code getAssetMap()} answer as on a server.
     */
    private static final class CatalogMap<T extends JsonAssetWithMap<String, IndexedLookupTableAssetMap<String, T>>>
            extends IndexedLookupTableAssetMap<String, T> {

        private final Object2IntOpenCustomHashMap<String> indexes =
                new Object2IntOpenCustomHashMap<>(CaseInsensitiveHashStrategy.<String>getInstance());
        private final T[] assets;

        CatalogMap(@Nonnull IntFunction<T[]> arrayProvider, @Nonnull T[] assets) {
            super(arrayProvider);
            this.assets = assets.clone();
            indexes.defaultReturnValue(AssetMapWithIndexes.NOT_FOUND);
            for (int i = 0; i < this.assets.length; i++) {
                indexes.put(this.assets[i].getId(), i);
                assetMap.put(this.assets[i].getId(), this.assets[i]);
            }
        }

        @Override
        public int getIndex(String key) {
            return key == null ? AssetMapWithIndexes.NOT_FOUND : indexes.getInt(key);
        }

        @Override
        public int getIndexOrDefault(String key, int def) {
            int index = getIndex(key);
            return index == AssetMapWithIndexes.NOT_FOUND ? def : index;
        }

        @Nullable
        @Override
        public T getAsset(int index) {
            return index < 0 || index >= assets.length ? null : assets[index];
        }

        @Override
        public int getNextIndex() {
            return assets.length;
        }
    }

    /**
     * A store with no event listeners, no file monitoring and nothing to load. Its bounds are the
     * engine store's own, so the one class serves a plain map (the item store) and an indexed one
     * (the seeded stores) alike.
     */
    private static final class NoOpStore<T extends JsonAssetWithMap<String, M>, M extends AssetMap<String, T>>
            extends AssetStore<String, T, M> {

        private final IEventBus eventBus = new EventBus(false);

        NoOpStore(@Nonnull Builder<T, M> builder) {
            super(builder);
        }

        @Nonnull
        @Override
        protected IEventBus getEventBus() {
            return eventBus;
        }

        @Override
        public void addFileMonitor(@Nonnull String packKey, Path path) {
        }

        @Override
        public void removeFileMonitor(Path path) {
        }

        @Override
        protected void handleRemoveOrUpdate(Set<String> toBeRemoved, Map<String, T> toBeUpdated,
                @Nonnull AssetUpdateQuery query) {
        }

        /** The engine's builder is a protected member of the store, so it is reached from inside one. */
        private static final class Builder<T extends JsonAssetWithMap<String, M>, M extends AssetMap<String, T>>
                extends AssetStore.Builder<String, T, M, Builder<T, M>> {

            Builder(@Nonnull Class<T> assetClass, @Nonnull M map, @Nonnull String path) {
                super(String.class, assetClass, map);
                setPath(path);
                setReplaceOnRemove(id -> null);
            }

            @Nonnull
            @Override
            public AssetStore<String, T, M> build() {
                return new NoOpStore<>(this);
            }
        }
    }
}
