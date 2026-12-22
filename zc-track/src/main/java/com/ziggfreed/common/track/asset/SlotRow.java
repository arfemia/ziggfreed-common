package com.ziggfreed.common.track.asset;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.track.TrackKey;
import com.ziggfreed.common.util.Internal;

/**
 * One slot row, the one shape every list of slots that open on their own condition shares: a stance's
 * {@code Slots} ({@code TrackStances}), a track's saved builds past its {@code Loadouts.Max}
 * ({@code TrackAsset.Loadouts}), and any other carrier of numbered places a player fills. A row is open while
 * its {@code Requires} holds and, when it names a {@code Pick}, while the player owns that pick; a row naming neither
 * is open from the start. How many places a carrier has is how many of its rows are open, so a third place is one
 * more row with its own condition, written by a pack or an owner's file, never a number in code.
 *
 * <pre>{@code
 * "Slots": [
 *   { "Id": "I" },
 *   { "Id": "II", "Pick": "Your_Second_Slot_Key" },
 *   { "Id": "III", "Requires": { "Factors": [ { "Factor": "ziggfreedcommon:track_level", "Param": "Your_Track", "Min": 50 } ] } }
 * ]
 * }</pre>
 *
 * <p>A row is known by its {@code Id} in a player's record and in an owner's file, so give each row an id that names a
 * lasting fact (a numeral, or what opens it; never a price or a level) and never rename it on a live server. A row with
 * no id is no row. A carrier whose places are numbered (saved builds) numbers them by the rows' order, each row the
 * next place past those every player has, and a carrier on a track lets a row's {@code Pick} write
 * {@value #TRACK_TOKEN} for that track's own id ({@link #pick(String)}), so one row on a parent track file serves every
 * track under it. A row's {@code HintKey} is the line a player reads on its place while it is closed (where its key is
 * sold, what opens it): a track page shows it on a saved build not open yet, for a row with a key only while a shop
 * sells it.
 */
@Internal
public final class SlotRow {

    /** What a row's {@code Pick} may write for the id of the track its carrier sits on. */
    public static final String TRACK_TOKEN = "{Track}";

    @Nullable protected String id;
    @Nullable protected GateSpec requires;
    @Nullable protected String pick;
    @Nullable protected String hintKey;

    public static final BuilderCodec<SlotRow> CODEC = BuilderCodec.builder(SlotRow.class, SlotRow::new)
            .appendInherited(new KeyedCodec<>("Id", Codec.STRING, false),
                    (o, v) -> o.id = v, o -> o.id, (o, p) -> o.id = p.id)
            .documentation("What this slot is known by in a player's record and in an owner's file (letters, "
                    + "digits and underscores), such as I, II or III. It names a lasting fact, never a price or a "
                    + "level: renaming it on a live server empties every player's slot of that name. A row with no "
                    + "Id is no slot. On a track's Loadouts.Slots it names what opens the build (Shelf, Prestige) "
                    + "in an owner's file alone: a player's record keeps a saved build by its number, which comes "
                    + "from the rows' order, not from the Id.").add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (o, v) -> o.requires = v, o -> o.requires, (o, p) -> o.requires = p.requires)
            .documentation("What a player must meet for this slot to be open, in the Requires shape quests use, "
                    + "every condition read (a mod condition included). Read when the player fills a slot and at "
                    + "each settle (a login, a world change, a change of picks), so write readings that change "
                    + "through the player's own progress (a level, a quest, a permission). Leave it out for no "
                    + "condition.").add()
            .appendInherited(new KeyedCodec<>("Pick", Codec.STRING, false),
                    (o, v) -> o.pick = v, o -> o.pick, (o, p) -> o.pick = p.pick)
            .metadata(EditorSchema.assetRef("TrackPickAsset"))
            .documentation("A pick (by id, on any track) the player must own for this slot to be open: the key a "
                    + "quest's reward, a shop or an admin teaches. Leave it out for no key. A row with neither "
                    + "Requires nor Pick is open from the start. On a track's Loadouts.Slots, {Track} stands for the "
                    + "track's own id (Your_Build_Key_{Track}), so one row on a parent track serves every track "
                    + "under it.").add()
            .appendInherited(new KeyedCodec<>("HintKey", Codec.STRING, false),
                    (o, v) -> o.hintKey = v, o -> o.hintKey, (o, p) -> o.hintKey = p.hintKey)
            .documentation("The localization key of a line saying how this slot opens, such as where its key is "
                    + "sold: a player reads it on the slot while it is closed (a track page's saved build not open "
                    + "yet, {0} its number and {1} the track's name). For a row with a Pick it is read only while a "
                    + "shop sells that pick. Unauthored, or with the pick got elsewhere, the line names the key the "
                    + "row asks for and who it is got from (a trainer, a shop, a quest), else says only that the slot "
                    + "is not open yet. A saved build nothing on the server can open (its key got nowhere, or shut "
                    + "for everyone) is not shown at all.").add()
            .build();

    /** A list of rows, as a carrier writes it. */
    public static final ArrayCodec<SlotRow> ARRAY_CODEC = new ArrayCodec<>(CODEC, SlotRow[]::new);

    public SlotRow() {
    }

    /** Java-side factory (a test); sets the same fields the codec fills. */
    @Nonnull
    public static SlotRow of(@Nullable String id, @Nullable GateSpec requires, @Nullable String pick) {
        return of(id, requires, pick, null);
    }

    /** {@link #of(String, GateSpec, String)} with the line a closed slot shows ({@code HintKey}). */
    @Nonnull
    public static SlotRow of(@Nullable String id, @Nullable GateSpec requires, @Nullable String pick,
            @Nullable String hintKey) {
        SlotRow row = new SlotRow();
        row.id = id;
        row.requires = requires;
        row.pick = pick;
        row.hintKey = hintKey;
        return row;
    }

    /** The id as written, trimmed, or null for none. */
    @Nullable
    public String id() {
        return id == null || id.isBlank() ? null : id.trim();
    }

    /** The id as a player's record keeps it (lower-cased), or empty for none. */
    @Nonnull
    public String key() {
        return TrackKey.normalize(id);
    }

    /** The {@code Requires} block as written, or null for none. */
    @Nullable
    public GateSpec requires() {
        return requires;
    }

    /** The key pick's id, lower-cased, or null for none. */
    @Nullable
    public String pick() {
        return pick(null);
    }

    /**
     * The key pick's id on the track {@code trackId} (any case), lower-cased: {@value #TRACK_TOKEN} (any case) in it
     * stands for that track's id; with no track the id as written. Null for none.
     */
    @Nullable
    public String pick(@Nullable String trackId) {
        String key = TrackKey.normalize(pick);
        if (key.isEmpty()) {
            return null;
        }
        String token = TRACK_TOKEN.toLowerCase(Locale.ROOT);
        String track = TrackKey.normalize(trackId);
        return track.isEmpty() || !key.contains(token) ? key : key.replace(token, track);
    }

    /** The localization key of the line a closed slot shows ({@code HintKey}), trimmed, or null for none. */
    @Nullable
    public String hintKey() {
        return hintKey == null || hintKey.isBlank() ? null : hintKey.trim();
    }

    /** Is this row open from the start: no {@code Requires} and no {@code Pick}? */
    public boolean openFromStart() {
        return requires == null && pick() == null;
    }

    /**
     * Is this row open: its key pick owned ({@code owns}, asked with the lower-cased id) and its {@code Requires}
     * met ({@code passes}, asked only when the key is owned or none is named, and only when a block is written).
     */
    public boolean opens(@Nonnull Predicate<String> owns, @Nonnull Predicate<GateSpec> passes) {
        return opens(null, owns, passes);
    }

    /** {@link #opens(Predicate, Predicate)} for a row on the track {@code trackId}, its key read by {@link #pick(String)}. */
    public boolean opens(@Nullable String trackId, @Nonnull Predicate<String> owns,
            @Nonnull Predicate<GateSpec> passes) {
        String key = pick(trackId);
        if (key != null && !owns.test(key)) {
            return false;
        }
        return requires == null || passes.test(requires);
    }

    /**
     * The rows {@code raw} writes, in order: a null row, a row with no id and a later row repeating an earlier id
     * (any case) left out, so a player's record names one place by one id.
     */
    @Nonnull
    public static List<SlotRow> rows(@Nullable SlotRow[] raw) {
        if (raw == null || raw.length == 0) {
            return List.of();
        }
        List<SlotRow> out = new ArrayList<>(raw.length);
        Set<String> seen = new HashSet<>();
        for (SlotRow row : raw) {
            if (row != null && !row.key().isEmpty() && seen.add(row.key())) {
                out.add(row);
            }
        }
        return List.copyOf(out);
    }
}
