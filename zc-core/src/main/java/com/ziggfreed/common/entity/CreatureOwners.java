package com.ziggfreed.common.entity;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.Universe;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.inventory.PlayerAccess;
import com.ziggfreed.common.util.SafeLog;

/**
 * Who a creature acts for: the one player whose companion, pet or summon it is, the one answer every module asks (an
 * aura reaching a player's companions, a proc on a companion's hit, a hit about to land on one, an order to them, a
 * heal looking for them). The engine records no owner on a creature, so the answer comes from {@link Source}s: the
 * mods that keep companions each register one under their own id and {@code Order} (lower asked first, then by id), and
 * the library's own record of who tamed a game animal ({@link #installDefault}, filled by zc-entity's
 * {@code CreatureTamers}) is asked last, so a mod that keeps a creature's owner always wins over who tamed it first. The
 * first source that knows answers, so a creature has one owner or none, never two; an owner who is offline or in
 * another world still owns it ({@link #ownerOf}), but has no entity beside it ({@link #ownerIn}), so nothing they hold
 * reaches it until they come back.
 *
 * <p>On a server running the library alone the default answers for every game animal a player tamed there; a creature
 * nobody answers for has no owner. A tamed animal still counts as tamed through zc-entity's {@code Zig_Tamed} NPC group
 * whatever answers here.
 *
 * <p>World thread: a source reads the creature's components through the caller's accessor and is cheap (a component
 * read or a map lookup), since an aura asks it of every creature in reach a few times a second. A source never throws
 * past the seam (a throw reads as no answer from it).
 */
public final class CreatureOwners {

    /** One answer: the player {@code creature} acts for, or null when this source knows none. */
    @FunctionalInterface
    public interface Source {

        /** The owning player's id, or null. World thread; cheap. */
        @Nullable
        UUID ownerOf(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> creature);
    }

    /** One registered source: its id, its place in the asking order, and the source. */
    private record Registered(@Nonnull String id, int order, @Nonnull Source source) {
    }

    private static final Comparator<Registered> ASKING_ORDER = Comparator.comparingInt(Registered::order)
            .thenComparing(r -> r.id().toLowerCase(Locale.ROOT));

    /** The registered sources in asking order; replaced whole on a change, so a reader never sees half a list. */
    private static volatile List<Registered> sources = List.of();

    @Nullable
    private static volatile Source fallback;

    private static final AtomicBoolean FALLBACK_SAID = new AtomicBoolean();

    private CreatureOwners() {
    }

    /**
     * Register (or replace) the source under {@code id}, a mod's own namespace, asked at {@code order} (lower first; a
     * mod that keeps companion records of its own registers at 0 or above).
     */
    public static synchronized void register(@Nonnull String id, int order, @Nonnull Source source) {
        List<Registered> next = new ArrayList<>();
        for (Registered one : sources) {
            if (!one.id().equalsIgnoreCase(id)) {
                next.add(one);
            }
        }
        next.add(new Registered(id, order, source));
        next.sort(ASKING_ORDER);
        sources = List.copyOf(next);
    }

    /** Take the source under {@code id} out (a mod shutting down). */
    public static synchronized void unregister(@Nonnull String id) {
        List<Registered> next = new ArrayList<>();
        for (Registered one : sources) {
            if (!one.id().equalsIgnoreCase(id)) {
                next.add(one);
            }
        }
        sources = List.copyOf(next);
    }

    /** Install the library's own answer, asked after every registered source (zc-entity's record of tamers). */
    public static void installDefault(@Nonnull Source source) {
        fallback = source;
    }

    /**
     * The player {@code creature} acts for, or null: none for a player, for a creature no source knows, and when it
     * cannot be read. World thread; never throws.
     */
    @Nullable
    public static UUID ownerOf(@Nonnull ComponentAccessor<EntityStore> accessor, @Nullable Ref<EntityStore> creature) {
        if (creature == null || !creature.isValid()) {
            return null;
        }
        try {
            if (accessor.getComponent(creature, PlayerRef.getComponentType()) != null) {
                return null;
            }
        } catch (Throwable t) {
            return null;
        }
        for (Registered one : sources) {
            UUID owner = ask(one.source(), accessor, creature);
            if (owner != null) {
                return owner;
            }
        }
        Source library = fallback;
        if (library == null) {
            if (FALLBACK_SAID.compareAndSet(false, true)) {
                SafeLog.info("[creatures] the library's record of tamers is not installed, so only a mod that keeps "
                        + "companions names a creature's owner");
            }
            return null;
        }
        return ask(library, accessor, creature);
    }

    @Nullable
    private static UUID ask(@Nonnull Source source, @Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> creature) {
        try {
            return source.ownerOf(accessor, creature);
        } catch (Throwable t) {
            SafeLog.fine("[creatures] a creature-owner source failed: " + t.getMessage());
            return null;
        }
    }

    /** Does {@code creature} act for some player? World thread; never throws. */
    public static boolean isOwned(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> creature) {
        return ownerOf(accessor, creature) != null;
    }

    /**
     * Does {@code creature} act for the player at {@code player}? False for the player themself and when either cannot
     * be read. World thread; never throws.
     */
    public static boolean ownedBy(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> creature, @Nonnull Ref<EntityStore> player) {
        UUID owner = ownerOf(accessor, creature);
        if (owner == null || !player.isValid()) {
            return false;
        }
        try {
            PlayerRef ref = PlayerAccess.playerRef(accessor, player);
            return ref != null && owner.equals(ref.getUuid());
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * The owning player's entity in {@code creature}'s own world, or null when it has none, or its owner is offline or
     * stands in another world. World thread; never throws.
     */
    @Nullable
    public static Ref<EntityStore> ownerIn(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nullable Ref<EntityStore> creature) {
        UUID owner = ownerOf(accessor, creature);
        if (owner == null || creature == null) {
            return null;
        }
        try {
            PlayerRef player = Universe.get().getPlayer(owner);
            Ref<EntityStore> ref = player == null ? null : player.getReference();
            return ref != null && ref.isValid() && ref.getStore() == creature.getStore() ? ref : null;
        } catch (Throwable t) {
            return null;
        }
    }

    /** The registered source ids in asking order, for an admin line or a test. */
    @Nonnull
    public static List<String> sourceIds() {
        List<String> out = new ArrayList<>();
        for (Registered one : sources) {
            out.add(one.id());
        }
        return out;
    }

    /** Clear every source and the default (a test). */
    static synchronized void resetForTests() {
        sources = List.of();
        fallback = null;
        FALLBACK_SAID.set(false);
    }
}
