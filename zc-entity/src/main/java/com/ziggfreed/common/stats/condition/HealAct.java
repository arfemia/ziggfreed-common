package com.ziggfreed.common.stats.condition;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.Internal;

/**
 * A heal its healer gives ({@link ActCondition#HEAL}), as zc-core's one healing applier sees it: who is healed, and
 * whether that is the healer. Built by the healing term the library installs ({@link BoundGrants#healPoints}) and
 * answered by {@link ZigOnHealCondition}.
 *
 * @param target the entity healed, or null for a heal whose target is not known (a test)
 * @param onSelf whether the healer heals itself
 */
@Internal
public record HealAct(@Nullable Ref<EntityStore> target, boolean onSelf) implements Act {

    @Nonnull
    @Override
    public String kind() {
        return ActCondition.HEAL;
    }
}
