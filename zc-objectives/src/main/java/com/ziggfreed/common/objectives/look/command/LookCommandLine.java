package com.ziggfreed.common.objectives.look.command;

import javax.annotation.Nonnull;

import com.ziggfreed.common.util.Internal;

/**
 * What the look family is CALLED: the family, its verbs and arguments, and the one console line the reward kind hands a
 * retry queue. A leaf that imports nothing, so anything that spells one of these names can do so without dragging a
 * command into the layer below. The engine binds arguments by NAME, so {@link #grant} spells its flags out.
 */
@Internal
public final class LookCommandLine {

    /** The command family every look verb hangs off. */
    public static final String FAMILY = "ziglook";

    /** Give a player a look. */
    public static final String GRANT = "grant";

    /** Take a look away from a player. */
    public static final String REVOKE = "revoke";

    /** List the looks a player owns. */
    public static final String LIST = "list";

    /** The {@code --player} argument name. */
    public static final String ARG_PLAYER = "player";

    /** The {@code --look} argument name. */
    public static final String ARG_LOOK = "look";

    private LookCommandLine() {
    }

    /** The console line that gives {@code lookId} to {@code playerName}, without the leading slash. */
    @Nonnull
    public static String grant(@Nonnull String playerName, @Nonnull String lookId) {
        return FAMILY + " " + GRANT + " --" + ARG_PLAYER + "=" + playerName + " --" + ARG_LOOK + "=" + lookId;
    }
}
