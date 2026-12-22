package com.ziggfreed.common.objectives.title;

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
import com.ziggfreed.common.entity.title.ZigTitleComponent;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.quest.Quest;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.validation.Finding;
import com.ziggfreed.common.validation.TextKeyAudit;

/**
 * The content audit over the folded marks and the {@code Mark} rewards that give them, filed under the {@value #DOMAIN}
 * domain, split as {@link TitleValidator} is: {@link #auditForcingBuild()} the engine walk zc's boot audit runs, the
 * second {@code audit} the pure core a test drives. A mark switched off or {@code Abstract} is skipped as a mark, yet a
 * reward naming one is not naming an unknown one.
 *
 * <p>The codes:
 * <ul>
 *   <li>ERROR {@link #ID_UNSAVABLE} (the save format refuses the id), {@link #UNUSABLE_MARK_REWARD} (a grant refuses
 *       it: no mark named, or a reserved character);</li>
 *   <li>WARNING {@link #NO_SYMBOL} (a mark on offer with no {@code Look.Symbol} shows nothing), {@link #UNDRAWN_GLYPH}
 *       (a sign some client font draws as an empty box, {@link MarkAsset#drawable}), {@link #BAD_COLOUR} (a
 *       {@code Colour} that is no {@code #rrggbb}), {@link #UNKNOWN_MARK_REWARD} (given, but no file shows it), and
 *       {@link TextKeyAudit#UNKNOWN_TEXT_KEY} for a {@code Text} key no loaded lang file ships;</li>
 *   <li>INFO {@link #UNNAMED_MARK} (nothing names it in the picker, so it reads as its id spelled out).</li>
 * </ul>
 */
@Internal
public final class MarkValidator {

    public static final String DOMAIN = "mark";

    /** The label the mark audit's lines carry when it is logged whole (zc's boot audit). */
    public static final String LOG_LABEL = "[mark] audit";

    /** The Marks screen's count of what this audit finds ({@code Audit} in {@code OwnerForms/Marks.json}). */
    public static final String FORM_AUDIT = "ziggfreedcommon:marks";

    public static final String ID_UNSAVABLE = "MARK_ID_UNSAVABLE";
    public static final String NO_SYMBOL = "MARK_NO_SYMBOL";
    public static final String UNDRAWN_GLYPH = "MARK_UNDRAWN_GLYPH";
    public static final String BAD_COLOUR = "MARK_BAD_COLOUR";
    public static final String UNNAMED_MARK = "UNNAMED_MARK";
    public static final String UNKNOWN_MARK_REWARD = "UNKNOWN_MARK_REWARD";
    public static final String UNUSABLE_MARK_REWARD = "UNUSABLE_MARK_REWARD";

    private MarkValidator() {
    }

    /** The engine walk over every folded mark and the live achievement and quest catalogues, building the runtime. */
    @Nonnull
    public static List<Finding> auditForcingBuild() {
        try {
            return audit(MarkConfig.getInstance().all().values(), ProgressionRuntime.achievements().achievements(),
                    ProgressionRuntime.quests().quests(), TextKeyAudit.liveCatalogue());
        } catch (Throwable t) {
            SafeLog.warn("[mark] the mark audit failed: " + t.getMessage(), t);
            return List.of();
        }
    }

    /** The pure core: the marks in id order, then every achievement's rewards and every quest's, in id order. */
    @Nonnull
    public static List<Finding> audit(@Nonnull Collection<MarkAsset> marks,
            @Nonnull Collection<Achievement> achievements, @Nonnull Collection<Quest> quests,
            @Nonnull Predicate<String> keyShipped) {
        List<Finding> out = new ArrayList<>();
        List<MarkAsset> ordered = new ArrayList<>();
        Set<String> defined = new HashSet<>();
        for (MarkAsset mark : marks) {
            if (mark != null && mark.getId() != null) {
                ordered.add(mark);
                defined.add(mark.getId().toLowerCase(Locale.ROOT));
            }
        }
        ordered.sort(Comparator.comparing(MarkAsset::getId));
        for (MarkAsset mark : ordered) {
            if (mark.enabled() && !mark.isAbstract()) {
                auditMark(mark, keyShipped, out);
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
        return out;
    }

    private static void auditMark(@Nonnull MarkAsset mark, @Nonnull Predicate<String> keyShipped,
            @Nonnull List<Finding> out) {
        String id = mark.getId();
        String where = "the mark '" + id + "'";
        if (ZigTitleComponent.usesReservedDelimiter(id)) {
            out.add(Finding.error(DOMAIN, ID_UNSAVABLE, where + " carries '|' or ':', which a player's saved marks "
                    + "reserve, so no grant can ever give it; rename its file", id));
        }
        MarkAsset.Look look = mark.look();
        String symbol = look == null ? null : look.symbol();
        if (symbol == null) {
            out.add(Finding.warning(DOMAIN, NO_SYMBOL, where + " has no Look.Symbol, so it shows nothing beside a "
                    + "name", id));
        } else if (!MarkAsset.drawable(symbol)) {
            out.add(Finding.warning(DOMAIN, UNDRAWN_GLYPH, where + " Look.Symbol '" + symbol + "' holds a sign "
                    + "some players' fonts draw as an empty box; use letters, digits and Latin-1 signs", id));
        }
        String plate = look == null ? null : look.plateAsWritten();
        if (plate != null && !MarkAsset.drawable(plate)) {
            out.add(Finding.warning(DOMAIN, UNDRAWN_GLYPH, where + " Look.Plate '" + plate + "' holds a sign "
                    + "some players' fonts draw as an empty box above the head", id));
        }
        String colour = look == null ? null : look.colour();
        if (colour != null && !colour.matches("#[0-9A-Fa-f]{6}")) {
            out.add(Finding.warning(DOMAIN, BAD_COLOUR, where + " Look.Colour '" + colour + "' is no #rrggbb, so "
                    + "the client may draw the sign in no colour at all", id));
        }
        ContentTextAsset text = mark.text();
        TextKeyAudit.check(out, DOMAIN, id, where + " Text.TitleKey", text == null ? null : text.getTitleKey(),
                keyShipped, "its name falls back to mark." + id + ".name, a DisplayName or its id spelled out");
        TextKeyAudit.check(out, DOMAIN, id, where + " Text.FlavorKey", text == null ? null : text.getFlavorKey(),
                keyShipped, "the line about it falls back to mark." + id + ".flavor, or to none");
        if (!TitleValidator.named(text, MarkText.nameKey(id), keyShipped)) {
            out.add(Finding.info(DOMAIN, UNNAMED_MARK, where + " has no shipped Text.TitleKey, no shipped "
                    + MarkText.nameKey(id) + " and no Text.DisplayName, so the picker reads it as its id spelled "
                    + "out", id));
        }
    }

    private static void auditRewards(@Nonnull String where, @Nonnull String sourceId,
            @Nonnull List<RewardSpec> rewards, @Nonnull Set<String> defined, @Nonnull List<Finding> out) {
        for (RewardSpec reward : rewards) {
            if (!MarkRewardKind.isMarkReward(reward)) {
                continue;
            }
            String markId = MarkRewardKind.markOf(reward);
            if (markId.isEmpty() || ZigTitleComponent.usesReservedDelimiter(markId)) {
                out.add(Finding.error(DOMAIN, UNUSABLE_MARK_REWARD, where + " has a Mark reward "
                        + (markId.isEmpty() ? "naming no mark" : "naming '" + markId + "', which carries '|' or ':'")
                        + ", so the grant refuses it and the mark is never given", sourceId));
            } else if (!defined.contains(markId.toLowerCase(Locale.ROOT))) {
                out.add(Finding.warning(DOMAIN, UNKNOWN_MARK_REWARD, where + " gives the mark '" + markId
                        + "', which no mark file defines, so the player holds it but it never shows", sourceId));
            }
        }
    }
}
