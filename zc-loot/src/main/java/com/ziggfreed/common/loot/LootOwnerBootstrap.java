package com.ziggfreed.common.loot;

import java.util.List;

import com.ziggfreed.common.instance.reward.DropRarityAsset;
import com.ziggfreed.common.instance.reward.DropRarityConfig;
import com.ziggfreed.common.instance.reward.DropRarityOwnerLayers;
import com.ziggfreed.common.loot.stamp.RollPoolAsset;
import com.ziggfreed.common.loot.stamp.RollPoolConfig;
import com.ziggfreed.common.loot.stamp.RollPoolOwnerLayers;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The loot stores' owner files as ones an in-game editor may write: the loot tables ({@code lootables.json}; a
 * table's rolls and pool entries are rows of their own, edited by the rows kind over {@code lootables.json#Rolls} and
 * {@code #Pool.Entries}), the stat roll pools ({@code roll-pools.json}, its entries over {@code #Entries}) and the
 * drop rarity bands ({@code drop-rarities.json}). Called once from the wiring root's {@code setup()}. Registration
 * only.
 */
@Internal
public final class LootOwnerBootstrap {

    /** The groups a Reset can leave empty inside a table entry, deepest first. */
    static final List<String> TABLE_GROUPS = List.of("Pool.Rolls", "Pool");

    private LootOwnerBootstrap() {
    }

    public static void registerOwnerFiles() {
        try {
            OwnerFileBindings.register(OwnerLifts.keyedStore(LootableOwnerLayers.BINDING, LootableOwnerLayers::file,
                    LootableConfig.getInstance(), LootableAsset.CODEC, LootableOwnerLayers::reload,
                    List.<OwnerLift>of(), TABLE_GROUPS));
            OwnerFileBindings.register(OwnerLifts.keyedStore(RollPoolOwnerLayers.BINDING, RollPoolOwnerLayers::file,
                    RollPoolConfig.getInstance(), RollPoolAsset.CODEC, RollPoolOwnerLayers::reload,
                    List.<OwnerLift>of()));
            OwnerFileBindings.register(OwnerFileBinding.keyedStore(DropRarityOwnerLayers.BINDING,
                    DropRarityOwnerLayers::file, DropRarityConfig.getInstance(), DropRarityAsset.CODEC,
                    DropRarityOwnerLayers::reload));
        } catch (Throwable t) {
            SafeLog.warn("[loot] the loot owner files could not be bound, so their screens write nothing", t);
        }
    }
}
