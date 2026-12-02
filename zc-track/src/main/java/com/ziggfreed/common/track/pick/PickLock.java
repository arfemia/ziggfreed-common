package com.ziggfreed.common.track.pick;

import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.ziggfreed.common.i18n.ContentArgs;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.progress.gate.GateQuery;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;

/**
 * A gate a pick generator lays on a pick it does not write ({@code TrackPickGeneratorAsset}'s {@code Lock}): the
 * pick also asks {@code requires} before it may be taken, beside its own {@code Requires}, its node, its points and its
 * price, and while the lock holds the pick shows {@code textKey}'s line, filled from {@code textArgs} (zc-core's
 * {@link ContentArgs}: {@code @key:} a lang key's own line, {@code @item:} an item's name, {@code @num:} a number), in
 * place of the general "something else is needed". One row of a roster can so open a pick it never wrote, such as a
 * task a character sets that opens a talent, with the pick's own file left as it is.
 *
 * @param pickId      the pick it gates, lower-cased
 * @param generatorId the generator that laid it, for a finding
 * @param requires    what the player must also meet; null asks nothing
 * @param textKey     the line a held pick shows, or null for the general one
 * @param textArgs    what fills that line's slots, in order
 */
public record PickLock(@Nonnull String pickId, @Nonnull String generatorId, @Nullable GateSpec requires,
                       @Nullable String textKey, @Nonnull List<String> textArgs) {

    public PickLock {
        textArgs = textArgs == null ? List.of() : List.copyOf(textArgs);
        textKey = textKey == null || textKey.isBlank() ? null : textKey.trim();
    }

    /**
     * Does the lock keep {@code query}'s player from the pick now: its {@code Requires} not met? Never asked without a
     * player (no query), as a pick's own {@code Requires} is not: false then.
     */
    public boolean holds(@Nullable GateQuery query) {
        return requires != null && query != null && !requires.isEmpty() && !StoreGates.passes(requires, query);
    }

    /** The line a held pick shows: its own key filled from its arguments; null when it writes no key. */
    @Nullable
    public Message line() {
        return textKey == null ? null : Msg.key(textKey, ContentArgs.expand(textArgs, null));
    }

    /**
     * The name this line's first argument words, when it is one (a lock that names who sets its task:
     * {@code @giver:<character>/<track>} reads the trainer standing in for that character now), or null: for a
     * surface that names the trainer without the whole line.
     */
    @Nullable
    public Message giverName() {
        Object first = textArgs.isEmpty() || !textArgs.get(0).startsWith(ContentArgs.GIVER) ? null
                : ContentArgs.nested(textArgs.get(0));
        return first instanceof Message name ? name : null;
    }
}
