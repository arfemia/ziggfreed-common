package com.ziggfreed.common.world.growth;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicLong;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.builtin.adventure.farming.config.stages.PrefabFarmingStageData;
import com.hypixel.hytale.math.util.FastRandom;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockGathering;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.HarvestingDropType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.farming.FarmingData;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.farming.FarmingStageData;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDrop;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemDropList;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.client.PlaceBlockInteraction;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferCall;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferUtil;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.ziggfreed.common.util.SafeLog;

/**
 * The seed or sapling a block or a harvested item grows from, read off the game's own data, so another mod's crops and
 * trees answer with no list of ours (R751):
 *
 * <ul>
 *   <li>A farming block (a crop, a sapling, a trap) grows from the item that plants it: an item whose own block it is
 *       (a sapling), else an item whose placing interaction names it ({@code PlaceBlock}'s {@code BlockTypeToPlace}, how
 *       a seed bag plants its crop). An item whose own block it is wins over a seed bag naming the same block.</li>
 *   <li>A log or a leaf grows from the sapling whose growth stages paste the tree it belongs to: each sapling's last
 *       tree stage is read once (its first prefab) and every block in it maps back to that sapling, so a broken log or
 *       leaf answers its own tree's sapling. Built off the world thread after the items load; until it lands a log
 *       answers nothing.</li>
 *   <li>A harvested item grows from the crop whose harvest drops it (the harvest's item or its drop list's items),
 *       read when one crop alone drops it.</li>
 * </ul>
 *
 * <p>The block's or item's own {@value #SEED_TAG} tag overrides all of it: {@code "Tags": { "ZigSeed": [
 * "Plant_Seeds_Carrot" ] }} on a crop, its harvested item, a log or a leaf names the seed or sapling it grows from.
 * Every read is a map lookup; the maps rebuild after an item load ({@link #invalidate}).
 */
public final class PlantSeeds {

    /** The tag a block's item or a harvested item names its seed or sapling by. */
    public static final String SEED_TAG = "ZigSeed";

    /** What a seed plants: the item taken or handed over, and the block it puts down. */
    public record Seed(@Nonnull String itemId, @Nonnull String blockKey) {
    }

    /** The farming blocks' planting items, the harvests' crops: rebuilt on the first read after an item load. */
    private record Index(@Nonnull Map<String, String> planterOf, @Nonnull Map<String, String> blockOfSeed,
            @Nonnull Map<String, String> cropOfHarvest) {
    }

    private static final String AMBIGUOUS = "";

    private static final AtomicLong GENERATION = new AtomicLong();

    @Nullable private static volatile Index index;
    private static volatile long indexGeneration = -1L;

    /** Block type index to the sapling item whose tree holds it; replaced whole when a build lands. */
    @Nonnull private static volatile Map<Integer, String> trees = Map.of();

    private PlantSeeds() {
    }

    /** The game's items moved: every map is read again on the next ask, and the trees rebuilt off the world thread. */
    public static void invalidate() {
        long generation = GENERATION.incrementAndGet();
        CompletableFuture.runAsync(() -> buildTrees(generation));
    }

    /**
     * The seed or sapling the block {@code blockId} grows from: its tag, its planting item when it is a farming block,
     * its tree's sapling when it is a log or a leaf; null when none is known.
     */
    @Nullable
    public static Seed ofBlock(@Nullable String blockId) {
        BlockType type = blockId == null ? null : BlockType.getAssetMap().getAsset(blockId);
        if (type == null) {
            return null;
        }
        Item item = type.getItem();
        Seed tagged = tagged(item);
        if (tagged != null) {
            return tagged;
        }
        Index idx = index();
        String base = baseKey(type);
        String planter = idx.planterOf().get(lower(base));
        if (planter != null && !planter.isEmpty()) {
            return new Seed(planter, base);
        }
        int typeIndex = BlockType.getAssetMap().getIndex(type.getId());
        String sapling = trees.get(typeIndex);
        return sapling == null ? null : ofSeedItem(sapling);
    }

    /**
     * The seed or sapling a harvested item grows from: its tag, itself when it is a seed or a sapling, else the crop's
     * whose harvest alone drops it; null when none is known.
     */
    @Nullable
    public static Seed ofItem(@Nullable String itemId) {
        Item item = itemId == null ? null : Item.getAssetMap().getAsset(itemId);
        if (item == null) {
            return null;
        }
        Seed tagged = tagged(item);
        if (tagged != null) {
            return tagged;
        }
        Seed itself = ofSeedItem(itemId);
        if (itself != null) {
            return itself;
        }
        String crop = index().cropOfHarvest().get(lower(itemId));
        return crop == null || crop.isEmpty() ? null : ofBlock(crop);
    }

    /** The block a seed or sapling item plants, as a {@link Seed}; null for an item that plants no farming block. */
    @Nullable
    public static Seed ofSeedItem(@Nullable String itemId) {
        if (itemId == null) {
            return null;
        }
        String block = index().blockOfSeed().get(lower(itemId));
        if (block != null) {
            return new Seed(itemId, block);
        }
        Item item = Item.getAssetMap().getAsset(itemId);
        String placed = item == null ? null : plantedBlock(item);
        return placed == null ? null : new Seed(item.getId(), placed);
    }

    /** The seed a block's item or a harvested item names in its {@value #SEED_TAG} tag. */
    @Nullable
    private static Seed tagged(@Nullable Item item) {
        if (item == null || item.getData() == null) {
            return null;
        }
        Map<String, String[]> tags = item.getData().getRawTags();
        String[] named = tags == null ? null : tags.get(SEED_TAG);
        if (named == null) {
            return null;
        }
        for (String id : named) {
            if (id != null && !id.isBlank()) {
                Seed seed = ofSeedItem(id.trim());
                if (seed != null) {
                    return seed;
                }
            }
        }
        return null;
    }

    /** The block id a block type's own item names (every state and rotation of a crop shares it), else its own. */
    @Nonnull
    static String baseKey(@Nonnull BlockType type) {
        Item item = type.getItem();
        String block = item == null ? null : item.getBlockId();
        return block != null ? block : type.getId();
    }

    @Nonnull
    private static Index index() {
        Index idx = index;
        long generation = GENERATION.get();
        if (idx != null && indexGeneration == generation) {
            return idx;
        }
        idx = build();
        index = idx;
        indexGeneration = generation;
        return idx;
    }

    /** Read every item and farming block once: who plants each farming block, and whose harvest drops each item. */
    @Nonnull
    private static Index build() {
        Map<String, String> ownBlock = new TreeMap<>();
        Map<String, String> byInteraction = new TreeMap<>();
        Map<String, String> blockOfSeed = new HashMap<>();
        Map<String, String> cropOfHarvest = new HashMap<>();
        try {
            for (Item item : Item.getAssetMap().getAssetMap().values()) {
                String own = item.hasBlockType() ? item.getBlockId() : null;
                if (own != null && isFarming(own)) {
                    ownBlock.putIfAbsent(lower(own), item.getId());
                    blockOfSeed.put(lower(item.getId()), own);
                    continue;
                }
                String placed = interactionPlacedBlock(item);
                if (placed != null && isFarming(placed)) {
                    byInteraction.putIfAbsent(lower(placed), item.getId());
                    blockOfSeed.put(lower(item.getId()), placed);
                }
            }
            for (BlockType type : BlockType.getAssetMap().getAssetMap().values()) {
                if (type.getFarming() == null) {
                    continue;
                }
                String crop = baseKey(type);
                for (String dropped : harvestItems(type)) {
                    cropOfHarvest.merge(lower(dropped), crop,
                            (was, now) -> was.equalsIgnoreCase(now) ? was : AMBIGUOUS);
                }
            }
        } catch (Throwable t) {
            SafeLog.fine("[growth] the seed index could not be read in full: " + t.getMessage());
        }
        Map<String, String> planterOf = new HashMap<>(byInteraction);
        planterOf.putAll(ownBlock);
        return new Index(planterOf, blockOfSeed, cropOfHarvest);
    }

    /** The farming block an item plants: its own block, else the one its placing interaction names; null for none. */
    @Nullable
    private static String plantedBlock(@Nonnull Item item) {
        String own = item.hasBlockType() ? item.getBlockId() : null;
        if (own != null && isFarming(own)) {
            return own;
        }
        String placed = interactionPlacedBlock(item);
        return placed != null && isFarming(placed) ? placed : null;
    }

    /** The block a {@code PlaceBlock} interaction among the item's own roots names; null for none. */
    @Nullable
    private static String interactionPlacedBlock(@Nonnull Item item) {
        List<String> roots = new ArrayList<>();
        if (item.getInteractionVars() != null) {
            roots.addAll(item.getInteractionVars().values());
        }
        if (item.getInteractions() != null) {
            roots.addAll(item.getInteractions().values());
        }
        for (String rootId : roots) {
            RootInteraction root = rootId == null ? null : RootInteraction.getAssetMap().getAsset(rootId);
            String[] ids = root == null ? null : root.getInteractionIds();
            if (ids == null) {
                continue;
            }
            for (String id : ids) {
                Interaction interaction = id == null ? null : Interaction.getAssetMap().getAsset(id);
                if (interaction instanceof PlaceBlockInteraction) {
                    String block = placedBlockOf(interaction);
                    if (block != null) {
                        return block;
                    }
                }
            }
        }
        return null;
    }

    /** The block a {@code PlaceBlock} interaction names, read off the engine's own packet of it; null for none. */
    @Nullable
    private static String placedBlockOf(@Nonnull Interaction interaction) {
        try {
            if (interaction.toPacket() instanceof com.hypixel.hytale.protocol.PlaceBlockInteraction packet // FQN-OK: the engine's protocol class shares the config class's name
                    && packet.blockId >= 0) {
                BlockType type = BlockType.getAssetMap().getAsset(packet.blockId);
                return type == null ? null : baseKey(type);
            }
        } catch (Throwable t) {
            SafeLog.fine("[growth] a place interaction could not be read: " + t.getMessage());
        }
        return null;
    }

    private static boolean isFarming(@Nonnull String blockKey) {
        BlockType type = BlockType.getAssetMap().getAsset(blockKey);
        FarmingData farming = type == null ? null : type.getFarming();
        return farming != null && farming.getStages() != null && !farming.getStages().isEmpty();
    }

    /** Every item a farming block's harvest hands over: its harvest item and its harvest drop list's items. */
    @Nonnull
    private static List<String> harvestItems(@Nonnull BlockType type) {
        List<String> out = new ArrayList<>();
        BlockGathering gathering = type.getGathering();
        HarvestingDropType harvest = gathering == null ? null : gathering.getHarvest();
        if (harvest == null) {
            return out;
        }
        if (harvest.getItemId() != null) {
            out.add(harvest.getItemId());
        }
        ItemDropList list = harvest.getDropListId() == null ? null
                : ItemDropList.getAssetMap().getAsset(harvest.getDropListId());
        if (list != null && list.getContainer() != null) {
            for (ItemDrop drop : list.getContainer().getAllDrops(new ArrayList<>())) {
                if (drop != null && drop.getItemId() != null) {
                    out.add(drop.getItemId());
                }
            }
        }
        return out;
    }

    /**
     * Map every block of each sapling's grown tree back to the sapling, off the world thread. A later invalidation's
     * build replaces this one; one that throws leaves the last map standing.
     */
    private static void buildTrees(long generation) {
        Map<Integer, String> built = new HashMap<>();
        try {
            for (Item item : Item.getAssetMap().getAssetMap().values()) {
                String own = item.hasBlockType() ? item.getBlockId() : null;
                BlockType type = own == null ? null : BlockType.getAssetMap().getAsset(own);
                PrefabFarmingStageData last = lastTreeStage(type);
                if (last == null) {
                    continue;
                }
                String sapling = item.getId();
                Path path = firstPrefab(last);
                if (path == null) {
                    continue;
                }
                IPrefabBuffer prefab = PrefabBufferUtil.getCached(path);
                prefab.forEachRaw(IPrefabBuffer.iterateAllColumns(),
                        (IPrefabBuffer.RawBlockPredicate<PrefabBufferCall>) (x, y, z, blockId, chance, holder,
                                support, rotation, filler, call) -> {
                            if (blockId > 0) {
                                built.putIfAbsent(blockId, sapling);
                            }
                            return true;
                        },
                        (IPrefabBuffer.FluidPredicate<PrefabBufferCall>) (x, y, z, fluid, level, call) -> true,
                        (IPrefabBuffer.EntityPredicate<PrefabBufferCall>) null,
                        new PrefabBufferCall(new FastRandom(), PrefabRotation.fromRotation(Rotation.None)));
                if (GENERATION.get() != generation) {
                    return;
                }
            }
        } catch (Throwable t) {
            SafeLog.fine("[growth] the trees' saplings could not be read in full: " + t.getMessage());
        }
        if (GENERATION.get() == generation) {
            trees = Map.copyOf(built);
        }
    }

    /** A farming block's last stage of its starting set, when that stage pastes a tree; null otherwise. */
    @Nullable
    static PrefabFarmingStageData lastTreeStage(@Nullable BlockType type) {
        FarmingData farming = type == null ? null : type.getFarming();
        Map<String, FarmingStageData[]> stages = farming == null ? null : farming.getStages();
        if (stages == null || farming.getStartingStageSet() == null) {
            return null;
        }
        FarmingStageData[] set = stages.get(farming.getStartingStageSet());
        if (set == null || set.length == 0) {
            return null;
        }
        return set[set.length - 1] instanceof PrefabFarmingStageData prefab ? prefab : null;
    }

    @Nullable
    private static Path firstPrefab(@Nonnull PrefabFarmingStageData stage) {
        if (stage.getPrefabStages() == null) {
            return null;
        }
        Path[] first = new Path[1];
        stage.getPrefabStages().forEach(prefab -> {
            if (first[0] == null) {
                try {
                    first[0] = prefab.getResolvedPath();
                } catch (Throwable t) {
                    // an unresolved path costs this prefab only
                }
            }
        });
        return first[0];
    }

    @Nonnull
    private static String lower(@Nonnull String id) {
        return id.toLowerCase(Locale.ROOT);
    }
}
