package com.ziggfreed.common.world.building;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nonnull;

import org.joml.Vector3i;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.ecs.BreakBlockEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.entity.Allies;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.util.ZigScheduler;
import com.ziggfreed.common.world.placed.PlacedBlockLedger;

/**
 * The building rules' {@code Guard}: a block a player placed that someone not on their side breaks (anyone outside
 * their party, PvP on or off, zc-core's {@link Allies} asked as if it were on) is put back from that player's bag after
 * the rule's {@code DelaySeconds}, once each {@code CooldownSeconds} per player. Read on the native break event (the
 * block still there, so its placer and kind are known); the putting back is the placer's own placement through
 * {@link BagPlacements} (the world's building rule, a claim mod's refusal and the native event all asked as for any
 * block they lay), and only while they are online in that world and the cell is free again.
 */
public final class BuildGuardSystem extends EntityEventSystem<EntityStore, BreakBlockEvent> {

    /** When each player's guard may next put a block back, wall-clock millis. */
    private static final Map<UUID, Long> NEXT = new ConcurrentHashMap<>();

    public BuildGuardSystem() {
        super(BreakBlockEvent.class);
    }

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return Player.getComponentType();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull BreakBlockEvent event) {
        try {
            if (event.isCancelled() || BuildRuleConfig.getInstance().ordered().isEmpty()) {
                return;
            }
            Ref<EntityStore> breakerRef = archetypeChunk.getReferenceTo(index);
            PlayerRef breaker = store.getComponent(breakerRef, PlayerRef.getComponentType());
            Vector3i pos = event.getTargetBlock();
            BlockType type = event.getBlockType();
            World world = store.getExternalData().getWorld();
            if (breaker == null || pos == null || type == null || world == null) {
                return;
            }
            UUID worldId = world.getWorldConfig().getUuid();
            UUID placer = PlacedBlockLedger.getInstance().placedBy(worldId, pos.x, pos.y, pos.z);
            if (placer == null || placer.equals(breaker.getUuid()) || Allies.areAllies(placer, breaker.getUuid(), true)) {
                return;
            }
            long now = System.currentTimeMillis();
            Long next = NEXT.get(placer);
            if (next != null && now < next) {
                return;
            }
            PlayerRef owner = Universe.get().getPlayer(placer);
            Ref<EntityStore> ownerRef = owner == null ? null : owner.getReference();
            if (ownerRef == null || !ownerRef.isValid() || !worldId.equals(owner.getWorldUuid())) {
                return;
            }
            String itemId = type.getItem() == null ? type.getId() : type.getItem().getId();
            FactorContext context = BuildRules.context(store, ownerRef, null, itemId);
            List<BuildRuleAsset> rules = BuildRules.holding(context);
            if (!BuildRules.has(rules, BuildRuleAsset::guard, BuildRuleAsset.Guard::blocks, true, itemId)) {
                return;
            }
            double delay = BuildRules.number(BuildRules.leaf(rules, BuildRuleAsset::guard,
                    BuildRuleAsset.Guard::delaySeconds, BuildRuleAsset.Guard::blocks, true, itemId), context, 5.0);
            double cooldown = BuildRules.number(BuildRules.leaf(rules, BuildRuleAsset::guard,
                    BuildRuleAsset.Guard::cooldownSeconds, BuildRuleAsset.Guard::blocks, true, itemId), context, 60.0);
            NEXT.put(placer, now + (long) Math.max(0.0, cooldown * 1000.0));
            Vector3i cell = new Vector3i(pos);
            ZigScheduler.schedule(() -> world.execute(() -> putBack(world, placer, cell, itemId)),
                    (long) Math.max(0.0, delay * 1000.0), TimeUnit.MILLISECONDS);
        } catch (Throwable t) {
            SafeLog.fine("[build] a guarded block's break could not be read: " + t.getMessage());
        }
    }

    /** Put the block back for its placer, if they are still here and the cell is free. World thread. */
    private static void putBack(@Nonnull World world, @Nonnull UUID placer, @Nonnull Vector3i cell,
            @Nonnull String itemId) {
        try {
            PlayerRef owner = Universe.get().getPlayer(placer);
            Ref<EntityStore> ownerRef = owner == null ? null : owner.getReference();
            if (ownerRef == null || !ownerRef.isValid()
                    || !world.getWorldConfig().getUuid().equals(owner.getWorldUuid())) {
                return;
            }
            BagPlacements.place(world, ownerRef, world.getEntityStore().getStore(), cell.x, cell.y, cell.z, itemId,
                    BagPlacements.Context.PLAIN);
        } catch (Throwable t) {
            SafeLog.fine("[build] a guarded block could not be put back: " + t.getMessage());
        }
    }

    /** A player left the server: their guard's wait goes. */
    public static void onDisconnect(@Nonnull PlayerDisconnectEvent event) {
        try {
            PlayerRef player = event.getPlayerRef();
            if (player != null) {
                NEXT.remove(player.getUuid());
            }
        } catch (Throwable t) {
            SafeLog.fine("[build] a departing player's guard wait could not be forgotten: " + t.getMessage());
        }
    }
}
