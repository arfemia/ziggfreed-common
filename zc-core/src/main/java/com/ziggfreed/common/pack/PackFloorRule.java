package com.ziggfreed.common.pack;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.common.semver.Semver;

/**
 * The one rule for where a companion pack stands against its floor, and whether it stays out. Pure: the caller
 * passes what the engine says is installed and what the floor file says.
 */
public final class PackFloorRule {

    /** Where a companion pack stands against its floor on this server. */
    public enum Standing {
        /** Not installed (or switched off in the server config, so never registered). */
        ABSENT,
        /** Installed at a version older than its floor, or one whose version cannot be read. */
        BELOW_FLOOR,
        /** Installed at its floor or newer. */
        CURRENT,
        /** Nothing can be decided: the floor is unwritten or no version, or the engine could not be asked. */
        UNKNOWN
    }

    private PackFloorRule() {
    }

    /**
     * Where a pack stands: {@code installed} says whether the engine registered it at all, {@code version} is its
     * manifest's version (null when unreadable) and {@code floor} the floor file's (null when unwritten or not a
     * version). Major, minor and patch decide, so a pre-release of the floor counts as the floor; an unreadable
     * version is below it, since nothing says it works with the mod.
     */
    @Nonnull
    public static Standing standing(boolean installed, @Nullable Semver version, @Nullable Semver floor) {
        if (floor == null) {
            return Standing.UNKNOWN;
        }
        if (!installed) {
            return Standing.ABSENT;
        }
        if (version == null) {
            return Standing.BELOW_FLOOR;
        }
        Semver release = new Semver(version.getMajor(), version.getMinor(), version.getPatch());
        Semver bare = new Semver(floor.getMajor(), floor.getMinor(), floor.getPatch());
        return release.compareTo(bare) < 0 ? Standing.BELOW_FLOOR : Standing.CURRENT;
    }

    /** Does a pack standing so stay out of the server, given its floor's switch? Only below the floor, switched on. */
    public static boolean leavesOut(@Nonnull Standing standing, boolean switchedOn) {
        return standing == Standing.BELOW_FLOOR && switchedOn;
    }

    /** {@code text} read as a version, or null when blank or not a version. */
    @Nullable
    public static Semver parse(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return Semver.fromString(text.trim());
        } catch (RuntimeException e) {
            return null;
        }
    }
}
