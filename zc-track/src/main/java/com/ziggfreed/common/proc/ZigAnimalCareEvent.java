package com.ziggfreed.common.proc;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.event.IEvent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * A player cared for an animal: fed, tamed, harvested, petted or bred it ({@link AnimalCare}), as the game's own
 * livestock answered ({@link AnimalCares}) or a mod that keeps animals said ({@link Procs#animalCare}). Fired once per
 * care, after the one rule that counts one care of one animal by one player once within two seconds whoever told it,
 * so a care the game and a taming mod both report is one event. zc-objectives' {@code ANIMAL_CARE} producer turns it
 * into the moment track sources, quests and achievements hear.
 *
 * <p>Dispatched synchronously on the player's world thread, inside the system or interaction that heard the care, so a
 * listener reads and writes only that world's entities and never blocks.
 */
public final class ZigAnimalCareEvent implements IEvent<Void> {

    @Nonnull private final Store<EntityStore> store;
    @Nonnull private final Ref<EntityStore> holder;
    @Nonnull private final Ref<EntityStore> animal;
    @Nonnull private final AnimalCare care;
    @Nullable private final String roleId;

    public ZigAnimalCareEvent(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> holder,
            @Nonnull Ref<EntityStore> animal, @Nonnull AnimalCare care, @Nullable String roleId) {
        this.store = store;
        this.holder = holder;
        this.animal = animal;
        this.care = care;
        this.roleId = roleId;
    }

    /** The store the player and the animal live in. */
    @Nonnull
    public Store<EntityStore> store() {
        return store;
    }

    /** The player who cared. */
    @Nonnull
    public Ref<EntityStore> holder() {
        return holder;
    }

    /** The animal cared for. */
    @Nonnull
    public Ref<EntityStore> animal() {
        return animal;
    }

    /** What the care was. */
    @Nonnull
    public AnimalCare care() {
        return care;
    }

    /** The animal's NPC role as the care found it, or null for a creature with none. */
    @Nullable
    public String roleId() {
        return roleId;
    }
}
