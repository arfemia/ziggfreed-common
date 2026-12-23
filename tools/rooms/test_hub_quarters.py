"""What the hub's four quarters promise a player, checked on the finished street tiles and small plots with every spawned
prefab drawn in, and walked with the kit's probe. About two minutes; run from the repository root:

    python -I -m unittest discover -s tools/rooms -t tools/rooms -p test_hub_quarters.py

- From the arrival a player walks, with no jump, along the lanes to the way into every small lot and into every little
  square, and past the square's middle when something fills it.
- A lane's walk is three wide or more, with three blocks of air over it, from end to end, and five where something spans
  it or its way into the square.
- Every little square's marked middle is empty as high as its mark says.
- Each small lot takes a drawing of its own, one of its quarter's, with its sign and its way in.
- Each quarter has a gateway of its own over the ways into its plots, the sign's arrow running through it into the plot.
- Nothing hangs in the air, and what the plots, the squares and the nooks are built of touches by its own shape; water cannot run, and no block stands here that opens, burns, hurts, explodes or can be worked
  or slept at.
- By lamps alone, at the hub's own place in the world, no cell a player walks in a lane, a square or the way from a lane
  to a small lot is under DARK, with every small lot bare, and each of those ways is brighter than the lane beside it.
- Every plot lights itself: its way in and the ground round whatever stands tall in it are at PLOT_DARK or over, and one
  light of its own, past its gateway, stands high enough to show its shape.
"""
import functools
import json
import os
import shutil
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]

import build_hub as bh  # noqa: E402
import hub_bays as bays  # noqa: E402
import hub_gates as gates  # noqa: E402
import hub_nooks as nooks  # noqa: E402
import hub_plots  # noqa: E402
import hub_quarters as hq  # noqa: E402
import hub_streets as hs  # noqa: E402
import hubkit as hk  # noqa: E402
import hublots  # noqa: E402
from buildkit import blockinfo as bi  # noqa: E402
from buildkit import canvas as ck  # noqa: E402
from buildkit import iso, light, probe  # noqa: E402
from buildkit import prefabio as pio  # noqa: E402
from buildkit.frame import Frame  # noqa: E402

STEP = 0.55         # the highest rise a player walks up: half a block
WIDE = 3            # the least a lane's walk is across
TALL = 3            # the blocks of air over it
RIDER = 5           # ...and under what spans it: a rider's height
DARK = 6            # no walked cell is darker than this by lamps alone
PLOT_DARK = 5       # ...nor on a plot's way in, nor within BESIDE cells of a solid block TALL rows up or more
BESIDE = 2
HIGH = 4            # the row a plot's highest light stands on, or higher
TOP = 22            # near the hub's edge nothing gives a footing over this row
NEAR_EDGE = 12
WORKED = ("Bench_", "_Bed", "_Chest_", "Spawner_", "Block_Spawner")
SIDES = ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1))
EDGES = [(x, y, z) for x in (-1, 0, 1) for y in (-1, 0, 1) for z in (-1, 0, 1) if abs(x) + abs(y) + abs(z) == 2]


@functools.lru_cache(maxsize=None)
def documents(*folders):
    """{id: [documents]} of the game's own files under `folders` of its Server folder."""
    out = {}
    for start in folders:
        for folder, _, files in os.walk(os.path.join(bi.vanilla_server(HERE), start)):
            for fn in files:
                if fn.endswith(".json"):
                    with open(os.path.join(folder, fn), encoding="utf-8-sig") as f:
                        out.setdefault(fn[:-5], []).append(json.load(f))
    return out


class HubQuartersTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.info = bi.BlockInfo([bi.vanilla_server(HERE), bh.RESOURCES])
        cls.streets = hs.Streets()
        cls.quarters = hq.Quarters(cls.streets)
        cls.tiles = hs.street_tiles(cls.info)
        roots = bh.prefab_roots()
        hub = hk.HUB
        cls.bare = {(x, 0, z): (bh.STREET, 0) for x in range(hub.lo, hub.hi + 1) for z in range(hub.lo, hub.hi + 1)}
        for cv in cls.tiles.canvases:
            for c, b in cv.layer(roots, clip=False).items():
                if b is None:
                    cls.bare.pop(c, None)
                else:
                    cls.bare[c] = b
        # The lots as they stand unbuilt, each turned to its lane.
        cls.cells = dict(cls.bare)
        cls.lots = hub_plots.small_lots()
        count = hublots.pool_of_its_own([lot.id for lot in cls.lots])
        cls.picks = {lot.id: hublots.pool_pick(lot.id, count) for lot in cls.lots}
        cls.pool = [hub_plots.plot(cls.info, k) for k in range(count)]
        for lot in cls.lots:
            turns = hk.TURNS[lot.facing]
            for (x, y, z), b in cls.pool[cls.picks[lot.id]].layer(roots).items():
                tx, tz = iso.turn_point(x, z, turns)
                c = (tx + lot.cx, y, tz + lot.cz)
                if b is None:
                    cls.cells.pop(c, None)
                else:
                    cls.cells[c] = (b[0], b[1] & ~3 | (b[1] + turns) & 3)
        cls.place = probe.Probe(cls.info, cls.cells)
        cls.lanes = [lane for quarter in cls.quarters.all for lane in quarter.lanes]

    def feet(self, shut=()):
        """The footings on the hub's own level with room to walk, but for the columns `shut`."""
        return {c: [y for y in heights if y <= 1 + STEP and self.place.clear_over(c[0], y, c[1], 1 + TALL - y)]
                for c, heights in self.place.footings().items() if c not in shut and self.streets.edge(*c) >= 0}

    def walked(self, feet):
        middle = next(lot for lot in hk.lots() if lot.id == "Concourse")
        start = (0, 1.0, hk.HUB.box(middle)[1] - 1)
        return {(x, z) for x, _, z in probe.Probe.walk(feet, start, STEP)}

    def centre(self, quarter):
        cx, cz = quarter.middle
        reach = range(-hq.CENTRE, hq.CENTRE + 1)
        return {(cx + u, cz + v) for u in reach for v in reach}

    def test_every_way_in_and_square_is_reached_on_foot(self):
        lane_columns = {c for lane in self.lanes for n in range(lane.long) for a in lane.walk(n)
                        for c in [lane.cell(lane.t(n), a)]}
        shut = {(x, z) for lot in self.lots for x0, z0, x1, z1 in [hk.HUB.box(lot)]
                for x in range(x0, x1 + 1) for z in range(z0, z1 + 1)}
        seen = self.walked(self.feet(shut))
        self.assertEqual([], sorted(lane_columns - seen)[:8])
        for lot in self.lots:
            x0, z0, x1, z1 = hk.HUB.box(lot)
            out = bh.SIDES[lot.facing[0]][1][1]
            for k in range(-2, 2):
                self.assertIn((lot.cx + k, z0 - 1 if out < 0 else z1 + 1), seen, "the way into %s" % lot.id)
        filled = set()
        for quarter in self.quarters.all:
            self.assertLessEqual(self.centre(quarter), seen, quarter.name)
            filled |= self.centre(quarter)
        past = self.walked(self.feet(shut | filled))
        self.assertEqual([], sorted(lane_columns - past)[:8], "with the squares' middles filled")

    def test_a_player_walks_into_every_plot(self):
        seen = self.walked(self.feet())
        for lot in self.lots:
            out = bh.SIDES[lot.facing[0]][1][1]
            for back in range(1, 5):
                row = lot.cz + out * 12 - (1 if out > 0 else 0) * back + (0 if out > 0 else 1) * (back - 1)
                self.assertIn((lot.cx, row), seen, "%s, %d in from its edge" % (lot.id, back))

    def test_the_walks_are_wide_and_clear(self):
        for lane in self.lanes:
            for n in range(lane.long):
                across = lane.walk(n)
                self.assertGreaterEqual(len(across), WIDE, lane.name)
                spanned = n in self.spanned(lane)
                for x, z in (lane.cell(lane.t(n), c) for c in across):
                    self.assertTrue(self.place.clear_over(x, 1, z, RIDER if spanned else TALL), "%s at %s" % (lane.name, (x, z)))
                    self.assertIn(1.0, [hi for _, hi in self.place.boxes.get((x, 0, z), ())], (x, z))

        for quarter in self.quarters.all:       # and from each lane's mouth to the square's middle
            for u in range(-hq.HALF, hq.HALF):
                for v in range(-hq.HALF, hq.HALF):
                    if min(abs(u + 0.5), abs(v + 0.5)) <= hq.WALK:
                        x, z = quarter.middle[0] + u, quarter.middle[1] + v
                        self.assertTrue(self.place.clear_over(x, 1, z, RIDER), "%s at %s" % (quarter.name, (x, z)))

    def spanned(self, lane):
        """The steps of `lane` its quarter's overhead piece hangs over."""
        mark = self.tiles.marks["Quarter_Span_" + lane.quarter]
        lo, hi = pio.xyz_tuple(mark["Min"]), pio.xyz_tuple(mark["Max"])
        return {n for n in range(lane.long) for c in lane.walk(n) for x, z in [lane.cell(lane.t(n), c)]
                if lo[0] <= x <= hi[0] and lo[2] <= z <= hi[2]}

    def test_each_square_has_its_clear_middle(self):
        for quarter in self.quarters.all:
            mark = self.tiles.marks["Quarter_Square_" + quarter.name]
            lo, hi = pio.xyz_tuple(mark["Min"]), pio.xyz_tuple(mark["Max"])
            self.assertEqual((7, hq.CENTRE_TOP, 7), tuple(b - a + 1 for a, b in zip(lo, hi)))
            stands = [c for c in self.cells if all(lo[i] <= c[i] <= hi[i] for i in range(3))]
            self.assertEqual([], stands[:8], quarter.name)

    def test_every_lot_has_a_plot_of_its_quarters_own(self):
        self.assertEqual(len(self.lots), len(set(self.picks.values())))
        drawn = [hub_plots.pool()[k][0] for k in self.picks.values()]
        self.assertEqual(len(drawn), len(set(drawn)))
        for lot in self.lots:
            design, holder = hub_plots.pool()[self.picks[lot.id]]
            self.assertEqual(lot, holder)
            self.assertIn(design, hub_plots.DESIGNS[lot.id.rsplit("_", 1)[0]])
        for number, cv in enumerate(self.pool, 1):
            self.assertIn(bh.SIGN_BUILDING, [b[0] for b in cv.cells.values()], cv.name)
            for x in range(-2, 2):
                for z in range(cv.lo, cv.lo + 4):
                    self.assertEqual([], [y for y in range(1, 1 + TALL) if (x, y, z) in cv.cells], cv.name)
                    self.assertTrue(self.info.get(cv.get(x, 0, z)).full, cv.name)

    def test_nothing_hangs_in_the_air(self):
        roots = bh.prefab_roots()
        for cv in list(self.tiles.canvases) + self.pool:
            drawn = {c for c, b in cv.cells.items() if c[1] >= 1 and b[0] != "Empty" and c not in cv.children}
            ground = {c for c, b in cv.cells.items() if c[1] < 1 and b[0] != "Empty"}
            spawned = {c for c, b in cv.expanded(roots, clip=False).items() if b} - drawn - ground
            joined = {c for c in drawn if any(tuple(a + d for a, d in zip(c, step)) in s for step in SIDES
                                              for s in (spawned, ground))}
            if cv in self.tiles.canvases:       # a crown or a beam may cross from one tile onto the next
                joined |= {c for c in drawn for step in SIDES for n in [tuple(a + d for a, d in zip(c, step))]
                           if not (cv.x0 <= n[0] <= cv.x1 and cv.z0 <= n[2] <= cv.z1) and n in self.bare}
            todo = list(joined)
            while todo:
                c = todo.pop()
                for step in SIDES:
                    n = tuple(a + d for a, d in zip(c, step))
                    if n in drawn and n not in joined:
                        joined.add(n)
                        todo.append(n)
                for step in EDGES:      # rafters climb and crowns grow corner on corner
                    n = tuple(a + d for a, d in zip(c, step))
                    if n in drawn and n not in joined and cv.cells[n] == cv.cells[c] \
                            and cv.cells[c][0].startswith(("Wood_", "Plant_Leaves_")):
                        joined.add(n)
                        todo.append(n)
            loose = sorted(drawn - joined)
            self.assertEqual([], ["%s %s at %s" % (cv.name, cv.cells[c][0], c) for c in loose[:8]])

    def test_what_is_built_touches_by_its_own_shape(self):
        roots = bh.prefab_roots()
        for cv in self.pool:
            self.assertEqual([], ["%s %s at %s" % (cv.name, cv.cells[c][0], c)
                                  for c in probe.loose(self.info, cv.expanded(roots), cv.cells)[:8]])
        for quarter in self.quarters.all:
            cx, cz = quarter.middle
            square = {c: b for c, b in self.bare.items() if -hq.HALF <= c[0] - cx < hq.HALF and -hq.HALF <= c[2] - cz < hq.HALF}
            self.assertEqual([], ["%s at %s" % (square[c][0], c) for c in probe.loose(self.info, square)[:8]], quarter.name)
        for name, kind in nooks.NOOKS.items():
            if kind.draw.__module__ != nooks.__name__:
                continue            # a broad street's bay
            for quarter in kind.quarters:
                for long in range(kind.least, kind.most + 1):
                    for k in range(6):
                        cv = ck.Canvas(self.info, 24, "nook", "test")
                        cv.fill(-12, -2, -12, 11, 0, 11, bh.QUARTZ)
                        scene = bays.Scene(Frame(cv, 4, -2, "N"), long, quarter, "%s/%d" % (name, k), (3,) if kind.trees else ())
                        scene.deep = kind.deep
                        kind.draw(scene)
                        self.assertEqual([], ["%s %d: %s at %s" % (name, long, cv.cells[c][0], c)
                                              for c in probe.loose(self.info, cv.expanded(roots))[:8]])

    def test_each_quarter_has_a_gateway_of_its_own(self):
        looks = {}
        for lot in self.lots:
            cv = self.pool[self.picks[lot.id]]
            posts = tuple(cv.get(x, 3, cv.lo + 1) for x in (gates.LEFT, gates.RIGHT))
            across = [x for x in range(gates.RIGHT, gates.LEFT + 1) if cv.get(x, gates.HEAD, cv.lo + 1)]
            self.assertTrue(across, lot.id)
            looks.setdefault(lot.id.rsplit("_", 1)[0], set()).add(posts)
            # The arrow runs up and to the right of whoever reads the sign, and its reader faces +Z: the way is at its -X.
            (x, _, z), turn = next((c, b[1]) for c, b in cv.cells.items() if b[0] == bh.SIGN_BUILDING)
            self.assertEqual((gates.LEFT - 1, cv.lo + 1, ck.facing("N")), (x, z, turn), lot.id)
        self.assertEqual(4, len(looks))
        for name, posts in looks.items():
            for other in looks:
                self.assertFalse(other != name and posts & looks[other], "%s's and %s's" % (name, other))

    def test_every_plot_lights_itself(self):
        roots, places = bh.prefab_roots(), {}
        for quarter in self.quarters.all:
            cx, cz = quarter.middle
            here = {c: b for c, b in self.cells.items() if max(abs(c[0] - cx), abs(c[2] - cz)) <= 48}
            places[quarter.name] = light.flood(self.info, here, sky=False, origin=(0, hk.FLOOR_Y, 0), turns=0)
        feet = self.feet()
        seen = self.walked(feet)
        for lot in self.lots:
            cv, turns = self.pool[self.picks[lot.id]], hk.TURNS[lot.facing]
            drawn = cv.expanded(roots)
            tall = {(x, z) for (x, y, z), b in drawn.items() if y >= TALL and self.info.get(b[0]).solid}
            levels, dark = places[lot.id.rsplit("_", 1)[0]], []
            for x in range(cv.lo, cv.hi + 1):
                for z in range(cv.lo, cv.hi + 1):
                    tx, tz = iso.turn_point(x, z, turns)
                    c = (tx + lot.cx, tz + lot.cz)
                    minds = -2 <= x <= 1 and z < -3 or any((x + a, z + b) in tall for a in range(-BESIDE, BESIDE + 1)
                                                          for b in range(-BESIDE, BESIDE + 1))
                    if minds and c in seen and max(light.at_feet(levels, (c[0], min(feet[c]), c[1]))) < PLOT_DARK:
                        dark.append((x, z))
            self.assertEqual([], dark[:8], lot.id)
            shows = [c for c, b in drawn.items() if c[1] >= HIGH and c[2] > cv.lo + 2 and light.lamps(self.info, {c: b})]
            self.assertTrue(shows, "%s has no light of its own at row %d" % (lot.id, HIGH))

    def test_no_block_here_opens_burns_or_runs(self):
        for drawing in [self.tiles] + self.pool:
            self.assertEqual([], ck.spill_problems(drawing, self.info, bh.prefab_roots()))
        for cv in list(self.tiles.canvases) + self.pool:
            for c, (name, _) in cv.expanded(bh.prefab_roots()).items():
                if c in cv.cells and c not in cv.children:
                    self.assertFalse(any(word in name for word in WORKED), "%s at %s" % (name, c))
                    self.assertIsNone(self.harm(name), "%s at %s" % (name, c))
        high = [c for c in self.cells if c[1] >= TOP and self.streets.edge(c[0], c[2]) < NEAR_EDGE]
        self.assertEqual([], high[:8])

    def harm(self, name):
        """Why the block `name` may not stand in a lane or a plot, read from its own file and its parents', or None."""
        block = self.info._doc(bi.base_id(name)).get("BlockType") or {}
        touched = [on for kind, on in (block.get("Interactions") or {}).items() if kind.startswith("Collision")]
        return ("is worked at" if block.get("Bench") else "holds things" if hk.container(self.info, name)
                else "is a door" if block.get("IsDoor") else "explodes" if block.get("ExplosionConfig")
                else "hurts" if block.get("DamageToEntities")
                or any(self.hurts(on) for on in touched) else None)

    def hurts(self, node, seen=()):
        """Does an interaction, one it names or an effect it gives deal damage? Its `Type` is a word of the engine's, and
        some of the game's own test interactions are named by one."""
        if isinstance(node, dict):
            effect = self.effect(node.get("EffectId"))
            return ("DamageCalculator" in node or "DamageCalculator" in effect
                    or (effect.get("StatModifiers") or {}).get("Health", 0) < 0
                    or any(self.hurts(v, seen) for k, v in node.items() if k not in ("Type", "EffectId")))
        if isinstance(node, list):
            return any(self.hurts(v, seen) for v in node)
        if not isinstance(node, str) or node in seen:
            return False
        return any(self.hurts(doc, seen + (node,))
                   for doc in documents("Item/Interactions", "Item/RootInteractions").get(node, ()))

    def effect(self, node):
        """The entity effect an interaction gives, by its id or written out there, over the one it is a child of."""
        own = documents("Entity/Effects").get(node, [{}])[0] if isinstance(node, str) else node or {}
        return {**self.effect(own["Parent"]), **own} if own.get("Parent") else own

    def test_what_may_not_stand_here_is_known(self):
        for name, why in (("Furniture_Village_Door", "is a door"), ("Plant_Cactus_1", "hurts"),
                          ("Plant_Bush_Bramble", "hurts"), ("Fluid_Lava", "hurts"), ("Deco_Fire", "hurts"),
                          ("Furniture_Village_Brazier", "hurts"), ("Furniture_Crude_Brazier", "hurts"),
                          ("Deco_Campfire_Off", "hurts"), ("Plant_Crop_Mushroom_Boomshroom_Small", "explodes")):
            self.assertEqual(why, self.harm(name), name)
        # A web's effect only slows.
        for name in (bh.QUARTZ, bh.BARREL, bh.GOBLIN_BRAZIER, bh.KWEEBEC_LANTERN, "Plant_Fern", "Deco_SpiderWeb"):
            self.assertIsNone(self.harm(name), name)

    def test_water_is_held_as_the_game_holds_it(self):
        def pool(rim, spawned=None):
            cv = ck.Canvas(self.info, 24, "pool", "test")
            cv.fill(-1, -1, -1, 1, 0, 1, bh.QUARTZ)
            cv.pour(0, 0, 0)
            if spawned:
                cv.children[(1, 0, 0)] = (spawned, 0)
            else:
                cv.put(1, 0, 0, rim)
            return ck.spill_problems(cv, self.info, bh.prefab_roots())
        snow = next(n for n in sorted(self.info.items) if self.info.exists(n) and ck.dams(self.info, n)
                    and not self.info.get(n).full)
        for rim in (bh.QUARTZ, snow):           # a cube holds it, whatever its hitbox
            self.assertEqual([], pool(rim), rim)
        for rim in (bh.QUARTZ_HALF, bh.BARREL, "Plant_Fern", "Empty"):
            self.assertEqual(1, len(pool(rim)), rim)
        self.assertEqual(1, len(pool(None, "No.Such_Prefab")))      # a marker is air; what it paints is what counts
        root = tempfile.mkdtemp()
        try:
            for name, block in (("Wall", bh.QUARTZ), ("Post", "Wood_Hardwood_Fence")):
                pio.write_json(os.path.join(root, name + pio.PREFAB_SUFFIX),
                               pio.prefab_doc((0, 0, 0), [((0, 0, 0), {"name": block})], []))
                cv = ck.Canvas(self.info, 24, "pool", "test")
                cv.fill(-1, -1, -1, 1, 0, 1, bh.QUARTZ)
                cv.pour(0, 0, 0)
                cv.spawn(1, 0, 0, name)
                self.assertEqual(0 if name == "Wall" else 1, len(ck.spill_problems(cv, self.info, [root])), name)
        finally:
            shutil.rmtree(root)

    def test_every_walk_is_lit(self):
        for quarter in self.quarters.all:
            cx, cz = quarter.middle
            here = {c: b for c, b in self.bare.items() if max(abs(c[0] - cx), abs(c[2] - cz)) <= 48}
            levels = light.flood(self.info, here, sky=False, origin=(0, hk.FLOOR_Y, 0), turns=0)
            walks = [lane.cell(lane.t(n), c) for lane in quarter.lanes for n in range(lane.long) for c in lane.walk(n)]
            lanes = [max(light.at_feet(levels, (x, 1.0, z))) for x, z in walks]
            square = [max(light.at_feet(levels, (x, 1.0, z))) for x, z in self.centre(quarter)]
            self.assertEqual([], light.dark(levels, [(x, 1.0, z) for x, z in walks], DARK)[:8], quarter.name)
            self.assertGreaterEqual(min(square), DARK, quarter.name)
            self.assertGreater(sum(square) / len(square), sum(lanes) / len(lanes), "%s's square" % quarter.name)
            for lane in quarter.lanes:
                for door in lane.doors:
                    for s, lot in zip((-1, 1), lane.lots):
                        way = {c: max(light.at_feet(levels, (c[0], 1.0, c[1]))) for c in lane.way_in(door, s)}
                        self.assertGreaterEqual(min(way.values()), DARK, "the way into %s" % lot.id)
                        beside = [max(light.at_feet(levels, (x, 1.0, z))) for u in range(-2, 2)
                                  for c in lane.walk(lane.n(door + u)) for x, z in [lane.cell(door + u, c)]]
                        self.assertGreater(sum(way.values()) / len(way), sum(beside) / len(beside), "the way into %s" % lot.id)


if __name__ == "__main__":
    unittest.main()
