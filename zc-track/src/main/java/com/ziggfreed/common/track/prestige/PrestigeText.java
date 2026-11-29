package com.ziggfreed.common.track.prestige;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.loot.reward.RewardChip;
import com.ziggfreed.common.loot.reward.RewardChips;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.asset.PrestigeBuild;
import com.ziggfreed.common.track.asset.PrestigeReset;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.gain.TrackSettingsAsset;
import com.ziggfreed.common.track.pick.TrackPicks;
import com.ziggfreed.common.util.SafeLog;

/**
 * What a prestige of one track does, in the words every surface shares (M527: a player learns it where they meet it,
 * before they confirm): a trainer's prestige service, a consumer's skill tile and the notice when the climb reaches the
 * level the next prestige needs. Read from the track's own settings, so a line never promises what the files do not:
 * the climb starts again and the best level stays (R641); under a Keep build every pick stays whatever its Resets say
 * (R895); under Remember or Clear each kind of pick the track holds follows its {@code Prestige.Resets} switch (R852,
 * R876); the extra a prestiged climb earns (R642); the rank's badge and, where the track pays one, its title (R637).
 * Never map these a second time on a page.
 */
public final class PrestigeText {

    /**
     * More of what a rank pays, from a mod that pays it (points for a catalogue, a slot of its own): the lines it
     * adds for the prestige of {@code def} to rank {@code rank}, empty for none. Any thread; reads no entity store.
     */
    @FunctionalInterface
    public interface Lines {

        @Nonnull
        List<Message> of(@Nonnull TrackDef def, int rank);
    }

    /** Each mod's added lines, by owner, in the order the owners first added them. */
    private static final Map<String, Lines> ADDED = new LinkedHashMap<>();

    /** The added lines as a list a reader walks, swapped whole on each change. */
    private static volatile List<Lines> added = List.of();

    private PrestigeText() {
    }

    /**
     * Add {@code lines} under {@code owner} to what every surface says a prestige pays, after the library's own lines
     * (a second call under one owner replaces its first; null withdraws it). Called from a mod's setup, so the trainer,
     * a tile and the ready notice all say it in the same place.
     */
    public static synchronized void contribute(@Nonnull String owner, @Nullable Lines lines) {
        if (lines == null) {
            ADDED.remove(owner);
        } else {
            ADDED.put(owner, lines);
        }
        added = List.copyOf(ADDED.values());
    }

    /**
     * Every line of what the next prestige of {@code def}, taking it to rank {@code rank}, does: what starts again,
     * what stays, what each kind of pick the track holds does, the extra it earns from then on and what the rank pays.
     */
    @Nonnull
    public static List<Message> lines(@Nonnull TrackDef def, int rank) {
        TrackAsset track = def.asset();
        Message name = TrackText.name(track);
        List<Message> lines = new ArrayList<>();
        lines.add(TrackText.line("prestige.line.restart", name));
        lines.add(TrackText.line("prestige.line.best"));
        PrestigeBuild build = def.prestigeBuild();
        Set<PrestigeReset> held = kindsOn(def.id());
        if (build == PrestigeBuild.KEEP) {
            if (!held.isEmpty()) {
                lines.add(TrackText.line("prestige.line.keep_all"));
            }
        } else {
            for (PrestigeReset kind : PrestigeReset.values()) {
                if (held.contains(kind)) {
                    lines.add(kindLine(kind, build, track.prestigeResets(kind)));
                }
            }
        }
        double percent = track.prestigeGainPercent();
        if (percent > 0.0) {
            lines.add(TrackText.line("prestige.line.gain", percent, name));
        }
        lines.add(TrackText.line("prestige.line.badge", PrestigeLook.badge(rank)));
        if (earnsTitle(track, rank)) {
            lines.add(TrackText.line("prestige.line.title"));
        }
        Message pays = paysOf(track);
        if (pays != null) {
            lines.add(TrackText.line("prestige.line.rewards", pays));
        }
        for (Lines more : added) {
            try {
                lines.addAll(more.of(def, rank));
            } catch (Throwable t) {
                SafeLog.warn("[track] a mod's prestige lines could not be read: " + t.getMessage());
            }
        }
        return List.copyOf(lines);
    }

    /**
     * The one line a short surface shows (a tile's hint): the climb is at the level the next prestige needs, and a
     * trainer who teaches the track starts it again.
     */
    @Nonnull
    public static Message ready(@Nonnull TrackAsset track) {
        return TrackText.line("prestige.ready", TrackText.name(track));
    }

    /** The level the next prestige needs, for a surface that shows the climb still short of it. */
    @Nonnull
    public static Message nextAt(@Nonnull TrackAsset track, int prestigedSoFar) {
        return TrackText.line("prestige.next_at", track.prestigeLevel(prestigedSoFar + 1));
    }

    /** All of {@link #lines}, one under the other, for a tooltip or a single TextSpans; placed directly, never nested. */
    @Nonnull
    public static Message joined(@Nonnull TrackDef def, int rank) {
        return Msg.lines(lines(def, rank));
    }

    /** Does rank {@code rank} of {@code track} earn a title of its own: its Titles switch, and the settings' TitleRanks? */
    public static boolean earnsTitle(@Nonnull TrackAsset track, int rank) {
        return track.prestigeTitles() && rank >= 1
                && rank <= TrackSettingsAsset.Config.getInstance().settings().prestigeTitleRanks();
    }

    /**
     * What each rank of {@code track} pays as a Claim ({@code Prestige.Rewards}), each reward read the way every reward
     * list reads it (zc-loot's {@code RewardChips}) and joined; null when it pays nothing.
     */
    @Nullable
    private static Message paysOf(@Nonnull TrackAsset track) {
        List<RewardChip> chips = RewardChips.chipsFor(track.prestigeRewards(), null);
        if (chips.isEmpty()) {
            return null;
        }
        List<Message> parts = new ArrayList<>();
        for (RewardChip chip : chips) {
            if (!parts.isEmpty()) {
                parts.add(TrackText.line("prestige.line.rewards.sep"));
            }
            parts.add(chip.label());
        }
        return Msg.cat(parts.toArray(new Message[0]));
    }

    /** The line for one kind of pick under a Remember or Clear build, as its Resets switch says. */
    @Nonnull
    private static Message kindLine(@Nonnull PrestigeReset kind, @Nonnull PrestigeBuild build, boolean resets) {
        boolean remember = build == PrestigeBuild.REMEMBER;
        return switch (kind) {
            case PICKS -> !resets ? TrackText.line("prestige.line.picks.kept")
                    : remember ? TrackText.line("prestige.line.picks.remember")
                    : TrackText.line("prestige.line.picks.clear");
            case MASTERY -> !resets ? TrackText.line("prestige.line.mastery.kept")
                    : remember ? TrackText.line("prestige.line.mastery.remember")
                    : TrackText.line("prestige.line.mastery.clear");
            case TRAINER_PICKS -> !resets ? TrackText.line("prestige.line.trainerpicks.kept")
                    : remember ? TrackText.line("prestige.line.trainerpicks.remember")
                    : TrackText.line("prestige.line.trainerpicks.clear");
            case ABILITIES -> !resets ? TrackText.line("prestige.line.abilities.kept")
                    : remember ? TrackText.line("prestige.line.abilities.remember")
                    : TrackText.line("prestige.line.abilities.clear");
            case TECHNIQUES -> !resets ? TrackText.line("prestige.line.techniques.kept")
                    : remember ? TrackText.line("prestige.line.techniques.remember")
                    : TrackText.line("prestige.line.techniques.clear");
        };
    }

    /**
     * The kinds of pick {@code trackId} holds (each pick's {@code ResetsAs}, else a trainer's or the tree's own), a
     * pick only ever taught left out, since a prestige keeps it whatever the switches say.
     */
    @Nonnull
    static Set<PrestigeReset> kindsOn(@Nullable String trackId) {
        Set<PrestigeReset> kinds = EnumSet.noneOf(PrestigeReset.class);
        for (TrackPicks.PickDef pick : TrackPicks.onTrack(trackId)) {
            if (pick != null && !pick.asset().taughtOnly()) {
                kinds.add(pick.asset().resetsAs());
            }
        }
        return kinds;
    }
}
