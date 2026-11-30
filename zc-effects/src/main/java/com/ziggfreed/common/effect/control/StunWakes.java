package com.ziggfreed.common.effect.control;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.effect.landing.EffectLandings;
import com.ziggfreed.common.stats.condition.EffectFamilies;

/**
 * The stuns' reader of the one landing watch ({@link EffectLandings}): a stun or stagger {@link StunControl} held a
 * creature's attacks for that comes off before its time (its effect's own condition failed, a cleanse took it) lets the
 * creature attack again after the usual short wake, so the attack pause never outlasts the stun it belongs to.
 */
final class StunWakes implements EffectLandings.Watcher {

    static final StunWakes INSTANCE = new StunWakes();

    private StunWakes() {
    }

    @Override
    public boolean listening() {
        return StunControl.holdingAny();
    }

    @Override
    public boolean tracks(int effectIndex) {
        return EffectFamilies.contains(StunControl.STUNNED_FAMILY, effectIndex);
    }

    @Override
    public void ended(@Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer,
            @Nonnull Ref<EntityStore> carrier, int effectIndex, @Nullable Ref<EntityStore> owner) {
        StunControl.stunEnded(buffer, carrier);
    }
}
