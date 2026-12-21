package com.ziggfreed.common.track.pick;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.protocol.FormattedMessage;
import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.util.SafeLog;

/**
 * Which of the placements a pick's {@code Where} names stand as trainers on this server: the seam that decides
 * where a trainer pick is taken (R593, R608). A pick whose {@code Where} names at least one placement that teaches
 * is taken only at those trainers' pages; a pick naming none that teaches (every one switched off, gone, or no
 * trainer at all) is taken on its track's own page like any other, so an owner turns trainers off by switching their
 * placements off and nothing else. {@link PickService#waiting} and every take and choice read it, through
 * {@link #of}.
 *
 * <p>This module cannot see placements, so the seam ships filled with the answer a track alone can give: every named
 * placement teaches, as a pick's {@code Where} has always read. The library's trainer bootstrap fills it with the
 * placement store's answer (a placement that exists, is switched on and carries a trainer block). A respec and a
 * prestige still read the authored {@code Where} ({@link PickService#taughtByTrainer},
 * {@link TrackPickAsset#resetsAs}): a trainer pick learned on the track's page while its trainer was away is still
 * what a trainer teaches.
 */
public final class PickTrainers {

    /** Does a placement stand as a trainer on this server right now? */
    @FunctionalInterface
    public interface Teaching {

        /** Whether the placement {@code placementId} (lower-cased) teaches. Any thread; never slow. */
        boolean teaches(@Nonnull String placementId);
    }

    /** What a trainer standing at a placement is called, for a page that says where a pick is learned. */
    @FunctionalInterface
    public interface Naming {

        /** The name of the trainer at {@code placementId} (lower-cased), or null when none can be read. */
        @Nullable
        Message name(@Nonnull String placementId);
    }

    /** What opens the page of the trainer standing at a placement, for a page that sends a player to learn a pick. */
    @FunctionalInterface
    public interface Opening {

        /** The destination opening the page of the trainer at {@code placementId} (lower-cased), or null for none. */
        @Nullable
        Destination page(@Nonnull String placementId);
    }

    /**
     * Which trainer stands in for another on one track: the seam that lets a trainer take a track over from the
     * trainer a pick's {@code Where} names, while it stands and teaches.
     */
    @FunctionalInterface
    public interface Succession {

        /**
         * The placement (lower-cased) standing in for {@code placementId} on {@code trackId} (lower-cased) now, or
         * null when none does. Any thread; never slow.
         */
        @Nullable
        String standingIn(@Nonnull String placementId, @Nonnull String trackId);
    }

    /** Unfilled, nobody takes anything over: every pick stays with the trainers its {@code Where} names. */
    private static volatile Succession succession;

    /** The answer a track alone gives: every placement a pick names teaches. */
    private static final Teaching EVERY = id -> true;

    private static volatile Teaching teaching = EVERY;

    /** Unfilled, no trainer has a name here, and a page says only that a trainer teaches it. */
    private static volatile Naming naming = id -> null;

    /** Unfilled, no trainer's page opens from here, and a page only names where a pick is learned. */
    private static volatile Opening opening = id -> null;

    /** Whether the unfilled default has said so, once. */
    private static final AtomicBoolean FALLBACK_REPORTED = new AtomicBoolean();

    private PickTrainers() {
    }

    /** Answer which placements teach with {@code answer}; null puts back the default, every named placement. */
    public static void install(@Nullable Teaching answer) {
        teaching = answer == null ? EVERY : answer;
    }

    /** Answer which trainer stands in for another on a track with {@code answer}; null puts back the default, none. */
    public static void installSuccession(@Nullable Succession answer) {
        succession = answer;
    }

    /**
     * Name the trainers with {@code answer} (the library's trainer bootstrap: the trainer page's own name for a
     * placement); null puts back the default, no names.
     */
    public static void installNaming(@Nullable Naming answer) {
        naming = answer == null ? id -> null : answer;
    }

    /**
     * What the trainer at {@code placementId} is called, or null for a blank id, none named, or a reading that throws
     * (logged), so a page falls back to saying only that a trainer teaches it.
     */
    @Nullable
    public static Message nameOf(@Nullable String placementId) {
        if (placementId == null || placementId.isBlank()) {
            return null;
        }
        try {
            return naming.name(placementId.trim().toLowerCase(Locale.ROOT));
        } catch (Throwable t) {
            SafeLog.fine("[track] could not read a trainer's name: " + t.getMessage());
            return null;
        }
    }

    /**
     * What the trainers at {@code placements} are called ({@link #nameOf}), each name once (one trainer standing at two
     * placements reads once), in order: empty when none is named. What a page reads to say who teaches or keeps a thing.
     */
    @Nonnull
    public static List<Message> namesOf(@Nonnull List<String> placements) {
        List<Message> out = new ArrayList<>(placements.size());
        Set<FormattedMessage> seen = new HashSet<>();
        for (String placement : placements) {
            Message name = nameOf(placement);
            if (name != null && seen.add(name.getFormattedMessage())) {
                out.add(name);
            }
        }
        return out;
    }

    /**
     * Open trainers' pages with {@code answer} (the library's trainer bootstrap: its {@code Trainer} destination naming
     * the placement); null puts back the default, none.
     */
    public static void installOpening(@Nullable Opening answer) {
        opening = answer == null ? id -> null : answer;
    }

    /**
     * What opens the page of the trainer at {@code placementId} from anywhere, through the shared destinations, or null
     * for a blank id, none installed, or a reading that throws (logged), so a page only names the trainer.
     */
    @Nullable
    public static Destination pageOf(@Nullable String placementId) {
        if (placementId == null || placementId.isBlank()) {
            return null;
        }
        try {
            return opening.page(placementId.trim().toLowerCase(Locale.ROOT));
        } catch (Throwable t) {
            SafeLog.fine("[track] could not read what opens a trainer's page: " + t.getMessage());
            return null;
        }
    }

    /**
     * Whether {@code placementId} teaches. A blank id never does; an answer that throws counts as teaching, which
     * keeps the pick at the trainer its file names rather than moving it. Unfilled, every named placement teaches,
     * said once through the log.
     */
    public static boolean teaches(@Nullable String placementId) {
        if (placementId == null || placementId.isBlank()) {
            return false;
        }
        Teaching answer = teaching;
        if (answer == EVERY && FALLBACK_REPORTED.compareAndSet(false, true)) {
            SafeLog.info("[track] no trainer reader is installed, so every placement a pick's Where names counts as a "
                    + "trainer that teaches it");
        }
        try {
            return answer.teaches(placementId.trim().toLowerCase(Locale.ROOT));
        } catch (Throwable t) {
            SafeLog.fine("[track] could not read whether a trainer teaches: " + t.getMessage());
            return true;
        }
    }

    /**
     * The trainers among {@code pick}'s {@code Where} that teach now, lower-cased, in authored order: empty for a
     * pick naming none, or naming none that teaches, which is taken on its track's own page.
     */
    @Nonnull
    public static List<String> of(@Nonnull TrackPickAsset pick) {
        return teachingAmong(named(pick));
    }

    /**
     * The trainers {@code pick}'s {@code Where} names, each one a standing trainer has taken over for the pick's track
     * replaced by that trainer ({@link Succession}), lower-cased, once each, in authored order: what a trainer's page
     * lists, before the question of which of them teach now ({@link #of}). A trainer taken over for the track
     * teaches nothing of it; unfilled, every named trainer stays as authored.
     */
    @Nonnull
    public static List<String> named(@Nonnull TrackPickAsset pick) {
        return named(pick.placements(), pick.trackId());
    }

    /**
     * {@code authored} (placement ids, as a {@code Where} names them) with each one a standing trainer has taken over for
     * {@code track} replaced by that trainer, lower-cased, once each, in authored order: {@link #named(TrackPickAsset)}
     * for any list of trainers about one track (a stance's {@code Where}, read for each track its faces sit on).
     */
    @Nonnull
    public static List<String> named(@Nonnull List<String> authored, @Nullable String track) {
        Succession answer = succession;
        if (authored.isEmpty() || answer == null || track == null || track.isBlank()) {
            return authored;
        }
        List<String> out = new ArrayList<>(authored.size());
        for (String placement : authored) {
            String standing = null;
            try {
                standing = answer.standingIn(placement, track.trim().toLowerCase(Locale.ROOT));
            } catch (Throwable t) {
                SafeLog.fine("[track] could not read whether a trainer was taken over: " + t.getMessage());
            }
            String named = standing == null || standing.isBlank() ? placement : standing.trim().toLowerCase(Locale.ROOT);
            if (!out.contains(named)) {
                out.add(named);
            }
        }
        return List.copyOf(out);
    }

    /** Is {@code placementId} one of the trainers {@code pick} is taught by ({@link #named}), standing or not? */
    public static boolean namesAt(@Nonnull TrackPickAsset pick, @Nonnull String placementId) {
        return named(pick).contains(placementId.trim().toLowerCase(Locale.ROOT));
    }

    /**
     * The placements among {@code named} (lower-cased ids, as a {@code Where} reads them) that teach now, in order:
     * what decides where a pick is taken ({@link #of}) and where a stance's faces are held and released.
     */
    @Nonnull
    public static List<String> teachingAmong(@Nonnull List<String> named) {
        if (named.isEmpty()) {
            return named;
        }
        List<String> out = new ArrayList<>(named.size());
        for (String placement : named) {
            if (teaches(placement)) {
                out.add(placement);
            }
        }
        return List.copyOf(out);
    }
}
