package com.ziggfreed.common.proc;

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
import com.hypixel.hytale.server.core.asset.type.soundevent.config.SoundEvent;
import com.hypixel.hytale.server.core.modules.entity.condition.Condition;
import com.ziggfreed.common.asset.EditorDataSets;
import com.ziggfreed.common.asset.EditorSchema;
import com.ziggfreed.common.factor.FactorFormula;
import com.ziggfreed.common.progress.gate.GateSpec;
import com.ziggfreed.common.progress.gate.StoreGates;
import com.ziggfreed.common.util.Internal;

/**
 * A sense: what one player (and, with {@code Party}, their allies near) is shown, and no one else, for a while: blocks
 * of a family, creatures, loose items, the one a moment is about, their own respawn point, the spot they stand on, the
 * ways into other worlds. Each find is marked with particles drawn to the viewers alone (on the wall it lies behind,
 * with {@code ThroughWalls}), a sound played to them alone as the sense first finds something, and with {@code Compass}
 * a mark on their compass and map. One per file at {@code Server/ZiggfreedCommon/Senses/<Id>.json}; a server owner
 * retunes or switches one off by id in {@code mods/ziggfreedcommon/senses.json} (the Senses screen).
 *
 * <pre>{@code
 * {
 *   "Show": { "Creatures": { "Foes": true, "CarriesFrom": [ "Poisoned" ] } },
 *   "Radius": { "Base": 8, "Factors": [ { "Factor": "ziggfreedcommon:track_pick", "Param": "Daggers/My_Venom_Sense", "Weight": 4 } ] },
 *   "Mark": { "Particles": "My_Glint" }
 * }
 * }</pre>
 *
 * <p>A sense runs two ways, both reading the same file: a proc's {@code Sense} action casts it for {@code Seconds}
 * (a hit that shows the foe to the party, a crouch that marks the spot), and a held effect's {@code Sense} keeps it up
 * while the held effect is on (an always-on sight, a sense that holds at night). Its numbers are formulas read with the
 * holder as subject, so a talent's rank widens it. It changes nothing in the world and strikes no one. Its words (a
 * compass mark's title) are lang keys.
 */
@Internal
public final class SenseAsset implements JsonAssetWithMap<String, DefaultAssetMap<String, SenseAsset>> {

    /** Where the senses live under a pack's {@code Server/} folder. */
    public static final String TYPE_ROOT = "ZiggfreedCommon/Senses";

    /** The radius in blocks unless written. */
    public static final double DEFAULT_RADIUS = 12.0;

    /** The farthest a sense reads creatures, items, ways and points, whatever its radius says. */
    public static final double RADIUS_CAP = 128.0;

    /** The farthest a sense reads blocks, whatever its radius says: a scan of every cell in reach. */
    public static final double BLOCK_RADIUS_CAP = 32.0;

    /** How long a cast sense runs, in seconds, unless written. */
    public static final double DEFAULT_SECONDS = 5.0;

    /** How often the marks are drawn again, in seconds, unless written. */
    public static final double DEFAULT_INTERVAL = 0.5;

    /** The shortest a redraw comes, whatever {@code Interval} says. */
    public static final double MIN_INTERVAL = 0.25;

    /** How often a block or item scan reads the world again, in seconds, unless written. */
    public static final double DEFAULT_RESCAN = 3.0;

    /** The most finds one draw marks unless written. */
    public static final int DEFAULT_MAX_MARKS = 16;

    /** The most finds one draw ever marks, whatever {@code MaxMarks} says. */
    public static final int MAX_MARKS_CAP = 64;

    /** The most casts of one sense a holder keeps running at once, whatever {@code Keep} says. */
    public static final int KEEP_CAP = 16;

    /** The most trail marks drawn toward a far point, whatever {@code Trail} says. */
    public static final int TRAIL_CAP = 12;

    private String id;
    private AssetExtraInfo.Data data;

    @Nullable protected Boolean isAbstract;
    @Nullable protected Boolean enabled;
    @Nullable protected Show show;
    @Nullable protected FactorFormula radius;
    @Nullable protected FactorFormula seconds;
    @Nullable protected Double interval;
    @Nullable protected Double rescan;
    @Nullable protected Integer maxMarks;
    @Nullable protected Integer keep;
    @Nullable protected Boolean throughWalls;
    @Nullable protected Integer trail;
    @Nullable protected Mark mark;
    @Nullable protected Compass compass;
    @Nullable protected Party party;

    /** What a sense shows: each group adds its finds; a sense naming none shows nothing. */
    public static final class Show {
        @Nullable protected String[] families;
        @Nullable protected Creatures creatures;
        @Nullable protected Items items;
        @Nullable protected Boolean target;
        @Nullable protected Boolean respawn;
        @Nullable protected Boolean here;
        @Nullable protected Boolean gateways;
        @Nullable protected Boolean spot;
        @Nullable protected Where where;
        @Nullable protected Zones zones;
        @Nullable protected Boolean caches;
        @Nullable protected SenseFar far;
        @Nullable protected SenseDraw draw;

        public static final BuilderCodec<Show> CODEC = BuilderCodec.builder(Show.class, Show::new)
                .appendInherited(new KeyedCodec<>("Families", new ArrayCodec<>(Codec.STRING, String[]::new), false),
                        (o, v) -> o.families = v, o -> o.families, (o, p) -> o.families = p.families)
                .documentation("Blocks of these block families (Server/ZiggfreedCommon/BlockFamilies: Ore, a pack's "
                        + "own) within reach, read again every Rescan seconds, never past 32 blocks. None when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Creatures", Creatures.CODEC, false),
                        (o, v) -> o.creatures = v, o -> o.creatures, (o, p) -> o.creatures = p.creatures)
                .documentation("Creatures within reach that meet the group's rules. None when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Items", Items.CODEC, false),
                        (o, v) -> o.items = v, o -> o.items, (o, p) -> o.items = p.items)
                .documentation("Loose items lying within reach that the group names. None when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Target", Codec.BOOLEAN, false),
                        (o, v) -> o.target = v, o -> o.target, (o, p) -> o.target = p.target)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the one the casting moment is about (the foe a hit struck), for as long as it "
                        + "lives and stays within reach. Only a proc's cast has one. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Respawn", Codec.BOOLEAN, false),
                        (o, v) -> o.respawn = v, o -> o.respawn, (o, p) -> o.respawn = p.respawn)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the viewer's own nearest respawn point in this world (their bed), however far; "
                        + "past the reach it shows as the Trail toward it. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Here", Codec.BOOLEAN, false),
                        (o, v) -> o.here = v, o -> o.here, (o, p) -> o.here = p.here)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the spot the holder stood on as the sense began (a carved trail mark), shown "
                        + "for the sense's whole time wherever they go after. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Gateways", Codec.BOOLEAN, false),
                        (o, v) -> o.gateways = v, o -> o.gateways, (o, p) -> o.gateways = p.gateways)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: every way into another world standing within reach (Server/ZiggfreedCommon/"
                        + "Gateways: the game's portals and a pack's own). False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Spot", Codec.BOOLEAN, false),
                        (o, v) -> o.spot = v, o -> o.spot, (o, p) -> o.spot = p.spot)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the block or point the casting moment is about (the crop that ripened, the "
                        + "trap that filled), shown while the sense runs when it lies within Radius, with the "
                        + "Mark and its sound. Only a proc's cast of a moment that names a place has one. False "
                        + "when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Where", Where.CODEC, false),
                        (o, v) -> o.where = v, o -> o.where, (o, p) -> o.where = p.where)
                .documentation("Narrows the blocks of Families to those in a state: placed by the viewer, or at a "
                        + "growth stage. None when unauthored: every block of the families.").add()
                .appendInherited(new KeyedCodec<>("Zones", Zones.CODEC, false),
                        (o, v) -> o.zones = v, o -> o.zones, (o, p) -> o.zones = p.zones)
                .documentation("The viewer's own live ground zones (Server/ZiggfreedCommon/GroundZones) within "
                        + "Radius, the ones its Ids name or every one with none, each shown at its centre. None when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("Caches", Codec.BOOLEAN, false),
                        (o, v) -> o.caches = v, o -> o.caches, (o, p) -> o.caches = p.caches)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the viewer's own buried caches still to dig up (CommonLib's buried cache) "
                        + "within Radius, each shown where it lies. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Far", SenseFar.CODEC, false),
                        (o, v) -> o.far = v, o -> o.far, (o, p) -> o.far = p.far)
                .documentation("Blocks of a block family read far off, up to 128 blocks, by a scan spread over many "
                        + "passes. None when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Draw", SenseDraw.CODEC, false),
                        (o, v) -> o.draw = v, o -> o.draw, (o, p) -> o.draw = p.draw)
                .documentation("Lines and a blueprint outline drawn in the world to the viewers alone. None when "
                        + "unauthored.").add()
                .build();

        public Show() {
        }

        public boolean spot() {
            return Boolean.TRUE.equals(spot);
        }

        @Nullable
        public Where where() {
            return where;
        }

        @Nullable
        public Zones zones() {
            return zones;
        }

        public boolean caches() {
            return Boolean.TRUE.equals(caches);
        }

        @Nonnull
        public String[] families() {
            return families == null ? new String[0] : families;
        }

        @Nullable
        public Creatures creatures() {
            return creatures;
        }

        @Nullable
        public Items items() {
            return items;
        }

        public boolean target() {
            return Boolean.TRUE.equals(target);
        }

        public boolean respawn() {
            return Boolean.TRUE.equals(respawn);
        }

        public boolean here() {
            return Boolean.TRUE.equals(here);
        }

        public boolean gateways() {
            return Boolean.TRUE.equals(gateways);
        }

        @Nullable
        public SenseFar far() {
            return far == null || far.isEmpty() ? null : far;
        }

        @Nullable
        public SenseDraw draw() {
            return draw == null || draw.isEmpty() ? null : draw;
        }

        /** Does it show nothing at all? */
        public boolean isEmpty() {
            return families().length == 0 && creatures == null && items == null && !target() && !respawn() && !here()
                    && !gateways() && !spot() && zones == null && !caches() && far() == null && draw() == null;
        }
    }

    /** Which of the viewer's own ground zones a sense shows: the ones {@code Ids} name, every one with none. */
    public static final class Zones {
        @Nullable protected String[] ids;
        @Nullable protected Boolean edge;
        @Nullable protected Boolean around;
        @Nullable protected Boolean lasts;

        public static final BuilderCodec<Zones> CODEC = BuilderCodec.builder(Zones.class, Zones::new)
                .appendInherited(new KeyedCodec<>("Around", Codec.BOOLEAN, false),
                        (o, v) -> o.around = v, o -> o.around, (o, p) -> o.around = p.around)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: the zones are no marks themselves but the places the sense reads: round each "
                        + "live zone, out to that zone's own reach, shown to the holder and, with Party, the players "
                        + "near that zone. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Lasts", Codec.BOOLEAN, false),
                        (o, v) -> o.lasts = v, o -> o.lasts, (o, p) -> o.lasts = p.lasts)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: a proc's cast stands for as long as one of these zones does, not for Seconds: "
                        + "Seconds is the wait for the zone to appear and the grace after the last one is gone. "
                        + "False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Edge", Codec.BOOLEAN, false),
                        (o, v) -> o.edge = v, o -> o.edge, (o, p) -> o.edge = p.edge)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: each zone is shown as a ring of marks along its edge (every two blocks, as many "
                        + "as MaxMarks allows) instead of one mark at its centre. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Ids", new ArrayCodec<>(Codec.STRING, String[]::new), false),
                        (o, v) -> o.ids = v, o -> o.ids, (o, p) -> o.ids = p.ids)
                .documentation("The ground zone ids that count (any case). Every zone of the viewer's when "
                        + "unauthored.").add()
                .build();

        public Zones() {
        }

        @Nonnull
        public String[] ids() {
            return ids == null ? new String[0] : ids;
        }

        public boolean edge() {
            return Boolean.TRUE.equals(edge);
        }

        public boolean around() {
            return Boolean.TRUE.equals(around);
        }

        public boolean lasts() {
            return Boolean.TRUE.equals(lasts);
        }
    }

    /**
     * The state a block of {@code Families} must be in to be shown: {@code Own} (the holder placed it, by the
     * placed-block ledger, so a block nobody recorded never counts) and {@code Stage}, where the farming block is in
     * its growth: {@code Growing} (still has stages to go: a sapling, a crop not yet ripe) or {@code Ready} (its growth
     * is over: ripe to pick, a trap full, a tree grown). A block that is no farming block reads {@code Ready}.
     */
    public static final class Where {
        /** The stage names a sense reads. */
        public static final String GROWING = "Growing";
        public static final String READY = "Ready";

        @Nullable protected Boolean own;
        @Nullable protected String stage;

        public static final BuilderCodec<Where> CODEC = BuilderCodec.builder(Where.class, Where::new)
                .appendInherited(new KeyedCodec<>("Own", Codec.BOOLEAN, false),
                        (o, v) -> o.own = v, o -> o.own, (o, p) -> o.own = p.own)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: only blocks the viewing holder placed (the placed-block ledger's answer; a "
                        + "block no one recorded never counts). False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Stage", Codec.STRING, false),
                        (o, v) -> o.stage = v, o -> o.stage, (o, p) -> o.stage = p.stage)
                .metadata(EditorSchema.oneOfDocumented(
                        GROWING, "A farming block still growing: a sapling, a crop not yet ripe",
                        READY, "A farming block whose growth is over (ripe, full, grown), or any block that is no "
                                + "farming block"))
                .documentation("The growth stage a block must be at. Any when unauthored.").add()
                .build();

        public Where() {
        }

        public boolean own() {
            return Boolean.TRUE.equals(own);
        }

        /** The stage named, {@link #GROWING} or {@link #READY}; null for any (or an unknown word). */
        @Nullable
        public String stage() {
            if (stage == null) {
                return null;
            }
            String s = stage.trim();
            return GROWING.equalsIgnoreCase(s) ? GROWING : READY.equalsIgnoreCase(s) ? READY : null;
        }

        /** Does it narrow anything? */
        public boolean narrows() {
            return own() || stage() != null;
        }
    }

    /**
     * Which creatures a sense shows: within reach, hostile ones only unless {@code Foes} says otherwise, each meeting
     * every one of {@code Conditions} (asked of the creature), carrying an effect of each of {@code CarriesFrom}'s
     * families that the holder put on it, locked on the holder when {@code OnHolder}, and passing {@code Requires}
     * asked with the holder as subject about that creature (a per-foe counter's stacks, read through
     * {@code ziggfreedcommon:counter_stacks}).
     */
    public static final class Creatures {
        @Nullable protected Boolean foes;
        @Nullable protected Boolean onHolder;
        @Nullable protected Condition[] conditions;
        @Nullable protected String[] carriesFrom;
        @Nullable protected GateSpec requires;
        @Nullable protected Boolean ofItem;

        public static final BuilderCodec<Creatures> CODEC = BuilderCodec.builder(Creatures.class, Creatures::new)
                .appendInherited(new KeyedCodec<>("OfItem", Codec.BOOLEAN, false),
                        (o, v) -> o.ofItem = v, o -> o.ofItem, (o, p) -> o.ofItem = p.ofItem)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: only creatures of the kind the casting moment's item stands up through its own "
                        + "spawn step (a harvested fish item's fish); nothing when the moment has no such item or the "
                        + "sense is held. False when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Foes", Codec.BOOLEAN, false),
                        (o, v) -> o.foes = v, o -> o.foes, (o, p) -> o.foes = p.foes)
                .metadata(EditorSchema.defaultValue(true))
                .documentation("True: only creatures hostile to the holder or locked on them. False: any living "
                        + "creature (a fish, a grazing animal). True when unauthored.").add()
                .appendInherited(new KeyedCodec<>("OnHolder", Codec.BOOLEAN, false),
                        (o, v) -> o.onHolder = v, o -> o.onHolder, (o, p) -> o.onHolder = p.onHolder)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: only a creature locked on the holder (one that has turned on them). False "
                        + "when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Conditions", new ArrayCodec<>(Condition.CODEC, Condition[]::new),
                                false),
                        (o, v) -> o.conditions = v, o -> o.conditions, (o, p) -> o.conditions = p.conditions)
                .documentation("Entity conditions each creature must meet, asked of the creature (ZigStatPercent "
                        + "for one hurt, HasEffect, the engine's Charging for one winding up). None when "
                        + "unauthored.").add()
                .appendInherited(new KeyedCodec<>("CarriesFrom", new ArrayCodec<>(Codec.STRING, String[]::new),
                                false),
                        (o, v) -> o.carriesFrom = v, o -> o.carriesFrom, (o, p) -> o.carriesFrom = p.carriesFrom)
                .documentation("Effect families (an EffectFamilies file: Poisoned, Burning) the creature must carry "
                        + "an effect of that the holder put on it, one of each family listed. None when unauthored.")
                .add()
                .appendInherited(new KeyedCodec<>("Requires", GateSpec.CODEC, false),
                        (o, v) -> o.requires = v, o -> o.requires, (o, p) -> o.requires = p.requires)
                .documentation("A gate asked with the holder as subject about each creature (its target), such as "
                        + "a per-foe counter's stacks on it. Not asked when unauthored.").add()
                .build();

        @Nullable private volatile GateSpec[] live;

        public Creatures() {
        }

        public boolean foes() {
            return foes == null || foes;
        }

        public boolean onHolder() {
            return Boolean.TRUE.equals(onHolder);
        }

        public boolean ofItem() {
            return Boolean.TRUE.equals(ofItem);
        }

        @Nonnull
        public Condition[] conditions() {
            return conditions == null ? new Condition[0] : conditions;
        }

        @Nonnull
        public String[] carriesFrom() {
            return carriesFrom == null ? new String[0] : carriesFrom;
        }

        @Nullable
        public GateSpec requires() {
            return requires;
        }

        /** The part of {@link #requires()} asked of the player, lifted once; null when nothing is. */
        @Nullable
        GateSpec liveRequires() {
            GateSpec[] held = live;
            if (held == null) {
                held = new GateSpec[] {StoreGates.live(requires)};
                live = held;
            }
            return held[0];
        }
    }

    /** Which loose items a sense shows: those lying within reach whose item id one of {@code Match} names. */
    public static final class Items {
        @Nullable protected String[] match;
        @Nullable protected String[] carrying;

        public static final BuilderCodec<Items> CODEC = BuilderCodec.builder(Items.class, Items::new)
                .appendInherited(new KeyedCodec<>("Match", new ArrayCodec<>(Codec.STRING, String[]::new), false),
                        (o, v) -> o.match = v, o -> o.match, (o, p) -> o.match = p.match)
                .documentation("What counts, any one of them: an item id or a name pattern (Weapon_*), or a set key "
                        + "(ItemTag:Type=Ore, BlockFamily:Ore). Nothing when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Carrying", new ArrayCodec<>(Codec.STRING, String[]::new), false),
                        (o, v) -> o.carrying = v, o -> o.carrying, (o, p) -> o.carrying = p.carrying)
                .documentation("Stack metadata keys (the document an enhancing or enchanting mod writes onto a stack "
                        + "it changed): with Match, an item must also carry one of these; with no Match, any item "
                        + "carrying one counts. Not asked when unauthored.").add()
                .build();

        public Items() {
        }

        @Nonnull
        public String[] match() {
            return match == null ? new String[0] : match;
        }

        @Nonnull
        public String[] carrying() {
            return carrying == null ? new String[0] : carrying;
        }
    }

    /** How a find is marked: particles drawn there to the viewers alone, and a sound as the sense first finds something. */
    public static final class Mark {
        @Nullable protected String particles;
        @Nullable protected Double scale;
        @Nullable protected String color;
        @Nullable protected String sound;

        public static final BuilderCodec<Mark> CODEC = BuilderCodec.builder(Mark.class, Mark::new)
                .appendInherited(new KeyedCodec<>("Particles", Codec.STRING, false),
                        (o, v) -> o.particles = v, o -> o.particles, (o, p) -> o.particles = p.particles)
                .documentation("The particle system drawn at each find, sent to the viewers alone; each draw lasts "
                        + "one Interval. None drawn when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Scale", Codec.DOUBLE, false),
                        (o, v) -> o.scale = v, o -> o.scale, (o, p) -> o.scale = p.scale)
                .metadata(EditorSchema.defaultValue(1.0))
                .documentation("How big the particles are drawn. 1 when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Color", Codec.STRING, false),
                        (o, v) -> o.color = v, o -> o.color, (o, p) -> o.color = p.color)
                .documentation("A #rrggbb tint over the particles. Their own colours when unauthored.").add()
                .appendInherited(new KeyedCodec<>("Sound", Codec.STRING, false),
                        (o, v) -> o.sound = v, o -> o.sound, (o, p) -> o.sound = p.sound)
                .metadata(EditorSchema.assetRef(SoundEvent.class))
                .documentation("A sound event played to the viewers alone, at the nearest find, whenever the sense "
                        + "finds something after finding nothing (a chime). Silent when unauthored.").add()
                .build();

        public Mark() {
        }

        @Nullable
        public String particles() {
            return particles == null || particles.isBlank() ? null : particles.trim();
        }

        public float scale() {
            return scale == null || !Double.isFinite(scale) || scale <= 0.0 ? 1f : (float) Math.min(8.0, scale);
        }

        @Nullable
        public String color() {
            return color;
        }

        @Nullable
        public String sound() {
            return sound == null || sound.isBlank() ? null : sound.trim();
        }
    }

    /**
     * A sense's compass group: each find also stands on the viewers' compass and map, as a mark of their own (CommonLib's
     * personal map marks), while the sense shows it.
     */
    public static final class Compass {
        @Nullable protected String title;
        @Nullable protected String icon;

        public static final BuilderCodec<Compass> CODEC = BuilderCodec.builder(Compass.class, Compass::new)
                .appendInherited(new KeyedCodec<>("Title", Codec.STRING, false),
                        (o, v) -> o.title = v, o -> o.title, (o, p) -> o.title = p.title)
                .documentation("A lang key naming the mark when the viewer points at it. Unnamed when unauthored.")
                .add()
                .appendInherited(new KeyedCodec<>("Icon", Codec.STRING, false),
                        (o, v) -> o.icon = v, o -> o.icon, (o, p) -> o.icon = p.icon)
                .documentation("The client's map-marker picture (Coordinate.png). Coordinate.png when unauthored.")
                .add()
                .build();

        public Compass() {
        }

        @Nullable
        public String title() {
            return title == null || title.isBlank() ? null : title.trim();
        }

        @Nullable
        public String icon() {
            return icon == null || icon.isBlank() ? null : icon.trim();
        }
    }

    /** Who else is shown: the holder's allies (their party, else other players while PvP is off) within reach. */
    public static final class Party {

        /** The radius in blocks unless written. */
        public static final double DEFAULT_RADIUS = 32.0;

        @Nullable protected Double radius;
        @Nullable protected Boolean everyone;

        public static final BuilderCodec<Party> CODEC = BuilderCodec.builder(Party.class, Party::new)
                .appendInherited(new KeyedCodec<>("Everyone", Codec.BOOLEAN, false),
                        (o, v) -> o.everyone = v, o -> o.everyone, (o, p) -> o.everyone = p.everyone)
                .metadata(EditorSchema.defaultValue(false))
                .documentation("True: every player within Radius is shown it, allies or not (a camp's watch for "
                        + "everyone standing near it). False when unauthored: only the holder's allies.").add()
                .appendInherited(new KeyedCodec<>("Radius", Codec.DOUBLE, false),
                        (o, v) -> o.radius = v, o -> o.radius, (o, p) -> o.radius = p.radius)
                .metadata(EditorSchema.defaultValue(DEFAULT_RADIUS))
                .documentation("How far from the holder an ally may stand and still be shown, never past 128. 32 "
                        + "when unauthored.").add()
                .build();

        public Party() {
        }

        public boolean everyone() {
            return Boolean.TRUE.equals(everyone);
        }

        public double radius() {
            return radius == null || !Double.isFinite(radius) ? DEFAULT_RADIUS
                    : Math.max(0.0, Math.min(RADIUS_CAP, radius));
        }
    }

    public static final AssetBuilderCodec<String, SenseAsset> CODEC = AssetBuilderCodec.builder(
                    SenseAsset.class,
                    SenseAsset::new,
                    Codec.STRING,
                    (a, id) -> a.id = id,
                    a -> a.id,
                    (a, extra) -> a.data = extra,
                    a -> a.data)
            .append(new KeyedCodec<>("Abstract", Codec.BOOLEAN, false), (a, v) -> a.isAbstract = v, a -> a.isAbstract)
            .metadata(EditorSchema.defaultValue(false))
            .documentation("A skeleton other files take their fields from through Parent. Never inherited. False "
                    + "when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Enabled", Codec.BOOLEAN, false),
                    (a, v) -> a.enabled = v, a -> a.enabled, (a, p) -> a.enabled = p.enabled)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("Set false to switch it off: nobody is shown anything by it. True when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Show", Show.CODEC, false),
                    (a, v) -> a.show = v, a -> a.show, (a, p) -> a.show = p.show)
            .documentation("What it shows. Nothing when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Radius", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.radius = v, a -> a.radius, (a, p) -> a.radius = p.radius)
            .documentation("How far from the holder it reads, in blocks, a formula read with the holder as subject (a "
                    + "talent's rank widens it), never past 128 (32 for blocks). 12 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Seconds", FactorFormula.codec(EditorDataSets.FACTORS), false),
                    (a, v) -> a.seconds = v, a -> a.seconds, (a, p) -> a.seconds = p.seconds)
            .documentation("How long a proc's cast of it runs, a formula. A held effect keeps it up while it is on, "
                    + "whatever this says. 5 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Interval", Codec.DOUBLE, false),
                    (a, v) -> a.interval = v, a -> a.interval, (a, p) -> a.interval = p.interval)
            .metadata(EditorSchema.defaultValue(DEFAULT_INTERVAL))
            .documentation("How often the marks are drawn again where the finds now are, in seconds, never under "
                    + "0.25. 0.5 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Rescan", Codec.DOUBLE, false),
                    (a, v) -> a.rescan = v, a -> a.rescan, (a, p) -> a.rescan = p.rescan)
            .metadata(EditorSchema.defaultValue(DEFAULT_RESCAN))
            .documentation("How often its blocks and loose items are read from the world again, in seconds (a "
                    + "scan reads every cell in reach), never under its Interval. 3 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("MaxMarks", Codec.INTEGER, false),
                    (a, v) -> a.maxMarks = v, a -> a.maxMarks, (a, p) -> a.maxMarks = p.maxMarks)
            .metadata(EditorSchema.defaultValue((long) DEFAULT_MAX_MARKS))
            .documentation("The most finds one draw marks, nearest first, never past 64. 16 when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Keep", Codec.INTEGER, false),
                    (a, v) -> a.keep = v, a -> a.keep, (a, p) -> a.keep = p.keep)
            .metadata(EditorSchema.defaultValue(1L))
            .documentation("How many casts of it one holder keeps running at once, never past 16: a new cast past "
                    + "it ends the oldest (three trail marks: 3). 1 when unauthored, a new cast starting it over.")
            .add()
            .appendInherited(new KeyedCodec<>("ThroughWalls", Codec.BOOLEAN, false),
                    (a, v) -> a.throughWalls = v, a -> a.throughWalls, (a, p) -> a.throughWalls = p.throughWalls)
            .metadata(EditorSchema.defaultValue(true))
            .documentation("True: a find hidden from a viewer is marked where their sight of it first meets a block, "
                    + "on the wall it lies behind. False: marked on the find itself, seen only in plain view. True "
                    + "when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Trail", Codec.INTEGER, false),
                    (a, v) -> a.trail = v, a -> a.trail, (a, p) -> a.trail = p.trail)
            .metadata(EditorSchema.defaultValue(0L))
            .documentation("For a point past the reach (a far bed): this many marks two blocks apart, drawn from the "
                    + "viewer toward it, never past 12. 0 when unauthored: a far point shows nothing.").add()
            .appendInherited(new KeyedCodec<>("Mark", Mark.CODEC, false),
                    (a, v) -> a.mark = v, a -> a.mark, (a, p) -> a.mark = p.mark)
            .documentation("How each find is marked: particles and a sound, to the viewers alone. Nothing drawn when "
                    + "unauthored (a compass sense needs none).").add()
            .appendInherited(new KeyedCodec<>("Compass", Compass.CODEC, false),
                    (a, v) -> a.compass = v, a -> a.compass, (a, p) -> a.compass = p.compass)
            .documentation("Each find also stands on the viewers' compass and map while it shows. Not on the compass "
                    + "when unauthored.").add()
            .appendInherited(new KeyedCodec<>("Party", Party.CODEC, false),
                    (a, v) -> a.party = v, a -> a.party, (a, p) -> a.party = p.party)
            .documentation("Show the holder's allies near too (their party, else other players while PvP is off). "
                    + "The holder alone when unauthored.").add()
            .build();

    public SenseAsset() {
    }

    @Override
    public String getId() {
        return id;
    }

    public boolean isAbstract() {
        return Boolean.TRUE.equals(isAbstract);
    }

    public boolean isEnabled() {
        return enabled == null || enabled;
    }

    @Nonnull
    public Show show() {
        return show == null ? new Show() : show;
    }

    @Nullable
    public FactorFormula radius() {
        return radius;
    }

    @Nullable
    public FactorFormula seconds() {
        return seconds;
    }

    /**
     * Does a cast of it show for its {@code Seconds}? Not one that stands as long as a ground zone does
     * ({@code Show.Zones.Lasts}), whose {@code Seconds} is only its wait for the zone.
     */
    public boolean runsItsSeconds() {
        return show == null || show.zones() == null || !show.zones().lasts();
    }

    /** The redraw period in seconds, never under {@value #MIN_INTERVAL}. */
    public double interval() {
        return interval == null || !Double.isFinite(interval) ? DEFAULT_INTERVAL : Math.max(MIN_INTERVAL, interval);
    }

    /** The rescan period in seconds, never under the interval. */
    public double rescan() {
        double value = rescan == null || !Double.isFinite(rescan) ? DEFAULT_RESCAN : rescan;
        return Math.max(interval(), value);
    }

    public int maxMarks() {
        return Math.max(0, Math.min(MAX_MARKS_CAP, maxMarks == null ? DEFAULT_MAX_MARKS : maxMarks));
    }

    public int keep() {
        return Math.max(1, Math.min(KEEP_CAP, keep == null ? 1 : keep));
    }

    public boolean throughWalls() {
        return throughWalls == null || throughWalls;
    }

    public int trail() {
        return Math.max(0, Math.min(TRAIL_CAP, trail == null ? 0 : trail));
    }

    @Nullable
    public Mark mark() {
        return mark;
    }

    @Nullable
    public Compass compass() {
        return compass;
    }

    @Nullable
    public Party party() {
        return party;
    }
}
