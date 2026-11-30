package com.ziggfreed.common.playerstats;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.playerstats.asset.StatAsset;
import com.ziggfreed.common.progress.gate.GateSpec;

/**
 * A stat file's {@code Requires} (the codec leaf and the index's per-stat gate): the block decodes whole, its plain
 * mod-presence condition is the fold's alone (nothing of it is asked at a count), and what is left is what the index
 * hands the writer for that stat, matched without regard to case. A stat writing none asks nothing.
 */
class StatRequiresTest {

    @Test
    void aStatsRequiresDecodesAndItsPlayerPartIsWhatTheIndexAsksAtACount() throws IOException {
        StatAsset gated = decode("Talent_Record", "{ \"Kind\": \"Sum\", \"From\": [ { \"Kind\": \"PICKUP_ITEM\" } ], "
                + "\"Requires\": { \"Factors\": [ "
                + "{ \"Factor\": \"hytale:mod_installed\", \"Param\": \"Some:Mod\", \"Min\": 1 }, "
                + "{ \"Factor\": \"yourmod:talent\", \"Param\": \"collector\", \"Min\": 1 } ] } }");
        StatAsset modOnly = decode("Mod_Record", "{ \"From\": [ { \"Kind\": \"PICKUP_ITEM\" } ], "
                + "\"Requires\": { \"Factors\": [ "
                + "{ \"Factor\": \"hytale:mod_installed\", \"Param\": \"Some:Mod\", \"Min\": 1 } ] } }");
        StatAsset open = decode("Open_Record", "{ \"From\": [ { \"Kind\": \"PICKUP_ITEM\" } ] }");

        assertNotNull(gated.requires(), "the whole block is kept, mod presence included, for the fold to read");
        assertEquals(2, gated.requires().getFactors().length);
        GateSpec asked = gated.countsFor();
        assertNotNull(asked, "the talent condition is asked of the player at each count");
        assertFalse(asked.isEmpty());
        assertNull(modOnly.countsFor(), "a block naming only a mod asks the player nothing");
        assertNull(open.countsFor(), "a stat writing no Requires asks nothing");

        Map<String, StatAsset> stats = new LinkedHashMap<>();
        stats.put("talent_record", gated);
        stats.put("mod_record", modOnly);
        stats.put("open_record", open);
        StatIndex index = StatIndex.of(stats);
        assertNotNull(index.countsFor("TALENT_RECORD"), "the index answers the gate by stat id, case aside");
        assertNull(index.countsFor("Mod_Record"));
        assertNull(index.countsFor("Open_Record"));
        assertNull(index.countsFor("No_Such_Stat"));
        assertEquals(1, index.forKind("PICKUP_ITEM").stream().filter(l -> l.statId().equals("Talent_Record")).count(),
                "a gated stat still files its From entries: the gate is asked at the write, never at the match");
    }

    @Nonnull
    private static StatAsset decode(@Nonnull String id, @Nonnull String json) throws IOException {
        return StatAsset.CODEC.decodeJsonAsset(RawJsonReader.fromJsonString(json),
                new AssetExtraInfo<>(new AssetExtraInfo.Data(StatAsset.class, id, null)));
    }
}
