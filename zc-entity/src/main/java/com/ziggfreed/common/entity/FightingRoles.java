package com.ziggfreed.common.entity;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.builtin.npccombatactionevaluator.config.CombatBalanceAsset;
import com.hypixel.hytale.builtin.npccombatactionevaluator.corecomponents.ActionCombatAbility;
import com.hypixel.hytale.server.npc.config.balancing.BalanceAsset;
import com.hypixel.hytale.server.npc.corecomponents.combat.ActionAttack;
import com.hypixel.hytale.server.npc.corecomponents.combat.ActionBlockHitInteraction;
import com.hypixel.hytale.server.npc.corecomponents.combat.ActionEntityHitInteraction;
import com.hypixel.hytale.server.npc.corecomponents.combat.HeadMotionAim;
import com.hypixel.hytale.server.npc.corecomponents.interaction.ActionSpawnInteraction;
import com.hypixel.hytale.server.npc.corecomponents.utility.ActionRandom;
import com.hypixel.hytale.server.npc.instructions.Action;
import com.hypixel.hytale.server.npc.role.Role;
import com.hypixel.hytale.server.npc.util.IAnnotatedComponent;
import com.hypixel.hytale.server.npc.util.IAnnotatedComponentCollection;
import com.ziggfreed.common.util.Internal;

/**
 * Can a creature fight, read off the behaviour the engine built for it and never off a list of role ids or its
 * attitude (a role that writes no attitude is Hostile by the engine's default, a fish, a bird and a training dummy
 * among them). A role fights when any of these holds:
 * <ul>
 *   <li>its balance asset gives it the game's combat evaluator;</li>
 *   <li>its behaviour, what it does on its death included, holds a part that can hurt: an attack, a combat ability, a
 *       charge's hit, an interaction it sets off;</li>
 *   <li>its behaviour takes aim at a target, which only a creature in a fight does (a thief that keeps its distance
 *       and calls for help, a flying head that circles its prey);</li>
 *   <li>its behaviour holds an action this cannot see into: the engine's {@code Random} action, which keeps its choices
 *       to itself, or an action another mod registered;</li>
 *   <li>it carries a native {@code DeathInteraction}, whatever that does: a death blast is written there, and what a
 *       root interaction comes to is not read here.</li>
 * </ul>
 * A part it reads and cannot rule out answers that it fights. What it does not read, so a creature whose one weapon
 * sits there answers that it cannot:
 * <ul>
 *   <li>the role's {@code InteractionInstruction}, what it does when a player uses it;</li>
 *   <li>a motion wrapped in a {@code Timer}, which keeps the motion to itself, an aim included;</li>
 *   <li>a motion or a sensor another mod registered, which reads as harmless: only another mod's action is
 *       distrusted;</li>
 *   <li>an attack written only among the role's state transitions;</li>
 *   <li>a native effect the creature puts on its target without ever aiming, which reads as harmless.</li>
 * </ul>
 * No role of the game's own rests on one of these, but for an engine test of the state transitions.
 *
 * <p>The walk is the engine's own ({@code /npc dump} makes it) and stops at the first part that answers, over a tree
 * the engine has just built, so nothing is kept and a role file reloaded while the server runs reads right at once.
 * Any thread that may read the role; never throws.
 */
@Internal
public final class FightingRoles {

    /** The parts of a behaviour that mean a fight, or (the engine's {@code Random}) that hide what they hold. */
    private static final List<Class<? extends IAnnotatedComponent>> FIGHTING_PARTS = List.of(
            ActionAttack.class, ActionCombatAbility.class, ActionEntityHitInteraction.class,
            ActionBlockHitInteraction.class, ActionSpawnInteraction.class, HeadMotionAim.class, ActionRandom.class);

    /** Where every action the game ships lives; an action from anywhere else is another mod's. */
    private static final String ENGINE_PACKAGE = "com.hypixel.hytale.";

    private FightingRoles() {
    }

    /** Can a creature of this built role fight? True on any part it reads and cannot rule out, and when a read fails. */
    public static boolean canFight(@Nonnull Role role) {
        try {
            return hasCombatEvaluator(role.getBalanceAsset()) || role.getDeathInteraction() != null
                    || holdsFight(role) || holdsFight(role.getDeathInstruction());
        } catch (Throwable t) {
            return true;
        }
    }

    /** Does this balance asset hand its creature to the game's combat evaluator (as the engine itself asks it)? */
    private static boolean hasCombatEvaluator(@Nullable String balanceAsset) {
        return balanceAsset != null
                && BalanceAsset.getAssetMap().getAsset(balanceAsset) instanceof CombatBalanceAsset;
    }

    /** Is {@code part}, or anything under it, a part that means a fight? */
    static boolean holdsFight(@Nullable IAnnotatedComponent part) {
        if (part == null) {
            return false;
        }
        if (isFightingPart(part.getClass())) {
            return true;
        }
        if (part instanceof IAnnotatedComponentCollection parts) {
            int count = parts.componentCount();
            for (int i = 0; i < count; i++) {
                if (holdsFight(parts.getComponent(i))) {
                    return true;
                }
            }
        }
        return false;
    }

    /** One part's own answer, by its type alone. */
    static boolean isFightingPart(@Nonnull Class<?> part) {
        for (Class<?> fighting : FIGHTING_PARTS) {
            if (fighting.isAssignableFrom(part)) {
                return true;
            }
        }
        return Action.class.isAssignableFrom(part) && !part.getName().startsWith(ENGINE_PACKAGE);
    }
}
