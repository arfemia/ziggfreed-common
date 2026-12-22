package com.ziggfreed.common.stats.sources;

import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.stats.StatHolds;
import com.ziggfreed.common.util.Internal;

/**
 * One stat of one player, as {@link StatSheet} read it. A plain value: nothing here is live. Only the sheet makes one,
 * and its components may grow.
 *
 * <p><b>What a page prints.</b> {@code counts} is the one number that says what applies: what the game uses where it
 * reads this stat. {@code total} and {@code sharedWith} are its parts: what the player has of the stat itself, which the
 * {@code contributions} add up to, and what each other stat puts beside it. {@code counts} parts from their sum where a
 * cap or a floor holds it, a switch keeps it off, a conditional stat waits, or one is paid once for each foe near.
 *
 * @param statId        the stat's id, as its file spells it
 * @param base          what the stat's own file starts everyone at (its {@code Max})
 * @param total         the game's own total: the stat's maximum on the player's stat map, and on a damage type's bonus or
 *                      resistance the game's own share beside it (worn armour's resistance, an effect's damage), which it
 *                      sums on the hit and never on the stat
 * @param counts        what applies now: the stat with everything in {@code sharedWith}, floored and capped as one sum,
 *                      and the game's own share
 * @param capped        whether more of the stat adds nothing now: something gives it or stands beside it, and it has
 *                      filled its room, alone or together. The game's own share beside a damage bonus stands outside the
 *                      ceiling, so it never fills it; beside a resistance it takes its room first
 * @param held          what else than a cap parts {@code counts} from what the player has
 * @param ceiling       the most of the stat and {@code sharedWith} together that counts, as the reader that enforces it
 *                      says, or null when nothing caps them
 * @param ownCeiling    the most of the stat alone, where its own file bounds it beside {@code ceiling} (a conditional
 *                      stat's {@code Max}), else null
 * @param sharedWith    the other stats every reading adds to this one before one cap, with what each reads, those the
 *                      player has: the every-type bonus beside one type's, {@code GatherSpeed} beside
 *                      {@code GatherSpeed_Rock}. Empty where the stat does not count here
 * @param contributions everything that gives it or would, those counting first, the largest first; those
 *                      {@link StatContribution#inTotal} fold with {@code base} to {@code total}
 */
@Internal
public record StatLine(@Nonnull String statId, double base, double total, double counts, boolean capped,
        @Nonnull Held held, @Nullable Double ceiling, @Nullable Double ownCeiling,
        @Nonnull List<StatHolds.Share> sharedWith, @Nonnull List<StatContribution> contributions) {

    /** What else than a cap parts {@code counts} from what the player has. */
    public enum Held {
        /** Nothing the sheet can name: where the two differ, a page says no reason. */
        PLAIN,
        /** The sum is under the least its reader takes, so {@code counts} is that least. */
        FLOORED,
        /** The stat is paid once for each foe near, and more than one is. */
        EACH_FOE,
        /** Its reader is switched off where the player stands (this world, this game mode). */
        OFF_HERE
    }

    public StatLine {
        Objects.requireNonNull(statId, "statId");
        Objects.requireNonNull(held, "held");
        sharedWith = List.copyOf(sharedWith);
        contributions = List.copyOf(contributions);
    }

    /** Does anything give the player this stat, or would it under its conditions or in another world? */
    public boolean given() {
        return !contributions.isEmpty();
    }
}
