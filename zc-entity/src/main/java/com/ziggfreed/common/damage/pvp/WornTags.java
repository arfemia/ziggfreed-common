package com.ziggfreed.common.damage.pvp;

import java.util.Locale;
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
 * The one read of a native effect tag this package's flags ride (R751: a mod opts its effect in with one line in its
 * own file): does an entity wear an effect whose own file carries a tag ({@link Disarm}'s {@code ZigDisarm},
 * {@link PvpLetThrough}'s {@code ZigOwnHits}), optionally naming a value? World thread; never throws.
 */
final class WornTags {

    private WornTags() {
    }

    /**
     * Does an effect's raw tag map carry {@code tag} (any casing) ({@code value} null), or carry it naming
     * {@code value} (any casing)? Pure.
     */
    static boolean carries(@Nullable Map<String, String[]> rawTags, @Nonnull String tag, @Nullable String value) {
        if (rawTags == null || rawTags.isEmpty()) {
            return false;
        }
        for (Map.Entry<String, String[]> entry : rawTags.entrySet()) {
            if (entry.getKey() == null || !entry.getKey().equalsIgnoreCase(tag)) {
                continue;
            }
            if (value == null) {
                return true;
            }
            String wanted = value.trim().toLowerCase(Locale.ROOT);
            String[] values = entry.getValue();
            if (values == null) {
                continue;
            }
            for (String each : values) {
                if (each != null && each.trim().toLowerCase(Locale.ROOT).equals(wanted)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** {@link #carries} over every effect the entity wears. Never throws: one that cannot be read wears none. */
    static boolean wears(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref,
            @Nonnull String tag, @Nullable String value) {
        try {
            if (!ref.isValid()) {
                return false;
            }
            EffectControllerComponent ctrl = accessor.getComponent(ref, EffectControllerComponent.getComponentType());
            if (ctrl == null || ctrl.getActiveEffects().isEmpty()) {
                return false;
            }
            for (ActiveEntityEffect active : ctrl.getActiveEffects().values()) {
                EntityEffect effect = EntityEffect.getAssetMap().getAsset(active.getEntityEffectIndex());
                AssetExtraInfo.Data data = effect == null ? null : EntityEffect.CODEC.getData(effect);
                if (carries(data == null ? null : data.getRawTags(), tag, value)) {
                    return true;
                }
            }
        } catch (Throwable ignored) {
            // An entity whose effects cannot be read wears no tag.
        }
        return false;
    }
}
