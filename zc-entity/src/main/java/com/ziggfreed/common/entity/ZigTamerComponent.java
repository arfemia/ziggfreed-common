package com.ziggfreed.common.entity;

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
 * Who tamed a game animal: the player whose use turned it into a tamed role ({@link CreatureTamers}), saved with the
 * animal so it is still theirs after a restart, and read as its owner by zc-core's {@code CreatureOwners} after every
 * mod that keeps companions. Registered by {@code EntityBootstrap} at setup, before any world loads.
 */
public final class ZigTamerComponent implements Component<EntityStore> {

    /** The registered type, or null until {@link #register} runs. */
    @Nullable
    public static ComponentType<EntityStore, ZigTamerComponent> TYPE;

    /** The registration id (namespaced, stable: it is saved on every tamed animal). */
    public static final String REGISTRY_ID = "ZiggfreedCommon:Tamer";

    /** The save's {@code Version} leaf. */
    public static final int VERSION = 1;

    @Nonnull
    public static final BuilderCodec<ZigTamerComponent> CODEC = BuilderCodec
            .builder(ZigTamerComponent.class, ZigTamerComponent::new)
            .versioned()
            .codecVersion(VERSION)
            .append(new KeyedCodec<>("Tamer", Codec.STRING), (c, v) -> c.tamer = v, c -> c.tamer).add()
            .append(new KeyedCodec<>("TamedAtMs", Codec.LONG),
                    (c, v) -> c.tamedAtMs = v == null ? 0L : v, c -> Long.valueOf(c.tamedAtMs)).add()
            .build();

    @Nullable
    private String tamer;
    private long tamedAtMs;

    public ZigTamerComponent() {
    }

    public ZigTamerComponent(@Nonnull UUID tamer, long tamedAtMs) {
        this.tamer = tamer.toString();
        this.tamedAtMs = tamedAtMs;
    }

    /** The tamer's id, or null for a record that cannot be read. */
    @Nullable
    public UUID tamer() {
        if (tamer == null || tamer.isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(tamer.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** When it was tamed, in epoch milliseconds (0 when unknown). */
    public long tamedAtMs() {
        return tamedAtMs;
    }

    /** Register the type (setup, once). */
    public static void register(@Nonnull ComponentRegistryProxy<EntityStore> registry) {
        TYPE = registry.registerComponent(ZigTamerComponent.class, REGISTRY_ID, CODEC);
    }

    @Override
    @SuppressWarnings("CloneDeclaresCloneNotSupported")
    public ZigTamerComponent clone() {
        ZigTamerComponent copy = new ZigTamerComponent();
        copy.tamer = tamer;
        copy.tamedAtMs = tamedAtMs;
        return copy;
    }
}
