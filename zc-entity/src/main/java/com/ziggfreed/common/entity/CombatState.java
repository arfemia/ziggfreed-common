package com.ziggfreed.common.entity;

import java.time.Duration;
import java.time.Instant;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.common.util.TimeUtil;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.asset.type.gameplay.CombatConfig;
import com.hypixel.hytale.server.core.asset.type.gameplay.GameplayConfig;
import com.hypixel.hytale.server.core.entity.UUIDComponent;
import com.hypixel.hytale.server.core.entity.damage.DamageDataComponent;
import com.hypixel.hytale.server.core.modules.time.TimeResource;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.factor.FactorContext;
import com.ziggfreed.common.factor.FactorContributions;
import com.ziggfreed.common.util.SafeLog;

/**
 * Is an entity in combat, read the engine's own way: its {@code DamageDataComponent}'s last combat action (stamped
 * by the engine's {@code RecordLastCombat} on every hit dealt or taken) against its world's gameplay config
 * {@code CombatConfig.OutOfCombatDelay}, as the native {@code OutOfCombatCondition} reads it. World thread.
 */
public final class CombatState {

    /**
     * {@code ziggfreedcommon:in_combat}: 1 while the subject dealt or took a hit within its world's out-of-combat
     * delay, or a fight a module keeps holds them ({@link #countsAsFight}: a duel's bout), else 0 (a gate's {@code
     * "Max": 0} keeps a step from a fight: a recall, a rest, a pocket). Unanswerable with no live
     * subject. A reading of the subject's own state, so its volatility is the default {@code Moment}.
     */
    public static final String FACTOR = "ziggfreedcommon:in_combat";

    /**
     * The fights a module keeps beyond the engine's hit clock, by owner id: a player in one is in combat for the whole
     * of it, a lull between hits included (a duel's bout). Asked only for a subject the engine's clock calls out of
     * combat; a source that throws counts as no fight.
     */
    private static final Map<String, Predicate<UUID>> FIGHTS = new ConcurrentHashMap<>();

    private CombatState() {
    }

    /**
     * Count {@code inFight} as a fight under {@code owner} (re-registering replaces; null removes): while it answers
     * true for a player, {@link #inCombat} and {@value #FACTOR} read them in combat whatever the engine's hit clock says,
     * so every gate that keeps a step out of a fight (a recall, a pocket) keeps it out of that one too. At setup.
     */
    public static void countsAsFight(@Nonnull String owner, @Nullable Predicate<UUID> inFight) {
        String key = owner.trim().toLowerCase(Locale.ROOT);
        if (inFight == null) {
            FIGHTS.remove(key);
        } else {
            FIGHTS.put(key, inFight);
        }
    }

    /** Claim {@value #FACTOR} process-wide. Once, from setup. */
    public static void contribute() {
        FactorContributions.register(FACTOR, "ziggfreedcommon", CombatState::reading);
    }

    @Nullable
    static Double reading(@Nonnull FactorContext ctx) {
        Store<EntityStore> store = ctx.store();
        Ref<EntityStore> subject = ctx.subject();
        if (store == null || subject == null || !subject.isValid()) {
            return null;
        }
        return inCombat(store, subject) ? 1.0 : 0.0;
    }

    /**
     * True while {@code ref} dealt or took a hit within its world's out-of-combat delay, or while a fight a module keeps
     * holds them ({@link #countsAsFight}: a duel's bout). False for an entity the engine keeps no combat time for and
     * no fight holds, or one it cannot read (never throws).
     */
    public static boolean inCombat(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> ref) {
        if (ref == null || !ref.isValid()) {
            return false;
        }
        return hitRecently(accessor, ref) || inKeptFight(accessor, ref);
    }

    /** The engine's own hit clock, as the native {@code OutOfCombatCondition} reads it. */
    private static boolean hitRecently(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref) {
        try {
            DamageDataComponent data = accessor.getComponent(ref, DamageDataComponent.getComponentType());
            if (data == null) {
                return false;
            }
            Instant last = data.getLastCombatAction();
            Duration delay = delayIn(accessor.getExternalData().getWorld());
            Instant now = accessor.getResource(TimeResource.getResourceType()).getNow();
            return delay != null && last != null && now != null && !Instant.MIN.equals(last)
                    && TimeUtil.compareDifference(last, now, delay) < 0;
        } catch (Throwable t) {
            SafeLog.fine("[entity] could not read whether an entity is in combat: " + t.getMessage());
            return false;
        }
    }

    /** Does a fight a module keeps hold the player at {@code ref}? */
    private static boolean inKeptFight(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref) {
        if (FIGHTS.isEmpty()) {
            return false;
        }
        UUID id;
        try {
            UUIDComponent uuid = accessor.getComponent(ref, UUIDComponent.getComponentType());
            id = uuid == null ? null : uuid.getUuid();
        } catch (Throwable t) {
            return false;
        }
        return id != null && inKeptFight(id);
    }

    /** {@link #inKeptFight(ComponentAccessor, Ref)}'s ask of the registered fights, pure over them: a test drives it. */
    static boolean inKeptFight(@Nonnull UUID id) {
        for (Predicate<UUID> fight : FIGHTS.values()) {
            try {
                if (fight.test(id)) {
                    return true;
                }
            } catch (Throwable t) {
                SafeLog.fine("[entity] a kept fight could not be asked: " + t.getMessage());
            }
        }
        return false;
    }

    /**
     * Does {@code accessor}'s world keep its creatures from harm: its gameplay config switches every creature's incoming
     * damage off ({@code Combat.DisableNPCIncomingDamage}: the Forgotten Temple's, and so the hub built on it)? Nothing a
     * player calls fights there and an order moves no creature there but the player's own (R80). False when it cannot
     * tell. World thread; never throws.
     */
    public static boolean keepsCreaturesSafe(@Nonnull ComponentAccessor<EntityStore> accessor) {
        try {
            World world = accessor.getExternalData().getWorld();
            GameplayConfig config = world == null ? null : world.getGameplayConfig();
            CombatConfig combat = config == null ? null : config.getCombatConfig();
            return combat != null && combat.isNpcIncomingDamageDisabled();
        } catch (Throwable t) {
            return false;
        }
    }

    @Nullable
    private static Duration delayIn(@Nullable World world) {
        GameplayConfig config = world == null ? null : world.getGameplayConfig();
        CombatConfig combat = config == null ? null : config.getCombatConfig();
        return combat == null ? null : combat.getOutOfCombatDelay();
    }
}
