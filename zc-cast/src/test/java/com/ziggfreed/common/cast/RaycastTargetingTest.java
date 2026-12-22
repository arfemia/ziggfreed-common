package com.ziggfreed.common.cast;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * What a pick keeps of the entities its ray met. With walls off the reach is the full distance, so the
 * pick is the one it always was; with walls on the reach is where the wall stands and nothing past it is
 * hit. Finding the entities needs a live store, so only the reduction is driven here.
 */
class RaycastTargetingTest {

    private static final double FULL = 20.0;

    private final RaycastTargeting.Hit near = met(1, 3.0);
    private final RaycastTargeting.Hit middle = met(2, 8.0);
    private final RaycastTargeting.Hit far = met(3, 20.0);
    private final RaycastTargeting.Hit beyond = met(4, 20.5);

    @Test
    void withWallsOffEveryEntityWithinTheDistanceIsHitNearestFirst() {
        assertEquals(List.of(near, middle, far),
                RaycastTargeting.reduce(List.of(far, beyond, near, middle), FULL, Integer.MAX_VALUE));
        assertEquals(List.of(near, middle),
                RaycastTargeting.reduce(List.of(far, beyond, near, middle), FULL, 2), "the cap keeps the nearest");
    }

    @Test
    void withAWallInTheWayNothingPastItIsHit() {
        assertEquals(List.of(near),
                RaycastTargeting.reduce(List.of(far, beyond, near, middle), 7.9, Integer.MAX_VALUE));
        assertEquals(List.of(),
                RaycastTargeting.reduce(List.of(far, beyond, near, middle), 2.0, 1), "a foe behind it is not the closest");
    }

    @Test
    void entitiesMetAtTheSameDistanceKeepTheOrderTheyWereMet() {
        RaycastTargeting.Hit twin = met(5, 3.0);
        assertEquals(List.of(twin), RaycastTargeting.reduce(List.of(twin, near), FULL, 1));
        assertEquals(List.of(near), RaycastTargeting.reduce(List.of(near, twin), FULL, 1));
    }

    private static RaycastTargeting.Hit met(int index, double rayT) {
        return new RaycastTargeting.Hit(new Ref<>((Store<EntityStore>) null, index), rayT, 0, 0, 0);
    }
}
