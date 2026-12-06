package com.ziggfreed.common.ui.name;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.server.core.Message;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.ziggfreed.common.i18n.Msg;
import com.ziggfreed.common.util.SafeLog;

/**
 * The ONE way a menu or a leaderboard row names a player: the live username, else the name the
 * caller stored, else the first eight characters of the id, then WRAPPED by whatever higher modules
 * contributed (titles contribute: "Ziggfreed the Bold").
 *
 * <p><b>Contributions.</b> A module {@link #contribute}s one {@link Contribution} under its own owner
 * id with an order: each wraps the name built so far, the lowest order first (innermost), equal orders
 * by owner id, so the answer is the same on every boot. The default slot ({@link #fillDecorator})
 * sits at {@link #DECORATOR_ORDER}, ahead of any contribution of the same order; it is asked with the
 * plain name, as it always was, and its answer replaces the name built so far, so a contribution that
 * must wrap a decorator's answer takes an order above it.
 *
 * <p><b>Where it goes.</b> Paint the answer on a Label's {@code .TextSpans}: a wrapped name is a
 * parameterized {@link Message}, which a {@code .Text} sink prints with its {@code {0}} showing.
 *
 * <p><b>Threads.</b> A page builds on the VIEWER's world thread and names players who may stand in
 * other worlds, so a contribution reads process-wide state only, never an entity store. Each one is
 * guarded on its own: one that throws is skipped, so the row keeps its name and every other wrap, and
 * warns once until its owner contributes again.
 *
 * <p><b>Surfaces.</b> The one place a displayed name is built, on each surface the game lets a server
 * write one. {@link Surface#MENU} (menus, leaderboards, party rows, the Almanac's rolls, {@link #displayName})
 * and {@link Surface#CHAT} (a chat line, {@link #displayName(Surface, UUID, String)}, which zc-objectives'
 * title chat formats while a server owner switches chat names on) are {@link Message}s, so a wrap may
 * carry a translated word and a colour. The nameplate above the head is the third ({@link #plateName}):
 * the engine keeps it as one plain string sent unchanged to every viewer and copied from the display name
 * in the server's own language, so a contribution's {@link Contribution#plate} adds plain text that needs
 * no translation (a mark from the game's font), never a key; {@code PlayerNameplates} writes it. A
 * contribution answers per surface; one that only writes {@link Contribution#wrap(UUID, Message)} wraps
 * both Message surfaces alike and adds nothing to the nameplate. A notice names a player plainly:
 * {@link #plainName} is that plain name, never wrapped. The seam ships filled: with nothing contributed,
 * every name is its plain text on every surface.
 *
 * <p><b>Presence.</b> A contribution answers the same whether the player is online or not, and a row
 * names every player through {@link #displayName}, online or not, so a wrap never tells a viewer who
 * is online.
 */
public final class PlayerDisplayNames {

    /**
     * Where a name is shown as a {@link Message}: a menu row (and every leaderboard, party and Almanac row), or a chat
     * line. The nameplate is no surface here: it is plain text, {@link #plateName}.
     */
    public enum Surface {
        /** A menu, a leaderboard, a party row, an Almanac roll: every page that names a player. */
        MENU,
        /** A chat line naming its sender. */
        CHAT
    }

    /** How many characters of a player's id stand in for a name nothing else can give. */
    static final int ID_PREFIX = 8;

    /** The order the default slot ({@link #fillDecorator}) wraps at. */
    public static final int DECORATOR_ORDER = 0;

    /** What a decorated name is, given who the player is and the plain name a row would show. */
    @FunctionalInterface
    public interface Decorator {

        /** The decorated name, or null to show the plain one. Any thread; never touches an entity store. */
        @Nullable
        Message decorate(@Nonnull UUID playerId, @Nonnull String plainName);
    }

    /** One module's wrap of a player's name. */
    @FunctionalInterface
    public interface Contribution {

        /**
         * {@code name} (the name built so far) wrapped, or null to leave it as it is. Any thread; never
         * touches an entity store.
         */
        @Nullable
        Message wrap(@Nonnull UUID playerId, @Nonnull Message name);

        /**
         * {@code name} wrapped on {@code surface}, or null to leave it as it is there. Unwritten, both surfaces wrap as
         * {@link #wrap(UUID, Message)} does; a contribution an owner shows on one surface and not the other answers
         * here. Any thread; never touches an entity store.
         */
        @Nullable
        default Message wrap(@Nonnull Surface surface, @Nonnull UUID playerId, @Nonnull Message name) {
            return wrap(playerId, name);
        }

        /**
         * The nameplate built so far ({@code name}, plain text) with this contribution's plain text added, or null to
         * leave it as it is. Plain text only: the nameplate is one string every viewer sees as sent, so it carries no
         * key and no colour. Unwritten, a contribution adds nothing above the head. Any thread; never touches an
         * entity store.
         */
        @Nullable
        default String plate(@Nonnull UUID playerId, @Nonnull String name) {
            return null;
        }
    }

    /** Where a live username comes from; the default asks the universe. */
    @FunctionalInterface
    public interface LiveNames {

        /** The player's username while online, else null. */
        @Nullable
        String usernameOf(@Nonnull UUID playerId);
    }

    /** What a slot runs: a contribution sees the name built so far, the default slot the plain name. */
    @FunctionalInterface
    private interface Step {

        @Nullable
        Message apply(@Nonnull Surface surface, @Nonnull UUID playerId, @Nonnull String plainName,
                @Nonnull Message soFar);
    }

    /**
     * One filled slot. {@code plate} is its nameplate text, or null for a slot that adds none (the default slot).
     * {@code warned} is its own, so a fresh contribution warns afresh.
     */
    private record Slot(@Nonnull String owner, int order, boolean isDefault, @Nonnull Step step,
            @Nullable Contribution plate, @Nonnull AtomicBoolean warned) {

        Slot(@Nonnull String owner, int order, boolean isDefault, @Nonnull Step step, @Nullable Contribution plate) {
            this(owner, order, isDefault, step, plate, new AtomicBoolean());
        }
    }

    private static final Comparator<Slot> WRAP_ORDER = Comparator.comparingInt(Slot::order)
            .thenComparing(slot -> !slot.isDefault())
            .thenComparing(Slot::owner);

    private static final LiveNames UNIVERSE = PlayerDisplayNames::universeUsername;

    private static final AtomicReference<LiveNames> LIVE_NAMES = new AtomicReference<>(UNIVERSE);

    private static final Object LOCK = new Object();

    /** The contributions by owner; written under {@link #LOCK}. */
    private static final Map<String, Slot> CONTRIBUTED = new LinkedHashMap<>();

    /** The default slot, or null; written under {@link #LOCK}. */
    @Nullable
    private static Slot defaultSlot;

    /** Every filled slot in wrap order, swapped whole on each change so a reader never sees half of one. */
    private static volatile List<Slot> slots = List.of();

    private PlayerDisplayNames() {
    }

    /**
     * Fill the default slot, at {@link #DECORATOR_ORDER}; null empties it. Called once from a module's
     * setup. The decorator is asked with the plain name and its answer replaces the name built so far.
     */
    public static void fillDecorator(@Nullable Decorator decorator) {
        synchronized (LOCK) {
            defaultSlot = decorator == null ? null
                    : new Slot("decorator", DECORATOR_ORDER, true,
                            (surface, playerId, plainName, soFar) -> decorator.decorate(playerId, plainName), null);
            publish();
        }
    }

    /**
     * Wrap every name {@code owner}'s way, at {@code order} (lower wraps first); null withdraws it. A
     * second call under the same owner replaces the first. Called from a module's setup.
     */
    public static void contribute(@Nonnull String owner, int order, @Nullable Contribution contribution) {
        Objects.requireNonNull(owner, "owner");
        synchronized (LOCK) {
            if (contribution == null) {
                CONTRIBUTED.remove(owner);
            } else {
                CONTRIBUTED.put(owner, new Slot(owner, order, false,
                        (surface, playerId, plainName, soFar) -> contribution.wrap(surface, playerId, soFar),
                        contribution));
            }
            publish();
        }
    }

    /** Replace the live-name lookup; null restores the universe. For a host outside a server and for a test. */
    public static void fillLiveNames(@Nullable LiveNames names) {
        LIVE_NAMES.set(names != null ? names : UNIVERSE);
    }

    /** The plain name: the live username, else {@code storedName}, else the start of the id. */
    @Nonnull
    public static String plainName(@Nonnull UUID playerId, @Nullable String storedName) {
        String live = live(playerId);
        if (live != null) {
            return live;
        }
        if (storedName != null && !storedName.isBlank()) {
            return storedName;
        }
        String id = playerId.toString();
        return id.substring(0, Math.min(ID_PREFIX, id.length()));
    }

    /** The name a menu paints, on a Label's {@code .TextSpans}: the plain name, wrapped by every slot in order. */
    @Nonnull
    public static Message displayName(@Nonnull UUID playerId, @Nullable String storedName) {
        return displayName(Surface.MENU, playerId, storedName);
    }

    /**
     * The name {@code surface} shows: the plain name, wrapped by every slot in order as it wraps on that surface. A
     * menu paints it on a Label's {@code .TextSpans}; a chat line nests it as the sender's name.
     */
    @Nonnull
    public static Message displayName(@Nonnull Surface surface, @Nonnull UUID playerId, @Nullable String storedName) {
        String plain = plainName(playerId, storedName);
        Message name = Msg.raw(plain);
        for (Slot slot : slots) {
            try {
                Message wrapped = slot.step().apply(surface, playerId, plain, name);
                if (wrapped != null) {
                    name = wrapped;
                }
            } catch (Throwable t) {
                warnOnce(slot, t);
            }
        }
        return name;
    }

    /**
     * The nameplate above {@code playerId}'s head: {@code baseName} (the name the engine writes there, the player's
     * display name in the server's language) with every contribution's plain text added in wrap order. Plain text,
     * the same for every viewer; {@code baseName} itself when nothing adds any. Any thread.
     */
    @Nonnull
    public static String plateName(@Nonnull UUID playerId, @Nonnull String baseName) {
        String name = baseName;
        for (Slot slot : slots) {
            Contribution plate = slot.plate();
            if (plate == null) {
                continue;
            }
            try {
                String added = plate.plate(playerId, name);
                if (added != null && !added.isBlank()) {
                    name = added;
                }
            } catch (Throwable t) {
                warnOnce(slot, t);
            }
        }
        return name;
    }

    private static void warnOnce(@Nonnull Slot slot, @Nonnull Throwable t) {
        if (slot.warned().compareAndSet(false, true)) {
            SafeLog.warn("[names] the display-name " + (slot.isDefault() ? "decorator" : "contribution '"
                    + slot.owner() + "'") + " failed, so names show without it: " + t.getMessage());
        }
    }

    /** Rebuild the read-side list. Under {@link #LOCK}. */
    private static void publish() {
        List<Slot> next = new ArrayList<>(CONTRIBUTED.values());
        if (defaultSlot != null) {
            next.add(defaultSlot);
        }
        next.sort(WRAP_ORDER);
        slots = List.copyOf(next);
    }

    @Nullable
    private static String live(@Nonnull UUID playerId) {
        try {
            String name = LIVE_NAMES.get().usernameOf(playerId);
            return name == null || name.isBlank() ? null : name;
        } catch (Throwable t) {
            return null;
        }
    }

    @Nullable
    private static String universeUsername(@Nonnull UUID playerId) {
        Universe universe = Universe.get();
        PlayerRef player = universe == null ? null : universe.getPlayer(playerId);
        return player == null ? null : player.getUsername();
    }
}
