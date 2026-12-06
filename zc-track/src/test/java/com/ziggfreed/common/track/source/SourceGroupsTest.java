package com.ziggfreed.common.track.source;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ziggfreed.common.match.MomentTable;
import com.ziggfreed.common.match.When;

/**
 * Who a moment pays when several sources match it (R1200): an exclusive group's rows are one ladder across tracks,
 * the most specific row the player has reached on its own track paying alone; {@code EveryMatch} (the source's, else
 * the server's) takes a source out of the competition; {@code AlsoKinds} answers more kinds with the same rows; a
 * routed source folds into its route's table; and a consumer's contribution stands over the files without moving
 * them. Every track here is a consumer's own climb, so the fold needs no track store.
 */
class SourceGroupsTest {

    private static final String BREAK = "BREAK_BLOCK";

    @BeforeEach
    void keepEveryClimb() {
        OwnClimbs.register(new OwnClimbs.Keeper() {
            @Override
            public boolean keeps(@Nonnull String trackId) {
                return true;
            }

            @Override
            public int level(@Nonnull UUID player, @Nonnull String trackId) {
                return 1;
            }

            @Override
            public void pay(@Nonnull UUID player, @Nonnull String trackId, double amount, @Nonnull String label) {
            }
        });
    }

    @AfterEach
    void clear() {
        OwnClimbs.clear();
    }

    private static SourceRow xp(double xp, Integer level) {
        return SourceRow.of(xp, null, level);
    }

    private static TrackSourceAsset source(String id, String track, String group, Map<String, SourceRow> rows) {
        return TrackSourceAsset.copyOf(TrackSourceAsset.of(id, track, When.of(BREAK, null, null), null, null, rows),
                id).exclusive(group).build();
    }

    private static Map<String, SourceRow> rows(Object... pairs) {
        Map<String, SourceRow> out = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            out.put((String) pairs[i], (SourceRow) pairs[i + 1]);
        }
        return out;
    }

    private static Map<String, TrackSourceAsset> sources(TrackSourceAsset... all) {
        Map<String, TrackSourceAsset> out = new LinkedHashMap<>();
        for (TrackSourceAsset source : all) {
            out.put(source.getId().toLowerCase(Locale.ROOT), source);
        }
        return out;
    }

    @Test
    void aGroupIsOneLadderAcrossTracksAndTheReachedRowPaysAlone() {
        TrackSources.Folded folded = TrackSources.fold(sources(
                source("Gem_Xp", "Gemcutting", "Skills", rows("Ore_Iron_Rich*", xp(70, 20))),
                source("Mining_Xp", "Mining", "Skills", rows("Ore_Iron*", xp(50, 10), "Ore_*", xp(30, null)))),
                false);
        MomentTable<TrackSources.Paid> group = folded.byGroup().get("skills");
        List<TrackSources.Paid> ladder = group.matching(BREAK, "Ore_Iron_Rich_Stone", null);
        assertEquals(3, ladder.size(), "every track's covering row is on the one ladder");
        assertEquals("Gemcutting", ladder.get(0).trackId(), "the longest name, on any track, is first");

        TrackSources.Paid lowGem = TrackSourceReactions.best(ladder,
                track -> track.equalsIgnoreCase("Gemcutting") ? 5 : 12);
        assertEquals("Mining", lowGem.trackId(), "below the gem row's level the next row, on Mining, pays");
        assertEquals(50.0, lowGem.row().xp());
        TrackSources.Paid highGem = TrackSourceReactions.best(ladder, track -> 25);
        assertEquals("Gemcutting", highGem.trackId(), "once the gem row is reached it pays, alone");
        assertTrue(folded.byTrack().isEmpty(), "a competing source keeps no table of its own");
    }

    @Test
    void twoTracksOnOneKeyStayTwoRowsAndTheFirstByIdKeepsATie() {
        TrackSources.Folded folded = TrackSources.fold(sources(
                source("B_Xp", "Beta", "Skills", rows("Log_*", xp(5, null))),
                source("A_Xp", "Alpha", "Skills", rows("Log_*", xp(7, null)))), false);
        List<TrackSources.Paid> ladder = folded.byGroup().get("skills").matching(BREAK, "Log_Oak", null);
        assertEquals(2, ladder.size(), "one key on two tracks is two rows");
        assertEquals("Alpha", TrackSourceReactions.best(ladder, t -> 1).trackId(), "a tie goes to the first id");
    }

    @Test
    void everyMatchTakesASourceOutOfItsGroupTheSourcesWordWinning() {
        TrackSourceAsset mining = source("Mining_Xp", "Mining", "Skills", rows("Ore_*", xp(30, null)));
        TrackSourceAsset gems = source("Gem_Xp", "Gemcutting", "Skills", rows("Ore_*", xp(20, null)));
        TrackSources.Folded server = TrackSources.fold(sources(mining, gems), true);
        assertTrue(server.byGroup().isEmpty(), "the server's every match pays each source on its own track");
        assertEquals(2, server.byTrack().size());

        TrackSourceAsset ownWord = TrackSourceAsset.copyOf(gems, "Gem_Xp").build();
        ownWord.everyMatch = Boolean.TRUE;
        TrackSources.Folded mixed = TrackSources.fold(sources(mining, ownWord), false);
        assertEquals(1, mixed.byGroup().get("skills").matching(BREAK, "Ore_Iron", null).size(),
                "the other source still competes");
        assertEquals(1, mixed.byTrack().get("gemcutting").matching(BREAK, "Ore_Iron", null).size(),
                "the source saying every match pays on its own track");

        TrackSourceAsset stays = TrackSourceAsset.copyOf(gems, "Gem_Xp").build();
        stays.everyMatch = Boolean.FALSE;
        TrackSources.Folded kept = TrackSources.fold(sources(mining, stays), true);
        assertEquals(1, kept.byGroup().get("skills").matching(BREAK, "Ore_Iron", null).size(),
                "a source saying only the best match pays stays in its group whatever the server says");
    }

    @Test
    void alsoKindsAnswersMoreMomentsWithTheSameRows() {
        TrackSourceAsset harvest = TrackSourceAsset.copyOf(source("Harvest_Xp", "Harvesting", null,
                rows("*Plant_Crop_*", xp(14, null))), "Harvest_Xp").alsoKinds(List.of("PICKUP_ITEM")).build();
        assertEquals(List.of(BREAK, "PICKUP_ITEM"), harvest.kindIds());
        MomentTable<TrackSources.Paid> table = TrackSources.fold(sources(harvest), false).byTrack().get("harvesting");
        assertEquals(1, table.matching(BREAK, "Plant_Crop_Wheat_Block", null).size());
        assertEquals(1, table.matching("PICKUP_ITEM", "Plant_Crop_Wheat_Item", null).size());
        assertEquals(table.matching(BREAK, "Plant_Crop_Wheat_Block", null).get(0).label(),
                table.matching("PICKUP_ITEM", "Plant_Crop_Wheat_Item", null).get(0).label(),
                "one source, one label, so one diminishing count");
    }

    @Test
    void aRoutedSourceFoldsIntoItsRouteAndNoTrack() {
        TrackSourceAsset kills = TrackSourceAsset.copyOf(TrackSourceAsset.of("Kill_Xp", null,
                When.of("KILL_ENTITY", null, null), null, null, rows("*Dummy*", xp(0, null))), "Kill_Xp")
                .base(null, null, 1.0).route("Weapon_Skill").exclusive("Skills").build();
        TrackSources.Folded folded = TrackSources.fold(sources(kills), false);
        assertTrue(folded.byTrack().isEmpty() && folded.byGroup().isEmpty(), "a routed source never competes");
        List<TrackSources.Paid> ladder = folded.byRoute().get("weapon_skill").matching("KILL_ENTITY", "Trork", null);
        assertEquals(1, ladder.size());
        assertEquals("", ladder.get(0).trackId(), "the route names the tracks per moment");
        assertEquals(1.0, ladder.get(0).row().perMaxHealth());
    }

    @Test
    void aContributionStandsOverTheFilesAndNeverMovesThem() {
        TrackSourceConfig config = TrackSourceConfig.getInstance();
        Map<String, TrackSourceAsset> pack = config.packLayer();
        try {
            TrackSourceAsset file = source("Mining_Xp", "Mining", "Skills", rows("Ore_*", xp(30, null)));
            config.contributor("test", files -> {
                TrackSourceAsset shipped = files.get("mining_xp");
                return shipped == null ? Map.of() : Map.of("Mining_Xp", TrackSourceAsset.copyOf(shipped, "Mining_Xp")
                        .rows(rows("Ore_*", xp(45, null))).build());
            });
            config.mergePackLayer(sources(file));
            int generation = config.filesGeneration();
            assertEquals(45.0, config.resolve("mining_xp").rows().get("Ore_*").xp(), "the contribution stands over");
            assertEquals(30.0, config.resolveFile("Mining_Xp").rows().get("Ore_*").xp(), "the file reads as shipped");
            config.refresh("test");
            assertEquals(generation, config.filesGeneration(), "a refresh is no fold of the files");
            config.contributor("test", null);
            assertEquals(30.0, config.resolve("mining_xp").rows().get("Ore_*").xp(), "taken out, the file stands");
        } finally {
            config.contributor("test", null);
            config.mergePackLayer(pack);
        }
        assertNull(config.resolve("mining_xp_never_shipped"));
    }
}
