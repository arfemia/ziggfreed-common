package com.ziggfreed.common.stats.condition;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;

import java.io.IOException;
import java.time.Instant;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import com.hypixel.hytale.codec.ExtraInfo;
import com.hypixel.hytale.codec.util.RawJsonReader;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * The drop-ahead condition decodes through the engine's own condition map with its two knobs (and their defaults
 * unwritten), and an entity it cannot read (no world, no position) never holds. The walk itself is zc-core's
 * {@code DropAheadTest}.
 */
class ZigDropAheadConditionTest {

    private static final Ref<EntityStore> REF = new Ref<>((Store<EntityStore>) null, 1);

    @BeforeAll
    static void registerTheCondition() {
        if (Condition.CODEC.getCodecFor(ZigDropAheadCondition.TYPE_NAME) == null) {
            Condition.CODEC.register(ZigDropAheadCondition.TYPE_NAME, ZigDropAheadCondition.class,
                    ZigDropAheadCondition.codec());
        }
    }

    @Test
    void itDecodesItsKnobs_andReadsTheDefaultsUnwritten() throws IOException {
        ZigDropAheadCondition written = assertInstanceOf(ZigDropAheadCondition.class,
                condition("{ \"Id\": \"ZigDropAhead\", \"Min\": 7, \"Reach\": 8 }"));
        assertEquals(7, written.min());
        assertEquals(8.0, written.reach());
        ZigDropAheadCondition bare = assertInstanceOf(ZigDropAheadCondition.class,
                condition("{ \"Id\": \"ZigDropAhead\" }"));
        assertEquals(ZigDropAheadCondition.DEFAULT_MIN, bare.min());
        assertEquals(ZigDropAheadCondition.DEFAULT_REACH, bare.reach());
    }

    @Test
    void anEntityItCannotReadNeverHolds() throws IOException {
        Condition drop = condition("{ \"Id\": \"ZigDropAhead\", \"Min\": 5 }");
        assertFalse(drop.eval0(null, REF, Instant.EPOCH));
    }

    @Nonnull
    private static Condition condition(@Nonnull String json) throws IOException {
        return Condition.CODEC.decodeJson(RawJsonReader.fromJsonString(json), new ExtraInfo());
    }
}
