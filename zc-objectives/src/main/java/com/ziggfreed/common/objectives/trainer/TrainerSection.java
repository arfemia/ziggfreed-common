package com.ziggfreed.common.objectives.trainer;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.ui.kit.ActionSlot;
import com.ziggfreed.common.ui.kit.DetailAction;
import com.ziggfreed.common.ui.kit.DetailView;
import com.ziggfreed.common.ui.kit.LedgerRow;
import com.ziggfreed.common.ui.kit.Pill;
import com.ziggfreed.common.ui.page.PagePart;
import com.ziggfreed.common.ui.page.PartPlan;

/**
 * One part's entries on the skill a trainer's page has picked, as its plan holds them: the part that draws them, its
 * label (its heading, shown when the skill holds more than one part, {@code headed}), its entries in the order its
 * source gave them (each one card, its button answered from this plan), and the entry whose button is armed, if one is
 * ({@code armed}: its button reads its confirm).
 */
public record TrainerSection(@Nonnull PagePart<?, ?> part, @Nonnull Message label,
        @Nonnull List<TrainerEntry> entries, @Nullable String armed, boolean headed) implements PartPlan {

    public TrainerSection {
        Objects.requireNonNull(part, "part");
        Objects.requireNonNull(label, "label");
        entries = entries == null ? List.of() : List.copyOf(entries);
    }

    /**
     * The card {@code entry} reads as: its page, with the line its row shows under its name where the row has one (on
     * a skill's own cards the skill's name says less than a row's "3 choices to make again"), its row's state word as
     * its pill when the page has none, and its main button reading its confirm while it is the one armed.
     */
    @Nonnull
    public DetailView view(@Nonnull TrainerEntry entry) {
        DetailView view = entry.page();
        LedgerRow row = entry.row();
        Message meta = row.meta() != null ? row.meta() : view.meta();
        List<Pill> badges = !view.badges().isEmpty() || row.state() == null ? view.badges()
                : List.of(Pill.of(row.state(), row.tone()));
        List<DetailAction> actions = view.actions();
        Message confirm = entry.confirm();
        if (confirm != null && entry.id().equals(armed)) {
            actions = new ArrayList<>(view.actions().size());
            for (DetailAction action : view.actions()) {
                actions.add(action.slot() != ActionSlot.PRIMARY ? action : new DetailAction(action.slot(), confirm,
                        action.look(), action.actionId(), action.destination(), action.enabled(), action.tooltip()));
            }
        }
        return new DetailView(view.picture(), view.title(), meta, view.subMeta(), badges, view.toggle(),
                view.progress(), view.progressLabel(), view.lead(), view.blocks(), actions, view.hint());
    }
}
