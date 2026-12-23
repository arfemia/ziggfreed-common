"""What the hub's streets promise a player, checked on the finished tiles with every spawned prefab drawn in and walked
with the kit's probe. Under a minute; run from the repository root:

    python -I -m unittest discover -s tools/rooms -t tools/rooms -p test_hub_streets.py

- The middle of each broad street is open: eight wide, five blocks up, a rider's height, from one end to the other outside
  its squares, and every cell of it lies in a marked way (Way_*), so a season leaves it open.
- By its lamps and its floor alone no cell of it is darker than LIT, squares and all, and neither is any other cell of a
  square a player stands in; none of the ring road's, all the way round, is darker than hub_ring.LIT.
- No light of the ring road is of the same kind as the next one on the way round.
- No design of lamp comes back within hub_lamps.LAMP_APART blocks of itself, and the lamps of a street take turns between
  its sides: never three in a row on one, nor two nearer than ELBOW along it.
- From the arrival a player walks, with no jump, to the way into every lot, all round every square, up to every street
  end and to every overlook's path.
- No kind of bay comes back within hub_streets.BAY_APART blocks of itself, and none is one block off another.
- Nothing drawn on the streets hangs in the air: every block over the ground is joined, block to block, to the ground or
  to a prefab that stands on it, and touches by its own shape what holds it (probe.loose).
- Every marked span (Street_Span_*) ties to a post at both ends in one row, with nothing between them.
"""
import math
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]

import build_hub as bh  # noqa: E402
import hub_lamps as lamps  # noqa: E402
import hub_ring  # noqa: E402
import hub_streets as hs  # noqa: E402
import hubkit as hk  # noqa: E402
from buildkit import blockinfo as bi  # noqa: E402
from buildkit import canvas as ck  # noqa: E402
from buildkit import light  # noqa: E402
from buildkit import prefabio as pio  # noqa: E402
from buildkit import probe  # noqa: E402

SIDES = ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1))
STEP = 0.55         # the highest rise a player walks up: half a block
LIT = 6             # the least light on a broad street, at night
ROOM = 4            # the height nothing hangs under wherever he walks, three blocks over the ground


class HubStreetsTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.info = bi.BlockInfo([bi.vanilla_server(HERE), bh.RESOURCES])
        cls.streets = hs.Streets()
        cls.tiles = hs.street_tiles(cls.info)
        roots = bh.prefab_roots()
        cls.drawn, cls.cells = {}, {}
        for cv in cls.tiles.canvases:
            cls.drawn.update({c: b for c, b in cv.cells.items() if b[0] != "Empty" and c not in cv.children})
            cls.cells.update(cv.expanded(roots, clip=False))

    def test_the_way_is_open_from_end_to_end(self):
        ways = [(m["Min"], m["Max"]) for name, m in self.tiles.marks.items() if name.startswith(ck.WAY)]
        for street in self.streets.broad:
            for t in range(hk.HUB.lo + hs.RING, hk.HUB.hi - hs.RING + 1):
                if self.streets.part(*street.cell(t, 0))[0] == "square":
                    continue
                for c in range(-hs.CLEAR, hs.CLEAR):
                    x, z = street.cell(t, c)
                    self.assertTrue(any(a["X"] <= x <= b["X"] and a["Z"] <= z <= b["Z"] for a, b in ways),
                                    "%s street, %s is in no marked way" % (street.name, (x, z)))
                    for y in range(1, 6):
                        self.assertNotIn((x, y, z), self.cells, "%s street, %s" % (street.name, (x, y, z)))

    def test_everywhere_is_reached_on_foot(self):
        lots = self.streets.hub.lots
        middle = next(l for l in lots if l.id == "Concourse")
        x0, z0, x1, z1 = self.streets.hub.box(middle)
        # The Concourse opens on the middle of each of its sides; the walk starts just outside those.
        start = [(0, z0 - 1), (0, z1 + 1), (x0 - 1, 0), (x1 + 1, 0)]
        # The streets' own level alone: nobody has to cross a lot or climb a wall to get anywhere.
        place = probe.Probe(self.info, self.cells)
        feet = {(x, z): [y for y in heights if y <= 1 + STEP and place.clear_over(x, y, z, ROOM - y)]
                for (x, z), heights in place.footings().items()
                if self.streets.edge(x, z) >= 0 and not self.streets.on_lot(x, z)}
        seen = {(x, z) for x, _, z in probe.Probe.walk(feet, (0, 1.0, z0 - 1), STEP)}
        for c in start:
            self.assertIn(c, seen)
        for lot in lots:
            if lot.id == "Concourse":
                continue
            lx0, lz0, lx1, lz1 = self.streets.hub.box(lot)
            nx, nz = bh.SIDES[lot.facing[0]][1]
            for k in range(-3, 3) if lot.size == "Large" else range(-2, 2):
                door = (lot.cx + k, lz0 - 1 if nz < 0 else lz1 + 1) if nz else (lx0 - 1 if nx < 0 else lx1 + 1, lot.cz + k)
                self.assertIn(door, seen, "the way into %s" % lot.id)
        near = self.streets.near
        for sx in (1, -1):
            for sz in (1, -1):
                for k in range(16):         # the way round between a square's centrepiece and its corners
                    a = 2 * math.pi * (k + 0.5) / 16
                    c = (sx * near + int(math.floor(6.4 * math.cos(a))), sz * near + int(math.floor(6.4 * math.sin(a))))
                    self.assertIn(c, seen, "round the square at %s" % ((sx * near, sz * near),))
        for street in self.streets.broad:
            for t in (hk.HUB.lo + 6, hk.HUB.hi - 6):
                for c in range(-3, 3):
                    self.assertIn(street.cell(t, c), seen, "the end of the %s street" % street.name)
        for a in range(-3, 3):
            for c in ((a, hk.HUB.lo), (a, hk.HUB.hi), (hk.HUB.lo, a), (hk.HUB.hi, a)):
                self.assertIn(c, seen, "the path to an overlook")

    def test_no_bay_comes_back_too_soon(self):
        bays = self.tiles.bays
        self.assertTrue(bays)
        for i, a in enumerate(bays):
            for b in bays[i + 1:]:
                apart = math.hypot(a.middle[0] - b.middle[0], a.middle[1] - b.middle[1])
                if a.kind == b.kind:
                    self.assertGreaterEqual(apart, hs.BAY_APART, "%s at %s and %s" % (a.kind, a.middle, b.middle))
                if a.street is b.street and a.s == b.s:
                    self.assertTrue(a.t1 + 1 < b.t0 or b.t1 + 1 < a.t0, "%s runs into %s" % (a.kind, b.kind))

    def test_no_lamp_comes_back_too_soon(self):
        self.assertTrue(self.tiles.lamps)
        for i, a in enumerate(self.tiles.lamps):
            for b in self.tiles.lamps[i + 1:]:
                if a.design == b.design:
                    (ax, az), (bx, bz) = (lamps.foot(hs, l.street, l.t, l.s) for l in (a, b))
                    self.assertGreaterEqual(math.hypot(ax - bx, az - bz), lamps.LAMP_APART,
                                            "%s at %s and %s" % (a.design, (ax, az), (bx, bz)))

    def test_the_lamps_take_turns_between_the_sides(self):
        for street in self.streets.broad:
            row = sorted((l for l in self.tiles.lamps if l.street.name == street.name), key=lambda l: l.t)
            self.assertTrue(row)
            self.assertTrue(lamps.evenly(row), "%s street: %s" % (street.name, [(l.t, l.s) for l in row]))

    def test_the_way_is_lit_from_end_to_end(self):
        for street in self.streets.broad:
            here = {c: b for c, b in self.cells.items() if abs(street.coords(c[0], c[2])[1]) <= 26}
            level = light.flood(self.info, here, sky=False, origin=(0, hk.FLOOR_Y, 0))
            way = [street.cell(t, c) for t in range(hk.HUB.lo + hs.RING, hk.HUB.hi - hs.RING + 1)
                   for c in range(-hs.CLEAR, hs.CLEAR)]
            dark = light.dark(level, [(x, 1.0, z) for x, z in way if (x, 1, z) not in here], LIT)
            self.assertEqual([], dark[:12], "%s street" % street.name)

    def dark(self, there, near, below):
        """light.dark over every footing at the streets' own level in a cell where `there(x, z)`, by the lights in the
        columns where `near(x, z)`."""
        here = {c: b for c, b in self.cells.items() if near(c[0], c[2])}
        level = light.flood(self.info, here, sky=False, origin=(0, hk.FLOOR_Y, 0))
        feet = [(x, y, z) for (x, z), heights in probe.Probe(self.info, here).footings().items()
                if self.streets.edge(x, z) >= 0 and there(x, z) and not self.streets.on_lot(x, z)
                for y in heights if y <= 1 + STEP]
        self.assertTrue(feet)
        return light.dark(level, feet, below)

    def test_every_square_is_lit(self):
        for sx in (-self.streets.near, self.streets.near):
            for sz in (-self.streets.near, self.streets.near):
                dark = self.dark(lambda x, z: self.streets.part(x, z) == ("square", (sx, sz)),
                                 lambda x, z: max(abs(x - sx), abs(z - sz)) < 26, LIT)
                self.assertEqual([], dark[:12], "the square at %s" % ((sx, sz),))

    def test_the_ring_road_is_lit_all_round(self):
        lo, hi, reach = hk.HUB.lo, hk.HUB.hi, hs.RING + 16
        for side, out in (("north", lambda x, z: z - lo), ("east", lambda x, z: hi - x),
                          ("south", lambda x, z: hi - z), ("west", lambda x, z: x - lo)):
            dark = self.dark(lambda x, z: out(x, z) < hs.RING, lambda x, z: out(x, z) < reach, hub_ring.LIT)
            self.assertEqual([], dark[:12], "%d dark on the %s side" % (len(dark), side))

    def test_the_ring_roads_lights_take_turns(self):
        lights = sorted(self.tiles.road_lights)
        self.assertTrue(lights)
        for a, b in zip(lights, lights[1:] + lights[:1]):
            self.assertNotEqual(a.kind, b.kind, "%s and %s" % (a.cell, b.cell))

    def test_nothing_hangs_in_the_air(self):
        held = {c for c in self.drawn if c[1] >= 1}
        spawned = {c for c in self.cells if c not in self.drawn}
        joined = {c for c in held if c[1] == 1 and (c[0], 0, c[2]) in self.cells
                  or any((c[0] + d[0], c[1] + d[1], c[2] + d[2]) in spawned for d in SIDES)}
        todo = list(joined)
        while todo:
            x, y, z = todo.pop()
            for dx, dy, dz in SIDES:
                c = (x + dx, y + dy, z + dz)
                if c in held and c not in joined:
                    joined.add(c)
                    todo.append(c)
        loose = sorted(held - joined)
        self.assertEqual([], ["%s at %s" % (self.drawn[c][0], c) for c in loose[:12]])

    def test_what_is_drawn_touches_by_its_own_shape(self):
        loose = probe.loose(self.info, self.cells, self.drawn)
        self.assertEqual([], ["%s at %s" % (self.drawn[c][0], c) for c in loose[:12]])

    def test_every_span_ties_to_two_posts(self):
        self.assertTrue(self.tiles.spans)
        for name in self.tiles.spans:
            mark = self.tiles.marks[name]
            lo, hi = pio.xyz_tuple(mark["Min"]), pio.xyz_tuple(mark["Max"])
            axis = 0 if hi[0] > lo[0] else 2
            y = lamps.SPAN_ROW
            ends = [(lo[0], y, lo[2]), (hi[0], y, hi[2])]
            for x, _, z in ends:
                for row in range(1, y + 1):
                    self.assertIn((x, row, z), self.drawn, "%s has a post at (%d, %d)" % (name, x, z))
            for k in range(lo[axis] + 1, hi[axis]):
                for row in range(1, y + 1):
                    c = (k, row, lo[2]) if axis == 0 else (lo[0], row, k)
                    self.assertNotIn(c, self.cells, "%s is crossed at %s" % (name, c))


if __name__ == "__main__":
    unittest.main()
