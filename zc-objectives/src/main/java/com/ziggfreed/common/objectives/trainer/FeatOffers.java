package com.ziggfreed.common.objectives.trainer;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.achievement.Achievement;
import com.ziggfreed.common.loot.reward.RewardChip;
import com.ziggfreed.common.objectives.book.BookVerbs;
import com.ziggfreed.common.objectives.book.ObjectiveBookDeps;
import com.ziggfreed.common.objectives.book.ObjectiveBookPages;
import com.ziggfreed.common.objectives.book.SeenMarks;
import com.ziggfreed.common.objectives.book.achievement.AchievementReader;
import com.ziggfreed.common.occurrence.Occurrences;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.progress.runtime.ProgressionSystem;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.ui.kit.DetailAction;
import com.ziggfreed.common.ui.kit.DetailView;
import com.ziggfreed.common.ui.kit.LedgerRow;
import com.ziggfreed.common.ui.kit.Mark;
import com.ziggfreed.common.ui.page.PageSection;
import com.ziggfreed.common.ui.toast.ToastKind;

/**
 * The Feats part: every achievement whose {@code Listing.Tags} holds {@code track:<track id>} ({@link TrackOffers#tagOf},
 * the tag a shop offer names its track with), on the tile of each track it names that this trainer teaches. It is read
 * the objective book's way ({@link AchievementReader}: what is listed, done, waiting and paid is the book's answer, the
 * engine's) and collected through the book's own Collect ({@link BookVerbs#collectAchievement}), so there is one
 * reading and one claim. An achievement whose own {@code Enabled} is false is off the tile, and the book still lists
 * and pays one the player earned.
 *
 * <p>A card holds a name, what it pays, its state and its line, which wraps; its foot shows only while Collect does, so
 * a skill's few feats stay short above its lessons. Collect works from anywhere, as it does in the book. A server
 * running the library alone lists whatever carries the tag (M513); a mod's content only writes the tag.
 */
final class FeatOffers {

    private FeatOffers() {
    }

    /** The achievements about the tracks taught at {@code at}; null when there is none, or achievements are off here. */
    @Nullable
    static TrainerOffers offers(@Nonnull TrainerAt at, @Nullable PageSection entry) {
        Subject subject = at.tracks().isEmpty() ? null : subjectAt(at);
        if (subject == null) {
            return null;
        }
        AchievementReader reader = AchievementReader.of(ProgressionRuntime.achievements(), subject,
                ObjectiveBookPages.resolvedDeps(), at.playerId(), Occurrences.source(), SeenMarks.NONE,
                System.currentTimeMillis());
        List<TrainerEntry> entries = entries(reader, at.tracks().stream().map(TrackDef::id).toList());
        return entries.isEmpty() ? null : new TrainerOffers(TrainerText.line("part.feats"), entries);
    }

    /** Whom the achievement engine reads at {@code at}; null while it has nobody, or the owner switched it off. */
    @Nullable
    private static Subject subjectAt(@Nonnull TrainerAt at) {
        if (!ProgressionRuntime.isBuilt()) {
            return null;
        }
        Subject subject = ProgressionRuntime.subjects().achievementSubject(at.store(), at.ref());
        return subject != null && ProgressionRuntime.systemEnabled(ProgressionSystem.ACHIEVEMENT, subject)
                ? subject : null;
    }

    /** One entry per track of {@code trackIds} and achievement naming it, each filed on that track. */
    @Nonnull
    static List<TrainerEntry> entries(@Nonnull AchievementReader reader, @Nonnull List<String> trackIds) {
        List<String> tags = trackIds.stream().map(TrackOffers::tagOf).toList();
        List<Achievement> about = reader.current(a -> tags.stream().anyMatch(a::hasTag));
        List<TrainerEntry> out = new ArrayList<>(about.size());
        for (int i = 0; i < tags.size(); i++) {
            for (Achievement a : about) {
                if (a.hasTag(tags.get(i))) {
                    out.add(entry(reader, a).withTrack(trackIds.get(i)));
                }
            }
        }
        return out;
    }

    /** One achievement's card: the book row's name, picture, state and tone, its line, and Collect while it waits. */
    @Nonnull
    private static TrainerEntry entry(@Nonnull AchievementReader reader, @Nonnull Achievement a) {
        LedgerRow read = reader.row(a);
        DetailAction collect = reader.collect(a);
        Message meta = meta(reader, a, read, collect != null);
        LedgerRow row = new LedgerRow(read.id(), read.title(), meta, read.picture(), read.tone(), read.state(), null,
                null, Mark.NONE, read.faint());
        DetailView page = new DetailView(read.picture(), read.title(), meta, null, List.of(), null, null, null,
                reader.line(a), List.of(), collect == null ? List.of() : List.of(collect), null);
        String id = a.id();
        return TrainerEntry.fromAnywhere(row, page, collect == null ? null : at -> collect(at, id));
    }

    /**
     * The line under the name: what it pays, until it is collected. The book's own line stands instead once it is
     * (the day it was earned), when it pays nothing, and while it counts past one ("12 / 50"), which a reader needs more.
     */
    @Nullable
    private static Message meta(@Nonnull AchievementReader reader, @Nonnull Achievement a, @Nonnull LedgerRow read,
            boolean waiting) {
        boolean counts = read.progress() != null && read.progress().total() > 1;
        if (!waiting && (read.faint() || counts)) {
            return read.meta();
        }
        List<RewardChip> pays = reader.pays(a);
        if (pays.isEmpty()) {
            return read.meta();
        }
        Message first = pays.get(0).label();
        return pays.size() == 1 ? first : TrainerText.line("feats.pays.more", first, pays.size() - 1);
    }

    /** Collect the achievement {@code id} the way the book does, and say what it paid. */
    @Nonnull
    private static TrainerResult collect(@Nonnull TrainerAt at, @Nonnull String id) {
        Subject subject = subjectAt(at);
        Achievement a = subject == null ? null : ProgressionRuntime.achievements().achievement(id);
        if (a == null) {
            return TrainerResult.toast(ToastKind.WARNING, TrainerText.line("action.failed"));
        }
        ObjectiveBookDeps deps = ObjectiveBookPages.resolvedDeps();
        return new TrainerResult(BookVerbs.collectAchievement(subject, a, deps).toast(), false);
    }
}
