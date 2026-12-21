package com.ziggfreed.common.ui.owner;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import com.ziggfreed.common.owner.OwnerAudience;
import com.ziggfreed.common.ui.ZigPage;
import com.ziggfreed.common.ui.menu.ZigMenu;
import com.ziggfreed.common.util.SafeLog;

/**
 * The owner menu's page ({@link OwnerMenu}): its sections and tiles as {@link OwnerMenuPaint} draws them, for the
 * owner audience only. Open it through {@link OwnerMenu#open}; a consumer keeping an admin page class of its own (one
 * its command already opens) extends this one, naming its section first, and so opens the same menu. A screen a tile
 * opens returns here through the one Back every page has ({@link ZigPage}), to the menu at the view it was left at.
 *
 * <p>Every event but Close asks the owner audience again before it acts ({@link OwnerPageGuard}, which closes the page
 * on a refusal), and every exit answers the client: Close closes, a tile that opened a screen has answered, a tile that
 * acted repaints the menu in place with its status line (the sections list keeping its scroll, {@link ZigPage#refresh}),
 * and anything else (no player, a stale index, a screen that would not open) gets an update.
 *
 * <p>Its Help button (shown while a tile the owner sees carries a help topic) draws the menu again with only those tiles,
 * a press opening the tile's topics ({@link OwnerHelpPage}) rather than its screen; the button then leads back out.
 * Into or out of the Help is a change of view, so it reopens the menu at its top.
 *
 * <p><b>A subclass</b> (a consumer's admin page class) only names its section first through the constructor: the build,
 * the event handling and the in-place repaint are this class's, final, so the subclass answers every press the way the
 * menu does and adds no answer path of its own.
 */
public class OwnerMenuPage extends ZigPage<OwnerMenuPage.Press> {

    /** What a press round-trips: which of the page's buttons, and which drawn tile. */
    public static final class Press {

        String action;
        String tile;

        public static final BuilderCodec<Press> CODEC = BuilderCodec.builder(Press.class, Press::new)
                .append(new KeyedCodec<>(OwnerMenuPaint.ACTION, Codec.STRING),
                        (press, value, info) -> press.action = value, (press, info) -> press.action)
                .add()
                .append(new KeyedCodec<>(OwnerMenuPaint.TILE, Codec.STRING),
                        (press, value, info) -> press.tile = value, (press, info) -> press.tile)
                .add()
                .build();
    }

    @Nullable private final String first;
    @Nonnull private List<OwnerTile> drawn = List.of();
    @Nullable private Message status;
    private boolean statusError;
    /** Is the menu showing its Help (only the tiles that carry a topic, each opening its topics)? */
    private boolean help;

    /**
     * The menu for {@code playerRef}, with {@code first}'s section at the front (null for the usual order).
     */
    public OwnerMenuPage(@Nonnull PlayerRef playerRef, @Nullable String first) {
        this(playerRef, first, false);
    }

    /** {@link #OwnerMenuPage(PlayerRef, String)} showing its Help when {@code help} is true. */
    public OwnerMenuPage(@Nonnull PlayerRef playerRef, @Nullable String first, boolean help) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, Press.CODEC);
        this.first = first;
        this.help = help;
    }

    @Override
    protected final void buildPage(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd,
            @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        // The menu theme's paint, the way every framed page of the family takes it (a consumer's theme, else the palette).
        ZigMenu.appendThemed(cmd, OwnerMenuPaint.PAGE_TEMPLATE);
        OwnerMenuPaint.bind(events);
        drawn = List.of();
        try {
            Player player = store.getComponent(ref, Player.getComponentType());
            if (player == null || !OwnerAudience.mayAdminister(store, ref, player)) {
                OwnerMenuPaint.refused(cmd);
                return;
            }
            drawn = paintMenu(cmd, events, ref, store, player);
        } catch (Throwable t) {
            SafeLog.warn("[owner] the owner menu could not paint everything", t);
        }
    }

    /**
     * After a tile acted: the hero, the Help button, the status line and every section again, in place. The sections
     * list is the scroll group itself, so it is cleared and its tiles appended anew (each bound in this same update),
     * keeping its scroll; the page's own buttons stay bound from the build. A viewer the menu would refuse reopens it.
     */
    @Override
    protected final boolean repaintInPlace(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player == null || !OwnerAudience.mayAdminister(store, ref, player)) {
            return false;
        }
        OwnerMenuPaint.clearForRepaint(cmd);
        drawn = paintMenu(cmd, events, ref, store, player);
        return true;
    }

    /** The menu for {@code player}, who may see it, as it stands now; every tile drawn, by index. */
    @Nonnull
    private List<OwnerTile> paintMenu(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Player player) {
        OwnerViewer viewer = new OwnerViewer(store, ref, player, this.playerRef);
        OwnerMenuPaint.HelpButton button = help ? OwnerMenuPaint.HelpButton.SHOWING
                : OwnerMenu.offersHelp(viewer) ? OwnerMenuPaint.HelpButton.OFFERED
                : OwnerMenuPaint.HelpButton.HIDDEN;
        return OwnerMenuPaint.paint(cmd, events, OwnerMenu.plan(viewer, first, help), status, statusError, button);
    }

    @Override
    public final void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull Press press) {
        Player player = ref.isValid() ? store.getComponent(ref, Player.getComponentType()) : null;
        if (player == null || !route(ref, store, player, press)) {
            answer();
        }
    }

    /** Closes, opens, reopens, repaints or updates for one press; false when it sent nothing. */
    private boolean route(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, @Nonnull Player player,
            @Nonnull Press press) {
        if (OwnerMenuPaint.CLOSE.equals(press.action)) {
            player.getPageManager().setPage(ref, store, Page.None);
            return true;
        }
        if (!OwnerPageGuard.stillAllowed(store, ref, player, this.playerRef, OwnerAudience::mayAdminister)) {
            return true;
        }
        if (OwnerMenuPaint.HELP.equals(press.action)) {
            // Into the Help or back out of it: the same menu drawn again.
            help = !help;
            status = null;
            statusError = false;
            // REOPEN-OK: into or out of the Help is a change of view (another set of tiles), so it starts at its top
            player.getPageManager().openCustomPage(ref, store, this);
            return true;
        }
        if (!OwnerMenuPaint.PRESS.equals(press.action)) {
            return false;
        }
        OwnerTile tile = tileAt(press.tile);
        OwnerViewer viewer = new OwnerViewer(store, ref, player, this.playerRef);
        if (tile == null || !tile.shownTo(viewer)) {
            return false;
        }
        if (help) {
            // In the Help a tile shows its topics, never its screen (the topics' own button opens that).
            if (OwnerMenu.topics(tile).isEmpty()) {
                return false;
            }
            player.getPageManager().openCustomPage(ref, store, new OwnerHelpPage(this.playerRef, tile.id()));
            return true;
        }
        status = null;
        statusError = false;
        OwnerTile.Press result = tile.press(viewer);
        if (result.opened()) {
            return true;
        }
        if (result.acted()) {
            status = result.status();
            statusError = result.error();
            refresh(ref, store);
            return true;
        }
        UICommandBuilder cmd = new UICommandBuilder();
        OwnerMenuPaint.status(cmd, OwnerText.line("menu.failed"), true);
        this.sendUpdate(cmd, new UIEventBuilder(), false);
        return true;
    }

    /** The tile drawn at the index a press names, or null for a stale or unreadable one. */
    @Nullable
    private OwnerTile tileAt(@Nullable String index) {
        if (index == null) {
            return null;
        }
        try {
            int i = Integer.parseInt(index.trim());
            return i >= 0 && i < drawn.size() ? drawn.get(i) : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** An empty update: the client always hears back. */
    private void answer() {
        this.sendUpdate(new UICommandBuilder(), new UIEventBuilder(), false);
    }
}
