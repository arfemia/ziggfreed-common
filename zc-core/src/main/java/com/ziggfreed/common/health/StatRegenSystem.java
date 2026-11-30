package com.ziggfreed.common.health;

import java.time.Instant;
import java.util.Set;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.server.core.entity.damage.DamageDataComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.asset.DefaultEntityStatTypes;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.hypixel.hytale.server.core.modules.time.TimeResource;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * Pays the {@link StatRegen} stats every tick, for every living player: {@code Regen_Health} unless a hit landed on
 * them inside {@link StatRegen#HEALTH_PAUSE}, {@code Regen_Mana} always, each as a percent of the stat's maximum a
 * second, scaled by the tick. A player with neither stat above zero costs two stat reads and nothing else; a full
 * stat is left alone. A stat an effect pauses ({@link RegenPauses}) is paid nothing and its native refill is taken
 * back each tick. Registered once, by {@link RegenBootstrap} (the system registry is class-keyed).
 */
public final class StatRegenSystem extends EntityTickingSystem<EntityStore> {

    /** The engine stat ids a pause names for the library's two regenerated stats, lower-cased. */
    private static final String HEALTH_ID = "health";
    private static final String MANA_ID = "mana";

    @Nonnull
    private final Query<EntityStore> query = Query.and(PlayerRef.getComponentType(),
            EntityStatMap.getComponentType(), Query.not(DeathComponent.getComponentType()));

    @Nonnull
    @Override
    public Query<EntityStore> getQuery() {
        return query;
    }

    @Override
    public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        EntityStatMap stats = chunk.getComponent(index, EntityStatMap.getComponentType());
        if (stats == null) {
            return;
        }
        Ref<EntityStore> ref = chunk.getReferenceTo(index);
        Set<String> paused = RegenPauses.pausedStats(store, ref);
        if (!paused.isEmpty()) {
            holdPaused(store, commandBuffer, ref, stats, paused, dt);
        }
        double health = paused.contains(HEALTH_ID) ? 0.0 : StatRegen.healthPoints(stats);
        double mana = paused.contains(MANA_ID) ? 0.0 : StatRegen.manaPoints(stats);
        if (!(health > 0.0) && !(mana > 0.0)) {
            return;
        }
        try {
            if (health > 0.0 && !tookDamageRecently(store, ref, commandBuffer)) {
                regain(stats, DefaultEntityStatTypes.getHealth(), health, dt, true);
            }
            if (mana > 0.0) {
                regain(stats, DefaultEntityStatTypes.getMana(), mana, dt, false);
            }
        } catch (Throwable t) {
            // A stat index not ready yet (a player still loading): nothing to regain this tick.
        }
    }

    /**
     * For each paused stat below its maximum, take back what the game's own regeneration rules give this tick
     * ({@link RegenPauses#nativeRefill}), so the stat holds where it stood.
     */
    private static void holdPaused(@Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> ref, @Nonnull EntityStatMap stats, @Nonnull Set<String> paused, float dt) {
        try {
            TimeResource time = commandBuffer.getResource(TimeResource.getResourceType());
            if (time == null) {
                return;
            }
            Instant now = time.getNow();
            for (String id : paused) {
                int statIndex = EntityStatType.getAssetMap().getIndex(id);
                EntityStatValue value = statIndex < 0 ? null : stats.get(statIndex);
                if (value == null || value.get() >= value.getMax()) {
                    continue;
                }
                float back = RegenPauses.nativeRefill(store, ref, now, value, dt);
                if (back > 0f) {
                    stats.addStatValue(statIndex, -back);
                }
            }
        } catch (Throwable t) {
            // A stat not ready yet: nothing to hold this tick.
        }
    }

    /** Add one tick's regeneration to the stat at {@code statIndex}, up to its maximum. */
    private static void regain(@Nonnull EntityStatMap stats, int statIndex, double percentPerSecond, float dt,
            boolean livingOnly) {
        EntityStatValue value = stats.get(statIndex);
        if (value == null) {
            return;
        }
        float current = value.get();
        float max = value.getMax();
        if ((livingOnly && current <= 0f) || current >= max) {
            return;
        }
        float amount = StatRegen.amountFor(max, percentPerSecond, dt);
        if (amount > 0f) {
            stats.addStatValue(statIndex, amount);
        }
    }

    /**
     * Whether the player was hit inside {@link StatRegen#HEALTH_PAUSE}, off the engine's own
     * {@code DamageDataComponent.getLastDamageTime()} (the field the engine's {@code NoDamageTaken} condition reads
     * for NPC regeneration, stamped on every hit), so anything that damages a player counts. Unreadable state answers
     * false, which leaves regeneration on rather than switching it off on a guess.
     */
    private static boolean tookDamageRecently(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        try {
            DamageDataComponent damage = store.getComponent(ref, DamageDataComponent.getComponentType());
            if (damage == null) {
                return false;
            }
            Instant last = damage.getLastDamageTime();
            TimeResource time = commandBuffer.getResource(TimeResource.getResourceType());
            return last != null && time != null && time.getNow().isBefore(last.plus(StatRegen.HEALTH_PAUSE));
        } catch (Throwable t) {
            return false;
        }
    }
}
