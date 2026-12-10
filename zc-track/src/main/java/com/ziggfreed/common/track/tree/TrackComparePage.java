package com.ziggfreed.common.track.tree;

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
import com.ziggfreed.common.ui.ZigRichButton;
import com.ziggfreed.common.ui.kit.ActionSlot;
import com.ziggfreed.common.ui.kit.DetailPainter;
import com.ziggfreed.common.ui.kit.Hero;
import com.ziggfreed.common.ui.kit.HeroPainter;
import com.ziggfreed.common.ui.kit.TreeBoardPainter;
import com.ziggfreed.common.ui.toast.ToastKind;
import com.ziggfreed.common.ui.toast.ToastSpec;
import com.ziggfreed.common.util.SafeLog;

/**
 * A track's Compare (mock 6): the build in use beside a saved build, opened from the track page's build tiles or its
 * Compare, and a page of the same undo window ({@link PickPage}): it joins the track page's window and goes back to the
 * tree by a hop. One screen does three jobs: it compares; Use build N swaps to it ({@code PickService.swapLoadout},
 * refused in combat or in a run as ever), asking twice when the warning on the screen says picks in use would be lost
 * (and then swapping anyway, which is what the warning asked); Save to the build in use first writes the picks in use
 * over it; Save the one in use as build N replaces build N, asking twice. A swap or a save as build N goes back to the
 * tree; a save first stays to compare again. Every event is answered once through {@link TreeActions}.
 */
final class TrackComparePage extends PickPage<TreeEventData> {

    static final String DOCUMENT = "Pages/ZigTrackComparePage.ui";
    static final String CLOSE = "#CloseButton";
    static final String LEFT_HEAD = "#LeftHead";
    static final String LEFT_STATE = "#LeftState";
    static final String LEFT_BOARD = "#LeftBoard";
    static final String RIGHT_HEAD = "#RightHead";
    static final String RIGHT_STATE = "#RightState";
    static final String RIGHT_BOARD = "#RightBoard";
    static final String CHANGES_HEAD = "#ChangesHead";
    static final String CHANGES = "#Changes";
    static final String SAME = "#CompareSame";
    static final String ONLY_RIGHT_HEAD = "#OnlyRightHead";
    static final String ONLY_RIGHT = "#OnlyRight";
    static final String ONLY_LEFT_HEAD = "#OnlyLeftHead";
    static final String ONLY_LEFT = "#OnlyLeft";
    static final String WARN = "#CompareWarn";
    static final String WARN_LINE = "#CompareWarnLine";
    static final String USE = "#UseButton";
    static final String USE_PRICE = "#UsePrice";
    static final String BACK = "#BackButton";
    static final String SAVE_FIRST = "#SaveFirstButton";
    static final String SAVE_HERE = "#SaveHereButton";

    private static final String USE_KEY = "use";
    private static final String SAVE_HERE_KEY = "save";

    @Nonnull private final String trackId;
    private final int slot;
    @Nullable private final TreePages.Back back;

    /** The use (when it would lose picks) and the save over build N arm first. Page-instance state. */
    private final ConfirmArm arm = new ConfirmArm();

    /** The next answer goes back to the tree (a swap made, the one in use saved as build N, or nothing to read). */
    private boolean toTree;

    /** What the last build painted: every click is answered from it. */
    @Nullable private ComparePlan.Builds painted;

    TrackComparePage(@Nonnull PlayerRef playerRef, @Nonnull String trackId, int slot, @Nullable TreePages.Back back,
            @Nullable PickWindow joining) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, TreeEventData.CODEC, joining);
        this.trackId = trackId;
        this.slot = slot;
        this.back = back;
    }

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull Store<EntityStore> store) {
        try {
            paint(cmd, events);
        } catch (Throwable t) {
            // A build never throws: the page keeps what was painted before the fault.
            SafeLog.warn("[tree] the Compare page's build failed", t);
        }
        renderToastInto(cmd);
    }

    private void paint(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events) {
        cmd.append(DOCUMENT);
        events.addEventBinding(CustomUIEventBindingType.Activating, CLOSE, EventData.of("Action", TreeActions.CLOSE));
        events.addEventBinding(CustomUIEventBindingType.Activating, USE, EventData.of("Action", TreeActions.PRIMARY));
        events.addEventBinding(CustomUIEventBindingType.Activating, SAVE_FIRST,
                EventData.of("Action", TreeActions.SECONDARY));
        events.addEventBinding(CustomUIEventBindingType.Activating, SAVE_HERE,
                EventData.of("Action", TreeActions.DANGER));
        events.addEventBinding(CustomUIEventBindingType.Activating, BACK, EventData.of("Action", TreeActions.BACK));
        ZigRichButton.text(cmd, BACK, TreeText.line("choose.back"));
        HeroPainter.paint(cmd, new Hero(null, TreeText.line("compare.headline"), TreePagePlan.trackName(trackId),
                null));

        UUID uuid = playerRef.getUuid();
        TrackPageRead read = uuid == null ? null : TrackPageRead.read(uuid, trackId);
        ComparePlan.Builds builds = uuid == null ? null : ComparePlan.Builds.read(uuid, trackId, slot);
        ComparePlan.Screen screen = read == null || builds == null ? null
                : ComparePlan.of(read, TrackPageRead.LIVE, builds);
        painted = screen == null ? null : builds;
        if (screen == null) {
            // Nothing to compare (no tree, the build closed): the next click goes back to the tree.
            toTree = true;
            return;
        }
        paintScreen(cmd, events, screen);
    }

    /**
     * A press that stays on Compare (an arm, a save to the build in use first) answered in place: the two builds, what
     * changes, the warning and the buttons' words read and painted again, each board cleared and drawn again inside its
     * own scroll group, so the columns keep where the player scrolled them. The buttons were bound once in the build and
     * the boards are read only, so nothing is bound here. False when the last build painted nothing to compare, or there
     * is nothing to compare now: the base then reopens the page.
     */
    @Override
    protected boolean repaintInPlace(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        UUID uuid = playerRef.getUuid();
        if (painted == null || uuid == null) {
            return false;
        }
        TrackPageRead read = TrackPageRead.read(uuid, trackId);
        ComparePlan.Builds builds = ComparePlan.Builds.read(uuid, trackId, slot);
        ComparePlan.Screen screen = read == null || builds == null ? null
                : ComparePlan.of(read, TrackPageRead.LIVE, builds);
        if (screen == null) {
            return false;
        }
        paintScreen(cmd, events, screen);
        painted = builds;
        return true;
    }

    /** Everything a build reads off the two builds, every leaf set both ways so a partial update repaints it clean. */
    private void paintScreen(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull ComparePlan.Screen screen) {
        cmd.set(LEFT_HEAD + ".TextSpans", screen.leftHead());
        cmd.set(LEFT_STATE + ".TextSpans", screen.leftState());
        TreeBoardPainter.paint(cmd, events, LEFT_BOARD, screen.left(), ComparePlan.SIZE, TreeBoardPainter.READ_ONLY,
                playerRef);
        cmd.set(RIGHT_HEAD + ".TextSpans", screen.rightHead());
        cmd.set(RIGHT_STATE + ".TextSpans", screen.rightState());
        TreeBoardPainter.paint(cmd, events, RIGHT_BOARD, screen.right(), ComparePlan.SIZE, TreeBoardPainter.READ_ONLY,
                playerRef);
        cmd.set(CHANGES_HEAD + ".TextSpans", TreeText.line("compare.changes"));
        DetailPainter.lines(cmd, events, CHANGES, screen.changes(), line -> null);
        optional(cmd, SAME, screen.same());
        optional(cmd, ONLY_RIGHT_HEAD, screen.onlyRight() == null ? null : TreeText.line("compare.only.right", slot));
        optional(cmd, ONLY_RIGHT, screen.onlyRight());
        optional(cmd, ONLY_LEFT_HEAD, screen.onlyLeft() == null ? null : TreeText.line("compare.only.left"));
        optional(cmd, ONLY_LEFT, screen.onlyLeft());
        cmd.set(WARN + ".Visible", screen.warning() != null);
        if (screen.warning() != null) {
            cmd.set(WARN_LINE + ".TextSpans", screen.warning());
        }
        long now = System.currentTimeMillis();
        ZigRichButton.text(cmd, USE, arm.isArmed(USE_KEY, now) ? TreeText.line("take.confirm") : screen.use());
        optional(cmd, USE_PRICE, screen.price());
        cmd.set(SAVE_FIRST + ".Visible", screen.saveFirst() != null);
        if (screen.saveFirst() != null) {
            ZigRichButton.text(cmd, SAVE_FIRST, screen.saveFirst());
        }
        ZigRichButton.text(cmd, SAVE_HERE, arm.isArmed(SAVE_HERE_KEY, now)
                ? TreeText.line("compare.save.confirm", slot) : screen.saveHere());
    }

    private static void optional(@Nonnull UICommandBuilder cmd, @Nonnull String label, @Nullable Message text) {
        if (text != null) {
            cmd.set(label + ".TextSpans", text);
        }
        cmd.set(label + ".Visible", text != null);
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
        public void tab(@Nonnull Player player, @Nonnull String tab) {
        }

        @Override
        public void select(@Nonnull Player player, @Nonnull String row) {
        }

        @Override
        public void press(@Nonnull Player player, @Nonnull ActionSlot slotPressed) {
            UUID uuid = playerRef.getUuid();
            ComparePlan.Builds builds = painted;
            if (uuid == null || builds == null) {
                return;
            }
            long now = System.currentTimeMillis();
            ToastSpec toast = null;
            try {
                if (slotPressed == ActionSlot.PRIMARY) {
                    boolean losing = builds.unsaved() || builds.changed();
                    if (losing && !arm.confirm(USE_KEY, now)) {
                        // Armed: the warning on the screen is the question, a second press the answer.
                        return;
                    }
                    arm.reset();
                    toast = TreePagePlan.swap(uuid, trackId, slot, true);
                    toTree = toast != null && toast.kind() == ToastKind.SUCCESS;
                } else if (slotPressed == ActionSlot.SECONDARY) {
                    arm.reset();
                    if (builds.active() > 0) {
                        toast = TreePagePlan.save(uuid, trackId, builds.active());
                    }
                } else if (slotPressed == ActionSlot.DANGER) {
                    if (!arm.confirm(SAVE_HERE_KEY, now)) {
                        return;
                    }
                    arm.reset();
                    toast = TreePagePlan.save(uuid, trackId, slot);
                    toTree = toast.kind() == ToastKind.SUCCESS;
                }
            } catch (Throwable t) {
                SafeLog.warn("[tree] a press on the Compare page could not be carried out", t);
                toast = ToastSpec.of(ToastKind.ERROR, TreeText.line("action.failed"));
            }
            if (toast != null) {
                showToast(toast);
            }
        }

        @Override
        public boolean leave(@Nonnull Player player, @Nonnull String action, @Nullable String tab) {
            if (!TreeActions.BACK.equals(action)) {
                return false;
            }
            toTree(player);
            return true;
        }

        @Override
        public void refresh(@Nonnull Player player) {
            if (toTree) {
                toTree(player);
                return;
            }
            reopen(player);
        }

        /** Back to the track's tree: a hop, so the window stays open. */
        private void toTree(@Nonnull Player player) {
            hop(player, ref, store, new TreePage(playerRef, trackId, TreePages.View.TREE, back, window()));
        }

        /** The page's own repaint, through its base's ({@link PickPage#repaint}): in place where it can, the window kept. */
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
            TrackComparePage.this.answer();
        }
    }

    /** An empty update, for an event nothing opened or closed for: the client always hears back. */
    private void answer() {
        sendUpdate(new UICommandBuilder(), new UIEventBuilder(), false);
    }
}
