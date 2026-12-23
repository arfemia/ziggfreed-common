"""What the hub's plaza and its four landmarks promise a player, checked on the finished drawings with every spawned prefab
drawn in. Under a minute; run from the repository root:

    python -I -m unittest discover -s tools/rooms -t tools/rooms -p test_hub_landmarks.py

- From the arrival a player walks, with no jump, down each avenue, to every spot of Zc_Hub_Concourse.json and onto every
  overlook, past whatever landmark stands on the way.
- Each avenue is clear through the ring and its gateway, seven wide and four high, and so is the way under each landmark
  that has one.
- Every landmark stands on ground: nothing of its lowest row hangs in the air.
- Nobody climbs out of the meadow over a landmark: every place on one a player can get to by walking, jumping and
  climbing is too far from the rim and the overlooks' barriers to leap to.
"""
import math
import os
import sys
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]

import build_hub as bh  # noqa: E402
import hub_streets  # noqa: E402
import hubkit as hk  # noqa: E402
from buildkit import blockinfo as bi  # noqa: E402

STEP = 0.55             # the highest rise a player walks up: half a block
JUMP = 1.3              # the highest he jumps onto, a little over the one block the game gives him
RUN, FALL = 7.0, 32.0   # how fast he sprints, and how fast a fall gains speed, in blocks and seconds


def leap(drop):
    """How far a sprinting jump carries onto something `drop` lower."""
    if drop < -JUMP:
        return 0.0
    return RUN * (math.sqrt(2 * JUMP / FALL) + math.sqrt(2 * (JUMP + drop) / FALL))


class HubLandmarksTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.info = bi.BlockInfo([bi.vanilla_server(HERE), bh.RESOURCES])
        cls.land = bh.surroundings(cls.info)
        roots = bh.prefab_roots()
        cls.cells = bh.surroundings_cells(cls.land, roots)
        for cv in hub_streets.street_tiles(cls.info).canvases:
            cls.cells.update(cv.expanded(roots, clip=False))
        cls.plaza = bh.concourse(cls.info).expanded(roots)
        cls.cells.update(cls.plaza)
        cls.kinds, cls.stands = {}, {}

    def kind(self, block):
        """(what stops a player in `block`, the highest point of it, or None; does he climb it) for (name, turn)."""
        if block not in self.kinds:
            doc = self.info._doc(bi.base_id(block[0])).get("BlockType") or {}
            top = None
            if doc.get("Material") == "Solid":
                top = max(b[1][1] for b in self.info.get(block[0]).turned(block[1]))
            self.kinds[block] = top, bool((doc.get("MovementSettings") or {}).get("IsClimbable"))
        return self.kinds[block]

    def solid(self, c):
        return self.kind(self.cells[c])[0] if c in self.cells else None

    def standing(self, x, z, low=-1, high=80):
        """Every height a player can stand at in the column (x, z), its two cells of room over it."""
        key = x, z
        if key not in self.stands:
            self.stands[key] = [y + top for y in range(low, high) for top in [self.solid((x, y, z))]
                                if top is not None and all(self.solid((x, y + math.ceil(top) + k, z)) is None
                                                           for k in (0, 1))]
        return self.stands[key]

    def walked(self):
        """{(x, z): height} of every column a player walks to from the arrival with no jump, the way he would."""
        start = (1, 0)
        seen, todo = {start: 1.0}, [start]
        while todo:
            x, z = todo.pop()
            for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
                c = (x + dx, z + dz)
                if c in seen:
                    continue
                for h in self.standing(*c):
                    if -1.2 <= h - seen[(x, z)] <= STEP:
                        seen[c] = h
                        todo.append(c)
                        break
        return seen

    def test_everywhere_is_reached_on_foot(self):
        seen = self.walked()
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
                        self.assertIsNone(self.solid((x, y, z)), "the %s avenue at %s" % (side, (x, y, z)))
        for side in "NES":
            half, o0, o1 = bh.LANDMARKS[side]
            for o in range(o0, o1 + 1):
                for a in (-2, -1, 0, 1):
                    x, z = bh.side_cell(side, a, o)
                    for y in range(1, 5):
                        self.assertIsNone(self.solid((x, y, z)), "under the landmark %s at %s" % (side, (x, y, z)))

    def test_landmarks_stand_on_ground(self):
        marks = {n: m for n, m in self.land.marks.items() if n.startswith("Landmark_") and "Cloth" not in n}
        self.assertEqual(4, len(marks))
        for side, (half, o0, o1) in bh.LANDMARKS.items():
            loose = [c for a in range(-half, half) for o in range(o0, o1 + 1)
                     for x, z in [bh.side_cell(side, a, o)] for c in [(x, 1, z)]
                     if self.solid(c) is not None and self.solid((x, 0, z)) is None]
            self.assertEqual([], loose, "the landmark %s" % side)

    def reached(self, side):
        """Every (x, height, z) on the ground of the landmark `side` a player gets to, jumping gaps and climbing."""
        half, o0, o1 = bh.LANDMARKS[side]
        area = {bh.side_cell(side, a, o) for a in range(-half - 1, half + 1) for o in range(max(1, o0 - 1), o1 + 2)}
        area = {c for c in area if not bh.in_overlook(*c) and bh.ring_at(*c)[0] <= bh.ring_at(*c)[1] - bh.ring_at(*c)[2]}
        todo = [(x, h, z) for x, z in sorted(area) for h in self.standing(x, z) if h <= 1.5]
        seen = set(todo)

        def add(x, h, z):
            if (x, h, z) not in seen:
                seen.add((x, h, z))
                todo.append((x, h, z))
        while todo:
            x, h, z = todo.pop()
            for dx in range(-4, 5):
                for dz in range(-4, 5):
                    c = x + dx, z + dz
                    if c in area:
                        gap = math.hypot(max(0, abs(dx) - 1), max(0, abs(dz) - 1))
                        for there in self.standing(*c):
                            if h < there <= h + JUMP and gap <= leap(h - there) or there < h and gap <= 1:
                                add(c[0], there, c[1])
            for dx, dz in ((0, 0), (1, 0), (-1, 0), (0, 1), (0, -1)):       # up a vine, a rope or a ladder beside him
                y = int(math.floor(h))
                while (x + dx, y, z + dz) in self.cells and self.kind(self.cells[(x + dx, y, z + dz)])[1]:
                    y += 1
                for there in self.standing(x + dx, z + dz) if y > h else ():
                    if h < there <= y + JUMP:
                        add(x + dx, there, z + dz)
        return seen

    def test_nobody_leaves_over_a_landmark(self):
        for side, (half, o0, o1) in bh.LANDMARKS.items():
            edge = []
            for a in range(-half - 14, half + 14):
                for o in range(1, bh.RING_WIDTH[1] + bh.OVERLOOK["out"] + 6):
                    x, z = bh.side_cell(side, a, o)
                    d, width, rim = bh.ring_at(x, z)
                    if bh.in_overlook(x, z):
                        if (x, 2, z) in self.cells or (x, 3, z) in self.cells:
                            edge.append((x, max(self.standing(x, z)), z))
                    elif width - rim < d <= width:
                        h = max(self.standing(x, z, high=20) or [bh.RIM_TOP[0] + 1.0])
                        if h > 1.5 or d > width - 1:        # a landmark's level ground may cut into the rim's inner face
                            edge.append((x, h, z))
            self.assertTrue(edge)
            out = []
            for x, h, z in self.reached(side):
                for ex, eh, ez in edge:
                    gap = math.hypot(max(0, abs(ex - x) - 1), max(0, abs(ez - z) - 1))
                    if h > 1.5 and gap <= leap(h - eh):
                        out.append(((x, h, z), (ex, eh, ez)))
                        break
            self.assertEqual([], sorted(out)[:8], "the landmark %s: %d places" % (side, len(out)))


if __name__ == "__main__":
    unittest.main()
