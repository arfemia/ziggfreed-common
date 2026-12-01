package com.ziggfreed.common.proc;

import java.util.function.Consumer;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorPick;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.loot.reward.RewardHandler;
import com.ziggfreed.common.loot.reward.RewardKindRegistry;
import com.ziggfreed.common.loot.reward.RewardParam;
import com.ziggfreed.common.loot.reward.RewardParams;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.subject.Subject;

/**
 * The reward kind that moves a counter ({@link CounterAsset}) on the player it pays:
 * {@code {"Kind": "Counter", "Params": {"Counter": "<Id>", "Add": 1}}} (or {@code Take}, or {@code Clear} true), the
 * one way a roll that is no proc's moment (a lootable a station rolls each cycle, a quest's reward) adds to or empties
 * a counter, through the very change a proc's {@code Counter} action makes: its Size and {@code Wraps}, its
 * {@code Keep} (a saved counter written to the player's record), its modifiers and shown effect. A counter whose
 * {@code Requires} the player does not meet is left alone (a reward row carries no gate of its own, so a table anyone
 * rolls moves only the counters its player holds), and one its holder no longer meets empties on the next pass as ever.
 *
 * <p>It is bookkeeping, not a prize: it pays on the spot, nothing goes on the receipt, and it has no replay (a count
 * moved later would count a different moment), so a Claim never keeps one. With no live player or no live counter of
 * that id it throws, which the payout counts as lost. World thread, where the paying roll runs.
 */
public final class CounterRewardKind implements RewardHandler {

    /** The kind id content writes. */
    public static final String KIND = "Counter";

    /** Who this registration is attributed to. */
    public static final String OWNER = "ziggfreedcommon";

    private CounterRewardKind() {
    }

    /** Register the kind into {@code kinds}, with the parameters the Asset Editor shows for it. */
    public static void registerInto(@Nonnull RewardKindRegistry kinds) {
        kinds.register(KIND, OWNER, new CounterRewardKind());
        kinds.describe(KIND, RewardParams.of("Adds to, takes from or empties one of the player's counters (a "
                        + "tally a talent reads: the pieces unmade today, the rituals since a find), as a proc's "
                        + "Counter action does. Paid on the spot; nothing shows.",
                RewardParam.text("Counter", "The counter, by id.").asRequired()
                        .withPick(EditorPick.asset(CounterAsset.class)),
                RewardParam.number("Add", "Stacks to add, up to its Size (or round past it, for a counter that "
                        + "Wraps)."),
                RewardParam.number("Take", "Stacks to take away, never below 0."),
                RewardParam.text("Clear", "true empties it, after any Add or Take.")));
    }

    /** The count moves and nothing goes on the receipt: a toast after the payout never lists it. */
    @Override
    public void grant(@Nonnull RewardSpec spec, @Nonnull Subject subject, @Nonnull String sourceId,
            @Nonnull Consumer<RewardSpec> receipt) throws Exception {
        grant(spec, subject);
    }

    @Override
    public void grant(@Nonnull RewardSpec spec, @Nonnull Subject subject) throws Exception {
        String id = spec.paramOr("counter", "").trim();
        CounterConfig.Def def = id.isEmpty() ? null : CounterConfig.getInstance().live(id);
        if (def == null) {
            throw new IllegalStateException("a reward of kind '" + KIND + "' named no live counter ('" + id + "')");
        }
        Player player = subject.handleAs(Player.class);
        Ref<EntityStore> ref = player == null ? null : player.getReference();
        if (ref == null || !ref.isValid()) {
            throw new IllegalStateException("no live player to move counter '" + id + "' for");
        }
        Store<EntityStore> store = ref.getStore();
        double add = Math.max(0.0, spec.doubleParam("add", 0.0));
        double take = Math.max(0.0, spec.doubleParam("take", 0.0));
        boolean clear = "true".equalsIgnoreCase(spec.paramOr("clear", "").trim());
        ProcMoment self = new ProcMoment(ProcTrigger.CROUCH_STILL, store, null, ref, null, null, 0.0, null);
        FactorContext context = Procs.context(self, null);
        if (!Procs.gatePasses(def.asset().liveRequires(), context)) {
            return;
        }
        Counters.change(self, def, add, take, clear, context);
    }
}
