package com.ziggfreed.common.objectives.trainer;

import java.util.List;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.pick.PickService;
import com.ziggfreed.common.track.pick.TrackPicks;
import com.ziggfreed.common.track.stance.StancePages;
import com.ziggfreed.common.track.stance.Stances;
import com.ziggfreed.common.track.stance.TrackStanceAsset;
import com.ziggfreed.common.track.stance.TrackStanceConfig;
import com.ziggfreed.common.ui.kit.ActionLook;
import com.ziggfreed.common.ui.kit.ActionSlot;
import com.ziggfreed.common.ui.kit.DetailAction;
import com.ziggfreed.common.ui.kit.DetailView;
import com.ziggfreed.common.ui.kit.LedgerRow;
import com.ziggfreed.common.ui.kit.Mark;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.Tone;
import com.ziggfreed.common.ui.toast.ToastKind;

/**
 * The library's trainer service for stances (MR-Z1): a track whose picks join a stance this trainer holds and releases
 * faces at ({@code Stances.here}), where the player owns one of those picks, gets one entry that opens the stance
 * screen at this trainer. Shown only where it can do something, so a player with no stance pick sees nothing; holds and
 * releases there are made at this trainer, so it is pressed only within the trainer's Reach. Registered by
 * {@link TrainerServices#registerBuiltIns}; a mod replaces it under its id.
 */
final class StanceOffers {

    /** The service, as the library offers it. */
    static final TrainerServices.TrainerService SERVICE = StanceOffers::entries;

    private StanceOffers() {
    }

    /** The stance screen's entry for {@code track}, while the player owns a pick of a stance held at this trainer. */
    @Nonnull
    private static List<TrainerEntry> entries(@Nonnull TrainerAt at, @Nonnull TrackDef track) {
        if (!ownsStancePickHere(at, track)) {
            return List.of();
        }
        Message name = TrackText.name(track.asset());
        Picture picture = Picture.item(track.asset().icon());
        Message title = TrainerText.line("service.stances.title", name);
        LedgerRow row = new LedgerRow("stances/" + track.id(), title, TrainerText.line("service.stances.meta"),
                picture, Tone.AVAILABLE, TrainerText.line("service.state.ready"), null, null, Mark.NONE, false);
        DetailAction action = new DetailAction(ActionSlot.PRIMARY, TrainerText.line("service.stances.action"),
                ActionLook.NORMAL, "stances", null, true, null);
        DetailView page = new DetailView(picture, title, name, null, List.of(), null, null, null,
                TrainerText.line("service.stances.lead", name), List.of(), List.of(action), null);
        return List.of(TrainerEntry.of(row, page, StanceOffers::open));
    }

    /** Is some live stance held at this trainer, and does the player own a pick of {@code track} that joins it? */
    private static boolean ownsStancePickHere(@Nonnull TrainerAt at, @Nonnull TrackDef track) {
        for (TrackStanceAsset stance : TrackStanceConfig.getInstance().liveStances()) {
            if (!Stances.here(stance, at.placementId())) {
                continue;
            }
            String stanceId = TrackKey.normalize(stance.getId());
            for (TrackPicks.PickDef pick : TrackPicks.onTrack(track.id())) {
                String joins = pick.asset().stanceId();
                if (joins != null && TrackKey.normalize(joins).equals(stanceId)
                        && PickService.count(at.playerId(), track.id(), pick.id()) > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Open the stance screen at this trainer. */
    @Nonnull
    private static TrainerResult open(@Nonnull TrainerAt at) {
        if (StancePages.open(null, at.placementId(), at.store(), at.ref(), at.player())) {
            return TrainerResult.TAKEN;
        }
        return TrainerResult.toast(ToastKind.WARNING, TrainerText.line("service.stances.refused"));
    }
}
