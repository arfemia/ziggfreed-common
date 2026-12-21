package com.ziggfreed.common.ui;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.entity.entities.player.pages.InteractiveCustomUIPage;
import com.hypixel.hytale.server.core.ui.builder.UICommandBuilder;
import com.hypixel.hytale.server.core.ui.builder.UIEventBuilder;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;

/**
 * The family's page base: the one way a page answers a click that changed what it shows. A page states only HOW it
 * repaints ({@link #repaintInPlace}); this base decides how it answers ({@link #refresh}), so the scroll a player left
 * a list at survives every click that is not a change of view. {@code ToastablePage} sits on it, and a page that shows
 * no toast extends it directly.
 *
 * <p><b>Why.</b> The scroll offset lives on the client's scrolling element and the server can neither read nor set it.
 * A reopen ({@code openCustomPage}), {@code rebuild()} and {@code sendUpdate(cmd, events, true)} all make every
 * element anew, so every list goes back to its top. Only a partial update ({@code sendUpdate(cmd, events, false)})
 * keeps the live elements, and with them their scroll.
 *
 * <p><b>Usage.</b> Where a handler answered by opening the page again
 * ({@code player.getPageManager().openCustomPage(ref, store, this)}, a {@code reopen}/{@code refreshPage} helper),
 * it calls {@code refresh(ref, store)}, once, as that exit's answer. Then the page overrides {@link #repaintInPlace},
 * following {@code ZigNpcQuestPage.refresh} (a list repainted into its scroll group through
 * {@code LedgerPainter.paint}) and {@code TreePage.update} (a board repainted node by node). Until it does, the hook
 * answers false and {@code refresh} reopens the page exactly as before.
 *
 * <p>{@code repaintInPlace(cmd, events, ref, store)} MAY:
 * <ul>
 *   <li>write into {@code cmd} and {@code events} alone; the base sends both in one partial update when it answers
 *       true (with the toast's current state on a toastable page);</li>
 *   <li>set runtime-settable properties ({@code .TextSpans}, {@code .Text} through {@code UiText}, {@code .Visible},
 *       {@code .Disabled}, {@code .Value}, {@code .AssetPath}, {@code .Background}, the tooltips, a named style by
 *       {@code Value.ref}, an {@code Anchor} as a whole object) on ids the live document declares, or on rows through
 *       an index the last build recorded ({@code LedgerIndex}), never one recomputed;</li>
 *   <li>clear and re-append a host that IS a scroll group or lies inside one (the kit's painters clear only the host
 *       they are given), and set every {@code .Visible} the change may have moved;</li>
 *   <li>bind events on the elements appended in this same update, and only those;</li>
 *   <li>answer false when a partial cannot tell the truth (the shape moved, nothing painted yet, a row the last build
 *       never drew): the base then reopens the page. Commit what it painted (its index, its model, its selection)
 *       to the page's fields only once it knows it answers true, since the reopen builds from those fields.</li>
 * </ul>
 *
 * <p>{@code repaintInPlace} MUST NOT:
 * <ul>
 *   <li>set, clear or append under a selector the live document lacks: that disconnects the player;</li>
 *   <li>clear an ancestor of a scroll group: that makes the group anew, at its top;</li>
 *   <li>bind an element that is already live (a button bound in {@code build}): it fires twice. Bind such a control
 *       once per build and dispatch on the page's live state;</li>
 *   <li>set a layout leaf or {@code KeepScrollPosition} from Java ({@code KeepScrollPosition: true} is markup only);</li>
 *   <li>call {@code sendUpdate} (either form), {@code rebuild()}, {@code openCustomPage}, {@code close} or
 *       {@code refresh}: the base answers, exactly once;</li>
 *   <li>answer true for a change of view, a different list or document (a tab, a filter, a search, a sort, a page
 *       turn, a dialogue node, a record opened as its own page): that keeps its reopen, landing at the top, written
 *       {@code openCustomPage(...)} with {@code // REOPEN-OK: <reason>} on its line or the line above. Picking a row
 *       in a list beside its reading pane is not one: it is answered in place, so the list keeps its place
 *       ({@code ReputationPage}, {@code StancePage}, {@code AlmanacPage});</li>
 *   <li>run off the world thread or from a timer: {@code refresh} answers a page event (R804), or a task queued on
 *       the viewer's world thread (never a timer) that first checks the page is not dismissed and is still the
 *       player's open page, as {@code PartyInvitePage.repaintNow} does.</li>
 * </ul>
 * A throw from the hook is logged and the page reopens, but a hook should not lean on that.
 *
 * <p><b>The gates.</b> Every main source in the family is scanned: zc's by the wiring root's
 * {@code EngineSeamHygieneTest}, the MMO's, its {@code api} module's and every other sibling mod's by the MMO's
 * {@code RepoHygieneTest} (rule 14). A reopen of a page by itself ({@code openCustomPage} given {@code this} or
 * {@code Own.this}, or a {@code new} copy of the file's own class from instance code; a static opener is fine),
 * {@code rebuild()} and {@code sendUpdate(..., true)} each count against the file's entry in that test's
 * {@code REOPEN_CEILINGS} (no entry: zero), unless its line or the line above carries {@code // REOPEN-OK: <reason>};
 * a page class extending the engine's page types directly must be on that test's {@code DIRECT_PAGE_BASES}. Entries
 * are keyed by the path under {@code src/main/java/}. The gate fails a count over its entry AND an entry left above
 * its count, so converting a page lowers its entry in the same change (removed at zero), and rebasing a page onto
 * this base removes it from {@code DIRECT_PAGE_BASES}. Never add or raise an entry.
 *
 * <p><b>Back.</b> This base also owns the family's one Back ({@link PageBack}): a page writes its screen in
 * {@link #buildPage}, and {@link #build} (final) then adds the one Back control ({@link PageBackDock}) whenever the page
 * has a way back, and answers its click. A page reached from another page's click gets one with no code of its own;
 * a page opened from the world gets none. A page never draws or binds a Back of its own: it asks
 * {@link #goBack} when finishing should return, {@link #handOver} when its successor should stand in its place, and
 * overrides {@link #standsForWorld} only if it stands for a character the way a conversation does.
 */
public abstract class ZigPage<T> extends InteractiveCustomUIPage<T> {

    /** The page whose event is being answered on this thread: a page first built inside it takes Back to it. */
    private static final ThreadLocal<ZigPage<?>> ANSWERING = new ThreadLocal<>();

    /** What the build in progress on this thread noted about itself ({@link #notePaintedMenu}). */
    private static final ThreadLocal<BuildNotes> BUILDING = new ThreadLocal<>();

    /** Where this page's Back goes; null shows no Back. */
    @Nullable private PageBack back;

    /** Set by the first build: a way back is adopted once, when the page is first shown. */
    private boolean built;

    protected ZigPage(@Nonnull PlayerRef playerRef, @Nonnull CustomPageLifetime lifetime,
                      @Nonnull BuilderCodec<T> eventDataCodec) {
        super(playerRef, lifetime, eventDataCodec);
    }

    /**
     * Write the page's screen: what a page's {@code build} once was. The base runs it on every build (an open, a
     * reopen, a {@code rebuild}) and then adds the Back control when this page has a way back. It must not throw.
     */
    protected abstract void buildPage(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd,
                                      @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store);

    /**
     * The engine's build: the page's own {@link #buildPage}, then the one Back control when the page has a way back.
     * The first build adopts the way back (see {@link PageBack}).
     */
    @Override
    public final void build(@Nonnull Ref<EntityStore> ref, @Nonnull UICommandBuilder cmd,
                            @Nonnull UIEventBuilder events, @Nonnull Store<EntityStore> store) {
        if (!built) {
            built = true;
            try {
                adoptBack();
            } catch (Throwable t) {
                // A build must not throw: a way back that cannot be read is none, and the X still closes the page.
                back = null;
                SafeLog.warn("[ui] " + getClass().getSimpleName() + " could not take its Back", t);
            }
        }
        BuildNotes outer = BUILDING.get();
        BuildNotes notes = new BuildNotes();
        BUILDING.set(notes);
        try {
            buildPage(ref, cmd, events, store);
        } finally {
            if (outer == null) {
                BUILDING.remove();
            } else {
                BUILDING.set(outer);
            }
        }
        if (back != null && back.fromMenu() && notes.paintedMenu) {
            // A tab of the shared menu opened a menu page: the rail is its way around, so it shows no Back.
            back = null;
        }
        if (back != null) {
            try {
                PageBackDock.paint(cmd, events, getClass());
            } catch (Throwable t) {
                SafeLog.warn("[ui] " + getClass().getSimpleName() + " could not paint its Back", t);
            }
        }
    }

    /**
     * Answer the Back control's click here, before the page's codec reads the event; run every other event with this
     * page marked as the one answering, so a page its click first builds takes Back to it.
     */
    @Override
    public void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store, String rawData) {
        if (PageBack.isBackEvent(rawData)) {
            answerBack(ref, store);
            return;
        }
        ZigPage<?> outer = ANSWERING.get();
        ANSWERING.set(this);
        try {
            super.handleDataEvent(ref, store, rawData);
        } finally {
            if (outer == null) {
                ANSWERING.remove();
            } else {
                ANSWERING.set(outer);
            }
        }
    }

    /** Where this page's Back goes, or null when it shows none. */
    @Nullable
    protected final PageBack back() {
        return back;
    }

    /**
     * Return where this page came from, as its Back would: for a page whose work is done (a pick made, a confirm
     * answered) and whose opener should come back at the view it was left at. False when it has no way back, so the
     * caller still answers its event (close, or repaint).
     */
    protected final boolean goBack(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        PageBack to = back;
        if (to == null) {
            return false;
        }
        try {
            return to.go(ref, store);
        } catch (Throwable t) {
            SafeLog.warn("[ui] " + getClass().getSimpleName() + " could not go back", t);
            return false;
        }
    }

    /**
     * Run {@code open}, whose page stands in this page's place: it takes this page's own way back (none when this
     * page has none) rather than a Back to this page. For a page replaced by its successor, a step that should not be
     * stepped back into (a pick that opens the page it was picked for).
     */
    protected final void handOver(@Nonnull Runnable open) {
        PageBack.handingOver(back, playerRef == null ? null : playerRef.getUuid(), open);
    }

    /**
     * True for a page that stands for a character in the world the way a conversation does: it takes no Back, and a
     * page its click opens takes none either (an answer that opens a shop opens it from the character). False here.
     */
    protected boolean standsForWorld() {
        return false;
    }

    /**
     * The shared menu's note, from inside a build: this page paints the menu's rail, so a Back the menu's own tab
     * handed it is dropped. A no-op outside a build.
     */
    public static void notePaintedMenu() {
        BuildNotes notes = BUILDING.get();
        if (notes != null) {
            notes.paintedMenu = true;
        }
    }

    /** {@link PageBack#here}: Back to the page answering a click on this thread, or null. */
    @Nullable
    static PageBack answeringBack() {
        ZigPage<?> from = ANSWERING.get();
        return from == null || from.standsForWorld() ? null : PageBack.toPage(from);
    }

    /** Take the way back this page is first built with: a handed-over one, else Back to the page whose click opened it. */
    private void adoptBack() {
        if (standsForWorld()) {
            return;
        }
        UUID me = playerRef == null ? null : playerRef.getUuid();
        PageBack.Handoff handed = PageBack.strongWaiting(me) ? PageBack.take(me) : null;
        if (handed != null) {
            back = handed.back;
        } else {
            ZigPage<?> from = ANSWERING.get();
            if (from != null && from != this && !from.standsForWorld() && me != null
                    && me.equals(from.playerRef.getUuid())) {
                // Reopened as its own class from its own click (a tab, a filter): it keeps the way back it had.
                back = from.getClass() == getClass() ? from.back : PageBack.toPage(from);
                if (back != null && PageBack.openingFromMenu()) {
                    back = back.markedFromMenu();
                }
            } else {
                PageBack.Handoff weak = PageBack.take(me);
                back = weak != null ? weak.back : null;
            }
        }
        trimChain();
    }

    /** Keep at most {@link PageBack#MAX_DEPTH} ways back behind this page, and never one that leads back to it. */
    private void trimChain() {
        ZigPage<?> at = this;
        for (int depth = 1; at != null && at.back != null; depth++) {
            ZigPage<?> next = at.back.page();
            if (depth >= PageBack.MAX_DEPTH || next == this) {
                at.back = null;
                return;
            }
            at = next;
        }
    }

    /** Back's click: go back, or close when the way back no longer opens anything, so the click is always answered. */
    private void answerBack(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        if (goBack(ref, store)) {
            return;
        }
        close();
    }

    /** What one build noted about itself. */
    private static final class BuildNotes {
        boolean paintedMenu;
    }

    /**
     * Answer an event whose click changed what this page shows: in place when this page is the one open and
     * {@link #repaintInPlace} answers true (one partial update, the scroll kept), else by opening the page again, the
     * one reopen this base makes. Every call answers the event exactly once, so it is an exit of its own: call it
     * last, once, on the world thread: inside {@code handleDataEvent}, or from a task queued on the viewer's world
     * thread (never a timer) that first checks the page is not dismissed and is still the player's open page
     * ({@code PartyInvitePage.repaintNow}).
     */
    protected final void refresh(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        Player player = playerOf(ref, store);
        if (player == null) {
            // Nobody to reopen for: still answer, so a client never waits on its click.
            sendUpdate(new UICommandBuilder(), new UIEventBuilder(), false);
            return;
        }
        if (player.getPageManager().getCustomPage() == this) {
            UICommandBuilder cmd = new UICommandBuilder();
            UIEventBuilder events = new UIEventBuilder();
            boolean inPlace;
            try {
                inPlace = repaintInPlace(cmd, events, ref, store);
                if (inPlace) {
                    carryInPlace(cmd);
                }
            } catch (Throwable t) {
                // The hook or the base's carry threw: the reopen below still answers the click.
                SafeLog.warn("[ui] " + getClass().getSimpleName() + " could not repaint in place; it reopens", t);
                inPlace = false;
            }
            if (inPlace) {
                sendUpdate(cmd, events, false);
                return;
            }
        }
        player.getPageManager().openCustomPage(ref, store, this); // REOPEN-OK: the base's one fallback
    }

    /**
     * Repaint what the click changed into {@code cmd} and {@code events}, which the base then sends as one partial
     * update; answer false to have the page reopen instead. The class javadoc lists what it may and must not do.
     * False here, so a page that does not override it reopens as it always has.
     */
    protected boolean repaintInPlace(@Nonnull UICommandBuilder cmd, @Nonnull UIEventBuilder events,
                                     @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        return false;
    }

    /**
     * What every in-place answer carries beside the page's own repaint: nothing here; {@code ToastablePage} adds its
     * toast's current state. A base's step, never a page's.
     */
    protected void carryInPlace(@Nonnull UICommandBuilder cmd) {
    }

    @Nullable
    private static Player playerOf(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        try {
            return ref.isValid() ? store.getComponent(ref, Player.getComponentType()) : null;
        } catch (Throwable t) {
            return null;
        }
    }
}
