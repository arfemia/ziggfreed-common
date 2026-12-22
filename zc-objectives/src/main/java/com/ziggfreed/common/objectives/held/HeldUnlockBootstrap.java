package com.ziggfreed.common.objectives.held;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.event.events.player.PlayerReadyEvent;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerFileBindings;
import com.ziggfreed.common.progress.gate.ZigGateEpochMovedEvent;
import com.ziggfreed.common.util.Internal;

/**
 * Registers held unlocks' runtime: a player's held recipes, flairs and titles read again at their ready settle and
 * whenever their gate epoch moves ({@link HeldUnlocks}), and the Held Unlocks screen's binding over
 * {@code held-unlocks.json}. The store and its load are the wiring root's ({@code FrameworkAssetRegistrar}).
 * Registration only.
 */
@Internal
public final class HeldUnlockBootstrap {

    private HeldUnlockBootstrap() {
    }

    /** Call from plugin {@code setup()}. */
    public static void install(@Nonnull PluginBase plugin) {
        plugin.getEventRegistry().registerGlobal(PlayerReadyEvent.class, HeldUnlocks::onPlayerReady);
        plugin.getEventRegistry().registerGlobal(ZigGateEpochMovedEvent.class, HeldUnlocks::onGateEpochMoved);
        OwnerFileBindings.register(OwnerFileBinding.keyedStore(HeldUnlockConfig.BINDING, HeldUnlockConfig::file,
                HeldUnlockConfig.getInstance(), HeldUnlockAsset.CODEC, HeldUnlockConfig::reloadOwner));
    }
}
