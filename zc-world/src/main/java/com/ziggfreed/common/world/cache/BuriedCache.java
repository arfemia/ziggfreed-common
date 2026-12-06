package com.ziggfreed.common.world.cache;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;

/**
 * One buried cache, as its block's chunk section keeps it ({@link BuriedCaches}, saved with the chunk): whose it is,
 * what it holds (a loot table, and the reward chest file it stands as when dug up), what buried it, and when. Nothing
 * stands in the world for it: the cell keeps whatever ground it holds, and only its finder digging there opens it.
 */
public final class BuriedCache {

    /** The codec a section's record map stores each cache through; its default is an empty cache. */
    public static final BuilderCodec<BuriedCache> CODEC = BuilderCodec.builder(BuriedCache.class, BuriedCache::new)
            .append(new KeyedCodec<>("Owner", Codec.STRING, false), (c, v) -> c.owner = v, c -> c.owner)
            .documentation("The player the cache was buried for, by uuid: the one who can dig it up.").add()
            .append(new KeyedCodec<>("Lootable", Codec.STRING, false), (c, v) -> c.lootable = v, c -> c.lootable)
            .documentation("The loot table the cache holds, rolled for its finder when dug up.").add()
            .append(new KeyedCodec<>("Chest", Codec.STRING, false), (c, v) -> c.chest = v, c -> c.chest)
            .documentation("The reward chest file it stands as when dug up.").add()
            .append(new KeyedCodec<>("Source", Codec.STRING, false), (c, v) -> c.source = v, c -> c.source)
            .documentation("What buried it, for the log.").add()
            .append(new KeyedCodec<>("BuriedAt", Codec.LONG, false), (c, v) -> c.buriedAt = v, c -> c.buriedAt)
            .documentation("When it was buried, epoch milliseconds.").add()
            .build();

    @Nullable String owner;
    @Nullable String lootable;
    @Nullable String chest;
    @Nullable String source;
    @Nullable Long buriedAt;

    public BuriedCache() {
    }

    /** Whose it is, or null for a record that names nobody (it can never be dug up). */
    @Nullable
    public UUID owner() {
        try {
            return owner == null || owner.isBlank() ? null : UUID.fromString(owner.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Is it {@code player}'s? */
    public boolean ownedBy(@Nullable UUID player) {
        return player != null && player.equals(owner());
    }

    /** The loot table it holds, or null. */
    @Nullable
    public String lootable() {
        return lootable == null || lootable.isBlank() ? null : lootable.trim();
    }

    /** The reward chest file it stands as, or null for the library's neutral one. */
    @Nullable
    public String chest() {
        return chest == null || chest.isBlank() ? null : chest.trim();
    }

    /** What buried it, never null. */
    @Nonnull
    public String source() {
        return source == null || source.isBlank() ? "cache" : source.trim();
    }

    /** When it was buried, epoch milliseconds; 0 when unknown. */
    public long buriedAt() {
        return buriedAt == null ? 0L : buriedAt;
    }

    /** Is it forgotten at {@code nowMs}, kept {@code forgetAfterHours} (0 keeps it for good)? Pure. */
    public boolean forgotten(long nowMs, double forgetAfterHours) {
        return forgetAfterHours > 0.0 && buriedAt() > 0L && nowMs - buriedAt() > forgetAfterHours * 3_600_000.0;
    }

    /** Fill this record in place. */
    void set(@Nonnull UUID owner, @Nonnull String lootable, @Nullable String chest, @Nonnull String source,
            long buriedAt) {
        this.owner = owner.toString();
        this.lootable = lootable;
        this.chest = chest;
        this.source = source;
        this.buriedAt = buriedAt;
    }
}
