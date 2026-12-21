package com.ziggfreed.common.track.fusion;

import java.util.List;
import java.util.Locale;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.track.TrackDef;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.track.TrackText;
import com.ziggfreed.common.track.asset.RomanNumerals;

/**
 * Every word a fusion surface says, in {@code ziggfreedcommon.fusion.lang}: a fused ability's name and line, a slot's
 * name, why a fuse, a clear or a cast was refused and what a done one did, and the line a prestige adds about the slot
 * it opens. A page, a command and a consumer's own surface all read these, so a refusal is never worded twice.
 */
public final class FusionText {

    /** The key prefix of every fusion word. */
    public static final String PREFIX = "ziggfreedcommon.fusion.";

    private FusionText() {
    }

    /** The fusion word {@code key}, its args bound. */
    @Nonnull
    public static Message line(@Nonnull String key, @Nonnull Object... args) {
        return Msg.key(PREFIX + key, args);
    }

    /** What the fused ability is called: its file's TitleKey, else "{first} and {second}". */
    @Nonnull
    public static Message name(@Nonnull Fusion fusion) {
        String key = fusion.titleKey();
        if (key != null) {
            return Msg.key(key);
        }
        FusionParts.Parts parts = FusionParts.current();
        return line("name.plain", parts.name(fusion.first()), parts.name(fusion.second()));
    }

    /** The line on what the fused ability does: its file's FlavorKey, else "{first}, then {second}". */
    @Nonnull
    public static Message description(@Nonnull Fusion fusion) {
        String key = fusion.flavorKey();
        if (key != null) {
            return Msg.key(key);
        }
        FusionParts.Parts parts = FusionParts.current();
        return line("desc.plain", parts.name(fusion.first()), parts.name(fusion.second()));
    }

    /** A slot's name: its track's name and its number as a numeral ("Climbing II"). */
    @Nonnull
    public static Message slotName(@Nonnull Fusions.Slot slot) {
        return line("slot.name", TrackText.nameOf(slot.trackId()), RomanNumerals.of(slot.number()));
    }

    /**
     * The name of the slot a saved key names ({@code <track>/<n>}), open or not, so a key bound to a slot that has
     * closed still says which; the key as written when it is no slot key.
     */
    @Nonnull
    public static Message slotName(@Nonnull String slotKey) {
        String key = TrackKey.normalize(slotKey);
        int at = key.lastIndexOf('/');
        int number = 0;
        if (at > 0 && at < key.length() - 1) {
            try {
                number = Integer.parseInt(key.substring(at + 1));
            } catch (NumberFormatException e) {
                number = 0;
            }
        }
        return number < 1 ? line("name.unknown", slotKey)
                : line("slot.name", TrackText.nameOf(key.substring(0, at)), RomanNumerals.of(number));
    }

    /** What an open slot holding nothing says, wherever it shows: "Nothing fused here yet". */
    @Nonnull
    public static Message emptySlot() {
        return line("slot.empty");
    }

    /** What a slot the player no longer has open says, wherever a key bound to it shows: "Closed for now". */
    @Nonnull
    public static Message closedSlot() {
        return line("slot.closed");
    }

    /** What a key bound to a fusion slot says it holds: the fusion's name, else the empty or the closed words. */
    @Nonnull
    public static Message keyed(@Nonnull Fusions.Keyed keyed) {
        if (!keyed.open()) {
            return closedSlot();
        }
        return keyed.fusion() == null ? emptySlot() : name(keyed.fusion());
    }

    /** Why a fuse, a clear or a cast came to {@code status} (a done one reads as done). */
    @Nonnull
    public static Message refusal(@Nonnull Fusions.Status status) {
        return line("status." + status.name().toLowerCase(Locale.ROOT));
    }

    /**
     * Why {@code result} was refused: a cast it could not pay for says what the player still lacks ("You still need
     * 12 Stamina."), anything else reads as {@link #refusal(Fusions.Status)}.
     */
    @Nonnull
    public static Message refusal(@Nonnull Fusions.Result result) {
        return result.status() == Fusions.Status.CANNOT_PAY && result.need() != null ? result.need()
                : refusal(result.status());
    }

    /** What a done fuse did: "{fusion} is in your {slot} slot." */
    @Nonnull
    public static Message fused(@Nonnull Fusion fusion, @Nonnull Fusions.Slot slot) {
        return line("done.fused", name(fusion), slotName(slot));
    }

    /** What a done clear did: "Your {slot} slot is empty." */
    @Nonnull
    public static Message cleared(@Nonnull Fusions.Slot slot) {
        return line("done.cleared", slotName(slot));
    }

    /** The line a prestige of {@code def} to rank {@code rank} adds: how many fusion slots it opens. */
    @Nonnull
    public static List<Message> prestigeLines(@Nonnull TrackDef def, int rank) {
        if (!Fusions.settings().fusionEnabled() || !def.asset().prestiges()) {
            return List.of();
        }
        int perRank = Fusions.settings().fusionSlotsPerRank();
        if (perRank <= 0) {
            return List.of();
        }
        return List.of(line("prestige.line", perRank));
    }

    /** Text for a fusion that may be absent: its name, else the id as written. */
    @Nonnull
    public static Message nameOrId(@Nullable Fusion fusion, @Nonnull String id) {
        return fusion == null ? line("name.unknown", id) : name(fusion);
    }
}
