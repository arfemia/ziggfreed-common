package com.ziggfreed.common.objectives.look;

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
import com.ziggfreed.common.entity.look.ZigLookComponent;
import com.ziggfreed.common.entity.title.ZigTitleComponent;
import com.ziggfreed.common.loot.reward.RewardHandler;
import com.ziggfreed.common.loot.reward.RewardKindRegistry;
import com.ziggfreed.common.loot.reward.RewardParam;
import com.ziggfreed.common.loot.reward.RewardParams;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.objectives.look.command.LookCommandLine;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.util.Internal;

/**
 * The reward kind that gives a look: {@code {"Kind": "Look", "Params": {"Look": "Example_Look"}}}, beside the
 * {@code Title} and {@code Mark} kinds, so any quest, achievement, shop entry, track unlock row or generator can pay one.
 *
 * <p>UNPREFIXED because the library owns the record behind it. A look the player already owns is a successful no-op.
 * Content pays it as it pays any collected reward (a quest's or an achievement's Collect, a shop on purchase); the kind
 * itself only writes the record. With no live player, {@link #retryCommand} answers the {@code /ziglook grant} line,
 * so a consumer's retry queue hands it over later; it is null for exactly the specs a grant refuses on its own terms
 * (no id, an id the save format cannot hold).
 */
@Internal
public final class LookRewardKind implements RewardHandler {

    /** The kind id content writes. */
    public static final String KIND = "Look";

    /** Who this registration is attributed to in the registry ledger. */
    public static final String OWNER = "ziggfreedcommon";

    /** The parameter naming which look is given. */
    static final String PARAM_LOOK = "look";

    private LookRewardKind() {
    }

    /** Register the look kind into {@code kinds}, with the parameters the Asset Editor shows for it. */
    public static void registerInto(@Nonnull RewardKindRegistry kinds) {
        kinds.register(KIND, OWNER, new LookRewardKind());
        kinds.describe(KIND, RewardParams.of("Gives a look: how everyone around the player sees them, drawn by a held "
                        + "effect gated on the ziggfreedcommon:look_worn factor. The player wears one look at a time; "
                        + "one they already own pays nothing more.",
                RewardParam.text("Look", "The look given, by id.").asRequired()
                        .withPick(EditorPick.asset(LookAsset.class))));
    }

    /** Is {@code spec} a reward of this kind? The kind id matches without regard to case, as a grant matches it. */
    public static boolean isLookReward(@Nullable RewardSpec spec) {
        return spec != null && KIND.equalsIgnoreCase(spec.kind());
    }

    /** Which look {@code spec} gives, trimmed; empty when it names none. */
    @Nonnull
    public static String lookOf(@Nonnull RewardSpec spec) {
        return spec.paramOr(PARAM_LOOK, "").trim();
    }

    /** Every look {@code rewards} give, lower-cased, each once, in reward order; a reward naming none is skipped. */
    @Nonnull
    public static List<String> looksIn(@Nonnull List<RewardSpec> rewards) {
        Set<String> looks = new LinkedHashSet<>();
        for (RewardSpec reward : rewards) {
            if (!isLookReward(reward)) {
                continue;
            }
            String lookId = lookOf(reward).toLowerCase(Locale.ROOT);
            if (!lookId.isEmpty()) {
                looks.add(lookId);
            }
        }
        return List.copyOf(looks);
    }

    @Override
    public void grant(@Nonnull RewardSpec spec, @Nonnull Subject subject) throws Exception {
        String lookId = lookOf(spec);
        if (lookId.isEmpty()) {
            throw new IllegalStateException("a reward of kind '" + KIND + "' named no look; it needs a 'Look' parameter");
        }
        if (ZigTitleComponent.usesReservedDelimiter(lookId)) {
            throw new IllegalStateException("'" + lookId + "' is not a usable look id: it carries"
                    + " '|' or ':', which the per-player save format reserves");
        }
        Player player = subject.handleAs(Player.class);
        Ref<EntityStore> ref = player == null ? null : player.getReference();
        if (ref == null || !ref.isValid()) {
            throw new IllegalStateException("no live player to give the look '" + lookId + "' to");
        }
        Store<EntityStore> store = ref.getStore();
        PlayerRef playerRef = store.getComponent(ref, PlayerRef.getComponentType());
        if (playerRef == null) {
            throw new IllegalStateException("the player given the look '" + lookId
                    + "' has no live reference on their entity");
        }
        LookUnlocks.Outcome outcome = LookUnlocks.unlock(store, ref, playerRef, lookId);
        if (outcome == LookUnlocks.Outcome.NO_RECORD) {
            throw new IllegalStateException("the player carries no " + ZigLookComponent.REGISTRY_ID
                    + " record to give the look '" + lookId + "' on; the component did not register,"
                    + " or was not attached at connect");
        }
        if (outcome == LookUnlocks.Outcome.REFUSED) {
            throw new IllegalStateException("the look id '" + lookId + "' was refused at the write");
        }
    }

    @Override
    @Nullable
    public String retryCommand(@Nonnull RewardSpec spec, @Nonnull Subject subject, @Nonnull String sourceId) {
        String lookId = lookOf(spec);
        if (lookId.isEmpty() || ZigTitleComponent.usesReservedDelimiter(lookId)) {
            return null;
        }
        return LookCommandLine.grant(subject.name(), lookId);
    }
}
