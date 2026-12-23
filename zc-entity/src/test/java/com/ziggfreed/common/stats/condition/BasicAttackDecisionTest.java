package com.ziggfreed.common.stats.condition;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.protocol.InteractionType;

/**
 * {@link HitReads#basicAttack}'s decision, the one answer to "is this the weapon's own attack" that a state waiting for
 * the next swing is spent by: decided by the kind of hit alone, so no ability is ever named.
 */
class BasicAttackDecisionTest {

    @Test
    void aHitFromAnAttackKeyOfTheWeapon_isABasicAttack() {
        assertTrue(HitReads.basicAttack(false, InteractionType.Primary, null, false, false));
        assertTrue(HitReads.basicAttack(false, InteractionType.Secondary, null, false, false));
    }

    @Test
    void aShotIsOneOnlyWhenTheWeaponsAttackKeyLaunchedIt() {
        assertTrue(HitReads.basicAttack(false, InteractionType.ProjectileHit, InteractionType.Primary, true, false));
        assertFalse(HitReads.basicAttack(false, InteractionType.ProjectileHit, InteractionType.Primary, false, false),
                "launched, but not by a weapon");
        assertFalse(HitReads.basicAttack(false, InteractionType.ProjectileHit, InteractionType.Ability1, true, false),
                "a weapon's signature shot");
        assertFalse(HitReads.basicAttack(false, InteractionType.ProjectileHit, null, false, false),
                "an ability's own projectile carries no launch note");
    }

    @Test
    void aShotOfTheOlderLaunch_isOne() {
        assertTrue(HitReads.basicAttack(false, null, null, false, true), "a thrown spear, a staff's orb");
    }

    @Test
    void aHitAModMarkedAsTheWeaponsOwnAttack_isOne() {
        assertTrue(HitReads.basicAttack(true, null, null, false, false),
                "a talent's version of the weapon's attack, dealt with no chain behind it");
    }

    @Test
    void anOrdinaryAbilityCast_isNone() {
        assertFalse(HitReads.basicAttack(false, null, null, false, false),
                "the same hit dealt by an ability, which marks nothing");
        assertFalse(HitReads.basicAttack(false, InteractionType.Dodge, null, false, false), "an ability's body");
    }

    @Test
    void anyOtherHit_isNone() {
        assertFalse(HitReads.basicAttack(false, InteractionType.Ability1, null, false, false), "a signature move");
        assertFalse(HitReads.basicAttack(false, InteractionType.EntityStatEffect, null, false, false), "a proc's hit");
    }
}
