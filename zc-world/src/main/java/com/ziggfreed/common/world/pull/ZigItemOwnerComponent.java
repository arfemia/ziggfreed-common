package com.ziggfreed.common.world.pull;

import java.util.UUID;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;

/**
 * Whose a loose item is ({@link LooseItemOwners}: the player who threw or dropped it, or whose death spilled it), saved
 * with the item entity, so the mark lasts while the item lies there: through a chunk unloading and loading again, a
 * world change and a restart. Its save is append-only: a new fact is a new leaf. Registered by {@link PullBootstrap}
 * at setup, before any world loads.
 */
public final class ZigItemOwnerComponent implements Component<EntityStore> {

    /** The registered type, or null until {@link #register} runs. */
    @Nullable
    public static ComponentType<EntityStore, ZigItemOwnerComponent> TYPE;

    /** The registration id (namespaced, stable: it is saved on every marked item). */
    public static final String REGISTRY_ID = "ZiggfreedCommon:ItemOwner";

    /** The save's {@code Version} leaf. */
    public static final int VERSION = 1;

    @Nonnull
    public static final BuilderCodec<ZigItemOwnerComponent> CODEC = BuilderCodec
            .builder(ZigItemOwnerComponent.class, ZigItemOwnerComponent::new)
            .versioned()
            .codecVersion(VERSION)
            .append(new KeyedCodec<>("Owner", Codec.STRING), (c, v) -> c.owner = v, c -> c.owner).add()
            .build();

    @Nullable
    private String owner;

    public ZigItemOwnerComponent() {
    }

    public ZigItemOwnerComponent(@Nonnull UUID owner) {
        this.owner = owner.toString();
    }

    /** The owner's id, or null for a record that cannot be read. */
    @Nullable
    public UUID owner() {
        if (owner == null || owner.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(owner.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Register the type (setup, once). */
    public static void register(@Nonnull ComponentRegistryProxy<EntityStore> registry) {
        TYPE = registry.registerComponent(ZigItemOwnerComponent.class, REGISTRY_ID, CODEC);
    }

    @Override
    @SuppressWarnings("CloneDeclaresCloneNotSupported")
    public ZigItemOwnerComponent clone() {
        ZigItemOwnerComponent copy = new ZigItemOwnerComponent();
        copy.owner = owner;
        return copy;
    }
}
