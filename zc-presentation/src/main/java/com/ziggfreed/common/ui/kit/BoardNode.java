package com.ziggfreed.common.ui.kit;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.util.Internal;

/**
 * One talent on a tree board, as {@link TreeBoardPainter} draws it ({@code @ZigTreeNode}): its id (what a press
 * carries), its picture, the pictures of a choice's faces (empty for a talent that is no choice; an untaken choice shows
 * its first two in place of its picture), its frame (the game's item quality id whose slot art frames it, {@code Common}
 * for a plain number, {@code Uncommon} a knack, {@code Rare} a choice, {@code Epic} a Specialty, {@code Legendary} the
 * Mastery; null reads {@link #DEFAULT_FRAME}), how often it is taken and may be, where it stands ({@link NodeState}),
 * whether the page reads it now ({@code selected}, the pale gold edge), its place in the player's plan (null for none,
 * the copper box) and its tooltip (its name and one line; null for none). A reader builds these from its own tree; the
 * kit names no talent.
 */
@Internal
public record BoardNode(@Nonnull String id, @Nonnull Picture picture, @Nonnull List<Picture> faces,
        @Nullable String frame, int taken, int ranks, @Nonnull NodeState state, boolean selected,
        @Nullable Message plan, @Nullable Message tooltip) {

    /** The frame a node writing none takes: the game's plain item slot. */
    public static final String DEFAULT_FRAME = "Common";

    /** How many of a choice's faces an untaken choice node shows. */
    public static final int FACES_SHOWN = 2;

    /** The ranks of a talent taken as often as a player likes: its count reads the ranks taken alone, never a top. */
    public static final int UNLIMITED = Integer.MAX_VALUE;

    public BoardNode {
        Objects.requireNonNull(id, "id");
        picture = picture == null ? Picture.NONE : picture;
        List<Picture> kept = new ArrayList<>();
        if (faces != null) {
            for (Picture face : faces) {
                if (face != null && !face.isEmpty()) {
                    kept.add(face);
                }
            }
        }
        faces = List.copyOf(kept);
        frame = frame == null || frame.isBlank() ? DEFAULT_FRAME : frame.trim();
        taken = Math.max(0, taken);
        ranks = Math.max(1, ranks);
        state = state == null ? NodeState.LOCKED : state;
    }

    /** A plain node: no faces, not read, in no plan, with its tooltip. */
    @Nonnull
    public static BoardNode of(@Nonnull String id, @Nonnull Picture picture, @Nullable String frame, int taken,
            int ranks, @Nonnull NodeState state, @Nullable Message tooltip) {
        return new BoardNode(id, picture, List.of(), frame, taken, ranks, state, false, null, tooltip);
    }

    /** This node read by the page (or not). */
    @Nonnull
    public BoardNode withSelected(boolean read) {
        return new BoardNode(id, picture, faces, frame, taken, ranks, state, read, plan, tooltip);
    }

    /** This node at {@code place} in the player's plan (null takes it out). */
    @Nonnull
    public BoardNode withPlan(@Nullable Message place) {
        return new BoardNode(id, picture, faces, frame, taken, ranks, state, selected, place, tooltip);
    }

    /** This node as a choice of {@code choices} (its faces' pictures). */
    @Nonnull
    public BoardNode withFaces(@Nonnull List<Picture> choices) {
        return new BoardNode(id, picture, choices, frame, taken, ranks, state, selected, plan, tooltip);
    }

    /** Taken as often as it may be (never, for a talent with no limit). */
    public boolean top() {
        return ranks != UNLIMITED && taken >= ranks;
    }

    /** Taken, but not as often as it may be. */
    public boolean partway() {
        return taken > 0 && !top();
    }

    /** Taken as often as a player likes ({@link #UNLIMITED}). */
    public boolean unlimited() {
        return ranks == UNLIMITED;
    }

    /**
     * Does this node paint exactly as {@code other} does (the same talent in the same place, every part a paint shows
     * alike, its words compared by what the client is sent)? What an in-place repaint skips
     * ({@link TreeBoardPainter#repaint}).
     */
    public boolean paintsLike(@Nonnull BoardNode other) {
        return id.equals(other.id) && picture.equals(other.picture) && faces.equals(other.faces)
                && frame.equals(other.frame) && taken == other.taken && ranks == other.ranks && state == other.state
                && selected == other.selected && KitPaint.same(plan, other.plan)
                && KitPaint.same(tooltip, other.tooltip);
    }

    /** One face of a choice. */
    public boolean isChoice() {
        return !faces.isEmpty();
    }

    /** An untaken choice, which shows its faces in place of its picture. */
    public boolean showsFaces() {
        return isChoice() && taken == 0;
    }

    /** Wears the lit gold edge: a rank can be taken now. */
    public boolean canTake() {
        return state == NodeState.CAN_TAKE && !top();
    }

    /**
     * Shows its count ("1/3"): one with several ranks always, a single rank that is no choice unless it is locked (an
     * untaken choice shows its faces instead, and a locked single talent its lock); a switched-off talent never.
     */
    public boolean showsCount() {
        if (state == NodeState.OFF) {
            return false;
        }
        return ranks > 1 || !isChoice() && state != NodeState.LOCKED;
    }

    /** The frame it is drawn on: its own, but the plain frame while it is switched off. */
    @Nonnull
    public String shownFrame() {
        return state == NodeState.OFF ? DEFAULT_FRAME : frame;
    }
}
