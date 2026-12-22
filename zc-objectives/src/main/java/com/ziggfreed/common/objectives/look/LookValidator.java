package com.ziggfreed.common.objectives.look;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

import javax.annotation.Nonnull;

import com.ziggfreed.common.achievement.Achievement;
import com.ziggfreed.common.commerce.fold.CommerceCatalogs;
import com.ziggfreed.common.commerce.fold.ShopEntryOffer;
import com.ziggfreed.common.entity.title.ZigTitleComponent;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.objectives.title.TitleValidator;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.quest.Quest;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.validation.Finding;
import com.ziggfreed.common.validation.TextKeyAudit;

/**
 * The content audit over the folded looks and the {@code Look} rewards that give them, filed under the {@value #DOMAIN}
 * domain, split as the title and mark audits are: {@link #auditForcingBuild()} the engine walk zc's boot audit runs, the
 * second {@code audit} the pure core a test drives. A look switched off or {@code Abstract} is skipped as a look, yet a
 * reward naming one is not naming an unknown one. Rewards are read on achievements, quests and shop offers, the three
 * places a look is most often paid from.
 *
 * <p>The codes:
 * <ul>
 *   <li>ERROR {@link #ID_UNSAVABLE} (the save format refuses the id), {@link #UNUSABLE_LOOK_REWARD} (a grant refuses
 *       it: no look named, or a reserved character);</li>
 *   <li>WARNING {@link #UNKNOWN_LOOK_REWARD} (given, but no file defines it, so it never shows in the list), and
 *       {@link TextKeyAudit#UNKNOWN_TEXT_KEY} for a {@code Text} key no loaded lang file ships;</li>
 *   <li>INFO {@link #UNNAMED_LOOK} (nothing names it in the picker, so it reads as its id spelled out).</li>
 * </ul>
 */
@Internal
public final class LookValidator {

    public static final String DOMAIN = "look";

    /** The label the look audit's lines carry when it is logged whole (zc's boot audit). */
    public static final String LOG_LABEL = "[look] audit";

    /** The Looks screen's count of what this audit finds ({@code Audit} in {@code OwnerForms/Looks.json}). */
    public static final String FORM_AUDIT = "ziggfreedcommon:looks";

    public static final String ID_UNSAVABLE = "LOOK_ID_UNSAVABLE";
    public static final String UNNAMED_LOOK = "UNNAMED_LOOK";
    public static final String UNKNOWN_LOOK_REWARD = "UNKNOWN_LOOK_REWARD";
    public static final String UNUSABLE_LOOK_REWARD = "UNUSABLE_LOOK_REWARD";

    private LookValidator() {
    }

    /** The engine walk over every folded look and the live achievement, quest and shop catalogues, building the runtime. */
    @Nonnull
    public static List<Finding> auditForcingBuild() {
        try {
            return audit(LookConfig.getInstance().all().values(), ProgressionRuntime.achievements().achievements(),
                    ProgressionRuntime.quests().quests(), liveOffers(), TextKeyAudit.liveCatalogue());
        } catch (Throwable t) {
            SafeLog.warn("[look] the look audit failed: " + t.getMessage(), t);
            return List.of();
        }
    }

    /**
     * The pure core: the looks in id order, then every achievement's rewards, every quest's and every shop offer's, each
     * in id order.
     */
    @Nonnull
    public static List<Finding> audit(@Nonnull Collection<LookAsset> looks,
            @Nonnull Collection<Achievement> achievements, @Nonnull Collection<Quest> quests,
            @Nonnull Collection<ShopEntryOffer> offers, @Nonnull Predicate<String> keyShipped) {
        List<Finding> out = new ArrayList<>();
        List<LookAsset> ordered = new ArrayList<>();
        Set<String> defined = new HashSet<>();
        for (LookAsset look : looks) {
            if (look != null && look.getId() != null) {
                ordered.add(look);
                defined.add(look.getId().toLowerCase(Locale.ROOT));
            }
        }
        ordered.sort(Comparator.comparing(LookAsset::getId));
        for (LookAsset look : ordered) {
            if (look.enabled() && !look.isAbstract()) {
                auditLook(look, keyShipped, out);
            }
        }
        List<Achievement> byAchievement = new ArrayList<>(achievements);
        byAchievement.removeIf(achievement -> achievement == null);
        byAchievement.sort(Comparator.comparing(Achievement::id));
        for (Achievement achievement : byAchievement) {
            String where = "the achievement '" + achievement.id() + "'";
            auditRewards(where, achievement.id(), achievement.autoRewards(), defined, out);
            auditRewards(where, achievement.id(), achievement.claimRewards(), defined, out);
        }
        List<Quest> byQuest = new ArrayList<>(quests);
        byQuest.removeIf(quest -> quest == null);
        byQuest.sort(Comparator.comparing(Quest::id));
        for (Quest quest : byQuest) {
            auditRewards("the quest '" + quest.id() + "'", quest.id(), quest.rewards(), defined, out);
        }
        List<ShopEntryOffer> byOffer = new ArrayList<>(offers);
        byOffer.removeIf(offer -> offer == null);
        byOffer.sort(Comparator.comparing(ShopEntryOffer::offerId));
        for (ShopEntryOffer offer : byOffer) {
            auditRewards("the shop offer '" + offer.offerId() + "'", offer.offerId(), offer.rewards(), defined, out);
        }
        return out;
    }

    private static void auditLook(@Nonnull LookAsset look, @Nonnull Predicate<String> keyShipped,
            @Nonnull List<Finding> out) {
        String id = look.getId();
        String where = "the look '" + id + "'";
        if (ZigTitleComponent.usesReservedDelimiter(id)) {
            out.add(Finding.error(DOMAIN, ID_UNSAVABLE, where + " carries '|' or ':', which a player's saved looks "
                    + "reserve, so no grant can ever give it; rename its file", id));
        }
        ContentTextAsset text = look.text();
        TextKeyAudit.check(out, DOMAIN, id, where + " Text.TitleKey", text == null ? null : text.getTitleKey(),
                keyShipped, "its name falls back to " + LookText.nameKey(id) + ", a DisplayName or its id spelled out");
        TextKeyAudit.check(out, DOMAIN, id, where + " Text.FlavorKey", text == null ? null : text.getFlavorKey(),
                keyShipped, "the line about it falls back to " + LookText.flavorKey(id) + ", or to none");
        if (!TitleValidator.named(text, LookText.nameKey(id), keyShipped)) {
            out.add(Finding.info(DOMAIN, UNNAMED_LOOK, where + " has no shipped Text.TitleKey, no shipped "
                    + LookText.nameKey(id) + " and no Text.DisplayName, so the picker reads it as its id spelled "
                    + "out", id));
        }
    }

    private static void auditRewards(@Nonnull String where, @Nonnull String sourceId,
            @Nonnull List<RewardSpec> rewards, @Nonnull Set<String> defined, @Nonnull List<Finding> out) {
        for (RewardSpec reward : rewards) {
            if (!LookRewardKind.isLookReward(reward)) {
                continue;
            }
            String lookId = LookRewardKind.lookOf(reward);
            if (lookId.isEmpty() || ZigTitleComponent.usesReservedDelimiter(lookId)) {
                out.add(Finding.error(DOMAIN, UNUSABLE_LOOK_REWARD, where + " has a Look reward "
                        + (lookId.isEmpty() ? "naming no look" : "naming '" + lookId + "', which carries '|' or ':'")
                        + ", so the grant refuses it and the look is never given", sourceId));
            } else if (!defined.contains(lookId.toLowerCase(Locale.ROOT))) {
                out.add(Finding.warning(DOMAIN, UNKNOWN_LOOK_REWARD, where + " gives the look '" + lookId
                        + "', which no look file defines, so the player owns it but it never shows in the list",
                        sourceId));
            }
        }
    }

    /** The shop offers as folded now; none when the shop catalogue cannot be read (the audit's other parts still run). */
    @Nonnull
    private static Collection<ShopEntryOffer> liveOffers() {
        try {
            return CommerceCatalogs.shopContent().offers();
        } catch (Throwable t) {
            SafeLog.fine("[look] the look audit could not read the shop offers: " + t.getMessage());
            return List.of();
        }
    }
}
