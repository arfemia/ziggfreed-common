"""What the hub's plaza and its four landmarks promise a player, checked on the finished drawings with every spawned prefab
drawn in and read through the kit's probe. Under a minute; run from the repository root:

    python -I -m unittest discover -s tools/rooms -t tools/rooms -p test_hub_landmarks.py

- From the arrival a player walks, with no jump, down each avenue, to every spot of Zc_Hub_Concourse.json and onto every
  overlook, past whatever landmark stands on the way.
- Each avenue is clear through the ring and its gateway, seven wide and four high, and so is the way under each landmark
  that has one.
- A player who walks out along either side of the bell tower comes round it to the overlook, the way through its foot shut.
- Every landmark stands on ground: nothing of its lowest row hangs in the air.
- Nobody walks, jumps or climbs out of the hub. A jumper from the arrival rises 3.5 blocks a move (a jump of 2.2, then his
  hands on a ledge), leaps as far as his fall lets him and climbs every vine and ladder (probe.Leaper); he never stands on
  or past the land's outer edge, and nowhere he gets to has an open drop into nothing beside it.
- The unseen wall, and the rim outside the ground a landmark is levelled into (hub_landmarks.LEVELLED), stand as the edge's
  own drawing leaves them: no landmark takes a block of them or adds one. In that ground the wall stands whole from the
  meadow up, unseen or of solid blocks.
- Every block of every prefab build_hub.py writes for the hub carries the mark of placed decoration, so no lamp switched
  off takes it down.
- Every light a player can use stays up when he does, held by what the game's own support test counts, and takes down
  nothing of the prefabs the game made, which carry no such mark (buildkit/support.py).
"""
import math
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]

import build_hub as bh  # noqa: E402
import hub_landmarks  # noqa: E402
import hub_streets  # noqa: E402
import hubkit as hk  # noqa: E402
from buildkit import blockinfo as bi  # noqa: E402
from buildkit import prefabio as pio  # noqa: E402
from buildkit import probe, support  # noqa: E402

STEP = 0.55             # the highest rise a player walks up: half a block
DOWN = 1.2              # the furthest he steps down on a plain walk
ARRIVAL = (0, 1.0, 0)
FAR = 170               # every column of the hub and its rim, and none of the islands
AROUND = [(dx, dz) for dx in (-1, 0, 1) for dz in (-1, 0, 1)]


class HubLandmarksTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.info = bi.BlockInfo([bi.vanilla_server(HERE), bh.RESOURCES])
        cls.land = bh.surroundings(cls.info)
        cls.streets = hub_streets.street_tiles(cls.info)
        roots = bh.prefab_roots()
        cells = {c: b for c, b in bh.surroundings_cells(cls.land, roots).items() if max(abs(c[0]), abs(c[2])) <= FAR}
        # The other lots as bare ground: what stands on one belongs to its district, more than twenty blocks from the rim.
        for x0, z0, x1, z1 in map(hk.HUB.box, hk.HUB.lots):
            cells.update({(x, 0, z): (bh.STREET, 0) for x in range(x0, x1 + 1) for z in range(z0, z1 + 1)})
        for cv in cls.streets.canvases:
            cells.update(cv.expanded(roots, clip=False))
        cells.update(bh.concourse(cls.info).expanded(roots))
        cls.cells = cells
        cls.probe = probe.Probe(cls.info, cells)
        # Two whole cells of room over his feet.
        cls.feet = {(x, z): [y for y in heights if cls.probe.clear_over(x, y, z, math.ceil(y) + 2 - y)]
                    for (x, z), heights in cls.probe.footings().items()}

    def test_everywhere_is_reached_on_foot(self):
        seen = {(x, z) for x, _, z in self.probe.walk(self.feet, ARRIVAL, STEP, DOWN)}
        for d in range(8, 32):
            for c in ((0, d), (0, -d), (d, 0), (-d, 0)):
                self.assertIn(c, seen, "the avenue at %s" % (c,))
        spots = hk.district_files(bh.DISTRICTS)["Zc_Hub_Concourse"]["Anchors"]
        self.assertTrue(spots)
        for spot in spots:
            at = int(spot["At"]["X"]), int(spot["At"]["Z"])
            self.assertIn(at, seen, "the spot %s" % spot["Name"])
        for side in bh.SIDES:
            o0, o1 = bh.overlook_span(side)
            for o in (o0, o1 - 4):
                c = bh.side_cell(side, 1, o)
                self.assertIn(c, seen, "the overlook %s at %s" % (side, c))

    def test_the_axes_are_clear(self):
        for side in bh.SIDES:
            for o in range(-(hk.HUB.hi - 8), -(hk.HUB.hi - 32)):
                for a in range(-4, 4):
                    x, z = bh.side_cell(side, a, o)
                    for y in range(1, 5):
                        self.assertIsNone(self.probe.boxes.get((x, y, z)), "the %s avenue at %s" % (side, (x, y, z)))
        for side in "NES":
            half, o0, o1 = bh.LANDMARKS[side]
            for o in range(o0, o1 + 1):
                for a in (-2, -1, 0, 1):
                    x, z = bh.side_cell(side, a, o)
                    for y in range(1, 5):
                        self.assertIsNone(self.probe.boxes.get((x, y, z)),
                                          "under the landmark %s at %s" % (side, (x, y, z)))

    def test_the_way_round_the_bell_tower(self):
        _, o0, o1 = bh.LANDMARKS["N"]
        through = {bh.side_cell("N", a, o) for a in range(-2, 2) for o in range(o0 + 3, o1)}
        goal = bh.side_cell("N", 0, o1 + 2)
        for a, other in ((8, -9), (-9, 8)):
            shut = through | {bh.side_cell("N", other, o) for o in range(o0, o1 + 3)}
            feet = {c: heights for c, heights in self.feet.items() if c not in shut and bh.side_coords("N", *c)[1] >= 1}
            x, z = bh.side_cell("N", a, 6)
            seen = {(c[0], c[2]) for c in self.probe.walk(feet, (x, 1.0, z), STEP, DOWN)}
            self.assertTrue(goal in seen, "from beside the tower at %s" % ((x, z),))

    def test_landmarks_stand_on_ground(self):
        marks = {n: m for n, m in self.land.marks.items() if n.startswith("Landmark_") and "Cloth" not in n}
        self.assertEqual(4, len(marks))
        for side, (half, o0, o1) in bh.LANDMARKS.items():
            loose = [(x, 1, z) for a in range(-half, half) for o in range(o0, o1 + 1)
                     for x, z in [bh.side_cell(side, a, o)]
                     if (x, 1, z) in self.probe.boxes and (x, 0, z) not in self.probe.boxes]
            self.assertEqual([], loose, "the landmark %s" % side)

    def test_the_rim_and_its_wall_are_the_edges_own(self):
        bare = bh.Tiles(self.info, bh.TILES, "Bare", below=64, above=120)
        for draw in (bh.overlooks, bh.ring, bh.barrier, bh.hanging_rocks):
            draw(bare)

        def levelled(x, z):
            return any(x0 <= x <= x1 and z0 <= z <= z1 for x0, z0, x1, z1 in hub_landmarks.LEVELLED.values())

        def edge(tiles):
            return {c: b for cv in tiles.canvases for c, b in cv.cells.items()
                    if not levelled(c[0], c[2]) and (b[0] == bh.BARRIER or rim(c[0], c[2]))}

        def rim(x, z):
            d, width, own = bh.ring_at(x, z)
            return width - own < d <= width and not bh.in_overlook(x, z)
        own, drawn = edge(bare), edge(self.land)
        self.assertTrue(own)
        columns = {(c[0], c[2]) for cv in bare.canvases for c, b in cv.cells.items()
                   if b[0] == bh.BARRIER and levelled(c[0], c[2])}
        self.assertTrue(columns)

        def wall(name):
            return self.info.get(name).solid and self.info.get(name).full
        # From the first row over the meadow: the bare rim is wall too, up to where the unseen one goes on.
        holes = [(c, held) for x, z in sorted(columns) for y in range(1, bh.BARRIER_TOP + 1) for c in [(x, y, z)]
                 for held in [self.cells.get(c, (None,))[0]] if not (held and wall(held))]
        self.assertEqual([], holes, "the wall has a hole where a landmark stands in it")
        changed = sorted(c for c in set(own) | set(drawn) if own.get(c) != drawn.get(c))
        self.assertEqual([], [(c, own.get(c), drawn.get(c)) for c in changed[:8]], "%d cells" % len(changed))

    def test_nobody_leaves_the_hub(self):
        feet = self.probe.footings()
        reached = self.probe.leap(feet, ARRIVAL, probe.Leaper())
        inside = {c for c in feet if all(bh.on_land(c[0] + dx, c[1] + dz) for dx, dz in AROUND)}
        out = sorted(f for f in reached if (f[0], f[2]) not in inside)
        falls = sorted(f for f in reached if self.probe.drops(f))
        self.assertEqual(([], []), (out[:8], falls[:8]),
                         "%d places on or past the edge, %d with an open drop beside them" % (len(out), len(falls)))

    def test_no_light_takes_anything_down(self):
        canvases = {name: [design(self.info) for design in designs] for name, designs in bh.DESIGNS}
        lit = [c for c, b in self.cells.items() if support.switchable(self.info, b[0])]
        self.assertTrue(lit)
        self.assertEqual([], bh.light_problems(canvases, [self.streets, self.land], bh.prefab_roots()))

    def test_every_written_block_is_placed_decoration(self):
        loose, seen = [], 0
        for folder, _, names in os.walk(bh.PREFABS):
            for name in sorted(n for n in names if n.endswith(pio.PREFAB_SUFFIX)):
                for b in pio.load_json(os.path.join(folder, name))["blocks"]:
                    if b["name"] != pio.EMPTY_BLOCK:
                        seen += 1
                        if b.get("support") != pio.DECO:
                            loose.append((name, b["name"], b["x"], b["y"], b["z"]))
        self.assertTrue(seen)
        self.assertEqual([], loose[:8], "%d of %d blocks" % (len(loose), seen))


if __name__ == "__main__":
    unittest.main()
