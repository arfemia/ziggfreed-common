package com.ziggfreed.common.damage.pvp;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.ziggfreed.common.entity.Allies;

/**
 * Who a creature acting for a player may hurt, and who may hurt it ({@link FriendlyCreatureHits#decide}): such a
 * creature never hurts its owner, his allies or their creatures and hurts another player only where its owner could; a
 * summoned creature (a claim) is shielded from the players who could not hurt its summoner; a tamed animal takes the
 * hits of its owner and his party (they butcher their own herd) and of an enemy while PvP is on, never a stranger's while
 * it is off. A creature nobody owns is never this step's business.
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
    void aTamedAnimalTakesItsOwnersAndHisPartysHitsPvpOffOrOn() {
        for (boolean pvp : new boolean[]{false, true}) {
            assertFalse(FriendlyCreatureHits.decide(OWNER, null, null, OWNER, false, pvp), "its owner butchers it");
            assertFalse(FriendlyCreatureHits.decide(PARTY_MATE, null, null, OWNER, false, pvp), "his party mate");
        }
    }

    @Test
    void aStrangerCannotHurtATamedAnimalWhilePvpIsOff() {
        assertTrue(FriendlyCreatureHits.decide(STRANGER, null, null, OWNER, false, false), "a stranger, PvP off");
        assertFalse(FriendlyCreatureHits.decide(STRANGER, null, null, OWNER, false, true), "an enemy, PvP on");
    }

    @Test
    void anotherPlayersCreatureHurtsATamedAnimalOnlyWhereItsOwnerMay() {
        assertTrue(FriendlyCreatureHits.decide(null, STRANGER, null, OWNER, false, false), "a stranger's, PvP off");
        assertFalse(FriendlyCreatureHits.decide(null, STRANGER, null, OWNER, false, true), "an enemy's, PvP on");
        assertTrue(FriendlyCreatureHits.decide(null, PARTY_MATE, null, OWNER, false, true), "a party mate's, PvP on");
        assertTrue(FriendlyCreatureHits.decide(null, OWNER, null, OWNER, false, true), "his own other creature");
    }

    @Test
    void aSummonIsShieldedOnlyFromWhoCouldNotHurtItsSummoner() {
        assertTrue(FriendlyCreatureHits.decide(OWNER, null, null, OWNER, true, false), "its own summoner");
        assertTrue(FriendlyCreatureHits.decide(OWNER, null, null, OWNER, true, true), "its own summoner, PvP on");
        assertTrue(FriendlyCreatureHits.decide(STRANGER, null, null, OWNER, true, false), "anyone with PvP off");
        assertTrue(FriendlyCreatureHits.decide(PARTY_MATE, null, null, OWNER, true, true), "a party mate");
        assertFalse(FriendlyCreatureHits.decide(STRANGER, null, null, OWNER, true, true), "an enemy, PvP on");
    }

    @Test
    void anOwnedCreatureHurtsOnlyWhomItsOwnerMay() {
        assertTrue(FriendlyCreatureHits.decide(null, OWNER, OWNER, null, false, true), "its owner");
        assertTrue(FriendlyCreatureHits.decide(null, OWNER, PARTY_MATE, null, false, true), "his ally");
        assertTrue(FriendlyCreatureHits.decide(null, OWNER, STRANGER, null, false, false), "a stranger, PvP off");
        assertFalse(FriendlyCreatureHits.decide(null, OWNER, STRANGER, null, false, true), "a stranger, PvP on");
        assertTrue(FriendlyCreatureHits.decide(null, OWNER, null, PARTY_MATE, false, true), "a friend's creature");
        assertTrue(FriendlyCreatureHits.decide(null, OWNER, null, PARTY_MATE, true, true), "a friend's summon");
        assertFalse(FriendlyCreatureHits.decide(null, OWNER, null, STRANGER, false, true), "a foe's creature");
        assertFalse(FriendlyCreatureHits.decide(null, OWNER, null, STRANGER, true, true), "a foe's summon");
    }

    @Test
    void aCreatureNobodyOwnsIsNeverSpared() {
        for (boolean pvp : new boolean[]{false, true}) {
            assertFalse(FriendlyCreatureHits.decide(null, null, OWNER, null, false, pvp), "a hostile on a player");
            assertFalse(FriendlyCreatureHits.decide(null, null, null, OWNER, false, pvp), "a hostile on a pet");
            assertFalse(FriendlyCreatureHits.decide(null, null, null, OWNER, true, pvp), "a hostile on a summon");
            assertFalse(FriendlyCreatureHits.decide(STRANGER, null, null, null, false, pvp), "a wild animal");
            assertFalse(FriendlyCreatureHits.decide(null, OWNER, null, null, false, pvp), "a pet on a wild animal");
        }
    }
}
