package com.ziggfreed.common.objectives.title;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.event.IEvent;
import com.ziggfreed.common.entity.title.ActiveTitles;
import com.ziggfreed.common.entity.title.ZigMarkComponent;
import com.ziggfreed.common.event.NativeEventSeam;
import com.ziggfreed.common.loot.reward.RewardKindRegistry;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.objectives.title.MarkUnlocks.Outcome;
import com.ziggfreed.common.playerdata.PlayerRecords;
import com.ziggfreed.common.subject.Subject;

/**
 * The {@code Mark} reward kind and the one write path it pays through, over a bare record with the event redirected:
 * which marks a reward list gives, the retry line a queue replays, what each write answers, that only a real change is
 * announced, that a new mark shows itself the way a new title does, and that the off-thread record says what the
 * record says.
 */
class MarkRewardKindTest {

    private static final Path FILE = Path.of("marks.json");

    private final List<Class<?>> announced = new ArrayList<>();
    private ZigMarkComponent marks;
    private Subject player;

    @BeforeEach
    void setUp() throws Exception {
        TitleEvents.publishTo(new NativeEventSeam.Publisher() {
            @Override
            public <E extends IEvent<Void>> void publish(@Nonnull Class<E> type, @Nonnull Supplier<E> build) {
                announced.add(type);
            }
        });
        MarkConfig.getInstance().mergePackLayer(Map.of(
                "gold", MarkAssetTest.mark("{ \"Look\": { \"Symbol\": \"«¤»\" } }", "Gold"),
                "silver", MarkAssetTest.mark("{ \"Look\": { \"Symbol\": \"¤\" } }", "Silver")));
        marks = new ZigMarkComponent();
        player = Subject.of(UUID.randomUUID(), "tester");
    }

    @AfterEach
    void restore() {
        TitleEvents.publishTo(null);
        PlayerRecords.publishTo(null);
        ActiveTitles.clear();
        MarkConfig.getInstance().mergePackLayer(Map.of());
        MarkOwnerLayers.applySwitches(null, FILE);
    }

    @Test
    void aRewardListNamesItsMarksOnceEachInOrder() {
        List<RewardSpec> rewards = List.of(
                RewardSpec.of("Title", Map.of("Title", "Some_Title")),
                RewardSpec.of("Mark", Map.of("Mark", "Gold", "Like", "Template")),
                RewardSpec.of("mark", Map.of("Mark", "Silver")),
                RewardSpec.of("Mark", Map.of("Mark", "gold")),
                RewardSpec.of("Mark", Map.of()));

        assertEquals(List.of("gold", "silver"), MarkRewardKind.marksIn(rewards));
        assertTrue(MarkRewardKind.isMarkReward(rewards.get(2)), "the kind matches without regard to case");
        assertEquals("Template", MarkRewardKind.likeOf(rewards.get(1)));
        assertEquals("", MarkRewardKind.likeOf(rewards.get(2)));
    }

    @Test
    void aGrantOwedToSomebodyOfflineIsTheZigmarkGrantLine() {
        MarkRewardKind kind = markKind();
        assertEquals("zigmark grant --player=tester --mark=Gold",
                kind.retryCommand(RewardSpec.of("Mark", Map.of("Mark", "Gold")), player, "test"));
        assertNull(kind.retryCommand(RewardSpec.of("Mark", Map.of()), player, "test"), "nothing named, nothing queued");
        assertNull(kind.retryCommand(RewardSpec.of("Mark", Map.of("Mark", "a:b")), player, "test"),
                "an id the save refuses is never queued");
    }

    @Test
    void aNewMarkIsHeldOnceShowsItselfAndIsAnnouncedOnce() {
        assertEquals(Outcome.UNLOCKED, MarkUnlocks.write(marks, player, "Gold", true));
        assertTrue(marks.holds("gold"));
        assertEquals("gold", marks.shownMark(), "a first mark shows itself, as a first title does");
        assertEquals("gold", ActiveTitles.markOf(player.id()), "a menu on another world thread reads it at once");
        assertEquals(List.of(ZigMarkChangedEvent.class, ZigMarkChangedEvent.class), announced,
                "the unlock and the show it made");

        announced.clear();
        assertEquals(Outcome.ALREADY_UNLOCKED, MarkUnlocks.write(marks, player, "GOLD", true));
        assertEquals(List.of(), announced, "a write that changed nothing announces nothing");
    }

    @Test
    void aSecondMarkWaitsToBeChosenAndShowingNoneSticks() {
        MarkUnlocks.write(marks, player, "gold", true);
        MarkUnlocks.write(marks, player, "silver", true);
        assertEquals("gold", marks.shownMark(), "only a player showing none has a new mark shown for them");

        assertEquals(Outcome.SHOWN, MarkUnlocks.showWrite(marks, player, "silver"));
        assertEquals("silver", ActiveTitles.markOf(player.id()));
        assertEquals(Outcome.ALREADY_SHOWN, MarkUnlocks.showWrite(marks, player, "silver"));

        assertEquals(Outcome.HIDDEN, MarkUnlocks.showNoneWrite(marks, player));
        assertNull(ActiveTitles.markOf(player.id()));
        assertTrue(marks.choseNone());
        MarkUnlocks.write(marks, player, "bronze", true);
        assertNull(marks.shownMark(), "a player who chose none is never shown a new mark");
    }

    @Test
    void aMarkNotHeldCannotBeShownAndARevokeTakesTheShownOneOff() {
        assertEquals(Outcome.NOT_UNLOCKED, MarkUnlocks.showWrite(marks, player, "gold"));
        MarkUnlocks.write(marks, player, "gold", true);
        assertEquals(Outcome.REVOKED, MarkUnlocks.write(marks, player, "gold", false));
        assertFalse(marks.holds("gold"));
        assertNull(marks.shownMark());
        assertTrue(ActiveTitles.heldMarks(player.id()).isEmpty(), "the off-thread record lets it go too");
        assertEquals(Outcome.NOT_UNLOCKED, MarkUnlocks.write(marks, player, "gold", false));
    }

    @Test
    void aReservedOrBlankIdIsRefusedAndNoRecordSaysSo() {
        assertEquals(Outcome.REFUSED, MarkUnlocks.write(marks, player, "a|b", true));
        assertEquals(Outcome.REFUSED, MarkUnlocks.write(marks, player, "  ", true));
        assertEquals(Outcome.NO_RECORD, MarkUnlocks.write(null, player, "gold", true));
        assertTrue(marks.held().isEmpty());
    }

    @Test
    void autoShowOffLeavesANewMarkUnshown() {
        MarkOwnerLayers.applySwitches(JsonParser.parseString("{ \"$Show\": { \"AutoShow\": false } }")
                .getAsJsonObject(), FILE);
        MarkUnlocks.write(marks, player, "gold", true);
        assertTrue(marks.holds("gold"));
        assertNull(marks.shownMark());
    }

    @Test
    void theRecordRoundTripsThroughItsCodec() {
        MarkUnlocks.write(marks, player, "gold", true);
        MarkUnlocks.write(marks, player, "silver", true);
        MarkUnlocks.showNoneWrite(marks, player);
        MarkUnlocks.showWrite(marks, player, "silver");
        ExtraInfo info = new ExtraInfo();
        ZigMarkComponent back = ZigMarkComponent.CODEC.decode(ZigMarkComponent.CODEC.encode(marks, info), info);
        assertTrue(back.holds("gold") && back.holds("silver"));
        assertEquals("silver", back.shownMark());
        assertFalse(back.choseNone(), "showing one cleared the saved Show none");
    }

    @Nonnull
    private static MarkRewardKind markKind() {
        RewardKindRegistry kinds = new RewardKindRegistry();
        MarkRewardKind.registerInto(kinds);
        return (MarkRewardKind) kinds.handler("mark");
    }
}
