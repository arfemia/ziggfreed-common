package com.ziggfreed.common.loot.reward;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import com.ziggfreed.common.factor.FactorCondition;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorRegistry;
import com.ziggfreed.common.progress.gate.GateRuntime;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.subject.Subject;

/**
 * A listing shows only what Collect will pay: the row a pack's trainer task holds to its trainer's takeover (a point
 * gated on {@code ziggfreedcommon:trainer_taken_over}, the shape a pack's task row writes) is left out of the list while
 * the gate refuses the viewer, as the payout pays it nothing, and listed again the moment it would pay; an ungated row
 * is listed either way.
 */
class PayableRowsTest {

    private static final String TAKEN = "ziggfreedcommon:trainer_taken_over";

    private static final RewardSpec POINTS = RewardSpec.of("Trainer_Point", Map.of("Amount", "1"))
            .withRequires(GateSpec.of(new FactorCondition[] {
                    FactorCondition.of(TAKEN, "Hall_Trainer/Woodwork", 1.0, null)},
                    null, null, null, null, null, null));
    private static final RewardSpec XP = RewardSpec.of("Item", Map.of("Item", "Ingredient_Stick", "Count", "3"));

    private final Subject viewer = Subject.of(UUID.randomUUID(), "viewer");

    @AfterEach
    void reset() {
        GateRuntime.resetForTests();
    }

    /** The server's one evaluator, reading the takeover as {@code taken}. */
    private static void takenOver(boolean taken) {
        FactorRegistry vocabulary = new FactorRegistry("listing-test");
        vocabulary.register(TAKEN, ctx -> taken ? 1.0 : 0.0);
        GateRuntime.resetForTests();
        GateRuntime.install(() -> vocabulary, subject -> FactorContext.builder().build(), null, null);
    }

    @Test
    void aRowItsGateRefusesIsNotListedAndPaysNothing() {
        takenOver(false);

        List<RewardSpec> listed = RewardGrants.payableTo(List.of(XP, POINTS), viewer);

        assertEquals(List.of(XP), listed, "the gated point is not listed while the trainer has not taken over");
        RewardKindRegistry kinds = new RewardKindRegistry();
        kinds.register("Item", (spec, subject) -> { });
        kinds.register("Trainer_Point", (spec, subject) -> { });
        RewardGrants.GrantOutcome paid = RewardGrants.grantAll(List.of(XP, POINTS), viewer, "task:test", kinds,
                null, line -> { });
        assertEquals(1, paid.granted(), "and Collect pays exactly what was listed");
        assertEquals(0, paid.failed());
    }

    @Test
    void aRowThatWouldPayIsListedAsBefore() {
        takenOver(true);

        assertEquals(List.of(XP, POINTS), RewardGrants.payableTo(List.of(XP, POINTS), viewer));
    }

    @Test
    void aListWithNoGatedRowIsTheListItself() {
        List<RewardSpec> rows = List.of(XP);

        assertSame(rows, RewardGrants.payableTo(rows, viewer), "nothing asked, nothing copied");
    }
}
