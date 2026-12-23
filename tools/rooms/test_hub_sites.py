"""What the big unbuilt lots promise a player, checked on each large design alone, with every spawned prefab drawn in, on
every lot the hub gives it, and walked with the kit's probe. Under a minute; run from the repository root:

    python -I -m unittest discover -s tools/rooms -t tools/rooms -p test_hub_sites.py

- From the gap in its front to the gap in its back a player walks, both ways, on a way WIDE cells across that keeps near the
  middle line, no step over half a block, four clear rows over his feet.
- The back is open: the middle BACK cells of its last rows hold nothing over the ground.
- By its own lamps no cell of that way is darker than LIT at night.
- Through the hall going up a player sees the landmark behind it: from the way in to the way out nothing over a block high
  stands on the middle of the way.
- What each design and the Concourse draw touches by its own shape what holds it (probe.loose).
"""
import collections
import math
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]

import build_hub as bh  # noqa: E402
import hubkit as hk  # noqa: E402
import hublots  # noqa: E402
from buildkit import blockinfo as bi  # noqa: E402
from buildkit import light, probe  # noqa: E402

STEP = 0.55         # the highest rise a player walks up: half a block
CLEAR = 4           # the clear rows over his feet
WIDE = 4            # the least the way measures across
ASIDE = 9           # the furthest it bends off the middle line, round whatever stands on it
BACK = range(-4, 4)     # the cells open at the middle of the back
LIT = 6             # the least light on the way, at night


class Site:
    """One large design on the lot `lot`, and where a player gets to on it from its front."""

    def __init__(self, info, design, lot):
        cv = design(info)
        self.name, self.lot, self.lo, self.hi = cv.name, lot, cv.lo, cv.hi
        self.drawn, self.cells = cv.cells, cv.expanded(bh.prefab_roots())
        place = probe.Probe(info, self.cells)
        # A hedge or a flower stops nobody, but it is no way: nothing at all stands over a cell of it.
        feet = {(x, z): [y for y in heights if place.clear_over(x, y, z, CLEAR)
                         and not any((x, math.ceil(y) + row, z) in self.cells for row in range(CLEAR))]
                for (x, z), heights in place.footings().items() if -ASIDE <= x < ASIDE}
        start = (0, 1.0, self.lo)
        self.reached = probe.Probe.walk(feet, start, STEP, STEP) if 1.0 in feet.get((0, self.lo), ()) else set()
        self.feet = {(x, z): y for x, y, z in self.reached}

    def way(self, wide):
        """(the cells of the shortest way a square `wide` across takes from the middle of the front to the middle of the back,
        every cell such a square gets to), or None when it does not fit through."""
        def level(a, b):
            return b not in self.feet or abs(self.feet[a] - self.feet[b]) <= STEP

        def fits(x, z):
            cells = {(x + i, z + k) for i in range(wide) for k in range(wide)}
            return all(c in self.feet for c in cells) and all(
                level(c, n) for c in cells for n in ((c[0] + 1, c[1]), (c[0], c[1] + 1)) if n in cells)
        start, goal = (-(wide // 2), self.lo), self.hi - wide + 1
        came, todo = {start: None}, collections.deque([start] if fits(*start) else [])
        while todo:
            at = todo.popleft()
            for dx, dz in ((0, 1), (1, 0), (-1, 0), (0, -1)):
                there = (at[0] + dx, at[1] + dz)
                if there not in came and fits(*there):
                    came[there] = at
                    todo.append(there)
        ends = [c for c in came if c[1] == goal and BACK[0] <= c[0] and c[0] + wide - 1 <= BACK[-1]]
        if not ends:
            return None
        at, squares = ends[0], []       # the first one reached, so the nearest
        while at:
            squares.append(at)
            at = came[at]
        return tuple({(x + i, z + k) for x, z in some for i in range(wide) for k in range(wide)} for some in (squares, came))

    def narrowest(self):
        """The widest square that gets through: how wide the way is where it is narrowest."""
        return max((w for w in range(1, 13) if self.way(w)), default=0)

    def rise(self):
        """The highest step between two neighbouring cells of the way."""
        way = self.way(WIDE)[0]
        return max(abs(self.feet[c] - self.feet[n]) for c in way for n in ((c[0] + 1, c[1]), (c[0], c[1] + 1)) if n in way)

    def levels(self, info):
        """[(level, (x, feet, z))] of the cells of the way, darkest first, at night by the design's own lamps where the lot
        stands: the shortest way, and beside it all that is walked of the lane down the middle."""
        shortest, walked = self.way(WIDE)
        way = shortest | {c for c in walked if bh.m(bh.WAY_HALF) < c[0] < bh.WAY_HALF}
        level = light.flood(info, self.cells, sky=False, origin=(self.lot.cx, hk.FLOOR_Y, self.lot.cz),
                            turns=hk.TURNS[self.lot.facing])
        return sorted((max(light.at_feet(level, f)), f) for f in ((x, self.feet[x, z], z) for x, z in way))


def sites(info):
    """Each large design on every large lot that takes it when no district claims the lot."""
    designs = dict(bh.DESIGNS)["Scaffold_Large"]
    return [Site(info, designs[hublots.pool_pick(lot.id, len(designs))], lot) for lot in hk.lots()
            if lot.size == "Large" and lot.id != "Concourse"]


class HubSitesTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.info = bi.BlockInfo([bi.vanilla_server(HERE), bh.RESOURCES])
        cls.sites = sites(cls.info)

    def test_every_large_design_stands_on_a_lot(self):
        self.assertEqual(len(dict(bh.DESIGNS)["Scaffold_Large"]), len({site.name for site in self.sites}))

    def test_a_player_walks_from_the_front_to_the_back(self):
        for site in self.sites:
            with self.subTest(site.name):
                self.assertIsNotNone(site.way(WIDE), "he gets as far as row %s of %d" % (
                    max((z for x, z in site.feet if x in BACK), default=None), site.hi))

    def test_the_back_is_open(self):
        for site in self.sites:
            with self.subTest(site.name):
                shut = [(site.cells[c][0], c) for x in BACK for z in range(site.hi - 3, site.hi + 1)
                        for y in range(1, CLEAR + 1) for c in [(x, y, z)] if c in site.cells]
                self.assertEqual([], shut)

    def test_the_way_is_lit(self):
        for site in self.sites:
            with self.subTest("%s on %s" % (site.name, site.lot.id)):
                self.assertIsNotNone(site.way(WIDE), "no way through")
                self.assertEqual([], [row for row in site.levels(self.info) if row[0] < LIT][:12])

    def test_the_landmark_shows_through_the_hall(self):
        hall = next(site for site in self.sites if site.name == "Scaffold_Large_001")
        tall = [(hall.cells[c][0], c) for x in (-1, 0) for z in range(hall.lo, hall.hi + 1)
                for y in range(2, 7) for c in [(x, y, z)] if c in hall.cells]     # up to the beam over the gap
        self.assertEqual([], tall[:12])

    def test_what_is_drawn_touches_by_its_own_shape(self):
        plaza = bh.concourse(self.info)
        places = {site.name: (site.cells, site.drawn) for site in self.sites}
        places[plaza.name] = (plaza.expanded(bh.prefab_roots()), plaza.cells)
        for name, (cells, drawn) in places.items():
            with self.subTest(name):
                self.assertEqual([], ["%s at %s" % (drawn[c][0], c) for c in probe.loose(self.info, cells, drawn)[:12]])


if __name__ == "__main__":
    if sys.argv[1:] == ["--numbers"]:
        blocks = bi.BlockInfo([bi.vanilla_server(HERE), bh.RESOURCES])
        for s in sites(blocks):
            print("%s on %s: %d wide, highest rise %.2f, darkest %s" % (
                s.name, s.lot.id, s.narrowest(), s.rise(), s.levels(blocks)[0]))
    else:
        unittest.main()
