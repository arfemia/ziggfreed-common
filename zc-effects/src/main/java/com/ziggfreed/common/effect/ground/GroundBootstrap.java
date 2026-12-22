package com.ziggfreed.common.effect.ground;

import java.util.List;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.interaction.type.InteractionTypeSpec;
import com.ziggfreed.common.interaction.type.InteractionTypes;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.util.Internal;

/**
 * Registers ground zones: the {@code ZigGround} config into the game's own deployable config registry, the
 * {@code ZigPlaceGround} interaction Type, the {@code ZigInGround} entity condition and the Ground Zones screen's
 * binding. The zone store and its load are the wiring root's ({@code FrameworkAssetRegistrar}). Registration only.
 */
@Internal
public final class GroundBootstrap {

    private GroundBootstrap() {
    }

    /**
     * Call from plugin {@code setup()}, before any asset decode: a spawner, chain or condition naming a type the
     * registry has not seen fails to load. Nothing is guarded, so a failed registration throws here, at setup (R700).
     */
    public static void install(@Nonnull PluginBase plugin) {
        ZigGroundConfig.register();
        InteractionTypes.registerAll(plugin, specs());
        Condition.CODEC.register(ZigInGroundCondition.TYPE_NAME, ZigInGroundCondition.class,
                ZigInGroundCondition.codec());
        // The Ground Zones screen (OwnerForms/Ground_Zones.json) writes ground-zones.json one zone at a time.
        OwnerFileBindings.register(OwnerFileBinding.keyedStore(GroundZoneConfig.BINDING, GroundZoneConfig::file,
                GroundZoneConfig.getInstance(), GroundZoneAsset.CODEC, GroundZoneConfig::reloadOwner));
    }

    /** The one Type as a spec. Building it never builds a codec. */
    @Nonnull
    static List<InteractionTypeSpec> specs() {
        return List.of(InteractionTypeSpec.of(ZigPlaceGroundInteraction.TYPE_NAME, ZigPlaceGroundInteraction.class,
                ZigPlaceGroundInteraction::getCODEC));
    }
}
