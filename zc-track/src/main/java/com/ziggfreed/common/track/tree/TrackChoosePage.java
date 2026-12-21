package com.ziggfreed.common.track.tree;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.commerce.page.ConfirmArm;
import com.ziggfreed.common.ui.kit.ActionSlot;
import com.ziggfreed.common.ui.kit.MedallionPainter;
import com.ziggfreed.common.ui.kit.SegmentPainter;
import com.ziggfreed.common.ui.kit.TierCard;
import com.ziggfreed.common.ui.kit.TierCardPainter;
import com.ziggfreed.common.ui.toast.ToastKind;
import com.ziggfreed.common.ui.toast.ToastSpec;
import com.ziggfreed.common.util.SafeLog;

/**
 * A track's Choose screen (mock 5): one choice of the tree, its faces as the kit's tier cards, opened from the track's
 * page by a choice node or its Spend, and a page of the same undo window ({@link PickPage}): it joins the track page's
 * window, so a pick made here is undone there. Its way back is the page base's one Back, to the very tree it was opened
 * from (a hop back into the window); a choose, or a choice gone since, goes back the same way, the tree told the face to
 * read. A press on a card takes that face at once (one undo); a face that charges a price arms on its first press and
 * takes on the second ({@link ConfirmArm}). Show numbers adds what each face gives to its card. Every event is answered
 * once through {@link TreeActions}.
 */
final class TrackChoosePage extends PickPage<TreeEventData> {

    static final String DOCUMENT = "Pages/ZigTrackChoosePage.ui";
    static final String CLOSE = "#CloseButton";
    static final String MEDALLION = "#Medallion";
    static final String LEAD = "#ChooseLead";
    static final String CARDS = "#ChooseCards";
    static final String NUMBERS = "#NumbersToggle";

    @Nonnull private final String trackId;
    @Nonnull private final String pickId;
    private final boolean planMode;

    /** Told the face to read (the one chosen, else the choice's) as this goes back to the tree that opened it. */
    @Nonnull private final Consumer<String> showOnTree;

    /** Shows what each face gives on its card. Page-instance state, never persisted. */
    private boolean numbers;

    /** A press that charges arms first. Page-instance state, never persisted. */
    private final ConfirmArm arm = new ConfirmArm();

    /** The next answer goes back to the tree (a face chosen, or the choice gone), reading {@link #shown}. */
    private boolean toTree;
    @Nullable private String shown;

    /** What the last build painted: every click is answered from it. */
    @Nullable private ChoosePlan.Screen painted;

    TrackChoosePage(@Nonnull PlayerRef playerRef, @Nonnull String trackId, @Nonnull String pickId, boolean planMode,
            @Nonnull Consumer<String> showOnTree, @Nullable PickWindow joining) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, TreeEventData.CODEC, joining);
        this.trackId = trackId;
        this.pickId = pickId;
        this.planMode = planMode;
        this.showOnTree = showOnTree;
        this.shown = pickId;
    }

    @Override
    protected void buildPage(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull Store<EntityStore> store) {
        try {
            paint(cmd, events);
        } catch (Throwable t) {
            // A build never throws: the page keeps what was painted before the fault.
            SafeLog.warn("[tree] the Choose screen's build failed", t);
        }
        renderToastInto(cmd);
    }

    private void paint(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events) {
        cmd.append(DOCUMENT);
        events.addEventBinding(CustomUIEventBindingType.Activating, CLOSE, EventData.of("Action", TreeActions.CLOSE));
        events.addEventBinding(CustomUIEventBindingType.Activating, NUMBERS,
                EventData.of("Action", TreeActions.TOOL).append("Tab", TreePagePlan.TOOL_NUMBERS));
        SegmentPainter.set(cmd, NUMBERS, TreeText.line("panel.numbers"), numbers, playerRef);

        UUID uuid = playerRef.getUuid();
        TrackPageRead read = uuid == null ? null : TrackPageRead.read(uuid, trackId);
        ChoosePlan.Screen screen = read == null ? null : ChoosePlan.of(read, TrackPageRead.LIVE, pickId, numbers);
        painted = screen;
        if (screen == null) {
            // The choice is gone (a face taken since, the tree changed): the next click goes back to the tree.
            toTree = true;
            cmd.set(LEAD + ".TextSpans", TreeText.line("choose.gone"));
            return;
        }
        MedallionPainter.paint(cmd, MEDALLION, screen.medallion());
        cmd.set(LEAD + ".TextSpans", screen.lead());
        Anchor row = new Anchor();
        row.setWidth(Value.of(Math.max(1, screen.cards().size() * TierCardPainter.STEP - TierCardPainter.GAP)));
        row.setHeight(Value.of(TierCardPainter.HEIGHT));
        cmd.setObject(CARDS + ".Anchor", row);
        List<TierCard> cards = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (TierCard card : screen.cards()) {
            // Armed: the card's plate says what a second press does.
            cards.add(card.go() != null && arm.isArmed(armKey(card.id()), now)
                    ? new TierCard(card.id(), card.tag(), card.title(), card.sub(), card.week(), card.paysHead(),
                            card.pays(), card.payNote(), card.mark(), TreeText.line("take.confirm"), card.tooltip(),
                            card.lock())
                    : card);
        }
        TierCardPainter.paint(cmd, events, CARDS, cards,
                card -> EventData.of("Action", TreeActions.SELECT).append("Row", card.id()));
    }

    @Nonnull
    private static String armKey(@Nonnull String face) {
        return "choose/" + face;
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
            UUID uuid = playerRef.getUuid();
            ChoosePlan.Screen screen = painted;
            if (uuid == null || screen == null) {
                return;
            }
            TierCard card = screen.cards().stream().filter(c -> c.id().equals(row)).findFirst().orElse(null);
            if (card == null || card.go() == null) {
                return;
            }
            if (screen.charging().contains(row) && !arm.confirm(armKey(row), System.currentTimeMillis())) {
                // Armed by this press: the repaint shows the card saying what a second press does.
                return;
            }
            arm.reset();
            ToastSpec toast;
            try {
                toast = TreePagePlan.take(uuid, trackId, row);
            } catch (Throwable t) {
                SafeLog.warn("[tree] a choose on the Choose screen could not be carried out", t);
                toast = ToastSpec.of(ToastKind.ERROR, TreeText.line("action.failed"));
            }
            showToast(toast);
            if (toast.kind() == ToastKind.SUCCESS) {
                // Chosen: back to the tree with the face read.
                toTree = true;
                shown = row;
            }
        }

        @Override
        public void press(@Nonnull Player player, @Nonnull ActionSlot slot) {
        }

        @Override
        public void tool(@Nonnull Player player, @Nonnull String tool) {
            arm.reset();
            if (TreePagePlan.TOOL_NUMBERS.equals(tool)) {
                numbers = !numbers;
            }
        }

        @Override
        public void refresh(@Nonnull Player player) {
            if (toTree) {
                toTree(player);
                return;
            }
            reopen(player);
        }

        /**
         * Back to the track's tree, the face shown read there: where this page's Back goes, the very tree it was opened
         * from as the player left it, a hop back into the window (and Undo last) it joined. With no way back (a chain cut
         * short), a tree of the window in this page's place, taking this page's own way back rather than one to it.
         */
        private void toTree(@Nonnull Player player) {
            showOnTree.accept(shown);
            if (goBack(ref, store)) {
                return;
            }
            handOver(() -> hop(player, ref, store, new TreePage(playerRef, trackId, TreePages.View.TREE, window())
                    .reading(shown, planMode)));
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
            TrackChoosePage.this.answer();
        }
    }

    /** An empty update, for an event nothing opened or closed for: the client always hears back. */
    private void answer() {
        sendUpdate(new UICommandBuilder(), new UIEventBuilder(), false);
    }
}
