"""The ring road round the whole hub, the walk with the view: a trodden road, and on its rim side low walls and fences in
runs with gaps between, a bench where a landmark comes into sight, a milestone at each broad street's end, flowers and
boulders in groups, and by the market's corner a cart being loaded. Quieter than a broad street. hub_streets.py draws it.

What stands where is WALKS: each half of a side, from the path to its overlook out to the hub's corner.
"""

import build_hub as bh
from buildkit import canvas as ck
from buildkit.canvas import NORMAL
from buildkit.frame import Frame
from buildkit.noise import salted_noise
from buildkit.shapes import one_of, patches

ROAD = [(bh.QUARTZ_COBBLE, 5), ("Soil_Pathway", 4), ("Soil_Gravel", 1)]
OPEN = 4                    # half the opening kept at each side's middle, for the paths to the overlooks


def ground(streets, x, z):
    """Cobble and trodden earth, its outer edge wandering into the meadow's turf, a grass verge along the lots."""
    e = streets.edge(x, z)
    a = x if abs(z + 0.5) > abs(x + 0.5) else z
    if min(abs(x + 0.5), abs(z + 0.5)) <= OPEN - 1:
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
# way along `i` (1 or -1) that leads on to the hub's corner, `n` the cells it has.


def road_lamp(f, far, n, salt):
    """A plain post with one warm lantern over the road."""
    f.put(0, 1, 1, bh.QUARTZ_PILLAR_BASE)
    f.column(0, 1, 2, 5, "Wood_Darkwood_Beam")
    f.put(0, 6, 1, "Wood_Darkwood_Ornate")
    f.put(0, 6, 0, "Wood_Darkwood_Planks_Half")
    f.put(0, 5, 0, "Deco_Lantern_Ceiling")


def road_bench(f, far, n, salt):
    """A bench turned along the road to the landmark that has just come into sight, a lamp and a bush behind it."""
    f.fill(-1, 0, 0, 1, 0, 2, bh.QUARTZ_COBBLE)
    f.put(0, 1, 1, "Furniture_Village_Bench", "left" if far > 0 else "right")
    f.put(far * 2, 1, 1, "Plant_Leaves_Beech")
    f.put(far * 2, 1, 2, "Plant_Leaves_Beech")
    f.put(far * 2, 2, 2, "Plant_Leaves_Beech")
    f.put(-far, 1, 2, "Furniture_Village_Pot")
    g = Frame(f.cv, *f.at(far * 4), f.front)
    g.fill(0, 0, 0, 0, 0, 2, bh.GRASS)
    road_lamp(g, far, 1, salt)


def road_wall(f, far, n, salt):
    """A run of field wall, a taller stone at each end, a gap fallen in it here and there."""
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


def road_fence(f, far, n, salt):
    """A run of rail fence between posts, tall grass along it."""
    for i in range(n):
        if i % 4 == 0 or i == n - 1:
            f.column(far * i, 1, 1, 2, "Wood_Goldenwood_Beam")
        else:
            f.rail(far * i, 1, 1, "Wood_Goldenwood_Fence")
        if one_of(range(3), salt, i, 0, 0) == 0:
            f.put(far * i, 1, 2, "Plant_Grass_Lush")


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


# Each half of a side, [(cells out from the side's middle, piece, its length)]; the halves take them by turns, so the two
# halves of a side differ and so do two facing sides.
WALKS = (
    ((9, road_wall, 9), (21, road_flowers, 1), (31, road_milestone, 1), (50, road_fence, 11), (67, road_rocks, 1),
     (74, road_wall, 9), (88, road_flowers, 1), (98, road_bench, 1), (107, road_fence, 9)),
    ((8, road_lamp, 1), (12, road_fence, 9), (25, road_bushes, 1), (48, road_milestone, 1), (54, road_wall, 10),
     (69, road_flowers, 1), (78, road_fence, 11), (94, road_rocks, 1), (102, road_bench, 1), (110, road_wall, 7)),
    ((9, road_fence, 9), (23, road_rocks, 1), (31, road_milestone, 1), (52, road_flowers, 1), (62, road_lamp, 1),
     (66, road_fence, 9), (81, road_bushes, 1), (89, road_wall, 8), (102, road_bench, 1), (111, road_flowers, 1)),
)
MARKET = {("S", -1): road_cart, ("W", 1): road_crates}      # what stands by the market's corner, from MARKET_FROM cells out
MARKET_FROM = 85            # ...in place of the rest of the half: a bench BENCH cells out, then this at GOODS
BENCH, GOODS = 90, 107


def draw(tiles, streets):
    """What stands at the ring road's rim side, never by an end of a broad street nor across the open middle of a side,
    and grass and flowers on its turf."""
    for n, (side, front) in enumerate((("N", "S"), ("E", "W"), ("S", "N"), ("W", "E"))):    # round with the sun
        nx, nz = NORMAL[front]
        for k, sign in enumerate((-1, 1)):
            far = sign * (1 if sum(Frame(None, 0, 0, front).at(1)) > 0 else -1)
            walk, goods = WALKS[(2 * n + k) % len(WALKS)], MARKET.get((side, sign))
            if goods:
                walk = [p for p in walk if p[0] + p[2] < MARKET_FROM] + [(BENCH, road_bench, 1), (GOODS, goods, 1)]
            for a, piece, long in walk:
                stand_at(tiles, nx, nz, front, sign * a, piece, far, long)
    plants = ck.pick(bh.MEADOW_PLANTS, "road-plants")
    for lot in streets.hub.lots:
        x0, z0, x1, z1 = lot.floor
        for z in range(z0, z1 + 1):
            for x in range(x0, x1 + 1):
                if streets.edge(x, z) < 8 and tiles.get(x, 0, z) == bh.GRASS and tiles.get(x, 1, z) is None \
                        and salted_noise(x, z, 3, "road-meadow") > 0.45 and one_of(range(10), "road-sow", x, 0, z) < 5:
                    tiles.put(x, 1, z, plants(x, 1, z))


def stand_at(tiles, nx, nz, front, a, piece, far, long):
    x, z = (a, -120 if nz > 0 else 119) if nz else (-120 if nx > 0 else 119, a)
    f = Frame(tiles, x + 2 * nx, z + 2 * nz, front)
    if long == 1:
        f.fill(-1, 0, 0, 1, 0, 2, bh.GRASS)
    piece(f, far, long, "road%d,%d" % (x, z))
