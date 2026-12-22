package com.ziggfreed.common.track.prestige;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Map;
import java.util.Objects;
import java.util.TreeMap;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.google.gson.JsonObject;
import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackReading;
import com.ziggfreed.common.track.TrackService;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.track.gain.TrackSettingsAsset;
import com.ziggfreed.common.ui.name.PlayerDisplayNames;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.RecordFile;
import com.ziggfreed.common.util.SafeLog;
import com.ziggfreed.common.util.ZigScheduler;

/**
 * The process-wide record of each player's highest prestige (R637): the rank and the track it is on, for a surface
 * that names a player off their own world thread or while they are away. A menu or a leaderboard row names players
 * through zc-presentation's display-name seam, which this record feeds ({@link #wrap}: "Name [III]" in the rank's
 * colour), and the nameplate writer reads it on the player's own thread ({@code PrestigeNameplates}).
 *
 * <p>Per player it keeps one {@link Mark}: their highest prestige count on any track that prestiges, the first such
 * track by {@code Order} then id breaking a tie. It is refreshed from the player's climbs at every ready and after each
 * prestige ({@link #refresh}, the player's world thread), and KEPT when they leave, so a row names an offline player with
 * the mark they earned and a mark never tells a viewer who is online. A mark whose track is now switched off or no longer
 * prestiges shows nothing. The record is written to its file ({@link #DEFAULT_FILE}) a moment after a change, and at
 * once when a player leaves.
 *
 * <p>Single-process: a fleet sharing one database keeps one per server, each corrected at the player's next ready
 * there. Lock-free reads from any thread; writes to the file are serialized.
 */
@Internal
public final class PrestigeMarks {

    /** The record's file, beside the library's owner files. */
    public static final Path DEFAULT_FILE = Paths.get("mods", "ziggfreedcommon", "prestige-marks.json");

    /** How long a change waits before the record is written, so a burst of readies writes once. */
    public static final long FLUSH_DELAY_SECONDS = 2L;

    /** The display-name seam's owner for the mark beside a name. */
    public static final String NAME_OWNER = "ziggfreedcommon:prestige";

    /** Where the mark wraps a name: inside a title's wrap (100), so a title reads around "Name [III]". */
    public static final int NAME_ORDER = 50;

    /**
     * What prestige puts into the display-name seam: {@link #wrap} in a menu and in chat, and the plain {@code [III]}
     * on the nameplate while the track settings' {@code Prestige.Nameplate} is on ({@link #plate}).
     */
    public static final PlayerDisplayNames.Contribution CONTRIBUTION = new PlayerDisplayNames.Contribution() {
        @Override
        @Nullable
        public Message wrap(@Nonnull UUID playerId, @Nonnull Message name) {
            return PrestigeMarks.wrap(playerId, name);
        }

        @Override
        @Nullable
        public String plate(@Nonnull UUID playerId, @Nonnull String name) {
            return PrestigeMarks.plate(playerId, name);
        }
    };

    /**
     * One player's highest prestige: the track it is on (lower-cased) and how many times they prestiged it.
     *
     * @param track the track id, lower-cased
     * @param rank  the prestige count, 1 or more
     */
    public record Mark(@Nonnull String track, int rank) {
    }

    private static final Map<UUID, Mark> BY_PLAYER = new ConcurrentHashMap<>();

    private static final RecordFile FILE = RecordFile.builder("track", "the prestige marks", new RecordFile.Body() {
                @Override
                @Nonnull
                public JsonObject write() {
                    return writeDoc();
                }

                @Override
                public void read(@Nonnull JsonObject doc, int version) {
                    readDoc(doc);
                }

                @Override
                public void forget() {
                    BY_PLAYER.clear();
                }
            })
            .lostWrite("a restart may show an offline player an older prestige mark until they are ready again")
            .build();

    /** On-disk shape: a player's id to their mark's track and rank. */
    private static final class Doc {
        Map<String, Saved> marks;
    }

    /** One saved mark. */
    private static final class Saved {
        String track;
        int rank;
    }

    private PrestigeMarks() {
    }

    /**
     * {@code playerId}'s highest prestige as recorded, online or not, or null for none: never prestiged, never seen,
     * or a mark whose track is now switched off or no longer prestiges.
     */
    @Nullable
    public static Mark top(@Nullable UUID playerId) {
        Mark mark = playerId == null ? null : BY_PLAYER.get(playerId);
        if (mark == null) {
            return null;
        }
        TrackAsset track = TrackConfig.getInstance().live(mark.track());
        return track != null && track.prestiges() ? mark : null;
    }

    /**
     * {@code name} with {@code playerId}'s mark beside it ("Name [III]", the mark in its rank's colour), or null to
     * leave it as it is: the display-name seam's contribution. Reads this record alone, so it answers the same online
     * or not; any thread.
     */
    @Nullable
    public static Message wrap(@Nonnull UUID playerId, @Nonnull Message name) {
        Mark mark = top(playerId);
        return mark == null ? null : TrackText.line("prestige.name", name, PrestigeLook.nameMark(mark.rank()));
    }

    /**
     * The nameplate {@code name} with {@code playerId}'s plain mark after it ({@code "Name [III]"}), or null to leave it
     * as it is: none recorded, or the track settings' {@code Prestige.Nameplate} off. Plain text, since the nameplate
     * is one string every viewer sees as sent. Any thread.
     */
    @Nullable
    public static String plate(@Nonnull UUID playerId, @Nonnull String name) {
        if (!TrackSettingsAsset.Config.getInstance().settings().prestigeNameplate()) {
            return null;
        }
        Mark mark = top(playerId);
        return mark == null ? null : name + " " + PrestigeLook.plainMark(mark.rank());
    }

    /**
     * Read {@code playerId}'s climbs again and record their highest prestige: on the player's world thread (at their
     * ready, after a prestige). A climb that cannot be read now (a store a consumer fills later) never takes a mark
     * away: while one is unread, the record only rises. True when the record moved.
     */
    public static boolean refresh(@Nonnull UUID playerId) {
        Mark best = null;
        boolean unread = false;
        for (TrackAsset track : TrackConfig.getInstance().liveTracks()) {
            if (track.isDerived() || !track.prestiges()) {
                continue;
            }
            TrackReading reading = TrackService.read(TrackKey.player(playerId, track.getId()));
            if (reading == null) {
                unread = true;
                continue;
            }
            int count = reading.prestige();
            if (count > 0 && (best == null || count > best.rank())) {
                best = new Mark(TrackKey.normalize(track.getId()), count);
            }
        }
        if (unread) {
            Mark held = BY_PLAYER.get(playerId);
            if (best == null || (held != null && held.rank() >= best.rank())) {
                return false;
            }
        }
        return put(playerId, best);
    }

    /** Record {@code mark} for {@code playerId} (null forgets theirs). True when the record moved. */
    static boolean put(@Nonnull UUID playerId, @Nullable Mark mark) {
        Mark before = mark == null ? BY_PLAYER.remove(playerId) : BY_PLAYER.put(playerId, mark);
        boolean moved = !Objects.equals(before, mark);
        if (moved) {
            FILE.changed();
        }
        return moved;
    }

    /**
     * Keep the record in {@code target} (null: in memory only) and read what it holds, replacing memory. A change is
     * then written a moment later through {@code flushOn} (null: only when {@link #flush} is called). Called once from
     * the library's setup, before any player connects.
     */
    public static void persistTo(@Nullable Path target, @Nullable Executor flushOn) {
        FILE.persistTo(target, flushOn);
    }

    /** {@link #persistTo} the library's own file, a change written {@link #FLUSH_DELAY_SECONDS} later on its scheduler. */
    public static void persistByDefault() {
        persistTo(DEFAULT_FILE, flush -> ZigScheduler.schedule(flush, FLUSH_DELAY_SECONDS, TimeUnit.SECONDS));
    }

    /** Write the record to its file now, if anything changed since the last write. Any thread. */
    public static void flush() {
        try {
            FILE.flush();
        } catch (Throwable t) {
            SafeLog.warn("[track] the prestige marks could not be written: " + t.getMessage());
        }
    }

    /** Forget everybody in memory, never in the file: a test, or a restart's first step. */
    public static void clear() {
        BY_PLAYER.clear();
        FILE.clean();
    }

    @Nonnull
    private static JsonObject writeDoc() {
        Doc doc = new Doc();
        doc.marks = new TreeMap<>();
        for (Map.Entry<UUID, Mark> e : BY_PLAYER.entrySet()) {
            Saved saved = new Saved();
            saved.track = e.getValue().track();
            saved.rank = e.getValue().rank();
            doc.marks.put(e.getKey().toString(), saved);
        }
        return RecordFile.gson().toJsonTree(doc).getAsJsonObject();
    }

    private static void readDoc(@Nonnull JsonObject saved) {
        Doc doc = RecordFile.gson().fromJson(saved, Doc.class);
        BY_PLAYER.clear();
        if (doc == null || doc.marks == null) {
            return;
        }
        for (Map.Entry<String, Saved> e : doc.marks.entrySet()) {
            UUID playerId = playerIdOf(e.getKey());
            Saved mark = e.getValue();
            if (playerId != null && mark != null && mark.track != null && !mark.track.isBlank() && mark.rank > 0) {
                BY_PLAYER.put(playerId, new Mark(TrackKey.normalize(mark.track), mark.rank));
            }
        }
    }

    @Nullable
    private static UUID playerIdOf(@Nullable String key) {
        try {
            return key == null ? null : UUID.fromString(key.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
