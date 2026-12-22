package com.ziggfreed.common.world.gather;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockGathering;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.modules.interaction.BlockInteractionUtils;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.match.NameMatchRank;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.BlockAsk;
import com.ziggfreed.common.world.ChunkSections;
import com.ziggfreed.common.world.SectionBlockCursor;

/**
 * What a gather shape's {@code Drop} and {@code Bag} do to a block the player breaks. A hand break a drop shape starts
 * on ({@link ShapeDropSystem}, first on the engine's break event) is refused before anything else hears it and broken
 * again in a world task through the engine's own break with the player and no drop ({@link #rebreak}): that break
 * fires the event afresh, so every listener hears one break, the shapes start, the placed-block ledger spends its
 * record, and only the drop is this class's: what the block breaks into by the engine's rules, rolled once, swapped as
 * the {@code Drop} says ({@link Swap#apply}), then dropped where the block stood or handed into the bag through the
 * engine's own pickup ({@code Bag.Drops}). While that break runs, a mod's bonus rows read {@link #rowsAllowedHere}
 * (through {@code ShapedBreaks.rowsAllowed}: false under a swap writing {@code Rows: false}) and {@link #findsToBag}
 * ({@code Bag.Finds}). A shape's further block takes its swap in the shape's own walk ({@link #further}), so a vein's
 * every ore drops its bar. World-thread only: the answers belong to the thread making the break.
 */
@Internal
public final class ShapeDrops {

    /** What the break running on this thread was rewritten to do; null outside one. */
    private record Rewrite(boolean rows, boolean findsToBag) {
    }

    private static final ThreadLocal<Rewrite> REWRITING = new ThreadLocal<>();

    private ShapeDrops() {
    }

    /** Is a drop shape's own break running on this thread right now? */
    public static boolean rewriting() {
        return REWRITING.get() != null;
    }

    /**
     * Should a bonus row roll for the break being reported, as far as a drop shape says: always outside one of its
     * breaks, inside one unless its swap writes {@code Rows: false}. {@link ShapedBreaks#rowsAllowed} folds it in, so a
     * mod's rows ask that one read.
     */
    public static boolean rowsAllowedHere() {
        Rewrite rewrite = REWRITING.get();
        return rewrite == null || rewrite.rows();
    }

    /**
     * Do the bonus finds paid at the break being reported go straight to the breaker's bag (a shape's {@code
     * Bag.Finds} reached the block)? A mod's bonus rows land their finds through its pickup hand-over then, not at the
     * block. False outside a drop shape's break.
     */
    public static boolean findsToBag() {
        Rewrite rewrite = REWRITING.get();
        return rewrite != null && rewrite.findsToBag();
    }

    /** One drop shape's swap as it stands for one player: the shape, its {@code Drop}, the moment's readings. */
    record Swap(@Nonnull GatherShapeAsset shape, @Nonnull GatherShapeAsset.Drop drop,
            @Nonnull FactorContext context) {

        /**
         * What a block of {@code type} drops under this swap, given what it breaks into by the engine's rules ({@code
         * natural}, rolled, at the engine's quantity {@code naturalQuantity}): nothing under {@code Nothing}; the
         * most specific {@code Map} row covering the block; each stack a {@code Bench} recipe makes something of (the
         * rest kept or not, {@code KeepOthers}), when one does; else {@code Item}; else the natural drop.
         */
        @Nonnull
        List<ItemStack> apply(@Nonnull BlockType type, @Nonnull List<ItemStack> natural, int naturalQuantity) {
            if (drop.nothing()) {
                return List.of();
            }
            GatherShapeAsset.DropRow row = bestRow(drop.map(), type.getId());
            if (row != null) {
                return single(row.item(), row.quantity(), naturalQuantity);
            }
            if (drop.bench() != null) {
                List<ItemStack> made = new ArrayList<>(natural.size());
                boolean any = false;
                for (ItemStack stack : natural) {
                    if (stack == null || stack.isEmpty()) {
                        continue;
                    }
                    SmeltedDrops.Product product = SmeltedDrops.of(drop.bench(), stack.getItemId());
                    if (product == null) {
                        if (drop.keepOthers()) {
                            made.add(stack);
                        }
                        continue;
                    }
                    int times = stack.getQuantity() / product.in();
                    int rest = stack.getQuantity() % product.in();
                    if (times > 0) {
                        made.add(new ItemStack(product.itemId(), times * product.out()));
                        any = true;
                    }
                    if (rest > 0) {
                        made.add(new ItemStack(stack.getItemId(), rest));
                    }
                }
                if (any) {
                    return made;
                }
            }
            if (drop.item() != null) {
                return single(drop.item(), drop.quantity(), naturalQuantity);
            }
            return natural;
        }

        /** {@code itemId} at the formula's count (the natural quantity when none is written); nothing for none. */
        @Nonnull
        private List<ItemStack> single(@Nullable String itemId, @Nullable FactorFormula quantity, int natural) {
            if (itemId == null) {
                return List.of();
            }
            int count = quantity == null ? Math.max(1, natural)
                    : (int) Math.max(0.0, Math.floor(GatherShapes.evaluate(quantity, context)));
            return count <= 0 ? List.of() : List.of(new ItemStack(itemId, count));
        }
    }

    /** The {@code Map} row most specifically covering {@code blockId} (the first written on a tie), or null. */
    @Nullable
    static GatherShapeAsset.DropRow bestRow(@Nonnull GatherShapeAsset.DropRow[] rows, @Nonnull String blockId) {
        GatherShapeAsset.DropRow best = null;
        NameMatchRank bestRank = null;
        String lower = blockId.toLowerCase(Locale.ROOT);
        for (GatherShapeAsset.DropRow row : rows) {
            if (row == null || row.rawMatch() == null || row.rawMatch().isBlank()) {
                continue;
            }
            MatchKey key = row.key();
            if (!key.matches(blockId, lower)) {
                continue;
            }
            NameMatchRank rank = key.rank();
            if (best == null || rank.isMoreSpecificThan(bestRank)) {
                best = row;
                bestRank = rank;
            }
        }
        return best;
    }

    // ==================== a hand break ====================

    /** What one hand break's drop shapes decide, read while the block is still there. */
    record Plan(@Nullable Swap swap, boolean rows, boolean dropsToBag, boolean findsToBag,
            @Nonnull List<GatherShapeAsset> shapes, boolean receivers) {
    }

    /**
     * The drop shapes the player's break of {@code blockId} at {@code pos} with {@code held} starts, folded into one
     * plan: the first (in id order) writing a {@code Drop} swaps, every swap's {@code Rows: false} keeps the rows from
     * rolling, and a {@code Bag} whose {@code Reach} (and {@code Above}) the block meets sends its drops or finds to
     * the bag. Null when none starts, or none that started changes anything for this block.
     */
    @Nullable
    static Plan planFor(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull String blockId,
            @Nonnull Vector3i pos, @Nullable ItemStack held) {
        if (toolDropBlock(blockId, held)) {
            // The engine's own tool branch drops this block's tool drop even when its break is refused, so a rewrite
            // would drop twice: the engine breaks it as it always does.
            return null;
        }
        List<GatherShapeAsset> shapes = GatherShapeConfig.getInstance().dropShapes();
        boolean receivers = DropReceivers.wants(store, ref, blockId, pos);
        if (shapes.isEmpty()) {
            // No shape: a registered receiver that wants this block is the whole plan (its drops are offered to it).
            return receivers ? new Plan(null, true, false, false, List.of(), true) : null;
        }
        GatherShapes.Moment moment = GatherShapes.Moment.of(store, ref, blockId, pos, held);
        Swap swap = null;
        boolean rows = true;
        boolean toBag = false;
        boolean finds = false;
        List<GatherShapeAsset> started = new ArrayList<>(2);
        for (GatherShapeAsset shape : shapes) {
            if (!GatherShapes.startsOn(shape, moment)) {
                continue;
            }
            boolean counts = false;
            GatherShapeAsset.Drop drop = shape.drop();
            if (drop != null) {
                if (swap == null) {
                    swap = new Swap(shape, drop, moment.context());
                }
                rows &= drop.rows();
                counts = true;
            }
            GatherShapeAsset.Bag bag = shape.bag();
            if (bag != null && reaches(bag, moment)) {
                toBag |= bag.drops();
                finds |= bag.finds();
                counts = true;
            }
            if (counts) {
                started.add(shape);
            }
        }
        if (swap == null && !toBag && !finds && !receivers) {
            return null;
        }
        return new Plan(swap, rows, toBag, finds, List.copyOf(started), receivers);
    }

    /**
     * Would the engine's own hit with {@code held} break {@code blockId} through one of the block's tool drops
     * ({@code Gathering.Tools})? Only then does it spawn that drop itself even when the break it makes is cancelled.
     * The engine picks the entry by the {@code Tool} the hit's {@code BreakBlock} names ({@link BreakTools}: a
     * pickaxe's {@code Pickaxe}, shears' {@code Shears}), never by what is held, and an entry naming a state the block
     * has turns the block in place with no break event (an oak trunk scraped to its stripped state), so nothing here
     * runs for it. So: an entry with no such state whose tool the held item's hits name; a held item whose chains cannot
     * be read counts for every such entry.
     */
    private static boolean toolDropBlock(@Nonnull String blockId, @Nullable ItemStack held) {
        if (held == null || held.isEmpty() || held.getItem() == null) {
            return false;
        }
        Set<String> breaking = new HashSet<>();
        try {
            BlockType type = BlockType.getAssetMap().getAsset(blockId);
            BlockGathering gathering = type == null ? null : type.getGathering();
            Map<String, BlockGathering.BlockToolData> tools = gathering == null ? null : gathering.getToolData();
            if (tools == null || tools.isEmpty()) {
                return false;
            }
            for (Map.Entry<String, BlockGathering.BlockToolData> tool : tools.entrySet()) {
                String state = tool.getValue() == null ? null : tool.getValue().getStateId();
                BlockType turned = state == null ? null : type.getBlockForState(state);
                if (turned == null || type.getId().equals(turned.getId())) {
                    breaking.add(tool.getKey());
                }
            }
        } catch (Throwable t) {
            return false;
        }
        if (breaking.isEmpty()) {
            return false;
        }
        Set<String> named = BreakTools.named(held.getItem());
        if (named == null) {
            return true;
        }
        for (String tool : named) {
            if (breaking.contains(tool)) {
                return true;
            }
        }
        return false;
    }

    /** Is the moment's block within the bag's {@code Reach} of the player's feet, and above their head if asked? */
    private static boolean reaches(@Nonnull GatherShapeAsset.Bag bag, @Nonnull GatherShapes.Moment moment) {
        Vector3d at = GatherShapes.positionOf(moment.store(), moment.ref());
        Vector3i pos = moment.pos();
        if (bag.above() && (at == null || pos.y < (int) Math.floor(at.y + 0.01) + 2)) {
            return false;
        }
        if (bag.reach() == null) {
            return true;
        }
        double reach = GatherShapes.evaluate(bag.reach(), moment.context());
        if (!(reach > 0.0) || at == null) {
            return false;
        }
        double dx = pos.x + 0.5 - at.x;
        double dy = pos.y + 0.5 - at.y;
        double dz = pos.z + 0.5 - at.z;
        return dx * dx + dy * dy + dz * dz <= reach * reach;
    }

    /**
     * Break the block {@code blockId} at {@code pos} again for the player, as {@code plan} says: through the engine's
     * own break with the player and no drop, its bonus rows reading the plan ({@link #rowsAllowedHere}, {@link
     * #findsToBag}); then, once the block is gone, what it breaks into by the engine's rules, swapped, dropped or
     * handed into the bag. Nothing when the block is no longer there or the break is refused (a claim mod). World-thread
     * only, outside any system's tick.
     */
    static void rebreak(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull String blockId,
            @Nonnull Vector3i pos, @Nonnull Plan plan) {
        try {
            World world = store.getExternalData().getWorld();
            if (world == null || !ref.isValid()) {
                return;
            }
            SectionBlockCursor cursor = SectionBlockCursor.of(world);
            int index = BlockType.getAssetMap().getIndex(blockId);
            if (cursor.blockId(pos.x, pos.y, pos.z) != index) {
                return;
            }
            BlockType type = BlockType.getAssetMap().getAsset(index);
            ChunkStore chunks = world.getChunkStore();
            Ref<ChunkStore> section = type == null ? null : ChunkSections.at(chunks, pos.x, pos.y, pos.z);
            if (type == null || section == null) {
                return;
            }
            BlockAsk.Refusal refusal = BlockAsk.ask(world, ref, store, BlockAsk.Act.BREAK, type, pos.x, pos.y, pos.z,
                    true);
            if (refusal.refuses()) {
                // The family's one check (the Forgotten Temple, a claim the player may not build in): the block stays,
                // nothing is spent, and the player is told why.
                BlockAsk.tell(store, ref, refusal);
                return;
            }
            ItemStack held = GatherShapes.held(store, ref);
            ToolTier.Drop drop = GatherShapes.handDrop(held, type, chunks.getStore(), section, pos.x, pos.y, pos.z);
            // Whose guarded placement the block is, read before the break spends the mark, for a bag hand-over.
            UUID placedTaker = plan.dropsToBag() ? GatherShapes.placedTaker(store, ref, pos.x, pos.y, pos.z) : null;
            REWRITING.set(new Rewrite(plan.rows(), plan.findsToBag()));
            try {
                BlockHarvestUtils.performBlockBreak(new Vector3i(pos.x, pos.y, pos.z), type, held, 0, null, null,
                        SetBlockSettings.NONE, ref, section, store, chunks.getStore());
            } finally {
                REWRITING.remove();
            }
            if (cursor.blockId(pos.x, pos.y, pos.z) == index) {
                // The break was refused (a claim or protection mod, a use gate): the block stays, with its drop.
                return;
            }
            GatherShapes.Moment moment = GatherShapes.Moment.of(store, ref, blockId, pos, held);
            for (GatherShapeAsset shape : plan.shapes()) {
                GatherShapes.ran(shape, moment);
            }
            if (drop == null || !BlockInteractionUtils.isNaturalAction(ref, store)) {
                return;
            }
            List<ItemStack> stacks = BlockHarvestUtils.getDrops(type, drop.quantity(), drop.itemId(),
                    drop.dropListId());
            if (plan.swap() != null) {
                stacks = plan.swap().apply(type, stacks, drop.quantity());
            }
            GatherShapes.deliver(store, ref, plan.receivers()
                    ? DropReceivers.offer(store, ref, blockId, pos, stacks) : stacks, pos, plan.dropsToBag(),
                    placedTaker);
        } catch (Throwable t) {
            SafeLog.warn("[gather] a drop shape's break could not run: " + t.getMessage());
        }
    }

    // ==================== a shape's further blocks ====================

    /** The swaps a shape's further blocks take for one player, asked once per shape for the walk. */
    static final class Further {

        @Nonnull private final GatherShapes.Moment moment;
        @Nonnull private final List<GatherShapeAsset> shapes;
        @Nonnull private final GatherShapes.PlayerMemo memo = new GatherShapes.PlayerMemo();

        private Further(@Nonnull GatherShapes.Moment moment, @Nonnull List<GatherShapeAsset> shapes) {
            this.moment = moment;
            this.shapes = shapes;
        }

        /**
         * The swap the block {@code blockId} at the cell takes: the first drop shape (in id order) writing a {@code
         * Drop} whose {@code Origin} holds on that block and whose {@code Holder} and {@code Requires} the player
         * meets (a further block spends no {@code Wait}); null for none.
         */
        @Nullable
        Swap forCell(@Nonnull String blockId, int x, int y, int z) {
            if (shapes.isEmpty()) {
                return null;
            }
            GatherShapes.Moment cell = moment.at(blockId, x, y, z);
            for (GatherShapeAsset shape : shapes) {
                GatherShapeAsset.Drop drop = shape.drop();
                if (drop != null && GatherShapes.originHolds(shape, cell) && memo.holds(shape, moment)) {
                    return new Swap(shape, drop, cell.context());
                }
            }
            return null;
        }
    }

    /** The further-block swaps for {@code moment}'s player. */
    @Nonnull
    static Further further(@Nonnull GatherShapes.Moment moment) {
        List<GatherShapeAsset> drops = new ArrayList<>(2);
        for (GatherShapeAsset shape : GatherShapeConfig.getInstance().dropShapes()) {
            if (shape.drop() != null) {
                drops.add(shape);
            }
        }
        return new Further(moment, drops);
    }
}
