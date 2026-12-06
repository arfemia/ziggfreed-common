package com.ziggfreed.common.effect.control;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.effect.landing.EffectLandings;
import com.ziggfreed.common.stats.condition.BossRules;
import com.ziggfreed.common.stats.condition.ControlKind;

/**
 * The aggro ignores' reader of the one landing watch ({@link EffectLandings}): an effect carrying an ignore
 * ({@link AggroIgnores}) that lands records it in its world's {@link AggroWindows}, and its ending takes it out, so the
 * sweep and the attitude provider read the record, never a creature's effects. A calm whose creature's rules shrug a
 * talent's decoy (zc-entity's {@code BossRules}) is never recorded, and its owner sees the shrug word.
 */
final class AggroIgnoreWatch implements EffectLandings.Watcher {

    static final AggroIgnoreWatch INSTANCE = new AggroIgnoreWatch();

    private AggroIgnoreWatch() {
    }

    @Override
    public boolean listening() {
        return AggroIgnores.any();
    }

    @Override
    public boolean tracks(int effectIndex) {
        return AggroIgnores.at(effectIndex) != null;
    }

    @Override
    public void landed(@Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer,
            @Nonnull Ref<EntityStore> carrier, int effectIndex, @Nullable Ref<EntityStore> owner) {
        AggroIgnores.Ignore ignore = AggroIgnores.at(effectIndex);
        AggroWindows windows = ignore == null ? null : AggroWindows.of(store);
        if (windows == null) {
            return;
        }
        if (ignore.ignoredBy()) {
            windows.wear(new AggroWindows.IgnoreEntry(carrier, effectIndex, ignore));
        }
        if (ignore.ignoresOwner() && owner != null && owner.isValid() && !AggroWindows.sameEntity(owner, carrier)
                && BossRules.lands(store, carrier, ControlKind.DECOY, true, owner)) {
            windows.calm(new AggroWindows.Calm(carrier, owner, effectIndex));
        }
    }

    @Override
    public void ended(@Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> buffer,
            @Nonnull Ref<EntityStore> carrier, int effectIndex, @Nullable Ref<EntityStore> owner) {
        AggroWindows windows = AggroWindows.of(store);
        if (windows == null) {
            return;
        }
        windows.takeOff(carrier, effectIndex);
        windows.uncalm(carrier, effectIndex);
    }
}
