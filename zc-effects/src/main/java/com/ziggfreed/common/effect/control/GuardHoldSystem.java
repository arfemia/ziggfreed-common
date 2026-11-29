package com.ziggfreed.common.effect.control;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.server.core.entity.damage.DamageDataComponent;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;

/**
 * The guard hold: every tick, an entity holding a guard up while it wears an effect of the
 * {@value GuardControl#HELD_FAMILY} family has that guard brought down ({@link GuardControl#breakGuard}), a creature's
 * and a player's alike (a player's own game also greys out the press, through the effect's {@code AbilityEffects}).
 * So a foe kept from guarding never blocks a hit for longer than the tick its guard went up. Whether the effect lands
 * at all is the one landing's ({@link ControlLanding}: the GuardHeld family's kind, Interrupt, to the foe's rules); a
 * foe whose rules come to shrug that kind sheds the effect ({@link StunImmunitySystem}). An entity holding no guard
 * costs one field read.
 */
public final class GuardHoldSystem extends EntityTickingSystem<EntityStore> {

    @Nonnull
    private final Query<EntityStore> query = Query.and(DamageDataComponent.getComponentType(),
            EffectControllerComponent.getComponentType());

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return query;
    }

    @Override
    public boolean isParallel(int archetypeChunkSize, int taskCount) {
        return false;
    }

    @Override
    public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        try {
            DamageDataComponent data = chunk.getComponent(index, DamageDataComponent.getComponentType());
            if (data == null || data.getCurrentWielding() == null) {
                return;
            }
            EffectControllerComponent effects = chunk.getComponent(index, EffectControllerComponent.getComponentType());
            if (effects != null && GuardControl.wearsHeld(effects.getActiveEffectIndexes())) {
                GuardControl.breakGuard(commandBuffer, chunk.getReferenceTo(index));
            }
        } catch (Throwable t) {
            SafeLog.fine("[control] could not hold a guard down: " + t.getMessage());
        }
    }
}
