"""What the hub's broad streets lead to: the four plaza squares where two of them cross, the marker where a lane comes
in, what stands at each end, the lamps along them and the ring road round the whole hub. hub_streets.py places them.

Each quarter of the hub keeps its own hand: the Kweebecs' gardens north-west, the goblin builders north-east, the
market south-west, the old temple and its water south-east.
"""
import math

import build_hub as bh
from buildkit import canvas as ck
from buildkit.canvas import NORMAL
from buildkit.frame import Frame
from buildkit.noise import salted_noise
from buildkit.outdoors import crown, hung_line
from buildkit.shapes import one_of, patches

SQUARE = 8                  # half a plaza square
SPAN_ROW = 9                # the row a line between a pair of lamps ties to
OLD_MAPLE = "Orbis.Trees.Maple.Stage_3.Maple_Stage3_001"


# ---------------------------------------------------------------------------------------------------------------
# The lamps, each drawn on a one-cell frame that faces the way. Returns the top row it reaches.


def marble_lamp(f):
    """A marble post with a lantern hung either side of it, along the street, and one on its head."""
    f.put(0, 1, 0, bh.MARBLE_PILLAR_BASE)
    f.column(0, 0, 2, 8, "Rock_Marble_Brick_Beam")
    f.put(0, SPAN_ROW, 0, bh.MARBLE_ORNATE)
    for i in (-1, 1):
        f.put(i, SPAN_ROW, 0, "Rock_Marble_Brick_Half")
        f.put(i, SPAN_ROW - 1, 0, bh.LANTERN + "_Ceiling")
    f.put(0, SPAN_ROW + 1, 0, bh.LANTERN)
    return SPAN_ROW + 1


def timber_lamp(f):
    """A dark timber post on a stone foot, a warm lantern on a long arm back over the bays, a smaller one lower down."""
    f.put(0, 1, 0, bh.QUARTZ_PILLAR_BASE)
    f.column(0, 0, 2, 4, "Rock_Quartzite_Brick_Beam")
    f.column(0, 0, 5, SPAN_ROW - 1, "Wood_Darkwood_Beam")
    f.put(0, SPAN_ROW, 0, "Wood_Darkwood_Ornate")
    f.put(0, SPAN_ROW, 1, "Wood_Darkwood_Planks_Half")
    f.put(0, SPAN_ROW - 1, 1, "Deco_Lantern_Ceiling")
    f.put(1, SPAN_ROW - 2, 0, "Wood_Darkwood_Planks_Half")
    f.put(1, SPAN_ROW - 3, 0, "Deco_Lantern_Ceiling")
    return SPAN_ROW


LAMP_POSTS = {"marble": marble_lamp, "timber": timber_lamp}


# ---------------------------------------------------------------------------------------------------------------
# The plaza squares


INNER = {   # the ground of a square's middle, by quarter, and the ring round it
    "North_West": ([(bh.GRASS, 1)], bh.MARBLE_BRICK),
    "North_East": ([("Soil_Gravel", 2), ("Soil_Pathway", 2), (bh.QUARTZ_COBBLE, 2)], bh.IRON_SMOOTH),
    "South_West": ([("Soil_Clay_Cobble_Orange", 3), (bh.QUARTZ_COBBLE, 1)], bh.QUARTZ_DECO),
    "South_East": ([("Rock_Marble_Cobble", 3), ("Rock_Stone_Brick_Mossy", 2)], bh.CHALK),
}
WORN = patches("square", [(bh.QUARTZ_SMOOTH, 5), (bh.QUARTZ, 2)], 3)


def square_ground(quarter, u, v, x, z):
    """The paving of a square, (u, v) counted from its middle: its own ground round the centrepiece, a ring, then the
    street's own stone."""
    r = math.hypot(u + 0.5, v + 0.5)
    middle, ring = INNER[quarter]
    if r <= 4.9:
        return ck.pick(middle, "square-" + quarter)(x, 0, z)
    if r <= 5.9:
        return ring
    if quarter == "South_East" and salted_noise(x, z, 2, "cracks") > 0.78:
        return bh.MOSS
    return WORN(x, 0, z)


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
    """An old red maple whose crown covers the whole square, a stone seat round its roots."""
    turns = 1                       # so that no bough reaches a street lamp's lantern: a light used wakes what it touches
    bh.hub_stand(tiles, x, z, OLD_MAPLE, turns)
    at = next(c for c, (key, _) in tiles.children.items() if key == OLD_MAPLE and (c[0], c[2]) == (x, z))
    roots = {c for c in ck.child_cells(bh.prefab_roots(), OLD_MAPLE, at, turns) if c[1] in (1, 2)}
    sown = ck.pick([("Plant_Petals_Red", 5), ("Plant_Fern", 2), ("Plant_Flower_Common_White", 2),
                    ("Plant_Grass_Lush_Short", 3)], "maple-foot")
    for v in range(-5, 5):
        for u in range(-5, 5):
            r = math.hypot(u + 0.5, v + 0.5)
            if (x + u, 1, z + v) in roots or r > 4.3:
                continue
            tiles.put(x + u, 1, z + v, "Rock_Marble_Brick_Half" if r > 3.4 else sown(x + u, 1, z + v))
    for (cx, cz), (ix, iz), n in corners(tiles, x, z):
        tiles.put(cx, 1, cz, bh.MARBLE_PILLAR_BASE)
        tiles.put(cx, 2, cz, bh.MARBLE_ORNATE)
        tiles.put(cx, 3, cz, bh.KWEEBEC_LANTERN)
        tiles.put(cx + ix, 1, cz, "Furniture_Village_Planter")
        tiles.put(cx, 1, cz + iz, bh.TEMPLE_POT)


def rising_statue(tiles, x, z):
    """The goblins are raising a robed figure of the old temple: it stands to one shoulder, its head still hangs from
    the crane, a scaffold climbs its side."""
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
                tiles.put(x + u, y, z + v, "Wood_Deadwood_Planks_Half")
    for v in range(-3, 3):
        tiles.put(x + 3, 9, z + v, "Wood_Deadwood_Fence", 1)
    for y in (1, 2, 3):
        tiles.put(x + 3, y, z, "Furniture_Goblin_Ladder", ck.facing("E"))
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
    layer(14, box(-1, -1, 0, 0), bh.MARBLE_HALF)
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
    """A roofed well with its rope and bucket, bright cloth strung from corner to corner round the square over it."""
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
    pillars at the corners. The old figure on its head is what the street sees of it from afar."""
    bh.hub_stand(tiles, x, z, bh.FOUNTAIN[0], 0)
    top = ck.child_bounds(bh.prefab_roots(), bh.FOUNTAIN[0])[1][1]
    tiles.put(x, top + 1, z, bh.MARBLE_ORNATE)
    tiles.put(x, top + 2, z, bh.STATUE, ck.facing("N"))
    wild = ck.pick([("Plant_Moss_Rug_Green", 4), ("Plant_Fern", 2), ("Rubble_Marble", 1), ("Plant_Grass_Lush", 2),
                    ("Plant_Flower_Bushy_Blue", 1)], "fountain-wild")
    for v in range(-7, 8):
        for u in range(-7, 8):
            if max(abs(u), abs(v)) == 5 and min(abs(u), abs(v)) >= 1 and salted_noise(x + u, z + v, 2, "overgrown") > 0.45:
                tiles.put(x + u, 1, z + v, wild(x + u, 1, z + v))
                tiles.put(x + u, 0, z + v, bh.MOSS)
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
            f.put(i, 5, j, bh.MARBLE_ORNATE if (i, j) == (0, 1) else "Rock_Marble_Brick_Half")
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
            if (i, j) != (0, 1):
                f.put(i, 6, j, bh.IRON_PLATFORM)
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
    f.put(0, 6, 1, "Wood_Hardwood_Ornate")
    f.put(0, 7, 1, "Deco_Lantern")
    f.put(-1, 1, 1, bh.BARREL)
    f.put(1, 1, 1, bh.CRATE, "front")
    f.put(1, 2, 1, "Plant_Crop_Pumpkin_Item")
    f.put(0, 1, 2, bh.SACK, "front")


def fallen_column(f):
    """One of the temple's great columns broken off at head height, moss on the break, a lantern left on its drum."""
    for i in (-1, 0, 1):
        for j in (0, 1, 2):
            f.put(i, 1, j, "Rock_Marble_Cobble" if (i, j) in ((0, 1), (1, 0)) else "Rock_Marble_Cobble_Half")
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
    f.fill(-4, 1, 0, 3, 1, 3, bh.MARBLE_HALF)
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
    """A clay pot as tall as a man with a tree in blossom grown out of it."""
    clay, rim = "Soil_Clay_Cobble_Orange", "Soil_Clay_Smooth_Cyan"
    corner = lambda i, j: i in (-2, 1) and j in (0, 3)
    f.fill(-1, 1, 1, 0, 1, 2, clay)
    f.fill(-2, 1, 0, 1, 1, 3, lambda i, y, j: None if corner(i, j) else clay)
    f.fill(-2, 2, 0, 1, 2, 3, clay)
    f.fill(-2, 3, 0, 1, 3, 3, lambda i, y, j: rim if i in (-2, 1) or j in (0, 3) else bh.GRASS)
    f.column(-1, 1, 4, 8, "Wood_Oak_Trunk")
    (ax, az), (bx, bz) = f.at(-7, -3), f.at(5, 3)
    x0, x1, z0, z1 = min(ax, bx), max(ax, bx), min(az, bz), max(az, bz)
    cx, cz = f.at(-1, 1)
    wide = f.fx == 0
    crown(f.cv, (cx, 9, cz), (4, 2.6, 2) if wide else (2, 2.6, 4), "Plant_Leaves_Crystal", "pot-tree",
          lambda x, y, z: x0 <= x <= x1 and z0 <= z <= z1 and y >= 6)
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


# ---------------------------------------------------------------------------------------------------------------
# The ring road


ROAD = [(bh.QUARTZ_COBBLE, 5), ("Soil_Pathway", 4), ("Soil_Gravel", 1)]
OPEN = 4                    # half the opening kept at each side's middle, for the paths to the overlooks
ROAD_EVERY = 13             # blocks of road between two things at its edge


def ring_ground(streets, x, z):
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


def road_lamp(f, salt):
    """A plain post with one warm lantern over the road."""
    f.put(0, 1, 1, bh.QUARTZ_PILLAR_BASE)
    f.column(0, 1, 2, 5, "Wood_Darkwood_Beam")
    f.put(0, 6, 1, "Wood_Darkwood_Ornate")
    f.put(0, 6, 0, "Wood_Darkwood_Planks_Half")
    f.put(0, 5, 0, "Deco_Lantern_Ceiling")


def road_bench(f, salt):
    """A bench with its back to the road, looking out over the meadow."""
    f.put(0, 1, 0, "Furniture_Village_Bench", "back")
    f.put(-2, 1, 0, "Plant_Bush_Green")
    f.put(2, 1, 0, "Furniture_Village_Pot")


def road_wall(f, salt):
    """A field wall fallen in the middle."""
    for i in range(-4, 5):
        high = int(round(2.3 - 2.2 * (1 - abs(i) / 4.0) + 1.0 * (salted_noise(f.x + i, f.z, 2, salt) - 0.5)))
        for y in range(1, high + 1):
            f.put(i, y, 1, "Rock_Stone_Cobble_Mossy" if (i + y) % 3 else bh.QUARTZ_COBBLE)
        if high < 2:
            f.put(i, high + 1, 1, "Rock_Quartzite_Cobble_Half" if high else "Rubble_Stone")
    f.put(-2, 1, 2, "Plant_Fern_Tall")
    f.put(1, 1, 2, "Plant_Bush")


def road_rocks(f, salt):
    """Boulders and brambly green at the road's edge."""
    for i, j, high in ((-1, 1, 2), (0, 1, 2), (0, 2, 1), (1, 2, 1), (-1, 2, 2), (2, 1, 1)):
        for y in range(1, high + 1):
            f.put(i, y, j, "Rock_Quartzite" if (i + j + y) % 3 else bh.MOSS)
        if (i + j) % 2:
            f.put(i, high + 1, j, "Plant_Moss_Rug_Green")
    for i, j, plant in ((-2, 1, "Plant_Fern"), (-2, 2, "Plant_Bush"), (3, 2, "Plant_Bush_Green"), (1, 1, "Plant_Fern_Tall")):
        f.put(i, 1, j, plant)


def road_bushes(f, salt):
    """A clump of bushes and tall flowers."""
    for i, j, plant in ((-2, 1, "Plant_Bush_Green"), (-1, 2, "Plant_Bush"), (0, 1, "Plant_Leaves_Beech"),
                        (0, 2, "Plant_Leaves_Beech"), (1, 2, "Plant_Leaves_Beech"), (1, 1, "Plant_Flower_Tall_Violet"),
                        (2, 2, "Plant_Bush_Green"), (-1, 1, "Plant_Flower_Common_Yellow2")):
        f.put(i, 1, j, plant)
    f.put(0, 2, 2, "Plant_Leaves_Beech")


ROAD_PIECES = (road_lamp, road_wall, road_bench, road_lamp, road_bushes, road_rocks)


def ring_road(tiles, streets):
    """What stands at the ring road's outer edge, one thing every ROAD_EVERY blocks, never by an end of a broad street
    nor across the open middle of a side, and grass and flowers on its turf."""
    n = 0
    for front in ("S", "W", "N", "E"):                     # the hub's north side first, round with the sun
        nx, nz = NORMAL[front]
        for a in range(-104, 105, ROAD_EVERY):
            if abs(a) < OPEN + 7 or abs(abs(a) - streets.near) < 12:
                continue
            x, z = (a, -120 if nz > 0 else 119) if nz else (-120 if nx > 0 else 119, a)
            f = Frame(tiles, x + 2 * nx, z + 2 * nz, front)
            f.fill(-1, 0, 0, 1, 0, 2, bh.GRASS)
            ROAD_PIECES[n % len(ROAD_PIECES)](f, "road%d,%d" % (x, z))
            n += 1
    plants = ck.pick(bh.MEADOW_PLANTS, "road-plants")
    for lot in streets.hub.lots:
        x0, z0, x1, z1 = lot.floor
        for z in range(z0, z1 + 1):
            for x in range(x0, x1 + 1):
                if streets.edge(x, z) < 8 and tiles.get(x, 0, z) == bh.GRASS and tiles.get(x, 1, z) is None \
                        and salted_noise(x, z, 3, "road-meadow") > 0.45 and one_of(range(10), "road-sow", x, 0, z) < 5:
                    tiles.put(x, 1, z, plants(x, 1, z))