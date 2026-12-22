package com.ziggfreed.common.track.pick;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.ziggfreed.common.i18n.ContentArgs;
import com.ziggfreed.common.text.ContentTextAsset;
import com.ziggfreed.common.util.Internal;

/**
 * What a player reads about a pick: the shared {@link ContentTextAsset} leaves ({@code TitleKey}, {@code FlavorKey},
 * {@code DisplayName}, {@code TextArgs}, ...) plus {@code GoodForKey}, the short line saying what the pick is good for,
 * which a choice's card on the Choose screen shows under its picture, and {@code Ranks}, what a rank adds where no
 * number of the pick says it.
 *
 * <pre>{@code
 * "Text": { "TitleKey": "yourmod.pick.bare_blade.title", "GoodForKey": "yourmod.pick.bare_blade.good" }
 * }</pre>
 *
 * <pre>{@code
 * "Ranks": [ { "From": 2, "Key": "yourmod.pick.leap.second" } ]
 * }</pre>
 *
 * <p>Every leaf inherits on its own under {@code Parent}, so a pick can rename itself and keep its skeleton's line.
 */
@Internal
public final class PickTextAsset extends ContentTextAsset {

    /** One sentence of {@code Ranks}: what the pick does once it has been taken {@code From} times. */
    public static final class RankLine {

        /** The word of an arg that grows by a number a rank. */
        static final String RANK = "@rank:";

        /** The rank itself inside a word ({@code {rank}}), or a number past it ({@code {rank+2}}). */
        private static final Pattern AT_RANK = Pattern.compile("\\{rank(?:\\+(\\d{1,3}))?}");

        @Nullable private Integer from;
        @Nullable private String key;
        @Nullable private String[] args;

        public static final BuilderCodec<RankLine> CODEC = BuilderCodec.builder(RankLine.class, RankLine::new)
                .append(new KeyedCodec<>("From", Codec.INTEGER, false), (o, v) -> o.from = v, o -> o.from)
                .documentation("The rank the line is true from: shown at it and at every rank past it. 1 when "
                        + "unauthored.").add()
                .append(new KeyedCodec<>("Key", Codec.STRING, false), (o, v) -> o.key = v, o -> o.key)
                .documentation("Localization key of the sentence. Of two lines writing one Key, the one with the "
                        + "higher From takes the other's place once it is reached (the same words, another "
                        + "number).").add()
                .append(new KeyedCodec<>("Args", Codec.STRING_ARRAY, false), (o, v) -> o.args = v, o -> o.args)
                .documentation("Fills {0}, {1}, ... of the key, in order, by every word TextArgs reads. Point at the "
                        + "file that holds the number instead of typing it, so a retune of the file is a retune of the "
                        + "line: @file:<store>/<Id>.<path> reads any loaded file "
                        + "(@file:Entity/Effects/Yourmod_Chill.Duration, "
                        + "@file:ziggfreedcommon/procs.json/Yourmod_Riposte.Cooldown.Seconds), and works out a sum of "
                        + "several, its parts parted by spaces (@file:Item/Interactions/Yourmod_Spin.DurationMs / "
                        + "1000). {rank} in a word is the rank, {rank+2} two past it (a file for each rank: "
                        + "Yourmod_Chill_{rank}). @rank:<n> is the number n for each time the pick has been taken, n "
                        + "a number or an @file: word. A sentence with a word nothing answers is not shown.").add()
                .build();

        public RankLine() {
        }

        public int from() {
            return from == null ? 1 : from;
        }

        @Nullable
        public String key() {
            return key == null || key.isBlank() ? null : key.trim();
        }

        /**
         * The words that fill the key's slots at {@code rank}: {@code {rank}} written as the rank, an
         * {@code @rank:<n>} worked out as its number, one of a file's number ({@code @rank:@file:<sum>}) as that sum
         * times the rank.
         */
        @Nonnull
        public List<String> args(int rank) {
            return args == null ? List.of() : Arrays.stream(args).map(arg -> worked(arg, rank)).toList();
        }

        /** {@code arg}, or the number an {@code @rank:<n>} is at {@code rank}; one that reads as no number stays. */
        @Nullable
        private static String worked(@Nullable String arg, int rank) {
            if (arg == null || !arg.startsWith("@")) {
                return arg;
            }
            String at = AT_RANK.matcher(arg).replaceAll(found -> Integer.toString(rank
                    + (found.group(1) == null ? 0 : Integer.parseInt(found.group(1)))));
            if (!at.startsWith(RANK)) {
                return at;
            }
            String each = at.substring(RANK.length()).trim();
            if (each.startsWith(ContentArgs.FILE)) {
                return ContentArgs.FILE + "( " + each.substring(ContentArgs.FILE.length()).trim() + " ) * " + rank;
            }
            try {
                return ContentArgs.NUM + new BigDecimal(each)
                        .multiply(BigDecimal.valueOf(rank)).stripTrailingZeros().toPlainString();
            } catch (NumberFormatException e) {
                return at;
            }
        }
    }

    @Nullable private String goodForKey;
    @Nullable private RankLine[] ranks;

    public static final BuilderCodec<PickTextAsset> CODEC =
            BuilderCodec.builder(PickTextAsset.class, PickTextAsset::new, ContentTextAsset.CODEC)
                    .appendInherited(new KeyedCodec<>("GoodForKey", Codec.STRING, false),
                            (o, v) -> o.goodForKey = v, o -> o.goodForKey, (o, p) -> o.goodForKey = p.goodForKey)
                    .documentation("Localization key for the short line saying what the pick is good for (Duels, "
                            + "all in), shown under its picture where a player chooses between picks. Leave it out "
                            + "and the line is left out.").add()
                    .appendInherited(new KeyedCodec<>("Ranks", new ArrayCodec<>(RankLine.CODEC, RankLine[]::new), false),
                            (o, v) -> o.ranks = v, o -> o.ranks, (o, p) -> o.ranks = p.ranks)
                    .documentation("What a rank adds where no number of the pick says it (a rank that opens something "
                            + "new, or one whose number sits in a move's own file, which Args points at): a sentence "
                            + "each, listed under what the pick gives from the rank it names. Leave it out where the numbers or the "
                            + "description already say it.").add()
                    .build();

    public PickTextAsset() {
    }

    /** The good-for line's key as written, trimmed, or null when none is authored. */
    @Nullable
    public String goodForKey() {
        return goodForKey == null || goodForKey.isBlank() ? null : goodForKey.trim();
    }

    /** The {@code Ranks} sentences true at {@code rank}, in the order written, a Key once, by its highest From reached. */
    @Nonnull
    public List<RankLine> ranksAt(int rank) {
        Map<String, RankLine> out = new LinkedHashMap<>();
        if (ranks != null) {
            for (RankLine line : ranks) {
                String key = line == null ? null : line.key();
                if (key == null || line.from() > rank) {
                    continue;
                }
                RankLine held = out.get(key);
                if (held == null || held.from() <= line.from()) {
                    out.put(key, line);
                }
            }
        }
        return new ArrayList<>(out.values());
    }
}
