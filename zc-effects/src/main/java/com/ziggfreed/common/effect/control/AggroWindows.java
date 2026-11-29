package com.ziggfreed.common.effect.control;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Predicate;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Resource;
import com.hypixel.hytale.component.ResourceType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.stats.condition.ControlKind;
import com.ziggfreed.common.util.SafeLog;

/**
 * One world's open aggro windows, kept as an ECS resource of that world's entity store, so a world that goes away
 * takes its windows with it and nothing else holds them. Keyed by the source's entity index; the newest window sorts
 * last, so where two taunts reach one creature the later one wins the sweep. Beside them, the creatures pinned onto
 * one taunter each ({@link Pin}), which outrank every window on the creature they hold. World thread only.
 */
public final class AggroWindows implements Resource<EntityStore> {

    private static volatile ResourceType<EntityStore, AggroWindows> type;

    private static final AtomicBoolean WARNED_MISSING = new AtomicBoolean();

    private final Map<Integer, AggroWindow> windows = new LinkedHashMap<>();

    /**
     * One creature pinned onto a taunter until a time ({@link AggroControl#tauntOne}), kept by the creature's entity
     * index: a creature holds one pin at a time, the newest. Whether the creature took it (its own attitude toward
     * the taunter is hostile or neutral, as an area taunt asks) is recorded by the sweep, and only a pin it took
     * makes the attitude provider answer hostile, so a friendly creature the holder struck never turns on them. Its
     * kind of control (a taunt, or a decoy's draw) is what the creature's rules are asked of each sweep: a creature
     * that comes to shrug it is let go and the pin ends. A forgetting pin ({@link AggroControl#forgetOne}) is the
     * other way round: for its time the creature ignores the one it names and forgets it every sweep.
     */
    static final class Pin {

        @Nonnull private final Ref<EntityStore> creature;
        @Nonnull private final Ref<EntityStore> taunter;
        private final long endsAtNanos;
        @Nonnull private final ControlKind kind;
        private final boolean ignores;
        private boolean taken;

        Pin(@Nonnull Ref<EntityStore> creature, @Nonnull Ref<EntityStore> taunter, long endsAtNanos,
                @Nonnull ControlKind kind) {
            this(creature, taunter, endsAtNanos, kind, false);
        }

        Pin(@Nonnull Ref<EntityStore> creature, @Nonnull Ref<EntityStore> taunter, long endsAtNanos,
                @Nonnull ControlKind kind, boolean ignores) {
            this.creature = creature;
            this.taunter = taunter;
            this.endsAtNanos = endsAtNanos;
            this.kind = kind;
            this.ignores = ignores;
        }

        /** Does the creature ignore and forget the one it names, rather than turn on it? */
        boolean ignores() {
            return ignores;
        }

        /** The kind of control the pin is (a taunt, a decoy's draw). */
        @Nonnull
        ControlKind kind() {
            return kind;
        }

        @Nonnull
        Ref<EntityStore> creature() {
            return creature;
        }

        @Nonnull
        Ref<EntityStore> taunter() {
            return taunter;
        }

        /** Did the last sweep find the creature willing to take the taunt? */
        boolean taken() {
            return taken;
        }

        void taken(boolean took) {
            taken = took;
        }

        /**
         * Still running at {@code nowNanos}: both refs live (a taunter that left its world's store is gone) and time
         * left. A dead taunter ends it too, which the sweep reads ({@link #endedPins}).
         */
        boolean isLive(long nowNanos) {
            return creature.isValid() && taunter.isValid() && nowNanos < endsAtNanos;
        }
    }

    private final Map<Integer, Pin> pins = new LinkedHashMap<>();

    /** Each wearer's worn aggro ignores ({@link AggroIgnoreWatch}), by the wearer's entity index. */
    private final Map<Integer, List<IgnoreEntry>> ignores = new LinkedHashMap<>();

    /** Each calmed creature's calm, by the creature's entity index: one at a time, the newest. */
    private final Map<Integer, Calm> calms = new LinkedHashMap<>();

    /**
     * True while the sweep asks the other attitude providers what a creature thinks of a taunter without this
     * library's answer (a taunt never turns a friendly creature), so the provider stands aside for that one call.
     */
    boolean muted;

    /** Name the registered resource type. Called once, from {@link ControlBootstrap}. */
    static void install(@Nonnull ResourceType<EntityStore, AggroWindows> registered) {
        type = registered;
    }

    /**
     * The windows of the world {@code accessor} belongs to, or null when the resource is not registered (reported
     * once) or cannot be read.
     */
    @Nullable
    static AggroWindows of(@Nonnull ComponentAccessor<EntityStore> accessor) {
        ResourceType<EntityStore, AggroWindows> registered = type;
        if (registered == null) {
            if (WARNED_MISSING.compareAndSet(false, true)) {
                SafeLog.warn("[control] the aggro windows were not registered at setup, so taunts and aggro drops do"
                        + " nothing this boot");
            }
            return null;
        }
        try {
            return accessor.getResource(registered);
        } catch (Throwable t) {
            SafeLog.fine("[control] could not read the aggro windows: " + t.getMessage());
            return null;
        }
    }

    /** Whether two live refs name one entity in one store (a gone entity's index may already be reused). */
    static boolean sameEntity(@Nullable Ref<EntityStore> a, @Nullable Ref<EntityStore> b) {
        if (a == null || b == null || !a.isValid() || !b.isValid()) {
            return false;
        }
        return a == b || (a.getIndex() == b.getIndex() && a.getStore() == b.getStore());
    }

    boolean isEmpty() {
        return windows.isEmpty();
    }

    /** Open {@code window} for its source, replacing any it had, as the newest. */
    void open(@Nonnull AggroWindow window) {
        Integer key = window.source().getIndex();
        windows.remove(key);
        windows.put(key, window);
    }

    /** The window {@code source} has open, or null. */
    @Nullable
    AggroWindow get(@Nullable Ref<EntityStore> source) {
        if (source == null || windows.isEmpty()) {
            return null;
        }
        AggroWindow window = windows.get(source.getIndex());
        return window != null && window.isFor(source) ? window : null;
    }

    /** Close the window {@code source} has open. */
    boolean close(@Nullable Ref<EntityStore> source) {
        AggroWindow window = get(source);
        return window != null && windows.remove(source.getIndex(), window);
    }

    /** Drop every window that has ended or whose source is gone, and answer the rest, oldest first. */
    @Nonnull
    List<AggroWindow> live(long nowNanos) {
        List<AggroWindow> live = new ArrayList<>(windows.size());
        Iterator<AggroWindow> it = windows.values().iterator();
        while (it.hasNext()) {
            AggroWindow window = it.next();
            if (window.isLive(nowNanos)) {
                live.add(window);
            } else {
                it.remove();
            }
        }
        return live;
    }

    /** Close every one-pass drop: its sweep has run. */
    void closeDrops() {
        windows.values().removeIf(window -> window.kind() == AggroWindow.Kind.DROP);
    }

    /** Is any creature pinned? */
    boolean hasPins() {
        return !pins.isEmpty();
    }

    /** Pin a creature, replacing any pin it had. */
    void pin(@Nonnull Pin pin) {
        pins.put(pin.creature().getIndex(), pin);
    }

    /** End {@code pin} now (its creature's rules came to shrug it). */
    void unpin(@Nonnull Pin pin) {
        pins.remove(pin.creature().getIndex(), pin);
    }

    /** The live pin on {@code creature}, or null. */
    @Nullable
    Pin pinOn(@Nullable Ref<EntityStore> creature) {
        if (creature == null || pins.isEmpty()) {
            return null;
        }
        Pin pin = pins.get(creature.getIndex());
        return pin != null && sameEntity(pin.creature(), creature) && pin.isLive(System.nanoTime()) ? pin : null;
    }

    /**
     * Take every pin that has ended out (its time is up, a ref is gone, or {@code taunterDown} says its taunter is
     * down: dead), and answer those whose creature still stands (to let go of its taunter).
     */
    @Nonnull
    List<Pin> endedPins(long nowNanos, @Nonnull Predicate<Ref<EntityStore>> taunterDown) {
        if (pins.isEmpty()) {
            return List.of();
        }
        List<Pin> ended = new ArrayList<>();
        Iterator<Pin> it = pins.values().iterator();
        while (it.hasNext()) {
            Pin pin = it.next();
            if (!pin.isLive(nowNanos) || taunterDown.test(pin.taunter())) {
                it.remove();
                if (pin.creature().isValid()) {
                    ended.add(pin);
                }
            }
        }
        return ended;
    }

    /** Is any aggro ignore or calm open? */
    boolean hasIgnores() {
        return !ignores.isEmpty() || !calms.isEmpty();
    }

    /** Record {@code entry} as worn, replacing one of the same effect on the same wearer. */
    void wear(@Nonnull IgnoreEntry entry) {
        List<IgnoreEntry> worn = ignores.computeIfAbsent(entry.wearer().getIndex(), k -> new ArrayList<>());
        worn.removeIf(old -> old.effectIndex() == entry.effectIndex() || !old.wearer().isValid());
        worn.add(entry);
    }

    /** {@code wearer}'s ignore of the effect at {@code effectIndex} came off. */
    void takeOff(@Nonnull Ref<EntityStore> wearer, int effectIndex) {
        List<IgnoreEntry> worn = ignores.get(wearer.getIndex());
        if (worn == null) {
            return;
        }
        worn.removeIf(old -> old.effectIndex() == effectIndex || !old.wearer().isValid());
        if (worn.isEmpty()) {
            ignores.remove(wearer.getIndex());
        }
    }

    /** {@code wearer}'s live ignores, empty for none (one whose wearer left is dropped). */
    @Nonnull
    List<IgnoreEntry> ignoresOf(@Nullable Ref<EntityStore> wearer) {
        if (wearer == null || ignores.isEmpty()) {
            return List.of();
        }
        List<IgnoreEntry> worn = ignores.get(wearer.getIndex());
        if (worn == null) {
            return List.of();
        }
        worn.removeIf(old -> !old.wearer().isValid());
        if (worn.isEmpty()) {
            ignores.remove(wearer.getIndex());
            return List.of();
        }
        return sameEntity(worn.get(0).wearer(), wearer) ? worn : List.of();
    }

    /** Every live ignore, wearers gone dropped. */
    @Nonnull
    List<IgnoreEntry> liveIgnores() {
        if (ignores.isEmpty()) {
            return List.of();
        }
        List<IgnoreEntry> live = new ArrayList<>();
        Iterator<List<IgnoreEntry>> it = ignores.values().iterator();
        while (it.hasNext()) {
            List<IgnoreEntry> worn = it.next();
            worn.removeIf(old -> !old.wearer().isValid());
            if (worn.isEmpty()) {
                it.remove();
            } else {
                live.addAll(worn);
            }
        }
        return live;
    }

    /** Calm {@code calm.creature()} toward its owner, replacing any calm it had. */
    void calm(@Nonnull Calm calm) {
        calms.put(calm.creature().getIndex(), calm);
    }

    /** {@code creature}'s calm of the effect at {@code effectIndex} came off. */
    void uncalm(@Nonnull Ref<EntityStore> creature, int effectIndex) {
        Calm calm = calms.get(creature.getIndex());
        if (calm != null && (calm.effectIndex() == effectIndex || !calm.creature().isValid())) {
            calms.remove(creature.getIndex(), calm);
        }
    }

    /** The live calm on {@code creature}, or null. */
    @Nullable
    Calm calmOn(@Nullable Ref<EntityStore> creature) {
        if (creature == null || calms.isEmpty()) {
            return null;
        }
        Calm calm = calms.get(creature.getIndex());
        return calm != null && sameEntity(calm.creature(), creature) && calm.owner().isValid() ? calm : null;
    }

    /** Take out every calm {@code owner} put on, answering them (their effects come off). */
    @Nonnull
    List<Calm> calmsBy(@Nonnull Ref<EntityStore> owner) {
        if (calms.isEmpty()) {
            return List.of();
        }
        List<Calm> out = new ArrayList<>();
        Iterator<Calm> it = calms.values().iterator();
        while (it.hasNext()) {
            Calm calm = it.next();
            if (!calm.creature().isValid() || !calm.owner().isValid()) {
                it.remove();
            } else if (sameEntity(calm.owner(), owner)) {
                it.remove();
                out.add(calm);
            }
        }
        return out;
    }

    /**
     * One worn aggro ignore ({@link AggroIgnores}, the family form): the wearer, the effect it rides, the groups whose
     * creatures ignore it, whether only unseeing ones do, and until when a strike broke it. The creatures the last sweep
     * found ignoring it are kept, so the attitude provider answers between sweeps without asking anything.
     */
    static final class IgnoreEntry {

        @Nonnull private final Ref<EntityStore> wearer;
        private final int effectIndex;
        @Nonnull private final AggroIgnores.Ignore ignore;
        private long brokenUntilNanos = Long.MIN_VALUE;
        private final Set<Integer> ignoring = new HashSet<>();

        IgnoreEntry(@Nonnull Ref<EntityStore> wearer, int effectIndex, @Nonnull AggroIgnores.Ignore ignore) {
            this.wearer = wearer;
            this.effectIndex = effectIndex;
            this.ignore = ignore;
        }

        @Nonnull
        Ref<EntityStore> wearer() {
            return wearer;
        }

        int effectIndex() {
            return effectIndex;
        }

        @Nonnull
        AggroIgnores.Ignore ignore() {
            return ignore;
        }

        /** A strike of the wearer's at {@code nowNanos}: broken for its break seconds, or until it comes off. */
        void struck(long nowNanos) {
            double seconds = ignore.breakSeconds();
            brokenUntilNanos = seconds > 0.0 ? nowNanos + (long) (seconds * 1_000_000_000.0) : Long.MAX_VALUE;
            ignoring.clear();
        }

        /** Is it broken at {@code nowNanos}? */
        boolean broken(long nowNanos) {
            return nowNanos < brokenUntilNanos;
        }

        /** Start a sweep: who ignores it is found again. */
        void beginSweep() {
            ignoring.clear();
        }

        void ignoredBy(@Nonnull Ref<EntityStore> creature) {
            ignoring.add(creature.getIndex());
        }

        /** Did the last sweep find {@code creature} ignoring the wearer? */
        boolean isIgnoredBy(@Nonnull Ref<EntityStore> creature) {
            return ignoring.contains(creature.getIndex());
        }
    }

    /**
     * One calmed creature ({@link AggroIgnores}, the owner form): it ignores the one who put the effect on it while it
     * wears that effect.
     *
     * @param creature    the calmed creature
     * @param owner       the one it ignores
     * @param effectIndex the effect the calm rides
     */
    record Calm(@Nonnull Ref<EntityStore> creature, @Nonnull Ref<EntityStore> owner, int effectIndex) {
    }

    @Nonnull
    @Override
    public Resource<EntityStore> clone() {
        AggroWindows copy = new AggroWindows();
        copy.windows.putAll(windows);
        copy.pins.putAll(pins);
        ignores.forEach((key, worn) -> copy.ignores.put(key, new ArrayList<>(worn)));
        copy.calms.putAll(calms);
        return copy;
    }
}
