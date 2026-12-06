package com.ziggfreed.common.track.source;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nullable;

import com.ziggfreed.common.match.When;
import com.ziggfreed.common.track.gain.TrackSettingsAsset;
import com.ziggfreed.common.util.SafeLog;

/**
 * Which moment kinds are a kill and which are a hit, for the two switches of the track settings
 * ({@code Sources.KillXp}, {@code Sources.HitXp}): a source pays for a moment of its kind only while the switch for
 * that kind of moment is on, whoever wrote the source (a pack's included), since the payer asks it once a moment before
 * any source is read ({@link TrackSourceReactions}). The library names {@code KILL_ENTITY} a kill and
 * {@code DEAL_DAMAGE} a hit; a mod that fires a kind of its own for one registers it here at setup.
 */
public final class TrackSourceKinds {

    private static final Set<String> KILLS = ConcurrentHashMap.newKeySet();
    private static final Set<String> HITS = ConcurrentHashMap.newKeySet();

    static {
        KILLS.add("KILL_ENTITY");
        HITS.add(TrackSources.DEAL_DAMAGE);
    }

    private TrackSourceKinds() {
    }

    /** Count {@code kindId}, a moment kind of a mod's own, as a kill: the kill switch governs its sources. */
    public static void kill(@Nullable String kindId) {
        String kind = When.normalizeKind(kindId);
        if (kind != null) {
            KILLS.add(kind);
        }
    }

    /** Count {@code kindId}, a moment kind of a mod's own, as a hit: the hit switch governs its sources. */
    public static void hit(@Nullable String kindId) {
        String kind = When.normalizeKind(kindId);
        if (kind != null) {
            HITS.add(kind);
        }
    }

    /** Is {@code kindId} a kill moment? */
    public static boolean isKill(@Nullable String kindId) {
        String kind = When.normalizeKind(kindId);
        return kind != null && KILLS.contains(kind);
    }

    /** Is {@code kindId} a hit moment? */
    public static boolean isHit(@Nullable String kindId) {
        String kind = When.normalizeKind(kindId);
        return kind != null && HITS.contains(kind);
    }

    /**
     * May the sources of {@code kindId} pay now? False for a kill while {@code Sources.KillXp} is off, and for a hit
     * while {@code Sources.HitXp} is off; true for every other kind. Never throws (an unreadable record leaves both on).
     */
    public static boolean pays(@Nullable String kindId) {
        try {
            TrackSettingsAsset settings = TrackSettingsAsset.Config.getInstance().settings();
            if (isKill(kindId)) {
                return settings.paysKillXp();
            }
            if (isHit(kindId)) {
                return settings.paysHitXp();
            }
        } catch (Throwable t) {
            SafeLog.fine("[track] the kill and hit switches could not be read, so they read on: " + t.getMessage());
        }
        return true;
    }
}
