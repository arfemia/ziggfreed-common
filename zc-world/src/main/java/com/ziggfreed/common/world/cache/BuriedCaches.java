package com.ziggfreed.common.world.cache;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.util.ChunkUtil;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.loot.reward.LootRewardKinds;
import com.ziggfreed.common.loot.reward.RewardGrants;
import com.ziggfreed.common.loot.reward.RewardKinds;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.ChunkSections;
import com.ziggfreed.common.world.DropAhead;
import com.ziggfreed.common.world.SectionBlockCursor;
import com.ziggfreed.common.world.guide.GroundGuides;
import com.ziggfreed.common.world.guide.GuideSettingsAsset;
import com.ziggfreed.common.world.guide.GuideSettingsConfig;
import com.ziggfreed.common.world.record.BlockRecordSection;

/**
 * Buried caches: a chest a reward buries under the ground for one player to dig up ({@code Buried_Cache},
 * {@link BuriedCacheRewardKind}). A cache is a record on the chunk section of the cell it lies in (the
 * {@link BlockRecordSection} substrate, registered once as {@value #REGISTRY_ID}, saved with the chunk, so a restart
 * keeps it); nothing is placed in the world, so the ground stays as it was, nobody else can find or take it, and a
 * claim mod has no block to guard. Its finder digging the cell it lies in, or any cell touching it
 * ({@link BuriedCacheDigSystem}), opens it once: the record goes, {@link ZigCacheDugEvent} is announced, and the
 * {@link Opener} hands over what it holds, by default its loot table rolled for the finder as a broken block's drop is;
 * the library's reward chest takes that seam when zc-instance runs, so a dug-up cache stands as a chest of the finder's
 * own.
 *
 * <p><b>Where it is.</b> {@link #nearest} and {@link #near} answer a player's own caches near a point (a ground guide's
 * {@code Cache} target, a sense mark), and {@link ZigCacheBuriedEvent} announces each one as it is buried, its cell
 * included, for anything that marks it at once. Every read answers only what is in memory and never loads a chunk.
 *
 * <p>The owner's Ground Guides screen ({@link GuideSettingsAsset}'s {@code Caches}) switches caches off, bounds how far
 * one is buried, and may forget a cache nobody dug up after a while. World thread throughout.
 */
@Internal
public final class BuriedCaches {

    /** The id the cache component registers under; also its key in a saved chunk. */
    public static final String REGISTRY_ID = "ZigBuriedCache";

    /** What a cache may lie in when its reward names nothing: the library's soil family. */
    public static final String DEFAULT_GROUND = "BlockFamily:Soil";

    /** How many blocks of ground lie over a cache when its reward names none. */
    public static final int DEFAULT_DEPTH = 1;

    /** The deepest a cache is buried, in blocks of ground over it. */
    public static final int MAX_DEPTH = 8;

    /** How many places a burial tries before it gives up. */
    static final int TRIES = 64;

    /** How far above and below the point a burial looks for the ground's top, in blocks. */
    static final int SURFACE_UP = 16;
    static final int SURFACE_DOWN = 24;

    /** What hands over a dug-up cache. Throwing loses it, with one warn line. */
    @FunctionalInterface
    public interface Opener {
        void open(@Nonnull Dug dug) throws Exception;
    }

    /**
     * A cache its finder has just dug up.
     *
     * @param store    the finder's entity store
     * @param finder   the finder's entity
     * @param player   the finder's uuid, whose cache it was
     * @param world    the world's uuid
     * @param at       the middle of the cell it lay in
     * @param lootable the loot table it holds
     * @param chest    the reward chest file it stands as, or null for the library's neutral one
     * @param source   what buried it, for the log
     */
    public record Dug(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> finder, @Nonnull UUID player,
            @Nonnull UUID world, @Nonnull Vector3d at, @Nonnull String lootable, @Nullable String chest,
            @Nonnull String source) {
    }

    /** What a reward asks to bury: for whom, what it holds, how far from the point, how deep, in what ground. */
    public record Order(@Nonnull UUID owner, @Nonnull String lootable, @Nullable String chest, @Nonnull String source,
            double radius, int depth, @Nonnull List<MatchKey> ground) {
    }

    /** The default opener: the cache's loot table rolled for its finder, handed over as a broken block's drop is. */
    static final Opener HAND_OVER = BuriedCaches::handOver;

    @Nullable
    private static volatile BlockRecordSection.Handle<BuriedCache> handle;

    @Nonnull
    private static volatile Opener opener = HAND_OVER;

    private BuriedCaches() {
    }

    /** Register the cache component. Call once at plugin setup, before any world loads. Never throws. */
    public static void register(@Nonnull ComponentRegistryProxy<ChunkStore> registry) {
        handle = BlockRecordSection.register(registry, REGISTRY_ID, BuriedCache.CODEC);
    }

    /**
     * Put {@code next} in charge of handing over a dug-up cache (zc-instance's reward chest does at setup); null puts
     * the default back, which hands the loot table's roll over as a block's drop. Set at setup.
     */
    public static void installOpener(@Nullable Opener next) {
        opener = next == null ? HAND_OVER : next;
    }

    // ==================== burying ====================

    /**
     * Bury a cache for {@code order}'s owner within its radius of {@code near} (held to the owner's bound): a column
     * picked at random whose top is ground {@code order} names, the cache lying {@code depth} blocks under that top in
     * a cell of the same ground. Announced through {@link ZigCacheBuriedEvent}.
     *
     * @return the cell it lies in, or null when caches are off, the store could not be registered, or no ground near
     *         would take it
     */
    @Nullable
    public static Vector3i bury(@Nonnull Store<EntityStore> store, @Nonnull World world, @Nonnull Vector3d near,
            @Nonnull Order order) {
        GuideSettingsAsset settings = GuideSettingsConfig.getInstance().settings();
        BlockRecordSection.Handle<BuriedCache> h = handle;
        if (!settings.cachesEnabled() || h == null || !h.isRegistered()) {
            return null;
        }
        double radius = Math.max(1.0, Math.min(settings.cacheMaxRadius(), order.radius()));
        int depth = Math.max(0, Math.min(MAX_DEPTH, order.depth()));
        List<MatchKey> ground = order.ground().isEmpty() ? List.of(MatchKey.parse(DEFAULT_GROUND)) : order.ground();
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        ChunkStore chunks = world.getChunkStore();
        Store<ChunkStore> chunkStore = chunks.getStore();
        ThreadLocalRandom random = ThreadLocalRandom.current();
        for (int i = 0; i < TRIES; i++) {
            double angle = random.nextDouble(Math.PI * 2.0);
            double distance = radius * (0.25 + 0.75 * Math.sqrt(random.nextDouble()));
            int x = (int) Math.floor(near.x + Math.cos(angle) * distance);
            int z = (int) Math.floor(near.z + Math.sin(angle) * distance);
            Integer top = topOf(cursor, x, (int) Math.floor(near.y), z);
            if (top == null) {
                continue;
            }
            int y = top - depth;
            if (!groundDownTo(cursor, x, z, top, y, ground)) {
                continue;
            }
            Ref<ChunkStore> section = ChunkSections.at(chunks, x, y, z);
            if (section == null || h.get(chunkStore, section, x, y, z) != null) {
                continue;
            }
            BuriedCache cache = h.ensureAndGet(chunkStore, section, x, y, z);
            if (cache == null) {
                return null;
            }
            cache.set(order.owner(), order.lootable(), order.chest(), order.source(), System.currentTimeMillis());
            h.markDirty(chunkStore, section);
            Vector3i cell = new Vector3i(x, y, z);
            ZigCacheBuriedEvent.fire(new ZigCacheBuriedEvent(store, order.owner(), worldId(world), cell,
                    order.lootable(), order.source()));
            return cell;
        }
        return null;
    }

    /** The top solid block of column {@code (x, z)} near {@code y}: solid with open air over it; null when none near. */
    @Nullable
    static Integer topOf(@Nonnull SectionBlockCursor cursor, int x, int y, int z) {
        for (int by = y + SURFACE_UP; by >= y - SURFACE_DOWN; by--) {
            if (solid(cursor, x, by, z) && !solid(cursor, x, by + 1, z)) {
                return by;
            }
        }
        return null;
    }

    /** Is every cell of column {@code (x, z)} from {@code top} down to {@code bottom} ground {@code keys} cover? */
    static boolean groundDownTo(@Nonnull SectionBlockCursor cursor, int x, int z, int top, int bottom,
            @Nonnull List<MatchKey> keys) {
        for (int by = top; by >= bottom; by--) {
            int id = cursor.blockId(x, by, z);
            if (id == BlockType.EMPTY_ID || !GroundGuides.covers(id, keys)) {
                return false;
            }
        }
        return true;
    }

    private static boolean solid(@Nonnull SectionBlockCursor cursor, int x, int y, int z) {
        int id = cursor.blockId(x, y, z);
        return id != BlockType.EMPTY_ID && DropAhead.isSolid(id);
    }

    // ==================== finding ====================

    /** The middle of {@code player}'s nearest cache within {@code radius} of {@code from}, or null. */
    @Nullable
    public static Vector3d nearest(@Nonnull World world, @Nonnull UUID player, @Nonnull Vector3d from,
            double radius) {
        List<Vector3i> found = near(world, player, from, radius);
        return found.isEmpty() ? null : new Vector3d(found.get(0).x + 0.5, found.get(0).y + 0.5, found.get(0).z + 0.5);
    }

    /**
     * Every cell within {@code radius} of {@code from} holding a cache of {@code player}'s still to dig up, nearest
     * first. Reads only sections in memory.
     */
    @Nonnull
    public static List<Vector3i> near(@Nonnull World world, @Nonnull UUID player, @Nonnull Vector3d from,
            double radius) {
        List<Vector3i> out = new ArrayList<>();
        BlockRecordSection.Handle<BuriedCache> h = handle;
        if (h == null || !h.isRegistered() || !(radius > 0.0)) {
            return out;
        }
        double forget = GuideSettingsConfig.getInstance().settings().cacheForgetAfterHours();
        long now = System.currentTimeMillis();
        double reachSq = radius * radius;
        ChunkStore chunks = world.getChunkStore();
        Store<ChunkStore> chunkStore = chunks.getStore();
        int r = (int) Math.ceil(radius);
        int fromX = ChunkUtil.chunkCoordinate((int) Math.floor(from.x) - r);
        int toX = ChunkUtil.chunkCoordinate((int) Math.floor(from.x) + r);
        int fromY = ChunkUtil.chunkCoordinate((int) Math.floor(from.y) - r);
        int toY = ChunkUtil.chunkCoordinate((int) Math.floor(from.y) + r);
        int fromZ = ChunkUtil.chunkCoordinate((int) Math.floor(from.z) - r);
        int toZ = ChunkUtil.chunkCoordinate((int) Math.floor(from.z) + r);
        for (int sx = fromX; sx <= toX; sx++) {
            for (int sy = fromY; sy <= toY; sy++) {
                for (int sz = fromZ; sz <= toZ; sz++) {
                    int baseX = ChunkUtil.minBlock(sx);
                    int baseY = ChunkUtil.minBlock(sy);
                    int baseZ = ChunkUtil.minBlock(sz);
                    Ref<ChunkStore> section = ChunkSections.at(chunks, baseX, baseY, baseZ);
                    if (section == null || h.count(chunkStore, section) == 0) {
                        continue;
                    }
                    h.forEach(chunkStore, section, (lx, ly, lz, cache) -> {
                        int x = baseX + lx;
                        int y = baseY + ly;
                        int z = baseZ + lz;
                        double dx = x + 0.5 - from.x;
                        double dy = y + 0.5 - from.y;
                        double dz = z + 0.5 - from.z;
                        if (cache.ownedBy(player) && !cache.forgotten(now, forget)
                                && dx * dx + dy * dy + dz * dz <= reachSq) {
                            out.add(new Vector3i(x, y, z));
                        }
                    });
                }
            }
        }
        out.sort(Comparator.comparingDouble(c -> distanceSq(c, from)));
        return out;
    }

    private static double distanceSq(@Nonnull Vector3i cell, @Nonnull Vector3d from) {
        double dx = cell.x + 0.5 - from.x;
        double dy = cell.y + 0.5 - from.y;
        double dz = cell.z + 0.5 - from.z;
        return dx * dx + dy * dy + dz * dz;
    }

    // ==================== digging up ====================

    /**
     * Does a cache of {@code player}'s lie in the cell {@code (x, y, z)} or one touching it? A read alone, for the
     * break step to ask before it waits to see the break land. World thread.
     */
    static boolean touches(@Nonnull World world, @Nonnull UUID player, int x, int y, int z) {
        BlockRecordSection.Handle<BuriedCache> h = handle;
        if (h == null || !h.isRegistered()) {
            return false;
        }
        ChunkStore chunks = world.getChunkStore();
        Store<ChunkStore> chunkStore = chunks.getStore();
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    Ref<ChunkStore> section = ChunkSections.at(chunks, x + dx, y + dy, z + dz);
                    if (section == null || h.count(chunkStore, section) == 0) {
                        continue;
                    }
                    BuriedCache cache = h.get(chunkStore, section, x + dx, y + dy, z + dz);
                    if (cache != null && cache.ownedBy(player)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /**
     * {@code finder} broke the block at {@code (x, y, z)}: a cache of theirs in that cell or one touching it is dug up
     * (the record removed, {@link ZigCacheDugEvent} announced, the {@link Opener} handing it over), and a forgotten one
     * there is only removed. Nothing while caches are off. World thread, outside any system's tick.
     *
     * @return whether a cache was dug up
     */
    static boolean dig(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> finder, @Nonnull UUID player,
            @Nonnull World world, int x, int y, int z) {
        GuideSettingsAsset settings = GuideSettingsConfig.getInstance().settings();
        BlockRecordSection.Handle<BuriedCache> h = handle;
        if (!settings.cachesEnabled() || h == null || !h.isRegistered()) {
            return false;
        }
        ChunkStore chunks = world.getChunkStore();
        Store<ChunkStore> chunkStore = chunks.getStore();
        long now = System.currentTimeMillis();
        for (int dy = -1; dy <= 1; dy++) {
            for (int dz = -1; dz <= 1; dz++) {
                for (int dx = -1; dx <= 1; dx++) {
                    int cx = x + dx;
                    int cy = y + dy;
                    int cz = z + dz;
                    Ref<ChunkStore> section = ChunkSections.at(chunks, cx, cy, cz);
                    BuriedCache cache = section == null ? null : h.get(chunkStore, section, cx, cy, cz);
                    if (cache == null || !cache.ownedBy(player)) {
                        continue;
                    }
                    h.remove(chunkStore, section, cx, cy, cz);
                    String lootable = cache.lootable();
                    if (cache.forgotten(now, settings.cacheForgetAfterHours()) || lootable == null) {
                        continue;
                    }
                    Dug dug = new Dug(store, finder, player, worldId(world), new Vector3d(cx + 0.5, cy + 0.5,
                            cz + 0.5), lootable, cache.chest(), cache.source());
                    ZigCacheDugEvent.fire(new ZigCacheDugEvent(store, finder, player, dug.world(),
                            new Vector3i(cx, cy, cz), lootable, dug.source()));
                    try {
                        opener.open(dug);
                    } catch (Throwable t) {
                        SafeLog.warn("[cache] a cache dug up at " + cx + ", " + cy + ", " + cz + " (" + dug.source()
                                + ") could not be handed over: " + t.getMessage());
                    }
                    return true;
                }
            }
        }
        return false;
    }

    /** The default opener: {@code dug}'s loot table rolled for its finder, through the shared reward vocabulary. */
    private static void handOver(@Nonnull Dug dug) {
        Player player = dug.store().getComponent(dug.finder(), Player.getComponentType());
        Subject subject = Subject.of(player);
        if (subject == null) {
            throw new IllegalStateException("its finder was gone");
        }
        RewardSpec roll = RewardSpec.of(LootRewardKinds.KIND_LOOTABLE, "Lootable", dug.lootable())
                .with(RewardGrants.P_SOURCE, dug.source());
        RewardGrants.grantAll(List.of(roll), subject, dug.source(), RewardKinds.shared(), null, SafeLog::warn);
    }

    @Nonnull
    private static UUID worldId(@Nonnull World world) {
        UUID id = world.getWorldConfig().getUuid();
        return id == null ? new UUID(0L, 0L) : id;
    }
}
