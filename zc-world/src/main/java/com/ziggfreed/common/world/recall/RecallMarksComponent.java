package com.ziggfreed.common.world.recall;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.map.MapCodec;
import com.hypixel.hytale.component.Component;
import com.hypixel.hytale.component.ComponentRegistryProxy;
import com.hypixel.hytale.component.ComponentType;
import com.hypixel.hytale.server.core.event.events.player.PlayerConnectEvent;
import com.hypixel.hytale.server.core.plugin.PluginBase;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.util.SafeLog;

/**
 * A player's recall marks, saved WITH the player: by mark id (lower-cased), the world and the spot a
 * {@code ZigRecall} step marked, so a later recall to that mark brings them back there (a cave mouth marked, then
 * returned to). Written only by {@link Recalls}, on the player's own world thread. Append a leaf, never rename one.
 * {@link #register} runs once at the library's setup, before any world loads; {@link #install} attaches one to every
 * player's holder as they connect.
 */
public final class RecallMarksComponent implements Component<EntityStore> {

    /** The engine registry id; the persisted save key for this component. */
    public static final String REGISTRY_ID = "ZiggfreedCommon:RecallMarks";

    /** The save's {@code Version} leaf. */
    public static final int VERSION = 1;

    /** One marked spot. */
    public static final class Mark {

        @Nullable String world;
        double x;
        double y;
        double z;
        float yaw;

        public static final BuilderCodec<Mark> CODEC = BuilderCodec.builder(Mark.class, Mark::new)
                .append(new KeyedCodec<>("World", Codec.STRING), (m, v) -> m.world = v, m -> m.world).add()
                .append(new KeyedCodec<>("X", Codec.DOUBLE), (m, v) -> m.x = v, m -> m.x).add()
                .append(new KeyedCodec<>("Y", Codec.DOUBLE), (m, v) -> m.y = v, m -> m.y).add()
                .append(new KeyedCodec<>("Z", Codec.DOUBLE), (m, v) -> m.z = v, m -> m.z).add()
                .append(new KeyedCodec<>("Yaw", Codec.FLOAT), (m, v) -> m.yaw = v, m -> m.yaw).add()
                .build();

        public Mark() {
        }

        Mark(@Nonnull String world, double x, double y, double z, float yaw) {
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.yaw = yaw;
        }

        @Nullable
        public String world() {
            return world;
        }

        public double x() {
            return x;
        }

        public double y() {
            return y;
        }

        public double z() {
            return z;
        }

        public float yaw() {
            return yaw;
        }
    }

    private static final Codec<Map<String, Mark>> MARKS = new MapCodec<>(Mark.CODEC, LinkedHashMap::new, false);

    @Nullable
    private static volatile ComponentType<EntityStore, RecallMarksComponent> type;

    @Nonnull
    public static final BuilderCodec<RecallMarksComponent> CODEC = BuilderCodec
            .builder(RecallMarksComponent.class, RecallMarksComponent::new)
            .versioned()
            .codecVersion(VERSION)
            .append(new KeyedCodec<>("Marks", MARKS), (c, v) -> c.marks = copyOf(v), c -> c.marks).add()
            .build();

    private Map<String, Mark> marks = new LinkedHashMap<>();

    public RecallMarksComponent() {
    }

    /** Register the component type, once at library setup, before any world loads. Never throws. */
    @Nullable
    public static ComponentType<EntityStore, RecallMarksComponent> register(
            @Nonnull ComponentRegistryProxy<EntityStore> registry) {
        try {
            type = registry.registerComponent(RecallMarksComponent.class, REGISTRY_ID, CODEC);
            return type;
        } catch (Throwable t) {
            SafeLog.warn("[recall] could not register RecallMarksComponent: no recall mark is kept this boot", t);
            return null;
        }
    }

    /** Hang the connect hook that attaches one of these to every player's holder. */
    public static void install(@Nonnull PluginBase plugin) {
        plugin.getEventRegistry().register(PlayerConnectEvent.class, RecallMarksComponent::onPlayerConnect);
    }

    /** The registered type, or null when registration has not run or failed. */
    @Nullable
    public static ComponentType<EntityStore, RecallMarksComponent> getComponentType() {
        return type;
    }

    private static void onPlayerConnect(@Nonnull PlayerConnectEvent event) {
        try {
            ComponentType<EntityStore, RecallMarksComponent> registered = type;
            if (registered != null) {
                event.getHolder().ensureAndGetComponent(registered);
            }
        } catch (Throwable t) {
            SafeLog.warn("[recall] could not attach the recall mark record", t);
        }
    }

    /** The mark of {@code id} (any case), or null. */
    @Nullable
    public Mark mark(@Nonnull String id) {
        return marks.get(id.trim().toLowerCase(Locale.ROOT));
    }

    /** Every mark, by lower-case id. */
    @Nonnull
    public Map<String, Mark> marks() {
        return Collections.unmodifiableMap(marks);
    }

    /** Write the mark of {@code id} (any case) over any older one. */
    void put(@Nonnull String id, @Nonnull Mark mark) {
        marks.put(id.trim().toLowerCase(Locale.ROOT), mark);
    }

    @Nonnull
    private static Map<String, Mark> copyOf(@Nullable Map<String, Mark> from) {
        Map<String, Mark> out = new LinkedHashMap<>();
        if (from != null) {
            for (Map.Entry<String, Mark> entry : from.entrySet()) {
                if (entry.getKey() != null && !entry.getKey().isBlank() && entry.getValue() != null
                        && entry.getValue().world != null) {
                    out.put(entry.getKey().trim().toLowerCase(Locale.ROOT), entry.getValue());
                }
            }
        }
        return out;
    }

    @Override
    public RecallMarksComponent clone() {
        RecallMarksComponent c = new RecallMarksComponent();
        for (Map.Entry<String, Mark> entry : marks.entrySet()) {
            Mark m = entry.getValue();
            c.marks.put(entry.getKey(), new Mark(m.world == null ? "" : m.world, m.x, m.y, m.z, m.yaw));
        }
        return c;
    }
}
