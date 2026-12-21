package com.ziggfreed.common.track.tree;

import java.util.HashSet;
import java.util.List;
import java.util.Objects;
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
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.commerce.page.ConfirmArm;
import com.ziggfreed.common.track.pick.PickService;
import com.ziggfreed.common.track.pick.TrackTree;
import com.ziggfreed.common.ui.UiText;
import com.ziggfreed.common.ui.ZigRichButton;
import com.ziggfreed.common.ui.kit.AccentBarPainter;
import com.ziggfreed.common.ui.kit.ActionSlot;
import com.ziggfreed.common.ui.kit.Banner;
import com.ziggfreed.common.ui.kit.BannerPainter;
import com.ziggfreed.common.ui.kit.ClaimPresses;
import com.ziggfreed.common.ui.kit.DetailPainter;
import com.ziggfreed.common.ui.kit.EmptyState;
import com.ziggfreed.common.ui.kit.EmptyStatePainter;
import com.ziggfreed.common.ui.kit.KitText;
import com.ziggfreed.common.ui.kit.MedallionPainter;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.RoadBindings;
import com.ziggfreed.common.ui.kit.RoadEntry;
import com.ziggfreed.common.ui.kit.RoadPainter;
import com.ziggfreed.common.ui.kit.SegmentPainter;
import com.ziggfreed.common.ui.kit.TreeBoard;
import com.ziggfreed.common.ui.kit.TreeBoardPainter;
import com.ziggfreed.common.ui.kit.ViewTabPainter;
import com.ziggfreed.common.ui.kit.ZigStyles;
import com.ziggfreed.common.ui.menu.MenuFrame;
import com.ziggfreed.common.ui.menu.MenuRail;
import com.ziggfreed.common.ui.menu.ZigMenu;
import com.ziggfreed.common.ui.route.DestinationContext;
import com.ziggfreed.common.ui.route.Destinations;
import com.ziggfreed.common.ui.toast.ToastKind;
import com.ziggfreed.common.ui.toast.ToastSpec;
import com.ziggfreed.common.util.SafeLog;

/**
 * A track's page (R566's one page for any track, the shared menu's frame around it): its banner (the track, its level
 * and bar, the points to spend, spent, and what they give), its two views, the Road (every level and what it paid,
 * newest first, folded by decade, beside the build so far) and the Talent tree (the whole tree on one board, beside the
 * panel reading the talent picked: Spend and Undo last), the respec, the way back and a consumer's own buttons
 * ({@link TreePages.Host}). It paints {@link RoadPlan} and {@link TreePagePlan} over one {@link TrackPageRead} and decides
 * nothing: every press acts through {@code PickService}, which asks every rule again, and a Collect through the Claims
 * tab's own press ({@link ClaimPresses}).
 *
 * <p>Every event is answered once ({@link TreeActions#event}). On the Talent tree a press is answered in place: the read
 * again, the boards repainted node by node where a node changed ({@link TreeBoardPainter#repaint}), the banner's words
 * and the panel, one partial update; a change of view, a decade folded, a road row's press, or a tree whose shape moved
 * repaints the page. A press that charges a price, and the respec, arm on their first press and act on the second
 * ({@link ConfirmArm}); any other click forgets the arm. The page closing (its close, the client's dismiss, the way back,
 * a consumer's button, a rail tab, another page opened over it), never its own repaint or update, ends the undo window
 * of every pick made on it ({@link PickPage}).
 */
final class TreePage extends PickPage<TreeEventData> {

    /** The track, lower-cased. */
    @Nonnull private final String trackId;

    /** The opener's way back, or null for the host's. */
    @Nullable private final TreePages.Back openerBack;

    /** The view shown. */
    @Nonnull private TreePages.View view;

    /** The talent the panel reads, or null for the plan's first. */
    @Nullable private String selected;

    /** The decades the player unfolded on the road. Page-instance state, never persisted. */
    @Nonnull private final Set<Integer> unfolded = new HashSet<>();

    /** Two presses before a press that charges acts, and the respec. Page-instance state, never persisted. */
    private final ConfirmArm arm = new ConfirmArm();

    /** The pick the last press took, whose medallion plays its sheen on the next paint only. */
    @Nullable private String justTaken;

    /** The next answer repaints the page whole (a change of view, a fold, a road row's press). */
    private boolean whole;

    /** The rail the last build painted. */
    @Nonnull private MenuRail rail = MenuRail.EMPTY;

    /** The plan's switch: a press on a talent plans it. Page-instance state, never persisted. */
    private boolean planMode;

    /** The panel shows what a talent gives now and at its next rank. Page-instance state, never persisted. */
    private boolean numbers;

    /** Another page of the window a step asked for ({@link TreePagePlan#OPEN_CHOOSE}...), opened as its answer. */
    @Nullable private String pendingOpen;

    /** What the last build or update painted: every click is answered from it. */
    @Nullable private TrackPageRead painted;
    @Nullable private TreePagePlan.Plan paintedTree;
    @Nonnull private List<TreePages.Button> paintedButtons = List.of();
    @Nullable private TreePages.Back paintedBack;
    @Nonnull private TreePages.View paintedView = TreePages.View.ROAD;

    TreePage(@Nonnull PlayerRef playerRef, @Nonnull String trackId, @Nonnull TreePages.View view,
            @Nullable TreePages.Back back) {
        this(playerRef, trackId, view, back, null);
    }

    /** The page joining {@code joining}'s undo window: a hop back from the Choose screen or Compare. */
    TreePage(@Nonnull PlayerRef playerRef, @Nonnull String trackId, @Nonnull TreePages.View view,
            @Nullable TreePages.Back back, @Nullable PickWindow joining) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, TreeEventData.CODEC, joining);
        this.trackId = trackId;
        this.view = view;
        this.openerBack = back;
    }

    /** The page reading {@code pickId} on the tree, its plan switch as it was left. */
    @Nonnull
    TreePage reading(@Nullable String pickId, boolean plan) {
        this.selected = pickId;
        this.planMode = plan;
        return this;
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull Store<EntityStore> store) {
        try {
            paint(ref, store, cmd, events);
        } catch (Throwable t) {
            // A build never throws: the page keeps what was painted before the fault.
            SafeLog.warn("[tree] the track page's build failed", t);
        }
        justTaken = null;
        whole = false;
        renderToastInto(cmd);
    }

    // ==================== the full build ====================

    private void paint(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events) {
        ZigMenu.appendThemed(cmd, TreePagePlan.DOCUMENT, MenuFrame.RAIL, TreePagePlan.PANEL);
        events.addEventBinding(CustomUIEventBindingType.Activating, TreePagePlan.CLOSE,
                EventData.of("Action", TreeActions.CLOSE));
        // The panel's two buttons are live elements, bound once per build; a press acts on the talent it reads.
        events.addEventBinding(CustomUIEventBindingType.Activating, TreePagePlan.SPEND,
                EventData.of("Action", TreeActions.PRIMARY));
        events.addEventBinding(CustomUIEventBindingType.Activating, TreePagePlan.UNDO,
                EventData.of("Action", TreeActions.SECONDARY));
        // The tools are live elements too, each naming itself: the panel's numbers and plan, the plan's switch and
        // spend, the take back of remembered picks.
        bindTool(events, TreePagePlan.NUMBERS, TreePagePlan.TOOL_NUMBERS);
        bindTool(events, TreePagePlan.PLAN_BUTTON, TreePagePlan.TOOL_PLAN);
        bindTool(events, TreePagePlan.PLAN_TOGGLE, TreePagePlan.TOOL_PLAN_MODE);
        bindTool(events, TreePagePlan.SPEND_PLAN, TreePagePlan.TOOL_SPEND_PLAN);
        bindTool(events, TreePagePlan.REMEMBERED, TreePagePlan.TOOL_RESPEND);
        Player player = store.getComponent(ref, Player.getComponentType());
        TreePages.Host host = TreePages.hostOf(trackId);
        rail = ZigMenu.paint(cmd, events, store, ref, player, railTab(host), false);

        UUID uuid = playerRef.getUuid();
        TrackPageRead read = uuid == null ? null : TrackPageRead.read(uuid, trackId);
        painted = read;
        paintedTree = null;
        if (read == null) {
            showEmpty(cmd, events);
            return;
        }
        cmd.set("#PageEmpty.Visible", false);
        if (read.tree() == null) {
            view = TreePages.View.ROAD;
        }
        paintedView = view;
        paintedBack = openerBack != null ? openerBack : back(host);
        BannerPainter.paint(cmd, events, TreePagePlan.BANNER,
                RoadPlan.banner(read, TrackPageRead.LIVE, paintedBack == null ? null : paintedBack.label()),
                paintedBack == null ? null : EventData.of("Action", TreeActions.BACK));
        ViewTabPainter.append(cmd, events, TreePagePlan.VIEW_TABS, TreeText.line("view.road"), Picture.NONE,
                view == TreePages.View.ROAD, EventData.of("Action", TreeActions.TAB).append("Tab", "road"));
        if (read.tree() != null) {
            ViewTabPainter.append(cmd, events, TreePagePlan.VIEW_TABS, TreeText.line("view.tree"),
                    Picture.item(read.def().asset().icon()), view == TreePages.View.TREE,
                    EventData.of("Action", TreeActions.TAB).append("Tab", "tree"));
        }
        paintButtons(cmd, events, host, store, ref, player);
        cmd.set(TreePagePlan.RESPEC + ".Visible", read.offersRespec());
        if (read.offersRespec()) {
            events.addEventBinding(CustomUIEventBindingType.Activating, TreePagePlan.RESPEC,
                    EventData.of("Action", TreeActions.RESPEC));
            paintRespec(cmd, read);
        }
        cmd.set(TreePagePlan.ROAD_VIEW + ".Visible", view == TreePages.View.ROAD);
        cmd.set(TreePagePlan.TREE_VIEW + ".Visible", view == TreePages.View.TREE);
        if (view == TreePages.View.ROAD) {
            paintRoad(cmd, events, read);
        } else {
            paintTree(cmd, events, read);
        }
    }

    private static void bindTool(@Nonnull UIEventBuilder events, @Nonnull String selector, @Nonnull String tool) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector,
                EventData.of("Action", TreeActions.TOOL).append("Tab", tool));
    }

    /** A consumer's buttons beside the views, each bound by its id. */
    private void paintButtons(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull TreePages.Host host, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nullable Player player) {
        paintButtonRow(cmd, events, readButtons(host, store, ref, player));
    }

    /**
     * The host's buttons for this page as it answers now (a button may show only once a talent is taken, or while an
     * offer is on sale); none with no player, or when the host throws.
     */
    @Nonnull
    private List<TreePages.Button> readButtons(@Nonnull TreePages.Host host, @Nonnull Store<EntityStore> store,
            @Nonnull Ref<EntityStore> ref, @Nullable Player player) {
        if (player == null) {
            return List.of();
        }
        try {
            return List.copyOf(host.buttons(trackId, DestinationContext.of(store, ref, player)));
        } catch (Throwable t) {
            SafeLog.warn("[tree] a track page host's buttons could not be read", t);
            return List.of();
        }
    }

    /**
     * The button row painted afresh with {@code buttons}: cleared, each button appended and bound by its id (in a build,
     * or in a partial update that appends them, which may bind what it appends), and kept as what a press is answered
     * from.
     */
    private void paintButtonRow(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull List<TreePages.Button> buttons) {
        paintedButtons = buttons;
        cmd.clear(TreePagePlan.HEADER_BUTTONS);
        // As wide as the buttons it holds (a whole Anchor), so the space beside the views takes the rest of the row.
        Anchor room = new Anchor();
        room.setWidth(Value.of(buttons.size() * TreePagePlan.BUTTON_STEP));
        room.setHeight(Value.of(TreePagePlan.VIEW_ROW_HEIGHT));
        cmd.setObject(TreePagePlan.HEADER_BUTTONS + ".Anchor", room);
        for (int i = 0; i < buttons.size(); i++) {
            TreePages.Button button = buttons.get(i);
            cmd.append(TreePagePlan.HEADER_BUTTONS, TreePagePlan.BUTTON_TEMPLATE);
            String sel = TreePagePlan.HEADER_BUTTONS + "[" + i + "] " + TreePagePlan.BUTTON;
            ZigRichButton.text(cmd, sel, button.label());
            UiText.setTooltip(cmd, sel, button.tooltip());
            events.addEventBinding(CustomUIEventBindingType.Activating, sel,
                    EventData.of("Action", TreeActions.BUTTON).append("Tab", button.id()));
        }
    }

    /** The respec's words: armed, what a second press does; its tooltip, what it does and what it costs. */
    private void paintRespec(@Nonnull UICommandBuilder cmd, @Nonnull TrackPageRead read) {
        boolean armed = arm.isArmed(RESPEC_KEY, System.currentTimeMillis());
        ZigRichButton.text(cmd, TreePagePlan.RESPEC, TreeText.line(armed ? "respec.confirm" : "respec.action"));
        cmd.set(TreePagePlan.RESPEC + ".Disabled", read.respecClears() <= 0);
        Message price = read.respecPrice();
        UiText.setTooltip(cmd, TreePagePlan.RESPEC, read.respecClears() <= 0
                ? TreeText.line("respec.meta.none")
                : price == null ? TreeText.line("respec.lead") : TreeText.line("respec.tip.price", price));
    }

    // ==================== the Road ====================

    private void paintRoad(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull TrackPageRead read) {
        RoadPainter.paint(cmd, events, TreePagePlan.ROAD, RoadPlan.road(read, TrackPageRead.LIVE, unfolded),
                new RoadBindings() {
                    @Override
                    public EventData action(RoadEntry.Level row) {
                        return EventData.of("Action", TreeActions.ROAD).append("Row", row.id());
                    }

                    @Override
                    public EventData decade(RoadEntry.Decade decade) {
                        return EventData.of("Action", TreeActions.DECADE).append("Row", decade.id());
                    }
                }, playerRef);
        RoadPlan.Build build = RoadPlan.build(read, TrackPageRead.LIVE);
        cmd.set(TreePagePlan.BUILD_HEAD + ".TextSpans", TreeText.line("build.head"));
        cmd.clear(TreePagePlan.BUILD_BRANCHES);
        for (int i = 0; i < build.branches().size(); i++) {
            RoadPlan.BranchLine branch = build.branches().get(i);
            cmd.append(TreePagePlan.BUILD_BRANCHES, TreePagePlan.BRANCH_TEMPLATE);
            String sel = TreePagePlan.BUILD_BRANCHES + "[" + i + "]";
            cmd.set(sel + " " + TreePagePlan.BRANCH_NAME + ".TextSpans", branch.name());
            cmd.set(sel + " " + TreePagePlan.BRANCH_NAME + ".Style.TextColor", branch.accent());
            cmd.set(sel + " " + TreePagePlan.BRANCH_POINTS + ".TextSpans", branch.points());
            AccentBarPainter.paint(cmd, sel + " " + TreePagePlan.BRANCH_BAR, branch.bar(), branch.accent(),
                    RoadPlan.BUILD_WIDTH);
            optional(cmd, sel + " " + TreePagePlan.BRANCH_BIG, branch.big());
            optional(cmd, sel + " " + TreePagePlan.BRANCH_NEXT, branch.next());
        }
        cmd.set(TreePagePlan.BUILD_BASICS + ".Visible", build.basics() != null);
        if (build.basics() != null) {
            cmd.set(TreePagePlan.BUILD_BASICS_NAME + ".TextSpans", KitText.basics());
            cmd.set(TreePagePlan.BUILD_BASICS_POINTS + ".TextSpans", build.basics());
        }
        cmd.set(TreePagePlan.FURTHER_HEAD + ".Visible", !build.further().isEmpty());
        cmd.set(TreePagePlan.FURTHER_HEAD + ".TextSpans", TreeText.line("build.ahead.head"));
        DetailPainter.lines(cmd, events, TreePagePlan.FURTHER, build.further(), line -> null);
        cmd.set(TreePagePlan.BUILD_SPEND + ".Visible", build.spend() > 0);
        if (build.spend() > 0) {
            ZigRichButton.text(cmd, TreePagePlan.BUILD_SPEND, TreeText.line("build.spend", build.spend()));
            events.addEventBinding(CustomUIEventBindingType.Activating, TreePagePlan.BUILD_SPEND,
                    EventData.of("Action", TreeActions.TAB).append("Tab", "tree"));
        }
    }

    // ==================== the Talent tree ====================

    private void paintTree(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull TrackPageRead read) {
        TreePagePlan.Plan plan = TreePagePlan.of(read, TrackPageRead.LIVE, selected, justTaken, planMode, numbers);
        paintedTree = plan;
        selected = plan.selected();
        paintToolbar(cmd, events, plan.toolbar(), true);
        List<TreeBoard> boards = plan.boards();
        TreeBoardPainter.Bindings press = (column, node) -> EventData.of("Action", TreeActions.SELECT)
                .append("Row", node.id());
        if (!boards.isEmpty()) {
            TreeBoardPainter.paint(cmd, events, TreePagePlan.BOARD, boards.get(0), TreePagePlan.SIZE, press,
                    playerRef);
        }
        cmd.set(TreePagePlan.BOARD_MORE + ".Visible", boards.size() > 1);
        if (boards.size() > 1) {
            TreeBoardPainter.paint(cmd, events, TreePagePlan.BOARD_MORE, boards.get(1), TreePagePlan.SIZE, press,
                    playerRef);
        }
        paintPanel(cmd, events, plan.panel());
    }

    /**
     * The tools over the board: the saved builds as tiles ({@code full} only: a tile is appended and bound in a build,
     * so an update leaves them as they are), the next build not open yet as a locked tile among them, Compare, the
     * plan's switch, and one of Take back your old picks, Spend my plan, or the plan's count.
     */
    private void paintToolbar(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull TreePagePlan.Toolbar toolbar, boolean full) {
        cmd.set(TreePagePlan.TOOLBAR + ".Visible", true);
        if (full) {
            boolean lockedHere = toolbar.lockedOnToolbar();
            cmd.clear(TreePagePlan.BUILD_TILES);
            Anchor tiles = new Anchor();
            tiles.setWidth(Value.of((toolbar.builds().size() + (lockedHere ? 1 : 0)) * TreePagePlan.TILE_STEP));
            tiles.setHeight(Value.of(38));
            cmd.setObject(TreePagePlan.BUILD_TILES + ".Anchor", tiles);
            appendTiles(cmd, events, TreePagePlan.BUILD_TILES, toolbar.builds(), lockedHere ? toolbar.locked() : null,
                    toolbar.lockedAt());
            // The builds past the toolbar's room, on the row under it, so every open build has a tile.
            boolean lockedUnder = toolbar.locked() != null && !lockedHere;
            cmd.clear(TreePagePlan.BUILD_TILES_MORE);
            cmd.set(TreePagePlan.BUILD_TILES_MORE + ".Visible", !toolbar.moreBuilds().isEmpty() || lockedUnder);
            appendTiles(cmd, events, TreePagePlan.BUILD_TILES_MORE, toolbar.moreBuilds(),
                    lockedUnder ? toolbar.locked() : null, toolbar.lockedAt());
            cmd.set(TreePagePlan.COMPARE + ".Visible", toolbar.compare() > 0);
            if (toolbar.compare() > 0) {
                ZigRichButton.text(cmd, TreePagePlan.COMPARE, TreeText.line("tree.compare"));
                events.addEventBinding(CustomUIEventBindingType.Activating, TreePagePlan.COMPARE,
                        EventData.of("Action", TreeActions.OPEN)
                                .append("Tab", TreePagePlan.OPEN_COMPARE + toolbar.compare()));
            }
        }
        SegmentPainter.set(cmd, TreePagePlan.PLAN_TOGGLE, TreeText.line("tree.plan"), toolbar.planMode(), playerRef);
        boolean remembered = toolbar.remembered() > 0;
        boolean spends = !remembered && toolbar.planSpends();
        cmd.set(TreePagePlan.REMEMBERED + ".Visible", remembered);
        if (remembered) {
            ZigRichButton.text(cmd, TreePagePlan.REMEMBERED, TreeText.line("tree.remembered", toolbar.remembered()));
        }
        cmd.set(TreePagePlan.SPEND_PLAN + ".Visible", spends);
        if (spends) {
            ZigRichButton.text(cmd, TreePagePlan.SPEND_PLAN, TreeText.line("tree.plan.spend", toolbar.planLeft()));
            // What the plan costs in points, against the points there are, on the button's hover (digest 221).
            UiText.setTooltip(cmd, TreePagePlan.SPEND_PLAN, toolbar.planCount());
        }
        Message count = remembered || spends ? null
                : toolbar.planLeft() > 0 ? toolbar.planCount()
                : toolbar.planMode() ? TreeText.line("tree.plan.empty") : null;
        optional(cmd, TreePagePlan.PLAN_COUNT, count);
    }

    /**
     * One tile per build into {@code row}, each named by its own number (build IV reads 4 whatever else is open), the one
     * in use lit and unpressable, every other opening Compare beside the one in use.
     */
    private static void appendBuildTiles(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull String row, @Nonnull List<PickService.LoadoutView> builds) {
        for (PickService.LoadoutView build : builds) {
            Message label = TreeText.line(build.active() ? "tree.build.in_use" : "tree.build", build.slot());
            SegmentPainter.append(cmd, events, row, label, build.active(), false, false,
                    build.active() ? null : EventData.of("Action", TreeActions.OPEN)
                            .append("Tab", TreePagePlan.OPEN_COMPARE + build.slot()));
        }
    }

    /**
     * {@code builds}' tiles into {@code row} with the locked build's ({@code locked}, null for none on this row)
     * standing {@code at} among them, so the row reads in build order ({@link TreePagePlan.Toolbar#lockedAt}).
     */
    private static void appendTiles(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull String row, @Nonnull List<PickService.LoadoutView> builds,
            @Nullable PickService.LockedLoadout locked, int at) {
        int split = locked == null ? builds.size() : Math.min(at, builds.size());
        appendBuildTiles(cmd, events, row, builds.subList(0, split));
        if (locked != null) {
            appendLockedTile(cmd, events, row, locked);
        }
        appendBuildTiles(cmd, events, row, builds.subList(split, builds.size()));
    }

    /**
     * The next build not open yet, a tile of its own among the open ones in build order ("Build 2: locked"), so a
     * player learns it exists where they use their builds; a press says how it opens
     * ({@link TreePagePlan#lockedToast}).
     */
    private static void appendLockedTile(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull String row, @Nonnull PickService.LockedLoadout locked) {
        SegmentPainter.append(cmd, events, row, TreeText.line("tree.build.locked", locked.slot()), false, false, false,
                EventData.of("Action", TreeActions.TOOL).append("Tab", TreePagePlan.TOOL_LOCKED_BUILD));
    }

    /** The panel reading the talent picked; painted whole both ways, so an update repaints it cleanly. */
    private void paintPanel(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nullable TreePagePlan.Panel panel) {
        cmd.set(TreePagePlan.PANEL + ".Visible", panel != null);
        if (panel == null) {
            return;
        }
        MedallionPainter.paint(cmd, TreePagePlan.MEDALLION, panel.medallion());
        optional(cmd, TreePagePlan.PANEL_LEAD, panel.lead());
        boolean grants = !TrackPageRead.LIVE.grants(panel.pickId()).isEmpty();
        cmd.set(TreePagePlan.NUMBERS + ".Visible", grants);
        if (grants) {
            ZigRichButton.text(cmd, TreePagePlan.NUMBERS, TreeText.line(numbers ? "panel.words" : "panel.numbers"));
        }
        cmd.set(TreePagePlan.NOW + ".Visible", panel.now() != null);
        if (panel.now() != null) {
            cmd.set(TreePagePlan.NOW_HEAD + ".TextSpans", TreeText.line("panel.now"));
            cmd.set(TreePagePlan.NOW_LINE + ".TextSpans", panel.now());
        }
        cmd.set(TreePagePlan.NEXT_EDGE + ".Visible", panel.next() != null);
        if (panel.next() != null) {
            cmd.set(TreePagePlan.NEXT_HEAD + ".TextSpans", TreeText.line("panel.next"));
            cmd.set(TreePagePlan.NEXT_LINE + ".TextSpans", panel.next());
        }
        cmd.set(TreePagePlan.NEEDS_HEAD + ".TextSpans", TreeText.line("block.needs"));
        DetailPainter.lines(cmd, events, TreePagePlan.NEEDS, panel.needs(), line -> null);
        boolean choice = !panel.faces().isEmpty();
        cmd.set(TreePagePlan.CHOICE_HEAD + ".Visible", choice);
        cmd.set(TreePagePlan.CHOICE_HEAD + ".TextSpans", TreeText.line("block.choice"));
        DetailPainter.lines(cmd, events, TreePagePlan.CHOICE, panel.faces(),
                line -> EventData.of("Action", TreeActions.SELECT).append("Row", line.selectId()));
        boolean armed = panel.charges() && arm.isArmed(spendKey(panel.pickId()), System.currentTimeMillis());
        ZigRichButton.text(cmd, TreePagePlan.SPEND, armed ? TreeText.line("take.confirm") : panel.spend());
        ZigStyles.apply(cmd, TreePagePlan.SPEND + ".Style", ZigStyles.Name.BUTTON_PRIMARY, playerRef);
        cmd.set(TreePagePlan.SPEND + ".Disabled", !panel.spendEnabled());
        UiText.setTooltip(cmd, TreePagePlan.SPEND, panel.spendTip());
        ZigRichButton.text(cmd, TreePagePlan.UNDO, TreeText.line("action.undo"));
        cmd.set(TreePagePlan.UNDO + ".Disabled", !panel.undoEnabled());
        cmd.set(TreePagePlan.PLAN_BUTTON + ".Visible", panel.planLabel() != null);
        if (panel.planLabel() != null) {
            ZigRichButton.text(cmd, TreePagePlan.PLAN_BUTTON, panel.planLabel());
            cmd.set(TreePagePlan.PLAN_BUTTON + ".Disabled", !panel.planEnabled());
        }
        cmd.set(TreePagePlan.HINT + ".TextSpans", panel.hint());
    }

    /**
     * Answer a step on the Talent tree in place: the read again, each board repainted node by node where a node changed,
     * the banner's words and bar, the respec, the panel, and the consumer's buttons beside the views asked again and
     * the row painted afresh when they changed (a button that shows once a talent is taken appears with the take and
     * leaves with its undo), in one partial update. False, having sent nothing, when the page must repaint instead
     * (another view, a fold, nothing painted yet, or a tree whose shape moved).
     */
    private boolean update(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull Player player) {
        TrackPageRead before = painted;
        TreePagePlan.Plan was = paintedTree;
        UUID uuid = playerRef.getUuid();
        if (whole || before == null || was == null || uuid == null || view != TreePages.View.TREE
                || paintedView != TreePages.View.TREE) {
            return false;
        }
        TrackPageRead read = TrackPageRead.read(uuid, trackId);
        if (read == null || read.tree() == null || read.offersRespec() != before.offersRespec()) {
            return false;
        }
        TreePagePlan.Plan plan = TreePagePlan.of(read, TrackPageRead.LIVE, selected, justTaken, planMode, numbers);
        if (plan.boards().size() != was.boards().size() || plan.boards().size() > 2
                || !plan.toolbar().builds().equals(was.toolbar().builds())
                || !Objects.equals(plan.toolbar().locked(), was.toolbar().locked())
                || plan.toolbar().compare() != was.toolbar().compare()) {
            return false;
        }
        UICommandBuilder cmd = new UICommandBuilder();
        UIEventBuilder events = new UIEventBuilder();
        String[] hosts = {TreePagePlan.BOARD, TreePagePlan.BOARD_MORE};
        for (int i = 0; i < plan.boards().size(); i++) {
            if (!TreeBoardPainter.repaint(cmd, hosts[i], was.boards().get(i), plan.boards().get(i), TreePagePlan.SIZE,
                    playerRef)) {
                return false;
            }
        }
        Banner banner = RoadPlan.banner(read, TrackPageRead.LIVE, paintedBack == null ? null : paintedBack.label());
        BannerPainter.repaint(cmd, TreePagePlan.BANNER, banner);
        if (read.offersRespec()) {
            paintRespec(cmd, read);
        }
        paintToolbar(cmd, events, plan.toolbar(), false);
        paintPanel(cmd, events, plan.panel());
        List<TreePages.Button> buttons = readButtons(TreePages.hostOf(trackId), store, ref, player);
        if (TreePagePlan.buttonsMoved(paintedButtons, buttons)) {
            // Only a row that changed is painted again: its fresh buttons are bound in this update, and a live one is
            // never bound twice.
            paintButtonRow(cmd, events, buttons);
        }
        painted = read;
        paintedTree = plan;
        selected = plan.selected();
        justTaken = null;
        sendUpdate(cmd, events, false);
        return true;
    }

    // ==================== events ====================

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull TreeEventData data) {
        Player player = store.getComponent(ref, Player.getComponentType());
        // A rail click carries the row's index and no action: answered there, opened or refused.
        if (rail.handle(data.menu, store, ref, player, this::answer)) {
            return;
        }
        TreeActions.event(new Host(ref, store), data.action, data.tab, data.row);
    }

    /** An empty update, for an event nothing opened or closed for: the client always hears back. */
    private void answer() {
        sendUpdate(new UICommandBuilder(), new UIEventBuilder(), false);
    }

    /** The empty state in the views' place: nothing to show here right now. */
    private static void showEmpty(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events) {
        cmd.set(TreePagePlan.ROAD_VIEW + ".Visible", false);
        cmd.set(TreePagePlan.TREE_VIEW + ".Visible", false);
        cmd.set(TreePagePlan.RESPEC + ".Visible", false);
        cmd.set("#PageEmpty.Visible", true);
        EmptyStatePainter.paint(cmd, events, "#PageEmpty",
                new EmptyState(Picture.NONE, TreeText.line("page.empty"), null, null), null);
    }

    @Nonnull
    private static String spendKey(@Nonnull String pickId) {
        return "spend/" + pickId;
    }

    /** A saved build's number as an event carries it, or 0 when it names none. */
    static int slotOf(@Nullable String raw) {
        try {
            return raw == null ? 0 : Integer.parseInt(raw.trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static final String RESPEC_KEY = "respec";

    @Nullable
    private String railTab(@Nonnull TreePages.Host host) {
        try {
            return host.railTab(trackId);
        } catch (Throwable t) {
            return null;
        }
    }

    @Nullable
    private TreePages.Back back(@Nonnull TreePages.Host host) {
        try {
            return host.back(trackId);
        } catch (Throwable t) {
            return null;
        }
    }

    private static void optional(@Nonnull UICommandBuilder cmd, @Nonnull String label, @Nullable Message text) {
        if (text != null) {
            cmd.set(label + ".TextSpans", text);
        }
        cmd.set(label + ".Visible", text != null);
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
        public void tab(@Nonnull Player player, @Nonnull String tab) {
            arm.reset();
            TreePages.View next = "tree".equals(tab) ? TreePages.View.TREE : TreePages.View.ROAD;
            whole |= next != view;
            view = next;
        }

        @Override
        public void select(@Nonnull Player player, @Nonnull String row) {
            arm.reset();
            selected = row;
            TrackPageRead read = painted;
            TrackTree.Node node = read == null || read.tree() == null ? null : read.tree().node(row);
            UUID uuid = playerRef.getUuid();
            if (node == null || uuid == null) {
                return;
            }
            if (planMode) {
                // The plan's switch is on: a press plans one more rank of the talent, or takes a full one out.
                boolean full = node.taken() + read.planPlaces(node.pickId()).size() >= node.ranks();
                ToastSpec refused = TreePagePlan.plan(uuid, trackId, node.pickId(), full);
                if (refused != null) {
                    showToast(refused);
                }
                return;
            }
            List<TrackTree.Node> group = TreePagePlan.choiceGroup(TrackPageRead.LIVE, TreePagePlan.rowOf(read, node),
                    node);
            if (group.size() > 1 && node.takeable() && group.stream().allMatch(face -> face.taken() == 0)) {
                // An untaken choice opens its own screen, face beside face.
                pendingOpen = TreePagePlan.OPEN_CHOOSE + node.pickId();
            }
        }

        @Override
        public void tool(@Nonnull Player player, @Nonnull String tool) {
            arm.reset();
            UUID uuid = playerRef.getUuid();
            TreePagePlan.Panel panel = paintedTree == null ? null : paintedTree.panel();
            if (uuid == null) {
                return;
            }
            ToastSpec toast = switch (tool) {
                case TreePagePlan.TOOL_PLAN_MODE -> {
                    planMode = !planMode;
                    yield null;
                }
                case TreePagePlan.TOOL_NUMBERS -> {
                    numbers = !numbers;
                    yield null;
                }
                case TreePagePlan.TOOL_PLAN -> panel == null || !panel.planEnabled() ? null
                        : TreePagePlan.plan(uuid, trackId, panel.pickId(),
                                painted != null && !painted.planPlaces(panel.pickId()).isEmpty());
                case TreePagePlan.TOOL_SPEND_PLAN -> TreePagePlan.spendPlan(uuid, trackId);
                case TreePagePlan.TOOL_RESPEND -> TreePagePlan.respend(uuid, trackId);
                case TreePagePlan.TOOL_LOCKED_BUILD -> {
                    PickService.LockedLoadout locked = paintedTree == null ? null : paintedTree.toolbar().locked();
                    yield locked == null ? null : TreePagePlan.lockedToast(trackId, locked);
                }
                default -> null;
            };
            if (toast != null) {
                showToast(toast);
            }
        }

        @Override
        public void press(@Nonnull Player player, @Nonnull ActionSlot slot) {
            UUID uuid = playerRef.getUuid();
            TrackPageRead read = painted;
            TreePagePlan.Plan plan = paintedTree;
            TreePagePlan.Panel panel = plan == null ? null : plan.panel();
            if (uuid == null || read == null || panel == null) {
                return;
            }
            ToastSpec toast;
            try {
                if (slot == ActionSlot.PRIMARY) {
                    if (!panel.spendEnabled()) {
                        return;
                    }
                    if (panel.chooses()) {
                        // An untaken choice is chosen on its own screen: the answer opens it.
                        arm.reset();
                        pendingOpen = TreePagePlan.OPEN_CHOOSE + panel.pickId();
                        return;
                    }
                    if (panel.charges() && !arm.confirm(spendKey(panel.pickId()), System.currentTimeMillis())) {
                        // Armed by this press: the update shows the button saying what a second press does.
                        return;
                    }
                    arm.reset();
                    toast = TreePagePlan.take(uuid, trackId, panel.pickId());
                    if (toast.kind() == ToastKind.SUCCESS) {
                        justTaken = panel.pickId();
                    }
                } else if (slot == ActionSlot.SECONDARY) {
                    arm.reset();
                    if (!panel.undoEnabled()) {
                        return;
                    }
                    toast = TreePagePlan.undo(uuid);
                } else {
                    return;
                }
            } catch (Throwable t) {
                SafeLog.warn("[tree] a press on the track page could not be carried out", t);
                toast = ToastSpec.of(ToastKind.ERROR,
                        TreeText.line("action.failed"));
            }
            showToast(toast);
        }

        @Override
        public void road(@Nonnull Player player, @Nonnull String row) {
            arm.reset();
            whole = true;
            if (row.startsWith(RoadPlan.ROW_POINT)) {
                // A point waiting: the tree, with the first talent that can take it read.
                view = TreePages.View.TREE;
                selected = null;
                return;
            }
            UUID uuid = playerRef.getUuid();
            if (row.startsWith(RoadPlan.ROW_UNLOCK) && uuid != null) {
                if (!ClaimPresses.offered()) {
                    // No Claims tab press on this server: the Claim waits there, so say where (M428).
                    showToast(ToastSpec.of(ToastKind.INFO, TreeText.line("road.collect.claims")));
                    return;
                }
                ToastSpec toast = ClaimPresses.collect(ref, store, uuid, row.substring(RoadPlan.ROW_UNLOCK.length()));
                if (toast != null) {
                    showToast(toast);
                }
            }
        }

        @Override
        public void decade(@Nonnull Player player, @Nonnull String decade) {
            arm.reset();
            whole = true;
            try {
                int d = Integer.parseInt(decade);
                if (!unfolded.remove(d)) {
                    unfolded.add(d);
                }
            } catch (NumberFormatException e) {
                // A decade that names none folds nothing.
            }
        }

        @Override
        public void respec(@Nonnull Player player) {
            UUID uuid = playerRef.getUuid();
            TrackPageRead read = painted;
            if (uuid == null || read == null || !read.offersRespec() || read.respecClears() <= 0) {
                arm.reset();
                return;
            }
            if (!arm.confirm(RESPEC_KEY, System.currentTimeMillis())) {
                return;
            }
            arm.reset();
            whole = true;
            showToast(TreePagePlan.buyRespec(uuid, trackId));
        }

        @Override
        public boolean leave(@Nonnull Player player, @Nonnull String action, @Nullable String tab) {
            if (TreeActions.OPEN.equals(action)) {
                return open(player, tab);
            }
            DestinationContext viewer = DestinationContext.of(store, ref, player);
            if (TreeActions.BACK.equals(action)) {
                TreePages.Back back = paintedBack;
                return back != null && Destinations.open(back.to(), viewer);
            }
            // The host is asked again, so a button gone since it was painted (its talent undone, its offer off sale)
            // opens nothing: the press repaints the page on what now stands.
            TreePages.Button button = TreePagePlan.pressed(
                    readButtons(TreePages.hostOf(trackId), store, ref, player), tab);
            return button != null && button.open().open(viewer, trackId);
        }

        @Override
        public void refresh(@Nonnull Player player) {
            String open = pendingOpen;
            pendingOpen = null;
            if (open != null && open(player, open)) {
                return;
            }
            if (!update(store, ref, player)) {
                reopen(player);
            }
        }

        /**
         * Open another page of this window in this one's place ({@code which}: {@link TreePagePlan#OPEN_CHOOSE} or
         * {@link TreePagePlan#OPEN_COMPARE} and its id), a hop that keeps the undo window; false when it names none.
         */
        private boolean open(@Nonnull Player player, @Nullable String which) {
            if (which == null) {
                return false;
            }
            PickPage<?> next = null;
            if (which.startsWith(TreePagePlan.OPEN_CHOOSE)) {
                String pick = which.substring(TreePagePlan.OPEN_CHOOSE.length());
                next = pick.isBlank() ? null
                        : new TrackChoosePage(playerRef, trackId, pick, openerBack, planMode, window());
            } else if (which.startsWith(TreePagePlan.OPEN_COMPARE)) {
                int slot = slotOf(which.substring(TreePagePlan.OPEN_COMPARE.length()));
                next = slot <= 0 ? null : new TrackComparePage(playerRef, trackId, slot, openerBack, window());
            }
            if (next == null) {
                return false;
            }
            hop(player, ref, store, next);
            return true;
        }

        @Override
        public void reopen(@Nonnull Player player) {
            repaint(player, ref, store);
        }

        @Override
        public void close(@Nonnull Player player) {
            player.getPageManager().setPage(ref, store, Page.None);
        }

        @Override
        public void answer() {
            TreePage.this.answer();
        }
    }
}
