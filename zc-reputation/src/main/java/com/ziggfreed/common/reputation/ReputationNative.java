package com.ziggfreed.common.reputation;

import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.Internal;

/**
 * Every question zc asks the engine's reputation system, in one seam, so the service runs and is tested
 * without a server. Production is {@link EngineReputationNative}. Group ids passed in are the engine's own
 * spelling (the engine's maps are keyed exactly); the service finds that spelling first. World thread for
 * every per-player call.
 */
@Internal
public interface ReputationNative {

    /** One native ReputationGroup as loaded; {@code npcGroups} is null when its file wrote no NPCGroups key. */
    record Group(@Nonnull String id, int initial, @Nullable List<String> npcGroups) {
    }

    /** Is the engine's reputation plugin running? Off, every other answer is empty or null. */
    boolean available();

    /** Every loaded ReputationRank, in any order. */
    @Nonnull
    List<ReputationLadder.Rank> ranks();

    /** Every loaded ReputationGroup. */
    @Nonnull
    List<Group> groups();

    /** Is there a live player at {@code ref}? */
    boolean live(@Nullable Store<EntityStore> store, @Nullable Ref<EntityStore> ref);

    /** The live player's uuid, or null. */
    @Nullable
    UUID playerId(@Nullable Store<EntityStore> store, @Nullable Ref<EntityStore> ref);

    /** The player's standing with {@code groupId} as the engine reads it (its starting value when untouched); null when it cannot read one. */
    @Nullable
    Integer earned(@Nullable Store<EntityStore> store, @Nullable Ref<EntityStore> ref, @Nonnull String groupId);

    /** Has the player an entry of their own for {@code groupId}, i.e. has it ever been moved for them? */
    boolean hasEntry(@Nullable Store<EntityStore> store, @Nullable Ref<EntityStore> ref, @Nonnull String groupId);

    /** Add {@code delta} through the engine (its clamp applies); the standing after, or null when nothing was written. */
    @Nullable
    Integer add(@Nullable Store<EntityStore> store, @Nullable Ref<EntityStore> ref, @Nonnull String groupId, int delta);

    /**
     * The folded maximum of {@code statId} on the player, where worn gear's modifiers gather: the reputation
     * gain stats' reading ({@link ReputationGain}). 0 for null, unknown or unread.
     */
    long statMax(@Nullable Store<EntityStore> store, @Nullable Ref<EntityStore> ref, @Nullable String statId);

    /**
     * What the player's grants of {@code statId} scoped to a gain on the reputation {@code reputationId} add there
     * (zc-track's {@code ZigOnGain}, through zc-entity's act term), whole points beside {@link #statMax}. 0 by
     * default: a seam with no entities holds no such grant.
     */
    default long gainActPoints(@Nullable Store<EntityStore> store, @Nullable Ref<EntityStore> ref,
            @Nullable String statId, @Nonnull String reputationId) {
        return 0L;
    }

    /** Is the NPC role {@code roleName} a member of the native NPCGroup {@code npcGroupId}? */
    boolean roleInGroup(@Nonnull String roleName, @Nonnull String npcGroupId);

    /** Is {@code npcGroupId} a loaded native NPCGroup? */
    boolean npcGroupExists(@Nonnull String npcGroupId);

    /**
     * Does the engine keep the live player's reputation per player in the world they stand in, so their standing
     * can be copied into it ({@code ReputationStorage PerPlayer}, the engine's default)? False in a world whose
     * gameplay config keeps one reputation value for the whole world ({@code PerWorld}): there the copy is
     * skipped. True by default, for a seam that has no worlds.
     */
    default boolean copiesTo(@Nullable Store<EntityStore> store, @Nullable Ref<EntityStore> ref) {
        return true;
    }

    /** The ids of every loaded gameplay config that keeps reputation per world; empty by default. */
    @Nonnull
    default List<String> perWorldConfigs() {
        return List.of();
    }
}
