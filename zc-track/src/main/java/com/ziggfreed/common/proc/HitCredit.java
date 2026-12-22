package com.ziggfreed.common.proc;

import java.lang.ref.WeakReference;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.WeakHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.entity.effect.ActiveEntityEffect;
import com.hypixel.hytale.server.core.meta.MetaKey;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.effect.landing.EffectLandings;

/**
 * What a hit is credited to, in a consumer's own words (the tracks it trains, say), kept on the hit and carried by the
 * effects that hit put on. The engine deals an effect's damage as a tick that names the effect and who put it on and
 * nothing of the hit behind it, so a consumer asking what landed a kill reads {@link #putOnBy} for a tick, then
 * {@link #lastBlow}, and {@link #of} for any other hit.
 *
 * <p>An effect a proc puts on carries the hit the proc answered and the track its talent sits on, on whichever foe it
 * lands. Any other effect (a weapon's own poison, one a chain put on) carries its owner's last direct hit on its
 * wearer, as that stood when it landed; a hit landed later never takes it over. An effect put on again by the same
 * holder's proc takes the newer hit's credit, and one another holder puts on again is that holder's.
 *
 * <p>A consumer {@link #keep keeps} its words on a hit once it knows them, which may be after the hit's procs ran: the
 * effect holds the hit's note, never a copy, so either order reads the same. Nothing kept here holds an entity or a
 * hit, so a world that closes on a burning creature is not held open. World thread for the writes; any thread reads.
 */
public final class HitCredit {

    /**
     * Where an effect came from: the hit and the talent, side by side. Which of the two a tick of it is credited to is
     * the consumer's to say.
     *
     * @param blow  the words kept on the hit that put it on; empty for a proc about no hit the holder dealt (a block, a
     *              dodge, a hit taken) and for a hit nobody credited
     * @param track the track the proc's talent sits on ({@link ProcAsset#track}), or null for an effect of no talent
     */
    public record PutOn(@Nonnull List<String> blow, @Nullable String track) {
    }

    /** One hit's words, shared by the hit and the effects it put on; empty until kept. */
    private static final class Note {
        @Nullable
        private volatile List<String> words;

        @Nonnull
        private List<String> read() {
            List<String> kept = words;
            return kept == null ? List.of() : kept;
        }
    }

    private record Applied(@Nonnull WeakReference<Ref<EntityStore>> by, @Nullable Note blow, @Nullable String track) {
    }

    private static final class Meta {
        static final MetaKey<Note> NOTE = Damage.META_REGISTRY.registerMetaObject();
    }

    private static final Map<ActiveEntityEffect, Applied> APPLIED = Collections.synchronizedMap(new WeakHashMap<>());

    /** Each struck entity's last direct hit by each who struck it. */
    private static final Map<Ref<EntityStore>, Map<Ref<EntityStore>, Note>> LAST =
            Collections.synchronizedMap(new WeakHashMap<>());

    /** Notes each effect no proc noted as it lands (the every-tick look at a creature lately struck). */
    static final EffectLandings.Watcher WATCHER = new EffectLandings.Watcher() {

        @Override
        public boolean listening() {
            return !LAST.isEmpty();
        }

        @Override
        public void seen(@Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> carrier,
                @Nonnull ActiveEntityEffect active) {
            HitCredit.seen(carrier, active);
        }
    };

    private HitCredit() {
    }

    /** Keep {@code words} as what {@code damage} is credited to; a second call replaces the first. */
    public static void keep(@Nonnull Damage damage, @Nonnull List<String> words) {
        note(damage).words = List.copyOf(words);
    }

    /** What {@link #keep} kept on {@code damage}, or null when nothing was. */
    @Nullable
    public static List<String> of(@Nonnull Damage damage) {
        Note note = damage.getIfPresentMetaObject(Meta.NOTE);
        return note == null ? null : note.words;
    }

    /** Note {@code damage} as {@code attacker}'s last direct hit on {@code victim}; nothing for an effect's tick. */
    public static void landed(@Nonnull Damage damage, @Nonnull Ref<EntityStore> attacker,
            @Nonnull Ref<EntityStore> victim) {
        if (!(damage.getSource() instanceof Damage.EntityEffectSource)) {
            LAST.computeIfAbsent(victim, key -> Collections.synchronizedMap(new WeakHashMap<>()))
                    .put(attacker, note(damage));
        }
    }

    /** What {@code attacker}'s last direct hit on {@code victim} is credited to; empty for none. */
    @Nonnull
    public static List<String> lastBlow(@Nonnull Ref<EntityStore> attacker, @Nonnull Ref<EntityStore> victim) {
        Note last = last(attacker, victim);
        return last == null ? List.of() : last.read();
    }

    /**
     * Note that {@code by} put {@code effect} on: with the hit {@code blow} (null for none) and for a talent on
     * {@code track} (null for none). Every effect a proc puts on is noted here; a consumer that puts one on for a hit
     * of its own may call it too. Nothing for an effect the engine does not say {@code by} owns, whose ticks are not
     * theirs.
     */
    public static void putOn(@Nullable ActiveEntityEffect effect, @Nonnull Ref<EntityStore> by, @Nullable Damage blow,
            @Nullable String track) {
        if (effect != null && by.equals(effect.getOwner())) {
            APPLIED.put(effect, new Applied(new WeakReference<>(by), blow == null ? null : note(blow), track));
        }
    }

    /**
     * Where the effect that dealt the tick {@code damage} came from; null for a hit that is no effect's tick, and for
     * an effect nothing was noted of since its owner put it on.
     */
    @Nullable
    public static PutOn putOnBy(@Nonnull Damage damage) {
        if (!(damage.getSource() instanceof Damage.EntityEffectSource source)) {
            return null;
        }
        Applied applied = noted(source.getEffect(), source.getRef());
        return applied == null ? null
                : new PutOn(applied.blow() == null ? List.of() : applied.blow().read(), applied.track());
    }

    /** {@code carrier} wears {@code active}: unless it is noted already, it is its owner's last direct hit's. */
    static void seen(@Nonnull Ref<EntityStore> carrier, @Nonnull ActiveEntityEffect active) {
        Ref<EntityStore> owner = active.getOwner();
        if (owner == null || noted(active, owner) != null) {
            return;
        }
        Note last = last(owner, carrier);
        if (last != null) {
            APPLIED.put(active, new Applied(new WeakReference<>(owner), last, null));
        }
    }

    /** What was noted of {@code effect} while {@code owner} put it on, or null. */
    @Nullable
    private static Applied noted(@Nonnull ActiveEntityEffect effect, @Nonnull Ref<EntityStore> owner) {
        Applied applied = APPLIED.get(effect);
        return applied != null && owner.equals(applied.by().get()) ? applied : null;
    }

    @Nullable
    private static Note last(@Nonnull Ref<EntityStore> attacker, @Nonnull Ref<EntityStore> victim) {
        Map<Ref<EntityStore>, Note> struck = LAST.get(victim);
        return struck == null ? null : struck.get(attacker);
    }

    @Nonnull
    private static Note note(@Nonnull Damage damage) {
        Note held = damage.getIfPresentMetaObject(Meta.NOTE);
        if (held == null) {
            held = new Note();
            damage.putMetaObject(Meta.NOTE, held);
        }
        return held;
    }
}
