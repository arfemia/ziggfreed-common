"""What the hub's streets promise a player, checked on the finished tiles with every spawned prefab drawn in. Under a
minute; run from the repository root:

    python -I -m unittest discover -s tools/rooms -t tools/rooms -p test_hub_streets.py

- The middle of each broad street is open: eight wide, four blocks up, from one end to the other outside its squares.
- From the arrival a player walks, with no jump, to the way into every lot, all round every square, up to every street
  end and to every overlook's path.
- No kind of bay comes back within hub_streets.BAY_APART blocks of itself, and none is one block off another.
- Nothing drawn on the streets hangs in the air: every block over the ground is joined, block to block, to the ground or
  to a prefab that stands on it.
- Every marked span (Street_Span_*) ties to a post at both ends in one row, with nothing between them.
"""
import math
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]

import build_hub as bh  # noqa: E402
import hub_landings as landings  # noqa: E402
import hub_streets as hs  # noqa: E402
import hubkit as hk  # noqa: E402
from buildkit import blockinfo as bi  # noqa: E402
from buildkit import canvas as ck  # noqa: E402
from buildkit import prefabio as pio  # noqa: E402

SIDES = ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1))
STEP = 0.55         # the highest rise a player walks up: half a block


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

    def solid(self, c):
        """The highest point, in the cell's own height, of what stops a player in it, or None."""
        held = self.cells.get(c)
        if held is None:
            return None
        doc = self.info._doc(bi.base_id(held[0])).get("BlockType") or {}
        if doc.get("Material") != "Solid" or held[0].startswith("Plant_Leaves"):
            return None
        return max(b[1][1] for b in self.info.get(held[0]).turned(held[1]))

    def footing(self, x, z):
        """How high a player stands in the column (x, z) when he walks the streets' level, or None where he cannot."""
        if not self.streets.edge(x, z) >= 0:
            return None
        if self.streets.on_lot(x, z):
            return None
        ground = self.solid((x, 0, z))
        if ground is None:
            return None
        low = self.solid((x, 1, z))
        foot = ground if low is None else 1 + low
        if foot > 1 + STEP or any(self.solid((x, y, z)) is not None for y in (2, 3)):
            return None
        return foot

    def test_the_way_is_open_from_end_to_end(self):
        for street in self.streets.broad:
            for t in range(hk.HUB.lo + hs.RING, hk.HUB.hi - hs.RING + 1):
                if self.streets.part(*street.cell(t, 0))[0] == "square":
                    continue
                for c in range(-hs.CLEAR, hs.CLEAR):
                    x, z = street.cell(t, c)
                    for y in range(1, 5):
                        self.assertNotIn((x, y, z), self.cells, "%s street, %s" % (street.name, (x, y, z)))

    def test_everywhere_is_reached_on_foot(self):
        lots = self.streets.hub.lots
        middle = next(l for l in lots if l.id == "Concourse")
        x0, z0, x1, z1 = self.streets.hub.box(middle)
        # The Concourse opens on the middle of each of its sides; the walk starts just outside those.
        start = [c for c in ((0, z0 - 1), (0, z1 + 1), (x0 - 1, 0), (x1 + 1, 0)) if self.footing(*c) is not None]
        self.assertEqual(4, len(start))
        seen, todo = set(start[:1]), start[:1]
        while todo:
            x, z = todo.pop()
            here = self.footing(x, z)
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                c = (x + dx, z + dz)
                if c in seen:
                    continue
                there = self.footing(*c)
                if there is not None and there - here <= STEP:
                    seen.add(c)
                    todo.append(c)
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

    def test_every_span_ties_to_two_posts(self):
        self.assertTrue(self.tiles.spans)
        for name in self.tiles.spans:
            mark = self.tiles.marks[name]
            lo, hi = pio.xyz_tuple(mark["Min"]), pio.xyz_tuple(mark["Max"])
            axis = 0 if hi[0] > lo[0] else 2
            y = landings.SPAN_ROW
            ends = [(lo[0], y, lo[2]), (hi[0], y, hi[2])]
            for x, _, z in ends:
                for row in range(1, y + 1):
                    self.assertIn((x, row, z), self.drawn, "%s has a post at (%d, %d)" % (name, x, z))
            for k in range(lo[axis] + 1, hi[axis]):
                for row in range(1, y + 1):
                    c = (k, row, lo[2]) if axis == 0 else (lo[0], row, k)
                    if row <= 4 or row >= y - 1:
                        self.assertNotIn(c, self.cells, "%s is crossed at %s" % (name, c))


if __name__ == "__main__":
    unittest.main()
