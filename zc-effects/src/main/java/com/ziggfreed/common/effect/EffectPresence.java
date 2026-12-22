package com.ziggfreed.common.effect;

import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.protocol.ApplicationEffects;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.ziggfreed.common.util.Internal;

/**
 * What an {@code EntityEffect} is to a player while it is worn, read off the native asset itself. It is perceived
 * ({@link #perceived}) when it is named or shown (a name, an icon, a look, an animation, a screen effect), or acts on
 * its wearer (damage over time, a change to what they take, to how they move or to what they may use). One that only
 * adds to its wearer's numbers (a stat, the damage they deal) and shows nothing is a hidden carrier: something changes
 * ({@link #changes}), but nothing says it is on. One with none of these is a hidden mark only files read (a wait per
 * foe, a note that a hit landed). A sound alone does not count: it plays once and says nothing of how long the effect
 * stays.
 *
 * <p>The library's own {@code Tags} do not count either: {@code ZigWeakSpot} (with its {@code _Next} and
 * {@code _Unaware}) shows only on a hit that lands, never that the window is open, and {@code ZigOwnHits} only lets a
 * hit through.
 *
 * <p>The fields are listed here by hand, so a native field left out of the list hides a number and never prints a false
 * one.
 */
@Internal
public final class EffectPresence {

    private EffectPresence() {
    }

    /** Can a player tell that the effect {@code effectId} is on, by its look or by what it does to its wearer? */
    public static boolean perceived(@Nullable String effectId) {
        EntityEffect effect = find(effectId);
        return effect != null && (shown(effect) || acts(effect));
    }

    /** Does wearing the effect {@code effectId} show or change anything, a hidden carrier's numbers included? */
    public static boolean changes(@Nullable String effectId) {
        EntityEffect effect = find(effectId);
        return effect != null && (shown(effect) || acts(effect) || some(effect.getStatModifiers())
                || some(effect.getOutgoingDamageValues()));
    }

    /** The effect of that id, or null for an id this server lacks. */
    @Nullable
    private static EntityEffect find(@Nullable String effectId) {
        return effectId == null || effectId.isBlank() ? null : EntityEffect.getAssetMap().getAsset(effectId.trim());
    }

    private static boolean shown(@Nonnull EntityEffect effect) {
        if (written(effect.getName()) || written(effect.getStatusEffectIcon()) || written(effect.getModelChange())
                || effect.getModelOverride() != null || some(effect.getModelAttachments())
                || some(effect.getCosmeticsToHide())) {
            return true;
        }
        if (effect.getApplicationEffects() == null) {
            return false;
        }
        // The engine's asset hands its look out only as the packet it sends.
        ApplicationEffects look = effect.getApplicationEffects().toPacket();
        return look.entityBottomTint != null || look.entityTopTint != null || written(look.entityAnimationId)
                || some(look.particles) || some(look.firstPersonParticles) || written(look.screenEffect)
                || written(look.modelVFXId);
    }

    private static boolean acts(@Nonnull EntityEffect effect) {
        if (effect.isInvulnerable() || effect.getDamageCalculator() != null || some(effect.getEntityStats())
                || some(effect.getDamageResistanceValues())) {
            return true;
        }
        if (effect.getApplicationEffects() == null) {
            return false;
        }
        ApplicationEffects worn = effect.getApplicationEffects().toPacket();
        return worn.horizontalSpeedMultiplier != 1.0f || effect.getApplicationEffects().getKnockbackMultiplier() != 1.0f
                || worn.movementEffects != null || worn.abilityEffects != null;
    }

    private static boolean written(@Nullable String value) {
        return value != null && !value.isBlank();
    }

    private static boolean some(@Nullable Object[] values) {
        return values != null && values.length > 0;
    }

    private static boolean some(@Nullable Map<?, ?> values) {
        return values != null && !values.isEmpty();
    }
}
