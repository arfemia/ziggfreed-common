package com.ziggfreed.common.entity;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The fights a module keeps beyond the engine's hit clock ({@link CombatState#countsAsFight}): a player one holds is
 * in combat (a duel's lull between hits included), a source that throws counts as no fight, and unregistering takes
 * the fight out.
 */
class CombatStateFightsTest {

    private static final String OWNER = "test:fights";

    @AfterEach
    void forget() {
        CombatState.countsAsFight(OWNER, null);
        CombatState.countsAsFight(OWNER + "_broken", null);
    }

    @Test
    void aPlayerAKeptFightHoldsIsInCombat_andNoOneElse() {
        UUID fighter = UUID.randomUUID();
        UUID bystander = UUID.randomUUID();
        CombatState.countsAsFight(OWNER, fighter::equals);
        assertTrue(CombatState.inKeptFight(fighter));
        assertFalse(CombatState.inKeptFight(bystander));
    }

    @Test
    void aThrowingSourceIsNoFight_andUnregisteringTakesItOut() {
        UUID fighter = UUID.randomUUID();
        CombatState.countsAsFight(OWNER + "_broken", id -> {
            throw new IllegalStateException("broken source");
        });
        assertFalse(CombatState.inKeptFight(fighter), "a source that throws never counts the player in a fight");
        CombatState.countsAsFight(OWNER, id -> true);
        assertTrue(CombatState.inKeptFight(fighter), "a working source still answers beside a broken one");
        CombatState.countsAsFight(OWNER, null);
        assertFalse(CombatState.inKeptFight(fighter));
    }
}
