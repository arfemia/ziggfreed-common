package com.ziggfreed.common.objectives.producer;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.track.source.VictimPayload;

/**
 * What rides with an {@code ANIMAL_CARE} moment beyond its Target and Qualifier: the animal cared for, so a track
 * source's {@code Diminish} keyed by {@code Victim} counts each animal apart (one cow fed again and again pays less,
 * a herd fed once each pays in full).
 *
 * @param animalRef the animal cared for
 */
public record AnimalCarePayload(@Nonnull Ref<EntityStore> animalRef) implements VictimPayload {

    @Nullable
    @Override
    public Ref<EntityStore> victimRef() {
        return animalRef;
    }

    /** An animal is never a player, so the player-hit rule never stops a care. */
    @Override
    public boolean underPlayerHitRule() {
        return false;
    }
}
