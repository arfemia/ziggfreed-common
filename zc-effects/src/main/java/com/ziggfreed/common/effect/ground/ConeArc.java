package com.ziggfreed.common.effect.ground;

/** The flat cone a ground zone's blast may keep (its {@code Arc}). Pure. */
final class ConeArc {

    private ConeArc() {
    }

    /**
     * Is the point ({@code px}, {@code pz}) inside the cone of {@code arc} degrees across that opens from
     * ({@code ox}, {@code oz}) toward ({@code ax}, {@code az})? A point on the origin is in; with no way to aim (the
     * aim on the origin) every point is, and so is every point of an arc of 360 and more.
     */
    static boolean contains(double ox, double oz, double ax, double az, double px, double pz, double arc) {
        if (arc >= 360.0) {
            return true;
        }
        double aimX = ax - ox;
        double aimZ = az - oz;
        double toX = px - ox;
        double toZ = pz - oz;
        double aimLength = Math.sqrt(aimX * aimX + aimZ * aimZ);
        double toLength = Math.sqrt(toX * toX + toZ * toZ);
        if (aimLength <= 1.0e-9 || toLength <= 1.0e-9) {
            return true;
        }
        double cos = (aimX * toX + aimZ * toZ) / (aimLength * toLength);
        return cos >= Math.cos(Math.toRadians(arc / 2.0)) - 1.0e-9;
    }
}
