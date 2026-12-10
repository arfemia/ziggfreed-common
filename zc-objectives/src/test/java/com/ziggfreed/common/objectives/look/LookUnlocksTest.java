package com.ziggfreed.common.objectives.look;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Supplier;

import javax.annotation.Nonnull;

import org.bson.BsonDocument;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.google.gson.JsonParser;
import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.event.IEvent;
import com.ziggfreed.common.entity.look.ZigLookComponent;
import com.ziggfreed.common.event.NativeEventSeam;
import com.ziggfreed.common.loot.reward.RewardKindRegistry;
import com.ziggfreed.common.loot.reward.RewardSpec;
import com.ziggfreed.common.objectives.look.LookUnlocks.Outcome;
import com.ziggfreed.common.playerdata.PlayerRecords;
import com.ziggfreed.common.playerdata.ZigPlayerRecordChangedEvent;
import com.ziggfreed.common.subject.Subject;

/**
 * The look write path and its persistence seam, over a bare record with both event families redirected: what each write
 * answers, that every real change (and only a real change) says the saved record changed, so a consumer keeping player
 * data in its own database saves it, that a first look is worn at once while the owner leaves {@code $AutoWear} on, and
 * that the record survives its codec and loads from a save written before looks existed.
 */
class LookUnlocksTest {

    private static final Path FILE = Path.of("looks.json");

    private final List<Class<?>> lookEvents = new ArrayList<>();
    private final List<Class<?>> recordEvents = new ArrayList<>();
    private ZigLookComponent looks;
    private Subject player;

    @BeforeEach
    void setUp() throws IOException {
        LookUnlocks.publishTo(recorder(lookEvents));
        PlayerRecords.publishTo(recorder(recordEvents));
        LookConfig.getInstance().mergePackLayer(Map.of("glow", look("{}", "Glow"), "trail", look("{}", "Trail")));
        looks = new ZigLookComponent();
        player = Subject.of(UUID.randomUUID(), "tester");
    }

    @AfterEach
    void restore() {
        LookUnlocks.publishTo(null);
        PlayerRecords.publishTo(null);
        LookConfig.getInstance().mergePackLayer(Map.of());
        LookOwnerLayers.applySwitch(null, FILE);
    }

    @Test
    void aFirstLookIsOwnedWornAndSavedOnce() {
        assertEquals(Outcome.UNLOCKED, LookUnlocks.write(looks, player, "Glow", true));
        assertTrue(looks.owns("glow"));
        assertEquals("glow", looks.wornLook(), "a player wearing none wears a new look at once");
        assertEquals(List.of(ZigLookChangedEvent.class, ZigLookChangedEvent.class), lookEvents,
                "the unlock and the wear it made");
        assertEquals(List.of(ZigPlayerRecordChangedEvent.class, ZigPlayerRecordChangedEvent.class), recordEvents,
                "each real change tells a consumer's database to save the record");

        lookEvents.clear();
        recordEvents.clear();
        assertEquals(Outcome.ALREADY_UNLOCKED, LookUnlocks.write(looks, player, "GLOW", true));
        assertEquals(Outcome.ALREADY_WORN, LookUnlocks.wearWrite(looks, player, "glow"));
        assertEquals(List.of(), lookEvents, "a write that changed nothing announces nothing");
        assertEquals(List.of(), recordEvents, "and asks for no save");
    }

    @Test
    void aSecondLookWaitsSwitchingAndTakingOffKeepBothOwned() {
        LookUnlocks.write(looks, player, "glow", true);
        LookUnlocks.write(looks, player, "trail", true);
        assertEquals("glow", looks.wornLook(), "only a player wearing none has a new look put on");

        assertEquals(Outcome.WORN, LookUnlocks.wearWrite(looks, player, "trail"));
        assertEquals("trail", looks.wornLook());
        assertEquals(Outcome.TAKEN_OFF, LookUnlocks.takeOffWrite(looks, player));
        assertNull(looks.wornLook());
        assertEquals(Outcome.NONE_WORN, LookUnlocks.takeOffWrite(looks, player));
        assertEquals(List.of("glow", "trail"), LookUnlocks.ownedOf(looks), "taking a look off keeps it owned");
    }

    @Test
    void aLookNotOwnedCannotBeWornAndARevokeTakesTheWornOneOff() {
        assertEquals(Outcome.NOT_UNLOCKED, LookUnlocks.wearWrite(looks, player, "glow"));
        LookUnlocks.write(looks, player, "glow", true);
        assertEquals(Outcome.REVOKED, LookUnlocks.write(looks, player, "glow", false));
        assertFalse(looks.owns("glow"));
        assertNull(looks.wornLook());
        assertEquals(Outcome.NOT_UNLOCKED, LookUnlocks.write(looks, player, "glow", false));
    }

    @Test
    void aReservedOrBlankIdIsRefusedAndNoRecordSaysSo() {
        assertEquals(Outcome.REFUSED, LookUnlocks.write(looks, player, "a|b", true));
        assertEquals(Outcome.REFUSED, LookUnlocks.write(looks, player, "  ", true));
        assertEquals(Outcome.NO_RECORD, LookUnlocks.write(null, player, "glow", true));
        assertTrue(looks.owned().isEmpty());
        assertEquals(List.of(), recordEvents);
    }

    @Test
    void autoWearOffOrALookNotOnOfferWaitsToBeWorn() {
        LookUnlocks.write(looks, player, "unknown", true);
        assertNull(looks.wornLook(), "a look no file puts on offer is owned but not put on");

        LookOwnerLayers.applySwitch(JsonParser.parseString("{ \"$AutoWear\": false }").getAsJsonObject(), FILE);
        LookUnlocks.write(looks, player, "glow", true);
        assertTrue(looks.owns("glow"));
        assertNull(looks.wornLook());
    }

    @Test
    void aGrantOwedToSomebodyOfflineIsTheZiglookGrantLine() {
        RewardKindRegistry kinds = new RewardKindRegistry();
        LookRewardKind.registerInto(kinds);
        LookRewardKind kind = (LookRewardKind) kinds.handler("look");
        assertEquals("ziglook grant --player=tester --look=Glow",
                kind.retryCommand(RewardSpec.of("Look", Map.of("Look", "Glow")), player, "test"));
        assertNull(kind.retryCommand(RewardSpec.of("Look", Map.of()), player, "test"), "nothing named, nothing queued");
        assertNull(kind.retryCommand(RewardSpec.of("Look", Map.of("Look", "a:b")), player, "test"),
                "an id the save refuses is never queued");
        assertEquals(List.of("glow", "trail"), LookRewardKind.looksIn(List.of(
                RewardSpec.of("Look", Map.of("Look", "Glow")), RewardSpec.of("look", Map.of("Look", "trail")),
                RewardSpec.of("Title", Map.of("Title", "Glow")), RewardSpec.of("Look", Map.of("Look", "GLOW")))));
    }

    @Test
    void theRecordRoundTripsAndAnOldSaveLoadsAsNoLooks() {
        LookUnlocks.write(looks, player, "glow", true);
        LookUnlocks.write(looks, player, "trail", true);
        LookUnlocks.wearWrite(looks, player, "trail");
        ExtraInfo info = new ExtraInfo();
        ZigLookComponent back = ZigLookComponent.CODEC.decode(ZigLookComponent.CODEC.encode(looks, info), info);
        assertTrue(back.owns("glow") && back.owns("trail"));
        assertEquals("trail", back.wornLook());

        ZigLookComponent empty = ZigLookComponent.CODEC.decode(new BsonDocument(), new ExtraInfo());
        assertTrue(empty.owned().isEmpty(), "a save without the leaves loads as no looks");
        assertNull(empty.wornLook());
    }

    @Nonnull
    private static LookAsset look(String json, String id) throws IOException {
        AssetExtraInfo.Data data = new AssetExtraInfo.Data(LookAsset.class, id, null);
        return LookAsset.CODEC.decodeAndInheritJsonAsset(RawJsonReader.fromJsonString(json), null,
                new AssetExtraInfo<>(data));
    }

    @Nonnull
    private static NativeEventSeam.Publisher recorder(@Nonnull List<Class<?>> into) {
        return new NativeEventSeam.Publisher() {
            @Override
            public <E extends IEvent<Void>> void publish(@Nonnull Class<E> type, @Nonnull Supplier<E> build) {
                into.add(type);
            }

            @Override
            public <E extends IEvent<Void>> boolean listening(@Nonnull Class<E> type) {
                return true;
            }
        };
    }
}
