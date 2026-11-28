package com.ziggfreed.common.track.gain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.grant.StatGrant;
import com.ziggfreed.common.stats.condition.ActCondition;
import com.ziggfreed.common.stats.condition.ActConditions;
import com.ziggfreed.common.stats.condition.HealAct;

/**
 * The act condition of a gain ({@code ZigOnGain}): it decodes inline in a Stat grant's {@code While} (the structural
 * gate), never holds as the holder stands, holds on a gain on one of its tracks or categories (any casing; every gain
 * with neither written) and on no other act; and the proof the per-track gain group converts (B283's C7) on one
 * candidate in the shape the stat-count draft lists (a per-track {@code TrackGain_<Track>} stat, a talent's +10, here on
 * the library's sample track so the library names no consumer's track): the fixture pick's old stat and the same pick
 * written as {@code TrackGain} bound to that track's gains give the same multiplier on its gain and none on another
 * track's. Fixture picks, never the shipped ones.
 */
class ZigOnGainConditionTest {

    private static final Ref<EntityStore> REF = new Ref<>((Store<EntityStore>) null, 1);

    private static final String OLD_GRANT = "{ \"Stat\": \"TrackGain_Zc_Track_Example\", \"Add\": 10 }";

    private static final String NEW_GRANT =
            "{ \"Stat\": \"TrackGain\", \"Add\": 10, \"While\": [ { \"Id\": \"ZigOnGain\", \"Tracks\": [ \"Zc_Track_Example\" ] } ] }";

    @BeforeAll
    static void registerTheCondition() {
        ZigOnGainCondition.ensureKnown();
    }

    @Test
    void itDecodesInsideAStatGrantsWhile_andNeverHoldsAsTheHolderStands() throws IOException {
        StatGrant grant = grant(NEW_GRANT);
        ZigOnGainCondition gain = assertInstanceOf(ZigOnGainCondition.class, grant.whileConditions()[0]);
        assertTrue(ActConditions.isActScoped(grant.whileConditions()));
        assertEquals(ActCondition.GAIN, gain.actKind());
        assertFalse(gain.eval(null, REF, Instant.EPOCH));
        Condition inverse = condition("{ \"Id\": \"ZigOnGain\", \"Tracks\": [ \"Zc_Track_Example\" ], \"Inverse\": true }");
        assertFalse(inverse.eval(null, REF, Instant.EPOCH), "its Inverse turns only a gain's answer around");
    }

    @Test
    void itHoldsOnAGainOnItsTrackOrCategory_anyCasing_andOnNoOtherAct() {
        ZigOnGainCondition own = ZigOnGainCondition.of(new String[] {" zc_track_example "}, null, null);
        assertTrue(own.holdsOnAct(null, null, GainAct.of("Zc_Track_Example", "Gathering"), Instant.EPOCH));
        assertFalse(own.holdsOnAct(null, null, GainAct.of("Other_Track", "Gathering"), Instant.EPOCH));
        assertFalse(own.holdsOnAct(null, null, new HealAct(null, true), Instant.EPOCH), "an act of another kind");

        ZigOnGainCondition gathering = ZigOnGainCondition.of(null, new String[] {"Gathering"}, null);
        assertTrue(gathering.holdsOnAct(null, null, GainAct.of("Other_Track", "GATHERING"), Instant.EPOCH));
        assertFalse(gathering.holdsOnAct(null, null, GainAct.of("Lone_Track", "Other_Category"), Instant.EPOCH));
        assertFalse(gathering.holdsOnAct(null, null, GainAct.of("Lone_Track", null), Instant.EPOCH), "no category");

        ZigOnGainCondition every = ZigOnGainCondition.of(null, null, null);
        assertTrue(every.holdsOnAct(null, null, GainAct.of("Lone_Track", null), Instant.EPOCH), "neither written");
    }

    @Test
    void itReadsOnlyTheTrackGainStats() {
        ZigOnGainCondition gain = ZigOnGainCondition.of(new String[] {"Zc_Track_Example"}, null, null);
        assertTrue(gain.readsStat("TrackGain"));
        assertTrue(gain.readsStat("TrackGain_Zc_Track_Example"));
        assertTrue(gain.readsStat("CategoryGain_Reputation"));
        assertFalse(gain.readsStat("GatherSpeed"));
        Set<String> codes = Set.copyOf(ActConditions.audit("GatherSpeed", new Condition[] {gain}).stream()
                .map(ActConditions.Problem::code).toList());
        assertTrue(codes.contains(ActConditions.ACT_STAT_UNREAD), "a gain never reads GatherSpeed");
    }

    @Test
    void theConvertedPickPaysTheSameOnItsTracksGain_andNoneOnAnotherTrack() throws IOException {
        List<StatGrant> before = List.of(grant(OLD_GRANT));
        List<StatGrant> after = List.of(grant(NEW_GRANT));
        for (String[] gain : new String[][] {{"Zc_Track_Example", "Gathering"}, {"Other_Track", "Gathering"}, {"Lone_Track", null}}) {
            double today = TrackGainStats.multiplier(todayPoints(before, gain[0], gain[1]), 1000.0);
            double converted = TrackGainStats.multiplier(convertedPoints(after, gain[0], gain[1]), 1000.0);
            assertEquals(today, converted, 1e-9, "a gain on " + gain[0]);
        }
        assertEquals(1.10, TrackGainStats.multiplier(todayPoints(before, "Zc_Track_Example", "Gathering"), 1000.0), 1e-9,
                "the old form's own reading, so the comparison is not of two ones");
    }

    /** Today's reading: the gain stats a gain reads by id (every track's, its category's, its own), each grant whole. */
    private static double todayPoints(@Nonnull List<StatGrant> grants, @Nonnull String track, String category) {
        Set<String> read = readIds(track, category);
        double points = 0.0;
        for (StatGrant grant : grants) {
            if (!grant.bound() && read.contains(grant.stat().toLowerCase(Locale.ROOT))) {
                points += grant.add();
            }
        }
        return points;
    }

    /**
     * The converted reading: the same ids, an unbound grant whole and an act-scoped one only where its list holds on
     * this gain (the one rule the act term asks, {@link ActConditions#holdsOnAct}).
     */
    private static double convertedPoints(@Nonnull List<StatGrant> grants, @Nonnull String track, String category) {
        Set<String> read = readIds(track, category);
        GainAct act = GainAct.of(track, category);
        double points = 0.0;
        for (StatGrant grant : grants) {
            if (!read.contains(grant.stat().toLowerCase(Locale.ROOT))) {
                continue;
            }
            if (!grant.bound() || ActConditions.holdsOnAct(null, null, grant.whileConditions(), act, Instant.EPOCH,
                    other -> true)) {
                points += grant.add();
            }
        }
        return points;
    }

    @Nonnull
    private static Set<String> readIds(@Nonnull String track, String category) {
        Set<String> ids = new HashSet<>();
        ids.add(TrackGainStats.GLOBAL_STAT.toLowerCase(Locale.ROOT));
        ids.add(TrackGainStats.statFor(track).toLowerCase(Locale.ROOT));
        if (category != null) {
            ids.add(TrackGainStats.categoryStatFor(category).toLowerCase(Locale.ROOT));
        }
        return ids;
    }

    @Nonnull
    private static StatGrant grant(@Nonnull String json) throws IOException {
        return StatGrant.CODEC.decodeJson(RawJsonReader.fromJsonString(json), new ExtraInfo());
    }

    @Nonnull
    private static Condition condition(@Nonnull String json) throws IOException {
        return Condition.CODEC.decodeJson(RawJsonReader.fromJsonString(json), new ExtraInfo());
    }
}
