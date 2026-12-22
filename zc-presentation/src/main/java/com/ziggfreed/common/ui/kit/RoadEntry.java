package com.ziggfreed.common.ui.kit;

import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.util.Internal;

/**
 * One entry of a road ({@link RoadPainter}): a head over a run of rows ({@link Head}), a level's row ({@link Level}), or
 * a decade folded into one strip row ({@link Decade}). A reader builds these (a track's levels, a reputation's ranks);
 * the kit names no track.
 */
@Internal
public sealed interface RoadEntry permits RoadEntry.Head, RoadEntry.Level, RoadEntry.Decade {

    /** A head over the rows under it ("Coming up"). */
    record Head(@Nonnull Message text) implements RoadEntry {

        public Head {
            Objects.requireNonNull(text, "text");
        }
    }

    /**
     * One level's row: its id (what its action carries), its marker ({@link Marker}) and the accent a taken point's
     * check is tinted in (the branch it went to; null for none), the number in its column (null hides the column: a
     * road of ranks), the gold tag over its title ("You are here"; null for none), its title and meta line, what it
     * pays as small slots (up to {@link RoadPainter#MAX_PAYS}), its one action (a point to spend, a cache to collect;
     * null for none), whether the player stands on it ({@code here}: the warm row with its gold edge) and whether it is
     * still ahead ({@code faint}: its words in the faint ink).
     */
    record Level(@Nonnull String id, @Nonnull Marker marker, @Nullable String accent, @Nullable Message number,
            @Nullable Message tag, @Nonnull Message title, @Nullable Message meta, @Nonnull List<PaySlot> pays,
            @Nullable DetailAction action, boolean here, boolean faint) implements RoadEntry {

        public Level {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(title, "title");
            marker = marker == null ? Marker.AHEAD : marker;
            pays = pays == null ? List.of() : List.copyOf(pays);
        }

        /** A plain row: a marker, a number, a title and a meta line, nothing paid, no action. */
        @Nonnull
        public static Level of(@Nonnull String id, @Nonnull Marker marker, @Nullable Message number,
                @Nonnull Message title, @Nullable Message meta) {
            return new Level(id, marker, null, number, null, title, meta, List.of(), null, false, false);
        }
    }

    /**
     * A decade folded into one row (one button that unfolds it): its id (what a press carries), its span ("Levels 21 to
     * 30"), its strip of cells (16 each; no tooltips, inside a button), and its meta line.
     */
    record Decade(@Nonnull String id, @Nonnull Message span, @Nonnull List<StripCell> strip, @Nullable Message meta)
            implements RoadEntry {

        public Decade {
            Objects.requireNonNull(id, "id");
            Objects.requireNonNull(span, "span");
            strip = strip == null ? List.of() : List.copyOf(strip);
        }
    }

    /** A road row's marker on the road's line. */
    enum Marker {
        /** A level still ahead: the game's empty rune check. */
        AHEAD,
        /** A point waiting: the game's ready rune check. */
        WAITING,
        /** The level the player stands on: the ready rune check, larger. */
        HERE,
        /** A point taken: the game's gold check, tinted in the take's accent. */
        TAKEN,
        /** Talents opening, or a trainer's ability ready: the game's diamond in gold. */
        OPENS,
        /** Something opening further up the road: the diamond, unlit. */
        OPENS_AHEAD,
        /** A cache to collect, or collected: the game's chest. */
        CACHE,
        /** A cache still ahead: the game's dark chest. */
        CACHE_AHEAD
    }
}
