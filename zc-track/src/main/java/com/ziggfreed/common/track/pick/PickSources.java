package com.ziggfreed.common.track.pick;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.commerce.fold.ShopEntryOffer;
import com.ziggfreed.common.commerce.page.CommercePages;
import com.ziggfreed.common.commerce.page.CommerceText;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.giver.GiverSuccession;
import com.ziggfreed.common.i18n.ListText;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.ServerWideGates;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.progress.runtime.ProgressionSystem;
import com.ziggfreed.common.progress.runtime.ProgressionTexts;
import com.ziggfreed.common.quest.Quest;
import com.ziggfreed.common.shop.asset.ShopConfig;
import com.ziggfreed.common.shop.asset.StorefrontAsset;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * Where a pick is got on this server now: the one answer behind every line and tile saying how a slot's or a saved
 * build's key is come by, so no page names a place that does not teach, sell or give it. {@code onPage} is a pick
 * taken on its track's own page; {@code trainers} the placements teaching it ({@link #trainersOf}); {@code shops} the
 * storefronts with an offer on sale teaching it ({@link PickSellers}; empty text for an offer naming none);
 * {@code quests} the quests on offer whose reward teaches it. Ids only, so two readings compare; the words are made
 * when asked ({@link #where}).
 *
 * <p>A pick no fold lists, or shut for everyone on this server ({@link PickService#shutForEveryone}), is got nowhere.
 * What stands between this one player and a source (a level, a quest first, a price) is never weighed: the source is
 * still where it is got. The one exception is a shop offer kept off every list until it opens, which is a source only
 * for a player it is open to ({@link PickSellers}). A board contract, an achievement or a lootable teaching a pick is
 * no source here.
 */
@Internal
public record PickSources(boolean onPage, @Nonnull List<String> trainers, @Nonnull List<String> shops,
                          @Nonnull List<String> quests) {

    /** Got nowhere on this server. */
    public static final PickSources NONE = new PickSources(false, List.of(), List.of(), List.of());

    public PickSources {
        trainers = List.copyOf(trainers);
        shops = List.copyOf(shops);
        quests = List.copyOf(quests);
    }

    /** Where {@code player} gets {@code pickId} (any case); no lock is asked while they are not live. */
    @Nonnull
    public static PickSources of(@Nonnull UUID player, @Nullable String pickId) {
        Ref<EntityStore> ref = PlayerAccess.liveRef(player);
        return of(pickId, ref == null ? null : GateQuery.of(FactorContext.about(ref.getStore(), ref)));
    }

    /** Where {@code pickId} (any case) is got for {@code query}'s player (null for none live: no lock is asked). */
    @Nonnull
    public static PickSources of(@Nullable String pickId, @Nullable GateQuery query) {
        TrackPicks.PickDef pick = TrackPicks.pick(pickId);
        if (pick == null || PickService.shutForEveryone(pick, query)) {
            return NONE;
        }
        Set<String> shops = new LinkedHashSet<>();
        for (ShopEntryOffer offer : PickSellers.offers(pick.id(), query)) {
            shops.add(TrackKey.normalize(offer.asset().getShop()));
        }
        return new PickSources(TrackTree.inTree(pick), trainersOf(pick), List.copyOf(shops),
                questsTeaching(pick.id(), query));
    }

    /**
     * The placements teaching {@code pick} now: {@link PickTrainers#of}, but none for a choice or a pick only ever
     * taught ({@code TaughtOnly}), which no trainer's page offers whatever its {@code Where} says.
     */
    @Nonnull
    public static List<String> trainersOf(@Nonnull TrackPicks.PickDef pick) {
        return pick.isChoice() || pick.asset().taughtOnly() ? List.of() : PickTrainers.of(pick.asset());
    }

    /** Is it got anywhere at all? */
    public boolean any() {
        return onPage || !trainers.isEmpty() || !shops.isEmpty() || !quests.isEmpty();
    }

    /** Is it on sale in a shop? */
    public boolean sold() {
        return !shops.isEmpty();
    }

    /**
     * Who or what it is got from, as one name a line nests ("A, B or C"): its trainers, then its shops, then the
     * characters giving its quests (a quest nobody standing gives reads by its own title), each name once. Null when
     * none has a name.
     */
    @Nullable
    public Message where() {
        List<Message> names = new ArrayList<>(PickTrainers.namesOf(trainers));
        for (String shop : shops) {
            StorefrontAsset storefront = shop.isEmpty() ? null : ShopConfig.getInstance().resolve(shop);
            if (storefront != null) {
                names.add(CommerceText.title(storefront.getText(), CommercePages.resolvedDeps().titleArgs(),
                        Msg.raw(shop)));
            }
        }
        for (String quest : quests) {
            names.add(questName(quest));
        }
        Set<FormattedMessage> seen = new HashSet<>();
        names.removeIf(name -> !seen.add(name.getFormattedMessage()));
        return ListText.any(names);
    }

    /** The character giving the quest {@code questId}, while one stands and has a name, else the quest's title. */
    @Nonnull
    private static Message questName(@Nonnull String questId) {
        Quest quest = ProgressionRuntime.quests().quest(questId);
        String giver = quest == null ? null : quest.npcViewId();
        Message name = GiverSuccession.stands(giver) ? GiverSuccession.nameOf(giver) : null;
        return name != null ? name : ProgressionTexts.titleOrUntitled(questId);
    }

    /**
     * The quests a player here can still be offered whose reward teaches {@code pickId}: available, not shut for
     * everyone by what they or the paying reward ask, the quest system on for {@code query}'s player.
     */
    @Nonnull
    private static List<String> questsTeaching(@Nonnull String pickId, @Nullable GateQuery query) {
        if (!ProgressionRuntime.isBuilt()) {
            return List.of();
        }
        try {
            Subject subject = subjectOf(query);
            if (subject != null && !ProgressionRuntime.systemEnabled(ProgressionSystem.QUEST, subject)) {
                return List.of();
            }
            List<String> out = new ArrayList<>();
            for (Quest quest : ProgressionRuntime.quests().quests()) {
                if (PickRewardKind.anyTeaches(quest.rewards(), pickId, query) && quest.available()
                        && (query == null || (!ServerWideGates.shuts(quest.requires(), query)
                        && !ServerWideGates.shuts(quest.visibility().showWhen(), query)))) {
                    out.add(quest.id());
                }
            }
            return out;
        } catch (Throwable t) {
            SafeLog.warn("[track] could not read which quests teach '" + pickId + "': " + t.getMessage());
            return List.of();
        }
    }

    @Nullable
    private static Subject subjectOf(@Nullable GateQuery query) {
        if (query == null) {
            return null;
        }
        if (query.subject() != null) {
            return query.subject();
        }
        FactorContext about = query.context();
        return about == null || about.store() == null || about.subject() == null ? null
                : ProgressionRuntime.subjects().questSubject(about.store(), about.subject());
    }
}
