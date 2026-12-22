package com.ziggfreed.common.track.lamp;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.bson.BsonValue;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.codec.ExtraInfo;
import com.ziggfreed.common.loot.reward.RewardKindRegistry;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.subject.Subject;

/**
 * The lamp's two new leaves: {@code Except} (tracks it never goes to, the paying track's on a level ladder) and
 * {@code Boost} (a boost lamp, each pick starting that boost). They decode from a reward, ride the stack's document,
 * tell two lamps apart and replay whole in a Claim's line, since a boost lamp has no minutes to scale.
 */
class BoostLampTest {

    private static final Subject CLAIMER = Subject.of(UUID.randomUUID(), "{player}");

    @Test
    void aBoostLampDecodesFromItsRewardAndPaysWithoutAPrice() {
        TrackLamp lamp = TrackLampRewardKind.lampOf(RewardSpec.of(TrackLampRewardKind.KIND,
                Map.of("Boost", "Your_Boost", "Percent", "50", "Seconds", "1800", "Except", "Mining, Fishing")));
        assertTrue(lamp.startsBoost());
        assertTrue(lamp.pays(), "a boost to start is something to pay");
        assertEquals("Your_Boost", lamp.boost());
        assertEquals(50.0, lamp.boostPercent());
        assertEquals(1800L, lamp.boostSeconds());
        assertEquals(List.of("Mining", "Fishing"), lamp.except());
        assertEquals(TrackLamp.BOOST_ITEM_ID, lamp.itemId(), "a boost lamp is minted onto its own item");
        TrackLamp minutes = TrackLampRewardKind.lampOf(RewardSpec.of(TrackLampRewardKind.KIND,
                Map.of("Price", "Your_Row", "Except", "Mining")));
        assertFalse(minutes.startsBoost());
        assertEquals(TrackLamp.ITEM_ID, minutes.itemId());
    }

    @Test
    void theNewLeavesRideTheDocumentAndTellLampsApart() {
        TrackLamp lamp = new TrackLamp(null, null, null, null, 1, List.of(), "Combat", null, List.of("Mining"),
                "Your_Boost", 100.0, 3600L);
        ExtraInfo info = new ExtraInfo();
        BsonValue saved = TrackLamp.CODEC.encode(lamp, info);
        TrackLamp read = TrackLamp.CODEC.decode(saved, info);
        assertEquals(lamp, read, "the stack's document reads back the same lamp");
        assertNotEquals(lamp, new TrackLamp(null, null, null, null, 1, List.of(), "Combat", null,
                List.of("Fishing"), "Your_Boost", 100.0, 3600L), "a lamp leaving out another track is another lamp");
        assertEquals(new TrackLamp("Quest", null, null, 30, 2, List.of(), null, null),
                new TrackLamp("Quest", null, null, 30, 2, List.of(), null, null, null, null, null, null),
                "the older constructor makes the same lamp");
    }

    @Test
    void aBoostLampReplaysWholeInAClaimsLine() {
        RewardKindRegistry kinds = new RewardKindRegistry();
        TrackLampRewardKind.registerInto(kinds);
        RewardSpec spec = RewardSpec.of(TrackLampRewardKind.KIND,
                Map.of("Boost", "Your_Boost", "Percent", "50", "Seconds", "900", "Except", "Mining"));
        String line = kinds.handler(TrackLampRewardKind.KIND).retryCommand(spec, CLAIMER, "test");
        assertTrue(line != null && line.contains("--boost=Your_Boost") && line.contains("--percent=50")
                && line.contains("--seconds=900") && line.contains("--except=Mining"), "the line keeps it whole: "
                + line);
        assertNull(kinds.handler(TrackLampRewardKind.KIND).scalableRetryCommand(spec, CLAIMER, "test"),
                "a boost lamp has no minutes, so a share of its Claim never makes a smaller one");
        assertEquals(spec, kinds.handler(TrackLampRewardKind.KIND).stamp(spec, CLAIMER),
                "and it is kept as written: nothing to price");
    }

    @Test
    void aNameWithASpaceIsQuotedInAClaimsLine() {
        RewardKindRegistry kinds = new RewardKindRegistry();
        TrackLampRewardKind.registerInto(kinds);
        String line = kinds.handler(TrackLampRewardKind.KIND).retryCommand(RewardSpec.of(TrackLampRewardKind.KIND,
                Map.of("Minutes", "15", "Category", "Dark Arts,Combat", "Except", "Mining,Fishing")), CLAIMER, "test");
        assertTrue(line != null && line.contains(" --category=\"Dark Arts,Combat\"")
                && line.contains(" --except=Mining,Fishing"), "unquoted, the engine loses a word: " + line);
    }
}
