package com.ziggfreed.common.cast;

import java.util.function.BiConsumer;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * An armed slot's on-hit payload that is also handed the hit it lands on. Arm it wherever {@link ArmedStateStore}
 * takes a plain {@code BiConsumer}; the consumer of the arm lands it with {@link ArmedStateStore.ArmedState#land}.
 *
 * <p>The payload runs while the hit is still being built, so {@code hit}'s amount is not final yet: keep the reference
 * and read it once the hit has landed (a chain the payload queues runs after it).
 */
@FunctionalInterface
public interface ArmedOnHit extends BiConsumer<Store<EntityStore>, Ref<EntityStore>> {

    /** Runs the payload on {@code target}; {@code hit} is null when the arm was landed without one. */
    void land(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> target, @Nullable Damage hit);

    @Override
    default void accept(Store<EntityStore> store, Ref<EntityStore> target) {
        land(store, target, null);
    }

    /** Runs {@code payload}, handing it {@code hit} when it takes one. */
    static void land(@Nonnull BiConsumer<Store<EntityStore>, Ref<EntityStore>> payload,
            @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> target, @Nullable Damage hit) {
        if (payload instanceof ArmedOnHit armed) {
            armed.land(store, target, hit);
        } else {
            payload.accept(store, target);
        }
    }

    /** {@code first} then {@code second}, the hit handed to each that takes one; {@code second} for no first. */
    @Nonnull
    static BiConsumer<Store<EntityStore>, Ref<EntityStore>> chain(
            @Nullable BiConsumer<Store<EntityStore>, Ref<EntityStore>> first,
            @Nonnull BiConsumer<Store<EntityStore>, Ref<EntityStore>> second) {
        if (first == null) {
            return second;
        }
        ArmedOnHit both = (store, target, hit) -> {
            land(first, store, target, hit);
            land(second, store, target, hit);
        };
        return both;
    }
}
