package com.ziggfreed.common.track.lamp;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.ziggfreed.common.asset.EditorPick;
import com.ziggfreed.common.command.ListArgs;
import com.ziggfreed.common.instance.reward.InstanceReward;
import com.ziggfreed.common.loot.reward.RewardChip;
import com.ziggfreed.common.loot.reward.RewardChips;
import com.ziggfreed.common.loot.reward.RewardHandler;
import com.ziggfreed.common.loot.reward.RewardKindRegistry;
import com.ziggfreed.common.loot.reward.RewardParam;
import com.ziggfreed.common.loot.reward.RewardParams;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.track.TrackBootstrap;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.boost.BoostAsset;
import com.ziggfreed.common.track.boost.BoostConfig;
import com.ziggfreed.common.track.boost.BoostText;
import com.ziggfreed.common.track.command.ZigTrackCommand;
import com.ziggfreed.common.track.price.TrackPriceAsset;
import com.ziggfreed.common.track.price.TrackPricing;

/**
 * The reward kind that hands a lamp (R618's lamp: one-off content's XP the player points at a track of their choice):
 * {@code {"Kind": "Track_Lamp", "Params": {"Price": "Quest", "Level": 30, "Picks": 2, "Category": "Gathering"}}}.
 * {@code Price}, {@code Minutes}, {@code Level} and {@code MaxLevel} price each pick as a Track reward does, but when
 * the lamp is used, at the level of the track it goes to; {@code Picks} different tracks each paid in full;
 * {@code Tracks} (ids split by commas) or {@code Category} (several split by commas) the tracks it may go to (every
 * track without either), never one {@code Except} names (ids split by commas); {@code MinLevel} the level a track must
 * stand at to be picked; {@code Count} how many lamps. {@code Boost} (with an optional {@code Percent} and
 * {@code Seconds}) hands a boost lamp instead: each pick starts that boost on the track picked.
 * UNPREFIXED because the library owns the lamp behind it, and registered once into the shared vocabulary, so every
 * site that pays a reward pays it, each a Claim (M428): the lamp is handed over when the player collects it.
 *
 * <p>It hands the lamp the way any pickup lands ({@link TrackLamps#give}). With no live player it fails, and
 * {@link #retryCommand} answers the {@code /zigtrack lamp} line a Claim keeps beside the reward. A lamp kept in a
 * Claim carries its minutes as its own ({@link #stamp}), which is the amount a Claim scaled before it pays reads
 * ({@link #scalableRetryCommand}): a diminished repeat payout hands a lamp of the share it shows, never the whole lamp
 * on a coin flip (R1148).
 */
public final class TrackLampRewardKind implements RewardHandler {

    /** The kind id content writes. */
    public static final String KIND = "Track_Lamp";

    /** Who this registration is attributed to. */
    public static final String OWNER = "ziggfreedcommon";

    /** What a hand-over's overflow says it came from. */
    static final String SOURCE = "track-lamp";

    static final String PARAM_PICKS = "picks";
    static final String PARAM_TRACKS = "tracks";
    static final String PARAM_CATEGORY = "category";
    static final String PARAM_MIN_LEVEL = "minlevel";
    static final String PARAM_COUNT = "count";
    static final String PARAM_EXCEPT = "except";
    static final String PARAM_BOOST = "boost";
    static final String PARAM_PERCENT = "percent";
    static final String PARAM_SECONDS = "seconds";

    private TrackLampRewardKind() {
    }

    /** Register the kind into {@code kinds}, with the parameters the Asset Editor shows for it. */
    public static void registerInto(@Nonnull RewardKindRegistry kinds) {
        kinds.register(KIND, OWNER, new TrackLampRewardKind());
        kinds.describe(KIND, RewardParams.of("Hands the player a lamp: minutes of play they put into tracks of "
                        + "their choice when they use it, each priced at their level on the track they pick.",
                RewardParam.text("Price", "A row of the XP price table, by id: how many minutes each pick pays.")
                        .withPick(EditorPick.asset(TrackPriceAsset.class)),
                RewardParam.number("Minutes", "Minutes of play each pick pays, over the price row's."),
                RewardParam.integer("Level", "Price each pick at this level whatever the track's, over the row's."),
                RewardParam.integer("MaxLevel", "Price each pick at the player's level, never above this one."),
                RewardParam.integer("Picks", "How many different tracks the player picks, each paid in full. 1 "
                        + "when left out."),
                RewardParam.text("Tracks", "The tracks it may go to, by id, split by commas. Leave it out for "
                        + "every track of the Category.").withPick(EditorPick.list(TrackBootstrap.TRACKS_DATA_SET)),
                RewardParam.text("Category", "With no Tracks, every track of this category, several split by "
                        + "commas. Leave it out for every track."),
                RewardParam.integer("MinLevel", "The level a track must stand at to be picked."),
                RewardParam.text("Except", "Tracks it may never go to, by id, split by commas. On a track's Unlocks "
                        + "{Track} names the paying track, so the lamp goes elsewhere.")
                        .withPick(EditorPick.list(TrackBootstrap.TRACKS_DATA_SET)),
                RewardParam.text("Boost", "A boost, by id: hands a boost lamp instead, each pick starting this "
                        + "boost on the track picked.").withPick(EditorPick.asset(BoostAsset.class)),
                RewardParam.number("Percent", "With a Boost: how much it lifts, in percent. Leave it out for the "
                        + "boost's own."),
                RewardParam.integer("Seconds", "With a Boost: how long it runs, in seconds. Leave it out for the "
                        + "boost's own."),
                RewardParam.integer("Count", "How many lamps. 1 when left out.")));
    }

    /** How a lamp reads in a reward list, for {@code RewardChips.contribute}. */
    @Nonnull
    public static RewardChips.Source chips() {
        return TrackLampRewardKind::chipFor;
    }

    /**
     * "A Practice Lamp: XP worth 15 minutes of play at your level, wherever you choose" (in each of its places, for a
     * lamp of several picks), as a Track reward priced in minutes reads, beside the lamp item's own icon, the minutes a
     * typed number; null for another kind or a lamp paying nothing.
     */
    @Nullable
    public static RewardChip chipFor(@Nonnull RewardSpec spec) {
        if (!KIND.equalsIgnoreCase(spec.kind())) {
            return null;
        }
        TrackLamp lamp = lampOf(spec);
        if (lamp.startsBoost()) {
            BoostAsset boost = BoostConfig.getInstance().live(lamp.boost());
            return boost == null ? null : RewardChip.of(TrackLamp.BOOST_ITEM_ID, TrackText.line("lamp.boost.reward",
                    lamp.percentOf(boost), BoostText.duration(lamp.secondsOf(boost) * 1000L), lamp.picks()));
        }
        double minutes = lamp.priced().minutes();
        return lamp.pays() && minutes > 0.0 ? RewardChip.of(TrackLamp.ITEM_ID,
                TrackText.line(lamp.picks() > 1 ? "lamp.reward" : "lamp.reward.one", minutes, lamp.picks())) : null;
    }

    /** The lamp {@code spec} hands. */
    @Nonnull
    public static TrackLamp lampOf(@Nonnull RewardSpec spec) {
        TrackPricing.Priced own = TrackPricing.of(spec);
        Double minutes = written(spec, TrackPricing.PARAM_MINUTES) ? spec.doubleParam(TrackPricing.PARAM_MINUTES, 0.0)
                : null;
        Integer level = written(spec, TrackPricing.PARAM_LEVEL) && own != null ? own.level() : null;
        Integer maxLevel = written(spec, TrackPricing.PARAM_MAX_LEVEL) && own != null ? own.maxLevel() : null;
        Double percent = written(spec, PARAM_PERCENT) ? spec.doubleParam(PARAM_PERCENT, 0.0) : null;
        Long seconds = written(spec, PARAM_SECONDS) ? spec.longParam(PARAM_SECONDS, 0L) : null;
        return new TrackLamp(spec.param(TrackPricing.PARAM_PRICE), minutes, level, maxLevel,
                (int) spec.longParam(PARAM_PICKS, 1L), ids(spec.param(PARAM_TRACKS)), spec.param(PARAM_CATEGORY),
                (int) spec.longParam(PARAM_MIN_LEVEL, 1L), ids(spec.param(PARAM_EXCEPT)), spec.param(PARAM_BOOST),
                percent, seconds);
    }

    /** {@code written} split by commas; empty for none. */
    @Nonnull
    private static List<String> ids(@Nullable String written) {
        List<String> out = new ArrayList<>();
        if (written != null) {
            for (String id : written.split(",")) {
                out.add(id);
            }
        }
        return out;
    }

    private static boolean written(@Nonnull RewardSpec spec, @Nonnull String param) {
        String value = spec.param(param);
        return value != null && !value.isBlank();
    }

    @Override
    public void grant(@Nonnull RewardSpec spec, @Nonnull Subject subject) throws Exception {
        grant(spec, subject, KIND, ignored -> {
        });
    }

    @Override
    public void grant(@Nonnull RewardSpec spec, @Nonnull Subject subject, @Nonnull String sourceId) throws Exception {
        grant(spec, subject, sourceId, ignored -> {
        });
    }

    @Override
    public void grant(@Nonnull RewardSpec spec, @Nonnull Subject subject, @Nonnull String sourceId,
            @Nonnull Consumer<RewardSpec> receipt) throws Exception {
        TrackLamp lamp = lampOf(spec);
        if (!lamp.pays()) {
            throw new IllegalStateException("a reward of kind '" + KIND + "' needs a 'Price', 'Minutes' or 'Boost'");
        }
        int count = (int) Math.max(1L, spec.longParam(PARAM_COUNT, 1L));
        if (TrackLamps.give(subject, lamp, count, SOURCE) <= 0) {
            throw new IllegalStateException("no lamp could be handed to " + subject.name());
        }
        receipt.accept(spec);
    }

    /**
     * The lamp as it is kept when earned: the minutes its price row pays written in as its own {@code Minutes}, so
     * the Claim keeping it reads them as its amount and a share of it is a lamp of that share
     * ({@link #scalableRetryCommand}). As it was when it writes its own minutes, names no row, or its row pays
     * nothing. The lamp is still priced when used, at the level of the track it goes to.
     */
    @Override
    @Nonnull
    public RewardSpec stamp(@Nonnull RewardSpec spec, @Nonnull Subject subject) {
        if (!KIND.equalsIgnoreCase(spec.kind()) || written(spec, TrackPricing.PARAM_MINUTES)
                || !written(spec, TrackPricing.PARAM_PRICE)) {
            return spec;
        }
        double minutes = TrackPricing.resolve(spec.param(TrackPricing.PARAM_PRICE), null, null, null).minutes();
        return minutes > 0.0 ? spec.with(TrackPricing.PARAM_MINUTES, number(minutes)) : spec;
    }

    @Override
    @Nullable
    public String retryCommand(@Nonnull RewardSpec spec, @Nonnull Subject subject, @Nonnull String sourceId) {
        TrackLamp lamp = lampOf(spec);
        return lamp.pays() ? line(lamp, spec, subject, lamp.minutes() == null ? null : number(lamp.minutes())) : null;
    }

    /**
     * The replay line with its minutes left as {@code {amount}}, so a Claim scaled before it pays (a diminished repeat
     * clear) hands a lamp of the minutes it shows. Null for a lamp that writes no minutes of its own (one earned
     * before {@link #stamp} could write them in), which then replays whole. A Claim reads its amount whole, so a lamp
     * of fractional minutes (a row an owner wrote so) fills this line to other than its replay line, and the deferral
     * keeps the replay line: that lamp is kept or dropped whole on a diminished Claim.
     */
    @Override
    @Nullable
    public String scalableRetryCommand(@Nonnull RewardSpec spec, @Nonnull Subject subject,
            @Nonnull String sourceId) {
        TrackLamp lamp = lampOf(spec);
        return lamp.pays() && lamp.minutes() != null
                ? line(lamp, spec, subject, InstanceReward.AMOUNT_PLACEHOLDER) : null;
    }

    /** The one spelling of the {@code /zigtrack lamp} line, {@code minutes} as given (a number or a placeholder). */
    @Nonnull
    private static String line(@Nonnull TrackLamp lamp, @Nonnull RewardSpec spec, @Nonnull Subject subject,
            @Nullable String minutes) {
        StringBuilder line = new StringBuilder(ZigTrackCommand.FAMILY + " " + ZigTrackCommand.LAMP + " --player="
                + subject.name());
        append(line, "price", lamp.price());
        append(line, "minutes", minutes);
        append(line, "level", lamp.level() == null ? null : Integer.toString(lamp.level()));
        append(line, "maxlevel", lamp.maxLevel() == null ? null : Integer.toString(lamp.maxLevel()));
        append(line, "picks", lamp.picks() > 1 ? Integer.toString(lamp.picks()) : null);
        append(line, "tracks", lamp.tracks().isEmpty() ? null : String.join(",", lamp.tracks()));
        append(line, "category", lamp.category());
        append(line, "minlevel", lamp.minLevel() > 1 ? Integer.toString(lamp.minLevel()) : null);
        append(line, "except", lamp.except().isEmpty() ? null : String.join(",", lamp.except()));
        append(line, "boost", lamp.boost());
        append(line, "percent", lamp.boostPercent() == null ? null : number(lamp.boostPercent()));
        append(line, "seconds", lamp.boostSeconds() == null ? null : Long.toString(lamp.boostSeconds()));
        long count = spec.longParam(PARAM_COUNT, 1L);
        append(line, "quantity", count > 1 ? Long.toString(count) : null);
        return line.toString();
    }

    private static void append(@Nonnull StringBuilder line, @Nonnull String arg, @Nullable String value) {
        if (value != null && !value.isBlank()) {
            line.append(" --").append(arg).append('=').append(ListArgs.quoted(value.trim()));
        }
    }

    /**
     * Minutes as a line and a stamped lamp write them: a whole number without a decimal point, so a Claim's amount
     * (read whole) fills the scalable line to exactly the line it replays; a fraction as it is.
     */
    @Nonnull
    static String number(double minutes) {
        return minutes == Math.rint(minutes) && Math.abs(minutes) < 1.0e15 ? Long.toString((long) minutes)
                : Double.toString(minutes);
    }
}
