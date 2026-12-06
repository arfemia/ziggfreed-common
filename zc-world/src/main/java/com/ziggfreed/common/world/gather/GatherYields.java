package com.ziggfreed.common.world.gather;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.stats.condition.BoundGrants;

/**
 * The yield a player gathers with: {@code GatherYield} plus each stat a mod counts for the block or the harvest
 * ({@link GatherStatSources}, the {@link GatherStatSources#YIELD} line), in whole percent points, added to the chance of
 * a bonus find on a block break or a hand harvest. The library's bonus rows add it to a row's own {@code Chance}, and a
 * {@code ZigLootable} inside a broken block's drop list adds it to each roll's {@code Chance}, so it raises a find's
 * odds and never rolls a second time; a chance nobody wrote (a certain find) takes nothing from it. A holder condition
 * reaches it as a grant of {@code GatherYield} bound {@code While} that condition, and a family of blocks as one bound
 * {@code While} {@link ZigOnBlockCondition}, read here at the break or harvest. World-thread only.
 */
public final class GatherYields {

    /** The base yield stat every break and harvest reads. */
    public static final String YIELD_STAT = "GatherYield";

    private GatherYields() {
    }

    /**
     * The yield {@code player} gathers {@code id} with at {@code on}, in whole percent points: their
     * {@code GatherYield} and every source's stat for it. 0 for no player, no stat map or no id.
     */
    public static double percentFor(@Nullable ComponentAccessor<EntityStore> store, @Nullable Ref<EntityStore> player,
            @Nonnull GatherStatSources.On on, @Nullable String id) {
        if (store == null || player == null) {
            return 0.0;
        }
        EntityStatMap stats = GatherReads.stats(store, player);
        if (stats == null) {
            return 0.0;
        }
        // The act a grant scoped to a block reads (ZigOnBlock); a yield reads no position, so its Placed and TallTree
        // knobs never hold here.
        BlockAct act = id == null || id.isBlank() || !BoundGrants.hasActTerms(player) ? null
                : on == GatherStatSources.On.HARVEST ? BlockAct.harvesting(id) : BlockAct.breaking(id, null, null);
        double sum = GatherReads.atAct(store, player, stats, YIELD_STAT, act);
        if (id != null && !id.isBlank()) {
            for (String stat : GatherStatSources.statsFor(GatherStatSources.YIELD, on, id)) {
                sum += GatherReads.atAct(store, player, stats, stat, act);
            }
        }
        return Double.isFinite(sum) ? sum : 0.0;
    }
}
