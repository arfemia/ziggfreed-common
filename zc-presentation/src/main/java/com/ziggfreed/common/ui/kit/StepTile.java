package com.ziggfreed.common.ui.kit;

import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.util.Internal;

/**
 * One thing to pick on a grid of things that each have steps ({@code Pages/ZigStepTile.ui}, {@link StepTilePainter}): a
 * skill at its trainer, its lessons the steps. Its id (what a click carries), its picture, its name, its line under the
 * name, a number in gold at the end ({@code level}, null hides it: the skill's level), its steps in order as strip
 * cells ({@link StripCell}s, no tooltips since the tile is one button; at most {@link TrackTile#STRIP_CELLS}, so a
 * reader with more draws the ones that matter and says how many it left out in {@code span}, null hiding it), its one
 * state line and that line's tone (what is ready, else what comes next), whether something on it waits for the player
 * ({@code waits}: the kit's gold edge), whether it is the one being read ({@code selected}: the selected tile's look),
 * and the whole tile's tooltip (null for none).
 */
@Internal
public record StepTile(@Nonnull String id, @Nonnull Picture picture, @Nonnull Message name, @Nullable Message sub,
        @Nullable Message level, @Nonnull List<StripCell> steps, @Nullable Message span, @Nullable Message state,
        @Nonnull Tone stateTone, boolean waits, boolean selected, @Nullable Message tooltip) {

    public StepTile {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(name, "name");
        picture = picture == null ? Picture.NONE : picture;
        steps = steps == null ? List.of()
                : List.copyOf(steps.subList(0, Math.min(TrackTile.STRIP_CELLS, steps.size())));
        stateTone = stateTone == null ? Tone.NEUTRAL : stateTone;
    }
}
