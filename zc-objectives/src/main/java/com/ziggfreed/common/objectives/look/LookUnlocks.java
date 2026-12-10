package com.ziggfreed.common.objectives.look;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.entity.look.ZigLookComponent;
import com.ziggfreed.common.event.NativeEventSeam;
import com.ziggfreed.common.objectives.title.TitleUnlocks;
import com.ziggfreed.common.playerdata.PlayerRecords;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.subject.PlayerRefSubjectHandle;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.util.SafeLog;

/**
 * The ONE write path onto a player's looks ({@link ZigLookComponent}): unlock, revoke, wear one, take it off, and read
 * back. The {@code Look} reward kind, every {@code /ziglook} verb, the login pass and the picker come through here, so a
 * change is announced the same way whoever made it: zc-core's saved-record event ({@link PlayerRecords#changed}, which a
 * consumer keeping player data outside the engine's save writes from) and then one native event
 * ({@link ZigLookChangedEvent}). A write that changed nothing announces nothing.
 *
 * <p>Nothing here draws a look: its held effect reads the record live through the {@code ziggfreedcommon:look_worn}
 * factor ({@link LookFactors}), so a write shows within the held-effect pass's next beat and a restored record needs no
 * hook. A new look is worn at once while the owner's {@code $AutoWear} is on, the player wears none, and the look is on
 * offer and asks nothing of a player wearing it; either way one notice names it and says where to wear it.
 * <b>World thread</b>, like every component write.
 */
public final class LookUnlocks {

    /** What a write did, and whether it was a REAL change (the only kind announced). Grows only by appending. */
    public enum Outcome {

        /** The look was not owned and is now. Announced, with a notice. */
        UNLOCKED(true),

        /** The player already owned it; nothing changed. */
        ALREADY_UNLOCKED(false),

        /** The look was owned and is gone, and no longer worn. Announced. */
        REVOKED(true),

        /** The player never owned it (a revoke, or wearing a look they do not own). */
        NOT_UNLOCKED(false),

        /** The player wears this look now. Announced. */
        WORN(true),

        /** The player already wore it; nothing changed. */
        ALREADY_WORN(false),

        /** The player wears no look now. Announced. */
        TAKEN_OFF(true),

        /** The player wore no look; nothing changed. */
        NONE_WORN(false),

        /** The look's {@code Requires} does not let this player wear it now; nothing changed. */
        LOCKED(false),

        /** The id is blank or carries a character the save format reserves; nothing was written. */
        REFUSED(false),

        /** The player carries no look record (registration failed, or not attached). */
        NO_RECORD(false);

        private final boolean changed;

        Outcome(boolean changed) {
            this.changed = changed;
        }

        /** True for the four outcomes that changed the record, which are the four announced. */
        public boolean changed() {
            return changed;
        }
    }

    private static final NativeEventSeam EVENTS = new NativeEventSeam("[look]");

    private LookUnlocks() {
    }

    /** Route every look event through {@code publisher} instead of the engine bus; null restores the bus. For a test. */
    public static void publishTo(@Nullable NativeEventSeam.Publisher publisher) {
        EVENTS.publishTo(publisher);
    }

    /** Unlock {@code lookId}; one the player already owns is a successful no-op. */
    @Nonnull
    public static Outcome unlock(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nullable String lookId) {
        return write(peek(store, ref), subjectOf(playerRef), lookId, true);
    }

    /** Take {@code lookId} away (and off, if worn); one they never owned is a no-op. */
    @Nonnull
    public static Outcome revoke(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nullable String lookId) {
        return write(peek(store, ref), subjectOf(playerRef), lookId, false);
    }

    /**
     * Wear {@code lookId}, which must be owned, and whose {@code Requires} (what of it is asked of a player choosing it)
     * must let them; {@link Outcome#LOCKED} when it does not.
     */
    @Nonnull
    public static Outcome wear(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nullable String lookId) {
        String id = usable(lookId);
        if (id != null && !mayWear(store, ref, id)) {
            return Outcome.LOCKED;
        }
        return wearWrite(peek(store, ref), subjectOf(playerRef), lookId);
    }

    /** Wear no look. */
    @Nonnull
    public static Outcome takeOff(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef) {
        return takeOffWrite(peek(store, ref), subjectOf(playerRef));
    }

    /** True when the player owns {@code lookId} (any case); false for no record. */
    public static boolean owns(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nullable String lookId) {
        ZigLookComponent looks = peek(store, ref);
        return looks != null && looks.owns(lookId);
    }

    /** Every look the player owns, sorted, lower-cased; empty when they carry no record. */
    @Nonnull
    public static List<String> owned(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        return ownedOf(peek(store, ref));
    }

    /** The look the player wears, lower-cased, or null for none or no record. */
    @Nullable
    public static String worn(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        ZigLookComponent looks = peek(store, ref);
        return looks == null ? null : looks.wornLook();
    }

    /** The player's record, or null when the type never registered or this entity carries none. */
    @Nullable
    public static ZigLookComponent peek(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        return ZigLookComponent.TYPE == null ? null : store.getComponent(ref, ZigLookComponent.TYPE);
    }

    // ==================== the writes themselves (a test drives these directly) ====================

    @Nonnull
    static Outcome write(@Nullable ZigLookComponent looks, @Nonnull Subject who, @Nullable String lookId,
            boolean unlock) {
        if (looks == null) {
            return Outcome.NO_RECORD;
        }
        String id = usable(lookId);
        if (id == null) {
            return Outcome.REFUSED;
        }
        boolean done = unlock ? looks.unlock(id) : looks.revoke(id);
        if (!done) {
            return unlock ? Outcome.ALREADY_UNLOCKED : Outcome.NOT_UNLOCKED;
        }
        Outcome outcome = unlock ? Outcome.UNLOCKED : Outcome.REVOKED;
        changed(looks, who, id, outcome);
        if (unlock) {
            boolean wornNow = autoWear(looks, who, id);
            LookText.announceUnlocked(who, id, wornNow);
        }
        return outcome;
    }

    /**
     * A new look is put on while the owner leaves {@code $AutoWear} on, the player wears none, and the look is on offer
     * and asks nothing of a player wearing it, through the ordinary path. True when it was put on. Guarded whole: it
     * must never undo the unlock.
     */
    private static boolean autoWear(@Nonnull ZigLookComponent looks, @Nonnull Subject who, @Nonnull String lookId) {
        try {
            if (!LookOwnerLayers.autoWear() || looks.wornLook() != null) {
                return false;
            }
            LookAsset look = LookConfig.getInstance().shown(lookId);
            if (look == null || look.chooseGate() != null) {
                // Not on offer, or a look the player has to meet something to wear: it waits for them to choose it.
                return false;
            }
            return wearWrite(looks, who, lookId) == Outcome.WORN;
        } catch (Throwable t) {
            SafeLog.warn("[look] '" + lookId + "' could not be put on after its unlock: " + t.getMessage());
            return false;
        }
    }

    @Nonnull
    static Outcome wearWrite(@Nullable ZigLookComponent looks, @Nonnull Subject who, @Nullable String lookId) {
        if (looks == null) {
            return Outcome.NO_RECORD;
        }
        String id = usable(lookId);
        if (id == null) {
            return Outcome.REFUSED;
        }
        if (!looks.owns(id)) {
            return Outcome.NOT_UNLOCKED;
        }
        if (!looks.wear(id)) {
            return Outcome.ALREADY_WORN;
        }
        changed(looks, who, id, Outcome.WORN);
        return Outcome.WORN;
    }

    @Nonnull
    static Outcome takeOffWrite(@Nullable ZigLookComponent looks, @Nonnull Subject who) {
        if (looks == null) {
            return Outcome.NO_RECORD;
        }
        String was = looks.wornLook();
        if (was == null || !looks.takeOff()) {
            return Outcome.NONE_WORN;
        }
        changed(looks, who, was, Outcome.TAKEN_OFF);
        return Outcome.TAKEN_OFF;
    }

    @Nonnull
    static List<String> ownedOf(@Nullable ZigLookComponent looks) {
        if (looks == null || looks.owned().isEmpty()) {
            return List.of();
        }
        List<String> ids = new ArrayList<>(looks.owned());
        Collections.sort(ids);
        return ids;
    }

    /**
     * A real change: the saved-record event first (a consumer's database writes the record from it), then the look's
     * own native event for anyone reacting to the look itself.
     */
    private static void changed(@Nonnull ZigLookComponent looks, @Nonnull Subject who, @Nonnull String lookId,
            @Nonnull Outcome change) {
        PlayerRecords.changed(who.id(), ZigLookComponent.REGISTRY_ID);
        String worn = looks.wornLook();
        EVENTS.fire("ZigLookChanged", ZigLookChangedEvent.class,
                () -> new ZigLookChangedEvent(who.id(), liveRef(who), lookId, change, worn));
    }

    @Nonnull
    private static PlayerRef liveRef(@Nonnull Subject who) {
        PlayerRef playerRef = who.handleAs(PlayerRef.class);
        if (playerRef == null) {
            throw new IllegalStateException("the subject '" + who.name()
                    + "' carries no live player reference, so the look change cannot be announced");
        }
        return playerRef;
    }

    /**
     * May the player wear {@code lookId}: what of its {@code Requires} is asked of a player choosing it lets them through
     * (nothing asked always does). An unknown look asks nothing here; the write answers for it.
     */
    private static boolean mayWear(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull String lookId) {
        LookAsset look = LookConfig.getInstance().resolve(lookId);
        GateSpec gate = look == null ? null : look.chooseGate();
        if (gate == null) {
            return true;
        }
        try {
            Subject subject = ProgressionRuntime.subjects().achievementSubject(store, ref);
            return subject != null && StoreGates.passes(gate, GateQuery.of(subject));
        } catch (Throwable t) {
            SafeLog.fine("[look] what '" + lookId + "' asks could not be read: " + t.getMessage());
            return false;
        }
    }

    /** A look id this write path can hold: the title write path's one rule ({@link TitleUnlocks#usable}). */
    @Nullable
    static String usable(@Nullable String lookId) {
        return TitleUnlocks.usable(lookId);
    }

    @Nonnull
    private static Subject subjectOf(@Nonnull PlayerRef playerRef) {
        return PlayerRefSubjectHandle.subjectFor(playerRef, playerRef.getUsername());
    }
}
