package com.ziggfreed.common.track.gain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.annotation.Nullable;

import org.junit.jupiter.api.Test;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.asset.TrackAsset;

/**
 * Every track's own gain stat, made (R1250, R1254): one id per track and per roster id, the track's own spelling after
 * {@code TrackGain_}, never moved by the order the roster comes in or the case an id is written in; an id a stat id
 * cannot carry gets none; the one body every made stat takes comes from the track settings' {@code GainStats}; a track
 * kept out of the shared pools still reads its own stat and never the every-track one; and a made stat's tooltip row
 * is written from the track's own name and pattern.
 */
class TrackGainStatTypesTest {

    @Test
    void oneStatPerTrackAndRosterId_spelledAsTheTrack_inNoOrderOfTheirs() {
        List<String> tracks = List.of("Mining", "Hallows_Eve_Old_Jack", "Pvp", "Zc_Track_Example");
        List<String> roster = List.of("hallows_eve_old_jack", "Dark_Arts", "MINING");
        List<String> ids = TrackGainStatTypes.statIdsFor(tracks, roster);
        assertEquals(List.of("TrackGain_Dark_Arts", "TrackGain_Hallows_Eve_Old_Jack", "TrackGain_Mining",
                "TrackGain_Pvp", "TrackGain_Zc_Track_Example"), ids,
                "each id once whatever its case, the track's spelling first, sorted");

        List<String> shuffledTracks = new ArrayList<>(tracks);
        List<String> shuffledRoster = new ArrayList<>(roster);
        Collections.reverse(shuffledTracks);
        Collections.reverse(shuffledRoster);
        assertEquals(ids, TrackGainStatTypes.statIdsFor(shuffledTracks, shuffledRoster),
                "the order a roster comes in never moves an id");
        assertEquals("TrackGain_Mining", TrackGainStatTypes.statIdOf("Mining"),
                "the id is the track's own, so renaming another track never touches it");
    }

    @Test
    void anIdAStatCannotCarryGetsNone() {
        assertNull(TrackGainStatTypes.statIdOf("My Skill"), "a space would break an item file's stat list");
        assertNull(TrackGainStatTypes.statIdOf("Odd.Track"));
        assertNull(TrackGainStatTypes.statIdOf("  "));
        assertNull(TrackGainStatTypes.statIdOf(null));
        assertEquals("TrackGain_Yours-2", TrackGainStatTypes.statIdOf("Yours-2"));
        assertEquals(List.of("TrackGain_Fine"), TrackGainStatTypes.statIdsFor(List.of("Fine", "Not fine"), List.of()));
    }

    @Test
    void everyMadeStatTakesTheSettingsShape() throws IOException {
        TrackSettingsAsset unwritten = new TrackSettingsAsset();
        JsonObject body = JsonParser.parseString(TrackGainStatTypes.statBody(unwritten, Map.of()))
                .getAsJsonObject();
        assertFalse(body.has("Tags"), "a stat shown as none carries no tag");
        assertEquals(-100.0, body.get("Min").getAsDouble(), 1e-9, "a modifier can at most stop a gain");
        assertEquals(0.0, body.get("Max").getAsDouble(), 1e-9, "nothing raises a gain on an entity carrying nothing");
        assertEquals(0.0, body.get("InitialValue").getAsDouble(), 1e-9);
        assertFalse(body.get("Shared").getAsBoolean());
        assertFalse(body.get("HideFromTooltip").getAsBoolean());

        TrackSettingsAsset owner = TrackSettingsAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(
                "{ \"GainStats\": { \"Min\": -50, \"Max\": 10, \"HideFromTooltip\": true } }"),
                null, new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackSettingsAsset.class, "Default", null)));
        JsonObject tuned = JsonParser.parseString(TrackGainStatTypes.statBody(owner, Map.of("ZigStatGroup", "XP")))
                .getAsJsonObject();
        assertEquals("XP", tuned.getAsJsonObject("Tags").getAsJsonArray("ZigStatGroup").get(0).getAsString(),
                "the group of the stat it is shown as, in the shape a stat file's tags take");
        assertEquals(-50.0, tuned.get("Min").getAsDouble(), 1e-9);
        assertEquals(10.0, tuned.get("Max").getAsDouble(), 1e-9);
        assertEquals(10.0, tuned.get("InitialValue").getAsDouble(), 1e-9, "a new entity starts where the stat stands");
        assertTrue(tuned.get("HideFromTooltip").getAsBoolean());

        TrackSettingsAsset inverted = TrackSettingsAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(
                "{ \"GainStats\": { \"Min\": 20, \"Max\": 5 } }"),
                null, new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackSettingsAsset.class, "Default", null)));
        assertEquals(20.0, inverted.gainStatMax(), 1e-9, "the stat never stands below its own lowest");
    }

    @Test
    void aMadeStatIsShownAsTheOneThatRaisesItsGains() throws IOException {
        assertEquals("TrackGain", TrackGainStatTypes.shownAs(decode("Mining", null, "{ \"Category\": \"Gathering\" }")),
                "a track that runs Bonus stands in TrackGain's group");
        TrackAsset standing = decode("Old_Jack", null,
                "{ \"Category\": \"Reputation\", \"Gain\": { \"Factors\": [ \"World\" ] } }");
        assertEquals("CategoryGain_Reputation", TrackGainStatTypes.shownAs(standing), "any other beside its category's");
        assertNull(TrackGainStatTypes.shownAs(decode("Plain", null, "{ \"Gain\": { \"Factors\": [] } }")));
    }

    @Test
    void aTrackKeptOutOfThePoolsStillReadsItsOwnStatAndNeverTheEveryTrackOne() throws IOException {
        TrackAsset pooled = decode("Mining", null, "{ \"Category\": \"Gathering\" }");
        TrackAsset apart = decode("Pvp", null, "{ \"Category\": \"Pvp\", \"Pooled\": false }");
        List<String> pooledIds = TrackGainStats.statIdsFor(scope(pooled));
        List<String> apartIds = TrackGainStats.statIdsFor(scope(apart));
        assertEquals(List.of("TrackGain", "CategoryGain_Gathering", "TrackGain_Mining"), pooledIds.subList(0, 3));
        assertEquals("TrackGain_Pvp", apartIds.get(0), "its own stat, made for every track, comes first");
        assertFalse(apartIds.contains("TrackGain"), "never the every-track stat");
        assertFalse(apartIds.contains("CategoryGain_Pvp"), "never its category's");
        assertEquals(TrackGainStatTypes.statIdOf("Pvp"), apartIds.get(0), "the stat read is the stat made");
    }

    @Test
    void aMadeStatIsNamedFromItsTrack_inEveryLocaleItReadsOtherwise() throws IOException {
        TrackAsset skill = decode("Mining", null, "{ \"Category\": \"Gathering\", \"Text\": { \"TitleKey\": "
                + "\"yours.skill.mining\" }, \"Tags\": { \"ZigGainStatLabel\": [ \"yours.pattern\" ] } }");
        TrackAsset reputation = decode("Old_Jack", null, "{ \"Category\": \"Reputation\" }");
        Map<String, String> words = Map.of(
                "en-US|yours.skill.mining", "Mining", "de-DE|yours.skill.mining", "Bergbau",
                "en-US|yours.pattern", "{track} Bonus XP: {value}%", "de-DE|yours.pattern", "{track}-Bonus: {value}%",
                "en-US|" + TrackGainStatLabels.PATTERN_KEY + ".reputation", "{track} Gain: {value}%");
        Map<String, Map<String, String>> rows = TrackGainStatLabels.rows(
                List.of("TrackGain_Mining", "TrackGain_Old_Jack", "TrackGain_Taken", "TrackGain_No_Track"),
                id -> switch (id) {
                    case "Mining" -> skill;
                    case "Old_Jack" -> reputation;
                    case "Taken" -> reputation;
                    default -> null;
                },
                (locale, key) -> words.getOrDefault(locale + "|" + key, words.get("en-US|" + key)),
                full -> full.equals("client.itemTooltip.stats.TrackGain_Taken"));
        assertEquals(Map.of("itemTooltip.stats.TrackGain_Mining", "Mining Bonus XP: {value}%",
                "itemTooltip.stats.TrackGain_Old_Jack", "Old_Jack Gain: {value}%"), rows.get("en-US"),
                "its tag's pattern, else its category's; a row another pack defines and a stat with no track get none");
        assertEquals(Map.of("itemTooltip.stats.TrackGain_Mining", "Bergbau-Bonus: {value}%"), rows.get("de-DE"),
                "a locale gets a row only where it reads otherwise than English");
        assertTrue(rows.get("fr-FR").isEmpty());
    }

    private static GainScope scope(TrackAsset asset) {
        return new GainScope(TrackKey.player(new UUID(0L, 9L), asset.getId()), new TrackDef(asset, null), null, null);
    }

    private static TrackAsset decode(String id, @Nullable TrackAsset parent, String json) throws IOException {
        return TrackAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), parent,
                new AssetExtraInfo<>(new AssetExtraInfo.Data(TrackAsset.class, id,
                        parent == null ? null : parent.getId())));
    }
}
