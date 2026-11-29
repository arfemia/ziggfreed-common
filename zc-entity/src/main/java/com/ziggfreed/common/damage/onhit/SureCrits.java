package com.ziggfreed.common.damage.onhit;

import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * A critical hit on demand: while a target wears an effect whose own native {@code Tags} carry {@value #TAG}, every
 * direct hit on it is a critical hit, with no roll and whatever the attacker's chance ({@link CritSystem}); the value
 * {@value #OWNER_ONLY} keeps it to the hits of the effect's owner (whoever put it on). Per-asset data rides the asset
 * (R751), so a mod opts its effect in with one line in its own file:
 *
 * <pre>{@code
 * "Tags": { "ZigCrit": [ "Owner" ] }
 * }</pre>
 *
 * <p>The crit is the step's own in every other way: the attacker's crit damage, the hit marked, {@link ZigCritEvent}
 * fired and the word shown, and a consumer's hit rule ({@link Crits#installHitRule}) still refuses it. A damage over
 * time tick never crits. Content takes the effect off when its moment has passed (a proc's {@code RemoveEffect}).
 */
public final class SureCrits {

    /** The effect tag that makes every direct hit on its wearer a critical hit. */
    public static final String TAG = "ZigCrit";

    /** The {@value #TAG} value that keeps it to the hits of the effect's owner. */
    public static final String OWNER_ONLY = "Owner";

    /** No tag. */
    static final int NONE = 0;

    /** Tagged for every attacker. */
    static final int ANYONE = 1;

    /** Tagged for the effect's owner alone. */
    static final int OWNER = 2;

    private SureCrits() {
    }

    /**
     * Does {@code target} wear an effect tagged {@value #TAG} that answers {@code attacker}: one for everyone, or one
     * for its owner that {@code attacker} put on? World thread; never throws: one that cannot be read wears none.
     */
    static boolean sureOn(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> target,
            @Nonnull Ref<EntityStore> attacker) {
        try {
            if (!target.isValid()) {
                return false;
            }
            EffectControllerComponent ctrl = accessor.getComponent(target, EffectControllerComponent.getComponentType());
            if (ctrl == null || ctrl.getActiveEffects().isEmpty()) {
                return false;
            }
            for (ActiveEntityEffect active : ctrl.getActiveEffects().values()) {
                EntityEffect effect = EntityEffect.getAssetMap().getAsset(active.getEntityEffectIndex());
                AssetExtraInfo.Data data = effect == null ? null : EntityEffect.CODEC.getData(effect);
                int kind = kindOf(data == null ? null : data.getRawTags());
                if (kind == ANYONE || (kind == OWNER && attacker.equals(active.getOwner()))) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
            // A target whose effects cannot be read wears no sure crit.
        }
        return false;
    }

    /**
     * What an effect's raw tag map asks: {@link #OWNER} when its {@value #TAG} tag names {@value #OWNER_ONLY} (any
     * casing), {@link #ANYONE} when it carries the tag otherwise, else {@link #NONE}. Pure.
     */
    static int kindOf(@Nullable Map<String, String[]> rawTags) {
        if (rawTags == null || rawTags.isEmpty()) {
            return NONE;
        }
        for (Map.Entry<String, String[]> entry : rawTags.entrySet()) {
            if (entry.getKey() == null || !entry.getKey().equalsIgnoreCase(TAG)) {
                continue;
            }
            String[] values = entry.getValue();
            if (values != null) {
                for (String value : values) {
                    if (value != null && value.trim().equalsIgnoreCase(OWNER_ONLY)) {
                        return OWNER;
                    }
                }
            }
            return ANYONE;
        }
        return NONE;
    }
}
