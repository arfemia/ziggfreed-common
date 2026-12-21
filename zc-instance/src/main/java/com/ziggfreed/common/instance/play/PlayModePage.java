package com.ziggfreed.common.instance.play;

import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import com.ziggfreed.common.instance.preset.QueueModeEntry;
import com.ziggfreed.common.instance.preset.QueueModeId;
import com.ziggfreed.common.instance.preset.QueueModeSet;
import com.ziggfreed.common.lobby.LobbyConfig;
import com.ziggfreed.common.lobby.LobbyService;
import com.ziggfreed.common.lobby.MatchmakingQueue;
import com.ziggfreed.common.lobby.QueueKey;
import com.ziggfreed.common.lobby.QueueListener;
import com.ziggfreed.common.lobby.QueueSnapshot;
import com.ziggfreed.common.lobby.QueueState;
import com.ziggfreed.common.ui.ZigRichButton;
import com.ziggfreed.common.ui.icon.IconRenderer;
import com.ziggfreed.common.ui.kit.Hero;
import com.ziggfreed.common.ui.kit.HeroPainter;
import com.ziggfreed.common.ui.kit.ZigTokens;
import com.ziggfreed.common.ui.name.PlayerDisplayNames;
import com.ziggfreed.common.ui.toast.ToastKind;
import com.ziggfreed.common.ui.toast.ToastSpec;
import com.ziggfreed.common.ui.toast.ToastablePage;

/**
 * The generic, mod-agnostic "Play" screen: ONE page that morphs between two states off
 * the player's live-queue status.
 * <ul>
 *   <li><b>Chooser</b> (not queued): a chosen-difficulty header + the asset-driven mode
 *       cards (Public / Party / Solo, each an item-glyph icon + label + sublabel). Picking
 *       a card routes through the consumer's {@link PlayModeHandler} - Public queues + the
 *       page reopens to the roster, Party opens the party manager, Solo launches now.</li>
 *   <li><b>Roster / ready</b> (queued): the live roster, an {@code X/Y} count, the queue
 *       state (waiting / launching in N), and a Leave button. The launch countdown <b>ticks
 *       down live</b> - a registered {@link QueueListener} pushes the new status via {@code
 *       sendUpdate} on every {@code onChange} (fired each second during the countdown), with
 *       no page reopen and no polling. Close keeps the queue reservation; Leave de-queues.</li>
 * </ul>
 *
 * <p>Consumer policy (the {@link LobbyService}, the resolved
 * {@link QueueModeSet}, the chrome {@link PlayScreenMessages}, the {@link PlayModeHandler})
 * is supplied through {@link PlayModePageDeps}; the page imports no mod types. Usernames
 * resolve live at render time. Every {@code handleDataEvent} exit path sends a response.
 * Supersedes the older single-purpose {@code QueuePage}.
 */
public class PlayModePage extends ToastablePage<PlayEventData> {

    private static final String PAGE_TEMPLATE = "Pages/ZigPlayPage.ui";
    private static final String CARD_TEMPLATE = "Pages/ZigPlayModeCard.ui";
    private static final String ROW_TEMPLATE = "Pages/ZigQueueRosterRow.ui";
    private static final int MAX_ROWS = 32;

    private final PlayModePageDeps deps;
    /** The difficulty chosen upstream (for the chooser state); null when opened straight into a live queue. */
    @Nullable
    private final String presetId;

    /** Live-countdown listener wiring (world-thread mutated only; the callback reads {@code isDismissed()}). */
    @Nullable
    private QueueListener listener;
    @Nullable
    private MatchmakingQueue listenedQueue;

    /** One-shot: the "you're queued" toast fires only on the first roster render, not on a live tick. */
    private boolean queuedToastPrimed = false;

    /** True while the live document is the chooser (the last build painted it), the state that repaints in place. */
    private boolean choosing = false;

    /** True while the chooser shows its Claim Rewards button, which its build bound. */
    private boolean claimShown = false;

    public PlayModePage(@Nonnull PlayerRef playerRef, @Nonnull PlayModePageDeps deps, @Nullable String presetId) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, PlayEventData.CODEC);
        this.deps = deps;
        this.presetId = presetId;
    }

    @Override
    protected void buildPage(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd,
                      @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        PlayScreenMessages t = deps.text();
        cmd.append(PAGE_TEMPLATE);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#CloseButton", EventData.of("Action", "close"));
        // Labels take TextSpans (the viewer's locale, params filled), and so does every button's #Label:
        // each button is a ZigRichButton. The title and the difficulty line are the band frame's hero.

        MatchmakingQueue queue = deps.lobby().currentQueueOf(playerRef.getUuid());
        choosing = queue == null;
        claimShown = false;
        if (queue == null) {
            detachListener(); // not queued -> no live updates
            buildChooser(cmd, events, t);
        } else {
            attachListener(queue); // queued -> live countdown
            buildRoster(cmd, events, t, queue);
        }
        renderToastInto(cmd); // LAST: the toast overlay draws on top of the page content.
    }

    /**
     * The frame's hero: the screen's title in the gold display title, and the difficulty line under it as the copper
     * tagline. The difficulty carries the preset NAME as a nested Message param, which the hero's painter puts on
     * TextSpans, the one sink that resolves it client-side (.Text leaves the {0} literal).
     */
    private void paintHero(@Nonnull UICommandBuilder cmd, @Nonnull PlayScreenMessages t, @Nullable String preset) {
        HeroPainter.paint(cmd, new Hero(null, t.title(), t.difficulty(deps.presetName().apply(preset)), null));
    }

    // ==================== chooser state ====================

    private void buildChooser(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                              @Nonnull PlayScreenMessages t) {
        cmd.set("#ModeCards.Visible", true);
        cmd.set("#RosterArea.Visible", false);
        paintHero(cmd, t, presetId);

        QueueModeSet modes = deps.modes().apply(presetId);
        List<QueueModeEntry> ordered = modes.enabledOrdered();
        for (int i = 0; i < ordered.size(); i++) {
            QueueModeEntry e = ordered.get(i);
            cmd.append("#ModeCards", CARD_TEMPLATE);
            String sel = "#ModeCards[" + i + "]";
            // The glyph is authored in the consumer's /Server/ asset (never baked here), drawn as the item's own
            // picture in the kit's plain picture slot (no item tooltip, so the card keeps its click); a blank id (the
            // neutral fallback) draws no glyph rather than a broken icon.
            String icon = e.iconItemId();
            boolean drawn = icon != null && !icon.isBlank()
                    && IconRenderer.applyPlainIcon(cmd, sel + " #CardIcon", icon, null);
            cmd.set(sel + " #CardIcon.Visible", drawn);
            ZigRichButton.text(cmd, sel + " #CardBtn", labelFor(e, t));
            cmd.set(sel + " #CardSub.TextSpans", t.modeDesc(e.mode()));
            events.addEventBinding(CustomUIEventBindingType.Activating, sel + " #CardBtn",
                    EventData.of("Action", "pick").append("Mode", e.mode().wire()), false);
        }

        // Optional "Claim Rewards" button for spoils missed earlier (closed the results screen / full
        // inventory). Shown only when the consumer's hook reports pending rewards for this player.
        PlayRewardClaim claim = deps.claim();
        if (claim != null && claim.hasPending(playerRef.getUuid())) {
            claimShown = true;
            cmd.set("#ClaimBtn.Visible", true);
            ZigRichButton.text(cmd, "#ClaimBtn", t.claimButton());
            events.addEventBinding(CustomUIEventBindingType.Activating, "#ClaimBtn", EventData.of("Action", "claim"));
        }
    }

    /**
     * The chooser answers a click in place: its Claim Rewards button hides once nothing is pending, the one thing on it
     * a click changes, under the toast the base carries. The roster, or a chooser the player has since queued from,
     * reopens: the page then morphs to the other state, whose build attaches or drops the live countdown. The button
     * only ever hides here, since only a build binds it.
     */
    @Override
    protected boolean repaintInPlace(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                                     @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        if (!choosing || deps.lobby().currentQueueOf(playerRef.getUuid()) != null) {
            return false;
        }
        PlayRewardClaim claim = deps.claim();
        boolean pending = claimShown && claim != null && claim.hasPending(playerRef.getUuid());
        cmd.set("#ClaimBtn.Visible", pending);
        claimShown = pending;
        return true;
    }

    /** The card label: an authored {@code LabelKey} override (resolved via deps) wins over the default. */
    @Nonnull
    private Message labelFor(@Nonnull QueueModeEntry e, @Nonnull PlayScreenMessages t) {
        String key = e.labelKey();
        if (key != null && !key.isBlank()) {
            return deps.key().apply(key);
        }
        return t.modeLabel(e.mode());
    }

    // ==================== roster / ready state ====================

    private void buildRoster(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                             @Nonnull PlayScreenMessages t, @Nonnull MatchmakingQueue queue) {
        cmd.set("#ModeCards.Visible", false);
        cmd.set("#RosterArea.Visible", true);

        QueueSnapshot snap = queue.snapshot();
        LobbyConfig cfg = snap.config();
        // TextSpans (not .Text) on all three Labels and the hero: the nested preset-name Message param, and the
        // count, countdown and wait numbers, resolve only on TextSpans (a .Text prints "{0}").
        paintHero(cmd, t, snap.key().presetId());
        cmd.set("#PlayerCount.TextSpans", t.playerCount(snap.size(), cfg.maxParty()));
        cmd.set("#Status.TextSpans", statusFor(t, snap));
        cmd.set("#WaitEstimate.TextSpans", t.waitEstimate(cfg.fillTimeoutSeconds() + cfg.countdownSeconds()));

        List<UUID> members = snap.members();
        for (int i = 0; i < members.size() && i < MAX_ROWS; i++) {
            cmd.append("#RosterList", ROW_TEMPLATE);
            String sel = "#RosterList[" + i + "]";
            // The library's display name (a Message, perhaps a title around the name), on TextSpans.
            cmd.set(sel + " #RowName.TextSpans", PlayerDisplayNames.displayName(members.get(i), null));
            if (i == 0) {
                cmd.set(sel + " #RowName.Style.TextColor", ZigTokens.MARK_LIT); // the initiator, in the kit's gold
            }
        }

        cmd.set("#LeaveBtn.Visible", true);
        ZigRichButton.text(cmd, "#LeaveBtn", t.leaveButton());
        events.addEventBinding(CustomUIEventBindingType.Activating, "#LeaveBtn", EventData.of("Action", "leave"));

        if (!queuedToastPrimed) {
            queuedToastPrimed = true;
            primeToast(ToastSpec.of(ToastKind.INFO, t.toastQueued(snap.size(), cfg.maxParty())));
        }
    }

    @Nonnull
    private static Message statusFor(@Nonnull PlayScreenMessages t, @Nonnull QueueSnapshot snap) {
        QueueState state = snap.state();
        if (state == QueueState.COUNTDOWN) {
            return t.statusCountdown(snap.countdownRemaining());
        }
        if (state == QueueState.LAUNCHING) {
            return t.statusLaunching();
        }
        return t.statusWaiting();
    }

    // ==================== live countdown (queue listener -> sendUpdate) ====================

    // attach/detach are synchronized because onLaunch detaches off the queue's daemon thread
    // while build/handleDataEvent/onDismiss attach/detach on the world thread.
    private synchronized void attachListener(@Nonnull MatchmakingQueue queue) {
        if (listener != null && listenedQueue == queue) {
            return; // already live on this queue
        }
        detachListener();
        QueueListener l = new QueueListener() {
            @Override
            public void onChange(@Nonnull QueueSnapshot snapshot) {
                pushLive(snapshot);
            }

            @Override
            public void onLaunch(@Nonnull QueueKey key, @Nonnull UUID initiator, @Nonnull List<UUID> party) {
                pushLaunching();
                // The queue is now CLOSED + evicted from the LobbyService; stop listening so the
                // page does not retain the dead queue (the round teleport then dismisses the page).
                detachListener();
            }
        };
        queue.addListener(l);
        this.listener = l;
        this.listenedQueue = queue;
    }

    private synchronized void detachListener() {
        if (listener != null && listenedQueue != null) {
            try {
                listenedQueue.removeListener(listener);
            } catch (Throwable ignored) {
            }
        }
        listener = null;
        listenedQueue = null;
    }

    /**
     * Push the live status + count to the open roster on a queue change (fires each second
     * during the countdown). Updates only the always-present template scalars (never the
     * dynamically-appended roster rows), so it cannot hit a not-yet-rendered selector; and
     * it is skipped once this page instance is dismissed (an unguarded stale push crashes
     * the client - the same hazard the toast surface guards).
     */
    private void pushLive(@Nonnull QueueSnapshot snap) {
        if (isDismissed()) {
            return;
        }
        try {
            PlayScreenMessages t = deps.text();
            LobbyConfig cfg = snap.config();
            UICommandBuilder cmd = new UICommandBuilder();
            cmd.set("#PlayerCount.TextSpans", t.playerCount(snap.size(), cfg.maxParty()));
            cmd.set("#Status.TextSpans", statusFor(t, snap));
            pushStatus(cmd);
        } catch (Throwable ignored) {
            // a malformed push must never corrupt the queue's listener fan-out
        }
    }

    private void pushLaunching() {
        if (isDismissed()) {
            return;
        }
        try {
            UICommandBuilder cmd = new UICommandBuilder();
            cmd.set("#Status.TextSpans", deps.text().statusLaunching());
            pushStatus(cmd);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Push {@code cmd} to THIS open page, re-checking dismissal ON THE WORLD THREAD (where
     * {@code onDismiss} runs) immediately before the update. The base {@code sendUpdate}'s
     * dismissed guard is read off the queue's daemon thread - one hop too early: the engine's
     * own {@code sendUpdate} defers to {@code world.execute} and there re-checks only
     * {@code ref.isValid()}, so a dismiss landing in that gap would deliver a stale update to
     * whatever page replaced this one and crash the client (selector-not-found). Replicating
     * the engine push here lets the volatile {@code dismissed} re-check run inside the hop, so
     * a page that navigated away in the meantime is reliably skipped. Only ever updates the
     * always-present template scalars (never the dynamically-appended roster rows).
     */
    private void pushStatus(@Nonnull UICommandBuilder cmd) {
        Ref<EntityStore> ref = playerRef.getReference();
        if (ref == null) {
            return;
        }
        Store<EntityStore> store = ref.getStore();
        World world;
        try {
            world = store.getExternalData().getWorld();
        } catch (Throwable t) {
            return;
        }
        if (world == null) {
            return;
        }
        world.execute(() -> {
            if (isDismissed() || !ref.isValid()) {
                return;
            }
            try {
                Player p = store.getComponent(ref, Player.getComponentType());
                if (p == null) {
                    return;
                }
                writeInPlace(p, CustomPageLifetime.CanDismissOrCloseThroughInteraction, cmd);
            } catch (Throwable ignored) {
            }
        });
    }

    // ==================== events ====================

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                                @Nonnull PlayEventData data) {
        Player player = (Player) store.getComponent(ref, Player.getComponentType());
        if (player == null) {
            // Nobody to answer for: still answer, so the client never waits on its click.
            sendUpdate(new UICommandBuilder(), new UIEventBuilder(), false);
            return;
        }
        String action = data.action == null ? "" : data.action;
        if ("claim".equals(action)) {
            PlayRewardClaim claim = deps.claim();
            if (claim != null) {
                claim.claim(ref, store);
                primeToast(ToastSpec.of(ToastKind.REWARD, deps.text().toastClaimed()));
            }
            // Repaint the chooser: the claim button hides itself once nothing remains pending, and the repaint
            // carries the primed toast.
            refresh(ref, store);
            return;
        }
        if ("pick".equals(action)) {
            handlePick(ref, store, player, QueueModeId.fromString(data.mode));
            return;
        }
        if ("leave".equals(action)) {
            deps.lobby().leave(playerRef.getUuid());
        }
        // "leave" + "close" + any unknown action: close the screen (leave already de-queued;
        // close keeps the queue reservation). Detach the live listener so no stale push fires.
        detachListener();
        player.getPageManager().setPage(ref, store, Page.None);
    }

    private void handlePick(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                            @Nonnull Player player, @Nullable QueueModeId mode) {
        if (mode == null) {
            refresh(ref, store); // unknown -> repaint
            return;
        }
        PlayModeHandler handler = deps.handler();
        switch (mode) {
            case PUBLIC -> {
                handler.queuePublic(ref, store, presetId);
                if (deps.lobby().currentQueueOf(playerRef.getUuid()) == null) {
                    // Not queued after all: the chooser stays, repainted in place (handler owns no page).
                    refresh(ref, store);
                } else {
                    // REOPEN-OK: queued, the page morphs from the chooser to the live roster, another view.
                    player.getPageManager().openCustomPage(ref, store, this);
                }
            }
            case PARTY -> {
                handler.openParty(ref, store, presetId);
                // The handler owns the next page (the party manager).
            }
            case SOLO -> {
                detachListener();
                handler.launchSolo(ref, store, presetId);
                // The round launches immediately; close the screen (the round teleport follows).
                player.getPageManager().setPage(ref, store, Page.None);
            }
        }
    }

    @Override
    public void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        super.onDismiss(ref, store); // sets the dismissed guard
        detachListener();
    }
}
