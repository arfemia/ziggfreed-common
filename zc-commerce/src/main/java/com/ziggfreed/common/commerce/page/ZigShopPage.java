package com.ziggfreed.common.commerce.page;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.protocol.packets.interface_.CustomUIEventBindingType;
import com.hypixel.hytale.protocol.packets.interface_.Page;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.ui.DropdownEntryInfo;
import com.hypixel.hytale.server.core.ui.ItemGridSlot;
import com.hypixel.hytale.server.core.ui.Value;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

import com.ziggfreed.common.commerce.CommerceStores;
import com.ziggfreed.common.commerce.asset.WhereAxis;
import com.ziggfreed.common.commerce.fold.CommerceDefaults;
import com.ziggfreed.common.commerce.fold.CommerceEngines;
import com.ziggfreed.common.commerce.fold.ShelfSpec;
import com.ziggfreed.common.commerce.fold.ShopEntryOffer;
import com.ziggfreed.common.commerce.fold.StorefrontView;
import com.ziggfreed.common.cost.Cost;
import com.ziggfreed.common.cost.ItemCost;
import com.ziggfreed.common.currency.CurrencyDef;
import com.ziggfreed.common.currency.CurrencyEngine;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.loot.reward.RewardChip;
import com.ziggfreed.common.loot.reward.RewardChips;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.progress.gate.GateRefusal;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.quest.LockReasons;
import com.ziggfreed.common.shop.PurchaseLimits;
import com.ziggfreed.common.shop.ShopEngine;
import com.ziggfreed.common.shop.ShopOffer;
import com.ziggfreed.common.shop.asset.ShopConfig;
import com.ziggfreed.common.shop.asset.StorefrontAsset;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.ui.SettingsUiUtil;
import com.ziggfreed.common.ui.UiText;
import com.ziggfreed.common.ui.ZigRichButton;
import com.ziggfreed.common.ui.icon.IconRenderer;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.Pill;
import com.ziggfreed.common.ui.kit.TilePainter;
import com.ziggfreed.common.ui.kit.Tone;
import com.ziggfreed.common.ui.kit.WareTile;
import com.ziggfreed.common.ui.kit.ZigStyles;
import com.ziggfreed.common.ui.kit.ZigTokens;
import com.ziggfreed.common.ui.toast.RewardToastLines;
import com.ziggfreed.common.ui.toast.ToastKind;
import com.ziggfreed.common.ui.toast.ToastSpec;
import com.ziggfreed.common.ui.toast.ToastablePage;
import com.ziggfreed.common.util.SafeLog;

/**
 * A storefront: what it sells on the left, the offer being read on the right, and what the buyer is
 * carrying across the top.
 *
 * <p>This is the GENERIC screen, driven entirely through the commerce engines and the authored
 * catalogue, so it renders whatever storefronts a server has whoever shipped them. A consumer
 * contributes what the library cannot know through {@link CommercePageDeps} - a theme, what its
 * wallets are called, what a generated row's arguments mean - and never a page of its own.
 *
 * <h2>Two kinds of run, one list</h2>
 *
 * <p>A storefront's rotating SHELVES read first, each under a heading carrying the countdown to its
 * next turnover, because they are the part that will not be there tomorrow. Its standing catalogue
 * reads below, in the category order the storefront itself declared. Every run is the kit's titled
 * section of ware tiles, the vanilla Memories grid: a picture, a name and a price per ware, the way a
 * vendor's window reads, and a ware out of reach dimmed with its reason on hover.
 *
 * <h2>What he cannot buy yet waits below</h2>
 *
 * <p>A standing ware behind a requirement he has not met leaves its category for the Locked head under the
 * catalogue: one group per thing that opens it, headed by that requirement in the shared lock words, the nearest
 * first, each with how far he is. The head opens and folds at a press, its first groups showing and a "Show N more"
 * row holding back the rest, both partial updates of what the build already appended. Which row goes where, in what
 * order and under which head is {@link ShopPlan}'s, the pure plan this page paints; a storefront with no locked row
 * plans exactly as it always did.
 *
 * <p>Two dropdowns narrow the list: one names every run the storefront draws (each shelf, each
 * category), the other keeps only the rotating or only the standing stock. Both are page-instance
 * state like the selection - alive across every rebuild of one visit, forgotten when the page is
 * next opened - and the count line always reports what the filters actually left on the page. A
 * pair that keeps nothing shows the empty line that says so, which is the honest reading of it.
 *
 * <h2>Nothing is charged for something that could not have happened</h2>
 *
 * <p>Every button on this page is bound whether or not it can succeed, and every press re-asks the
 * engine rather than trusting what the screen said: an offer that rotated out between render and
 * click refuses with a line instead of charging, and a reroll probes for an alternative BEFORE its
 * price is drained. A locked offer still shows its reason up front, so the answer is legible before
 * anybody clicks.
 *
 * <p>EVERY exit path sends a response - a reopen, a partial update, or a close - or the client spins
 * forever.
 */
public final class ZigShopPage extends ToastablePage<ShopEventData> {

    private static final String PAGE_TEMPLATE = "Pages/ZigShopPage.ui";

    /** The scrolling list the runs are appended into, one titled section of tiles each. */
    private static final String LIST = "#OfferList";

    /** What a theme is offered to repaint: the panel carrying the catalogue. */
    private static final String FRAME_SELECTOR = "#LeftPanel";

    /** This library's own lang namespace; {@link Msg#tr} concatenates it with the key verbatim. */
    private static final String PREFIX = "ziggfreedcommon.";

    /** The domain segment every key on this page carries (the {@code ziggfreedcommon.commerce.lang} file). */
    private static final String DOMAIN = "commerce.";

    /** A hard ceiling on tiles, so a very large catalogue cannot build an unbounded page. */
    private static final int MAX_TILES = 200;

    /** A ceiling on the lines inside one detail section. */
    private static final int MAX_LINES = 24;

    /** A ceiling on the chips in one strip, so a wide price cannot push a row off the panel. */
    private static final int MAX_CHIPS = 6;

    /** The reroll button's words at rest, as Pages/ZigShopPage.ui authors them; armed, they turn the short colour. */
    private static final String REROLL_TEXT = ZigTokens.INK_STRONG;

    /** The Buy button's words, as Pages/ZigShopPage.ui authors them. */
    private static final String BUY_TEXT = ZigTokens.INK_BRIGHT;

    /** The rich buttons' style document, rooted at {@code Common/UI/Custom/} as {@code Value.ref} takes it. */
    private static final String BUTTON_STYLES = "Common/ZigButtons.ui";

    /** What stands between this buyer and an offer, as its tile shows it. */
    private enum Reach {
        /** Buyable now. */
        READY,
        /** Short of a wallet or an item: the price reads in the danger ink. */
        SHORT,
        /** No room in the bag for what it hands over. */
        NO_ROOM,
        /** A daily or total limit is used up: dimmed, its pill says which. */
        LIMITED,
        /** Behind a requirement, switched off or rotated away: dimmed, with the lock. */
        LOCKED
    }

    @Nonnull private final String shopId;

    @Nonnull private final CommercePageDeps deps;

    @Nullable private String selectedOfferId;

    /**
     * The two list filters: one run by {@link ShopSections#runKey}, and one of the
     * {@link ShopSections#KIND_ROTATING} / {@link ShopSections#KIND_STANDING} kinds. Page-instance
     * state exactly like the selection - they survive the repaint a purchase forces and die with
     * the page, so every fresh open starts unfiltered and nothing is persisted anywhere.
     */
    @Nonnull private String runFilter = ShopSections.FILTER_ALL;
    @Nonnull private String kindFilter = ShopSections.FILTER_ALL;

    /** Two clicks before a reroll charges anything. Page-instance state, never persisted. */
    private final ConfirmArm rerollArm = new ConfirmArm();

    /**
     * The exact tiles the last paint of the list drew (a build, or an in-place repaint of the whole
     * list): each offer's normalized id to the button selector {@link TilePainter#wares} answered for
     * it, so a partial update addresses the tile the client DOM actually holds. An offer the record
     * lacks repaints the list instead. Every press that changes what a tile says paints the whole
     * list again, so this is read only as the record of what is on screen.
     */
    private final Map<String, String> wareOf = new LinkedHashMap<>();

    /**
     * Whether the last build drew the list (not an empty storefront's line): only then is the live document holding
     * the filters, the list and the panel an in-place repaint writes over, and the Buy and Reroll buttons bound.
     */
    private boolean listPainted;

    /**
     * The filters' entries and choices the last build set on the two dropdowns, as one string: an in-place repaint
     * leaves the live dropdowns alone, so it answers only while a build would offer exactly these.
     */
    @Nullable private String filtersPainted;

    /** Which shelf and position each drawn offer came from, for a reroll press. */
    private final Map<String, ShelfPosition> shelfOf = new LinkedHashMap<>();

    /**
     * The buyer's own word on the Locked head (null until he presses it) and on its Show more row. Page-instance state
     * like the filters: it holds across every rebuild of one visit and is forgotten when the page is next opened.
     */
    @Nullable private Boolean lockedOpen;
    private boolean lockedExpanded;

    /**
     * What the last paint of the list drew of the Locked head, for its two partial updates: the fold's root (null when
     * none was drawn), whether it was drawn open, the roots of the groups its Show more row holds back, and that row's
     * root (null when there is none). A press with nothing recorded repaints the list instead.
     */
    @Nullable private String lockedFold;
    private boolean lockedFoldOpen;
    private final List<String> lockedHeld = new ArrayList<>();
    @Nullable private String lockedMore;

    /** Each listed offer's purchase check in the build being painted, asked once for its plan and its tile. */
    private final Map<String, ShopEngine.PurchaseCheck> checked = new LinkedHashMap<>();

    /** Where one drawn offer sits: which rotating shelf, and which slot of it. */
    private record ShelfPosition(@Nonnull String shelfId, int position) {
    }

    /**
     * The listing tag this visit was opened for (a page's own button: one track's offers), null for none: the run
     * filter starts on {@link ShopSections#FILTER_TAGGED}, and the player may pick any other entry to see everything.
     */
    @Nullable private final String tag;

    public ZigShopPage(@Nonnull PlayerRef playerRef, @Nonnull String shopId,
            @Nonnull CommercePageDeps deps) {
        this(playerRef, shopId, deps, null);
    }

    /** A storefront opened on the offers whose {@code Listing.Tags} carry {@code tag} (null or blank: all of them). */
    public ZigShopPage(@Nonnull PlayerRef playerRef, @Nonnull String shopId,
            @Nonnull CommercePageDeps deps, @Nullable String tag) {
        super(playerRef, CustomPageLifetime.CanDismissOrCloseThroughInteraction, ShopEventData.CODEC);
        this.shopId = shopId;
        this.deps = deps;
        this.tag = tag == null || tag.isBlank() ? null : tag.trim();
        if (this.tag != null) {
            this.runFilter = ShopSections.FILTER_TAGGED;
        }
    }

    // ==================== build ====================

    @Override
    public void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd,
            @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        appendTemplate(cmd);
        events.addEventBinding(CustomUIEventBindingType.Activating, "#CloseButton",
                EventData.of("Action", "close"));

        StorefrontAsset asset = shopAsset();
        cmd.set("#ShopTitle.TextSpans", CommerceText.title(asset == null ? null : asset.getText(),
                deps.titleArgs(), text("shop.title")));
        setIcon(cmd, "#ShopIconSlot", "#ShopIcon", asset == null ? null : asset.getIcon());

        listPainted = paintStore(cmd, events, store, ref, asset, false);
        if (listPainted) {
            // Bound ONCE per build with no offer id: the handlers act on whatever the detail panel is
            // showing, so a partial update can swap the panel without needing a binding it cannot add.
            bindAction(events, "#BuyBtn", "buy");
            bindAction(events, "#RerollBtn", "reroll");
        }
        renderToastInto(cmd);
    }

    /**
     * A purchase, a reroll or a press the page answers with what now stands, in place: the wallets, the count, the
     * whole list painted again into {@link #LIST} (its own scroll group, cleared and refilled, every tile, head and Show
     * more row bound in this same update) and the panel, so the list keeps where the buyer scrolled it. The filters,
     * the Buy and Reroll buttons and the close button are live, bound in the build, and stay. False when the last build
     * drew no list, the list would empty, or the filters' entries moved: the base then reopens the page.
     */
    @Override
    protected boolean repaintInPlace(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        return listPainted && paintStore(cmd, events, store, ref, shopAsset(), true);
    }

    /**
     * Everything under the title: the wallets, the filters, the count, the runs and the Locked head, and the panel. In
     * a build ({@code live} false) an empty storefront paints its one line instead, and the answer is whether the list
     * was drawn. On the live page ({@code live} true) the list is cleared and drawn again, the filters are left as they
     * are, and the answer is false, with no line painted, wherever a build would show an empty storefront or offer
     * other filter entries: the base reopens the page then.
     */
    private boolean paintStore(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nullable StorefrontAsset asset,
            boolean live) {
        wareOf.clear();
        shelfOf.clear();
        checked.clear();
        lockedFold = null;
        lockedHeld.clear();
        lockedMore = null;

        Subject subject = subjectOf(store, ref);
        if (subject == null) {
            // Nothing can be read for this player, so say so once rather than painting an empty
            // catalogue, which is a different sentence.
            return empty(cmd, live, text("shop.empty.unavailable"));
        }

        CurrencyEngine currencies = CommerceDefaults.currencyEngine();
        CommerceChips.render(cmd, "#BalanceRow",
                CommerceChips.balances(currencies, subject,
                        StorefrontView.currencyIds(shopId), deps.currencyNames()),
                MAX_CHIPS);

        // Switched off, hidden by a feature that reads off, or not in the world this player stands
        // in: any of them and it is not open here.
        if (asset != null && !asset.isAvailableIn(WhereAxis.viewer(store))) {
            return empty(cmd, live, text("shop.empty.closed"));
        }

        long now = System.currentTimeMillis();
        ShopEngine engine = CommerceEngines.shopsAt(shopId);
        List<Run> all = runsOf(engine, subject, now);
        if (all.isEmpty()) {
            // The filters stay hidden with nothing to narrow: an empty storefront is its own line.
            return empty(cmd, live, text("shop.empty.nothing"));
        }
        // What he can buy reads first in its runs, and what he cannot buy yet waits below under the Locked head,
        // grouped by what opens it (ShopPlan): the page only paints the plan.
        Map<String, ShopPlan.Status> statuses = statusesOf(engine, subject, all, now);
        Function<String, ShopPlan.Status> status = id -> statuses.get(CommerceText.normalize(id));
        ShopPlan.Settings settings = ShopPlan.Settings.of(
                asset == null ? StorefrontAsset.LockedRows.DEFAULT : asset.lockedRowsOrDefault());
        // Opened for one tag: only the rows carrying it, in their runs, so the Locked head and every count follow. With
        // nothing carrying it that the page would draw (none listed now, or every one kept off the page while locked),
        // the tag's entry is not offered and the visit reads as the whole storefront.
        List<Run> tagged = taggedRuns(all);
        boolean hasTagged = !tagged.isEmpty() && !ShopPlan.layout(planRuns(tagged), status, settings).isEmpty();
        if (!hasTagged && CommerceText.sameId(ShopSections.FILTER_TAGGED, runFilter)) {
            this.runFilter = ShopSections.FILTER_ALL;
        }
        boolean taggedView = CommerceText.sameId(ShopSections.FILTER_TAGGED, runFilter);
        List<Run> runs = taggedView ? tagged : all;
        ShopPlan.Layout layout = ShopPlan.layout(planRuns(runs), status, settings);
        if (layout.isEmpty()) {
            // Every row is kept off the page until it opens: an empty storefront, as far as he can see.
            return empty(cmd, live, text("shop.empty.nothing"));
        }
        if (!renderFilters(cmd, events, pageRuns(runs, layout.drawable()), layout.hasLocked(), hasTagged, live)) {
            // The live dropdowns offer other entries now: only a build sets them, so the page reopens.
            return false;
        }

        ShopPlan.Plan plan = ShopPlan.view(layout, status, new ShopPlan.View(
                taggedView ? ShopSections.FILTER_ALL : runFilter, kindFilter, lockedOpen, lockedExpanded), MAX_TILES);
        // The count reports what is actually on the page, filters applied, or the line would say
        // "13 for sale" over a list showing three; the Locked head carries its own count.
        cmd.set("#OfferCount.TextSpans", plan.lockedOnly() && plan.locked() != null
                ? text("shop.count.locked", plan.locked().rows()) : text("shop.count", plan.forSale()));
        if (plan.orderedIds().isEmpty()) {
            return empty(cmd, live, text("shop.empty.filtered"));
        }
        // A selection he made survives while its row is painted; a fresh one opens on the first row he can see, never
        // on one behind a folded head or a Show more row (none: the panel stays closed).
        String kept = ShopSections.select(plan.orderedIds(), selectedOfferId);
        this.selectedOfferId = selectedOfferId != null && CommerceText.sameId(kept, selectedOfferId)
                ? kept : ShopSections.select(plan.selectable(), null);

        if (live) {
            // The list is its own scroll group: cleared and refilled, it keeps its scroll, clamped to its new height.
            cmd.clear(LIST);
        }
        int sections = appendRuns(cmd, events, engine, subject, pageRuns(runs, plan.runs()), now);
        if (plan.locked() != null) {
            appendLocked(cmd, events, engine, subject, plan, sections, offersOf(runs), now);
        }
        if (plan.nothingToBuy()) {
            cmd.set("#ListNote.TextSpans", text("shop.empty.locked_below"));
            cmd.set("#ListNote.Visible", true);
        } else if (live) {
            cmd.set("#ListNote.Visible", false);
        }

        ShopOffer selected = selectedOfferId == null ? null : engine.catalog().offer(selectedOfferId);
        if (selected != null) {
            renderDetail(cmd, engine, subject, selected, now);
        } else {
            cmd.set("#RightPanel.Visible", false);
        }
        return true;
    }

    /**
     * An empty storefront's one line: painted in a build; on the live page nothing, since a live list never turns into
     * the empty line in place. False either way: no list was drawn.
     */
    private static boolean empty(@Nonnull UICommandBuilder cmd, boolean live, @Nonnull Message line) {
        if (!live) {
            showEmpty(cmd, line);
        }
        return false;
    }

    /**
     * Get the page's markup onto the screen, through a consumer's theme where there is one.
     *
     * <p>Guarded, and the fallback is the plain append rather than nothing: a theme is decoration,
     * and a decoration that throws must not cost the player the whole screen. A theme that threw
     * AFTER appending would append twice, so the retry only runs when nothing landed.
     */
    private void appendTemplate(@Nonnull UICommandBuilder cmd) {
        try {
            deps.theme().appendThemed(cmd, PAGE_TEMPLATE, FRAME_SELECTOR);
            return;
        } catch (Throwable t) {
            SafeLog.warn("[commerce] a page theme failed, so the storefront renders plain: "
                    + t.getMessage());
        }
        cmd.append(PAGE_TEMPLATE);
    }

    /**
     * The subject the commerce store and the wallets understand.
     *
     * <p>It comes from the shared progression runtime rather than being built here, and that is not a
     * formality: a subject built locally carries no handle the installed stores recognise, so every
     * balance reads zero and every purchase count silently fails to record. Commerce and progression
     * deliberately speak the ONE subject vocabulary, which is also what lets a board's contracts and
     * a storefront's wallet belong to the same player.
     */
    @Nullable
    private Subject subjectOf(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        try {
            // The build argument is the page's ANCHOR, which at a character is that character's own
            // entity, so the player is resolved from the reference this page was built with.
            return ProgressionRuntime.subjects().questSubject(store, playerEntityRef(ref));
        } catch (Throwable t) {
            SafeLog.warn("[commerce] no subject could be built for this player: " + t.getMessage());
            return null;
        }
    }

    /**
     * The storefront this page was opened at, or null when this server holds no such file. Read on
     * demand rather than held, because a reload replaces the asset while the page is open, and
     * guarded, because a storefront that cannot be read must cost the page its decoration rather than
     * its contents.
     */
    @Nullable
    private StorefrontAsset shopAsset() {
        try {
            return ShopConfig.getInstance().resolve(shopId);
        } catch (Throwable notLoadedYet) {
            return null;
        }
    }

    // ==================== the runs ====================

    /**
     * One run of rows: its heading, the clock under it when it has one, what it holds, and the
     * kind + id the filters and {@link ShopSections#runKey} know it by (a shelf's id, or a
     * standing category's key).
     */
    private record Run(@Nonnull Message heading, @Nullable Message meta,
                       @Nonnull List<ShopOffer> offers, @Nonnull ShopSections.Kind kind,
                       @Nonnull String runId) {
    }

    /**
     * What this storefront shows right now: its rotating shelves, each drawn for THIS buyer (their
     * own re-rolled positions laid over the shared draw), then its standing catalogue grouped the way
     * the storefront asked for.
     */
    @Nonnull
    private List<Run> runsOf(@Nonnull ShopEngine engine, @Nonnull Subject subject, long now) {
        List<Run> runs = new ArrayList<>();
        List<String> shelved = new ArrayList<>();
        for (ShelfSpec shelf : StorefrontView.shelves(shopId)) {
            List<ShopOffer> drawn = engine.activeShelfFor(subject, shelf, now);
            if (drawn.isEmpty()) {
                continue;
            }
            for (int position = 0; position < drawn.size(); position++) {
                ShopOffer offer = drawn.get(position);
                shelved.add(CommerceText.normalize(offer.offerId()));
                shelfOf.put(CommerceText.normalize(offer.offerId()),
                        new ShelfPosition(shelf.shelfId(), position));
            }
            runs.add(new Run(
                    CommerceText.title(shelf.asset().getText(), deps.titleArgs(), text("shop.shelf")),
                    text("shop.refresh_in",
                            CommerceText.countdownMessage(shelf.rotation().millisUntilNext(now))),
                    drawn, ShopSections.Kind.SHELF, shelf.shelfId()));
        }

        List<ShopSections.Entry> standing = new ArrayList<>();
        Map<String, ShopOffer> byId = new LinkedHashMap<>();
        // Only what is on sale right now: an offer switched off, hidden by a feature or its Season, or
        // standing in a storefront that is gone is absent from the page, never shown locked. An included
        // storefront's offers follow this one's own, standing in this one (StorefrontView).
        for (ShopEntryOffer offer : StorefrontView.offers(shopId)) {
            String id = CommerceText.normalize(offer.offerId());
            if (offer.poolId() != null || shelved.contains(id)) {
                // A shelf offer stands on its shelf or nowhere: showing it twice would let one
                // rotating slot read as two things for sale.
                continue;
            }
            byId.put(id, offer);
            standing.add(new ShopSections.Entry(offer.offerId(),
                    offer.asset().getListing() == null ? null : offer.asset().getListing().getCategory(),
                    offer.asset().getListing() == null ? 0
                            : offer.asset().getListing().sortOrderOrZero()));
        }
        List<String> categoryOrder = StorefrontView.categoryOrder(shopId);
        for (ShopSections.Section section : ShopSections.standing(standing, categoryOrder)) {
            List<ShopOffer> offers = new ArrayList<>();
            for (String id : section.offerIds()) {
                ShopOffer offer = byId.get(CommerceText.normalize(id));
                if (offer != null) {
                    offers.add(offer);
                }
            }
            if (!offers.isEmpty()) {
                runs.add(new Run(categoryHeading(section.id()), null, offers,
                        ShopSections.Kind.CATEGORY, section.id()));
            }
        }
        return runs;
    }

    /**
     * {@code runs} narrowed to the offers whose {@code Listing.Tags} carry this visit's {@link #tag}, each run keeping
     * its heading and order, a run left with none dropped; empty with no tag.
     */
    @Nonnull
    private List<Run> taggedRuns(@Nonnull List<Run> runs) {
        if (tag == null) {
            return List.of();
        }
        List<Run> out = new ArrayList<>();
        for (Run run : runs) {
            List<ShopOffer> kept = new ArrayList<>();
            for (ShopOffer offer : run.offers()) {
                if (offer instanceof ShopEntryOffer entry && entry.asset().getListing() != null
                        && ShopSections.tagged(entry.asset().getListing().tagList(), tag)) {
                    kept.add(offer);
                }
            }
            if (!kept.isEmpty()) {
                out.add(new Run(run.heading(), run.meta(), kept, run.kind(), run.runId()));
            }
        }
        return out;
    }

    /**
     * The run filter's entry for this visit's tag: "{0} only", {0} being what follows the tag's last {@code :} (a
     * track's id in {@code track:Mining}), named through the consumer's {@link CommercePageDeps#titleArgs} as a
     * generated row's argument is, else as written.
     */
    @Nonnull
    private Message tagEntry() {
        String value = tag == null ? "" : tag.substring(tag.lastIndexOf(':') + 1).trim();
        Object named = null;
        try {
            named = value.isEmpty() ? null : deps.titleArgs().resolve(value);
        } catch (Throwable ignored) {
            // A consumer's naming failing costs the word, never the filter.
        }
        return text("shop.filter.tag", named instanceof Message message ? message : Message.raw(value));
    }

    /**
     * What a category run is called, on the one ladder both screens use: what the storefront (or a
     * storefront it includes) wrote beside that category, then what a consumer ships for it, then this
     * library's own word for the common shelves, then the category itself. The bucket carrying no
     * category at all is not a shelf, so it reads as the generic catalogue line instead.
     */
    @Nonnull
    private Message categoryHeading(@Nonnull String categoryId) {
        if (categoryId.isEmpty()) {
            return text("shop.section.catalogue");
        }
        return CommerceLabels.category(StorefrontView.namingCategory(shopId, categoryId), categoryId,
                deps.titleArgs());
    }

    /**
     * The two list filters, offered over EVERY run the storefront draws - whatever the filters
     * currently hide - so the way back out is always on the page. A run filter naming a run that
     * is no longer drawn (its shelf rotated away) heals to All rather than pinning the page to an
     * empty list nothing on screen explains; the dropdowns are String-only sinks, so every label
     * flattens. While some rows are locked, the run filter also offers Can buy now, second, and
     * Locked, last ({@link ShopPlan}); with none it is exactly the list it always was. A visit opened
     * for a tag that something listed carries offers that tag's rows first ({@link #tagEntry}).
     *
     * <p>In a build ({@code live} false) the dropdowns are filled and bound, and what they offer is recorded. On the
     * live page they are left as they are (a live dropdown is never bound again), and the answer is whether a build
     * would offer exactly what they show; true in a build.
     */
    private boolean renderFilters(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull List<Run> runs, boolean hasLocked, boolean hasTagged, boolean live) {
        List<DropdownEntryInfo> runEntries = new ArrayList<>(runs.size() + 4);
        List<String> offered = new ArrayList<>(runs.size() + 4);
        boolean filterStillDrawn = false;
        if (hasTagged) {
            runEntry(runEntries, offered, UiText.flatten(tagEntry()), ShopSections.FILTER_TAGGED);
            filterStillDrawn = CommerceText.sameId(ShopSections.FILTER_TAGGED, runFilter);
        }
        runEntry(runEntries, offered, UiText.flatten(text("shop.filter.all_sections")), ShopSections.FILTER_ALL);
        if (hasLocked) {
            runEntry(runEntries, offered, UiText.flatten(text("shop.filter.buyable")), ShopSections.FILTER_BUYABLE);
            filterStillDrawn = filterStillDrawn || CommerceText.sameId(ShopSections.FILTER_BUYABLE, runFilter);
        }
        for (Run run : runs) {
            String value = ShopSections.runKey(run.kind(), run.runId());
            runEntry(runEntries, offered, UiText.flatten(run.heading()), value);
            filterStillDrawn = filterStillDrawn || CommerceText.sameId(value, runFilter);
        }
        if (hasLocked) {
            runEntry(runEntries, offered, UiText.flatten(text("shop.filter.locked")), ShopSections.FILTER_LOCKED);
            filterStillDrawn = filterStillDrawn || CommerceText.sameId(ShopSections.FILTER_LOCKED, runFilter);
        }
        if (!filterStillDrawn) {
            this.runFilter = ShopSections.FILTER_ALL;
        }
        String shown = String.join("\n", offered) + "\n" + runFilter + "\n" + kindFilter;
        if (live) {
            return shown.equals(filtersPainted);
        }
        filtersPainted = shown;
        cmd.set("#FilterRow.Visible", true);
        SettingsUiUtil.populate(cmd, "#RunFilter", runEntries, runFilter);
        SettingsUiUtil.bindDropdown(events, "#RunFilter", "filter_run");

        List<DropdownEntryInfo> kindEntries = List.of(
                SettingsUiUtil.entry(UiText.flatten(text("shop.filter.kind_both")),
                        ShopSections.FILTER_ALL),
                SettingsUiUtil.entry(UiText.flatten(text("shop.filter.kind_rotating")),
                        ShopSections.KIND_ROTATING),
                SettingsUiUtil.entry(UiText.flatten(text("shop.filter.kind_standing")),
                        ShopSections.KIND_STANDING));
        SettingsUiUtil.populate(cmd, "#KindFilter", kindEntries, kindFilter);
        SettingsUiUtil.bindDropdown(events, "#KindFilter", "filter_kind");
        return true;
    }

    /** One run filter entry, and its words and value in what the dropdown offers. */
    private static void runEntry(@Nonnull List<DropdownEntryInfo> entries, @Nonnull List<String> offered,
            @Nonnull String label, @Nonnull String value) {
        entries.add(SettingsUiUtil.entry(label, value));
        offered.add(value + "=" + label);
    }

    /**
     * One titled section of ware tiles per run, through the kit's {@link TilePainter}, recording each
     * tile's selector for the partial updates. The tile ceiling is shared by the whole page, and a
     * section is only started with room for at least one tile under it, so a list cut short never
     * ends on a heading with nothing beneath.
     *
     * @return how many sections went into the list, where the Locked head goes next
     */
    private int appendRuns(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull ShopEngine engine, @Nonnull Subject subject, @Nonnull List<Run> runs, long now) {
        int section = 0;
        int budget = MAX_TILES;
        for (Run run : runs) {
            if (budget <= 0) {
                break;
            }
            List<ShopOffer> shown = run.offers().subList(0, Math.min(run.offers().size(), budget));
            budget -= shown.size();
            String grid = TilePainter.section(cmd, LIST, section++, run.heading(), run.meta());
            List<WareTile> tiles = new ArrayList<>(shown.size());
            for (ShopOffer offer : shown) {
                tiles.add(wareTile(engine, subject, offer, now, 0));
            }
            paintWares(cmd, events, grid, shown, tiles);
        }
        return section;
    }

    /**
     * The Locked head after the runs ({@link TilePainter#fold}, its count every locked row), and under it one titled
     * run per group: what opens it as its heading, how far he is as its meta, its rows as ware tiles, dimmed with the
     * lock as every locked ware reads. Every group is appended in this build, the ones past the preview hidden behind
     * the kit's "Show N more" row, so opening the head and showing the rest are partial updates that keep the scroll
     * and every binding (the head and the row, recorded for {@link #toggleLocked} and {@link #showAllLocked}). Choosing
     * the Locked run shows every group open, with a head that does not fold.
     */
    private void appendLocked(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
            @Nonnull ShopEngine engine, @Nonnull Subject subject, @Nonnull ShopPlan.Plan plan, int index,
            @Nonnull Map<String, ShopOffer> offers, long now) {
        ShopPlan.Locked locked = plan.locked();
        if (locked == null) {
            return;
        }
        String fold = TilePainter.fold(cmd, events, LIST, index, text("shop.locked.head"), locked.rows(),
                locked.open(), plan.lockedOnly() ? null : EventData.of("Action", "fold_locked"));
        String rows = TilePainter.foldRows(fold);
        List<ShopPlan.Group> groups = locked.groups();
        for (int g = 0; g < groups.size(); g++) {
            ShopPlan.Group group = groups.get(g);
            String grid = TilePainter.section(cmd, rows, g, group.heading(), group.meta());
            if (g >= locked.shownGroups()) {
                String root = TilePainter.sectionRoot(rows, g);
                TilePainter.setShown(cmd, root, false);
                lockedHeld.add(root);
            }
            List<ShopOffer> shown = new ArrayList<>(group.rows().size());
            List<WareTile> tiles = new ArrayList<>(group.rows().size());
            for (ShopPlan.Row row : group.rows()) {
                ShopOffer offer = offers.get(CommerceText.normalize(row.offerId()));
                if (offer != null) {
                    shown.add(offer);
                    tiles.add(wareTile(engine, subject, offer, now, row.alsoNeeds()));
                }
            }
            paintWares(cmd, events, grid, shown, tiles);
        }
        if (locked.hiddenRows() > 0) {
            lockedMore = TilePainter.showMore(cmd, events, rows, groups.size(), locked.hiddenRows(),
                    EventData.of("Action", "more_locked"));
        }
        lockedFold = fold;
        lockedFoldOpen = locked.open();
    }

    /** Ware tiles into a run's grid, each bound to select its offer, recording each tile's selector for a partial. */
    private void paintWares(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events, @Nonnull String grid,
            @Nonnull List<ShopOffer> shown, @Nonnull List<WareTile> tiles) {
        List<String> selectors = TilePainter.wares(cmd, events, grid, tiles,
                tile -> EventData.of("Action", "select").append("OfferId", tile.id()));
        for (int i = 0; i < shown.size(); i++) {
            // An offer drawn twice (two shelves landing on it) answers with its first tile.
            wareOf.putIfAbsent(CommerceText.normalize(shown.get(i).offerId()), selectors.get(i));
        }
    }

    // ==================== the plan's inputs ====================

    /**
     * What stands between this buyer and every listed offer, by normalized id, for {@link ShopPlan}: buyable now,
     * owned (a lifetime limit spent), refused by a requirement (a gate token, which a shortfall, a full bag or a daily
     * limit never is), kept off the page while locked by its own {@code Listing.RequirePrerequisites}, and every unmet
     * requirement in the order the engine asks them, the token's own record when the records name nothing (a reward
     * row's lock).
     */
    @Nonnull
    private Map<String, ShopPlan.Status> statusesOf(@Nonnull ShopEngine engine, @Nonnull Subject subject,
            @Nonnull List<Run> runs, long now) {
        Map<String, ShopPlan.Status> out = new LinkedHashMap<>();
        for (Run run : runs) {
            for (ShopOffer offer : run.offers()) {
                String id = CommerceText.normalize(offer.offerId());
                if (out.containsKey(id)) {
                    continue;
                }
                out.put(id, ShopStatuses.of(engine, subject, offer, checkOf(engine, subject, offer, now)));
            }
        }
        return out;
    }

    /** The page's runs as the plan reads them: each one's kind, id and offer ids, in order. */
    @Nonnull
    private static List<ShopPlan.Run> planRuns(@Nonnull List<Run> runs) {
        List<ShopPlan.Run> out = new ArrayList<>(runs.size());
        for (Run run : runs) {
            List<String> ids = new ArrayList<>(run.offers().size());
            for (ShopOffer offer : run.offers()) {
                ids.add(offer.offerId());
            }
            out.add(new ShopPlan.Run(run.kind(), run.runId(), ids));
        }
        return out;
    }

    /**
     * The plan's runs as the page paints them: each page run the plan kept, by its kind and id, holding the offers the
     * plan kept in it, in the plan's order.
     */
    @Nonnull
    private static List<Run> pageRuns(@Nonnull List<Run> runs, @Nonnull List<ShopPlan.Run> planned) {
        Map<String, Run> byKey = new LinkedHashMap<>();
        for (Run run : runs) {
            byKey.putIfAbsent(ShopSections.runKey(run.kind(), run.runId()), run);
        }
        List<Run> out = new ArrayList<>(planned.size());
        for (ShopPlan.Run plan : planned) {
            Run run = byKey.get(ShopSections.runKey(plan.kind(), plan.id()));
            if (run == null) {
                continue;
            }
            if (plan.offerIds().size() == run.offers().size()) {
                out.add(run);
                continue;
            }
            Map<String, ShopOffer> mine = new LinkedHashMap<>();
            for (ShopOffer offer : run.offers()) {
                mine.putIfAbsent(CommerceText.normalize(offer.offerId()), offer);
            }
            List<ShopOffer> kept = new ArrayList<>(plan.offerIds().size());
            for (String id : plan.offerIds()) {
                ShopOffer offer = mine.get(CommerceText.normalize(id));
                if (offer != null) {
                    kept.add(offer);
                }
            }
            out.add(new Run(run.heading(), run.meta(), kept, run.kind(), run.runId()));
        }
        return out;
    }

    /** Every offer the runs hold, by normalized id, the first of a repeated one. */
    @Nonnull
    private static Map<String, ShopOffer> offersOf(@Nonnull List<Run> runs) {
        Map<String, ShopOffer> out = new LinkedHashMap<>();
        for (Run run : runs) {
            for (ShopOffer offer : run.offers()) {
                out.putIfAbsent(CommerceText.normalize(offer.offerId()), offer);
            }
        }
        return out;
    }

    /** This build's purchase check for one listed offer, asked of the engine once. */
    @Nonnull
    private ShopEngine.PurchaseCheck checkOf(@Nonnull ShopEngine engine, @Nonnull Subject subject,
            @Nonnull ShopOffer offer, long now) {
        return checked.computeIfAbsent(CommerceText.normalize(offer.offerId()),
                id -> engine.canPurchase(subject, offer, now));
    }

    /**
     * One offer as its tile reads: its picture, name and price, the pill counting what its limits
     * leave, dimmed when it is out of reach (the lock when a requirement or a switch stands in the
     * way), its whole name and the refusal it would answer with as the tooltip, and the selected look
     * on the offer the panel shows. A locked row with more unmet requirements than its group's
     * ({@code alsoNeeds}) says how many on its pill, and the tooltip names each.
     */
    @Nonnull
    private WareTile wareTile(@Nonnull ShopEngine engine, @Nonnull Subject subject,
            @Nonnull ShopOffer offer, long now, int alsoNeeds) {
        ShopEngine.PurchaseCheck check = checkOf(engine, subject, offer, now);
        Reach reach = reachOf(check);
        Cost price = engine.priceFor(subject, offer);
        CurrencyEngine currencies = CommerceDefaults.currencyEngine();
        Picture costPicture = Picture.NONE;
        Message cost = text("shop.tile.free");
        if (!price.isFree()) {
            long amount = 0L;
            boolean found = false;
            for (Map.Entry<String, Long> entry : price.currencies().entrySet()) {
                CurrencyDef def = currencies.catalog().get(entry.getKey());
                costPicture = Picture.item(def == null ? null : CurrencyText.iconOf(def));
                amount = entry.getValue() == null ? 0L : entry.getValue().longValue();
                found = true;
                break;
            }
            if (!found) {
                for (ItemCost item : price.items()) {
                    if (item != null && !item.isBlank()) {
                        costPicture = Picture.item(item.item());
                        amount = item.count();
                        found = true;
                        break;
                    }
                }
            }
            if (found) {
                // Every component is owed under All, so the tile says how many more there are; under Any
                // the first one alone pays, so its amount is the whole story.
                int others = price.componentCount() - 1;
                cost = others > 0 && price.combine() != Cost.Combine.ANY
                        ? text("shop.tile.cost_more", amount, others) : Msg.num(amount);
            }
        }
        Message name = offerName(offer);
        Pill badge = alsoNeeds > 0 ? Pill.of(text("shop.badge.also_needs", alsoNeeds), Tone.WAITING)
                : limitBadge(offer, subject, now);
        return new WareTile(offer.offerId(), name, Picture.item(pictureOf(offer)), costPicture,
                cost, reach == Reach.SHORT, badge,
                reach == Reach.LIMITED, reach == Reach.LOCKED,
                tileTooltip(engine, subject, offer, name, check),
                CommerceText.sameId(offer.offerId(), selectedOfferId));
    }

    /**
     * The item whose picture stands for an offer: its own {@code Icon}, else whatever its first reward
     * can supply (the fallback the offer's {@code Icon} documents), else none.
     */
    @Nullable
    private String pictureOf(@Nonnull ShopOffer offer) {
        String icon = offer instanceof ShopEntryOffer entry ? entry.asset().getIcon() : null;
        if (icon != null && !icon.isBlank()) {
            return icon;
        }
        List<RewardChip> chips = RewardChips.chipsFor(offer.rewards(), deps.rewardChips());
        return chips.isEmpty() ? null : chips.get(0).iconItemId();
    }

    private static void showEmpty(@Nonnull UICommandBuilder cmd, @Nonnull Message line) {
        cmd.set("#EmptyLabel.TextSpans", line);
        cmd.set("#EmptyLabel.Visible", true);
        cmd.set("#RightPanel.Visible", false);
    }

    // ==================== the detail panel ====================

    /**
     * Paint the right-hand panel for {@code offer}. IDEMPOTENT, so a partial update can re-render it
     * in place for a newly selected or just-bought offer: it clears every appended container first
     * and sets EVERY conditional control's visibility explicitly, so nothing from the previous offer
     * survives.
     */
    private void renderDetail(@Nonnull UICommandBuilder cmd, @Nonnull ShopEngine engine,
            @Nonnull Subject subject, @Nonnull ShopOffer offer, long now) {
        cmd.clear("#RewardsList");
        cmd.clear("#StatusList");
        cmd.set("#RightPanel.Visible", true);
        cmd.set("#Flavor.Visible", false);
        cmd.set("#RewardsHeader.Visible", false);
        cmd.set("#LimitLabel.Visible", false);
        cmd.set("#RerollBtn.Visible", false);
        cmd.set("#RerollCostRow.Visible", false);
        cmd.set("#DetailCategory.Visible", false);
        cmd.set("#StatusNote.Visible", false);

        ContentTextAsset text = textOf(offer);
        cmd.set("#DetailTitle.TextSpans", offerName(offer));
        // The tile's own picture, larger; the row closes up when the offer has none.
        cmd.set("#DetailPicRow.Visible", IconRenderer.applyPlainIcon(cmd, "#DetailPic", pictureOf(offer), null));
        Message flavor = CommerceText.flavor(text, deps.titleArgs());
        if (flavor != null) {
            cmd.set("#Flavor.TextSpans", flavor);
            cmd.set("#Flavor.Visible", true);
        }
        String category = categoryOf(offer);
        if (category != null) {
            cmd.set("#DetailCategory.TextSpans", categoryHeading(category));
            cmd.set("#DetailCategory.Visible", true);
        }

        CurrencyEngine currencies = CommerceDefaults.currencyEngine();
        Cost price = engine.priceFor(subject, offer);
        cmd.set("#CostHeader.TextSpans", text(price.combine() == Cost.Combine.ANY
                ? "shop.header.cost_any" : "shop.header.cost"));
        CommerceChips.render(cmd, "#CostRow",
                CommerceChips.price(price, currencies, subject, deps.currencyNames()), MAX_CHIPS);

        renderLimits(cmd, engine, subject, offer, now);
        renderRewards(cmd, offer);

        ShopEngine.PurchaseCheck check = engine.canPurchase(subject, offer, now);
        ZigRichButton.text(cmd, "#BuyBtn", text(price.isFree() ? "shop.action.take" : "shop.action.buy"));
        cmd.set("#BuyBtn.Visible", true);
        if (!check.ok()) {
            // The button stays BOUND: the press re-checks and answers with the same line as a toast,
            // so a stale screen can never silently do nothing.
            paintLocked(cmd, "#BuyBtn");
            renderStatus(cmd, engine, subject, offer, check.reason());
        } else {
            // A partial repaint keeps the last offer's grey: put the authored look back.
            paintUnlocked(cmd, "#BuyBtn", "ZigRichPrimaryBtnStyle");
            ZigRichButton.color(cmd, "#BuyBtn", BUY_TEXT);
        }
        renderReroll(cmd, engine, subject, offer, now);
    }

    /** How much of a capped offer is left, as the line under the price. */
    private void renderLimits(@Nonnull UICommandBuilder cmd, @Nonnull ShopEngine engine,
            @Nonnull Subject subject, @Nonnull ShopOffer offer, long now) {
        PurchaseLimits limits = offer.limits();
        if (limits == null || limits.isOpen()) {
            return;
        }
        long day = ShopEngine.epochDay(now);
        List<Message> parts = new ArrayList<>();
        if (limits.daily() != null) {
            parts.add(text("shop.limit.daily",
                    CommerceStores.get().purchasesToday(subject, offer.offerId(), day),
                    limits.daily().intValue()));
        }
        if (limits.total() != null) {
            parts.add(text("shop.limit.total",
                    CommerceStores.get().purchasesTotal(subject, offer.offerId()),
                    limits.total().intValue()));
        }
        if (parts.isEmpty()) {
            return;
        }
        Message line = parts.get(0);
        for (int i = 1; i < parts.size(); i++) {
            line = Msg.join(line, Msg.raw("   "), parts.get(i));
        }
        cmd.set("#LimitLabel.TextSpans", line);
        cmd.set("#LimitLabel.Visible", true);
    }

    private void renderRewards(@Nonnull UICommandBuilder cmd, @Nonnull ShopOffer offer) {
        List<RewardChip> chips = RewardChips.chipsFor(offer.rewards(), deps.rewardChips());
        if (chips.isEmpty()) {
            return;
        }
        cmd.set("#RewardsHeader.TextSpans", text("shop.header.rewards"));
        cmd.set("#RewardsHeader.Visible", true);
        int shown = Math.min(chips.size(), MAX_LINES);
        for (int i = 0; i < shown; i++) {
            RewardChip chip = chips.get(i);
            CommerceChips.setRewardLine(cmd, CommerceChips.appendLine(cmd, "#RewardsList", i), chip,
                    CommerceChips.COLOR_LINE);
        }
    }

    /**
     * Why this offer is out of reach, one line per thing the player can act on, in the status note
     * ({@link CommerceChips#setNote}), which wraps where a detail line would cut a long requirement short.
     *
     * <p>A gate refusal names every unmet requirement ({@link #refusalLines}), the way the board's
     * locked contract does; a shortfall names the wallet or the item it is short of, resolved HERE so
     * it reads in the player's own language; every other commerce refusal is the engine's token
     * turned into its own sentence.
     */
    private void renderStatus(@Nonnull UICommandBuilder cmd, @Nonnull ShopEngine engine,
            @Nonnull Subject subject, @Nonnull ShopOffer offer, @Nullable String reason) {
        CommerceChips.setNote(cmd, "#StatusNote", refusalLines(engine, subject, offer, reason));
    }

    /**
     * A refusal as the lines it reads with. When a gate refused, every unmet requirement is rendered
     * from the evaluator's records ({@link ShopEngine#gateRefusals}) through the shared lock-reason
     * mapping, the same words every other locked surface shows: a reputation rank by its name and
     * the reputation's ("Friendly with the Hallowed"), an either-or gate as "Unlocked by: A or B".
     * The bare token drops what a factor asks for, so it is only the fallback, for a gate whose
     * records name nothing. Any other refusal is its one line ({@link #refusalLine}).
     */
    @Nonnull
    private List<Message> refusalLines(@Nonnull ShopEngine engine, @Nonnull Subject subject,
            @Nonnull ShopOffer offer, @Nullable String reason) {
        if (GateRefusal.fromToken(reason) != null) {
            List<Message> lines = LockReasons.linesOf(engine.gateRefusals(subject, offer));
            if (!lines.isEmpty()) {
                return lines;
            }
        }
        return List.of(refusalLine(reason));
    }

    /**
     * A ware's hover text: its whole name, since a long one can run past the tile's lines, and when it cannot be
     * bought, its refusal's lines under it.
     */
    @Nonnull
    private Message tileTooltip(@Nonnull ShopEngine engine, @Nonnull Subject subject, @Nonnull ShopOffer offer,
            @Nonnull Message name, @Nonnull ShopEngine.PurchaseCheck check) {
        if (check.ok()) {
            return name;
        }
        List<Message> lines = new ArrayList<>();
        lines.add(name);
        lines.addAll(refusalLines(engine, subject, offer, check.reason()));
        return CommerceChips.stacked(lines);
    }

    /**
     * The reroll footer, for an offer that came off a rotating shelf. Shown only when the shelf
     * offers rerolls at all; when the period's rerolls are spent the button is left visible and
     * LOCKED with the reason beside it, so the limit is legible rather than the control simply
     * vanishing.
     */
    private void renderReroll(@Nonnull UICommandBuilder cmd, @Nonnull ShopEngine engine,
            @Nonnull Subject subject, @Nonnull ShopOffer offer, long now) {
        ShelfPosition at = shelfOf.get(CommerceText.normalize(offer.offerId()));
        if (at == null) {
            return;
        }
        ShelfSpec shelf = shelfById(at.shelfId());
        if (shelf == null || shelf.reroll() == null) {
            return;
        }
        cmd.set("#RerollBtn.Visible", true);
        boolean armed = rerollArm.isArmed(armKey(offer.offerId()), now);
        ZigRichButton.text(cmd, "#RerollBtn",
                text(armed ? "action.confirm" : "shop.action.reroll"));
        ZigRichButton.color(cmd, "#RerollBtn", armed ? CommerceChips.COLOR_SHORT : REROLL_TEXT);

        ShopEngine.PurchaseCheck check = engine.canRerollShelf(subject, shelf, at.position(), now);
        if (!check.ok()) {
            paintLocked(cmd, "#RerollBtn");
            // The status list holds only this line (the purchase's own refusal is the note above it), and
            // renderDetail cleared it, so it is row 0.
            CommerceChips.setLine(cmd, CommerceChips.appendLine(cmd, "#StatusList", 0),
                    refusalLine(check.reason()), CommerceChips.COLOR_REFUSAL);
            return;
        }
        // Its words were set above; its fill may still be the last offer's grey.
        paintUnlocked(cmd, "#RerollBtn", "ZigRichRowBtnStyle");
        Cost price = shelf.reroll().cost();
        if (!price.isFree()) {
            cmd.set("#RerollCostRow.Visible", true);
            CommerceChips.render(cmd, "#RerollCostRow", CommerceChips.price(price,
                    CommerceDefaults.currencyEngine(), subject, deps.currencyNames()), MAX_CHIPS);
        }
    }

    // ==================== events ====================

    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull ShopEventData data) {
        Player player = store.getComponent(ref, Player.getComponentType());
        if (player == null) {
            // Nobody to act for, but the client still hears back, or it waits on its click.
            this.sendUpdate(new UICommandBuilder(), new UIEventBuilder(), false);
            return;
        }
        String action = data.action;
        if (action == null || "close".equals(action)) {
            player.getPageManager().setPage(ref, store, Page.None);
            return;
        }
        if ("select".equals(action)) {
            selectOffer(ref, store, player, data.offerId);
            return;
        }
        if ("fold_locked".equals(action)) {
            toggleLocked(ref, store, player);
            return;
        }
        if ("more_locked".equals(action)) {
            showAllLocked(ref, store, player);
            return;
        }
        if ("filter_run".equals(action) || "filter_kind".equals(action)) {
            // A filter change reshuffles the whole list, so it rebuilds, and an armed confirm must
            // not survive a reshuffle that can move the selection it was armed behind.
            rerollArm.reset();
            String value = filterValue(data.dropdownValue);
            if ("filter_run".equals(action)) {
                this.runFilter = value;
            } else {
                this.kindFilter = value;
            }
            // REOPEN-OK: a filter is a change of view; the reshuffled list lands at its top
            player.getPageManager().openCustomPage(ref, store, this);
            return;
        }

        StorefrontAsset asset = shopAsset();
        if (asset != null && !asset.existsIn(WhereAxis.viewer(store))) {
            // A page left open across a move into a world this storefront is not in: it sells and
            // rerolls nothing there, refuses as a switched-off one does, and reopens closed.
            showToast(ToastKind.ERROR, refusalLine(ShopEngine.REASON_DISABLED));
            // REOPEN-OK: the storefront is not in this world, so the whole page turns to its closed line
            player.getPageManager().openCustomPage(ref, store, this);
            return;
        }
        Subject subject = subjectOf(store, ref);
        ShopEngine engine = CommerceEngines.shopsAt(shopId);
        ShopOffer offer = selectedOfferId == null ? null : engine.catalog().offer(selectedOfferId);
        if (subject != null && offer != null) {
            if ("buy".equals(action)) {
                doBuy(engine, subject, offer);
            } else if ("reroll".equals(action)) {
                doReroll(engine, subject, offer);
            }
        }
        // A purchase moves a balance, a limit and possibly the whole shelf, so the wallets, the
        // whole list and the panel are painted again on what now stands, in place where the list
        // can be (repaintInPlace), so it keeps its scroll; a press with nothing to act on (no
        // subject, its offer gone) shows the truth the same way.
        refresh(ref, store);
    }

    /**
     * Swap the selected tile and re-render the detail panel in place, so the grid keeps its scroll
     * position. Falls back to painting the whole list again ({@link #refresh}: in place where it
     * can, else a reopen) when the clicked tile is not one the last paint recorded, because an
     * unresolved selector disconnects the player.
     */
    private void selectOffer(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull Player player, @Nullable String offerId) {
        // An arm left standing behind a different tile would charge for a click that was never about
        // it, so changing what the panel shows forgets every arm.
        rerollArm.reset();
        ShopEngine engine = CommerceEngines.shopsAt(shopId);
        ShopOffer offer = offerId == null ? null : engine.catalog().offer(offerId);
        String tile = offerId == null ? null : wareOf.get(CommerceText.normalize(offerId));
        Subject subject = subjectOf(store, ref);
        if (offer == null || tile == null || subject == null) {
            this.selectedOfferId = offerId;
            refresh(ref, store);
            return;
        }
        String previous = this.selectedOfferId;
        this.selectedOfferId = offer.offerId();
        UICommandBuilder cmd = new UICommandBuilder();
        String oldTile = previous == null ? null : wareOf.get(CommerceText.normalize(previous));
        if (oldTile != null && !oldTile.equals(tile)) {
            TilePainter.selectWare(cmd, oldTile, false);
        }
        TilePainter.selectWare(cmd, tile, true);
        renderDetail(cmd, engine, subject, offer, System.currentTimeMillis());
        this.sendUpdate(cmd, new UIEventBuilder(), false);
    }

    /**
     * Open or fold the Locked head in place, so the list keeps its scroll: its runs were appended and bound in the last
     * paint of the list, so this only flips their visibility and the chevron. His word holds for the rest of the visit.
     * With no head recorded (a press left from a screen since painted without one) it paints the page again instead.
     */
    private void toggleLocked(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull Player player) {
        String fold = lockedFold;
        if (fold == null) {
            refresh(ref, store);
            return;
        }
        boolean open = !lockedFoldOpen;
        this.lockedOpen = open;
        this.lockedFoldOpen = open;
        UICommandBuilder cmd = new UICommandBuilder();
        TilePainter.openFold(cmd, fold, open);
        this.sendUpdate(cmd, new UIEventBuilder(), false);
    }

    /**
     * Show every group the Locked head's Show more row held back, in place, and take the row away; his word holds for
     * the rest of the visit. With no row recorded it paints the page again, which then draws every group.
     */
    private void showAllLocked(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull Player player) {
        this.lockedExpanded = true;
        String more = lockedMore;
        if (more == null) {
            refresh(ref, store);
            return;
        }
        UICommandBuilder cmd = new UICommandBuilder();
        for (String root : lockedHeld) {
            TilePainter.setShown(cmd, root, true);
        }
        TilePainter.setShown(cmd, more, false);
        lockedHeld.clear();
        this.lockedMore = null;
        this.sendUpdate(cmd, new UIEventBuilder(), false);
    }

    /**
     * Buy what the panel is showing. The engine re-runs every check itself, so an offer that rotated
     * out or a limit that filled between render and click refuses with its own line rather than
     * charging.
     */
    private void doBuy(@Nonnull ShopEngine engine, @Nonnull Subject subject, @Nonnull ShopOffer offer) {
        rerollArm.reset();
        ShopEngine.PurchaseOutcome outcome =
                engine.purchase(subject, offer, System.currentTimeMillis());
        if (!outcome.ok()) {
            // The first of the lines the panel shows for it, so a gate names what it asks for here too.
            showToast(ToastKind.ERROR, refusalLines(engine, subject, offer, outcome.reason()).get(0));
            return;
        }
        showToast(purchaseToast(offer, outcome));
    }

    /**
     * The toast a completed purchase floats: the consumer's own when it has one, else this library's
     * line, and the queued variant when some of what was bought is waiting for the next connect -
     * because a player who paid and saw nothing arrive needs to be told why.
     *
     * <p>Under the headline, one row per thing the purchase actually handed over: the grant pass's
     * receipt, read through the same chip source the offer card previewed the payout with, so a
     * rolled table lists the items it produced and a reward still waiting for the next connect adds
     * no row. A bare headline left the player to guess what "Bought X" put in their bag. Whichever line
     * it is, it plays the purchase sound ({@link CommercePageDeps#resolvePurchaseToast}).
     */
    @Nonnull
    private ToastSpec purchaseToast(@Nonnull ShopOffer offer,
            @Nonnull ShopEngine.PurchaseOutcome outcome) {
        return deps.resolvePurchaseToast(offer.offerId(), () -> {
            List<RewardSpec> receipt = outcome.grants() == null ? List.of() : outcome.grants().receipt();
            return ToastSpec.of(ToastKind.REWARD, outcome.anyQueued()
                    ? text("shop.toast.bought_queued", offerName(offer))
                    : text("shop.toast.bought", offerName(offer)))
                    .withLines(RewardToastLines.lines(receipt, deps.rewardChips(),
                            dropped -> text("shop.toast.more", dropped)));
        });
    }

    /**
     * Swap the shown offer for another from its shelf slot, behind two clicks when it costs
     * anything: the first press arms and says the price, a second inside the window goes through.
     */
    private void doReroll(@Nonnull ShopEngine engine, @Nonnull Subject subject,
            @Nonnull ShopOffer offer) {
        ShelfPosition at = shelfOf.get(CommerceText.normalize(offer.offerId()));
        ShelfSpec shelf = at == null ? null : shelfById(at.shelfId());
        if (shelf == null || shelf.reroll() == null) {
            return;
        }
        long now = System.currentTimeMillis();
        ShopEngine.PurchaseCheck probe = engine.canRerollShelf(subject, shelf, at.position(), now);
        if (!probe.ok()) {
            showToast(ToastKind.ERROR, refusalLine(probe.reason()));
            return;
        }
        Cost price = shelf.reroll().cost();
        if (!price.isFree() && !rerollArm.confirm(armKey(offer.offerId()), now)) {
            showToast(ToastKind.WARNING, text("shop.toast.reroll_confirm", priceLine(price, subject)));
            return;
        }
        ShopEngine.RerollResult result = engine.rerollShelf(subject, shelf, at.position(), now);
        if (!result.ok()) {
            showToast(ToastKind.ERROR, refusalLine(result.reason()));
            return;
        }
        // Keep the player looking at the slot they just paid to change, not at whatever sorts first.
        this.selectedOfferId = result.newId();
    }

    // ==================== text ====================

    /** What an offer is CALLED, with a generated row's arguments resolved through the deps seam. */
    @Nonnull
    private Message offerName(@Nonnull ShopOffer offer) {
        return CommerceText.title(textOf(offer), deps.titleArgs(), text("shop.offer.untitled"));
    }

    @Nullable
    private static ContentTextAsset textOf(@Nonnull ShopOffer offer) {
        return offer instanceof ShopEntryOffer entry ? entry.asset().getText() : null;
    }

    @Nullable
    private static String categoryOf(@Nonnull ShopOffer offer) {
        if (!(offer instanceof ShopEntryOffer entry) || entry.asset().getListing() == null) {
            return null;
        }
        String category = CommerceText.normalize(entry.asset().getListing().getCategory());
        return category.isEmpty() ? null : category;
    }

    /** One refusal token as a sentence, with whatever it named resolved in the player's language. */
    @Nonnull
    private Message refusalLine(@Nullable String reason) {
        CommerceRefusals.Refusal refusal = CommerceRefusals.of(reason);
        if (refusal.line() != null) {
            return refusal.line();
        }
        if (refusal.currencyId() != null) {
            return text(refusal.key(), CommerceChips.nameOf(CommerceDefaults.currencyEngine(),
                    refusal.currencyId(), deps.currencyNames()));
        }
        if (refusal.itemId() != null) {
            return text(refusal.key(), CommerceChips.itemName(refusal.itemId()));
        }
        return text(refusal.key());
    }

    /** A price as one readable phrase, for the line that asks a player to confirm paying it. */
    @Nonnull
    private Message priceLine(@Nonnull Cost price, @Nonnull Subject subject) {
        CurrencyEngine currencies = CommerceDefaults.currencyEngine();
        String primary = price.primaryCurrencyId();
        if (primary != null) {
            return CommerceChips.amountAndName(currencies, primary, price.amountOf(primary),
                    deps.currencyNames());
        }
        return Msg.num(price.componentCount());
    }

    /**
     * How much of a capped offer is left, as the pill on its tile: what is left in the available
     * tone, none today in the waiting tone (it comes back tomorrow), sold out in the blocked tone.
     */
    @Nullable
    private Pill limitBadge(@Nonnull ShopOffer offer, @Nonnull Subject subject, long now) {
        PurchaseLimits limits = offer.limits();
        if (limits == null || limits.isOpen()) {
            return null;
        }
        long day = ShopEngine.epochDay(now);
        long remainingDay = limits.daily() == null ? Long.MAX_VALUE
                : Math.max(0, limits.daily().intValue()
                        - CommerceStores.get().purchasesToday(subject, offer.offerId(), day));
        long remainingTotal = limits.total() == null ? Long.MAX_VALUE
                : Math.max(0, limits.total().intValue()
                        - CommerceStores.get().purchasesTotal(subject, offer.offerId()));
        long remaining = Math.min(remainingDay, remainingTotal);
        if (remaining == 0) {
            return remainingTotal == 0 ? Pill.of(text("shop.badge.sold_out"), Tone.BLOCKED)
                    : Pill.of(text("shop.badge.none_today"), Tone.WAITING);
        }
        if (remaining == Long.MAX_VALUE) {
            return null;
        }
        return Pill.of(text("shop.badge.left", remaining), Tone.AVAILABLE);
    }

    /** What stands between this buyer and this offer, as the engine's own check answers it. */
    @Nonnull
    private static Reach reachOf(@Nonnull ShopEngine.PurchaseCheck check) {
        if (check.ok()) {
            return Reach.READY;
        }
        String reason = check.reason() == null ? "" : check.reason();
        if (reason.startsWith(ShopEngine.REASON_SHORT_CURRENCY) || reason.startsWith(ShopEngine.REASON_SHORT_ITEM)) {
            return Reach.SHORT;
        }
        if (ShopEngine.REASON_NO_ROOM.equals(reason)) {
            return Reach.NO_ROOM;
        }
        if (ShopEngine.REASON_LIMIT_DAILY.equals(reason) || ShopEngine.REASON_LIMIT_TOTAL.equals(reason)) {
            return Reach.LIMITED;
        }
        return Reach.LOCKED;
    }

    /**
     * Grey a button that will refuse, without unbinding it, so the press still answers with a reason: the kit's locked
     * button ({@code ZigButtonLockedStyle}, the game's patch dimmed to the band's body in every state) and its words
     * ({@code ZigButtonLockedLabelStyle}, the button label in the muted ink).
     */
    private static void paintLocked(@Nonnull UICommandBuilder cmd, @Nonnull String selector) {
        ZigStyles.apply(cmd, selector + ".Style", ZigStyles.Name.BUTTON_LOCKED, null);
        ZigStyles.apply(cmd, selector + " " + ZigRichButton.LABEL + ".Style", ZigStyles.Name.BUTTON_LOCKED_LABEL,
                null);
    }

    /**
     * Undo {@link #paintLocked}'s look on a button that will take the press: its authored style sent whole by
     * reference, as the kit swaps a button style ({@code ZigStyles}). A selection is a partial repaint, so without
     * this a button greyed for the last offer stays grey on one the player can take. The caller sets the words' colour
     * ({@link ZigRichButton#color}), which is all the locked words differ by from the authored ones (both the kit's
     * button label).
     */
    private static void paintUnlocked(@Nonnull UICommandBuilder cmd, @Nonnull String selector,
            @Nonnull String styleName) {
        cmd.set(selector + ".Style", Value.<String>ref(BUTTON_STYLES, styleName));
    }

    private static void setIcon(@Nonnull UICommandBuilder cmd, @Nonnull String slotSelector,
            @Nonnull String gridSelector, @Nullable String itemId) {
        if (itemId == null || itemId.isBlank()) {
            cmd.set(slotSelector + ".Visible", false);
            return;
        }
        try {
            cmd.set(gridSelector + ".Slots", List.of(new ItemGridSlot(new ItemStack(itemId, 1))));
            cmd.set(slotSelector + ".Visible", true);
        } catch (Throwable ignored) {
            cmd.set(slotSelector + ".Visible", false);
        }
    }

    private static void bindAction(@Nonnull UIEventBuilder events, @Nonnull String selector,
            @Nonnull String action) {
        events.addEventBinding(CustomUIEventBindingType.Activating, selector,
                EventData.of("Action", action), false);
    }

    @Nullable
    private ShelfSpec shelfById(@Nonnull String shelfId) {
        for (ShelfSpec shelf : StorefrontView.shelves(shopId)) {
            if (CommerceText.sameId(shelf.shelfId(), shelfId)) {
                return shelf;
            }
        }
        return null;
    }

    @Nonnull
    private static String armKey(@Nonnull String offerId) {
        return "reroll:" + offerId;
    }

    /** A dropdown's chosen value as a filter: whatever it said, and All when it said nothing. */
    @Nonnull
    private static String filterValue(@Nullable String value) {
        return value == null || value.isBlank() ? ShopSections.FILTER_ALL : value.trim();
    }

    @Nonnull
    private Message text(@Nonnull String key, @Nonnull Object... args) {
        return Msg.tr(PREFIX, DOMAIN + key, args);
    }
}
