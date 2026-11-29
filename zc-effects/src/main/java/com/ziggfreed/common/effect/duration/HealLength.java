package com.ziggfreed.common.effect.duration;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * How much longer the heals over time someone gives last (R757): the stat {@value #STAT} (zc-entity's file, whole
 * seconds), held at the cap its file's {@code ZigCeiling} tag names. It reaches a heal over time two ways, the healer
 * always the one whose stat counts: every effect of the {@code Healing} family (zc-entity's
 * {@code EffectFamilies/Healing.json}, a mod's own heal effect joining through its {@code ZigEffectFamily} tag) takes
 * it as it lands through that family's {@code Duration} rule, the effect's owner being its healer; and a consumer's
 * own heal over time on a clock of its own asks {@link #addedSeconds} for its healer as it starts and runs that much
 * longer. Nothing to wire.
 */
public final class HealLength {

    /** The stat: seconds added to every heal over time its holder gives. */
    public static final String STAT = "EffectDuration_Heal";

    private HealLength() {
    }

    /**
     * The seconds {@code healer}'s heals over time last longer, held at the stat's cap; 0 for no healer, one with no
     * stats, or none of the stat. World thread; never throws.
     */
    public static double addedSeconds(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> healer) {
        return EffectDurations.addedSeconds(accessor, healer, STAT);
    }
}
