package com.ziggfreed.common.objectives.trainer;

import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.ui.kit.ActionLook;
import com.ziggfreed.common.ui.kit.ActionSlot;
import com.ziggfreed.common.ui.kit.DetailAction;
import com.ziggfreed.common.ui.kit.DetailView;
import com.ziggfreed.common.ui.kit.LedgerRow;

/**
 * One thing a trainer offers, as its page shows it: its row (its id, unique within its part, its name, picture, state
 * word and tone, and the line a card shows under its name), the card read for it (its Primary action is the button
 * {@code action} answers; a card with no Primary action, or one not enabled, presses nothing), and, for an action that
 * charges, {@code confirm}: the first press only arms it and the button reads this until a second press goes through
 * ({@code commerce/page/ConfirmArm}).
 *
 * <p>The page files it on the tile of the track it names ({@code track}, {@link #withTrack}), else on its part's own
 * tile; a lesson also names where it stands ({@code step}, {@link #withStep}), drawn as one step on that tile. A source
 * sets both from its own data, so a new trainer, track or kind of offer lands on the right tile with no edit here.
 *
 * <p>Every action is pressed only within the trainer's {@code Reach}, checked once by the page before it arms or
 * acts, unless {@code fromAnywhere}: an action the player may do wherever he is (the Quests part's button, which opens
 * the character's quest list; a feat's Collect, which the objective book offers anywhere too).
 */
public record TrainerEntry(@Nonnull LedgerRow row, @Nonnull DetailView page, @Nullable TrainerAction action,
        @Nullable Message confirm, boolean fromAnywhere, @Nullable String track, @Nullable TrainerStep step) {

    public TrainerEntry {
        Objects.requireNonNull(row, "row");
        Objects.requireNonNull(page, "page");
        track = track == null || track.isBlank() ? null : track.trim();
    }

    /** An entry filed under no track and drawn as no step. */
    public TrainerEntry(@Nonnull LedgerRow row, @Nonnull DetailView page, @Nullable TrainerAction action,
            @Nullable Message confirm, boolean fromAnywhere) {
        this(row, page, action, confirm, fromAnywhere, null, null);
    }

    /** An entry whose button acts on the first press, near the trainer. */
    @Nonnull
    public static TrainerEntry of(@Nonnull LedgerRow row, @Nonnull DetailView page, @Nullable TrainerAction action) {
        return new TrainerEntry(row, page, action, null, false);
    }

    /** An entry whose button charges: armed by the first press (its label {@code confirm}), near the trainer. */
    @Nonnull
    public static TrainerEntry confirmed(@Nonnull LedgerRow row, @Nonnull DetailView page,
            @Nullable TrainerAction action, @Nonnull Message confirm) {
        return new TrainerEntry(row, page, action, confirm, false);
    }

    /** An entry whose button works from anywhere (it opens another screen, or collects what is already earned). */
    @Nonnull
    public static TrainerEntry fromAnywhere(@Nonnull LedgerRow row, @Nonnull DetailView page,
            @Nullable TrainerAction action) {
        return new TrainerEntry(row, page, action, null, true);
    }

    /** This entry filed on the tile of the track {@code trackId} (null or blank: on its part's own tile). */
    @Nonnull
    public TrainerEntry withTrack(@Nullable String trackId) {
        return new TrainerEntry(row, page, action, confirm, fromAnywhere, trackId, step);
    }

    /** This entry drawn as a step on its tile, standing where {@code where} says (null: a card only). */
    @Nonnull
    public TrainerEntry withStep(@Nullable TrainerStep where) {
        return new TrainerEntry(row, page, action, confirm, fromAnywhere, track, where);
    }

    /** Whether something on it waits to be collected now: its button is a gold Collect that can be pressed. */
    public boolean collects() {
        DetailAction primary = page.action(ActionSlot.PRIMARY);
        return action != null && primary != null && primary.enabled() && primary.look() == ActionLook.COLLECT;
    }

    /** The entry's id: its row's. */
    @Nonnull
    public String id() {
        return row.id();
    }
}
