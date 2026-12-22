package com.ziggfreed.common.effect.control;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.entity.InteractionChain;
import com.hypixel.hytale.server.core.entity.InteractionManager;
import com.hypixel.hytale.server.core.entity.damage.DamageDataComponent;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.stats.condition.EffectFamilies;
import com.ziggfreed.common.util.Internal;

/**
 * A guard brought down, the one way the family does it: a proc's {@code BreakGuard} and the guard hold
 * ({@link GuardHoldSystem}, every wearer of an effect of the {@value #HELD_FAMILY} family). The engine's own current
 * wielding is cleared, so the block stops at once (its stamina step pays nothing for a hit the guard no longer holds),
 * and the guard's chain is cancelled through the engine's own cancel, so its wielder may raise it again on its next
 * press. Never the engine's {@code Stamina_Broken}: that effect is infinite, and only the stamina system takes it off.
 * Asks no rule: whoever calls it asked the foe's rules first. World thread; never throws.
 */
@Internal
public final class GuardControl {

    /**
     * The effect family whose wearers cannot keep a guard up (zc-entity's {@code EffectFamilies}: the library's
     * {@code Zig_Guard_Held}, and a mod's own effect tagged {@code ZigEffectFamily} GuardHeld).
     */
    public static final String HELD_FAMILY = "GuardHeld";

    private GuardControl() {
    }

    /**
     * Bring {@code on}'s guard down if it holds one up.
     *
     * @return true when a guard was up to bring down
     */
    public static boolean breakGuard(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> on) {
        try {
            if (on == null || !on.isValid()) {
                return false;
            }
            DamageDataComponent data = accessor.getComponent(on, DamageDataComponent.getComponentType());
            if (data == null || data.getCurrentWielding() == null) {
                return false;
            }
            data.setCurrentWielding(null);
            InteractionManager manager = accessor.getComponent(on,
                    InteractionModule.get().getInteractionManagerComponent());
            if (manager == null) {
                return true;
            }
            List<InteractionChain> guards = new ArrayList<>(1);
            for (InteractionChain chain : manager.getChains().values()) {
                if (chain != null && chain.getServerState() == InteractionState.NotFinished && holdsGuard(chain)) {
                    guards.add(chain);
                }
            }
            for (InteractionChain chain : guards) {
                manager.cancelChains(chain);
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** Does {@code on} wear an effect of the {@value #HELD_FAMILY} family now? False when it cannot tell. */
    public static boolean guardHeld(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> on) {
        try {
            if (on == null || !on.isValid()) {
                return false;
            }
            EffectControllerComponent effects = accessor.getComponent(on, EffectControllerComponent.getComponentType());
            return effects != null && wearsHeld(effects.getActiveEffectIndexes());
        } catch (Throwable t) {
            return false;
        }
    }

    /** Is one of {@code active} (effect indexes) in the {@value #HELD_FAMILY} family? */
    static boolean wearsHeld(@Nullable int[] active) {
        if (active == null) {
            return false;
        }
        for (int index : active) {
            if (EffectFamilies.contains(HELD_FAMILY, index)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Is {@code chain} the one holding a guard up: an input chain whose type a guard rides (a sword's Secondary, a
     * shield's), or a Wielding chain? Ability and Primary chains are never cancelled.
     */
    private static boolean holdsGuard(@Nonnull InteractionChain chain) {
        InteractionType type = chain.getType();
        return type == InteractionType.Secondary || type == InteractionType.Wielding;
    }
}
