package com.ziggfreed.common.track.stance;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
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
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.commerce.page.ConfirmArm;
import com.ziggfreed.common.track.tree.TreeActions;
import com.ziggfreed.common.track.tree.TreeEventData;
import com.ziggfreed.common.ui.icon.IconRenderer;
import com.ziggfreed.common.ui.kit.ActionSlot;
import com.ziggfreed.common.ui.kit.DetailAction;
import com.ziggfreed.common.ui.kit.DetailBindings;
import com.ziggfreed.common.ui.kit.DetailBlock;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.DetailPainter;
import com.ziggfreed.common.ui.kit.DetailToggle;
import com.ziggfreed.common.ui.kit.DetailView;
import com.ziggfreed.common.ui.kit.EmptyState;
import com.ziggfreed.common.ui.kit.EmptyStatePainter;
import com.ziggfreed.common.ui.kit.LedgerBindings;
import com.ziggfreed.common.ui.kit.LedgerPainter;
import com.ziggfreed.common.ui.kit.LedgerRow;
import com.ziggfreed.common.ui.kit.LedgerSection;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.RowSize;
import com.ziggfreed.common.ui.kit.StatPainter;
import com.ziggfreed.common.ui.kit.ViewTabPainter;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.ui.route.DestinationContext;
import com.ziggfreed.common.ui.route.Destinations;
import com.ziggfreed.common.ui.toast.ToastKind;
import com.ziggfreed.common.ui.toast.ToastSpec;
import com.ziggfreed.common.ui.toast.ToastablePage;
import com.ziggfreed.common.util.SafeLog;

/**
 * A player's stances, the library's own surface for them (M513): the shown stance's header (its name, a line on what it
 * is for, the slots open and the faces held), a tab per stance shown, its list on the left (its slots, then the faces
 * the player owns by kind) and the row picked read on the right (what a face adds while held, what holding it costs
 * and what releasing it costs, Hold and Release; what a slot holds and what opens it; in an empty slot, the steps to
 * fill it, a line per face ready to hold that reads it, and the trainer teaching its faces on the second button).
 *
 * <p>It paints {@link StancePagePlan} and decides nothing: every press acts through {@link Stances}, which asks every
 * rule again, so a click is answered from the plan the last build painted. A press that charges arms on its first
 * press and acts on the second ({@link ConfirmArm}); any other click forgets the arm. Every event is answered once,
 * through the tree page's event door ({@link TreeActions#event}). A row picked and a press answer in place
 * ({@link #repaintInPlace}: the header, the list painted again into its own scroll group, the reading page), so the list
 * keeps where the player scrolled it; another stance's tab is a change of view and opens the page again at the top.
 */
final class StancePage extends ToastablePage<TreeEventData> {

    /** A line naming a row (a face ready to hold, in an empty slot's page) reads that row; there is no toggle. */
    private static final DetailBindings LINES = new DetailBindings() {
        @Override
        public EventData line(DetailBlock b, DetailLine l) {
            return l.selectId() == null ? null
                    : EventData.of("Action", TreeActions.SELECT).append("Row", l.selectId());
        }

        @Override
        public EventData toggle(DetailToggle t) {
            return null;
        }
    };

    /** A row's click reads it; no section folds or caps short. */
    private static final LedgerBindings ROWS = new LedgerBindings() {
        @Override
        public EventData row(LedgerSection s, LedgerRow r) {
            return EventData.of("Action", TreeActions.SELECT).append("Row", r.id());
        }

        @Override
        public EventData section(LedgerSection s) {
            return null;
        }

        @Override
        public EventData showMore(LedgerSection s) {
            return null;
        }
    };

    /** The stances shown, by id, in order; empty for every switched-on stance. */
    @Nonnull private final List<String> stanceIds;

    /** The trainer the page was opened at (the placement a conversation or a press F came from), or null. */
    @Nullable private final String placement;

    /** Two presses before a press that charges acts. Page-instance state, never persisted. */
    private final ConfirmArm arm = new ConfirmArm();

    /** The stance tab and the row the player picked; null reads the first. */
    @Nullable private String tab;
    @Nullable private String row;

    /** The plan the last build painted: every click is answered from it. */
    @Nullable private StancePagePlan.Plan painted;

    /** The click being answered picked another stance's tab: a change of view, answered by opening the page again. */
    private boolean viewChanged;

    StancePage(@Nonnull PlayerRef playerRef, @Nonnull List<String> stanceIds, @Nullable String placement) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, TreeEventData.CODEC);
        this.stanceIds = List.copyOf(stanceIds);
        this.placement = placement;
    }

    @Override
    protected void buildPage(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd,
            @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        try {
            paint(cmd, events);
        } catch (Throwable t) {
            // A build never throws: the page keeps what was painted before the fault.
            SafeLog.warn("[stance] the stance page's build failed", t);
        }
        renderToastInto(cmd);
    }

    private void paint(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events) {
        viewChanged = false;
        cmd.append(StancePagePlan.DOCUMENT);
        events.addEventBinding(CustomUIEventBindingType.Activating, StancePagePlan.CLOSE,
                EventData.of("Action", TreeActions.CLOSE));
        // Bound once per build with no id: a press acts on whatever row the page shows.
        DetailPainter.bindActionsOnce(events, StancePagePlan.PAGE, StancePage::actionFor, null);

        UUID player = playerRef.getUuid();
        StancePagePlan.Plan plan = player == null ? null
                : StancePagePlan.of(player, StancePages.shown(stanceIds), placement, tab, row);
        painted = plan;
        if (plan == null) {
            showEmpty(cmd, events);
            return;
        }
        tab = plan.tab();
        row = plan.selected() == null ? null : plan.selected().id();
        header(cmd, plan.header());
        for (StancePagePlan.Tab each : plan.tabs()) {
            ViewTabPainter.append(cmd, events, StancePagePlan.TABS, each.label(), each.picture(),
                    each.id().equals(plan.tab()), EventData.of("Action", TreeActions.TAB).append("Tab", each.id()));
        }
        LedgerPainter.paint(cmd, events, StancePagePlan.LIST, plan.list(), Set.of(), row, ROWS, RowSize.STANDARD,
                playerRef);
        if (plan.selected() == null) {
            showEmpty(cmd, events);
            return;
        }
        cmd.set(StancePagePlan.PAGE_EMPTY + ".Visible", false);
        cmd.set(StancePagePlan.PAGE + ".Visible", true);
        DetailPainter.paint(cmd, events, StancePagePlan.PAGE, armed(plan.selected()), LINES, playerRef);
    }

    /**
     * A row picked or a press answered in place, on the same tab: the header (its figures move with a hold or a
     * release), the list painted again with the row read selected (its painter clears {@link StancePagePlan#LIST}, the
     * scroll group itself, and binds only the rows appended here), and the row's reading page (its action buttons were
     * bound once in the build; the painter never binds them). The tabs are live and unchanged, so they stay. False when
     * the last build showed no reading page, the read finds none now, or the stances or the tab shown moved: the base
     * then reopens the page.
     */
    @Override
    protected boolean repaintInPlace(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        StancePagePlan.Plan was = painted;
        UUID player = playerRef.getUuid();
        if (was == null || was.selected() == null || player == null) {
            return false;
        }
        StancePagePlan.Plan plan = StancePagePlan.of(player, StancePages.shown(stanceIds), placement, tab, row);
        if (plan == null || plan.selected() == null || !plan.tab().equals(was.tab())
                || !tabIds(plan).equals(tabIds(was))) {
            return false;
        }
        header(cmd, plan.header());
        LedgerPainter.paint(cmd, events, StancePagePlan.LIST, plan.list(), Set.of(), plan.selected().id(), ROWS,
                RowSize.STANDARD, playerRef);
        cmd.set(StancePagePlan.PAGE_EMPTY + ".Visible", false);
        cmd.set(StancePagePlan.PAGE + ".Visible", true);
        DetailPainter.paint(cmd, events, StancePagePlan.PAGE, armed(plan.selected()), LINES, playerRef);
        painted = plan;
        tab = plan.tab();
        row = plan.selected().id();
        return true;
    }

    /** The ids of a plan's tabs, in order: what the live tab row shows. */
    @Nonnull
    private static List<String> tabIds(@Nonnull StancePagePlan.Plan plan) {
        List<String> ids = new ArrayList<>(plan.tabs().size());
        for (StancePagePlan.Tab each : plan.tabs()) {
            ids.add(each.id());
        }
        return ids;
    }

    /** The header: the picture, the name, the line, and the two figures. */
    private static void header(@Nonnull UICommandBuilder cmd, @Nonnull StancePagePlan.Header header) {
        cmd.set(StancePagePlan.PIC + ".Visible", IconRenderer.applyPlainIcon(cmd, StancePagePlan.PIC,
                header.picture().itemId(), header.picture().texturePath()));
        cmd.set(StancePagePlan.NAME + ".TextSpans", header.name());
        cmd.set(StancePagePlan.LEAD + ".TextSpans", header.lead());
        StatPainter.paint(cmd, StancePagePlan.SLOTS, header.slots());
        StatPainter.paint(cmd, StancePagePlan.HELD, header.held());
    }

    /** The row's reading page, each armed button reading its confirm. */
    @Nonnull
    private DetailView armed(@Nonnull StancePagePlan.Entry entry) {
        DetailView view = entry.page();
        long now = System.currentTimeMillis();
        List<DetailAction> actions = new ArrayList<>(view.actions().size());
        boolean any = false;
        for (DetailAction action : view.actions()) {
            Message confirm = entry.confirm(action.slot());
            if (confirm != null && arm.isArmed(armKey(entry, action.slot()), now)) {
                actions.add(new DetailAction(action.slot(), confirm, action.look(), action.actionId(),
                        action.destination(), action.enabled(), action.tooltip()));
                any = true;
            } else {
                actions.add(action);
            }
        }
        return !any ? view : new DetailView(view.picture(), view.title(), view.meta(), view.subMeta(), view.badges(),
                view.toggle(), view.progress(), view.progressLabel(), view.lead(), view.blocks(), actions,
                view.hint());
    }

    @Nonnull
    private static String armKey(@Nonnull StancePagePlan.Entry entry, @Nonnull ActionSlot slot) {
        return entry.id() + "/" + slot.name();
    }

    /** The empty state in the reading page's place: nothing to show here right now. */
    private static void showEmpty(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events) {
        cmd.set(StancePagePlan.PAGE + ".Visible", false);
        cmd.set(StancePagePlan.PAGE_EMPTY + ".Visible", true);
        EmptyStatePainter.paint(cmd, events, StancePagePlan.PAGE_EMPTY,
                new EmptyState(Picture.NONE, StanceText.line("page.empty"), null, null), null);
    }

    /**
     * The press each action-bar button carries: the second button is the how-to-start steps' way on (its action's
     * destination), so it leaves the page rather than stepping on it.
     */
    @Nullable
    private static EventData actionFor(@Nonnull ActionSlot slot) {
        return switch (slot) {
            case PRIMARY -> EventData.of("Action", TreeActions.PRIMARY);
            case SECONDARY -> EventData.of("Action", TreeActions.OPEN);
            case DANGER -> EventData.of("Action", TreeActions.DANGER);
        };
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull TreeEventData data) {
        TreeActions.event(new Host(ref, store), data.action, data.tab, data.row);
    }

    /** What an event on this page does, through {@link TreeActions}. */
    private final class Host implements TreeActions.Host<Player> {

        @Nonnull private final Ref<EntityStore> ref;
        @Nonnull private final Store<EntityStore> store;

        Host(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
            this.ref = ref;
            this.store = store;
        }

        @Nullable
        @Override
        public Player player() {
            return store.getComponent(ref, Player.getComponentType());
        }

        @Override
        public void tab(@Nonnull Player player, @Nonnull String next) {
            arm.reset();
            viewChanged = viewChanged || !next.equals(tab);
            tab = next;
            row = null;
        }

        @Override
        public void select(@Nonnull Player player, @Nonnull String next) {
            StancePagePlan.Plan plan = painted;
            if (plan != null && plan.entries().containsKey(next)) {
                arm.reset();
                row = next;
            }
        }

        @Override
        public void press(@Nonnull Player player, @Nonnull ActionSlot slot) {
            StancePagePlan.Plan plan = painted;
            StancePagePlan.Entry entry = plan == null ? null : plan.selected();
            DetailAction action = entry == null ? null : entry.page().action(slot);
            StancePagePlan.Press press = entry == null ? null : entry.press(slot);
            if (action == null || !action.enabled() || press == null) {
                return;
            }
            if (entry.confirm(slot) != null && !arm.confirm(armKey(entry, slot), System.currentTimeMillis())) {
                // Armed by this press: the repaint shows the button saying what a second press does.
                return;
            }
            arm.reset();
            ToastSpec toast;
            try {
                toast = press.press();
            } catch (Throwable t) {
                SafeLog.warn("[stance] a press on the stance page could not be carried out", t);
                toast = ToastSpec.of(ToastKind.ERROR, StanceText.line("action.failed"));
            }
            showToast(toast);
        }

        /** A step answered on what now stands: another tab opens the page again, anything else repaints in place. */
        @Override
        public void refresh(@Nonnull Player player) {
            if (viewChanged) {
                viewChanged = false;
                // REOPEN-OK: another stance's tab is a change of view, which lands at the top
                player.getPageManager().openCustomPage(ref, store, StancePage.this);
                return;
            }
            StancePage.this.refresh(ref, store);
        }

        /**
         * The second button pressed ({@link TreeActions#OPEN}): open what the row shown offers there (an empty slot's
         * way to the trainer who teaches the stance's faces), from where the page was opened. False, so the page
         * repaints, when nothing took the screen.
         */
        @Override
        public boolean leave(@Nonnull Player player, @Nonnull String action, @Nullable String target) {
            if (!TreeActions.OPEN.equals(action)) {
                return false;
            }
            StancePagePlan.Plan plan = painted;
            StancePagePlan.Entry entry = plan == null ? null : plan.selected();
            DetailAction offer = entry == null ? null : entry.page().action(ActionSlot.SECONDARY);
            Destination next = offer == null || !offer.enabled() ? null : offer.destination();
            if (next == null) {
                return false;
            }
            arm.reset();
            return Destinations.open(next, DestinationContext.of(store, ref, player).withNpc(null, null, placement));
        }

        @Override
        public void reopen(@Nonnull Player player) {
            StancePage.this.refresh(ref, store);
        }

        @Override
        public void close(@Nonnull Player player) {
            player.getPageManager().setPage(ref, store, Page.None);
        }

        @Override
        public void answer() {
            sendUpdate(new UICommandBuilder(), new UIEventBuilder(), false);
        }
    }
}
