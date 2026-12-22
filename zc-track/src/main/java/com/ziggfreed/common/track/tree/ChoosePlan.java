package com.ziggfreed.common.track.tree;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.pick.PickService.Status;
import com.ziggfreed.common.track.pick.TrackPickAsset;
import com.ziggfreed.common.track.pick.TrackTree;
import com.ziggfreed.common.ui.kit.MedallionPainter;
import com.ziggfreed.common.ui.kit.MedallionView;
import com.ziggfreed.common.ui.kit.NodeState;
import com.ziggfreed.common.ui.kit.PaySlot;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.ui.kit.TierCard;

/**
 * What the Choose screen shows for one choice of a track's tree (pure, over a {@link TrackPageRead}): the choice's
 * medallion at the smaller face, its headline ("Choose one") under the gold mask and the copper line naming the track,
 * the branch and the row, the lead saying what choosing spends and how it is undone, and one card per face (the kit's
 * tier card, ONE button each, R1180): the branch and row over the face's name, its price, its sentence (with what it
 * gives, one stat a line, under it), its picture on its frame's slot art under "Good for" and what it is good for, and
 * Choose; a face that cannot be taken now is the card's lock, saying why.
 */
final class ChoosePlan {

    /** The cards a choice shows: the kit's cards, up to four to the box's row (4 x 272 - 24 = 1064 of 1144). */
    static final int MAX_CARDS = 4;

    private ChoosePlan() {
    }

    /** The screen: the medallion, the lead, the faces as cards, and whether a choose charges a price (asks twice). */
    record Screen(@Nonnull MedallionView medallion, @Nonnull Message lead, @Nonnull List<TierCard> cards,
            @Nonnull List<String> charging) {

        Screen {
            cards = List.copyOf(cards);
            charging = List.copyOf(charging);
        }
    }

    /**
     * The Choose screen for the choice {@code pickId} is a face of, or null when the tree no longer shows it as an
     * untaken choice (a face taken since, the choice gone): the page then goes back to the tree.
     */
    @Nullable
    static Screen of(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup, @Nonnull String pickId) {
        TrackTree.View tree = read.tree();
        TrackTree.Node node = tree == null ? null : tree.node(pickId);
        if (node == null) {
            return null;
        }
        TrackTree.Row row = TreePagePlan.rowOf(read, node);
        List<TrackTree.Node> group = TreePagePlan.choiceGroup(lookup, row, node);
        if (group.size() < 2 || group.stream().anyMatch(face -> face.taken() > 0)) {
            return null;
        }
        TrackAsset track = read.def().asset();
        Message branch = node.branch() == null ? null : lookup.branchName(track, node.branch());
        Message where = branch == null ? TreeText.line("detail.meta.root")
                : TreeText.line("detail.meta", branch, row == null ? 1 : row.index());
        Message tagline = branch == null ? TreeText.line("choose.tagline.root", lookup.trackName(read.def().id()))
                : TreeText.line("choose.tagline", lookup.trackName(read.def().id()), branch,
                        row == null ? 1 : row.index());
        TrackPickAsset first = lookup.asset(group.get(0).pickId());
        MedallionView medallion = new MedallionView(picture(lookup, group.get(0).pickId()),
                first == null ? null : first.frame(), TreeText.line("choose.headline"), tagline, null, 0, 1,
                NodeState.CAN_TAKE, null, false, MedallionPainter.FACE_SMALL);
        int cost = Math.max(0, node.cost());
        List<TierCard> cards = new ArrayList<>();
        List<String> charging = new ArrayList<>();
        for (TrackTree.Node face : group.subList(0, Math.min(MAX_CARDS, group.size()))) {
            cards.add(card(read, lookup, face, row, where, branch));
            if (!lookup.free(face.pickId(), face.taken())) {
                charging.add(face.pickId());
            }
        }
        return new Screen(medallion, TreeText.line("choose.lead", cost), cards, charging);
    }

    /** One face as a card: open with Choose when it can be taken now, else locked with why. */
    @Nonnull
    private static TierCard card(@Nonnull TrackPageRead read, @Nonnull TrackPageRead.Lookup lookup,
            @Nonnull TrackTree.Node face, @Nullable TrackTree.Row row, @Nonnull Message where,
            @Nullable Message branch) {
        TrackPickAsset asset = lookup.asset(face.pickId());
        Message name = lookup.pickName(face.pickId());
        Message price = face.cost() > 0 ? TreeText.line("column.points", face.cost()) : TreeText.line("need.free");
        Message week = lookup.description(face.pickId());
        // What the face gives at the rank held (its first while untaken), one number a line under its words, as the
        // tree's panel reads it.
        Message given = TreeGrants.stacked(lookup.gives(face.pickId(), Math.max(1, face.taken())));
        if (given != null) {
            week = week == null ? given : TreeText.line("choose.week.numbers", week, given);
        }
        PaySlot slot = PaySlot.of(picture(lookup, face.pickId())).withQuality(asset == null ? null : asset.frame());
        Message goodFor = lookup.goodFor(face.pickId());
        boolean can = face.takeable() && !face.off() && !face.atTrainer();
        TierCard.Lock lock = null;
        if (!can) {
            Status status = face.maxed() ? Status.MAXED : face.status();
            lock = new TierCard.Lock(TreePagePlan.reason(read, lookup, face, row, status), null);
        }
        // The card holds what the face is good for to one line, so its tooltip says it whole; then what a press does.
        List<Message> tips = new ArrayList<>();
        if (goodFor != null) {
            tips.add(TreeText.line("choose.good"));
            tips.add(goodFor);
        }
        if (can) {
            tips.add(branch == null ? TreeText.line("choose.tip.root", name, Math.max(0, face.cost()))
                    : TreeText.line("choose.tip", name, Math.max(0, face.cost()), branch));
        }
        return new TierCard(face.pickId(), where, name, price, week, TreeText.line("choose.good"), List.of(slot),
                goodFor, null, can ? TreeText.line("choose.go") : null, tips.isEmpty() ? null : Msg.lines(tips), lock);
    }

    @Nonnull
    private static Picture picture(@Nonnull TrackPageRead.Lookup lookup, @Nonnull String pickId) {
        return TreePagePlan.picture(lookup, pickId);
    }
}
