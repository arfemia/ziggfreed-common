package com.ziggfreed.common.progress.gate;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ziggfreed.common.factor.FactorCondition;
import com.ziggfreed.common.factor.FeatureFlags;

/**
 * The part of a block that shuts it for everyone is never stricter than the block: a server-wide condition (a declared
 * feature) is kept at the top level and in an AllOf group, an AnyOf only when every route keeps one, a Not group only
 * when all of it is server-wide; a player's own condition never is.
 */
class ServerWideGatesTest {

    private static final FactorCondition FEATURE = FactorCondition.of("yourmod:feature", "Your_Thing", 1.0, null);
    private static final FactorCondition LEVEL = FactorCondition.of("ziggfreedcommon:track_level", "Your_Track", 5.0,
            null);

    @BeforeEach
    void declare() {
        FeatureFlags.register("yourmod", "Your_Thing", "yourmod", () -> false);
    }

    @AfterEach
    void forget() {
        FeatureFlags.reset();
    }

    @Test
    void keepsOnlyWhatReadsTheSameForEveryone() {
        GateSpec mixed = GateSpec.of(new FactorCondition[] {FEATURE, LEVEL}, "your.node", null, null, null, null,
                null);
        GateSpec part = ServerWideGates.build(mixed);
        assertNotNull(part);
        assertEquals(1, part.factorsOrEmpty().length, "the feature stays, the level and the permission go");
        assertNull(part.getPermission());
        assertNull(ServerWideGates.build(GateSpec.of(new FactorCondition[] {LEVEL}, null, null, null, null, null,
                null)), "a block asking only a player's own things shuts nobody for good");
    }

    @Test
    void anAnyOfOrNotKeepsOnlyWhatShutsEveryone() {
        GateClause featureRoute = GateClause.of(new FactorCondition[] {FEATURE}, null, null, null);
        GateClause levelRoute = GateClause.of(new FactorCondition[] {LEVEL}, null, null, null);
        assertNull(ServerWideGates.build(GateSpec.of(null, null, null, null, null,
                new GateClause[] {featureRoute, levelRoute}, null)), "a route a level opens can open the group");
        assertNotNull(ServerWideGates.build(GateSpec.of(null, null, null, null, null,
                new GateClause[] {featureRoute}, null)), "a group only the server can open stays");
        GateClause mixedNot = GateClause.of(new FactorCondition[] {FEATURE, LEVEL}, null, null, null);
        assertNull(ServerWideGates.build(GateSpec.of(null, null, null, null, null, null,
                new GateClause[] {mixedNot})), "half of a Not would shut more than the whole");
        assertNotNull(ServerWideGates.build(GateSpec.of(null, null, null, null, null, null,
                new GateClause[] {featureRoute})), "a Not on the server alone stays");
    }
}
