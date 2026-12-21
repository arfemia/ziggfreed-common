package com.ziggfreed.common.party.page;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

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
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import com.ziggfreed.common.party.AcceptResult;
import com.ziggfreed.common.party.InviteResult;
import com.ziggfreed.common.party.Party;
import com.ziggfreed.common.party.PartyInvite;
import com.ziggfreed.common.party.PartyService;
import com.ziggfreed.common.party.PartySnapshot;
import com.ziggfreed.common.party.board.PartyBoard;
import com.ziggfreed.common.ui.UiRetint;
import com.ziggfreed.common.ui.ZigRichButton;
import com.ziggfreed.common.ui.ZigSearchRow;
import com.ziggfreed.common.ui.kit.Hero;
import com.ziggfreed.common.ui.kit.HeroPainter;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.ViewTabPainter;
import com.ziggfreed.common.ui.kit.ZigStyles;
import com.ziggfreed.common.ui.kit.ZigTokens;
import com.ziggfreed.common.ui.name.PlayerDisplayNames;
import com.ziggfreed.common.ui.toast.ToastKind;
import com.ziggfreed.common.ui.toast.ToastablePage;
import com.ziggfreed.common.util.SafeLog;

/**
 * The generic party + invite screen (the {@code KweebecLeaderboardPage}/{@code DialoguePage}
 * twin), on the band ({@code $F.@ZigDecoratedFrame}, its title the frame's hero through
 * {@link HeroPainter}), its two views the game's header tabs ({@link ViewTabPainter}), its rows on
 * the kit's row surface (an ask on the warm selected one) and its buttons the kit's Primary and
 * Secondary; it spells no colour. The two views:
 * <ul>
 *   <li><b>Party</b> - the viewer's incoming invites (Accept / Decline), then the players
 *       asking to join from the viewer's notice on a party board ({@code party/board}, the
 *       same row with Accept / Decline; a yes puts them in the viewer's party), then their
 *       party roster (owner badge; Kick on others when the viewer owns it), and a footer
 *       (Queue + Disband for the owner, Leave for a member).</li>
 *   <li><b>Invite</b> - a searchable list of currently-online players not already in a
 *       party, each with an Invite button (no friends list; the roster is live). The search
 *       is the shared {@link ZigSearchRow}: Search submits, Clear empties, and an Invite
 *       click carries the live text along so a name typed but not yet searched survives
 *       the repaint.</li>
 * </ul>
 *
 * <p>All consumer policy (the {@link PartyService}, the chrome {@link PartyScreenMessages},
 * the Queue handoff) is supplied through {@link PartyPageDeps}; the page is mod-agnostic.
 * Names come from the library's display-name seam at render time. Every
 * {@code handleDataEvent} exit path sends a response (re-open or {@code Page.None}) or the
 * client spins forever. The {@code .ui} ships once in ziggfreed-common and resolves
 * client-side across the merged asset tree.
 *
 * <p><b>In place.</b> A click that leaves the page on its tab (an invite, an answer to an invite
 * or an ask, a kick, leave, disband, privacy) repaints that tab's rows, its count, its footer
 * and its empty line in place ({@link #repaintInPlace}), so the list keeps its scroll and the
 * search field its focus and text; a tab, a search and a clear are changes of view and reopen, and
 * so is a click that carries search text typed since the build (an Invite pressed before Search).
 * The footer's buttons are bound once per Party-tab build, shown or not, so a repaint only
 * shows and labels them.
 *
 * <p><b>Live repaint.</b> An open page repaints itself when its party changes, so a member
 * who joins, leaves or is kicked shows on everyone's open page, not only the actor's. The
 * first build wires one listener on the page's {@link PartyService} (one per service, by
 * identity, so a consumer wires nothing). A change queues a repaint of this SAME instance on
 * the viewer's own world thread, in place as a click's, which keeps its tab, search text and
 * chosen difficulty, for every viewer on the Party tab who is in the party, holds an invite from
 * it, or was last shown it (the kicked, the departed, the disbanded and a stale invite row). The
 * listener runs under the service's lock, so it only reads and queues; the repaint happens after
 * a recheck that this page is still the one the viewer has open. A viewer on the Invite tab is
 * never repainted by a party change.
 */
public class PartyInvitePage extends ToastablePage<PartyEventData> {

    private static final String PAGE_TEMPLATE = "Pages/ZigPartyPage.ui";
    private static final String ROW_TEMPLATE = "Pages/ZigPartyRow.ui";
    private static final int MAX_ROWS = 100;

    private static final String TAB_PARTY = "party";
    private static final String TAB_INVITE = "invite";
    /** A notice's ask, answered yes or no (its Target the asker). */
    private static final String ADMIT = "admit";
    private static final String REFUSE = "refuse";
    /** The host the kit's view tabs are appended into, one per view. */
    private static final String TAB_BAR = "#TabBar";

    /** The invite tab's search row, an instance of the shared {@link ZigSearchRow}. */
    private static final String SEARCH_ROW = "#SearchRow";

    /**
     * The key the search row's live text rides under. The {@code @} is what makes the client
     * resolve the value as an element path; {@link PartyEventData} declares the same key.
     */
    private static final String SEARCH_KEY = "@Query";

    /**
     * The party page each viewer has open (viewer uuid to page): put on every build, removed on
     * dismiss only while it still maps to that instance. A party change walks it for the pages to
     * repaint; an entry a disconnect left behind is harmless, since a repaint first rechecks that the
     * page is still the one open.
     */
    private static final ConcurrentHashMap<UUID, PartyInvitePage> OPEN = new ConcurrentHashMap<>();

    /** The services already carrying this page's listener, by identity: one listener per service. */
    private static final Set<PartyService> WIRED =
            Collections.synchronizedSet(Collections.newSetFromMap(new IdentityHashMap<>()));

    /** Logs the first repaint that throws, never one line per party change. */
    private static final AtomicBoolean REPAINT_FAILURE_LOGGED = new AtomicBoolean(false);

    private final PartyPageDeps deps;
    /** Volatile: the party listener reads it off the world thread to skip an Invite-tab viewer. */
    private volatile String activeTab = TAB_PARTY;
    private String searchText = "";
    /**
     * The party ids the last Party-tab build showed: the viewer's own party and every party an invite
     * row came from (empty on the Invite tab). Replaced whole, never mutated, since the listener reads
     * it off the world thread.
     */
    private volatile Set<String> shownPartyIds = Set.of();
    /**
     * True while a repaint waits on the viewer's world thread: set by the listener's queueing, cleared
     * by the queued task and at the top of every build, so a viewer whose own click reopened the page
     * is never painted twice for one change.
     */
    private final AtomicBoolean repaintQueued = new AtomicBoolean(false);
    /** The difficulty chosen upstream (Play screen -> Party mode); threaded to the Queue handler. */
    @Nullable
    private String presetId = null;
    /**
     * The tab the live document shows, as the last build painted it; null before any build. A repaint stays in place
     * only while the page is still on it.
     */
    @Nullable
    private String shownTab = null;
    /**
     * The search text the last build filtered the Invite tab by (and showed the search row's Clear for). A click that
     * carries other text, typed and never searched, is a search: it reopens rather than repaint in place.
     */
    @Nonnull
    private String shownSearch = "";

    public PartyInvitePage(@Nonnull PlayerRef playerRef, @Nonnull PartyPageDeps deps) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, PartyEventData.CODEC);
        this.deps = deps;
    }

    public PartyInvitePage(@Nonnull PlayerRef playerRef, @Nonnull PartyPageDeps deps,
                           @Nonnull String activeTab, @Nullable String searchText) {
        this(playerRef, deps);
        this.activeTab = TAB_INVITE.equals(activeTab) ? TAB_INVITE : TAB_PARTY;
        this.searchText = searchText == null ? "" : searchText;
    }

    /** As the 4-arg form, plus the chosen difficulty the Queue button carries into the lobby. */
    public PartyInvitePage(@Nonnull PlayerRef playerRef, @Nonnull PartyPageDeps deps,
                           @Nonnull String activeTab, @Nullable String searchText, @Nullable String presetId) {
        this(playerRef, deps, activeTab, searchText);
        this.presetId = presetId;
    }

    @Override
    protected void buildPage(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd,
                      @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        // Any build paints the state as it is now, so a repaint queued before it has nothing left to do.
        repaintQueued.set(false);
        wire(deps.service());
        UUID viewer = playerRef.getUuid();
        if (viewer != null) {
            OPEN.put(viewer, this);
        }

        PartyScreenMessages t = deps.text();
        cmd.append(PAGE_TEMPLATE);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#CloseButton", EventData.of("Action", "close"));
        // Labels take TextSpans (the viewer's locale, params filled), and so does every button's #Label:
        // each button is a ZigRichButton. The title is the band frame's hero.
        HeroPainter.paint(cmd, Hero.of(t.title()));

        // The two views as the game's header tabs, the chosen one gold-framed (the kit's view tabs).
        boolean onInvite = TAB_INVITE.equals(activeTab);
        shownTab = onInvite ? TAB_INVITE : TAB_PARTY;
        shownSearch = searchText == null ? "" : searchText;
        ViewTabPainter.append(cmd, events, TAB_BAR, t.tabParty(), Picture.NONE, !onInvite,
                EventData.of("Action", "tab").append("Target", TAB_PARTY));
        ViewTabPainter.append(cmd, events, TAB_BAR, t.tabInvite(), Picture.NONE, onInvite,
                EventData.of("Action", "tab").append("Target", TAB_INVITE));

        if (onInvite) {
            buildInviteTab(cmd, events, t, viewer);
        } else {
            buildPartyTab(cmd, events, t, viewer);
        }

        renderToastInto(cmd); // LAST: the toast overlay draws on top of the page content.
    }

    /**
     * A click that leaves the page on the tab it shows repaints that tab in place: its rows cleared and appended again
     * inside the list's own scroll group (so it keeps its scroll), and on the Party tab the count, the footer and the
     * empty line, each {@code Visible} set both ways. It binds only the rows it appends: the footer's buttons and the
     * search row are bound by the build. A page whose tab moved since its build reopens on the new one.
     */
    @Override
    protected boolean repaintInPlace(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                                     @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        UUID viewer = playerRef.getUuid();
        if (viewer == null || shownTab == null || !shownTab.equals(activeTab)) {
            return false;
        }
        // This paints the state as it is now, as a build does, so a repaint queued before it has nothing left to do.
        repaintQueued.set(false);
        if (TAB_INVITE.equals(shownTab)) {
            paintInviteRows(cmd, events, deps.text(), viewer);
        } else {
            paintPartyRows(cmd, events, deps.text(), viewer);
        }
        return true;
    }

    // ==================== Party tab ====================

    private void buildPartyTab(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                               @Nonnull PartyScreenMessages t, @Nonnull UUID viewer) {
        cmd.set("#SearchRow.Visible", false);
        // The footer's buttons are live elements, bound once per build whether shown or not: a repaint in place only
        // shows and labels them, and each handler acts on the party as it stands.
        if (deps.queueHandler() != null) {
            events.addEventBinding(CustomUIEventBindingType.Activating, "#QueueBtn", EventData.of("Action", "queue"));
            events.addEventBinding(CustomUIEventBindingType.Activating, "#PrivacyBtn",
                    EventData.of("Action", "privacy"));
        }
        events.addEventBinding(CustomUIEventBindingType.Activating, "#DisbandBtn", EventData.of("Action", "disband"));
        events.addEventBinding(CustomUIEventBindingType.Activating, "#LeaveBtn", EventData.of("Action", "leave"));
        paintPartyRows(cmd, events, t, viewer);
    }

    /**
     * The Party tab's rows (incoming invites, asks, the roster), the member count, the footer and the empty line: the
     * build's paint and an in-place repaint's alike. The rows are cleared and appended again inside the list's own
     * scroll group, and every {@code Visible} is set both ways.
     */
    private void paintPartyRows(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                                @Nonnull PartyScreenMessages t, @Nonnull UUID viewer) {
        cmd.clear("#PartyList");
        PartyService svc = deps.service();
        int row = 0;
        Set<String> shown = new HashSet<>();

        // Incoming invites (actionable) first.
        for (PartyInvite inv : svc.pendingInvitesFor(viewer)) {
            if (row >= MAX_ROWS) {
                break;
            }
            shown.add(inv.partyId());
            String sel = appendRow(cmd, row, PlayerDisplayNames.displayName(inv.inviter(), null), null);
            bindRowButton(cmd, events, sel, "#RowBtnPrimary", t.acceptButton(),
                    EventData.of("Action", "accept").append("PartyId", inv.partyId()));
            bindRowButton(cmd, events, sel, "#RowBtnSecondary", t.declineButton(),
                    EventData.of("Action", "decline").append("PartyId", inv.partyId()));
            row++;
        }

        // Players asking to join from the viewer's notice on a party board, in the row an invite uses, on the kit's
        // warm selected surface (the row declares its Background, so the fill lands).
        for (UUID asker : PartyBoard.asksFor(svc, viewer)) {
            if (row >= MAX_ROWS) {
                break;
            }
            String sel = appendRow(cmd, row, t.joinRequestRow(PlayerDisplayNames.displayName(asker, null)), null);
            UiRetint.fill(cmd, sel, ZigTokens.SURFACE_ROW_SELECTED);
            bindRowButton(cmd, events, sel, "#RowBtnPrimary", t.acceptButton(),
                    EventData.of("Action", ADMIT).append("Target", asker.toString()));
            bindRowButton(cmd, events, sel, "#RowBtnSecondary", t.declineButton(),
                    EventData.of("Action", REFUSE).append("Target", asker.toString()));
            row++;
        }

        // The viewer's own party roster.
        Party party = svc.partyOf(viewer);
        PartySnapshot snap = party != null ? party.snapshot() : null;
        boolean inParty = snap != null;
        boolean viewerOwns = inParty && snap.isOwner(viewer);
        boolean queues = viewerOwns && deps.queueHandler() != null;
        cmd.set("#MemberCount.Visible", inParty);
        if (inParty) {
            shown.add(snap.id());
            cmd.set("#MemberCount.TextSpans", t.memberCount(snap.size(), snap.maxSize()));
            for (UUID m : snap.members()) {
                if (row >= MAX_ROWS) {
                    break;
                }
                boolean ownerRow = snap.isOwner(m);
                String sel = appendRow(cmd, row, PlayerDisplayNames.displayName(m, null), ownerRow ? t.ownerBadge() : null);
                if (viewerOwns && !ownerRow) {
                    bindRowButton(cmd, events, sel, "#RowBtnPrimary", t.kickButton(),
                            EventData.of("Action", "kick").append("Target", m.toString()));
                    // Remove is no go-ahead: the kit's Secondary look, by reference, rather than the slot's Primary.
                    ZigStyles.apply(cmd, sel + " #RowBtnPrimary.Style", ZigStyles.Name.BUTTON_SECONDARY, playerRef);
                }
                row++;
            }
        }

        // Footer: Queue + Privacy + Disband (owner) or Leave (member), each shown or hidden; the build bound them.
        cmd.set("#FooterRow.Visible", inParty);
        cmd.set("#QueueBtn.Visible", queues);
        if (queues) {
            ZigRichButton.text(cmd, "#QueueBtn", t.queueButton());
        }
        // Public/private pill: label shows the current state; clicking flips it. Privacy only decides how the party
        // queues, so with no queue handler there is nothing for it to change.
        cmd.set("#PrivacyBtn.Visible", queues);
        if (queues) {
            ZigRichButton.text(cmd, "#PrivacyBtn", snap.privateLobby() ? t.privacyPrivate() : t.privacyPublic());
        }
        cmd.set("#DisbandBtn.Visible", viewerOwns);
        if (viewerOwns) {
            ZigRichButton.text(cmd, "#DisbandBtn", t.disbandButton());
        }
        boolean member = inParty && !viewerOwns;
        cmd.set("#LeaveBtn.Visible", member);
        if (member) {
            ZigRichButton.text(cmd, "#LeaveBtn", t.leaveButton());
        }

        cmd.set("#EmptyState.Visible", row == 0);
        if (row == 0) {
            cmd.set("#EmptyState.TextSpans", t.emptyParty());
        }
        // Read by the party listener off the world thread: one immutable set, swapped whole.
        shownPartyIds = Set.copyOf(shown);
    }

    // ==================== Invite tab ====================

    private void buildInviteTab(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                                @Nonnull PartyScreenMessages t, @Nonnull UUID viewer) {
        cmd.set(SEARCH_ROW + ".Visible", true);
        // The search row's buttons are live elements, wired once per build; a repaint keeps the field's live text.
        ZigSearchRow.wire(cmd, events, SEARCH_ROW, searchText, SEARCH_KEY,
                EventData.of("Action", "search"), EventData.of("Action", "clear"));
        paintInviteRows(cmd, events, t, viewer);
    }

    /**
     * The Invite tab's rows (the online players matching the search, each with Invite) and its empty line: the build's
     * paint and an in-place repaint's alike, the rows cleared and appended again inside the list's own scroll group.
     */
    private void paintInviteRows(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                                 @Nonnull PartyScreenMessages t, @Nonnull UUID viewer) {
        shownPartyIds = Set.of(); // the Invite tab shows no party, and the listener skips it anyway
        cmd.clear("#PartyList");
        PartyService svc = deps.service();
        String q = searchText == null ? "" : searchText.trim().toLowerCase(Locale.ROOT);
        int row = 0;
        for (PlayerRef p : onlinePlayers()) {
            if (row >= MAX_ROWS) {
                break;
            }
            UUID uid;
            String username;
            try {
                uid = p.getUuid();
                username = p.getUsername(); // NAME-DATA-OK: the invite search matches the bare username, never a decorated one
            } catch (Throwable e) {
                continue;
            }
            if (uid == null || uid.equals(viewer) || svc.isInParty(uid)) {
                continue;
            }
            if (username == null || username.isBlank()) {
                continue;
            }
            if (!q.isEmpty() && !username.toLowerCase(Locale.ROOT).contains(q)) {
                continue;
            }
            String sel = appendRow(cmd, row, PlayerDisplayNames.displayName(uid, username), null);
            // The live search text rides the click, so the repaint keeps what was typed.
            bindRowButton(cmd, events, sel, "#RowBtnPrimary", t.inviteButton(),
                    ZigSearchRow.carry(EventData.of("Action", "invite").append("Target", uid.toString()),
                            SEARCH_KEY, SEARCH_ROW));
            row++;
        }
        cmd.set("#EmptyState.Visible", row == 0);
        if (row == 0) {
            cmd.set("#EmptyState.TextSpans", t.emptyInviteList());
        }
    }

    // ==================== row helpers ====================

    @Nonnull
    private String appendRow(@Nonnull UICommandBuilder cmd, int row, @Nonnull Message name, @Nullable Message badge) {
        cmd.append("#PartyList", ROW_TEMPLATE);
        String sel = "#PartyList[" + row + "]";
        // The name is the library's display name, a Message (a title rides with it), and the badge a
        // consumer's ownerBadge line; both are Labels, so both go on TextSpans, whatever the Message carries.
        cmd.set(sel + " #RowName.TextSpans", name);
        if (badge != null) {
            cmd.set(sel + " #RowBadge.Visible", true);
            cmd.set(sel + " #RowBadge.TextSpans", badge);
        }
        return sel;
    }

    /** Show a row's button with {@code label} and bind its click to {@code data}. */
    private void bindRowButton(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String sel,
                               @Nonnull String btnId, @Nonnull Message label, @Nonnull EventData data) {
        cmd.set(sel + " " + btnId + ".Visible", true);
        ZigRichButton.text(cmd, sel + " " + btnId, label);
        events.addEventBinding(CustomUIEventBindingType.Activating, sel + " " + btnId, data, false);
    }

    @Nonnull
    private static List<PlayerRef> onlinePlayers() {
        try {
            return new ArrayList<>(Universe.get().getPlayers());
        } catch (Throwable t) {
            return List.of();
        }
    }

    // ==================== live repaint (party listener -> reopen on the viewer's world thread) ====================

    /**
     * Repaint {@code viewer}'s open party page when it shows the Party tab: for a change the party listener does not
     * hear, such as a player asking to join from the viewer's notice on a party board. Queued on the viewer's world
     * thread as a party change's repaint is; nothing when they have no party page open.
     */
    public static void repaintOpen(@Nonnull UUID viewer) {
        PartyInvitePage page = OPEN.get(viewer);
        if (page != null && TAB_PARTY.equals(page.activeTab)) {
            page.queueRepaint();
        }
    }

    /** Register the page's one listener on {@code svc}, the first time any page builds over it. */
    private static void wire(@Nonnull PartyService svc) {
        if (WIRED.add(svc)) {
            svc.addListener(snap -> repaintAffected(svc, snap));
        }
    }

    /**
     * The listener: queue a repaint on every open page over {@code svc} that shows {@code snap}'s
     * party. Runs synchronously under the service's lock on the mutating thread, so it only reads
     * volatile state and queues; it never blocks and never opens a page here.
     */
    private static void repaintAffected(@Nonnull PartyService svc, @Nonnull PartySnapshot snap) {
        for (Map.Entry<UUID, PartyInvitePage> e : OPEN.entrySet()) {
            PartyInvitePage page = e.getValue();
            if (page.deps.service() == svc && page.shows(e.getKey(), snap)) {
                page.queueRepaint();
            }
        }
    }

    /**
     * Whether this page, viewed by {@code viewer}, shows the party {@code snap} describes: the Party
     * tab only, for a member, an invitee, or a viewer last shown that party (which covers the kicked,
     * the departed, the disbanded and an invite row gone stale).
     */
    private boolean shows(@Nonnull UUID viewer, @Nonnull PartySnapshot snap) {
        if (!TAB_PARTY.equals(activeTab)) {
            return false;
        }
        if (snap.members().contains(viewer) || shownPartyIds.contains(snap.id())) {
            return true;
        }
        for (PartyInvite inv : snap.pendingInvites()) {
            if (viewer.equals(inv.invitee())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Queue one reopen of this page on the viewer's world thread, resolved the way the toast push
     * resolves it; a repaint already waiting covers this change too, since it reads the state as it
     * is when it runs. Called off the world thread (under the service's lock), so it only enqueues.
     */
    private void queueRepaint() {
        if (!repaintQueued.compareAndSet(false, true)) {
            return;
        }
        Ref<EntityStore> ref = playerRef.getReference();
        if (ref == null) {
            repaintQueued.set(false);
            return;
        }
        Store<EntityStore> store;
        World world;
        try {
            store = ref.getStore();
            world = store.getExternalData().getWorld();
        } catch (Throwable t) {
            repaintQueued.set(false);
            return;
        }
        if (world == null) {
            repaintQueued.set(false);
            return;
        }
        try {
            world.execute(() -> repaintNow(ref, store));
        } catch (Throwable t) {
            repaintQueued.set(false); // the world has stopped taking tasks
        }
    }

    /**
     * The queued repaint, on the viewer's world thread: skipped when a build or a repaint since the
     * queueing already painted the change, or when this page is no longer the one the player has open.
     * Repaints THIS instance with the player's own ref, in place where it can ({@link #repaintInPlace},
     * the list keeping its scroll), so the tab, the search text and the difficulty carry over.
     */
    private void repaintNow(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        if (!repaintQueued.getAndSet(false)) {
            return;
        }
        try {
            if (isDismissed() || !ref.isValid()) {
                return;
            }
            Player player = store.getComponent(ref, Player.getComponentType());
            if (player == null || player.getPageManager().getCustomPage() != this) {
                return;
            }
            refresh(ref, store);
        } catch (Throwable t) {
            if (REPAINT_FAILURE_LOGGED.compareAndSet(false, true)) {
                SafeLog.warn("[party] an open party page failed to repaint on a party change (logged once)", t);
            }
        }
    }

    @Override
    public void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        // Remove this instance's entry only, never a newer party page the same viewer has since built.
        UUID viewer = playerRef.getUuid();
        if (viewer != null) {
            OPEN.remove(viewer, this);
        }
        super.onDismiss(ref, store);
    }

    // ==================== event handling ====================

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
                                @Nonnull PartyEventData data) {
        Player player = (Player) store.getComponent(ref, Player.getComponentType());
        if (player == null) {
            // Nobody to answer for: still answer, so the client never waits on its click.
            sendUpdate(new UICommandBuilder(), new UIEventBuilder(), false);
            return;
        }
        PartyService svc = deps.service();
        UUID viewer = playerRef.getUuid();
        String action = data.action == null ? "" : data.action;

        // The live field text rides every binding that carries it, so it is the search truth
        // whenever it arrives; a click that carries none keeps the last searched text.
        if (data.query != null) {
            this.searchText = data.query;
        }

        switch (action) {
            case "search", "clear", "tab" -> {
                // A search's carried text above is the whole change; a clear empties it; a tab moves the view.
                if ("clear".equals(action)) {
                    this.searchText = "";
                } else if ("tab".equals(action)) {
                    this.activeTab = TAB_INVITE.equals(data.target) ? TAB_INVITE : TAB_PARTY;
                }
                if (!"tab".equals(action) || !activeTab.equals(shownTab)) {
                    // REOPEN-OK: a search, a clear and another tab change the view; its new rows show from the top.
                    player.getPageManager().openCustomPage(ref, store, this);
                    return;
                }
                // The tab already shown: nothing moved, so the repaint below keeps the list where it is.
            }
            case "invite" -> {
                UUID target = parseUuid(data.target);
                if (target != null) {
                    // Toast the outcome in-page: the PartyService Notify feed is hidden behind
                    // the open menu, and a failed invite is otherwise silent. A toast names the
                    // invitee plainly: a title shows in menus and leaderboards only.
                    InviteResult result = svc.invite(viewer, target);
                    if (result == InviteResult.SENT) {
                        showToast(ToastKind.SUCCESS,
                                deps.text().toastInviteSent(PlayerDisplayNames.plainName(target, null)));
                    } else {
                        showToast(ToastKind.WARNING, deps.text().toastInviteFailed());
                    }
                }
            }
            case "accept" -> {
                if (data.partyId != null) {
                    svc.accept(viewer, data.partyId);
                }
                this.activeTab = TAB_PARTY;
            }
            case "decline" -> {
                if (data.partyId != null) {
                    svc.decline(viewer, data.partyId);
                }
            }
            case ADMIT -> {
                UUID asker = parseUuid(data.target);
                if (asker != null) {
                    AcceptResult result = PartyBoard.admitFor(svc, viewer, asker);
                    if (result != null && !result.ok()) {
                        showToast(ToastKind.WARNING, deps.text().toastInviteFailed());
                    }
                }
            }
            case REFUSE -> {
                UUID asker = parseUuid(data.target);
                if (asker != null) {
                    PartyBoard.refuseFor(svc, viewer, asker);
                }
            }
            case "kick" -> {
                UUID target = parseUuid(data.target);
                if (target != null) {
                    svc.kick(viewer, target);
                }
            }
            case "leave" -> svc.leave(viewer);
            case "disband" -> svc.disband(viewer);
            case "privacy" -> {
                Party party = svc.partyOf(viewer);
                if (party != null && party.isOwner(viewer)) {
                    boolean next = !party.isPrivate();
                    svc.setPrivate(viewer, next);
                    showToast(ToastKind.SUCCESS, next ? deps.text().privacyPrivate() : deps.text().privacyPublic());
                }
            }
            case "queue" -> {
                PartyQueueHandler handler = deps.queueHandler();
                if (handler != null) {
                    try {
                        handler.queue(ref, store, presetId);
                    } catch (Throwable ignored) {
                    }
                    return; // the handler owns the next page (queue screen / close)
                }
            }
            default -> {
                player.getPageManager().setPage(ref, store, Page.None);
                return;
            }
        }
        if (data.query != null && !data.query.equals(shownSearch)) {
            // The click carried search text the list was not built with (typed, never searched): only a build filters
            // the rows by it and shows the search row's Clear.
            // REOPEN-OK: a search is a change of view; its rows show from the top.
            player.getPageManager().openCustomPage(ref, store, this);
            return;
        }
        // The page stays on its tab: repainted in place, the list keeping its scroll.
        refresh(ref, store);
    }

    @Nullable
    private static UUID parseUuid(@Nullable String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(s.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
