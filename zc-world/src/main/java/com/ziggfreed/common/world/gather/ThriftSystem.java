package com.ziggfreed.common.world.gather;

import java.util.Set;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.dependency.Dependency;
import com.hypixel.hytale.component.dependency.Order;
import com.hypixel.hytale.component.dependency.SystemDependency;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.SupportDropType;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.event.events.ecs.PlaceBlockEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.world.PlaceProbe;
import com.ziggfreed.common.stats.CeilingTags;
import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.stats.condition.BoundGrants;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.BlockRuleSystems;
import com.ziggfreed.common.world.SectionBlockCursor;
import com.ziggfreed.common.world.building.BagPlacements;
import com.ziggfreed.common.world.placed.PlacedBlockLedger;

/**
 * The thrift step: with {@code BuildThrift} in a hundred, plus each {@code BuildThrift_<Family>} whose block family
 * holds the block, {@code BuildThrift_Shaped} on a shaped placement of either half, {@code BuildThrift_Straight} on
 * one continuing a straight run and {@code BuildThrift_Flow} on one in the flow after a run
 * ({@link RecentPlacements.Shape}), each with the placer's grants of it scoped to this placement
 * ({@link ZigOnBlockCondition}, a {@link BlockAct}), held at the cap
 * {@code BuildThrift}'s file names in its {@code ZigCeiling} tag ({@link CeilingTags}), a block a player places is
 * not used up: the engine's own place event is told not
 * to take it ({@code PlaceBlockEvent.setConsumeItem}). Only a block the {@value #ELIGIBLE_FAMILY} family holds is
 * ever spared, the cheap building blocks, and never one that can pop off or fall ({@link #canLoseSupport}: the block's
 * own native support rule, sand, a torch, a lantern on a floor), though one the game keeps standing once a player
 * places it (a log, gravel) may be. A block this step spared is marked spared in the placed-block ledger once it
 * has landed, so breaking it hands nothing back ({@link ThriftDropSystem}, and a gather shape's own breaks): placing
 * and breaking again never makes an item from nothing. Only this step's own spares are marked; any other placement
 * that keeps its item (creative, a mod's own) drops as the engine has it, and clears a mark a block left behind. A
 * refused placement hands a taken item back, so a spared one the engine then refuses is simply kept.
 *
 * <p>Every player placement is also remembered for the shaped and recent-placement rules, whether or not any thrift
 * applies. Ordered after {@link BlockRuleSystems.RefusedPlacement}, so a refused placement arrives cancelled.
 */
@Internal
public final class ThriftSystem extends EntityEventSystem<EntityStore, PlaceBlockEvent> {

    /** The base thrift stat; its file names the cap. */
    public static final String THRIFT_STAT = "BuildThrift";

    /** A family's thrift stat is this prefix and the family's id. */
    public static final String FAMILY_PREFIX = "BuildThrift_";

    /** Thrift on a shaped placement, either half. */
    public static final String SHAPED_STAT = "BuildThrift_Shaped";

    /** Thrift on a placement continuing a straight run of three, the run alone. */
    public static final String STRAIGHT_STAT = "BuildThrift_Straight";

    /** Thrift on a placement in the flow after a straight run, the flow alone. */
    public static final String FLOW_STAT = "BuildThrift_Flow";

    /** The family that holds every block thrift may spare. */
    public static final String ELIGIBLE_FAMILY = "Thrift";

    /** The cap when {@link #THRIFT_STAT}'s file names none: the number the library ships in its tag. */
    public static final double FALLBACK_CEILING = 75.0;

    private static final Set<Dependency<EntityStore>> DEPENDENCIES =
            Set.of(new SystemDependency<>(Order.AFTER, BlockRuleSystems.RefusedPlacement.class));

    public ThriftSystem() {
        super(PlaceBlockEvent.class);
    }

    /**
     * How the thrift stats are held, for a page ({@link StatHolds}): every {@value #FAMILY_PREFIX} stat beside
     * {@value #THRIFT_STAT}, under its one cap, for a player whose blocks are used up.
     */
    @Nonnull
    static StatHolds.Reader hold() {
        return StatHolds.family(THRIFT_STAT,
                statId -> statId.regionMatches(true, 0, FAMILY_PREFIX, 0, FAMILY_PREFIX.length()),
                GatherReads::usesUp, 0.0, stats -> CeilingTags.ceilingOf(THRIFT_STAT, FALLBACK_CEILING));
    }

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return Player.getComponentType();
    }

    @Nonnull
    @Override
    public Set<Dependency<EntityStore>> getDependencies() {
        return DEPENDENCIES;
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> archetypeChunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull PlaceBlockEvent event) {
        if (PlaceProbe.active()) {
            // A probe asks a claim mod a question and places nothing: no mark, no count, no payment.
            return;
        }
        try {
            if (event.isCancelled()) {
                return;
            }
            Ref<EntityStore> ref = archetypeChunk.getReferenceTo(index);
            PlayerRef player = store.getComponent(ref, PlayerRef.getComponentType());
            Vector3i pos = event.getTargetBlock();
            if (player == null || pos == null) {
                return;
            }
            RecentPlacements.Shape shape = RecentPlacements.placement(player.getUuid(), player.getWorldUuid(), pos.x,
                    pos.y, pos.z, System.currentTimeMillis());
            boolean spare = spares(store, ref, event, shape);
            if (spare) {
                event.setConsumeItem(false);
            }
            noteSpared(store, player.getWorldUuid(), pos.x, pos.y, pos.z, spare);
        } catch (Throwable t) {
            SafeLog.fine("[gather] a placement's thrift could not be read: " + t.getMessage());
        }
    }

    /**
     * Does thrift spare this placement's item: one the engine would take, of the family, a block that can never pop
     * off or fall ({@link #canLoseSupport}), on the placer's roll?
     */
    private static boolean spares(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlaceBlockEvent event, @Nonnull RecentPlacements.Shape shape) {
        if (!event.isConsumeItem() || !GatherReads.usesUp(store, ref)) {
            return false;
        }
        ItemStack item = event.getItemInHand();
        String blockId = item == null || item.isEmpty() ? null : item.getItemId();
        if (blockId == null || !BlockFamilyConfig.getInstance().holds(ELIGIBLE_FAMILY, blockId)) {
            return false;
        }
        String blockKey = item.getBlockKey();
        BlockType placed = blockKey == null ? null : BlockType.getAssetMap().getAsset(blockKey);
        if (placed == null || canLoseSupport(placed, overridesPlacement(store, ref))) {
            return false;
        }
        // The act a grant scoped to a placement reads (ZigOnBlock): built only for a player holding one.
        BlockAct act = BoundGrants.hasActTerms(ref) ? BlockAct.placing(blockId, shape) : null;
        double percent = sum(store, ref, GatherReads.stats(store, ref), blockId, shape.shaped(), shape.straight(),
                shape.flowing(), act);
        // A block a building rule lays from the bag may carry its own scale (a mirrored block's doubled or spent
        // thrift), still held at the cap.
        BagPlacements.Context laid = BagPlacements.current();
        if (laid != null && laid.thriftScale() != 1.0) {
            percent = Math.max(0.0, Math.min(CeilingTags.ceilingOf(THRIFT_STAT, FALLBACK_CEILING),
                    percent * laid.thriftScale()));
        }
        return GatherReads.roll(percent);
    }

    /**
     * Can a block of {@code type}, set down by a player, pop off or fall later (R894)? The block's own native support
     * rule says so: it needs support ({@code BlockType.hasSupport}) and losing it breaks the block with its drop
     * ({@code SupportDropType.BREAK}) or makes a falling block that lands as an ordinary one ({@code FALL}), with no
     * event either way, so a spared one could come back as an item made from nothing (sand on a spared block of dirt,
     * the dirt broken; a torch off its wall). A block destroyed outright ({@code DESTROY}) drops nothing, and one the
     * game marks as decoration when a player places it ({@code BlockType.canBePlacedAsDeco}: a log, gravel) is left out
     * of the game's physics, so it never falls once placed, unless the placer overrides the placement rules
     * ({@code overrides}), when the game keeps it in. Pure over its arguments.
     */
    static boolean canLoseSupport(@Nonnull BlockType type, boolean overrides) {
        if (!type.hasSupport()) {
            return false;
        }
        SupportDropType drop = type.getSupportDropType();
        if (drop != SupportDropType.BREAK && drop != SupportDropType.FALL) {
            return false;
        }
        return overrides || !type.canBePlacedAsDeco();
    }

    /**
     * Whether the placer overrides the game's placement rules, so nothing they place is marked as decoration; a
     * placer that cannot be read is treated as overriding, so thrift refuses rather than mints.
     */
    private static boolean overridesPlacement(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        try {
            Player player = store.getComponent(ref, Player.getComponentType());
            return player != null && player.isOverrideBlockPlacementRestrictions();
        } catch (Throwable t) {
            return true;
        }
    }

    /**
     * Keep the ledger's spared mark at the cell true to this placement: for a spare, set once the block has landed,
     * naming the block that landed (a world task, since the engine places after its event; a refused placement leaves
     * the cell as it was and marks nothing); for any other placement, cleared at once, so a mark a block taken by
     * physics left behind never costs the next block placed there its drop.
     */
    private static void noteSpared(@Nonnull Store<EntityStore> store, @Nullable UUID worldId, int x, int y, int z,
            boolean spare) {
        World world = store.getExternalData().getWorld();
        if (world == null || worldId == null) {
            return;
        }
        PlacedBlockLedger ledger = PlacedBlockLedger.getInstance();
        if (!spare) {
            ledger.clearSpared(worldId, x, y, z);
            return;
        }
        int before = SectionBlockCursor.of(world).blockId(x, y, z);
        world.execute(() -> {
            int now = SectionBlockCursor.of(world).blockId(x, y, z);
            BlockType landed = now == before || now == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(now);
            if (landed != null) {
                ledger.markSpared(worldId, x, y, z, landed);
            }
        });
    }

    /**
     * The chance in a hundred that placing {@code blockId} spares it, held at the cap, for a placement whose shaped
     * halves the caller does not tell apart: {@code BuildThrift_Shaped} when it is shaped, neither half's own stat.
     */
    public static double percentFor(@Nullable EntityStatMap stats, @Nonnull String blockId, boolean shaped) {
        return sum(null, null, stats, blockId, shaped, false, false, null);
    }

    /**
     * The chance in a hundred that placing {@code blockId} spares it, held at the cap: {@code BuildThrift_Shaped} on
     * either half of {@code shape}, {@code BuildThrift_Straight} on the straight run, {@code BuildThrift_Flow} in the
     * flow after one.
     */
    public static double percentFor(@Nullable EntityStatMap stats, @Nonnull String blockId,
            @Nonnull RecentPlacements.Shape shape) {
        return sum(null, null, stats, blockId, shape.shaped(), shape.straight(), shape.flowing(), null);
    }

    /**
     * The sum, held at the cap: each stat read with the placer's grants of it scoped to {@code act}
     * ({@link GatherReads#atAct}; none with no act, the public readings above, which name no placer).
     */
    private static double sum(@Nullable Store<EntityStore> store, @Nullable Ref<EntityStore> ref,
            @Nullable EntityStatMap stats, @Nonnull String blockId, boolean shaped, boolean straight, boolean flowing,
            @Nullable BlockAct act) {
        if (stats == null) {
            return 0.0;
        }
        double sum = read(store, ref, stats, THRIFT_STAT, act);
        BlockFamilyConfig families = BlockFamilyConfig.getInstance();
        for (String family : families.familiesOf(blockId)) {
            sum += read(store, ref, stats, FAMILY_PREFIX + families.displayId(family), act);
        }
        if (shaped) {
            sum += read(store, ref, stats, SHAPED_STAT, act);
        }
        if (straight) {
            sum += read(store, ref, stats, STRAIGHT_STAT, act);
        }
        if (flowing) {
            sum += read(store, ref, stats, FLOW_STAT, act);
        }
        return Math.max(0.0, Math.min(CeilingTags.ceilingOf(THRIFT_STAT, FALLBACK_CEILING), sum));
    }

    /** One stat at the placement: with its act-scoped grants when there is an act and a store to read them on. */
    private static double read(@Nullable Store<EntityStore> store, @Nullable Ref<EntityStore> ref,
            @Nonnull EntityStatMap stats, @Nonnull String statId, @Nullable BlockAct act) {
        return store == null || act == null ? GatherReads.max(stats, statId)
                : GatherReads.atAct(store, ref, stats, statId, act);
    }
}
