package com.ziggfreed.common.effect.control;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.builtin.npccombatactionevaluator.memory.TargetMemory;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.role.support.MarkedEntitySupport;
import com.ziggfreed.common.stats.condition.BossRules;
import com.ziggfreed.common.stats.condition.ControlKind;
import com.ziggfreed.common.stats.condition.ZigFoeFamilyCondition;
import com.ziggfreed.common.util.SafeLog;

/**
 * The aggro ignores' part of the sweep ({@link AggroSweepSystem} calls it for each creature it walks): a calmed
 * creature forgets its calmer while it still wears the calm, and a creature of a worn ignore's groups forgets its
 * wearer (one that has marked or remembered the wearer is passed over by an unseen-only ignore) and is recorded as
 * ignoring it, which the attitude provider answers from. An ignore a strike broke reaches no one. A creature whose
 * rules shrug a talent's decoy (zc-entity's {@code BossRules}, asked silently) is never fooled.
 */
final class AggroIgnoreSweep {

    /** The sweep's own wipe of one source from one creature. */
    @FunctionalInterface
    interface Forget {
        void forget(@Nonnull ArchetypeChunk<EntityStore> chunk, int index, @Nonnull Ref<EntityStore> source);
    }

    private AggroIgnoreSweep() {
    }

    static void visit(@Nonnull ArchetypeChunk<EntityStore> chunk, int index, @Nonnull Store<EntityStore> store,
            @Nonnull AggroWindows windows, @Nonnull List<AggroWindows.IgnoreEntry> ignores, long now,
            @Nullable ComponentType<EntityStore, MarkedEntitySupport> markedType,
            @Nullable ComponentType<EntityStore, TargetMemory> memoryType, @Nonnull Forget forget) {
        if (!windows.hasIgnores()) {
            return;
        }
        Ref<EntityStore> creature = chunk.getReferenceTo(index);
        try {
            AggroWindows.Calm calm = windows.calmOn(creature);
            if (calm != null) {
                if (wears(chunk, index, calm.effectIndex())) {
                    forget.forget(chunk, index, calm.owner());
                } else {
                    windows.uncalm(creature, calm.effectIndex());
                }
            }
            Boolean fooled = null;
            for (AggroWindows.IgnoreEntry entry : ignores) {
                if (entry.broken(now) || AggroWindows.sameEntity(entry.wearer(), creature)
                        || !inGroups(store, creature, entry.ignore())) {
                    continue;
                }
                if (fooled == null) {
                    fooled = BossRules.lands(store, creature, ControlKind.DECOY, true);
                }
                if (!fooled) {
                    continue;
                }
                if (entry.ignore().unseen()) {
                    if (aware(chunk, index, markedType, memoryType, entry.wearer())) {
                        continue;
                    }
                } else {
                    forget.forget(chunk, index, entry.wearer());
                }
                entry.ignoredBy(creature);
            }
        } catch (Throwable t) {
            SafeLog.fine("[control] the aggro sweep skipped one creature's ignores: " + t.getMessage());
        }
    }

    /** Is the creature in one of the ignore's groups (every creature for {@code *})? */
    private static boolean inGroups(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> creature,
            @Nonnull AggroIgnores.Ignore ignore) {
        if (ignore.every()) {
            return true;
        }
        for (String group : ignore.groups()) {
            if (ZigFoeFamilyCondition.inGroup(store, creature, group)) {
                return true;
            }
        }
        return false;
    }

    /** Does the creature still wear the effect at {@code effectIndex}? */
    private static boolean wears(@Nonnull ArchetypeChunk<EntityStore> chunk, int index, int effectIndex) {
        EffectControllerComponent ctrl = chunk.getComponent(index, EffectControllerComponent.getComponentType());
        return ctrl != null && ctrl.getActiveEffects().get(effectIndex) != null;
    }

    /** Has the creature marked {@code wearer} in a target slot, or does it remember it as a hostile? */
    private static boolean aware(@Nonnull ArchetypeChunk<EntityStore> chunk, int index,
            @Nullable ComponentType<EntityStore, MarkedEntitySupport> markedType,
            @Nullable ComponentType<EntityStore, TargetMemory> memoryType, @Nonnull Ref<EntityStore> wearer) {
        MarkedEntitySupport marked = markedType == null ? null : chunk.getComponent(index, markedType);
        if (marked != null) {
            int slots = marked.getMarkedEntitySlotCount();
            for (int slot = 0; slot < slots; slot++) {
                if (AggroWindows.sameEntity(marked.getMarkedEntityRef(slot), wearer)) {
                    return true;
                }
            }
        }
        TargetMemory memory = memoryType == null ? null : chunk.getComponent(index, memoryType);
        return memory != null && memory.getKnownHostiles().containsKey(wearer.getIndex());
    }
}
