package com.ziggfreed.common.effect.control;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageSourceType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.effect.NativeEffectUtil;
import com.ziggfreed.common.util.SafeLog;

/**
 * Ends an aggro ignore the moment its wearer strikes ({@link AggroIgnores}): in the Inspect damage group, once a hit
 * is applied (a cancelled hit, the Forgotten Temple's included, is no strike), a direct hit the wearer lands breaks every
 * ignore it wears (until the effect comes off, or for its break seconds) and takes the calm effect off every creature it
 * calmed. A damage-over-time tick is no strike; a projectile's hit is its shooter's. A world with no ignore open pays
 * one resource read a hit.
 */
public final class AggroIgnoreStrikeSystem extends DamageEventSystem {

    @Nonnull
    @Override
    public SystemGroup<EntityStore> getGroup() {
        return DamageModule.get().getInspectDamageGroup();
    }

    @Nullable
    @Override
    public Query<EntityStore> getQuery() {
        return Query.any();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull Damage damage) {
        try {
            if (damage.isCancelled() || !(damage.getAmount() > 0f)
                    || !(damage.getSource() instanceof Damage.EntitySource source)
                    || source.getSourceType() == DamageSourceType.DoT) {
                return;
            }
            AggroWindows windows = AggroWindows.of(store);
            if (windows == null || !windows.hasIgnores()) {
                return;
            }
            Ref<EntityStore> striker = source.getRef();
            if (striker == null || !striker.isValid() || AggroWindows.sameEntity(striker, chunk.getReferenceTo(index))) {
                return;
            }
            long now = System.nanoTime();
            for (AggroWindows.IgnoreEntry entry : windows.ignoresOf(striker)) {
                entry.struck(now);
            }
            for (AggroWindows.Calm calm : windows.calmsBy(striker)) {
                EntityEffect effect = EntityEffect.getAssetMap().getAsset(calm.effectIndex());
                if (effect != null && effect.getId() != null && calm.creature().isValid()) {
                    NativeEffectUtil.remove(commandBuffer, calm.creature(), effect.getId());
                }
            }
        } catch (Throwable t) {
            SafeLog.fine("[control] an aggro ignore's strike check failed: " + t.getMessage());
        }
    }
}
