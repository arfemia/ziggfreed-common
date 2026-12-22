package com.ziggfreed.common.effect.landing;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;

import javax.annotation.Nonnull;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.protocol.EffectOp;
import com.hypixel.hytale.protocol.EntityEffectUpdate;
import com.ziggfreed.common.effect.landing.EffectLandings.Put;

/**
 * What the landing watch reads in a controller's queued effect changes: the one place the engine says a timed effect
 * was put on again. A removal's or a timeless effect's entry read as a put would lengthen an effect that is going, or
 * one that never ends.
 */
class EffectPutsTest {

    private static final int BURN = 4;
    private static final int AURA = 9;

    @Nonnull
    private static EntityEffectUpdate change(@Nonnull EffectOp op, int effect, float seconds, boolean infinite) {
        return new EntityEffectUpdate(op, effect, seconds, infinite, false, null);
    }

    @Nonnull
    private static Map<Integer, Put> puts(@Nonnull EntityEffectUpdate... changes) {
        return EffectLandings.puts(changes);
    }

    @Test
    void theLastPutHolds_andTheMostAnEarlierOneLeftIsKept() {
        assertEquals(Map.of(BURN, new Put(3f, 6f, false)), puts(change(EffectOp.Add, BURN, 6f, false),
                change(EffectOp.Add, BURN, 2f, false), change(EffectOp.Add, BURN, 3f, false)));
    }

    @Test
    void takenOffThenPutOn_isAfresh_andTakenOffLastIsNoPut() {
        assertEquals(Map.of(BURN, new Put(3f, 0f, true)), puts(change(EffectOp.Add, BURN, 6f, false),
                change(EffectOp.Remove, BURN, 0f, false), change(EffectOp.Add, BURN, 3f, false)));
        assertEquals(Map.of(), puts(change(EffectOp.Add, BURN, 6f, false), change(EffectOp.Remove, BURN, 0f, false)));
    }

    @Test
    void aTimelessEffect_isNoPut() {
        assertEquals(Map.of(), puts());
        assertEquals(Map.of(BURN, new Put(3f, 0f, false)), puts(change(EffectOp.Add, AURA, 1f, true),
                change(EffectOp.Add, BURN, 3f, false)));
        assertEquals(Map.of(), puts(change(EffectOp.Add, BURN, 3f, false), change(EffectOp.Add, BURN, 3f, true)));
    }
}
