package com.ziggfreed.common.track;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.server.core.modules.entitystats.modifier.Modifier;
import com.hypixel.hytale.server.core.modules.entitystats.modifier.StaticModifier;
import com.ziggfreed.common.stats.condition.BoundGrants;
import com.ziggfreed.common.stats.sources.StatContribution;
import com.ziggfreed.common.stats.sources.StatContribution.How;
import com.ziggfreed.common.stats.sources.StatContribution.State;
import com.ziggfreed.common.stats.sources.StatLine;

/**
 * The rows a player reads for a gain add up to what the gain pays, whatever was opened into its givers; a gain that
 * stops has its step's word for it and no rows.
 */
class GainRowsTest {

    private static final TrackKey KEY = TrackKey.player(new UUID(0L, 1L), "mining");

    /** A stat everyone starts with 5 of, given 20 by a talent and a tenth more by a meal, a set waiting: 27.5. */
    private static final StatLine STAT = new StatLine("Gain", 5.0, 27.5, 27.5, false, StatLine.Held.PLAIN, null, null,
            List.of(), List.of(
                    StatContribution.of("talent", 20.0, How.ADDS),
                    StatContribution.of("meal", 1.1, How.MULTIPLIES).lasting(60.0),
                    StatContribution.of("set", 40.0, How.ADDS).standing(State.WAITING, false)));

    @Test
    void openedRowsFoldToWhatLands() {
        // Two grants of 10 that share a limit of 15, a cap that took 30 back, and a pool filled before a multiplier.
        List<GainTerm> terms = List.of(
                GainTerm.adds("stat:Gain", 27.5).at(0),
                GainTerm.adds(GainTerm.BOUND, 15.0).summing(List.of(grant("a"), grant("b"))).at(0),
                GainTerm.adds("boost:Token", 100.0).lasting(30.0).at(0),
                GainTerm.adds("boost:Weaker", 50.0).notCounting(State.OUTDONE).at(0),
                GainTerm.held("Boost", -30.0).at(0),
                GainTerm.multiplies(GainTerm.WORLD, 0.5).at(1),
                GainTerm.fromPool(GainTerm.RESTED, 40.0, 900L).at(2),
                GainTerm.multiplies(GainTerm.PRESTIGE, 1.1).at(3));
        double landed = (100.0 * 2.125 * 0.5 + 40.0) * 1.1;
        GainPreview preview = new GainPreview(KEY, 100.0, landed, 1000L, GainPreview.Status.PAYS, null, terms);

        GainRows rows = GainRows.of(preview, id -> id.equals("Gain") ? STAT : null);

        assertEquals(landed, GainTerm.fold(rows.counted(), 100.0), 1e-6);
        List<GainTerm> adding = rows.adding().get(0);
        assertEquals("boost:Token", adding.get(0).by().giver(), "the largest first");
        assertTrue(GainRows.isLimit(adding.get(adding.size() - 1)), "what a limit took back last");
        assertEquals(60.0, row(adding, "meal").by().secondsLeft(), "a giver keeps what the sheet read of it");
        assertEquals(5.0, row(adding, GainRows.SHARED).by().amount() * -1.0, 1e-6, "the shared limit is a row");
        assertEquals(10.0, row(adding, "talent:a").by().amount(), 1e-6, "a grant reads as its giver's own key");
        assertEquals(1, rows.waiting().size(), "what does not count is outside the number");
    }

    @Test
    void aStoppedGainSaysWhyAndHasNoRows() {
        GainPreview stopped = new GainPreview(KEY, 100.0, 0.0, 1000L, GainPreview.Status.STOPPED, "World", List.of(
                GainTerm.adds("boost:Token", 100.0).writtenBy("Boost").at(0),
                GainTerm.stops(GainTerm.WORLD, "why.world").writtenBy("World").at(1)));

        assertEquals("why.world", stopped.whyStopped());
        assertEquals(List.of(), GainRows.of(stopped, id -> STAT).counted());
        assertNull(GainPreview.none(KEY, 100.0, GainPreview.Status.AT_TOP).whyStopped(), "only a stop has a step");
    }

    @Test
    void aStopThatGivesNoReasonBorrowsNone() {
        GainPreview stopped = new GainPreview(KEY, 100.0, 0.0, 1000L, GainPreview.Status.STOPPED, "Gate", List.of(
                GainTerm.multiplies(GainTerm.WORLD, 0.5).because("why.world").writtenBy("World").at(0),
                GainTerm.ofStep("Gate", 0.0).writtenBy("Gate").at(1)));

        assertNull(stopped.whyStopped(), "the world only cut the gain, so its reason is not why it stopped");
    }

    @Nonnull
    private static GainTerm row(@Nonnull List<GainTerm> rows, @Nonnull String giver) {
        return rows.stream().filter(row -> row.by().giver().equals(giver)).findFirst().orElseThrow();
    }

    @Nonnull
    private static BoundGrants.Held grant(@Nonnull String id) {
        return new BoundGrants.Held(BoundGrants.MODIFIER_PREFIX + "talent:" + id, 1, "Gain", new StaticModifier(
                Modifier.ModifierTarget.MAX, StaticModifier.CalculationType.ADDITIVE, 10.0f), List.of(), 0.0,
                BoundGrants.Standing.ON_ACT);
    }
}
