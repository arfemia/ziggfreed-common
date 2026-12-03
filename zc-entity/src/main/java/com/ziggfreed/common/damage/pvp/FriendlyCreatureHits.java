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
import com.ziggfreed.common.util.SafeLog;

/**
 * In the Gather damage group, before any step reads the hit: a creature that acts for a player (zc-core's
 * {@link CreatureOwners}, the one owner read: a summon, a turret, a companion, a tamed animal) harms only whom its owner
 * may harm, and a summoned creature (one claimed under its summoner, {@link CreatureOwners#claimedOwner}) is harmed by
 * none of its summoner's friends. So:
 * <ul>
 *   <li>a creature's hit on a player lands only where its owner could hurt that player ({@link Allies#mayHarm}: never its
 *       owner, never one of the owner's allies, and with PvP off on no player at all);</li>
 *   <li>a creature's hit on a creature that acts for its owner or one of the owner's allies ({@link Allies#actsForFriend})
 *       never lands;</li>
 *   <li>a player's hit on a summoned creature lands only where that player could hurt its summoner, so no one farms a
 *       summon's death and a stray swing never turns one on its own side.</li>
 * </ul>
 * A summoned creature is a claim in {@link CreatureOwners} and nothing else: a consumer claims its own summons (by the
 * summon record it keeps on them), and the library claims every engine deployable (a turret, a totem) itself
 * ({@link CreatureOwners.Deployables}). A tamed animal or a companion is no claim (its owner is a tamer record or a
 * mod's source), so this step never shields one: every player's hit on it lands as the game decides, its owner's own
 * included, and livestock is butchered as before. A hostile creature's hit lands on every creature. A cancelled hit's
 * knockback goes too. A hit the engine already refused is left alone; one no entity dealt (a fall, a burn) is no
 * business of this step. Whatever a creature's role picks as its target, its hits follow this rule.
 */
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

    /** Does the rule keep {@code attacker}'s hit off {@code victim}? World thread; false when it cannot tell. */
    static boolean spared(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> attacker,
            @Nonnull Ref<EntityStore> victim) {
        UUID attackerPlayer = playerId(accessor, attacker);
        UUID attackerOwner = attackerPlayer == null ? CreatureOwners.ownerOf(accessor, attacker) : null;
        if (attackerPlayer == null && attackerOwner == null) {
            return false; // a creature nobody owns (a wild or hostile one): its hit is the game's
        }
        UUID victimPlayer = playerId(accessor, victim);
        boolean pvpOn = Allies.pvpOn(accessor);
        boolean victimActsForFriend = attackerOwner != null && victimPlayer == null
                && Allies.actsForFriend(accessor, attackerOwner, victim, pvpOn);
        UUID victimSummoner = attackerPlayer != null && victimPlayer == null ? CreatureOwners.claimedOwner(victim) : null;
        return decide(attackerPlayer, attackerOwner, victimPlayer, victimSummoner, victimActsForFriend, pvpOn);
    }

    /**
     * The rule over what was read, pure: a hit by a creature whose owner is {@code attackerOwner} is spared on a player
     * its owner may not harm, and on a creature acting for its owner or an ally ({@code victimActsForFriend}); a hit by
     * the player {@code attackerPlayer} is spared only on a summoned creature ({@code victimSummoner}, a claim's owner,
     * null for every other creature, a tamed animal included) whose summoner that player may not harm; a creature nobody
     * owns and a player's hit on a player are never spared here.
     */
    static boolean decide(@Nullable UUID attackerPlayer, @Nullable UUID attackerOwner, @Nullable UUID victimPlayer,
            @Nullable UUID victimSummoner, boolean victimActsForFriend, boolean pvpOn) {
        if (attackerPlayer == null) {
            if (attackerOwner == null) {
                return false;
            }
            return victimPlayer != null ? !Allies.mayHarm(attackerOwner, victimPlayer, pvpOn) : victimActsForFriend;
        }
        if (victimPlayer != null) {
            return false; // a player's hit on a player is the engine's and the PvP step's business
        }
        return victimSummoner != null && !Allies.mayHarm(attackerPlayer, victimSummoner, pvpOn);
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
