package com.ziggfreed.common.entity;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.asset.builder.BuilderSupport;
import com.hypixel.hytale.server.npc.corecomponents.ActionBase;
import com.hypixel.hytale.server.npc.instructions.ExecutionSupport;
import com.hypixel.hytale.server.npc.sensorinfo.IPositionProvider;
import com.hypixel.hytale.server.npc.sensorinfo.InfoProvider;
import com.ziggfreed.common.damage.pvp.FriendlyCreatureHits;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.util.SafeLog;

/**
 * A creature role's action ({@code ZigApplyEffectForOwner}): puts an entity effect on the target its sensor gives, in
 * the name of the player the creature acts for (zc-core's {@link CreatureOwners}, the one owner read), the effect's own
 * {@code Duration} and {@code OverlapBehavior} as the game's {@code ApplyEntityEffect} uses them. The effect's owner is
 * that player, so his own effect procs (an {@code EffectLanded} proc with {@code OnFoe}) and owner-only windows answer
 * it. It lands only where the player himself may hit the target ({@link FriendlyCreatureHits#mayHit}), never on a
 * target that already wears it (so each landing is a new one), never in a world that keeps its creatures from harm
 * ({@link CombatState#keepsCreaturesSafe}), and never for a creature nobody owns or whose owner is not in its world. It
 * always answers finished.
 */
public class ActionZigApplyEffectForOwner extends ActionBase {

    private final int effectIndex;

    public ActionZigApplyEffectForOwner(@Nonnull BuilderActionZigApplyEffectForOwner builder,
            @Nonnull BuilderSupport support) {
        super(builder);
        this.effectIndex = builder.getEntityEffect(support);
    }

    @Override
    public boolean canExecute(@Nonnull Ref<EntityStore> ref, @Nonnull ExecutionSupport executionSupport,
            @Nullable InfoProvider sensorInfo, double dt, @Nonnull Store<EntityStore> store) {
        return super.canExecute(ref, executionSupport, sensorInfo, dt, store) && sensorInfo != null
                && sensorInfo.hasPosition();
    }

    @Override
    public boolean execute(@Nonnull Ref<EntityStore> ref, @Nonnull ExecutionSupport executionSupport,
            @Nullable InfoProvider sensorInfo, double dt, @Nonnull Store<EntityStore> store) {
        super.execute(ref, executionSupport, sensorInfo, dt, store);
        try {
            IPositionProvider position = sensorInfo == null ? null : sensorInfo.getPositionProvider();
            putOn(store, ref, position == null ? null : position.getTarget(), effectIndex);
        } catch (Throwable t) {
            SafeLog.fine("[creatures] " + BuilderActionZigApplyEffectForOwner.TYPE + " failed: " + t.getMessage());
        }
        return true;
    }

    /**
     * Put the effect at {@code index} on {@code target} in the name of the player {@code creature} acts for. True when
     * it went on. World thread; never throws.
     */
    static boolean putOn(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> creature,
            @Nullable Ref<EntityStore> target, int index) {
        try {
            if (target == null || !target.isValid() || Nearby.same(creature, target)
                    || CombatState.keepsCreaturesSafe(store)) {
                return false;
            }
            EntityEffect effect = EntityEffect.getAssetMap().getAsset(index);
            Ref<EntityStore> owner = effect == null ? null : CreatureOwners.ownerIn(store, creature);
            if (owner == null || !FriendlyCreatureHits.mayHit(store, owner, target)) {
                return false;
            }
            EffectControllerComponent effects = store.getComponent(target,
                    EffectControllerComponent.getComponentType());
            if (effects == null || effects.hasEffect(index)) {
                return false;
            }
            return effects.addEffect(target, effect, store, owner);
        } catch (Throwable t) {
            return false;
        }
    }
}
