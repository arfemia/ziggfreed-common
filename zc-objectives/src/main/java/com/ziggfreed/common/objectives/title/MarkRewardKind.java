package com.ziggfreed.common.objectives.title;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorPick;
import com.ziggfreed.common.entity.title.ZigMarkComponent;
import com.ziggfreed.common.entity.title.ZigTitleComponent;
import com.ziggfreed.common.loot.reward.RewardHandler;
import com.ziggfreed.common.loot.reward.RewardKindRegistry;
import com.ziggfreed.common.loot.reward.RewardParam;
import com.ziggfreed.common.loot.reward.RewardParams;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.objectives.title.command.TitleCommandLine;
import com.ziggfreed.common.subject.Subject;

/**
 * The reward kind that gives a mark: {@code {"Kind": "Mark", "Params": {"Mark": "Example_Mark"}}}, beside the
 * {@code Title} kind, so any quest, achievement, shop entry, track unlock row or generator can pay one.
 *
 * <p>UNPREFIXED because the library owns the record behind it. A mark the player already holds is a successful no-op.
 * A mark lands when earned, as a title does: content pays it from an achievement's {@code Auto} rewards or a track
 * row's {@code Auto} list, and a shop pays on purchase. With no live player, {@link #retryCommand} answers the
 * {@code /zigmark grant} line, so a consumer's retry queue hands it over later; it is null for exactly the specs a grant
 * refuses on its own terms (no id, an id the save format cannot hold).
 *
 * <p>{@code Like} (optional) names the mark, often an {@code Abstract} one, whose look a writer that makes a family of
 * marks from its rewards (an offer family) gives a mark of this id no file defines; paying never reads it.
 */
public final class MarkRewardKind implements RewardHandler {

    /** The kind id content writes. */
    public static final String KIND = "Mark";

    /** Who this registration is attributed to in the registry ledger. */
    public static final String OWNER = "ziggfreedcommon";

    /** The parameter naming which mark is given. */
    static final String PARAM_MARK = "mark";

    /** The parameter naming the mark whose look a derived mark of this id takes. */
    static final String PARAM_LIKE = "like";

    private MarkRewardKind() {
    }

    /** Register the mark kind into {@code kinds}, with the parameters the Asset Editor shows for it. */
    public static void registerInto(@Nonnull RewardKindRegistry kinds) {
        kinds.register(KIND, OWNER, new MarkRewardKind());
        kinds.describe(KIND, RewardParams.of("Gives a mark the player can choose to show beside their name, above "
                        + "their head and in menus. It lands the moment it is earned, as a title does. One they "
                        + "already hold pays nothing more.",
                RewardParam.text("Mark", "The mark given, by id.").asRequired()
                        .withPick(EditorPick.asset(MarkAsset.class)),
                RewardParam.text("Like", "Optional: the mark (often an Abstract one) whose look a mark of this id "
                        + "takes when no file defines it, for a mod that makes a family of marks from its rewards. "
                        + "Paying never reads it.").withPick(EditorPick.asset(MarkAsset.class))));
    }

    /** Is {@code spec} a reward of this kind? The kind id matches without regard to case, as a grant matches it. */
    public static boolean isMarkReward(@Nullable RewardSpec spec) {
        return spec != null && KIND.equalsIgnoreCase(spec.kind());
    }

    /** Which mark {@code spec} gives, trimmed; empty when it names none. */
    @Nonnull
    public static String markOf(@Nonnull RewardSpec spec) {
        return spec.paramOr(PARAM_MARK, "").trim();
    }

    /** The mark whose look {@code spec}'s mark takes when no file defines it, trimmed; empty for none. */
    @Nonnull
    public static String likeOf(@Nonnull RewardSpec spec) {
        return spec.paramOr(PARAM_LIKE, "").trim();
    }

    /** Every mark {@code rewards} give, lower-cased, each once, in reward order; a reward naming none is skipped. */
    @Nonnull
    public static List<String> marksIn(@Nonnull List<RewardSpec> rewards) {
        Set<String> marks = new LinkedHashSet<>();
        for (RewardSpec reward : rewards) {
            if (!isMarkReward(reward)) {
                continue;
            }
            String markId = markOf(reward).toLowerCase(Locale.ROOT);
            if (!markId.isEmpty()) {
                marks.add(markId);
            }
        }
        return List.copyOf(marks);
    }

    @Override
    public void grant(@Nonnull RewardSpec spec, @Nonnull Subject subject) throws Exception {
        String markId = markOf(spec);
        if (markId.isEmpty()) {
            throw new IllegalStateException("a reward of kind '" + KIND + "' named no mark; it needs a 'Mark' parameter");
        }
        if (ZigTitleComponent.usesReservedDelimiter(markId)) {
            throw new IllegalStateException("'" + markId + "' is not a usable mark id: it carries"
                    + " '|' or ':', which the per-player save format reserves");
        }
        Player player = subject.handleAs(Player.class);
        Ref<EntityStore> ref = player == null ? null : player.getReference();
        if (ref == null || !ref.isValid()) {
            throw new IllegalStateException("no live player to give the mark '" + markId + "' to");
        }
        Store<EntityStore> store = ref.getStore();
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (playerRef == null) {
            throw new IllegalStateException("the player given the mark '" + markId
                    + "' has no live reference on their entity");
        }
        MarkUnlocks.Outcome outcome = MarkUnlocks.unlock(store, ref, playerRef, markId);
        if (outcome == MarkUnlocks.Outcome.NO_RECORD) {
            throw new IllegalStateException("the player carries no " + ZigMarkComponent.REGISTRY_ID
                    + " record to give the mark '" + markId + "' on; the component did not register,"
                    + " or was not attached at connect");
        }
        if (outcome == MarkUnlocks.Outcome.REFUSED) {
            throw new IllegalStateException("the mark id '" + markId + "' was refused at the write");
        }
    }

    @Override
    @Nullable
    public String retryCommand(@Nonnull RewardSpec spec, @Nonnull Subject subject, @Nonnull String sourceId) {
        String markId = markOf(spec);
        if (markId.isEmpty() || ZigTitleComponent.usesReservedDelimiter(markId)) {
            return null;
        }
        return TitleCommandLine.markGrant(subject.name(), markId);
    }
}
