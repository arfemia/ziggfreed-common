package com.ziggfreed.common.entity;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;

import org.junit.jupiter.api.Test;

import com.hypixel.hytale.server.npc.corecomponents.combat.ActionApplyEntityEffect;
import com.hypixel.hytale.server.npc.corecomponents.combat.ActionAttack;
import com.hypixel.hytale.server.npc.corecomponents.combat.HeadMotionAim;
import com.hypixel.hytale.server.npc.corecomponents.utility.ActionRandom;
import com.hypixel.hytale.server.npc.corecomponents.utility.ActionSequence;
import com.hypixel.hytale.server.npc.instructions.Action;
import com.hypixel.hytale.server.npc.instructions.ExecutionSupport;
import com.hypixel.hytale.server.npc.util.ComponentInfo;
import com.hypixel.hytale.server.npc.util.IAnnotatedComponent;
import com.hypixel.hytale.server.npc.util.IAnnotatedComponentCollection;

/**
 * What {@link FightingRoles} takes for a fight: the parts themselves, and the walk that must reach one however deep a
 * behaviour nests it, past the empty slots the engine's collections may answer.
 */
class FightingRolesTest {

    @Test
    void anAttackAnAimAndAnUnreadableChoiceFight_anEffectAndAPlainListDoNot() {
        assertTrue(FightingRoles.isFightingPart(ActionAttack.class));
        assertTrue(FightingRoles.isFightingPart(HeadMotionAim.class));
        assertTrue(FightingRoles.isFightingPart(ActionRandom.class));
        assertFalse(FightingRoles.isFightingPart(ActionSequence.class));
        assertFalse(FightingRoles.isFightingPart(ActionApplyEntityEffect.class));
    }

    @Test
    void anotherModsActionCountsAsAFight_anotherModsOtherPartsDoNot() {
        assertTrue(FightingRoles.isFightingPart(ActionZigApplyEffectForOwner.class));
        assertFalse(FightingRoles.isFightingPart(Part.class));
    }

    @Test
    void theWalkReachesANestedPart_pastEmptySlots() {
        // Another mod's action, by its type alone: the one fighting part a test can stand up without a built role.
        Action foreign = (Action) Proxy.newProxyInstance(FightingRolesTest.class.getClassLoader(),
                new Class<?>[] {Action.class}, (self, method, args) -> null);
        assertTrue(FightingRoles.holdsFight(new Branch(null, new Part(), new Branch(new Part(), foreign))));
        assertFalse(FightingRoles.holdsFight(new Branch(null, new Part(), new Branch(new Part()))));
        assertFalse(FightingRoles.holdsFight(null));
    }

    /** A harmless part: no action, so whose it is does not matter. */
    private static class Part implements IAnnotatedComponent {

        @Override
        public void getInfo(ExecutionSupport executionSupport, ComponentInfo holder) {
        }

        @Override
        public void setContext(IAnnotatedComponent parent, int index) {
        }

        @Override
        public IAnnotatedComponent getParent() {
            return null;
        }

        @Override
        public int getIndex() {
            return 0;
        }
    }

    /** Parts under a part. */
    private static final class Branch extends Part implements IAnnotatedComponentCollection {

        private final IAnnotatedComponent[] parts;

        Branch(IAnnotatedComponent... parts) {
            this.parts = parts;
        }

        @Override
        public int componentCount() {
            return parts.length;
        }

        @Override
        public IAnnotatedComponent getComponent(int index) {
            return parts[index];
        }
    }
}
