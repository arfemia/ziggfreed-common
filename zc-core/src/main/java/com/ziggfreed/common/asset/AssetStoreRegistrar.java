package com.ziggfreed.common.asset;

import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetMap;
import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.assetstore.codec.AssetCodec;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.server.core.asset.HytaleAssetStore;

/**
 * The generic, mod-agnostic lift of hyMMO's / Kweebec's {@code registerStore} helper:
 * registers ONE Pattern-A custom asset store so a pack can author
 * {@code Server/<consumer-path>/*.json} decoded directly by a structured
 * {@link AssetCodec}. A consumer calls this from its OWN plugin {@code setup()} and
 * supplies the asset class, its empty {@link AssetMap}, the content path, the id
 * function, the CODEC, and any {@code loadsAfter} dependencies - common hard-codes no
 * mod name and registers nothing on its own (the plugin stays dependency-free).
 *
 * <p>The single tricky part this hides is the package-protected base
 * {@code AssetStore.Builder}: we chain through the public
 * {@link HytaleAssetStore.Builder}, casting each fluent result back to it (the
 * inherited setters return the erased base type), exactly as the engine's own built-in
 * plugins and Kweebec's {@code KweebecAssetRegistrar} do.
 *
 * <p>After registering the store, the consumer wires its own
 * {@code LoadedAssetsEvent} listener and folds the loaded entries with
 * {@link AssetMergeAdapter}. Keeping the listener registration consumer-side avoids
 * pinning common to the engine's {@code EventRegistry} functional-interface shape.
 */
public final class AssetStoreRegistrar {

    private AssetStoreRegistrar() {
    }

    /**
     * Register a Pattern-A asset store.
     *
     * @param assetClass the typed asset class (its own {@code static CODEC})
     * @param map        a fresh empty asset map (e.g. {@code new DefaultAssetMap<>()})
     * @param path       the content path under a pack's {@code Server/} (e.g.
     *                   {@code "MyMod/Instances"})
     * @param keyFn      the asset's id getter (e.g. {@code MyAsset::getId})
     * @param codec      the asset's structured {@code AssetBuilderCodec}
     * @param loadsAfter classes whose stores must load first (e.g. a pack-control
     *                   asset), or {@code null} for none
     */
    public static <T extends JsonAssetWithMap<String, M>, M extends AssetMap<String, T>> void registerStore(
            @Nonnull Class<T> assetClass, @Nonnull M map, @Nonnull String path,
            @Nonnull Function<T, String> keyFn, @Nonnull AssetCodec<String, T> codec,
            @Nullable Class<?>[] loadsAfter) {
        registerStore(assetClass, map, path, keyFn, codec, loadsAfter, null);
    }

    /**
     * {@link #registerStore(Class, AssetMap, String, Function, AssetCodec, Class[])}, plus the stores this one must
     * load BEFORE in every pack (the engine turns each into the other store's {@code loadsAfter} before the first
     * pack loads): for a store whose fold makes something another store's files name as they decode, such as a stat an
     * item or effect names. Each class must have a registered store already (an engine store, or one registered
     * earlier), and none of them may load after this store, or the load can never order them.
     *
     * @param loadsBefore classes whose stores must load after this one, or {@code null} for none
     */
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static <T extends JsonAssetWithMap<String, M>, M extends AssetMap<String, T>> void registerStore(
            @Nonnull Class<T> assetClass, @Nonnull M map, @Nonnull String path,
            @Nonnull Function<T, String> keyFn, @Nonnull AssetCodec<String, T> codec,
            @Nullable Class<?>[] loadsAfter, @Nullable Class<?>[] loadsBefore) {
        HytaleAssetStore.Builder b = HytaleAssetStore.builder(assetClass, map);
        b = (HytaleAssetStore.Builder) b.setPath(path);
        b = (HytaleAssetStore.Builder) b.setKeyFunction(keyFn);
        b = (HytaleAssetStore.Builder) b.setCodec(codec);
        if (loadsAfter != null && loadsAfter.length > 0) {
            b = (HytaleAssetStore.Builder) b.loadsAfter(loadsAfter);
        }
        if (loadsBefore != null && loadsBefore.length > 0) {
            b = (HytaleAssetStore.Builder) b.loadsBefore(loadsBefore);
        }
        AssetRegistry.register(b.build());
    }

    /**
     * {@code {storeClass}} when the engine has a store registered for it now, else null: for a {@code loadsAfter} edge
     * onto a store a plugin the server may run without registers (a builtin a server can switch off), which the load
     * would otherwise refuse to order at all.
     */
    @Nullable
    @SuppressWarnings({"rawtypes", "unchecked"})
    public static Class<?>[] ifRegistered(@Nonnull Class<?> storeClass) {
        try {
            return AssetRegistry.getAssetStore((Class) storeClass) != null ? new Class<?>[]{storeClass} : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
