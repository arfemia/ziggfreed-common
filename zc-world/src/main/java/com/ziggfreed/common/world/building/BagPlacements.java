package com.ziggfreed.common.world.building;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.BlockRotation;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.BlockPlaceUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.BlockAsk;
import com.ziggfreed.common.world.BuildPermission;
import com.ziggfreed.common.world.ChunkSections;
import com.ziggfreed.common.world.SectionBlockCursor;

/**
 * A block put down for a player from their own bag, through the engine's own place path as that player: the one way
 * every building rule ({@link BuildRuleAsset}) lays a block beyond the one the player placed.
 *
 * <p><b>Asked like the player's own placement.</b> {@link #place} asks {@link BuildPermission} (the world's building
 * rule, and the environment's for a non-creative placer), then calls {@code BlockPlaceUtils.placeBlock} with a stack of
 * the item taken from the player's hotbar (the held slot first), storage or backpack, so the native place event fires
 * (a claim mod's or a world rule's cancel refuses it), the engine takes the item from that slot in adventure mode, and
 * every placement listener hears it: the placed-block ledger records the player, thrift may spare the item, the place
 * moment pays placement credit. Only into air or a cell the engine replaces by placing (grass, a flower: dropped as the
 * engine drops it), so a laid block never breaks anything solid.
 *
 * <p><b>Listeners can tell it apart.</b> While a placement of this class runs, {@link #current()} answers its
 * {@link Context} (on this thread only): a building rule's own listener skips it, so a shaped or mirrored block never
 * starts another shape or mirror, and thrift reads its {@code thriftScale} (a mirrored block's doubled or spent
 * thrift); a placement asking for a {@code rotation} has it set on its own place event.
 *
 * <p><b>World-thread only, outside any system's tick</b> (the place event and the block writes): a caller inside a
 * system defers onto {@code world.execute}.
 */
public final class BagPlacements {

    /** Why a cell got no block, or that it did. */
    public enum Outcome {
        /** The block is down. */
        PLACED,
        /** The cell holds something the engine would not replace by placing. */
        NOT_FREE,
        /** The world or its environment there does not allow building ({@link BuildPermission}). */
        NOT_ALLOWED,
        /** Nothing in the bag places the block. */
        NONE_IN_BAG,
        /** The native place event was cancelled (a claim, a rule) or the engine refused the placement. */
        REFUSED,
        /** The cell's chunk section is not in memory. */
        UNLOADED,
        /** Something could not be read (no world, an unknown block, no player). */
        FAILED;

        /** Does a walk stop at this cell, so a claim mod speaks once: a refusal, never a cell merely taken? */
        public boolean stopsWalk() {
            return this == NOT_ALLOWED || this == REFUSED || this == NONE_IN_BAG || this == FAILED;
        }
    }

    /**
     * What one placement of this class asks of the listeners: the thrift scale on its item (1 as usual, 2 doubled,
     * 0 always used up) and the rotation its block takes (null for the engine's own).
     */
    public record Context(double thriftScale, @Nullable RotationTuple rotation) {

        /** A plain laid block: thrift as usual, the engine's rotation. */
        public static final Context PLAIN = new Context(1.0, null);
    }

    private static final ThreadLocal<Context> CURRENT = new ThreadLocal<>();

    private BagPlacements() {
    }

    /** The placement of this class running on this thread, or null when none is. */
    @Nullable
    public static Context current() {
        return CURRENT.get();
    }

    /** Is a placement of this class running on this thread? */
    public static boolean placing() {
        return CURRENT.get() != null;
    }

    /** Is the cell free for a laid block: air, or a block the engine replaces by placing? */
    public static boolean free(@Nonnull World world, int x, int y, int z) {
        int id = SectionBlockCursor.of(world).blockId(x, y, z);
        if (id == BlockType.EMPTY_ID) {
            return true;
        }
        BlockType type = BlockType.getAssetMap().getAsset(id);
        return type != null && type.getMaterial() == BlockMaterial.Empty;
    }

    /**
     * Put one {@code itemId} block at the cell for {@code player}, from their bag, through the engine's place path.
     * See the class javadoc. {@code entities} is the player's live entity store accessor.
     */
    @Nonnull
    public static Outcome place(@Nullable World world, @Nonnull Ref<EntityStore> player,
            @Nonnull ComponentAccessor<EntityStore> entities, int x, int y, int z, @Nonnull String itemId,
            @Nonnull Context context) {
        if (world == null || !player.isValid()) {
            return Outcome.FAILED;
        }
        try {
            ChunkStore chunks = world.getChunkStore();
            Ref<ChunkStore> section = ChunkSections.at(chunks, x, y, z);
            if (section == null || !section.isValid()) {
                return Outcome.UNLOADED;
            }
            if (!free(world, x, y, z)) {
                return Outcome.NOT_FREE;
            }
            // The family's one check's world half (BlockAsk; the Forgotten Temple's config forbids building): the
            // engine's own place event, fired below, is the claim question.
            if (BlockAsk.world(world, gameModeOf(entities, player), BlockAsk.Act.PLACE, null, x, y, z, true)
                    .refuses()) {
                return Outcome.NOT_ALLOWED;
            }
            Slot slot = find(entities, player, itemId);
            if (slot == null) {
                return Outcome.NONE_IN_BAG;
            }
            String blockKey = slot.stack().getBlockKey();
            int typeIndex = blockKey == null ? Integer.MIN_VALUE : BlockType.getAssetMap().getIndex(blockKey);
            if (typeIndex == Integer.MIN_VALUE) {
                return Outcome.FAILED;
            }
            Context previous = CURRENT.get();
            CURRENT.set(context);
            boolean placed;
            try {
                placed = BlockPlaceUtils.placeBlock(player, slot.stack(), null, slot.container(),
                        new Vector3i(0, 1, 0), new Vector3i(x, y, z), new BlockRotation(), slot.index(), true,
                        section, chunks.getStore(), entities, false, false, false);
            } finally {
                if (previous == null) {
                    CURRENT.remove();
                } else {
                    CURRENT.set(previous);
                }
            }
            if (!placed || SectionBlockCursor.of(world).blockId(x, y, z) != typeIndex) {
                return Outcome.REFUSED;
            }
            return Outcome.PLACED;
        } catch (Throwable t) {
            SafeLog.warn("[build] a block at (" + x + ", " + y + ", " + z + ") could not be laid from the bag: "
                    + t.getMessage());
            return Outcome.FAILED;
        }
    }

    /** How many of {@code itemId} the player carries in the containers a laid block is taken from. */
    public static int count(@Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Ref<EntityStore> player,
            @Nonnull String itemId) {
        int total = 0;
        for (ItemContainer container : containers(entities, player)) {
            short capacity = container.getCapacity();
            for (short i = 0; i < capacity; i++) {
                ItemStack stack = container.getItemStack(i);
                if (stack != null && !stack.isEmpty() && itemId.equalsIgnoreCase(stack.getItemId())) {
                    total += stack.getQuantity();
                }
            }
        }
        return total;
    }

    /** One slot holding the item. */
    private record Slot(@Nonnull ItemContainer container, byte index, @Nonnull ItemStack stack) {
    }

    /** The first slot holding {@code itemId}: the held hotbar slot, then the hotbar, the storage, the backpack. */
    @Nullable
    private static Slot find(@Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Ref<EntityStore> player,
            @Nonnull String itemId) {
        InventoryComponent.Hotbar hotbar = entities.getComponent(player, InventoryComponent.Hotbar.getComponentType());
        if (hotbar != null && hotbar.getInventory() != null) {
            byte active = hotbar.getActiveSlot();
            ItemStack held = active >= 0 ? hotbar.getInventory().getItemStack(active) : null;
            if (held != null && !held.isEmpty() && itemId.equalsIgnoreCase(held.getItemId())) {
                return new Slot(hotbar.getInventory(), active, held);
            }
        }
        for (ItemContainer container : containers(entities, player)) {
            short capacity = (short) Math.min(container.getCapacity(), Byte.MAX_VALUE);
            for (short i = 0; i < capacity; i++) {
                ItemStack stack = container.getItemStack(i);
                if (stack != null && !stack.isEmpty() && itemId.equalsIgnoreCase(stack.getItemId())) {
                    return new Slot(container, (byte) i, stack);
                }
            }
        }
        return null;
    }

    /** The hotbar, the storage and the backpack, in that order, the ones the player has. */
    @Nonnull
    private static List<ItemContainer> containers(@Nonnull ComponentAccessor<EntityStore> entities,
            @Nonnull Ref<EntityStore> player) {
        List<ItemContainer> out = new ArrayList<>(3);
        add(out, entities, player, InventoryComponent.Hotbar.getComponentType());
        add(out, entities, player, InventoryComponent.Storage.getComponentType());
        add(out, entities, player, InventoryComponent.Backpack.getComponentType());
        return out;
    }

    private static <C extends InventoryComponent> void add(@Nonnull List<ItemContainer> out,
            @Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Ref<EntityStore> player,
            @Nonnull ComponentType<EntityStore, C> type) {
        try {
            C component = entities.getComponent(player, type);
            ItemContainer container = component == null ? null : component.getInventory();
            if (container != null) {
                out.add(container);
            }
        } catch (Throwable t) {
            SafeLog.fine("[build] a player's container could not be read: " + t.getMessage());
        }
    }

    @Nullable
    static GameMode gameModeOf(@Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Ref<EntityStore> ref) {
        try {
            Player player = entities.getComponent(ref, Player.getComponentType());
            return player != null ? player.getGameMode() : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
