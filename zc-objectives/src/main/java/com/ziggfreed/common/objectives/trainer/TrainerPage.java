package com.ziggfreed.common.objectives.trainer;

import java.util.ArrayList;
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
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.commerce.page.ConfirmArm;
import com.ziggfreed.common.npc.placement.asset.NpcPlacementAsset;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.ui.icon.IconRenderer;
import com.ziggfreed.common.ui.kit.ActionSlot;
import com.ziggfreed.common.ui.kit.DetailAction;
import com.ziggfreed.common.ui.kit.EmptyState;
import com.ziggfreed.common.ui.kit.EmptyStatePainter;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.SegmentPainter;
import com.ziggfreed.common.ui.kit.StepTilePainter;
import com.ziggfreed.common.ui.page.PagePainter;
import com.ziggfreed.common.ui.page.PagePart;
import com.ziggfreed.common.ui.toast.ToastKind;
import com.ziggfreed.common.ui.toast.ToastablePage;
import com.ziggfreed.common.util.SafeLog;

/**
 * One trainer's page (R617, R623, R1432): a grid of picture tiles on the left, one per skill it teaches about (and one
 * for each part whose entries name no skill), each tile its skill's lessons as a row of steps, learned, ready now or
 * not yet; across the top the kit's filter segments (everything, what is ready now, each category of skills where they
 * span more than one); on the right the picked skill's entries as kit cards, part by part ({@link TrainerParts}: Feats,
 * Learn, Quests, Services, or a part a mod registers, painted through the kit's {@link PagePainter} into {@code #Cards}), each
 * card its own button ({@link TrainerAction}). An entry that charges arms on its first press and acts on the second
 * ({@link ConfirmArm}), and any other click forgets the arm.
 *
 * <p>It paints {@link TrainerPagePlan} and decides nothing: what each part lists is its source's, and every press
 * acts through the service that owns it, which asks every rule again. A tile picked, an arm and a press that leaves
 * the page open repaint it in place ({@link #repaintInPlace}: the filter row, the grid and the cards cleared and
 * appended again inside their own groups, the skill's head painted over its live elements), so the grid and the cards
 * keep their scroll, and a click is answered from the plan the last paint drew. A filter is a change of view: the page
 * opens again on it, the grid at its top. Every {@code handleDataEvent} exit repaints the page, opens another or
 * itself, closes this one, or answers with an empty update.
 */
public final class TrainerPage extends ToastablePage<TrainerEventData> {

    private static final String CLOSE = "close";
    private static final String TILE = "tile";
    private static final String FILTER = "filter";

    /** The trainer's placement id, lower-cased. */
    @Nonnull private final String placementId;

    /** Two presses before a charging entry acts. Page-instance state, never persisted. */
    private final ConfirmArm arm = new ConfirmArm();

    /** The filter across the top. */
    @Nonnull private TrainerPagePlan.Filter filter = TrainerPagePlan.Filter.EVERYTHING;

    /** The tile being read; null reads the first with something ready, else the first. */
    @Nullable private String selectedTile;

    /** The plan the last build painted: every click is answered from it. */
    @Nullable private TrainerPagePlan.Plan painted;

    /** The character's entity the page was first opened at (a press F), kept for the reach check; null else. */
    @Nullable private Ref<EntityStore> npcAnchor;

    /** Whether the first build has looked at what the page was opened on. */
    private boolean anchorRead;

    TrainerPage(@Nonnull PlayerRef playerRef, @Nonnull String placementId) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, TrainerEventData.CODEC);
        this.placementId = placementId;
    }

    @Override
    protected void buildPage(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd,
            @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        try {
            paint(ref, cmd, events, store);
        } catch (Throwable t) {
            // A build never throws: the page keeps what was painted before the fault.
            SafeLog.warn("[trainer] the trainer page's build failed", t);
        }
        renderToastInto(cmd);
    }

    private void paint(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd,
            @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        cmd.append(TrainerPagePlan.DOCUMENT);
        events.addEventBinding(CustomUIEventBindingType.Activating, TrainerPagePlan.CLOSE,
                EventData.of("Action", CLOSE));
        cmd.set(TrainerPagePlan.NAME + ".TextSpans", name());
        cmd.set(TrainerPagePlan.LEAD + ".TextSpans", TrainerText.line("page.lead"));

        // The build argument is the page's anchor, the character's own entity at a press-F; the first build keeps it
        // for the reach check, since a reopen anchors the page on the player.
        Ref<EntityStore> player = playerEntityRef(ref);
        if (!anchorRead) {
            anchorRead = true;
            npcAnchor = ref.equals(player) ? null : ref;
        }
        paintBody(cmd, events, store, player);
    }

    /**
     * What a click can change, painted from a fresh plan: the filter segments into {@code #Filters}, the tiles into
     * {@code #Grid} (inside the grid's scroll group), the read skill's head, and its entries part by part into
     * {@code #Cards} (the cards' scroll group), or the empty state in the cards' place. Each host is cleared before it
     * is appended to, every element it binds is appended in the same update, and every id it sets is the document's
     * own, so it serves a build and an in-place repaint alike.
     */
    private void paintBody(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> player) {
        TrainerAt at = at(store, player);
        if (at == null) {
            painted = null;
            cmd.clear(TrainerPagePlan.FILTERS);
            cmd.clear(TrainerPagePlan.GRID);
            showEmpty(cmd, events, TrainerText.line("page.unavailable"));
            return;
        }
        TrainerPagePlan.Plan plan = TrainerPagePlan.of(at, filter, selectedTile);
        painted = plan;
        filter = plan.filter();
        paintFilters(cmd, events, plan);
        StepTilePainter.paint(cmd, events, TrainerPagePlan.GRID, TrainerPagePlan.drawn(plan),
                tile -> EventData.of("Action", TILE).append("Tile", tile.id()));
        TrainerPagePlan.Tile tile = plan.selected();
        if (tile == null) {
            showEmpty(cmd, events, plan.tiles().isEmpty() ? TrainerText.line("page.empty")
                    : TrainerText.line("filter.none"));
            return;
        }
        selectedTile = tile.key();
        cmd.set(TrainerPagePlan.PAGE_EMPTY + ".Visible", false);
        cmd.set(TrainerPagePlan.SKILL + ".Visible", true);
        cmd.set(TrainerPagePlan.CARDS + ".Visible", true);
        Picture picture = tile.picture();
        IconRenderer.applyPlainIcon(cmd, TrainerPagePlan.SKILL_PIC, picture.itemId(), picture.texturePath());
        cmd.set(TrainerPagePlan.SKILL_NAME + ".TextSpans", tile.name());
        cmd.set(TrainerPagePlan.SKILL_META + ".TextSpans", TrainerPagePlan.meta(tile));
        PagePainter.repaint(cmd, events, TrainerPagePlan.CARDS, sections(tile), playerRef);
    }

    /**
     * The filter row: everything, what is ready now (its dot lit while anything is), then each category the tiles span
     * where they span more than one, named as the skills' own pages name it; the kit's row ({@link SegmentPainter#row})
     * takes the narrow segments when the row would not hold them at the usual width.
     */
    private static void paintFilters(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull TrainerPagePlan.Plan plan) {
        List<SegmentPainter.Segment> segments = new ArrayList<>();
        segments.add(segment(plan, TrainerPagePlan.Filter.EVERYTHING, TrainerText.line("filter.all")));
        segments.add(segment(plan, TrainerPagePlan.Filter.READY_NOW, TrainerText.line("filter.ready")));
        for (String category : plan.categories()) {
            segments.add(segment(plan, new TrainerPagePlan.Filter(TrainerPagePlan.Filter.Kind.CATEGORY, category),
                    TrackText.categoryName(category)));
        }
        SegmentPainter.row(cmd, events, TrainerPagePlan.FILTERS, segments, TrainerPagePlan.FILTER_ROOM);
    }

    /** One filter's segment: on while it is the filter in force, Ready now's dot lit while anything is ready. */
    @Nonnull
    private static SegmentPainter.Segment segment(@Nonnull TrainerPagePlan.Plan plan,
            @Nonnull TrainerPagePlan.Filter filter, @Nonnull Message label) {
        EventData press = EventData.of("Action", FILTER).append("Filter", filter.word());
        if (filter.category() != null) {
            press = press.append("Category", filter.category());
        }
        return new SegmentPainter.Segment(label, filter.equals(plan.filter()),
                filter.kind() == TrainerPagePlan.Filter.Kind.READY && plan.anyReady(), press);
    }

    /**
     * The read skill's entries part by part, each part headed only when the skill holds more than one, the entry whose
     * confirm is armed reading it on its button.
     */
    @Nonnull
    private List<TrainerSection> sections(@Nonnull TrainerPagePlan.Tile tile) {
        long now = System.currentTimeMillis();
        boolean headed = tile.runs().size() > 1;
        List<TrainerSection> sections = new ArrayList<>(tile.runs().size());
        for (TrainerPagePlan.Run run : tile.runs()) {
            PagePart<?, ?> part = TrainerParts.named(run.part());
            if (part == null) {
                continue;
            }
            String armed = null;
            for (TrainerEntry entry : run.entries()) {
                if (entry.confirm() != null && arm.isArmed(TrainerPagePlan.key(run.part(), entry.id()), now)) {
                    armed = entry.id();
                }
            }
            sections.add(new TrainerSection(part, run.label(), run.entries(), armed, headed));
        }
        return sections;
    }

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull TrainerEventData data) {
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player == null) {
            answer();
            return;
        }
        String action = data.action == null ? "" : data.action;
        switch (action) {
            case TILE -> pick(data, ref, store);
            case FILTER -> {
                arm.reset();
                filter = TrainerPagePlan.Filter.of(data.filter, data.category);
                selectedTile = null;
                // REOPEN-OK: a filter, a change of view; the tiles land at their top, and the page keeps its anchor.
                player.getPageManager().openCustomPage(ref, store, this);
            }
            case TrainerParts.PRESS -> press(data, ref, store);
            default -> player.getPageManager().setPage(ref, store, Page.None);
        }
    }

    /** A tile's click: read that skill on the right, in place (the grid keeps its scroll). */
    private void pick(@Nonnull TrainerEventData data, @Nonnull Ref<EntityStore> ref,
            @Nonnull Store<EntityStore> store) {
        TrainerPagePlan.Plan plan = painted;
        TrainerPagePlan.Tile tile = plan == null ? null : plan.tile(data.tile);
        if (tile == null) {
            answer();
            return;
        }
        arm.reset();
        selectedTile = tile.key();
        repaint(ref, store);
    }

    /** A card's button: its entry's action, after a second press when it charges. */
    private void press(@Nonnull TrainerEventData data, @Nonnull Ref<EntityStore> ref,
            @Nonnull Store<EntityStore> store) {
        TrainerPagePlan.Plan plan = painted;
        TrainerPagePlan.Tile tile = plan == null ? null : plan.selected();
        TrainerEntry entry = tile == null ? null : tile.entry(data.part, data.row);
        DetailAction primary = entry == null ? null : entry.page().action(ActionSlot.PRIMARY);
        if (entry == null || entry.action() == null || primary == null || !primary.enabled()) {
            answer();
            return;
        }
        String key = TrainerPagePlan.key(data.part, entry.id());
        TrainerAt at = at(store, ref);
        TrainerResult result;
        if (at == null) {
            result = TrainerResult.toast(ToastKind.WARNING, TrainerText.line("page.unavailable"));
        } else if (!entry.fromAnywhere() && !TrainerReach.near(at)) {
            // The one reach check for every entry that acts (Learn, a respec, any service or part a mod adds),
            // asked before the arm so nothing waits on a confirm the player cannot give from here.
            arm.reset();
            result = TrainerResult.toast(ToastKind.WARNING, TrainerText.line("refused.far"));
        } else if (entry.confirm() != null && !arm.confirm(key, System.currentTimeMillis())) {
            // Armed by this press: the card's button now says what a second press does.
            repaint(ref, store);
            return;
        } else {
            try {
                result = entry.action().press(at);
            } catch (Throwable t) {
                SafeLog.warn("[trainer] a trainer's offer could not be carried out", t);
                result = TrainerResult.toast(ToastKind.ERROR, TrainerText.line("action.failed"));
            }
        }
        if (result.pageTaken()) {
            return;
        }
        if (result.toast() != null) {
            showToast(result.toast());
        }
        repaint(ref, store);
    }

    /** The trainer and the player as they stand now, or null when the placement is no longer a trainer. */
    @Nullable
    private TrainerAt at(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        NpcPlacementAsset placement = Trainers.trainer(placementId);
        UUID id = playerRef.getUuid();
        Player player = store.getComponent(ref, Player.getComponentType());
        NpcPlacementAsset.Trainer block = placement == null ? null : placement.getTrainer();
        if (block == null || player == null || id == null) {
            return null;
        }
        return new TrainerAt(placementId, placement, Trainers.npcOf(placementId), Trainers.tracksTaught(block).stream()
                .filter(def -> !TrainerTakeovers.takenOver(placementId, def.id())).toList(), store,
                ref, player, id, npcAnchor);
    }

    /** The trainer's name: its role's nameplate, else its character's, else a plain title. */
    @Nonnull
    private Message name() {
        Message name = Trainers.nameOf(placementId);
        return name != null ? name : TrainerText.line("page.title.none");
    }

    /** The empty state in the read skill's place: its head hidden and its cards cleared. */
    private static void showEmpty(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull Message line) {
        cmd.clear(TrainerPagePlan.CARDS);
        cmd.set(TrainerPagePlan.SKILL + ".Visible", false);
        cmd.set(TrainerPagePlan.CARDS + ".Visible", false);
        cmd.set(TrainerPagePlan.PAGE_EMPTY + ".Visible", true);
        EmptyStatePainter.paint(cmd, events, TrainerPagePlan.PAGE_EMPTY,
                new EmptyState(Picture.NONE, line, null, null), null);
    }

    /**
     * Repaint in place: the filter row, the grid and the cards cleared and appended again inside their own groups
     * (the grid's and the cards' scroll groups are never cleared from above), so both keep the scroll the player left
     * them at, and the skill's head painted over its live elements. Answers true always: every selector it names is the
     * document's own or inside an element this same update appends.
     */
    @Override
    protected boolean repaintInPlace(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        paintBody(cmd, events, store, playerEntityRef(ref));
        return true;
    }

    /** The answer to a click that changed the page: in place through the base, the scroll kept. */
    private void repaint(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        try {
            refresh(ref, store);
        } catch (Throwable t) {
            SafeLog.warn("[trainer] the trainer page could not repaint: " + t.getMessage());
            answer();
        }
    }

    /** An empty update, for an event nothing answered: the client always hears back. */
    private void answer() {
        sendUpdate(new UICommandBuilder(), new UIEventBuilder(), false);
    }
}
