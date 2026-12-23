"""The ring road round the whole hub, the walk with the view: a trodden road, and on its rim side low walls and fences in
runs with gaps between, a bench where a landmark comes into sight, a milestone at each broad street's end, flowers and
boulders in groups, and by the market's corner a cart being loaded. Quieter than a broad street. hub_streets.py draws it.

What stands where is WALKS: each half of a side, from the path to its overlook out to the hub's corner. A wall, a fence
and a bench each bring a light of their own; `light_road` then sets small lamps (LAMPS) along the rim and on the verge by
the lots wherever the road would be darker than LIT at night. A new lamp is one function here and one line in LAMPS.
"""
from collections import namedtuple

import build_hub as bh
import hubkit as hk
from hub_bays import SOFT
from hub_lamps import STONES
from hub_landings import BRIGHT
from buildkit import canvas as ck
from buildkit import light
from buildkit.canvas import NORMAL
from buildkit.frame import Frame
from buildkit.noise import salted_noise
from buildkit.shapes import one_of, patches

ROAD = [(bh.QUARTZ_COBBLE, 5), ("Soil_Pathway", 4), ("Soil_Gravel", 1)]
OPEN = 4                    # half the opening kept at each side's middle, for the paths to the overlooks
LIT = 5                     # the least light, at night, in any cell of the road
GROWN = SOFT + ("Plant_Flower", "Plant_Moss_Rug")    # what grows on the ground there, for a lamp to take the place of
RIM, VERGE = 1, 7           # the rows a lamp stands in, in cells from the hub's edge: the rim, and the grass by the lots


def ground(streets, x, z):
    """Cobble and trodden earth, its outer edge wandering into the meadow's turf, a grass verge along the lots."""
    e = streets.edge(x, z)
    a = x if abs(z + 0.5) > abs(x + 0.5) else z
    if min(abs(x + 0.5), abs(z + 0.5)) < OPEN:
        return bh.QUARTZ_COBBLE
    if e == 7:
        return bh.GRASS if streets.on_lot(*_inward(x, z)) else patches("road", ROAD, 3)(x, 0, z)
    ragged = 1.6 + 2.6 * (salted_noise(a, 7 if x + z > 0 else 91, 5, "road-edge") - 0.5)
    if e < ragged:
        return bh.GRASS
    if salted_noise(x, z, 4, "road-turf") > 0.93:
        return bh.GRASS
    return patches("road", ROAD, 3)(x, 0, z)


def _inward(x, z):
    """The cell next to (x, z) toward the hub's middle, across the ring road."""
    if abs(z + 0.5) >= abs(x + 0.5):
        return x, z + (1 if z < 0 else -1)
    return x + (1 if x < 0 else -1), z


# ---------------------------------------------------------------------------------------------------------------
# What stands at the road's rim side, on a frame facing the road: j 0 to 2 its room, j 2 the hub's last row. `far` is the
# way along `i` (1 or -1) that leads on to the hub's corner, `n` the cells it has. A piece with a light of its own returns
# (the name in LAMPS of the kind it is like, the light's cell i, y, j).


def road_bench(f, far, n, salt):
    """A bench turned along the road to the landmark that has just come into sight, a bush behind it, a bowl of fire
    beyond."""
    f.fill(-1, 0, 0, 1, 0, 2, bh.QUARTZ_COBBLE)
    f.put(0, 1, 1, "Furniture_Village_Bench", "left" if far > 0 else "right")
    f.put(far * 2, 1, 1, "Plant_Leaves_Beech")
    f.put(far * 2, 1, 2, "Plant_Leaves_Beech")
    f.put(far * 2, 2, 2, "Plant_Leaves_Beech")
    f.put(-far, 1, 2, "Furniture_Village_Pot")
    f.fill(min(3 * far, 5 * far), 0, 0, max(3 * far, 5 * far), 0, 2, bh.QUARTZ_COBBLE)
    fire(Frame(f.cv, *f.at(far * 4, 1), f.front), far, ("Rock_Stone_Cobble_Mossy", "Rock_Quartzite_Cobble_Half"))
    return "fire", (far * 4, 1, 1)


def road_wall(f, far, n, salt):
    """A run of field wall, a taller stone at each end and a lantern on the first, a gap fallen in it here and there."""
    for i in range(n):
        end = i in (0, n - 1)
        fallen = not end and salted_noise(f.x + i, f.z + i, 2, salt) > 0.72
        f.put(far * i, 1, 1, "Rock_Quartzite_Cobble_Half" if fallen else
              "Rock_Stone_Cobble_Mossy" if one_of(range(3), salt, i, 0, 0) else bh.QUARTZ_COBBLE)
        if end:
            f.put(far * i, 2, 1, "Rock_Stone_Cobble_Mossy")
        elif not fallen and i % 3:
            f.put(far * i, 2, 1, "Rock_Quartzite_Cobble_Half")
        if one_of(range(3), salt + "/foot", i, 0, 0) == 0:
            f.put(far * i, 1, 0, one_of(("Plant_Fern", "Plant_Bush", "Plant_Moss_Rug_Green"), salt, i, 1, 0))
    f.put(0, 3, 1, bh.KWEEBEC_LANTERN)
    return "wall", (0, 3, 1)


def road_fence(f, far, n, salt):
    """A run of rail fence between posts, tall grass along it, a lantern on its first post."""
    for i in range(n):
        if i == 0:
            f.put(far * i, 1, 1, "Wood_Goldenwood_Ornate")
            f.put(far * i, 2, 1, "Deco_Lantern")
        elif i % 4 == 0 or i == n - 1:
            f.column(far * i, 1, 1, 2, "Wood_Goldenwood_Beam")
        else:
            f.rail(far * i, 1, 1, "Wood_Goldenwood_Fence")
        if one_of(range(3), salt, i, 0, 0) == 0:
            f.put(far * i, 1, 2, "Plant_Grass_Lush")
    return "fence", (0, 2, 1)


def road_milestone(f, far, n, salt):
    """The stone at a broad street's end: a squared block on a worn foot, a carved face to the road, moss on its head."""
    for i in (-1, 0, 1):
        for j in (0, 1, 2):
            if (i, j) != (0, 1):
                f.put(i, 0, j, "Rock_Marble_Cobble")
    f.put(0, 1, 1, bh.MARBLE_BRICK)
    f.put(0, 2, 1, bh.MARBLE_DECO)
    f.put(0, 3, 1, "Rock_Marble_Brick_Half")
    f.put(-far, 1, 1, "Rock_Marble_Brick_Half")
    f.put(far, 1, 1, "Rock_Marble_Brick_Half")
    f.put(far, 1, 2, "Plant_Flower_Common_White")


def road_rocks(f, far, n, salt):
    """Boulders and brambly green at the road's edge."""
    for i, j, high in ((-1, 1, 2), (0, 1, 2), (0, 2, 1), (1, 2, 1), (-1, 2, 2), (2, 1, 1)):
        for y in range(1, high + 1):
            f.put(i, y, j, "Rock_Quartzite" if (i + j + y) % 3 else bh.MOSS)
        if (i + j) % 2:
            f.put(i, high + 1, j, "Plant_Moss_Rug_Green")
    for i, j, plant in ((-2, 1, "Plant_Fern"), (-2, 2, "Plant_Bush"), (3, 2, "Plant_Bush_Green"), (1, 1, "Plant_Fern_Tall")):
        f.put(i, 1, j, plant)


def road_bushes(f, far, n, salt):
    """A clump of bushes with flowers spread round it."""
    for i, j, plant in ((-2, 1, "Plant_Bush_Green"), (-1, 2, "Plant_Bush"), (0, 1, "Plant_Leaves_Beech"),
                        (0, 2, "Plant_Leaves_Beech"), (1, 2, "Plant_Leaves_Beech"), (1, 1, "Plant_Flower_Tall_Violet"),
                        (2, 2, "Plant_Bush_Green"), (-1, 1, "Plant_Flower_Common_Yellow2")):
        f.put(i, 1, j, plant)
    f.put(0, 2, 2, "Plant_Leaves_Beech")
    for i in range(-4, 6):
        for j in (0, 1, 2):
            if f.get(i, 1, j) is None and salted_noise(f.x + i, f.z + j, 3, salt) > 0.45:
                f.put(i, 0, j, bh.GRASS)
                f.put(i, 1, j, one_of(FLOWERS, "road-flowers", f.x, 0, f.z))


def road_flowers(f, far, n, salt):
    """Wildflowers in a drift, two kinds to it, a boulder in the middle of them."""
    first = one_of(range(len(FLOWERS)), salt, 0, 0, 0)
    f.put(1, 1, 1, "Rock_Quartzite")
    f.put(1, 1, 2, "Rock_Quartzite")
    f.put(2, 1, 1, bh.MOSS)
    f.put(1, 2, 2, bh.MOSS_RUG)
    for i in range(-5, 8):
        for j in (0, 1, 2):
            if f.get(i, 1, j) is None and salted_noise(f.x + 2 * i, f.z + 2 * j, 3, salt) > 0.3 + 0.05 * abs(i - 1):
                f.put(i, 0, j, bh.GRASS)
                f.put(i, 1, j, FLOWERS[(first + (salted_noise(i, j, 3, salt + "/two") > 0.5)) % len(FLOWERS)])


FLOWERS = ("Plant_Flower_Common_Red2", "Plant_Flower_Common_Yellow2", "Plant_Flower_Tall_Violet",
           "Plant_Flower_Common_White", "Plant_Flower_Common_Blue2")


def road_cart(f, far, n, salt):
    """A trader's cart drawn off the road, half its load still on the ground."""
    f.fill(-3, 0, 0, 5, 0, 2, patches("cart-ground", [("Soil_Pathway", 3), (bh.QUARTZ_COBBLE, 1)], 2))
    cells = [f.at(i, j) for i in (0, 1) for j in (1, 2)]
    bh.hub_stand(f.cv, min(x for x, _ in cells), min(z for _, z in cells), bh.CART[0], 0)
    f.put(-2, 1, 2, bh.CRATE, "front")
    f.put(-2, 2, 2, "Furniture_Village_Crate")
    f.put(-3, 1, 2, "Furniture_Village_Crate")
    f.put(-3, 2, 2, "Plant_Crop_Pumpkin_Item")
    f.put(-2, 1, 1, bh.SACK, "front")
    f.put(3, 1, 2, bh.BARREL)
    f.put(3, 1, 1, bh.CRATE, "front")
    f.put(4, 1, 2, "Ingredient_Hay")
    f.put(5, 1, 2, "Plant_Hay_Bundle")


def road_crates(f, far, n, salt):
    """Crates and barrels stacked for the market."""
    f.fill(-2, 0, 0, 3, 0, 2, patches("cart-ground", [("Soil_Pathway", 3), (bh.QUARTZ_COBBLE, 1)], 2))
    for i, j, high in ((0, 1, 1), (0, 2, 2), (1, 2, 2), (1, 1, 1), (2, 2, 1)):
        for y in range(1, high + 1):
            old = (i + y + j) % 2
            f.put(i, y, j, bh.CRATE if old else "Furniture_Village_Crate", "front" if old else None)
    f.put(-1, 1, 2, bh.BARREL)
    f.put(-1, 1, 1, bh.SACK, "front")
    f.put(0, 2, 1, "Plant_Crop_Pumpkin_Item")
    f.put(3, 1, 1, "Deco_Bucket")


# ---------------------------------------------------------------------------------------------------------------
# The lamps between them, each one cell deep and three long at most on a frame facing the road, `d` the side (1 or -1) it
# leans to, `stone` its quarter's (block, half)


def post(f, d, stone):
    """A short post with a lantern hung under its arm, along the road."""
    f.put(0, 1, 0, bh.QUARTZ_PILLAR_BASE)
    f.column(0, 0, 2, 3, "Wood_Darkwood_Beam")
    f.put(0, 4, 0, "Wood_Darkwood_Ornate")
    f.put(d, 4, 0, "Wood_Darkwood_Planks")
    f.put(d, 3, 0, "Deco_Lantern_Ceiling")


def low_stone(f, d, stone):
    """A lantern left on a stone."""
    f.put(0, 1, 0, stone[0])
    f.put(d, 1, 0, stone[1])
    f.put(0, 2, 0, bh.KWEEBEC_LANTERN)


def stump(f, d, stone):
    """A lantern on the stump of a felled tree, a fern at its foot."""
    f.put(0, 1, 0, bh.TRUNK)
    f.put(0, 2, 0, "Deco_Lantern")
    f.put(d, 1, 0, "Plant_Fern")


def gatepost(f, d, stone):
    """The end of an old rail fence, a lantern on its last post."""
    f.put(0, 1, 0, "Wood_Goldenwood_Ornate")
    f.put(0, 2, 0, "Deco_Lantern")
    f.rail(d, 1, 0, "Wood_Goldenwood_Fence")
    f.put(-d, 1, 0, "Plant_Grass_Lush")


def wall_end(f, d, stone):
    """What stands of a field wall, a lantern on its end stone."""
    f.put(0, 1, 0, stone[0])
    f.put(0, 2, 0, "Rock_Stone_Cobble_Mossy")
    f.put(0, 3, 0, bh.KWEEBEC_LANTERN)
    f.put(d, 1, 0, stone[0])
    f.put(-d, 1, 0, stone[1])


def fire(f, d, stone):
    """A low bowl of fire between two stones."""
    f.put(0, 1, 0, "Furniture_Jungle_Brazier")
    f.put(d, 1, 0, stone[0])
    f.put(-d, 1, 0, stone[1])


Lamp = namedtuple("Lamp", "draw light side high rows")
LAMPS = {   # the design, its light, how far that hangs to the side it leans to and in which row, and where it may stand
    "post": Lamp(post, "Deco_Lantern_Ceiling", 1, 3, (RIM, VERGE)),
    "stone": Lamp(low_stone, bh.KWEEBEC_LANTERN, 0, 2, (RIM, VERGE)),
    "stump": Lamp(stump, "Deco_Lantern", 0, 2, (RIM, VERGE)),
    "fence": Lamp(gatepost, "Deco_Lantern", 0, 2, (RIM,)),
    "wall": Lamp(wall_end, bh.KWEEBEC_LANTERN, 0, 3, (RIM,)),
    "fire": Lamp(fire, "Furniture_Jungle_Brazier", 0, 1, (RIM,)),
}
Light = namedtuple("Light", "along kind cell")      # `along` its place on the way round (`along`), `kind` its LAMPS name


def along(streets, x, z):
    """How far round the hub (x, z) lies, in cells from the north-west corner, with the sun."""
    lo, hi = streets.hub.lo, streets.hub.hi
    long = hi - lo + 1
    near = [z - lo, hi - x, hi - z, x - lo]
    side = near.index(min(near))
    return side * long + (x - lo, z - lo, hi - x, hi - z)[side]


def crossing(tiles, streets):
    """At the middle of each side, where the path to the overlook comes in and no lamp may stand, a round of pale stone
    with two glowing ones on the path's line."""
    lo, hi = streets.hub.lo, streets.hub.hi
    for (x, z), (u, v) in (((0, lo + 3), (1, 0)), ((hi - 3, 0), (0, 1)), ((0, hi - 3), (1, 0)), ((lo + 3, 0), (0, 1))):
        for a in range(-3, 3):
            for b in range(-2, 3):
                d = abs(a + 0.5) - 0.5 + abs(b)
                if d < 3:
                    tiles.put(x + a * u + b * v, 0, z + a * v + b * u, (BRIGHT, "Rock_Marble_Cobble", bh.QUARTZ_SMOOTH)[int(d)])


def light_road(tiles, streets):
    """Lamps wherever a cell of the road is darker than LIT, one after another round the hub: each where it lights the
    most dark cells beside the first one left, never the kind of the light before or after it; where no lamp has a place,
    a glowing stone (`heart`). Their reach is counted by steps, and what a wall or a cube's border keeps dark shows in the
    next round, by the game's own flood. Call it last: it sees every other light and leaves standing what stands."""
    lo, hi = streets.hub.lo, streets.hub.hi
    crossing(tiles, streets)
    road = [(x, z) for x in range(lo, hi + 1) for z in range(lo, hi + 1) if streets.edge(x, z) < VERGE + 1]
    info = tiles.canvases[0].info
    for _ in range(6):
        cells = {}
        for cv in tiles.canvases:
            if streets.edge(cv.x0, cv.z0) < VERGE + 1 or streets.edge(cv.x1, cv.z1) < VERGE + 1:
                cells.update({c: b for c, b in cv.expanded(bh.prefab_roots(), clip=False).items()
                              if -1 <= streets.edge(c[0], c[2]) < 24})
        level = {}
        for inside in (lambda x, z: z < lo + 24, lambda x, z: x > hi - 24, lambda x, z: z > hi - 24, lambda x, z: x < lo + 24):
            strip = {c: b for c, b in cells.items() if inside(c[0], c[2])}
            for c, l in light.flood(info, strip, sky=False, origin=(0, hk.FLOOR_Y, 0)).items():
                if c[1] in (1, 2):
                    level[c] = max(max(l), level.get(c, 0))
        dark = {(x, z) for x, z in road
                if level.get((x, 2 if cells.get((x, 1, z), ("",))[0].endswith("_Half") else 1, z), LIT) < LIT}
        if not dark:
            return
        for x, z in sorted(dark, key=lambda c: (along(streets, *c), c)):
            if (x, z) in dark and not _lamp_near(tiles, streets, info, cells, dark, x, z):
                heart(tiles, streets, dark, x, z)
    raise ck.DrawError("the ring road stays dark at %s" % sorted(dark)[:8])


def _lamp_near(tiles, streets, info, cells, dark, x, z):
    """Set a lamp that lights (x, z) and take the `dark` cells it lights out: of the kinds that light nearly as many as any
    could, the one longest not used, where it lights the most. False with no place."""
    found = []
    for kind, lamp in LAMPS.items():
        glow = max(light.look(info, lamp.light)[1])
        for u in range(x - 9, x + 10):
            for v in range(z - 9 + abs(u - x), z + 10 - abs(u - x)):
                e = streets.edge(u, v)
                if e not in lamp.rows or not _stands(tiles, streets, cells, u, v, kind):
                    continue
                f = Frame(tiles, u, v, _facing(streets, u, v))
                d = one_of((-1, 1), "road-lean", u, 0, v)
                a, b = f.at(d * lamp.side)
                reach = glow - LIT - (lamp.high - 1)
                if abs(a - x) + abs(b - z) <= reach:
                    lit = [c for c in dark if abs(c[0] - a) + abs(c[1] - b) <= reach]
                    used = [n for n, l in enumerate(tiles.road_lights) if l.kind == kind]
                    found.append((used[-1] if used else -1, -len(lit), u, v, kind, f, d, lit, (a, lamp.high, b)))
    if not found:
        return False
    enough = 0.75 * min(o[1] for o in found)
    *_, kind, f, d, lit, at = min((o for o in found if o[1] <= enough), key=lambda o: o[:5])
    LAMPS[kind].draw(f, d, STONES[bh.corner(f.x, f.z)])
    for i in (-1, 0, 1):
        a, b = f.at(i)
        cells[a, 1, b] = ("Taken", 0)
    tiles.road_lights.append(Light(along(streets, *at[::2]), kind, at))
    dark.difference_update(lit)
    return True


def heart(tiles, streets, dark, x, z):
    """A round of pale stone in the road's cobble, a glowing one at its heart, by the middle of the road next to (x, z)."""
    near = [(u, v) for u in range(x - 4, x + 5) for v in range(z - 4, z + 5) if streets.edge(u, v) in (3, 4, 5)]
    a, b = min(near, key=lambda c: (abs(c[0] - x) + abs(c[1] - z) > 5,
                                    -sum(abs(c[0] - u) + abs(c[1] - v) <= 8 for u, v in dark), c))
    for u in range(a - 2, a + 3):
        for v in range(b - 2, b + 3):
            d = abs(u - a) + abs(v - b)
            if d < 3:
                tiles.put(u, 0, v, (BRIGHT, "Rock_Marble_Cobble", bh.QUARTZ_SMOOTH)[d])
    tiles.road_hearts.append((a, b))
    dark.difference_update({c for c in dark if abs(c[0] - a) + abs(c[1] - b) <= 8} | {(x, z)})


def _facing(streets, x, z):
    """The side a lamp at (x, z) shows to the road's middle."""
    side = "NESW"[int(along(streets, x, z) // (streets.hub.hi - streets.hub.lo + 1))]
    inward = {"N": "S", "S": "N", "E": "W", "W": "E"}
    return inward[side] if streets.edge(x, z) < VERGE else side


def _stands(tiles, streets, cells, x, z, kind):
    """May a lamp of `kind` stand at (x, z), its two neighbours along the road with it: in one row, on bare ground or what
    only grows there, clear of the open middle and every way in, on the verge before a lot alone, and no light of its
    kind next to it on the way round?"""
    f = Frame(None, x, z, _facing(streets, x, z))
    e = streets.edge(x, z)
    for i in (-1, 0, 1):
        a, b = f.at(i)
        if streets.edge(a, b) != e or min(abs(a + 0.5), abs(b + 0.5)) < OPEN + 1 or streets.on_way(a, b) \
                or e == VERGE and not streets.on_lot(*_inward(a, b)):
            return False
        if any((a, y, b) in cells and not (y == 1 and cells[a, y, b][0].startswith(GROWN)) for y in (1, 2, 3, 4)):
            return False
    here = along(streets, x, z)
    order = sorted(tiles.road_lights)
    before = [l for l in order if l.along <= here] or order
    after = [l for l in order if l.along > here] or order
    return not order or kind not in (before[-1].kind, after[0].kind)


# Each half of a side, [(cells out from the side's middle, piece, its length)]; the halves take them by turns, so the two
# halves of a side differ and so do two facing sides.
WALKS = (
    ((9, road_wall, 9), (21, road_flowers, 1), (31, road_milestone, 1), (50, road_fence, 11), (67, road_rocks, 1),
     (74, road_wall, 9), (88, road_flowers, 1), (98, road_bench, 1), (107, road_fence, 9)),
    ((12, road_fence, 9), (25, road_bushes, 1), (48, road_milestone, 1), (54, road_wall, 10),
     (69, road_flowers, 1), (78, road_fence, 11), (94, road_rocks, 1), (102, road_bench, 1), (110, road_wall, 7)),
    ((9, road_fence, 9), (23, road_rocks, 1), (31, road_milestone, 1), (52, road_flowers, 1), (62, road_bushes, 1),
     (66, road_fence, 9), (81, road_bushes, 1), (89, road_wall, 8), (102, road_bench, 1), (111, road_flowers, 1)),
)
MARKET = {("S", -1): road_cart, ("W", 1): road_crates}      # what stands by the market's corner, from MARKET_FROM cells out
MARKET_FROM = 85            # ...in place of the rest of the half: a bench BENCH cells out, then this at GOODS
BENCH, GOODS = 90, 107


def draw(tiles, streets):
    """What stands at the ring road's rim side, never by an end of a broad street nor across the open middle of a side,
    and grass and flowers on its turf."""
    tiles.road_lights, tiles.road_hearts = [], []
    for n, (side, front) in enumerate((("N", "S"), ("E", "W"), ("S", "N"), ("W", "E"))):    # round with the sun
        nx, nz = NORMAL[front]
        for k, sign in enumerate((-1, 1)):
            far = sign * (1 if sum(Frame(None, 0, 0, front).at(1)) > 0 else -1)
            walk, goods = WALKS[(2 * n + k) % len(WALKS)], MARKET.get((side, sign))
            if goods:
                walk = [p for p in walk if p[0] + p[2] < MARKET_FROM] + [(BENCH, road_bench, 1), (GOODS, goods, 1)]
            for a, piece, long in walk:
                lamp = stand_at(tiles, nx, nz, front, sign * a, piece, far, long)
                if lamp:
                    kind, at = lamp
                    tiles.road_lights.append(Light(along(streets, *at[::2]), kind, at))
    plants = ck.pick(bh.MEADOW_PLANTS, "road-plants")
    for lot in streets.hub.lots:
        x0, z0, x1, z1 = lot.floor
        for z in range(z0, z1 + 1):
            for x in range(x0, x1 + 1):
                if streets.edge(x, z) < 8 and tiles.get(x, 0, z) == bh.GRASS and tiles.get(x, 1, z) is None \
                        and salted_noise(x, z, 3, "road-meadow") > 0.45 and one_of(range(10), "road-sow", x, 0, z) < 5:
                    tiles.put(x, 1, z, plants(x, 1, z))


def stand_at(tiles, nx, nz, front, a, piece, far, long):
    """Draw `piece` `a` cells along its side; (the kind of the light it brings, that light's cell), or None."""
    x, z = (a, -120 if nz > 0 else 119) if nz else (-120 if nx > 0 else 119, a)
    f = Frame(tiles, x + 2 * nx, z + 2 * nz, front)
    if long == 1:
        f.fill(-1, 0, 0, 1, 0, 2, bh.GRASS)
    lamp = piece(f, far, long, "road%d,%d" % (x, z))
    if lamp:
        kind, (i, y, j) = lamp
        x, z = f.at(i, j)
        return kind, (x, y, z)
