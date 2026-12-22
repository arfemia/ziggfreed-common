package com.ziggfreed.common.track;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

import javax.annotation.Nonnull;

import com.ziggfreed.common.stats.condition.BoundGrants;
import com.ziggfreed.common.stats.page.GiverRows;
import com.ziggfreed.common.stats.sources.StatContribution;
import com.ziggfreed.common.stats.sources.StatContribution.How;
import com.ziggfreed.common.stats.sources.StatLine;
import com.ziggfreed.common.stats.sources.StatSheet;

/**
 * What a paying gain's terms are as a player reads them: a gain stat opened into who gives it, the grants that count on
 * this gain alone each on its own, and every term under the way it counts. Opened or not, what counts still folds to
 * what lands ({@link #counted}, {@link GainTerm#fold}): what a stat holds past its givers, and what a shared limit took
 * back, are rows too. Pure.
 *
 * @param adding      the percent points, one list for each place of the chain that adds some, the largest first and what
 *                    a limit took back last
 * @param multiplying the multipliers, in the chain's order
 * @param onTop       what a pool adds, for the amount asked, through what multiplies it after
 * @param waiting     what does not count now, as its step said it
 */
record GainRows(@Nonnull List<List<GainTerm>> adding, @Nonnull List<GainTerm> multiplying,
        @Nonnull List<GainTerm> onTop, @Nonnull List<GainTerm> waiting) {

    /** What several grants sharing one limit wrote past it. */
    static final String SHARED = GainTerm.HELD + "@shared";

    /** Points smaller than this are rounding, never a row. */
    private static final double SAME = 0.005;

    private static final GainRows NONE = new GainRows(List.of(), List.of(), List.of(), List.of());

    private static final Comparator<GainTerm> LARGEST_FIRST = Comparator.comparing(GainRows::isLimit)
            .thenComparing(Comparator.comparingDouble((GainTerm term) -> term.by().amount()).reversed());

    /** {@code preview}'s rows, each gain stat's givers read off {@code sheet}; none for one that does not pay. */
    @Nonnull
    static GainRows of(@Nonnull GainPreview preview, @Nonnull Function<String, StatLine> sheet) {
        if (!preview.pays()) {
            return NONE;
        }
        List<GainTerm> terms = preview.terms();
        Map<Integer, List<GainTerm>> adding = new TreeMap<>();
        List<GainTerm> multiplying = new ArrayList<>();
        List<GainTerm> onTop = new ArrayList<>();
        List<GainTerm> waiting = new ArrayList<>();
        for (GainTerm term : terms) {
            if (!term.counts()) {
                waiting.add(term);
            } else if (term.by().how() == How.MULTIPLIES) {
                multiplying.add(term);
            } else if (term.by().how() == How.ADDS) {
                open(term, sheet, adding.computeIfAbsent(term.link(), link -> new ArrayList<>()));
            } else {
                onTop.add(through(term, terms));
            }
        }
        adding.values().forEach(rows -> rows.sort(LARGEST_FIRST));
        return new GainRows(List.copyOf(adding.values()), multiplying, onTop, waiting);
    }

    /** Every row that counts, placed as the sections stand, so {@link GainTerm#fold} makes of them what lands. */
    @Nonnull
    List<GainTerm> counted() {
        List<GainTerm> out = new ArrayList<>();
        int place = 0;
        for (List<GainTerm> rows : adding) {
            int here = place++;
            rows.forEach(row -> out.add(row.at(here)));
        }
        int times = place++;
        multiplying.forEach(row -> out.add(row.at(times)));
        int last = place;
        onTop.forEach(row -> out.add(row.at(last)));
        return out;
    }

    /** Is {@code term} what a limit took back? */
    static boolean isLimit(@Nonnull GainTerm term) {
        return term.by().giver().startsWith(GainTerm.HELD);
    }

    /** {@code term} as the rows it stands for: a stat's givers, the grants it sums, or itself. */
    private static void open(@Nonnull GainTerm term, @Nonnull Function<String, StatLine> sheet,
            @Nonnull List<GainTerm> into) {
        String giver = term.by().giver();
        StatLine line = giver.startsWith(GainTerm.STAT) ? sheet.apply(giver.substring(GainTerm.STAT.length())) : null;
        List<GainTerm> opened = new ArrayList<>();
        if (line != null) {
            GiverRows.counting(line, (from, points) -> opened.add(term.with(from).asPoints(points)));
        }
        for (BoundGrants.Held grant : term.grants()) {
            StatContribution from = StatSheet.given(grant);
            opened.add(term.summing(List.of()).with(from));
        }
        double rest = term.by().amount();
        for (GainTerm one : opened) {
            rest -= one.by().amount();
            if (Math.abs(one.by().amount()) >= SAME) {
                into.add(one);
            }
        }
        if (Math.abs(rest) >= SAME) {
            into.add(term.grants().isEmpty() ? term.asPoints(rest) : limit(term, rest));
        }
    }

    /** What the limits {@code term}'s grants share took back. */
    @Nonnull
    private static GainTerm limit(@Nonnull GainTerm term, double points) {
        return term.summing(List.of()).with(StatContribution.of(SHARED, points, How.ADDS));
    }

    /** {@code term}'s pool amount as what multiplies it further down the chain leaves of it. */
    @Nonnull
    private static GainTerm through(@Nonnull GainTerm term, @Nonnull List<GainTerm> terms) {
        List<GainTerm> later = terms.stream()
                .filter(one -> one.link() > term.link() && one.by().how() != How.ADDS_LAST).toList();
        StatContribution by = term.by();
        return later.isEmpty() ? term
                : term.with(StatContribution.of(by.giver(), GainTerm.fold(later, by.amount()), by.how()));
    }
}
