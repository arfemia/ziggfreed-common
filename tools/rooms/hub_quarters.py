"""The four quarters of the hub's corners: the lanes between the small lots and the little square each four lots share.
hub_streets.py draws the ground (`Quarters.ground`) and then calls `Quarters.draw`; run build_hub.py, never this file.

A quarter is one trade's ground: gardens north-west, the builders' yard north-east, the market south-west, the old
temple's ruins and pools south-east. Its four lanes meet in its square. A lane's walk is four or five wide and bends from
side to side (`Lane.bend`), so the ground either side of it is now deep, now narrow. That ground is filled from the walk
outward: lamps on the kerb, what frames each lot's way in (hub_gates.py), then nooks (hub_nooks.py), the largest that fit first, none twice in a quarter until every
one that fits has stood, and between them bare ground with a little growing on it.

To change a quarter's look, edit its line in LOOKS; to change what stands along its lanes, NOOKS in hub_nooks.py; the
piece in its square is its own function below (SQUARES).
"""
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]

import build_hub as bh  # noqa: E402
import hub_bays as bays  # noqa: E402
import hub_gates as gates  # noqa: E402
import hub_nooks as nooks  # noqa: E402
import hub_streets as hs  # noqa: E402
from buildkit import canvas as ck  # noqa: E402
from buildkit import light  # noqa: E402
from buildkit.noise import ease, salted_noise  # noqa: E402
from buildkit.outdoors import worn_way  # noqa: E402
from buildkit.shapes import near_prefab, one_of, patches  # noqa: E402

HALF = 8                # half the strip between two lots, and half a little square
WALK = 2.2              # half a lane's walk, from its own middle line
KERB = 3.2              # ...and half of it with its kerb
BEND = 4.0              # how far a lane's middle line strays from the strip's
STRAY = 3.0             # ...and how far it does at least, somewhere
OVER = 5                # the clear rows under whatever spans a lane or its way into the square: a rider's height
CENTRE = 3              # the little square's open middle reaches this many cells out from its middle cell
CENTRE_TOP = 12         # ...and this high
APART = 26              # the same kind of nook or bay never stands nearer to itself than this
CROWN_TOP = bays.CROWN_TOP
DOOR_LAMPS = {-1: -3, 1: 2}     # by side, the cell from a way in's middle where its lamp stands: just off the way
LAMPS = {True: (22,), False: (4, 13, 22)}   # the other lamps, in cells out from the square, by "has it ways in"

# A quarter's ground, its walk (worn middle, edge, mending), its kerb, what grows wild on it and how thickly (percent),
# its lamp and the block that lamp stands on, and what stands loose at the back of its strip.
LOOKS = {
    "North_West": {
        "ground": [(bh.GRASS, 7), ("Soil_Grass_Deep_Full", 3), (bh.MOSS, 1)],
        "walk": ([(bh.QUARTZ_COBBLE, 3), (bh.QUARTZ_SMOOTH, 2)], [("Soil_Pebbles", 3), (bh.QUARTZ_COBBLE, 2)],
                 [(bh.GRASS, 2), ("Soil_Pathway", 1)]),
        "kerb": [(bh.MARBLE_BRICK, 4), (bh.GRASS, 2)],
        "wild": [("Plant_Grass_Lush_Short", 5), ("Plant_Flower_Bushy_White", 2), ("Plant_Flower_Common_Pink2", 2),
                 ("Plant_Flower_Tall_Violet", 1), ("Plant_Fern", 1)],
        "thick": 34, "lamp": bh.KWEEBEC_LANTERN, "post": "Wood_Goldenwood_Ornate",
        "back": ("Plant_Leaves_Beech", "Plant_Leaves_Oak", "Plant_Bush_Green")},
    "North_East": {
        "ground": [("Soil_Gravel", 4), ("Soil_Pathway", 4), (bh.QUARTZ_COBBLE, 1)],
        "walk": ([(bh.QUARTZ, 3), (bh.QUARTZ_COBBLE, 3)], [("Soil_Quartzite_Gravel", 3), (bh.QUARTZ_COBBLE, 2)],
                 [(bh.IRON_SMOOTH, 1)]),
        "kerb": [("Soil_Gravel", 3), (bh.QUARTZ, 2), ("Soil_Pathway", 2)],
        "wild": [("Rubble_Quartzite", 4), ("Rubble_Quartzite_Medium", 2), ("Plant_Grass_Sharp_Short", 3)],
        "thick": 9, "lamp": bh.GOBLIN_BRAZIER, "post": bh.IRON,
        "back": (bh.QUARTZ, bh.CRATE, bh.IRON_STACK)},
    "South_West": {
        "ground": [("Soil_Pathway", 6), (bh.QUARTZ_COBBLE, 2), ("Soil_Dirt_Dry", 2)],
        "walk": ([(bh.QUARTZ_COBBLE, 4), (bh.QUARTZ, 2)], [("Soil_Pathway", 3), (bh.QUARTZ_COBBLE, 2)],
                 [("Soil_Clay_Cobble_Orange", 1)]),
        "kerb": [("Soil_Clay_Cobble_Orange", 3), ("Soil_Pathway", 2)],
        "wild": [("Plant_Hay_Bundle", 3), ("Plant_Grass_Sharp_Short", 3), ("Plant_Flower_Common_Orange2", 1)],
        "thick": 10, "lamp": "Deco_Lantern", "post": "Wood_Hardwood_Ornate",
        "back": (bh.BARREL, "Furniture_Village_Crate", "Ingredient_Hay")},
    "South_East": {
        "ground": [("Soil_Gravel_Mossy", 4), (bh.GRASS, 3), (bh.MOSS, 3)],
        "walk": ([(bh.MARBLE_BRICK, 2), ("Rock_Marble_Cobble", 3)], [("Rock_Marble_Cobble", 3),
                                                                     ("Rock_Stone_Brick_Mossy", 2)],
                 [(bh.MOSS, 1), ("Soil_Gravel_Mossy", 1)]),
        "kerb": [("Rock_Stone_Brick_Mossy", 2), (bh.MOSS, 2), ("Rock_Marble_Cobble", 1)],
        "wild": [("Plant_Fern", 4), ("Plant_Grass_Lush", 3), ("Plant_Fern_Tall", 1), ("Rubble_Marble", 1),
                 ("Plant_Flower_Common_White", 1)],
        "thick": 32, "lamp": bh.BRAZIER, "post": bh.MARBLE_ORNATE,
        "back": ("Plant_Bush_Lush", "Plant_Fern_Tall", "Rock_Marble_Cobble")},
}
# The glowing stone: under the lamp at a way in or in a square, and let into a walk where the lamps leave it dim.
BRIGHT = "Rock_Crystal_Yellow_Block"
DIM = 7                 # a walked cell under this level, as the crow walks from its lights, has a light set nearer


class Lane(hs.Street):
    """One lane: from the little square (its cell `t` counted by `step` cells out) to the street or the ring road at its
    other end. `lots` are the two it runs between, north or west first, `doors` the middles of the ways into them."""

    def __init__(self, streets, quarter, end, middle):
        along_x = end in "WE"
        hs.Street.__init__(self, "%s/%s" % (quarter, end), along_x, middle[1] if along_x else middle[0])
        self.quarter, self.end = quarter, end
        self.from_, self.out = middle[0] if along_x else middle[1], 1 if end in "ES" else -1
        self.long = next(n for n in range(200) if streets.part(*self.cell(self.t(n), 0))[0] != "lane")
        self.lots = [streets.lot(*self.cell(self.t(0), c)) for c in (-1, 0)]
        self.doors = [lot.cx for lot in self.lots[:1]] if along_x else []
        self.bend = self._bend()

    def t(self, n):
        """The street's `t` of the cell `n` steps out from the square's edge."""
        return self.from_ + HALF + n if self.out > 0 else self.from_ - 1 - HALF - n

    def n(self, t):
        return t - self.from_ - HALF if self.out > 0 else self.from_ - 1 - HALF - t

    def _bend(self):
        """How far the walk's middle strays at each step, 0 at both ends: a low noise, drawn again until it strays at
        least STRAY and never steps aside faster than a walker turns."""
        n = self.long
        for k in range(500):
            salt = "%s/bend%d" % (self.name, k)
            out = [max(-BEND, min(BEND, (salted_noise(i, 0, 8, salt) - 0.5) * 13 * ease(min(i, n - 1 - i) / 7.0)))
                   for i in range(n)]
            if max(map(abs, out)) >= STRAY and all(abs(a - b) <= 0.75 for a, b in zip(out, out[1:])):
                return out
        raise ck.DrawError("the lane %s finds no bend" % self.name)

    def aside(self, n, c):
        """How far the cell `c` across stands from the middle of the walk at step `n`."""
        return c + 0.5 - (self.bend[n] if 0 <= n < self.long else 0.0)

    def walk(self, n):
        """The cells across that the walk covers at step `n`."""
        return [c for c in range(-HALF, HALF) if abs(self.aside(n, c)) <= WALK]

    def way_in(self, door, s):
        """The cells (x, z) of the way into the lot on side `s` whose way in has its middle at `door`: from the walk to
        the lot's edge."""
        return [self.cell(door + u, c) for u in range(-2, 2) for c in range(-HALF, HALF)
                if self.aside(self.n(door + u), c) * s > WALK]

    def kerb(self, n, s):
        """The cell across, on side `s`, of the kerb at step `n`."""
        return next(c for c in (range(HALF) if s > 0 else range(-1, -HALF - 1, -1)) if self.aside(n, c) * s > WALK)

    def room(self, n, s):
        """(the first cell beside the kerb on side `s`, counted from the strip's middle, and how many there are)."""
        first = next((d for d in range(HALF) if self.aside(n, d if s > 0 else -1 - d) * s > KERB), HALF)
        return first, HALF - first


class Quarter:
    """One quarter: its middle, its lanes and what stands where."""

    def __init__(self, streets, name, middle):
        self.streets, self.name, self.middle, self.look = streets, name, middle, LOOKS[name]
        self.lanes = [Lane(streets, name, end, middle) for end in "NWSE"]
        self.paving = worn_way("lane-" + name, *self.look["walk"], half=WALK, slab=3)
        self.kerb = ck.pick(self.look["kerb"], "kerb-" + name)
        self.soil = patches("soil-" + name, self.look["ground"], 4)
        self.taken = set()      # the cells (x, z) of the strips something stands on
        self.placed = []        # [(kind, x, z)] of the nooks
        self.lights = []        # [(x, y, z, level)]

    def lane_at(self, x, z):
        """(lane, step, cell across) of a cell of a lane, or None in the square."""
        for lane in self.lanes:
            t, c = lane.coords(x, z)
            if -HALF <= c < HALF and lane.n(t) >= 0:
                return lane, lane.n(t), c
        return None

    def ground(self, x, z):
        at = self.lane_at(x, z)
        if at is None:
            return self.square_ground(x - self.middle[0], z - self.middle[1], x, z)
        lane, n, c = at
        aside = abs(lane.aside(n, c))
        if aside <= WALK:
            return self.paving(lane.t(n), lane.aside(n, c))
        if self.streets.on_way(x, z):
            return bh.QUARTZ_COBBLE if one_of(range(4), "way", x, 0, z) else bh.QUARTZ_SMOOTH
        return self.kerb(x, 0, z) if aside <= KERB else self.soil(x, 0, z)

    def square_ground(self, u, v, x, z):
        """The round paving of the little square, in cells from its middle's south-east one; the lanes run on into it."""
        r = math.hypot(u + 0.5, v + 0.5)
        found = PAVINGS[self.name](u, v, r, x, z)
        if found:
            return found
        if min(abs(u + 0.5), abs(v + 0.5)) <= WALK:
            return self.paving(x if abs(u) > abs(v) else z, min(u + 0.5, v + 0.5, key=abs))
        return self.soil(x, 0, z)

    # -----------------------------------------------------------------------------------------------------------
    # Drawing

    def draw(self, tiles):
        SQUARES[self.name](Square(self, tiles))
        cx, cz = self.middle
        for a, b in CORNERS:        # four glowing stones round the middle, so what stands on it never puts it in the dark
            self.shine(tiles, cx + corner_cell(a, 2), 0, cz + corner_cell(b, 2), BRIGHT)
        tiles.mark("Quarter_Square_" + self.name, (cx, 1, cz), "S" if cz < 0 else "N",
                   ((cx - CENTRE, 1, cz - CENTRE), (cx + CENTRE, CENTRE_TOP, cz + CENTRE)))
        for lane in self.lanes:
            self.lamps(tiles, lane)
            self.gates(tiles, lane)
            self.glow(tiles, lane)
        self.overhead(tiles)
        # A tree on every lane first, where there is most room for it, then the rest by turns, the largest first.
        for lane in self.lanes:
            self.tree(tiles, lane)
        for lane in self.lanes:
            for s in (-1, 1):
                self.fill(tiles, lane, s)
        self.wild(tiles)

    def lamp(self, tiles, x, z, pillar=(None,)):
        """The quarter's lamp on its `pillar`, the blocks from the ground up, None the quarter's own post. A glowing stone
        in it makes the lamp a bright one. Returns its top row."""
        for y, block in enumerate(pillar, 1):
            if block == BRIGHT:
                self.shine(tiles, x, y, z, block)
            else:
                tiles.put(x, y, z, block or self.look["post"])
        self.shine(tiles, x, len(pillar) + 1, z, self.look["lamp"])
        return len(pillar) + 1

    def shine(self, tiles, x, y, z, block):
        tiles.put(x, y, z, block)
        self.lights.append((x, y, z, max(light.look(tiles.canvases[0].info, block)[1])))

    def dim(self, cells):
        """Does a cell (x, z) of `cells` lie under DIM, each light losing a level a step?"""
        return min(max(level - abs(x - a) - abs(z - b) - abs(y - 1) for a, y, b, level in self.lights)
                   for x, z in cells) < DIM

    def gates(self, tiles, lane):
        """What frames each way in off the lane, on the lane's own ground against the lot: the tall piece across from the
        kerb's bright lamp, with a lamp of its own where that one leaves the way dim, so the way is lit whatever the lot
        holds, and the low piece on the lamp's side unless the lamp stands right there. A glowing stone lies in the way at
        the lot's edge, and on a long way one more halfway to the walk, so the way in draws the eye off the lane."""
        for door in lane.doors:
            for s, lot in zip((-1, 1), lane.lots):
                kind, front = gates.gate_of(lot), lane.side(s)
                lit = self.dim(lane.way_in(door, s))        # by the lamps alone, before its stones are laid
                deep = len(lane.way_in(door, s)) // 4
                for out in (0, 4)[:1 if deep < 6 else 2]:
                    x, z = lane.cell(door + one_of((-1, 0), "door-stone", door, s, out), HALF - 1 - out if s > 0 else out - HALF)
                    self.shine(tiles, x, 0, z, BRIGHT)
                beside = 1 if DOOR_LAMPS[s] > 0 else -1
                for e, draw in ((-beside, kind.tall), (beside, kind.low)):
                    def at(a, b, e=e):
                        return lane.cell(door + (2 + a if e > 0 else -3 - a), HALF - 1 - b if s > 0 else b - HALF)
                    cells = {at(a, b) for a in (0, 1) for b in (0, 1)}
                    if cells & self.taken:
                        continue
                    draw(gates.Side(tiles, at, front, lane.along_x, lit and draw is kind.tall,
                                    lambda x, y, z: self.shine(tiles, x, y, z, self.look["lamp"])), kind.post)
                    self.taken |= cells
                    if draw is kind.tall:
                        x, z = at(0, 0)
                        tiles.mark("Quarter_Door_" + lot.id, (x, 1, z), front, ((x, 1, z), (x, 2, z)))

    def glow(self, tiles, lane):
        """A glowing stone let into the middle of the walk wherever its lamps, 10 to 14 steps apart, leave it dim."""
        for n in range(lane.long):
            if self.dim([lane.cell(lane.t(n), c) for c in lane.walk(n)]):
                at = min(n + 3, lane.long - 1)
                across = lane.walk(at)
                x, z = lane.cell(lane.t(at), across[len(across) // 2])
                self.shine(tiles, x, 0, z, BRIGHT)

    def lamps(self, tiles, lane):
        """A bright lamp at each way in, others where LAMPS says, side about."""
        places = [(lane.n(door + DOOR_LAMPS[s]), s, gates.pillar(lot, BRIGHT)) for door in lane.doors
                  for s, lot in zip((-1, 1), lane.lots)]
        turn = one_of((-1, 1), "lamp-side", lane.line, 0, lane.from_ + lane.out)
        places += [(n, turn * (-1) ** k, (None,)) for k, n in enumerate(LAMPS[bool(lane.doors)])]
        for number, (n, s, pillar) in enumerate(sorted(places, key=lambda place: place[:2]), 1):
            x, z, front = self.lamp_place(lane, n, s)
            top = self.lamp(tiles, x, z, pillar)
            self.taken.add((x, z))
            tiles.mark("Street_Lamp_%s_%s_%d" % (lane.lots[0].id, lane.lots[1].id, number), (x, 1, z), front,
                       ((x, 1, z), (x, top, z)))
            step = ck.NORMAL[front]
            self.taken.add((x + step[0], z + step[1]))

    def lamp_place(self, lane, n, s):
        """(x, z, front) of the lamp at step `n` on side `s`: on the kerb, or a cell behind it, seen along the lane from
        ground nobody walks, where a season may stand something at its foot."""
        for c in range(lane.kerb(n, s), HALF * s, s):
            for d in (1, -1):
                x, z = lane.cell(lane.t(n + d), c)
                if 0 <= n + d < lane.long and abs(lane.aside(n + d, c)) > WALK and not self.streets.on_way(x, z):
                    there = lane.cell(lane.t(n), c)
                    step = (x - there[0], z - there[1])
                    return there + (next(side for side, way in ck.NORMAL.items() if way == step),)
        raise ck.DrawError("the lane %s has no place for a lamp at step %d" % (lane.name, n))

    def overhead(self, tiles):
        """The one thing that spans a lane of this quarter, its feet on both kerbs, OVER rows of air under it."""
        end, n = nooks.OVERHEADS[self.name][:2]
        span = Span(self, tiles, self.lanes["NWSE".index(end)], n)
        nooks.OVERHEADS[self.name][2](span)
        span.check()
        xs, zs = zip(*span.hung)
        tiles.mark("Quarter_Span_" + self.name, span.lane.cell(span.lane.t(n), 0)[:1] + (OVER + 1,)
                   + span.lane.cell(span.lane.t(n), 0)[1:], "S" if span.lane.along_x else "E",
                   ((min(xs), OVER + 1, min(zs)), (max(xs), CENTRE_TOP, max(zs))))

    def open_from(self, lane, s, n):
        """The room beside the kerb at step `n` on side `s`: (its first cell from the middle, how many), none on a way
        in, beside one, or where something stands."""
        if not 0 <= n < lane.long:
            return HALF, 0
        first, deep = lane.room(n, s)
        for k in (-1, 0, 1):
            if self.streets.on_way(*lane.cell(lane.t(n + k), HALF - 1 if s > 0 else -HALF)):
                return HALF, 0
        for d in range(first, HALF):
            if lane.cell(lane.t(n), d if s > 0 else -1 - d) in self.taken:
                return HALF, 0
        return first, deep

    def fits(self, lane, s, n, long, deep):
        """The first row, from the strip's middle, of a nook `long` by `deep` beside the walk from step `n`, or None."""
        rooms = [self.open_from(lane, s, k) for k in range(n, n + long)]
        first = max(a for a, _ in rooms)
        return first if first + deep <= HALF else None

    def stand(self, tiles, lane, s, n, long, name):
        kind = nooks.NOOKS[name]
        first = self.fits(lane, s, n, long, kind.deep)
        t0, t1 = sorted((lane.t(n), lane.t(n + long - 1)))
        f = lane.frame(tiles, s, t0, t1, first)
        salt = "%s/%d/%d" % (lane.name, s, n)
        trees = ()
        if kind.trees:
            trees = (one_of(range(3, long - 3), salt + "/tree", 0, 0, 0),)
        scene = bays.Scene(f, long, self.name, salt, trees)
        scene.deep = kind.deep
        kind.draw(scene)
        for i in range(long):
            for j in range(kind.deep):
                self.taken.add(f.at(i, j))
        x, z = f.at(long // 2)
        self.placed.append((name, x, z))
        for i in trees:
            at = f.at(i, 0)
            tiles.mark("Street_Tree_%s_%s_1" % (lane.lots[0].id, lane.lots[1].id), (at[0], 1, at[1]), f.front,
                       f.box(i - 3, 0, -2, i + 3, CROWN_TOP, 2))

    def far_enough(self, tiles, name, x, z):
        same = [(a, b) for kind, a, b in self.placed if kind == name]
        same += [bay.middle for bay in tiles.bays if bay.kind == name]
        return all(math.hypot(a - x, b - z) >= APART for a, b in same)

    def tree(self, tiles, lane):
        """The lane's one tree, in the widest room for it, away from the square and the crossing."""
        kind = nooks.NOOKS[nooks.TREE]
        best = []
        for s in (-1, 1):
            for n in range(1, lane.long - kind.least):
                first = self.fits(lane, s, n, kind.least, kind.deep)
                if first is not None:
                    best.append((abs(n + kind.least // 2 - lane.long * 0.6) - 1.5 * (HALF - first), n, s))
        if not best:
            raise ck.DrawError("the lane %s has no room for its tree" % lane.name)
        _, n, s = min(best)
        self.stand(tiles, lane, s, n, kind.least, nooks.TREE)

    def fill(self, tiles, lane, s):
        """The nooks of one side of a lane: from the square outward, at each open step the largest that fits there and
        has stood here least, then a gap of bare ground."""
        n = 1
        while n < lane.long:
            options = []
            for name, kind in nooks.NOOKS.items():
                if self.name not in kind.quarters or name == nooks.TREE:
                    continue
                for long in range(kind.most, kind.least - 1, -1):
                    if self.fits(lane, s, n, long, kind.deep) is not None:
                        x, z = lane.cell(lane.t(n + long // 2), 4 * s)
                        if self.far_enough(tiles, name, x, z):
                            stood = sum(k == name for k, _, _ in self.placed)
                            luck = one_of(range(12), "%s/%s/%d" % (lane.name, name, s), n, 0, 0)
                            options.append((stood * 100 - long * kind.deep - luck, name, long))
                        break
            if not options:
                n += 1
                continue
            _, name, long = min(options)
            self.stand(tiles, lane, s, n, long, name)
            n += long + 1 + one_of((0, 1, 1, 2), "gap", lane.t(n), s, lane.line)

    def wild(self, tiles):
        """What grows and lies on the ground nothing stands on: loose things in clumps along the lots' edge behind the
        nooks, wild growth in drifts elsewhere, most of the ground left bare."""
        roots, look = bh.prefab_roots(), self.look
        grows = ck.pick(look["wild"], "wild-" + self.name)
        for lane in self.lanes:
            for n in range(lane.long):
                for c in range(-HALF, HALF):
                    x, z = lane.cell(lane.t(n), c)
                    if abs(lane.aside(n, c)) <= KERB or (x, z) in self.taken or self.streets.on_way(x, z) \
                            or tiles.get(x, 1, z) is not None or near_prefab(tiles, roots, x, z, 0):
                        continue
                    edge = min(c + HALF, HALF - 1 - c)
                    clump = salted_noise(x, z, 3, "clump-" + self.name)
                    beside_way = any(self.streets.on_way(x + a, z + b) for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1)))
                    if edge == 0 and clump > 0.56 and not beside_way:
                        block = one_of(look["back"], "back", x // 2, 0, z // 2)
                        tiles.put(x, 1, z, block)
                    elif one_of(range(100), "grow", x, 1, z) < look["thick"] * 2 * clump:
                        tiles.put(x, 1, z, grows(x, 1, z))


class Span:
    """What spans a lane, drawn across it: `u` counts from kerb to kerb (0 and `last` the cells of the feet), `k` along
    the lane."""

    clear = OVER

    def __init__(self, quarter, tiles, lane, n):
        self.quarter, self.tiles, self.lane, self.at_n = quarter, tiles, lane, n
        self.look = quarter.look
        self.hung = {}          # the lowest row drawn over each column but the feet

    def feet(self, k):
        n = self.at_n + k
        return self.lane.kerb(n, -1), self.lane.kerb(n, 1)

    def put(self, k, y, c, block, rotation=0):
        x, z = self.lane.cell(self.lane.t(self.at_n + k), c)
        if y == 1:
            if (x, z) in self.quarter.taken:
                raise ck.DrawError("what spans the lane %s stands on a lamp at step %d: move it in hub_nooks.OVERHEADS"
                                   % (self.lane.name, self.at_n + k))
            self.quarter.taken.add((x, z))
        self.hung[x, z] = min(y, self.hung.get((x, z), y))
        self.tiles.put(x, y, z, block, rotation)

    def check(self):
        """Nothing hangs over the walk where a rider's head is."""
        walk = {self.lane.cell(self.lane.t(n), c) for n in range(self.lane.long) for c in self.lane.walk(n)}
        low = sorted(c for c, y in self.hung.items() if c in walk and y <= OVER)
        if low:
            raise ck.DrawError("what spans the lane %s hangs lower than %d clear rows at %s" % (self.lane.name, OVER, low[0]))

    def across(self, k, y, block, c0=None, c1=None):
        """A beam or a pipe laid across the lane at step `k`."""
        a, b = self.feet(k)
        for c in range(a if c0 is None else c0, (b if c1 is None else c1) + 1):
            self.put(k, y, c, block, ck.LYING + (0 if self.lane.along_x else 1))

    def along(self, k0, k1, y, c, block):
        for k in range(k0, k1 + 1):
            self.put(k, y, c, block, ck.LYING + (1 if self.lane.along_x else 0))

    def one(self, options, tag, k, c):
        return one_of(tuple(options), "span-%s/%s" % (self.lane.name, tag), k, 0, c)

    def wall_turn(self):
        """The turn of a rail or a cloth that runs across the lane."""
        return 1 if self.lane.along_x else 0


# ---------------------------------------------------------------------------------------------------------------
# The little squares: `u` cells east and `v` south of the middle (0 the first), from -8 to 7 both ways. The lanes come in
# at the middle of each side; the open middle reaches CENTRE cells out, and one more cell round it stays free to walk, so
# what stands here stands in the corners, 5 to 7 and -8 to -6.


def paving_gardens(u, v, r, x, z):
    if r < 1.2:
        return bh.MARBLE_ORNATE
    if r < 4.4:     # petals: eight pale leaves between grey ones
        turn = (math.atan2(v + 0.5, u + 0.5) / math.pi * 4 + 0.5) % 2
        return bh.CHALK if turn < 1 else bh.QUARTZ_SMOOTH
    if r < 5.3:
        return bh.MARBLE_BRICK
    return bh.QUARTZ_COBBLE if r < 6.0 and one_of(range(5), "gardens", x, 0, z) else None


def paving_yard(u, v, r, x, z):
    """Laid slab by slab from the north-west: done there, bedded in sand across the middle's far edge, bare beyond, the
    courses still to come chalked out on sand and gravel."""
    if r > 7.4:
        return None
    done = 7.0 - (u + v) * 0.9 + (salted_noise(x, z, 3, "laid") - 0.5) * 4
    if done > 2 or r < 4.4:
        return bh.QUARTZ_DECO if 3.4 <= r < 4.4 else bh.QUARTZ if (u // 2 + v // 2) % 2 else bh.QUARTZ_SMOOTH
    if u % 4 == 0 or v % 4 == 0:
        return bh.CHALK
    return "Soil_Sand" if done > -1.5 else "Soil_Gravel"


def paving_market(u, v, r, x, z):
    if r > 7.4:
        return None
    if r < 1.2 or 3.6 <= r < 4.5:
        return "Soil_Clay_Cobble_Orange"
    if r < 3.6:
        return bh.QUARTZ_SMOOTH if (u + v) % 2 else bh.QUARTZ
    return bh.QUARTZ_COBBLE if one_of(range(6), "market", x, 0, z) else "Soil_Pathway"


def paving_ruins(u, v, r, x, z):
    """An old round floor of the temple's, its rings of pale marble broken by moss toward the edge."""
    if r > 7.4:
        return None
    if r > 4.4 and salted_noise(x, z, 2, "ruin-floor") > 0.62:
        return bh.MOSS
    return bh.MARBLE_ORNATE if r < 1.2 else bh.MARBLE if int(r) % 2 else bh.MARBLE_BRICK if r < 5 else "Rock_Marble_Cobble"


PAVINGS = {"North_West": paving_gardens, "North_East": paving_yard, "South_West": paving_market,
           "South_East": paving_ruins}


class Square:
    """The little square being drawn, in its own cells."""

    def __init__(self, quarter, tiles):
        self.quarter, self.tiles, (self.cx, self.cz) = quarter, tiles, quarter.middle
        self.lamps = 0

    def put(self, u, y, v, block, rotation=0, over=True):
        self.tiles.put(self.cx + u, y, self.cz + v, block, rotation, over)

    def get(self, u, y, v):
        return self.tiles.get(self.cx + u, y, self.cz + v)

    def column(self, u, v, y0, y1, block):
        for y in range(y0, y1 + 1):
            self.put(u, y, v, block)

    def fill(self, u0, y0, v0, u1, y1, v1, block):
        for y in range(y0, y1 + 1):
            for v in range(v0, v1 + 1):
                for u in range(u0, u1 + 1):
                    b = block(u, y, v) if callable(block) else block
                    if b:
                        self.put(u, y, v, b)

    def pour(self, u, y, v):
        self.tiles.pour(self.cx + u, y, self.cz + v)

    def one(self, options, tag, u, v):
        return one_of(tuple(options), "square-%s/%s" % (self.quarter.name, tag), u, 0, v)

    def lamp(self, u, v):
        self.lamps += 1
        top = self.quarter.lamp(self.tiles, self.cx + u, self.cz + v, (None, BRIGHT))
        self.tiles.mark("Quarter_Lamp_%s_%d" % (self.quarter.name, self.lamps), (self.cx + u, 1, self.cz + v),
                        "S" if v < 0 else "N", ((self.cx + u, 1, self.cz + v), (self.cx + u, top, self.cz + v)))


CORNERS = ((-1, -1), (1, -1), (-1, 1), (1, 1))


def corner_cell(sign, k):
    """The cell `k` cells out from the square's middle toward `sign`: 0 is the first either way."""
    return k if sign > 0 else -1 - k


def pergola(q):
    """The gardens': a ring of posts with a leafed trellis over it and beds under it, open in one corner, where a sundial
    stands in the light."""
    posts = {(corner_cell(a, 6), corner_cell(b, 2)) for a, b in CORNERS}
    posts |= {(v, u) for u, v in posts}
    leaf, bloom = "Plant_Leaves_Beech", "Plant_Leaves_Wisteria_Wild"
    for u, v in sorted(posts):
        q.put(u, 1, v, bh.MARBLE_BRICK)
        q.column(u, v, 2, OVER, "Wood_Goldenwood_Beam")
    top = OVER + 1
    for u in range(-8, 8):
        for v in range(-8, 8):
            r, sunny = math.hypot(u + 0.5, v + 0.5), u > 2 and v > 2
            if not 5.7 <= r < 7.75 or sunny:
                continue
            if (u, v) in posts:
                q.put(u, top, v, "Wood_Goldenwood_Ornate")
                continue
            roll = q.one(range(10), "leaf", u, v)
            lane = min(abs(u + 0.5), abs(v + 0.5)) < 2.4
            if lane and (u in (6, -7) or v in (6, -7)):
                q.put(u, top, v, "Wood_Goldenwood_Planks")      # the rafter from post to post over a lane's mouth
            else:
                q.put(u, top, v, bloom if q.one(range(3), "bloom", u // 2, v // 2) == 0 else leaf)
            if roll < 3:
                q.put(u, top + 1, v, leaf)
            if roll > 5 and not lane:
                q.put(u, top - 1, v, bloom)
    # Under it three beds, each its own colour, with a stone rim to sit on.
    for (a, b), (one, two) in zip(CORNERS, bays.BEDS["North_West"]):
        if (a, b) == (1, 1):
            continue
        for k in (5, 6, 7):
            for m in (5, 6, 7):
                u, v = corner_cell(a, k), corner_cell(b, m)
                if k == 7 and m == 7:
                    q.put(u, 1, v, leaf)
                    q.put(u, 2, v, leaf)
                elif min(k, m) == 5:
                    if (k, m) != (5, 5):
                        q.put(u, 1, v, "Rock_Marble_Brick_Half")
                else:
                    q.put(u, 0, v, bh.GRASS)
                    q.put(u, 1, v, one if (k + m) % 2 else two)
    # The sundial: a round table of pale stone, its hand a wedge that rises to the south.
    for u in (5, 6, 7):
        for v in (5, 6, 7):
            q.put(u, 1, v, bh.CHALK if (u, v) == (6, 6) or (u + v) % 2 else bh.MARBLE_ORNATE)
    q.put(6, 2, 6, "Rock_Quartzite_Brick_Stairs", ck.facing("N"))
    q.put(6, 2, 7, bh.QUARTZ_DECO)
    q.put(6, 3, 7, "Rock_Quartzite_Brick_Stairs", ck.facing("N"))
    q.lamp(4, 7)
    q.lamp(-5, -8)


def crane(q):
    """The builders': the goblins' crane, its jib right across the square, a cut block on its chain over paving they have
    half laid; at the mast's foot the racks with their tools."""
    iron = bh.IRON
    q.fill(-8, 1, 6, -7, 1, 7, bh.IRON_ORNATE)
    for y in range(2, 11):
        q.put(-8, y, 7, iron)
        q.put(-7, y, 6, iron)
        q.put(-8 if y % 2 else -7, y, 6 if y % 2 else 7, bh.IRON_PLATFORM)
    q.fill(-8, 11, 6, -7, 11, 7, iron)
    for u in range(-6, 8):
        q.put(u, 11, 6, bh.IRON_HALF if u < 7 else bh.IRON_ORNATE)
        if u < 5 and u % 2 == 0:
            q.put(u, 12, 6, bh.IRON_FENCE)
        elif u < 5:
            q.put(u, 12, 6, bh.IRON_HALF)
    q.fill(-8, 12, 6, -7, 12, 7, bh.IRON_ORNATE)
    q.column(6, 6, 7, 10, bh.IRON_CHAINS)
    q.fill(5, 5, 6, 6, 6, 6, lambda u, y, v: bh.QUARTZ if y == 5 else bh.QUARTZ_DECO)
    # The bed it is bound for: sand, slabs down on one half of it, the rest stacked beside.
    for u in (5, 6, 7):
        for v in (5, 6, 7):
            q.put(u, 0, v, "Soil_Sand")
            if u + v > 12:
                q.put(u, 1, v, bh.QUARTZ_HALF)
    # Racks: tools' handles and hooks in a frame, a pail, a stack of rods.
    for u in (-6, -5):
        q.put(u, 1, 7, "Wood_Deadwood_Fence")
        q.put(u, 2, 7, "Wood_Deadwood_Fence")
    q.put(-8, 1, 5, bh.IRON_STACK)
    q.put(-8, 2, 5, bh.IRON_STACK)
    q.put(-7, 1, 5, "Deco_Bucket")
    q.put(-6, 1, 6, bh.SCRAP, ck.facing("N"))
    # The two north corners: cut stone in courses, and sawn planks under an iron sheet.
    q.fill(-8, 1, -8, -6, 1, -6, lambda u, y, v: bh.QUARTZ if (u, v) != (-6, -6) else None)
    q.fill(-8, 2, -8, -7, 2, -7, lambda u, y, v: bh.QUARTZ_SMOOTH if (u, v) != (-7, -7) else bh.QUARTZ_HALF)
    q.put(-6, 1, -6, "Rubble_Quartzite_Medium")
    for y in (1, 2):
        q.fill(5, y, -8, 7, y, -7, "Wood_Goldenwood_Planks" if y == 1 else "Wood_Goldenwood_Planks_Half")
    q.put(7, 1, -6, bh.CRATE, ck.facing("S"))
    yard_stock(q)
    q.lamp(5, -6)
    q.lamp(-6, 5)


def yard_stock(q):
    """What the builders have left about the square's edges, between its corners and the lanes."""
    # Dressed blocks laid down in a course on the paving, the next begun on it.
    q.fill(-5, 1, -8, -3, 1, -7, lambda u, y, v: bh.QUARTZ_SMOOTH if v == -8 or u != -4 else bh.QUARTZ_HALF)
    q.put(-5, 2, -8, bh.QUARTZ_DECO)
    q.put(-4, 2, -8, bh.QUARTZ_SMOOTH)
    q.put(-3, 2, -8, bh.QUARTZ_HALF)
    q.put(-5, 2, -7, bh.QUARTZ_HALF)
    # A barrow of sand, its wheel to the middle, a pail and a heap beside it.
    q.put(5, 1, -4, nooks.WAGON_WHEELS)
    q.put(6, 1, -4, "Wood_Hardwood_Planks")
    q.put(6, 2, -4, "Soil_Gravel_Sand_Half")
    q.put(7, 1, -4, "Wood_Deadwood_Fence")
    q.put(7, 1, -3, "Soil_Sand")
    q.put(7, 1, -5, "Deco_Bucket")
    # Drain pipes on the ground, one more on top, iron for their bands.
    for v in (-5, -4, -3):
        for u in (-8, -7):
            q.put(u, 1, v, bh.PIPE, ck.LYING)
    for v in (-5, -4):
        q.put(-8, 2, v, bh.PIPE, ck.LYING)
    q.put(-6, 1, -5, bh.IRON_STACK)
    # The masons' table over the plan, a stool drawn up, a candle on it.
    q.put(-8, 1, 3, "Wood_Deadwood_Planks")
    q.put(-7, 1, 3, "Wood_Deadwood_Planks")
    q.put(-8, 2, 3, bh.GOBLIN_CANDLE)
    q.put(-7, 2, 3, "Deco_Scroll")
    q.put(-6, 1, 3, bh.GOBLIN_STOOL)
    # Slabs by the bed they are bound for, two courses and a loose one.
    q.fill(3, 1, 7, 4, 1, 7, bh.QUARTZ_SMOOTH)
    q.put(4, 2, 7, bh.QUARTZ)
    q.put(3, 2, 7, bh.QUARTZ_HALF)
    q.put(3, 1, 6, bh.SACK)
    q.put(7, 1, 3, bh.QUARTZ_DECO)
    q.put(7, 1, 4, bh.QUARTZ_DECO)
    q.put(7, 2, 4, bh.QUARTZ_HALF)
    q.put(6, 1, 4, "Rubble_Quartzite_Medium")


def market_cross(q):
    """The market's: the cross where goods are weighed, four posts under a peaked cloth, a balance hung from its middle
    beam, baskets about it."""
    posts = ((4, -8), (7, -8), (4, -5), (7, -5))
    for u, v in posts:
        q.put(u, 1, v, bh.QUARTZ_PILLAR_BASE)
        q.column(u, v, 2, 4, "Wood_Hardwood_Beam")
    cloth = ("Cloth_Roof_Red", "Cloth_Roof_White")
    for u in range(4, 8):
        for v in range(-8, -4):
            q.put(u, 0, v, "Wood_Hardwood_Planks" if (u + v) % 3 else bh.QUARTZ_SMOOTH)
            if u in (5, 6) and v in (-7, -6):
                q.put(u, 6, v, cloth[u % 2], ck.facing("N" if v == -7 else "S"))
                continue
            side = "N" if v == -8 else "S" if v == -5 else "W" if u == 4 else "E"
            q.put(u, 5, v, cloth[(u if side in "NS" else v) % 2], ck.facing(side))
    for v in (-7, -6):          # the middle beam, a full block let into it for what hangs there
        for u in range(5, 7):
            q.put(u, 5, v, "Wood_Hardwood_Ornate" if v == -6 else "Wood_Hardwood_Planks")
    q.put(5, 7, -7, "Wood_Hardwood_Ornate")
    q.put(5, 8, -7, "Wood_Hardwood_Beam")
    q.put(5, 9, -7, "Cloth_Block_Wool_Red")
    q.put(6, 9, -7, "Cloth_Block_Wool_Red_Half")
    for u, foot in ((5, 3), (6, 4)):        # the balance: a pan on each chain, the goods' side down
        for y in range(foot, 5):
            q.put(u, y, -6, "Deco_Iron_Chain_Small")
        q.put(u, foot - 1, -6, "Wood_Hardwood_Planks_Half", ck.RAISED)
    q.put(6, 1, -8, "Furniture_Village_Counter", ck.facing("S"))
    q.put(6, 2, -8, "Halloween_Basket_Straw")
    q.put(5, 2, -8, "Plant_Crop_Tomato_Item")
    # Three corners of goods, each its own.
    for u, v, y, block in (
            (-8, -8, 1, bh.BARREL), (-7, -8, 1, bh.BARREL), (-8, -7, 1, "Furniture_Village_Crate"),
            (-8, -7, 2, "Plant_Crop_Lettuce_Item"), (-8, -8, 2, "Halloween_Basket_Straw"), (-6, -7, 1, bh.SACK),
            (-8, 7, 1, "Ingredient_Hay"), (-7, 7, 1, "Ingredient_Hay"), (-8, 6, 1, "Ingredient_Hay"),
            (-8, 7, 2, "Ingredient_Hay"), (-7, 6, 1, "Plant_Crop_Pumpkin_Item"), (-6, 7, 1, "Plant_Crop_Pumpkin_Item"),
            (-7, 5, 1, "Plant_Hay_Bundle"),
            (7, 7, 1, "Furniture_Village_Crate"), (6, 7, 1, "Furniture_Village_Crate"),
            (7, 6, 1, "Furniture_Village_Crate"), (7, 7, 2, "Furniture_Village_Crate"),
            (6, 7, 2, "Plant_Crop_Onion_Item"), (7, 6, 2, "Plant_Crop_Carrot_Item"), (6, 6, 1, "Halloween_Basket_Straw")):
        q.put(u, y, v, block)
    q.lamp(5, 5)
    q.lamp(-6, -6)


def still_pool(q):
    """The ruins': what is left of a round court, its columns broken off at every height, still water lying in the sunk
    ring inside them, moss over the stones, the old floor dry in the middle."""
    wet = set()
    for a, b in CORNERS:
        for k in range(3, 7):
            for m in range(3, 7):
                if max(k, m) >= 5 and k + m <= 11:
                    wet.add((corner_cell(a, k), corner_cell(b, m)))
    for u, v in sorted(wet):
        q.put(u, -1, v, "Soil_Clay_Smooth_Cyan")
        q.pour(u, 0, v)
        for du, dv in ((1, 0), (-1, 0), (0, 1), (0, -1)):
            c = (u + du, v + dv)
            if c not in wet:
                q.put(c[0], 0, c[1], q.one((bh.MARBLE_BRICK, "Rock_Marble_Cobble", "Rock_Stone_Brick_Mossy"), "rim", *c))
    heights = iter((5, 2, 3, 1, 6, 4, 2, 5, 3, 1, 4, 2))
    for a, b in CORNERS:
        for k, m in ((7, 3), (6, 6), (3, 7)):
            u, v = corner_cell(a, k), corner_cell(b, m)
            high = next(heights)
            if (k, m) == (6, 6) and a != b:     # two of the four corner columns hold the lamps
                q.lamp(u, v)
                continue
            q.put(u, 0, v, bh.MARBLE_BRICK)
            q.put(u, 1, v, bh.MARBLE_PILLAR_BASE)
            q.column(u, v, 2, high, bh.MARBLE_PILLAR)
            if high >= 5:
                q.put(u, high + 1, v, bh.MARBLE_ORNATE)
            elif high > 1:
                q.put(u, high + 1, v, q.one((bh.MOSS_RUG, "Rock_Marble_Cobble_Half", bh.MOSS_RUG), "top", u, v))
        # The corner behind them, given back to the moss.
        for k, m in ((7, 6), (6, 7), (7, 7), (7, 5), (5, 7)):
            u, v = corner_cell(a, k), corner_cell(b, m)
            q.put(u, 0, v, bh.MOSS)
            q.put(u, 1, v, q.one(("Plant_Fern", "Plant_Fern_Tall", "Rock_Marble_Cobble", "Plant_Bush_Lush", bh.MOSS_RUG),
                                 "corner", u, v))
    for a, b in ((-1, -1), (1, 1)):             # motes adrift over the moss behind two of them
        q.put(corner_cell(a, 7), 2, corner_cell(b, 7), "VFX_Dungeon_Goblin_Temple_Motes")


SQUARES = {"North_West": pergola, "North_East": crane, "South_West": market_cross, "South_East": still_pool}


class Quarters:
    """All four, over the streets' map."""

    def __init__(self, streets):
        middles = sorted((x, z) for x, z, kind in streets.crossings if kind == "green")
        self.all = [Quarter(streets, hs.quarter(x, z), (x, z)) for x, z in middles]
        self.streets = streets

    def at(self, x, z):
        return next(q for q in self.all if (q.middle[0] > 0) == (x >= 0) and (q.middle[1] > 0) == (z >= 0))

    def ground(self, x, z):
        return self.at(x, z).ground(x, z)

    def draw(self, tiles):
        for quarter in self.all:
            quarter.draw(tiles)

    def walks(self, lot, side):
        """[(x0, z0, x1, z1)] of the walk of the lane on `side` of `lot`, on that lot's own share of the ground: a box to
        each stretch as wide, so a bend never makes one cover the ground beside it."""
        quarter = self.at(lot.cx, lot.cz)
        lane = next(l for l in quarter.lanes if lot in l.lots
                    and l.end == ("N" if lot.cz < quarter.middle[1] else "S") * (side in "WE")
                    + ("W" if lot.cx < quarter.middle[0] else "E") * (side in "NS"))
        mine = range(-HALF, 0) if lot is lane.lots[0] else range(HALF)
        runs = []
        for n in range(lane.long):
            cells = [c for c in lane.walk(n) if c in mine]
            if not cells:
                continue
            if runs and runs[-1][1] == n - 1 and runs[-1][2:] == [cells[0], cells[-1]]:
                runs[-1][1] = n
            else:
                runs.append([n, n, cells[0], cells[-1]])
        out = []
        for n0, n1, c0, c1 in runs:
            (ax, az), (bx, bz) = lane.cell(lane.t(n0), c0), lane.cell(lane.t(n1), c1)
            out.append((min(ax, bx), min(az, bz), max(ax, bx), max(az, bz)))
        return out
