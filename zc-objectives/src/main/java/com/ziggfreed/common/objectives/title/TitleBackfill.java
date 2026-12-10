package com.ziggfreed.common.objectives.title;

import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.function.Function;
import java.util.function.Predicate;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.achievement.Achievement;
import com.ziggfreed.common.achievement.AchievementEngine;
import com.ziggfreed.common.commerce.CommerceStore;
import com.ziggfreed.common.commerce.CommerceStores;
import com.ziggfreed.common.commerce.fold.CommerceCatalogs;
import com.ziggfreed.common.commerce.fold.ShopEntryOffer;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.objectives.look.LookRewardKind;
import com.ziggfreed.common.objectives.look.LookUnlocks;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.progress.runtime.ProgressionSystem;
import com.ziggfreed.common.quest.Quest;
import com.ziggfreed.common.quest.QuestEngine;
import com.ziggfreed.common.quest.QuestProgressStore;
import com.ziggfreed.common.quest.QuestStatus;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.ui.name.PlayerNameplates;
import com.ziggfreed.common.util.SafeLog;

/**
 * The login pass that hands a player every title, every mark and every look their achievements, quests and bought shop
 * offers already owe them (a
 * mark's half reads {@code Mark} rows the same way and writes through {@link MarkUnlocks}, then writes the nameplate
 * again; a look's half reads {@code Look} rows and writes through {@link LookUnlocks}). An
 * achievement earned, or a quest collected, before its {@code Title} reward existed (a save from before the
 * title shipped) never paid it, and nothing else would: the reward pays only at the moment of earning or
 * collecting. So at every player-ready each achievement and quest with a {@code Title} reward is read where
 * that reward would have paid: an achievement's row paid on earning once it is earned, its row paid on
 * collecting once it is collected, and a quest's rows (every one pays when it settles or is collected, a
 * parked quest holding them all) once it has been collected at least once.
 *
 * <p>Every write goes through {@link TitleUnlocks}, so a title the player already holds is a no-op that
 * announces nothing, and only a title they lacked draws the unlock notice. A title an admin revoked comes
 * back at the next login while its achievement or collected quest stands; revoking the achievement, or
 * wiping the quest, is what takes it for good.
 *
 * <p>Not behind {@code ProgressionRuntime.usesDefaultStores()}: it reads the runtime's own achievement and
 * quest subjects, so it serves whoever owns the stores, as the tracked-quest HUD does. It runs on the
 * player's world thread, at the ready event's LATE beat (registered by {@link TitleBootstrap}), after the
 * runtime's own maintenance pass has queued.
 */
public final class TitleBackfill {

    private TitleBackfill() {
    }

    /** The ready handler {@link TitleBootstrap} registers: hop to the player's world thread. */
    public static void onPlayerReady(@Nonnull PlayerReadyEvent event) {
        try {
            Player player = event.getPlayer();
            World world = player.getWorld();
            if (world == null) {
                return;
            }
            world.execute(() -> backfillOnWorldThread(player));
        } catch (Throwable t) {
            SafeLog.warn("[title] the login title pass could not be queued", t);
        }
    }

    /** World thread: unlock every title the player's achievements and collected quests owe them. */
    private static void backfillOnWorldThread(@Nonnull Player player) {
        try {
            Ref<EntityStore> ref = player.getReference();
            if (ref == null || !ref.isValid()) {
                return;
            }
            Store<EntityStore> store = ref.getStore();
            PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
            if (playerRef == null) {
                return;
            }
            if (TitleUnlocks.peek(store, ref) != null) {
                Set<String> owed = new LinkedHashSet<>(owedByAchievements(store, ref, TitleRewardKind::titlesIn));
                owed.addAll(owedByQuests(store, ref, TitleRewardKind::titlesIn));
                owed.addAll(owedByOffers(store, ref, TitleRewardKind::titlesIn));
                for (String titleId : owed) {
                    // Each title on its own: one that throws costs itself, never the titles after it.
                    try {
                        TitleUnlocks.unlock(store, ref, playerRef, titleId);
                    } catch (Throwable t) {
                        SafeLog.warn("[title] the login title pass could not unlock '" + titleId + "'", t);
                    }
                }
            }
            backfillMarks(store, ref, playerRef);
            backfillLooks(store, ref, playerRef);
        } catch (Throwable t) {
            SafeLog.warn("[title] the login title pass failed", t);
        }
    }

    /**
     * The looks half of the pass, run whether or not the player carries a title record: every look their achievements,
     * collected quests and bought offers owe them, each on its own guard through {@link LookUnlocks} (an owned look is
     * a silent no-op), so an offer whose reward became a look pays it to whoever bought it. World thread.
     */
    private static void backfillLooks(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef) {
        try {
            if (LookUnlocks.peek(store, ref) == null) {
                return;
            }
            Set<String> owed = new LinkedHashSet<>(owedByAchievements(store, ref, LookRewardKind::looksIn));
            owed.addAll(owedByQuests(store, ref, LookRewardKind::looksIn));
            owed.addAll(owedByOffers(store, ref, LookRewardKind::looksIn));
            for (String lookId : owed) {
                try {
                    LookUnlocks.unlock(store, ref, playerRef, lookId);
                } catch (Throwable t) {
                    SafeLog.warn("[look] the login pass could not give '" + lookId + "'", t);
                }
            }
        } catch (Throwable t) {
            SafeLog.warn("[look] the login look pass failed", t);
        }
    }

    /**
     * The marks half of the pass, run whether or not the player carries a title record: every mark their achievements,
     * collected quests and bought offers owe them, each on its own guard through {@link MarkUnlocks} (a held mark is a
     * silent no-op), then the nameplate written again, so a mark shows above the head from the first ready whatever else
     * runs there. World thread.
     */
    private static void backfillMarks(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef) {
        try {
            if (MarkUnlocks.peek(store, ref) != null) {
                Set<String> owed = new LinkedHashSet<>(owedByAchievements(store, ref, MarkRewardKind::marksIn));
                owed.addAll(owedByQuests(store, ref, MarkRewardKind::marksIn));
                owed.addAll(owedByOffers(store, ref, MarkRewardKind::marksIn));
                for (String markId : owed) {
                    try {
                        MarkUnlocks.unlock(store, ref, playerRef, markId);
                    } catch (Throwable t) {
                        SafeLog.warn("[mark] the login pass could not give '" + markId + "'", t);
                    }
                }
            }
        } catch (Throwable t) {
            SafeLog.warn("[mark] the login mark pass failed", t);
        }
        PlayerNameplates.apply(store, ref);
    }

    /**
     * The titles the player's achievements owe them; none while the achievement switch is off for them. A
     * read that throws costs only this half, never the quests' titles.
     */
    @Nonnull
    private static List<String> owedByAchievements(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull Function<List<RewardSpec>, List<String>> idsIn) {
        try {
            Subject subject = ProgressionRuntime.subjects().achievementSubject(store, ref);
            if (subject == null || !ProgressionRuntime.systemEnabled(ProgressionSystem.ACHIEVEMENT, subject)) {
                return List.of();
            }
            AchievementEngine engine = ProgressionRuntime.achievements();
            return owed(engine.achievements(), id -> engine.isUnlocked(subject, id),
                    id -> engine.isClaimed(subject, id), idsIn);
        } catch (Throwable t) {
            SafeLog.warn("[title] the login title pass could not read the achievements' titles", t);
            return List.of();
        }
    }

    /**
     * The titles the player's collected quests owe them; none while the quest switch is off for them. A read
     * that throws costs only this half, never the achievements' titles.
     */
    @Nonnull
    private static List<String> owedByQuests(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull Function<List<RewardSpec>, List<String>> idsIn) {
        try {
            Subject subject = ProgressionRuntime.subjects().questSubject(store, ref);
            if (subject == null || !ProgressionRuntime.systemEnabled(ProgressionSystem.QUEST, subject)) {
                return List.of();
            }
            QuestEngine engine = ProgressionRuntime.quests();
            QuestProgressStore progress = engine.store();
            return owedByQuests(engine.quests(), id -> collected(progress, subject, id), idsIn);
        } catch (Throwable t) {
            SafeLog.warn("[title] the login title pass could not read the quests' titles", t);
            return List.of();
        }
    }

    /**
     * The titles or marks ({@code idsIn}) the shop offers the player has bought owe them: every offer whose purchase
     * count for them is above 0 owes what its rewards give today, so an offer whose reward was changed after it was
     * bought (a title made a mark) pays the new one at the next login, and a held one is a silent no-op. Nothing where
     * the commerce store keeps no counts. A read that throws costs only this part.
     */
    @Nonnull
    private static List<String> owedByOffers(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull Function<List<RewardSpec>, List<String>> idsIn) {
        try {
            CommerceStore purchases = CommerceStores.get();
            Subject subject = ProgressionRuntime.subjects().questSubject(store, ref);
            if (subject == null || !purchases.recordsPurchases()) {
                return List.of();
            }
            return owedByOffers(CommerceCatalogs.shopContent().offers(),
                    offerId -> purchases.purchasesTotal(subject, offerId) > 0, idsIn);
        } catch (Throwable t) {
            SafeLog.warn("[title] the login pass could not read the shop offers bought", t);
            return List.of();
        }
    }

    /** What {@code offers} owe a player whose purchases {@code bought} accepts, lower-cased, each once, in order. */
    @Nonnull
    static List<String> owedByOffers(@Nonnull Collection<ShopEntryOffer> offers, @Nonnull Predicate<String> bought,
            @Nonnull Function<List<RewardSpec>, List<String>> idsIn) {
        Set<String> owed = new LinkedHashSet<>();
        for (ShopEntryOffer offer : offers) {
            if (offer == null) {
                continue;
            }
            List<String> ids = idsIn.apply(offer.rewards());
            if (!ids.isEmpty() && bought.test(offer.offerId())) {
                owed.addAll(ids);
            }
        }
        return List.copyOf(owed);
    }

    /**
     * The titles {@code catalogue} owes a player, lower-cased, each once, in catalogue order: an
     * achievement's earn-time {@code Title} rows once {@code unlocked} accepts its id, its collect-time rows
     * once {@code claimed} does too. An achievement with no {@code Title} reward is never asked about.
     */
    @Nonnull
    static List<String> owed(@Nonnull Collection<Achievement> catalogue, @Nonnull Predicate<String> unlocked,
            @Nonnull Predicate<String> claimed) {
        return owed(catalogue, unlocked, claimed, TitleRewardKind::titlesIn);
    }

    /** {@link #owed(Collection, Predicate, Predicate)} for the ids {@code idsIn} reads off a reward list (a mark's). */
    @Nonnull
    static List<String> owed(@Nonnull Collection<Achievement> catalogue, @Nonnull Predicate<String> unlocked,
            @Nonnull Predicate<String> claimed, @Nonnull Function<List<RewardSpec>, List<String>> idsIn) {
        Set<String> owed = new LinkedHashSet<>();
        for (Achievement achievement : catalogue) {
            if (achievement == null) {
                continue;
            }
            List<String> onEarn = idsIn.apply(achievement.autoRewards());
            List<String> onCollect = idsIn.apply(achievement.claimRewards());
            if ((onEarn.isEmpty() && onCollect.isEmpty()) || !unlocked.test(achievement.id())) {
                continue;
            }
            owed.addAll(onEarn);
            if (!onCollect.isEmpty() && claimed.test(achievement.id())) {
                owed.addAll(onCollect);
            }
        }
        return List.copyOf(owed);
    }

    /**
     * The titles quest {@code catalogue} owes a player, lower-cased, each once, in catalogue order: every
     * {@code Title} row of a quest once {@code collected} accepts its id. A quest with no {@code Title} reward
     * is never asked about.
     */
    @Nonnull
    static List<String> owedByQuests(@Nonnull Collection<Quest> catalogue, @Nonnull Predicate<String> collected) {
        return owedByQuests(catalogue, collected, TitleRewardKind::titlesIn);
    }

    /** {@link #owedByQuests(Collection, Predicate)} for the ids {@code idsIn} reads off a reward list (a mark's). */
    @Nonnull
    static List<String> owedByQuests(@Nonnull Collection<Quest> catalogue, @Nonnull Predicate<String> collected,
            @Nonnull Function<List<RewardSpec>, List<String>> idsIn) {
        Set<String> owed = new LinkedHashSet<>();
        for (Quest quest : catalogue) {
            if (quest == null) {
                continue;
            }
            List<String> titles = idsIn.apply(quest.rewards());
            if (!titles.isEmpty() && collected.test(quest.id())) {
                owed.addAll(titles);
            }
        }
        return List.copyOf(owed);
    }

    /**
     * Has the player collected {@code questId}'s rewards at least once: it is stored finished and paid
     * ({@code COMPLETED}, never a parked {@code COMPLETED_UNCLAIMED}), or its completion record counts a
     * collection (a repeatable taken up again since). The stored status, not the effective one, which turns a
     * finished repeatable back into an offer.
     */
    private static boolean collected(@Nonnull QuestProgressStore progress, @Nonnull Subject subject,
            @Nonnull String questId) {
        return progress.status(subject, questId) == QuestStatus.COMPLETED
                || progress.completions(subject, questId).claimedCount() > 0;
    }
}
