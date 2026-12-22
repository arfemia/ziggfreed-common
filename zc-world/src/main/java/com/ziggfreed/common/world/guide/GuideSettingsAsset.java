package com.ziggfreed.common.world.guide;

import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.util.Internal;

/**
 * The server's one word on the ground guides ({@link ZigGroundGuideInteraction}) and the buried caches
 * ({@code world/cache/}): whether each runs at all, and the bounds every guide and cache is held to whatever its own
 * file asks. The FILE NAME is the record's id, and the record both read is {@value #SHARED_ID}.
 *
 * <p>Authored at {@code Server/ZiggfreedCommon/GuideSettings/Default.json}, which this library ships; the owner layer
 * is {@code mods/ziggfreedcommon/}{@value GuideSettingsConfig#OWNER_FILE} (the Ground Guides screen on
 * {@code /zigadmin}):
 * <pre>{@code
 * { "Default": { "Guides": { "Enabled": false }, "Caches": { "ForgetAfterHours": 72 } } }
 * }</pre>
 */
@Internal
public final class GuideSettingsAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, GuideSettingsAsset>> {

    /** Where these are authored. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/GuideSettings";

    /** The id of the record every guide and cache reads (the file is {@code Default.json}; ids fold lower-case). */
    public static final String SHARED_ID = "default";

    /** The widest a guide looks, in blocks, unless written. */
    public static final double DEFAULT_GUIDE_MAX_RADIUS = 48.0;

    /** The longest a guide shows, in seconds, unless written. */
    public static final double DEFAULT_GUIDE_MAX_SECONDS = 60.0;

    /** The most marks one drawing of a guide sends, unless written. */
    public static final int DEFAULT_GUIDE_MAX_POINTS = 120;

    /** The widest a cache is buried from where it was earned, in blocks, unless written. */
    public static final double DEFAULT_CACHE_MAX_RADIUS = 64.0;

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable protected Guides guides;
    @Nullable protected Caches caches;

    public static final AssetBuilderCodec<String, GuideSettingsAsset> CODEC = AssetBuilderCodec.builder(
                    GuideSettingsAsset.class,
                    GuideSettingsAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Guides", Guides.CODEC, false),
                    (a, v) -> a.guides = v, a -> a.guides, (a, p) -> a.guides = p.guides)
            .documentation("The ground guides: the marks a talent or an item draws for one player (a trail to the "
                    + "next ore, a flash at a drop ahead, a level or chalk line on the ground).").add()
            .appendInherited(new KeyedCodec<>("Caches", Caches.CODEC, false),
                    (a, v) -> a.caches = v, a -> a.caches, (a, p) -> a.caches = p.caches)
            .documentation("The buried caches: a chest a reward buries under the ground for one player to dig up.")
            .add()
            .build();

    public GuideSettingsAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    /** Whether any ground guide draws at all; true unless written false. */
    public boolean guidesEnabled() {
        return guides == null || guides.enabled == null || guides.enabled;
    }

    /** The widest any guide looks, in blocks, at least 1. */
    public double guideMaxRadius() {
        return guides == null ? DEFAULT_GUIDE_MAX_RADIUS : positive(guides.maxRadius, DEFAULT_GUIDE_MAX_RADIUS, 1.0);
    }

    /** The longest any guide shows, in seconds, at least half a second. */
    public double guideMaxSeconds() {
        return guides == null ? DEFAULT_GUIDE_MAX_SECONDS : positive(guides.maxSeconds, DEFAULT_GUIDE_MAX_SECONDS, 0.5);
    }

    /** The most marks one drawing sends, at least 1. */
    public int guideMaxPoints() {
        return guides == null || guides.maxPoints == null || guides.maxPoints < 1
                ? DEFAULT_GUIDE_MAX_POINTS : guides.maxPoints;
    }

    /** Whether a cache reward buries anything; true unless written false. */
    public boolean cachesEnabled() {
        return caches == null || caches.enabled == null || caches.enabled;
    }

    /** The widest a cache is buried from where it was earned, in blocks, at least 1. */
    public double cacheMaxRadius() {
        return caches == null ? DEFAULT_CACHE_MAX_RADIUS : positive(caches.maxRadius, DEFAULT_CACHE_MAX_RADIUS, 1.0);
    }

    /** How long a cache nobody dug up is kept, in hours; 0 (the default) keeps it until it is dug up. */
    public double cacheForgetAfterHours() {
        return caches == null || caches.forgetAfterHours == null || !(caches.forgetAfterHours > 0.0)
                ? 0.0 : caches.forgetAfterHours;
    }

    private static double positive(@Nullable Double value, double fallback, double floor) {
        return value == null || !Double.isFinite(value) ? fallback : Math.max(floor, value);
    }

    /** The Guides group. */
    public static final class Guides {

        @Nullable protected Boolean enabled;
        @Nullable protected Double maxRadius;
        @Nullable protected Double maxSeconds;
        @Nullable protected Integer maxPoints;

        public static final BuilderCodec<Guides> CODEC = BuilderCodec.builder(Guides.class, Guides::new)
                .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                        (o, v) -> o.enabled = v, o -> o.enabled, (o, p) -> o.enabled = p.enabled)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("False: no ground guide draws anything, for anyone. True when unauthored.").add()
                .appendInherited(new KeyedCodec<>("MaxRadius", Codec.DOUBLE, false),
                        (o, v) -> o.maxRadius = v, o -> o.maxRadius, (o, p) -> o.maxRadius = p.maxRadius)
                .metadata(EditorSchema.defaultValue(DEFAULT_GUIDE_MAX_RADIUS))
                .documentation("The farthest any guide looks for what it points to, in blocks, whatever its own "
                        + "file asks. " + (int) DEFAULT_GUIDE_MAX_RADIUS + " when unauthored.").add()
                .appendInherited(new KeyedCodec<>("MaxSeconds", Codec.DOUBLE, false),
                        (o, v) -> o.maxSeconds = v, o -> o.maxSeconds, (o, p) -> o.maxSeconds = p.maxSeconds)
                .metadata(EditorSchema.defaultValue(DEFAULT_GUIDE_MAX_SECONDS))
                .documentation("The longest any guide stays up, in seconds. " + (int) DEFAULT_GUIDE_MAX_SECONDS
                        + " when unauthored.").add()
                .appendInherited(new KeyedCodec<>("MaxPoints", Codec.INTEGER, false),
                        (o, v) -> o.maxPoints = v, o -> o.maxPoints, (o, p) -> o.maxPoints = p.maxPoints)
                .metadata(EditorSchema.defaultValue((long) DEFAULT_GUIDE_MAX_POINTS))
                .documentation("The most marks one drawing of a guide sends its player, so a long line never floods "
                        + "a client. " + DEFAULT_GUIDE_MAX_POINTS + " when unauthored.").add()
                .build();

        public Guides() {
        }
    }

    /** The Caches group. */
    public static final class Caches {

        @Nullable protected Boolean enabled;
        @Nullable protected Double maxRadius;
        @Nullable protected Double forgetAfterHours;

        public static final BuilderCodec<Caches> CODEC = BuilderCodec.builder(Caches.class, Caches::new)
                .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                        (o, v) -> o.enabled = v, o -> o.enabled, (o, p) -> o.enabled = p.enabled)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("False: a cache reward buries nothing, and a cache already buried is not dug up "
                        + "while it stays false. True when unauthored.").add()
                .appendInherited(new KeyedCodec<>("MaxRadius", Codec.DOUBLE, false),
                        (o, v) -> o.maxRadius = v, o -> o.maxRadius, (o, p) -> o.maxRadius = p.maxRadius)
                .metadata(EditorSchema.defaultValue(DEFAULT_CACHE_MAX_RADIUS))
                .documentation("The farthest from where it was earned a cache is buried, in blocks, whatever the "
                        + "reward asks. " + (int) DEFAULT_CACHE_MAX_RADIUS + " when unauthored.").add()
                .appendInherited(new KeyedCodec<>("ForgetAfterHours", Codec.DOUBLE, false),
                        (o, v) -> o.forgetAfterHours = v, o -> o.forgetAfterHours,
                        (o, p) -> o.forgetAfterHours = p.forgetAfterHours)
                .metadata(EditorSchema.defaultValue(0.0))
                .documentation("How long a cache nobody dug up is kept, in real hours, before it is forgotten. 0, the "
                        + "default, keeps it until its finder digs it up.").add()
                .build();

        public Caches() {
        }
    }
}
