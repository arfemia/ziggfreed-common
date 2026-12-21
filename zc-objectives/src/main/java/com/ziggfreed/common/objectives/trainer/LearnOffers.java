package com.ziggfreed.common.objectives.trainer;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.commerce.page.CommerceChips;
import com.ziggfreed.common.cost.Cost;
import com.ziggfreed.common.i18n.ContentKeys;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.pick.PickService;
import com.ziggfreed.common.track.pick.PickService.Status;
import com.ziggfreed.common.track.pick.PickService.TrainerPick;
import com.ziggfreed.common.track.pick.TrackPickAsset;
import com.ziggfreed.common.track.pick.TrackPicks;
import com.ziggfreed.common.track.tree.TreeGrants;
import com.ziggfreed.common.ui.kit.ActionLook;
import com.ziggfreed.common.ui.kit.ActionSlot;
import com.ziggfreed.common.ui.kit.DetailAction;
import com.ziggfreed.common.ui.kit.DetailBlock;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.DetailView;
import com.ziggfreed.common.ui.kit.LedgerRow;
import com.ziggfreed.common.ui.kit.Mark;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.Pill;
import com.ziggfreed.common.ui.kit.Tick;
import com.ziggfreed.common.ui.kit.Tone;
import com.ziggfreed.common.ui.page.PageSection;
import com.ziggfreed.common.ui.toast.ToastKind;

/**
 * The Learn part: every pick bought outright whose {@code Where} names this trainer ({@code PickService.trainerPicks}),
 * each a lesson filed on its own track's tile and drawn there as a step ({@link TrainerStep}): learned, ready, not yet
 * or locked, with the ranks held of one learned again and again. Its card says what it gives (its grants, read where
 * the tree page reads them, {@link #gives}), what it takes (the level it opens at, its points, and its price in
 * wallets or items for the player's next rank, {@code PickService.price}), and Learn, or why it cannot be learned yet.
 * Learn takes it through {@code PickService.take} at this placement, which asks every rule again and charges the
 * price; a Learn with a price pays only on its second press ({@link TrainerEntry#confirmed}).
 */
final class LearnOffers {

    private LearnOffers() {
    }

    /** What this trainer teaches the player at {@code at}; null when it names no pick. */
    @Nullable
    static TrainerOffers offers(@Nonnull TrainerAt at, @Nullable PageSection entry) {
        List<TrainerPick> picks = PickService.trainerPicks(at.playerId(), at.placementId());
        if (picks.isEmpty()) {
            return null;
        }
        List<TrainerEntry> entries = new ArrayList<>(picks.size());
        for (TrainerPick pick : picks) {
            entries.add(entry(at.playerId(), pick));
        }
        return new TrainerOffers(TrainerText.line("part.learn"), entries);
    }

    /**
     * One pick's row and card, filed on its track's tile as one of its steps. A price {@code player} cannot pay yet
     * ticks each part met or short and its hint says what is still missing ({@code PickService.unpaid}), as the
     * track's tree page says it.
     */
    @Nonnull
    private static TrainerEntry entry(@Nonnull UUID player, @Nonnull TrainerPick pick) {
        TrackPicks.PickDef def = TrackPicks.pick(pick.pickId());
        TrackPickAsset asset = def == null ? null : def.asset();
        Message name = TrackText.pickName(pick.pickId());
        Message track = trackName(pick.trackId());
        Picture picture = asset == null ? Picture.NONE : Picture.item(asset.icon());
        TrainerStep step = step(pick);
        Tone tone = tone(step);
        Message word = word(pick, step);
        Cost price = PickService.price(pick.pickId(), pick.taken());
        // What is still missing only while the price is what holds it back, so a plain price is listed unticked.
        Cost unpaid = pick.status() == Status.CANNOT_PAY
                ? PickService.unpaid(player, pick.pickId(), pick.taken()) : null;
        List<DetailLine> priceLines = CommerceChips.priceLines(price, unpaid, null);
        // A lesson open from the first level says only its track: "level 1" tells the player nothing. The row carries
        // no value: the card's own blocks say what it takes.
        Message meta = pick.opensAt() > 1 ? TrainerText.line("learn.meta", track, pick.opensAt()) : track;
        LedgerRow row = new LedgerRow(pick.pickId(), name, meta, picture, tone, word, null, null, Mark.NONE,
                pick.learned());

        List<DetailBlock> blocks = new ArrayList<>(2);
        DetailBlock gives = gives(asset, pick);
        if (gives != null) {
            blocks.add(gives);
        }
        List<DetailAction> actions = new ArrayList<>(1);
        Message hint = null;
        if (!step.learned()) {
            // What it takes and the button only while there is something left to learn: a lesson learned as often as
            // it may be shows what it gives and its Learned pill.
            blocks.add(new DetailBlock("needs", TrainerText.line("learn.block"),
                    repeats(pick) ? TrainerText.line("learn.block.rank", pick.taken() + 1) : null,
                    needs(pick, track, priceLines)));
            boolean learnable = pick.status() == Status.DONE;
            actions.add(new DetailAction(ActionSlot.PRIMARY, repeats(pick)
                    ? TrainerText.line("learn.action.rank", pick.taken() + 1) : TrainerText.line("learn.action"),
                    ActionLook.NORMAL, "learn", null, learnable, null));
            hint = learnable ? null : TrackText.refusal(pick.status(), pick.opensAt(), track, unpaid);
        }
        DetailView page = new DetailView(picture, name, meta, null, List.of(Pill.of(word, tone)), null, null, null,
                flavor(asset), blocks, actions, hint);
        String trackId = pick.trackId();
        String pickId = pick.pickId();
        // A Learn that charges a price arms on its first press and pays on the second: a respec keeps what a trainer
        // taught, so only the undo window would give back a misclick. Decided from the price itself, never its
        // rendered lines, so a line that fails to render never lets a charge through on one press.
        TrainerEntry entry = price.isFree()
                ? TrainerEntry.of(row, page, at -> learn(at, trackId, pickId))
                : TrainerEntry.confirmed(row, page, at -> learn(at, trackId, pickId),
                        TrainerText.line("learn.confirm"));
        return entry.withTrack(trackId).withStep(step);
    }

    /** What learning the pick takes: the level it opens at, its points or that it is free, its price, its ranks. */
    @Nonnull
    private static List<DetailLine> needs(@Nonnull TrainerPick pick, @Nonnull Message track,
            @Nonnull List<DetailLine> price) {
        List<DetailLine> needs = new ArrayList<>();
        if (pick.opensAt() > 1) {
            needs.add(new DetailLine(Picture.NONE, TrainerText.line("learn.need.level", pick.opensAt(), track), null,
                    null, pick.level() >= pick.opensAt() ? Tick.DONE : Tick.LOCKED, null, false));
        }
        if (pick.costPoints() > 0) {
            needs.add(DetailLine.of(Picture.NONE,
                    TrainerText.line("learn.need.points", pick.costPoints(), costName(pick))));
        } else if (price.isEmpty()) {
            needs.add(DetailLine.of(Picture.NONE, TrainerText.line("learn.need.free")));
        }
        needs.addAll(price);
        if (pick.max() > 1 && pick.max() != Integer.MAX_VALUE) {
            needs.add(DetailLine.of(Picture.NONE, TrainerText.line("learn.taken", pick.taken(), pick.max())));
        }
        return needs;
    }

    /**
     * What the pick gives, read from its grants where the tree page reads them ({@code TreeGrants.lines}, a stat's
     * amount on the stat's own name): for a lesson learned once, what it gives; for one learned again and again, all it
     * gives at its next rank (at the rank held, once it is learned as often as it may be), the rank named beside the
     * label. Null when its grants say nothing, so the block hides. The one place a lesson's figures are read: a richer
     * reading of a pick's data (an ability's own numbers) is handed in here and shows on every lesson's card.
     */
    @Nullable
    private static DetailBlock gives(@Nullable TrackPickAsset asset, @Nonnull TrainerPick pick) {
        if (asset == null) {
            return null;
        }
        boolean repeats = repeats(pick);
        int rank = !repeats ? 1 : pick.learned() ? pick.taken() : pick.taken() + 1;
        List<Message> said = TreeGrants.lines(asset.grants(), rank);
        if (said.isEmpty()) {
            return null;
        }
        List<DetailLine> lines = new ArrayList<>(said.size());
        for (Message line : said) {
            lines.add(DetailLine.of(Picture.NONE, line));
        }
        return new DetailBlock("gives", TrainerText.line("learn.gives"),
                repeats ? TrainerText.line("learn.gives.rank", rank) : null, lines);
    }

    /** Take the pick at this trainer, and say what happened. */
    @Nonnull
    private static TrainerResult learn(@Nonnull TrainerAt at, @Nonnull String trackId, @Nonnull String pickId) {
        PickService.Result result = PickService.take(at.playerId(), trackId, pickId, at.placementId());
        if (result.done()) {
            return TrainerResult.toast(ToastKind.SUCCESS, TrainerText.line("learn.done", TrackText.pickName(pickId)));
        }
        TrackPicks.PickDef def = TrackPicks.pick(pickId);
        int opensAt = def == null ? 1 : def.asset().opensAt();
        return TrainerResult.toast(ToastKind.WARNING,
                TrackText.refusal(result, opensAt, trackName(trackId)));
    }

    /**
     * Where the pick stands as a step: learned as often as it may be, ready, not yet (a level, points or a price still
     * to reach, or a moment it cannot be taken in), or locked behind something else; with the ranks held of one learned
     * again and again.
     */
    @Nonnull
    static TrainerStep step(@Nonnull TrainerPick pick) {
        TrainerStep.State state = switch (pick.status()) {
            case MAXED -> TrainerStep.State.LEARNED;
            case DONE -> TrainerStep.State.READY;
            case NOT_OPEN, NO_POINTS, CANNOT_PAY, SPEND_CAP, IN_COMBAT, IN_ENCOUNTER -> TrainerStep.State.LATER;
            default -> TrainerStep.State.LOCKED;
        };
        return new TrainerStep(state, repeats(pick) ? pick.taken() : 0, pick.opensAt(), pick.level());
    }

    /** Whether the pick is learned again and again (each rank its own price). */
    private static boolean repeats(@Nonnull TrainerPick pick) {
        return pick.max() > 1;
    }

    /** The card's tone: learned, ready, held at a rank, or held back. */
    @Nonnull
    private static Tone tone(@Nonnull TrainerStep step) {
        return switch (step.state()) {
            case LEARNED -> Tone.DONE;
            case READY -> Tone.AVAILABLE;
            default -> step.ranks() > 0 ? Tone.DONE : Tone.BLOCKED;
        };
    }

    /** The card's state word: the rank held of a lesson learned again and again, else where it stands. */
    @Nonnull
    private static Message word(@Nonnull TrainerPick pick, @Nonnull TrainerStep step) {
        if (step.ranks() > 0 && !step.learned()) {
            return TrainerText.line("learn.state.rank", step.ranks());
        }
        return switch (pick.status()) {
            case MAXED -> TrainerText.line("learn.state.learned");
            case DONE -> TrainerText.line("learn.state.learn");
            case NOT_OPEN -> TrainerText.line("learn.state.level", pick.opensAt());
            case NO_POINTS, CANNOT_PAY, SPEND_CAP, IN_COMBAT, IN_ENCOUNTER -> TrainerText.line("learn.state.later");
            default -> TrainerText.line("learn.state.locked");
        };
    }

    /** What the track {@code trackId} is called, else its id. */
    @Nonnull
    static Message trackName(@Nonnull String trackId) {
        Message name = TrackText.nameOf(trackId);
        return name != null ? name : Msg.raw(trackId);
    }

    /** The track whose points the pick spends: its Cost's own, else its own track. */
    @Nonnull
    private static Message costName(@Nonnull TrainerPick pick) {
        return trackName(pick.costTrack() != null ? pick.costTrack() : pick.trackId());
    }

    /** The pick's description, when its file names one. */
    @Nullable
    private static Message flavor(@Nullable TrackPickAsset asset) {
        String key = asset == null || asset.getText() == null ? null : asset.getText().getFlavorKey();
        return key == null || key.isBlank() ? null : ContentKeys.tr(key.trim());
    }
}
