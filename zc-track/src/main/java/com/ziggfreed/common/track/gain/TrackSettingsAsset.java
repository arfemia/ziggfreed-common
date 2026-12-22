package com.ziggfreed.common.track.gain;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.asset.AbstractKeyedAssetConfig;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.asset.OwnerLayerReader;
import com.ziggfreed.common.progress.asset.GeneratorRows;
import com.ziggfreed.common.track.source.TrackSources;
import com.ziggfreed.common.util.OwnerFiles;

/**
 * The server's one word on how every track's gains are paid, beside what each track's own file says: when a player
 * counts as idle ({@code Idle.Minutes}), after which the {@value GainFactors#IDLE} factor pays a track naming it
 * nothing; whether a moment several sources of one exclusive group match pays every match or only the best
 * ({@code Sources.EveryMatch}, a source's own winning); and how a prestige rank looks on every track ({@code Prestige}:
 * its colour, the nameplate mark, how many ranks earn a title). The FILE NAME is the record's id, and the record every
 * gain reads is {@value #SHARED_ID}.
 *
 * <p>Authored at {@code Server/ZiggfreedCommon/TrackSettings/Default.json}, which this library ships; a pack's same-id
 * file wins by pack order, and the owner layer is {@code mods/ziggfreedcommon/track-settings.json} (the owner menu's
 * Track Settings screen writes it):
 * <pre>{@code
 * { "Default": { "Idle": { "Minutes": 20 } } }
 * }</pre>
 */
public final class TrackSettingsAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, TrackSettingsAsset>> {

    /** Where these are authored. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/TrackSettings";

    /** The id of the record every gain reads (the file is {@code Default.json}; ids fold lower-case). */
    public static final String SHARED_ID = "default";

    /** The owner file. */
    public static final String FILE = "track-settings.json";

    /** The file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDING = "ziggfreedcommon/" + FILE;

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable protected Idle idle;
    @Nullable protected Sources sources;
    @Nullable protected Prestige prestige;
    @Nullable protected Fusion fusion;
    @Nullable protected GainStats gainStats;

    public static final AssetBuilderCodec<String, TrackSettingsAsset> CODEC = AssetBuilderCodec.builder(
                    TrackSettingsAsset.class,
                    TrackSettingsAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Idle", Idle.CODEC, false),
                    (a, v) -> a.idle = v, a -> a.idle, (a, p) -> a.idle = p.idle)
            .documentation("When a player counts as idle: after this long without moving, looking around or using "
                    + "anything, every track whose Gain.Factors names Idle (every track that writes no Factors "
                    + "list does) pays them nothing, until they move again.").add()
            .appendInherited(new KeyedCodec<>("Sources", Sources.CODEC, false),
                    (a, v) -> a.sources = v, a -> a.sources, (a, p) -> a.sources = p.sources)
            .documentation("How the track sources pay a moment several of them match: the default for every "
                    + "source in an Exclusive group that writes no EveryMatch of its own.").add()
            .appendInherited(new KeyedCodec<>("Prestige", Prestige.CODEC, false),
                    (a, v) -> a.prestige = v, a -> a.prestige, (a, p) -> a.prestige = p.prestige)
            .documentation("How a prestige rank looks wherever it is shown, the same for every track: its colour, "
                    + "the mark beside a player's name on their nameplate, and how many ranks of a track earn a "
                    + "title of their own. Whether and how often a track prestiges is the track's own Prestige "
                    + "group.").add()
            .appendInherited(new KeyedCodec<>("Fusion", Fusion.CODEC, false),
                    (a, v) -> a.fusion = v, a -> a.fusion, (a, p) -> a.fusion = p.fusion)
            .documentation("Fusion slots, the same for every track: each prestige rank a player earns opens slots "
                    + "where two abilities they know become one on one button. Whether fusions exist, whether any "
                    + "two abilities may be fused or only the pairs a Fusions file names, how much more the fused "
                    + "cast costs and waits than the larger of its two parts, and how long the second part waits "
                    + "after the first.").add()
            .appendInherited(new KeyedCodec<>("GainStats", GainStats.CODEC, false),
                    (a, v) -> a.gainStats = v, a -> a.gainStats, (a, p) -> a.gainStats = p.gainStats)
            .documentation("The one shape of every track's own gain stat, TrackGain_<Track>: the library makes that "
                    + "stat for every track and every reputation from this group, with no stat file per track, so gear, "
                    + "a talent or a meal can raise one track's gains by naming it. Min is the lowest the stat can be "
                    + "taken to (-100 stops a gain, never a loss), Max what it stands at with nothing raising it, "
                    + "HideFromTooltip whether the game leaves its line off an item's tooltip. A stat file of the same "
                    + "id a pack ships wins over the one made here.")
            .add()
            .build();

    /** {@code GainStats.Min} when unwritten: a subtractive modifier can at most stop a gain. */
    public static final double DEFAULT_GAIN_STAT_MIN = -100.0;

    /** {@code GainStats.Max} when unwritten: nothing raises a track's gain on an entity that carries nothing. */
    public static final double DEFAULT_GAIN_STAT_MAX = 0.0;

    /**
     * The GainStats group: the skeleton every track's own {@code TrackGain_<Track>} stat is made from
     * ({@link TrackGainStatTypes}), its leaves the native stat's own.
     */
    public static final class GainStats {

        @Nullable protected Double min;
        @Nullable protected Double max;
        @Nullable protected Boolean hideFromTooltip;

        public static final BuilderCodec<GainStats> CODEC = BuilderCodec.builder(GainStats.class, GainStats::new)
                .appendInherited(new KeyedCodec<>("Min", Codec.DOUBLE, false),
                        (o, v) -> o.min = v, o -> o.min, (o, p) -> o.min = p.min)
                .metadata(EditorSchema.defaultValue(DEFAULT_GAIN_STAT_MIN))
                .documentation("The lowest a track's gain stat can be taken to, in percent points. -100 when "
                        + "unauthored: a subtractive modifier can at most stop a gain, never turn it into a loss.")
                .add()
                .appendInherited(new KeyedCodec<>("Max", Codec.DOUBLE, false),
                        (o, v) -> o.max = v, o -> o.max, (o, p) -> o.max = p.max)
                .metadata(EditorSchema.defaultValue(DEFAULT_GAIN_STAT_MAX))
                .documentation("What a track's gain stat stands at with nothing raising it, in percent points, for "
                        + "every player on every track (gear and talents add to it); a new entity's value starts "
                        + "there too. 0 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("HideFromTooltip", Codec.BOOLEAN, false),
                        (o, v) -> o.hideFromTooltip = v, o -> o.hideFromTooltip,
                        (o, p) -> o.hideFromTooltip = p.hideFromTooltip)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("Whether the game leaves a track's gain stat off an item's tooltip, which "
                        + "also takes it off the Your Stats page. False when unauthored: an item "
                        + "raising one track's gains says so.").add()
                .build();

        public GainStats() {
        }
    }

    /** The lowest a track's gain stat can be taken to ({@code GainStats.Min}), in percent points. */
    public double gainStatMin() {
        Double written = gainStats == null ? null : gainStats.min;
        return written == null || !Double.isFinite(written) ? DEFAULT_GAIN_STAT_MIN : written;
    }

    /** What a track's gain stat stands at with nothing raising it ({@code GainStats.Max}), never below its Min. */
    public double gainStatMax() {
        Double written = gainStats == null ? null : gainStats.max;
        double max = written == null || !Double.isFinite(written) ? DEFAULT_GAIN_STAT_MAX : written;
        return Math.max(gainStatMin(), max);
    }

    /** Does the game leave a track's gain stat off an item's tooltip ({@code GainStats.HideFromTooltip})? */
    public boolean gainStatHidden() {
        return gainStats != null && Boolean.TRUE.equals(gainStats.hideFromTooltip);
    }

    /** The extra a fused cast costs over its larger part, in percent, when {@code Fusion.CostPercent} is unwritten. */
    public static final double DEFAULT_FUSION_COST_PERCENT = 10.0;

    /** The extra a fused cast waits over its longer part, in percent, when {@code Fusion.CooldownPercent} is unwritten. */
    public static final double DEFAULT_FUSION_COOLDOWN_PERCENT = 10.0;

    /** How long the second part waits after the first, when neither the fusion nor {@code Fusion.GapMs} says. */
    public static final long DEFAULT_FUSION_GAP_MS = 500L;

    /** The Fusion group: fusion slots on every track. */
    public static final class Fusion {

        @Nullable protected Boolean enabled;
        @Nullable protected Boolean anyPair;
        @Nullable protected Double costPercent;
        @Nullable protected Double cooldownPercent;
        @Nullable protected Long gapMs;
        @Nullable protected Integer slotsPerRank;

        public static final BuilderCodec<Fusion> CODEC = BuilderCodec.builder(Fusion.class, Fusion::new)
                .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                        (o, v) -> o.enabled = v, o -> o.enabled, (o, p) -> o.enabled = p.enabled)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("Whether fusion slots exist on this server. False closes every slot and stops every "
                        + "fused cast at once, while what each player fused is kept, unread, until it is switched "
                        + "back on. True when unauthored.").add()
                .appendInherited(new KeyedCodec<>("AnyPair", Codec.BOOLEAN, false),
                        (o, v) -> o.anyPair = v, o -> o.anyPair, (o, p) -> o.anyPair = p.anyPair)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("Whether a player may fuse any two abilities they know: the plain chain, the first "
                        + "part then the second, with no fused effect. False allows only the pairs a switched-on "
                        + "Fusions file names. True when unauthored.").add()
                .appendInherited(new KeyedCodec<>("CostPercent", Codec.DOUBLE, false),
                        (o, v) -> o.costPercent = v, o -> o.costPercent, (o, p) -> o.costPercent = p.costPercent)
                .metadata(EditorSchema.defaultValue(DEFAULT_FUSION_COST_PERCENT))
                .documentation("How much more a fused cast costs than the larger cost of its two parts, in percent "
                        + "(10 is a tenth more). A fusion's own Cost.ExtraPercent wins. 10 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("CooldownPercent", Codec.DOUBLE, false),
                        (o, v) -> o.cooldownPercent = v, o -> o.cooldownPercent,
                        (o, p) -> o.cooldownPercent = p.cooldownPercent)
                .metadata(EditorSchema.defaultValue(DEFAULT_FUSION_COOLDOWN_PERCENT))
                .documentation("How much longer a fused cast waits before it can be cast again than the longer "
                        + "cooldown of its two parts, in percent. A fusion's own Cooldown.ExtraPercent wins. 10 when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("GapMs", Codec.LONG, false),
                        (o, v) -> o.gapMs = v, o -> o.gapMs, (o, p) -> o.gapMs = p.gapMs)
                .metadata(EditorSchema.defaultValue(DEFAULT_FUSION_GAP_MS))
                .documentation("How long, in milliseconds, the second part of a fused cast waits after the first, "
                        + "for every fusion that writes no GapMs of its own. 500 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("SlotsPerRank", Codec.INTEGER, false),
                        (o, v) -> o.slotsPerRank = v, o -> o.slotsPerRank, (o, p) -> o.slotsPerRank = p.slotsPerRank)
                .metadata(EditorSchema.defaultValue(1L))
                .documentation("How many fusion slots each prestige rank of a track opens. 1 when unauthored; 0 "
                        + "opens none.").add()
                .build();

        public Fusion() {
        }
    }

    /** Do fusion slots exist on this server ({@code Fusion.Enabled})? True unless written false. */
    public boolean fusionEnabled() {
        return fusion == null || fusion.enabled == null || fusion.enabled;
    }

    /** May a player fuse any two abilities they know ({@code Fusion.AnyPair})? True unless written false. */
    public boolean fusionAnyPair() {
        return fusion == null || fusion.anyPair == null || fusion.anyPair;
    }

    /** The extra a fused cast costs over its larger part, in percent, 0 or more. */
    public double fusionCostPercent() {
        Double written = fusion == null ? null : fusion.costPercent;
        return written == null || written.isNaN() ? DEFAULT_FUSION_COST_PERCENT : Math.max(0.0, written);
    }

    /** The extra a fused cast waits over its longer part, in percent, 0 or more. */
    public double fusionCooldownPercent() {
        Double written = fusion == null ? null : fusion.cooldownPercent;
        return written == null || written.isNaN() ? DEFAULT_FUSION_COOLDOWN_PERCENT : Math.max(0.0, written);
    }

    /** How long the second part waits after the first, in milliseconds, 0 or more. */
    public long fusionGapMs() {
        Long written = fusion == null ? null : fusion.gapMs;
        return written == null ? DEFAULT_FUSION_GAP_MS : Math.max(0L, written);
    }

    /** How many fusion slots each prestige rank opens, 0 or more (1 unwritten). */
    public int fusionSlotsPerRank() {
        Integer written = fusion == null ? null : fusion.slotsPerRank;
        return written == null ? 1 : Math.max(0, written);
    }

    /** The Sources group. */
    public static final class Sources {

        @Nullable protected Boolean everyMatch;
        @Nullable protected Boolean killXp;
        @Nullable protected Boolean hitXp;

        public static final BuilderCodec<Sources> CODEC = BuilderCodec.builder(Sources.class, Sources::new)
                .appendInherited(new KeyedCodec<>("EveryMatch", Codec.BOOLEAN, false),
                        (o, v) -> o.everyMatch = v, o -> o.everyMatch, (o, p) -> o.everyMatch = p.everyMatch)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("When one moment matches the rows of several sources in one Exclusive group (a log "
                        + "two tracks' sources both list): true pays every source that matches, false "
                        + "pays only the most specific match. A source's own EveryMatch wins. Unauthored means "
                        + "false.").add()
                .appendInherited(new KeyedCodec<>("KillXp", Codec.BOOLEAN, false),
                        (o, v) -> o.killXp = v, o -> o.killXp, (o, p) -> o.killXp = p.killXp)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("Whether the XP a kill pays is paid at all: false stops every source whose moment is "
                        + "a kill (the kinds the library and each mod name as kills), a pack's own included, and "
                        + "pays nothing for a kill on any track. Unauthored means true.").add()
                .appendInherited(new KeyedCodec<>("HitXp", Codec.BOOLEAN, false),
                        (o, v) -> o.hitXp = v, o -> o.hitXp, (o, p) -> o.hitXp = p.hitXp)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("Whether the XP a hit pays is paid at all: false stops every source whose moment is "
                        + "a hit (the kinds the library and each mod name as hits: a hit dealt, or taken), a "
                        + "pack's own included. Unauthored means true.").add()
                .build();

        public Sources() {
        }
    }

    /** The colour a rank is shown in when no {@code Prestige.Colours} entry reads: the kit's gold. */
    public static final String DEFAULT_PRESTIGE_COLOUR = "#e6c34a";

    /** How many ranks of a track earn a title of their own when {@code Prestige.TitleRanks} is unwritten. */
    public static final int DEFAULT_TITLE_RANKS = 10;

    /** The Prestige group: how a rank looks, the nameplate mark, and how many ranks earn a title. */
    public static final class Prestige {

        @Nullable protected Boolean enabled;
        @Nullable protected String[] colours;
        @Nullable protected Boolean nameplate;
        @Nullable protected Integer titleRanks;

        public static final BuilderCodec<Prestige> CODEC = BuilderCodec.builder(Prestige.class, Prestige::new)
                .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                        (o, v) -> o.enabled = v, o -> o.enabled, (o, p) -> o.enabled = p.enabled)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("Whether any track prestiges on this server. False stops every prestige at once, "
                        + "whatever each track's own Prestige group says, and keeps every rank already earned, its "
                        + "badge and its title. True when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Colours", Codec.STRING_ARRAY, false),
                        (o, v) -> o.colours = v, o -> o.colours, (o, p) -> o.colours = p.colours)
                .documentation("The colour each prestige rank is shown in, in rank order, each a #rrggbb: the "
                        + "first for rank 1, the second for rank 2, and the last for every rank past the list. An "
                        + "entry that is no colour reads as gold.").add()
                .appendInherited(new KeyedCodec<>("Nameplate", Codec.BOOLEAN, false),
                        (o, v) -> o.nameplate = v, o -> o.nameplate, (o, p) -> o.nameplate = p.nameplate)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("Whether a player who has prestiged shows their highest rank as a numeral beside "
                        + "their name on their nameplate (\"Name [III]\"). The game draws a nameplate in one plain "
                        + "colour, so the rank's colour shows only in menus. True when unauthored.").add()
                .appendInherited(new KeyedCodec<>("TitleRanks", Codec.INTEGER, false),
                        (o, v) -> o.titleRanks = v, o -> o.titleRanks, (o, p) -> o.titleRanks = p.titleRanks)
                .metadata(EditorSchema.defaultValue((long) DEFAULT_TITLE_RANKS))
                .documentation("How many ranks of a track earn a title of their own (a track whose Prestige.Titles "
                        + "is on): a player who prestiged it three times holds its titles for ranks 1, 2 and 3. A "
                        + "rank past this earns no further title. 10 when unauthored; 0 earns none.").add()
                .build();

        public Prestige() {
        }
    }

    /** The Idle group. */
    public static final class Idle {

        @Nullable protected Integer minutes;

        public static final BuilderCodec<Idle> CODEC = BuilderCodec.builder(Idle.class, Idle::new)
                .appendInherited(new KeyedCodec<>("Minutes", Codec.INTEGER, false),
                        (o, v) -> o.minutes = v, o -> o.minutes, (o, p) -> o.minutes = p.minutes)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("How many minutes without moving, looking around or using anything before a "
                        + "player's gains stop. 0 or unauthored never stops them.").add()
                .build();

        public Idle() {
        }
    }

    public TrackSettingsAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    /** How long, in milliseconds, before a player counts as idle; 0 when they never do. */
    public long idleMillis() {
        Integer minutes = idle == null ? null : idle.minutes;
        return minutes == null || minutes <= 0 ? 0L : minutes * 60_000L;
    }

    /**
     * Does every source in an Exclusive group that writes no {@code EveryMatch} of its own pay its match beside a
     * better one? False (only the most specific match pays) unless written.
     */
    public boolean everyMatch() {
        return sources != null && Boolean.TRUE.equals(sources.everyMatch);
    }

    /** Do the sources that pay for a kill pay at all ({@code Sources.KillXp})? True unless written false. */
    public boolean paysKillXp() {
        return sources == null || sources.killXp == null || sources.killXp;
    }

    /** Do the sources that pay for a hit pay at all ({@code Sources.HitXp})? True unless written false. */
    public boolean paysHitXp() {
        return sources == null || sources.hitXp == null || sources.hitXp;
    }

    /**
     * The colour prestige rank {@code rank} (1 for the first) is shown in, a {@code #rrggbb}: its {@code Prestige.Colours}
     * entry, the last entry for a rank past the list, else {@link #DEFAULT_PRESTIGE_COLOUR}; an entry that is no colour
     * reads as that default too.
     */
    @Nonnull
    public String prestigeColour(int rank) {
        String[] written = prestige == null ? null : prestige.colours;
        if (written == null || written.length == 0) {
            return DEFAULT_PRESTIGE_COLOUR;
        }
        String entry = written[Math.min(Math.max(1, rank), written.length) - 1];
        return isColour(entry) ? entry.trim().toLowerCase(Locale.ROOT) : DEFAULT_PRESTIGE_COLOUR;
    }

    /** Does any track prestige on this server ({@code Prestige.Enabled})? True unless written false. */
    public boolean prestigeEnabled() {
        return prestige == null || prestige.enabled == null || prestige.enabled;
    }

    /** Does a prestiged player show their highest rank on their nameplate? True unless written false. */
    public boolean prestigeNameplate() {
        return prestige == null || prestige.nameplate == null || prestige.nameplate;
    }

    /** How many ranks of a track earn a title of their own, 0 or more ({@link #DEFAULT_TITLE_RANKS} unwritten). */
    public int prestigeTitleRanks() {
        Integer written = prestige == null ? null : prestige.titleRanks;
        return written == null ? DEFAULT_TITLE_RANKS : Math.max(0, written);
    }

    /** Is {@code text} a {@code #rrggbb} colour? */
    static boolean isColour(@Nullable String text) {
        if (text == null) {
            return false;
        }
        String trimmed = text.trim();
        if (trimmed.length() != 7 || trimmed.charAt(0) != '#') {
            return false;
        }
        for (int i = 1; i < 7; i++) {
            if (Character.digit(trimmed.charAt(i), 16) < 0) {
                return false;
            }
        }
        return true;
    }

    /** The {@code defaults < pack < owner} fold, and its owner file. */
    public static final class Config extends AbstractKeyedAssetConfig<TrackSettingsAsset> {

        private static final Config INSTANCE = new Config();

        /** What a server with no record reads: every leaf unauthored (never idle). */
        private static final TrackSettingsAsset DEFAULTS = new TrackSettingsAsset();

        @Nonnull
        private static volatile Path directory = OwnerFiles.DIRECTORY;

        /** The prestige switch the generated families were last written under: on, as an unwritten server reads. */
        private static volatile boolean prestigeWritten = true;

        private Config() {
        }

        @Nonnull
        public static Config getInstance() {
            return INSTANCE;
        }

        // A fold may move the gain stats' shape (GainStats), so the made stats are written again where it moved.
        @Override
        public synchronized void mergePackLayer(@Nonnull Map<String, TrackSettingsAsset> layer) {
            super.mergePackLayer(layer);
            GainPlans.invalidateAll();
            TrackSources.invalidate();
            TrackGainStatTypes.refresh();
        }

        @Override
        public synchronized void mergeOwnerLayer(@Nonnull Map<String, TrackSettingsAsset> layer) {
            super.mergeOwnerLayer(layer);
            GainPlans.invalidateAll();
            TrackSources.invalidate();
            TrackGainStatTypes.refresh();
        }

        /** The folded record every gain reads, or the defaults when no layer authored one. */
        @Nonnull
        public TrackSettingsAsset settings() {
            return resolveOrDefault(SHARED_ID, DEFAULTS);
        }

        /** Point the owner file at another directory (a test, or a consumer with its own data dir). */
        public static void setDirectory(@Nonnull Path dir) {
            directory = dir;
        }

        /** Where the owner's file lives right now. */
        @Nonnull
        public static Path file() {
            return directory.resolve(FILE);
        }

        /**
         * (Re)read {@code track-settings.json} into the fold's owner layer; run after every pack fold too. When the
         * server's prestige switch ({@link TrackSettingsAsset#prestigeEnabled}) has moved since the generated
         * families were last written, they are written again, so a family over the tracks a player can prestige (a
         * shop's prestige offers, {@code TrackAsset.prestigeReachable}) follows it with no restart.
         */
        public static void reloadOwnerLayer() {
            OwnerLayerReader.apply("track", file(), TrackSettingsAsset.class, CODEC, INSTANCE, "track settings");
            boolean prestige = INSTANCE.settings().prestigeEnabled();
            if (prestige != prestigeWritten) {
                prestigeWritten = prestige;
                GeneratorRows.refoldAll();
            }
        }
    }
}
