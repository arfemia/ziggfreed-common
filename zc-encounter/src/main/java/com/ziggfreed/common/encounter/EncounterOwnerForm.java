package com.ziggfreed.common.encounter;

import java.time.DateTimeException;
import java.time.Duration;
import java.util.List;

import javax.annotation.Nonnull;

import com.ziggfreed.common.encounter.asset.EncounterBindingAsset;
import com.ziggfreed.common.encounter.asset.EncounterBindingConfig;
import com.ziggfreed.common.encounter.asset.EncounterOwnerLayers;
import com.ziggfreed.common.encounter.asset.EncounterParticipationAsset;
import com.ziggfreed.common.encounter.asset.EncounterParticipationConfig;
import com.ziggfreed.common.owner.OwnerLeafChecks;
import com.ziggfreed.common.owner.OwnerFileBinding;
import com.ziggfreed.common.owner.OwnerLifts;
import com.ziggfreed.common.util.Internal;

/**
 * The bindings of the two encounter owner files an owner form writes: {@code encounters.json} (the Encounters form, a
 * row per fight a pack binds: its switch, how it grows with the party, its timers, who earns credit, its spoils chest and
 * its map marker) and {@code encounter-participation.json} (the Encounter Participation form, a row per credit rule). Each
 * is read again through the store's own owner read, the way {@code /zigencounter reload} reads it, so a change reaches the
 * next fight (one already running keeps what it began with).
 *
 * <p>The rest after a defeat is the one leaf written as text ({@code P1D}, {@code PT8H}); it is read as an ISO-8601
 * duration before anything is written, since a word the codec could not read would drop the whole entry. Any other
 * leaf is a number, a switch or a word the codec reads as typed.
 */
@Internal
public final class EncounterOwnerForm {

    /** The bindings file's id as an owner form names it: its path under {@code mods/}. */
    public static final String BINDINGS = "ziggfreedcommon/" + EncounterOwnerLayers.BINDINGS_FILE;

    /** The participation file's id as an owner form names it: its path under {@code mods/}. */
    public static final String PARTICIPATION = "ziggfreedcommon/" + EncounterOwnerLayers.PARTICIPATION_FILE;

    private EncounterOwnerForm() {
    }

    /** The binding of {@code encounters.json}, edited one fight at a time. */
    @Nonnull
    public static OwnerFileBinding bindings() {
        return OwnerLifts.keyedStore(BINDINGS,
                () -> EncounterOwnerLayers.directory().resolve(EncounterOwnerLayers.BINDINGS_FILE),
                EncounterBindingConfig.getInstance(), EncounterBindingAsset.CODEC,
                EncounterOwnerLayers::reloadBindings,
                List.of(OwnerLeafChecks.checked("Timing.Rest", EncounterOwnerForm::isDuration,
                        "is not a length of time such as P1D (a day) or PT8H (eight hours)")));
    }

    /** The binding of {@code encounter-participation.json}, edited one rule at a time. */
    @Nonnull
    public static OwnerFileBinding participation() {
        return OwnerFileBinding.keyedStore(PARTICIPATION,
                () -> EncounterOwnerLayers.directory().resolve(EncounterOwnerLayers.PARTICIPATION_FILE),
                EncounterParticipationConfig.getInstance(), EncounterParticipationAsset.CODEC,
                EncounterOwnerLayers::reloadParticipation);
    }

    /** Is {@code word} an ISO-8601 duration of nothing or more (nothing is no rest)? */
    static boolean isDuration(@Nonnull String word) {
        try {
            return !Duration.parse(word).isNegative();
        } catch (DateTimeException bad) {
            return false;
        }
    }
}
