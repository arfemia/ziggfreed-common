package com.ziggfreed.common.track.tree;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.packets.interface_.CustomPageLifetime;
import com.hypixel.hytale.server.core.entity.entities.Player;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.ui.toast.ToastablePage;
import com.ziggfreed.common.util.SafeLog;

/**
 * The page base of every page a player makes picks on (a track's Road and Talent tree, its Choose screen and Compare, a
 * menu that spends a suggested build): a kit page ({@link ToastablePage}) holding the {@link PickWindow} its picks stay
 * undoable in, so the undo window ends when the player leaves (the close button, the client's dismiss, another page
 * opened over it) on every such page, and no page can forget it: {@link #onDismiss} is this base's alone. A page's own
 * repaint goes through {@link #repaint}, a move to another page of the same window through {@link #hop} (the next page
 * built with {@link #window()}), and neither ends it. A page that joined its window by a hop goes back by the family's
 * one Back (or {@code goBack}) to the page it hopped from, a page of the same window: that keeps it too
 * ({@link #handleDataEvent}).
 */
public abstract class PickPage<T> extends ToastablePage<T> {

    @Nonnull private final PickWindow window;

    /** Joined the window of the page it was opened from by a hop, so its way back is a page of that window. */
    private final boolean joined;

    /** A page opening a new window for its player. */
    protected PickPage(@Nonnull PlayerRef playerRef, @Nonnull CustomPageLifetime lifetime,
            @Nonnull BuilderCodec<T> eventDataCodec) {
        this(playerRef, lifetime, eventDataCodec, null);
    }

    /** A page joining {@code joining}, the window of the page it was opened from by a hop (null opens a new one). */
    protected PickPage(@Nonnull PlayerRef playerRef, @Nonnull CustomPageLifetime lifetime,
            @Nonnull BuilderCodec<T> eventDataCodec, @Nullable PickWindow joining) {
        super(playerRef, lifetime, eventDataCodec);
        this.window = joining != null ? joining : PickWindow.of(playerRef.getUuid());
        this.joined = joining != null;
    }

    /** The window this page's picks are undoable in: what a page it hops to is built with. */
    @Nonnull
    public final PickWindow window() {
        return window;
    }

    /**
     * Answer an event: on a page that joined its window, inside that window ({@link PickWindow#answer}), since its way
     * back (the page base's Back, a finish's {@code goBack}) opens the page it hopped from, a page of the same window,
     * which is a hop back that keeps the picks undoable; the window still ends once the event leaves the player on none
     * of its pages (a close, another screen). A page that opened its own window answers as any page does, so leaving it
     * ends the window at its dismiss.
     */
    @Override
    public final void handleDataEvent(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            String rawData) {
        if (!joined) {
            super.handleDataEvent(ref, store, rawData);
            return;
        }
        window.answer(() -> super.handleDataEvent(ref, store, rawData), () -> onPageOfWindow(ref, store));
    }

    /** Is the player at {@code ref} on a page of this window now? No, when that cannot be read. */
    private boolean onPageOfWindow(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        try {
            Player player = ref.isValid() ? store.getComponent(ref, Player.getComponentType()) : null;
            return player != null && player.getPageManager().getCustomPage() instanceof PickPage<?> open
                    && open.window == window;
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * Show what now stands (its own repaint), keeping the window open: the base's {@link #refresh}, in place where the
     * page overrides {@link #repaintInPlace}, else this page opened again, a dismiss the window keeps.
     */
    protected final void repaint(@Nonnull Player player, @Nonnull Ref<EntityStore> ref,
            @Nonnull Store<EntityStore> store) {
        window.reopen(() -> refresh(ref, store));
    }

    /**
     * Open {@code next}, a page of this same window (built with {@link #window()}), in this page's place, keeping the
     * window open; a page built with another window is opened as a page of its own, ending this one's.
     */
    protected final void hop(@Nonnull Player player, @Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull PickPage<?> next) {
        if (next.window() != window) {
            player.getPageManager().openCustomPage(ref, store, next);
            return;
        }
        window.hop(() -> player.getPageManager().openCustomPage(ref, store, next));
    }

    /** The page went: unless by a repaint or a hop, the player left the window, and its picks are undoable no more. */
    @Override
    public final void onDismiss(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store) {
        try {
            window.dismissed();
        } catch (Throwable t) {
            SafeLog.fine("[tree] could not close a page's undo window: " + t.getMessage());
        }
        super.onDismiss(ref, store);
    }
}
