package com.ziggfreed.common.track;

import java.util.Locale;
import java.util.function.Supplier;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.loot.stamp.StatPictures;
import com.ziggfreed.common.loot.stamp.StatWords;
import com.ziggfreed.common.stats.sources.Giver;
import com.ziggfreed.common.stats.sources.GiverKind;
import com.ziggfreed.common.stats.sources.StatGivers;
import com.ziggfreed.common.stats.sources.StatGivers.Ask;
import com.ziggfreed.common.track.gain.GainFactors;

/**
 * A gain's terms ({@link GainTerm#by}) as zc-entity's {@link StatGivers} names them, but for the boosts, whose own
 * package names those: a prestige, the world, the rested pool, a gain stat's own part, what a limit took back, and a
 * step that said nothing itself, by the name it was registered under ({@link GainFactors#register}).
 */
final class GainGivers {

    private GainGivers() {
    }

    /** Claim the terms' keys for {@code owner}, once, at setup. */
    static void register(@Nonnull String owner) {
        whole(owner, GainTerm.PRESTIGE, () -> TrackText.line("giver.prestige"));
        whole(owner, GainTerm.WORLD, () -> TrackText.line("giver.world"));
        whole(owner, GainTerm.RESTED, () -> TrackText.line("giver.rested"));
        whole(owner, GainTerm.IDLE, () -> TrackText.line("giver.idle"));
        whole(owner, GainTerm.BOUND, () -> TrackText.line("giver.bonus"));
        StatGivers.register(GainTerm.STAT, owner, GainGivers::stat);
        StatGivers.register(GainTerm.HELD, owner, ask -> said(held(ask)));
        StatGivers.register(GainTerm.STEP, owner, GainGivers::step);
    }

    /** {@code giver}, a key with nothing after it: a longer one that starts alike is somebody else's. */
    private static void whole(@Nonnull String owner, @Nonnull String giver, @Nonnull Supplier<Message> name) {
        StatGivers.register(giver, owner, ask -> ask.rest().isEmpty() ? said(name.get()) : null);
    }

    /** What a gain stat holds past every giver on it: the stat by its name, or only a bonus for one not for reading. */
    @Nonnull
    private static Giver stat(@Nonnull Ask ask) {
        String id = ask.rest();
        return StatWords.isShown(id) && StatWords.isNamed(id)
                ? said(StatWords.name(id)).pictured(StatPictures.of(id)) : said(TrackText.line("giver.bonus"));
    }

    /** What a limit took back, or gave back where a gain cannot fall below nothing. */
    @Nonnull
    private static Message held(@Nonnull Ask ask) {
        if (ask.row().amount() > 0.0) {
            return TrackText.line("giver.held.least");
        }
        String limit = GainTerm.HELD + ask.rest().toLowerCase(Locale.ROOT);
        if (limit.equals(GainRows.SHARED)) {
            return TrackText.line("giver.held.shared");
        }
        if (ask.rest().equalsIgnoreCase(GainFactors.BONUS)) {
            return TrackText.line("giver.held.bonus");
        }
        return ask.rest().equalsIgnoreCase(GainFactors.BOOST) ? TrackText.line("giver.held.boost")
                : TrackText.line("giver.held.other");
    }

    /** A step by its registered name; null for one with none, which reads as something else. */
    @Nullable
    private static Giver step(@Nonnull Ask ask) {
        Message name = GainFactors.nameOf(ask.rest());
        return name == null ? null : said(name);
    }

    @Nonnull
    private static Giver said(@Nonnull Message name) {
        return Giver.of(GiverKind.OTHER, name);
    }
}
