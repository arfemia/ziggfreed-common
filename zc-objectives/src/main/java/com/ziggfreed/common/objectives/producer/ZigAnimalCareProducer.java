package com.ziggfreed.common.objectives.producer;

import javax.annotation.Nonnull;

import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.proc.ZigAnimalCareEvent;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * Fires {@code ANIMAL_CARE} for a player's care of an animal, off zc-track's {@link ZigAnimalCareEvent} (the one
 * announcement, already counted once whoever told it: the game's own livestock or a mod that keeps animals): the one
 * producer of the kind, so a care counts once for a track source paying XP on it, a quest and an achievement alike. A
 * consumer never dispatches the kind itself.
 *
 * <p>Target is the care, as zc-track's {@code AnimalCare} spells it ({@code Feed}, {@code Tame}, {@code Harvest},
 * {@code Pet}, {@code Breed}); Qualifier the animal's NPC role ({@code Cow}, {@code Tamed_Sheep}), so a source or a step
 * may ask for one kind of animal; amount 1. The animal rides as the {@link AnimalCarePayload}, a victim a
 * {@code Diminish} keyed by {@code Victim} counts apart. The care fires inside whatever heard it (an inventory change, the
 * holder pass, a taming mod's relay), so the moment goes out DEFERRED onto the player's world thread
 * ({@link PlayerMomentDispatch#fireDeferred}).
 */
@Internal
public final class ZigAnimalCareProducer {

    /** The objective kind this producer feeds. */
    public static final String KIND = "ANIMAL_CARE";

    private static final String LABEL = "animal-care";

    private ZigAnimalCareProducer() {
    }

    /** Listen for animals cared for. Registration only, from {@code ProgressionDefaults.install}. */
    public static void install(@Nonnull PluginBase plugin) {
        plugin.getEventRegistry().register(ZigAnimalCareEvent.class, ZigAnimalCareProducer::onCare);
    }

    /** Guarded whole: a producer that throws would take the care's other listeners down with it. */
    static void onCare(@Nonnull ZigAnimalCareEvent event) {
        try {
            if (!event.holder().isValid() || !event.animal().isValid()) {
                return;
            }
            PlayerRef player = PlayerAccess.playerRef(event.store(), event.holder());
            if (player == null) {
                return;
            }
            String role = event.roleId();
            PlayerMomentDispatch.fireDeferred(LABEL, player.getUuid(), KIND, event.care().id(),
                    role == null || role.isBlank() ? null : role, 1L, new AnimalCarePayload(event.animal()));
        } catch (Throwable t) {
            SafeLog.warn("[progression] animal care dispatch failed", t);
        }
    }
}
