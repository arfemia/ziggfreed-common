package com.ziggfreed.common.world.gather;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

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
import com.hypixel.hytale.server.core.asset.type.item.config.Item;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.match.MatchKey;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.Internal;

/**
 * A gather shape: what more a player's break or harvest takes beyond the block in hand, for a player who meets its
 * {@code Requires} (a talent, a held tool, anything the factor vocabulary reads). One shape per file at
 * {@code Server/ZiggfreedCommon/GatherShapes/<Id>.json}, the filename its id.
 *
 * <pre>{@code
 * {
 *   "Requires": { "Factors": [ { "Factor": "ziggfreedcommon:track_pick", "Param": "Mining/My_Vein_Pick", "Min": 1 } ] },
 *   "Origin":   { "Families": ["Ore"], "Crouching": true, "Placed": false },
 *   "Shape":    { "Type": "Connected" },
 *   "Count":    { "Base": 12 }
 * }
 * }</pre>
 *
 * <p>{@code On} names the moment: a {@code Break} shape runs after a block the player broke by hand is gone, breaking
 * each further block through the engine's own break call with the player's held tool, so each one fires the engine's
 * break event with the player (a claim or protection mod refuses there; a block-break reward pays as for a hand break),
 * drops what a hand break drops (into the bag with {@code Pickup}), and costs {@code Wear} durability unless it is soft;
 * every block must be one the held tool could break by hand and one the world lets the player break ({@code
 * world/BreakPermission}). A {@code Harvest} shape runs after a farming block was harvested by hand and harvests each
 * further ripe one the engine's own way, once the engine's use event for it goes uncancelled. A {@code Use} shape runs
 * after a press of the player's (a held tool's use, such as the hoe's till) changed the block it aimed at, and makes
 * the same change on each further cell, once the engine's use event for it goes uncancelled. A {@code Place} shape runs
 * after the player placed a block and fills each further empty cell with the same block, one taken from their bag a
 * cell, through the engine's own placement as the player. A {@code Step} shape is run by a chain's
 * {@code ZigGatherShape} step (a blast, a slam) at its point, for the chain's owner, every block through the same
 * permission, break event and drop rules. {@code Instant} makes a {@code Break} shape's first block break in one hit.
 * {@code BreakAs} names tools a hit breaks as when what the player holds cannot (a weapon, an empty hand: the
 * {@code ZigBreakBlock} step every swing's block hit runs asks it). {@code Drop} swaps what a matching block drops (for another item, a bench's product or nothing)
 * and whether bonus finds roll on it; {@code Bag} sends a hand break's drops and finds straight into the player's bag.
 * {@code Holder} asks entity conditions of the player and {@code Wait} spaces two runs out. Every number is a factor
 * formula, so a talent's rank sizes it. When a shape's further blocks finish, {@link ZigGatherShapeDoneEvent} goes out.
 * A server owner retunes or switches off a shape by id in {@code mods/ziggfreedcommon/gather-shapes.json}, on the
 * owner menu's Gather Shapes screen.
 */
@Internal
public final class GatherShapeAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, GatherShapeAsset>> {

    /** Where the shapes live under a pack's {@code Server/} folder. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/GatherShapes";

    /** The widest side of a marked area when a shape's {@code Mark.Size} writes none. */
    public static final int DEFAULT_MARK_SIZE = 9;

    /** The moment a shape answers: a hand break, a hand harvest, or a chain's step (a blast, a slam) that names it. */
    public enum Moment {
        BREAK, HARVEST, STEP, USE, PLACE;

        /** The moment {@code raw} names, {@link #BREAK} when blank, null when unknown. */
        @Nullable
        static Moment parse(@Nullable String raw) {
            if (raw == null || raw.isBlank()) {
                return BREAK;
            }
            String folded = raw.trim().toUpperCase(Locale.ROOT);
            for (Moment moment : values()) {
                if (moment.name().equals(folded)) {
                    return moment;
                }
            }
            return null;
        }
    }

    /** How a shape walks out from its first block. */
    public enum Walk {
        CONNECTED, TREE, OFFSETS, AREA, MARKED;

        /** The walk {@code raw} names, null when unknown or blank. */
        @Nullable
        static Walk parse(@Nullable String raw) {
            if (raw == null || raw.isBlank()) {
                return null;
            }
            String folded = raw.trim().toUpperCase(Locale.ROOT);
            for (Walk walk : values()) {
                if (walk.name().equals(folded)) {
                    return walk;
                }
            }
            return null;
        }
    }

    /** Which first block, held how, starts the shape. Each leaf left out asks nothing. */
    public static final class Origin {

        @Nullable protected String[] families;
        @Nullable protected Boolean crouching;
        @Nullable protected Boolean placed;
        @Nullable protected FactorFormula placedWithin;
        @Nullable protected Boolean lowest;
        @Nullable protected Boolean own;
        @Nullable protected Boolean emptyHand;
        @Nullable protected String[] match;
        @Nullable protected Boolean overhead;
        @Nullable private volatile MatchKey[] matchKeys;

        public static final BuilderCodec<Origin> CODEC = BuilderCodec.builder(Origin.class, Origin::new)
                .appendInherited(new KeyedCodec<>("Families", Codec.STRING_ARRAY, false),
                        (o, v) -> o.families = v, o -> o.families, (o, p) -> o.families = p.families)
                .documentation("Block families (Server/ZiggfreedCommon/BlockFamilies) the first block must be in, any "
                        + "one of them. Left out, any block starts the shape.").add()
                .appendInherited(new KeyedCodec<>("Match", Codec.STRING_ARRAY, false),
                        (o, v) -> o.match = v, o -> o.match, (o, p) -> o.match = p.match)
                .documentation("Keys the first block must answer, any one of them, as a bonus row's Match reads "
                        + "them: a block id pattern (Rock_Sand*), a block family (BlockFamily:Ore) or an item tag "
                        + "(ItemTag:Type=Ore). Asked beside Families. Left out, it asks nothing.").add()
                .appendInherited(new KeyedCodec<>("Overhead", Codec.BOOLEAN, false),
                        (o, v) -> o.overhead = v, o -> o.overhead, (o, p) -> o.overhead = p.overhead)
                .documentation("True: only the block straight above the player's head (the cell two above the one "
                        + "their feet stand in), as when digging up out of a hole.").add()
                .appendInherited(new KeyedCodec<>("Crouching", Codec.BOOLEAN, false),
                        (o, v) -> o.crouching = v, o -> o.crouching, (o, p) -> o.crouching = p.crouching)
                .documentation("True: only while the player crouches. False: only while they do not. Left out: "
                        + "either.").add()
                .appendInherited(new KeyedCodec<>("Placed", Codec.BOOLEAN, false),
                        (o, v) -> o.placed = v, o -> o.placed, (o, p) -> o.placed = p.placed)
                .documentation("True: only a block a player placed (the placed-block ledger's record of who placed "
                        + "it, kept for every placement whatever its anti-exploit guard says). False: only a block "
                        + "nobody placed. Left out: either.").add()
                .appendInherited(new KeyedCodec<>("PlacedWithin", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.placedWithin = v, o -> o.placedWithin, (o, p) -> o.placedWithin = p.placedWithin)
                .documentation("Seconds: only a block this player placed this recently. A formula, so a talent's "
                        + "rank lengthens it; 0 or less never matches.").add()
                .appendInherited(new KeyedCodec<>("Lowest", Codec.BOOLEAN, false),
                        (o, v) -> o.lowest = v, o -> o.lowest, (o, p) -> o.lowest = p.lowest)
                .documentation("True: only when the block below is not the same block (a tree's lowest log).").add()
                .appendInherited(new KeyedCodec<>("Own", Codec.BOOLEAN, false),
                        (o, v) -> o.own = v, o -> o.own, (o, p) -> o.own = p.own)
                .documentation("True: only a block this player placed, as the placed-block ledger answers it: the "
                        + "engine's own record on a block that keeps one (a crop, a sapling, a trap, a chest), the "
                        + "ledger's own elsewhere, whatever its anti-exploit guard says.").add()
                .appendInherited(new KeyedCodec<>("EmptyHand", Codec.BOOLEAN, false),
                        (o, v) -> o.emptyHand = v, o -> o.emptyHand, (o, p) -> o.emptyHand = p.emptyHand)
                .documentation("True: only while the player's active hand holds nothing (bare fists, as a "
                        + "BreakAs shape that lets fists break like a tool asks).").add()
                .build();

        public Origin() {
        }

        public boolean emptyHand() {
            return Boolean.TRUE.equals(emptyHand);
        }

        @Nonnull
        public String[] families() {
            return families == null ? new String[0] : families;
        }

        @Nullable
        public Boolean crouching() {
            return crouching;
        }

        @Nullable
        public Boolean placed() {
            return placed;
        }

        @Nullable
        public FactorFormula placedWithin() {
            return placedWithin;
        }

        public boolean lowest() {
            return Boolean.TRUE.equals(lowest);
        }

        public boolean own() {
            return Boolean.TRUE.equals(own);
        }

        public boolean overhead() {
            return Boolean.TRUE.equals(overhead);
        }

        /** The {@code Match} keys, parsed once; empty when none is written. */
        @Nonnull
        public MatchKey[] matchKeys() {
            MatchKey[] held = matchKeys;
            if (held == null) {
                held = parseKeys(match);
                matchKeys = held;
            }
            return held;
        }
    }

    /** {@code raw} as match keys, blanks left out. Never null. */
    @Nonnull
    static MatchKey[] parseKeys(@Nullable String[] raw) {
        if (raw == null || raw.length == 0) {
            return new MatchKey[0];
        }
        List<MatchKey> keys = new ArrayList<>(raw.length);
        for (String key : raw) {
            if (key != null && !key.isBlank()) {
                keys.add(MatchKey.parse(key));
            }
        }
        return keys.toArray(new MatchKey[0]);
    }

    /** Does any of {@code keys} cover {@code blockId}? False for none. */
    static boolean anyMatch(@Nonnull MatchKey[] keys, @Nonnull String blockId) {
        String lower = blockId.toLowerCase(Locale.ROOT);
        for (MatchKey key : keys) {
            if (key.matches(blockId, lower)) {
                return true;
            }
        }
        return false;
    }

    /** One cell of an {@code Offsets} walk, in the player's frame: ahead of them, up, and to their right. */
    public static final class Offset {

        protected int forward;
        protected int up;
        protected int right;

        public static final BuilderCodec<Offset> CODEC = BuilderCodec.builder(Offset.class, Offset::new)
                .append(new KeyedCodec<>("Forward", Codec.INTEGER, false), (o, v) -> o.forward = v == null ? 0 : v,
                        o -> o.forward)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("Blocks further from the player, along the side of the first block they face.").add()
                .append(new KeyedCodec<>("Up", Codec.INTEGER, false), (o, v) -> o.up = v == null ? 0 : v, o -> o.up)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("Blocks above the first block; negative for below.").add()
                .append(new KeyedCodec<>("Right", Codec.INTEGER, false), (o, v) -> o.right = v == null ? 0 : v,
                        o -> o.right)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("Blocks to the player's right; negative for their left.").add()
                .build();

        public Offset() {
        }

        public int forward() {
            return forward;
        }

        public int up() {
            return up;
        }

        public int right() {
            return right;
        }
    }

    /** What the shape takes beyond its first block. */
    public static final class Shape {

        @Nullable protected String type;
        @Nullable protected String[] families;
        @Nullable protected Boolean placed;
        @Nullable protected Offset[] offsets;
        @Nullable protected FactorFormula radius;
        @Nullable protected Integer above;
        @Nullable protected Integer below;
        @Nullable protected Boolean aboveFeet;
        @Nullable protected Boolean own;
        @Nullable protected Canopy canopy;
        @Nullable protected Boolean round;
        @Nullable protected Spread spread;
        @Nullable protected Boolean belowFeet;
        @Nullable protected Mark mark;
        @Nullable protected Keep keep;
        @Nullable protected Regrow regrow;

        public static final BuilderCodec<Shape> CODEC = BuilderCodec.builder(Shape.class, Shape::new)
                .appendInherited(new KeyedCodec<>("Type", Codec.STRING, false),
                        (o, v) -> o.type = v, o -> o.type, (o, p) -> o.type = p.type)
                .metadata(EditorSchema.oneOfDocumented(
                        "Connected", "Every block joined to the first, corner to corner, that the shape takes",
                        "Tree", "A tree: the logs joined to the first, and with a Canopy its leaves",
                        "Offsets", "The cells Offsets names, in the player's frame",
                        "Area", "A square around the first block, Radius blocks out, between Below and Above",
                        "Marked", "The area between two corners the player marked, between Below and Above"))
                .documentation("How the shape walks out from its first block. A shape naming no walk takes "
                        + "nothing.").add()
                .appendInherited(new KeyedCodec<>("Families", Codec.STRING_ARRAY, false),
                        (o, v) -> o.families = v, o -> o.families, (o, p) -> o.families = p.families)
                .documentation("Block families the shape takes, any one of them. Left out, it takes only the "
                        + "first block's own block.").add()
                .appendInherited(new KeyedCodec<>("Placed", Codec.BOOLEAN, false),
                        (o, v) -> o.placed = v, o -> o.placed, (o, p) -> o.placed = p.placed)
                .documentation("True: takes only placed blocks. False: never a placed one. Left out: either.").add()
                .appendInherited(new KeyedCodec<>("Offsets", new ArrayCodec<>(Offset.CODEC, Offset[]::new), false),
                        (o, v) -> o.offsets = v, o -> o.offsets, (o, p) -> o.offsets = p.offsets)
                .documentation("The cells an Offsets walk names, each Forward, Up and Right of the first block, "
                        + "taken in this order.").add()
                .appendInherited(new KeyedCodec<>("Radius", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.radius = v, o -> o.radius, (o, p) -> o.radius = p.radius)
                .documentation("How many blocks out an Area walk reaches each way (1 is a 3 by 3). A formula.").add()
                .appendInherited(new KeyedCodec<>("Above", Codec.INTEGER, false),
                        (o, v) -> o.above = v, o -> o.above, (o, p) -> o.above = p.above)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("How many layers above the first block an Area or Marked walk reaches.").add()
                .appendInherited(new KeyedCodec<>("Below", Codec.INTEGER, false),
                        (o, v) -> o.below = v, o -> o.below, (o, p) -> o.below = p.below)
                .metadata(EditorSchema.defaultValue(0L))
                .documentation("How many layers below the first block an Area or Marked walk reaches.").add()
                .appendInherited(new KeyedCodec<>("AboveFeet", Codec.BOOLEAN, false),
                        (o, v) -> o.aboveFeet = v, o -> o.aboveFeet, (o, p) -> o.aboveFeet = p.aboveFeet)
                .documentation("True: an Area walk never reaches below the level of the player's feet, so it "
                        + "cuts the ground flat.").add()
                .appendInherited(new KeyedCodec<>("Own", Codec.BOOLEAN, false),
                        (o, v) -> o.own = v, o -> o.own, (o, p) -> o.own = p.own)
                .documentation("True: takes only blocks this player placed, read as Origin's Own reads it.").add()
                .appendInherited(new KeyedCodec<>("Canopy", Canopy.CODEC, false),
                        (o, v) -> o.canopy = v, o -> o.canopy, (o, p) -> o.canopy = p.canopy)
                .documentation("A Tree walk's leaves: taken too, for a player meeting its own Requires.").add()
                .appendInherited(new KeyedCodec<>("Round", Codec.BOOLEAN, false),
                        (o, v) -> o.round = v, o -> o.round, (o, p) -> o.round = p.round)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: an Area walk keeps only the cells within Radius of the first block, a ball "
                        + "(with Above and Below as tall as Radius) rather than a box.").add()
                .appendInherited(new KeyedCodec<>("Spread", Spread.CODEC, false),
                        (o, v) -> o.spread = v, o -> o.spread, (o, p) -> o.spread = p.spread)
                .documentation("A Tree walk also takes every touching tree of the same kind (joined through their "
                        + "leaves or trunks), for a player meeting its own Requires, all held by Count.").add()
                .appendInherited(new KeyedCodec<>("BelowFeet", Codec.BOOLEAN, false),
                        (o, v) -> o.belowFeet = v, o -> o.belowFeet, (o, p) -> o.belowFeet = p.belowFeet)
                .documentation("True: an Area walk never reaches the level of the player's feet or above, so a "
                        + "Place shape fills the ground up to where they stand.").add()
                .appendInherited(new KeyedCodec<>("Mark", Mark.CODEC, false),
                        (o, v) -> o.mark = v, o -> o.mark, (o, p) -> o.mark = p.mark)
                .documentation("A Marked walk's corners: how wide an area may be and what the player sees where "
                        + "they marked.").add()
                .appendInherited(new KeyedCodec<>("Keep", Keep.CODEC, false),
                        (o, v) -> o.keep = v, o -> o.keep, (o, p) -> o.keep = p.keep)
                .documentation("Blocks the walk passes over and leaves standing, by block family, for a player "
                        + "meeting its own Requires.").add()
                .appendInherited(new KeyedCodec<>("Regrow", Regrow.CODEC, false),
                        (o, v) -> o.regrow = v, o -> o.regrow, (o, p) -> o.regrow = p.regrow)
                .documentation("An Area walk that cuts a column down whose highest block was of these families "
                        + "leaves the column's new top as that same block, and moves a grass tuft or flower that "
                        + "stood on it down onto it, for a player meeting its own Requires.").add()
                .build();

        public Shape() {
        }

        @Nullable
        public Regrow regrow() {
            return regrow;
        }

        @Nullable
        public Keep keep() {
            return keep;
        }

        public boolean round() {
            return Boolean.TRUE.equals(round);
        }

        @Nullable
        public Spread spread() {
            return spread;
        }

        public boolean belowFeet() {
            return Boolean.TRUE.equals(belowFeet);
        }

        @Nonnull
        public Mark mark() {
            return mark == null ? new Mark() : mark;
        }

        /** The walk named, or null when none (or an unknown one) was. */
        @Nullable
        public Walk walk() {
            return Walk.parse(type);
        }

        @Nullable
        public String rawType() {
            return type;
        }

        @Nonnull
        public String[] families() {
            return families == null ? new String[0] : families;
        }

        @Nullable
        public Boolean placed() {
            return placed;
        }

        @Nonnull
        public Offset[] offsets() {
            return offsets == null ? new Offset[0] : offsets;
        }

        @Nullable
        public FactorFormula radius() {
            return radius;
        }

        public int above() {
            return above == null ? 0 : Math.max(0, above);
        }

        public int below() {
            return below == null ? 0 : Math.max(0, below);
        }

        public boolean aboveFeet() {
            return Boolean.TRUE.equals(aboveFeet);
        }

        public boolean own() {
            return Boolean.TRUE.equals(own);
        }

        @Nullable
        public Canopy canopy() {
            return canopy;
        }
    }

    /** Cover a cut column keeps: the families of the block that topped it, and who it keeps it for. */
    public static final class Regrow {

        @Nullable protected String[] families;
        @Nullable protected GateSpec requires;
        @Nullable private volatile GateSpec[] live;

        public static final BuilderCodec<Regrow> CODEC = BuilderCodec.builder(Regrow.class, Regrow::new)
                .appendInherited(new KeyedCodec<>("Families", Codec.STRING_ARRAY, false),
                        (o, v) -> o.families = v, o -> o.families, (o, p) -> o.families = p.families)
                .documentation("The block families a column's highest block is of for the cut to leave the "
                        + "column's new top as that block (grass).").add()
                .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                        (o, v) -> o.requires = v, o -> o.requires, (o, p) -> o.requires = p.requires)
                .documentation("What a player must meet for the cut to keep the cover. Left out, it always "
                        + "does.").add()
                .build();

        public Regrow() {
        }

        @Nonnull
        public String[] families() {
            return families == null ? new String[0] : families;
        }

        /** The part of the {@code Requires} asked of the player; null when nothing is. */
        @Nullable
        public GateSpec liveRequires() {
            GateSpec[] held = live;
            if (held == null) {
                held = new GateSpec[] {StoreGates.live(requires)};
                live = held;
            }
            return held[0];
        }
    }

    /** Blocks a walk leaves standing: the families they are in, and who it leaves them for. */
    public static final class Keep {

        @Nullable protected String[] families;
        @Nullable protected GateSpec requires;
        @Nullable private volatile GateSpec[] live;

        public static final BuilderCodec<Keep> CODEC = BuilderCodec.builder(Keep.class, Keep::new)
                .appendInherited(new KeyedCodec<>("Families", Codec.STRING_ARRAY, false),
                        (o, v) -> o.families = v, o -> o.families, (o, p) -> o.families = p.families)
                .documentation("The block families the walk passes over: a block in any of them is never taken, "
                        + "even when the walk's own families hold it.").add()
                .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                        (o, v) -> o.requires = v, o -> o.requires, (o, p) -> o.requires = p.requires)
                .documentation("What a player must meet for the walk to leave those blocks standing. Left out, it "
                        + "always does.").add()
                .build();

        public Keep() {
        }

        @Nonnull
        public String[] families() {
            return families == null ? new String[0] : families;
        }

        /** The part of the keep's {@code Requires} asked of the player; null when nothing is. */
        @Nullable
        public GateSpec liveRequires() {
            GateSpec[] held = live;
            if (held == null) {
                held = new GateSpec[] {StoreGates.live(requires)};
                live = held;
            }
            return held[0];
        }
    }

    /** A tree's leaves: the families they are in, and who takes them. */
    public static final class Canopy {

        @Nullable protected String[] families;
        @Nullable protected GateSpec requires;
        @Nullable private volatile GateSpec[] live;

        public static final BuilderCodec<Canopy> CODEC = BuilderCodec.builder(Canopy.class, Canopy::new)
                .appendInherited(new KeyedCodec<>("Families", Codec.STRING_ARRAY, false),
                        (o, v) -> o.families = v, o -> o.families, (o, p) -> o.families = p.families)
                .documentation("The block families a tree's leaves are in.").add()
                .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                        (o, v) -> o.requires = v, o -> o.requires, (o, p) -> o.requires = p.requires)
                .documentation("What a player must meet for the leaves to come down too. Left out, they always "
                        + "do.").add()
                .build();

        public Canopy() {
        }

        @Nonnull
        public String[] families() {
            return families == null ? new String[0] : families;
        }

        /** The part of the canopy's {@code Requires} asked of the player; null when nothing is. */
        @Nullable
        public GateSpec liveRequires() {
            GateSpec[] held = live;
            if (held == null) {
                held = new GateSpec[] {StoreGates.live(requires)};
                live = held;
            }
            return held[0];
        }
    }

    /** A Tree walk reaching every touching tree of the same kind: what joins them, and who it reaches for. */
    public static final class Spread {

        @Nullable protected String[] families;
        @Nullable protected GateSpec requires;
        @Nullable private volatile GateSpec[] live;

        public static final BuilderCodec<Spread> CODEC = BuilderCodec.builder(Spread.class, Spread::new)
                .appendInherited(new KeyedCodec<>("Families", Codec.STRING_ARRAY, false),
                        (o, v) -> o.families = v, o -> o.families, (o, p) -> o.families = p.families)
                .documentation("The block families that join two trees when their blocks touch (their leaves). "
                        + "Left out, the Canopy's families; with neither, trees join only where their logs "
                        + "touch.").add()
                .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                        (o, v) -> o.requires = v, o -> o.requires, (o, p) -> o.requires = p.requires)
                .documentation("What a player must meet for the walk to spread to the touching trees. Left out, "
                        + "it always does.").add()
                .build();

        public Spread() {
        }

        @Nonnull
        public String[] families() {
            return families == null ? new String[0] : families;
        }

        /** The part of the spread's {@code Requires} asked of the player; null when nothing is. */
        @Nullable
        public GateSpec liveRequires() {
            GateSpec[] held = live;
            if (held == null) {
                held = new GateSpec[] {StoreGates.live(requires)};
                live = held;
            }
            return held[0];
        }
    }

    /**
     * A Marked walk's corners. The player marks the first corner and then the opposite one with a use press (the Use
     * key) on a block the shape's {@code Origin} would start on, while meeting its {@code Requires} and {@code
     * Holder}; a third press starts again. Held per player and shape, in memory, until they mark again, change world
     * or leave.
     */
    public static final class Mark {

        @Nullable protected FactorFormula size;
        @Nullable protected String particle;

        public static final BuilderCodec<Mark> CODEC = BuilderCodec.builder(Mark.class, Mark::new)
                .appendInherited(new KeyedCodec<>("Size", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.size = v, o -> o.size, (o, p) -> o.size = p.size)
                .documentation("The widest side, in blocks, of an area the player may mark (9 is up to 9 by 9), a "
                        + "formula; 9 when left out, never past 49.").add()
                .appendInherited(new KeyedCodec<>("Particle", Codec.STRING, false),
                        (o, v) -> o.particle = v, o -> o.particle, (o, p) -> o.particle = p.particle)
                .metadata(EditorSchema.assetRef("ParticleSystem"))
                .documentation("A particle system shown to the player alone over each corner they mark. Left out, "
                        + "a line in their chat is all they see.").add()
                .build();

        public Mark() {
        }

        @Nullable
        public FactorFormula size() {
            return size;
        }

        @Nullable
        public String particle() {
            return particle == null || particle.isBlank() ? null : particle.trim();
        }
    }

    /** One authored swap: what a block a {@code Match} key covers drops instead. */
    public static final class DropRow {

        @Nullable protected String match;
        @Nullable protected String item;
        @Nullable protected FactorFormula quantity;
        @Nullable private volatile MatchKey key;

        public static final BuilderCodec<DropRow> CODEC = BuilderCodec.builder(DropRow.class, DropRow::new)
                .appendInherited(new KeyedCodec<>("Match", Codec.STRING, false),
                        (o, v) -> o.match = v, o -> o.match, (o, p) -> o.match = p.match)
                .documentation("The broken blocks this row covers: a block id pattern (Ore_Copper*), a block "
                        + "family (BlockFamily:Ore) or an item tag (ItemTag:Type=Ore).").add()
                .appendInherited(new KeyedCodec<>("Item", Codec.STRING, false),
                        (o, v) -> o.item = v, o -> o.item, (o, p) -> o.item = p.item)
                .metadata(EditorSchema.assetRef(Item.class))
                .documentation("The item a covered block drops in place of its own. Left out, it drops "
                        + "nothing.").add()
                .appendInherited(new KeyedCodec<>("Quantity", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.quantity = v, o -> o.quantity, (o, p) -> o.quantity = p.quantity)
                .documentation("How many of Item drop, a formula. Left out, as many as the block's own drop "
                        + "rolls.").add()
                .build();

        public DropRow() {
        }

        @Nonnull
        public MatchKey key() {
            MatchKey held = key;
            if (held == null) {
                held = MatchKey.parse(match);
                key = held;
            }
            return held;
        }

        @Nullable
        public String rawMatch() {
            return match;
        }

        @Nullable
        public String item() {
            return item == null || item.isBlank() ? null : item.trim();
        }

        @Nullable
        public FactorFormula quantity() {
            return quantity;
        }
    }

    /**
     * What a block the shape's {@code Origin} covers drops in place of its own, by hand or as a shape's further block.
     * Asked in this order: {@code Nothing}, then the most specific {@code Map} row covering the block, then {@code
     * Bench}, then {@code Item}; a block none of them covers drops as it always does.
     */
    public static final class Drop {

        @Nullable protected Boolean nothing;
        @Nullable protected DropRow[] map;
        @Nullable protected String bench;
        @Nullable protected Boolean keepOthers;
        @Nullable protected String item;
        @Nullable protected FactorFormula quantity;
        @Nullable protected Boolean rows;

        public static final BuilderCodec<Drop> CODEC = BuilderCodec.builder(Drop.class, Drop::new)
                .appendInherited(new KeyedCodec<>("Nothing", Codec.BOOLEAN, false),
                        (o, v) -> o.nothing = v, o -> o.nothing, (o, p) -> o.nothing = p.nothing)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the block drops nothing at all.").add()
                .appendInherited(new KeyedCodec<>("Map", new ArrayCodec<>(DropRow.CODEC, DropRow[]::new), false),
                        (o, v) -> o.map = v, o -> o.map, (o, p) -> o.map = p.map)
                .documentation("Per-block swaps, the most specific Match covering the broken block winning (an "
                        + "exact id over a pattern over a family or tag). Asked before Bench, so a row overrides "
                        + "what the bench would make.").add()
                .appendInherited(new KeyedCodec<>("Bench", Codec.STRING, false),
                        (o, v) -> o.bench = v, o -> o.bench, (o, p) -> o.bench = p.bench)
                .documentation("A bench id (Furnace): each stack the block drops that one of that bench's recipes "
                        + "makes something of, from that item alone, drops as what the recipe makes, read from the "
                        + "game's own recipes, so a mod's ore with a furnace recipe is covered unasked.").add()
                .appendInherited(new KeyedCodec<>("KeepOthers", Codec.BOOLEAN, false),
                        (o, v) -> o.keepOthers = v, o -> o.keepOthers, (o, p) -> o.keepOthers = p.keepOthers)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("With Bench: false drops nothing of a stack no recipe of the bench takes (an ore's "
                        + "cobble); true (the default) drops it as it was.").add()
                .appendInherited(new KeyedCodec<>("Item", Codec.STRING, false),
                        (o, v) -> o.item = v, o -> o.item, (o, p) -> o.item = p.item)
                .metadata(EditorSchema.assetRef(Item.class))
                .documentation("The item every covered block drops in place of its own, when no Map row and no "
                        + "Bench recipe answers.").add()
                .appendInherited(new KeyedCodec<>("Quantity", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.quantity = v, o -> o.quantity, (o, p) -> o.quantity = p.quantity)
                .documentation("How many of Item drop, a formula. Left out, as many as the block's own drop "
                        + "rolls.").add()
                .appendInherited(new KeyedCodec<>("Rows", Codec.BOOLEAN, false),
                        (o, v) -> o.rows = v, o -> o.rows, (o, p) -> o.rows = p.rows)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("False: no mod's bonus finds roll on a block this swap changes (it asks "
                        + "ShapedBreaks.rowsAllowed). True (the default): they roll as they would.").add()
                .build();

        public Drop() {
        }

        public boolean nothing() {
            return Boolean.TRUE.equals(nothing);
        }

        @Nonnull
        public DropRow[] map() {
            return map == null ? new DropRow[0] : map;
        }

        @Nullable
        public String bench() {
            return bench == null || bench.isBlank() ? null : bench.trim();
        }

        public boolean keepOthers() {
            return keepOthers == null || keepOthers;
        }

        @Nullable
        public String item() {
            return item == null || item.isBlank() ? null : item.trim();
        }

        @Nullable
        public FactorFormula quantity() {
            return quantity;
        }

        public boolean rows() {
            return rows == null || rows;
        }
    }

    /**
     * A hand break's drops and finds sent straight into the player's bag, through the engine's own pickup (with its
     * notice), what does not fit dropping at their feet: the same hand-over a shape's {@code Pickup} gives its further
     * blocks.
     */
    public static final class Bag {

        @Nullable protected FactorFormula reach;
        @Nullable protected Boolean above;
        @Nullable protected Boolean drops;
        @Nullable protected Boolean finds;

        public static final BuilderCodec<Bag> CODEC = BuilderCodec.builder(Bag.class, Bag::new)
                .appendInherited(new KeyedCodec<>("Reach", FactorFormula.codec(EditorDataSets.FACTORS), false),
                        (o, v) -> o.reach = v, o -> o.reach, (o, p) -> o.reach = p.reach)
                .documentation("How far, in blocks, the broken block may be from the player's feet for its drops "
                        + "to reach their bag, a formula (a talent's rank reaches farther). Left out, any block "
                        + "they break; 0 or less, none.").add()
                .appendInherited(new KeyedCodec<>("Above", Codec.BOOLEAN, false),
                        (o, v) -> o.above = v, o -> o.above, (o, p) -> o.above = p.above)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: only a block above the player's head (higher than the two cells they "
                        + "stand in).").add()
                .appendInherited(new KeyedCodec<>("Drops", Codec.BOOLEAN, false),
                        (o, v) -> o.drops = v, o -> o.drops, (o, p) -> o.drops = p.drops)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("True (the default): what the block itself drops goes to the bag.").add()
                .appendInherited(new KeyedCodec<>("Finds", Codec.BOOLEAN, false),
                        (o, v) -> o.finds = v, o -> o.finds, (o, p) -> o.finds = p.finds)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the bonus finds a mod's bonus rows pay on that break go to the bag too "
                        + "(they ask ShapeDrops.findsToBag).").add()
                .build();

        public Bag() {
        }

        @Nullable
        public FactorFormula reach() {
            return reach;
        }

        public boolean above() {
            return Boolean.TRUE.equals(above);
        }

        public boolean drops() {
            return drops == null || drops;
        }

        public boolean finds() {
            return Boolean.TRUE.equals(finds);
        }
    }

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable private String on;
    @Nullable private GateSpec requires;
    @Nullable private Origin origin;
    @Nullable private Boolean instant;
    @Nullable private Shape shape;
    @Nullable private FactorFormula count;
    @Nullable private FactorFormula wear;
    @Nullable private Boolean pickup;
    @Nullable private GateSpec rows;
    @Nullable private String[] breakAs;
    @Nullable private Boolean drops;
    @Nullable private Boolean enabled;
    @Nullable private Condition[] holder;
    @Nullable private FactorFormula wait;
    @Nullable private Drop drop;
    @Nullable private Bag bag;
    @Nullable private volatile GateSpec[] live;
    @Nullable private volatile GateSpec[] liveRows;

    public static final AssetBuilderCodec<String, GatherShapeAsset> CODEC = AssetBuilderCodec.builder(
                    GatherShapeAsset.class,
                    GatherShapeAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .appendInherited(new KeyedCodec<>("On", Codec.STRING, false),
                    (a, v) -> a.on = v, a -> a.on, (a, p) -> a.on = p.on)
            .metadata(EditorSchema.oneOfDocumented(
                    "Break", "After a block the player broke by hand is gone",
                    "Harvest", "After a farming block the player harvested by hand",
                    "Use", "After a press of the player's changed the block it aimed at (the hoe's till)",
                    "Place", "After the player placed a block",
                    "Step", "When a chain's ZigGatherShape step names it (a blast, a slam), at the step's point"))
            .documentation("The moment the shape answers: Break (the default), Harvest, Use, Place, or Step (run "
                    + "only by a ZigGatherShape step naming it, for the chain's owner, its first block the one at the "
                    + "step's point, taken too).").add()
            .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                    (a, v) -> a.requires = v, a -> a.requires, (a, p) -> a.requires = p.requires)
            .documentation(StoreGates.DOCUMENTATION).add()
            .appendInherited(new KeyedCodec<>("Holder", new ArrayCodec<>(Condition.CODEC, Condition[]::new), false),
                    (a, v) -> a.holder = v, a -> a.holder, (a, p) -> a.holder = p.holder)
            .documentation("Entity conditions the player must meet as the moment comes, every one of them, as a "
                    + "proc's Holder reads them (in water: InFluid; crouching: ZigCrouching). Left out, none.").add()
            .appendInherited(new KeyedCodec<>("Wait", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.wait = v, a -> a.wait, (a, p) -> a.wait = p.wait)
            .documentation("Seconds a player waits between two runs of this shape, a formula (a talent's rank can "
                    + "shorten it); none when left out or 0 or less. A run's hit, break and drops are one run.").add()
            .appendInherited(new KeyedCodec<>("Drop", Drop.CODEC, false),
                    (a, v) -> a.drop = v, a -> a.drop, (a, p) -> a.drop = p.drop)
            .documentation("What a block the Origin covers drops in place of its own (another item, what a "
                    + "bench makes of it, or nothing), on a hand break and on any shape's further block, and "
                    + "whether bonus finds still roll on it. Break shapes only.").add()
            .appendInherited(new KeyedCodec<>("Bag", Bag.CODEC, false),
                    (a, v) -> a.bag = v, a -> a.bag, (a, p) -> a.bag = p.bag)
            .documentation("A hand break's drops (and with Finds its bonus finds) go straight into the player's "
                    + "bag, from within Reach. Break shapes only; a shape's further blocks take Pickup.").add()
            .appendInherited(new KeyedCodec<>("Origin", Origin.CODEC, false),
                    (a, v) -> a.origin = v, a -> a.origin, (a, p) -> a.origin = p.origin)
            .documentation("Which first block, broken or harvested how, starts the shape.").add()
            .appendInherited(new KeyedCodec<>("Instant", Codec.BOOLEAN, false),
                    (a, v) -> a.instant = v, a -> a.instant, (a, p) -> a.instant = p.instant)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True: a Break shape's first block breaks in one hit, for a tool that can break it at "
                    + "all.").add()
            .appendInherited(new KeyedCodec<>("Shape", Shape.CODEC, false),
                    (a, v) -> a.shape = v, a -> a.shape, (a, p) -> a.shape = p.shape)
            .documentation("What the shape takes beyond its first block. Left out, it takes nothing more (an "
                    + "Instant shape needs none).").add()
            .appendInherited(new KeyedCodec<>("Count", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.count = v, a -> a.count, (a, p) -> a.count = p.count)
            .documentation("The most blocks the shape takes beyond the first, a formula (a talent's rank adds to "
                    + "it), never more than 128.").add()
            .appendInherited(new KeyedCodec<>("Wear", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.wear = v, a -> a.wear, (a, p) -> a.wear = p.wear)
            .documentation("Durability each further block a Break shape takes costs the held tool, a formula; "
                    + "1 when left out. A soft block (a leaf, a plant, a web) costs nothing, as a hand hit on it "
                    + "does. The shape stops before the tool would break.").add()
            .appendInherited(new KeyedCodec<>("Pickup", Codec.BOOLEAN, false),
                    (a, v) -> a.pickup = v, a -> a.pickup, (a, p) -> a.pickup = p.pickup)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("True: a Break shape's further blocks go straight into the player's bag as a pickup, "
                    + "what does not fit dropping at their feet, rather than dropping where they stood.").add()
            .appendInherited(new KeyedCodec<>("Rows", GateSpec.CODEC, false),
                    (a, v) -> a.rows = v, a -> a.rows, (a, p) -> a.rows = p.rows)
            .documentation("Who has the further blocks of a Break shape roll a mod's bonus drops as a hand break "
                    + "would. Left out, they never do: a mod's bonus rows ask ShapedBreaks.rowsAllowed.").add()
            .appendInherited(new KeyedCodec<>("BreakAs", new ArrayCodec<>(Codec.STRING, String[]::new), false),
                    (a, v) -> a.breakAs = v, a -> a.breakAs, (a, p) -> a.breakAs = p.breakAs)
            .documentation("Tools (item ids) the shape breaks as. On a Break shape: when what the player holds "
                    + "cannot break its first block (a weapon, an empty hand), their hit strikes it as the first "
                    + "named tool able to would, through the engine's own break with the player, so a claim mod "
                    + "still refuses; with Instant, in one hit. On a Step shape: each block breaks as the first named "
                    + "tool able to, else as what the player holds. Left out, only what the player holds.").add()
            .appendInherited(new KeyedCodec<>("Drops", Codec.BOOLEAN, false),
                    (a, v) -> a.drops = v, a -> a.drops, (a, p) -> a.drops = p.drops)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("False: the blocks a Break or Step shape takes beyond a hand break drop nothing. True "
                    + "or left out: each drops what a hand break would.").add()
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Set false to switch the shape off.").add()
            .build();

    public GatherShapeAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    /** The moment named, or null when an unknown one was. */
    @Nullable
    public Moment moment() {
        return Moment.parse(on);
    }

    @Nullable
    public String rawOn() {
        return on;
    }

    @Nullable
    public GateSpec requires() {
        return requires;
    }

    @Nonnull
    public Origin origin() {
        return origin == null ? new Origin() : origin;
    }

    public boolean instant() {
        return Boolean.TRUE.equals(instant);
    }

    @Nullable
    public Shape shape() {
        return shape;
    }

    @Nullable
    public FactorFormula count() {
        return count;
    }

    @Nullable
    public FactorFormula wear() {
        return wear;
    }

    public boolean pickup() {
        return Boolean.TRUE.equals(pickup);
    }

    /** The tools (item ids) the shape breaks as, in order; empty when it names none. */
    @Nonnull
    public String[] breakAs() {
        return breakAs == null ? new String[0] : breakAs;
    }

    /** Whether the blocks the shape takes beyond a hand break drop what a hand break would (true when unwritten). */
    public boolean drops() {
        return drops == null || drops;
    }

    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    /** The entity conditions asked of the player, never null. */
    @Nonnull
    public Condition[] holderConditions() {
        return holder == null ? new Condition[0] : holder;
    }

    @Nullable
    public FactorFormula waitSeconds() {
        return wait;
    }

    @Nullable
    public Drop drop() {
        return drop;
    }

    @Nullable
    public Bag bag() {
        return bag;
    }

    /** The part of {@link #requires()} asked of the player, lifted once; null when nothing is. */
    @Nullable
    public GateSpec liveRequires() {
        GateSpec[] held = live;
        if (held == null) {
            held = new GateSpec[] {StoreGates.live(requires)};
            live = held;
        }
        return held[0];
    }

    /** Whether the shape names a {@code Rows} block at all (left out, its further blocks never roll). */
    public boolean writesRows() {
        return rows != null;
    }

    /** The part of the {@code Rows} block asked of the player; null when nothing is (or none is written). */
    @Nullable
    public GateSpec liveRows() {
        GateSpec[] held = liveRows;
        if (held == null) {
            held = new GateSpec[] {StoreGates.live(rows)};
            liveRows = held;
        }
        return held[0];
    }
}
