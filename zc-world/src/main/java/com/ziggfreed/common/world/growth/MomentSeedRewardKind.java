package com.ziggfreed.common.world.growth;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.loot.FactorLookup;
import com.ziggfreed.common.loot.StochasticCount;
import com.ziggfreed.common.loot.reward.LootRewardKinds;
import com.ziggfreed.common.loot.reward.RewardHandler;
import com.ziggfreed.common.loot.reward.RewardKindRegistry;
import com.ziggfreed.common.loot.reward.RewardParam;
import com.ziggfreed.common.loot.reward.RewardParams;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The {@code Moment_Seed} reward kind: the seed or sapling of the moment's own block or harvest
 * ({@link PlantSeeds}): a harvested crop's seed, a broken crop's seed, a broken log's or leaf's tree sapling. It reads
 * the moment off the pass's own question (the {@code FactorLookup} a bonus pass layers on its subject: the block broken
 * and where, or the stack harvested), so it pays only inside a pass about a block or a harvest, and nothing where the
 * moment names neither or no seed is known.
 *
 * <pre>{@code
 * { "Kind": "Moment_Seed", "Params": { "Count": 1, "Plant": true, "Radius": 2 } }
 * }</pre>
 *
 * <ul>
 *   <li>{@code Count} - how many, a fraction being the chance of one more (0.5 is one half the time). Default 1.</li>
 *   <li>{@code Plant} - plant it instead, in free soil at or near the moment's block, as the player would by hand
 *       ({@link Planting}: the native place path, claim and build rules asked, recorded as the player's placement); a
 *       seed with no free soil in reach is handed over instead. Default false.</li>
 *   <li>{@code Radius} - how far from the moment's block a planting may land, in blocks. Default 0: the block's own
 *       column.</li>
 * </ul>
 *
 * <p>What it hands over lands as a pickup ({@code LootRewardKinds.handToPlayer}); a planting runs in a world task once
 * the break has landed, so a log's own cell is free for its stump's sapling.
 */
@Internal
public final class MomentSeedRewardKind implements RewardHandler {

    /** The kind id content writes. Unprefixed: a framework kind. */
    public static final String KIND = "Moment_Seed";

    private static final String SOURCE = "moment_seed";

    private MomentSeedRewardKind() {
    }

    /** Register the kind into {@code kinds}, attributed to the framework, with the form the Asset Editor shows. */
    public static void registerInto(@Nonnull RewardKindRegistry kinds) {
        kinds.register(KIND, LootRewardKinds.OWNER, new MomentSeedRewardKind());
        kinds.describe(KIND, RewardParams.of("Hands over the seed or sapling of the block or harvest the moment is "
                        + "about: a crop's seed, a log's or leaf's tree sapling. Only a pass about a block or a harvest "
                        + "pays it.",
                RewardParam.number("Count", "How many. A fraction is a chance of one more: 0.5 is one half the "
                        + "time.").withDefault("1"),
                RewardParam.bool("Plant", "Plant it in free soil near the block instead of handing it over. With no "
                        + "free soil in reach it is handed over.").withDefault("false"),
                RewardParam.integer("Radius", "How far from the block a planting may land, in blocks. 0 plants in "
                        + "the block's own column.").withDefault("0")));
    }

    @Override
    public void grant(@Nonnull RewardSpec spec, @Nonnull Subject subject) throws Exception {
        grant(spec, subject, "", row -> { });
    }

    @Override
    public void grant(@Nonnull RewardSpec spec, @Nonnull Subject subject, @Nonnull String sourceId,
            @Nonnull Consumer<RewardSpec> receipt) throws Exception {
        FactorLookup lookup = subject.handleAs(FactorLookup.class);
        FactorContext moment = lookup == null ? null : lookup.context();
        Player player = subject.handleAs(Player.class);
        if (moment == null || player == null) {
            throw new IllegalStateException("a reward of kind '" + KIND + "' pays only inside a pass about a block or "
                    + "a harvest, with a player");
        }
        PlantSeeds.Seed seed = seedOf(moment);
        if (seed == null) {
            // A moment whose block grows from no known seed pays nothing, and that is no failure.
            return;
        }
        int count = StochasticCount.resolve(countOf(spec), () -> ThreadLocalRandom.current().nextDouble());
        if (count <= 0) {
            return;
        }
        Ref<EntityStore> ref = player.getReference();
        World world = moment.world();
        Vector3i at = moment.blockPos();
        if (Boolean.parseBoolean(spec.paramOr("plant", "false").trim()) && ref != null && world != null && at != null) {
            int radius = (int) Math.max(0L, spec.longParam("radius", 0L));
            int x = at.x;
            int y = at.y;
            int z = at.z;
            int plants = count;
            world.execute(() -> plantOrHand(world, ref, subject, seed, x, y, z, radius, plants));
        } else {
            hand(subject, seed, count);
        }
        // Planted or handed over, the player got it: a find that plants says so like any other.
        receipt.accept(RewardSpec.of(LootRewardKinds.KIND_ITEM, Map.of("Item", seed.itemId(),
                "Count", Integer.toString(count))).asPickupNoticed());
    }

    /** The seed the moment grows from: its block's, else its harvested stack's. */
    @Nullable
    static PlantSeeds.Seed seedOf(@Nonnull FactorContext moment) {
        if (moment.blockId() != null) {
            return PlantSeeds.ofBlock(moment.blockId());
        }
        ItemStack item = moment.hasItem() ? moment.item() : null;
        return item == null ? null : PlantSeeds.ofItem(item.getItemId());
    }

    /** Plant each seed near the cell; what found no free soil is handed over. World task. */
    private static void plantOrHand(@Nonnull World world, @Nonnull Ref<EntityStore> ref, @Nonnull Subject subject,
            @Nonnull PlantSeeds.Seed seed, int x, int y, int z, int radius, int count) {
        int left = 0;
        for (int i = 0; i < count; i++) {
            if (!ref.isValid() || Planting.plant(world, ref, seed, x, y, z, radius, false) == null) {
                left++;
            }
        }
        if (left > 0) {
            hand(subject, seed, left);
        }
    }

    private static void hand(@Nonnull Subject subject, @Nonnull PlantSeeds.Seed seed, int count) {
        List<ItemStack> stacks = new ArrayList<>(1);
        stacks.add(new ItemStack(seed.itemId(), count));
        LootRewardKinds.handToPlayer(subject, SOURCE, SafeLog::warn).build().spill(stacks);
    }

    /** {@code Count}: 1 unwritten, else a positive finite number. */
    static double countOf(@Nonnull RewardSpec spec) {
        String written = spec.param("count");
        if (written == null || written.isBlank()) {
            return 1.0;
        }
        try {
            double count = Double.parseDouble(written.trim().toLowerCase(Locale.ROOT));
            if (!Double.isFinite(count) || count <= 0.0) {
                throw new IllegalStateException("a reward of kind '" + KIND + "' has a 'Count' of " + written
                        + ", so it hands over nothing");
            }
            return Math.min(count, 64.0);
        } catch (NumberFormatException e) {
            throw new IllegalStateException("a reward of kind '" + KIND + "' has a 'Count' of '" + written
                    + "', which is not a number");
        }
    }
}
