package com.ziggfreed.common.ui.kit;

import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.util.Internal;

/**
 * A talent read whole, as {@link MedallionPainter} draws it ({@code @ZigMedallion}, the tree page's panel head and the
 * Choose screen's): its picture on its frame (an item quality id, as a {@link BoardNode}'s), its name, the copper line
 * under it ({@code tag}, the branch and row; null hides it), its rank line (null reads "Rank n of m", or "Top rank"),
 * how often it is taken and may be (up to {@link MedallionPainter#PIPS} ranks show as diamonds), where it stands
 * ({@link NodeState}), its place in the player's plan (null for none), whether it was just taken ({@code shine}: the
 * reward sheen plays once on this paint), and its face's side ({@link MedallionPainter#FACE} or
 * {@link MedallionPainter#FACE_SMALL}).
 */
@Internal
public record MedallionView(@Nonnull Picture picture, @Nullable String frame, @Nonnull Message name,
        @Nullable Message tag, @Nullable Message rank, int taken, int ranks, @Nonnull NodeState state,
        @Nullable Message plan, boolean shine, int face) {

    public MedallionView {
        picture = picture == null ? Picture.NONE : picture;
        frame = frame == null || frame.isBlank() ? BoardNode.DEFAULT_FRAME : frame.trim();
        Objects.requireNonNull(name, "name");
        taken = Math.max(0, taken);
        ranks = Math.max(1, ranks);
        state = state == null ? NodeState.LOCKED : state;
        face = face == MedallionPainter.FACE_SMALL ? MedallionPainter.FACE_SMALL : MedallionPainter.FACE;
    }

    /** A medallion at the full face, not planned, not just taken. */
    @Nonnull
    public static MedallionView of(@Nonnull Picture picture, @Nullable String frame, @Nonnull Message name,
            @Nullable Message tag, int taken, int ranks, @Nonnull NodeState state) {
        return new MedallionView(picture, frame, name, tag, null, taken, ranks, state, null, false,
                MedallionPainter.FACE);
    }

    /** This medallion at {@code side} ({@link MedallionPainter#FACE} or {@link MedallionPainter#FACE_SMALL}). */
    @Nonnull
    public MedallionView withFace(int side) {
        return new MedallionView(picture, frame, name, tag, rank, taken, ranks, state, plan, shine, side);
    }

    /** This medallion at {@code place} in the player's plan (null takes it out). */
    @Nonnull
    public MedallionView withPlan(@Nullable Message place) {
        return new MedallionView(picture, frame, name, tag, rank, taken, ranks, state, place, shine, face);
    }

    /** This medallion playing the reward sheen once (just taken), or not. */
    @Nonnull
    public MedallionView withShine(boolean justTaken) {
        return new MedallionView(picture, frame, name, tag, rank, taken, ranks, state, plan, justTaken, face);
    }

    /** Taken as often as it may be (never, for a talent with no limit, {@link BoardNode#UNLIMITED}). */
    public boolean top() {
        return ranks != BoardNode.UNLIMITED && taken >= ranks;
    }
}
