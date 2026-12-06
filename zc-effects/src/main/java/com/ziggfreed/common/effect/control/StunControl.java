package com.ziggfreed.common.effect.control;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.AssetRegistry;
import com.hypixel.hytale.builtin.npccombatactionevaluator.evaluator.CombatActionEvaluator;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.EntityEffect;
import com.hypixel.hytale.server.core.asset.type.entityeffect.config.OverlapBehavior;
import com.hypixel.hytale.server.core.entity.InteractionChain;
import com.hypixel.hytale.server.core.entity.InteractionManager;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.entity.effect.EffectControllerComponent;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatMap;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatValue;
import com.hypixel.hytale.server.core.modules.entitystats.EntityStatsModule;
import com.hypixel.hytale.server.core.modules.entitystats.asset.EntityStatType;
import com.hypixel.hytale.server.core.modules.interaction.InteractionModule;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.RootInteraction;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.hypixel.hytale.server.npc.role.support.CombatSupport;
import com.ziggfreed.common.effect.NativeEffectUtil;
import com.ziggfreed.common.stats.condition.BossRules;
import com.ziggfreed.common.stats.condition.ControlKind;
import com.ziggfreed.common.stats.condition.EffectFamilies;
import com.ziggfreed.common.util.SafeLog;

/**
 * Stuns and staggers any entity, a creature or a player, the one way the family does it (the
 * {@code ZigStun} Type, Kweebec Nightmare's Moonbloom, the MMO's {@code MmoStun}).
 *
 * <p><b>What a stun is.</b> The native effect {@value #STUNNED_EFFECT} (a stagger {@value #STAGGERED_EFFECT}),
 * shipped by this library with the game's own {@code Stun} as its {@code Parent}, for the caller's duration and
 * attributed to the caller's source through the engine's {@code addEffect} owner overload. The effect is the whole
 * record: {@link #isStunned}, {@link #remainingSeconds} and {@link #wake} read and take off every effect of the
 * {@value #STUNNED_FAMILY} family on the entity's own effect controller, so nothing else is kept and nothing needs a
 * tick. On top of the effect, the same call:
 * <ul>
 *   <li>cancels every interaction chain the entity is running whose root is not tagged
 *       {@value #UNINTERRUPTIBLE_TAG}, exactly as the native {@code Interrupt} interaction does with that
 *       {@code ExcludedTag} (vanilla's {@code Bomb_Explode_Stun}), so a swing in progress stops;</li>
 *   <li>on a creature, ends the combat action evaluator's current action and clears its primary target, and holds
 *       {@code CombatSupport}'s attack pause for the stun plus a short wake ({@value #STUN_WAKE_SECONDS} s, a
 *       stagger {@value #STAGGER_WAKE_SECONDS} s), which the engine's own attack paths ({@code ActionAttack}, the
 *       evaluator) read before starting another attack. The effect's {@code HorizontalSpeedMultiplier} 0 holds
 *       it in place: the server reads that off a creature's effects every tick.</li>
 * </ul>
 *
 * <p><b>On a player the stun is the player's own game's.</b> The effect's {@code MovementEffects.DisableAll} and
 * {@code AbilityEffects.Disabled} are applied by the client, and the server reads neither, so the server cannot stop
 * a client that ignores them from moving or starting a new attack. What the server does do on a player is cancel the
 * chains they have running, the same as on a creature.
 *
 * <p><b>Stun and stagger.</b> A stun over a stun refreshes it to the new length. A stagger never shortens or
 * replaces a stun (it is dropped), and over a stagger it only lengthens it. A stun over a stagger replaces it.
 *
 * <p><b>A foe that shrugs stuns takes none.</b> While a target's rules shrug a Stun (zc-entity's {@code BossRules}: a
 * phase naming it under {@code ZigControlShrugs}), every stun and stagger here refuses it, whoever deals it, a fight's
 * own stun included, so nothing of the hold (the chains, the action, the attack pause) lands either, and a player
 * source sees the shrug word. Free while no loaded rule shrugs a stun.
 *
 * <p>A stun here is the bare hold: no rule, no immunity and no ramp. A stun on a foe lands through
 * {@link ControlLanding} (the foe's rules, the native diminishing ramp in vanilla's bomb shape: an {@code Immune}
 * target is skipped, a landing shrinks by the {@code Immunity} share it carries and adds {@code Immunity}, whose
 * {@code MaxValueEffects} put {@code Immune} on at its {@code Max}), which calls this; {@link #isImmune},
 * {@link #immunityShare}, {@link #diminished} and {@link #rampImmunity} are the pieces it reads. A stun is in the
 * {@value #STUNNED_FAMILY} family, which the queries and {@link #wake} read.
 *
 * <p>World thread only. Every call takes a {@link ComponentAccessor} (a system's or an interaction's
 * {@code CommandBuffer}, or the {@code Store} outside a tick) and degrades to a false or zero answer, never a throw.
 */
public final class StunControl {

    /** The stun effect this library ships ({@code Parent: Stun}). */
    public static final String STUNNED_EFFECT = "Zig_Stunned";

    /** The stagger effect this library ships ({@code Parent: Zig_Stunned}). */
    public static final String STAGGERED_EFFECT = "Zig_Staggered";

    /**
     * The effect family every stun is in (zc-entity's {@code EffectFamilies}): the library's two effects, the game's own
     * stuns, and a mod's own stun effect tagged {@code ZigEffectFamily} Stunned. What {@link #isStunned} and
     * {@link #wake} read.
     */
    public static final String STUNNED_FAMILY = "Stunned";

    /** The game's own immunity effect, which the {@code Immunity} stat puts on at its {@code Max}. */
    public static final String IMMUNE_EFFECT = "Immune";

    /**
     * The native {@code Tags} key an effect carries to make whoever wears it immune to stuns with no look of its own
     * ({@code "Tags": { "ZigStunImmune": ["Stun", "Root"] }}; the library's {@code Zig_Stun_Immune} is one): a boss
     * only its fight may stun wears one. Every stun that asks {@link #isImmune} passes such an entity over; the tag's
     * values name the game's own stun effects the wearer sheds the tick they land ({@link StunImmunity}), for the
     * stuns that never ask. A stun its fight deals itself writes past it ({@code ZigStun}'s {@code IgnoreImmune}, or
     * {@link #stun} called directly), and a rule effect the fight puts on its boss opens the kinds it says land from
     * anyone (a window's slows and roots), both here and in the shedding.
     */
    public static final String STUN_IMMUNE_TAG = "ZigStunImmune";

    /** The game's own stat the diminishing ramp writes. */
    public static final String IMMUNITY_STAT = "Immunity";

    /** The root tag a chain carries to survive a stun, spelled as the game's assets spell it. */
    public static final String UNINTERRUPTIBLE_TAG = "Uninterruptable";

    /** How long a creature stays unable to attack once a stun ends. */
    public static final float STUN_WAKE_SECONDS = 0.25f;

    /** How long a creature stays unable to attack once a stagger ends. */
    public static final float STAGGER_WAKE_SECONDS = 0.1f;

    private static final AtomicBoolean WARNED_NO_EFFECT = new AtomicBoolean();

    /** A stun's hold on a creature's attacks: when the stun itself ends ({@code System.nanoTime}), and its wake. */
    private record Hold(long untilNanos, float wake) {
    }

    /** How many holds the record keeps before a new one sweeps the gone and the ended out. */
    private static final int SWEEP_PAST = 256;

    /**
     * The creatures whose attacks a stun here holds, until the stun ends or the landing watch sees it end: in memory,
     * per entity, concurrent since each world's thread writes its own.
     */
    private static final Map<Ref<EntityStore>, Hold> HELD = new ConcurrentHashMap<>();

    private static volatile int uninterruptibleTagIndex = AssetRegistry.TAG_NOT_FOUND;

    private StunControl() {
    }

    /**
     * Stun {@code target} for {@code seconds}, attributed to {@code source} when given.
     *
     * @return true when the stun landed (the effect went on)
     */
    public static boolean stun(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> target,
            float seconds, @Nullable Ref<EntityStore> source) {
        return apply(accessor, target, seconds, source, true);
    }

    /**
     * The hold of a stun under {@code effectId}: its chains cancelled, a creature's action ended and its attacks paused
     * for the stun and the wake. {@link ControlLanding}'s stun under a caller's own effect
     * ({@code Landing.stun(...).under(effectId)}), the one way a stun lands under an effect the caller ships.
     */
    static boolean stunUnder(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> target,
            float seconds, @Nullable Ref<EntityStore> source, @Nonnull String effectId) {
        if (!usable(target) || !(seconds > 0f) || effectId.isBlank() || shrugged(accessor, target, source)) {
            return false;
        }
        if (!addEffect(accessor, target, effectId.trim(), seconds, source != null && source.isValid() ? source : null)) {
            return false;
        }
        interrupt(accessor, target);
        stopCurrentAction(accessor, target);
        holdForStun(accessor, target, seconds, STUN_WAKE_SECONDS);
        return true;
    }

    /**
     * Stagger {@code target} for {@code seconds}: the same hold as a stun, with a shorter wake, which never shortens or
     * replaces a stun already on it.
     *
     * @return true when the stagger landed
     */
    public static boolean stagger(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> target,
            float seconds, @Nullable Ref<EntityStore> source) {
        return apply(accessor, target, seconds, source, false);
    }

    /**
     * End a stun or stagger early: every timed effect of the {@value #STUNNED_FAMILY} family comes off (the library's
     * two, the game's own, a mod's own stun such as a minigame's), and a creature may attack again after the short wake.
     *
     * @return true when there was one to end
     */
    public static boolean wake(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> target) {
        if (!usable(target)) {
            return false;
        }
        try {
            EffectControllerComponent effects = accessor.getComponent(target, EffectControllerComponent.getComponentType());
            if (effects == null || effects.getActiveEffects().isEmpty()) {
                return false;
            }
            int stagger = EntityEffect.getAssetMap().getIndex(STAGGERED_EFFECT);
            boolean any = false;
            boolean full = false;
            for (int index : effects.getActiveEffects().keySet().toIntArray()) {
                ActiveEntityEffect active = effects.getActiveEffects().get(index);
                if (active == null || active.isInfinite() || !EffectFamilies.contains(STUNNED_FAMILY, index)) {
                    continue;
                }
                any = true;
                full |= index != stagger;
                effects.removeEffect(target, index, accessor);
            }
            if (any) {
                HELD.remove(target);
                holdAttacks(accessor, target, full ? STUN_WAKE_SECONDS : STAGGER_WAKE_SECONDS);
            }
            return any;
        } catch (Throwable t) {
            SafeLog.fine("[control] could not wake a stunned entity: " + t.getMessage());
            return false;
        }
    }

    /**
     * Whether {@code target} is stunned or staggered right now: it wears an effect of the {@value #STUNNED_FAMILY}
     * family (the library's two, the game's own stuns, a mod's own stun that joins the family).
     */
    public static boolean isStunned(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> target) {
        return stunLeft(accessor, target, true) >= 0f;
    }

    /** Whether {@code target} carries a full stun (a {@value #STUNNED_FAMILY} effect but the stagger) right now. */
    public static boolean isFullStun(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> target) {
        return stunLeft(accessor, target, false) >= 0f;
    }

    /** Whether {@code target} carries a stagger right now. */
    public static boolean isStaggered(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> target) {
        return usable(target) && NativeEffectUtil.has(accessor, target, STAGGERED_EFFECT);
    }

    /** The seconds left on {@code target}'s longest stun or stagger, 0 when it has none. */
    public static float remainingSeconds(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> target) {
        return Math.max(0f, stunLeft(accessor, target, true));
    }

    /**
     * The seconds left on the longest {@value #STUNNED_FAMILY} effect {@code target} wears (the stagger only when
     * {@code staggerCounts}), {@code Float.MAX_VALUE} for an infinite one, or -1 for none or whenever it cannot tell.
     */
    private static float stunLeft(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> target,
            boolean staggerCounts) {
        if (!usable(target)) {
            return -1f;
        }
        try {
            EffectControllerComponent effects = accessor.getComponent(target, EffectControllerComponent.getComponentType());
            if (effects == null || effects.getActiveEffects().isEmpty()) {
                return -1f;
            }
            int stagger = EntityEffect.getAssetMap().getIndex(STAGGERED_EFFECT);
            float longest = -1f;
            for (ActiveEntityEffect active : effects.getActiveEffects().values()) {
                int index = active.getEntityEffectIndex();
                if ((!staggerCounts && index == stagger) || !EffectFamilies.contains(STUNNED_FAMILY, index)) {
                    continue;
                }
                longest = Math.max(longest, active.isInfinite() ? Float.MAX_VALUE
                        : Math.max(0f, active.getRemainingDuration()));
            }
            return longest;
        } catch (Throwable t) {
            SafeLog.fine("[control] could not read a target's stun: " + t.getMessage());
            return -1f;
        }
    }

    /**
     * Whether {@code target} is immune to stuns, which a stun should pass over: it wears the game's
     * {@value #IMMUNE_EFFECT} effect (the {@code EffectCondition} vanilla's bomb wraps its stun in), or an effect tagged
     * {@value #STUN_IMMUNE_TAG}. False whenever it cannot tell.
     */
    public static boolean isImmune(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> target) {
        return isImmune(accessor, target, 0);
    }

    /**
     * {@link #isImmune(ComponentAccessor, Ref)} for a control of the kinds in {@code kindMask} ({@link ControlKind}
     * bits: a stun's, or an effect's families' kinds): the game's {@value #IMMUNE_EFFECT} still passes it over, but a
     * {@value #STUN_IMMUNE_TAG} effect gives way while a rule effect the target wears (a fight's window or phase) says
     * every one of those kinds lands from anyone (zc-entity's {@code BossRules.opened}). An empty mask never opens.
     */
    public static boolean isImmune(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> target,
            int kindMask) {
        return usable(target) && (NativeEffectUtil.has(accessor, target, IMMUNE_EFFECT)
                || (wearsStunImmunity(accessor, target) && !BossRules.opened(accessor, target, kindMask)));
    }

    /** Whether {@code target} wears an effect tagged {@value #STUN_IMMUNE_TAG}, read off each active effect's Tags. */
    private static boolean wearsStunImmunity(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> target) {
        try {
            EffectControllerComponent effects = accessor.getComponent(target, EffectControllerComponent.getComponentType());
            if (effects == null) {
                return false;
            }
            for (ActiveEntityEffect active : effects.getActiveEffects().values()) {
                EntityEffect effect = EntityEffect.getAssetMap().getAsset(active.getEntityEffectIndex());
                AssetExtraInfo.Data data = effect == null ? null : EntityEffect.CODEC.getData(effect);
                Map<String, String[]> tags = data == null ? null : data.getRawTags();
                if (tags != null && tags.containsKey(STUN_IMMUNE_TAG)) {
                    return true;
                }
            }
        } catch (Throwable t) {
            SafeLog.fine("[control] could not read a target's stun immunity: " + t.getMessage());
        }
        return false;
    }

    /**
     * Add {@code amount} to {@code target}'s {@value #IMMUNITY_STAT} stat, the native diminishing ramp: the stat's
     * own {@code MaxValueEffects} put {@value #IMMUNE_EFFECT} on once it fills. A target with no stat map, or a
     * server without the stat, is left as it is.
     *
     * @return true when the stat moved
     */
    public static boolean rampImmunity(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> target, float amount) {
        if (!usable(target) || amount == 0f) {
            return false;
        }
        try {
            int index = EntityStatType.getAssetMap().getIndex(IMMUNITY_STAT);
            if (index < 0) {
                return false;
            }
            EntityStatMap stats = accessor.getComponent(target, EntityStatsModule.get().getEntityStatMapComponentType());
            if (stats == null) {
                return false;
            }
            stats.addStatValue(index, amount);
            return true;
        } catch (Throwable t) {
            SafeLog.fine("[control] the immunity ramp failed: " + t.getMessage());
            return false;
        }
    }

    /**
     * How far {@code target}'s {@value #IMMUNITY_STAT} stat has filled, from 0 (none) to 1 (at its {@code Max}, where
     * the game puts {@value #IMMUNE_EFFECT} on): the read a control that shrinks on repeat ({@link #diminished}) takes
     * before its landing ramps the stat. 0 whenever it cannot tell (no stat map, a server without the stat).
     */
    public static float immunityShare(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> target) {
        if (!usable(target)) {
            return 0f;
        }
        try {
            int index = EntityStatType.getAssetMap().getIndex(IMMUNITY_STAT);
            if (index < 0) {
                return 0f;
            }
            EntityStatMap stats = accessor.getComponent(target, EntityStatsModule.get().getEntityStatMapComponentType());
            EntityStatValue value = stats == null ? null : stats.get(index);
            return value == null ? 0f : Math.max(0f, Math.min(1f, value.asPercentage()));
        } catch (Throwable t) {
            SafeLog.fine("[control] the immunity read failed: " + t.getMessage());
            return 0f;
        }
    }

    /**
     * {@code seconds} shrunk by the share of {@value #IMMUNITY_STAT} a foe already carries ({@link #immunityShare}):
     * {@code seconds * (1 - share)}, so a control landed again soon on the same foe lasts less each time until the ramp
     * fills and the foe turns {@value #IMMUNE_EFFECT}. Pure; never below 0.
     */
    public static float diminished(float seconds, float share) {
        if (!(seconds > 0f)) {
            return 0f;
        }
        float kept = 1f - Math.max(0f, Math.min(1f, share));
        return seconds * kept;
    }

    private static boolean apply(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> target,
            float seconds, @Nullable Ref<EntityStore> source, boolean full) {
        if (!usable(target) || !(seconds > 0f) || shrugged(accessor, target, source)) {
            return false;
        }
        if (!full) {
            if (isFullStun(accessor, target)) {
                return false;
            }
            Float staggerLeft = NativeEffectUtil.remaining(accessor, target, STAGGERED_EFFECT);
            if (staggerLeft != null && staggerLeft >= seconds) {
                return false;
            }
        }
        if (!addEffect(accessor, target, full ? STUNNED_EFFECT : STAGGERED_EFFECT, seconds,
                source != null && source.isValid() ? source : null)) {
            return false;
        }
        if (full && NativeEffectUtil.has(accessor, target, STAGGERED_EFFECT)) {
            NativeEffectUtil.remove(accessor, target, STAGGERED_EFFECT);
        }
        interrupt(accessor, target);
        stopCurrentAction(accessor, target);
        holdForStun(accessor, target, seconds, full ? STUN_WAKE_SECONDS : STAGGER_WAKE_SECONDS);
        return true;
    }

    /**
     * Do {@code target}'s rules shrug a stun now (zc-entity's {@code BossRules}: a phase or a window naming Stun under
     * {@code ZigControlShrugs})? Then no stun of any source holds it, its fight's own included, and a player
     * {@code source} sees the shrug word. Free while no loaded rule shrugs a stun.
     */
    private static boolean shrugged(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> target,
            @Nullable Ref<EntityStore> source) {
        return BossRules.shrugs(accessor, target, ControlKind.STUN, source != null && source.isValid() ? source : null);
    }

    private static boolean addEffect(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> target,
            @Nonnull String effectId, float seconds, @Nullable Ref<EntityStore> source) {
        try {
            int index = EntityEffect.getAssetMap().getIndex(effectId);
            EntityEffect effect = index == Integer.MIN_VALUE ? null : EntityEffect.getAssetMap().getAsset(index);
            if (effect == null) {
                if (WARNED_NO_EFFECT.compareAndSet(false, true)) {
                    SafeLog.warn("[control] the stun effect '" + effectId + "' is not loaded, so no stun lands");
                }
                return false;
            }
            EffectControllerComponent effects = accessor.getComponent(target, EffectControllerComponent.getComponentType());
            if (effects == null) {
                return false;
            }
            return effects.addEffect(target, effect, seconds, OverlapBehavior.OVERWRITE, accessor, source);
        } catch (Throwable t) {
            SafeLog.fine("[control] the stun effect '" + effectId + "' could not go on: " + t.getMessage());
            return false;
        }
    }

    /**
     * Cancel every chain {@code target} is running whose root is not tagged {@value #UNINTERRUPTIBLE_TAG}: the
     * native {@code Interrupt} interaction's own walk with that {@code ExcludedTag}.
     */
    private static void interrupt(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> target) {
        try {
            InteractionManager manager = accessor.getComponent(target,
                    InteractionModule.get().getInteractionManagerComponent());
            if (manager == null) {
                return;
            }
            int keep = uninterruptibleTag();
            for (InteractionChain chain : manager.getChains().values()) {
                if (chain != null && !carriesTag(chain, keep)) {
                    manager.cancelChains(chain);
                }
            }
        } catch (Throwable t) {
            SafeLog.fine("[control] could not interrupt a stunned entity's chains: " + t.getMessage());
        }
    }

    /** Whether the chain's root carries the tag; a root with no asset data carries none. */
    private static boolean carriesTag(@Nonnull InteractionChain chain, int tag) {
        RootInteraction root = chain.getInitialRootInteraction();
        if (root == null || root.getData() == null) {
            return false;
        }
        return root.getData().getExpandedTagIndexes().contains(tag);
    }

    /** End a creature's current combat action and forget its primary target, so it picks again once it wakes. */
    private static void stopCurrentAction(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> target) {
        try {
            CombatActionEvaluator evaluator = accessor.getComponent(target, CombatActionEvaluator.getComponentType());
            if (evaluator != null) {
                evaluator.completeCurrentAction(accessor, true, true);
                evaluator.clearPrimaryTarget();
            }
        } catch (Throwable t) {
            SafeLog.fine("[control] could not stop a stunned creature's action: " + t.getMessage());
        }
    }

    /**
     * Hold a creature's attacks for a stun or stagger of {@code seconds} and its {@code wake}, and note when the stun
     * itself ends, so its ending before then ({@link #stunEnded}) lets the creature attack again after the wake.
     */
    private static void holdForStun(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> target,
            float seconds, float wake) {
        holdAttacks(accessor, target, seconds + wake);
        long now = System.nanoTime();
        HELD.put(target, new Hold(now + (long) (seconds * 1_000_000_000L), wake));
        if (HELD.size() > SWEEP_PAST) {
            HELD.entrySet().removeIf(e -> !e.getKey().isValid() || e.getValue().untilNanos() < now);
        }
    }

    /** Is any stun's attack pause held now (the landing watch's cheap switch)? */
    static boolean holdingAny() {
        return !HELD.isEmpty();
    }

    /**
     * A stun or stagger came off {@code target} ({@link StunWakes}): when no other one still holds it and the one held
     * was due to last longer, its attack pause ends after the short wake instead of running the stun's time out.
     */
    static void stunEnded(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> target) {
        Hold hold = HELD.get(target);
        if (hold == null || isStunned(accessor, target)) {
            return;
        }
        HELD.remove(target, hold);
        if (hold.untilNanos() - System.nanoTime() > 0L) {
            holdAttacks(accessor, target, hold.wake());
        }
    }

    /** Hold a creature's attack pause for {@code seconds}; a player has no {@code CombatSupport} and is passed over. */
    private static void holdAttacks(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> target,
            float seconds) {
        try {
            CombatSupport combat = accessor.getComponent(target, CombatSupport.getComponentType());
            if (combat != null) {
                combat.setExecutingAttack(null, false, Math.max(0f, seconds));
            }
        } catch (Throwable t) {
            SafeLog.fine("[control] could not hold a stunned creature's attacks: " + t.getMessage());
        }
    }

    private static int uninterruptibleTag() {
        int index = uninterruptibleTagIndex;
        if (index == AssetRegistry.TAG_NOT_FOUND) {
            index = AssetRegistry.getOrCreateTagIndex(UNINTERRUPTIBLE_TAG);
            uninterruptibleTagIndex = index;
        }
        return index;
    }

    private static boolean usable(@Nullable Ref<EntityStore> ref) {
        return ref != null && ref.isValid();
    }
}
