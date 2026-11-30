package com.ziggfreed.common.world.pocket;

import java.awt.Color;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerDisconnectEvent;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.SimpleItemContainer;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.NotificationUtil;
import com.ziggfreed.common.i18n.NativeNames;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.ui.kit.ActionLook;
import com.ziggfreed.common.ui.kit.ActionSlot;
import com.ziggfreed.common.ui.kit.DetailAction;
import com.ziggfreed.common.ui.kit.DetailBlock;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.DetailView;
import com.ziggfreed.common.ui.kit.LedgerContext;
import com.ziggfreed.common.ui.kit.LedgerRow;
import com.ziggfreed.common.ui.kit.LedgerSection;
import com.ziggfreed.common.ui.kit.LedgerSource;
import com.ziggfreed.common.ui.kit.Mark;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.Pill;
import com.ziggfreed.common.ui.kit.Tick;
import com.ziggfreed.common.ui.kit.Tone;
import com.ziggfreed.common.util.SafeLog;

/**
 * How a pocket's items come back to a player who can no longer use it (they undid the talent or the pick its {@code
 * Requires} names, prestiged it away, or the pocket was switched off or left the server's packs): on the Claims tab
 * ({@code LedgerContributions.CLAIMS}), one row per such pocket that holds something, whose page lists what it holds
 * and opens it for taking out ({@link PocketDestinations}, {@link Pockets.Opened#TAKE_ONLY}). Nothing is moved for
 * the player and nothing is lost: what they do not take stays in the pocket, under its id, until they take it or can
 * use the pocket again. A player who has such a pocket is told once a session, when they enter a world.
 */
public final class PocketClaims implements LedgerSource {

    /** The one instance the library contributes. */
    public static final PocketClaims INSTANCE = new PocketClaims();

    /** This source's id on the Claims surface. */
    public static final String ID = "ziggfreedcommon:pockets";

    /** Where the pockets sit among the tab's other sources: after the Claims and the picks waiting. */
    public static final int ORDER = 110;

    /** The section's id. */
    public static final String SECTION = "pockets";

    /** How many of a pocket's stacks its page lists before saying how many more it holds. */
    static final int PAGE_LIMIT = 12;

    /** The players told this session that a pocket waits, so a world hop does not say it again. */
    private static final Set<UUID> TOLD = ConcurrentHashMap.newKeySet();

    private PocketClaims() {
    }

    @Nonnull
    @Override
    public String id() {
        return ID;
    }

    @Override
    public int order() {
        return ORDER;
    }

    /** The pockets of the player at {@code ref} that hold something they can no longer use, sorted by id. */
    @Nonnull
    static List<String> waiting(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        PocketsComponent record = PocketsComponent.of(store, ref);
        if (record == null) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String id : record.heldIds()) {
            if (!Pockets.mayUse(store, ref, PocketConfig.getInstance().get(id))) {
                out.add(id);
            }
        }
        return out;
    }

    @Nonnull
    @Override
    public List<LedgerSection> sections(@Nonnull LedgerContext ctx) {
        PocketsComponent record = PocketsComponent.of(ctx.store(), ctx.ref());
        if (record == null) {
            return List.of();
        }
        List<LedgerRow> rows = new ArrayList<>();
        for (String id : waiting(ctx.store(), ctx.ref())) {
            PocketAsset pocket = PocketConfig.getInstance().get(id);
            rows.add(new LedgerRow(id, PocketText.name(pocket), PocketText.line("claims.row.meta", record.stacks(id)),
                    Picture.item(PocketText.icon(pocket)), Tone.COLLECT, null, null, null, Mark.NONE, false));
        }
        return rows.isEmpty() ? List.of()
                : List.of(new LedgerSection(SECTION, PocketText.line("claims.section"), rows, true));
    }

    @Nullable
    @Override
    public DetailView page(@Nonnull String rowId, @Nonnull LedgerContext ctx) {
        PocketsComponent record = PocketsComponent.of(ctx.store(), ctx.ref());
        SimpleItemContainer held = record == null ? null : record.get(rowId);
        if (held == null || held.isEmpty() || !waiting(ctx.store(), ctx.ref()).contains(rowId)) {
            return null;
        }
        PocketAsset pocket = PocketConfig.getInstance().get(rowId);
        List<DetailLine> lines = new ArrayList<>();
        int stacks = 0;
        for (short slot = 0; slot < held.getCapacity(); slot++) {
            ItemStack stack = held.getItemStack(slot);
            if (ItemStack.isEmpty(stack)) {
                continue;
            }
            stacks++;
            if (lines.size() < PAGE_LIMIT) {
                lines.add(new DetailLine(Picture.item(stack.getItemId()), NativeNames.itemNameMsg(stack.getItemId()),
                        PocketText.line("claims.line.count", stack.getQuantity()), (Pill) null, Tick.NONE, null,
                        false));
            }
        }
        int more = stacks - lines.size();
        List<DetailBlock> blocks = List.of(new DetailBlock("held", PocketText.line("claims.block.held"), null, lines));
        List<DetailAction> actions = List.of(new DetailAction(ActionSlot.PRIMARY, PocketText.line("claims.open"),
                ActionLook.COLLECT, "open", PocketDestinations.of(rowId), true, null));
        return new DetailView(Picture.item(PocketText.icon(pocket)), PocketText.name(pocket),
                PocketText.line("claims.row.meta", stacks), null, List.of(), null, null, null,
                PocketText.line("claims.page.lead"), blocks, actions,
                more > 0 ? PocketText.line("claims.page.more", more) : null);
    }

    // ==================== The once-a-session word ====================

    /** A player ready in a world: told once a session when a pocket of theirs waits on the Claims tab. */
    public static void onPlayerReady(@Nonnull PlayerReadyEvent event) {
        try {
            Player player = event.getPlayer();
            Ref<EntityStore> ref = event.getPlayerRef();
            World world = player == null ? null : player.getWorld();
            if (world == null || ref == null) {
                return;
            }
            world.execute(() -> tellWaiting(ref));
        } catch (Throwable t) {
            SafeLog.fine("[pocket] the pocket notice could not be queued: " + t.getMessage());
        }
    }

    /** A player leaving: their next session is told again. */
    public static void onPlayerDisconnect(@Nonnull PlayerDisconnectEvent event) {
        PlayerRef playerRef = event.getPlayerRef();
        if (playerRef != null && playerRef.getUuid() != null) {
            TOLD.remove(playerRef.getUuid());
        }
    }

    /** On the player's world thread: name the first pocket that waits, unless none does or they heard this session. */
    private static void tellWaiting(@Nonnull Ref<EntityStore> ref) {
        try {
            if (!ref.isValid()) {
                return;
            }
            Store<EntityStore> store = ref.getStore();
            PlayerRef playerRef = PlayerAccess.playerRef(store, ref);
            if (playerRef == null || playerRef.getUuid() == null) {
                return;
            }
            List<String> waiting = waiting(store, ref);
            if (waiting.isEmpty() || !TOLD.add(playerRef.getUuid())) {
                return;
            }
            Message name = PocketText.name(PocketConfig.getInstance().get(waiting.get(0)));
            NotificationUtil.sendNotification(playerRef.getPacketHandler(),
                    PocketText.line("notice.waiting", name).color(new Color(0xffd27a)));
        } catch (Throwable t) {
            SafeLog.fine("[pocket] the pocket notice could not be shown: " + t.getMessage());
        }
    }
}
