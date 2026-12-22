package com.ziggfreed.common.loot.stamp;

import java.util.Map;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.factor.FactorNames;
import com.ziggfreed.common.i18n.LangCatalog;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.util.Internal;

/**
 * What a native stat is called and how an amount of it reads, asked here once by every surface that shows a stat (a
 * talent's line, a stamped item's, a page of a player's stats), as {@link StatPictures} is asked for its picture. A
 * plain reading over the stat's own words: nothing here knows a stat by name, so a mod's own reads the day it ships
 * them.
 *
 * <p><b>The line</b> is the stat's own item-tooltip row, the native {@value #ROW}{@code <StatId>} label the client puts
 * on an item's stat modifier ("Fire Resistance: {value}%"), so a stat reads the same wherever it stands, its unit
 * included; whether an amount is a percent ({@link #isPercent}) is read off that same row, never kept in a list.
 *
 * <p><b>The name</b> is the one a requirement on the stat reads ({@code hytale:stat}'s own names, {@link FactorNames}),
 * else its id. The server's catalogue holds no row only the client ships (the game's own Health, Stamina, Mana), so
 * those read their line from the name.
 */
@Internal
public final class StatWords {

    /** The factor whose names name a stat. */
    private static final String STAT_FACTOR = "hytale:stat";

    /** The native item-tooltip row of a stat, its id appended: the client's own label convention. */
    static final String ROW = "client.itemTooltip.stats.";

    /** The row's one placeholder, which the client fills with the modifier's amount on an item. */
    private static final String ROW_VALUE = "value";

    /** A row that reads its amount as a percent. */
    private static final Pattern PERCENT = Pattern.compile("\\{" + ROW_VALUE + "[^}]*}\\s*%");

    /** The lang namespace of this package's own lines: the shipped file's basename. */
    private static final String PREFIX = "ziggfreedcommon.stamp.";

    private StatWords() {
    }

    /** {@code statId}'s own tooltip row with {@code value} as its amount, or null when no loaded lang file ships one. */
    @Nullable
    public static Message row(@Nullable String statId, @Nonnull Object value) {
        String key = rowKey(statId);
        return key == null || !LangCatalog.has(key) ? null : Msg.keyNamed(key, Map.of(ROW_VALUE, value));
    }

    /** {@code value} on {@code statId} as one line: its own tooltip row, else the same shape over its name. */
    @Nonnull
    public static Message line(@Nullable String statId, @Nonnull Message value) {
        Message row = row(statId, value);
        return row != null ? row : Msg.tr(PREFIX, "stat.row", name(statId), value);
    }

    /** What {@code statId} is called, else its id; empty for none. */
    @Nonnull
    public static Message name(@Nullable String statId) {
        if (statId == null) {
            return Msg.raw("");
        }
        Message named = FactorNames.name(STAT_FACTOR, statId);
        return named != null ? named : Msg.raw(statId);
    }

    /** Has somebody named {@code statId}, so {@link #name} is never its id? */
    public static boolean isNamed(@Nullable String statId) {
        return FactorNames.name(STAT_FACTOR, statId) != null;
    }

    /** Does {@link #line} read {@code statId} in words, off its own row or its name, never its id? */
    public static boolean isWorded(@Nullable String statId) {
        String key = rowKey(statId);
        return key != null && (LangCatalog.has(key) || isNamed(statId));
    }

    /**
     * Is {@code statId} one to show a player: it reads in words ({@link #isWorded}), and its own file does not keep it
     * off item tooltips ({@code HideFromTooltip}, the game's own word for a stat that is not for reading)?
     */
    public static boolean isShown(@Nullable String statId) {
        return isWorded(statId) && !StatDeclarations.hiddenFromTooltips(statId.trim());
    }

    /** Is an amount of {@code statId} a percent, as its own tooltip row writes it? False for a stat with no row. */
    public static boolean isPercent(@Nullable String statId) {
        String key = rowKey(statId);
        String row = key == null ? null : LangCatalog.value(key);
        return row != null && PERCENT.matcher(row).find();
    }

    /** {@code amount} with its sign, as a percent where asked ("+12", "-12%"), the player's client grouping its digits. */
    @Nonnull
    public static Message signed(double amount, boolean percent) {
        String key = (amount >= 0 ? "amount.more" : "amount.less") + (percent ? ".percent" : "");
        return Msg.tr(PREFIX, key, Math.abs(amount));
    }

    /**
     * {@code amount} of {@code statId} with its sign and its own unit ("+5%" of a resistance, "+20" of Health), to stand
     * beside a name; inside {@link #line} the row writes the unit itself, so pass {@link #signed} there.
     */
    @Nonnull
    public static Message figure(@Nullable String statId, double amount) {
        return signed(amount, isPercent(statId));
    }

    @Nullable
    private static String rowKey(@Nullable String statId) {
        return statId == null || statId.isBlank() ? null : ROW + statId.trim();
    }
}
