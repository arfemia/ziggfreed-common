"""What the hub's broad streets lead to: the four plaza squares where two of them cross, the marker where a lane comes
in and what stands at each end. hub_streets.py places them; the lamps are hub_lamps.py's, the ring road hub_ring.py's.

Each quarter of the hub keeps its own hand: the Kweebecs' gardens north-west, the goblin builders north-east, the
market south-west, the old temple and its water south-east.
"""
import math

import build_hub as bh
from buildkit import canvas as ck
from buildkit.canvas import NORMAL
from buildkit.frame import Frame
from buildkit.noise import salted_noise
from buildkit.outdoors import bough, crown, hung_line
from buildkit.shapes import one_of, patches

SQUARE = 8                  # half a plaza square
OLD_MAPLE = "Orbis.Trees.Maple.Stage_3.Maple_Stage3_001"


# ---------------------------------------------------------------------------------------------------------------
# The plaza squares


INNER = {   # the ground of a square's middle, by quarter, and the ring round it
    "North_West": ([(bh.GRASS, 1)], bh.MARBLE_BRICK),
    "North_East": ([("Soil_Gravel", 2), ("Soil_Pathway", 2), (bh.QUARTZ_COBBLE, 2)], bh.IRON_SMOOTH),
    "South_West": ([("Soil_Clay_Cobble_Orange", 3), (bh.QUARTZ_COBBLE, 1)], bh.QUARTZ_DECO),
    "South_East": ([("Rock_Marble_Cobble", 3), ("Rock_Stone_Brick_Mossy", 2)], bh.CHALK),
}
WORN = patches("square", [(bh.QUARTZ_SMOOTH, 5), (bh.QUARTZ, 2)], 3)


BRIGHT = "Rock_Crystal_Yellow_Block"
SPOKES = 16                 # the wedges of stone laid round a square's middle


def square_ground(quarter, u, v, x, z):
    """The paving of a square, (u, v) counted from its middle: its own ground round the centrepiece, a ring, wedges of two
    stones round that with a glowing stone at each side's middle, an outer ring, then the street's own stone."""
    r = math.hypot(u + 0.5, v + 0.5)
    middle, ring = INNER[quarter]
    if r <= 4.9:
        return ck.pick(middle, "square-" + quarter)(x, 0, z)
    if r <= 5.9:
        return ring
    if quarter == "South_East" and salted_noise(x, z, 2, "cracks") > 0.78:
        return bh.MOSS
    if r <= 7.6:
        if min(abs(u + 0.5), abs(v + 0.5)) < 1 and r > 6.4:
            return BRIGHT
        wedge = int((math.atan2(v + 0.5, u + 0.5) / (2 * math.pi) + 1.5 / SPOKES) * SPOKES) % 2
        return SPOKE_STONES[quarter][wedge]
    if r <= 8.6:
        return ring
    return WORN(x, 0, z)


SPOKE_STONES = {"North_West": ("Rock_Marble_Cobble", bh.QUARTZ_SMOOTH), "North_East": ("Rock_Stone_Brick_Smooth", bh.QUARTZ),
                "South_West": ("Rock_Sandstone_White_Cobble", bh.QUARTZ), "South_East": ("Rock_Marble_Cobble", bh.QUARTZ_COBBLE)}


def square(tiles, x, z):
    """A corner of the Concourse's own crossing: the centrepiece of its quarter, and in its four corners a light and
    something of the same hand, the way running round between them."""
    name = bh.corner(x, z)
    front = "S" if z < 0 else "N"
    {"North_West": old_tree, "North_East": rising_statue, "South_West": covered_well,
     "South_East": old_fountain}[name](tiles, x, z)
    tiles.mark("Square_" + name, (x, 1, z), front, ((x - SQUARE, 1, z - SQUARE), (x + SQUARE - 1, 8, z + SQUARE - 1)))


def corners(tiles, x, z):
    """[(a Frame on the square's corner cell facing its middle's north or south side, its number)]: i 0 and 1 and j 0
    and -1 stay inside the two cells a corner has to give."""
    out = []
    for n, (dx, dz) in enumerate(((-SQUARE, -SQUARE), (SQUARE - 1, -SQUARE), (SQUARE - 1, SQUARE - 1),
                                  (-SQUARE, SQUARE - 1))):
        out.append(((x + dx, z + dz), (1 if dx < 0 else -1, 1 if dz < 0 else -1), n))
    return out


def old_tree(tiles, x, z):
    """An old red maple whose crown covers the whole square, a stone seat round its roots with a Kweebec lantern on each
    side of it."""
    turns = 1                       # so that no bough reaches a street lamp's lantern: a light used wakes what it touches
    bh.hub_stand(tiles, x, z, OLD_MAPLE, turns)
    at = next(c for c, (key, _) in tiles.children.items() if key == OLD_MAPLE and (c[0], c[2]) == (x, z))
    wood = {c for c, b in ck.child_cells(bh.prefab_roots(), OLD_MAPLE, at, turns).items() if b and "_Trunk" in b[0]}
    for u, y, v in sorted(wood):                          # its trunk comes down to the ground on every side
        if y in (3, 4) and math.hypot(u - x + 0.5, v - z + 0.5) < 3:
            for low in range(1, y):
                if (u, low, v) not in wood:
                    tiles.put(u, low, v, "Wood_Maple_Trunk")
                    wood.add((u, low, v))
    roots = {c for c in wood if c[1] in (1, 2)}
    sown = ck.pick([("Plant_Petals_Red", 5), ("Plant_Fern", 2), ("Plant_Flower_Common_White", 2),
                    ("Plant_Grass_Lush_Short", 3)], "maple-foot")
    for v in range(-5, 5):
        for u in range(-5, 5):
            r = math.hypot(u + 0.5, v + 0.5)
            if (x + u, 1, z + v) in roots or r > 4.3:
                continue
            tiles.put(x + u, 1, z + v, "Rock_Marble_Brick_Half" if r > 3.4 else sown(x + u, 1, z + v))
    for u, v in ((-4, -2), (1, -4), (3, 1), (-2, 3)):
        tiles.put(x + u, 1, z + v, bh.MARBLE_BRICK)
        tiles.put(x + u, 2, z + v, bh.KWEEBEC_LANTERN)
    for (cx, cz), (ix, iz), n in corners(tiles, x, z):
        tiles.put(cx, 1, cz, bh.MARBLE_PILLAR_BASE)
        tiles.put(cx, 2, cz, bh.MARBLE_ORNATE)
        tiles.put(cx, 3, cz, bh.KWEEBEC_LANTERN)
        tiles.put(cx + ix, 1, cz, "Furniture_Village_Planter")
        tiles.put(cx, 1, cz + iz, bh.TEMPLE_POT)


def rising_statue(tiles, x, z):
    """The goblins are raising a robed figure of the old temple: it stands to one shoulder, its head still hangs from
    the crane, a scaffold climbs its side. They work into the night: braziers on two corners of its step, a lantern under
    the scaffold's deck and one behind."""
    def layer(y, cells, block):
        for u, v in cells:
            tiles.put(x + u, y, z + v, block)

    def box(u0, v0, u1, v1, cut=False):
        return [(u, v) for u in range(u0, u1 + 1) for v in range(v0, v1 + 1)
                if not (cut and u in (u0, u1) and v in (v0, v1))]
    layer(1, [c for c in box(-3, -3, 2, 2) if c not in box(-2, -2, 1, 1)], bh.QUARTZ_HALF)
    layer(1, box(-2, -2, 1, 1), bh.QUARTZ_DECO)
    layer(2, box(-2, -2, 1, 1), bh.MARBLE_ORNATE)
    layer(3, box(-2, -2, 1, 1), bh.MARBLE)                # the robe, narrowing to the waist, folds down its front
    layer(4, box(-2, -2, 1, 1, cut=True), bh.MARBLE)
    layer(5, box(-1, -1, 0, 0), bh.MARBLE)
    for v in (-1, 0):
        tiles.put(x - 2, 5, z + v, "Rock_Marble_Brick_Stairs", ck.facing("W"))
        tiles.put(x + 1, 5, z + v, "Rock_Marble_Brick_Stairs", ck.facing("E"))
    for u in (-1, 0):
        tiles.put(x + u, 5, z + 1, "Rock_Marble_Brick_Stairs", ck.facing("S"))
        tiles.put(x + u, 5, z - 2, "Rock_Marble_Brick_Stairs", ck.facing("N"))
    layer(6, box(-1, -1, 0, 0), bh.MARBLE_ORNATE)
    layer(7, box(-1, -1, 0, 0), bh.MARBLE)
    layer(8, box(-2, -1, 0, 0), bh.MARBLE)                # one shoulder on, the other not yet
    layer(9, box(-2, -1, -1, 0), bh.MARBLE)
    layer(9, box(0, -1, 0, 0), bh.MARBLE_HALF)
    layer(10, [(-1, -1), (-1, 0)], bh.MARBLE_HALF)
    layer(8, [(-2, 1), (-2, 2)], bh.MARBLE)               # the arm held out before it, a light in the hand
    tiles.put(x - 2, 9, z + 2, bh.LANTERN)
    for v in (-3, 2):                                     # the scaffold up its unfinished side
        for u in (2, 3):
            for y in range(1, 9):
                tiles.put(x + u, y, z + v, "Wood_Deadwood_Beam")
    for y in (4, 8):
        for u in (2, 3):
            for v in range(-3, 3):
                # a full block on each post and over the lantern, the thin deck flush with its top
                if v in (-3, 2) or (u, y, v) == (2, 4, 0):
                    tiles.put(x + u, y, z + v, "Wood_Deadwood_Planks")
                else:
                    tiles.put(x + u, y, z + v, "Wood_Deadwood_Planks_Half", ck.RAISED)
    for v in range(-3, 3):
        tiles.put(x + 3, 9, z + v, "Wood_Deadwood_Fence", 1)
    for y in (1, 2, 3):
        tiles.put(x + 3, y, z, "Furniture_Goblin_Ladder", ck.facing("E"))
    tiles.put(x + 2, 3, z, "Deco_Lantern_Ceiling")
    for u, v in ((-3, -3), (-3, 2)):
        tiles.put(x + u, 1, z + v, bh.IRON)
        tiles.put(x + u, 2, z + v, bh.GOBLIN_BRAZIER)
    tiles.put(x + 1, 1, z - 3, bh.IRON)
    tiles.put(x + 1, 2, z - 3, "Deco_Lantern")
    tiles.put(x + 2, 9, z - 1, "Deco_Bucket")
    tiles.put(x + 2, 5, z - 2, bh.QUARTZ)
    for y in range(1, 17):                                # the crane, its mast behind the figure
        tiles.put(x, y, z - 4, bh.IRON)
    for v in range(-6, 1):
        tiles.put(x, 17, z + v, bh.IRON if v == -4 else bh.IRON_HALF)      # the mast's head seats the brazier
    tiles.put(x, 16, z - 6, bh.IRON_STACK)
    tiles.put(x, 18, z - 4, bh.GOBLIN_BRAZIER)
    for y in (15, 16):
        tiles.put(x, y, z, bh.IRON_CHAINS)
    layer(12, box(-1, -1, 0, 0), bh.MARBLE)               # the head, a hood over its brow, swinging over the neck
    layer(13, box(-1, -1, 0, 0), bh.MARBLE_BRICK)
    layer(14, [(-1, -1), (-1, 0), (0, -1)], bh.MARBLE_HALF)
    tiles.put(x, 14, z, bh.MARBLE)                        # whole where the chain holds it
    for u in (-1, 0):
        tiles.put(x + u, 13, z + 1, bh.MARBLE_HALF)
    stock = ((bh.IRON_STACK, bh.QUARTZ), (bh.CRATE, bh.BARREL), (bh.QUARTZ, bh.QUARTZ_HALF), (bh.SCRAP, bh.SACK))
    for (cx, cz), (ix, iz), n in corners(tiles, x, z):
        for y in (1, 2, 3):
            tiles.put(cx, y, cz, bh.IRON)
        tiles.put(cx, 4, cz, bh.GOBLIN_BRAZIER)
        tiles.put(cx + ix, 1, cz, stock[n][0])
        tiles.put(cx, 1, cz + iz, stock[n][1])


def covered_well(tiles, x, z):
    """A roofed well with its rope and bucket, a lantern on a stone at two corners of its step, bright cloth strung from
    corner to corner round the square over it."""
    for v in range(-3, 3):
        for u in range(-3, 3):
            edge = max(u + 0.5, -u - 0.5, v + 0.5, -v - 0.5)
            if edge > 2:
                if not (abs(u + 0.5) > 2 and abs(v + 0.5) > 2):
                    tiles.put(x + u, 1, z + v, "Rock_Quartzite_Cobble_Half")
            elif edge > 1:
                tiles.put(x + u, 1, z + v, bh.QUARTZ_DECO if (u + v) % 2 else bh.QUARTZ_COBBLE)
            else:
                tiles.put(x + u, 1, z + v, "Soil_Clay_Smooth_Cyan_Half")
    for u, v in ((-3, 2), (2, -3)):
        tiles.put(x + u, 1, z + v, bh.QUARTZ_DECO)
        tiles.put(x + u, 2, z + v, "Deco_Lantern")
    for u in (-2, 1):
        for v in (-2, 1):
            for y in range(2, 6):
                tiles.put(x + u, y, z + v, bh.TRUNK if y < 5 else "Wood_Hardwood_Ornate")
    for u in range(-3, 3):
        for k, v in enumerate((-3, -2, -1)):
            tiles.put(x + u, 5 + k, z + v, "Wood_Hardwood_Roof", ck.facing("N"))
            tiles.put(x + u, 5 + k, z - 1 - v, "Wood_Hardwood_Roof", ck.facing("S"))
        if u in (-2, 1):
            for v in (-1, 0):
                tiles.put(x + u, 6, z + v, "Wood_Hardwood_Planks")
    tiles.put(x, 6, z, "Wood_Hardwood_Planks")
    tiles.put(x - 1, 6, z, "Wood_Hardwood_Planks")
    for y in (3, 4, 5):
        tiles.put(x, y, z, "Deco_Rope")
    tiles.put(x - 1, 5, z, "Deco_Lantern_Ceiling")
    tiles.put(x + 1, 2, z, "Deco_Bucket")
    posts = []
    goods = (bh.BARREL, bh.CRATE, "Furniture_Village_Pot", "Ingredient_Hay")
    for (cx, cz), (ix, iz), n in corners(tiles, x, z):
        tiles.put(cx, 1, cz, bh.QUARTZ_PILLAR_BASE)
        for y in range(2, 9):
            tiles.put(cx, y, cz, "Wood_Hardwood_Beam")
        tiles.put(cx, 9, cz, "Wood_Hardwood_Ornate")
        tiles.put(cx, 10, cz, "Deco_Lantern")
        tiles.put(cx + ix, 1, cz, goods[n])
        tiles.put(cx, 1, cz + iz, goods[(n + 1) % 4])
        posts.append((cx, cz))
    cloths = ("Red", "Yellow", "White", "Blue", "Orange")
    for n in range(4):
        a, b = posts[n], posts[(n + 1) % 4]
        for k, cx, y, cz in hung_line(a, b, 9, 1):
            tiles.put(cx, y, cz, "Cloth_Roof_%s_Flap" % cloths[(k + n) % 5], 0 if a[1] == b[1] else 1)


def old_fountain(tiles, x, z):
    """The Enkindled's fountain, gone to moss: green over its rim, the paving round it lifted, what is left of four
    pillars at the corners. Steps are built up out of the water round its column, and a cornice carved of turned-over
    stairs carries a broad cap, green hanging from under it: the old figure standing there is what the street sees of it
    from afar."""
    roots, key = bh.prefab_roots(), bh.FOUNTAIN[0]
    bh.hub_stand(tiles, x, z, key, 0)
    at = next(c for c, (k, _) in tiles.children.items() if k == key and (c[0], c[2]) == (x, z))
    own = {c: b[0] for c, b in ck.child_cells(roots, key, at, 0).items() if b}

    def put(u, y, v, block, turn=0):                      # what the fountain fills is its own
        if (x + u, y, z + v) not in own:
            tiles.put(x + u, y, z + v, block, turn)
    top = ck.child_bounds(roots, key)[1][1]
    look = {(0, -1): "N", (0, 1): "S", (1, 0): "E", (-1, 0): "W"}
    corners_ = [(u, v) for u in (-1, 1) for v in (-1, 1)]

    def step(u, y, v, block, turn=0):                     # ...and nothing is stepped up on half a block of it
        under = own.get((x + u, y - 1, z + v)) or tiles.get(x + u, y - 1, z + v)
        if under in (bh.QUARTZ, bh.MARBLE_BRICK):
            put(u, y, v, block, turn)
    sides = [(2 * u + (k if v else 0), 2 * v + (k if u else 0), way) for (u, v), way in look.items() for k in (-1, 0, 1)]
    for u, v in [c[:2] for c in sides] + corners_ + list(look):
        put(u, 1, v, bh.MARBLE_BRICK)
    for u, v, way in sides:                               # two flights of steps and a lantern on two of their corners
        step(u, 2, v, "Rock_Marble_Brick_Stairs", ck.facing(way))
    for u, v in corners_ + list(look):
        step(u, 2, v, bh.MARBLE_BRICK)
    for (u, v), way in look.items():
        step(u, 3, v, "Rock_Marble_Brick_Stairs", ck.facing(way))
    for u, v in corners_:
        step(u, 3, v, bh.KWEEBEC_LANTERN if u == -v else "Rock_Marble_Brick_Half")
    put(0, top + 1, 0, bh.MARBLE_DECO)                    # the cornice, its cap a half block thick, and the plinth on it
    for (u, v), way in look.items():
        put(u, top + 1, v, "Rock_Marble_Brick_Stairs", ck.upturned(way))
        put(u, top + 2, v, "Rock_Marble_Brick_Half")
    for u, v in corners_:
        put(u, top + 1, v, bh.MARBLE_BRICK)
        put(u, top + 2, v, "Rock_Marble_Brick_Half")
    put(0, top + 2, 0, bh.MARBLE_ORNATE)
    put(0, top + 3, 0, bh.STATUE, ck.facing("N"))
    for u, v in corners_[:3]:                             # two rows of green hanging from three of its corners
        put(u, top, v, "Plant_Vine_Green_Hanging", ck.RAISED)
    wild = ck.pick([("Plant_Moss_Rug_Green", 4), ("Plant_Fern", 2), ("Rubble_Marble", 1), ("Plant_Grass_Lush", 2),
                    ("Plant_Flower_Bushy_Blue", 1)], "fountain-wild")
    for v in range(-7, 8):
        for u in range(-7, 8):
            if max(abs(u), abs(v)) == 5 and min(abs(u), abs(v)) >= 1 and salted_noise(x + u, z + v, 2, "overgrown") > 0.45:
                tiles.put(x + u, 1, z + v, wild(x + u, 1, z + v))
                tiles.put(x + u, 0, z + v, bh.MOSS)
    for u, v in ((5, 2), (-2, 5), (-5, -2), (2, -5)):      # the temple's own lanterns, one before each side of its rim
        tiles.put(x + u, 1, z + v, bh.MARBLE_ORNATE)
        tiles.put(x + u, 2, z + v, bh.LANTERN)
    for (cx, cz), (ix, iz), n in corners(tiles, x, z):
        high = (6, 2, 8, 3)[n]
        tiles.put(cx, 1, cz, bh.MARBLE_PILLAR_BASE)
        for y in range(2, high + 1):
            tiles.put(cx, y, cz, bh.MARBLE_PILLAR)
        if high > 3:
            tiles.put(cx, high + 1, cz, bh.MARBLE_ORNATE)
            tiles.put(cx, high + 2, cz, bh.LANTERN)
            tiles.put(cx + ix, 3, cz, "Plant_Vine_Wall", ck.facing("E" if ix > 0 else "W"))
        else:
            tiles.put(cx, high + 1, cz, "Plant_Moss_Rug_Green")
        tiles.put(cx + ix, 1, cz, bh.MARBLE_ORNATE if high <= 3 else "Plant_Fern_Tall")
        tiles.put(cx, 1, cz + iz, "Rubble_Marble_Medium" if n % 2 else "Plant_Bush_Lush")


# ---------------------------------------------------------------------------------------------------------------
# Where a lane comes in: the quarter's marker, on a frame whose cell 0, 1 is its middle


def flower_urn(f):
    """A marble stand with a bowl of flowers trailing over its rim."""
    for i in (-1, 0, 1):
        for j in (0, 1, 2):
            f.put(i, 1, j, bh.MARBLE_BRICK if (i, j) == (0, 1) else "Rock_Marble_Brick_Half")
            if j == 1:                  # whole under the bowl and where its lanterns hang
                f.put(i, 5, j, bh.MARBLE_BRICK if i else bh.MARBLE_ORNATE)
            else:
                f.raised(i, 5, j, "Rock_Marble_Brick_Half")
            if (i, j) != (0, 1):
                f.put(i, 6, j, "Plant_Leaves_Crystal" if i and j != 1 else "Plant_Leaves_Beech")
    f.put(0, 2, 1, bh.MARBLE_PILLAR_BASE)
    f.column(0, 1, 3, 4, bh.MARBLE_PILLAR)
    f.put(0, 6, 1, "Plant_Leaves_Beech")
    f.put(0, 7, 1, "Plant_Leaves_Crystal")
    for i in (-1, 1):
        f.put(i, 4, 1, bh.KWEEBEC_LANTERN + "_Ceiling")


def goblin_mast(f):
    """A tall pipe on an iron foot with a grating round its head, a brazier on top and chains at its corners."""
    for i in (-1, 0, 1):
        for j in (0, 1, 2):
            f.put(i, 1, j, bh.IRON if (i, j) == (0, 1) else "Metal_Goblin_Iron_Smooth_Half")
            if (i, j) != (0, 1):        # whole at the corners, where the chains hang
                f.put(i, 6, j, bh.IRON if i and j != 1 else bh.IRON_PLATFORM)
    f.column(0, 1, 2, 6, bh.PIPE_GLOWY)
    f.put(0, 7, 1, bh.IRON_ORNATE)
    f.put(0, 8, 1, bh.GOBLIN_BRAZIER)
    for i, j in ((-1, 0), (1, 0), (-1, 2), (1, 2)):
        f.put(i, 5, j, bh.IRON_CHAINS)
        f.put(i, 7, j, bh.IRON_FENCE)



def market_shade(f):
    """A trader's sunshade on a tall pole over a barrel, a lantern hung under it and another at its head."""
    f.put(0, 1, 1, bh.QUARTZ_PILLAR_BASE)
    f.column(0, 1, 2, 7, "Wood_Hardwood_Beam")
    for i in (-1, 0, 1):
        f.put(i, 5, 0, "Cloth_Roof_" + ("Red" if i else "Yellow"), "front")
        f.put(i, 5, 2, "Cloth_Roof_" + ("Red" if i else "Yellow"), "back")
    for i, look in ((-1, "left"), (1, "right")):
        f.put(i, 5, 1, "Cloth_Roof_Yellow", look)
    f.column(0, 1, 5, 6, "Wood_Hardwood_Ornate")          # its head, whole where the cloth meets it
    f.put(0, 7, 1, "Deco_Lantern")
    f.put(-1, 1, 1, bh.BARREL)
    f.put(1, 1, 1, bh.CRATE, "front")
    f.put(1, 2, 1, "Plant_Crop_Pumpkin_Item")
    f.put(0, 1, 2, bh.SACK, "front")


def fallen_column(f):
    """One of the temple's great columns broken off at head height, moss on the break, a lantern left on its drum."""
    for i in (-1, 0, 1):
        for j in (0, 1, 2):
            f.put(i, 1, j, "Rock_Marble_Cobble" if (i, j) in ((0, 1), (1, 0), (-1, 0), (1, 2)) else "Rock_Marble_Cobble_Half")
    f.put(0, 2, 1, bh.MARBLE_PILLAR_BASE)
    f.column(0, 1, 3, 6, bh.MARBLE_PILLAR)
    f.put(0, 7, 1, "Rock_Marble_Cobble")
    f.put(0, 8, 1, "Plant_Moss_Rug_Green")
    f.put(-1, 7, 1, "Rock_Marble_Cobble_Half")
    f.put(0, 5, 0, "Plant_Vine_Wall", "front")
    f.put(0, 4, 0, "Plant_Vine_Wall", "front")
    f.put(1, 5, 1, "Plant_Vine_Wall", "right")
    f.put(-1, 2, 0, "Plant_Moss_Rug_Green")
    f.put(1, 2, 2, "Plant_Moss_Rug_Green")
    f.put(1, 2, 0, bh.KWEEBEC_LANTERN)


MARKERS = {"North_West": flower_urn, "North_East": goblin_mast, "South_West": market_shade, "South_East": fallen_column}


def marker(tiles, street, t, s):
    """The marker of the quarter at the mouth of the lane that comes in at `t`: in the band, so the way stays open and
    the lane passes either side."""
    f = street.frame(tiles, s, t, t)
    name = bh.corner(*f.at(0))
    MARKERS[name](f)
    tiles.mark("Crossing_%s_%s" % (name, street.name), f.at(0, 1)[:1] + (1,) + f.at(0, 1)[1:], f.front,
               f.box(-1, 1, 0, 1, 8, 2))


# ---------------------------------------------------------------------------------------------------------------
# What stands at each end of a broad street, on a frame facing down it: cells i -5 to 4, j 0 to 3


def arch(f):
    """A gateway of the old temple standing alone at the road's edge, the meadow framed in it."""
    for a, b in ((-5, -4), (3, 4)):
        f.fill(a, 1, 1, b, 1, 2, bh.MARBLE_BRICK)
        f.fill(a, 2, 1, b, 7, 2, bh.QUARTZ)
        f.fill(a, 5, 1, b, 5, 2, bh.QUARTZ_DECO)
        f.fill(a, 8, 1, b, 8, 2, bh.MARBLE_ORNATE)
        f.put(a, 1, 0, "Plant_Fern" if a < 0 else "Rubble_Marble")
        f.put(b, 1, 0, bh.TEMPLE_POT)

    f.fill(-3, 8, 1, 2, 8, 2, bh.MARBLE_BRICK)
    f.fill(-5, 9, 1, 4, 9, 2, "Rock_Marble_Brick_Half")
    f.fill(-1, 9, 1, 0, 9, 2, bh.MARBLE_DECO)
    f.fill(-1, 10, 1, 0, 10, 2, bh.MARBLE_ORNATE)
    f.put(-1, 7, 1, bh.LANTERN + "_Ceiling")
    f.put(0, 7, 1, bh.LANTERN + "_Ceiling")
    for i, y in ((-5, 6), (-4, 6), (-4, 5), (4, 7), (4, 6)):
        f.put(i, y, 0, "Plant_Vine_Wall", "front")



ROOF_TILE = "Soil_Clay_Smooth_Cyan_Stairs"


def pavilion(f):
    """A small open pavilion with a blue tiled roof and seats inside, looking back down the street."""
    f.fill(-4, 0, 0, 3, 0, 3, bh.CHALK)
    for i in (-4, -1, 0, 3):
        for j in (0, 3):
            if j == 0 and i in (-1, 0):
                continue
            f.put(i, 1, j, bh.MARBLE_PILLAR_BASE)
            f.column(i, j, 2, 4, bh.MARBLE_PILLAR)
    for i in (-3, -2, 1, 2):
        f.rail(i, 1, 3, bh.MARBLE_WALL)
    f.fill(-5, 5, 0, 4, 5, 3, lambda i, y, j: bh.MARBLE_ORNATE if j in (0, 3) else bh.MARBLE_BRICK)
    for i in range(-5, 5):
        f.put(i, 6, 0, ROOF_TILE, "front")
        f.put(i, 6, 3, ROOF_TILE, "back")
        f.put(i, 6, 1, bh.MARBLE)
        f.put(i, 6, 2, bh.MARBLE)
        f.put(i, 7, 1, ROOF_TILE, "front")
        f.put(i, 7, 2, ROOF_TILE, "back")
    for i in (-2, -1, 0, 1):               # stools, not a bench, which would cross from one lot's tile into the next
        f.put(i, 1, 2, "Furniture_Temple_Light_Stool", "front")
    f.put(-1, 4, 1, bh.LANTERN + "_Ceiling")
    f.put(0, 4, 1, bh.LANTERN + "_Ceiling")
    for i in (-5, 4):
        f.put(i, 1, 1, "Furniture_Village_Planter")
        f.put(i, 1, 2, "Plant_Bush_Green")


def great_lantern(f):
    """A stone lantern taller than the lamps, on steps: the light the street runs to."""
    f.fill(-4, 1, 0, 3, 1, 3, lambda i, y, j: bh.MARBLE_BRICK if i in (-4, 3) and j in (1, 2) else bh.MARBLE_HALF)
    f.fill(-2, 1, 0, 1, 1, 3, bh.MARBLE_BRICK)
    f.fill(-1, 2, 1, 0, 2, 2, bh.MARBLE_ORNATE)
    f.fill(-1, 3, 1, 0, 5, 2, bh.QUARTZ)
    f.fill(-2, 6, 0, 1, 6, 3, lambda i, y, j: bh.MARBLE_BRICK if -1 <= i <= 0 or 1 <= j <= 2 else bh.MARBLE_ORNATE)
    f.fill(-1, 7, 1, 0, 8, 2, "Rock_Crystal_Yellow_Block")
    for i in (-2, 1):
        for j in (0, 3):
            f.column(i, j, 7, 8, "Rock_Marble_Brick_Beam")
    f.fill(-3, 9, 0, 2, 9, 3, "Rock_Marble_Brick_Half")
    f.fill(-2, 9, 0, 1, 9, 3, bh.MARBLE_BRICK)
    f.fill(-1, 10, 1, 0, 10, 2, bh.MARBLE_ORNATE)
    f.fill(-1, 11, 1, 0, 11, 2, "Rock_Marble_Brick_Half")
    for i in (-4, 3):
        f.put(i, 2, 2, bh.TEMPLE_POT)
        f.put(i, 2, 1, "Plant_Moss_Rug_Green")


def great_pot(f):
    """A clay pot taller than a man, narrow at its foot and wide at its lip, a tree in blossom grown out of it and green
    trailing down its sides."""
    clay, dark, band = "Soil_Clay_Cobble_Orange", "Soil_Clay_Brick", "Soil_Clay_Smooth_Cyan"
    corner = lambda i, j: i in (-2, 1) and j in (0, 3)
    inner = lambda i, j: -1 <= i <= 0 and 1 <= j <= 2
    out = lambda i, j: "front" if j == 0 else "back" if j == 3 else "left" if i == -2 else "right"
    f.fill(-1, 1, 1, 0, 1, 2, dark)                       # the foot, the belly's underside curving out over it
    for i in range(-2, 2):
        for j in range(4):
            if inner(i, j):
                f.put(i, 5, j, bh.GRASS)
            elif corner(i, j):
                f.put(i, 5, j, "Soil_Clay_Cobble_Orange_Half")
            else:
                x, z = f.at(i, j)
                f.cv.put(x, 1, z, "Soil_Clay_Brick_Stairs", ck.upturned(f.side(out(i, j))))
                f.put(i, 5, j, "Soil_Clay_Cobble_Orange_Half")
    f.fill(-2, 2, 0, 1, 4, 3, lambda i, y, j: None if corner(i, j)
           else band if y == 3 else clay)
    for i in (-3, 2):                                     # its handles
        for j in (1, 2):
            f.put(i, 4, j, "Soil_Clay_Brick_Stairs", "left" if i < 0 else "right")
    f.put(-2, 4, 0, "Plant_Leaves_Beech")               # what trails over its lip
    f.put(1, 4, 3, "Plant_Leaves_Beech")
    f.put(1, 3, 3, "Plant_Leaves_Beech")
    f.column(-1, 1, 6, 10, "Wood_Oak_Trunk")
    f.put(0, 6, 2, "Plant_Flower_Bushy_White")
    f.put(-1, 6, 2, "Plant_Fern")
    (ax, az), (bx, bz) = f.at(-7, -3), f.at(5, 3)
    x0, x1, z0, z1 = min(ax, bx), max(ax, bx), min(az, bz), max(az, bz)
    cx, cz = f.at(-1, 1)
    wide = f.fx == 0
    for d, y in ((1, 8), (-1, 7)):
        a, b = f.at(-1 + d, 1)
        bough(f.cv, cx, y, cz, (a - cx, b - cz), 2, "Wood_Oak_Branch_Long")
    crown(f.cv, (cx, 11, cz), (4, 2.6, 2) if wide else (2, 2.6, 4), "Plant_Leaves_Crystal", "pot-tree",
          lambda x, y, z: x0 <= x <= x1 and z0 <= z <= z1 and y >= 8, broken=0.9)
    for i in range(-5, 5):
        for j in range(4):
            if f.get(i, 1, j) is None and one_of(range(10), "pot-fall", f.x + i, 0, f.z + j) < 4:
                f.put(i, 1, j, "Plant_Petals_Pink")
    for i in (-4, 3):
        f.put(i, 1, 2, "Furniture_Village_Pot")
        f.put(i, 1, 1, bh.KWEEBEC_LANTERN)


END_PIECES = {"arch": arch, "pavilion": pavilion, "lantern": great_lantern, "great_pot": great_pot}


def end(tiles, street, sign, name):
    """The piece `name` at the end of `street` (`sign` -1 its north or west end), on the outer half of the ring road,
    facing down the street, the road passing before it."""
    edge = 119 if sign > 0 else -120
    front = ("W" if street.along_x else "N") if sign > 0 else ("E" if street.along_x else "S")
    nx, nz = NORMAL[front]
    rightward = sum(Frame(tiles, 0, 0, front).at(1)) > 0
    x, z = street.cell(edge, 0 if rightward else -1)       # the street's middle line runs between cells -1 and 0
    f = Frame(tiles, x + 3 * nx, z + 3 * nz, front)
    f.fill(-6, 0, 0, 5, 0, 3, patches("end-ground", [(bh.QUARTZ_COBBLE, 3), ("Soil_Pathway", 2), (bh.GRASS, 1)], 2))
    END_PIECES[name](f)
    side = {-1: "West" if street.along_x else "North", 1: "East" if street.along_x else "South"}[sign]
    tiles.mark("End_%s_%s" % (street.name, side), f.at(0, 1)[:1] + (1,) + f.at(0, 1)[1:], front,
               f.box(-5, 1, 0, 4, 11, 3))
