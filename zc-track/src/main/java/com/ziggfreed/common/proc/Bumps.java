package com.ziggfreed.common.proc;

import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.server.core.modules.physics.component.Velocity;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.stats.condition.ConditionalStats;
import com.ziggfreed.common.stats.condition.Nearby;
import com.ziggfreed.common.stats.condition.ZigMovingCondition;

/**
 * The Bump moment's producer: a few times a second, for a holder moving at least a walk (their own game's speed), each
 * foe whose body their own meets ({@value #CONTACT_REACH} blocks between them along the ground, {@value #HEIGHT_REACH}
 * up or down) while they move toward it is a Bump about that foe, its amount the holder's speed in blocks a second. A
 * foe is answered once per meeting: it is answered again only after the two have been apart for {@value #REARM_NANOS}
 * ns. Read only while a proc answers the moment. World thread; the maps are concurrent, since a foe leaving another
 * world is forgotten from that world's thread.
 */
final class Bumps {

    /** How close, in blocks along the ground, a foe must stand for the holder's body to meet it. */
    static final double CONTACT_REACH = 1.2;

    /** How far above or below the holder, in blocks, a foe may stand and still be met. */
    static final double HEIGHT_REACH = 1.5;

    /** How long two must stay apart before a new meeting counts. */
    static final long REARM_NANOS = 750_000_000L;

    /** How many foes in reach one look asks. */
    private static final int ASK = 6;

    /** Each holder's foes in contact, by when they were last in contact. */
    private static final Map<Ref<EntityStore>, Map<Ref<EntityStore>, Long>> CONTACTS = new ConcurrentHashMap<>();

    private Bumps() {
    }

    /** One look for the holder: fire a Bump about each foe they newly meet moving toward it. Never throws. */
    static void check(@Nonnull Store<EntityStore> store, @Nonnull CommandBuffer<EntityStore> commandBuffer,
            @Nonnull Ref<EntityStore> holder, long nanos) {
        Map<Ref<EntityStore>, Long> contacts = CONTACTS.get(holder);
        if (!Procs.listens(ProcTrigger.BUMP)) {
            if (contacts != null) {
                CONTACTS.remove(holder);
            }
            return;
        }
        try {
            if (contacts != null) {
                contacts.values().removeIf(last -> nanos - last > REARM_NANOS);
            }
            Velocity velocity = commandBuffer.getComponent(holder, Velocity.getComponentType());
            Vector3d moving = velocity == null ? null : velocity.getClientVelocity();
            Vector3d from = Nearby.positionOf(commandBuffer, holder);
            if (moving == null || from == null) {
                return;
            }
            double speed = Math.sqrt(moving.x * moving.x + moving.z * moving.z);
            if (speed < ZigMovingCondition.DEFAULT_MIN_SPEED) {
                return;
            }
            Instant now = ConditionalStats.now(commandBuffer);
            for (Ref<EntityStore> foe : Nearby.foesWithin(commandBuffer, holder, CONTACT_REACH + HEIGHT_REACH, null,
                    now, ASK)) {
                Vector3d at = Nearby.positionOf(commandBuffer, foe);
                if (at == null || !meets(from, at, moving)) {
                    continue;
                }
                Map<Ref<EntityStore>, Long> held = contacts != null ? contacts
                        : CONTACTS.computeIfAbsent(holder, h -> new ConcurrentHashMap<>());
                contacts = held;
                Long last = held.put(foe, nanos);
                if (last == null) {
                    Procs.fire(new ProcMoment(ProcTrigger.BUMP, store, commandBuffer, holder, foe, null, speed, null));
                }
            }
        } catch (Throwable t) {
            Procs.failed("a bump", t);
        }
    }

    /**
     * Does a holder at {@code from} moving at {@code moving} meet a foe at {@code at}: within {@value #CONTACT_REACH}
     * blocks along the ground and {@value #HEIGHT_REACH} up or down, and moving toward it (some of their speed along
     * the ground points at it)? Pure.
     */
    static boolean meets(@Nonnull Vector3d from, @Nonnull Vector3d at, @Nonnull Vector3d moving) {
        double dx = at.x - from.x;
        double dz = at.z - from.z;
        if (Math.abs(at.y - from.y) > HEIGHT_REACH || dx * dx + dz * dz > CONTACT_REACH * CONTACT_REACH) {
            return false;
        }
        return moving.x * dx + moving.z * dz > 0.0;
    }

    /** Forget {@code ref}, as a holder and as a foe (it left its store). */
    static void forget(@Nullable Ref<EntityStore> ref) {
        if (ref == null) {
            return;
        }
        CONTACTS.remove(ref);
        for (Map<Ref<EntityStore>, Long> contacts : CONTACTS.values()) {
            contacts.remove(ref);
        }
    }

    /** Forget everything (a test). */
    static void clear() {
        CONTACTS.clear();
    }
}
