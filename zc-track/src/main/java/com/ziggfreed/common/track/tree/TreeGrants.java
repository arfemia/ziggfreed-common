package com.ziggfreed.common.track.tree;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.factor.FactorNames;
import com.ziggfreed.common.grant.Grant;
import com.ziggfreed.common.grant.StatGrant;
import com.ziggfreed.common.i18n.LangCatalog;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.stats.condition.ActConditions;
import com.ziggfreed.common.ui.kit.Stat;
import com.ziggfreed.common.ui.kit.Tone;
import com.ziggfreed.common.ui.kit.ZigTokens;

/**
 * What a pick's grants give, as the lines a tree page lists. A {@code Stat} grant's amount reads on the stat's own
 * item-tooltip row, the native {@code client.itemTooltip.stats.<StatId>} label the client puts on an item's stat
 * modifier ("Fire Resistance: {value}%"), with the signed amount as its {@code {value}} ("Fire Resistance: +5%"), so
 * the tree page and an item's tooltip name a stat the same way, unit included, and a mod names its own stat for both
 * by shipping that one key in its {@code client.lang}. A stat no shipped row names (the engine's own Health, Stamina,
 * Mana, whose rows only the client carries) reads in the same shape from the name a requirement gives it
 * ({@code hytale:stat}'s own names), else its id. A percent grant (a share of the stat's base) reads on the same row
 * or name, its value the signed percent ("Health: +10%"). A kind that names itself in the tree's lang file ({@code grant.kind.<kind>}) reads that line;
 * any other kind one plain line. Grant kinds carry no wording of their own yet, so this is where they read. The stance
 * page lists a face's grants and what holding it adds through it too.
 */
public final class TreeGrants {

    /** The factor whose names name a stat. */
    private static final String STAT_FACTOR = "hytale:stat";

    /** The native item-tooltip row of a stat, its id appended: the client's own label convention. */
    private static final String TOOLTIP_ROW = "client.itemTooltip.stats.";

    /** The row's one placeholder, which the client fills with the modifier's amount on an item. */
    private static final String ROW_VALUE = "value";

    private TreeGrants() {
    }

    /** {@code grants} as lines, in order; empty for none. */
    @Nonnull
    public static List<Message> lines(@Nonnull List<Grant> grants) {
        return lines(grants, 1);
    }

    /**
     * What {@code grants} give taken {@code times} times (a pick at that rank: each take grants them once more), as lines
     * in order: a stat's amount summed over the takes, a grant of another kind its one line; empty for none or for no
     * take.
     */
    @Nonnull
    public static List<Message> lines(@Nonnull List<Grant> grants, int times) {
        return lines(grants, times, false);
    }

    /**
     * What {@code grants} give taken {@code times} times, one line under the other ("Damage: +8%", then "Charged Attack
     * Damage: +8%"), each amount in the kit's figure ink and bold so the number reads apart from its name; a {@link
     * Msg#cat} fold, so it reads the same placed whole or nested as a param. Null for none.
     */
    @Nullable
    public static Message stacked(@Nonnull List<Grant> grants, int times) {
        List<Message> lines = lines(grants, times, true);
        if (lines.isEmpty()) {
            return null;
        }
        Message out = lines.get(0);
        for (int i = 1; i < lines.size(); i++) {
            out = Msg.cat(out, Msg.raw("\n"), lines.get(i));
        }
        return out;
    }

    @Nonnull
    private static List<Message> lines(@Nonnull List<Grant> grants, int times, boolean figures) {
        List<Message> out = new ArrayList<>();
        if (times <= 0) {
            return out;
        }
        for (Grant grant : grants) {
            if (grant instanceof StatGrant stat) {
                out.addAll(statLines(stat, times, figures));
            } else if (grant != null) {
                out.add(kindLine(grant.kind()));
            }
        }
        return out;
    }

    /**
     * What {@code points} spent give as one figure, for a track's banner: the one stat a track's {@code Points.Grants}
     * raises, its amount summed over every point ({@code +48} as the figure, or {@code +48%} for a share of the stat's
     * base) and the stat's name as its caption. Null when the grants raise no stat, or more than one (the banner then
     * shows the points alone), or no point is spent.
     */
    @Nullable
    static Stat figure(@Nonnull List<Grant> grants, int points) {
        StatGrant only = null;
        for (Grant grant : grants) {
            if (!(grant instanceof StatGrant stat) || only != null) {
                return null;
            }
            only = stat;
        }
        if (only == null || points <= 0 || (only.add() != 0.0) == (only.percent() != 0.0)) {
            return null;
        }
        boolean percent = only.percent() != 0.0;
        double each = percent ? only.percent() : only.add();
        double total = each * points;
        String key = (total > 0 ? "grant.amount.more" : "grant.amount.less") + (percent ? ".percent" : "");
        return new Stat(TreeText.line(key, Math.abs(total)), statName(only.stat()), Tone.NEUTRAL);
    }

    /**
     * What a build's takes give, summed per stat (pure): for each pick taken {@code n} times ({@code takes}), its
     * {@code grantsOf} stat grants {@code n} times over, keyed by the stat's id and whether the amount is a share of
     * its base ({@link #sumKey}); grants of other kinds are left out. Keys in a stable order.
     */
    @Nonnull
    static Map<String, Double> sums(@Nonnull Map<String, Integer> takes,
            @Nonnull Function<String, List<Grant>> grantsOf) {
        Map<String, Double> out = new TreeMap<>();
        takes.forEach((pick, count) -> {
            if (count == null || count <= 0) {
                return;
            }
            for (Grant grant : grantsOf.apply(pick)) {
                if (grant instanceof StatGrant stat && stat.stat() != null) {
                    if (stat.add() != 0.0) {
                        out.merge(sumKey(stat.stat(), false), stat.add() * count, Double::sum);
                    }
                    if (stat.percent() != 0.0) {
                        out.merge(sumKey(stat.stat(), true), stat.percent() * count, Double::sum);
                    }
                }
            }
        });
        return out;
    }

    /** A stat sum's key: the stat's id, and {@code %} for a share of its base. */
    @Nonnull
    static String sumKey(@Nonnull String statId, boolean percent) {
        return statId.trim() + (percent ? "%" : "");
    }

    /** What a stat sum's key names: the stat. */
    @Nonnull
    static Message sumName(@Nonnull String key) {
        return statName(key.endsWith("%") ? key.substring(0, key.length() - 1) : key);
    }

    /** A stat sum as a signed figure ("+12", "+12%"), its unit read off its key. */
    @Nonnull
    static Message sumFigure(@Nonnull String key, double total) {
        boolean percent = key.endsWith("%");
        String amount = (total >= 0 ? "grant.amount.more" : "grant.amount.less") + (percent ? ".percent" : "");
        return TreeText.line(amount, Math.abs(total));
    }

    /** {@code lines} joined into one, each pair through {@code header.list}; null for none. */
    @Nullable
    static Message joined(@Nonnull List<Message> lines) {
        if (lines.isEmpty()) {
            return null;
        }
        Message out = lines.get(0);
        for (int i = 1; i < lines.size(); i++) {
            out = TreeText.line("header.list", out, lines.get(i));
        }
        return out;
    }

    /**
     * A stat grant's flat part and its percent part, each summed over {@code times} takes, a line when it moves the
     * stat; a grant scoped to an act (zc-entity's {@code ActCondition}: on hits against Undead, on what you earn toward
     * one track) reads its act's words after the amount, so its line never claims a bonus that counts everywhere. With
     * {@code figures}, each amount takes the kit's figure ink, bold.
     */
    @Nonnull
    private static List<Message> statLines(@Nonnull StatGrant grant, int times, boolean figures) {
        List<Message> out = new ArrayList<>(2);
        Message act = ActConditions.words(grant.whileConditions());
        double add = grant.add() * times;
        double percent = grant.percent() * times;
        if (add != 0.0) {
            out.add(scoped(statLine(grant.stat(), figure(TreeText.line(
                    add > 0 ? "grant.amount.more" : "grant.amount.less", Math.abs(add)), figures)), act));
        }
        if (percent != 0.0) {
            out.add(scoped(statLine(grant.stat(), figure(TreeText.line(
                    percent > 0 ? "grant.amount.more.percent" : "grant.amount.less.percent", Math.abs(percent)),
                    figures)), act));
        }
        return out;
    }

    /** {@code amount} in the kit's figure ink and bold when {@code figures}, else as it is. */
    @Nonnull
    private static Message figure(@Nonnull Message amount, boolean figures) {
        return figures ? Msg.bold(Msg.color(amount, ZigTokens.INK_STRONG)) : amount;
    }

    /** {@code line} followed by the act it counts on, when it has one. */
    @Nonnull
    private static Message scoped(@Nonnull Message line, @Nullable Message act) {
        return act == null ? line : TreeText.line("grant.act", line, act);
    }

    /**
     * A signed amount on a stat, flat or percent: the stat's tooltip row when one is shipped, the amount as its value,
     * else the same shape over the stat's name.
     */
    @Nonnull
    private static Message statLine(@Nullable String statId, @Nonnull Message amount) {
        String row = tooltipRow(statId);
        if (row != null && LangCatalog.has(row)) {
            return Msg.keyNamed(row, Map.of(ROW_VALUE, amount));
        }
        return TreeText.line("grant.stat.row", statName(statId), amount);
    }

    /** The full key of {@code statId}'s native tooltip row, or null for no stat. */
    @Nullable
    private static String tooltipRow(@Nullable String statId) {
        return statId == null || statId.isBlank() ? null : TOOLTIP_ROW + statId.trim();
    }

    /** What a stat is called where a requirement names it, else its id. */
    @Nonnull
    static Message statName(@Nullable String statId) {
        if (statId == null) {
            return Msg.raw("");
        }
        Message named = FactorNames.name(STAT_FACTOR, statId);
        return named != null ? named : Msg.raw(statId);
    }

    /** A grant of another kind: its own line when the tree's lang file ships one, else the plain one. */
    @Nonnull
    private static Message kindLine(@Nonnull String kind) {
        String key = TreeText.PREFIX + "grant.kind." + kind.trim().toLowerCase(Locale.ROOT);
        return LangCatalog.has(key) ? Msg.key(key) : TreeText.line("grant.other");
    }
}
