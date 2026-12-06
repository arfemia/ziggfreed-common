package com.ziggfreed.common.proc;

import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

/**
 * The cares an {@link ProcTrigger#ANIMAL_CARE} moment names, a closed vocabulary: a proc's {@code Care} lists the ones
 * it answers, and zc-objectives' {@code ANIMAL_CARE} moment names one as its Target ({@link #id}). Feed, Harvest and Pet
 * come from the game's own livestock ({@link AnimalCares}: the creature taking the held food, its harvest or pet wait
 * starting) or from a mod that keeps animals ({@link Procs#animalCare}); Tame from the game's (a feeding that turned a
 * wild one tame, after its Feed) or such a mod; Breed only from such a mod, since the game breeds nothing.
 */
public enum AnimalCare {

    FEED("Feed", "The holder fed the animal (it took the food from their hand, a wild one taming on it too)"),
    HARVEST("Harvest", "The holder harvested the animal: milked, sheared or gathered from it"),
    PET("Pet", "The holder petted the animal with an empty hand"),
    BREED("Breed", "An animal of the holder's bred (a mod's breeding): one moment for each parent"),
    TAME("Tame", "The holder tamed a wild animal by feeding it (the game turned it to a tamed role on the food); its "
            + "Feed moment comes too, first");

    @Nonnull private final String id;
    @Nonnull private final String meaning;

    AnimalCare(@Nonnull String id, @Nonnull String meaning) {
        this.id = id;
        this.meaning = meaning;
    }

    /** The authored spelling. */
    @Nonnull
    public String id() {
        return id;
    }

    /** The care {@code raw} names (any case), or null when blank or unknown. */
    @Nullable
    public static AnimalCare parse(@Nullable String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String folded = raw.trim().toLowerCase(Locale.ROOT);
        for (AnimalCare care : values()) {
            if (care.id.toLowerCase(Locale.ROOT).equals(folded)) {
                return care;
            }
        }
        return null;
    }

    /** Every spelling with its meaning, alternating, for the Asset Editor's dropdown. */
    @Nonnull
    static String[] documented() {
        AnimalCare[] all = values();
        String[] out = new String[all.length * 2];
        for (int i = 0; i < all.length; i++) {
            out[i * 2] = all[i].id;
            out[i * 2 + 1] = all[i].meaning;
        }
        return out;
    }
}
