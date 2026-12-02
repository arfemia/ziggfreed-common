package com.ziggfreed.common.stats;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.ziggfreed.common.util.SafeLog;

/**
 * The most a capped stat may reach, read off the stat's own file (R1098): a stat the library holds at a cap names it in
 * its native {@code Tags}, one number in the stat's own unit,
 *
 * <pre>{@code
 * "Tags": { "ZigCeiling": [ "200" ] }
 * }</pre>
 *
 * so a server owner changes a cap on the Stat Ceilings screen ({@link StatCeilings}, read ahead of the tag) or by
 * shipping the stat's file with another value, and a cap costs no stat type of its
 * own (every living entity holds a slot for each loaded stat type, {@link StatTypeCeiling}). A cap is the server's,
 * the same for every entity: no gear, effect or grant raises it.
 *
 * <p>Read off the loaded stat with its {@code Parent}'s tags merged in as the engine merges them (the parent's values
 * first, the file's own after them, so the last value written is the one read), and kept per stat until the store
 * loads that stat again: the memo holds the loaded asset itself, so a reload is seen on the next read with no listener
 * to wire, and a server running the library alone has it all. A loaded stat that writes no tag, or whose last value is
 * no number, reads the caller's fallback (the number the library ships), named once per load; a stat the server does
 * not have, or a store that cannot be read (a unit-test JVM), reads the fallback quietly.
 */
public final class CeilingTags {

    /** The stat tag naming the stat's cap. */
    public static final String TAG = "ZigCeiling";

    /**
     * One stat's cap as read off one loaded asset: null when its file names none; {@code named} whether a caller with
     * a fallback has said so yet for this load.
     */
    private record Read(@Nonnull EntityStatType asset, @Nullable Double value, @Nonnull AtomicBoolean named) {
    }

    /** By stat id as the caller names it. */
    private static final Map<String, Read> READS = new ConcurrentHashMap<>();

    private CeilingTags() {
    }

    /**
     * The cap {@code statId}'s file names in its {@value #TAG} tag, else {@code fallback}. Any thread; never throws.
     */
    public static double ceilingOf(@Nullable String statId, double fallback) {
        Double owner = StatCeilings.ownerCeiling(statId);
        if (owner != null) {
            return owner;
        }
        Read read = readOf(statId);
        if (read == null) {
            return fallback;
        }
        if (read.value() == null) {
            if (read.named().compareAndSet(false, true)) {
                SafeLog.warn("[stats] the stat '" + statId + "' writes no " + TAG + " tag with a number in its file, so"
                        + " its cap reads the library's " + fallback);
            }
            return fallback;
        }
        return read.value();
    }

    /**
     * The cap {@code statId}'s file names in its {@value #TAG} tag, or null when it names none (or the server has no
     * such stat): for a reader that holds a stat at a cap only where its file writes one (an effect family's added
     * seconds), so a stat with no cap reads whole and nothing is named. Any thread; never throws.
     */
    @Nullable
    public static Double writtenCeiling(@Nullable String statId) {
        Double owner = StatCeilings.ownerCeiling(statId);
        if (owner != null) {
            return owner;
        }
        Read read = readOf(statId);
        return read == null ? null : read.value();
    }

    /**
     * The cap {@code statId}'s own file names, with no owner word over it (what the Stat Ceilings screen shows as its
     * Default); null when it names none. Any thread; never throws.
     */
    @Nullable
    public static Double tagCeiling(@Nullable String statId) {
        Read read = readOf(statId);
        return read == null ? null : read.value();
    }

    /** Does the loaded stat {@code type} write a {@value #TAG} tag? */
    static boolean tagged(@Nonnull EntityStatType type) {
        try {
            AssetExtraInfo.Data data = EntityStatType.CODEC.getData(type);
            Map<String, String[]> tags = data == null ? null : data.getRawTags();
            return tags != null && tags.containsKey(TAG);
        } catch (Throwable t) {
            return false;
        }
    }

    /** {@code statId}'s read off its loaded asset, kept until that stat loads again; null when it is not loaded. */
    @Nullable
    private static Read readOf(@Nullable String statId) {
        if (statId == null || statId.isBlank()) {
            return null;
        }
        int index = StatIndexCache.resolve(statId);
        if (index == StatIndexCache.UNRESOLVED) {
            return null;
        }
        EntityStatType type;
        try {
            type = EntityStatType.getAssetMap().getAsset(index);
        } catch (Throwable t) {
            return null;
        }
        if (type == null) {
            return null;
        }
        Read read = READS.get(statId);
        if (read != null && read.asset() == type) {
            return read;
        }
        Read fresh = new Read(type, readOff(type), new AtomicBoolean());
        READS.put(statId, fresh);
        return fresh;
    }

    /** {@code type}'s cap as its tags name it, or null for none. */
    @Nullable
    private static Double readOff(@Nonnull EntityStatType type) {
        try {
            AssetExtraInfo.Data data = EntityStatType.CODEC.getData(type);
            return read(data == null ? null : data.getRawTags());
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * The cap {@code rawTags} names under {@value #TAG}: its last value that is not blank, read as a number; null when
     * none is written, or that value is no finite number. Pure.
     */
    @Nullable
    static Double read(@Nullable Map<String, String[]> rawTags) {
        String[] values = rawTags == null ? null : rawTags.get(TAG);
        if (values == null) {
            return null;
        }
        for (int i = values.length - 1; i >= 0; i--) {
            String value = values[i];
            if (value == null || value.isBlank()) {
                continue;
            }
            try {
                double number = Double.parseDouble(value.trim());
                return Double.isFinite(number) ? number : null;
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }
}
