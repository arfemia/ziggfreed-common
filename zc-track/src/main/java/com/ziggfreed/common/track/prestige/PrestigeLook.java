package com.ziggfreed.common.track.prestige;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.asset.RomanNumerals;
import com.ziggfreed.common.track.gain.TrackSettingsAsset;
import com.ziggfreed.common.ui.kit.Pill;
import com.ziggfreed.common.ui.kit.Tone;

/**
 * How a prestige rank looks, the same on every track and every surface: its colour (the track settings'
 * {@code Prestige.Colours}, R637), its badge on a page ("Prestige III" in the rank's colour), and its mark beside a
 * name, a Roman numeral that reads the same in every language ({@code [III]}): coloured in a menu, plain on a nameplate,
 * which the game draws in one colour for every viewer. Reads the one track settings record; any thread.
 */
public final class PrestigeLook {

    private PrestigeLook() {
    }

    /** The {@code #rrggbb} prestige rank {@code rank} (1 for the first) is shown in. */
    @Nonnull
    public static String colour(int rank) {
        return TrackSettingsAsset.Config.getInstance().settings().prestigeColour(rank);
    }

    /** The rank as a Roman numeral ({@code III}), digits past what numerals write. */
    @Nonnull
    public static String numeral(int rank) {
        return RomanNumerals.of(Math.max(1, rank));
    }

    /** The badge a page shows for rank {@code rank}: "Prestige III", in the rank's colour. Paint it on a TextSpans. */
    @Nonnull
    public static Message badge(int rank) {
        return Msg.color(label(rank), colour(rank));
    }

    /** The badge's words alone ("Prestige III"), for a surface that paints the rank's colour itself. */
    @Nonnull
    public static Message label(int rank) {
        return TrackText.line("prestige.badge", Msg.raw(numeral(rank)));
    }

    /** The badge as a kit pill: "Prestige III" on the rank's colour, as a track page's banner shows it. */
    @Nonnull
    public static Pill pill(int rank) {
        return new Pill(label(rank), Tone.NEUTRAL, colour(rank));
    }

    /**
     * The badge as a short kit pill, for a surface too narrow for {@link #pill}'s words (a compact track tile): the
     * rank's numeral alone ("III"), which reads the same in every language, on the rank's colour.
     */
    @Nonnull
    public static Pill shortPill(int rank) {
        // TEXT-OK: a numeral, the same in every language
        return new Pill(Msg.raw(numeral(rank)), Tone.NEUTRAL, colour(rank));
    }

    /** The mark beside a name in a menu: "[III]" in the rank's colour. */
    @Nonnull
    public static Message nameMark(int rank) {
        return Msg.color(TrackText.line("prestige.mark", Msg.raw(numeral(rank))), colour(rank));
    }

    /**
     * The mark beside a name on a nameplate, plain text that reads the same in every language ({@code [III]}): the
     * game renders a nameplate once, in one colour, for every viewer.
     */
    @Nonnull
    public static String plainMark(int rank) {
        return "[" + numeral(rank) + "]";
    }
}
