package com.ziggfreed.common.world.building;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.AssetExtraInfo;
import com.hypixel.hytale.assetstore.codec.AssetBuilderCodec;
import com.hypixel.hytale.assetstore.map.DefaultAssetMap;
import com.hypixel.hytale.assetstore.map.JsonAssetWithMap;
import com.hypixel.hytale.codec.Codec;
import com.hypixel.hytale.codec.KeyedCodec;
import com.hypixel.hytale.codec.builder.BuilderCodec;
import com.hypixel.hytale.codec.codecs.array.ArrayCodec;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.Internal;

/**
 * A building rule, at {@code Server/ZiggfreedCommon/BuildRules/<Id>.json}: what a player's placements do beyond the
 * one block, for the players its {@code Requires} lets in (a talent's {@code ziggfreedcommon:track_pick}, a permission,
 * nothing at all). Each group is one kind of help, every group optional, so a file writes only the help it gives:
 *
 * <pre>{@code
 * { "Requires": { "Factors": [ { "Factor": "ziggfreedcommon:track_pick", "Param": "Building/My_Row", "Min": 1 } ] },
 *   "Shape": { "Walk": "Line", "Size": { "Base": 3 }, "Holder": [ { "Id": "ZigCrouching" } ] } }
 * }</pre>
 *
 * <ul>
 * <li>{@code Shape}: a placement that matches lays more of the same block from the player's bag along a walk (a row,
 * a stair, an arch, a column, a floor, a hanging line). Every shape a player holds is its own: the first by
 * {@code Priority} (then id) whose {@code Holder} and {@code Blocks} match the placement runs.</li>
 * <li>{@code Crumble}: a block of {@code Blocks} the player places crumbles after {@code Seconds}, dropping nothing.</li>
 * <li>{@code Mirror}: the player may set mirror lines with a builder's square ({@code ZigSquare}); a block placed within
 * {@code Reach} of one is placed again across it from the bag. With {@code Point}, the mirror is one point instead,
 * and a block placed within {@code Reach} of it is placed again at the seven other places round it (eight-way
 * symmetry).</li>
 * <li>{@code Air}: the player may place a block against thin air within {@code Reach}, one every {@code EverySeconds}.</li>
 * <li>{@code Blueprint}: the player may save a build of their own placed blocks with a builder's square and raise it
 * again from the bag, a course at a time.</li>
 * <li>{@code Measure}: the square's two marks show their distance (and with {@code Count}, the blocks between).</li>
 * <li>{@code Turn}: a block of {@code Blocks} the player places faces them, and a crouched one turns further.</li>
 * <li>{@code Guard}: a block the player placed that someone not on their side breaks is put back from their bag.</li>
 * <li>{@code Mark}: a block the player places shows their mark (a particle effect) as it lands.</li>
 * </ul>
 *
 * <p>Every group but {@code Shape} is read leaf by leaf: of the rules a player holds that write a leaf (and whose
 * {@code Blocks}, where the group has them, take the block), the one with the highest {@code Priority} (then the
 * lowest id) decides it. So a talent that only widens a reach writes that one leaf at a higher priority over the rule
 * that opened the help. Every block a rule puts down goes through the engine's own place path as the player
 * ({@link BagPlacements}): the native place event fires (a claim mod's refusal holds), the world's building rule is
 * asked, the item comes out of the bag and thrift and placement credit apply as to any placement. Retune or switch a
 * file off by id in {@code mods/ziggfreedcommon/build-rules.json}, or on the Building Rules screen of {@code /zigadmin}.
 */
@Internal
public final class BuildRuleAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, BuildRuleAsset>> {

    /** The store's content path. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/BuildRules";

    /** The walks a shape lays, a closed set. */
    public enum Walk {
        /** A straight line along the player's facing, level. */
        LINE("Line", "A straight line the way the player faces, level with the block placed"),
        /** A stair course: one forward and one up a step (down when the player looks down). */
        STAIR("Stair", "A stair course away from the player: a block forward and one up each step (down while they "
                + "look down)"),
        /** An arch across the player's facing: two legs and a top. */
        ARCH("Arch", "An arch across the player's facing, Width wide and Size tall, its legs on the ground"),
        /** A column straight up. */
        COLUMN("Column", "A column straight up from the block placed"),
        /** A square floor round the block placed. */
        FLOOR("Floor", "A square floor, Width a side, round the block placed and level with it"),
        /** A line hanging straight down. */
        HANG("Hang", "A line hanging straight down from the block placed");

        @Nonnull private final String id;
        @Nonnull private final String meaning;

        Walk(@Nonnull String id, @Nonnull String meaning) {
            this.id = id;
            this.meaning = meaning;
        }

        @Nonnull
        public String id() {
            return id;
        }

        /** The walk {@code raw} names (any case), or null. */
        @Nullable
        public static Walk parse(@Nullable String raw) {
            if (raw == null) {
                return null;
            }
            for (Walk walk : values()) {
                if (walk.id.equalsIgnoreCase(raw.trim())) {
                    return walk;
                }
            }
            return null;
        }

        @Nonnull
        static String[] documented() {
            Walk[] all = values();
            String[] out = new String[all.length * 2];
            for (int i = 0; i < all.length; i++) {
                out[i * 2] = all[i].id;
                out[i * 2 + 1] = all[i].meaning;
            }
            return out;
        }
    }

    /** A shaped placement. */
    public static final class Shape {
        @Nullable protected String walk;
        @Nullable protected FactorFormula size;
        @Nullable protected FactorFormula width;
        @Nullable protected Condition[] holder;
        @Nullable protected String[] blocks;

        public static final BuilderCodec<Shape> CODEC = BuilderCodec.builder(Shape.class, Shape::new)
                .appendInherited(new KeyedCodec<>("Walk", Codec.STRING, false),
                        (o, v) -> o.walk = v, o -> o.walk, (o, p) -> o.walk = p.walk)
                .metadata(EditorSchema.oneOfDocumented(Walk.documented()))
                .documentation("The walk the shape lays from the block placed.").add()
                .appendInherited(new KeyedCodec<>("Size", FactorFormula.CODEC, false),
                        (o, v) -> o.size = v, o -> o.size, (o, p) -> o.size = p.size)
                .documentation("How many blocks the walk is long, the block placed counted (an arch's height). "
                        + "Its factors read the player (a talent's rank).").add()
                .appendInherited(new KeyedCodec<>("Width", FactorFormula.CODEC, false),
                        (o, v) -> o.width = v, o -> o.width, (o, p) -> o.width = p.width)
                .documentation("How wide a Floor or an Arch is, in blocks. Unwritten, 3.").add()
                .appendInherited(new KeyedCodec<>("Holder", new ArrayCodec<>(Condition.CODEC, Condition[]::new),
                        false), (o, v) -> o.holder = v, o -> o.holder, (o, p) -> o.holder = p.holder)
                .documentation("Entity conditions the player must meet as they place (ZigCrouching, ZigCarrying a "
                        + "tool). Unwritten, any placement.").add()
                .appendInherited(new KeyedCodec<>("Blocks", Codec.STRING_ARRAY, false),
                        (o, v) -> o.blocks = v, o -> o.blocks, (o, p) -> o.blocks = p.blocks)
                .documentation("Which placed blocks start it, as match keys (an item id, a name pattern, "
                        + "BlockFamily:<Id>, ItemTag:<Tag>). Unwritten, any block.").add()
                .build();

        @Nullable
        public Walk walk() {
            return Walk.parse(walk);
        }

        @Nullable
        public FactorFormula size() {
            return size;
        }

        @Nullable
        public FactorFormula width() {
            return width;
        }

        @Nonnull
        public Condition[] holder() {
            return holder == null ? new Condition[0] : holder;
        }

        @Nullable
        public String[] blocks() {
            return blocks;
        }
    }

    /** A placement that crumbles after a time. */
    public static final class Crumble {
        @Nullable protected String[] blocks;
        @Nullable protected FactorFormula seconds;

        public static final BuilderCodec<Crumble> CODEC = BuilderCodec.builder(Crumble.class, Crumble::new)
                .appendInherited(new KeyedCodec<>("Blocks", Codec.STRING_ARRAY, false),
                        (o, v) -> o.blocks = v, o -> o.blocks, (o, p) -> o.blocks = p.blocks)
                .documentation("Which placed blocks crumble, as match keys. Unwritten, the group takes no block.")
                .add()
                .appendInherited(new KeyedCodec<>("Seconds", FactorFormula.CODEC, false),
                        (o, v) -> o.seconds = v, o -> o.seconds, (o, p) -> o.seconds = p.seconds)
                .documentation("How long the block stands before it crumbles, dropping nothing. At or under 0, it "
                        + "never crumbles.").add()
                .build();

        @Nullable
        public String[] blocks() {
            return blocks;
        }

        @Nullable
        public FactorFormula seconds() {
            return seconds;
        }
    }

    /** Mirrored placement across the lines a builder's square sets. */
    public static final class Mirror {
        @Nullable protected FactorFormula reach;
        @Nullable protected FactorFormula lines;
        @Nullable protected FactorFormula thriftScale;
        @Nullable protected FactorFormula point;

        public static final BuilderCodec<Mirror> CODEC = BuilderCodec.builder(Mirror.class, Mirror::new)
                .appendInherited(new KeyedCodec<>("Reach", FactorFormula.CODEC, false),
                        (o, v) -> o.reach = v, o -> o.reach, (o, p) -> o.reach = p.reach)
                .documentation("How far from a mirror line, in blocks, a placement is mirrored.").add()
                .appendInherited(new KeyedCodec<>("Lines", FactorFormula.CODEC, false),
                        (o, v) -> o.lines = v, o -> o.lines, (o, p) -> o.lines = p.lines)
                .documentation("How many lines the player may set at once: 1 mirrors two ways, 2 (the second line "
                        + "square to the first) four ways. Unwritten, 1.").add()
                .appendInherited(new KeyedCodec<>("ThriftScale", FactorFormula.CODEC, false),
                        (o, v) -> o.thriftScale = v, o -> o.thriftScale, (o, p) -> o.thriftScale = p.thriftScale)
                .documentation("Times the player's thrift on a mirrored block: 2 doubles it, 0 always uses the block "
                        + "up. Unwritten, 1.").add()
                .appendInherited(new KeyedCodec<>("Point", FactorFormula.CODEC, false),
                        (o, v) -> o.point = v, o -> o.point, (o, p) -> o.point = p.point)
                .documentation("At 1 or more, the mirror the player sets is one point, not a line: a block placed "
                        + "within Reach of it (level, either way) is placed again at each of the seven other places "
                        + "round that point, turned and flipped, eight-way symmetry. Lines is not used then. At 0 or "
                        + "unwritten, mirror lines.").add()
                .build();

        @Nullable
        public FactorFormula point() {
            return point;
        }

        @Nullable
        public FactorFormula reach() {
            return reach;
        }

        @Nullable
        public FactorFormula lines() {
            return lines;
        }

        @Nullable
        public FactorFormula thriftScale() {
            return thriftScale;
        }
    }

    /** Placing against thin air. */
    public static final class Air {
        @Nullable protected FactorFormula reach;
        @Nullable protected FactorFormula everySeconds;
        @Nullable protected String[] anchors;
        @Nullable protected FactorFormula anchorReach;

        public static final BuilderCodec<Air> CODEC = BuilderCodec.builder(Air.class, Air::new)
                .appendInherited(new KeyedCodec<>("Reach", FactorFormula.CODEC, false),
                        (o, v) -> o.reach = v, o -> o.reach, (o, p) -> o.reach = p.reach)
                .documentation("How far from the player, in blocks, a block may go against thin air.").add()
                .appendInherited(new KeyedCodec<>("EverySeconds", FactorFormula.CODEC, false),
                        (o, v) -> o.everySeconds = v, o -> o.everySeconds, (o, p) -> o.everySeconds = p.everySeconds)
                .documentation("The wait between two air placements, in seconds.").add()
                .appendInherited(new KeyedCodec<>("Anchors", Codec.STRING_ARRAY, false),
                        (o, v) -> o.anchors = v, o -> o.anchors, (o, p) -> o.anchors = p.anchors)
                .documentation("Blocks, as match keys, that let an air placement reach AnchorReach instead while "
                        + "one is within that reach of the spot (leaves and logs for a tree house).").add()
                .appendInherited(new KeyedCodec<>("AnchorReach", FactorFormula.CODEC, false),
                        (o, v) -> o.anchorReach = v, o -> o.anchorReach, (o, p) -> o.anchorReach = p.anchorReach)
                .documentation("The reach, in blocks, while an Anchors block is that near the spot.").add()
                .build();

        @Nullable
        public FactorFormula reach() {
            return reach;
        }

        @Nullable
        public FactorFormula everySeconds() {
            return everySeconds;
        }

        @Nullable
        public String[] anchors() {
            return anchors;
        }

        @Nullable
        public FactorFormula anchorReach() {
            return anchorReach;
        }
    }

    /** Saving a build and raising it again. */
    public static final class Blueprint {
        @Nullable protected FactorFormula maxSide;
        @Nullable protected FactorFormula courseSeconds;

        public static final BuilderCodec<Blueprint> CODEC = BuilderCodec.builder(Blueprint.class, Blueprint::new)
                .appendInherited(new KeyedCodec<>("MaxSide", FactorFormula.CODEC, false),
                        (o, v) -> o.maxSide = v, o -> o.maxSide, (o, p) -> o.maxSide = p.maxSide)
                .documentation("The longest side, in blocks, of a build the player may save.").add()
                .appendInherited(new KeyedCodec<>("CourseSeconds", FactorFormula.CODEC, false),
                        (o, v) -> o.courseSeconds = v, o -> o.courseSeconds,
                        (o, p) -> o.courseSeconds = p.courseSeconds)
                .documentation("The wait between two courses (layers) of a raised build, in seconds.").add()
                .build();

        @Nullable
        public FactorFormula maxSide() {
            return maxSide;
        }

        @Nullable
        public FactorFormula courseSeconds() {
            return courseSeconds;
        }
    }

    /** The square's distance read-out. */
    public static final class Measure {
        @Nullable protected Boolean count;

        public static final BuilderCodec<Measure> CODEC = BuilderCodec.builder(Measure.class, Measure::new)
                .appendInherited(new KeyedCodec<>("Count", Codec.BOOLEAN, false),
                        (o, v) -> o.count = v, o -> o.count, (o, p) -> o.count = p.count)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("Whether the read-out adds how many blocks the box between the marks holds.").add()
                .build();

        @Nullable
        public Boolean count() {
            return count;
        }
    }

    /** Turning a placed block. */
    public static final class Turn {
        @Nullable protected String[] blocks;
        @Nullable protected Boolean faceThePlacer;
        @Nullable protected FactorFormula crouchDegrees;

        public static final BuilderCodec<Turn> CODEC = BuilderCodec.builder(Turn.class, Turn::new)
                .appendInherited(new KeyedCodec<>("Blocks", Codec.STRING_ARRAY, false),
                        (o, v) -> o.blocks = v, o -> o.blocks, (o, p) -> o.blocks = p.blocks)
                .documentation("Which placed blocks turn, as match keys (ItemTag:Type=Furniture). Unwritten, the "
                        + "group takes no block.").add()
                .appendInherited(new KeyedCodec<>("FaceThePlacer", Codec.BOOLEAN, false),
                        (o, v) -> o.faceThePlacer = v, o -> o.faceThePlacer,
                        (o, p) -> o.faceThePlacer = p.faceThePlacer)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("Whether the block's front turns to face the player who placed it.").add()
                .appendInherited(new KeyedCodec<>("CrouchDegrees", FactorFormula.CODEC, false),
                        (o, v) -> o.crouchDegrees = v, o -> o.crouchDegrees,
                        (o, p) -> o.crouchDegrees = p.crouchDegrees)
                .documentation("How far a crouched placement turns the block further, in degrees, held to the "
                        + "engine's quarter turns (90, 180, 270). 0 or unwritten, no further turn.").add()
                .build();

        @Nullable
        public String[] blocks() {
            return blocks;
        }

        @Nullable
        public Boolean faceThePlacer() {
            return faceThePlacer;
        }

        @Nullable
        public FactorFormula crouchDegrees() {
            return crouchDegrees;
        }
    }

    /** Putting back a placed block a foe broke. */
    public static final class Guard {
        @Nullable protected String[] blocks;
        @Nullable protected FactorFormula delaySeconds;
        @Nullable protected FactorFormula cooldownSeconds;

        public static final BuilderCodec<Guard> CODEC = BuilderCodec.builder(Guard.class, Guard::new)
                .appendInherited(new KeyedCodec<>("Blocks", Codec.STRING_ARRAY, false),
                        (o, v) -> o.blocks = v, o -> o.blocks, (o, p) -> o.blocks = p.blocks)
                .documentation("Which of the player's placed blocks are put back, as match keys. Unwritten, any.")
                .add()
                .appendInherited(new KeyedCodec<>("DelaySeconds", FactorFormula.CODEC, false),
                        (o, v) -> o.delaySeconds = v, o -> o.delaySeconds, (o, p) -> o.delaySeconds = p.delaySeconds)
                .documentation("How long after the break the block is put back, in seconds.").add()
                .appendInherited(new KeyedCodec<>("CooldownSeconds", FactorFormula.CODEC, false),
                        (o, v) -> o.cooldownSeconds = v, o -> o.cooldownSeconds,
                        (o, p) -> o.cooldownSeconds = p.cooldownSeconds)
                .documentation("The wait, in seconds, before another block of the player's is put back.").add()
                .build();

        @Nullable
        public String[] blocks() {
            return blocks;
        }

        @Nullable
        public FactorFormula delaySeconds() {
            return delaySeconds;
        }

        @Nullable
        public FactorFormula cooldownSeconds() {
            return cooldownSeconds;
        }
    }

    /** The player's mark on what they place. */
    public static final class Mark {
        @Nullable protected String[] blocks;
        @Nullable protected String particle;

        public static final BuilderCodec<Mark> CODEC = BuilderCodec.builder(Mark.class, Mark::new)
                .appendInherited(new KeyedCodec<>("Blocks", Codec.STRING_ARRAY, false),
                        (o, v) -> o.blocks = v, o -> o.blocks, (o, p) -> o.blocks = p.blocks)
                .documentation("Which placed blocks show the mark, as match keys. Unwritten, any.").add()
                .appendInherited(new KeyedCodec<>("Particle", Codec.STRING, false),
                        (o, v) -> o.particle = v, o -> o.particle, (o, p) -> o.particle = p.particle)
                .documentation("The particle system shown on the block as it lands, seen by everyone near.").add()
                .build();

        @Nullable
        public String[] blocks() {
            return blocks;
        }

        @Nullable
        public String particle() {
            return particle;
        }
    }

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable protected Boolean enabled;
    @Nullable protected GateSpec requires;
    @Nullable protected Integer priority;
    @Nullable protected Shape shape;
    @Nullable protected Crumble crumble;
    @Nullable protected Mirror mirror;
    @Nullable protected Air air;
    @Nullable protected Blueprint blueprint;
    @Nullable protected Measure measure;
    @Nullable protected Turn turn;
    @Nullable protected Guard guard;
    @Nullable protected Mark mark;
    @Nullable private volatile GateSpec[] live;

    public static final AssetBuilderCodec<String, BuildRuleAsset> CODEC = AssetBuilderCodec.builder(
                    BuildRuleAsset.class,
                    BuildRuleAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Whether the rule applies. Unauthored means true; false keeps the file and gives "
                    + "nobody its help.").add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation("What a player must meet for the rule to help them (a talent's track_pick, a "
                    + "permission). Unwritten, everyone.").add()
            .appendInherited(new KeyedCodec<>("Priority", Codec.INTEGER, false),
                    (a, v) -> a.priority = v, a -> a.priority, (a, p) -> a.priority = p.priority)
            .metadata(EditorSchema.defaultValue(0))
            .documentation("Of the rules a player holds that write the same leaf, the highest decides it (then the "
                    + "lowest id); shapes are tried in this order.").add()
            .appendInherited(new KeyedCodec<>("Shape", Shape.CODEC, false),
                    (a, v) -> a.shape = v, a -> a.shape, (a, p) -> a.shape = p.shape)
            .documentation("A shaped placement: more of the same block laid from the bag along a walk.").add()
            .appendInherited(new KeyedCodec<>("Crumble", Crumble.CODEC, false),
                    (a, v) -> a.crumble = v, a -> a.crumble, (a, p) -> a.crumble = p.crumble)
            .documentation("Placed blocks that crumble after a time.").add()
            .appendInherited(new KeyedCodec<>("Mirror", Mirror.CODEC, false),
                    (a, v) -> a.mirror = v, a -> a.mirror, (a, p) -> a.mirror = p.mirror)
            .documentation("Mirrored placement across the lines a builder's square sets.").add()
            .appendInherited(new KeyedCodec<>("Air", Air.CODEC, false),
                    (a, v) -> a.air = v, a -> a.air, (a, p) -> a.air = p.air)
            .documentation("Placing a block against thin air.").add()
            .appendInherited(new KeyedCodec<>("Blueprint", Blueprint.CODEC, false),
                    (a, v) -> a.blueprint = v, a -> a.blueprint, (a, p) -> a.blueprint = p.blueprint)
            .documentation("Saving a build with a builder's square and raising it again from the bag.").add()
            .appendInherited(new KeyedCodec<>("Measure", Measure.CODEC, false),
                    (a, v) -> a.measure = v, a -> a.measure, (a, p) -> a.measure = p.measure)
            .documentation("The square's distance read-out between its two marks.").add()
            .appendInherited(new KeyedCodec<>("Turn", Turn.CODEC, false),
                    (a, v) -> a.turn = v, a -> a.turn, (a, p) -> a.turn = p.turn)
            .documentation("Placed blocks that face the player, and turn further on a crouched placement.").add()
            .appendInherited(new KeyedCodec<>("Guard", Guard.CODEC, false),
                    (a, v) -> a.guard = v, a -> a.guard, (a, p) -> a.guard = p.guard)
            .documentation("A placed block someone not on the player's side breaks, put back from their bag.").add()
            .appendInherited(new KeyedCodec<>("Mark", Mark.CODEC, false),
                    (a, v) -> a.mark = v, a -> a.mark, (a, p) -> a.mark = p.mark)
            .documentation("The player's mark shown on a block as they place it.").add()
            .build();

    public BuildRuleAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    /** True unless switched off. */
    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    /** The authored gate, whole, for the mod-gate fold. */
    @Nullable
    public GateSpec requires() {
        return requires;
    }

    /** The part of the gate asked of the player; null when nothing is. */
    @Nullable
    public GateSpec liveRequires() {
        GateSpec[] held = live;
        if (held == null) {
            held = new GateSpec[] {StoreGates.live(requires)};
            live = held;
        }
        return held[0];
    }

    public int priority() {
        return priority == null ? 0 : priority;
    }

    @Nullable
    public Shape shape() {
        return shape;
    }

    @Nullable
    public Crumble crumble() {
        return crumble;
    }

    @Nullable
    public Mirror mirror() {
        return mirror;
    }

    @Nullable
    public Air air() {
        return air;
    }

    @Nullable
    public Blueprint blueprint() {
        return blueprint;
    }

    @Nullable
    public Measure measure() {
        return measure;
    }

    @Nullable
    public Turn turn() {
        return turn;
    }

    @Nullable
    public Guard guard() {
        return guard;
    }

    @Nullable
    public Mark mark() {
        return mark;
    }
}
