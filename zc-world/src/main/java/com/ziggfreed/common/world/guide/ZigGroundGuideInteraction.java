package com.ziggfreed.common.world.guide;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import org.joml.Vector3d;

import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.component.CommandBuffer;
import com.hypixel.hytale.component.Ref;
import com.hypixel.hytale.component.Store;
import com.hypixel.hytale.protocol.Color;
import com.hypixel.hytale.protocol.InteractionType;
import com.hypixel.hytale.server.core.asset.type.particle.config.ParticleSystem;
import com.hypixel.hytale.server.core.entity.InteractionContext;
import com.hypixel.hytale.server.core.modules.entity.component.HeadRotation;
import com.hypixel.hytale.server.core.modules.entity.component.TransformComponent;
import com.hypixel.hytale.server.core.modules.entity.damage.DeathComponent;
import com.hypixel.hytale.server.core.modules.interaction.interaction.CooldownHandler;
import com.hypixel.hytale.server.core.modules.interaction.interaction.config.SimpleInstantInteraction;
import com.hypixel.hytale.server.core.universe.PlayerRef;
import com.hypixel.hytale.server.core.universe.world.World;
import com.hypixel.hytale.server.core.universe.world.storage.EntityStore;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.cast.ModelParticleService;
import com.ziggfreed.common.cast.WorldTasks;
import com.ziggfreed.common.interaction.type.InteractionCtx;
import com.ziggfreed.common.interaction.type.InteractionOutcome;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.world.SectionBlockCursor;
import com.ziggfreed.common.world.cache.BuriedCaches;

/**
 * A mark on the ground that one player alone sees, for a while: the ground guide. It points the player running the
 * chain at one thing ({@code Toward}: the nearest block of a kind, their own nearest buried cache, the drop ahead of
 * them, the ground they look at) and draws it with particles sent to them alone
 * ({@link ModelParticleService#spawnFor}): a mark at the thing, and as its {@code Draw} knobs say a dotted line from
 * them to it, set on the ground or held at the height of their feet, an upright line joining that height to the
 * ground, the line turned square to the block grid and run on past the mark. It draws again every {@code IntervalMs}
 * for {@code DurationMs}; with {@code Follow} each drawing reads where they now stand and look.
 *
 * <pre>{@code
 * { "Type": "ZigGroundGuide",
 *   "Toward": { "Nearest": { "Match": [ "BlockFamily:Ore" ], "Radius": 16 } },
 *   "Draw": { "Line": true, "Spacing": 1.5 },
 *   "DurationMs": 6000, "IntervalMs": 1000, "Follow": true }
 * }</pre>
 *
 * <p>{@code Toward} names one thing: the first of {@code Nearest}, {@code Cache}, {@code Drop} and {@code Look} written
 * is the one read. A run that finds nothing to point to draws nothing that time (a {@code Follow} run tries again at
 * its next drawing). Every number is held to the owner's Ground Guides screen ({@link GuideSettingsAsset}), which may
 * also switch every guide off. A passive talent shows one through a held effect's own effect landing: a held effect
 * (zc-track's held effects) puts its effect on while its condition holds (zc-entity's {@code ZigDropAhead}), and a
 * proc on that effect's landing ({@code EffectLanded}) runs a root holding this Type.
 *
 * <p>Information only: it changes no block and strikes no one. It never holds the chain: the drawings after the first
 * run later on the world thread ({@link WorldTasks}), and one that finds its player dead or gone ends the run.
 */
public final class ZigGroundGuideInteraction extends SimpleInstantInteraction {

    /** The authored {@code "Type"} name. */
    public static final String TYPE_NAME = "ZigGroundGuide";

    /** The particles a guide draws with when unwritten: the glint the family's reveals already use. */
    public static final String DEFAULT_PARTICLES = "Block_Gem_Sparks";

    static final double DEFAULT_DURATION_MS = 5000.0;
    static final double DEFAULT_INTERVAL_MS = 1000.0;
    static final double MIN_INTERVAL_MS = 250.0;
    static final double DEFAULT_SPACING = 1.0;
    static final double DEFAULT_NEAREST_RADIUS = 16.0;
    static final double DEFAULT_CACHE_RADIUS = 32.0;
    static final double DEFAULT_LOOK_REACH = 24.0;
    static final int DEFAULT_DROP_MIN = 4;
    static final double DEFAULT_DROP_REACH = 4.0;
    /** The most drawings one run queues. */
    static final int MAX_DRAWINGS = 120;

    @Nullable protected Toward toward;
    @Nullable protected DrawGroup draw;
    @Nullable protected Double durationMs;
    @Nullable protected Double intervalMs;
    @Nullable protected Boolean follow;
    @Nullable protected String particles;
    @Nullable protected Double scale;
    @Nullable protected String color;

    private static final class Holder {
        static final BuilderCodec<ZigGroundGuideInteraction> CODEC = BuilderCodec.builder(
                        ZigGroundGuideInteraction.class, ZigGroundGuideInteraction::new, SimpleInstantInteraction.CODEC)
                .documentation("Draws a mark on the ground that only the player running the chain sees: at the thing "
                        + "Toward names, and as Draw says a line from them to it. It draws again every IntervalMs for "
                        + "DurationMs.")
                .appendInherited(new KeyedCodec<>("Toward", Toward.CODEC, false),
                        (i, v) -> i.toward = v, i -> i.toward, (i, p) -> i.toward = p.toward)
                .documentation("What the guide points to: the first of Nearest, Cache, Drop and Look written. With "
                        + "none, it points to nothing and draws nothing.")
                .add()
                .appendInherited(new KeyedCodec<>("Draw", DrawGroup.CODEC, false),
                        (i, v) -> i.draw = v, i -> i.draw, (i, p) -> i.draw = p.draw)
                .documentation("How it is drawn. Unwritten, a single mark at the thing.")
                .add()
                .appendInherited(new KeyedCodec<>("DurationMs", Codec.DOUBLE, false),
                        (i, v) -> i.durationMs = v, i -> i.durationMs, (i, p) -> i.durationMs = p.durationMs)
                .metadata(EditorSchema.defaultValue(DEFAULT_DURATION_MS))
                .documentation("How long the guide shows, in milliseconds, held to the owner's longest. "
                        + (long) DEFAULT_DURATION_MS + " when unwritten.")
                .add()
                .appendInherited(new KeyedCodec<>("IntervalMs", Codec.DOUBLE, false),
                        (i, v) -> i.intervalMs = v, i -> i.intervalMs, (i, p) -> i.intervalMs = p.intervalMs)
                .metadata(EditorSchema.defaultValue(DEFAULT_INTERVAL_MS))
                .documentation("How often it draws again, in milliseconds, at least " + (long) MIN_INTERVAL_MS
                        + "; each drawing lasts until the next. " + (long) DEFAULT_INTERVAL_MS + " when unwritten.")
                .add()
                .appendInherited(new KeyedCodec<>("Follow", Codec.BOOLEAN, false),
                        (i, v) -> i.follow = v, i -> i.follow, (i, p) -> i.follow = p.follow)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("True: each drawing starts from where the player now stands, and a Drop or Look guide "
                        + "finds its thing again from where they now face. False: the first drawing stays where it "
                        + "was put (a chalk line laid out on the ground). True when unwritten.")
                .add()
                .appendInherited(new KeyedCodec<>("Particles", Codec.STRING, false),
                        (i, v) -> i.particles = v, i -> i.particles, (i, p) -> i.particles = p.particles)
                .metadata(EditorSchema.assetRef(ParticleSystem.class.getSimpleName()))
                .documentation("The particle system each mark is drawn with, by id. " + DEFAULT_PARTICLES
                        + " when unwritten.")
                .add()
                .appendInherited(new KeyedCodec<>("Scale", Codec.DOUBLE, false),
                        (i, v) -> i.scale = v, i -> i.scale, (i, p) -> i.scale = p.scale)
                .metadata(EditorSchema.defaultValue(1.0))
                .documentation("How big each mark is drawn. 1 when unwritten.")
                .add()
                .appendInherited(new KeyedCodec<>("Color", Codec.STRING, false),
                        (i, v) -> i.color = v, i -> i.color, (i, p) -> i.color = p.color)
                .documentation("A six-digit hex tint for the marks (#9fe8ff). Unwritten, the particles' own colours.")
                .add()
                .build();
    }

    /** The codec, built on first call. Only registration and a codec test invoke this. */
    @Nonnull
    public static BuilderCodec<ZigGroundGuideInteraction> codec() {
        return Holder.CODEC;
    }

    // ==================== groups ====================

    /** What a guide points to: one of four groups, the first written read. */
    public static final class Toward {

        @Nullable protected Nearest nearest;
        @Nullable protected Cache cache;
        @Nullable protected Drop drop;
        @Nullable protected Look look;

        public static final BuilderCodec<Toward> CODEC = BuilderCodec.builder(Toward.class, Toward::new)
                .appendInherited(new KeyedCodec<>("Nearest", Nearest.CODEC, false),
                        (o, v) -> o.nearest = v, o -> o.nearest, (o, p) -> o.nearest = p.nearest)
                .documentation("The nearest block of a kind (a trail to the next ore).").add()
                .appendInherited(new KeyedCodec<>("Cache", Cache.CODEC, false),
                        (o, v) -> o.cache = v, o -> o.cache, (o, p) -> o.cache = p.cache)
                .documentation("The player's own nearest buried cache, not yet dug up.").add()
                .appendInherited(new KeyedCodec<>("Drop", Drop.CODEC, false),
                        (o, v) -> o.drop = v, o -> o.drop, (o, p) -> o.drop = p.drop)
                .documentation("The edge of a drop ahead of the player, along their level facing.").add()
                .appendInherited(new KeyedCodec<>("Look", Look.CODEC, false),
                        (o, v) -> o.look = v, o -> o.look, (o, p) -> o.look = p.look)
                .documentation("The top of the block the player looks at.").add()
                .build();

        public Toward() {
        }
    }

    /** The nearest block a set of keys covers, within a radius. */
    public static final class Nearest {

        @Nullable protected String[] match;
        @Nullable protected Double radius;
        @Nullable private volatile List<MatchKey> keys;

        public static final BuilderCodec<Nearest> CODEC = BuilderCodec.builder(Nearest.class, Nearest::new)
                .appendInherited(new KeyedCodec<>("Match", Codec.STRING_ARRAY, false),
                        (o, v) -> o.match = v, o -> o.match, (o, p) -> o.match = p.match)
                .documentation("Which blocks count, each a block id pattern (Ore_Iron_*) or a set key "
                        + "(BlockFamily:Ore, ItemTag:Type=Ore). Any one covering a block counts it. None counts "
                        + "nothing.").add()
                .appendInherited(new KeyedCodec<>("Radius", Codec.DOUBLE, false),
                        (o, v) -> o.radius = v, o -> o.radius, (o, p) -> o.radius = p.radius)
                .metadata(EditorSchema.defaultValue(DEFAULT_NEAREST_RADIUS))
                .documentation("How far from the player to look, in blocks. " + (int) DEFAULT_NEAREST_RADIUS
                        + " when unwritten.").add()
                .build();

        public Nearest() {
        }

        /** The keys, parsed once. */
        @Nonnull
        List<MatchKey> keys() {
            List<MatchKey> parsed = keys;
            if (parsed == null) {
                List<MatchKey> out = new ArrayList<>();
                if (match != null) {
                    for (String one : match) {
                        if (one != null && !one.isBlank()) {
                            out.add(MatchKey.parse(one));
                        }
                    }
                }
                parsed = List.copyOf(out);
                keys = parsed;
            }
            return parsed;
        }
    }

    /** The player's own nearest buried cache within a radius. */
    public static final class Cache {

        @Nullable protected Double radius;

        public static final BuilderCodec<Cache> CODEC = BuilderCodec.builder(Cache.class, Cache::new)
                .appendInherited(new KeyedCodec<>("Radius", Codec.DOUBLE, false),
                        (o, v) -> o.radius = v, o -> o.radius, (o, p) -> o.radius = p.radius)
                .metadata(EditorSchema.defaultValue(DEFAULT_CACHE_RADIUS))
                .documentation("How far from the player to look, in blocks. " + (int) DEFAULT_CACHE_RADIUS
                        + " when unwritten.").add()
                .build();

        public Cache() {
        }
    }

    /** A drop ahead: the read zc-entity's ZigDropAhead condition makes. */
    public static final class Drop {

        @Nullable protected Integer min;
        @Nullable protected Double reach;

        public static final BuilderCodec<Drop> CODEC = BuilderCodec.builder(Drop.class, Drop::new)
                .appendInherited(new KeyedCodec<>("Min", Codec.INTEGER, false),
                        (o, v) -> o.min = v, o -> o.min, (o, p) -> o.min = p.min)
                .metadata(EditorSchema.defaultValue((long) DEFAULT_DROP_MIN))
                .documentation("How many blocks the ground must fall away to count. " + DEFAULT_DROP_MIN
                        + " when unwritten.").add()
                .appendInherited(new KeyedCodec<>("Reach", Codec.DOUBLE, false),
                        (o, v) -> o.reach = v, o -> o.reach, (o, p) -> o.reach = p.reach)
                .metadata(EditorSchema.defaultValue(DEFAULT_DROP_REACH))
                .documentation("How far ahead the drop may open, in blocks. " + DEFAULT_DROP_REACH
                        + " when unwritten.").add()
                .build();

        public Drop() {
        }
    }

    /** The block the player looks at, within a reach. */
    public static final class Look {

        @Nullable protected Double reach;

        public static final BuilderCodec<Look> CODEC = BuilderCodec.builder(Look.class, Look::new)
                .appendInherited(new KeyedCodec<>("Reach", Codec.DOUBLE, false),
                        (o, v) -> o.reach = v, o -> o.reach, (o, p) -> o.reach = p.reach)
                .metadata(EditorSchema.defaultValue(DEFAULT_LOOK_REACH))
                .documentation("How far the look reaches, in blocks. " + (int) DEFAULT_LOOK_REACH
                        + " when unwritten.").add()
                .build();

        public Look() {
        }
    }

    /** How a guide is drawn: orthogonal switches, each off unless written. */
    public static final class DrawGroup {

        @Nullable protected Boolean line;
        @Nullable protected Double spacing;
        @Nullable protected Boolean onGround;
        @Nullable protected Boolean feetLevel;
        @Nullable protected Boolean plumb;
        @Nullable protected Boolean square;
        @Nullable protected Double extend;

        public static final BuilderCodec<DrawGroup> CODEC = BuilderCodec.builder(DrawGroup.class, DrawGroup::new)
                .appendInherited(new KeyedCodec<>("Line", Codec.BOOLEAN, false),
                        (o, v) -> o.line = v, o -> o.line, (o, p) -> o.line = p.line)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: a dotted line runs from the player to the mark. False when unwritten.").add()
                .appendInherited(new KeyedCodec<>("Spacing", Codec.DOUBLE, false),
                        (o, v) -> o.spacing = v, o -> o.spacing, (o, p) -> o.spacing = p.spacing)
                .metadata(EditorSchema.defaultValue(DEFAULT_SPACING))
                .documentation("Blocks between two marks of a line, at least " + GroundGuides.MIN_SPACING + ". "
                        + DEFAULT_SPACING + " when unwritten.").add()
                .appendInherited(new KeyedCodec<>("OnGround", Codec.BOOLEAN, false),
                        (o, v) -> o.onGround = v, o -> o.onGround, (o, p) -> o.onGround = p.onGround)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: each mark is set on the ground under it, so a line follows the land. False "
                        + "when unwritten.").add()
                .appendInherited(new KeyedCodec<>("FeetLevel", Codec.BOOLEAN, false),
                        (o, v) -> o.feetLevel = v, o -> o.feetLevel, (o, p) -> o.feetLevel = p.feetLevel)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the mark, and the line to it, are held at the height of the player's feet, so "
                        + "they see how the ground there sits against it. False when unwritten.").add()
                .appendInherited(new KeyedCodec<>("Plumb", Codec.BOOLEAN, false),
                        (o, v) -> o.plumb = v, o -> o.plumb, (o, p) -> o.plumb = p.plumb)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True, with FeetLevel: an upright line joins the mark at the feet's height to the "
                        + "ground under it, showing how far above or below it lies. False when unwritten.").add()
                .appendInherited(new KeyedCodec<>("Square", Codec.BOOLEAN, false),
                        (o, v) -> o.square = v, o -> o.square, (o, p) -> o.square = p.square)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the line is turned square to the block grid, along whichever of the two "
                        + "ground directions is nearer, for laying out builds. False when unwritten.").add()
                .appendInherited(new KeyedCodec<>("Extend", Codec.DOUBLE, false),
                        (o, v) -> o.extend = v, o -> o.extend, (o, p) -> o.extend = p.extend)
                .metadata(EditorSchema.defaultValue(0.0))
                .documentation("Blocks the line runs on past the mark. 0 when unwritten.").add()
                .build();

        public DrawGroup() {
        }
    }

    // ==================== reads ====================

    /** The drawing knobs as read, unwritten ones off. */
    @Nonnull
    GroundGuides.Draw drawing() {
        DrawGroup d = draw;
        if (d == null) {
            return new GroundGuides.Draw(false, DEFAULT_SPACING, false, false, false, false, 0.0);
        }
        return new GroundGuides.Draw(on(d.line), d.spacing == null ? DEFAULT_SPACING : d.spacing, on(d.onGround),
                on(d.feetLevel), on(d.plumb), on(d.square), d.extend == null ? 0.0 : Math.max(0.0, d.extend));
    }

    boolean follows() {
        return follow == null || follow;
    }

    private static boolean on(@Nullable Boolean value) {
        return Boolean.TRUE.equals(value);
    }

    private static double or(@Nullable Double value, double fallback) {
        return value == null || !Double.isFinite(value) ? fallback : value;
    }

    // ==================== run ====================

    @Override
    protected void simulateFirstRun(@Nonnull InteractionType type, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        // Server only: it reads the ground and sends the marks.
    }

    @Override
    protected void firstRun(@Nonnull InteractionType type, @Nonnull InteractionContext ctx,
            @Nonnull CooldownHandler cooldownHandler) {
        InteractionOutcome.guard(ctx, TYPE_NAME, () -> {
            GuideSettingsAsset settings = GuideSettingsConfig.getInstance().settings();
            Ref<EntityStore> holder = InteractionCtx.owner(ctx);
            CommandBuffer<EntityStore> buffer = InteractionCtx.buffer(ctx);
            if (holder == null || buffer == null) {
                return false;
            }
            if (!settings.guidesEnabled() || toward == null) {
                return true;
            }
            PlayerRef player = InteractionCtx.player(ctx, holder);
            Run run = new Run(holder, player == null ? null : player.getUuid(), settings);
            double interval = Math.max(MIN_INTERVAL_MS, or(intervalMs, DEFAULT_INTERVAL_MS));
            double duration = Math.min(settings.guideMaxSeconds() * 1000.0,
                    Math.max(interval, or(durationMs, DEFAULT_DURATION_MS)));
            int drawings = (int) Math.min(MAX_DRAWINGS, Math.max(1, Math.floor(duration / interval)));
            float seconds = (float) (interval / 1000.0);
            Store<EntityStore> store = buffer.getStore();
            run.draw(store, seconds);
            for (int i = 1; i < drawings; i++) {
                WorldTasks.later(holder, Math.round(interval * i), live -> run.draw(live, seconds));
            }
            return true;
        });
    }

    /** One run of the guide: what it points to, kept between drawings, and whether it has ended. */
    private final class Run {

        @Nonnull private final Ref<EntityStore> holder;
        @Nullable private final UUID owner;
        @Nonnull private final GuideSettingsAsset settings;
        private final AtomicBoolean stopped = new AtomicBoolean();
        /** The first drawing's points, kept for a run that does not follow. */
        @Nullable private List<Vector3d> laid;
        /** A Nearest or Cache target, found once and kept while it stands. */
        @Nullable private Vector3d fixed;

        Run(@Nonnull Ref<EntityStore> holder, @Nullable UUID owner, @Nonnull GuideSettingsAsset settings) {
            this.holder = holder;
            this.owner = owner;
            this.settings = settings;
        }

        /** One drawing: the marks, worked out again or as first laid, sent to the holder alone. */
        void draw(@Nonnull Store<EntityStore> store, float seconds) {
            if (stopped.get()) {
                return;
            }
            if (!holder.isValid() || store.getComponent(holder, DeathComponent.getComponentType()) != null) {
                stopped.set(true);
                return;
            }
            List<Vector3d> points = laid;
            if (points == null) {
                points = plan(store);
                if (!follows() && points != null) {
                    laid = points;
                }
            }
            if (points == null || points.isEmpty()) {
                return;
            }
            String system = particles == null || particles.isBlank() ? DEFAULT_PARTICLES : particles.trim();
            float size = (float) Math.max(0.05, or(scale, 1.0));
            Color tint = color == null || color.isBlank() ? null : ModelParticleService.tint(color);
            List<Ref<EntityStore>> viewer = List.of(holder);
            for (Vector3d point : points) {
                ModelParticleService.spawnFor(store, system, point, viewer, size, tint, seconds);
            }
        }

        /** The points of a drawing from where the holder stands now, or null when there is nothing to point to. */
        @Nullable
        private List<Vector3d> plan(@Nonnull Store<EntityStore> store) {
            World world = store.getExternalData().getWorld();
            TransformComponent transform = store.getComponent(holder, TransformComponent.getComponentType());
            HeadRotation head = store.getComponent(holder, HeadRotation.getComponentType());
            if (world == null || transform == null || transform.getPosition() == null) {
                return null;
            }
            Vector3d feet = new Vector3d(transform.getPosition());
            Vector3d look = head == null || head.getDirection() == null ? null : new Vector3d(head.getDirection());
            SectionBlockCursor cursor = SectionBlockCursor.of(world);
            Vector3d target = target(world, cursor, feet, look);
            if (target == null) {
                return null;
            }
            return GroundGuides.plan(feet, target, drawing(), GroundGuides.surfaceOf(cursor),
                    settings.guideMaxPoints());
        }

        /** What the guide points to now, by the first group {@code Toward} writes. */
        @Nullable
        private Vector3d target(@Nonnull World world, @Nonnull SectionBlockCursor cursor, @Nonnull Vector3d feet,
                @Nullable Vector3d look) {
            Toward t = toward;
            double cap = settings.guideMaxRadius();
            if (t == null) {
                return null;
            }
            if (t.nearest != null) {
                List<MatchKey> keys = t.nearest.keys();
                if (fixed == null || !GroundGuides.stillThere(cursor, fixed, keys)) {
                    fixed = GroundGuides.nearestBlock(cursor, feet,
                            Math.min(cap, or(t.nearest.radius, DEFAULT_NEAREST_RADIUS)), keys);
                }
                return fixed;
            }
            if (t.cache != null) {
                if (owner == null) {
                    return null;
                }
                fixed = BuriedCaches.nearest(world, owner, feet,
                        Math.min(cap, or(t.cache.radius, DEFAULT_CACHE_RADIUS)));
                return fixed;
            }
            if (look == null) {
                return null;
            }
            if (t.drop != null) {
                int min = t.drop.min == null ? DEFAULT_DROP_MIN : t.drop.min;
                return GroundGuides.dropAhead(world, feet, look,
                        Math.min(cap, or(t.drop.reach, DEFAULT_DROP_REACH)), min);
            }
            if (t.look != null) {
                Vector3d eye = new Vector3d(feet).add(0.0, InteractionCtx.DEFAULT_EYE_HEIGHT, 0.0);
                return GroundGuides.lookedAt(world, eye, look, Math.min(cap, or(t.look.reach, DEFAULT_LOOK_REACH)));
            }
            return null;
        }
    }
}
