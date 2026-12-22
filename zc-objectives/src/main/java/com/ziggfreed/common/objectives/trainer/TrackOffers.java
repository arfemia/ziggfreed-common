package com.ziggfreed.common.objectives.trainer;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.commerce.fold.CommerceCatalogs;
import com.ziggfreed.common.commerce.fold.CommerceEngines;
import com.ziggfreed.common.commerce.fold.ShopEntryOffer;
import com.ziggfreed.common.commerce.page.CommerceChips;
import com.ziggfreed.common.commerce.page.CommercePages;
import com.ziggfreed.common.commerce.page.CommerceRefusals;
import com.ziggfreed.common.commerce.page.CommerceText;
import com.ziggfreed.common.commerce.page.ShopStatuses;
import com.ziggfreed.common.cost.Cost;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.shop.ShopEngine;
import com.ziggfreed.common.shop.asset.ShopEntryAsset;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackText;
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
import com.ziggfreed.common.ui.kit.Tone;
import com.ziggfreed.common.ui.toast.ToastKind;
import com.ziggfreed.common.ui.toast.ToastSpec;
import com.ziggfreed.common.util.SafeLog;

/**
 * The offers a track's trainer sells: every shop offer tagged {@value #TAG_PREFIX}{@code <track id>} in its
 * {@code Listing.Tags}, each listed beside the trainer's other services ({@link TrainerServices#OFFERS}) and bought
 * through the shop engine itself ({@code CommerceEngines.shops()}), so a price, a limit, a gate and a reward are the
 * storefront page's own and a player who buys here and on the page is counted once. There is no second engine:
 * this class only lists, asks the engine and presses its purchase.
 *
 * <p>An offer marked "hidden until it opens" ({@code Listing.RequirePrerequisites}) is left off the trainer's list
 * while its requirement is unmet, by the storefront's own rule ({@link #hiddenUntilOpen}).
 *
 * <p>It is also the seam another page lists a track's offers through ({@link #offersFor}, {@link #standing},
 * {@link #buy}, {@link #hiddenUntilOpen}), so a track's own page and its trainer show one set. A server running the library alone offers
 * whatever carries the tag (M513); a mod's content only writes the tag.
 */
public final class TrackOffers {

    /**
     * What a listing tag starts with to tie an offer, or an achievement ({@link FeatOffers}), to a track:
     * {@code track:Mining}, matched without case.
     */
    public static final String TAG_PREFIX = "track:";

    /** The service the library registers, asked per track at every trainer. */
    static final TrainerServices.TrainerService SERVICE = TrackOffers::entries;

    private static final String ROW = "offer/";

    /** How a player stands with one offer. {@code reason} is the engine's refusal token when {@code ok} is false. */
    public record Standing(@Nonnull ShopEntryOffer offer, boolean ok, boolean bought, @Nullable String reason) {
    }

    private TrackOffers() {
    }

    /** The {@code Listing.Tags} word that ties a listed thing (an offer, an achievement) to {@code trackId}. */
    @Nonnull
    static String tagOf(@Nonnull String trackId) {
        return TAG_PREFIX + trackId.trim().toLowerCase(Locale.ROOT);
    }

    /** The offers on sale now that name {@code trackId}, in listing order then id. */
    @Nonnull
    public static List<ShopEntryOffer> offersFor(@Nonnull String trackId) {
        String wanted = tagOf(trackId);
        List<ShopEntryOffer> out = new ArrayList<>();
        try {
            for (ShopEntryOffer offer : CommerceCatalogs.shopContent().offers()) {
                ShopEntryAsset asset = offer.asset();
                if (asset.isAbstract() || asset.getListing() == null || !offer.enabled() || !asset.isAvailable()) {
                    continue;
                }
                for (String tag : asset.getListing().tagList()) {
                    if (wanted.equalsIgnoreCase(tag.trim())) {
                        out.add(offer);
                        break;
                    }
                }
            }
        } catch (Throwable t) {
            SafeLog.warn("[trainer] the offers for a track could not be listed: " + t.getMessage());
        }
        out.sort((a, b) -> {
            int byOrder = Integer.compare(a.asset().getListing().sortOrderOrZero(),
                    b.asset().getListing().sortOrderOrZero());
            return byOrder != 0 ? byOrder : a.offerId().compareTo(b.offerId());
        });
        return out;
    }

    /** The subject the shop engine reads for the player standing at {@code ref}, or null when none can be built. */
    @Nullable
    public static Subject subjectOf(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        try {
            return ProgressionRuntime.subjects().questSubject(store, ref);
        } catch (Throwable t) {
            SafeLog.warn("[trainer] no subject could be built for this player: " + t.getMessage());
            return null;
        }
    }

    /** What the engine says to {@code subject} buying {@code offer} now. */
    @Nonnull
    public static Standing standing(@Nonnull Subject subject, @Nonnull ShopEntryOffer offer) {
        ShopEngine.PurchaseCheck check = CommerceEngines.shops().canPurchase(subject, offer, System.currentTimeMillis());
        boolean bought = !check.ok() && ShopEngine.REASON_LIMIT_TOTAL.equals(check.reason());
        return new Standing(offer, check.ok(), bought, check.reason());
    }

    /** What {@code offer} is called, through the storefront's own naming (a mod's text arguments included). */
    @Nonnull
    public static Message nameOf(@Nonnull ShopEntryOffer offer) {
        return CommerceText.title(offer.asset().getText(), CommercePages.resolvedDeps().titleArgs(),
                TrainerText.line("service.offers.untitled"));
    }

    /** Buy {@code offer} for {@code subject} through the shop engine, and say how it went. */
    @Nonnull
    public static TrainerResult buy(@Nonnull Subject subject, @Nonnull ShopEntryOffer offer) {
        ShopEngine.PurchaseOutcome outcome = CommerceEngines.shops().purchase(subject, offer, System.currentTimeMillis());
        if (!outcome.ok()) {
            return TrainerResult.toast(ToastKind.WARNING, refusalLines(subject, offer, outcome.reason()).get(0));
        }
        return new TrainerResult(ToastSpec.of(ToastKind.REWARD,
                Msg.key(outcome.anyQueued() ? "ziggfreedcommon.commerce.shop.toast.bought_queued"
                        : "ziggfreedcommon.commerce.shop.toast.bought", nameOf(offer))), false);
    }

    /**
     * The service's entries for {@code track}: one per offer naming it, less each one kept off the list until it opens
     * ({@link #hiddenUntilOpen}).
     */
    @Nonnull
    static List<TrainerEntry> entries(@Nonnull TrainerAt at, @Nonnull TrackDef track) {
        List<ShopEntryOffer> offers = offersFor(track.id());
        if (offers.isEmpty()) {
            return List.of();
        }
        Subject subject = subjectOf(at.store(), at.ref());
        if (subject == null) {
            return List.of();
        }
        List<TrainerEntry> out = new ArrayList<>(offers.size());
        for (ShopEntryOffer offer : offers) {
            if (!hiddenUntilOpen(subject, offer)) {
                out.add(entry(subject, offer, track));
            }
        }
        return out;
    }

    /**
     * Is {@code offer} kept off {@code subject}'s list until it opens: marked "hidden until it opens"
     * ({@code Listing.RequirePrerequisites}) and still behind a requirement he has not met? The storefront's own rule
     * ({@link ShopStatuses}, {@code ShopPlan.Status.hiddenUntilOpen}), so a trainer never lists what the shop hides.
     */
    public static boolean hiddenUntilOpen(@Nonnull Subject subject, @Nonnull ShopEntryOffer offer) {
        ShopEngine engine = CommerceEngines.shops();
        return ShopStatuses.of(engine, subject, offer, engine.canPurchase(subject, offer, System.currentTimeMillis()))
                .hiddenUntilOpen();
    }

    @Nonnull
    private static TrainerEntry entry(@Nonnull Subject subject, @Nonnull ShopEntryOffer offer,
            @Nonnull TrackDef track) {
        Standing standing = standing(subject, offer);
        Message name = nameOf(offer);
        Message trackName = TrackText.name(track.asset());
        Picture picture = Picture.item(CommerceChips.offerIcon(offer, CommercePages.resolvedDeps().rewardChips()));
        Tone tone = standing.bought() ? Tone.DONE : standing.ok() ? Tone.AVAILABLE : Tone.BLOCKED;
        Message word = TrainerText.line(standing.bought() ? "service.offers.state.bought"
                : standing.ok() ? "service.state.ready" : "service.offers.state.locked");
        List<DetailLine> price = priceLines(subject, offer, standing);
        LedgerRow row = new LedgerRow(ROW + offer.offerId(), name, trackName, picture, tone, word,
                price.size() == 1 ? price.get(0).text() : null, null, Mark.NONE, standing.bought());
        boolean buyable = standing.ok();
        DetailAction action = new DetailAction(ActionSlot.PRIMARY, TrainerText.line("service.offers.action"),
                ActionLook.NORMAL, "offer", null, buyable, null);
        List<DetailBlock> blocks = new ArrayList<>();
        if (!price.isEmpty()) {
            blocks.add(new DetailBlock("price", TrainerText.line("service.offers.price"), null, price));
        }
        Message hint = buyable || standing.bought() ? null : refusalLines(subject, offer, standing.reason()).get(0);
        Message lead = CommerceText.flavor(offer.asset().getText(), CommercePages.resolvedDeps().titleArgs());
        DetailView page = new DetailView(picture, name, trackName, null, List.of(Pill.of(word, tone)), null, null, null,
                lead, blocks, List.of(action), hint);
        String offerId = offer.offerId();
        return TrainerEntry.confirmed(row, page, pressed -> {
            Subject now = subjectOf(pressed.store(), pressed.ref());
            ShopEntryOffer current = now == null ? null : currentOffer(offerId);
            if (current == null) {
                return TrainerResult.toast(ToastKind.WARNING, TrainerText.line("action.failed"));
            }
            return buy(now, current);
        }, TrainerText.line("service.offers.confirm"));
    }

    /**
     * {@code offer}'s price as lines, each wallet named in the storefront's own words
     * ({@code CommercePages.resolvedDeps().currencyNames()}, as {@link #refusalLines} names them); while the engine
     * refuses it for want of payment, each part ticked met or short against what {@code subject} still lacks
     * ({@code CostEngine.unpaid}), weighed and named by the shop's own cost engine.
     */
    @Nonnull
    private static List<DetailLine> priceLines(@Nonnull Subject subject, @Nonnull ShopEntryOffer offer,
            @Nonnull Standing standing) {
        ShopEngine engine = CommerceEngines.shops();
        Cost price = engine.priceFor(subject, offer);
        Cost unpaid = null;
        if (!standing.ok() && !standing.bought() && CommerceRefusals.of(standing.reason()).isUnpaid()) {
            try {
                unpaid = engine.costs().unpaid(subject, price);
            } catch (Throwable t) {
                SafeLog.fine("[trainer] what an offer's price still lacks could not be weighed: " + t.getMessage());
            }
        }
        return CommerceChips.priceLines(engine.costs().currencies(), price, unpaid,
                CommercePages.resolvedDeps().currencyNames());
    }

    @Nullable
    private static ShopEntryOffer currentOffer(@Nonnull String offerId) {
        for (ShopEntryOffer offer : CommerceCatalogs.shopContent().offers()) {
            if (offer.offerId().equalsIgnoreCase(offerId)) {
                return offer;
            }
        }
        return null;
    }

    /**
     * Why {@code offer} is out of reach, as lines, in the storefront's own words ({@link CommerceRefusals#lines}): a
     * gate by what it asks for, a shortfall by how much is missing, anything else as its one sentence.
     */
    @Nonnull
    private static List<Message> refusalLines(@Nonnull Subject subject, @Nonnull ShopEntryOffer offer,
            @Nullable String reason) {
        return CommerceRefusals.lines(CommerceEngines.shops(), subject, offer, reason,
                CommercePages.resolvedDeps().currencyNames());
    }
}
