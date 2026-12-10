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
 * built with {@link #window()}), and neither ends it.
 */
public abstract class PickPage<T> extends ToastablePage<T> {

    @Nonnull private final PickWindow window;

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
    }

    /** The window this page's picks are undoable in: what a page it hops to is built with. */
    @Nonnull
    public final PickWindow window() {
        return window;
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
