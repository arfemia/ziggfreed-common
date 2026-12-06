package com.ziggfreed.common.damage.pvp;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ziggfreed.common.entity.Allies;

/**
 * Who a creature acting for a player may hurt, and who may hurt it ({@link FriendlyCreatureHits#decide}): such a
 * creature never hurts its owner, his allies or their creatures and hurts another player only where its owner could;
 * only a summoned creature (a claim) is shielded from the players who could not hurt its summoner, and a tamed animal
 * never is, so its owner can still butcher it. A creature nobody owns is never this step's business.
 */
class FriendlyCreatureHitsTest {

    private static final UUID OWNER = UUID.randomUUID();
    private static final UUID PARTY_MATE = UUID.randomUUID();
    private static final UUID STRANGER = UUID.randomUUID();

    @BeforeEach
    void partyOfTwo() {
        Allies.installGroups((a, b) -> (a.equals(OWNER) && b.equals(PARTY_MATE))
                || (a.equals(PARTY_MATE) && b.equals(OWNER)) ? Boolean.TRUE : null);
    }

    @Test
    void aTamedAnimalTakesEveryPlayersHitPvpOffOrOn() {
        for (boolean pvp : new boolean[]{false, true}) {
            assertFalse(FriendlyCreatureHits.decide(OWNER, null, null, null, false, pvp), "its owner butchers it");
            assertFalse(FriendlyCreatureHits.decide(STRANGER, null, null, null, false, pvp), "another player");
        }
    }

    @Test
    void aSummonIsShieldedOnlyFromWhoCouldNotHurtItsSummoner() {
        assertTrue(FriendlyCreatureHits.decide(OWNER, null, null, OWNER, false, false), "its own summoner");
        assertTrue(FriendlyCreatureHits.decide(OWNER, null, null, OWNER, false, true), "its own summoner, PvP on");
        assertTrue(FriendlyCreatureHits.decide(STRANGER, null, null, OWNER, false, false), "anyone with PvP off");
        assertTrue(FriendlyCreatureHits.decide(PARTY_MATE, null, null, OWNER, false, true), "a party mate");
        assertFalse(FriendlyCreatureHits.decide(STRANGER, null, null, OWNER, false, true), "an enemy, PvP on");
    }

    @Test
    void anOwnedCreatureHurtsOnlyWhomItsOwnerMay() {
        assertTrue(FriendlyCreatureHits.decide(null, OWNER, OWNER, null, false, true), "its owner");
        assertTrue(FriendlyCreatureHits.decide(null, OWNER, PARTY_MATE, null, false, true), "his ally");
        assertTrue(FriendlyCreatureHits.decide(null, OWNER, STRANGER, null, false, false), "a stranger, PvP off");
        assertFalse(FriendlyCreatureHits.decide(null, OWNER, STRANGER, null, false, true), "a stranger, PvP on");
        assertTrue(FriendlyCreatureHits.decide(null, OWNER, null, null, true, true), "a friend's creature");
        assertFalse(FriendlyCreatureHits.decide(null, OWNER, null, null, false, true), "a foe's creature");
    }

    @Test
    void aCreatureNobodyOwnsIsNeverSpared() {
        for (boolean pvp : new boolean[]{false, true}) {
            assertFalse(FriendlyCreatureHits.decide(null, null, OWNER, null, false, pvp), "a hostile on a player");
            assertFalse(FriendlyCreatureHits.decide(null, null, null, null, false, pvp), "a hostile on a pet");
        }
    }
}
