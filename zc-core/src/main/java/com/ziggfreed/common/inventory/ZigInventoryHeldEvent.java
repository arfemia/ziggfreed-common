package com.ziggfreed.common.inventory;

import java.util.UUID;

import javax.annotation.Nonnull;

import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.event.IEvent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * A player's own bag was just put away ({@link #held()} true: an {@link InventorySnapshotStore} is about to capture and
 * strip it, for a mode that takes the bag or hands out a kit) or given back ({@link #held()} false once no store holds
 * it any more). Fired on the player's world thread, before the capture and after the restore, so a listener that can
 * move the player's own items another way (a pocket window) shuts it before anything is taken. Ask {@link
 * InventorySnapshotStore#holds} for the state at any other time.
 */
public final class ZigInventoryHeldEvent implements IEvent<Void> {

    @Nonnull private final UUID player;
    @Nonnull private final Store<EntityStore> store;
    @Nonnull private final Ref<EntityStore> ref;
    private final boolean held;

    public ZigInventoryHeldEvent(@Nonnull UUID player, @Nonnull Store<EntityStore> store, @Nonnull Ref<EntityStore> ref,
            boolean held) {
        this.player = player;
        this.store = store;
        this.ref = ref;
        this.held = held;
    }

    @Nonnull
    public UUID player() {
        return player;
    }

    @Nonnull
    public Store<EntityStore> store() {
        return store;
    }

    @Nonnull
    public Ref<EntityStore> ref() {
        return ref;
    }

    /** True when the bag was just put away, false when it was given back and nothing holds it. */
    public boolean held() {
        return held;
    }
}
