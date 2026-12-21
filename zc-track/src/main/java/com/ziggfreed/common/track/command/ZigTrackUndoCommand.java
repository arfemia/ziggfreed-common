package com.ziggfreed.common.track.command;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.pick.PickService;

/**
 * {@code undo [--player=<name>]}: undo an online player's latest pick still in its window (until the page it was
 * made on closes, at most {@code PickService.undoWindowMinutes()} after it was made): the slot reopens, or the take
 * is given back, and the grants are rebuilt. Left out, the sender is the player. The window's minutes ride the
 * refusal as a number; the command's description names none, since the engine's help binds no argument there.
 */
final class ZigTrackUndoCommand extends TrackTargetCommand {

    ZigTrackUndoCommand() {
        super(ZigTrackCommand.UNDO, false);
    }

    @Override
    protected void execute(@Nonnull CommandContext ctx, @Nonnull TrackTarget target) {
        PickService.Result result = PickService.undo(target.id());
        Message track = TrackText.nameOf(result.trackId());
        Message onTrack = track == null ? Msg.raw(result.trackId()) : track;
        switch (result.status()) {
            case DONE -> {
                if (result.isBatch()) {
                    // A batch (a starter build spent, remembered takes re-spent) comes back whole.
                    TrackCommandMessages.done(ctx, "undo.batch", onTrack, target.name(), result.count());
                } else {
                    TrackCommandMessages.done(ctx, "undo.done", onTrack, target.name(),
                            TrackText.pickName(result.options().isEmpty() ? result.pickId() : result.options().get(0)));
                }
            }
            case NOT_LIVE -> TrackCommandMessages.refused(ctx, "player.offline");
            case NEEDED -> {
                if (result.isBatch()) {
                    // A batch a later pick still needs stays whole, so it is worded by its count.
                    TrackCommandMessages.refused(ctx, "undo.needed.batch", target.name(), result.count(), onTrack);
                } else {
                    TrackCommandMessages.refused(ctx, "undo.needed", target.name(),
                            TrackText.pickName(result.options().isEmpty() ? result.pickId() : result.options().get(0)));
                }
            }
            // A kind respec's undo takes back what it gave: one that cannot be paid says what is still lacking.
            case CANNOT_PAY -> TrackCommandMessages.refusedBecause(ctx, "undo.cannot_pay",
                    TrackText.refusal(result, target.who()), target.name());
            default -> TrackCommandMessages.detail(ctx, "undo.none", target.name(), PickService.undoWindowMinutes());
        }
    }
}
