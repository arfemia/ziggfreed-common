"""The hub's streets: everything between the lots, drawn from the lots themselves. build_hub.py calls `street_tiles`
and writes what it returns; run that script, never this one.

Four broad streets cross round the Concourse. Each is sixteen wide: a paved way eight wide down its middle, open from
end to end, a kerb where its lamps stand (hub_lamps.py), and a band three deep along the lots, cut into bays. A bay
(hub_bays.py) is one small scene; which one stands where leans by the quarter of the hub it is in, and none comes back
within BAY_APART blocks. Along the lot each bay is closed by a low side of its own, or left open. Where two broad
streets cross there is a plaza square, each its own; where a lane between small lots meets one, that quarter's marker;
and at each end something to walk toward, on the ring road (hub_ring.py) that runs round the whole hub. The lanes
between the small lots of a corner, and the little square they meet in, are hub_quarters.py's.

To change the mix, edit KINDS and SIDES in hub_bays.py or LAMPS in hub_lamps.py; to change what stands at an end, ENDS
here; a street's stones are PAVING.
"""
import math
import os
import sys
from collections import namedtuple

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]

import build_hub as bh  # noqa: E402
import hub_bays as bays  # noqa: E402
import hub_lamps  # noqa: E402
import hub_landings as landings  # noqa: E402
import hub_ring  # noqa: E402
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
GRATES = (17, 59, 101)          # where the goblins' work under the street shows through a grate in the gutter
QUARTERS = ("North_West", "North_East", "South_West", "South_East")
BRIGHT = "Rock_Crystal_Yellow_Block"    # the glowing stone let into the paving
# What each broad street is laid in: the stone worn down its middle, the patches it is mended with, the dark and the pale
# stone of the bands across it, and the half block of its kerb. Its edges are the hub's own tan stone.
Paving = namedtuple("Paving", "middle mended dark pale kerb")
PAVING = {
    "North": Paving([("Rock_Marble_Cobble", 3), (bh.MARBLE_BRICK, 1)], [(bh.QUARTZ_DECO, 1)], "Rock_Stone_Brick_Smooth",
                    bh.MARBLE_BRICK, "Rock_Marble_Brick_Half"),
    "West": Paving([("Soil_Clay_Brick", 3), ("Soil_Clay_Cobble_Orange", 1)], [("Rock_Lime_Cobble", 1)],
                   "Rock_Stone_Brick", bh.CHALK, "Rock_Chalk_Brick_Half"),
    "South": Paving([("Rock_Sandstone_White_Cobble", 2), ("Rock_Lime_Brick", 1)],
                    [("Soil_Clay_Cobble_Orange", 1)], "Soil_Clay_Brick", bh.CHALK, "Rock_Lime_Brick_Half"),
    "East": Paving([("Rock_Stone_Brick_Smooth", 3), ("Rock_Stone_Brick", 1)], [("Rock_Stone_Brick_Mossy", 1)],
                   "Rock_Ledge_Brick_Smooth", bh.MARBLE_BRICK, "Rock_Marble_Cobble_Half"),
}
EDGE = [(bh.QUARTZ_SMOOTH, 4), (bh.QUARTZ, 2), (bh.QUARTZ_COBBLE, 2)]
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


def broad_ground(streets, pavers, band, bands, street, x, z):
    t, c = street.coords(x, z)
    away = abs(c + 0.5)
    if away > GUTTER + 1:
        return band(x, 0, z)
    if away > GUTTER:
        return bh.MARBLE_BRICK if one_of(range(9), "gutter", x, 0, z) else "Rock_Marble_Cobble"
    look = PAVING[street.name]
    for mouth, _ in streets.mouths(street):
        r = math.hypot(t + 0.5 - mouth, c + 0.5)
        if r <= CLEAR:
            return BRIGHT if r < 1 else look.pale if r <= 2 else landings.INNER[quarter(x, z)][1] if r <= 3 else look.dark
    laid = bands.get(t)
    if laid and laid[0] is None:
        return look.dark
    stone = laid and laid[0](laid[1], c + 0.5)
    return {"dark": look.dark, "pale": look.pale, "bright": BRIGHT}[stone] if stone else pavers[street.name](t, c + 0.5)


# The bands laid across a way: each (a, u) -> "dark", "pale", "bright" (a glowing stone) or None (the way's own stones), `a`
# the row, -2 to 2, and `u` the way across from the middle line, -3.5 to 3.5.


def round_band(a, u):
    """A round with a glowing heart between two dark rows."""
    r = math.hypot(a, u)
    return "bright" if r < 1 else "pale" if r < 2.2 else "dark" if r < 2.9 or abs(a) == 1 else None


def diamond_band(a, u):
    """A pale diamond as wide as the way in a dark border, a glowing stone at each of its two side points."""
    d = 2 * abs(a) + abs(u) + 0.5
    return "bright" if a == 0 and abs(u) == 3.5 else "pale" if d <= 3 else "dark" if d <= 6 else None


def line_band(a, u):
    """A line down the worn middle, glowing where it starts and ends, crossed by a dark row."""
    if abs(u) < 1:
        return "bright" if abs(a) == 2 else "pale"
    return "dark" if a == 0 or abs(u) < 2 else None


def chevron_band(a, u):
    """An arrowhead with a glowing tip, a dark one close behind it."""
    k = a + 2 - int(abs(u))
    return ("bright" if abs(u) < 1 else "pale") if k == 0 else "dark" if k == 1 else None


def chequer_band(a, u):
    """Three rows of dark and pale stones, two wide, set like a chequer board."""
    return None if abs(a) == 2 else ("dark", "pale")[(int(math.floor(u / 2.0)) + a) % 2]


BANDS = (round_band, diamond_band, line_band, chevron_band, chequer_band)


def bands_across(streets, street):
    """{t: (its band, the row of it)} of the rows laid across the street's way: under each span one of BANDS, never the
    one before it again, and either side of each lot's way in a plain dark row, whose band is None."""
    out = {}
    for lot in streets.hub.lots:
        for side, (_, (nx, nz)) in bh.SIDES.items():
            if lot.id != "Concourse" and side != lot.facing[0]:
                continue
            half = streets.hub.spans[lot.size] // 2 + BAND - 1      # out from the lot, over the band of the street there
            x, z = lot.cx + nx * half, lot.cz + nz * half
            if streets.part(x, z) == ("broad", street) and nx * street.along_x == 0 and nz * (not street.along_x) == 0:
                wide = int(math.ceil(WAY[lot.size][2]))
                middle = street.coords(lot.cx, lot.cz)[0]
                out.update({middle - wide - 1: (None, 0), middle + wide: (None, 0)})
    last = None
    for t in hub_lamps.both_ways(streets, street, hub_lamps.SPANS):
        last = one_of([b for b in BANDS if b is not last], "span-band", t, 0, street.line + street.along_x)
        out.update({t + a: (last, a) for a in range(-2, 3) if t + a not in out})
    return out


def gutter_gaps(streets, street, s):
    """The cells along the street where its gutter on side `s` stays open, with no kerb and no lamp: before the ways in,
    the lanes, the grates, the squares and the ring road."""
    out = set()
    for t in range(streets.hub.lo, streets.hub.hi + 1):
        x, z = street.cell(t, GUTTER if s > 0 else -1 - GUTTER)
        if streets.part(x, z)[0] != "broad" or streets.on_way(x, z) \
                or any(side == s and -MOUTH <= t - mouth < MOUTH for mouth, side in streets.mouths(street)):
            out.add(t)
    return out | {t + k for t, side in grate_places(street) if side == s for k in (0, 1)}


def kerbs(tiles, streets, street):
    """The kerb: half blocks down both gutters, where no lamp stands."""
    for s in (-1, 1):
        gaps = gutter_gaps(streets, street, s)
        for t in range(streets.hub.lo, streets.hub.hi + 1):
            if t not in gaps:
                x, z = street.cell(t, GUTTER if s > 0 else -1 - GUTTER)
                tiles.put(x, 1, z, PAVING[street.name].kerb, over=False)


def street_tiles(info):
    """The streets as Tiles, one prefab to each lot's share of them, with `bays` the bays that stand on them, `lamps` the
    broad streets' lamps (hub_lamps.Stand) and `spans` the marks of the posts' pairs."""
    import hub_quarters    # here, not above: it draws with this module's map and streets
    streets = Streets()
    quarters = hub_quarters.Quarters(streets)
    tiles = bh.Tiles(info, [(lot.id, lot.floor) for lot in streets.hub.lots], "Streets", below=4, above=60)
    band = patches("band", BAND_PAVING, 3)
    pavers = {s.name: worn_way("way-" + s.name, PAVING[s.name].middle, EDGE, PAVING[s.name].mended)
              for s in streets.broad}
    bands = {s.name: bands_across(streets, s) for s in streets.broad}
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
                    block = hub_ring.ground(streets, x, z)
                elif part == "broad":
                    block = broad_ground(streets, pavers, band, bands[what.name], what, x, z)
                else:
                    block = quarters.ground(x, z)
                tiles.put(x, 0, z, block)
    tiles.spans, tiles.streets = [], streets
    tiles.bays = plan_bays(streets)
    tiles.lamps = hub_lamps.plan(sys.modules[__name__], streets, tiles.bays)
    hub_lamps.draw(sys.modules[__name__], tiles, streets, tiles.lamps)
    for street in streets.broad:
        grates(tiles, street)
        kerbs(tiles, streets, street)
        for mouth, s in streets.mouths(street):
            landings.marker(tiles, street, mouth, s)
    for x, z, kind in streets.crossings:
        if kind == "square":
            landings.square(tiles, x, z)
    for bay in tiles.bays:
        draw_bay(tiles, streets, bay)
    draw_sides(tiles, tiles.bays)
    for street in streets.broad:
        hub_lamps.light_floor(sys.modules[__name__], tiles, streets, street, PAVING[street.name], bands[street.name])
        for sign, name in zip((-1, 1), ENDS[street.name]):
            landings.end(tiles, street, sign, name)
    hub_ring.draw(tiles, streets)
    quarters.draw(tiles)
    hub_ring.light_road(tiles, streets)
    mark_ways(tiles, streets, quarters)
    return tiles


# ---------------------------------------------------------------------------------------------------------------
# Along the broad streets


def two_lots(streets, street, t):
    """The names of the lots either side of the broad street at `t`, north or west first."""
    return streets.lot(*street.cell(t, -1)).id, streets.lot(*street.cell(t, 0)).id


def numbered(tiles, thing, lots):
    stem = "Street_%s_%s_%s" % ((thing,) + lots)
    return "%s_%d" % (stem, 1 + sum(name.rsplit("_", 1)[0] == stem for name in tiles.marks))


def grate_places(street):
    """[(t, s)] of the first cell of each grate in the street's gutters."""
    return [(t, one_of((-1, 1), "grate-side", t, 0, street.line)) for n in GRATES for t in (n, mirrored(n))]


def grates(tiles, street):
    for t, s in grate_places(street):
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
    """One draw of the plan, or None when it runs out of kinds."""
    todo = []
    for street in streets.broad:
        lamps_at = hub_lamps.both_ways(streets, street, hub_lamps.SPANS)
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
    drawn = lay_apart([(bay.middle, {name: (weight, bay.middle, trees) for name, (weight, trees) in left.items()})
                       for bay, left in todo], salt, BAY_APART + 2)
    if drawn is None:
        return None
    plan = []
    for n, name, (_, _, trees) in drawn:
        bay = todo[n][0]
        bay.kind, bay.trees = name, trees
        plan.append(bay)
    return sorted(plan, key=lambda b: (min(abs(b.t0), abs(b.t1)), b.street.name, b.s, b.t0))


def lay_apart(places, salt, apart):
    """One draw of what stands at each of `places` [((x, z), {name: (weight, the cell (x, z) it would stand on, ...)})],
    [(the place's number, name, that name's option)]: by weight, the place with the fewest names left to it always next,
    none within `apart` blocks of its like, counted from the cells they stand on; None when a place has no name left."""
    todo, out = [(n, at, dict(left)) for n, (at, left) in enumerate(places)], []
    while todo:
        n, (x, z), left = todo.pop(min(range(len(todo)), key=lambda k: (len(todo[k][2]), k)))
        if not left:
            return None
        name = ck.pick([(name, option[0]) for name, option in left.items()], salt)(x, 0, z)
        out.append((n, name, left[name]))
        ax, az = left[name][1]
        for _, _, rest in todo:
            if name in rest and math.hypot(rest[name][1][0] - ax, rest[name][1][1] - az) < apart:
                del rest[name]
    return out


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


def scene_of(tiles, bay, n):
    """The Scene of `n` cells from the bay's first cell on."""
    t0, t1 = (bay.t0, bay.t0 + n - 1) if bay.street.rightward(bay.s) else (bay.t1 - n + 1, bay.t1)
    f = bay.street.frame(tiles, bay.s, t0, t1)
    x, z = bay.middle
    look = ck.pick(list(zip(QUARTERS, [int(100 * w) for w in leaning(x, z)])), "look")(x, 0, z)
    posts = {l.t for l in tiles.lamps if l.street is bay.street and l.s == bay.s}
    posts |= set(hub_lamps.both_ways(tiles.streets, bay.street, hub_lamps.SPANS))
    return bays.Scene(f, n, look, "bay%d,%d" % (x, z), bay.trees, {i for i in range(n) if bay.along(i) in posts}, fine=True)


def draw_bay(tiles, streets, bay):
    scene = scene_of(tiles, bay, bay.long)
    f = scene.f
    bays.KINDS[bay.kind].draw(scene)
    for i in bay.trees:
        at = f.at(i, 0)
        tiles.mark(numbered(tiles, "Tree", two_lots(streets, bay.street, bay.street.coords(*at)[0])),
                   (at[0], 1, at[1]), f.front, f.box(i - 3, 0, -2, i + 3, bays.CROWN_TOP, 2))


def draw_sides(tiles, plan):
    """The low side of each bay toward its lot, and of the open cells after it: by weight, never the kind of the bay
    before it, nor of one across the street from it."""
    done = []
    for bay in sorted(plan, key=lambda b: (b.street.name, b.s, b.t0)):
        ahead = [b.t0 - bay.t1 - 1 if bay.street.rightward(bay.s) else bay.t0 - b.t1 - 1
                 for b in plan if b.street is bay.street and b.s == bay.s and b is not bay]
        gap = min([g for g in ahead if g >= 0] or [0])
        scene = scene_of(tiles, bay, bay.long + (gap if gap < bays.DEEP + 2 else 0))
        runs = bays.side_runs(scene)
        if not runs:
            continue
        near = {name for b, name in done if b.street is bay.street
                and (b.s == bay.s and min(abs(b.t0 - bay.t1), abs(bay.t0 - b.t1)) < 8
                     or b.s != bay.s and b.t0 <= bay.t1 and bay.t0 <= b.t1)}
        x, z = bay.middle
        lean = leaning(x, z)
        name = ck.pick([(n, int(100 * sum(a * w for a, w in zip(lean, side.weights)))) for n, side in bays.SIDES.items()
                        if n not in near], "side")(x, 0, z)
        bays.SIDES[name].draw(scene, runs)
        done.append((bay, name))


def mark_ways(tiles, streets, quarters):
    """Where players walk the streets: the way into each lot out to the middle of its street, and the walk round it. On
    a broad street that walk is its whole half of the open way, CLEAR cells from the middle line to the gutter, and
    past a corner it runs to the edge of the lot's floor, the middle of the lane there; on the ring road the road; on a
    lane its share of the lane's walk, one box to each stretch of the bend: the first by the walk's own name, the rest
    numbered from _2."""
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
            reach[side] = (HALF - CLEAR + 1, HALF) if part == "broad" else (2, 5) if part == "ring" else (0, LANE_WALK)
            reach[side] = (min(reach[side][0], room), min(reach[side][1], room), part, room)

        def past(side, corner):         # how far the walk along `side` runs past the lot's corner on side `corner`
            _, far, part, room = reach[corner]
            return 0 if part != "lane" else room if reach[side][2] == "broad" else far
        for side, box in (("N", (x0 - past("N", "W"), z0 - reach["N"][1], x1 + past("N", "E"), z0 - reach["N"][0])),
                          ("S", (x0 - past("S", "W"), z1 + reach["S"][0], x1 + past("S", "E"), z1 + reach["S"][1])),
                          ("W", (x0 - reach["W"][1], z0 - past("W", "N"), x0 - reach["W"][0], z1 + past("W", "S"))),
                          ("E", (x1 + reach["E"][0], z0 - past("E", "N"), x1 + reach["E"][1], z1 + past("E", "S")))):
            for k, (ax, az, bx, bz) in enumerate(quarters.walks(lot, side) if reach[side][2] == "lane" else [box], 1):
                tiles.mark("%s%s_Walk_%s%s" % (ck.WAY, lot.id, side, "_%d" % k if k > 1 else ""), (ax, 1, az), side,
                           ((ax, 1, az), (bx, 3, bz)))
