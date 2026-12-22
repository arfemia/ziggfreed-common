package com.ziggfreed.common.track.tree;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.icon.IconSpec;
import com.ziggfreed.common.proc.Counters;
import com.ziggfreed.common.stats.sources.Giver;
import com.ziggfreed.common.stats.sources.GiverKind;
import com.ziggfreed.common.stats.sources.StatGivers;
import com.ziggfreed.common.stats.sources.StatGivers.Ask;
import com.ziggfreed.common.track.TrackDerived;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.asset.PrestigeReset;
import com.ziggfreed.common.track.asset.TrackAsset;
import com.ziggfreed.common.track.pick.PickPicture;
import com.ziggfreed.common.track.pick.TrackPickAsset;
import com.ziggfreed.common.track.stance.StanceDestinations;
import com.ziggfreed.common.track.stance.StanceText;
import com.ziggfreed.common.track.stance.TrackStanceAsset;
import com.ziggfreed.common.track.stance.TrackStanceConfig;
import com.ziggfreed.common.ui.kit.Picture;
import com.ziggfreed.common.util.Internal;

/**
 * This module's givers for zc-entity's {@link StatGivers}: a pick (a talent, a Mastery, a Technique, a face of a
 * stance) by its own name and picture ({@link PickPicture}), the points spent on a track, a counter's stacks and an
 * effect as the pick whose files put it on ({@link PutOnBy}). Everything is read off the picks live, so a new one needs
 * nothing here.
 */
@Internal
public final class PickGivers {

    /** A pick bought with a track's points, or taught, of no kind of its own. */
    public static final GiverKind TALENT = kind("Talent", "talent");

    /** A pick of the Mastery row ({@code ResetsAs} {@code Mastery}). */
    public static final GiverKind MASTERY = kind("Mastery", "mastery");

    /** A Technique ({@code ResetsAs} {@code Techniques}). */
    public static final GiverKind TECHNIQUE = kind("Technique", "technique");

    /** A face held in a stance; it reads as its own stance words its kind. */
    public static final GiverKind STANCE = kind("Stance", "stance");

    /** What a track pays for each point spent on it. */
    public static final GiverKind POINTS = kind("Points", "points");

    /** Stacks of a counter. */
    public static final GiverKind STACKS = kind("Stacks", "stacks");

    private PickGivers() {
    }

    @Nonnull
    private static GiverKind kind(@Nonnull String id, @Nonnull String key) {
        return new GiverKind(id, TrackText.PREFIX + "giver.kind." + key);
    }

    /** Claim this module's prefixes for {@code owner}, once, at setup. */
    public static void register(@Nonnull String owner) {
        StatGivers.register(TrackDerived.OWNER + ":", owner, PickGivers::granted);
        StatGivers.register(Counters.MODIFIER_PREFIX, owner, PickGivers::stacks);
        StatGivers.register(Counters.BOUND_OWNER_PREFIX, owner, PickGivers::stacks);
        StatGivers.registerEffectSource(owner, PickGivers::ofEffect);
    }

    /** {@code <track>:<pick>...}, or {@code <track>:points...} ({@link TrackDerived}). */
    @Nullable
    private static Giver granted(@Nonnull Ask ask) {
        String[] parts = ask.rest().split(":", 3);
        if (parts.length < 2) {
            return null;
        }
        return TrackDerived.POINTS.equals(parts[1]) ? points(parts[0]) : of(parts[1]);
    }

    /** {@code <counter>} or {@code <counter>:...}: the pick it is, else only that it is stacks. */
    @Nonnull
    private static Giver stacks(@Nonnull Ask ask) {
        String pick = PickNumbers.raises(ask.rest().split(":", 2)[0]);
        TrackPickAsset asset = pick == null ? null : PickPicture.asset(pick);
        return asset == null ? Giver.unnamed(STACKS) : ofPick(asset, STACKS);
    }

    @Nullable
    private static Giver ofEffect(@Nonnull String effectId) {
        String pick = PickNumbers.putsOn(effectId);
        return pick == null ? null : of(pick);
    }

    /** The pick {@code pickId} (any case) as a giver; one this server no longer has is only a talent. */
    @Nonnull
    public static Giver of(@Nonnull String pickId) {
        TrackPickAsset asset = PickPicture.asset(pickId);
        return asset == null ? Giver.of(TALENT, TrackText.line("giver.talent")) : ofPick(asset, kindOf(asset));
    }

    @Nonnull
    private static GiverKind kindOf(@Nonnull TrackPickAsset asset) {
        if (asset.isStanceFace()) {
            return STANCE;
        }
        PrestigeReset kind = asset.resetsAs();
        return kind == PrestigeReset.MASTERY ? MASTERY : kind == PrestigeReset.TECHNIQUES ? TECHNIQUE : TALENT;
    }

    @Nonnull
    private static Giver ofPick(@Nonnull TrackPickAsset asset, @Nonnull GiverKind kind) {
        Picture picture = PickPicture.of(asset.getId());
        TrackStanceAsset stance = asset.stanceId() == null ? null
                : TrackStanceConfig.getInstance().live(asset.stanceId());
        Message words = kind.equals(STANCE) && stance != null && asset.stanceKind() != null
                ? StanceText.kindName(stance, asset.stanceKind()) : kind.words();
        Giver giver = Giver.of(kind, TrackText.pickName(asset.getId())).being(on(words, asset.trackId()))
                .pictured(picture.itemId() != null ? IconSpec.ofItem(picture.itemId())
                        : IconSpec.ofTexture(picture.texturePath()));
        return stance != null
                ? giver.opening(StanceDestinations.TYPE, StanceDestinations.STANCE, asset.stanceId())
                : opening(giver, asset.trackId());
    }

    @Nonnull
    private static Giver points(@Nonnull String trackId) {
        Message track = TrackText.nameOf(trackId);
        TrackAsset asset = PickPicture.LIVE.track(trackId);
        Giver giver = track == null ? Giver.unnamed(POINTS) : Giver.of(POINTS, TrackText.line("giver.points", track));
        return opening(asset != null && PickPicture.LIVE.pictured(asset.icon())
                ? giver.pictured(IconSpec.ofItem(asset.icon())) : giver, trackId);
    }

    /** {@code words} and the track they are on ("Talent, Swords"). */
    @Nonnull
    private static Message on(@Nonnull Message words, @Nullable String trackId) {
        Message track = TrackText.nameOf(trackId);
        return track == null ? words : TrackText.line("giver.on_track", words, track);
    }

    @Nonnull
    private static Giver opening(@Nonnull Giver giver, @Nullable String trackId) {
        return trackId != null && TreePages.shows(trackId)
                ? giver.opening(TreeDestinations.TYPE, TreeDestinations.TRACK, trackId) : giver;
    }
}
