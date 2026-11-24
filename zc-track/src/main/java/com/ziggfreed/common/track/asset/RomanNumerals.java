package com.ziggfreed.common.track.asset;

import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The one reading and writing of a Roman numeral in the track module: a saved build's numbered slot ({@code III}, read
 * by {@link SlotRow#numberOf}) and a prestige rank as a mark that reads the same in every language (a nameplate's
 * {@code [III]}). Pure.
 */
public final class RomanNumerals {

    /** The largest value the usual numerals write. */
    public static final int MAX = 3999;

    private static final int[] AMOUNTS = {1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1};
    private static final String[] WORDS = {"M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I"};

    private RomanNumerals() {
    }

    /**
     * {@code value} as the usual Roman numeral, upper case ({@code IV}, never {@code IIII}); a value under 1 or past
     * {@value #MAX} is written in digits instead, so a mark never reads as nothing.
     */
    @Nonnull
    public static String of(int value) {
        if (value < 1 || value > MAX) {
            return Integer.toString(value);
        }
        StringBuilder out = new StringBuilder();
        int left = value;
        for (int i = 0; i < AMOUNTS.length; i++) {
            while (left >= AMOUNTS[i]) {
                out.append(WORDS[i]);
                left -= AMOUNTS[i];
            }
        }
        return out.toString();
    }

    /**
     * The value {@code text} writes as a Roman numeral (any case, written the usual way), or 0 for blank text, a
     * letter that is no numeral, or a numeral written any other way ({@code IIII}).
     */
    public static int parse(@Nullable String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        String upper = text.trim().toUpperCase(Locale.ROOT);
        int value = 0;
        for (int i = 0; i < upper.length(); i++) {
            int here = numeral(upper.charAt(i));
            if (here == 0) {
                return 0;
            }
            int next = i + 1 < upper.length() ? numeral(upper.charAt(i + 1)) : 0;
            value += here < next ? -here : here;
        }
        return value > 0 && value <= MAX && of(value).equals(upper) ? value : 0;
    }

    private static int numeral(char c) {
        return switch (c) {
            case 'I' -> 1;
            case 'V' -> 5;
            case 'X' -> 10;
            case 'L' -> 50;
            case 'C' -> 100;
            case 'D' -> 500;
            case 'M' -> 1000;
            default -> 0;
        };
    }
}
