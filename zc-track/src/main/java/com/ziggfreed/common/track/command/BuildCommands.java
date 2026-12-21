package com.ziggfreed.common.track.command;

import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.command.system.CommandContext;
import com.hypixel.hytale.server.core.command.system.arguments.system.OptionalArg;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.pick.PickService;

/** What the saved-build verbs share: the {@code --slot} they name and the wording of a refusal. */
final class BuildCommands {

    private BuildCommands() {
    }

    /** The {@code --slot} as typed, or null after refusing (none named). */
    @Nullable
    static Integer slot(@Nonnull CommandContext ctx, @Nonnull OptionalArg<Integer> slotArg) {
        Integer slot = slotArg.provided(ctx) ? slotArg.get(ctx) : null;
        if (slot == null) {
            TrackCommandMessages.refused(ctx, "build.slot.needed");
        }
        return slot;
    }

    /** Say why a save or a swap was refused: a swap's price by what the target player still lacks of it. */
    static void refused(@Nonnull CommandContext ctx, @Nonnull PickService.Result result, @Nonnull TrackDef def,
            @Nonnull TrackTarget target) {
        PickService.Status status = result.status();
        switch (status) {
            case NOT_LIVE -> TrackCommandMessages.refused(ctx, "player.offline");
            case NOTHING -> TrackCommandMessages.detail(ctx, "build.in_use", TrackText.name(def.asset()), target.name());
            case NO_LOADOUT -> {
                int open = PickService.loadouts(target.id(), def.id()).max();
                TrackCommandMessages.refused(ctx, open > 0 ? "build.no_slot" : "build.none",
                        TrackText.name(def.asset()), open);
            }
            case CANNOT_PAY -> TrackCommandMessages.refusedBecause(ctx, "build.cannot_pay",
                    TrackText.refusal(result, target.who()), TrackText.name(def.asset()), target.name());
            default -> TrackCommandMessages.refused(ctx, "build." + status.name().toLowerCase(Locale.ROOT),
                    TrackText.name(def.asset()), target.name());
        }
    }
}
