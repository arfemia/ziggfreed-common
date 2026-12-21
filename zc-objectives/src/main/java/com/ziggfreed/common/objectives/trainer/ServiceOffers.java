package com.ziggfreed.common.objectives.trainer;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.commerce.page.CommerceChips;
import com.ziggfreed.common.cost.Cost;
import com.ziggfreed.common.i18n.ContentKeys;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.pick.PickPayments;
import com.ziggfreed.common.track.pick.PickService;
import com.ziggfreed.common.track.pick.PickService.Status;
import com.ziggfreed.common.track.pick.TrackPickRespecAsset;
import com.ziggfreed.common.track.pick.TrackPickRespecConfig;
import com.ziggfreed.common.ui.kit.ActionLook;
import com.ziggfreed.common.ui.kit.ActionSlot;
import com.ziggfreed.common.ui.kit.DetailAction;
import com.ziggfreed.common.ui.kit.DetailBlock;
import com.ziggfreed.common.ui.kit.DetailLine;
import com.ziggfreed.common.ui.kit.DetailView;
import com.ziggfreed.common.ui.kit.LedgerRow;
import com.ziggfreed.common.ui.kit.Mark;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.Tone;
import com.ziggfreed.common.ui.page.PageSection;
import com.ziggfreed.common.ui.toast.ToastKind;

/**
 * The Services part: for each track the trainer teaches, a respec priced in the track's own {@code Respec.Cost}
 * (else its category's, else free; any wallet or item, paid {@code Respec.PerLevel} times per level of the player's
 * best level, R651, R665: {@code PickService.respecPrice}), which arms on its first press and charges on the second
 * ({@code PickService.buyRespec}, refused in combat or mid-encounter, which keeps what a trainer taught and gives
 * the receipt back if the clearing cannot be kept), only within the trainer's {@code Reach} ({@link TrainerReach});
 * then what every {@link TrainerServices} entry offers for that track (the library's prestige, re-spend of what a
 * prestige put aside and suggested build, {@link ClimbServices}, or a mod's own in their place or beside them), each
 * shown only where it can do something for this player, each filed on its track's tile; a respec of a kind of pick
 * spans every track, so it files on the part's own tile. Every refusal and every respec result reads as the track's
 * tree page says it ({@code TrackText.refusal}, {@code TrackText.respecLine}).
 */
final class ServiceOffers {

    private ServiceOffers() {
    }

    /**
     * The services for every track the trainer teaches, then every respec of a kind of pick whose {@code Where} names
     * this trainer; null when there is none.
     */
    @Nullable
    static TrainerOffers offers(@Nonnull TrainerAt at, @Nullable PageSection entry) {
        List<TrainerEntry> entries = new ArrayList<>();
        for (TrackDef track : at.tracks()) {
            // Filed here, once, on the track they serve, so every service (a mod's own included) sits on its track's
            // tile beside its lessons with no word from the service.
            entries.add(respec(at, track).withTrack(track.id()));
            for (TrainerEntry service : TrainerServices.entries(at, track)) {
                entries.add(service.withTrack(track.id()));
            }
        }
        for (TrackPickRespecAsset respec : TrackPickRespecConfig.getInstance().liveRespecs()) {
            if (respec.placements().contains(TrackKey.normalize(at.placementId()))) {
                entries.add(kindRespec(at, respec));
            }
        }
        return entries.isEmpty() ? null : new TrainerOffers(TrainerText.line("part.services"), entries);
    }

    /**
     * A respec of a kind of pick ({@code PickService.respecKind}): what it clears on every track, its fee, what it gives
     * back now (each cleared take's price today at its shares), and Reset, which asks to be pressed twice.
     */
    @Nonnull
    private static TrainerEntry kindRespec(@Nonnull TrainerAt at, @Nonnull TrackPickRespecAsset respec) {
        String respecId = respec.getId();
        Message name = TrackText.respecName(respec);
        int clears = PickService.respecKindClears(at.playerId(), respecId);
        boolean ready = clears > 0;
        Cost fee = PickService.respecKindFee(respecId);
        Cost unpaid = shortOf(at, fee);
        List<DetailLine> price = CommerceChips.priceLines(fee, unpaid, null);
        List<DetailLine> back = CommerceChips.priceLines(PickService.respecKindRefund(at.playerId(), respecId));
        Message value = price.isEmpty() ? TrainerText.line("service.respec.free")
                : price.size() == 1 ? price.get(0).text() : null;
        Picture picture = Picture.item(respec.icon());
        LedgerRow row = new LedgerRow("respec_kind/" + TrackKey.normalize(respecId), name,
                ready ? TrainerText.line("service.respec_kind.meta", clears)
                        : TrainerText.line("service.respec.meta.none"),
                picture, ready ? Tone.AVAILABLE : Tone.NEUTRAL,
                ready ? TrainerText.line("service.state.ready") : null, value, null, Mark.NONE, !ready);
        DetailAction reset = new DetailAction(ActionSlot.PRIMARY, TrainerText.line("service.respec.action"),
                ActionLook.DANGER, "respec", null, ready, null);
        List<DetailLine> priceBlock = price.isEmpty()
                ? List.of(DetailLine.of(Picture.NONE, TrainerText.line("service.respec.free"))) : price;
        List<DetailLine> backBlock = back.isEmpty()
                ? List.of(DetailLine.of(Picture.NONE, TrainerText.line("service.respec_kind.back.none"))) : back;
        Message lead = respec.flavorKey() != null ? ContentKeys.tr(respec.flavorKey())
                : TrainerText.line("service.respec_kind.lead");
        DetailView page = new DetailView(picture, name, null, null, List.of(), null, null, null, lead,
                List.of(new DetailBlock("price", TrainerText.line("service.respec.price"), null, priceBlock),
                        new DetailBlock("back", TrainerText.line("service.respec_kind.back"), null, backBlock)),
                List.of(reset), !ready ? TrackText.respecKindLine(Status.NOTHING, 0, name)
                        : unpaid != null ? TrackText.cannotPay(unpaid) : null);
        return TrainerEntry.confirmed(row, page, pressed -> buyKind(pressed, respecId, name),
                TrainerText.line("service.respec.confirm"));
    }

    /** Run the respec of a kind for the player at this trainer, and say what it did. */
    @Nonnull
    private static TrainerResult buyKind(@Nonnull TrainerAt at, @Nonnull String respecId, @Nonnull Message name) {
        PickService.Result result = PickService.respecKind(at.playerId(), respecId, at.placementId());
        return TrainerResult.toast(result.done() ? ToastKind.SUCCESS : ToastKind.WARNING,
                TrackText.respecKindLine(result, name));
    }

    /** The respec of {@code track}: what it clears, what it costs, and Reset, which asks to be pressed twice. */
    @Nonnull
    private static TrainerEntry respec(@Nonnull TrainerAt at, @Nonnull TrackDef track) {
        Message name = TrackText.name(track.asset());
        int clears = PickService.respecClears(at.playerId(), track.id());
        boolean ready = clears > 0;
        Cost fee = PickService.respecPrice(at.playerId(), track.id());
        Cost unpaid = shortOf(at, fee);
        List<DetailLine> price = CommerceChips.priceLines(fee, unpaid, null);
        Message value = price.isEmpty() ? TrainerText.line("service.respec.free")
                : price.size() == 1 ? price.get(0).text() : null;
        Picture picture = Picture.item(track.asset().icon());
        Message title = TrainerText.line("service.respec.title", name);
        LedgerRow row = new LedgerRow("respec/" + track.id(), title,
                ready ? TrainerText.line("service.respec.meta", clears) : TrainerText.line("service.respec.meta.none"),
                picture, ready ? Tone.AVAILABLE : Tone.NEUTRAL,
                ready ? TrainerText.line("service.state.ready") : null, value, null, Mark.NONE, !ready);
        DetailAction reset = new DetailAction(ActionSlot.PRIMARY, TrainerText.line("service.respec.action"),
                ActionLook.DANGER, "respec", null, ready, null);
        List<DetailLine> priceBlock = price.isEmpty()
                ? List.of(DetailLine.of(Picture.NONE, TrainerText.line("service.respec.free"))) : price;
        DetailView page = new DetailView(picture, title, name, null, List.of(), null, null, null,
                TrainerText.line("service.respec.lead", name),
                List.of(new DetailBlock("price", TrainerText.line("service.respec.price"), null, priceBlock)),
                List.of(reset), !ready ? TrackText.respecLine(Status.NOTHING, 0, name)
                        : unpaid != null ? TrackText.cannotPay(unpaid) : null);
        String trackId = track.id();
        return TrainerEntry.confirmed(row, page, pressed -> buy(pressed, trackId),
                TrainerText.line("service.respec.confirm"));
    }

    /**
     * What the player at {@code at} still lacks of a respec's {@code fee} ({@code PickPayments.unpaid}), for its price
     * lines to tick each part met or short and its hint to say what is missing; null while they can pay it (or cannot
     * be read), so a price within reach lists unticked, as a lesson's does.
     */
    @Nullable
    private static Cost shortOf(@Nonnull TrainerAt at, @Nonnull Cost fee) {
        Cost unpaid = PickPayments.unpaid(at.playerId(), fee);
        return unpaid.isFree() ? null : unpaid;
    }

    /** Charge the respec and clear the track's picks; say what happened as every page that offers one says it. */
    @Nonnull
    private static TrainerResult buy(@Nonnull TrainerAt at, @Nonnull String trackId) {
        PickService.Result result = PickService.buyRespec(at.playerId(), trackId);
        return TrainerResult.toast(result.done() ? ToastKind.SUCCESS : ToastKind.WARNING,
                TrackText.respecLine(result, LearnOffers.trackName(trackId)));
    }
}
