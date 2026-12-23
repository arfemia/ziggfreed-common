"""The nooks of the hub's lanes: NOOKS, each one small scene beside a lane's walk, and OVERHEADS, the one thing in each
quarter that spans a lane.

A nook is drawn as a bay is (hub_bays.Scene: `n` cells long, seen from the walk, j 0 its front row), but it may be deeper:
`s.deep` rows back from the kerb. Nothing in one leans over the walk lower than hub_bays.CROWN_FOOT. A new scene is one
function here and one line in NOOKS: its lengths, its depth, whether a tree stands in it, and the quarters it belongs to.
hub_quarters.py decides where each one stands.
"""
from collections import namedtuple

import build_hub as bh
import hub_bays as bays
from buildkit import canvas as ck
from buildkit.outdoors import crown

TREE = "old_tree"           # the nook every lane has once
WAGON_WHEELS = "Wood_Hardwood_Fence"
CROPS = ("Plant_Crop_Tomato_Item", "Plant_Crop_Carrot_Item", "Plant_Crop_Cauliflower_Item", "Plant_Crop_Onion_Item",
         "Plant_Crop_Aubergine_Item", "Plant_Crop_Lettuce_Item", "Plant_Crop_Pumpkin_Item")
BASKET = "Halloween_Basket_Straw"
VILLAGE_CRATE = "Furniture_Village_Crate"


def mixed(s, pairs, tag):
    """A block for each cell of the nook, weighted, the same on every run."""
    pick = ck.pick(pairs, s.salt + "/" + tag)
    return lambda i, y, j: pick(i, y, j)


def strew(s, options, share, j0=0, j1=None):
    """Small things on the nook's own ground wherever nothing stands, `share` out of ten."""
    for i in range(s.n):
        for j in range(j0, s.deep if j1 is None else j1 + 1):
            if s.f.get(i, 1, j) is None and s.f.get(i, 0, j) != "Empty" and s.one(range(10), "strew", i, j) < share:
                s.f.put(i, 1, j, s.one(options, "strewn", i, j))


# ---------------------------------------------------------------------------------------------------------------
# Every quarter


def old_tree(s):
    """The lane's tree, its crown out over the walk, its foot kept as that quarter would keep it."""
    f, (c,) = s.f, s.trees
    if s.look == "North_West":
        s.ground(bh.GRASS, 0, s.n - 1, 0, 2)
        s.tree(c)
        for i in range(c - 2, c + 3):
            f.put(i, 1, 2, s.half)
        for i in (c - 2, c + 2):
            f.put(i, 1, 1, s.half)
        s.drift(c - 1, c + 1, 1)
        s.drift(c - 2, c + 2, 0, thick=60)
    elif s.look == "North_East":
        s.ground([("Soil_Pathway", 2), (bh.GRASS, 1)])
        s.tree(c)
        side = 1 if c <= s.n // 2 else -1
        for i in (c + side * 2, c + side * 3):
            if 0 <= i < s.n:
                f.put(i, 1, 2, "Wood_Goldenwood_Planks")
                f.put(i, 2, 2, "Wood_Goldenwood_Planks_Half")
        f.put(c + side, 1, 1, "Furniture_Goblin_Stool")
        f.put(c - side, 1, 2, "Deco_Bucket")
        f.put(c - side * 2, 1, 2, bh.BARREL)
        strew(s, ("Plant_Grass_Sharp_Short", "Rubble_Quartzite"), 3)
    elif s.look == "South_West":
        s.ground([("Soil_Pathway", 2), (bh.GRASS, 2)])
        s.tree(c)
        side = 1 if c <= s.n // 2 else -1
        for i, y, j, block in ((c - side, 1, 2, "Ingredient_Hay"), (c - side * 2, 1, 2, "Ingredient_Hay"),
                               (c - side, 2, 2, "Plant_Hay_Bundle"), (c - side * 2, 1, 1, "Plant_Hay_Bundle"),
                               (c + side, 1, 2, BASKET), (c + side * 2, 1, 2, "Plant_Crop_Pumpkin_Item"),
                               (c + side * 2, 1, 1, BASKET)):
            f.put(i, y, j, block)
    else:
        s.ground([(bh.MOSS, 3), ("Soil_Gravel_Mossy", 2)])
        s.tree(c)
        side = 1 if c <= s.n // 2 else -1
        for i, j in ((c - 1, 2), (c + 1, 2), (c + side, 1)):
            f.put(i, 1, j, "Rock_Marble_Cobble")
        f.put(c + side * 2, 1, 2, bh.MARBLE_PILLAR)
        f.put(c + side * 2, 2, 2, bh.MOSS_RUG)
        strew(s, ("Plant_Fern", "Plant_Fern_Tall", "Rubble_Marble", s.bed[0]), 5)


# ---------------------------------------------------------------------------------------------------------------
# The gardens


def raised_beds(s):
    """Two raised beds of greens with a trodden row between them, a pail left at the end."""
    f, n = s.f, s.n
    s.ground([("Soil_Pebbles", 2), ("Soil_Pathway", 1)], j1=s.deep - 1)
    for a, crop in ((0, s.one(CROPS[:3], "crop")), (s.deep - 2, s.one(CROPS[3:], "crop2"))):
        for i in range(n - 1):
            for j in (a, a + 1):
                end = i in (0, n - 2)
                f.put(i, 1, j, "Wood_Goldenwood_Planks" if end else "Soil_Dirt_Tilled")
                if not end and s.one(range(10), "grown", i, j) < 8:
                    f.put(i, 2, j, crop)
    f.put(n - 1, 1, s.deep - 1, "Deco_Bucket")
    f.put(n - 1, 1, 1, "Furniture_Village_Pot")


def espalier(s):
    """Fruit trained flat along a trellis against the lot, a low border at its foot."""
    f, n = s.f, s.n
    s.ground(bh.GRASS, j1=1)
    for i in range(n):
        post = i % 4 == 0 or i == n - 1
        if post:
            f.column(i, 1, 1, 4, "Wood_Goldenwood_Beam")
            continue
        for y in (1, 2, 3, 4):
            leaf = y > 1 and (y == 3 or s.one(range(10), "leaf", i, y) < 6)
            if leaf:
                f.put(i, y, 1, "Plant_Leaves_Apple")
            else:
                f.rail(i, y, 1, "Wood_Goldenwood_Fence")
        if s.one(range(10), "fruit", i) < 5:
            f.put(i, 3, 0, "Plant_Fruit_Apple")
    s.drift(0, n - 1, 0, thick=70)


def hives(s):
    """Three straw hives on a stone shelf out of the wind, clover and tall flowers before them."""
    f, n = s.f, s.n
    s.ground(bh.GRASS, j1=2)
    for i in range(n):
        f.put(i, 1, 2, "Plant_Leaves_Beech")
        if i not in (0, n - 1):
            f.put(i, 1, 1, "Rock_Marble_Brick_Half" if i % 2 else s.stone)
        if i % 2 == 0 and 0 < i < n - 1:
            f.put(i, 2, 1, "Deco_Hive", "front")
    for i in (0, n - 1):
        f.put(i, 2, 2, "Plant_Leaves_Beech")
    s.drift(0, n - 1, 0, bed=("Plant_Flower_Tall_Violet", "Plant_Flower_Bushy_Yellow"), thick=75)


def orchard_rows(s):
    """Two rows of young fruit trees in clipped grass, one being picked."""
    f, n = s.f, s.n
    s.ground([(bh.GRASS, 5), ("Soil_Grass_Deep_Full", 2)], j1=s.deep - 1)
    spots = [(i, j) for j in (1, s.deep - 1) for i in range(1 if j == 1 else 3, n - 1, 5)]
    own = {f.at(a, b) for a in range(n) for b in range(-1, s.deep)}
    front = {f.at(a, b) for a in range(n) for b in (-1, 0)}
    for k, (i, j) in enumerate(spots):
        x, z = f.at(i, j)
        trunk, leaf = ("Wood_Apple_Trunk", "Plant_Leaves_Apple") if k % 2 == 0 else ("Wood_Beech_Trunk", "Plant_Leaves_Crystal")
        f.column(i, j, 1, 3, trunk)
        crown(f.cv, (x, 5, z), (1.6, 1.3, 1.6), leaf, "%s/fruit%d" % (s.salt, k),
              lambda cx, cy, cz: (cx, cz) in own and (5 if (cx, cz) in front else 4) <= cy <= 7, 0.3)
    i, j = spots[0]
    for y in (1, 2, 3):
        f.put(i + 1, y, j, "Furniture_Crude_Ladder", "right")
    f.put(i + 2, 1, j, VILLAGE_CRATE)
    f.put(i + 2, 2, j, "Plant_Fruit_Apple")
    f.put(i + 2, 1, j + 1, BASKET)
    strew(s, ("Plant_Grass_Lush_Short", "Plant_Petals_White", "Plant_Flower_Common_White"), 4)


def potting_bench(s):
    """Where the gardeners pot their seedlings: a plank shelf under a strip of leaves, pots along it, earth in a heap."""
    f, n = s.f, s.n
    s.ground([("Soil_Pebbles", 2), (bh.GRASS, 1)], j1=2)
    for i in (0, n - 1):
        f.column(i, 2, 1, 3, "Wood_Goldenwood_Beam")
    for i in range(n):
        f.put(i, 4, 2, "Wood_Goldenwood_Planks_Half")
        if 0 < i < n - 1:
            f.put(i, 1, 2, "Wood_Goldenwood_Planks")
            f.put(i, 2, 2, s.one(("Furniture_Village_Planter", "Furniture_Village_Pot", s.bed[0], bh.TEMPLE_POT), "pot", i))
    f.put(1, 1, 0, "Soil_Dirt_Half")
    f.put(1, 1, 1, "Soil_Dirt")
    f.put(2, 1, 1, "Soil_Dirt_Half")
    f.put(n - 2, 1, 1, "Furniture_Village_Planter")
    f.put(n - 1, 1, 1, "Deco_Bucket")


def hedge_seat(s):
    """A seat in a hedge clipped round three sides of it."""
    f, n = s.f, s.n
    c = n // 2
    s.ground(bh.CHALK, 1, n - 2, 0, 1)
    for i in range(n):
        f.column(i, 2, 1, 3 if i in (0, n - 1) else 2, "Plant_Leaves_Oak")
    for i in (0, n - 1):
        f.put(i, 1, 1, "Plant_Leaves_Oak")
        f.put(i, 2, 1, "Plant_Leaves_Oak")
        f.put(i, 1, 0, s.bed[0])
    f.put(c, 1, 1, bh.BENCH, "front")
    if n > 5:
        f.put(1 if c > 2 else n - 2, 1, 1, bh.TEMPLE_POT)


# ---------------------------------------------------------------------------------------------------------------
# The builders' yard


def cut_stone(s):
    """Blocks as they come from the cutter, in courses on sleepers, one row still rough."""
    f, n = s.f, s.n
    s.ground([("Soil_Gravel", 3), ("Soil_Quartzite_Gravel", 2)], j1=s.deep - 1)
    block = s.one((bh.QUARTZ_SMOOTH, bh.MARBLE_BRICK, bh.QUARTZ), "stone")
    for j in range(1, s.deep):
        for i in range(n):
            high = (3 if j == s.deep - 1 else 2) - (i in (0, n - 1)) - (s.one(range(5), "gone", i, j) == 0)
            for y in range(1, high + 1):
                f.put(i, y, j, block if y > 1 or i % 3 else bh.QUARTZ_COBBLE)
            if high and s.one(range(4), "slab", i, j) == 0:
                f.put(i, high + 1, j, bh.QUARTZ_HALF)
    f.put(s.one((1, n - 2), "chip"), 1, 0, "Rubble_Quartzite_Medium")
    f.put(n - 1, 1, 0, "Rubble_Quartzite")


def timber_rack(s):
    """Trunks laid up to season between posts, planks beside them."""
    f, n = s.f, s.n
    s.ground([("Soil_Pathway", 2), ("Soil_Gravel", 1)], j1=s.deep - 1)
    back = s.deep - 1
    wood = s.one(("Wood_Beech_Trunk", "Wood_Oak_Trunk"), "wood")
    for i in (0, n - 1):
        f.column(i, back, 1, 4, bh.IRON)
        f.put(i, 1, back - 1, bh.IRON)
        f.put(i, 2, back - 1, bh.IRON_HALF)
    for i in range(1, n - 1):
        for y, j in ((1, back), (2, back), (3, back), (1, back - 1)):
            if y < 3 or i > 1:
                f.beam(i, y, j, wood)
    f.put(1, 2, back - 1, "Plant_Hay_Bundle")
    f.put(n - 2, 2, back - 1, "Wood_Goldenwood_Planks_Half")
    f.put(n - 3, 2, back - 1, "Wood_Goldenwood_Planks_Half")


def pipe_run(s):
    """Pipe laid out on sleepers for the next length of drain, its mouth toward the walk, a coil and a pail by it."""
    f, n = s.f, s.n
    s.ground([("Soil_Gravel", 2), (bh.IRON_SMOOTH, 1), ("Soil_Pathway", 1)], j1=s.deep - 1)
    back = s.deep - 1
    for i in range(n - 1):
        f.beam(i, 1, back, bh.PIPE)
        if 1 <= i < n - 2:
            f.beam(i, 2, back, bh.PIPE)
    for i in range(1, n - 2):
        f.beam(i, 1, back - 1, "Metal_Goblin_Iron_Pipe_Long")
    f.put(0, 1, back - 1, bh.IRON)
    f.put(0, 2, back - 1, bh.IRON_HALF)
    f.put(n - 2, 1, back - 1, bh.IRON)
    f.put(n - 1, 1, back, bh.IRON_STACK)
    f.put(n - 1, 1, back - 1, "Deco_Bucket")


def hoist(s):
    """Three legs of iron pipe with a block and chain between them, lifting a crate out of a hole in the ground."""
    f, n = s.f, s.n
    s.ground([("Soil_Gravel", 2), ("Soil_Pathway", 2)], j1=s.deep - 1)
    c, m = n // 2, s.deep // 2
    for i, j in ((0, s.deep - 1), (n - 1, s.deep - 1), (0, 0), (n - 1, 0)):
        f.column(i, j, 1, 5, bh.IRON)
    for i in range(n):
        for j in (0, s.deep - 1):
            f.put(i, 6, j, bh.IRON_HALF)
    for j in range(1, s.deep - 1):
        f.put(c, 6, j, bh.IRON)
    f.put(c, 5, m, bh.IRON_CHAINS)
    f.put(c, 4, m, bh.IRON_CHAINS)
    f.put(c, 3, m, bh.CRATE, "front")
    for i in (c - 1, c, c + 1):
        for j in (m - 1, m, m + 1):
            f.put(i, 0, j, bh.IRON_PLATFORM if (i, j) == (c, m) else bh.IRON_SMOOTH)
    f.put(c, -1, m, bh.GREEN_LIGHT)
    f.put(1, 1, s.deep - 1, bh.IRON_STACK)
    f.put(n - 2, 1, s.deep - 1, bh.SCRAP, "front")


def bins(s):
    """Three bins walled off with cobble: gravel, scrap and sand, each heaped to its own height."""
    f, n = s.f, s.n
    s.ground([("Soil_Gravel", 2), (bh.QUARTZ_COBBLE, 1)], j1=2)
    for i in range(n):
        f.put(i, 1, 2, bh.QUARTZ_COBBLE)
        f.put(i, 2, 2, "Rock_Quartzite_Cobble_Half" if i % 3 else bh.QUARTZ_COBBLE)
        if i % 3 == 0:
            f.put(i, 1, 1, bh.QUARTZ_COBBLE)
            f.put(i, 1, 0, "Rock_Quartzite_Cobble_Half")
    fills = ("Soil_Quartzite_Gravel", None, "Soil_Sand", "Soil_Gravel")
    first = s.one(range(4), "bin")
    for k, i in enumerate(range(1, n - 1, 3)):
        fill = fills[(first + k) % 4]
        for a in (i, i + 1):
            if a >= n - 1 and a % 3 == 0 or a >= n:
                continue
            if fill:
                f.put(a, 1, 1, fill)
                if a == i and k != 1 and fill + "_Half" in ("Soil_Quartzite_Gravel_Half", "Soil_Gravel_Half"):
                    f.put(a, 1, 0, fill + "_Half")
            else:
                f.put(a, 1, 1, bh.SCRAP if a == i else bh.IRON_STACK)


def saw_pit(s):
    """A trunk on trestles half sawn into planks, the cut boards stacked by it, dust underneath."""
    f, n = s.f, s.n
    s.ground([("Soil_Sand", 2), ("Soil_Pathway", 2)], j1=2)
    for i in (1, n - 3):
        f.put(i, 1, 1, "Wood_Deadwood_Fence", "right")
    for i in range(n - 2):
        f.beam(i, 2, 1, "Wood_Beech_Trunk" if i >= (n - 2) // 2 else "Wood_Goldenwood_Beam")
    f.rail((n - 2) // 2, 3, 1, "Metal_Goblin_Iron_Bars", "j")
    for y in (1, 2):
        f.put(n - 1, y, 2, "Wood_Goldenwood_Planks")
        f.put(n - 1, y, 1, "Wood_Goldenwood_Planks" if y == 1 else "Wood_Goldenwood_Planks_Half")
    f.put(0, 1, 2, bh.CRATE, "front")
    f.put(1, 1, 2, "Wood_Deadwood_Planks_Half")
    f.put(2, 1, 2, "Wood_Deadwood_Planks_Half")
    f.put(n - 2, 1, 0, "Plant_Hay_Bundle")


# ---------------------------------------------------------------------------------------------------------------
# The market


def small_stall(s):
    """A trader's stall open to the walk: a counter under a striped awning, his baskets on it, his stock behind."""
    f, n = s.f, s.n
    s.ground([("Soil_Pathway", 2), ("Wood_Hardwood_Planks", 3)], j1=s.deep - 1)
    back = s.deep - 1
    for i in (0, n - 1):
        f.column(i, 0, 1, 2, "Wood_Hardwood_Beam")
        f.put(i, 3, 0, "Wood_Hardwood_Ornate")
        f.column(i, back, 1, 3 + back, "Wood_Hardwood_Beam")
        f.put(i, 2 + back, back, "Wood_Hardwood_Ornate")
        for j in range(1, back):            # the rafter from post to post, stepped, the cloth lying on it
            f.put(i, 3 + j, j, "Wood_Hardwood_Planks")
            f.raised(i, 2 + j, j, "Wood_Hardwood_Planks_Half")
    for i in range(n):
        cloth = "Cloth_Roof_" + s.cloth[i % 2]
        for j in range(s.deep):
            f.put(i, 4 + j, j, cloth, "front")
        if 0 < i < n - 1:
            f.put(i, 3, 0, cloth + "_Flap", "back")
            f.put(i, 1, 0, "Wood_Hardwood_Planks")
            f.put(i, 2, 0, s.one(CROPS + (BASKET, BASKET), "sold", i))
            f.put(i, 1, back, s.one((bh.CRATE, VILLAGE_CRATE, bh.BARREL), "stock", i))
    f.put(1, 2, back, BASKET)


def hay_wagon(s):
    """A long wagon stood on its wheels, half unloaded, hay down its side."""
    f, n = s.f, s.n
    s.ground([("Soil_Pathway", 3), ("Soil_Dirt_Dry", 1), (bh.QUARTZ_COBBLE, 1)], j1=s.deep - 1)
    a, b = 1, n - 2
    for i in range(a, b + 1):
        for j in (1, 2):
            f.put(i, 2, j, "Wood_Hardwood_Planks")
    for i in (a + 1, b - 1):
        for j in (1, 2):
            f.put(i, 1, j, "Wood_Hardwood_Ornate" if j == 1 else "Wood_Hardwood_Planks")
    for i in range(a, b + 1):
        f.rail(i, 3, 2, WAGON_WHEELS)
    for i, y, block in ((b, 3, "Ingredient_Hay"), (b - 1, 3, "Ingredient_Hay"), (b, 4, "Ingredient_Hay"),
                        (a, 3, bh.BARREL)):
        f.put(i, y, 1, block)
    f.beam(0, 2, 1, "Wood_Hardwood_Beam")
    f.put(n - 1, 1, 1, "Ingredient_Hay")
    f.put(n - 1, 1, 0, "Plant_Hay_Bundle")
    f.put(n - 1, 1, 2, bh.SACK, "front")


def crates(s):
    """Crates stacked in steps against the lot, greens on the low ones."""
    f, n = s.f, s.n
    s.ground([("Soil_Pathway", 2), (bh.QUARTZ_COBBLE, 1)], j1=2)
    peak = s.one((1, n - 2), "peak")
    for i in range(n):
        high = max(1, 3 - abs(i - peak))
        for y in range(1, high + 1):
            f.put(i, y, 2, VILLAGE_CRATE if (i + y) % 2 else bh.CRATE)
        if high < 3:
            f.put(i, high + 1, 2, s.one(CROPS, "crop", i))
        if abs(i - peak) <= 1:
            f.put(i, 1, 1, VILLAGE_CRATE)
            f.put(i, 2, 1, s.one(CROPS, "crop1", i))
    far = 0 if peak > 1 else n - 1
    f.put(far, 1, 1, bh.SACK, "front")
    f.put(peak, 1, 0, BASKET)


def dyed_cloth(s):
    """Cloth hung to dry from a rail, each length its own colour, the dye in tubs before it."""
    f, n = s.f, s.n
    s.ground([("Soil_Pathway", 3), ("Soil_Clay_Cobble_Orange", 1)], j1=1)
    colours = ("Red", "Yellow", "Blue", "Orange", "White")
    first = s.one(range(5), "colour")
    k = 0
    for i in range(n):
        f.put(i, 5, 1, "Wood_Hardwood_Planks_Half")
        if i % 3 == 0:
            f.column(i, 1, 1, 4, "Wood_Hardwood_Beam")
            k += 1
            continue
        for y in range(2 + (k % 2), 5):
            f.put(i, y, 1, "Cloth_Roof_%s_Vertical" % colours[(first + k) % 5], "front")
    for i in range(1, n - 1, 3):
        f.put(i, 1, 0, s.one(("Furniture_Village_Pot", bh.BARREL), "tub", i))


def barrels(s):
    """Casks on their racks, two high, one tapped, a table by them."""
    f, n = s.f, s.n
    s.ground([(bh.QUARTZ_COBBLE, 2), ("Soil_Pathway", 1)], j1=2)
    for i in range(n):
        f.put(i, 1, 2, bh.BARREL)
        f.put(i, 2, 2, "Wood_Hardwood_Planks_Half" if i in (0, n - 1) else "Wood_Hardwood_Planks")
        if 0 < i < n - 1:
            f.put(i, 3, 2, bh.BARREL)
    f.put(1, 1, 1, "Furniture_Village_Stool")
    f.put(n - 2, 1, 1, VILLAGE_CRATE)
    f.put(n - 2, 2, 1, "Deco_Bucket")


def harvest(s):
    """A farmer's corner: a scarecrow for sale over pumpkins, straw and baskets."""
    f, n = s.f, s.n
    s.ground([("Soil_Dirt_Dry", 2), ("Soil_Pathway", 2)], j1=s.deep - 1)
    c = n // 2
    f.put(c, 1, s.deep - 2, "Deco_Scarecrow", "front")
    for i in range(n):
        if abs(i - c) > 1:
            f.put(i, 1, s.deep - 1, "Ingredient_Hay")
            if i in (0, n - 1):
                f.put(i, 2, s.deep - 1, "Ingredient_Hay")
        elif i != c:
            f.put(i, 1, s.deep - 1, BASKET)
    for i in (c - 1, c + 1):
        f.put(i, 1, s.deep - 2, "Plant_Crop_Pumpkin_Item")
    strew(s, ("Plant_Crop_Pumpkin_Item", "Plant_Hay_Bundle", BASKET, "Plant_Crop_Corn_Item"), 4, 0, s.deep - 2)


# ---------------------------------------------------------------------------------------------------------------
# The ruins


def stumps(s):
    """A row of the temple's columns broken off, none two alike, the paving between them lifted by roots."""
    f, n = s.f, s.n
    s.ground([(bh.MOSS, 2), ("Rock_Marble_Cobble", 2), (bh.GRASS, 1)], j1=s.deep - 1)
    back = s.deep - 1
    for k, i in enumerate(range(0, n, 3)):
        high = s.one((1, 2, 3, 4, 5), "high", k)
        f.put(i, 1, back, bh.MARBLE_PILLAR_BASE)
        f.column(i, back, 2, high, bh.MARBLE_PILLAR)
        f.put(i, high + 1, back, bh.MARBLE_ORNATE if high == 5 else s.one((bh.MOSS_RUG, "Rock_Marble_Cobble_Half"), "top", k))
        if i + 2 < n:
            f.put(i + 1, 1, back, s.one(("Rock_Marble_Cobble_Half", "Plant_Fern_Tall", "Rock_Marble_Cobble"), "gap", k))
    strew(s, ("Plant_Fern", "Rubble_Marble", s.bed[0], bh.MOSS_RUG), 4)


def fallen_column(s):
    """A column lying where it fell, its drums run apart, its foot still standing."""
    f, n = s.f, s.n
    s.ground([("Soil_Gravel_Mossy", 2), (bh.MOSS, 2)], j1=2)
    turn = s.one((True, False), "turn")

    def at(k):
        return k if turn else n - 1 - k
    f.put(at(0), 1, 1, bh.MARBLE_PILLAR_BASE)
    f.put(at(0), 2, 1, "Rock_Marble_Cobble_Half")
    gap = s.one((4, 5), "gap")
    for k in range(2, n - 1):
        if k != gap:
            f.beam(at(k), 1, 1, bh.MARBLE_PILLAR)
            if s.one(range(3), "moss", k) == 0:
                f.put(at(k), 2, 1, bh.MOSS_RUG)
    f.put(at(n - 1), 1, 1, bh.MARBLE_ORNATE)
    strew(s, ("Plant_Fern", "Plant_Fern_Tall", "Rubble_Marble_Medium", "Plant_Bush_Lush", s.bed[0]), 5)


def window_wall(s):
    """A wall of the old temple with its window still in it, ivy down one end, fallen stone before it."""
    f, n = s.f, s.n
    s.ground([(bh.MOSS, 2), ("Rock_Marble_Cobble", 1), ("Soil_Gravel_Mossy", 2)], j1=s.deep - 1)
    back = s.deep - 1
    old = mixed(s, [("Rock_Marble_Cobble", 4), (bh.MARBLE_BRICK, 3), ("Rock_Stone_Brick_Mossy", 2)], "old")
    c = n // 2
    for i in range(n):
        # The two piers that carry the window's arch keep their height: only what stands outside them has lost a course.
        high = 6 - abs(i - c) - (i == 0) - (s.one(range(3), "fell", i) == 0 and abs(i - c) > 2)
        for y in range(1, max(1, high) + 1):
            if abs(i - c) <= 1 and y in (2, 3, 4) and not (y == 4 and i != c):
                continue
            f.put(i, y, back, old(i, y, 0))
        if abs(i - c) > 1 and high > 1:
            f.put(i, max(1, high) + 1, back, s.one((bh.MOSS_RUG, "Rock_Marble_Cobble_Half"), "cap", i))
    f.put(c, 2, back, bh.TEMPLE_POT)
    end = s.one((0, n - 1), "ivy")
    f.put(end, 1, back - 1, "Plant_Vine_Wall", "front")
    strew(s, ("Plant_Fern", "Rubble_Marble", "Rock_Marble_Cobble_Half", s.bed[0]), 4, 0, back - 1)


def lily_pool(s):
    """A small still pool in a rim of old marble, ferns leaning over it, a broken column in one corner."""
    f, n = s.f, s.n
    s.ground([(bh.MOSS, 3), ("Rock_Marble_Cobble", 2), (bh.MARBLE_BRICK, 1)], j1=s.deep - 1)
    wet = {(i, j) for i in range(1, n - 1) for j in range(1, s.deep - 1)}
    wet -= {(1, 1), (n - 2, s.deep - 2)} if s.deep > 4 else set()
    for i, j in sorted(wet):
        f.put(i, -1, j, "Soil_Clay_Smooth_Cyan")
        x, z = f.at(i, j)
        f.cv.pour(x, 0, z)
    f.put(0, 1, s.deep - 1, bh.MARBLE_PILLAR_BASE)
    f.column(0, s.deep - 1, 2, 3, bh.MARBLE_PILLAR)
    f.put(0, 4, s.deep - 1, bh.MOSS_RUG)
    for i in range(1, n):
        f.put(i, 1, s.deep - 1, s.one(("Plant_Fern_Tall", "Plant_Bush_Lush", "Rock_Marble_Cobble", "Plant_Fern"), "back", i))
    for i in (0, n - 1):
        for j in range(s.deep - 1):
            if s.one(range(3), "rim", i, j):
                f.put(i, 1, j, s.one(("Rock_Marble_Brick_Half", "Plant_Fern", bh.MOSS_RUG), "rims", i, j))


def sunk_statue(s):
    """One of the temple's figures sunk to its knees in moss, stones set round it by someone since."""
    f, n = s.f, s.n
    s.ground(bh.MOSS, j1=2)
    c = n // 2
    f.put(c, 1, 1, "Furniture_Human_Ruins_Statue_Broken", "front")
    for i, j in ((c - 1, 2), (c, 2), (c + 1, 2)):
        f.put(i, 1, j, "Rock_Marble_Cobble")
        f.put(i, 2, j, bh.MOSS_RUG if i != c else "Rock_Marble_Cobble")
    for i in (c - 2, c + 2):
        if 0 <= i < n:
            f.put(i, 1, 1, "Rock_Marble_Cobble_Half")
    f.put(c - 1, 1, 0, "Plant_Petals_White")
    f.put(c + 1, 1, 0, "Plant_Petals_Blue")
    strew(s, ("Plant_Fern", "Plant_Flower_Common_White", bh.MOSS_RUG), 4)


# ---------------------------------------------------------------------------------------------------------------
# What spans a lane: `span` (hub_quarters.Span) puts blocks by step along the lane, row and cell across it


def leaf_arch(span):
    """The gardens' leaf tunnel: four hoops of goldenwood grown over with leaves and hanging flowers."""
    top = span.clear + 1
    for k in range(0, 7):
        a, b = span.feet(k)
        if k % 2 == 0:
            for c in (a, b):
                span.put(k, 1, c, bh.MARBLE_BRICK)
                for y in range(2, top):
                    span.put(k, y, c, "Wood_Goldenwood_Beam")
        for c in range(a, b + 1):
            edge = c in (a, b)
            roll = span.one(range(10), "leaf", k, c)
            leaf = "Plant_Leaves_Wisteria_Wild" if roll < 3 else "Plant_Leaves_Beech"
            if roll < 9 or edge:
                span.put(k, top, c, leaf)
            if not edge and roll < 6:
                span.put(k, top + 1, c, leaf)
            if edge and k % 2 and roll < 6:
                span.put(k, top - 1, c, leaf)


def pipe_bridge(span):
    """The builders' drain carried over the lane on two iron trestles, a gangway beside it."""
    for k in (0, 3):
        for c in span.feet(k):
            span.put(k, 1, c, bh.IRON)
            for y in range(2, 6):
                span.put(k, y, c, "Metal_Goblin_Iron_Pipe_Long")
    a = min(span.feet(k)[0] for k in range(4))
    b = max(span.feet(k)[1] for k in range(4))
    for c in range(a, b + 1):
        span.put(0, 6, c, bh.IRON_HALF)
        span.put(3, 6, c, bh.IRON_HALF)
        for k in (1, 2):
            span.put(k, 6, c, bh.IRON_PLATFORM)
        span.put(3, 7, c, bh.PIPE, ck.LYING + (0 if span.lane.along_x else 1))
        span.put(0, 7, c, bh.IRON_FENCE, span.wall_turn())
    span.put(3, 8, (a + b) // 2, "Metal_Goblin_Iron_Pipe_Chimney")
    span.put(3, 9, (a + b) // 2, "VFX_Dungeon_Goblin_Smoke_Pipe_Small")


def cloth_sails(span):
    """The market's shade: three sails of cloth strung over the lane between tall poles, each its own colour."""
    for m, colour in enumerate(("Red", "Yellow", "Orange")):
        k = m * 2
        row = span.clear + 1 + (m + 1) % 2
        ends = [span.feet(k + d) for d in (0, 1)]
        a, b = min(e[0] for e in ends), max(e[1] for e in ends)
        for c in (span.feet(k)[0], span.feet(k)[1]):
            for y in range(1, row):
                span.put(k, y, c, "Wood_Hardwood_Beam")
            span.put(k, row, c, "Wood_Hardwood_Ornate")
        for c in range(a, b + 1):
            for d in (0, 1):
                if d or c not in span.feet(k):
                    span.put(k + d, row, c, "Cloth_Block_Wool_%s_Half" % (colour if (c - a) % 3 else "White"))


def broken_arch(span):
    """The ruins' gate over the lane: two piers of old marble, the arch between them fallen at its crown."""
    old = ("Rock_Marble_Cobble", bh.MARBLE_BRICK, "Rock_Marble_Cobble", "Rock_Stone_Brick_Mossy")
    a = min(span.feet(k)[0] for k in (0, 1))
    b = max(span.feet(k)[1] for k in (0, 1))
    top = span.clear + 1
    for k in (0, 1):
        for c, high in ((a, top + 1 + k), (b, top)):
            span.put(k, 1, c, bh.MARBLE_ORNATE)
            for y in range(2, high + 1):
                span.put(k, y, c, span.one(old, "pier%d" % y, k, c))
            span.put(k, high + 1, c, bh.MOSS_RUG if k else "Rock_Marble_Cobble_Half")
        span.put(k, top, a + 1, span.one(old, "spring", k, 0))
        span.put(k, top + 1, a + 1, span.one(old, "spring", k, 1))
        span.put(k, top + 1, a + 2, bh.MARBLE_BRICK)
        span.put(k, top + 2, a + 2, bh.MOSS_RUG)
        span.put(k, top, b - 1, span.one(old, "spring", k, 2))
        span.put(k, top + 1, b - 1, bh.MOSS_RUG)


# ---------------------------------------------------------------------------------------------------------------
# The kinds: the scene, its shortest and longest, how deep, whether a tree stands in it, and its quarters

NW, NE, SW, SE = "North_West", "North_East", "South_West", "South_East"
Nook = namedtuple("Nook", "draw least most deep trees quarters")


def from_bay(name, *quarters):
    """A broad street's bay that suits a lane too."""
    kind = bays.KINDS[name]
    return Nook(kind.draw, kind.least, kind.most, bays.DEEP, 0, quarters)


NOOKS = {
    TREE: Nook(old_tree, 7, 7, 3, 1, (NW, NE, SW, SE)),
    "raised_beds": Nook(raised_beds, 6, 9, 5, 0, (NW,)),
    "espalier": Nook(espalier, 7, 10, 2, 0, (NW,)),
    "hives": Nook(hives, 5, 7, 3, 0, (NW,)),
    "orchard_rows": Nook(orchard_rows, 8, 11, 5, 0, (NW,)),
    "potting_bench": Nook(potting_bench, 5, 6, 3, 0, (NW,)),
    "hedge_seat": Nook(hedge_seat, 5, 6, 3, 0, (NW,)),
    "flower_bed": from_bay("flower_bed", NW),
    "clipped_hedges": from_bay("clipped_hedges", NW),
    "trellis": from_bay("trellis", NW),
    "cut_stone": Nook(cut_stone, 5, 7, 4, 0, (NE,)),
    "timber_rack": Nook(timber_rack, 6, 8, 3, 0, (NE,)),
    "pipe_run": Nook(pipe_run, 6, 9, 2, 0, (NE,)),
    "hoist": Nook(hoist, 5, 5, 5, 0, (NE,)),
    "bins": Nook(bins, 7, 7, 3, 0, (NE,)),
    "saw_pit": Nook(saw_pit, 6, 8, 3, 0, (NE,)),
    "building_stock": from_bay("building_stock", NE),
    "masons": from_bay("masons", NE),
    "pipework": from_bay("pipework", NE),
    "small_stall": Nook(small_stall, 5, 7, 4, 0, (SW,)),
    "hay_wagon": Nook(hay_wagon, 7, 8, 4, 0, (SW,)),
    "crates": Nook(crates, 5, 6, 3, 0, (SW,)),
    "dyed_cloth": Nook(dyed_cloth, 7, 10, 2, 0, (SW,)),
    "barrels": Nook(barrels, 5, 6, 3, 0, (SW,)),
    "harvest": Nook(harvest, 5, 7, 3, 0, (SW,)),
    "produce": from_bay("produce", SW),
    "parked_cart": from_bay("parked_cart", SW),
    "stall_back": from_bay("stall_back", SW),
    "stumps": Nook(stumps, 7, 10, 2, 0, (SE,)),
    "fallen_column": Nook(fallen_column, 7, 9, 3, 0, (SE,)),
    "window_wall": Nook(window_wall, 7, 9, 3, 0, (SE,)),
    "lily_pool": Nook(lily_pool, 6, 8, 5, 0, (SE,)),
    "sunk_statue": Nook(sunk_statue, 5, 6, 3, 0, (SE,)),
    "broken_wall": from_bay("broken_wall", SE),
    "wall_basin": from_bay("wall_basin", SE),
    "boulders": from_bay("boulders", SE),
    "shrine": from_bay("shrine", SE),
}
# By quarter: the lane it spans (the end that lane runs to), the step out from the square it starts at, and its drawing.
OVERHEADS = {NW: ("S", 5, leaf_arch), NE: ("W", 16, pipe_bridge), SW: ("E", 16, cloth_sails), SE: ("N", 9, broken_arch)}
