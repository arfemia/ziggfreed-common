package com.ziggfreed.common.proc;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.stats.damage.SentOnHits;

/**
 * How much of what a proc is about to deal as the holder's own hit has been through the holder's side of the damage
 * steps already, read off where the number came from, so no proc file says it: a hit the holder dealt (the moment's
 * amount), the stacks of a counter that stored a share of one ({@link Counters#sentOn}), or what is left of an effect
 * dealing one ({@link EffectLeftFactors#sentOn}), each saying too how much of it was a damage-over-time tick's. A fixed
 * amount, a hit another dealt and a fall have not, and count for the rest. The answer is what {@code SentOnHits} is
 * marked with. World thread.
 *
 * <p><b>Known limit.</b> A Crit or a Finisher fires before the hit has taken {@code DamageDealt} and a mod's own later
 * steps, so a {@code ByAmount} strike or stored share on one is dealt without them: write it on a Hit proc instead (with
 * {@code Hit.Crit} for a crit), whose amount is the finished hit.
 */
final class SentShares {

    private SentShares() {
    }

    /**
     * Of the moment's own amount: the whole when it is a hit the holder dealt (on a Kill, its blow), else none. Asked of
     * the moment as it was fired, never of one aimed at another foe of an {@code Area}.
     */
    @Nonnull
    static SentOnHits.Share ofAmount(@Nonnull ProcMoment moment) {
        Damage hit = moment.trigger() == ProcTrigger.KILL
                ? KillBlows.blow(moment.accessor(), moment.target()) : moment.dealt();
        return hit != null && hit.getSource() instanceof Damage.EntitySource source
                && Nearby.same(source.getRef(), moment.holder())
                ? SentOnHits.Share.wholeOf(hit) : SentOnHits.Share.NONE;
    }

    /** Of a formula's value: the terms that read a stored or running share of a hit, over the whole sum. */
    @Nonnull
    static SentOnHits.Share ofFormula(@Nullable FactorFormula formula, @Nonnull FactorContext context) {
        if (formula == null) {
            return SentOnHits.Share.NONE;
        }
        double sum = 0.0;
        SentOnHits.Share sent = SentOnHits.Share.NONE;
        for (FactorFormula.Term term : formula.termsOrEmpty()) {
            if (term == null || term.isBlank()) {
                continue;
            }
            SentOnHits.Share share = ofFactor(term.getFactor().trim(), context.withParam(term.getParam()));
            if (share.part() > 0.0) {
                double value = Procs.evaluate(
                        FactorFormula.of(null, new FactorFormula.Term[] {term}, null), context);
                sent = mixed(sum, sent, value, share);
                sum += Math.max(0.0, value);
            }
        }
        if (!(sum > 0.0)) {
            return SentOnHits.Share.NONE;
        }
        // Over the sum before its Clamp, which cuts every term alike.
        double whole = Procs.evaluate(FactorFormula.of(formula.getBase(), formula.termsOrEmpty(), null), context);
        return over(sum * sent.part(), sum * sent.overTime(), whole);
    }

    /**
     * What {@code held} (of which {@code heldShare}) and {@code add} (of which {@code addShare}) carry together; an
     * amount not above 0 adds nothing. Pure.
     */
    @Nonnull
    static SentOnHits.Share mixed(double held, @Nonnull SentOnHits.Share heldShare, double add,
            @Nonnull SentOnHits.Share addShare) {
        double h = Math.max(0.0, held);
        double a = Math.max(0.0, add);
        return over(h * heldShare.part() + a * addShare.part(),
                h * heldShare.overTime() + a * addShare.overTime(), h + a);
    }

    @Nonnull
    private static SentOnHits.Share over(double through, double overTime, double whole) {
        return through > 0.0 && whole > 0.0
                ? new SentOnHits.Share(through / whole, overTime / whole) : SentOnHits.Share.NONE;
    }

    @Nonnull
    private static SentOnHits.Share ofFactor(@Nonnull String factor, @Nonnull FactorContext context) {
        if (ProcFactors.COUNTER_STACKS.equalsIgnoreCase(factor)) {
            return Counters.sentOn(context.subject(), context.param(), context.target());
        }
        return EffectLeftFactors.DAMAGE.equalsIgnoreCase(factor)
                ? EffectLeftFactors.sentOn(context) : SentOnHits.Share.NONE;
    }
}
