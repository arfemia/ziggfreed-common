package com.ziggfreed.common.world.temp;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.RotationTuple;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * The one way a temporary block goes down for a player, whatever it is: a wall of cover, a bench of a set, a rally
 * banner. Every caller (a wall step, a banner that replaces the one before, a row of benches) asks and places through
 * this class, so the support rule ({@link TempBlocks#preview}: only where the game's physics keeps the block standing),
 * the probe marker ({@link TempBlocks#canPlace}'s marked place event, so a claim is asked and no listener writes on it)
 * and the all-or-none rule of a set ({@link StandSet}) are read in one place and never twice.
 *
 * <p>A <b>plain</b> placing (no {@code StandSet}: a wall of cobble, a banner) leaves a cell the world refuses open and
 * places the rest. A <b>set</b> (a {@code StandSet} given: a block needing the game's support, laid beside siblings) is
 * all or none: {@link #layout} turns each block so no two overlap and says what the set lacks before anything is
 * spent, and {@link #raise} reports a refusal for the caller to turn into {@link StandSet#refuse}. A plain wall is not a
 * set.
 *
 * <p>World thread, outside any system's tick, as {@link TempBlocks#place}.
 */
public final class TempStand {

    /** Is a creature or a player in this cell? A caller supplies its own reading (which reach it counts as in). */
    @FunctionalInterface
    public interface CellTest {
        boolean holds(int x, int y, int z);
    }

    /**
     * What a {@link #raise} did. {@code outcome} is the last cell's answer ({@link TempBlocks.Outcome#PLACED} when it
     * stands, {@link TempBlocks.Outcome#OCCUPIED} for a cell a creature held), so a single-cell caller reads it as
     * {@link TempBlocks#place}'s own.
     */
    public record Result(int placed, boolean cannotStand, boolean noRoom, boolean blocked,
            @Nonnull TempBlocks.Outcome outcome) {
    }

    /** How a set's blocks lie: the turn each goes down in, and what the set lacks, if anything. */
    public record Layout(@Nonnull int[] turns, boolean noGround, boolean noRoom) {
    }

    private TempStand() {
    }

    /**
     * Lay out the blocks of a set: each cell's block takes the first turn ({@link TempBlocks#turnsFor}, the one
     * reaching toward ({@code towardX}, {@code towardZ}) first) that stands and whose footprint overlaps no sibling's
     * ({@code set}), and lays claim to that footprint, so a two-cell bench never lands in the next bench's cell from any
     * facing. Reads only, the world's cells and the creatures; nothing is changed.
     */
    @Nonnull
    public static Layout layout(@Nonnull World world, @Nonnull StandSet set, @Nonnull String blockKey,
            @Nonnull List<int[]> cells, double towardX, double towardZ, @Nonnull CellTest occupied) {
        int[] turns = new int[cells.size()];
        boolean noGround = false;
        boolean noRoom = false;
        int[] candidates = TempBlocks.turnsFor(blockKey, towardX, towardZ);
        for (int i = 0; i < cells.size(); i++) {
            int[] cell = cells.get(i);
            int stands = -1;
            int fallback = -1;
            TempBlocks.Outcome fallbackOutcome = TempBlocks.Outcome.NOT_AIR;
            for (int turn : candidates) {
                if (set.overlaps(TempBlocks.cellsOf(blockKey, turn, cell[0], cell[1], cell[2]))) {
                    continue;
                }
                TempBlocks.Outcome outcome = TempBlocks.preview(world, blockKey, turn, cell[0], cell[1], cell[2]);
                if (outcome == TempBlocks.Outcome.PLACED) {
                    stands = turn;
                    break;
                }
                if (fallback < 0) {
                    fallback = turn;
                    fallbackOutcome = outcome;
                }
            }
            int chosen = stands >= 0 ? stands : fallback >= 0 ? fallback : candidates[0];
            turns[i] = chosen;
            if (stands < 0) {
                noGround = noGround || fallbackOutcome == TempBlocks.Outcome.UNSUPPORTED;
                noRoom = noRoom || fallback < 0 || fallbackOutcome == TempBlocks.Outcome.NOT_AIR;
            }
            noRoom = noRoom || occupied.holds(cell[0], cell[1], cell[2]);
            set.reserve(TempBlocks.cellsOf(blockKey, chosen, cell[0], cell[1], cell[2]));
        }
        return new Layout(turns, noGround, noRoom);
    }

    /**
     * Put the block down at each cell for {@code placer}, cell {@code i} turned to {@code turns[i]}
     * ({@link RotationTuple#NONE_INDEX} for none), crumbling {@code lifeMs} from now. With {@code set} the placing is a
     * set: a creature in a cell leaves it no room, and a block that lands after the set was refused goes back at once;
     * without, a creature or a refusing world leaves that cell open. {@code replacing} (a banner standing another in the
     * same key) asks the block whole first with the cell {@code ignore} reading as air, then runs, then places, so a
     * refusal never costs the holder the block that stands; it is run once, before the first block goes down.
     */
    @Nonnull
    public static Result raise(@Nullable World world, @Nonnull Ref<EntityStore> placer,
            @Nonnull ComponentAccessor<EntityStore> entities, @Nonnull List<int[]> cells, @Nonnull int[] turns,
            @Nonnull String blockKey, long lifeMs, boolean allowInstance, @Nullable StandSet set,
            @Nonnull CellTest occupied, @Nullable int[] ignore, @Nullable Runnable replacing) {
        boolean isSet = set != null;
        int placed = 0;
        boolean cannotStand = false;
        boolean noRoom = false;
        boolean blocked = false;
        boolean replaced = replacing == null;
        TempBlocks.Outcome last = TempBlocks.Outcome.FAILED;
        for (int i = 0; i < cells.size(); i++) {
            int[] cell = cells.get(i);
            int turn = i < turns.length ? turns[i] : RotationTuple.NONE_INDEX;
            if (occupied.holds(cell[0], cell[1], cell[2])) {
                // A creature in a cell of a wall leaves it open; in a cell of a SET block it leaves the set no room.
                noRoom = noRoom || isSet;
                last = TempBlocks.Outcome.OCCUPIED;
                continue;
            }
            TempBlocks.Outcome outcome;
            if (!replaced) {
                outcome = TempBlocks.canPlace(world, placer, entities, blockKey, turn, cell[0], cell[1], cell[2],
                        allowInstance, ignore);
                if (outcome == TempBlocks.Outcome.PLACED) {
                    replacing.run();
                    replaced = true;
                    outcome = TempBlocks.placeAsked(world, placer, entities, cell[0], cell[1], cell[2], blockKey, turn,
                            lifeMs, allowInstance);
                }
            } else {
                outcome = TempBlocks.place(world, placer, entities, cell[0], cell[1], cell[2], blockKey, turn, lifeMs,
                        allowInstance);
            }
            last = outcome;
            cannotStand = cannotStand || outcome == TempBlocks.Outcome.UNSUPPORTED;
            noRoom = noRoom || (isSet && outcome != TempBlocks.Outcome.PLACED
                    && outcome != TempBlocks.Outcome.UNSUPPORTED && outcome != TempBlocks.Outcome.NOT_ALLOWED
                    && outcome != TempBlocks.Outcome.REFUSED && outcome != TempBlocks.Outcome.INSTANCE);
            blocked = blocked || outcome == TempBlocks.Outcome.NOT_ALLOWED || outcome == TempBlocks.Outcome.REFUSED
                    || outcome == TempBlocks.Outcome.INSTANCE;
            if (outcome == TempBlocks.Outcome.PLACED) {
                placed++;
                StandSet.Placed late = isSet && world != null ? set.placed(world, cell[0], cell[1], cell[2]) : null;
                if (late != null) {
                    // The set was refused while this block went down: it goes back at once.
                    TempBlocks.crumble(world, cell[0], cell[1], cell[2]);
                    placed--;
                }
            }
        }
        return new Result(placed, cannotStand, noRoom, blocked, last);
    }
}
