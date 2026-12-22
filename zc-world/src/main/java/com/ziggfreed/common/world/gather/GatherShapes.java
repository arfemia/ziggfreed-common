package com.ziggfreed.common.world.gather;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;
import org.joml.Vector3i;

import com.hypixel.hytale.builtin.adventure.farming.FarmingUtil;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.math.vector.Rotation3f;
import com.hypixel.hytale.protocol.BlockRotation;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockBreakingDropType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockGathering;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.item.config.ItemTool;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.InteractionManager;
import com.hypixel.hytale.server.core.entity.ItemUtils;
import com.hypixel.hytale.server.core.event.events.ecs.UseBlockEvent;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.interaction.BlockHarvestUtils;
import com.hypixel.hytale.server.core.modules.interaction.BlockInteractionUtils;
import com.hypixel.hytale.server.core.modules.interaction.BlockPlaceUtils;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.SetBlockSettings;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.chunk.BlockOperations;
import com.hypixel.hytale.server.core.universe.world.chunk.section.BlockSection;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.core.util.FillerBlockUtil;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.factor.FactorRegistry;
import com.ziggfreed.common.factor.HytaleFactors;
import com.ziggfreed.common.instance.reward.NativeLootService;
import com.ziggfreed.common.inventory.InventoryUtil;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.stats.condition.ConditionalStats;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.BlockAsk;
import com.ziggfreed.common.world.BreakPermission;
import com.ziggfreed.common.world.BuildPermission;
import com.ziggfreed.common.world.ChunkSections;
import com.ziggfreed.common.world.SectionBlockCursor;
import com.ziggfreed.common.world.placed.PlacedBlockLedger;

/**
 * What the gather shapes ({@link GatherShapeAsset}) do: which shapes a player's hit, break, harvest, use press or
 * placement starts, and the further blocks each takes. A shape is asked in two halves: at the moment (the engine's
 * event, the block still as it was), whether its {@code Origin}, {@code Wait}, {@code Holder} and {@code Requires}
 * hold for the player, the block and the held item; then, once the world has run the moment (a world task), whether
 * it really happened (an uncancelled event does not prove the engine broke, harvested, changed or placed the block),
 * and if so its further blocks. Every further block, and a {@code Step} shape's point before anything is taken, asks
 * the family's one check ({@link BlockAsk}: an instance, the world's rule, which the Forgotten Temple's config makes
 * refuse every change, then a claim the player may not build in); a refusal stops the shape, tells the player once in
 * plain words and spends nothing more. A further block breaks only where the held tool could break it by hand ({@link
 * ToolTier}) and the world lets the player break it ({@link BreakPermission}), through the engine's own break call with
 * the player and the drop a hand break picks (or a {@code Drop} shape's swap, {@link ShapeDrops}), inside {@link
 * ShapedBreaks#run} so listeners can tell it apart; the held tool pays {@code Wear} for each block that broke and would
 * wear it by hand (never a soft block's), and the shape stops before the tool would break. A block whose placement did
 * not use up its item drops nothing ({@link PlacedBlockLedger#isSpared}). Harvest shapes harvest each further ripe
 * farming block through the engine's own harvest, a {@code Use} shape makes the first block's change on each further
 * cell, each once the engine's use event for it goes uncancelled, and a {@code Place} shape fills each further empty
 * cell through the engine's own placement as the player, a block from their bag a cell. A shape that took a block
 * spends its {@code Wait} ({@link ShapeWaits}) and fires {@link ZigGatherShapeDoneEvent}. World-thread only.
 */
@Internal
public final class GatherShapes {

    /** The vocabulary a shape's numbers and gates read first: the engine readings (held tool, stats). */
    private static final FactorRegistry FACTORS = factors();

    /** Set while a {@code Place} shape fills its cells, so its own placements start nothing. */
    private static final ThreadLocal<Boolean> FILLING = new ThreadLocal<>();

    private GatherShapes() {
    }

    private static FactorRegistry factors() {
        FactorRegistry registry = new FactorRegistry("gather shapes");
        HytaleFactors.registerInto(registry, "ziggfreedcommon");
        return registry;
    }

    /** How a walk's cells qualify: blocks to take, or empty cells to fill. */
    enum CellMode {
        TAKE, FILL
    }

    /** A Marked shape a use press starts, and the widest side its area may have for this player. */
    record Marking(@Nonnull GatherShapeAsset shape, int size) {
    }

    // ==================== the moment ====================

    /** Does any {@code Instant} shape break the block {@code blockId} at {@code pos} in one hit for {@code ref}? */
    public static boolean instantFor(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull String blockId, @Nullable Vector3i pos) {
        return instantFor(store, store, ref, blockId, pos);
    }

    /**
     * {@link #instantFor(Store, Ref, String, Vector3i)} asked inside a system's tick: {@code entities} is that system's
     * {@code CommandBuffer}, through which the one check ({@link BlockAsk}) asks a claim. A hit the one check refuses
     * (the Forgotten Temple, a claim the player may not build in) is never made instant, so the shape's {@code Wait}
     * is not spent on a block that will not break.
     */
    public static boolean instantFor(@Nonnull Store<EntityStore> store, @Nonnull ComponentAccessor<EntityStore> entities,
            @Nonnull Ref<EntityStore> ref, @Nonnull String blockId, @Nullable Vector3i pos) {
        List<GatherShapeAsset> shapes = GatherShapeConfig.getInstance().instantShapes();
        if (shapes.isEmpty() || pos == null) {
            return false;
        }
        Moment moment = Moment.of(store, ref, blockId, pos, held(store, ref));
        for (GatherShapeAsset shape : shapes) {
            if (startsOn(shape, moment)) {
                if (BlockAsk.ask(moment.world(), ref, entities, BlockAsk.Act.BREAK,
                        BlockType.getAssetMap().getAsset(blockId), pos.x, pos.y, pos.z, true).refuses()) {
                    // The engine refuses this hit's break too: nothing is made instant, and no Wait starts.
                    return false;
                }
                ran(shape, moment);
                return true;
            }
        }
        return false;
    }

    /**
     * The tool a {@code BreakAs} shape lets {@code ref}'s hit on {@code blockId} at {@code pos} strike as, when what
     * they hold cannot break it: the first named tool of the first starting shape (id order) able to break the block
     * (any tool for a soft block, which a held weapon is refused), or null when no shape answers. World-thread only.
     */
    @Nullable
    public static ItemTool breakAsFor(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull String blockId, @Nullable Vector3i pos) {
        List<GatherShapeAsset> shapes = GatherShapeConfig.getInstance().breakAsShapes();
        BlockType type = shapes.isEmpty() || pos == null ? null : BlockType.getAssetMap().getAsset(blockId);
        if (type == null) {
            return null;
        }
        Moment moment = Moment.of(store, ref, blockId, pos, held(store, ref));
        for (GatherShapeAsset shape : shapes) {
            if (startsOn(shape, moment)) {
                Item item = breakAsItem(shape, type);
                if (item != null) {
                    return item.getTool();
                }
            }
        }
        return null;
    }

    /** The first tool {@code shape} breaks as that can break {@code type}, or null. */
    @Nullable
    private static Item breakAsItem(@Nonnull GatherShapeAsset shape, @Nullable BlockType type) {
        for (String id : shape.breakAs()) {
            Item item = id == null || id.isBlank() ? null : Item.getAssetMap().getAsset(id);
            if (item != null && ToolTier.breaksWith(item, type)) {
                return item;
            }
        }
        return null;
    }

    /**
     * Run the {@code Step} shape {@code shapeId} for {@code ref} at {@code origin} (a chain's point: a blast, a slam),
     * the first block the one there when the walk takes it: only its {@code Origin}'s {@code Crouching} and
     * {@code EmptyHand}, its {@code Wait}, {@code Holder} and {@code Requires} are asked
     * ({@link #playerHolds}), then every block goes through the permission, break event
     * and drop rules a shape's further blocks do. Answers how many blocks it set out to take (0 when the shape is not
     * live or does not start). World-thread only, outside any system's tick.
     */
    public static int runStep(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull String shapeId,
            @Nonnull Vector3i origin) {
        GatherShapeAsset shape = GatherShapeConfig.getInstance().stepShape(shapeId);
        World world = store.getExternalData().getWorld();
        if (shape == null || world == null || !ref.isValid() || shape.shape() == null
                || shape.shape().walk() == null) {
            return 0;
        }
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        int originIndex = cursor.blockId(origin.x, origin.y, origin.z);
        BlockType originType = originIndex == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(originIndex);
        Moment moment = Moment.of(store, ref, originType == null ? "Empty" : originType.getId(), origin,
                held(store, ref));
        GatherShapeAsset.Origin asked = shape.origin();
        if (asked.crouching() != null && asked.crouching() != GatherReads.crouching(store, ref)) {
            return 0;
        }
        if (asked.emptyHand() && moment.held() != null && !moment.held().isEmpty()) {
            return 0;
        }
        if (!playerHolds(shape, moment, true)) {
            return 0;
        }
        // The one check (BlockAsk) at the point, before anything is taken or spent: in the Forgotten Temple, or on a
        // claim the player may not build in, the whole shape is refused and the player told why.
        BlockAsk.Refusal refusal = BlockAsk.ask(world, ref, store, BlockAsk.Act.BREAK, originType, origin.x, origin.y,
                origin.z, true);
        if (refusal.refuses()) {
            BlockAsk.tell(store, ref, refusal);
            return 0;
        }
        List<int[]> cells = new ArrayList<>();
        if (cellTest(shape.shape(), moment, originIndex, cursor, CellMode.TAKE).takes(origin.x, origin.y, origin.z)) {
            cells.add(new int[] {origin.x, origin.y, origin.z});
        }
        cells.addAll(cellsOf(shape, moment, originIndex, cursor, CellMode.TAKE));
        if (!cells.isEmpty()) {
            // Past none taken, its Wait starts and the shape's done event goes out, as for a hand break's shape.
            finished(shape, moment, breakAll(moment, shape, cells));
        }
        return cells.size();
    }

    /**
     * The {@code Break} shapes the player's break of {@code blockId} at {@code pos} with {@code held} starts, asked
     * while the block is still there. Empty, never null.
     */
    @Nonnull
    static List<GatherShapeAsset> breakShapesFor(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull String blockId, @Nonnull Vector3i pos, @Nullable ItemStack held) {
        return startingOf(GatherShapeConfig.getInstance().breakShapes(), Moment.of(store, ref, blockId, pos, held));
    }

    /** The {@code Harvest} shapes the player's harvest of {@code blockId} at {@code pos} starts. Empty, never null. */
    @Nonnull
    static List<GatherShapeAsset> harvestShapesFor(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull String blockId, @Nonnull Vector3i pos) {
        return startingOf(GatherShapeConfig.getInstance().harvestShapes(),
                Moment.of(store, ref, blockId, pos, held(store, ref)));
    }

    /** The {@code Use} shapes a use press on {@code blockId} at {@code pos} starts, the block as it stood before. */
    @Nonnull
    static List<GatherShapeAsset> useShapesFor(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull String blockId, @Nonnull Vector3i pos) {
        return startingOf(GatherShapeConfig.getInstance().useShapes(),
                Moment.of(store, ref, blockId, pos, held(store, ref)));
    }

    /** The {@code Place} shapes the player's placement of {@code blockId} at {@code pos} starts. Empty, never null. */
    @Nonnull
    static List<GatherShapeAsset> placeShapesFor(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull String blockId, @Nonnull Vector3i pos, @Nullable ItemStack held) {
        return startingOf(GatherShapeConfig.getInstance().placeShapes(), Moment.of(store, ref, blockId, pos, held));
    }

    /**
     * The Marked shapes a use press on {@code blockId} at the cell marks a corner for: their {@code Origin} holds on
     * the block, and their {@code Holder} and {@code Requires} for the player (a press spends no {@code Wait}), each
     * with the widest side its area may have, held in 1..{@link ShapeMarks#MAX_SIZE}. Empty, never null.
     */
    @Nonnull
    static List<Marking> marksOn(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull String blockId, int x, int y, int z) {
        List<GatherShapeAsset> shapes = GatherShapeConfig.getInstance().markedShapes();
        if (shapes.isEmpty()) {
            return List.of();
        }
        Moment moment = Moment.of(store, ref, blockId, new Vector3i(x, y, z), held(store, ref));
        List<Marking> out = new ArrayList<>(1);
        for (GatherShapeAsset shape : shapes) {
            if (originHolds(shape, moment) && playerHolds(shape, moment, false)) {
                GatherShapeAsset.Shape walk = shape.shape();
                FactorFormula size = walk == null ? null : walk.mark().size();
                double wide = size == null ? GatherShapeAsset.DEFAULT_MARK_SIZE : evaluate(size, moment.context());
                out.add(new Marking(shape, (int) Math.max(1, Math.min(ShapeMarks.MAX_SIZE, Math.floor(wide)))));
            }
        }
        return out;
    }

    @Nonnull
    private static List<GatherShapeAsset> startingOf(@Nonnull List<GatherShapeAsset> shapes, @Nonnull Moment moment) {
        if (shapes.isEmpty()) {
            return List.of();
        }
        List<GatherShapeAsset> out = new ArrayList<>(2);
        for (GatherShapeAsset shape : shapes) {
            if (startsOn(shape, moment)) {
                out.add(shape);
            }
        }
        return out;
    }

    /** One moment's facts, read once: who, where, what block, held how. */
    record Moment(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull String blockId,
            @Nonnull Vector3i pos, @Nullable ItemStack held, @Nullable World world, @Nullable UUID playerId,
            @Nullable UUID worldId, @Nonnull FactorContext context) {

        static Moment of(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull String blockId,
                @Nonnull Vector3i pos, @Nullable ItemStack held) {
            PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
            World world = store.getExternalData().getWorld();
            FactorContext context = FactorContext.builder().store(store).subject(ref).world(world).held(held)
                    .blockId(blockId).build();
            return new Moment(store, ref, blockId, pos, held, world, player == null ? null : player.getUuid(),
                    player == null ? null : player.getWorldUuid(), context);
        }

        /** The same player, held item and world, at another block. */
        @Nonnull
        Moment at(@Nonnull String otherBlockId, int x, int y, int z) {
            FactorContext other = FactorContext.builder().store(store).subject(ref).world(world).held(held)
                    .blockId(otherBlockId).build();
            return new Moment(store, ref, otherBlockId, new Vector3i(x, y, z), held, world, playerId, worldId, other);
        }
    }

    /**
     * Does {@code shape} start on {@code moment}? Its {@code Origin} first (cheap reads), then its {@code Wait},
     * {@code Holder} and {@code Requires}. Who built the block is the placed-block ledger's placed-by answer, whatever
     * its anti-exploit guard says, and reading it spends nothing.
     */
    static boolean startsOn(@Nonnull GatherShapeAsset shape, @Nonnull Moment moment) {
        return originHolds(shape, moment) && playerHolds(shape, moment, true);
    }

    /** Does {@code shape}'s {@code Origin} hold on {@code moment}'s block, as the player holds and stands? */
    static boolean originHolds(@Nonnull GatherShapeAsset shape, @Nonnull Moment moment) {
        GatherShapeAsset.Origin origin = shape.origin();
        BlockFamilyConfig families = BlockFamilyConfig.getInstance();
        if (origin.families().length > 0 && !families.holdsAny(origin.families(), moment.blockId())) {
            return false;
        }
        if (origin.matchKeys().length > 0 && !GatherShapeAsset.anyMatch(origin.matchKeys(), moment.blockId())) {
            return false;
        }
        if (origin.crouching() != null
                && origin.crouching() != GatherReads.crouching(moment.store(), moment.ref())) {
            return false;
        }
        if (origin.placed() != null && origin.placed() != wasPlaced(moment.worldId(), moment.pos().x,
                moment.pos().y, moment.pos().z)) {
            return false;
        }
        if (origin.placedWithin() != null) {
            // The cheap read first: most blocks were never placed by this player at all.
            long placedAt = RecentPlacements.placedAt(moment.playerId(), moment.worldId(), moment.pos().x,
                    moment.pos().y, moment.pos().z);
            if (placedAt == Long.MIN_VALUE) {
                return false;
            }
            double seconds = evaluate(origin.placedWithin(), moment.context());
            if (!(seconds > 0.0) || System.currentTimeMillis() - placedAt > (long) (seconds * 1000.0)) {
                return false;
            }
        }
        if (origin.lowest() && moment.world() != null) {
            SectionBlockCursor cursor = SectionBlockCursor.of(moment.world());
            int self = BlockType.getAssetMap().getIndex(moment.blockId());
            if (cursor.blockId(moment.pos().x, moment.pos().y - 1, moment.pos().z) == self) {
                return false;
            }
        }
        if (origin.own() && !ownedBy(moment.playerId(), moment.worldId(), moment.pos().x, moment.pos().y,
                moment.pos().z)) {
            return false;
        }
        if (origin.emptyHand() && moment.held() != null && !moment.held().isEmpty()) {
            return false;
        }
        return !origin.overhead() || overhead(moment);
    }

    /**
     * Does the player meet {@code shape}'s {@code Wait} (when {@code askWait}), {@code Holder} and {@code Requires} at
     * {@code moment}?
     */
    static boolean playerHolds(@Nonnull GatherShapeAsset shape, @Nonnull Moment moment, boolean askWait) {
        if (askWait && shape.waitSeconds() != null) {
            long waitMs = (long) (Math.max(0.0, evaluate(shape.waitSeconds(), moment.context())) * 1000.0);
            if (!ShapeWaits.ready(moment.playerId(), shape.getId(), waitMs, moment.pos().x, moment.pos().y,
                    moment.pos().z, System.currentTimeMillis())) {
                return false;
            }
        }
        if (shape.holderConditions().length > 0) {
            try {
                if (!Nearby.allHold(moment.store(), moment.ref(), shape.holderConditions(),
                        ConditionalStats.now(moment.store()))) {
                    return false;
                }
            } catch (Throwable t) {
                return false;
            }
        }
        return passes(shape.liveRequires(), moment.context());
    }

    /** {@code shape} ran for the moment's player on its cell: its {@code Wait} starts from now. */
    static void ran(@Nonnull GatherShapeAsset shape, @Nonnull Moment moment) {
        if (shape.waitSeconds() != null) {
            ShapeWaits.ran(moment.playerId(), shape.getId(), moment.pos().x, moment.pos().y, moment.pos().z,
                    System.currentTimeMillis());
        }
    }

    /** Is the moment's block the one straight above the player's head (two above the cell their feet stand in)? */
    private static boolean overhead(@Nonnull Moment moment) {
        Vector3d at = positionOf(moment.store(), moment.ref());
        if (at == null) {
            return false;
        }
        Vector3i pos = moment.pos();
        return pos.x == (int) Math.floor(at.x) && pos.z == (int) Math.floor(at.z)
                && pos.y == (int) Math.floor(at.y + 0.01) + 2;
    }

    /** Whether a player put the block at the cell there (the ledger's placed-by answer); false with no world known. */
    private static boolean wasPlaced(@Nullable UUID worldId, int x, int y, int z) {
        return worldId != null && PlacedBlockLedger.getInstance().wasPlaced(worldId, x, y, z);
    }

    /** Whether {@code playerId} placed the block at the cell (the ledger's placed-by answer). */
    private static boolean ownedBy(@Nullable UUID playerId, @Nullable UUID worldId, int x, int y, int z) {
        return playerId != null && worldId != null
                && PlacedBlockLedger.getInstance().isPlacedBy(playerId, worldId, x, y, z);
    }

    // ==================== the further blocks ====================

    /**
     * Run {@code shapes} for a break of {@code blockId} at {@code origin}, once the world has run it: nothing when
     * the block is still there (the engine refused the break). World-thread only, outside any system's tick.
     */
    static void runBreaks(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull String blockId,
            @Nonnull Vector3i origin, @Nullable String heldId, @Nonnull List<GatherShapeAsset> shapes) {
        World world = store.getExternalData().getWorld();
        if (world == null || !ref.isValid()) {
            return;
        }
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        int originIndex = BlockType.getAssetMap().getIndex(blockId);
        if (cursor.blockId(origin.x, origin.y, origin.z) == originIndex) {
            return;
        }
        ItemStack held = held(store, ref);
        String nowHeld = held == null || held.isEmpty() ? null : held.getItemId();
        if (heldId == null ? nowHeld != null : !heldId.equals(nowHeld)) {
            return;
        }
        for (GatherShapeAsset shape : shapes) {
            try {
                Moment moment = Moment.of(store, ref, blockId, origin, held);
                List<int[]> cells = cellsOf(shape, moment, originIndex, cursor, CellMode.TAKE);
                if (!cells.isEmpty()) {
                    finished(shape, moment, breakAll(moment, shape, cells));
                }
            } catch (Throwable t) {
                SafeLog.warn("[gather] the gather shape '" + shape.getId() + "' could not run: " + t.getMessage());
            }
        }
    }

    /**
     * Run {@code shapes} for a harvest of {@code blockId} at {@code origin}, once the world has run it: nothing when
     * the block is unchanged (no harvest happened). Each further block is harvested only where the world lets the
     * player break it ({@link BreakPermission}) and the engine's own use event, fired for it with the player as the
     * engine's use of a block fires it ({@code UseBlockEvent.Pre}, {@code use} the interaction the first harvest
     * came by), goes uncancelled: that event is where a claim or protection mod refuses a harvest, and the engine's
     * harvest call fires none of its own. A refused block stops the shape, so a refusal is heard once. World-thread
     * only, outside any system's tick.
     */
    static void runHarvests(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull String blockId, @Nonnull Vector3i origin, @Nonnull InteractionType use,
            @Nonnull List<GatherShapeAsset> shapes) {
        World world = store.getExternalData().getWorld();
        if (world == null || !ref.isValid()) {
            return;
        }
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        int originIndex = BlockType.getAssetMap().getIndex(blockId);
        if (cursor.blockId(origin.x, origin.y, origin.z) == originIndex) {
            return;
        }
        Store<ChunkStore> chunks = world.getChunkStore().getStore();
        InteractionManager manager = store.getComponent(ref,
                InteractionModule.get().getInteractionManagerComponent());
        for (GatherShapeAsset shape : shapes) {
            try {
                Moment moment = Moment.of(store, ref, blockId, origin, held(store, ref));
                int harvested = 0;
                for (int[] cell : cellsOf(shape, moment, originIndex, cursor, CellMode.TAKE)) {
                    if (!ref.isValid()) {
                        return;
                    }
                    int id = cursor.blockId(cell[0], cell[1], cell[2]);
                    BlockType type = id == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(id);
                    Vector3i pos = new Vector3i(cell[0], cell[1], cell[2]);
                    if (type == null) {
                        continue;
                    }
                    BlockAsk.Refusal refusal = BlockAsk.ask(world, ref, store, BlockAsk.Act.GATHER, type, pos.x, pos.y,
                            pos.z, true);
                    if (refusal.refuses()) {
                        // Refused by the one check: the shape stops here, the player told once why.
                        BlockAsk.tell(store, ref, refusal);
                        break;
                    }
                    if (!useAllowed(store, ref, manager, use, pos, type)) {
                        // Refused: the shape stops here, so a claim mod's refusal is heard once, not once a cell.
                        break;
                    }
                    FarmingUtil.harvest(chunks, store, ref, pos);
                    if (cursor.blockId(cell[0], cell[1], cell[2]) != id) {
                        harvested++;
                    }
                }
                finished(shape, moment, harvested);
            } catch (Throwable t) {
                SafeLog.warn("[gather] the gather shape '" + shape.getId() + "' could not run: " + t.getMessage());
            }
        }
    }

    /**
     * Run {@code shapes} for a use press that turned {@code beforeId} at {@code origin} into the block of index
     * {@code afterIndex} (the hoe's till): each further cell holding a block the walk takes (its {@code Families},
     * else the first block's own block as it was) turns into the same block, keeping its turn, once the world lets the
     * player change it ({@link BuildPermission}) and the engine's own use event for it goes uncancelled ({@code
     * UseBlockEvent.Pre}, fired with the player as the engine's use of a block fires it), the held tool paying
     * {@code Wear} a cell and the shape stopping before it would break. A refused cell stops the shape. World-thread
     * only, outside any system's tick.
     */
    static void runUses(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull String beforeId,
            int afterIndex, @Nonnull Vector3i origin, @Nonnull InteractionType use,
            @Nonnull List<GatherShapeAsset> shapes) {
        World world = store.getExternalData().getWorld();
        BlockType after = BlockType.getAssetMap().getAsset(afterIndex);
        if (world == null || after == null || !ref.isValid()) {
            return;
        }
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        int beforeIndex = BlockType.getAssetMap().getIndex(beforeId);
        ChunkStore chunks = world.getChunkStore();
        GameMode mode = GatherReads.gameMode(store, ref);
        InteractionManager manager = store.getComponent(ref,
                InteractionModule.get().getInteractionManagerComponent());
        for (GatherShapeAsset shape : shapes) {
            try {
                ItemStack held = held(store, ref);
                Moment moment = Moment.of(store, ref, beforeId, origin, held);
                Wear wear = Wear.of(shape, moment, mode);
                int changed = 0;
                for (int[] cell : cellsOf(shape, moment, beforeIndex, cursor, CellMode.TAKE)) {
                    if (!ref.isValid()) {
                        break;
                    }
                    int x = cell[0];
                    int y = cell[1];
                    int z = cell[2];
                    int id = cursor.blockId(x, y, z);
                    BlockType type = id == BlockType.EMPTY_ID || id == afterIndex ? null
                            : BlockType.getAssetMap().getAsset(id);
                    if (type == null) {
                        continue;
                    }
                    if (wear.spent()) {
                        // The tool would break on the next cell: the shape stops here.
                        break;
                    }
                    Vector3i pos = new Vector3i(x, y, z);
                    BlockAsk.Refusal refusal = BlockAsk.ask(world, ref, store, BlockAsk.Act.PLACE, type, x, y, z, true);
                    if (refusal.refuses()) {
                        // Refused by the one check: the shape stops here, the player told once why.
                        BlockAsk.tell(store, ref, refusal);
                        break;
                    }
                    if (!useAllowed(store, ref, manager, use, pos, type)) {
                        // Refused: the shape stops here, so a claim mod's refusal is heard once, not once a cell.
                        break;
                    }
                    Ref<ChunkStore> section = ChunkSections.at(chunks, x, y, z);
                    if (section == null) {
                        continue;
                    }
                    BlockOperations.setBlock(chunks, section, x, y, z, afterIndex, after,
                            rotationAt(chunks, section, x, y, z), FillerBlockUtil.NO_FILLER, SetBlockSettings.NONE);
                    if (cursor.blockId(x, y, z) == afterIndex) {
                        changed++;
                        wear.paid(true);
                    }
                }
                wear.charge(store, ref);
                finished(shape, moment, changed);
            } catch (Throwable t) {
                SafeLog.warn("[gather] the gather shape '" + shape.getId() + "' could not run: " + t.getMessage());
            }
        }
    }

    /**
     * Run {@code shapes} for the player's placement of the item {@code itemId} at {@code origin}, once the world has
     * run it: nothing when the cell holds no block of that item (the placement was refused). Each further cell the walk
     * names that is empty, lowest layer first, takes the same block through the engine's own placement as the player
     * (its place event fires, where a claim mod refuses, and the world's placement rules hold: {@link
     * BuildPermission}), one of the item from their bag a cell (none in creative, none where the placement kept its
     * item: {@link PlacedBlockLedger#isSpared}); the shape stops at the first refused cell or when the bag runs out.
     * World-thread only, outside any system's tick.
     */
    static void runPlaces(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, @Nonnull String itemId,
            @Nonnull Vector3i origin, @Nonnull List<GatherShapeAsset> shapes) {
        World world = store.getExternalData().getWorld();
        if (world == null || !ref.isValid()) {
            return;
        }
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        int index = cursor.blockId(origin.x, origin.y, origin.z);
        BlockType type = index == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(index);
        if (type == null || !itemId.equals(itemOf(type))) {
            return;
        }
        String blockId = type.getId();
        ChunkStore chunks = world.getChunkStore();
        GameMode mode = GatherReads.gameMode(store, ref);
        boolean free = mode == GameMode.Creative;
        PlacedBlockLedger ledger = PlacedBlockLedger.getInstance();
        InventoryComponent.Hotbar hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        ItemContainer container = hotbar == null ? null : hotbar.getInventory();
        if (container == null) {
            return;
        }
        for (GatherShapeAsset shape : shapes) {
            try {
                Moment moment = Moment.of(store, ref, blockId, origin, held(store, ref));
                List<int[]> cells = ShapeWalks.bottomUp(cellsOf(shape, moment, index, cursor, CellMode.FILL),
                        origin.x, origin.z);
                int filled = 0;
                for (int[] cell : cells) {
                    int x = cell[0];
                    int y = cell[1];
                    int z = cell[2];
                    if (!ref.isValid()) {
                        break;
                    }
                    if (cursor.blockId(x, y, z) != BlockType.EMPTY_ID) {
                        continue;
                    }
                    if (!free && InventoryUtil.count(store, ref, itemId, InventoryUtil.spendableSections()) <= 0) {
                        break;
                    }
                    Ref<ChunkStore> section = ChunkSections.at(chunks, x, y, z);
                    if (section == null) {
                        continue;
                    }
                    BlockAsk.Refusal refusal = BlockAsk.ask(world, ref, store, BlockAsk.Act.PLACE, type, x, y, z, true);
                    if (refusal.refuses()) {
                        // Refused by the one check: the shape stops here, the player told once why.
                        BlockAsk.tell(store, ref, refusal);
                        break;
                    }
                    boolean placed;
                    FILLING.set(Boolean.TRUE);
                    try {
                        placed = BlockPlaceUtils.placeBlock(ref, new ItemStack(itemId, 1), blockId, container,
                                new Vector3i(0, 1, 0), new Vector3i(x, y, z), new BlockRotation(), (byte) 0, false,
                                section, chunks.getStore(), store, false, false, false);
                    } finally {
                        FILLING.remove();
                    }
                    if (!placed || cursor.blockId(x, y, z) == BlockType.EMPTY_ID) {
                        // Refused (a claim mod, a world rule): the shape stops here.
                        break;
                    }
                    UUID worldId = moment.worldId();
                    boolean spared = worldId != null
                            && ledger.isSpared(worldId, x, y, z, BlockType.getAssetMap().getAsset(
                                    cursor.blockId(x, y, z)));
                    if (!free && !spared) {
                        InventoryUtil.spend(store, ref, itemId, 1, InventoryUtil.spendableSections());
                    }
                    filled++;
                }
                finished(shape, moment, filled);
            } catch (Throwable t) {
                SafeLog.warn("[gather] the gather shape '" + shape.getId() + "' could not run: " + t.getMessage());
            }
        }
    }

    /** Is a {@code Place} shape filling its cells on this thread right now (its own placements start nothing)? */
    static boolean filling() {
        return FILLING.get() != null;
    }

    /**
     * A shape took {@code count} further blocks for the moment's player: past none, its {@code Wait} starts and
     * {@link ZigGatherShapeDoneEvent} goes out (only when somebody listens).
     */
    private static void finished(@Nonnull GatherShapeAsset shape, @Nonnull Moment moment, int count) {
        if (count <= 0) {
            return;
        }
        ran(shape, moment);
        if (ZigGatherShapeDoneEvent.listening()) {
            ZigGatherShapeDoneEvent.fire(new ZigGatherShapeDoneEvent(moment.store(), null, moment.ref(),
                    shape.getId(), count, moment.pos(), moment.blockId()));
        }
    }

    /**
     * Does the engine's use event for {@code type} at {@code pos}, fired with the player as the engine's use of a block
     * fires it, go uncancelled? A player whose interactions cannot be read is refused: the event could not be asked.
     */
    private static boolean useAllowed(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nullable InteractionManager manager, @Nonnull InteractionType use, @Nonnull Vector3i pos,
            @Nonnull BlockType type) {
        if (manager == null) {
            return false;
        }
        try {
            InteractionType asked = use == InteractionType.Equipped ? InteractionType.Use : use;
            InteractionContext context = InteractionContext.forInteraction(manager, ref, asked, store);
            // Update 8 names the chunk grid the block sits in; a shape walks the world's own grid.
            UseBlockEvent.Pre event = new UseBlockEvent.Pre(store.getExternalData().getWorld().getChunkStore(), asked,
                    context, pos, type);
            store.invoke(ref, event);
            return !event.isCancelled();
        } catch (Throwable t) {
            SafeLog.fine("[gather] a shape's use event could not be asked: " + t.getMessage());
            return false;
        }
    }

    /** The further cells {@code shape} takes (or fills) around {@code moment}'s block, in order. */
    @Nonnull
    private static List<int[]> cellsOf(@Nonnull GatherShapeAsset shape, @Nonnull Moment moment, int originIndex,
            @Nonnull SectionBlockCursor cursor, @Nonnull CellMode mode) {
        GatherShapeAsset.Shape walk = shape.shape();
        if (walk == null || walk.walk() == null) {
            return List.of();
        }
        int max = ShapeWalks.capped(evaluate(shape.count(), moment.context()));
        if (max <= 0) {
            return List.of();
        }
        Vector3i o = moment.pos();
        ShapeWalks.Cells takes = cellTest(walk, moment, originIndex, cursor, mode);
        switch (walk.walk()) {
            case CONNECTED:
                return ShapeWalks.connected(o.x, o.y, o.z, max, takes);
            case TREE:
                return treeCells(walk, moment, max, takes, cursor);
            case OFFSETS: {
                int[] facing = facingOf(moment);
                GatherShapeAsset.Offset[] offsets = walk.offsets();
                int[][] frame = new int[offsets.length][];
                for (int i = 0; i < offsets.length; i++) {
                    frame[i] = new int[] {offsets[i].forward(), offsets[i].up(), offsets[i].right()};
                }
                return ShapeWalks.offsets(o.x, o.y, o.z, facing[0], facing[1], frame, max, takes);
            }
            case AREA: {
                int radius = (int) Math.floor(evaluate(walk.radius(), moment.context()));
                int minY = o.y - walk.below();
                int maxY = o.y + walk.above();
                if (walk.aboveFeet()) {
                    minY = Math.max(minY, feetY(moment));
                }
                if (walk.belowFeet()) {
                    maxY = Math.min(maxY, feetY(moment) - 1);
                }
                ShapeWalks.Cells area = walk.round() ? ShapeWalks.within(o.x, o.y, o.z, radius, takes) : takes;
                return ShapeWalks.area(o.x, o.y, o.z, radius, minY, maxY, max, area);
            }
            case MARKED: {
                int[] area = ShapeMarks.area(moment.playerId(), moment.worldId(), shape.getId());
                if (area == null || o.x < area[0] || o.x > area[2] || o.z < area[1] || o.z > area[3]) {
                    // Dug outside the marked area (or none is marked): the shape takes nothing.
                    return List.of();
                }
                return ShapeWalks.box(o.x, o.y, o.z, area[0], o.y - walk.below(), area[1], area[2],
                        o.y + walk.above(), area[3], max, takes);
            }
            default:
                return List.of();
        }
    }

    /**
     * A Tree walk's cells: the logs joined to the first (and, with a {@code Spread} the player meets, every touching
     * tree of the same kind, joined through the spread's families or the canopy's), then with a {@code Canopy} the
     * player meets the leaves around them all.
     */
    @Nonnull
    private static List<int[]> treeCells(@Nonnull GatherShapeAsset.Shape walk, @Nonnull Moment moment, int max,
            @Nonnull ShapeWalks.Cells takes, @Nonnull SectionBlockCursor cursor) {
        Vector3i o = moment.pos();
        GatherShapeAsset.Canopy canopy = walk.canopy();
        GatherShapeAsset.Spread spread = walk.spread();
        List<int[]> logs;
        if (spread != null && passes(spread.liveRequires(), moment.context())) {
            String[] joins = spread.families().length > 0 ? spread.families()
                    : canopy != null ? canopy.families() : new String[0];
            ShapeWalks.Cells through = joins.length == 0 ? (x, y, z) -> false
                    : (x, y, z) -> inFamilies(cursor.blockId(x, y, z), joins);
            logs = ShapeWalks.spread(o.x, o.y, o.z, max, takes, through);
        } else {
            logs = ShapeWalks.connected(o.x, o.y, o.z, max, takes);
        }
        if (canopy == null || canopy.families().length == 0 || !passes(canopy.liveRequires(), moment.context())) {
            return logs;
        }
        String[] leafFamilies = canopy.families();
        List<int[]> all = new ArrayList<>(logs);
        all.addAll(ShapeWalks.canopy(o.x, o.y, o.z, logs, ShapeWalks.MAX_COUNT * 2,
                (x, y, z) -> inFamilies(cursor.blockId(x, y, z), leafFamilies)));
        return all;
    }

    /**
     * Which cells a walk takes: not air, of its families (else the first block's own block), placed as it asks; or,
     * filling, empty cells alone.
     */
    @Nonnull
    private static ShapeWalks.Cells cellTest(@Nonnull GatherShapeAsset.Shape walk, @Nonnull Moment moment,
            int originIndex, @Nonnull SectionBlockCursor cursor, @Nonnull CellMode mode) {
        if (mode == CellMode.FILL) {
            return (x, y, z) -> cursor.blockId(x, y, z) == BlockType.EMPTY_ID;
        }
        String[] families = walk.families();
        Boolean placed = walk.walk() == GatherShapeAsset.Walk.TREE && walk.placed() == null ? Boolean.FALSE
                : walk.placed();
        boolean own = walk.own();
        // The blocks the walk leaves standing for this player (a Keep whose Requires they meet), by family.
        GatherShapeAsset.Keep keep = walk.keep();
        String[] kept = keep != null && passes(keep.liveRequires(), moment.context()) ? keep.families() : new String[0];
        return (x, y, z) -> {
            int id = cursor.blockId(x, y, z);
            if (id == BlockType.EMPTY_ID) {
                return false;
            }
            if (kept.length > 0 && inFamilies(id, kept)) {
                return false;
            }
            if (families.length == 0 ? id != originIndex : !inFamilies(id, families)) {
                return false;
            }
            if (placed != null && moment.worldId() != null && placed != wasPlaced(moment.worldId(), x, y, z)) {
                return false;
            }
            return !own || ownedBy(moment.playerId(), moment.worldId(), x, y, z);
        };
    }

    /** The held tool's wear over one shape's cells: what each costs, the budget before it breaks, what was paid. */
    private static final class Wear {

        private final boolean costs;
        private final double each;
        private final int budget;
        @Nullable private final String itemId;
        private int paid;

        private Wear(boolean costs, double each, int budget, @Nullable String itemId) {
            this.costs = costs;
            this.each = each;
            this.budget = budget;
            this.itemId = itemId;
        }

        @Nonnull
        static Wear of(@Nonnull GatherShapeAsset shape, @Nonnull Moment moment, @Nullable GameMode mode) {
            ItemStack held = moment.held();
            boolean wears = held != null && !held.isEmpty() && !held.isUnbreakable() && mode != GameMode.Creative;
            double each = shape.wear() == null ? 1.0 : Math.max(0.0, evaluate(shape.wear(), moment.context()));
            boolean costs = wears && each > 0.0;
            int budget = costs ? (int) Math.max(0.0, Math.floor((held.getDurability() - 1.0) / each))
                    : Integer.MAX_VALUE;
            return new Wear(costs, each, budget, costs ? held.getItemId() : null);
        }

        /** Would the next paid cell break the tool? */
        boolean spent() {
            return costs && paid >= budget;
        }

        /** Whether a cell of this kind pays at all ({@code wears}: the block wears a tool by hand). */
        boolean pays(boolean wears) {
            return costs && wears;
        }

        void paid(boolean wears) {
            if (pays(wears)) {
                paid++;
            }
        }

        void charge(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
            if (costs && paid > 0 && itemId != null) {
                chargeWear(store, ref, itemId, each * paid);
            }
        }
    }

    /**
     * Break each of {@code cells} for the moment's player as their own swing would, through the engine's own break
     * with the drop a hand break picks ({@link ToolTier#dropFor}) or a {@code Drop} shape's swap ({@link
     * ShapeDrops.Further}), stopping before the held tool would break, then charge the tool {@code Wear} for each block
     * that broke and wears a tool by hand (a soft block, such as a leaf, costs nothing, as a hand hit on it does). A
     * block whose placement did not use up its item drops nothing ({@link PlacedBlockLedger#isSpared}); a {@code
     * Pickup} shape hands every drop to the player as a pickup. Answers how many blocks broke.
     */
    private static int breakAll(@Nonnull Moment moment, @Nonnull GatherShapeAsset shape, @Nonnull List<int[]> cells) {
        World world = moment.world();
        if (world == null) {
            return 0;
        }
        Store<EntityStore> store = moment.store();
        Ref<EntityStore> ref = moment.ref();
        ItemStack held = moment.held();
        GameMode mode = GatherReads.gameMode(store, ref);
        Wear wear = Wear.of(shape, moment, mode);
        boolean rows = shape.writesRows() && passes(shape.liveRows(), moment.context());
        boolean natural = BlockInteractionUtils.isNaturalAction(ref, store);
        boolean pickup = shape.pickup() && natural;
        boolean drops = shape.drops();
        ChunkStore chunks = world.getChunkStore();
        Store<ChunkStore> chunkStore = chunks.getStore();
        SectionBlockCursor cursor = SectionBlockCursor.of(world);
        PlacedBlockLedger ledger = PlacedBlockLedger.getInstance();
        UUID worldId = moment.worldId();
        ShapeDrops.Further swaps = ShapeDrops.further(moment);
        int[] broke = {0};
        List<ShapeRegrow.Column> regrow = ShapeRegrow.plan(shape, moment, cells, cursor);
        ShapedBreaks.run(rows, () -> {
            for (int[] cell : cells) {
                if (!ref.isValid()) {
                    break;
                }
                int x = cell[0];
                int y = cell[1];
                int z = cell[2];
                int id = cursor.blockId(x, y, z);
                BlockType type = id == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(id);
                Ref<ChunkStore> section = type == null ? null : ChunkSections.at(chunks, x, y, z);
                boolean isDeco = section != null && deco(chunkStore, section, x, y, z);
                ToolTier.Drop drop = section == null ? null : ToolTier.dropFor(held, type, isDeco);
                boolean asTool = false;
                if (drop == null && section != null && shape.breakAs().length > 0) {
                    // What the player holds cannot break it: the shape's own tools may, and they wear nothing.
                    Item standIn = breakAsItem(shape, type);
                    drop = standIn == null ? null : ToolTier.dropFor(standIn, type, isDeco);
                    asTool = drop != null;
                }
                if (drop == null) {
                    // Neither the held tool nor the shape's own could break this block by hand: it is left standing.
                    continue;
                }
                // A block broken as one of the shape's own tools wears the held one nothing.
                boolean wears = !asTool && ToolTier.wears(type);
                if (wear.pays(wears) && wear.spent()) {
                    // The tool would break on the next block it pays for: the shape stops here.
                    break;
                }
                BlockAsk.Refusal refusal = BlockAsk.ask(world, ref, store, BlockAsk.Act.BREAK, type, x, y, z, true);
                if (refusal.refuses()) {
                    // Refused by the one check (the Forgotten Temple, a claim the player may not build in): the shape
                    // stops here, so a refusal is heard once, not once a cell.
                    BlockAsk.tell(store, ref, refusal);
                    break;
                }
                boolean spared = worldId != null && ledger.isSpared(worldId, x, y, z, type);
                ShapeDrops.Swap swap = spared ? null : swaps.forCell(type.getId(), x, y, z);
                Vector3i pos = new Vector3i(x, y, z);
                // A registered receiver that wants this cell's drops (a mod's own taker) gets them offered first: the
                // block breaks bare and what it breaks into goes through the same hand-over as a pickup's.
                boolean offered = !spared && natural && drops && DropReceivers.wants(store, ref, type.getId(), pos);
                // Whose guarded placement the block is, read before its break spends the mark, for a bag hand-over.
                UUID placedTaker = !spared && pickup && drops ? placedTaker(store, ref, x, y, z) : null;
                if (swap == null) {
                    int quantity = spared || pickup || offered || !drops ? 0 : drop.quantity();
                    BlockHarvestUtils.performBlockBreak(pos, type, held, quantity, drop.itemId(), drop.dropListId(),
                            SetBlockSettings.NONE, ref, section, store, chunkStore);
                } else {
                    // A swap's block breaks bare, rolling bonus finds only where the swap lets them, and hands over
                    // what the swap makes of its drop.
                    Runnable bare = () -> BlockHarvestUtils.performBlockBreak(pos, type, held, 0, null, null,
                            SetBlockSettings.NONE, ref, section, store, chunkStore);
                    if (swap.drop().rows()) {
                        bare.run();
                    } else {
                        ShapedBreaks.run(false, bare);
                    }
                }
                if (cursor.blockId(x, y, z) == id) {
                    // The engine's break event was refused (a claim or protection mod): the shape stops here too.
                    break;
                }
                broke[0]++;
                if (spared) {
                    ledger.clearSpared(worldId, x, y, z);
                } else if (swap != null) {
                    if (natural && drops) {
                        List<ItemStack> stacks = BlockHarvestUtils.getDrops(type, drop.quantity(), drop.itemId(),
                                drop.dropListId());
                        deliver(store, ref, DropReceivers.offer(store, ref, type.getId(), pos,
                                swap.apply(type, stacks, drop.quantity())), pos, pickup, placedTaker);
                    }
                } else if (offered) {
                    deliver(store, ref, DropReceivers.offer(store, ref, type.getId(), pos,
                            BlockHarvestUtils.getDrops(type, drop.quantity(), drop.itemId(), drop.dropListId())),
                            pos, pickup, placedTaker);
                } else if (pickup && drops) {
                    pickUp(store, ref, BlockHarvestUtils.getDrops(type, drop.quantity(), drop.itemId(),
                            drop.dropListId()), pos, placedTaker);
                }
                wear.paid(wears);
            }
        });
        wear.charge(store, ref);
        if (broke[0] > 0) {
            ShapeRegrow.apply(shape, moment, regrow, cursor);
        }
        return broke[0];
    }

    /** Whether the engine marks the block at the cell as a placed decoration (its own default-drop rule reads it). */
    static boolean deco(@Nonnull Store<ChunkStore> chunkStore, @Nonnull Ref<ChunkStore> section, int x, int y,
            int z) {
        BlockPhysics physics = chunkStore.getComponent(section, BlockPhysics.getComponentType());
        return physics != null && physics.isDeco(x, y, z);
    }

    /**
     * What a hand break of {@code type} at the cell with {@code held} drops: the engine's pick ({@link
     * ToolTier#dropFor}), else, since the swing did break it, the block's breaking drop; null when it has none.
     */
    @Nullable
    static ToolTier.Drop handDrop(@Nullable ItemStack held, @Nonnull BlockType type,
            @Nonnull Store<ChunkStore> chunkStore, @Nonnull Ref<ChunkStore> section, int x, int y, int z) {
        ToolTier.Drop drop = ToolTier.dropFor(held, type, deco(chunkStore, section, x, y, z));
        if (drop != null) {
            return drop;
        }
        BlockGathering gathering = type.getGathering();
        BlockBreakingDropType breaking = gathering == null ? null : gathering.getBreaking();
        return breaking == null ? null
                : new ToolTier.Drop(breaking.getQuantity(), breaking.getItemId(), breaking.getDropListId());
    }

    /**
     * Hand {@code stacks} from a broken block at {@code pos} over: into the player's bag as the engine's own pickup
     * ({@link #pickUp}), or dropped where the block stood. {@code placedTaker} is the player when the block stood in a
     * placement the ledger's guard holds ({@link #placedTaker}, read before the break), else null.
     */
    static void deliver(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull List<ItemStack> stacks, @Nonnull Vector3i pos, boolean toBag, @Nullable UUID placedTaker) {
        if (stacks.isEmpty()) {
            return;
        }
        if (toBag) {
            pickUp(store, ref, stacks, pos, placedTaker);
        } else {
            NativeLootService.spawnInWorld(store, new Vector3d(pos.x + 0.5, pos.y, pos.z + 0.5), new Rotation3f(),
                    new ArrayList<>(stacks));
        }
    }

    /**
     * Hand a broken block's {@code stacks} to the player as the engine's own pickup does (its notice, its sound and its
     * pickup event, which a pickup's progress and XP read as they read any pickup); a full bag drops the rest at their
     * feet. The one bag hand-over a shape's {@code Pickup} and {@code Bag} share. A block that stood in a placement the
     * guard holds ({@code placedTaker} not null) has each stack named to the placed-block ledger first, so the guard
     * every pickup asks ({@link PlacedBlockLedger#consumePlacedItem}) refuses it whatever item the block broke into: a
     * player taking back what they placed earns nothing for it. The engine asks that guard before it tries the bag, so
     * the remembered copy of the item is spent only once the bag took the stack whole ({@link
     * PlacedBlockLedger#spendPlacedDrop}): a remainder a full bag drops keeps it, and its pickup off the ground is refused.
     */
    static void pickUp(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull List<ItemStack> stacks, @Nonnull Vector3i pos, @Nullable UUID placedTaker) {
        Vector3d center = new Vector3d(pos.x + 0.5, pos.y + 0.5, pos.z + 0.5);
        for (ItemStack stack : stacks) {
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            if (placedTaker == null) {
                ItemUtils.interactivelyPickupItem(ref, stack, center, store);
                continue;
            }
            PlacedBlockLedger ledger = PlacedBlockLedger.getInstance();
            long moment = System.identityHashCode(stack);
            String itemId = stack.getItemId();
            ledger.markPlacedDrop(placedTaker, moment);
            int before = InventoryUtil.count(store, ref, itemId);
            ItemUtils.interactivelyPickupItem(ref, stack, center, store);
            if (InventoryUtil.count(store, ref, itemId) - before >= stack.getQuantity()) {
                ledger.spendPlacedDrop(placedTaker, itemId, moment);
            }
        }
    }

    /**
     * The player at {@code ref} when the block at the cell stands in a placement the placed-block ledger's guard holds
     * (its credit read, {@link PlacedBlockLedger#isPlaced}), else null. Asked before the block breaks: the break spends
     * the mark.
     */
    @Nullable
    static UUID placedTaker(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref, int x, int y, int z) {
        PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
        UUID worldId = player == null ? null : player.getWorldUuid();
        if (worldId == null) {
            return null;
        }
        return PlacedBlockLedger.getInstance().isPlaced(player.getUuid(), worldId, x, y, z) ? player.getUuid() : null;
    }

    /** Take {@code amount} durability from the tool in the active hotbar slot, when it is still {@code itemId}. */
    private static void chargeWear(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull String itemId, double amount) {
        InventoryComponent.Hotbar hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        ItemStack now = hotbar == null ? null : hotbar.getActiveItem();
        if (now == null || now.isEmpty() || !itemId.equals(now.getItemId())) {
            return;
        }
        ItemUtils.updateItemStackDurability(ref, now, hotbar.getInventory(), hotbar.getActiveSlot(), -amount, store);
    }

    /** The turn the block at the cell stands at (0 when it cannot be read). */
    private static int rotationAt(@Nonnull ChunkStore chunks, @Nonnull Ref<ChunkStore> section, int x, int y, int z) {
        try {
            BlockSection blocks = chunks.getStore().getComponent(section, BlockSection.getComponentType());
            return blocks == null ? 0 : blocks.getRotationIndex(x, y, z);
        } catch (Throwable t) {
            return 0;
        }
    }

    // ==================== reads ====================

    static boolean inFamilies(int blockIndex, @Nonnull String[] families) {
        if (blockIndex == BlockType.EMPTY_ID) {
            return false;
        }
        BlockType type = BlockType.getAssetMap().getAsset(blockIndex);
        return type != null && BlockFamilyConfig.getInstance().holdsAny(families, type.getId());
    }

    /** The item a block lives in (its own id when it names none). */
    @Nonnull
    static String itemOf(@Nonnull BlockType type) {
        Item item = type.getItem();
        String id = item == null ? null : item.getId();
        return id != null && !id.isBlank() ? id : type.getId();
    }

    @Nullable
    static ItemStack held(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        InventoryComponent.Hotbar hotbar = store.getComponent(ref, InventoryComponent.Hotbar.getComponentType());
        return hotbar == null ? null : hotbar.getActiveItem();
    }

    /** Where the entity's feet are, or null when it carries no transform. */
    @Nullable
    static Vector3d positionOf(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        TransformComponent transform = store.getComponent(ref, TransformComponent.getComponentType());
        return transform == null ? null : transform.getPosition();
    }

    @Nonnull
    private static int[] facingOf(@Nonnull Moment moment) {
        Vector3d at = positionOf(moment.store(), moment.ref());
        if (at == null) {
            return new int[] {0, -1};
        }
        return ShapeWalks.facing(at.x, at.z, moment.pos().x + 0.5, moment.pos().z + 0.5);
    }

    private static int feetY(@Nonnull Moment moment) {
        Vector3d at = positionOf(moment.store(), moment.ref());
        return at == null ? moment.pos().y : (int) Math.floor(at.y + 0.01);
    }

    static double evaluate(@Nullable FactorFormula formula, @Nonnull FactorContext context) {
        if (formula == null) {
            return 0.0;
        }
        try {
            double value = formula.evaluate(FACTORS, context);
            return Double.isFinite(value) ? value : 0.0;
        } catch (Throwable t) {
            return 0.0;
        }
    }

    static boolean passes(@Nullable GateSpec live, @Nonnull FactorContext context) {
        return live == null || StoreGates.passes(live, GateQuery.builder().context(context).local(FACTORS).build());
    }

    /** A per-call memo of whether the player meets each drop shape, so a long walk asks each one once. */
    static final class PlayerMemo {

        private final Map<String, Boolean> answers = new HashMap<>(4);

        boolean holds(@Nonnull GatherShapeAsset shape, @Nonnull Moment moment) {
            return answers.computeIfAbsent(shape.getId(), id -> playerHolds(shape, moment, false));
        }
    }
}
