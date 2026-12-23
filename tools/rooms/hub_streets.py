"""The hub's streets: everything between the lots, drawn from the lots themselves. build_hub.py calls `street_tiles`
and writes what it returns; run that script, never this one.

Four broad streets cross round the Concourse. Each is sixteen wide: a paved way eight wide down its middle, open from
end to end, a marble gutter where its lamps stand in facing pairs, and a band three deep along the lots, cut into bays.
A bay (hub_bays.py) is one small scene; which one stands where leans by the quarter of the hub it is in, and none comes
back within BAY_APART blocks. Where two broad streets cross there is a plaza square, each its own; where a lane between
small lots meets one, that quarter's marker; and at each end something to walk toward, on the ring road that runs round
the whole hub. The lanes between the small lots of a corner, and the little square they meet in, are hub_quarters.py's.

To change the mix, edit KINDS in hub_bays.py; to change what stands at an end, ENDS here; the lamps' places are LAMPS.
"""
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]

import build_hub as bh  # noqa: E402
import hub_bays as bays  # noqa: E402
import hub_landings as landings  # noqa: E402
import hubkit as hk  # noqa: E402
from buildkit import canvas as ck  # noqa: E402
from buildkit.frame import Frame  # noqa: E402
from buildkit.noise import ease  # noqa: E402
from buildkit.outdoors import worn_way  # noqa: E402
from buildkit.shapes import one_of, patches  # noqa: E402

WAY = {"Large": (2.5, 3.5, 6.5), "Small": (2.0, 2.0, 2.0)}      # half a way's paving, its border and its shoulders
CROSSINGS = {"square": 7.5, "green": 7.5, "corner": 5.0}         # how far a street crossing's round paving reaches
LANE_WALK = 7                   # how far out from a lot the walk round it reaches past its corner, into a lane
MAIN = "North"                  # the lot the main way leads to: a line of green light runs up its avenue

HALF = 8                        # half a broad street, lot to lot
CLEAR = 4                       # half its open way
GUTTER = 4                      # the gutter's cell, counted from the middle line (0 the first), just outside the way
BAND = 5                        # the first cell of the band the bays stand in; it is HALF - BAND deep
RING = 8                        # how wide the ring road is
MOUTH = 4                       # half the opening the bays leave opposite a lane
BAY_APART = 48                  # the same kind of bay never stands nearer to itself than this
TREES_ROUND_MIDDLE = 3          # each broad street has at least this many trees beside the Concourse
LAMPS = (8, 22, 50, 65, 93, 108)    # where a pair of lamps stands, in cells out from the street's middle, both ways
GRATES = (17, 59, 101)          # where the goblins' work under the street shows through a grate in the gutter
QUARTERS = ("North_West", "North_East", "South_West", "South_East")
# What each broad street is mended with, and the design of its lamps (landings.LAMP_POSTS).
MENDED = {"North": [("Rock_Chalk_Cobble", 2), ("Rock_Marble_Cobble", 1)], "West": [("Rock_Marble_Cobble", 1)],
          "South": [("Soil_Clay_Cobble_Orange", 2), (bh.QUARTZ_DECO, 1)], "East": [("Rock_Stone_Brick_Mossy", 1)]}
LAMP_DESIGN = {"North": "marble", "South": "marble", "West": "timber", "East": "timber"}
# What stands at each end of each broad street, west or north end first (landings.END_PIECES).
ENDS = {"West": ("arch", "pavilion"), "East": ("pavilion", "arch"), "North": ("lantern", "great_pot"),
        "South": ("great_pot", "lantern")}


class Street:
    """One broad street: `line` the coordinate of its middle, `along_x` whether it runs along X. `t` counts along it
    and `c` across, both in cells, `c` 0 the first cell south or east of the middle line."""

    def __init__(self, name, along_x, line):
        self.name, self.along_x, self.line = name, along_x, line

    def cell(self, t, c):
        return (t, self.line + c) if self.along_x else (self.line + c, t)

    def coords(self, x, z):
        return (x, z - self.line) if self.along_x else (z, x - self.line)

    def side(self, s):
        """The compass side the band on side `s` (1 south or east, -1 north or west) shows to the way."""
        return ("N" if s > 0 else "S") if self.along_x else ("W" if s > 0 else "E")

    def frame(self, tiles, s, t0, t1, depth=BAND):
        """The Frame of a piece on side `s` over the cells t0 to t1, its front row `depth` cells from the middle."""
        first = t0 if self.rightward(s) else t1
        return Frame(tiles, *self.cell(first, depth if s > 0 else -1 - depth), self.side(s))

    def rightward(self, s):
        """Does a piece's right on side `s` lie along the street's rising `t`?"""
        x, z = Frame(None, 0, 0, self.side(s)).at(1)
        return (x if self.along_x else z) > 0


def mirrored(t):
    """The cell as far north or west of the middle as `t` is south or east of it."""
    return -1 - t


class Streets:
    """The hub's street map: each cell's lot, how far out it stands, the broad streets, the ways across and the
    crossings."""

    def __init__(self):
        self.hub = hk.HUB
        near = sorted({abs(l.floor[2] + 1) for l in self.hub.lots if l.id == "Concourse"})[0]
        self.near = near
        self.broad = [Street("North", True, -near), Street("South", True, near),
                      Street("West", False, -near), Street("East", False, near)]
        self.crossings = self._crossings()

    def lot(self, x, z):
        return next(l for l in self.hub.lots if l.floor[0] <= x <= l.floor[2] and l.floor[1] <= z <= l.floor[3])

    def out(self, lot, x, z):
        """How many cells (x, z) stands out from the lot's box, 0 on it."""
        x0, z0, x1, z1 = self.hub.box(lot)
        return max(x0 - x, x - x1, z0 - z, z - z1, 0)

    def on_lot(self, x, z):
        return self.edge(x, z) >= 0 and self.out(self.lot(x, z), x, z) == 0

    def way(self, lot, x, z):
        """How far (x, z) stands from the middle of a way into `lot`, or None off it: the Concourse has a way on every
        side, another lot one before its front."""
        u, v = x - lot.cx + 0.5, z - lot.cz + 0.5
        half = self.hub.spans[lot.size] / 2.0
        if lot.id == "Concourse":
            across = abs(u) if abs(v) > half else abs(v)
        else:
            nx, nz = bh.SIDES[lot.facing[0]][1]
            if u * nx + v * nz <= half:
                return None
            across = abs(v) if nx else abs(u)
        return across if across <= WAY[lot.size][2] else None

    def _crossings(self):
        """[(x, z, kind)]: the Concourse's four corners, the middle of each corner cell and the corners between them."""
        far = sorted({abs(l.floor[i] + (i > 1)) for l in self.hub.lots if l.size == "Small" for i in range(4)}
                     - {self.near, -self.hub.lo})
        n = self.near
        out = [(sx * n, sz * n, "square") for sx in (1, -1) for sz in (1, -1)]
        for f in far:
            out += [(sx * f, sz * f, "green") for sx in (1, -1) for sz in (1, -1)]
            out += [c for sx in (1, -1) for sz in (1, -1)
                    for c in ((sx * f, sz * n, "corner"), (sx * n, sz * f, "corner"))]
        return out

    def crossing(self, x, z, margin=0.0):
        """(kind, distance from its middle) of the crossing (x, z) stands on, or None."""
        for cx, cz, kind in self.crossings:
            r = math.hypot(x + 0.5 - cx, z + 0.5 - cz)
            if r <= CROSSINGS[kind] + margin:
                return kind, r
        return None

    def edge(self, x, z):
        """How many cells (x, z) stands in from the hub's outer edge."""
        return min(x - self.hub.lo, self.hub.hi - x, z - self.hub.lo, self.hub.hi - z)

    def part(self, x, z):
        """What part of the streets (x, z) is: ("square", its middle), ("ring", None), ("broad", the street) or
        ("lane", None)."""
        inside = [s for s in self.broad if -HALF <= s.coords(x, z)[1] < HALF]
        if len(inside) == 2:
            return "square", (self.near * (1 if x > 0 else -1), self.near * (1 if z > 0 else -1))
        if self.edge(x, z) < RING:
            return "ring", None
        return ("broad", inside[0]) if inside else ("lane", None)

    def bay_room(self, street, s):
        """[(t0, t1)] of the stretches of the band on side `s` a bay may stand in: along a lot, clear of the ways into
        the lots, the squares and the ring road, and open where a lane comes in opposite."""
        def beside(t, side):
            return street.cell(t, HALF if side > 0 else -1 - HALF)

        def free(t):
            if not self.on_lot(*beside(t, s)) or self.edge(*street.cell(t, 0)) < RING:
                return False
            if any(self.on_way(*street.cell(t + d, BAND * s if s > 0 else -1 - BAND)) for d in (-1, 0, 1)):
                return False
            return any(self.on_lot(*beside(t + d, -s)) for d in range(-MOUTH, MOUTH + 1))
        runs, start = [], None
        for t in range(self.hub.lo, self.hub.hi + 2):
            ok = t <= self.hub.hi and free(t)
            if ok and start is None:
                start = t
            if not ok and start is not None:
                runs.append((start, t - 1))
                start = None
        return runs

    def on_way(self, x, z):
        return self.way(self.lot(x, z), x, z) is not None

    def mouths(self, street):
        """[(t, s)] of each lane that comes into the broad street on side `s`, `t` the cell just past its middle."""
        s = 1 if street.line > 0 else -1
        return [(street.coords(x, z)[0], s) for x, z, kind in self.crossings
                if kind == "corner" and street.coords(x, z)[1] == 0]


def leaning(x, z):
    """How much of each quarter's look (QUARTERS' order) stands at (x, z), changing over from one to the next in about
    24 blocks round the hub's middle lines."""
    east, south = ease((x + 12) / 24.0), ease((z + 12) / 24.0)
    return ((1 - east) * (1 - south), east * (1 - south), (1 - east) * south, east * south)


def quarter(x, z):
    return QUARTERS[(2 if z >= 0 else 0) + (1 if x >= 0 else 0)]


# ---------------------------------------------------------------------------------------------------------------
# The ground


def way_ground(lot, across, x, z):
    """The way into a large lot, across the broad street."""
    paved, border, _ = WAY[lot.size]
    if across < 1 and (lot.id == MAIN or lot.id == "Concourse" and z < lot.cz and abs(x) < 2):
        return bh.main_line(z)
    return bh.QUARTZ if across <= paved else bh.QUARTZ_DECO if across <= border else bh.MARBLE


BAND_PAVING = [(bh.QUARTZ_COBBLE, 5), (bh.QUARTZ, 2), ("Soil_Quartzite_Gravel", 1)]


def broad_ground(streets, pavers, band, street, x, z):
    t, c = street.coords(x, z)
    away = abs(c + 0.5)
    if away > GUTTER + 1:
        return band(x, 0, z)
    if away > GUTTER:
        return bh.MARBLE_BRICK if one_of(range(9), "gutter", x, 0, z) else "Rock_Marble_Cobble"
    for mouth, _ in streets.mouths(street):
        r = math.hypot(t + 0.5 - mouth, c + 0.5)
        if r <= CLEAR:
            return bh.MARBLE_ORNATE if r < 1 else bh.MARBLE if 2 < r <= 3 else bh.QUARTZ_DECO if r > 3 else bh.CHALK
    return pavers[street.name](t, c + 0.5)


def street_tiles(info):
    """The streets as Tiles, one prefab to each lot's share of them, with `bays` the bays that stand on them and `spans`
    the marks of the lamps' pairs."""
    import hub_quarters    # here, not above: it draws with this module's map and streets
    streets = Streets()
    quarters = hub_quarters.Quarters(streets)
    tiles = bh.Tiles(info, [(lot.id, lot.floor) for lot in streets.hub.lots], "Streets", below=4, above=60)
    band = patches("band", BAND_PAVING, 3)
    pavers = {s.name: worn_way("way-" + s.name, [(bh.QUARTZ_SMOOTH, 5), (bh.QUARTZ, 1)],
                               [(bh.QUARTZ_COBBLE, 4), (bh.QUARTZ, 2), ("Rock_Lime_Cobble", 2)], MENDED[s.name]) for s in streets.broad}
    for lot in streets.hub.lots:
        x0, z0, x1, z1 = lot.floor
        for z in range(z0, z1 + 1):
            for x in range(x0, x1 + 1):
                if not streets.out(lot, x, z):
                    continue
                across = streets.way(lot, x, z)
                part, what = streets.part(x, z)
                if across is not None and lot.size == "Large":
                    block = way_ground(lot, across, x, z)
                elif part == "square":
                    block = landings.square_ground(quarter(x, z), x - what[0], z - what[1], x, z)
                elif part == "ring":
                    block = landings.ring_ground(streets, x, z)
                elif part == "broad":
                    block = broad_ground(streets, pavers, band, what, x, z)
                else:
                    block = quarters.ground(x, z)
                tiles.put(x, 0, z, block)
    tiles.spans = []
    for street in streets.broad:
        lamps(tiles, streets, street)
        grates(tiles, streets, street)
        for mouth, s in streets.mouths(street):
            landings.marker(tiles, street, mouth, s)
    tiles.bays = plan_bays(streets)
    for x, z, kind in streets.crossings:
        if kind == "square":
            landings.square(tiles, x, z)
    for bay in tiles.bays:
        draw_bay(tiles, streets, bay)
    for street in streets.broad:
        for sign, name in zip((-1, 1), ENDS[street.name]):
            landings.end(tiles, street, sign, name)
    landings.ring_road(tiles, streets)
    quarters.draw(tiles)
    mark_ways(tiles, streets, quarters)
    return tiles


# ---------------------------------------------------------------------------------------------------------------
# Along the broad streets


def lamp_places(streets, street):
    """The cells along the street where a pair of lamps stands."""
    return sorted(t for n in LAMPS for t in (n, mirrored(n)) if streets.edge(*street.cell(t, 0)) >= RING)


def two_lots(streets, street, t):
    """The names of the lots either side of the broad street at `t`, north or west first."""
    return streets.lot(*street.cell(t, -1)).id, streets.lot(*street.cell(t, 0)).id


def numbered(tiles, thing, lots):
    stem = "Street_%s_%s_%s" % ((thing,) + lots)
    return "%s_%d" % (stem, 1 + sum(name.rsplit("_", 1)[0] == stem for name in tiles.marks))


def lamps(tiles, streets, street):
    """The street's lamps in facing pairs, each pair marked as one span a line may be hung across."""
    for n, t in enumerate(lamp_places(streets, street), 1):
        for s in (-1, 1):
            f = street.frame(tiles, s, t, t, GUTTER)
            top = landings.LAMP_POSTS[LAMP_DESIGN[street.name]](f)
            tiles.mark(numbered(tiles, "Lamp", two_lots(streets, street, t)), f.at(0)[:1] + (1,) + f.at(0)[1:],
                       f.front, f.box(-1, 1, 0, 1, top, 1))
        a, b = street.cell(t, -1 - GUTTER), street.cell(t, GUTTER)
        name = "Street_Span_%s_%d" % (street.name, n)
        tiles.mark(name, (a[0], 1, a[1]), "E" if street.along_x else "S",
                   ((a[0], 1, a[1]), (b[0], landings.SPAN_ROW, b[1])))
        tiles.spans.append(name)


def grates(tiles, streets, street):
    for n in GRATES:
        for t in (n, mirrored(n)):
            s = one_of((-1, 1), "grate-side", t, 0, street.line)
            for k in (0, 1):
                x, z = street.cell(t + k, GUTTER if s > 0 else -1 - GUTTER)
                tiles.put(x, 0, z, bh.IRON_PLATFORM)
                tiles.put(x, -1, z, bh.GREEN_LIGHT)


class Bay:
    """One bay: the cells `t0` to `t1` of the band on side `s` of a street, its kind, and where along it (in the
    piece's own cells) its trees stand."""

    def __init__(self, street, s, t0, t1):
        self.street, self.s, self.t0, self.t1 = street, s, t0, t1
        self.long = t1 - t0 + 1
        self.kind, self.trees = None, ()

    def along(self, i):
        """The street's `t` of the piece's cell `i`."""
        return self.t0 + i if self.street.rightward(self.s) else self.t1 - i

    @property
    def middle(self):
        x, z = self.street.cell((self.t0 + self.t1) // 2, BAND if self.s > 0 else -1 - BAND)
        return x, z


def plan_bays(streets):
    """Every bay of the four broad streets: which kind, where. Kinds are drawn by weight, leaning by quarter, never one
    that stands within BAY_APART of its like nor one whose tree would grow into a lamp; a draw that runs out of kinds,
    or leaves a street short of trees beside the Concourse, is drawn again from the next seed."""
    for attempt in range(400):
        plan = _plan(streets, "bays%d" % attempt)
        if plan and all(_trees_round_middle(streets, plan, s) >= TREES_ROUND_MIDDLE for s in streets.broad):
            return plan
    raise ck.DrawError("no way found to lay the bays of hub_bays.KINDS %d blocks apart" % BAY_APART)


def _trees_round_middle(streets, plan, street):
    return sum(len(b.trees) for b in plan if b.street is street and abs(b.t0) < streets.near)


def _tree_places(kind, bay, lamps_at):
    """Where the trees of a bay of `kind` stand, as near an even spread as the lamps allow, or None."""
    reach = bays.CROWN_REACH[kind.trees]
    open_ = [i for i in range(reach, bay.long - reach) if all(abs(bay.along(i) - t) > reach for t in lamps_at)]
    if kind.trees == 1:
        return min(((i,) for i in open_), key=lambda p: (abs(2 * p[0] - bay.long + 1), p), default=None)
    pairs = [(a, b) for a in open_ for b in open_ if b - a > 2 * reach]
    return min(pairs, key=lambda p: (abs(p[0] + p[1] - bay.long + 1), p[0] - p[1]), default=None)


def _plan(streets, salt):
    """One draw of the plan, the bay with the fewest kinds left to it always next, or None when one has none left."""
    todo = []
    for street in streets.broad:
        lamps_at = lamp_places(streets, street)
        for s in (-1, 1):
            for t0, t1 in streets.bay_room(street, s):
                for a, b in _cut(t0, t1, "%s/%s/%d/%d" % (salt, street.name, s, t0)):
                    bay = Bay(street, s, a, b)
                    lean, left = leaning(*bay.middle), {}
                    for name, kind in bays.KINDS.items():
                        weight = int(100 * sum(k * w for k, w in zip(lean, kind.weights)))
                        places = _tree_places(kind, bay, lamps_at) if kind.trees else ()
                        if weight and places is not None and kind.least <= bay.long <= kind.most:
                            left[name] = (weight, places)
                    todo.append((bay, left))
    plan = []
    while todo:
        n = min(range(len(todo)), key=lambda k: (len(todo[k][1]), k))
        bay, left = todo.pop(n)
        if not left:
            return None
        x, z = bay.middle
        bay.kind = ck.pick([(name, weight) for name, (weight, _) in left.items()], salt)(x, 0, z)
        bay.trees = left[bay.kind][1]
        plan.append(bay)
        for other, rest in todo:
            if bay.kind in rest and math.hypot(other.middle[0] - x, other.middle[1] - z) < BAY_APART + 2:
                del rest[bay.kind]
    return sorted(plan, key=lambda b: (min(abs(b.t0), abs(b.t1)), b.street.name, b.s, b.t0))


def _cut(t0, t1, salt):
    """[(a, b)]: the stretch t0 to t1 cut into bays of 8 to 12 cells, no two neighbours alike in length, the cells left
    over standing open between them."""
    room = t1 - t0 + 1
    if room < 8:
        return []
    count = max(1, int(round((room + 1) / 12.5)))
    each = min(12, (room - count + 1) // count)
    longs = [each] * count
    for k in range(0, count - 1, 2):
        d = one_of((0, 1, 2), salt, k, 0, 0) if each - 2 >= 8 else 0
        longs[k], longs[k + 1] = (each - d, min(12, each + d)) if one_of((0, 1), salt + "/turn", k, 0, 0) \
            else (min(12, each + d), each - d)
    spare = room - sum(longs)
    out, t = [], t0
    for k, n in enumerate(longs):
        out.append((t, t + n - 1))
        gap = spare // (count - 1) + (k < spare % (count - 1)) if count > 1 else 0
        t += n + gap
    return out


def draw_bay(tiles, streets, bay):
    f = bay.street.frame(tiles, bay.s, bay.t0, bay.t1)
    x, z = bay.middle
    look = ck.pick(list(zip(QUARTERS, [int(100 * w) for w in leaning(x, z)])), "look")(x, 0, z)
    lamps_at = lamp_places(streets, bay.street)
    scene = bays.Scene(f, bay.long, look, "bay%d,%d" % (x, z), bay.trees,
                       {i for i in range(bay.long) if bay.along(i) in lamps_at})
    bays.KINDS[bay.kind].draw(scene)
    for i in bay.trees:
        at = f.at(i, 0)
        tiles.mark(numbered(tiles, "Tree", two_lots(streets, bay.street, bay.street.coords(*at)[0])),
                   (at[0], 1, at[1]), f.front, f.box(i - 3, 0, -2, i + 3, bays.CROWN_TOP, 2))


def mark_ways(tiles, streets, quarters):
    """Where players walk the streets: the way into each lot out to the middle of its street, and the walk round it. On
    a broad street that walk is its half of the open way, less the outermost cell, where a season may stand something
    at a lamp's foot; on the ring road the road; on a lane its share of the lane's walk, one box to each stretch of the
    bend: the first by the walk's own name, the rest numbered from _2."""
    for lot in streets.hub.lots:
        x0, z0, x1, z1 = streets.hub.box(lot)
        fx0, fz0, fx1, fz1 = lot.floor
        half = int(math.ceil(WAY[lot.size][1]))
        for side, ((ax, az), (nx, nz)) in sorted(bh.SIDES.items()):
            if lot.id != "Concourse" and side != lot.facing[0]:
                continue
            near = (lot.cx if ax else x1 + 1 if nx > 0 else x0 - 1, lot.cz if az else z1 + 1 if nz > 0 else z0 - 1)
            far = (lot.cx if ax else fx1 if nx > 0 else fx0, lot.cz if az else fz1 if nz > 0 else fz0)
            tiles.mark("%s%s_%s" % (ck.WAY, lot.id, side), (near[0], 1, near[1]), side,
                       ((near[0] - half * ax, 1, near[1] - half * az),
                        (far[0] + (half - 1) * ax, 3, far[1] + (half - 1) * az)))
        reach = {}
        for side, (cell, room) in {"N": ((lot.cx, z0 - 1), z0 - fz0), "S": ((lot.cx, z1 + 1), fz1 - z1),
                                   "W": ((x0 - 1, lot.cz), x0 - fx0), "E": ((x1 + 1, lot.cz), fx1 - x1)}.items():
            part = streets.part(*cell)[0]
            reach[side] = (HALF - CLEAR + 2, HALF) if part == "broad" else (2, 5) if part == "ring" else (0, LANE_WALK)
            reach[side] = (min(reach[side][0], room), min(reach[side][1], room), part == "lane")
        west, east, north, south = (reach[s][1] if reach[s][2] else 0 for s in "WENS")
        for side, box in (("N", (x0 - west, z0 - reach["N"][1], x1 + east, z0 - reach["N"][0])),
                          ("S", (x0 - west, z1 + reach["S"][0], x1 + east, z1 + reach["S"][1])),
                          ("W", (x0 - reach["W"][1], z0 - north, x0 - reach["W"][0], z1 + south)),
                          ("E", (x1 + reach["E"][0], z0 - north, x1 + reach["E"][1], z1 + south))):
            for k, (ax, az, bx, bz) in enumerate(quarters.walks(lot, side) if reach[side][2] else [box], 1):
                tiles.mark("%s%s_Walk_%s%s" % (ck.WAY, lot.id, side, "_%d" % k if k > 1 else ""), (ax, 1, az), side,
                           ((ax, 1, az), (bx, 3, bz)))
