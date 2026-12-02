package com.ziggfreed.common.stats;

import java.util.List;

import com.ziggfreed.common.damage.weakspot.WeakSpotSettingsAsset;
import com.ziggfreed.common.damage.weakspot.WeakSpotSettingsConfig;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.owner.OwnerLift;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.stats.condition.ConditionalStatAsset;
import com.ziggfreed.common.stats.condition.ConditionalStatConfig;
import com.ziggfreed.common.stats.condition.EffectFamilyAsset;
import com.ziggfreed.common.stats.condition.EffectFamilyConfig;
import com.ziggfreed.common.stats.gearset.GearSetOwnerForm;
import com.ziggfreed.common.util.SafeLog;

/**
 * The entity stores' owner files as ones an in-game editor may write: gear sets (tiers read as words), conditional
 * stats, effect families, the weak spot settings and the stat ceilings. Called once from the wiring root's
 * {@code setup()}. Registration only (the ceilings file is read here too, since it needs no pack to inherit from).
 */
public final class EntityOwnerBootstrap {

    private EntityOwnerBootstrap() {
    }

    public static void registerOwnerFiles() {
        try {
            OwnerFileBindings.register(GearSetOwnerForm.binding());
            OwnerFileBindings.register(OwnerLifts.keyedStore(ConditionalStatConfig.BINDING,
                    ConditionalStatConfig::file, ConditionalStatConfig.forForms(), ConditionalStatAsset.CODEC,
                    ConditionalStatConfig::reloadOwner, List.<OwnerLift>of(), List.of("PerFoe", "Hit")));
            OwnerFileBindings.register(OwnerLifts.keyedStore(EffectFamilyConfig.BINDING, EffectFamilyConfig::file,
                    EffectFamilyConfig.getInstance(), EffectFamilyAsset.CODEC, EffectFamilyConfig::reloadOwner,
                    List.<OwnerLift>of(), List.of("Duration")));
            OwnerFileBindings.register(OwnerLifts.keyedStore(WeakSpotSettingsConfig.BINDING,
                    WeakSpotSettingsConfig::file, WeakSpotSettingsConfig.getInstance(), WeakSpotSettingsAsset.CODEC,
                    WeakSpotSettingsConfig::reloadOwner, List.<OwnerLift>of(),
                    List.of("Head", "Backstab", "Windows", "CombatText", "CritText", "ShrugText")));
            OwnerFileBindings.register(StatCeilings.binding());
            StatCeilings.reload();
        } catch (Throwable t) {
            SafeLog.warn("[entity] the entity owner files could not be bound, so their screens write nothing", t);
        }
    }
}
