package com.ziggfreed.common.ui;

import java.util.UUID;
import java.util.function.BooleanSupplier;
import java.util.regex.Pattern;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.ui.builder.EventData;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.ui.route.Destination;
import com.ziggfreed.common.ui.route.DestinationContext;
import com.ziggfreed.common.ui.route.Destinations;

/**
 * A page's way back: where its Back goes. The family's one Back mechanism; {@link ZigPage} holds one, adopts it when
 * the page first builds, paints the one Back control for it ({@link PageBackDock}) and answers its click.
 *
 * <p><b>The rule.</b> A page reached from another family page (a menu tile or tab, a button, a row, a link) shows
 * Back, which returns to the page it came from at the view that page was left at: the very page object is opened
 * again, so its tab, filter, selection and paging come back with it. A page opened straight from the world (an NPC, a
 * conversation, a station or block, a command, a key, an item) and the menu's own tabs show none; the X closes them.
 * The opener says where Back goes, and a page never guesses: a page gets a way back only from the page whose click
 * opened it, or from an opener that hands one over here.
 *
 * <p><b>How a page gets one, with no code of its own.</b> Every family page sits on {@link ZigPage}. A click on a
 * page runs inside that page's event, and any page first built during it (by a static opener, a {@code new} page, a
 * {@link Destination}, a menu tile) takes a way back to the clicked page. A page reopened as its own class from its
 * own click (a tab or a filter answered by a fresh copy) keeps the way back it had. A conversation stands for the
 * character ({@link ZigPage#standsForWorld}), so a page its answer opens shows no Back. A tab of the shared menu opens
 * a menu page with no Back (the rail is the way around); an off-menu page a tab opens gets Back to the tab it left.
 *
 * <p><b>Handing one over.</b> An open queued on a later task is wrapped where it is asked for ({@link #later}); an opener
 * that keeps a way back itself (a command that knows better) hands it over through {@link #handing}; a page that completes and should be replaced by its successor
 * in its own place uses {@link ZigPage#handOver}; a page that completes and returns uses {@link ZigPage#goBack}.
 */
public final class PageBack {

    /** The key the Back control's click carries; {@link ZigPage} answers it before any page codec reads the event. */
    public static final String EVENT_KEY = "ZigBack";

    /** How many ways back a chain keeps: a page further back than this is let go and its own Back drops. */
    static final int MAX_DEPTH = 8;

    private static final Pattern EVENT = Pattern.compile("\"" + EVENT_KEY + "\"\\s*:");

    /** A way back handed over for the next page first built on this thread, see {@link #handing}. */
    private static final ThreadLocal<Handoff> HANDOFF = new ThreadLocal<>();

    /** Set while a tab of the shared menu opens its screen ({@link #fromMenu}). */
    private static final ThreadLocal<Boolean> FROM_MENU = new ThreadLocal<>();

    @Nullable private final ZigPage<?> page;
    @Nullable private final Destination destination;
    private final boolean fromMenu;

    private PageBack(@Nullable ZigPage<?> page, @Nullable Destination destination, boolean fromMenu) {
        this.page = page;
        this.destination = destination;
        this.fromMenu = fromMenu;
    }

    /** Back to {@code page} itself, opened again at the view it was left at. */
    @Nonnull
    public static PageBack toPage(@Nonnull ZigPage<?> page) {
        return new PageBack(page, null, false);
    }

    /** Back to whatever {@code destination} opens, for an opener that holds no page (a later task, an authored field). */
    @Nonnull
    public static PageBack to(@Nonnull Destination destination) {
        return new PageBack(null, destination, false);
    }

    /** The page this goes back to, or null when it goes to a destination. */
    @Nullable
    ZigPage<?> page() {
        return page;
    }

    /** True when a tab of the shared menu made it: a menu page it reaches drops it. */
    boolean fromMenu() {
        return fromMenu;
    }

    @Nonnull
    PageBack markedFromMenu() {
        return fromMenu ? this : new PageBack(page, destination, true);
    }

    /**
     * Go back for the player at {@code ref}: true when a screen was taken. World thread, inside the page event that
     * asked.
     */
    boolean go(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        Player player = ref.isValid() ? store.getComponent(ref, Player.getComponentType()) : null;
        if (player == null) {
            return false;
        }
        if (page != null) {
            // The page it came from, the same object, so the view it was left at comes back.
            player.getPageManager().openCustomPage(ref, store, page);
            return true;
        }
        return Destinations.open(destination, DestinationContext.of(store, ref, player));
    }

    /** The data the one Back control's click carries. */
    @Nonnull
    static EventData event() {
        return EventData.of(EVENT_KEY, "1");
    }

    /** Whether a page event's raw data is the Back control's click. */
    static boolean isBackEvent(@Nullable String rawData) {
        return rawData != null && rawData.indexOf(EVENT_KEY) >= 0 && EVENT.matcher(rawData).find();
    }

    // ==================== handing a way back over ====================

    /**
     * The way back a page opened right now would take: Back to the page whose click is being answered on this thread,
     * or null outside a page's click (or inside a conversation's). Capture it in the click when the page opens later
     * (after a load), and hand it over then through {@link #handing}.
     */
    @Nullable
    public static PageBack here() {
        return ZigPage.answeringBack();
    }

    /**
     * Run {@code open} with {@code back} handed to the first page it builds for {@code player} (null: whoever), for an
     * opener outside a page's click: a task that finishes after the click (capture {@link #toPage} in the click, hand
     * it over when the task opens), or an authored destination that names where its Back goes. A page first built
     * inside a page's click takes the way back to that page instead.
     */
    public static void handing(@Nullable PageBack back, @Nullable UUID player, @Nonnull Runnable open) {
        Handoff outer = HANDOFF.get();
        HANDOFF.set(new Handoff(back, false, player));
        try {
            open.run();
        } finally {
            restore(HANDOFF, outer);
        }
    }

    /**
     * {@code open}, to run on a later task for {@code player}: the first page it builds takes the way back a page
     * opened right now would take ({@link #here}, else one already handed over, so an open that hops twice keeps it).
     * Call it where the open is asked for and queue what it answers: {@code world.execute(PageBack.later(id, open))}.
     * Asked for from the world or a conversation, the page shows no Back, as ever.
     */
    @Nonnull
    public static Runnable later(@Nullable UUID player, @Nonnull Runnable open) {
        PageBack here = here();
        Handoff handed = HANDOFF.get();
        PageBack back = here == null && handed != null && handed.waitsFor(player) ? handed.back : here;
        return () -> handing(back, player, open);
    }

    /** {@link ZigPage#handOver}'s scope: the way back given wins over the click's own. */
    static void handingOver(@Nullable PageBack back, @Nullable UUID player, @Nonnull Runnable open) {
        Handoff outer = HANDOFF.get();
        HANDOFF.set(new Handoff(back, true, player));
        try {
            open.run();
        } finally {
            restore(HANDOFF, outer);
        }
    }

    /**
     * Run a shared-menu tab's {@code open}: the page it opens takes its way back marked as the menu's, which a menu
     * page drops (the rail is the way around) and an off-menu page keeps. The shared menu's own step.
     */
    public static boolean fromMenu(@Nonnull BooleanSupplier open) {
        Boolean outer = FROM_MENU.get();
        FROM_MENU.set(Boolean.TRUE);
        try {
            return open.getAsBoolean();
        } finally {
            restore(FROM_MENU, outer);
        }
    }

    /** True while a menu tab is opening its screen. */
    static boolean openingFromMenu() {
        return Boolean.TRUE.equals(FROM_MENU.get());
    }

    /** The handed-over way back for {@code player}, taken (consumed) so a second page built after it gets none. */
    @Nullable
    static Handoff take(@Nullable UUID player) {
        Handoff handed = HANDOFF.get();
        if (handed == null || !handed.waitsFor(player)) {
            return null;
        }
        handed.taken = true;
        return handed;
    }

    /** The handed-over way back, if a strong one waits for {@code player}, without taking it. */
    static boolean strongWaiting(@Nullable UUID player) {
        Handoff handed = HANDOFF.get();
        return handed != null && handed.strong && handed.waitsFor(player);
    }

    private static <V> void restore(@Nonnull ThreadLocal<V> local, @Nullable V outer) {
        if (outer == null) {
            local.remove();
        } else {
            local.set(outer);
        }
    }

    /** One hand-over: the way back (null: none), whether it beats the click's own, and for whom. */
    static final class Handoff {
        @Nullable final PageBack back;
        final boolean strong;
        @Nullable final UUID player;
        boolean taken;

        Handoff(@Nullable PageBack back, boolean strong, @Nullable UUID player) {
            this.back = back;
            this.strong = strong;
            this.player = player;
        }

        /** Not taken yet, and handed to {@code player} or to whoever builds first. */
        boolean waitsFor(@Nullable UUID player) {
            return !taken && (this.player == null || this.player.equals(player));
        }
    }
}
