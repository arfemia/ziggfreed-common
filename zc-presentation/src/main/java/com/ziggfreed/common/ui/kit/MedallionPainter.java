package com.ziggfreed.common.ui.kit;

import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;

import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.ui.UiRetint;
import com.ziggfreed.common.ui.icon.ItemQualityLook;
import com.ziggfreed.common.util.Internal;

/**
 * Paints a {@link MedallionView} into the kit's {@code @ZigMedallion} ({@code Common/ZigKit.ui}): an inline instance a
 * page declares ({@code $ZW.@ZigMedallion #Medallion {}}), or one appended on its own ({@code Pages/ZigMedallion.ui},
 * {@code host[i] #Medallion}). Every part is placed for the view's face by one whole Anchor each ({@link #layout}), so
 * one template draws the panel's 112 face and the Choose screen's 96, and painted both ways, so a partial update
 * repaints a live medallion whole: the lit gold edge while a rank can be taken; the frame (its quality's slot art, the
 * plain slot's while switched off); the reward sheen, played once, on a take; the picture; the veil and lock while
 * locked (the veil alone while switched off); the game's gold check at its top rank; its place in the plan; up to {@link #PIPS} diamonds lit for the ranks taken (none past that many ranks); its
 * name under the gold mask; and one line under it, where the talent sits in copper and its rank beside it.
 */
@Internal
public final class MedallionPainter {

    /** One medallion appended on its own. */
    public static final String TEMPLATE = "Pages/ZigMedallion.ui";

    /** The medallion's size: the panel's width (372) less its padding, and what it stacks. */
    public static final int WIDTH = 330;
    public static final int HEIGHT = 236;

    /** The two faces: the tree page's panel, and the Choose screen's. */
    public static final int FACE = 112;
    public static final int FACE_SMALL = 96;

    /** The most ranks drawn as diamonds; a talent with more shows its rank line alone. */
    public static final int PIPS = 5;

    /** One part's box on the medallion, by its top-left corner. */
    public record Box(int x, int y, int width, int height) implements Plate.Box {
    }

    /**
     * Where every part sits for one face: the edge (3 round the frame), the frame (the sheen and the veil share it), the
     * picture (seven tenths of the face, centred on it), the lock (centred), the check (hanging off the frame's lower
     * right corner), the plan's box (on the edge's upper left), then the diamonds, the name, the copper line and the
     * rank line stacked under the face, all centred on the medallion's width.
     */
    public record Layout(@Nonnull Box edge, @Nonnull Box frame, @Nonnull Box pic, @Nonnull Box lock, @Nonnull Box check,
            @Nonnull Box plan, @Nonnull Box pips, @Nonnull Box name, @Nonnull Box tag, @Nonnull Box rank) {
    }

    private MedallionPainter() {
    }

    /** The parts' places for a face of {@code face} (pure): {@link #FACE} reads exactly as the template draws it. */
    @Nonnull
    public static Layout layout(int face) {
        int centre = WIDTH / 2;
        int left = centre - face / 2;
        int top = 3;
        int pic = face * 7 / 10;
        Box frame = new Box(left, top, face, face);
        int pips = top + face + 11;
        int name = pips + 20;
        int tag = name + 42;
        return new Layout(new Box(left - 3, 0, face + 6, face + 6), frame,
                new Box(centre - pic / 2, top + (face - pic) / 2, pic, pic),
                new Box(centre - 13, top + face / 2 - 13, 26, 26),
                new Box(left + face - 18, top + face - 18, 30, 30),
                new Box(left - 6, 0, 28, 18),
                new Box(0, pips, WIDTH, 14), new Box(0, name, WIDTH, 40), new Box(0, tag, WIDTH, 20),
                new Box(0, tag + 22, WIDTH, 20));
    }

    /** Paint {@code view} into the medallion at {@code medallion}, in a build or a partial update. */
    public static void paint(@Nonnull UICommandBuilder cmd, @Nonnull String medallion, @Nonnull MedallionView view) {
        paint(cmd, medallion, view, ItemQualityLook::ofQuality);
    }

    /**
     * Append one medallion to {@code host} and paint it. Its place is the number of templates this same builder
     * appended to {@code host} since it last cleared it.
     *
     * @return the medallion's selector, {@code host[i] #Medallion}
     */
    @Nonnull
    public static String append(@Nonnull UICommandBuilder cmd, @Nonnull String host, @Nonnull MedallionView view) {
        int index = SegmentPainter.appendedSoFar(cmd, host);
        cmd.append(host, TEMPLATE);
        String medallion = KitPaint.child(host, index) + " #Medallion";
        paint(cmd, medallion, view);
        return medallion;
    }

    static void paint(@Nonnull UICommandBuilder cmd, @Nonnull String m, @Nonnull MedallionView view,
            @Nonnull Function<String, ItemQualityLook> qualities) {
        Layout at = layout(view.face());
        place(cmd, m + " #Edge", at.edge());
        place(cmd, m + " #Frame", at.frame());
        place(cmd, m + " #Shine", at.frame());
        place(cmd, m + " #Pic", at.pic());
        place(cmd, m + " #Veil", at.frame());
        place(cmd, m + " #Lock", at.lock());
        place(cmd, m + " #Check", at.check());
        place(cmd, m + " #Plan", at.plan());
        place(cmd, m + " #Pips", at.pips());
        place(cmd, m + " #NameRow", at.name());
        place(cmd, m + " #Tag", at.tag());
        place(cmd, m + " #Rank", at.rank());

        boolean top = view.top();
        boolean locked = view.state() == NodeState.LOCKED;
        cmd.set(m + " #Edge.Visible", view.state() == NodeState.CAN_TAKE && !top);
        String art = TreeBoardPainter.frameArt(view.state() == NodeState.OFF ? BoardNode.DEFAULT_FRAME : view.frame(),
                qualities);
        cmd.set(m + " #Frame.Visible", art != null);
        if (art != null) {
            cmd.set(m + " #Frame.AssetPath", art);
        }
        cmd.set(m + " #Shine.Visible", view.shine());
        KitPaint.picture(cmd, m + " #Pic", view.picture());
        cmd.set(m + " #Veil.Visible", locked || view.state() == NodeState.OFF);
        cmd.set(m + " #Lock.Visible", locked);
        cmd.set(m + " #Check.Visible", top && view.state() != NodeState.OFF);
        Message plan = view.plan();
        cmd.set(m + " #Plan.Visible", plan != null);
        if (plan != null) {
            KitPaint.text(cmd, m + " #PlanNo", plan);
        }
        boolean pips = view.ranks() <= PIPS;
        for (int i = 0; i < PIPS; i++) {
            String pip = m + " #Pip" + i;
            boolean shown = pips && i < view.ranks();
            cmd.set(pip + ".Visible", shown);
            if (shown) {
                UiRetint.retintColor(cmd, pip, i < view.taken() ? ZigTokens.MARK_LIT : ZigTokens.MARK_UNLIT);
            }
        }
        KitPaint.text(cmd, m + " #Name", view.name());
        // Where the talent sits and its rank read as one line under the name (#Tag); #Rank stays placed, hidden.
        KitPaint.optional(cmd, m + " #Tag", metaLine(view));
        KitPaint.optional(cmd, m + " #Rank", null);
    }

    /**
     * The one line under the name: where the talent sits ({@link MedallionView#tag}, in the line's copper) then its rank
     * in the small capitals' own ink ("Marksman, row 1, Rank 0 of 3"); either alone when the other is missing, null for
     * neither. The two are joined as children, never nested as params: the client prints a nested param as plain text in
     * its parent's style, so only a child keeps its own ink.
     */
    @Nullable
    static Message metaLine(@Nonnull MedallionView view) {
        Message rank = rankLine(view);
        Message where = view.tag();
        if (rank == null) {
            return where;
        }
        Message tinted = Msg.color(rank, ZigTokens.INK_MUTED);
        return where == null ? tinted : Msg.join(where, Msg.raw(", "), tinted);
    }

    /**
     * The rank: the view's own, else "Rank n" for a talent taken as often as a player likes, else none for a talent of
     * one rank (its one diamond and the check at its top say it), else "Top rank" once taken as often as it may be, else
     * "Rank n of m".
     */
    @Nullable
    static Message rankLine(@Nonnull MedallionView view) {
        Message own = view.rank();
        if (own != null) {
            return own;
        }
        if (view.ranks() == BoardNode.UNLIMITED) {
            return KitText.rankOpen(view.taken());
        }
        if (view.ranks() <= 1) {
            return null;
        }
        return view.top() ? KitText.topRank() : KitText.rank(view.taken(), view.ranks());
    }

    private static void place(@Nonnull UICommandBuilder cmd, @Nonnull String part, @Nullable Box box) {
        if (box != null) {
            cmd.setObject(part + ".Anchor", PlatePainter.anchor(box));
        }
    }
}
