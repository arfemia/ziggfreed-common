package com.ziggfreed.common.world.cache;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorPick;
import com.ziggfreed.common.loot.LootEditorDataSets;
import com.ziggfreed.common.loot.reward.ChestSite;
import com.ziggfreed.common.loot.reward.RewardGrants;
import com.ziggfreed.common.loot.reward.RewardHandler;
import com.ziggfreed.common.loot.reward.RewardKindRegistry;
import com.ziggfreed.common.loot.reward.RewardParam;
import com.ziggfreed.common.loot.reward.RewardParams;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.util.Internal;

/**
 * The {@code Buried_Cache} reward kind: buries a cache for the player within {@code Radius} blocks of where they stand,
 * {@code Depth} blocks under the top of ground {@code Ground} names, holding {@code Lootable}'s rolls, for them alone to
 * dig up ({@link BuriedCaches}). Dug up, it stands as the reward chest file {@code Chest} names (zc-instance's reward
 * chest, the finder's own), or with no reward chest running, its roll is handed over as a block's drop.
 *
 * <pre>{@code
 * { "Kind": "Buried_Cache", "Params": { "Lootable": "Yourpack_Hoard", "Radius": 32 } }
 * }</pre>
 *
 * <p>It throws when no cache went down (caches switched off, no ground near that would take one, no live player), so
 * the payout reports it lost rather than paid; it has no replay, since a cache buried later would lie somewhere else.
 * Where the cache lies is announced as it goes down ({@link ZigCacheBuriedEvent}) and read later through
 * {@link BuriedCaches#near}, so a mark can point to it.
 */
@Internal
public final class BuriedCacheRewardKind implements RewardHandler {

    /** The kind id content writes. Unprefixed: a framework kind. */
    public static final String KIND = "Buried_Cache";

    /** Who this registration is attributed to in the registry ledger. */
    public static final String OWNER = "ziggfreedcommon";

    /** How far from the player a cache is buried when the reward names no radius, in blocks. */
    public static final double DEFAULT_RADIUS = 16.0;

    /** The reward chest files' asset type, as the Asset Editor names it (zc-instance's store). */
    private static final String REWARD_CHEST_TYPE = "RewardChestAsset";

    private BuriedCacheRewardKind() {
    }

    /** Register the kind into {@code kinds}, with the parameters the Asset Editor shows for it. Idempotent. */
    public static void registerInto(@Nonnull RewardKindRegistry kinds) {
        kinds.register(KIND, OWNER, new BuriedCacheRewardKind());
        kinds.describe(KIND, RewardParams.of("Buries a cache for the player somewhere near them, for them alone to "
                        + "dig up: it holds a loot table's rolls, and stands as a reward chest once dug up.",
                RewardParam.text("Lootable", "The loot table the cache holds, rolled for its finder.").asRequired()
                        .withPick(EditorPick.list(LootEditorDataSets.LOOTABLES)),
                RewardParam.text("Chest", "The reward chest file it stands as when dug up, by id.")
                        .withDefault(ChestSite.DEFAULT_CHEST).withPick(EditorPick.asset(REWARD_CHEST_TYPE)),
                RewardParam.number("Radius", "How far from the player it may be buried, in blocks, held to the "
                        + "owner's Ground Guides screen.").withDefault(String.valueOf((int) DEFAULT_RADIUS)),
                RewardParam.integer("Depth", "How many blocks of ground lie over it.")
                        .withDefault(String.valueOf(BuriedCaches.DEFAULT_DEPTH)),
                RewardParam.text("Ground", "What it may lie in: block id patterns or set keys, split by commas "
                        + "(BlockFamily:Soil, Soil_Sand*).").withDefault(BuriedCaches.DEFAULT_GROUND)));
    }

    @Override
    public void grant(@Nonnull RewardSpec spec, @Nonnull Subject subject) throws Exception {
        String lootable = spec.paramOr("lootable", "").trim();
        if (lootable.isEmpty()) {
            throw new IllegalStateException("a reward of kind '" + KIND + "' named no loot table: it needs a "
                    + "'Lootable' parameter");
        }
        Player player = subject.handleAs(Player.class);
        Ref<EntityStore> ref = player == null ? null : player.getReference();
        if (ref == null || !ref.isValid()) {
            throw new IllegalStateException("no live player to bury a cache for");
        }
        Store<EntityStore> store = ref.getStore();
        World world = store.getExternalData().getWorld();
        TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
        if (world == null || transform == null || transform.getPosition() == null) {
            throw new IllegalStateException("the player stands nowhere a cache could be buried");
        }
        String chest = spec.paramOr("chest", "").trim();
        String source = spec.paramOr(RewardGrants.P_SOURCE, KIND);
        BuriedCaches.Order order = new BuriedCaches.Order(subject.id(), lootable, chest.isEmpty() ? null : chest,
                source, spec.doubleParam("radius", DEFAULT_RADIUS),
                (int) spec.longParam("depth", BuriedCaches.DEFAULT_DEPTH), groundOf(spec.param("ground")));
        Vector3i cell = BuriedCaches.bury(store, world, new Vector3d(transform.getPosition()), order);
        if (cell == null) {
            throw new IllegalStateException("no cache was buried for loot table '" + lootable + "': caches are "
                    + "switched off, or no ground near the player would take one");
        }
    }

    /** The ground keys a reward writes, split by commas; empty for none (the default ground). */
    @Nonnull
    static List<MatchKey> groundOf(@Nullable String written) {
        List<MatchKey> out = new ArrayList<>();
        if (written == null || written.isBlank()) {
            return out;
        }
        for (String one : written.split(",")) {
            String trimmed = one.trim();
            if (!trimmed.isEmpty() && !trimmed.toLowerCase(Locale.ROOT).equals("*")) {
                out.add(MatchKey.parse(trimmed));
            }
        }
        return out;
    }
}
