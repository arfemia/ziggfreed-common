package com.ziggfreed.common.stats.condition;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorContributions;

/**
 * Of which type was the hit that killed? {@value #FACTOR}, its {@code Param} a damage cause id ({@code Fire}): 1 when
 * the hit that killed the moment's target ({@link FactorContext#target()}, {@link HitReads#killingHit}) was of that
 * cause or of one inheriting from it ({@code Physical} takes a Slashing hit), any case; 0 for a hit of another type and
 * for a moment with no kill in it. Unanswerable for a blank {@code Param}. So a kill step's {@code While} and a kill
 * bonus row's {@code Requires} both ask it of the creature that just died:
 * <pre>{@code
 * "While": { "Factors": [ { "Factor": "ziggfreedcommon:moment_damage_type", "Param": "Fire", "Min": 1 } ] }
 * }</pre>
 *
 * <p>It reads the hit's own cause and nothing about the weapon or the hand. <b>A thrown bomb's blast is
 * {@code Environment} damage</b> credited to the thrower, whose hand is already empty by then, so this alone never
 * tells a bomb from any other {@code Environment} hit: what a kill was made with is another reading's job.
 *
 * <p>A reading of the moment, never of the player: its {@code Factors} file says {@code Volatility} {@code Moment}, so
 * no gate keeps an earlier kill's answer, and {@code ReadsMoment} {@code Kill}, so a step whose kind has no kill in it
 * is reported at load. Contributed process-wide at setup ({@link #contribute}).
 */
public final class MomentDamageType {

    /** The factor asking the type of the hit that killed the moment's target. */
    public static final String FACTOR = "ziggfreedcommon:moment_damage_type";

    private static final String OWNER = "ziggfreedcommon";

    private MomentDamageType() {
    }

    /** Claim the id process-wide. Once, from setup. */
    public static void contribute() {
        FactorContributions.register(FACTOR, OWNER, MomentDamageType::resolve);
    }

    /** {@value #FACTOR}'s reading; see the class javadoc. */
    @Nullable
    static Double resolve(@Nonnull FactorContext ctx) {
        String cause = ctx.param();
        if (cause == null || cause.isBlank()) {
            return null;
        }
        Store<EntityStore> store = ctx.store();
        Ref<EntityStore> slain = ctx.target();
        return reads(store == null ? null : HitReads.killingHit(store, slain), cause);
    }

    /** 1 when {@code hit} is of {@code cause} or of one inheriting from it, else 0; 0 for no hit at all. */
    static double reads(@Nullable Damage hit, @Nonnull String cause) {
        return hit != null && HitReads.causeMatches(hit.getDamageCauseIndex(), List.of(cause)) ? 1.0 : 0.0;
    }
}
