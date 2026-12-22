package com.ziggfreed.common.stats.page;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * Lists something of a player's on the Your Stats page beside the stats themselves, registered through
 * {@link StatPageSources#register}. Its entries land in the group each names, so a source with a group of its own needs
 * only that group's title line ({@code ziggfreedcommon.statgroup.<word>}).
 */
@FunctionalInterface
public interface StatPageSource {

    /**
     * One paint asking. World thread.
     *
     * @param picked the entry the page is reading, by id, or null: a source that lists only what the player has lists
     *               this one too when it is its own, so a link to it always lands
     */
    record Ask(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player, @Nullable String picked) {
    }

    /** What to list for the player now, in no order (the page sorts); empty for nothing. */
    @Nonnull
    List<StatPageEntry> entries(@Nonnull Ask ask);
}
