package com.ziggfreed.common.proc;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * One moment a proc may answer ({@link Procs#fire}): what happened, to which player (the holder), about whom (the
 * target: the foe hit, the attacker of a hit taken, the creature killed, the owner of an effect that landed, the ally
 * a coming hit is about, the one a heal healed; null when the moment is about no one), the hit when it carries one,
 * its amount (the damage dealt or taken, the blocks fallen, the seconds crouched, the health a heal restores), the
 * block a break was about, what names the move behind it: the RootInteraction a cast's chain started from
 * ({@code root}) and the ability a consumer names for its own cast ({@code ability}), the effect an effect moment is
 * about ({@code effect}), what the moment costs the holder ({@code cost}: on Blocked, the stamina their guard is
 * about to pay for the block; on a consumer's Cast or Dodge, what it spent from the pool it names; 0 on every other
 * moment), what a ProjectileMiss is about ({@code projectile}, the projectile's asset id), the stat that cost is
 * drawn from ({@code costStat}, an entity stat id; null reads as {@value #STAMINA}, the pool a block's cost and every
 * moment that names none pays from), and, on a ProjectileMiss, one of the item the projectile was thrown from as it
 * left the holder's hand ({@code thrown}: its id, durability and metadata, quantity 1; null when the projectile came
 * from no held item the library saw), whether or not the throw spent it ({@code ReturnThrown} gives one back only
 * when it did), what the moment is about by id ({@code subjectId}, the one a proc's {@code Match} reads: the block
 * broken, the block harvested (else the item picked), the item eaten, the creature slain's role, the gather shape that
 * finished, the farming block that came ready; null when the moment names nothing), where it happened ({@code spot}:
 * the block broken or harvested, the shape's origin, the block that came ready; null when it names no place, and a
 * {@code RunInteraction} runs with it as its target block), and, on an AnimalCare, the care it is ({@code care}: fed,
 * harvested, petted or bred; null on every other moment; on a Feed the {@code subjectId} is the food fed). World thread; the command buffer is the producing system's,
 * null outside one.
 */
public record ProcMoment(@Nonnull ProcTrigger trigger, @Nonnull Store<EntityStore> store,
        @Nullable CommandBuffer<EntityStore> commandBuffer, @Nonnull Ref<EntityStore> holder,
        @Nullable Ref<EntityStore> target, @Nullable Damage damage, double amount, @Nullable String blockId,
        @Nullable String root, @Nullable String ability, @Nullable EffectSeen effect, double cost,
        @Nullable String projectile, @Nullable String costStat, @Nullable ItemStack thrown,
        @Nullable String subjectId, @Nullable Vector3i spot, @Nullable AnimalCare care) {

    /** The pool a moment's {@code cost} is drawn from when it names none. */
    public static final String STAMINA = "Stamina";

    /** A moment about a subject at a spot, about no animal's care. */
    public ProcMoment(@Nonnull ProcTrigger trigger, @Nonnull Store<EntityStore> store,
            @Nullable CommandBuffer<EntityStore> commandBuffer, @Nonnull Ref<EntityStore> holder,
            @Nullable Ref<EntityStore> target, @Nullable Damage damage, double amount, @Nullable String blockId,
            @Nullable String root, @Nullable String ability, @Nullable EffectSeen effect, double cost,
            @Nullable String projectile, @Nullable String costStat, @Nullable ItemStack thrown,
            @Nullable String subjectId, @Nullable Vector3i spot) {
        this(trigger, store, commandBuffer, holder, target, damage, amount, blockId, root, ability, effect, cost,
                projectile, costStat, thrown, subjectId, spot, null);
    }

    /** A moment about an animal's care: about its block alone (none), at no place. */
    public ProcMoment(@Nonnull ProcTrigger trigger, @Nonnull Store<EntityStore> store,
            @Nullable CommandBuffer<EntityStore> commandBuffer, @Nonnull Ref<EntityStore> holder,
            @Nullable Ref<EntityStore> target, @Nullable Damage damage, double amount, @Nullable String blockId,
            @Nullable String root, @Nullable String ability, @Nullable EffectSeen effect, double cost,
            @Nullable String projectile, @Nullable String costStat, @Nullable ItemStack thrown,
            @Nullable AnimalCare care) {
        this(trigger, store, commandBuffer, holder, target, damage, amount, blockId, root, ability, effect, cost,
                projectile, costStat, thrown, blockId, null, care);
    }

    /** The effect an EffectLanded or EffectEnded moment is about: its id, and whether it is on a foe. */
    public record EffectSeen(@Nonnull String id, boolean onFoe) {
    }

    /**
     * The record's components before the subject, the spot and the care: a moment about its block alone, at no place,
     * about no animal's care.
     */
    public ProcMoment(@Nonnull ProcTrigger trigger, @Nonnull Store<EntityStore> store,
            @Nullable CommandBuffer<EntityStore> commandBuffer, @Nonnull Ref<EntityStore> holder,
            @Nullable Ref<EntityStore> target, @Nullable Damage damage, double amount, @Nullable String blockId,
            @Nullable String root, @Nullable String ability, @Nullable EffectSeen effect, double cost,
            @Nullable String projectile, @Nullable String costStat, @Nullable ItemStack thrown) {
        this(trigger, store, commandBuffer, holder, target, damage, amount, blockId, root, ability, effect, cost,
                projectile, costStat, thrown, blockId, null, null);
    }

    /** A moment about {@code subjectId}, at {@code spot}, that names no move, no effect and no cost. */
    @Nonnull
    public static ProcMoment about(@Nonnull ProcTrigger trigger, @Nonnull Store<EntityStore> store,
            @Nullable CommandBuffer<EntityStore> commandBuffer, @Nonnull Ref<EntityStore> holder,
            double amount, @Nullable String blockId, @Nullable String subjectId, @Nullable Vector3i spot) {
        return new ProcMoment(trigger, store, commandBuffer, holder, null, null, amount, blockId, null, null, null,
                0.0, null, null, null, subjectId, spot == null ? null : new Vector3i(spot));
    }

    /** A moment about no thrown item. */
    public ProcMoment(@Nonnull ProcTrigger trigger, @Nonnull Store<EntityStore> store,
            @Nullable CommandBuffer<EntityStore> commandBuffer, @Nonnull Ref<EntityStore> holder,
            @Nullable Ref<EntityStore> target, @Nullable Damage damage, double amount, @Nullable String blockId,
            @Nullable String root, @Nullable String ability, @Nullable EffectSeen effect, double cost,
            @Nullable String projectile, @Nullable String costStat) {
        this(trigger, store, commandBuffer, holder, target, damage, amount, blockId, root, ability, effect, cost,
                projectile, costStat, null);
    }

    /** A moment whose cost, if any, is stamina. */
    public ProcMoment(@Nonnull ProcTrigger trigger, @Nonnull Store<EntityStore> store,
            @Nullable CommandBuffer<EntityStore> commandBuffer, @Nonnull Ref<EntityStore> holder,
            @Nullable Ref<EntityStore> target, @Nullable Damage damage, double amount, @Nullable String blockId,
            @Nullable String root, @Nullable String ability, @Nullable EffectSeen effect, double cost,
            @Nullable String projectile) {
        this(trigger, store, commandBuffer, holder, target, damage, amount, blockId, root, ability, effect, cost,
                projectile, null);
    }

    /** A moment about no projectile. */
    public ProcMoment(@Nonnull ProcTrigger trigger, @Nonnull Store<EntityStore> store,
            @Nullable CommandBuffer<EntityStore> commandBuffer, @Nonnull Ref<EntityStore> holder,
            @Nullable Ref<EntityStore> target, @Nullable Damage damage, double amount, @Nullable String blockId,
            @Nullable String root, @Nullable String ability, @Nullable EffectSeen effect, double cost) {
        this(trigger, store, commandBuffer, holder, target, damage, amount, blockId, root, ability, effect, cost,
                null);
    }

    /** A moment that costs the holder nothing. */
    public ProcMoment(@Nonnull ProcTrigger trigger, @Nonnull Store<EntityStore> store,
            @Nullable CommandBuffer<EntityStore> commandBuffer, @Nonnull Ref<EntityStore> holder,
            @Nullable Ref<EntityStore> target, @Nullable Damage damage, double amount, @Nullable String blockId,
            @Nullable String root, @Nullable String ability, @Nullable EffectSeen effect) {
        this(trigger, store, commandBuffer, holder, target, damage, amount, blockId, root, ability, effect, 0.0);
    }

    /** A moment that names no move and no effect, and costs the holder nothing. */
    public ProcMoment(@Nonnull ProcTrigger trigger, @Nonnull Store<EntityStore> store,
            @Nullable CommandBuffer<EntityStore> commandBuffer, @Nonnull Ref<EntityStore> holder,
            @Nullable Ref<EntityStore> target, @Nullable Damage damage, double amount, @Nullable String blockId) {
        this(trigger, store, commandBuffer, holder, target, damage, amount, blockId, null, null, null, 0.0);
    }

    /** Where components are read and written: the system's command buffer when there is one, else the store. */
    @Nonnull
    public ComponentAccessor<EntityStore> accessor() {
        return commandBuffer != null ? commandBuffer : store;
    }

    /**
     * Who a coming hit lands on: the ally an AllyHitIncoming is about (its target), else the holder. The one a
     * {@code Soak} protects and {@code LeavesUnder} reads.
     */
    @Nullable
    Ref<EntityStore> struck() {
        return trigger == ProcTrigger.ALLY_HIT_INCOMING ? target : holder;
    }

    /**
     * The hit the holder dealt on this moment (one that carries a hit the holder landed: Hit, Crit, SprintHit,
     * Finisher), or null: what a hit-aware {@code Holder} condition and a bound grant's hit term are asked on.
     */
    @Nullable
    Damage dealt() {
        return trigger.struck() && !trigger.taken() && trigger != ProcTrigger.COMPANION_HIT ? damage : null;
    }

    /**
     * Who struck the moment's hit: its target on a hit the holder took, the creature on a CompanionHit (the hit's own
     * source: a companion's hit is its own, never the holder's), else the holder.
     */
    @Nullable
    Ref<EntityStore> attacker() {
        if (trigger.taken()) {
            return target;
        }
        if (trigger == ProcTrigger.COMPANION_HIT) {
            return damage != null && damage.getSource() instanceof Damage.EntitySource source ? source.getRef() : null;
        }
        return holder;
    }

    /**
     * What the moment cost the holder from the pool {@code stat} names: {@code cost} when the moment's own pool is that
     * stat (any case; a moment naming none pays from {@value #STAMINA}), else 0. So a give-back reads only what was
     * spent from the pool it gives to: a cast paid in health gives no stamina back.
     */
    public double costIn(@Nullable String stat) {
        if (stat == null || stat.isBlank() || !(cost > 0.0)) {
            return 0.0;
        }
        String pool = costStat == null || costStat.isBlank() ? STAMINA : costStat.trim();
        return pool.equalsIgnoreCase(stat.trim()) ? cost : 0.0;
    }

    /** The same moment about {@code other} (the target a proc sought, or one foe of an area). */
    @Nonnull
    ProcMoment about(@Nullable Ref<EntityStore> other) {
        return new ProcMoment(trigger, store, commandBuffer, holder, other, damage, amount, blockId, root, ability,
                effect, cost, projectile, costStat, thrown, subjectId, spot, care);
    }
}
