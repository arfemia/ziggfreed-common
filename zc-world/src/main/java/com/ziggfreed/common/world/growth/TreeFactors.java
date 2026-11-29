package com.ziggfreed.common.world.growth;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorContributions;
import com.ziggfreed.common.world.SectionBlockCursor;
import com.ziggfreed.common.world.gather.TreeReads;

/**
 * The tree readings every vocabulary on the server resolves, about the log a moment is about (the context's
 * {@code world} and {@code blockPos}, its {@code blockId} or else the block standing there), so a finds row's
 * {@code Requires} or {@code Chance} can ask about the felled tree. Each answers null with no world or place, and 0
 * for a block that is no log.
 *
 * <ul>
 *   <li>{@value #TREE_LOGS}: how many logs the tree holds, the log broken among them ({@link TreeReads}, at most
 *       {@link TreeReads#MAX_LOGS}): "12 logs or more" is {@code Min: 12}.</li>
 *   <li>{@value #TREE_LOG_HEIGHT}: how many blocks the log stands above its tree's lowest log; 0 for the lowest (the
 *       stump).</li>
 *   <li>{@value #TREE_GROWN_BY_HOLDER}: 1 when the tree grew from a sapling the context's player planted
 *       ({@link GrownTrees}), 0 for a wild tree or another player's.</li>
 * </ul>
 */
public final class TreeFactors {

    /** The owner the readings are contributed under. */
    public static final String OWNER = "ziggfreedcommon";

    public static final String TREE_LOGS = "ziggfreedcommon:tree_logs";
    public static final String TREE_LOG_HEIGHT = "ziggfreedcommon:tree_log_height";
    public static final String TREE_GROWN_BY_HOLDER = "ziggfreedcommon:tree_grown_by_holder";

    private TreeFactors() {
    }

    /** Claim the readings process-wide. Once, at setup. */
    public static void contribute() {
        FactorContributions.register(TREE_LOGS, OWNER, ctx -> {
            TreeReads.Tree tree = treeOf(ctx);
            return tree == null ? absent(ctx) : (double) tree.size();
        });
        FactorContributions.register(TREE_LOG_HEIGHT, OWNER, ctx -> {
            TreeReads.Tree tree = treeOf(ctx);
            return tree == null ? absent(ctx) : (double) tree.height();
        });
        FactorContributions.register(TREE_GROWN_BY_HOLDER, OWNER, TreeFactors::grownByHolder);
    }

    @Nullable
    static Double grownByHolder(@Nonnull FactorContext ctx) {
        World world = ctx.world();
        Vector3i at = ctx.blockPos();
        UUID holder = holderOf(ctx);
        if (world == null || at == null || holder == null) {
            return null;
        }
        UUID grower = GrownTrees.grower(world, at.x, at.y, at.z, blockIdOf(ctx, world, at));
        return holder.equals(grower) ? 1.0 : 0.0;
    }

    @Nullable
    private static TreeReads.Tree treeOf(@Nonnull FactorContext ctx) {
        World world = ctx.world();
        Vector3i at = ctx.blockPos();
        if (world == null || at == null) {
            return null;
        }
        return TreeReads.of(world, at.x, at.y, at.z, blockIdOf(ctx, world, at));
    }

    /** 0 where a place was named (the block is no log), null where none was. */
    @Nullable
    private static Double absent(@Nonnull FactorContext ctx) {
        return ctx.world() != null && ctx.blockPos() != null ? 0.0 : null;
    }

    @Nullable
    private static String blockIdOf(@Nonnull FactorContext ctx, @Nonnull World world, @Nonnull Vector3i at) {
        if (ctx.blockId() != null) {
            return ctx.blockId();
        }
        int index = SectionBlockCursor.of(world).blockId(at.x, at.y, at.z);
        BlockType type = index == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(index);
        return type == null ? null : type.getId();
    }

    @Nullable
    private static UUID holderOf(@Nonnull FactorContext ctx) {
        Store<EntityStore> store = ctx.store();
        Ref<EntityStore> ref = ctx.subject();
        if (store == null || ref == null || !ref.isValid()) {
            return null;
        }
        try {
            PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
            return player == null ? null : player.getUuid();
        } catch (Throwable t) {
            return null;
        }
    }
}
