package com.ziggfreed.common.proc;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.bson.BsonDocument;
import org.bson.BsonValue;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.Interaction;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.entities.NPCEntity;
import com.hypixel.hytale.server.npc.interactions.SpawnNPCInteraction;
import com.ziggfreed.common.cast.WorldTasks;
import com.ziggfreed.common.loot.reward.LootRewardKinds;
import com.ziggfreed.common.match.MatchSets;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.util.SafeLog;

/**
 * A proc's {@code Catch}: a creature taken as the item that spawns it. Which item spawns which creature is read off
 * the items themselves (R858: data on the asset, never a list): an item whose interaction variables hold the game's own
 * spawn step ({@code SpawnNPCInteraction}, its {@code EntityId}) spawns that role, as every vanilla fish item spawns its
 * fish, so a pack's fish item is covered with no file of ours. The map is built once and rebuilt when an item store
 * load moves zc-core's {@code MatchSets.generation()}. A living creature caught leaves the world (by the command buffer
 * when the moment has one, else on the next world task), a slain one stays where it fell; either way the holder gets one
 * of its item through the library's one hand-over ({@code LootRewardKinds.handToPlayer}: as a pickup goes, the rest at
 * their feet). Never a player, never a creature no item spawns. World thread.
 */
final class CatchItems {

    /** What a catch is labelled in the line a lost pile leaves. */
    private static final String SOURCE = "proc:catch";

    /** The spawn step's own codec key for the role it spawns. */
    private static final String ENTITY_ID_KEY = "EntityId";

    private static volatile Map<String, String> itemByRole = Map.of();
    private static volatile long builtAt = Long.MIN_VALUE;

    private CatchItems() {
    }

    /**
     * Catch {@code on} for the moment's holder: its item to their bag, and a living one out of the world when
     * {@code group} removes. Nothing for a player, a creature no item spawns, or a holder who is not a live player.
     */
    static void take(@Nonnull ProcMoment moment, @Nonnull Ref<EntityStore> on, @Nonnull ProcAction.Catch group) {
        if (!on.isValid() || moment.accessor().getComponent(on, PlayerRef.getComponentType()) != null) {
            return;
        }
        NPCEntity npc = moment.accessor().getComponent(on, NPCEntity.getComponentType());
        String item = npc == null ? null : itemFor(npc.getRoleName());
        if (item == null) {
            return;
        }
        Ref<EntityStore> holder = moment.holder();
        Subject subject = Subject.of(moment.accessor().getComponent(holder, PlayerRef.getComponentType()),
                moment.accessor().getComponent(holder, Player.getComponentType()));
        if (subject == null) {
            return;
        }
        boolean slain = moment.accessor().getComponent(on, DeathComponent.getComponentType()) != null;
        if (!slain && group.removes()) {
            remove(moment, on);
        }
        LootRewardKinds.handToPlayer(subject, SOURCE, SafeLog::warn).build().spill(List.of(new ItemStack(item, 1)));
    }

    /** Take a living creature out of the world: through the moment's command buffer, else on the next world task. */
    private static void remove(@Nonnull ProcMoment moment, @Nonnull Ref<EntityStore> on) {
        CommandBuffer<EntityStore> buffer = moment.commandBuffer();
        if (buffer != null) {
            buffer.removeEntity(on, RemoveReason.REMOVE);
            return;
        }
        WorldTasks.later(moment.holder(), 0L, store -> {
            if (on.isValid() && on.getStore() == store) {
                store.removeEntity(on, RemoveReason.REMOVE);
            }
        });
    }

    /** The item that spawns {@code role} (any case), or null when none does. */
    @Nullable
    static String itemFor(@Nullable String role) {
        if (role == null || role.isBlank()) {
            return null;
        }
        long generation = MatchSets.generation();
        if (generation != builtAt) {
            itemByRole = build();
            builtAt = generation;
        }
        return itemByRole.get(role.trim().toLowerCase(Locale.ROOT));
    }

    /** Every item whose interaction variables hold a spawn step, by the role it spawns (the first item a role meets). */
    @Nonnull
    private static Map<String, String> build() {
        Map<String, String> out = new HashMap<>();
        try {
            for (Item item : Item.getAssetMap().getAssetMap().values()) {
                Map<String, String> vars = item == null ? null : item.getInteractionVars();
                if (vars == null || vars.isEmpty()) {
                    continue;
                }
                for (String rootId : vars.values()) {
                    String role = spawnedRole(rootId);
                    if (role != null) {
                        out.putIfAbsent(role.toLowerCase(Locale.ROOT), item.getId());
                    }
                }
            }
        } catch (Throwable t) {
            Procs.failed("reading which item spawns which creature", t);
        }
        return Map.copyOf(out);
    }

    /** The role a root interaction's first spawn step spawns ({@code EntityId}), or null when it has none. */
    @Nullable
    private static String spawnedRole(@Nullable String rootId) {
        if (rootId == null) {
            return null;
        }
        RootInteraction root = RootInteraction.getAssetMap().getAsset(rootId);
        String[] ids = root == null ? null : root.getInteractionIds();
        if (ids == null) {
            return null;
        }
        for (String id : ids) {
            Interaction step = id == null ? null : Interaction.getAssetMap().getAsset(id);
            if (step instanceof SpawnNPCInteraction spawn) {
                // The step keeps its role in a field of its own; its codec writes it out as the file does.
                BsonDocument written = SpawnNPCInteraction.CODEC.encode(spawn, new ExtraInfo());
                BsonValue role = written == null ? null : written.get(ENTITY_ID_KEY);
                if (role != null && role.isString() && !role.asString().getValue().isBlank()) {
                    return role.asString().getValue().trim();
                }
            }
        }
        return null;
    }
}
