package com.ziggfreed.common.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

/**
 * The creature-owner seam's asking order, the rule that keeps a creature to one owner: sources by their order, then by
 * id, a re-registered id replacing itself in place of adding a second, an unregistered one gone; and a creature that
 * cannot be read has no owner whatever is registered.
 */
class CreatureOwnersTest {

    @AfterEach
    void reset() {
        CreatureOwners.resetForTests();
    }

    @Test
    void sourcesAreAskedByOrderThenId_andAnIdIsRegisteredOnce() {
        UUID someone = UUID.randomUUID();
        CreatureOwners.register("zeta:pets", 5, (accessor, creature) -> someone);
        CreatureOwners.register("alpha:summons", 5, (accessor, creature) -> someone);
        CreatureOwners.register("mod:companions", 0, (accessor, creature) -> someone);
        assertEquals(List.of("mod:companions", "alpha:summons", "zeta:pets"), CreatureOwners.sourceIds());
        CreatureOwners.register("ZETA:pets", -1, (accessor, creature) -> null);
        assertEquals(List.of("ZETA:pets", "mod:companions", "alpha:summons"), CreatureOwners.sourceIds(),
                "the same id, any case, replaces itself and moves to its new order");
        CreatureOwners.unregister("alpha:summons");
        assertEquals(List.of("ZETA:pets", "mod:companions"), CreatureOwners.sourceIds());
    }

    @Test
    void noCreature_noOwner() {
        CreatureOwners.register("mod:companions", 0, (accessor, creature) -> UUID.randomUUID());
        CreatureOwners.installDefault((accessor, creature) -> UUID.randomUUID());
        assertNull(CreatureOwners.ownerOf(null, null));
    }
}
