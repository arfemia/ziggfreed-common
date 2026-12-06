package com.ziggfreed.common.ui.hud.statbar;

import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.component.ComponentAccessor;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.resource.ResourceCosts;
import com.ziggfreed.common.util.SafeLog;

/**
 * What a stat bar may show in place of a stat: a reading of the player, by id, that a bar file names in its
 * {@code Reading} ({@link StatBarAsset#reading}). The library ships {@value #HEIGHT}, the block the player stands at
 * from the world's floor up (its figure the height, its fill that height against a fixed scale); a mod adds a reading of
 * its own with {@link #register}, so a bar of it is one more file. Asked on the world thread a few times a second, as
 * a stat is.
 */
public final class StatBarReadings {

    /** The player's height in blocks from the world's floor (0), the bar filling to {@link #HEIGHT_FULL_AT}. */
    public static final String HEIGHT = "ziggfreedcommon:height";

    /** One reading: the player's value now, the bar's low end and its high end; null when it cannot be read. */
    @FunctionalInterface
    public interface Reading {

        @Nullable
        ResourceCosts.Level read(@Nonnull ComponentAccessor<EntityStore> accessor, @Nonnull Ref<EntityStore> ref);
    }

    private static final Map<String, Reading> READINGS = new ConcurrentHashMap<>();

    static {
        READINGS.put(HEIGHT, StatBarReadings::height);
    }

    private StatBarReadings() {
    }

    /** Answer the reading {@code id} (matched without regard to case) with {@code reading}, in place of any before. */
    public static void register(@Nonnull String id, @Nonnull Reading reading) {
        READINGS.put(id.trim().toLowerCase(Locale.ROOT), reading);
    }

    /** Is a reading of {@code id} registered? */
    public static boolean known(@Nullable String id) {
        return id != null && READINGS.containsKey(id.trim().toLowerCase(Locale.ROOT));
    }

    /** The reading {@code id} of the player at {@code ref}, or null for an id nobody answers or a reading that fails. */
    @Nullable
    public static ResourceCosts.Level read(@Nonnull String id, @Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> ref) {
        Reading reading = READINGS.get(id.trim().toLowerCase(Locale.ROOT));
        if (reading == null) {
            return null;
        }
        try {
            return reading.read(accessor, ref);
        } catch (Throwable t) {
            SafeLog.fine("[hud] the stat bar reading '" + id + "' could not be read: " + t.getMessage());
            return null;
        }
    }

    /**
     * The height the height bar reads full at: a scale for its fill alone, never a limit (a world has no fixed top,
     * so a player above it reads a full bar and their true height in the figure).
     */
    static final double HEIGHT_FULL_AT = 320.0;

    /** The height reading of a block height {@code y}: the whole block, filling from the floor to {@link #HEIGHT_FULL_AT}. Pure. */
    @Nonnull
    static ResourceCosts.Level heightAt(double y) {
        return new ResourceCosts.Level(Math.floor(y), 0.0, HEIGHT_FULL_AT);
    }

    @Nullable
    private static ResourceCosts.Level height(@Nonnull ComponentAccessor<EntityStore> accessor,
            @Nonnull Ref<EntityStore> ref) {
        TransformComponent transform = accessor.getComponent(ref, TransformComponent.getComponentType());
        Vector3d at = transform == null ? null : transform.getPosition();
        return at == null ? null : heightAt(at.y);
    }
}
