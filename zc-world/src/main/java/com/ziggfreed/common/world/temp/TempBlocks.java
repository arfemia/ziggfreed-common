package com.ziggfreed.common.world.temp;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;
import org.joml.Vector3ic;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.BlockMaterial;
import com.hypixel.hytale.protocol.BlockRotation;
import com.hypixel.hytale.math.shape.Box;
import com.hypixel.hytale.protocol.GameMode;
import com.hypixel.hytale.server.core.asset.type.blockhitbox.BlockBoundingBoxes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockFace;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockGathering;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockSupportsRequiredForType;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RequiredBlockFaceSupport;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.Rotation;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.SupportDropType;
import com.hypixel.hytale.server.core.blocktype.component.BlockPhysics;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.inventory.InventoryComponent;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.modules.interaction.BlockPlaceUtils;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.ChunkStore;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.world.BlockOps;
import com.ziggfreed.common.world.BlockAsk;
import com.ziggfreed.common.world.BuildPermission;
import com.ziggfreed.common.world.ChunkSections;
import com.ziggfreed.common.world.PlaceProbe;
import com.ziggfreed.common.world.SectionBlockCursor;
import com.ziggfreed.common.world.placed.PlacedBlockLedger;
import com.ziggfreed.common.world.record.BlockRecordSection;

/**
 * Temporary blocks: a block put down for a player for a few seconds (a wall of cover, a step), through the engine's
 * own place path, that crumbles on its own and never hands an item back.
 *
 * <p><b>Asked like a player's own placement.</b> {@link #place} puts the block down with {@code BlockPlaceUtils
 * .placeBlock} as the player (no item in hand, nothing consumed), so the native place event fires first and a claim
 * mod or a world rule that cancels it refuses the block; before that it asks the family's one check's world half
 * ({@link BlockAsk#world}: {@link BuildPermission}, the world's building rule, which the Forgotten Temple's config
 * forbids, and the environment's for a non-creative placer), and an instance world refuses unless the caller allows it;
 * {@link #canPlace} asks the one check's claim half too ({@link BlockAsk#claimRefuses}). It goes only into air, or over a natural soft plant (a grass tuft, a flower) that it clears with no drop
 * (the game's own replace would drop the plant's soft item; here it can never be farmed): every cell its box covers
 * must hold one of those, and a cell holding anything else is skipped, so a temporary block never breaks or drops
 * anything else that was there. It goes only where the game's support physics would keep it standing
 * ({@link #supported}), so a block that needs a whole block under it or beside it is never put where it would pop off
 * and drop its item; and once down it is marked as decoration, as the game marks a deco block, so the physics never
 * breaks it later either (the ground dug out from under it, a wall under it crumbling first).
 *
 * <p><b>It gives nothing back.</b> The cell is marked in the placed-block ledger as a placement (so breaking it pays
 * no gathering credit) and as spared (so the thrift step's break hands no item back, the same mark a spared Thrift
 * placement carries). The engine's empty-hand placement is never recorded by the ledger's own recorder, which is why
 * this class writes the two marks itself.
 *
 * <p><b>It crumbles even across a restart.</b> Each block's record ({@link TempBlock}) rides its chunk section and is
 * saved with it; {@link TempBlockSystem} visits only the sections holding one and crumbles each block whose time is up
 * (wall-clock time, so a restart does not keep a wall standing). A crumble removes the block with no drop through the
 * engine's own setBlock, which plays its break particles for a block turned to air ({@code BlockOperations
 * .spawnBlockParticles}).
 *
 * <p><b>It never takes a block that is not its own.</b> A record names a block that is ours only while the cell still
 * holds that block AND the block's spared mark, which a break of it clears; the moment the cell is seen without it, the
 * record is forgotten and the cell is left alone. Two readers see it: {@link TempBlockPlaceSystem} on any placement into
 * the cell (a block can only be placed there once ours is gone, so a player's own block never inherits the record),
 * and every pass of the sweep (a break by physics, an explosion or another mod, which fires no placement). A record
 * that comes back with its chunk after a restart or an unload is read the same way before anything is removed.
 *
 * <p><b>One path.</b> Callers put a temporary block down through {@link TempStand#raise} (a wall, a bench of a set, a
 * banner replacing the one before; {@link TempBlockSets#stand} is its one-block form), which asks this class's support
 * rule, probe marker and place in one place and keeps a set's all-or-none rule ({@link StandSet}); never a loop of
 * {@link #place} calls of a caller's own.
 *
 * <p><b>World-thread only, outside any system's tick</b> (the place event and the block writes): a caller inside an
 * interaction or a system defers onto {@code world.execute}.
 *
 * <p><b>The path table.</b> What happens to the BLOCK, its RECORD (the section's {@link TempBlock}), its MARKS (the
 * ledger's spared mark, the physics deco mark) and any ITEM, per event, and what makes it so (engine paths are under
 * {@code HytaleServer/}, CoreServer or builtin). No row ends with an item nobody paid for.
 * <ul>
 * <li><b>placed</b> ({@link #placeCore}): the engine's own place path as the placer with nothing in hand
 * ({@code BlockPlaceUtils.placeBlock}, event first at BlockPlaceUtils.java:120-130, nothing consumed), then the deco mark
 * ({@link #decorate}; the game's own mark for a deco block is BlockPlaceUtils.java:509-512), the spared and placed marks,
 * the record. Item: none.
 * <li><b>expired</b> ({@link TempBlockSystem} every 0.25 s, {@link #visit}): setBlock to air with no drop; the game
 * clears the deco mark on that write (BlockOperations.java:114-121); the spared mark and the record go. A bench's
 * inventory and a page open on it: the engine's removal hook closes the windows and drops what is inside, a bench's
 * upgrade items too (BenchSystems.java:106-124; the item container's own removal). Those are the player's own items
 * handed back, never the block.
 * <li><b>used</b> (a craft, a burn, a fuel; a page open): the state write makes the cell another block id of the SAME
 * item (BlockOperations.java:349-357; the states are contained assets of the bench's item, so {@code getItem()} answers
 * it, ContainedAssetCodec.java:119, AssetExtraInfo.java:140-147) and resets the physics value (BlockOperations.java:114-121);
 * the record still matches by item ({@link #ownedType}, {@link #sameBlock}) and {@link TempBlockDecoSystem} puts the deco
 * mark back every tick, after the processing benches and before the physics (its dependencies; BlockPhysicsSystems.java:93-94
 * skips a deco cell). Block, record and spared mark stand; item: none.
 * <li><b>dug out from under</b> (a player breaks the ground, BlockHarvestUtils.java:591 ticks its neighbours): the physics
 * skips the deco cell, so the temporary block stands (floating) until its time; nothing drops.
 * <li><b>a temporary wall under it expires</b>: the crumble writes with no neighbour update, and the deco mark spares the
 * block anyway. Nothing drops.
 * <li><b>broken by hand</b>, the owner or another player: {@code ThriftDropSystem} refuses the break at the damage event
 * because the cell holds its spared mark and breaks it again bare (ThriftDropSystem.java:94-128); the deco mark also nulls
 * a default drop (BlockHarvestUtils.java:1254-1260). The record is forgotten by the next sweep (the block is gone). The
 * bench's contents drop (they were put there by players). Item: none.
 * <li><b>blast, no breaker</b>: {@code ThriftDropSystem.Blast} refuses the blow and breaks it bare (ThriftDropSystem.java:155-198).
 * <li><b>carried</b> ({@code CarryBlockInteraction}): only the goblin pot and barrel are carryable in the shared assets
 * (no temporary block is). <b>A mob</b> that breaks blocks (an NPC's {@code DestroyBlock} step) breaks through
 * {@code performBlockBreak} with a drop quantity of 0 (DestroyBlockInteraction.java:68, BlockHarvestUtils.java:452-456,
 * :748): no item, and the record is forgotten by the next sweep. <b>Fire</b> (a fluid that burns wood and furniture
 * blocks) sets the block to air with no drop (FireFluidTicker.java:299-306): no item, the record likewise. Other fluids
 * share the cell without replacing a block.
 * <li><b>the owner logs out or dies</b>: a block a {@link TempBlockSets} key holds (a rally banner) crumbles at once
 * ({@code TempBlockSets.onDisconnect}, {@code Died}); <b>changes world</b>: it stands until its time; a bench or wall
 * stands until its time, which runs in wall-clock time wherever its chunk is.
 * <li><b>restart, chunk unload and reload</b>: the record rides the section and the physics deco value is saved with it
 * (BlockPhysics.java CODEC); a section that loads is swept, and what is due crumbles as above.
 * <li><b>pack reload</b>: block ids are the assets'; a record whose block no longer exists is forgotten ({@link
 * #recordedType} null) and the engine removes the unknown block on its own terms.
 * <li><b>re-stood in the same cell</b> ({@link TempBlockSets#stand}): {@link #canPlace} asks the new block whole with the
 * old block's cell reading as air, WITHOUT probing that cell (a probe is marked, {@link PlaceProbe}, and nothing writes on
 * it), then the old block crumbles and the new one goes down; the old banner is never lost, never orphaned.
 * <li><b>a second cast while the first set stands</b>: its set blocks find the first set's cells held (NOT_AIR) and the
 * whole second set is refused with "No room here."; the first set is untouched.
 * <li><b>a claim cancels one block of a set</b> (the place event at BlockPlaceUtils.java:126-130): the set is refused
 * whole through the cast's {@code StandSet}: what stands is crumbled with no drop and the rest never goes down.
 * <li><b>a probe</b> ({@link PlaceProbe#refused}): an empty-handed place event, marked, that the thrift step, the placed-block
 * recorder, the objective producer, the build rules, the gather shapes, the growth marks and {@link TempBlockPlaceSystem}
 * all ignore (they return on {@link PlaceProbe#active}); a world rule that refuses placement still answers it, and a claim
 * mod hears an ordinary place event.
 * </ul>
 */
public final class TempBlocks {

    /** The type a record names, or null. */
    @Nullable
    static BlockType recordedType(@Nonnull TempBlock record) {
        String block = record.getBlock();
        int index = block == null ? Integer.MIN_VALUE : BlockType.getAssetMap().getIndex(block);
        return index == Integer.MIN_VALUE ? null : BlockType.getAssetMap().getAsset(index);
    }

    /** Are these two types one block in two states (the same item)? */
    static boolean sameBlock(@Nonnull BlockType a, @Nonnull BlockType b) {
        return a == b || PlacedBlockLedger.sparedIdentity(a).equals(PlacedBlockLedger.sparedIdentity(b));
    }

    /** The category the game files its plants under (an item's {@code Categories}). */
    private static final String PLANT_CATEGORY = "Blocks.Plants";

    /** The id the record component registers under; also its key in a saved chunk. */
    public static final String REGISTRY_ID = "ZigTempBlock";

    /** Why a cell got no temporary block, or that it did. */
    public enum Outcome {
        /** The block is down, and will crumble. */
        PLACED,
        /** A cell of the block's box holds something besides air or a natural soft plant: only those take a temporary block. */
        NOT_AIR,
        /** The world or its environment there does not allow building ({@link BuildPermission}). */
        NOT_ALLOWED,
        /** An instance world, and the caller did not allow one. */
        INSTANCE,
        /** The native place event was cancelled (a claim, a rule) or the engine refused the placement. */
        REFUSED,
        /** The cell's chunk section is not in memory. */
        UNLOADED,
        /** Something could not be read (no world, an unknown block, no placer). */
        FAILED,
        /** A swap: the cell already holds this swap's block from an earlier one, whose time was topped up. */
        EXTENDED,
        /** A swap: the cell holds nothing the swap takes (no fluid it names, no full block of a family it names). */
        NOT_MATCHED,
        /** A creature or a player stands in the cell, which never takes a block. */
        OCCUPIED,
        /**
         * The game's support physics would not keep the block standing there ({@link #supported}: a bench on a tuft of
         * grass, a banner beside a flower), so it would pop off and drop its item: never put down.
         */
        UNSUPPORTED
    }

    @Nullable
    private static volatile BlockRecordSection.Handle<TempBlock> handle;

    private TempBlocks() {
    }

    /**
     * Register the record component on the chunk-store registry. Call once at plugin setup, BEFORE any world loads
     * (the library's own bootstrap does). Never throws.
     */
    public static void register(@Nonnull ComponentRegistryProxy<ChunkStore> registry) {
        handle = BlockRecordSection.register(registry, REGISTRY_ID, TempBlock.CODEC);
    }

    /** The record handle, for the swaps that share this store ({@link BlockSwaps}); null before registration. */
    @Nullable
    static BlockRecordSection.Handle<TempBlock> handle() {
        return handle;
    }

    /**
     * Trade what the cell holds (a fluid, or a full block of a family, as {@code swap} names them) for the swap's
     * block, or for air, for {@code lifeMs}, then put it back as it was, dropping nothing: see {@link BlockSwaps}. One
     * cell; {@link BlockSwaps#around} reaches every cell of a swap's shape around a point.
     */
    @Nonnull
    public static Outcome swap(@Nullable World world, @Nonnull Ref<EntityStore> placer,
            @Nonnull ComponentAccessor<EntityStore> entities, int x, int y, int z, @Nonnull BlockSwap swap,
            long lifeMs, boolean allowInInstance) {
        return BlockSwaps.swap(world, placer, entities, x, y, z, swap, lifeMs, allowInInstance);
    }

    /** The record component's type, for the crumble sweep's query; null when registration failed. */
    @Nullable
    static ComponentType<ChunkStore, BlockRecordSection<TempBlock>> componentType() {
        BlockRecordSection.Handle<TempBlock> h = handle;
        return h != null ? h.componentType() : null;
    }

    /** Is {@code world} an instance (a dungeon, an event run)? False for no world. {@link BlockAsk#isInstance}. */
    public static boolean isInstance(@Nullable World world) {
        return BlockAsk.isInstance(world);
    }

    /** A refusal of the one check ({@link BlockAsk}) as this class's outcome. */
    @Nonnull
    static Outcome outcomeOf(@Nonnull BlockAsk.Refusal refusal) {
        return switch (refusal) {
            case NONE -> Outcome.PLACED;
            case INSTANCE -> Outcome.INSTANCE;
            case WORLD -> Outcome.NOT_ALLOWED;
            case CLAIM -> Outcome.REFUSED;
        };
    }

    /**
     * Put a temporary {@code blockTypeKey} block at the cell for {@code placer}, crumbling {@code lifeMs} from now. See
     * the class javadoc for what is asked first. {@code entities} is the placer's entity store accessor (the live
     * store, outside a system's tick).
     */
    @Nonnull
    public static Outcome place(@Nullable World world, @Nonnull Ref<EntityStore> placer,
            @Nonnull ComponentAccessor<EntityStore> entities, int x, int y, int z, @Nonnull String blockTypeKey,
            long lifeMs, boolean allowInInstance) {
        return place(world, placer, entities, x, y, z, blockTypeKey, RotationTuple.NONE_INDEX, lifeMs, allowInInstance);
    }

    /**
     * {@link #place(World, Ref, ComponentAccessor, int, int, int, String, long, boolean)} with the block turned to
     * {@code rotationIndex} (a {@link #turnsFor} turn): the support read, the cells it covers, the plants it clears, the
     * place event and the engine's own placement all read this one turn.
     */
    @Nonnull
    public static Outcome place(@Nullable World world, @Nonnull Ref<EntityStore> placer,
            @Nonnull ComponentAccessor<EntityStore> entities, int x, int y, int z, @Nonnull String blockTypeKey,
            int rotationIndex, long lifeMs, boolean allowInInstance) {
        return placeCore(world, placer, entities, x, y, z, blockTypeKey, rotationIndex, lifeMs, allowInInstance, false);
    }

    /**
     * {@link #place(World, Ref, ComponentAccessor, int, int, int, String, int, long, boolean)} for a caller that
     * already asked {@link #canPlace} for this very block (so its plant cells' permission and claim probes are not asked
     * twice).
     */
    @Nonnull
    static Outcome placeAsked(@Nullable World world, @Nonnull Ref<EntityStore> placer,
            @Nonnull ComponentAccessor<EntityStore> entities, int x, int y, int z, @Nonnull String blockTypeKey,
            int rotationIndex, long lifeMs, boolean allowInInstance) {
        return placeCore(world, placer, entities, x, y, z, blockTypeKey, rotationIndex, lifeMs, allowInInstance, true);
    }

    @Nonnull
    private static Outcome placeCore(@Nullable World world, @Nonnull Ref<EntityStore> placer,
            @Nonnull ComponentAccessor<EntityStore> entities, int x, int y, int z, @Nonnull String blockTypeKey,
            int rotationIndex, long lifeMs, boolean allowInInstance, boolean asked) {
        BlockRecordSection.Handle<TempBlock> h = handle;
        if (world == null || h == null || !h.isRegistered() || !placer.isValid()) {
            return Outcome.FAILED;
        }
        List<int[]> cleared = null;
        boolean landed = false;
        UUID placerId = null;
        try {
            if (!allowInInstance && isInstance(world)) {
                return Outcome.INSTANCE;
            }
            int typeIndex = BlockType.getAssetMap().getIndex(blockTypeKey);
            BlockType type = typeIndex == Integer.MIN_VALUE ? null : BlockType.getAssetMap().getAsset(typeIndex);
            if (type == null) {
                return Outcome.FAILED;
            }
            ChunkStore chunks = world.getChunkStore();
            Ref<ChunkStore> section = ChunkSections.at(chunks, x, y, z);
            if (section == null || !section.isValid()) {
                return Outcome.UNLOADED;
            }
            SectionBlockCursor cursor = SectionBlockCursor.of(world);
            Outcome fits = look(world, cursor, type, rotationIndex, x, y, z, null);
            if (fits != Outcome.PLACED) {
                return fits;
            }
            // The one check's world half (BlockAsk): the engine's own place event fires below, as the claim question.
            BlockAsk.Refusal refusal = BlockAsk.world(world, gameModeOf(entities, placer), BlockAsk.Act.PLACE, type, x,
                    y, z, allowInInstance);
            if (refusal.refuses()) {
                return outcomeOf(refusal);
            }
            InventoryComponent.Hotbar hotbar = entities.getComponent(placer, InventoryComponent.Hotbar.getComponentType());
            ItemContainer container = hotbar != null ? hotbar.getInventory() : null;
            if (container == null) {
                return Outcome.FAILED;
            }
            Store<ChunkStore> chunkStore = chunks.getStore();
            cleared = clearPlants(world, placer, entities, chunks, cursor, type, rotationIndex, x, y, z, asked);
            if (cleared == null) {
                return Outcome.NOT_ALLOWED;
            }
            boolean placed = BlockPlaceUtils.placeBlock(placer, null, blockTypeKey, container, new Vector3i(0, 1, 0),
                    new Vector3i(x, y, z), blockRotation(rotationIndex), (byte) 0, false, section, chunkStore, entities, false,
                    false, false);
            if (!placed || SectionBlockCursor.of(world).blockId(x, y, z) != typeIndex) {
                // The engine's own placement still refuses what the asks above allowed: the tufts go back.
                restorePlants(chunks, cleared);
                return Outcome.REFUSED;
            }
            landed = true;
            decorate(chunks, type, x, y, z);
            placerId = uuidOf(entities, placer);
            UUID worldId = world.getWorldConfig().getUuid();
            PlacedBlockLedger ledger = PlacedBlockLedger.getInstance();
            if (placerId != null) {
                ledger.trackPlacement(placerId, worldId, x, y, z);
            }
            ledger.markSpared(worldId, x, y, z, type);
            TempBlock record = h.ensureAndGet(chunkStore, section, x, y, z);
            if (record == null) {
                // Down with no record, nothing would ever take it away: take it back bare at once.
                takeBackUnrecorded(world, placerId, x, y, z);
                return Outcome.FAILED;
            }
            record.set(blockTypeKey, System.currentTimeMillis() + Math.max(0L, lifeMs),
                    placerId != null ? placerId.toString() : null, x, y, z);
            h.markDirty(chunkStore, section);
            return Outcome.PLACED;
        } catch (Throwable t) {
            if (!landed) {
                // Nothing went down: the tufts cleared for it go back.
                restorePlants(world.getChunkStore(), cleared);
            } else {
                // It went down but its record was not written: no sweep would ever crumble it.
                takeBackUnrecorded(world, placerId, x, y, z);
            }
            SafeLog.warn("[temp] a temporary block at (" + x + ", " + y + ", " + z + ") could not be placed: "
                    + t.getMessage());
            return Outcome.FAILED;
        }
    }

    /**
     * A temporary block that went down but holds no record (its record could not be written): set back to air with no
     * drop, its spared mark cleared and its placement consumed as a crumble's are, so it never stands for good. Never
     * throws.
     */
    private static void takeBackUnrecorded(@Nonnull World world, @Nullable UUID placerId, int x, int y, int z) {
        try {
            BlockOps.setBlock(world.getChunkStore(), x, y, z, BlockType.EMPTY_KEY);
            UUID worldId = world.getWorldConfig().getUuid();
            PlacedBlockLedger ledger = PlacedBlockLedger.getInstance();
            ledger.clearSpared(worldId, x, y, z);
            ledger.consumePlacement(placerId != null ? placerId : new UUID(0L, 0L), worldId, x, y, z);
        } catch (Throwable t) {
            SafeLog.warn("[temp] a temporary block at (" + x + ", " + y + ", " + z + ") went down without its record and "
                    + "could not be taken back: " + t.getMessage());
        }
    }

    /**
     * Would the game's support physics keep {@code type} standing with its origin at the cell, unturned, as
     * {@link #place} puts it down? A type with no native {@code Support}, or one that drops nothing when it goes
     * ({@code SupportDropType.DESTROY}), always; any other only where, for every cell its box covers that the game tests
     * (a cell none of whose support faces reaches outside the box is not tested), one of the six faces its support
     * names is met (with {@code BlockSupportsRequiredFor} {@code All}, the default, every tested cell; with {@code Any},
     * one). A face is met only by a plain requirement (a {@code FaceType} of {@code Full}, case-sensitive as the game
     * reads it, that names no block set, block, fluid, tag, filler, self face type or self match, and is required)
     * facing a whole block ({@code BlockType.isFullySupportive}: no plant, flower, slab or model), so the reading never
     * says yes where the game would pop the block off and drop its item, and may say no where the game is kinder (a
     * partial face, an edge). This decides where a temporary block may stand, never whether it can be knocked loose
     * (it is marked as decoration once down, see {@link #place}). Pure over the cursor's reads ({@link SupportRead}).
     */
    public static boolean supported(@Nonnull SectionBlockCursor cursor, @Nonnull BlockType type, int x, int y, int z) {
        return supported(cursor, type, RotationTuple.NONE_INDEX, x, y, z, null);
    }

    /**
     * {@link #supported(SectionBlockCursor, BlockType, int, int, int)} for the block turned to {@code rotationIndex}
     * (the rotated support map {@code getSupport(rotation)} and the rotated box, the same pair the game reads), a cell
     * {@code ignore} (a block about to be taken away) reading as air.
     */
    public static boolean supported(@Nonnull SectionBlockCursor cursor, @Nonnull BlockType type, int rotationIndex,
            int x, int y, int z, @Nullable int[] ignore) {
        if (!needsSupport(type)) {
            return true;
        }
        Map<BlockFace, RequiredBlockFaceSupport[]> needs = type.getSupport(rotationIndex);
        if (needs == null || needs.isEmpty()) {
            return true;
        }
        List<SupportRead.Face> faces = new ArrayList<>();
        for (Map.Entry<BlockFace, RequiredBlockFaceSupport[]> need : needs.entrySet()) {
            RequiredBlockFaceSupport[] rules = need.getValue();
            if (rules == null || rules.length == 0) {
                continue;
            }
            Vector3ic d = need.getKey().getDirection();
            faces.add(new SupportRead.Face(d.x(), d.y(), d.z(), plainFull(rules)));
        }
        boolean all = type.getBlockSupportsRequiredFor() != BlockSupportsRequiredForType.Any;
        return SupportRead.standing(boxOf(type, rotationIndex), all, faces, (dx, dy, dz) -> {
            if (isCell(ignore, x + dx, y + dy, z + dz)) {
                return false;
            }
            int neighbour = cursor.blockId(x + dx, y + dy, z + dz);
            BlockType beside = neighbour == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(neighbour);
            return beside != null && beside.isFullySupportive();
        });
    }

    private static boolean isCell(@Nullable int[] cell, int x, int y, int z) {
        return cell != null && cell[0] == x && cell[1] == y && cell[2] == z;
    }

    /** Does the game's physics ever test this type (a native {@code Support} whose loss drops an item)? */
    static boolean needsSupport(@Nonnull BlockType type) {
        return type.hasSupport() && type.getSupportDropType() != SupportDropType.DESTROY;
    }

    /**
     * Does the block named need the game's support (a bench, a flag, a banner: a block that would pop off and drop its
     * item where nothing holds it)? Such a block is a block of a SET: when it cannot go down the whole set is refused
     * and told, never left partly down. False for an unknown block.
     */
    public static boolean needsSupport(@Nonnull String blockTypeKey) {
        int index = BlockType.getAssetMap().getIndex(blockTypeKey);
        BlockType type = index == Integer.MIN_VALUE ? null : BlockType.getAssetMap().getAsset(index);
        return type != null && needsSupport(type);
    }

    /** The cells the type's hitbox covers, relative to its origin, turned to {@code rotationIndex}. */
    @Nonnull
    private static SupportRead.Box boxOf(@Nonnull BlockType type, int rotationIndex) {
        BlockBoundingBoxes boxes = BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        if (boxes == null || !boxes.protrudesUnitBox()) {
            return SupportRead.Box.UNIT;
        }
        Box box = boxes.get(rotationIndex).getBoundingBox();
        int minX = (int) Math.floor(box.min.x);
        int minY = (int) Math.floor(box.min.y);
        int minZ = (int) Math.floor(box.min.z);
        return new SupportRead.Box(minX, minY, minZ, Math.max(minX + 1, (int) Math.ceil(box.max.x)),
                Math.max(minY + 1, (int) Math.ceil(box.max.y)), Math.max(minZ + 1, (int) Math.ceil(box.max.z)));
    }

    /**
     * Every cell the block would cover with its origin at the cell, turned to {@code rotationIndex}, as world cells
     * (one cell for a block inside its own unit cell). Empty for an unknown block.
     */
    @Nonnull
    public static List<int[]> cellsOf(@Nonnull String blockTypeKey, int rotationIndex, int x, int y, int z) {
        int index = BlockType.getAssetMap().getIndex(blockTypeKey);
        BlockType type = index == Integer.MIN_VALUE ? null : BlockType.getAssetMap().getAsset(index);
        List<int[]> out = new ArrayList<>();
        if (type != null) {
            for (int[] cell : boxOf(type, rotationIndex).cells()) {
                out.add(new int[] {x + cell[0], y + cell[1], z + cell[2]});
            }
        }
        return out;
    }

    /**
     * The turns (rotation indexes, a quarter-turn about the vertical at a time) the block can be put down in with a
     * different footprint, the one whose box reaches furthest toward the flat direction {@code (dx, dz)} first; just the
     * unturned one for a block inside its own cell. A set of blocks lays itself out from these, so no block's box
     * overlaps a sibling's from any facing.
     */
    @Nonnull
    public static int[] turnsFor(@Nonnull String blockTypeKey, double dx, double dz) {
        int index = BlockType.getAssetMap().getIndex(blockTypeKey);
        BlockType type = index == Integer.MIN_VALUE ? null : BlockType.getAssetMap().getAsset(index);
        BlockBoundingBoxes boxes = type == null ? null : BlockBoundingBoxes.getAssetMap().getAsset(type.getHitboxTypeIndex());
        if (boxes == null || !boxes.protrudesUnitBox()) {
            return new int[] {RotationTuple.NONE_INDEX};
        }
        List<double[]> turns = new ArrayList<>();
        java.util.Set<String> seen = new java.util.HashSet<>();
        for (Rotation yaw : Rotation.NORMAL) {
            int turn = RotationTuple.index(yaw, Rotation.None, Rotation.None);
            Box box = boxes.get(turn).getBoundingBox();
            String shape = Math.floor(box.min.x) + "," + Math.floor(box.min.z) + "," + Math.ceil(box.max.x) + ","
                    + Math.ceil(box.max.z);
            if (seen.add(shape)) {
                double ox = (box.min.x + box.max.x) / 2.0 - 0.5;
                double oz = (box.min.z + box.max.z) / 2.0 - 0.5;
                turns.add(new double[] {turn, ox * dx + oz * dz});
            }
        }
        turns.sort((a, b) -> Double.compare(b[1], a[1]));
        int[] out = new int[turns.size()];
        for (int i = 0; i < out.length; i++) {
            out[i] = (int) turns.get(i)[0];
        }
        return out;
    }

    /** The place-path rotation of a rotation index: the same turn, as the protocol names its three angles. */
    @Nonnull
    private static BlockRotation blockRotation(int rotationIndex) {
        RotationTuple turn = RotationTuple.get(rotationIndex);
        return new BlockRotation(turn.yaw().toPacket(), turn.pitch().toPacket(), turn.roll().toPacket());
    }

    /**
     * Is every rule of one face a plain required {@code Full} face, met by any whole block beside it? The game also asks
     * a rule's {@code SelfFaceType} and {@code MatchSelf} (BlockPhysicsUtil.doesSupportMatch), which this reading never
     * meets: a rule writing either is not plain.
     */
    private static boolean plainFull(@Nonnull RequiredBlockFaceSupport[] rules) {
        boolean required = false;
        for (RequiredBlockFaceSupport rule : rules) {
            if (rule == null || rule.getSupport() == RequiredBlockFaceSupport.Match.IGNORED) {
                continue;
            }
            if (rule.getSupport() != RequiredBlockFaceSupport.Match.REQUIRED
                    || !"Full".equals(rule.getFaceType()) || rule.getBlockSetId() != null
                    || rule.getBlockTypeId() != null || rule.getFluidId() != null || rule.getTagId() != null
                    || rule.getFiller() != null || rule.getSelfFaceType() != null
                    || rule.getMatchSelf() != RequiredBlockFaceSupport.Match.IGNORED) {
                return false;
            }
            required = true;
        }
        return required;
    }

    /**
     * Is {@code type} a soft plant a temporary block may take the cell of: a block with no collision ({@code Material}
     * Empty) that the game breaks with its soft gathering when a player's own block is placed over it (a grass tuft, a
     * flower, a fern), and that is no crop, bench, container or other block carrying state. The temporary block takes
     * the cell with no drop (the game's own replace would drop the plant's soft item), so clearing it could never be
     * farmed for one. A gather shape's {@code Regrow} moves such a plant down onto a column's new top by the same
     * reading.
     */
    public static boolean softPlant(@Nonnull BlockType type) {
        if (type.getMaterial() != BlockMaterial.Empty) {
            return false;
        }
        BlockGathering gathering = type.getGathering();
        if (gathering == null || gathering.getSoft() == null || type.getFarming() != null || type.getState() != null
                || type.getBench() != null) {
            return false;
        }
        // Only what the game files under its plants (a food, a potion, a lever or a pot of loot carries soft gathering
        // too, and is no plant).
        Item item = type.getItem();
        String[] categories = item == null ? null : item.getCategories();
        if (categories == null) {
            return false;
        }
        for (String category : categories) {
            if (PLANT_CATEGORY.equals(category)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Is the cell open for a temporary block to take, as far as its block type says: air or a soft plant (a grass tuft,
     * a flower), never a block of any other kind. A caster finding the ground under a point steps down through these
     * ({@link #softPlant}) and counts anything else as ground; whether a block can stand on it is {@link #preview}'s
     * question. A cell it cannot read reads open, like air.
     */
    public static boolean passable(@Nonnull SectionBlockCursor cursor, int x, int y, int z) {
        int id = cursor.blockId(x, y, z);
        if (id == BlockType.EMPTY_ID) {
            return true;
        }
        BlockType held = BlockType.getAssetMap().getAsset(id);
        return held == null || softPlant(held);
    }

    /**
     * Would the cell take a temporary block: air, or a soft plant no player put there (a block a player placed is
     * theirs, never cleared)? A cell {@code ignore} (a block about to be taken away) reads as air.
     */
    private static boolean takesCell(@Nonnull World world, @Nonnull SectionBlockCursor cursor, int x, int y, int z,
            @Nullable int[] ignore) {
        if (isCell(ignore, x, y, z)) {
            return true;
        }
        int id = cursor.blockId(x, y, z);
        if (id == BlockType.EMPTY_ID) {
            return true;
        }
        BlockType held = BlockType.getAssetMap().getAsset(id);
        return held != null && softPlant(held)
                && !PlacedBlockLedger.getInstance().wasPlaced(world.getWorldConfig().getUuid(), x, y, z);
    }

    /**
     * Would {@link #place} put {@code blockTypeKey} down at the cell, unturned, as far as the world alone says (the cell
     * and every other cell of its box hold air or a soft plant; its support is met)? See
     * {@link #preview(World, String, int, int, int, int)}.
     */
    @Nonnull
    public static Outcome preview(@Nullable World world, @Nonnull String blockTypeKey, int x, int y, int z) {
        return preview(world, blockTypeKey, RotationTuple.NONE_INDEX, x, y, z);
    }

    /**
     * {@link #preview(World, String, int, int, int)} for the block turned to {@code rotationIndex}: {@link
     * Outcome#PLACED} when it would stand, {@link Outcome#NOT_AIR}, {@link Outcome#UNSUPPORTED}, {@link
     * Outcome#UNLOADED} or {@link Outcome#FAILED} when not. Asks nothing of the placer (permission, a creature in the
     * cell): a caster checks its cells with this before it spends anything, and {@link #place} asks the rest. Reads
     * only; world thread.
     */
    @Nonnull
    public static Outcome preview(@Nullable World world, @Nonnull String blockTypeKey, int rotationIndex, int x, int y,
            int z) {
        return preview(world, blockTypeKey, rotationIndex, x, y, z, null);
    }

    /**
     * {@link #preview(World, String, int, int, int, int)} with the cell {@code ignore} (a block of the placer's own
     * about to be taken away) read as air, as {@link #canPlace} reads it. Reads only; world thread.
     */
    @Nonnull
    public static Outcome preview(@Nullable World world, @Nonnull String blockTypeKey, int rotationIndex, int x, int y,
            int z, @Nullable int[] ignore) {
        if (world == null) {
            return Outcome.FAILED;
        }
        try {
            int typeIndex = BlockType.getAssetMap().getIndex(blockTypeKey);
            BlockType type = typeIndex == Integer.MIN_VALUE ? null : BlockType.getAssetMap().getAsset(typeIndex);
            if (type == null) {
                return Outcome.FAILED;
            }
            Ref<ChunkStore> section = ChunkSections.at(world.getChunkStore(), x, y, z);
            if (section == null || !section.isValid()) {
                return Outcome.UNLOADED;
            }
            return look(world, SectionBlockCursor.of(world), type, rotationIndex, x, y, z, ignore);
        } catch (Throwable t) {
            SafeLog.fine("[temp] a temporary block could not be previewed: " + t.getMessage());
            return Outcome.FAILED;
        }
    }

    /**
     * Everything that decides whether the block can go down at the cell before anything is changed: the instance and
     * permission asks {@link #place} makes, then the cells and the support ({@link #preview}), then the place event for
     * the cell asked as a probe (a claim mod's refusal). A cell {@code ignore}, a block of the placer's own about to be
     * taken away, reads as air. {@link Outcome#PLACED} when the block would go down; a caller that takes something away
     * before it places (a standing block replaced by the next) asks this first, so a refusal never costs it the old one.
     * World thread, outside any system's tick.
     */
    @Nonnull
    public static Outcome canPlace(@Nullable World world, @Nonnull Ref<EntityStore> placer,
            @Nonnull ComponentAccessor<EntityStore> entities, @Nonnull String blockTypeKey, int rotationIndex, int x,
            int y, int z, boolean allowInInstance, @Nullable int[] ignore) {
        if (world == null || !placer.isValid()) {
            return Outcome.FAILED;
        }
        try {
            if (!allowInInstance && isInstance(world)) {
                return Outcome.INSTANCE;
            }
            Outcome fits = preview(world, blockTypeKey, rotationIndex, x, y, z, ignore);
            if (fits != Outcome.PLACED) {
                return fits;
            }
            int typeIndex = BlockType.getAssetMap().getIndex(blockTypeKey);
            BlockType type = typeIndex == Integer.MIN_VALUE ? null : BlockType.getAssetMap().getAsset(typeIndex);
            BlockAsk.Refusal refusal = BlockAsk.world(world, gameModeOf(entities, placer), BlockAsk.Act.PLACE, type, x,
                    y, z, allowInInstance);
            if (refusal.refuses()) {
                return outcomeOf(refusal);
            }
            if (type != null && plantCells(world, placer, entities, SectionBlockCursor.of(world), type, rotationIndex, x, y,
                    z, ignore, true) == null) {
                return Outcome.NOT_ALLOWED;
            }
            // The standing block's own cell (the one told to ignore) passed this question when it went down: asking
            // again is never needed, and the probe is marked ({@link PlaceProbe}) so no listener writes on it.
            if (!isCell(ignore, x, y, z)
                    && BlockAsk.claimRefuses(entities, placer, x, y, z, RotationTuple.get(rotationIndex))) {
                return Outcome.REFUSED;
            }
            return Outcome.PLACED;
        } catch (Throwable t) {
            SafeLog.fine("[temp] a temporary block could not be asked about: " + t.getMessage());
            return Outcome.FAILED;
        }
    }

    @Nonnull
    private static Outcome look(@Nonnull World world, @Nonnull SectionBlockCursor cursor, @Nonnull BlockType type,
            int rotationIndex, int x, int y, int z, @Nullable int[] ignore) {
        for (int[] cell : boxOf(type, rotationIndex).cells()) {
            if (!takesCell(world, cursor, x + cell[0], y + cell[1], z + cell[2], ignore)) {
                return Outcome.NOT_AIR;
            }
        }
        return supported(cursor, type, rotationIndex, x, y, z, ignore) ? Outcome.PLACED : Outcome.UNSUPPORTED;
    }

    /**
     * The cells of the box holding a plant to clear (x, y, z and the plant's block id), each asked when {@code ask}
     * ({@code BreakPermission}, and a probe of the place event for the cell, at the turn the block goes down in); null
     * when any of them refuses, so nothing is cleared. A cell {@code ignore} reads as air.
     */
    @Nullable
    private static List<int[]> plantCells(@Nonnull World world, @Nonnull Ref<EntityStore> placer,
            @Nonnull ComponentAccessor<EntityStore> entities, @Nonnull SectionBlockCursor cursor,
            @Nonnull BlockType type, int rotationIndex, int x, int y, int z, @Nullable int[] ignore, boolean ask) {
        List<int[]> plants = new ArrayList<>();
        GameMode mode = gameModeOf(entities, placer);
        for (int[] cell : boxOf(type, rotationIndex).cells()) {
            int cx = x + cell[0];
            int cy = y + cell[1];
            int cz = z + cell[2];
            int id = cursor.blockId(cx, cy, cz);
            if (id == BlockType.EMPTY_ID || isCell(ignore, cx, cy, cz)) {
                continue;
            }
            BlockType plant = BlockType.getAssetMap().getAsset(id);
            if (plant == null) {
                return null;
            }
            if (ask && (BlockAsk.world(world, mode, BlockAsk.Act.BREAK, plant, cx, cy, cz, true).refuses()
                    || BlockAsk.claimRefuses(entities, placer, cx, cy, cz, RotationTuple.get(rotationIndex)))) {
                return null;
            }
            plants.add(new int[] {cx, cy, cz, id});
        }
        return plants;
    }

    /**
     * Clear the soft plants in every cell of the box, with no drop ({@link #takesCell} already held them natural). A
     * plant is taken only where the placer may break it and a probe of the place event for its cell is not cancelled (a
     * claim mod's), asked for every plant cell (unless {@code asked}: the caller asked already) before the first is
     * cleared. Null (nothing cleared) when any cell refuses; else what was cleared, so a placement that then fails can put
     * the plants back ({@link #restorePlants}).
     */
    @Nullable
    private static List<int[]> clearPlants(@Nonnull World world, @Nonnull Ref<EntityStore> placer,
            @Nonnull ComponentAccessor<EntityStore> entities, @Nonnull ChunkStore chunks,
            @Nonnull SectionBlockCursor cursor, @Nonnull BlockType type, int rotationIndex, int x, int y, int z,
            boolean asked) {
        List<int[]> plants = plantCells(world, placer, entities, cursor, type, rotationIndex, x, y, z, null, !asked);
        if (plants == null) {
            return null;
        }
        for (int[] plant : plants) {
            BlockOps.setBlock(chunks, plant[0], plant[1], plant[2], BlockType.EMPTY_KEY);
        }
        return plants;
    }

    /**
     * Put cleared plants back, as they stood (their block, with no drop): the placement that cleared them failed after
     * the clear (the engine's own placement refused, a late cancel), so the tufts are not left gone with nothing placed.
     * A plant's own random turn is not kept.
     */
    private static void restorePlants(@Nonnull ChunkStore chunks, @Nullable List<int[]> plants) {
        if (plants == null) {
            return;
        }
        for (int[] plant : plants) {
            BlockType was = BlockType.getAssetMap().getAsset(plant[3]);
            if (was != null && was.getId() != null) {
                BlockOps.setBlock(chunks, plant[0], plant[1], plant[2], was.getId());
            }
        }
    }

    /**
     * Mark the block at the cell as decoration, as the game does for a block it places as deco (BlockPlaceUtils,
     * BlockPhysics.markDeco): the game's physics skips a deco cell, so nothing breaks the block and drops its item once
     * it stands (the ground dug out from under it, a wall under it crumbling first). The origin cell only (the physics
     * never tests a filler cell). Only a type the physics would test ({@link #needsSupport}). The game clears the mark
     * whenever the cell is set again (a bench's page closing sets its state), so {@link TempBlockDecoSystem} puts it
     * back every tick before the physics runs; a crumble clears it with the block.
     */
    private static void decorate(@Nonnull ChunkStore chunks, @Nonnull BlockType type, int x, int y, int z) {
        if (!needsSupport(type)) {
            return;
        }
        Ref<ChunkStore> ref = ChunkSections.at(chunks, x, y, z);
        if (ref != null && ref.isValid()) {
            BlockPhysics.markDeco(chunks.getStore(), ref, x, y, z);
        }
    }

    /** Mark the block a swap put at the cell as decoration, as {@link #place} does. World thread. */
    static void decorateAfterSwap(@Nonnull World world, @Nonnull BlockType type, int x, int y, int z) {
        decorate(world.getChunkStore(), type, x, y, z);
    }

    /**
     * Make the block a player has just placed at the cell through the engine's own place path (from their bag, say)
     * crumble {@code lifeMs} from now, as a temporary block does: marked spared, so its break hands nothing back, and
     * recorded on its section, so the sweep crumbles it even across a restart. The ledger already holds the placement
     * (the placed-block recorder wrote it). Nothing happens on an empty or unloaded cell. True when the block is now
     * temporary. World-thread only, outside any system's tick.
     */
    public static boolean adopt(@Nullable World world, @Nullable UUID placer, int x, int y, int z, long lifeMs) {
        BlockRecordSection.Handle<TempBlock> h = handle;
        if (world == null || h == null || !h.isRegistered()) {
            return false;
        }
        try {
            ChunkStore chunks = world.getChunkStore();
            Ref<ChunkStore> section = ChunkSections.at(chunks, x, y, z);
            if (section == null || !section.isValid()) {
                return false;
            }
            int typeIndex = SectionBlockCursor.of(world).blockId(x, y, z);
            BlockType type = typeIndex == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(typeIndex);
            if (type == null) {
                return false;
            }
            Store<ChunkStore> chunkStore = chunks.getStore();
            PlacedBlockLedger.getInstance().markSpared(world.getWorldConfig().getUuid(), x, y, z, type);
            TempBlock record = h.ensureAndGet(chunkStore, section, x, y, z);
            if (record == null) {
                return false;
            }
            record.set(type.getId(), System.currentTimeMillis() + Math.max(0L, lifeMs),
                    placer != null ? placer.toString() : null, x, y, z);
            h.markDirty(chunkStore, section);
            return true;
        } catch (Throwable t) {
            SafeLog.warn("[temp] a placed block at (" + x + ", " + y + ", " + z + ") could not be set to crumble: "
                    + t.getMessage());
            return false;
        }
    }

    /** Is there a temporary block recorded at this cell? False for an unloaded section. */
    public static boolean isTemporary(@Nullable World world, int x, int y, int z) {
        BlockRecordSection.Handle<TempBlock> h = handle;
        if (world == null || h == null) {
            return false;
        }
        try {
            ChunkStore chunks = world.getChunkStore();
            Ref<ChunkStore> section = ChunkSections.at(chunks, x, y, z);
            return section != null && h.get(chunks.getStore(), section, x, y, z) != null;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Crumble the temporary block at this cell now: removed with no drop (the engine's break particles play) while it
     * is still ours (see the class javadoc), then its record and its ledger marks go. A record whose block is no longer
     * ours is forgotten and the cell left alone; a removal that fails keeps the record, so the next sweep tries again.
     * True when a block was removed. World-thread only, outside any system's tick.
     */
    public static boolean crumble(@Nullable World world, int x, int y, int z) {
        return visit(world, x, y, z, Long.MAX_VALUE);
    }

    /**
     * The sweep's read of one recorded cell at {@code nowMs}: a record whose block is no longer ours is forgotten, and
     * one that is due crumbles. True when a block was removed. World-thread only, outside any system's tick.
     */
    static boolean sweep(@Nonnull World world, int x, int y, int z, long nowMs) {
        return visit(world, x, y, z, nowMs);
    }

    /**
     * A placement is about to go into this cell: a record there whose block is no longer ours is forgotten now, before
     * the new block lands, so a block a player puts in the cell never inherits it. Never removes a block.
     */
    static void onPlacementInto(@Nullable World world, int x, int y, int z) {
        BlockRecordSection.Handle<TempBlock> h = handle;
        if (world == null || h == null) {
            return;
        }
        try {
            ChunkStore chunks = world.getChunkStore();
            Ref<ChunkStore> section = ChunkSections.at(chunks, x, y, z);
            if (section == null || !section.isValid()) {
                return;
            }
            Store<ChunkStore> chunkStore = chunks.getStore();
            TempBlock record = h.get(chunkStore, section, x, y, z);
            // A swap's record stays: the sweep reads its cell when due and leaves a block anyone put there since.
            if (record != null && !record.isSwap() && ownedType(world, record, x, y, z) == null) {
                h.remove(chunkStore, section, x, y, z);
            }
        } catch (Throwable t) {
            SafeLog.fine("[temp] a placement into a temporary block's cell could not be read: " + t.getMessage());
        }
    }

    /**
     * Read the record at the cell: forget it when its block is no longer ours, crumble it when due at {@code nowMs}
     * ({@link Long#MAX_VALUE} for now, whatever its time).
     */
    private static boolean visit(@Nullable World world, int x, int y, int z, long nowMs) {
        BlockRecordSection.Handle<TempBlock> h = handle;
        if (world == null || h == null) {
            return false;
        }
        try {
            ChunkStore chunks = world.getChunkStore();
            Ref<ChunkStore> section = ChunkSections.at(chunks, x, y, z);
            if (section == null || !section.isValid()) {
                return false;
            }
            Store<ChunkStore> chunkStore = chunks.getStore();
            TempBlock record = h.get(chunkStore, section, x, y, z);
            if (record == null) {
                return false;
            }
            if (record.isSwap()) {
                return BlockSwaps.visit(world, h, chunkStore, section, record, x, y, z, nowMs);
            }
            BlockType owned = ownedType(world, record, x, y, z);
            if (owned == null) {
                h.remove(chunkStore, section, x, y, z);
                return false;
            }
            if (nowMs != Long.MAX_VALUE && !record.dueAt(nowMs)) {
                return false;
            }
            boolean removed = BlockOps.setBlock(chunks, x, y, z, BlockType.EMPTY_KEY);
            if (!removed && SectionBlockCursor.of(world).blockId(x, y, z) != BlockType.EMPTY_ID) {
                SafeLog.fine("[temp] a temporary block at (" + x + ", " + y + ", " + z
                        + ") did not crumble; the next sweep tries again");
                return false;
            }
            h.remove(chunkStore, section, x, y, z);
            UUID worldId = world.getWorldConfig().getUuid();
            PlacedBlockLedger ledger = PlacedBlockLedger.getInstance();
            ledger.clearSpared(worldId, x, y, z);
            String placer = record.getPlacer();
            ledger.consumePlacement(placer != null ? UUID.fromString(placer) : new UUID(0L, 0L), worldId, x, y, z);
            return removed;
        } catch (Throwable t) {
            SafeLog.warn("[temp] a temporary block at (" + x + ", " + y + ", " + z + ") could not crumble: "
                    + t.getMessage());
            return false;
        }
    }

    /**
     * The type the cell now holds while it is the recorded block with its spared mark (the block is still ours), else
     * null: a break clears the mark, so a block of the same kind put in the cell since never reads as ours. A bench's
     * own state change (a craft done, a furnace burning) puts a different block id of the same item in the cell, so the
     * block is matched by its item ({@link PlacedBlockLedger#sparedIdentity}), never by its id.
     */
    @Nullable
    private static BlockType ownedType(@Nonnull World world, @Nonnull TempBlock record, int x, int y, int z) {
        BlockType recorded = recordedType(record);
        int id = SectionBlockCursor.of(world).blockId(x, y, z);
        BlockType type = recorded == null || id == BlockType.EMPTY_ID ? null : BlockType.getAssetMap().getAsset(id);
        if (type == null || !sameBlock(recorded, type)) {
            return null;
        }
        UUID worldId = world.getWorldConfig().getUuid();
        return PlacedBlockLedger.getInstance().isSpared(worldId, x, y, z, type) ? type : null;
    }

    @Nullable
    private static GameMode gameModeOf(@Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Ref<EntityStore> ref) {
        try {
            Player player = entities.getComponent(ref, Player.getComponentType());
            return player != null ? player.getGameMode() : null;
        } catch (Throwable t) {
            return null;
        }
    }

    @Nullable
    private static UUID uuidOf(@Nonnull ComponentAccessor<EntityStore> entities, @Nonnull Ref<EntityStore> ref) {
        try {
            UUIDComponent id = entities.getComponent(ref, UUIDComponent.getComponentType());
            return id != null ? id.getUuid() : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
