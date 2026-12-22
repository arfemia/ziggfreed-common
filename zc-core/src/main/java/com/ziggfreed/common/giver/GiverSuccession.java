package com.ziggfreed.common.giver;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * Who stands in for a character on this server right now, for one subject: the seam that lets one character take over
 * what another gave out, a trainer teaching a skill another trainer taught until this one stood. Content names its
 * giver once ({@code Npc.ViewId} on a quest) and, where it can be taken over, the subject it is about
 * ({@code Npc.Subject}, a track id); every surface that reads the giver asks {@link #resolve} instead of reading the
 * authored id, so the quest, the journal, the offer markers and every line that names the giver agree.
 *
 * <p>This module cannot see placements, so the seam ships answering "nobody stands in": the authored giver is the
 * giver, as it has always been. The library's trainer bootstrap fills it with the placement store's answer (a trainer
 * placement whose {@code Trainer.Takes} names the giver's character and the subject, while it teaches).
 */
@Internal
public final class GiverSuccession {

    /** What the library's trainer wiring answers. */
    public interface Reader {

        /**
         * The id of the character standing in for {@code npcId} on {@code subject} now, or null when none does. Any
         * thread; never slow.
         */
        @Nullable
        String standingIn(@Nonnull String npcId, @Nonnull String subject);

        /** The name of the character {@code npcId} (a primary id), or null when none can be read. */
        @Nullable
        Message nameOf(@Nonnull String npcId);

        /** Whether the character {@code npcId} stands on this server; unanswered, every named one does. */
        default boolean stands(@Nonnull String npcId) {
            return true;
        }
    }

    private static volatile Reader reader;

    private static final AtomicBoolean FALLBACK_REPORTED = new AtomicBoolean();

    private GiverSuccession() {
    }

    /** Answer with {@code answer}; null puts back the default, nobody stands in. */
    public static void install(@Nullable Reader answer) {
        reader = answer;
    }

    /**
     * The character that gives what {@code npcId} authored for {@code subject}: whoever stands in for it now, else
     * {@code npcId} itself. A blank subject, a blank id or a reading that throws answers the authored id.
     */
    @Nullable
    public static String resolve(@Nullable String npcId, @Nullable String subject) {
        if (npcId == null || npcId.isBlank() || subject == null || subject.isBlank()) {
            return npcId;
        }
        Reader answer = reader;
        if (answer == null) {
            if (FALLBACK_REPORTED.compareAndSet(false, true)) {
                SafeLog.info("[giver] no trainer reader is installed, so every quest is given by the character it "
                        + "names");
            }
            return npcId;
        }
        try {
            String standing = answer.standingIn(npcId.trim(), subject.trim().toLowerCase(Locale.ROOT));
            return standing == null || standing.isBlank() ? npcId : standing;
        } catch (Throwable t) {
            SafeLog.fine("[giver] could not read who stands in for '" + npcId + "': " + t.getMessage());
            return npcId;
        }
    }

    /**
     * Whether the character {@code npcId} stands on this server, for a line sending a player to them: false for a blank
     * id, true with no reader installed or when the reading throws.
     */
    public static boolean stands(@Nullable String npcId) {
        if (npcId == null || npcId.isBlank()) {
            return false;
        }
        Reader answer = reader;
        try {
            return answer == null || answer.stands(npcId.trim());
        } catch (Throwable t) {
            SafeLog.fine("[giver] could not read whether '" + npcId + "' stands: " + t.getMessage());
            return true;
        }
    }

    /** The name of {@code npcId}, or null when none can be read (the caller falls back to the convention key). */
    @Nullable
    public static Message nameOf(@Nullable String npcId) {
        Reader answer = reader;
        if (answer == null || npcId == null || npcId.isBlank()) {
            return null;
        }
        try {
            return answer.nameOf(npcId.trim());
        } catch (Throwable t) {
            SafeLog.fine("[giver] could not read a character's name: " + t.getMessage());
            return null;
        }
    }
}
