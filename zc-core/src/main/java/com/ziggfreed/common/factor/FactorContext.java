package com.ziggfreed.common.factor;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3i;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * The immutable question a {@link FactorProvider} is asked: everything a resolver might need to
 * turn a namespaced factor id into a number, with EVERY leaf independently nullable so a caller
 * supplies only what its own evaluation site actually has.
 *
 * <p><b>Field-additive by design.</b> A new leaf is a new nullable field plus a builder method,
 * so a provider written against an older shape keeps compiling and keeps working - which is what
 * lets one vocabulary serve evaluation sites as different as an NPC placement sweep (no subject,
 * no store) and a dialogue option check (both).
 *
 * <p>The leaves are orthogonal, never a mode:
 * <ul>
 *   <li>{@link #param()} - the authored argument beside the factor id, interpreted only by the
 *       provider that owns the id.</li>
 *   <li>{@link #world()} - the world the question is being asked in.</li>
 *   <li>{@link #store()} / {@link #subject()} - the entity the question is ABOUT (usually the
 *       acting player) and the store to read it through. <b>Live world-thread context, valid
 *       ONLY synchronously during the {@code resolve} call</b>; a provider that defers work must
 *       capture plain values and re-resolve later.</li>
 *   <li>{@link #target()} - the OTHER entity in the moment, the one it happened TO (the mob that
 *       just died, the entity that was hit). Read through the same {@link #store()}.</li>
 *   <li>{@link #item()} - the ITEM the question is about, when the moment has one that is not
 *       simply whatever the subject holds: the piece placed on a work surface, the stack a recipe
 *       consumed, the reward being rolled. A plain value rather than a live handle, so unlike the
 *       entity leaves it stays readable after the moment that supplied it.</li>
 *   <li>{@link #held()} - the stack standing in for the subject's HAND, when the moment knows what
 *       was held better than a live read of the hand would (a use the engine is about to refuse, a
 *       work session holding a snapshot). The held readings read it first, then the live hand.</li>
 *   <li>{@link #blockId()} - the block type the moment is about (the block being broken or used),
 *       as its asset id.</li>
 *   <li>{@link #blockPos()} - where that block is, in {@link #world()}, when the moment names a place
 *       (a block broken, a crop harvested): a plain copied value, so a reading about the block's
 *       surroundings (the tree a broken log belongs to) can look there.</li>
 *   <li>{@link #payload()} - an opaque consumer extension, so a consumer can carry its own
 *       evaluation subject (a placement id, a session handle) without this class learning that
 *       domain.</li>
 * </ul>
 */
public final class FactorContext {

    @Nullable private final String param;
    @Nullable private final World world;
    @Nullable private final Store<EntityStore> store;
    @Nullable private final Ref<EntityStore> subject;
    @Nullable private final Ref<EntityStore> target;
    @Nullable private final ItemStack item;
    @Nullable private final ItemStack held;
    @Nullable private final String blockId;
    @Nullable private final Vector3i blockPos;
    @Nullable private final Object payload;

    private FactorContext(@Nonnull Builder b) {
        this.param = b.param;
        this.world = b.world;
        this.store = b.store;
        this.subject = b.subject;
        this.target = b.target;
        this.item = b.item;
        this.held = b.held;
        this.blockId = b.blockId;
        this.blockPos = b.blockPos;
        this.payload = b.payload;
    }

    /** The authored argument beside the factor id; opaque to everything but the id's owner. */
    @Nullable
    public String param() {
        return param;
    }

    /** The world the question is being asked in, when the call site has one. */
    @Nullable
    public World world() {
        return world;
    }

    /** The store {@link #subject()} is read through. World-thread only, never retained. */
    @Nullable
    public Store<EntityStore> store() {
        return store;
    }

    /** The entity the question is ABOUT. World-thread only, never retained. */
    @Nullable
    public Ref<EntityStore> subject() {
        return subject;
    }

    /**
     * The entity the moment happened TO, read through the same {@link #store()}: the mob that was
     * killed, the entity that took the hit. World-thread only, never retained.
     *
     * <p>It is a SECOND entity leaf rather than a re-use of {@link #subject()} because a factor
     * has to be able to say which side of the moment it is asking about - "how rare is the mob that
     * died" and "how lucky is the player who killed it" are both readings of one kill, and a single
     * entity leaf would force a provider to guess. Absent (null) is the ordinary case: a block
     * break, a placement sweep and a dialogue line have no second entity, so a provider that needs
     * one answers null there and every gate on it stays shut, which is the vocabulary's standing
     * rule rather than a special case.
     */
    @Nullable
    public Ref<EntityStore> target() {
        return target;
    }

    /**
     * The item the moment is ABOUT, or null when the call site has none.
     *
     * <p>It is its own leaf, never a reading of {@link #subject()}'s hand, because the two are
     * different questions that one moment can ask at once: a player working a bench holds a tool
     * while the piece on the bench is something else entirely, and "how good is the tool" and "how
     * good is the piece" are both fair things for a formula to weigh. The held-hand readings keep
     * reading the hand; the item readings read this leaf and answer null where it is absent, so a
     * gate on an item a moment does not have stays shut.
     */
    @Nullable
    public ItemStack item() {
        return item;
    }

    /** True when {@link #item()} carries a real, non-empty stack. */
    public boolean hasItem() {
        return item != null && !ItemStack.isEmpty(item);
    }

    /**
     * The stack standing in for the subject's hand, or null when the moment supplied none and the
     * held readings read the live hand. A plain value, like {@link #item()}.
     */
    @Nullable
    public ItemStack held() {
        return held;
    }

    /** The block type the moment is about, as its asset id, or null when it has none. */
    @Nullable
    public String blockId() {
        return blockId;
    }

    /**
     * Where the block {@link #blockId()} names is, in {@link #world()}, or null when the moment names no place. A
     * copy: changing it changes nothing here.
     */
    @Nullable
    public Vector3i blockPos() {
        return blockPos == null ? null : new Vector3i(blockPos);
    }

    /** The consumer's own opaque extension value, or null when the call site supplied none. */
    @Nullable
    public Object payload() {
        return payload;
    }

    /** {@link #payload()} narrowed to {@code type}, or null when it is absent or another type. */
    @Nullable
    public <T> T payload(@Nonnull Class<T> type) {
        return type.isInstance(payload) ? type.cast(payload) : null;
    }

    /** True when a live store AND a valid subject are both present, i.e. an entity read can run. */
    public boolean hasLiveSubject() {
        return store != null && subject != null && subject.isValid();
    }

    /** True when a live store AND a valid target are both present, i.e. a target read can run. */
    public boolean hasLiveTarget() {
        return store != null && target != null && target.isValid();
    }

    /**
     * This same question re-scoped to {@code param}, every other leaf carried over unchanged.
     *
     * <p>Every evaluator that walks a LIST of authored entries needs exactly this: each entry
     * carries its own {@code Param} beside the same factor id, so the context handed to the
     * provider has to be rebuilt per entry rather than reused. {@link FactorConditions} does it per
     * condition and {@link FactorFormula} per term, both through here, so "a term's Param wins over
     * the caller's" means one thing everywhere.
     */
    @Nonnull
    public FactorContext withParam(@Nullable String param) {
        return toBuilder().param(param).build();
    }

    /** A builder carrying every leaf of this question, for a caller that re-scopes one or two of them. */
    @Nonnull
    public Builder toBuilder() {
        return builder()
                .param(param)
                .world(world)
                .store(store)
                .subject(subject)
                .target(target)
                .item(item)
                .held(held)
                .blockId(blockId)
                .blockPos(blockPos)
                .payload(payload);
    }

    @Nonnull
    public static Builder builder() {
        return new Builder();
    }

    /**
     * The question a formula or gate is answered against: which entity it is ABOUT. Both handles
     * are live and valid only for the call that supplied them, so build one per moment and discard
     * it. Every leaf is guarded the same way: a null store is simply not set, and a null or
     * invalid ref is dropped rather than carried, so a provider only ever sees a subject it can
     * actually read.
     */
    @Nonnull
    public static FactorContext about(@Nullable Store<EntityStore> store,
            @Nullable Ref<EntityStore> subject) {
        return about(store, subject, null);
    }

    /**
     * The same question, for a moment that has TWO entities in it: the one acting and the one it
     * happened to. A kill is the plain case - the killer is the subject a luck or reward formula
     * reads, and the victim is the target a formula about the mob itself reads. Pass a null target
     * for a moment that has none; a factor asking about it then answers with nothing, which shuts
     * a gate and contributes zero to a sum.
     */
    @Nonnull
    public static FactorContext about(@Nullable Store<EntityStore> store,
            @Nullable Ref<EntityStore> subject, @Nullable Ref<EntityStore> target) {
        Builder ctx = builder();
        if (store != null) {
            ctx.store(store);
        }
        if (subject != null && subject.isValid()) {
            ctx.subject(subject);
        }
        if (target != null && target.isValid()) {
            ctx.target(target);
        }
        return ctx.build();
    }

    /** Fluent builder; every leaf is optional, and an unset one simply reads null. */
    public static final class Builder {

        @Nullable private String param;
        @Nullable private World world;
        @Nullable private Store<EntityStore> store;
        @Nullable private Ref<EntityStore> subject;
        @Nullable private Ref<EntityStore> target;
        @Nullable private ItemStack item;
        @Nullable private ItemStack held;
        @Nullable private String blockId;
        @Nullable private Vector3i blockPos;
        @Nullable private Object payload;

        private Builder() {
        }

        @Nonnull
        public Builder param(@Nullable String param) {
            this.param = param;
            return this;
        }

        @Nonnull
        public Builder world(@Nullable World world) {
            this.world = world;
            return this;
        }

        @Nonnull
        public Builder store(@Nullable Store<EntityStore> store) {
            this.store = store;
            return this;
        }

        @Nonnull
        public Builder subject(@Nullable Ref<EntityStore> subject) {
            this.subject = subject;
            return this;
        }

        /** The entity the moment happened TO (the victim), read through the same store. */
        @Nonnull
        public Builder target(@Nullable Ref<EntityStore> target) {
            this.target = target;
            return this;
        }

        /** The item the moment is about (a placed piece, a consumed stack), independent of the hand. */
        @Nonnull
        public Builder item(@Nullable ItemStack item) {
            this.item = item;
            return this;
        }

        /** The stack standing in for the subject's hand; the held readings read it before the live hand. */
        @Nonnull
        public Builder held(@Nullable ItemStack held) {
            this.held = held;
            return this;
        }

        /** The block type the moment is about, as its asset id. */
        @Nonnull
        public Builder blockId(@Nullable String blockId) {
            this.blockId = blockId;
            return this;
        }

        /** Where the moment's block is, in the question's world; copied, so the caller may reuse its vector. */
        @Nonnull
        public Builder blockPos(@Nullable Vector3i blockPos) {
            this.blockPos = blockPos == null ? null : new Vector3i(blockPos);
            return this;
        }

        @Nonnull
        public Builder payload(@Nullable Object payload) {
            this.payload = payload;
            return this;
        }

        @Nonnull
        public FactorContext build() {
            return new FactorContext(this);
        }
    }
}
