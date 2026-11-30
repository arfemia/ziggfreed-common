package com.ziggfreed.common.objectives.title;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.entity.title.ActiveTitles;
import com.ziggfreed.common.entity.title.ZigMarkComponent;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.playerdata.PlayerRecords;
import com.ziggfreed.common.playerdata.ZigPlayerRecordsRestoredEvent;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.progress.runtime.ProgressionRuntime;
import com.ziggfreed.common.subject.Subject;
import com.ziggfreed.common.ui.name.PlayerNameplates;
import com.ziggfreed.common.util.SafeLog;

/**
 * The ONE write path onto a player's marks ({@link ZigMarkComponent}): unlock, revoke, show one, show none, and read
 * back. The {@code Mark} reward kind, every {@code /zigmark} verb, the login pass and the picker come through here, so
 * a change is announced the same way whoever made it: the process-wide record ({@link ActiveTitles}) refreshed, one
 * native event ({@link ZigMarkChangedEvent}), the nameplate written again, and for a new mark one notice that names
 * where to choose it. A write that changed nothing announces nothing; one that changed only the saved Show none choice
 * fires the saved-record event alone, so a store keeping the record outside the engine's save writes it.
 *
 * <p>A mark lands the moment it is earned, as a title does (R1235 widened to marks: the same kind of thing beside a
 * name), and a new one shows itself while the owner's {@code $Show.AutoShow} is on, the player shows none and never
 * chose to show none, and the mark is on offer. <b>World thread</b>, like every component write.
 */
public final class MarkUnlocks {

    /** What a write did, and whether it was a REAL change (the only kind announced). Grows only by appending. */
    public enum Outcome {

        /** The mark was not held and is now. Announced, with a notice. */
        UNLOCKED(true),

        /** The player already held it; nothing changed. */
        ALREADY_UNLOCKED(false),

        /** The mark was held and is gone, and no longer shown. Announced. */
        REVOKED(true),

        /** The player never held it (a revoke, or showing a mark they do not hold). */
        NOT_UNLOCKED(false),

        /** The player shows this mark now. Announced. */
        SHOWN(true),

        /** The player already showed it; nothing changed. */
        ALREADY_SHOWN(false),

        /** The player shows no mark now. Announced. */
        HIDDEN(true),

        /** The player showed no mark; nothing changed. */
        NONE_SHOWN(false),

        /** The mark's {@code Requires} does not let this player show it now; nothing changed. */
        LOCKED(false),

        /** The id is blank or carries a character the save format reserves; nothing was written. */
        REFUSED(false),

        /** The player carries no mark record (registration failed, or not attached). */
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

    private MarkUnlocks() {
    }

    /** Unlock {@code markId}; one the player already holds is a successful no-op. */
    @Nonnull
    public static Outcome unlock(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nullable String markId) {
        return replated(store, ref, write(peek(store, ref), subjectOf(playerRef), markId, true));
    }

    /** Take {@code markId} away (and stop showing it); one they never held is a no-op. */
    @Nonnull
    public static Outcome revoke(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nullable String markId) {
        return replated(store, ref, write(peek(store, ref), subjectOf(playerRef), markId, false));
    }

    /**
     * Show {@code markId}, which must be held, and whose {@code Requires} (what of it is asked of a player choosing it)
     * must let them; {@link Outcome#LOCKED} when it does not.
     */
    @Nonnull
    public static Outcome show(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef, @Nullable String markId) {
        String id = usable(markId);
        if (id != null && !mayChoose(store, ref, id)) {
            return Outcome.LOCKED;
        }
        return replated(store, ref, showWrite(peek(store, ref), subjectOf(playerRef), markId));
    }

    /** Show no mark. */
    @Nonnull
    public static Outcome showNone(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull PlayerRef playerRef) {
        return replated(store, ref, showNoneWrite(peek(store, ref), subjectOf(playerRef)));
    }

    /** Every mark the player holds, sorted; empty when they carry no record. */
    @Nonnull
    public static List<String> held(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        return heldOf(peek(store, ref));
    }

    /** The mark the player shows, or null for none or no record. */
    @Nullable
    public static String shown(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        ZigMarkComponent marks = peek(store, ref);
        return marks == null ? null : marks.shownMark();
    }

    /** The player's record, or null when the type never registered or this entity carries none. */
    @Nullable
    public static ZigMarkComponent peek(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref) {
        return ZigMarkComponent.TYPE == null ? null : store.getComponent(ref, ZigMarkComponent.TYPE);
    }

    /**
     * A store outside the engine's save put a player's mark record in place (a consumer's database at a world entry),
     * after the record seeded the process-wide one: write their nameplate again from it. Registered LATE, so the
     * record's own restore hook has run. On the player's world thread, as the event is fired.
     */
    public static void onRecordsRestored(@Nonnull ZigPlayerRecordsRestoredEvent event) {
        try {
            if (!event.restored(ZigMarkComponent.REGISTRY_ID)) {
                return;
            }
            Ref<EntityStore> ref = PlayerAccess.liveRef(event.playerId());
            if (ref != null && ref.isValid()) {
                PlayerNameplates.apply(ref.getStore(), ref);
            }
        } catch (Throwable t) {
            SafeLog.warn("[mark] a restored mark record could not reach the nameplate: " + t.getMessage());
        }
    }

    // ==================== the writes themselves (a test drives these directly) ====================

    @Nonnull
    static Outcome write(@Nullable ZigMarkComponent marks, @Nonnull Subject who, @Nullable String markId,
            boolean unlock) {
        if (marks == null) {
            return Outcome.NO_RECORD;
        }
        String id = usable(markId);
        if (id == null) {
            return Outcome.REFUSED;
        }
        boolean done = unlock ? marks.unlock(id) : marks.revoke(id);
        if (!done) {
            return unlock ? Outcome.ALREADY_UNLOCKED : Outcome.NOT_UNLOCKED;
        }
        Outcome outcome = unlock ? Outcome.UNLOCKED : Outcome.REVOKED;
        changed(marks, who, id, outcome);
        if (unlock) {
            MarkText.announceUnlocked(who, id);
            autoShow(marks, who, id);
        }
        return outcome;
    }

    /**
     * A new mark shows itself while the owner leaves {@code $Show.AutoShow} on, the player shows none and never chose
     * to show none, and the mark is on offer, through the ordinary path. Guarded whole: it must never undo the unlock.
     */
    private static void autoShow(@Nonnull ZigMarkComponent marks, @Nonnull Subject who, @Nonnull String markId) {
        try {
            if (!MarkOwnerLayers.autoShow() || marks.shownMark() != null || marks.choseNone()) {
                return;
            }
            MarkAsset mark = MarkConfig.getInstance().shown(markId);
            if (mark == null || mark.chooseGate() != null) {
                // Not on offer, or a mark the player has to meet something to wear: it waits for them to choose it.
                return;
            }
            showWrite(marks, who, markId);
        } catch (Throwable t) {
            SafeLog.warn("[mark] '" + markId + "' could not show itself after its unlock: " + t.getMessage());
        }
    }

    @Nonnull
    static Outcome showWrite(@Nullable ZigMarkComponent marks, @Nonnull Subject who, @Nullable String markId) {
        if (marks == null) {
            return Outcome.NO_RECORD;
        }
        String id = usable(markId);
        if (id == null) {
            return Outcome.REFUSED;
        }
        if (!marks.holds(id)) {
            return Outcome.NOT_UNLOCKED;
        }
        boolean choseNone = marks.choseNone();
        if (!marks.show(id)) {
            savedOnly(marks, who, choseNone);
            return Outcome.ALREADY_SHOWN;
        }
        changed(marks, who, id, Outcome.SHOWN);
        return Outcome.SHOWN;
    }

    @Nonnull
    static Outcome showNoneWrite(@Nullable ZigMarkComponent marks, @Nonnull Subject who) {
        if (marks == null) {
            return Outcome.NO_RECORD;
        }
        String was = marks.shownMark();
        boolean choseNone = marks.choseNone();
        boolean wasShowing = marks.showNone();
        if (was == null || !wasShowing) {
            savedOnly(marks, who, choseNone);
            return Outcome.NONE_SHOWN;
        }
        changed(marks, who, was, Outcome.HIDDEN);
        return Outcome.HIDDEN;
    }

    /** A write that changed only the saved Show none choice: the saved-record event alone, no change event. */
    private static void savedOnly(@Nonnull ZigMarkComponent marks, @Nonnull Subject who, boolean choseNoneBefore) {
        if (marks.choseNone() != choseNoneBefore) {
            PlayerRecords.changed(who.id(), ZigMarkComponent.REGISTRY_ID);
        }
    }

    @Nonnull
    static List<String> heldOf(@Nullable ZigMarkComponent marks) {
        if (marks == null || marks.held().isEmpty()) {
            return List.of();
        }
        List<String> ids = new ArrayList<>(marks.held());
        Collections.sort(ids);
        return ids;
    }

    /** A real change: refresh the record first (a listener may read it), then announce. */
    private static void changed(@Nonnull ZigMarkComponent marks, @Nonnull Subject who, @Nonnull String markId,
            @Nonnull Outcome change) {
        String shown = marks.shownMark();
        ActiveTitles.refreshMarks(who.id(), shown, marks.held());
        TitleEvents.fireMarkChanged(who, markId, change, shown);
    }

    /** After a live write that changed something, write the player's nameplate again. */
    @Nonnull
    private static Outcome replated(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull Outcome outcome) {
        if (outcome.changed()) {
            PlayerNameplates.apply(store, ref);
        }
        return outcome;
    }

    /**
     * May the player choose {@code markId}: what of its {@code Requires} is asked of a player choosing it lets them
     * through (nothing asked always does). An unknown mark asks nothing here; the write answers for it.
     */
    private static boolean mayChoose(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            @Nonnull String markId) {
        MarkAsset mark = MarkConfig.getInstance().resolve(markId);
        GateSpec gate = mark == null ? null : mark.chooseGate();
        if (gate == null) {
            return true;
        }
        try {
            Subject subject = ProgressionRuntime.subjects().achievementSubject(store, ref);
            return subject != null && StoreGates.passes(gate, GateQuery.of(subject));
        } catch (Throwable t) {
            SafeLog.fine("[mark] what '" + markId + "' asks could not be read: " + t.getMessage());
            return false;
        }
    }

    /** A mark id this write path can hold: the title write path's one rule ({@link TitleUnlocks#usable}). */
    @Nullable
    static String usable(@Nullable String markId) {
        return TitleUnlocks.usable(markId);
    }

    @Nonnull
    private static Subject subjectOf(@Nonnull PlayerRef playerRef) {
        return TitleUnlocks.subjectOf(playerRef);
    }
}
