package com.ziggfreed.common.ui.hud;

import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.hud.CustomUIHud;
import com.hypixel.hytale.server.core.ui.Anchor;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.util.SafeLog;

/**
 * Mod-agnostic base for a custom in-world HUD overlay. Owns the machinery every HUD
 * otherwise re-derives: a {@link HudPosition}-driven anchor on a single root element, a
 * live reposition push, a per-HUD update throttle, and the native register/lookup/
 * broadcast over Update 5's keyed {@code HudManager}. Lifted (config-free) from the MMO
 * Skill Tree's {@code ui/hud/MmoHud} so every consumer HUD reads ONE base instead of a
 * per-mod copy; a consumer's own HUD base (the MMO's {@code MmoHud}) may re-parent onto
 * this and add only its own conveniences, or a HUD may extend this directly.
 *
 * <p>A concrete HUD supplies only its identity + layout via {@link #rootSelector()},
 * {@link #panelWidth()}, {@link #panelHeight()}, {@link #configuredPosition()} (where
 * its server-wide position is stored), and {@link #updateIntervalMs()}; it then calls
 * {@link #applyConfiguredPosition} in {@code build()} and one of the throttle helpers
 * from its own push path. Adding a new HUD costs a {@code .ui} + a thin subclass - the
 * position plumbing here is reused, not copied.
 *
 * <p>The static {@link #get} / {@link #refreshPositionForAllOnline} are keyed (not
 * per-type) so one implementation serves every HUD; each subclass exposes a thin,
 * typed delegate for clean call sites.
 */
public abstract class KeyedCustomHud extends CustomUIHud {

    private final AtomicLong lastPushedMs = new AtomicLong(0L);

    protected KeyedCustomHud(@Nonnull PlayerRef playerRef, @Nonnull String key) {
        super(playerRef, key);
    }

    // ---------------------------------------------------------------------------------
    // Whether the client holds the document
    // ---------------------------------------------------------------------------------

    /** Whether the client holds this HUD's document: true from its {@link #show()}, false once it is removed. */
    private volatile boolean shown;

    /**
     * Sends a clearing update (the one {@link #show()} makes, which carries the document) always, and a partial one
     * only while the client holds the document: a partial update names elements of it, and one the client cannot find
     * disconnects the player. So a HUD another mod dropped ({@code HudManager.resetHud} drops everybody's) stays
     * silent, whatever its owner still pushes, until it is added again.
     */
    @Override
    public void update(boolean clear, @Nonnull UICommandBuilder commandBuilder) {
        if (clear) {
            shown = true;
        } else if (!shown) {
            return;
        }
        super.update(clear, commandBuilder);
    }

    /** The engine dropped this HUD from the player (removed, replaced or reset). An override calls {@code super}. */
    @Override
    protected void onRemove() {
        shown = false;
    }

    // ---------------------------------------------------------------------------------
    // Subclass contract
    // ---------------------------------------------------------------------------------

    /** Selector of the single root element whose {@code Anchor} carries the position (e.g. {@code "#MmoAbilityHudRow"}). Mod-prefix it so it cannot collide with a co-installed mod's HUD doc on the client's flat UI namespace. */
    @Nonnull
    protected abstract String rootSelector();

    /** Root element width in pixels (must match the {@code .ui}); fed to {@link HudPosition#toAnchor}. */
    protected abstract int panelWidth();

    /** Root element height in pixels (must match the {@code .ui}); fed to {@link HudPosition#toAnchor}. */
    protected abstract int panelHeight();

    /** The server-wide configured position for this HUD (each HUD owns where this is stored). */
    @Nonnull
    protected abstract HudPosition configuredPosition();

    /** Minimum gap between pushes for this HUD's throttle. */
    protected abstract long updateIntervalMs();

    /**
     * When true, the position anchor omits {@code Height} so the panel sizes to its CONTENT (the native
     * objective-HUD behavior; see {@link HudPosition#toAnchorContentHeight}). Default false: the panel is
     * a fixed {@link #panelHeight()} box. A consumer with a HUD that hugs only its live content overrides
     * this.
     */
    protected boolean usesContentHeight() {
        return false;
    }

    // ---------------------------------------------------------------------------------
    // What another piece drawn against this HUD reads (a stat bar's Beside placement)
    // ---------------------------------------------------------------------------------

    /**
     * Where this HUD sits now: its {@link #configuredPosition()}, read on each call so an owner's move is seen at once.
     * Null when the position cannot be read (one warning).
     */
    @Nullable
    public final HudPosition currentPosition() {
        try {
            return configuredPosition();
        } catch (Throwable t) {
            warn(getKey() + ": its position could not be read: " + t.getMessage());
            return null;
        }
    }

    /** The width of this HUD's box in pixels ({@link #panelWidth()}). */
    public final int boxWidth() {
        return panelWidth();
    }

    /**
     * The height of this HUD's box in pixels ({@link #panelHeight()}); 0 for a HUD that sizes to its content
     * ({@link #usesContentHeight()}), whose height nothing outside the client knows.
     */
    public final int boxHeight() {
        return usesContentHeight() ? 0 : panelHeight();
    }

    /**
     * How far in from the box's left edge what is drawn now starts, in pixels: 0 by default, the edge itself. A HUD
     * whose content can start further in (a row of slots whose first is empty) answers where it does, so a piece drawn
     * beside it starts there too.
     */
    public int contentLeft() {
        return 0;
    }

    /**
     * How wide what is drawn now is, from {@link #contentLeft()} to its right end: the whole box by default. A HUD
     * whose content is narrower than its box at times (a row of slots, some hidden) answers less, so a piece drawn
     * beside it is as wide as what shows.
     */
    public int contentWidth() {
        return panelWidth();
    }

    /**
     * Whether anything of this HUD is on screen now, as its own last push left it: true by default. A HUD that hides
     * its whole row (nothing to show, its owner or its player switched it off) answers false, so a piece drawn beside
     * it hides with it.
     */
    public boolean showing() {
        return true;
    }

    /** The anchor for this HUD: content-sized height when {@link #usesContentHeight()}, else fixed. */
    @Nonnull
    private Anchor anchorFor(@Nonnull HudPosition position) {
        return usesContentHeight()
                ? position.toAnchorContentHeight(panelWidth())
                : position.toAnchor(panelWidth(), panelHeight());
    }

    // ---------------------------------------------------------------------------------
    // Shared position handling
    // ---------------------------------------------------------------------------------

    /**
     * Apply the {@link #configuredPosition()} to the root anchor during {@code build()}.
     * Try-guarded: a HUD is non-essential to gameplay, so any failure falls back to the
     * {@code .ui} file's static anchor rather than risk the player connect path.
     */
    protected final void applyConfiguredPosition(@Nonnull UICommandBuilder cmd) {
        try {
            cmd.setObject(rootSelector() + ".Anchor", anchorFor(configuredPosition()));
        } catch (Throwable t) {
            warn(getKey() + ": failed to apply configured position, using default: " + t.getMessage());
        }
    }

    /** Re-anchor this HUD to {@code position} live (partial update, no reconnect). */
    public final void pushPositionUpdate(@Nonnull HudPosition position) {
        UICommandBuilder cmd = new UICommandBuilder();
        cmd.setObject(rootSelector() + ".Anchor", anchorFor(position));
        update(false, cmd);
    }

    // ---------------------------------------------------------------------------------
    // Shared throttle (two strategies; a subclass uses whichever fits its push path)
    // ---------------------------------------------------------------------------------

    /** Check-only gate: true when the interval since the last push has elapsed. Pair with {@link #markPushed()}. */
    public final boolean dueForPush(long now) {
        return now - lastPushedMs.get() >= updateIntervalMs();
    }

    /** Stamp the throttle as pushed-now. Call from a push that {@link #dueForPush} gated. */
    protected final void markPushed() {
        lastPushedMs.set(System.currentTimeMillis());
    }

    /**
     * How much of the interval is still to run at {@code now}, in milliseconds; zero once
     * {@link #dueForPush} would answer true. For a HUD that defers an in-window push to the window's
     * end rather than dropping it.
     */
    protected final long remainingInterval(long now) {
        return Math.max(0L, updateIntervalMs() - (now - lastPushedMs.get()));
    }

    /**
     * Atomic acquire for per-frame callers: returns true if the caller should push now,
     * stamping the throttle in the same step. {@code force} bypasses the interval (and
     * still stamps). The CAS makes concurrent ticks emit at most one push per window.
     */
    protected final boolean acquirePush(boolean force) {
        long now = System.currentTimeMillis();
        if (force) {
            lastPushedMs.set(now);
            return true;
        }
        long prev = lastPushedMs.get();
        if (now - prev < updateIntervalMs()) {
            return false;
        }
        return lastPushedMs.compareAndSet(prev, now);
    }

    // ---------------------------------------------------------------------------------
    // Native register/lookup/broadcast (keyed; Update 5 coexists HUDs by string key)
    // ---------------------------------------------------------------------------------

    /**
     * Look up the HUD registered under {@code key} for {@code player}, cast to {@code type},
     * or {@code null} if absent / a different type. Reads the native {@code HudManager} map;
     * call on the world thread (the map is not concurrent).
     */
    @Nullable
    public static <T extends CustomUIHud> T get(@Nonnull Player player, @Nonnull String key, @Nonnull Class<T> type) {
        CustomUIHud hud = player.getHudManager().getCustomHud(key);
        return type.isInstance(hud) ? type.cast(hud) : null;
    }

    /**
     * Resolve the live {@link Player} component for {@code playerRef}, or {@code null} if the
     * reference is stale / the component is missing. The player-lookup seam every broadcast
     * iteration needs; the resolve itself is the one shared {@link PlayerAccess#player} primitive.
     */
    @Nullable
    protected static Player resolvePlayer(@Nonnull PlayerRef playerRef) {
        return PlayerAccess.player(playerRef);
    }

    /**
     * Whether {@code playerRef} has a custom page open (a shop, a board, a conversation, the menu):
     * the client draws no HUD at all while one is, so whatever a HUD paints then is not seen until it
     * closes. Reads the engine's own record of the page it last opened for them, which clears when the
     * client dismisses it or the server closes it. False for a player who is gone. World thread.
     */
    public static boolean coveredByPage(@Nonnull PlayerRef playerRef) {
        Player player = resolvePlayer(playerRef);
        return player != null && player.getPageManager().getCustomPage() != null;
    }

    /**
     * The alive world holding {@code playerRef}'s entity right now, or null when they are gone. Read
     * off the entity's own store rather than the reference's last-ticked world uuid, because that
     * uuid lags a hop by up to a tick and a paint queued on the world the player just LEFT would
     * read the new store off the wrong thread. Plain field reads, safe from any thread; this is
     * the executor an event-driven HUD hands its {@link RepaintCoalescer}.
     */
    @Nullable
    public static World aliveWorldOf(@Nonnull PlayerRef playerRef) {
        Ref<EntityStore> ref = playerRef.getReference();
        if (ref == null) {
            return null;
        }
        World world = ref.getStore().getExternalData().getWorld();
        return world != null && world.isAlive() ? world : null;
    }

    /**
     * Resolve any alive world from the first online player found. A HUD broadcast has no
     * per-command sender to resolve a world FROM, so this is the generic "any alive world"
     * fallback (kept here so the base carries no MMO-specific world-lookup dependency).
     */
    @Nullable
    private static World resolveAnyAliveWorld() {
        for (PlayerRef pRef : Universe.get().getPlayers()) {
            UUID worldUuid = pRef.getWorldUuid();
            if (worldUuid != null) {
                World world = Universe.get().getWorld(worldUuid);
                if (world != null && world.isAlive()) {
                    return world;
                }
            }
        }
        return null;
    }

    /**
     * Run {@code action} on every online player's HUD registered under {@code key}, on the
     * world thread with safe Store access (so the action may push a partial update). Resolves
     * a world, then iterates {@link Universe#getPlayers()} inside {@code world.execute}; a
     * failure on one player is logged without aborting the rest. This is the shared iteration
     * for every broadcast-to-all-online HUD op (live reposition, admin enable/disable).
     */
    protected static void forEachOnlineHud(@Nonnull String key, @Nonnull Consumer<KeyedCustomHud> action) {
        World world = resolveAnyAliveWorld();
        if (world == null) {
            return;
        }
        world.execute(() -> {
            for (PlayerRef pRef : Universe.get().getPlayers()) {
                try {
                    Player player = resolvePlayer(pRef);
                    if (player == null) {
                        continue;
                    }
                    CustomUIHud hud = player.getHudManager().getCustomHud(key);
                    if (hud instanceof KeyedCustomHud keyedHud) {
                        action.accept(keyedHud);
                    }
                } catch (Throwable t) {
                    warn("Failed to broadcast to HUD '" + key + "': " + t.getMessage());
                }
            }
        });
    }

    /**
     * Re-anchor every online player's HUD registered under {@code key} to {@code position}
     * so an admin layout change applies live without a reconnect.
     */
    public static void refreshPositionForAllOnline(@Nonnull String key, @Nonnull HudPosition position) {
        forEachOnlineHud(key, hud -> hud.pushPositionUpdate(position));
    }

    // ---------------------------------------------------------------------------------
    // Guarded logging (unit-JVM safe, through the library's SafeLog, so this base has no
    // consumer logging-facade dependency)
    // ---------------------------------------------------------------------------------

    private static void warn(@Nonnull String message) {
        SafeLog.warn(message);
    }
}
