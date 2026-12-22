package com.ziggfreed.common.instance.hub;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import javax.annotation.Nonnull;
import javax.annotation.Nullable;

import com.hypixel.hytale.assetstore.map.AssetMapWithIndexes;
import com.hypixel.hytale.server.core.asset.type.blocktype.config.BlockType;
import com.hypixel.hytale.server.core.prefab.PrefabRotation;
import com.hypixel.hytale.server.core.prefab.selection.buffer.PrefabBufferUtil;
import com.hypixel.hytale.server.core.prefab.selection.buffer.impl.IPrefabBuffer;
import com.hypixel.hytale.server.core.universe.world.worldgen.GeneratedChunk;
import com.ziggfreed.common.instance.dungeon.gen.PaintJob;
import com.ziggfreed.common.instance.dungeon.gen.PaintPiece;
import com.ziggfreed.common.instance.dungeon.gen.PrefabPaint;
import com.ziggfreed.common.instance.dungeon.layout.Box;
import com.ziggfreed.common.instance.dungeon.layout.Cell;
import com.ziggfreed.common.instance.dungeon.layout.QuarterTurns;
import com.ziggfreed.common.instance.dungeon.layout.asset.PrefabPoolIndex;
import com.ziggfreed.common.instance.dungeon.room.RoomTurns;
import com.ziggfreed.common.instance.hub.HubLots.Lot;
import com.ziggfreed.common.util.Internal;
import com.ziggfreed.common.util.SafeLog;

/**
 * One hub copy's layout, made once as the copy opens and kept for its life: which district stands on each lot
 * ({@link HubLayout}), the floors and prefabs its generator writes ({@link ZigHubWorldGenProvider}), where each
 * district's named spots stand ({@link HubAnchors}) and its map markers ({@link HubMarkers}). Immutable once made, but
 * for its spawner-child cache, which the painters fill from any thread. A dressing ({@link HubDressings}) is a piece of
 * its own right after what it dresses, since the painter expands a piece's spawned prefabs after its overlays: only a
 * later piece can write over a tree the district spawned.
 *
 * <p>Every copy is laid out from the same seed, so a hub looks the same each time it opens with the same districts.
 */
@Internal
public final class HubPlan implements PaintJob {

    private static final String LOG = "[hub] ";

    /** The one seed every copy's spawner and child picks are made from. */
    static final long SEED = 0x7E3B1E_4B5DL;

    /** The block the hub's ground is laid in when its template names none; the shipped template writes the same one. */
    static final String DEFAULT_FLOOR = "Rock_Ledge_Brick";

    /** The block laid under the arrival when no district floors the Concourse, so nobody lands on the void. */
    static final String LANDING_BLOCK = "Rock_Stone";

    /** How far the landing reaches from the arrival's column, each way. */
    static final int LANDING_REACH = 3;

    /** The place a spot of the streets' dressing stands on, where a district's spot names its lot. */
    static final String STREETS = "Streets";

    /** The name of the spot by the arrival ({@link #byArrival}). */
    public static final String BY_ARRIVAL = "By_Arrival";

    /** How far ahead of the arrival (north, the way an arriving player looks) the spot by it stands. */
    static final int BY_ARRIVAL_AHEAD = 3;

    /**
     * How far past a streets or surroundings prefab's own blocks the vanilla prefabs its spawners place may reach (a
     * far marble mesa, a hanging calcite rock), so each is painted whole.
     */
    static final int SETTING_SPREAD = 64;

    /** How far out, each way and in height, the open ground around the hub runs: past any prefab's reach. */
    private static final int OPEN_GROUND_LIMIT = 4096;

    /** What has been warned about once already. */
    private static final Set<String> WARNED = ConcurrentHashMap.newKeySet();

    /**
     * One named spot of a district on a lot, in world blocks.
     *
     * @param district the district's id (or the dressing's), as its file spells it
     * @param lotId    the lot it stands on, or {@code Streets} for a spot of the streets' dressing
     * @param name     the spot's name, as its file spells it
     */
    public record Spot(@Nonnull String district, @Nonnull String lotId, @Nonnull String name, double x, double y,
                       double z, float yaw) {
    }

    /**
     * One district's map marker.
     *
     * @param id      the marker's id on the map, unique in the copy
     * @param icon    the marker's icon
     * @param nameKey the .lang key of its name, or null for none
     */
    public record MapSpot(@Nonnull String id, @Nonnull String icon, @Nullable String nameKey, double x, double y,
                          double z) {
    }

    /** A floor laid under a lot. */
    record Floor(@Nonnull Box box, int blockId) {
    }

    /** One district's prefabs on its lot, as the painter reads them. */
    record DistrictPiece(@Nonnull String label, @Nonnull Cell origin, @Nonnull PrefabRotation rotation,
                         @Nonnull Box box, @Nonnull IPrefabBuffer base, @Nonnull List<IPrefabBuffer> overlays,
                         int fillBlock, boolean keepContainers) implements PaintPiece {
    }

    /** A district file's prefabs, loaded: the key of the first that resolved, that prefab, and those over it. */
    private record Loaded(@Nonnull String key, @Nonnull IPrefabBuffer base, @Nonnull List<IPrefabBuffer> overlays) {
    }

    @Nonnull private final HubLayout.Result layout;
    @Nonnull private final List<HubDressings.Dressing> dressings;
    @Nonnull private final List<DistrictPiece> pieces;
    @Nonnull private final List<Floor> floors;
    @Nonnull private final Map<String, List<Spot>> spots;
    @Nonnull private final List<MapSpot> markers;
    private final int setting;
    private final boolean bare;
    @Nonnull private final Box reach;
    @Nonnull private final Map<Path, IPrefabBuffer> children = new ConcurrentHashMap<>();

    private HubPlan(@Nonnull HubLayout.Result layout, @Nonnull List<HubDressings.Dressing> dressings,
            @Nonnull List<DistrictPiece> pieces, @Nonnull List<Floor> floors, @Nonnull Map<String, List<Spot>> spots,
            @Nonnull List<MapSpot> markers, int setting, boolean bare) {
        this.layout = layout;
        this.dressings = List.copyOf(dressings);
        this.pieces = List.copyOf(pieces);
        this.floors = List.copyOf(floors);
        this.spots = Map.copyOf(spots);
        this.markers = List.copyOf(markers);
        this.setting = setting;
        this.bare = bare;
        Box all = HubLots.reach();
        for (Floor floor : floors) {
            all = all.union(floor.box());
        }
        for (DistrictPiece piece : pieces) {
            all = all.union(piece.box());
        }
        this.reach = all;
    }

    /** A plan with nothing on it but the landing, for a copy whose districts could not be read. */
    @Nonnull
    static HubPlan bare() {
        List<Floor> floors = new ArrayList<>();
        landing(floors);
        return new HubPlan(new HubLayout.Result(List.of(), List.of()), List.of(), List.of(), floors, Map.of(),
                List.of(), 0, true);
    }

    /**
     * Lay a copy out from the districts in force now: the live ones ({@code Enabled}, their season running) on the
     * lots {@link HubLayout} gives them, each prefab loaded, on the template's ground: every street and each lot whose
     * district names no floor take the block {@code floor} ({@link #groundBlock}), so no street is ever left open to
     * the void, whatever the template names and whichever lots stand empty. The prefabs {@code streets} names stand on
     * the streets and those {@code surroundings} names on the open ground around the hub ({@link #stand}). Each
     * dressing worn ({@link HubDressings}) is painted after what it dresses. Off the world thread: it reads prefab
     * files.
     */
    @Nonnull
    static HubPlan build(@Nonnull HubDistrictConfig config, @Nonnull PrefabPoolIndex pools,
            @Nullable String floor, @Nonnull List<String> streets, @Nonnull List<String> surroundings) {
        HubLayout.Result layout = HubLayout.assign(HubLots.all(), config.claims(true));
        List<HubDressings.Dressing> worn = HubDressings.worn(layout, config.dressings(true));
        List<DistrictPiece> pieces = new ArrayList<>();
        Map<String, List<Spot>> spots = new LinkedHashMap<>();
        int setting = stand("surroundings", surroundings, openGround(), pools, pieces)
                + stand("streets", streets, streetGround(), pools, pieces)
                + dressStreets(config, HubDressings.over(worn, null), pools, pieces, spots);
        List<Floor> floors = new ArrayList<>();
        int groundId = groundOf(groundBlock(floor));
        if (groundId >= 0) {
            for (Box street : streetFloor()) {
                floors.add(new Floor(street, groundId));
            }
        }
        List<MapSpot> markers = new ArrayList<>();
        boolean centreFloored = false;
        for (HubLayout.Placed placed : layout.placed()) {
            HubDistrictAsset district = config.resolve(placed.districtId());
            if (district == null) {
                continue;
            }
            Lot lot = placed.lot();
            int floorId = district.floor() == null ? groundId : blockOf(district.floor(), district.getId());
            if (floorId >= 0) {
                floors.add(new Floor(lot.floor(), floorId));
                centreFloored |= lot.id().equals(HubLots.CONCOURSE);
            }
            standOn(lot, placed.districtId(), district, pools, pieces, spots);
            HubDressings.Dressing dressing = HubDressings.over(worn, placed.districtId());
            HubDistrictAsset layer = dressing == null ? null : config.resolve(dressing.dressingId());
            if (layer != null) {
                standOn(lot, dressing.dressingId(), layer, pools, pieces, spots);
            }
            if (district.hasMarker()) {
                markers.add(markerOf(district, placed.districtId(), lot));
            }
        }
        if (!centreFloored) {
            landing(floors);
        }
        return new HubPlan(layout, worn, pieces, floors, spots, markers, setting, false);
    }

    // ==================== the reads ====================

    /** Which district stands on which lot, and the districts left off. */
    @Nonnull
    public HubLayout.Result layout() {
        return layout;
    }

    /** Is this the plan of a copy whose districts could not be read ({@link #bare()})? */
    boolean isBare() {
        return bare;
    }

    /** The dressings this copy wears, by id. */
    @Nonnull
    List<HubDressings.Dressing> dressings() {
        return dressings;
    }

    /** Every spot of {@code district} (one per lot it stands on), in lot order; empty when it stands nowhere. */
    @Nonnull
    public List<Spot> spotsOf(@Nullable String district) {
        if (district == null || district.isBlank()) {
            return List.of();
        }
        List<Spot> found = spots.get(key(district));
        return found == null ? List.of() : found;
    }

    /** Every spot named {@code anchor} of {@code district}, one per lot it stands on. */
    @Nonnull
    public List<Spot> spots(@Nullable String district, @Nullable String anchor) {
        List<Spot> out = new ArrayList<>();
        if (anchor == null || anchor.isBlank()) {
            return out;
        }
        for (Spot spot : spotsOf(district)) {
            if (spot.name().equalsIgnoreCase(anchor.trim())) {
                out.add(spot);
            }
        }
        return out;
    }

    /** Every district's map marker. */
    @Nonnull
    public List<MapSpot> markers() {
        return markers;
    }

    /** Every cell the copy paints: its lots and streets, and the surroundings around them. */
    @Nonnull
    Box reach() {
        return reach;
    }

    /**
     * The spot by the arrival, the same in every copy: {@link #BY_ARRIVAL_AHEAD} blocks ahead of where players land (the
     * Concourse lot's centre), facing them, on ground every copy lays (a district's floor there, else the landing). A
     * character whose own spot stands nowhere waits here when its placement asks ({@link HubAnchors#OR_ARRIVAL}), so
     * the hub keeps its way out whatever an owner does with the Concourse.
     */
    @Nonnull
    public static Spot byArrival() {
        Lot concourse = HubLots.find(HubLots.CONCOURSE);
        Cell centre = concourse == null ? new Cell(0, HubLots.FLOOR_Y, 0) : concourse.anchor();
        return new Spot("", HubLots.CONCOURSE, BY_ARRIVAL, centre.x() + 0.5, centre.y() + 1.0,
                centre.z() + 0.5 - BY_ARRIVAL_AHEAD, 180f);
    }

    /** What the copy's generator writes into the chunk starting at {@code (baseX, baseZ)}: floors, then prefabs. */
    void paint(@Nonnull GeneratedChunk chunk, int baseX, int baseZ, @Nonnull PrefabPoolIndex pools) {
        for (Floor floor : floors) {
            PrefabPaint.fillBox(chunk, baseX, baseZ, floor.box(), floor.blockId());
        }
        PrefabPaint.paint(chunk, baseX, baseZ, this, pools);
    }

    /** The one line a copy logs as it opens. */
    @Nonnull
    String summary() {
        int placeholders = 0;
        for (HubLayout.Placed placed : layout.placed()) {
            if (placed.placeholder()) {
                placeholders++;
            }
        }
        return String.format(Locale.ROOT, "%d of %d lots built on (%d by a placeholder), %d prefab pieces (%d of "
                        + "them the streets and surroundings), %d dressing(s) worn, %d district(s) left off the map%s",
                layout.placed().size(), HubLots.all().size(), placeholders, pieces.size(), setting, dressings.size(),
                layout.problems().size(), layout.problems().isEmpty() ? "" : " (the hub audit names each and why)");
    }

    // ==================== PaintJob ====================

    @Override
    public long seed() {
        return SEED;
    }

    @Nonnull
    @Override
    public List<DistrictPiece> pieces() {
        return pieces;
    }

    @Nonnull
    @Override
    public IPrefabBuffer child(@Nonnull Path prefab) {
        return children.computeIfAbsent(prefab, PrefabBufferUtil::getCached);
    }

    @Nonnull
    @Override
    public String describe() {
        return "the temple hub";
    }

    // ==================== building ====================

    /**
     * The prefabs {@code keys} name, each standing with its anchor on the hub's centre at the floor row, cut into one
     * piece per stretch of {@code ground} it reaches (its own blocks, grown by {@link #SETTING_SPREAD} for the vanilla
     * prefabs its spawners place), so the hub's setting never writes on a lot and a district lands there with no edit
     * for it. {@code what} is the template's key for them. Added to {@code pieces}; returns how many.
     */
    private static int stand(@Nonnull String what, @Nonnull List<String> keys, @Nonnull List<Box> ground,
            @Nonnull PrefabPoolIndex pools, @Nonnull List<DistrictPiece> pieces) {
        int made = 0;
        for (String key : keys) {
            List<Path> paths = pools.paths(key);
            List<String> names = pools.keys(key);
            if (paths.isEmpty()) {
                warnOnce(what + ":" + key, LOG + "the hub's template names the prefab " + key + " among its " + what
                        + ", which no loaded pack ships under Server/Prefabs/; the hub opens without it");
                continue;
            }
            for (int i = 0; i < paths.size(); i++) {
                String name = i < names.size() ? names.get(i) : key;
                made += cut(what + " " + name, new Loaded(name, PrefabBufferUtil.getCached(paths.get(i)), List.of()),
                        false, ground, pieces);
            }
        }
        return made;
    }

    /** The streets' dressing over them, its spots measured from the hub's centre; returns how many pieces it made. */
    private static int dressStreets(@Nonnull HubDistrictConfig config, @Nullable HubDressings.Dressing dressing,
            @Nonnull PrefabPoolIndex pools, @Nonnull List<DistrictPiece> pieces,
            @Nonnull Map<String, List<Spot>> spots) {
        HubDistrictAsset layer = dressing == null ? null : config.resolve(dressing.dressingId());
        if (layer == null) {
            return 0;
        }
        addSpots(dressing.dressingId(), layer, STREETS, centre(), 0, spots);
        Loaded loaded = load(layer, STREETS, pools);
        return loaded == null ? 0 : cut("dressing " + dressing.dressingId() + " on the streets (" + loaded.key() + ")",
                loaded, layer.keepContainers(), streetGround(), pieces);
    }

    /** The prefabs of {@code loaded} on the hub's centre, one piece per stretch of {@code ground} they reach. */
    private static int cut(@Nonnull String label, @Nonnull Loaded loaded, boolean keepContainers,
            @Nonnull List<Box> ground, @Nonnull List<DistrictPiece> pieces) {
        Box own = boundsOf(loaded.base());
        for (IPrefabBuffer overlay : loaded.overlays()) {
            own = own.union(boundsOf(overlay));
        }
        own = own.shifted(centre()).grown(SETTING_SPREAD);
        int made = 0;
        for (Box region : ground) {
            Box part = own.intersection(region);
            if (part != null) {
                pieces.add(new DistrictPiece(label, centre(), PrefabRotation.ROTATION_0, part, loaded.base(),
                        loaded.overlays(), -1, keepContainers));
                made++;
            }
        }
        return made;
    }

    /** The cells an unturned prefab lists, from its anchor. */
    @Nonnull
    private static Box boundsOf(@Nonnull IPrefabBuffer prefab) {
        PrefabRotation none = PrefabRotation.ROTATION_0;
        return new Box(new Cell(prefab.getMinX(none), prefab.getMinY(), prefab.getMinZ(none)),
                new Cell(prefab.getMaxX(none), prefab.getMaxY(), prefab.getMaxZ(none)));
    }

    /** The hub's centre on the floor row, where the streets' and surroundings' prefabs anchor. */
    @Nonnull
    private static Cell centre() {
        return new Cell(0, HubLots.FLOOR_Y, 0);
    }

    /**
     * Everywhere outside the hub's own ground ({@link HubLots#reach}: every lot and street, a district's cellar to its
     * sky), in six boxes: west, east, north and south of it at every height, and under and over it. Where the
     * surroundings may paint.
     */
    @Nonnull
    static List<Box> openGround() {
        Box hub = HubLots.reach();
        int lo = -OPEN_GROUND_LIMIT;
        int hi = OPEN_GROUND_LIMIT;
        int x0 = hub.min().x();
        int x1 = hub.max().x();
        int y0 = hub.min().y();
        int y1 = hub.max().y();
        int z0 = hub.min().z();
        int z1 = hub.max().z();
        return List.of(
                new Box(new Cell(lo, lo, lo), new Cell(x0 - 1, hi, hi)),
                new Box(new Cell(x1 + 1, lo, lo), new Cell(hi, hi, hi)),
                new Box(new Cell(x0, lo, lo), new Cell(x1, hi, z0 - 1)),
                new Box(new Cell(x0, lo, z1 + 1), new Cell(x1, hi, hi)),
                new Box(new Cell(x0, lo, z0), new Cell(x1, y0 - 1, z1)),
                new Box(new Cell(x0, y1 + 1, z0), new Cell(x1, hi, z1)));
    }

    /**
     * The streets: every column of the hub's ground no district may write, its cellar to its sky, in the four stretches
     * of each lot's floor around the lot (west, east, north and south of it). Where the template's streets may paint.
     */
    @Nonnull
    static List<Box> streetGround() {
        List<Box> out = new ArrayList<>();
        for (Lot lot : HubLots.all()) {
            Box floor = lot.floor();
            Box box = lot.box();
            int y0 = box.min().y();
            int y1 = box.max().y();
            int fx0 = floor.min().x();
            int fx1 = floor.max().x();
            int fz0 = floor.min().z();
            int fz1 = floor.max().z();
            int x0 = box.min().x();
            int x1 = box.max().x();
            int z0 = box.min().z();
            int z1 = box.max().z();
            addStretch(out, fx0, fz0, x0 - 1, fz1, y0, y1);
            addStretch(out, x1 + 1, fz0, fx1, fz1, y0, y1);
            addStretch(out, x0, fz0, x1, z0 - 1, y0, y1);
            addStretch(out, x0, z1 + 1, x1, fz1, y0, y1);
        }
        return List.copyOf(out);
    }

    /** The streets' own floor: the floor row of every stretch of {@link #streetGround}, one block deep. */
    @Nonnull
    static List<Box> streetFloor() {
        List<Box> out = new ArrayList<>();
        for (Box street : streetGround()) {
            out.add(new Box(new Cell(street.min().x(), HubLots.FLOOR_Y, street.min().z()),
                    new Cell(street.max().x(), HubLots.FLOOR_Y, street.max().z())));
        }
        return out;
    }

    /** One stretch of street, left out when a lot fills its floor to that edge. */
    private static void addStretch(@Nonnull List<Box> out, int x0, int z0, int x1, int z1, int y0, int y1) {
        if (x0 <= x1 && z0 <= z1) {
            out.add(new Box(new Cell(x0, y0, z0), new Cell(x1, y1, z1)));
        }
    }

    /** {@code file} (a district, or the dressing over it) on {@code lot}: its prefabs as one piece, and its spots. */
    private static void standOn(@Nonnull Lot lot, @Nonnull String id, @Nonnull HubDistrictAsset file,
            @Nonnull PrefabPoolIndex pools, @Nonnull List<DistrictPiece> pieces,
            @Nonnull Map<String, List<Spot>> spots) {
        Loaded loaded = load(file, lot.id(), pools);
        if (loaded != null) {
            pieces.add(new DistrictPiece((file.isDressing() ? "dressing " : "district ") + id + " on the lot "
                    + lot.id() + " (" + loaded.key() + ")", lot.anchor(),
                    PrefabRotation.VALUES[QuarterTurns.normalize(lot.turns())], lot.box(), loaded.base(),
                    loaded.overlays(), -1, file.keepContainers()));
        }
        addSpots(id, file, lot.id(), lot.anchor(), lot.turns(), spots);
    }

    private static void addSpots(@Nonnull String id, @Nonnull HubDistrictAsset file, @Nonnull String place,
            @Nonnull Cell origin, int turns, @Nonnull Map<String, List<Spot>> spots) {
        List<Spot> own = spots.computeIfAbsent(key(id), k -> new ArrayList<>());
        for (HubDistrictAsset.Anchor anchor : file.anchors()) {
            own.add(spotOf(id, place, origin, turns, anchor));
        }
    }

    /**
     * The prefabs {@code district} names, loaded, a pool's pick made by {@code place} (its lot's id); null when it names
     * none, or none a loaded pack ships.
     */
    @Nullable
    private static Loaded load(@Nonnull HubDistrictAsset district, @Nonnull String place,
            @Nonnull PrefabPoolIndex pools) {
        List<String> keys = new ArrayList<>();
        if (district.basePrefab() != null) {
            keys.add(district.basePrefab());
        }
        keys.addAll(district.overlays());
        List<IPrefabBuffer> loaded = new ArrayList<>();
        String baseKey = null;
        for (int i = 0; i < keys.size(); i++) {
            String key = keys.get(i);
            List<Path> paths = pools.paths(key);
            if (paths.isEmpty()) {
                warnOnce("prefab:" + key, LOG + "the district " + district.getId() + " names the prefab " + key
                        + ", which no loaded pack ships under Server/Prefabs/; it is built without it");
                continue;
            }
            // A pool's pick is the lot's: the same district stands the same way on the same lot every time.
            int pick = i == 0 && paths.size() > 1 ? Math.floorMod(place.hashCode(), paths.size()) : 0;
            loaded.add(PrefabBufferUtil.getCached(paths.get(pick)));
            if (baseKey == null) {
                baseKey = key;
            }
        }
        return baseKey == null ? null
                : new Loaded(baseKey, loaded.get(0), List.copyOf(loaded.subList(1, loaded.size())));
    }

    /** Where {@code anchor} of a district on {@code lot} stands: at its block's centre, turned with the lot. */
    @Nonnull
    static Spot spotOf(@Nonnull String district, @Nonnull Lot lot, @Nonnull HubDistrictAsset.Anchor anchor) {
        return spotOf(district, lot.id(), lot.anchor(), lot.turns(), anchor);
    }

    @Nonnull
    private static Spot spotOf(@Nonnull String district, @Nonnull String place, @Nonnull Cell origin, int turns,
            @Nonnull HubDistrictAsset.Anchor anchor) {
        double px = anchor.x() + 0.5;
        double pz = anchor.z() + 0.5;
        return new Spot(district, place, anchor.name() == null ? "" : anchor.name(),
                origin.x() + RoomTurns.placedX(px, pz, turns), origin.y() + anchor.y(),
                origin.z() + RoomTurns.placedZ(px, pz, turns), (float) RoomTurns.addDegrees(anchor.yaw(), turns));
    }

    /** A district's marker on {@code lot}: on its named spot when it names one this district has, else the centre. */
    @Nonnull
    private static MapSpot markerOf(@Nonnull HubDistrictAsset district, @Nonnull String districtId, @Nonnull Lot lot) {
        String id = "ziggfreedcommon:hub:" + key(districtId) + ":" + key(lot.id());
        HubDistrictAsset.Anchor anchor = district.anchor(district.markerAnchor());
        if (anchor != null) {
            Spot spot = spotOf(districtId, lot, anchor);
            return new MapSpot(id, district.markerIcon(), district.markerNameKey(), spot.x(), spot.y(), spot.z());
        }
        Cell centre = lot.anchor();
        return new MapSpot(id, district.markerIcon(), district.markerNameKey(), centre.x() + 0.5, centre.y() + 1.0,
                centre.z() + 0.5);
    }

    /** The landing under the arrival, the Concourse's centre. */
    private static void landing(@Nonnull List<Floor> floors) {
        int id = blockOf(LANDING_BLOCK, "the landing");
        Lot concourse = HubLots.find(HubLots.CONCOURSE);
        if (id < 0 || concourse == null) {
            return;
        }
        Cell centre = concourse.anchor();
        floors.add(new Floor(new Box(new Cell(centre.x() - LANDING_REACH, centre.y(), centre.z() - LANDING_REACH),
                new Cell(centre.x() + LANDING_REACH, centre.y(), centre.z() + LANDING_REACH)), id));
    }

    /** The block the hub's ground is laid in: the one its template names, else {@link #DEFAULT_FLOOR}. */
    @Nonnull
    static String groundBlock(@Nullable String floor) {
        return floor == null || floor.isBlank() ? DEFAULT_FLOOR : floor.trim();
    }

    /**
     * The block id of the hub's own ground: {@code floor}, or the default when no loaded block answers to it (said
     * once), so a template's misspelt block never opens the streets to the void.
     */
    private static int groundOf(@Nonnull String floor) {
        if (BlockType.getAssetMap().getIndex(floor) != AssetMapWithIndexes.NOT_FOUND) {
            return blockOf(floor, "the hub's template");
        }
        warnOnce("ground:" + floor, LOG + "the hub's template lays its floor in " + floor + ", which no loaded block "
                + "answers to; it is laid in " + DEFAULT_FLOOR);
        return blockOf(DEFAULT_FLOOR, "the hub");
    }

    /** The block id {@code name} names, or -1 for none (or a name no loaded block answers to, said once). */
    private static int blockOf(@Nullable String name, @Nonnull String owner) {
        if (name == null) {
            return -1;
        }
        int id = BlockType.getAssetMap().getIndex(name);
        if (id == AssetMapWithIndexes.NOT_FOUND) {
            warnOnce("floor:" + name, LOG + owner + " lays its floor in " + name
                    + ", which no loaded block answers to; that ground is left empty");
            return -1;
        }
        return id;
    }

    private static void warnOnce(@Nonnull String key, @Nonnull String line) {
        if (WARNED.add(key.toLowerCase(Locale.ROOT))) {
            SafeLog.warn(line);
        }
    }

    @Nonnull
    private static String key(@Nonnull String id) {
        return id.trim().toLowerCase(Locale.ROOT);
    }
}
