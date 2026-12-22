package com.ziggfreed.common.track.gain;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.stats.condition.Act;
import com.ziggfreed.common.stats.condition.ActCondition;
import com.ziggfreed.common.stats.condition.ActConditions;
import com.ziggfreed.common.stats.condition.ActShare;
import com.ziggfreed.common.stats.condition.ActWords;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.asset.TrackCategoryConfig;
import com.ziggfreed.common.track.asset.TrackConfig;
import com.ziggfreed.common.util.Internal;

/**
 * An act condition ({@link ActCondition}) that holds only on a gain its holder earns on one of its {@code Tracks}, or
 * on any track of one of its {@code Categories} ({@link GainAct}), and never as the holder stands, whatever its
 * {@code Inverse} says. Registered into the engine's entity condition map as {@value #TYPE_NAME}. A grant of
 * {@code TrackGain} bound {@code While} it raises only that track's gains, read by the gain pipeline's {@code Bonus}
 * factor beside the stats it already reads and held under the same cap; a reputation's gain reads
 * {@code CategoryGain_Reputation} bound the same way at its one writer. "More of one track" is that track's own made
 * {@code TrackGain_<Track>} stat ({@link TrackGainStatTypes}); this condition is for a grant whose tracks are several,
 * a category's, or every one but some ({@code Inverse}), on the shared stat. {@code Inverse} turns the gain's answer
 * around: every gain but the ones it names. A gain to a player who is not in a world (an award while offline) has no
 * player to read, so no stat counts on it, bound or not.
 *
 * <pre>{@code
 * { "Kind": "Stat", "Stat": "TrackGain", "Add": 10, "While": [ { "Id": "ZigOnGain", "Tracks": [ "Zc_Track_Example" ] } ] }
 * { "Kind": "Stat", "Stat": "TrackGain", "Add": 5, "While": [ { "Id": "ZigOnGain", "Categories": [ "Gathering" ] } ] }
 * }</pre>
 */
@Internal
public final class ZigOnGainCondition extends Condition implements ActCondition {

    /** The authored {@code "Id"} name. */
    public static final String TYPE_NAME = "ZigOnGain";

    @Nullable
    private String[] tracks;

    @Nullable
    private String[] categories;

    @Nullable
    private ActShare shared;

    /** {@link #tracks} and {@link #categories} lower-cased, trimmed, blanks dropped, on the first read. */
    @Nullable
    private volatile List<String> trackKeys;

    @Nullable
    private volatile List<String> categoryKeys;

    private static final class Holder {
        static final BuilderCodec<ZigOnGainCondition> CODEC = BuilderCodec.builder(
                        ZigOnGainCondition.class, ZigOnGainCondition::new, Condition.BASE_CODEC)
                .documentation("Holds only on a gain its holder earns on one of these tracks or categories, never as "
                        + "the holder stands: a TrackGain grant bound While it raises those gains alone. Inverse: "
                        + "every gain but these.")
                .append(new KeyedCodec<>("Tracks", Codec.STRING_ARRAY, false), (c, v) -> c.tracks = v, c -> c.tracks)
                .documentation("Track ids (Tracks file names), any of which counts, matched without regard to case.")
                .add()
                .append(new KeyedCodec<>("Categories", Codec.STRING_ARRAY, false),
                        (c, v) -> c.categories = v, c -> c.categories)
                .documentation("Track category ids, a gain on any track of which counts. With Tracks too, either "
                        + "counts. Every gain when neither is written.")
                .add()
                .append(new KeyedCodec<>("Shared", ActShare.CODEC, false), (c, v) -> c.shared = v, c -> c.shared)
                .documentation("Grants naming the same Shared Id pay at most its Max together on one gain. None when "
                        + "unauthored.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigOnGainCondition> codec() {
        return Holder.CODEC;
    }

    /**
     * Make the engine's entity conditions know this kind when nothing has registered it yet (a unit-test JVM, which
     * never runs setup); on a server the library's setup registered it first, so this does nothing. Idempotent.
     */
    public static void ensureKnown() {
        if (Condition.CODEC.getCodecFor(TYPE_NAME) == null) {
            Condition.CODEC.register(TYPE_NAME, ZigOnGainCondition.class, codec());
        }
    }

    /** A gain condition naming these tracks and categories (a test, a consumer's own default). */
    @Nonnull
    public static ZigOnGainCondition of(@Nullable String[] tracks, @Nullable String[] categories,
            @Nullable ActShare shared) {
        ZigOnGainCondition condition = new ZigOnGainCondition();
        condition.tracks = tracks == null ? null : tracks.clone();
        condition.categories = categories == null ? null : categories.clone();
        condition.shared = shared;
        return condition;
    }

    /** Outside a gain it never holds, its {@code Inverse} included. */
    @Override
    public boolean eval(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        return false;
    }

    @Override
    public boolean eval0(@Nonnull ComponentAccessor<EntityStore> componentAccessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull Instant currentTime) {
        return false;
    }

    @Nonnull
    @Override
    public String actKind() {
        return GAIN;
    }

    /** Pure over the gain: it reads no entity. */
    @Override
    public boolean holdsOnAct(@Nullable ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> holder,
            @Nonnull Act act, @Nonnull Instant now) {
        return act instanceof GainAct gain && inverse != matches(gain);
    }

    /** Is {@code gain} on one of the tracks or categories written (every gain when neither is)? Pure. */
    boolean matches(@Nonnull GainAct gain) {
        List<String> trackIds = trackKeys();
        List<String> categoryIds = categoryKeys();
        if (trackIds.isEmpty() && categoryIds.isEmpty()) {
            return true;
        }
        return trackIds.contains(gain.trackId())
                || (gain.categoryId() != null && categoryIds.contains(gain.categoryId()));
    }

    /** A gain is read off the track gain stats: the every-track one, a category's and a track's own. */
    @Override
    public boolean readsStat(@Nonnull String statId) {
        String id = statId.trim();
        return id.equalsIgnoreCase(TrackGainStats.GLOBAL_STAT)
                || startsWithIgnoreCase(id, TrackGainStats.STAT_PREFIX)
                || startsWithIgnoreCase(id, TrackGainStats.CATEGORY_PREFIX);
    }

    @Nullable
    @Override
    public ActShare share() {
        return shared;
    }

    @Nonnull
    @Override
    public Message words() {
        List<Message> names = new ArrayList<>();
        for (String id : written(tracks)) {
            Message named = TrackText.nameOf(id);
            names.add(named == null ? Msg.raw(id) : named);
        }
        for (String id : written(categories)) {
            names.add(TrackText.categoryName(id));
        }
        Message words = names.isEmpty() ? TrackText.line("act.gain.any")
                : TrackText.line("act.gain", ActWords.either(names));
        return inverse ? ActWords.not(words) : words;
    }

    @Override
    public void audit(@Nullable String statId, @Nonnull List<ActConditions.Problem> out) {
        for (String id : written(tracks)) {
            if (TrackConfig.getInstance().resolve(id) == null) {
                out.add(new ActConditions.Problem(ActConditions.ACT_UNKNOWN_TRACK, "it names the track '" + id
                        + "', which this server does not run, so no gain is on it"));
            }
        }
        for (String id : written(categories)) {
            if (TrackCategoryConfig.getInstance().category(id) == null) {
                out.add(new ActConditions.Problem(ActConditions.ACT_UNKNOWN_CATEGORY, "it names the track category '"
                        + id + "', which this server does not have, so no gain is in it"));
            }
        }
    }

    @Nonnull
    private List<String> trackKeys() {
        List<String> cached = trackKeys;
        if (cached == null) {
            cached = keys(tracks);
            trackKeys = cached;
        }
        return cached;
    }

    @Nonnull
    private List<String> categoryKeys() {
        List<String> cached = categoryKeys;
        if (cached == null) {
            cached = keys(categories);
            categoryKeys = cached;
        }
        return cached;
    }

    @Nonnull
    private static List<String> keys(@Nullable String[] ids) {
        List<String> out = new ArrayList<>();
        for (String id : written(ids)) {
            out.add(id.toLowerCase(Locale.ROOT));
        }
        return List.copyOf(out);
    }

    @Nonnull
    private static List<String> written(@Nullable String[] ids) {
        List<String> out = new ArrayList<>();
        if (ids != null) {
            for (String id : ids) {
                if (id != null && !id.isBlank()) {
                    out.add(id.trim());
                }
            }
        }
        return out;
    }

    private static boolean startsWithIgnoreCase(@Nonnull String id, @Nonnull String prefix) {
        return id.regionMatches(true, 0, prefix, 0, prefix.length());
    }
}
