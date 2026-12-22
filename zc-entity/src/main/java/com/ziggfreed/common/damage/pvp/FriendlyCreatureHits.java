package com.ziggfreed.common.damage.pvp;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.SystemGroup;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.server.core.entity.knockback.KnockbackComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageEventSystem;
import com.hypixel.hytale.server.core.modules.entity.damage.DamageModule;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.entity.Allies;
import com.ziggfreed.common.entity.CreatureOwners;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * In the Gather damage group, before any step reads the hit: a creature that acts for a player (zc-core's
 * {@link CreatureOwners}, the one owner read: a summon, a turret, a companion, a tamed animal) harms only whom its owner
 * may harm, and a creature that acts for a player is harmed only by whom may harm that player, every "may" asked of the
 * one rule, {@link Allies#mayHarm}. So:
 * <ul>
 *   <li>a creature's hit on a player lands only where its owner could hurt that player (never its owner, never one of
 *       the owner's allies, and with PvP off on no player at all);</li>
 *   <li>a creature's hit on another owned creature lands only where its owner could hurt that creature's owner, so it
 *       never lands on its own side's creatures, and with PvP off on nobody's;</li>
 *   <li>a player's hit on a summoned creature (one claimed under its summoner, {@link CreatureOwners#claimedOwner})
 *       lands only where that player could hurt its summoner, so no one farms a summon's death and a stray swing never
 *       turns one on its own side;</li>
 *   <li>a player's hit on any other owned creature (a tamed animal, a companion) lands for its owner and his party, so
 *       they still butcher their own herd, and otherwise only where the player could hurt its owner: with PvP off a
 *       stranger's hit never lands, with PvP on an enemy's does.</li>
 * </ul>
 * A summoned creature is a claim in {@link CreatureOwners} and nothing else: a consumer claims its own summons (by the
 * summon record it keeps on them), and the library claims every engine deployable (a turret, a totem) itself
 * ({@link CreatureOwners.Deployables}). A tamed animal or a companion is no claim (its owner is a tamer record or a
 * mod's source). A creature nobody owns is never this step's business, as attacker or as victim: a hostile creature's
 * hit lands on every creature, and every hit on a wild animal lands as the game decides. A cancelled hit's knockback goes
 * too. A hit the engine already refused is left alone; one no entity dealt (a fall, a burn) is no business of this
 * step. Whatever a creature's role picks as its target, its hits follow this rule.
 */
@Internal
public final class FriendlyCreatureHits extends DamageEventSystem {

    @Nonnull
    @Override
    public SystemGroup<EntityStore> getGroup() {
        return DamageModule.get().getGatherDamageGroup();
    }

    @Nullable
    @Override
    public Query<EntityStore> getQuery() {
        return Query.any();
    }

    @Override
    public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull Damage damage) {
        try {
            if (damage.isCancelled() || !(damage.getSource() instanceof Damage.EntitySource source)) {
                return;
            }
            Ref<EntityStore> attacker = source.getRef();
            Ref<EntityStore> victim = chunk.getReferenceTo(index);
            if (attacker == null || !attacker.isValid() || victim == null || Nearby.same(attacker, victim)) {
                return;
            }
            if (spared(store, attacker, victim)) {
                damage.setCancelled(true);
                KnockbackComponent knockback = damage.getIfPresentMetaObject(Damage.KNOCKBACK_COMPONENT);
                if (knockback != null) {
                    knockback.addModifier(0.0);
                }
            }
        } catch (Throwable t) {
            SafeLog.fine("[pvp] the friendly creature step failed: " + t.getMessage());
        }
    }

    /**
     * May the player at {@code player} harm {@code target} by the family's one rule: another player only where
     * {@link Allies#mayHarm} lets him, a creature unless this step would keep his hit off it (a summon of a friend, a
     * stranger's tamed animal while PvP is off). Never himself. The read a step that acts for a player against a foe
     * asks before it lands (an owner's creature marking its target in his name). World thread; false when it cannot
     * tell.
     */
    public static boolean mayHit(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> player,
            @Nonnull Ref<EntityStore> target) {
        try {
            if (Nearby.same(player, target) || playerId(accessor, player) == null) {
                return false;
            }
            if (playerId(accessor, target) != null) {
                return Allies.mayHarm(accessor, player, target);
            }
            return !spared(accessor, player, target);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Does the rule keep {@code attacker}'s hit off {@code victim}? World thread; false when it cannot tell. */
    static boolean spared(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> attacker,
            @Nonnull Ref<EntityStore> victim) {
        UUID attackerPlayer = playerId(accessor, attacker);
        UUID attackerOwner = attackerPlayer == null ? CreatureOwners.ownerOf(accessor, attacker) : null;
        if (attackerPlayer == null && attackerOwner == null) {
            return false; // a creature nobody owns (a wild or hostile one): its hit is the game's
        }
        UUID victimPlayer = playerId(accessor, victim);
        UUID victimOwner = victimPlayer == null ? CreatureOwners.ownerOf(accessor, victim) : null;
        boolean victimSummoned = victimOwner != null && CreatureOwners.claimedOwner(victim) != null;
        return decide(attackerPlayer, attackerOwner, victimPlayer, victimOwner, victimSummoned, Allies.pvpOn(accessor));
    }

    /**
     * The rule over what was read, pure. The one acting is the player {@code attackerPlayer}, else the owner
     * {@code attackerOwner} of the creature that struck; nobody acting (a creature nobody owns) is never spared. On a
     * player ({@code victimPlayer}) only a creature's hit is spared, where its owner may not harm that player; a player's
     * hit on a player is the engine's and the PvP step's business. On a creature acting for {@code victimOwner} (null
     * for a creature nobody owns, never spared): a creature's hit, and a player's hit on a summoned one
     * ({@code victimSummoned}, a claim), are spared where the one acting may not harm that owner; a player's hit on any
     * other owned creature (a tamed animal, a companion) is spared unless he is its owner, in its owner's party, or may
     * harm its owner.
     */
    static boolean decide(@Nullable UUID attackerPlayer, @Nullable UUID attackerOwner, @Nullable UUID victimPlayer,
            @Nullable UUID victimOwner, boolean victimSummoned, boolean pvpOn) {
        UUID acting = attackerPlayer != null ? attackerPlayer : attackerOwner;
        if (acting == null) {
            return false;
        }
        if (victimPlayer != null) {
            return attackerPlayer == null && !Allies.mayHarm(acting, victimPlayer, pvpOn);
        }
        if (victimOwner == null) {
            return false;
        }
        if (attackerPlayer == null || victimSummoned) {
            return !Allies.mayHarm(acting, victimOwner, pvpOn);
        }
        return !keepsTheHerd(acting, victimOwner) && !Allies.mayHarm(acting, victimOwner, pvpOn);
    }

    /**
     * Is {@code player} the keeper {@code owner} or in his party (read whatever the world's PvP, so it is the party
     * alone), the ones whose own hand may cull a tamed animal or a companion of his?
     */
    private static boolean keepsTheHerd(@Nonnull UUID player, @Nonnull UUID owner) {
        return player.equals(owner) || Allies.areAllies(player, owner, true);
    }

    /** The player's id at {@code ref}, or null for a creature or when it cannot be read. */
    @Nullable
    private static UUID playerId(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref) {
        try {
            PlayerRef player = accessor.getComponent(ref, PlayerRef.getComponentType());
            return player == null ? null : player.getUuid();
        } catch (Throwable t) {
            return null;
        }
    }
}
