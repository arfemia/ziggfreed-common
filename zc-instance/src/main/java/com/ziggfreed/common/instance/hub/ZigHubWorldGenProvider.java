package com.ziggfreed.common.instance.hub;

import java.util.ArrayList;
import java.util.List;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.asset.type.environment.config.Environment;
import com.hypixel.hytale.server.core.codec.ProtocolCodecs;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.worldgen.IWorldGen;
import com.hypixel.hytale.server.core.universe.world.worldgen.provider.IWorldGenProvider;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.instance.dungeon.gen.PrefabPaint;
import com.ziggfreed.common.instance.dungeon.layout.asset.PrefabPoolIndex;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * The world generator Type {@code ZigHub}, registered into the engine's own {@code IWorldGenProvider.CODEC} at setup,
 * which the hub's template names ({@code "WorldGen": {"Type": "ZigHub"}}). Each copy decodes its own, so this object
 * is the copy's: it lays the copy out once, the first time anything asks ({@link #plan()}, at the latest as the copy's
 * generator is made, before any chunk generates), and its generator paints every chunk of the hub's ground from that
 * plan through the library's one generator route, the generated dungeon's ({@code PrefabPaint}). Its fields are the
 * hub's setting, on the same block and under the same keys as vanilla's {@code Void} provider ({@code Environment},
 * {@code Tint}), plus the block its ground is laid in ({@code Floor}), what stands on the streets between the lots
 * ({@code Streets}) and the prefabs that stand around the hub ({@code Surroundings}); no chunk files ship: the hub is
 * built afresh each time a copy opens.
 */
@Internal
public final class ZigHubWorldGenProvider implements IWorldGenProvider {

    /** The Type key in {@code IWorldGenProvider.CODEC}. */
    public static final String TYPE = "ZigHub";

    /** The environment a hub stands in when its template names none, as vanilla's void reads a missing one. */
    static final String DEFAULT_ENVIRONMENT = "Default";

    public static final BuilderCodec<ZigHubWorldGenProvider> CODEC = BuilderCodec
            .builder(ZigHubWorldGenProvider.class, ZigHubWorldGenProvider::new)
            .documentation("The temple hub's world: its setting (sky, tint and the land around it), with the "
                    + "districts in force as each copy opens each written onto its lot by ziggfreed-common as the "
                    + "ground loads. Named by ziggfreed-common's hub template, ZiggfreedCommon_Hub.")
            .append(new KeyedCodec<>("Environment", Codec.STRING, false),
                    (o, v) -> o.environment = v, o -> o.environment)
            .metadata(EditorSchema.assetRef(Environment.class))
            .metadata(EditorSchema.defaultValue(DEFAULT_ENVIRONMENT))
            .documentation("The environment every column of the hub stands in (its sky, clouds, fog, weather and "
                    + "ambient sound), as vanilla's Void world names one. Default when left out; an id no loaded pack "
                    + "ships is warned about and read as Default.").add()
            .append(new KeyedCodec<>("Tint", ProtocolCodecs.COLOR, false),
                    (o, v) -> o.tint = v, o -> o.tint)
            .documentation("The tint every column of the hub takes (grass and leaves), as vanilla's Void world "
                    + "names one. Untinted when left out.").add()
            .append(new KeyedCodec<>("Floor", Codec.STRING, false),
                    (o, v) -> o.floor = v, o -> o.floor)
            .metadata(EditorSchema.assetRef(BlockType.class))
            .metadata(EditorSchema.defaultValue(HubPlan.DEFAULT_FLOOR))
            .documentation("The block the hub's ground is laid in, under every lot and on the streets between them. "
                    + "The prefabs Streets names are painted over it, so where they cover the streets it shows only "
                    + "on the lots. A district lays its own lot in another block by naming Prefab.Floor; one that "
                    + "names none needs nothing to match its neighbours. " + HubPlan.DEFAULT_FLOOR + " when left "
                    + "out, or when no loaded pack ships the block named, so the streets always have ground.").add()
            .append(new KeyedCodec<>("Streets", Codec.STRING_ARRAY, false),
                    (o, v) -> o.streets = v, o -> o.streets)
            .documentation("The prefabs that dress the streets, each a prefab key or a folder of prefabs (Folder.*), "
                    + "every one of them painted with its anchor on the hub's centre at the floor row, over the "
                    + "ground. They paint only between the lots, so they never write on a district and stay as they "
                    + "are whichever district stands where. Where they lay blocks they cover the ground, the hub's Floor "
                    + "and a district's Prefab.Floor alike. None when left out: the streets are then bare Floor.").add()
            .append(new KeyedCodec<>("Surroundings", Codec.STRING_ARRAY, false),
                    (o, v) -> o.surroundings = v, o -> o.surroundings)
            .documentation("The prefabs that stand around the hub, each a prefab key or a folder of prefabs "
                    + "(Folder.*), every one of them painted with its anchor on the hub's centre at the floor row. "
                    + "They paint only outside the hub's own ground (beyond its lots and streets, and below its "
                    + "cellars), so a district never needs an edit for them. None when left out.").add()
            .build();

    @Nullable private String environment;
    @Nullable private Color tint;
    @Nullable private String floor;
    @Nullable private String[] streets;
    @Nullable private String[] surroundings;
    @Nullable private volatile HubPlan plan;
    @Nullable private volatile PrefabPoolIndex pools;

    public ZigHubWorldGenProvider() {
    }

    @Nonnull
    @Override
    public IWorldGen getGenerator() {
        plan();
        return new ZigHubWorldGen(this);
    }

    /**
     * The hub provider {@code world} runs on, or null when it runs on another generator. A world of an owner's own may
     * run on it too; whether one is a copy that may be closed is {@link HubRefresh#isCopy(World)}'s to say.
     */
    @Nullable
    public static ZigHubWorldGenProvider of(@Nullable World world) {
        return world != null && world.getWorldConfig().getWorldGenProvider() instanceof ZigHubWorldGenProvider hub
                ? hub : null;
    }

    /**
     * The copy's layout, made the first time it is asked for from the districts in force then, and kept for the copy's
     * life. A layout that cannot be made is warned about and the copy gets the bare landing, so it still opens.
     */
    @Nonnull
    public HubPlan plan() {
        HubPlan known = plan;
        if (known == null) {
            synchronized (this) {
                known = plan;
                if (known == null) {
                    known = build();
                    plan = known;
                }
            }
        }
        return known;
    }

    /** The copy's layout when it is made already, else null: asking makes none. */
    @Nullable
    HubPlan laidOut() {
        return plan;
    }

    /**
     * The environment id the hub's columns stand in: the one a dressing the copy wears names
     * ({@code Dresses.Environment}), else the one {@code Environment} names, else {@code Default} (an id no loaded pack
     * ships is said once).
     */
    int environmentId() {
        String dressed = HubDressings.environment(plan().dressings());
        if (dressed != null) {
            int id = PrefabPaint.environment(dressed);
            if (id >= 0) {
                return id;
            }
            SafeLog.warn("[hub] a hub dressing names the environment " + dressed + ", which no loaded pack ships; the "
                    + "hub keeps its own");
        }
        String key = environment == null || environment.isBlank() ? DEFAULT_ENVIRONMENT : environment.trim();
        int id = PrefabPaint.environment(key);
        if (id < 0) {
            SafeLog.warn("[hub] the hub's template names the environment " + key + ", which no loaded pack ships; "
                    + "the hub stands in " + DEFAULT_ENVIRONMENT);
            return PrefabPaint.defaultEnvironment();
        }
        return id;
    }

    /** The tint the hub's columns take, packed; 0 for none. */
    int tint() {
        return PrefabPaint.tint(tint);
    }

    /** The prefab keys {@code written} holds, blanks dropped; empty for none. */
    @Nonnull
    private static List<String> keys(@Nullable String[] written) {
        List<String> out = new ArrayList<>();
        if (written != null) {
            for (String key : written) {
                if (key != null && !key.isBlank()) {
                    out.add(key.trim());
                }
            }
        }
        return out;
    }

    /** The copy's prefab pools, read once per copy (packs do not reload under a running copy). */
    @Nonnull
    PrefabPoolIndex pools() {
        PrefabPoolIndex known = pools;
        if (known == null) {
            synchronized (this) {
                known = pools;
                if (known == null) {
                    known = PrefabPoolIndex.live();
                    pools = known;
                }
            }
        }
        return known;
    }

    @Nonnull
    private HubPlan build() {
        try {
            HubPlan made = HubPlan.build(HubDistrictConfig.getInstance(), pools(), floor, keys(streets),
                    keys(surroundings));
            SafeLog.info("[hub] a hub copy is laid out: " + made.summary());
            return made;
        } catch (Throwable t) {
            SafeLog.warn("[hub] a hub copy could not be laid out from its districts; it opens with its landing alone",
                    t);
            return HubPlan.bare();
        }
    }

    @Nonnull
    @Override
    public String toString() {
        return "ZigHubWorldGenProvider{environment='" + environment + "', laidOut=" + (plan != null) + "}";
    }
}
