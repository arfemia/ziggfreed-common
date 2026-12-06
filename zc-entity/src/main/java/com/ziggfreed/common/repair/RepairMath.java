package com.ziggfreed.common.repair;

/** The two sums the repair kit page ({@link RepairKitPage}) makes, pure so a test needs no engine. */
public final class RepairMath {

    private RepairMath() {
    }

    /**
     * A kit's {@code penalty} after its opener's {@code keepPoints} of {@code RepairKeep}: the penalty times one less
     * the kept share, held between 0 and the penalty itself (a negative keep never raises a toll).
     */
    public static double penaltyFor(double penalty, double keepPoints) {
        double kept = Math.max(0.0, Math.min(100.0, keepPoints)) / 100.0;
        return Math.max(0.0, penalty) * (1.0 - kept);
    }

    /** Whether a roll in [0, 1) spares the kit at {@code sparePoints} whole percent points of {@code RepairSpare}. */
    public static boolean spared(double sparePoints, double roll) {
        double chance = Math.max(0.0, Math.min(100.0, sparePoints)) / 100.0;
        return chance > 0.0 && roll < chance;
    }
}
