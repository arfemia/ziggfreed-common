package com.ziggfreed.common.track.gain;

import java.nio.file.Path;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BiFunction;
import java.util.function.Function;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.HytaleServer;
import com.hypixel.hytale.server.core.modules.i18n.I18nModule;
import com.ziggfreed.common.asset.AssetStoreWriter;
import com.ziggfreed.common.i18n.ContentKeys;
import com.ziggfreed.common.i18n.GeneratedLangPack;
import com.ziggfreed.common.i18n.LangCatalog;
import com.ziggfreed.common.i18n.ShippedLocales;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.OwnerFiles;
import com.ziggfreed.common.util.SafeLog;

/**
 * The words of every made gain stat ({@link TrackGainStatTypes}): its native item-tooltip row
 * {@code client.itemTooltip.stats.TrackGain_<Track>}, the one label an item's tooltip, a track's tree page and a stat
 * list read a stat by, written from the track's own name in every locale that name or its pattern reads in, so no
 * track needs a lang row of its own. The pattern is a lang key with {@code {track}} for the track's name and
 * {@code {value}} for the number: the one the track's file names in its native tag {@value #PATTERN_TAG} (inherited
 * from its {@code Parent}, so one tag on a parent track serves every track under it), else
 * {@code ziggfreedcommon.track.gain_stat.<category>} for its category when that key is loaded (a reputation's
 * {@code gain_stat.reputation}), else {@code ziggfreedcommon.track.gain_stat}.
 *
 * <p>A row another pack already defines stands (the engine keeps a key's first words, and a second, different one only
 * warns), so a pack names its own track's stat its own way by shipping the row. A track with no track file (a module's
 * roster id alone) gets no row. The rows are a generated language pack (zc-core's {@link GeneratedLangPack}: an
 * immutable zip beside the owner files), built once at boot when every pack's words and every module's tracks are in,
 * and again when a track arrives later, always on the asset writer's thread; a row the server already loaded keeps its
 * first words until a restart, and a new one reaches a player at their next join.
 */
@Internal
public final class TrackGainStatLabels {

    /** The native tag a track names its gain stat's label pattern in: a full lang key. */
    public static final String PATTERN_TAG = "ZigGainStatLabel";

    /** The library's own pattern, and the prefix of a category's. */
    public static final String PATTERN_KEY = "ziggfreedcommon.track.gain_stat";

    /** The pattern when no catalogue holds one (a unit JVM). */
    static final String FALLBACK_PATTERN = "{track} Bonus XP: {value}%";

    /** The locales a row is written in: the ones the family ships its words in, English first. */
    static final List<String> LOCALES = ShippedLocales.CODES;

    /** The file the rows are written into, which is their namespace: the game's own item-tooltip rows live there. */
    static final String LANG_FILE = "client.lang";

    /** A row's entry key before the stat id. */
    static final String ROW_PREFIX = "itemTooltip.stats.";

    private static final String GROUP = "Ziggfreed";
    private static final String NAME = "ZiggfreedCommonGainStatLabels";
    private static final String VERSION = "1.0.0";
    private static final String DESCRIPTION = "Each track's own gain stat named on item tooltips, from the track's name.";

    private static final Path STAGING = OwnerFiles.DIRECTORY.resolve("gain-stat-labels");
    private static final Path ZIP = OwnerFiles.DIRECTORY.resolve("gain-stat-labels.zip");

    private static final String LOG_TAG = "track";

    /** Every full row key this pack gave the catalogue this session, with its English words. */
    private static final Map<String, String> REGISTERED = new HashMap<>();

    private TrackGainStatLabels() {
    }

    /** Build and register the rows again on the asset writer's thread. Never throws. */
    public static void rebuild() {
        try {
            AssetStoreWriter.offThread("track gain stat labels", TrackGainStatLabels::rebuildNow);
        } catch (Throwable t) {
            SafeLog.warn("[" + LOG_TAG + "] the gain stats' tooltip rows could not be rebuilt", t);
        }
    }

    /**
     * {@code pattern} with {@code {track}} replaced by {@code name}; {@code {value}} kept for the client to fill.
     * Pure.
     */
    @Nonnull
    static String row(@Nonnull String pattern, @Nonnull String name) {
        return pattern.replace("{track}", name);
    }

    /**
     * Every row for {@code statIds} in every locale, by locale then entry key: {@code track} answers each stat's track
     * (null for none: no row), {@code words} a full lang key's words in a locale (null when none), {@code taken} whether
     * another pack defines a full row key already. English always, another locale only where its row reads otherwise.
     * Pure over its arguments.
     */
    @Nonnull
    static Map<String, Map<String, String>> rows(@Nonnull List<String> statIds,
            @Nonnull Function<String, TrackAsset> track,
            @Nonnull BiFunction<String, String, String> words, @Nonnull Predicate<String> taken) {
        Map<String, Map<String, String>> out = new LinkedHashMap<>();
        for (String locale : LOCALES) {
            out.put(locale, new LinkedHashMap<>());
        }
        for (String statId : statIds) {
            String trackId = statId.substring(TrackGainStats.STAT_PREFIX.length());
            TrackAsset asset = track.apply(trackId);
            String entry = ROW_PREFIX + statId;
            if (asset == null || taken.test(GeneratedLangPack.storedKey(LANG_FILE, entry))) {
                continue;
            }
            String english = null;
            for (String locale : LOCALES) {
                String text = row(patternIn(asset, locale, words), nameIn(asset, trackId, locale, words));
                if (english == null) {
                    english = text;
                    out.get(locale).put(entry, text);
                } else if (!english.equals(text)) {
                    out.get(locale).put(entry, text);
                }
            }
        }
        return out;
    }

    /** The track's pattern in {@code locale}: its tag's key, else its category's, else the library's. */
    @Nonnull
    static String patternIn(@Nonnull TrackAsset asset, @Nonnull String locale,
            @Nonnull BiFunction<String, String, String> words) {
        for (String key : asset.tagValues(PATTERN_TAG)) {
            String pattern = words.apply(locale, key);
            if (pattern != null && !pattern.isBlank()) {
                return pattern;
            }
        }
        String category = asset.category();
        if (category != null) {
            String pattern = words.apply(locale, PATTERN_KEY + "." + category.toLowerCase(Locale.ROOT));
            if (pattern != null && !pattern.isBlank()) {
                return pattern;
            }
        }
        String pattern = words.apply(locale, PATTERN_KEY);
        return pattern != null && !pattern.isBlank() ? pattern : FALLBACK_PATTERN;
    }

    /** The track's name in {@code locale}: its title key's words, else its file's display name, else its id. */
    @Nonnull
    static String nameIn(@Nonnull TrackAsset asset, @Nonnull String trackId, @Nonnull String locale,
            @Nonnull BiFunction<String, String, String> words) {
        String key = asset.titleKey();
        if (key != null) {
            String name = words.apply(locale, key);
            if (name != null && !name.isBlank()) {
                return name;
            }
        }
        ContentTextAsset text = asset.getText();
        String display = text == null ? null : text.getDisplayName();
        return display != null && !display.isBlank() ? display.trim() : trackId;
    }

    /** The rows built from what is loaded now, written, zipped and registered. The asset writer's thread. */
    private static void rebuildNow() {
        List<String> made = TrackGainStatTypes.made();
        Map<String, Map<String, String>> rows;
        synchronized (REGISTERED) {
            rows = rows(made, id -> TrackConfig.getInstance().resolve(id), TrackGainStatLabels::words,
                    full -> !REGISTERED.containsKey(full) && LangCatalog.has(full));
            // A row the catalogue already holds from this pack keeps its first words, so a rebuild never redefines it.
            for (Map.Entry<String, Map<String, String>> locale : rows.entrySet()) {
                if ("en-US".equals(locale.getKey())) {
                    locale.getValue().replaceAll((entry, text) -> REGISTERED.getOrDefault(
                            GeneratedLangPack.storedKey(LANG_FILE, entry), text));
                }
            }
        }
        if (rows.get("en-US").isEmpty()) {
            return;
        }
        try {
            GeneratedLangPack.writeLocaleFiles(STAGING, LANG_FILE, rows, header());
        } catch (Throwable t) {
            SafeLog.warn("[" + LOG_TAG + "] the gain stats' tooltip rows could not be written to " + STAGING, t);
            return;
        }
        if (!GeneratedLangPack.registerZipPack(STAGING, ZIP, GROUP, NAME, VERSION, DESCRIPTION)) {
            SafeLog.warn("[" + LOG_TAG + "] the gain stats' tooltip rows (" + ZIP + ") could not be registered, so an "
                    + "item naming one shows its stat id");
            return;
        }
        synchronized (REGISTERED) {
            for (Map.Entry<String, String> row : rows.get("en-US").entrySet()) {
                REGISTERED.putIfAbsent(GeneratedLangPack.storedKey(LANG_FILE, row.getKey()), row.getValue());
            }
        }
        SafeLog.info("[" + LOG_TAG + "] the tooltip rows of " + rows.get("en-US").size() + " track gain stat(s) "
                + "registered (" + ZIP + ")");
    }

    /** A full or authored lang key's words in {@code locale}, or null when none is loaded. */
    @Nullable
    private static String words(@Nonnull String locale, @Nonnull String key) {
        try {
            I18nModule i18n = I18nModule.get();
            if (i18n == null) {
                return "en-US".equals(locale) ? LangCatalog.value(ContentKeys.resolved(key)) : null;
            }
            return i18n.getMessage(locale, ContentKeys.resolved(key));
        } catch (Throwable t) {
            return null;
        }
    }

    /**
     * At the library's shutdown: let the engine go of the zip on a plugin unload, so the next load can rebuild it;
     * never on a server stop, when the engine closes every pack itself.
     */
    public static void release() {
        try {
            if (!HytaleServer.get().isShuttingDown()) {
                GeneratedLangPack.unregisterZipPack(GROUP, NAME);
            }
        } catch (Throwable t) {
            SafeLog.fine("[" + LOG_TAG + "] gain stat label pack release: " + t.getMessage());
        }
    }

    @Nonnull
    private static String header() {
        return "Each track's own gain stat (TrackGain_<Track>) named on item tooltips, from the track's name.\n"
                + "The server writes this file at every start, so edit nothing here: to name one your own way,\n"
                + "ship the same key in your pack's client.lang (the first definition of a key wins), or point\n"
                + "the track at a pattern of yours with its ZigGainStatLabel tag.";
    }
}
