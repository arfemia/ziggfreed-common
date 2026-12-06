package com.ziggfreed.common.proc;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;

import org.junit.jupiter.api.Test;

/**
 * Claim by care ({@link CareClaims#claims}): a feeding, a harvest or a breeding claims a tamed animal that carries no
 * tamer record and that nobody else keeps, only where the player may build; a pet or a taming never claims; and the build
 * check, which fires the claim probe, is asked only once everything else holds.
 */
class CareClaimsTest {

    private static final BooleanSupplier MAY = () -> true;
    private static final BooleanSupplier MAY_NOT = () -> false;

    /** One row: the care, then tamed, recorded, kept, may build, and whether it claims. */
    private record Row(AnimalCare care, boolean tamed, boolean recorded, boolean kept, boolean mayBuild,
            boolean claims, String why) {
    }

    @Test
    void onlyACareOfATamedUnownedAnimalWhereThePlayerMayBuildClaimsIt() {
        Row[] rows = {
            new Row(AnimalCare.FEED, true, false, false, true, true, "a feeding of an older tamed animal"),
            new Row(AnimalCare.HARVEST, true, false, false, true, true, "a shearing or a milking"),
            new Row(AnimalCare.BREED, true, false, false, true, true, "a breeding a mod tells"),
            new Row(AnimalCare.PET, true, false, false, true, false, "a pet never claims"),
            new Row(AnimalCare.TAME, true, false, false, true, false, "a taming writes its own record"),
            new Row(AnimalCare.FEED, false, false, false, true, false, "a wild animal"),
            new Row(AnimalCare.FEED, true, true, false, true, false, "an animal with a tamer on record"),
            new Row(AnimalCare.HARVEST, true, true, false, true, false, "a recorded animal, harvested"),
            new Row(AnimalCare.FEED, true, false, true, true, false, "a companion or summon someone keeps"),
            new Row(AnimalCare.FEED, true, false, false, false, false, "where the player may not build"),
            new Row(AnimalCare.HARVEST, true, false, false, false, false, "a harvest inside another's claim"),
        };
        for (Row row : rows) {
            assertEquals(row.claims(), CareClaims.claims(row.care(), row.tamed(), row.recorded(), row.kept(),
                    row.mayBuild() ? MAY : MAY_NOT), row.why());
        }
    }

    @Test
    void theBuildCheckIsAskedOnlyWhenEverythingElseHolds() {
        AtomicBoolean asked = new AtomicBoolean();
        BooleanSupplier probe = () -> {
            asked.set(true);
            return true;
        };
        CareClaims.claims(AnimalCare.PET, true, false, false, probe);
        CareClaims.claims(AnimalCare.FEED, false, false, false, probe);
        CareClaims.claims(AnimalCare.FEED, true, true, false, probe);
        CareClaims.claims(AnimalCare.FEED, true, false, true, probe);
        assertFalse(asked.get(), "no probe fired for a care that could never claim");
    }
}
