package com.ziggfreed.common.proc;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.WeakHashMap;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.component.AddReason;
import com.hypixel.hytale.component.ArchetypeChunk;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.RemoveReason;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.component.query.Query;
import com.hypixel.hytale.component.system.EntityEventSystem;
import com.hypixel.hytale.component.system.RefSystem;
import com.hypixel.hytale.component.system.tick.EntityTickingSystem;
import com.hypixel.hytale.protocol.InteractionState;
import com.hypixel.hytale.protocol.MovementStates;
import com.hypixel.hytale.server.core.asset.type.fluid.Fluid;
import com.hypixel.hytale.server.core.entity.InteractionChain;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.entity.entities.ProjectileComponent;
import com.hypixel.hytale.server.core.entity.movement.MovementStatesComponent;
import com.hypixel.hytale.server.core.event.events.ecs.DropItemEvent;
import com.hypixel.hytale.server.core.event.events.ecs.InventoryChangeEvent;
import com.hypixel.hytale.server.core.inventory.ItemStack;
import com.hypixel.hytale.server.core.inventory.container.ItemContainer;
import com.hypixel.hytale.server.core.inventory.transaction.ItemStackTransaction;
import com.hypixel.hytale.server.core.inventory.transaction.ListTransaction;
import com.hypixel.hytale.server.core.inventory.transaction.SlotTransaction;
import com.hypixel.hytale.server.core.inventory.transaction.Transaction;
import com.hypixel.hytale.server.core.modules.collision.WorldUtil;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.Damage;
import com.hypixel.hytale.server.core.modules.projectile.component.Projectile;
import com.hypixel.hytale.server.core.modules.projectile.event.ProjectileLaunchEvent;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * The ProjectileMiss moment's producer, and the note of what each player's projectile flew from: a projectile a player
 * launched that lands without having struck a creature is their ProjectileMiss, about that projectile, heard the
 * moment it lands ({@link Landed}: the game's legacy projectile stops flying at its impact, and a miss then sits where
 * it landed for its asset's {@code DeadTimeMiss}, ten seconds unless written, before the game removes it), or, for one
 * never seen landing, as it leaves the world ({@link Left}). A projectile a {@code Projectile} interaction spawned (a
 * config projectile: a bomb, an ability's bolt) is noted at its launch ({@link Launched}, the engine's
 * {@code ProjectileLaunchEvent}) and answered as it leaves the world ({@link ConfigLeft}), naming the item it was
 * thrown from as its id ({@code Weapon_Bomb}), since the engine keeps no config id on it. A projectile's hit on any
 * creature, even one the hit could not hurt, a blast's included, marks it struck ({@link #struck}, heard by
 * {@link ProcSystems.Taken} inside the impact), so it never misses. Each projectile is answered once. A projectile
 * unloaded with its chunk is no miss. Where it landed is read as it lands: in water or not ({@link #inWater}, a water
 * fluid at its block: one whose id holds {@code Water}), and the spot ({@link Answer#at}).
 *
 * <p>It reads the game's thrown and shot projectiles that carry no chains of their own (a {@code LaunchProjectile}
 * projectile: a thrown spear, an arrow) and the config projectiles above; a projectile config whose
 * {@code Interactions} hold a {@code ProjectileMiss} chain runs that chain on a miss as well, so its author may answer
 * it there.
 *
 * <p><b>What it was thrown from, and what the throw spent.</b> The game's projectile names no item, so the item is read
 * where the throw began: each chain a player starts holding an item is noted ({@link #chainStarted}: the chain's own
 * held stack, its durability and metadata included, and the slot it sat in), and a projectile that player launches next
 * takes that note as what it flew from, the n-th projectile of a note being its n-th throw. A throw spends its item a
 * moment after the projectile leaves (the game's spear throw takes one from the stack in a fork that runs on the next
 * tick), so the spend is heard on its own ({@link Spent}: the engine's inventory change taking that item from that slot
 * within {@link #SPEND_WINDOW_NANOS} of the throw, never one within that time of the player asking to drop from that
 * slot, {@link Dropped}). A launcher that loads its shot from elsewhere in the bag (a bow taking an arrow as its draw
 * begins) is heard the same way: an item taken from any other slot while the noted chain runs, or within the spend
 * window of its latest launch, is what that chain loaded ({@code loaded}), and one put back before the launch (a draw let
 * go) is no longer loaded. A miss hands the thrown item on as the moment's {@code thrown}; a proc's {@code ReturnThrown}
 * asks for it while the miss is answered ({@link #answering}), claiming it after its wait ({@link Thrown#claim}: one of
 * the item, once, only when its throw spent one), and takes the projectile still lying where it landed out of the world
 * ({@link Thrown#takeFromWorld}); a {@code GiveBack} claims what a projectile's throw spent, its own item or what its
 * launcher loaded ({@link Thrown#claimSpent}), read off a hit or a kill it dealt ({@link #thrownOf}) or off the miss
 * being answered. Noted only while a live proc asks for ProjectileMiss or writes a GiveBack ({@link #noting}). World
 * thread; the struck set and the flight notes hold projectiles weakly, so one that left is never kept, and a note stays
 * readable while anything still holds its projectile (a kill's blow does).
 */
final class ProjectileMisses {

    /**
     * How soon after a throw the item it spends must leave the slot it was thrown from to count as that throw's: the
     * game's spend lands a tick or two behind the launch, so a few ticks' margin, and no time for a hand to drop or
     * move the item in between.
     */
    static final long SPEND_WINDOW_NANOS = 200_000_000L;

    /** The shortest a {@code ReturnThrown} or a {@code GiveBack} waits, so the throw's own spend is always in. */
    static final long MIN_RETURN_MS = 500L;

    /**
     * How long a running chain's note stands against a chain started on another slot (an ability pressed during a held
     * throw), so a throw keeps its own note, while that chain has launched nothing yet.
     */
    static final long KEEP_NOTE_NANOS = 3_000_000_000L;

    /** The word a fluid's id holds for a landing in it to count as in water ({@code Water}, {@code Water_Source}). */
    static final String WATER_WORD = "water";

    /**
     * A chain a player began holding an item: the chain, when it began, the stack as it began, where it sat (the
     * inventory section, its container and slot), how many projectiles the player launched under it ({@code launched},
     * the last at {@code launchedNanos}), how many of the item those throws took from that slot ({@code spent}), and
     * what it loaded from elsewhere in the bag ({@code loaded}, one of it, and how many, {@code loadedTook}). Touched by
     * the player's own world thread alone.
     */
    private static final class Held {
        @Nonnull final InteractionChain chain;
        final long startedNanos;
        @Nonnull final ItemStack item;
        final int section;
        @Nullable final ItemContainer container;
        final int slot;
        int launched;
        long launchedNanos;
        int spent;
        @Nullable ItemStack loaded;
        int loadedTook;

        Held(@Nonnull InteractionChain chain, long startedNanos, @Nonnull ItemStack item, int section,
                @Nullable ItemContainer container, int slot) {
            this.chain = chain;
            this.startedNanos = startedNanos;
            this.item = item;
            this.section = section;
            this.container = container;
            this.slot = slot;
        }

        /** Is it the same slot of the same inventory? */
        boolean sameSlot(@Nullable ItemContainer otherContainer, int otherSlot) {
            return container == otherContainer && slot == otherSlot;
        }
    }

    /** A player's latest request to drop an item: from which section and slot, and when. */
    private record DropAsk(int section, int slot, long nanos) {
    }

    /**
     * One projectile's note: the chain note it flew from, which of that chain's throws it was, and the projectile.
     * Claimed once, by the first {@code ReturnThrown} or {@code GiveBack} whose wait ends, and only while its throw
     * spent something.
     */
    static final class Thrown {
        @Nonnull private final Held held;
        private final int order;
        /** Held weakly: a flight note is this projectile's weak map's value, which must never keep its key alive. */
        @Nonnull private final WeakReference<Ref<EntityStore>> projectile;
        private boolean claimed;

        private Thrown(@Nonnull Held held, int order, @Nonnull Ref<EntityStore> projectile) {
            this.held = held;
            this.order = order;
            this.projectile = new WeakReference<>(projectile);
        }

        /** One of the item it flew from, as it left the hand: what the moment reports. */
        @Nonnull
        ItemStack item() {
            return held.item.withQuantity(1);
        }

        /**
         * One of the item it flew from, once, when its throw spent one (its order among the chain's throws is within
         * what they took from the slot); else null. The holder's world thread.
         */
        @Nullable
        ItemStack claim() {
            if (claimed || order > held.spent) {
                return null;
            }
            claimed = true;
            return item();
        }

        /**
         * One of what its throw spent, once: the item it flew from when the throw took that from its slot
         * ({@link #claim}), else one of what its launcher loaded from elsewhere in the bag (a bow's arrow), its order
         * within what was loaded; null when the throw spent nothing (a talent's throw that keeps the spear in hand, a
         * shot in creative). The holder's world thread.
         */
        @Nullable
        ItemStack claimSpent() {
            if (claimed) {
                return null;
            }
            if (order <= held.spent) {
                claimed = true;
                return item();
            }
            ItemStack loaded = held.loaded;
            if (loaded != null && order <= held.loadedTook) {
                claimed = true;
                return loaded.withQuantity(1);
            }
            return null;
        }

        /**
         * Take the projectile, still lying where it landed, out of {@code store} (a world task, outside any tick):
         * the item it stood for is going back to its thrower. Nothing when it already left.
         */
        void takeFromWorld(@Nonnull Store<EntityStore> store) {
            Ref<EntityStore> ref = projectile.get();
            if (ref != null && ref.isValid() && ref.getStore() == store) {
                store.removeEntity(ref, RemoveReason.REMOVE);
            }
        }
    }

    /**
     * A miss being answered: what its projectile flew from (null when no note was taken), whether it landed in water,
     * and where it landed (null when not known).
     */
    record Answer(@Nullable Thrown thrown, boolean inWater, @Nullable Vector3d at) {
    }

    /**
     * A player's projectile in flight: what it flew from (null when no note was taken), who launched it (a config
     * projectile's shooter, held weakly; null for a legacy one, whose own component names its creator), and whether it
     * is answered.
     */
    private static final class Flight {
        @Nullable final Thrown thrown;
        @Nullable final WeakReference<Ref<EntityStore>> shooter;
        boolean answered;

        Flight(@Nullable Thrown thrown, @Nullable Ref<EntityStore> shooter) {
            this.thrown = thrown;
            this.shooter = shooter == null ? null : new WeakReference<>(shooter);
        }
    }

    private static final Set<Ref<EntityStore>> STRUCK =
            Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));

    private static final Map<Ref<EntityStore>, Flight> FLIGHTS = Collections.synchronizedMap(new WeakHashMap<>());

    /** Per player, the note of the latest chain they began holding an item. */
    private static final Map<Ref<EntityStore>, Held> LAST_HELD = new ConcurrentHashMap<>();

    /** Per player, the note their latest projectile flew from: the one a spend that follows it is credited to. */
    private static final Map<Ref<EntityStore>, Held> LAST_THROWN = new ConcurrentHashMap<>();

    /** Per player, their latest request to drop an item. */
    private static final Map<Ref<EntityStore>, DropAsk> LAST_DROP = new ConcurrentHashMap<>();

    /** The miss this thread is answering, while its procs run ({@link #miss}). */
    private static final ThreadLocal<Answer> ANSWERING = new ThreadLocal<>();

    private ProjectileMisses() {
    }

    /**
     * Does the library note throws now: does a live proc answer ProjectileMiss, or write a GiveBack (which reads what
     * a hit's projectile flew from)? One lookup each; every producer here asks it first.
     */
    static boolean noting() {
        return Procs.listens(ProcTrigger.PROJECTILE_MISS) || ProcConfig.getInstance().givesBack();
    }

    /** {@code damage} landed on a creature: when a projectile dealt it, that projectile struck. */
    static void struck(@Nonnull Damage damage) {
        if (damage.getSource() instanceof Damage.ProjectileSource source && source.getProjectile() != null) {
            STRUCK.add(source.getProjectile());
        }
    }

    /** Did the projectile {@code ref} strike a creature? */
    static boolean hasStruck(@Nonnull Ref<EntityStore> ref) {
        return STRUCK.contains(ref);
    }

    /**
     * The note of what the projectile behind {@code damage} flew from (a hit it dealt, a kill's blow, a blast it
     * burst in), or null when no projectile dealt it or none was noted.
     */
    @Nullable
    static Thrown thrownOf(@Nullable Damage damage) {
        if (damage == null || !(damage.getSource() instanceof Damage.ProjectileSource source)
                || source.getProjectile() == null) {
            return null;
        }
        Flight flight = FLIGHTS.get(source.getProjectile());
        return flight == null ? null : flight.thrown;
    }

    /**
     * The player {@code holder} started {@code chain} ({@code context}): note the stack they held as it began and the
     * slot it sat in, what a projectile they launch next flew from. A chain started empty-handed leaves the last note
     * alone, and so does one holding another slot's item while the noted chain still runs, has launched nothing and is
     * younger than {@link #KEEP_NOTE_NANOS} (an ability pressed during a held throw), so the throw keeps its own note.
     */
    static void chainStarted(@Nonnull Ref<EntityStore> holder, @Nonnull InteractionChain chain,
            @Nullable InteractionContext context, long nanos) {
        ItemStack held = context == null ? null : context.getHeldItem();
        if (held == null || held.isEmpty()) {
            return;
        }
        ItemContainer container = context.getHeldItemContainer();
        int slot = context.getHeldItemSlot();
        Held running = LAST_HELD.get(holder);
        if (running != null && running.chain != chain && !running.sameSlot(container, slot)
                && running.launched == 0 && nanos - running.startedNanos <= KEEP_NOTE_NANOS
                && running.chain.getServerState() == InteractionState.NotFinished) {
            return;
        }
        LAST_HELD.put(holder, new Held(chain, nanos, held, context.getHeldItemSectionId(), container, slot));
    }

    /** Forget a player who left their store. */
    static void forget(@Nonnull Ref<EntityStore> ref) {
        LAST_HELD.remove(ref);
        LAST_THROWN.remove(ref);
        LAST_DROP.remove(ref);
    }

    /** The miss this thread is answering right now, or null outside a ProjectileMiss's procs. */
    @Nullable
    static Answer answer() {
        return ANSWERING.get();
    }

    /** The projectile whose miss this thread is answering right now, or null outside a ProjectileMiss's procs. */
    @Nullable
    static Thrown answering() {
        Answer answer = ANSWERING.get();
        return answer == null ? null : answer.thrown();
    }

    /**
     * The player {@code shooter} launched {@code ref}: note its flight and what it flew from (their latest chain note),
     * {@code configShooter} naming the shooter of a config projectile (null for a legacy one).
     */
    private static void noteFlight(@Nonnull Ref<EntityStore> shooter, @Nonnull Ref<EntityStore> ref,
            @Nullable Ref<EntityStore> configShooter) {
        Held held = LAST_HELD.get(shooter);
        Thrown thrown = null;
        if (held != null) {
            held.launched++;
            held.launchedNanos = System.nanoTime();
            LAST_THROWN.put(shooter, held);
            thrown = new Thrown(held, held.launched, ref);
        }
        FLIGHTS.put(ref, new Flight(thrown, configShooter));
    }

    /**
     * A legacy projectile entering its store: when a player launched it while the library notes throws, note its
     * flight and the item it flew from.
     */
    static void spawned(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        try {
            if (reason != AddReason.SPAWN || !noting()) {
                return;
            }
            Ref<EntityStore> shooter = shooterOf(ref, store, commandBuffer);
            if (shooter != null) {
                noteFlight(shooter, ref, null);
            }
        } catch (Throwable t) {
            Procs.failed("a projectile's launch", t);
        }
    }

    /** The player {@code shooter}'s chain launched the config projectile {@code projectile} (the engine's event). */
    static void launched(@Nonnull Ref<EntityStore> shooter, @Nonnull Ref<EntityStore> projectile) {
        if (!noting()) {
            return;
        }
        noteFlight(shooter, projectile, shooter);
    }

    /**
     * The player {@code holder}'s inventory changed ({@code event}): the item their latest throw flew from leaving the
     * slot it was thrown from, soon after that throw, is the throw spending it; an item leaving any other slot while
     * their noted chain runs, or soon after its latest launch, is what that chain loaded (and one coming back before
     * its launch is no longer loaded). Only a slot's own count moving counts (a swap for another item, a move, a
     * durability change take nothing), never one soon after the player asked to drop (a drop is no throw, even one
     * asked in the throw's own tick), and never more than the throws made.
     */
    static void inventoryChanged(@Nonnull Ref<EntityStore> holder, @Nonnull InventoryChangeEvent event) {
        List<SlotTransaction> slots = slotsOf(event.getTransaction());
        if (slots.isEmpty()) {
            return;
        }
        long now = System.nanoTime();
        DropAsk drop = LAST_DROP.get(holder);
        boolean dropping = drop != null && now - drop.nanos() <= SPEND_WINDOW_NANOS;
        Held thrown = LAST_THROWN.get(holder);
        if (thrown != null) {
            spend(thrown, event.getItemContainer(), slots, drop, now);
        }
        Held loading = LAST_HELD.get(holder);
        if (loading != null && !dropping) {
            load(loading, event.getItemContainer(), slots, now);
        }
    }

    /** {@code held}'s throws spending their item from its slot, read off {@code slots} of {@code container}. */
    private static void spend(@Nonnull Held held, @Nullable ItemContainer container,
            @Nonnull List<SlotTransaction> slots, @Nullable DropAsk drop, long now) {
        if (held.spent >= held.launched || held.container == null || container != held.container
                || now - held.launchedNanos > SPEND_WINDOW_NANOS) {
            return;
        }
        if (drop != null && drop.section() == held.section && drop.slot() == held.slot
                && now - drop.nanos() <= SPEND_WINDOW_NANOS) {
            return;
        }
        for (SlotTransaction slot : slots) {
            if (!slot.succeeded() || slot.getSlot() != held.slot) {
                continue;
            }
            int took = took(slot, held.item.getItemId());
            if (took > 0) {
                held.spent = Math.min(held.launched, held.spent + took);
            }
        }
    }

    /**
     * {@code held}'s chain loading its shot from any slot but its own, read off {@code slots} of {@code container}:
     * while the chain runs, or within the spend window of its latest launch.
     */
    private static void load(@Nonnull Held held, @Nullable ItemContainer container,
            @Nonnull List<SlotTransaction> slots, long now) {
        boolean running = held.chain.getServerState() == InteractionState.NotFinished;
        boolean justLaunched = held.launched > 0 && now - held.launchedNanos <= SPEND_WINDOW_NANOS;
        if (!running && !justLaunched) {
            return;
        }
        for (SlotTransaction slot : slots) {
            if (!slot.succeeded() || (held.container != null && container == held.container
                    && slot.getSlot() == held.slot)) {
                continue;
            }
            ItemStack before = slot.getSlotBefore();
            ItemStack after = slot.getSlotAfter();
            if (before != null && !before.isEmpty()) {
                int took = took(slot, before.getItemId());
                if (took > 0) {
                    held.loaded = before.withQuantity(1);
                    held.loadedTook += took;
                    continue;
                }
            }
            ItemStack loaded = held.loaded;
            if (loaded != null && held.launched == 0 && after != null && !after.isEmpty()
                    && after.getItemId().equals(loaded.getItemId())) {
                int had = before == null || before.isEmpty() ? 0 : before.getQuantity();
                int gave = after.getQuantity() - had;
                if (gave > 0) {
                    held.loadedTook = Math.max(0, held.loadedTook - gave);
                }
            }
        }
    }

    /** How many of {@code itemId} {@code slot} took away (0 when it took none, or the slot now holds another item). */
    private static int took(@Nonnull SlotTransaction slot, @Nonnull String itemId) {
        ItemStack before = slot.getSlotBefore();
        if (before == null || before.isEmpty() || !before.getItemId().equals(itemId)) {
            return 0;
        }
        ItemStack after = slot.getSlotAfter();
        int left;
        if (after == null || after.isEmpty()) {
            left = 0;
        } else if (after.getItemId().equals(before.getItemId())) {
            left = after.getQuantity();
        } else {
            return 0;
        }
        return Math.max(0, before.getQuantity() - left);
    }

    /** Every slot change {@code transaction} made: a slot's own, an item stack's, a list's, flattened. */
    @Nonnull
    static List<SlotTransaction> slotsOf(@Nullable Transaction transaction) {
        List<SlotTransaction> out = new ArrayList<>();
        collect(transaction, out, 0);
        return out;
    }

    private static void collect(@Nullable Transaction transaction, @Nonnull List<SlotTransaction> out, int depth) {
        if (transaction == null || depth > 4) {
            return;
        }
        if (transaction instanceof SlotTransaction slot) {
            out.add(slot);
        } else if (transaction instanceof ItemStackTransaction stack) {
            out.addAll(stack.getSlotTransactions());
        } else if (transaction instanceof ListTransaction<?> list) {
            for (Transaction each : list.getList()) {
                collect(each, out, depth + 1);
            }
        }
    }

    /**
     * The player {@code holder} asked to drop from {@code section}'s {@code slot}: nothing taken from that slot within
     * {@link #SPEND_WINDOW_NANOS} of it counts as a throw's spend, and nothing taken anywhere as a chain's load. The
     * game asks before it takes the item.
     */
    static void dropRequested(@Nonnull Ref<EntityStore> holder, int section, int slot) {
        LAST_DROP.put(holder, new DropAsk(section, slot, System.nanoTime()));
    }

    /**
     * A noted projectile seen in flight ({@code states}): the moment it stops flying it has landed, and, having struck
     * no creature, missed. Answered once.
     */
    static void watched(@Nonnull Ref<EntityStore> ref, @Nullable MovementStates states,
            @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        Flight flight = FLIGHTS.get(ref);
        if (flight == null || flight.answered || states == null || states.flying) {
            return;
        }
        flight.answered = true;
        if (STRUCK.contains(ref)) {
            return;
        }
        miss(ref, flight, store, commandBuffer);
    }

    /**
     * A projectile leaving its store: one never seen landing (removed in the tick it landed, a config projectile, or
     * one never noted) is its shooter's ProjectileMiss now, when it was removed (not unloaded), struck no creature, and
     * a player launched it. Its note stays readable while anything holds the projectile (a kill its blast landed).
     * Never throws.
     */
    static void left(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        try {
            boolean struck = STRUCK.contains(ref);
            Flight flight = FLIGHTS.get(ref);
            if ((flight != null && flight.answered) || reason != RemoveReason.REMOVE || struck
                    || !Procs.listens(ProcTrigger.PROJECTILE_MISS)) {
                if (flight != null) {
                    flight.answered = true;
                }
                return;
            }
            if (flight != null) {
                flight.answered = true;
            }
            miss(ref, flight, store, commandBuffer);
        } catch (Throwable t) {
            Procs.failed("a projectile's miss", t);
        }
    }

    /**
     * Fire {@code ref}'s ProjectileMiss for its live player shooter, the miss answerable while its procs run: what it
     * flew from, whether it landed in water, and where.
     */
    private static void miss(@Nonnull Ref<EntityStore> ref, @Nullable Flight flight, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        Ref<EntityStore> configShooter = flight == null || flight.shooter == null ? null : flight.shooter.get();
        Thrown thrown = flight == null ? null : flight.thrown;
        String id;
        Ref<EntityStore> shooter;
        if (configShooter != null) {
            shooter = configShooter.isValid()
                    && commandBuffer.getComponent(configShooter, PlayerRef.getComponentType()) != null
                    ? configShooter : null;
            id = thrown == null ? null : thrown.held.item.getItemId();
        } else {
            ProjectileComponent projectile = commandBuffer.getComponent(ref, ProjectileComponent.getComponentType());
            if (projectile == null) {
                return;
            }
            shooter = shooterOf(ref, store, commandBuffer);
            id = idOf(projectile);
        }
        if (shooter == null) {
            return;
        }
        TransformComponent transform = commandBuffer.getComponent(ref, TransformComponent.getComponentType());
        Vector3d at = transform == null ? null : new Vector3d(transform.getPosition());
        ANSWERING.set(new Answer(thrown, at != null && inWater(store, at), at));
        try {
            Procs.fire(new ProcMoment(ProcTrigger.PROJECTILE_MISS, store, commandBuffer, shooter, null, null, 1.0,
                    null, null, null, null, 0.0, id, null, thrown == null ? null : thrown.item()));
        } finally {
            ANSWERING.remove();
        }
    }

    /**
     * Is {@code at} in water in {@code store}'s world: does the block it stands in hold a fluid whose id holds
     * {@value #WATER_WORD} (any case)? False when it cannot tell. World thread.
     */
    static boolean inWater(@Nonnull Store<EntityStore> store, @Nonnull Vector3d at) {
        try {
            World world = store.getExternalData().getWorld();
            if (world == null) {
                return false;
            }
            int fluid = WorldUtil.getFluidIdAtPosition(world.getChunkStore(), (int) Math.floor(at.x),
                    (int) Math.floor(at.y + 0.05), (int) Math.floor(at.z));
            return isWater(fluid);
        } catch (Throwable t) {
            return false;
        }
    }

    /** Is the fluid {@code fluidId} water (its id holds {@value #WATER_WORD}, any case)? */
    private static boolean isWater(int fluidId) {
        if (fluidId == Fluid.EMPTY_ID) {
            return false;
        }
        Fluid fluid = Fluid.getAssetMap().getAsset(fluidId);
        String id = fluid == null ? null : fluid.getId();
        return id != null && id.toLowerCase(Locale.ROOT).contains(WATER_WORD);
    }

    /** The live player who launched the legacy projectile {@code ref}, or null. */
    @Nullable
    private static Ref<EntityStore> shooterOf(@Nonnull Ref<EntityStore> ref, @Nonnull Store<EntityStore> store,
            @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        ProjectileComponent projectile = commandBuffer.getComponent(ref, ProjectileComponent.getComponentType());
        UUID creator = projectile == null ? null : projectile.getCreatorUuid();
        Ref<EntityStore> shooter = creator == null ? null : store.getExternalData().getRefFromUUID(creator);
        if (shooter == null || !shooter.isValid()
                || commandBuffer.getComponent(shooter, PlayerRef.getComponentType()) == null) {
            return null;
        }
        return shooter;
    }

    @Nullable
    private static String idOf(@Nonnull ProjectileComponent projectile) {
        String id = projectile.getProjectileAssetName();
        return id == null || id.isBlank() ? null : id.trim();
    }

    /** Hears every projectile of the game's own legacy kind entering ({@link #spawned}) and leaving ({@link #left}). */
    public static final class Left extends RefSystem<EntityStore> {

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return ProjectileComponent.getComponentType();
        }

        @Override
        public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            spawned(ref, reason, store, commandBuffer);
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            left(ref, reason, store, commandBuffer);
        }
    }

    /** Hears every config projectile leaving ({@link #left}); its launch is {@link Launched}'s. */
    public static final class ConfigLeft extends RefSystem<EntityStore> {

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return Projectile.getComponentType();
        }

        @Override
        public void onEntityAdded(@Nonnull Ref<EntityStore> ref, @Nonnull AddReason reason,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
        }

        @Override
        public void onEntityRemove(@Nonnull Ref<EntityStore> ref, @Nonnull RemoveReason reason,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            if (FLIGHTS.isEmpty()) {
                return;
            }
            left(ref, reason, store, commandBuffer);
        }
    }

    /** Hears a player's chain launching a config projectile (the engine's {@code ProjectileLaunchEvent}). */
    public static final class Launched extends EntityEventSystem<EntityStore, ProjectileLaunchEvent> {

        public Launched() {
            super(ProjectileLaunchEvent.class);
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull ProjectileLaunchEvent event) {
            try {
                launched(chunk.getReferenceTo(index), event.getProjectileRef());
            } catch (Throwable t) {
                Procs.failed("a projectile's launch", t);
            }
        }
    }

    /** Watches each noted projectile in flight for the moment it lands ({@link #watched}). */
    public static final class Landed extends EntityTickingSystem<EntityStore> {

        @Nonnull
        private final Query<EntityStore> query = Query.and(ProjectileComponent.getComponentType(),
                MovementStatesComponent.getComponentType());

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return query;
        }

        @Override
        public boolean isParallel(int archetypeChunkSize, int taskCount) {
            return false;
        }

        @Override
        public void tick(float dt, int systemIndex, @Nonnull Store<EntityStore> store) {
            if (FLIGHTS.isEmpty()) {
                return;
            }
            super.tick(dt, systemIndex, store);
        }

        @Override
        public void tick(float dt, int index, @Nonnull ArchetypeChunk<EntityStore> chunk,
                @Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer) {
            try {
                MovementStatesComponent states = chunk.getComponent(index, MovementStatesComponent.getComponentType());
                watched(chunk.getReferenceTo(index), states == null ? null : states.getMovementStates(), store,
                        commandBuffer);
            } catch (Throwable t) {
                Procs.failed("a projectile's landing", t);
            }
        }
    }

    /**
     * Hears a player's inventory changes: while throws are noted, a throw spending its item and a launcher loading;
     * while a use of a creature waits ({@link AnimalCares}), the creature taking the food it was offered. The one
     * system on the event.
     */
    public static final class Spent extends EntityEventSystem<EntityStore, InventoryChangeEvent> {

        public Spent() {
            super(InventoryChangeEvent.class);
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull InventoryChangeEvent event) {
            try {
                if (AnimalCares.waiting()) {
                    AnimalCares.inventoryChanged(store, commandBuffer, chunk.getReferenceTo(index), event);
                }
                if (ItemCares.listening()) {
                    ItemCares.inventoryChanged(store, commandBuffer, chunk.getReferenceTo(index), event);
                }
                if ((LAST_THROWN.isEmpty() && LAST_HELD.isEmpty()) || !noting()) {
                    return;
                }
                inventoryChanged(chunk.getReferenceTo(index), event);
            } catch (Throwable t) {
                Procs.failed("a throw's spend", t);
            }
        }
    }

    /** Hears a player asking to drop an item while throws are noted: no throw's spend beside it. */
    public static final class Dropped extends EntityEventSystem<EntityStore, DropItemEvent.PlayerRequest> {

        public Dropped() {
            super(DropItemEvent.PlayerRequest.class);
        }

        @Nonnull
        @Override
        public Query<EntityStore> getQuery() {
            return PlayerRef.getComponentType();
        }

        @Override
        public void handle(int index, @Nonnull ArchetypeChunk<EntityStore> chunk, @Nonnull Store<EntityStore> store,
                @Nonnull CommandBuffer<EntityStore> commandBuffer, @Nonnull DropItemEvent.PlayerRequest event) {
            try {
                ItemCares.dropAsked(chunk.getReferenceTo(index), event.getInventorySectionId(), event.getSlotId());
                if (!noting()) {
                    return;
                }
                dropRequested(chunk.getReferenceTo(index), event.getInventorySectionId(), event.getSlotId());
            } catch (Throwable t) {
                Procs.failed("a drop beside a throw", t);
            }
        }
    }
}
