package com.ziggfreed.common.repair;

import java.util.concurrent.ThreadLocalRandom;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.ItemUtils;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.CustomUIPage;
import com.hypixel.hytale.server.core.entity.entities.player.pages.itemrepair.ItemRepairPage;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemContext;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatsModule;
import com.hypixel.hytale.server.core.modules.interaction.suppliers.ItemRepairPageSupplier;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.inventory.InventoryGrant;
import com.ziggfreed.common.stats.StatIndexCache;
import com.ziggfreed.common.util.SafeLog;

/**
 * The repair kit's page with two stats over the game's own. The game's repair page (its list, its rules, its words) takes
 * a kit's {@code RepairPenalty} off a repaired piece's maximum durability, the penalty fixed by the kit; this page opens
 * the same list with the penalty times {@code (1 - RepairKeep / 100)}, the opener's {@code RepairKeep} stat read as the
 * page opens ({@link RepairMath#penaltyFor}). And a repair that used a kit up hands one back with the chance the opener's
 * {@code RepairSpare} stat names ({@link RepairMath#spared}), through the slot the kit came from.
 *
 * <p>It is registered over the game's own {@code ItemRepair} page id ({@link RepairBootstrap}), so every kit, the
 * game's four and any mod's, opens it with no item file copied; a server whose players hold neither stat sees the
 * game's page exactly. Every path a kit takes: the page takes one kit only once the engine has taken it (it removes the
 * kit from the slot first and repairs after, and puts the kit back itself if the piece moved), so a closed page, a
 * logout, a moved or split stack and a failed repair all leave the bag as it was and this class reads no kit gone; a
 * kit that did go is handed back to its own slot (the slot it left is empty, or the same stack one short, so there is
 * always room), else to the bag, else to the player's feet.
 */
public final class RepairKitPage extends ItemRepairPage {

    /** The game's page id a kit's {@code OpenCustomUI} names, which this page takes over. */
    public static final String PAGE_ID = "ItemRepair";

    /** The stat a repair's toll is cut by, in whole percent points. */
    public static final String KEEP_STAT = "RepairKeep";

    /** The stat that is the chance, in whole percent points, a kit a repair used is handed back. */
    public static final String SPARE_STAT = "RepairSpare";

    /** Lang key of the line said when a kit is spared, in {@code ziggfreedcommon.repair.lang}. */
    static final String SPARED_KEY = "ziggfreedcommon.repair.spared";

    @Nonnull private final ItemContext kit;

    public RepairKitPage(@Nonnull PlayerRef playerRef, @Nonnull ItemContainer pieces, double penalty,
            @Nonnull ItemContext kit) {
        super(playerRef, pieces, penalty, kit);
        this.kit = kit;
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull ChoicePageEventData data) {
        ItemContainer kits = kit.getContainer();
        short slot = kit.getSlot();
        ItemStack before = null;
        try {
            before = kits.getItemStack(slot);
        } catch (Throwable t) {
            SafeLog.warn("[repair] a kit could not be read before a repair: " + t.getMessage());
        }
        super.handleDataEvent(ref, store, data);
        try {
            if (before == null || before.isEmpty()) {
                return;
            }
            ItemStack after = kits.getItemStack(slot);
            int left = after == null || after.isEmpty() || !after.getItemId().equals(before.getItemId())
                    ? 0 : after.getQuantity();
            if (before.getQuantity() - left != 1) {
                return;
            }
            if (!RepairMath.spared(statOf(store, ref, SPARE_STAT), ThreadLocalRandom.current().nextDouble())) {
                return;
            }
            giveBack(ref, store, kits, slot, before.withQuantity(1));
            PlayerRef who = store.getComponent(ref, PlayerRef.getComponentType());
            if (who != null) {
                who.sendMessage(Message.translation(SPARED_KEY));
            }
        } catch (Throwable t) {
            SafeLog.warn("[repair] a repair's kit could not be looked at: " + t.getMessage());
        }
    }

    /** Puts {@code one} kit back where it was taken from, else in the bag, else at the player's feet. */
    private static void giveBack(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull ItemContainer kits, short slot, @Nonnull ItemStack one) {
        ItemStack there = kits.getItemStack(slot);
        if (there == null || there.isEmpty()) {
            if (kits.setItemStackForSlot(slot, one).succeeded()) {
                return;
            }
        } else if (there.isStackableWith(one) && there.getQuantity() < there.getItem().getMaxStack()) {
            if (kits.replaceItemStackInSlot(slot, there, there.withQuantity(there.getQuantity() + 1)).succeeded()) {
                return;
            }
        }
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player == null) {
            return;
        }
        InventoryGrant.grant(player, one, rest -> ItemUtils.dropItem(ref, rest, store));
    }

    /** The entity's current maximum of a stat, 0 when the stat is not loaded or the entity holds no stats. */
    static double statOf(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull String statId) {
        int index = StatIndexCache.resolveCurrent(statId);
        if (index == StatIndexCache.UNRESOLVED) {
            return 0.0;
        }
        EntityStatMap stats = accessor.getComponent(ref, EntityStatsModule.get().getEntityStatMapComponentType());
        EntityStatValue value = stats != null ? stats.get(index) : null;
        return value == null ? 0.0 : value.getMax();
    }

    /**
     * The page supplier a kit's {@code OpenCustomUI} reaches: the game's own supplier (so its {@code RepairPenalty} is
     * decoded by the game's own codec), opening this page with the penalty cut by its opener's keep. If this page cannot
     * be made (the game's page changed shape in an update, so this class no longer links), it says so once and opens
     * the game's own page unchanged, so a kit never stops working.
     */
    public static final class Supplier extends ItemRepairPageSupplier {

        private static volatile boolean fellBack;

        public static final BuilderCodec<Supplier> CODEC = BuilderCodec.builder(Supplier.class, Supplier::new,
                ItemRepairPageSupplier.CODEC).build();

        @Nullable
        @Override
        public CustomUIPage tryCreate(@Nonnull Ref<EntityStore> ref, @Nonnull ComponentAccessor<EntityStore> accessor,
                @Nonnull PlayerRef playerRef, @Nonnull InteractionContext context) {
            try {
                ItemContext held = context.createHeldItemContext();
                if (held == null) {
                    return null;
                }
                ItemContainer pieces = InventoryComponent.getCombined(accessor, ref, InventoryComponent.EVERYTHING);
                double penalty = RepairMath.penaltyFor(repairPenalty, statOf(accessor, ref, KEEP_STAT));
                return new RepairKitPage(playerRef, pieces, penalty, held);
            } catch (LinkageError e) {
                if (!fellBack) {
                    fellBack = true;
                    SafeLog.warn("[repair] the library's repair page no longer fits the game's, so repair kits open the "
                            + "game's own page and RepairKeep and RepairSpare do nothing: " + e);
                }
                return super.tryCreate(ref, accessor, playerRef, context);
            }
        }
    }
}
