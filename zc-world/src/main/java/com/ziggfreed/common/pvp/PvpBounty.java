package com.ziggfreed.common.pvp;

/**
 * The bounty rules, pure: a player whose streak of credited kills (since they last died) reaches the world's
 * {@code Bounty.At} carries a bounty, and whoever ends it is paid part of the fallen player's health for each kill in
 * the streak (its {@code PerKill} percent, at most {@code MaxStreak} kills), raised by the hunter's own
 * {@code PvpBountyBonus}. A player's own {@code PvpBountyEarly} brings their bounty up that many kills sooner. Only credited kills grow a streak, so trading kills with a friend (which the repeat guard
 * counts at nothing) never raises one, and every death ends it.
 */
public final class PvpBounty {

    private PvpBounty() {
    }

    /** Does a streak of {@code streak} carry a bounty under {@code rules}? */
    public static boolean stands(int streak, PvpRules.Bounty rules) {
        return stands(streak, rules, 0.0);
    }

    /** Does a streak of {@code streak} carry a bounty under {@code rules} for a player whose bounty comes {@code early} kills sooner? */
    public static boolean stands(int streak, PvpRules.Bounty rules, double early) {
        return rules.enabled() && streak >= at(rules, early);
    }

    /** Did the kill that took a streak to {@code streak} put a bounty up? */
    public static boolean raised(int streak, PvpRules.Bounty rules) {
        return raised(streak, rules, 0.0);
    }

    /** Did the kill that took a streak to {@code streak} put a bounty up for a player whose bounty comes {@code early} kills sooner? */
    public static boolean raised(int streak, PvpRules.Bounty rules, double early) {
        return rules.enabled() && streak == at(rules, early);
    }

    /** Did the kill that took a streak to {@code streak} grow a bounty that already stood? */
    public static boolean grew(int streak, PvpRules.Bounty rules) {
        return grew(streak, rules, 0.0);
    }

    /** Did the kill that took a streak to {@code streak} grow a bounty that already stood for a player whose bounty comes {@code early} kills sooner? */
    public static boolean grew(int streak, PvpRules.Bounty rules, double early) {
        return rules.enabled() && streak > at(rules, early);
    }

    /**
     * The streak at which a bounty goes up for a player whose own {@code PvpBountyEarly} reads {@code early} whole
     * kills: the world's {@code At} less those kills, never below the second kill (or {@code At} itself where the
     * world's own count is already lower). A reading that is not a number or is below nothing changes nothing.
     */
    public static int at(PvpRules.Bounty rules, double early) {
        int world = rules.at();
        if (!Double.isFinite(early) || early < 1.0) {
            return world;
        }
        int sooner = (int) Math.floor(Math.min(early, 1000.0));
        return Math.max(Math.min(world, 2), world - sooner);
    }

    /**
     * What ending a bounty on a streak of {@code streak} is worth: {@code victimMaxHealth} times the rules'
     * {@code PerKill} percent times the streak (at most {@code MaxStreak}), times one plus the hunter's
     * {@code bonusPoints} percent (never below nothing); 0 for a streak that carries no bounty or a health that is not
     * a number.
     */
    public static double worth(int streak, double victimMaxHealth, double bonusPoints, PvpRules.Bounty rules) {
        return worth(streak, victimMaxHealth, bonusPoints, rules, 0.0);
    }

    /** {@link #worth(int, double, double, PvpRules.Bounty)} for a fallen player whose own bounty comes {@code early} kills sooner. */
    public static double worth(int streak, double victimMaxHealth, double bonusPoints, PvpRules.Bounty rules,
            double early) {
        if (!stands(streak, rules, early) || !Double.isFinite(victimMaxHealth) || victimMaxHealth <= 0.0) {
            return 0.0;
        }
        double bonus = Double.isFinite(bonusPoints) ? bonusPoints : 0.0;
        double kills = Math.min(streak, rules.maxStreak());
        return victimMaxHealth * rules.perKill() / 100.0 * kills * Math.max(0.0, 1.0 + bonus / 100.0);
    }

    /** Did a player leave {@code nowMs} too soon after another player's hit at {@code struckAtMs}? */
    public static boolean fled(long struckAtMs, long nowMs, PvpRules.Bounty rules) {
        long window = rules.logoutMillis();
        return window > 0L && struckAtMs > 0L && nowMs >= struckAtMs && nowMs - struckAtMs <= window;
    }
}
