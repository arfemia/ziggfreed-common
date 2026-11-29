package com.ziggfreed.common.world.building;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.modules.interaction.event.InteractionChainStartEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.BlockOps;
import com.ziggfreed.common.world.SectionBlockCursor;

/**
 * The building rules' {@code Air}: a player holding a block who presses place while looking at no block (the engine's
 * own place chain then puts nothing down, as it has no face to place against) gets the block against thin air at the
 * rule's {@code Reach} along their look, one every {@code EverySeconds}, laid from the bag through
 * {@link BagPlacements} (so the world's building rule, a claim mod and the native place event are asked as for any
 * block they place, and thrift and placement credit apply). An {@code Anchors} block within {@code AnchorReach} of the
 * spot lets it reach that far instead. Heard on the engine's own chain start (a Secondary chain with no target block
 * and a block in hand), never a second input listener.
 */
public final class AirPlaceSystem extends EntityEventSystem<EntityStore, InteractionChainStartEvent> {

    /** How high a player's eyes sit above their feet, in blocks. */
    static final double EYE_HEIGHT = 1.6;

    /** When each player may next place against air, wall-clock millis. */
    private static final Map<UUID, Long> NEXT = new ConcurrentHashMap<>();

    public AirPlaceSystem() {
        super(InteractionChainStartEvent.class);
    }

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return Player.getComponentType();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull InteractionChainStartEvent event) {
        try {
            if (event.isCancelled() || event.getType() != InteractionType.Secondary
                    || BuildRuleConfig.getInstance().ordered().isEmpty()) {
                return;
            }
            InteractionContext ctx = event.getContext();
            ItemStack held = ctx == null ? null : ctx.getHeldItem();
            if (ctx == null || ctx.getTargetBlock() != null || held == null || held.isEmpty()
                    || held.getBlockKey() == null) {
                return;
            }
            Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
            PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
            World world = store.getExternalData().getWorld();
            if (player == null || world == null) {
                return;
            }
            long now = System.currentTimeMillis();
            Long next = NEXT.get(player.getUuid());
            if (next != null && now < next) {
                return;
            }
            String itemId = held.getItemId();
            FactorContext context = BuildRules.context(store, ref, held, itemId);
            List<BuildRuleAsset> rules = BuildRules.holding(context);
            if (!BuildRules.has(rules, BuildRuleAsset::air, null, true, itemId)) {
                return;
            }
            double reach = BuildRules.number(BuildRules.leaf(rules, BuildRuleAsset::air, BuildRuleAsset.Air::reach,
                    null, true, itemId), context, 0.0);
            double every = BuildRules.number(BuildRules.leaf(rules, BuildRuleAsset::air,
                    BuildRuleAsset.Air::everySeconds, null, true, itemId), context, 2.0);
            String[] anchors = BuildRules.leaf(rules, BuildRuleAsset::air, BuildRuleAsset.Air::anchors, null, true,
                    itemId);
            double anchorReach = BuildRules.number(BuildRules.leaf(rules, BuildRuleAsset::air,
                    BuildRuleAsset.Air::anchorReach, null, true, itemId), context, 0.0);
            Vector3d feet = BuildPlaceSystem.position(store, ref);
            HeadRotation head = store.getComponent(ref, HeadRotation.getComponentType());
            Vector3d look = head == null ? null : head.getDirection();
            if (feet == null || look == null || reach <= 0.0) {
                return;
            }
            Vector3d eye = new Vector3d(feet.x, feet.y + EYE_HEIGHT, feet.z);
            Vector3i cell = cellAt(eye, look, reach);
            if (anchors != null && anchors.length > 0 && anchorReach > reach) {
                Vector3i far = cellAt(eye, look, anchorReach);
                if (anchorNear(world, far, (int) Math.ceil(anchorReach), anchors)) {
                    cell = far;
                }
            }
            if (cell == null || insidePlayer(feet, cell)) {
                return;
            }
            Vector3i spot = cell;
            UUID id = player.getUuid();
            world.execute(() -> {
                if (!ref.isValid()) {
                    return;
                }
                BagPlacements.Outcome outcome = BagPlacements.place(world, ref, world.getEntityStore().getStore(),
                        spot.x, spot.y, spot.z, itemId, BagPlacements.Context.PLAIN);
                if (outcome == BagPlacements.Outcome.PLACED) {
                    NEXT.put(id, System.currentTimeMillis() + (long) (Math.max(0.0, every) * 1000.0));
                }
            });
        } catch (Throwable t) {
            SafeLog.fine("[build] an air placement could not be read: " + t.getMessage());
        }
    }

    /** The cell {@code distance} blocks along {@code look} from {@code eye}. Pure. */
    @Nullable
    static Vector3i cellAt(@Nonnull Vector3d eye, @Nonnull Vector3d look, double distance) {
        double length = Math.sqrt(look.x * look.x + look.y * look.y + look.z * look.z);
        if (length < 1.0e-6) {
            return null;
        }
        double s = distance / length;
        return new Vector3i((int) Math.floor(eye.x + look.x * s), (int) Math.floor(eye.y + look.y * s),
                (int) Math.floor(eye.z + look.z * s));
    }

    /** Would a block at {@code cell} stand inside the player (their feet or head cell)? */
    static boolean insidePlayer(@Nonnull Vector3d feet, @Nonnull Vector3i cell) {
        int fx = (int) Math.floor(feet.x);
        int fy = (int) Math.floor(feet.y);
        int fz = (int) Math.floor(feet.z);
        return cell.x == fx && cell.z == fz && (cell.y == fy || cell.y == fy + 1);
    }

    /** Is a block matching {@code anchors} within {@code radius} of {@code cell}? World thread; never loads. */
    private static boolean anchorNear(@Nonnull World world, @Nonnull Vector3i cell, int radius,
            @Nonnull String[] anchors) {
        int r = Math.max(0, Math.min(8, radius));
        ChunkStore chunks = world.getChunkStore();
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        for (int x = -r; x <= r; x++) {
            for (int y = -r; y <= r; y++) {
                for (int z = -r; z <= r; z++) {
                    if (cursor.blockId(cell.x + x, cell.y + y, cell.z + z) == BlockType.EMPTY_ID) {
                        continue;
                    }
                    String item = BlockOps.blockItemIdAt(chunks, cell.x + x, cell.y + y, cell.z + z);
                    if (item != null && BuildRules.takes(anchors, BlockOps.baseItemIdOf(item), false)) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    /** A player left the server: their air placement wait goes. */
    public static void onDisconnect(@Nonnull PlayerDisconnectEvent event) {
        try {
            PlayerRef player = event.getPlayerRef();
            if (player != null) {
                NEXT.remove(player.getUuid());
            }
        } catch (Throwable t) {
            SafeLog.fine("[build] a departing player's air placement wait could not be forgotten: " + t.getMessage());
        }
    }
}
