"""The small unbuilt lots of the hub: the pool Scaffold_Small, four drawings to each quarter, no two alike, and six more
any quarter could hold. build_hub.py writes them (its DESIGNS call `plot`); run that script, never this one.

Which file a lot takes is the hub's own rule, its id over the size of the pool (hublots.pool_pick). So the pool is made as
large as it must be for every small lot to take a file of its own (hublots.pool_of_its_own), each of those files is drawn
from the designs of the quarter its lot stands in (DESIGNS, by the lot's number in its corner), and the numbers no lot
takes are filled from SPARE. Nothing here lists a file's number: rename a lot, or add one, and the pool settles again.

Every drawing is a site at work: open at its front (North, -Z), a cobbled way in, the sign, what is being built, and
nothing in it that opens, burns or can be slept in. The tallest thing stands at the back.
"""
import functools
import math

import build_hub as bh
import hub_gates as gates
import hubkit as hk
import hublots
from buildkit import canvas as ck
from buildkit.shapes import column, one_of, outline, patches, pillar, scatter

BASKET = "Halloween_Basket_Straw"
VILLAGE_CRATE = "Furniture_Village_Crate"
RUIN_GROUND = [(bh.MOSS, 3), ("Soil_Gravel_Mossy", 4), (bh.GRASS, 4)]
YARD_GROUND = [("Soil_Gravel", 4), ("Soil_Pathway", 4), ("Soil_Quartzite_Gravel", 2), (bh.QUARTZ_COBBLE, 1)]
MARKET_GROUND = [("Soil_Pathway", 5), (bh.QUARTZ_COBBLE, 3)]
OLD_STONE = [("Rock_Marble_Cobble", 4), (bh.MARBLE_BRICK, 3), ("Rock_Stone_Brick_Mossy", 2)]


def small_lots():
    return [lot for lot in hk.lots() if lot.size == "Small"]


@functools.lru_cache(maxsize=None)
def pool():
    """The pool's drawings in the order of its files: [(design, the lot that takes it or None)]."""
    lots = small_lots()
    count = hublots.pool_of_its_own([lot.id for lot in lots])
    taken = {hublots.pool_pick(lot.id, count): lot for lot in lots}
    spare = iter(SPARE * count)
    out = []
    for k in range(count):
        lot = taken.get(k)
        if lot is None:
            out.append((next(spare), None))
        else:
            name, number = lot.id.rsplit("_", 1)
            out.append((DESIGNS[name][int(number) - 1], lot))
    return out


def plot(info, number):
    """The pool's file `number`, counted from 0."""
    return pool()[number][0](info, number + 1)


def small_site(info, number, soil=bh.GREEN_GROUND, path_depth=6):
    """A small unbuilt lot begun: its ground, the way in, the sign and a post of its quarter's across from it."""
    design, lot = pool()[number - 1]
    quarter = lot.id.rsplit("_", 1)[0] if lot else next((q for q, own in DESIGNS.items() if design in own), "South_West")
    cv = ck.Canvas(info, hk.SPANS["Small"], "Scaffold_Small_%03d" % number, bh.STAMP, below=3)
    bh.site(cv, "small%d" % number, 4, path_depth, soil)
    gates.sign_and_post(cv, quarter, int(lot.id[-1]) if lot else number, 3, cv.lo + 2)
    return cv


def flowers(cv, options, salt, density, only_on=(bh.GRASS,)):
    scatter(cv, bh.prefab_roots(), cv.lo + 1, cv.lo + 1, cv.hi - 1, cv.hi - 1, options, "%s%s" % (cv.name, salt), density,
            only_on=only_on)


def beam(cv, x, y, z, block, along):
    cv.put(x, y, z, block, ck.LYING + (1 if along == "x" else 0))


# ---------------------------------------------------------------------------------------------------------------
# The gardens


def plot_garden(info, number):
    """A garden square laid out ahead of the house: a stone flower bed (the Enkindled's), young trees, benches."""
    cv = small_site(info, number, [(bh.GRASS, 1)], 5)
    for x, z, _ in outline(-7, -5, 6, 8):
        cv.put(x, 0, z, bh.QUARTZ_COBBLE)
    for x, z, _ in outline(-6, -4, 5, 7):
        cv.put(x, 0, z, bh.QUARTZ_COBBLE)
    cv.fill(-2, 0, cv.lo, 1, 0, -5, bh.QUARTZ_COBBLE)
    bh.hub_stand(cv, 0, 2, bh.FLOWERBED[0], 0)
    for x, z in ((-9, -6), (8, -6), (-9, 9), (8, 9)):
        bh.tree(cv, x, z, 5, 3, bh.BEECH_TRUNK, bh.BEECH_LEAVES, "garden%d-tree%d,%d" % (number, x, z))
    cv.put(-9, 1, 2, bh.BENCH, ck.facing("E"))
    cv.put(8, 1, 2, bh.BENCH, ck.facing("W"))
    bh.hedge(cv, 0, 8)
    flowers(cv, bh.FLOWERS, "flowers", 34)
    return cv


def plot_grove(info, number):
    """A plot still wild: a great beech, a ring of the Kweebecs' stools, a mossy boulder, ferns."""
    cv = small_site(info, number, bh.GREEN_GROUND, 8)
    bh.vanilla(cv, 3, 0, 4, bh.BEECHES, "grove-tree%d" % number, turns=0)
    bh.hub_stand(cv, -7, 1, bh.KWEEBEC_SEATS[0], 0)
    bh.vanilla(cv, -8, 0, 8, bh.MOSSY_STONES, "grove-stone")
    cv.put(-4, 1, -4, bh.KWEEBEC_LANTERN)
    cv.put(8, 1, -5, bh.KWEEBEC_LANTERN)
    flowers(cv, bh.FLOWERS + [("Plant_Fern", 4)], "flowers", 40)
    return cv


def plot_orchard(info, number):
    """An orchard going in: fruit trees in rows, the last holes still open with their stakes beside them, the pickers'
    lean-to at the back."""
    cv = small_site(info, number, [(bh.GRASS, 6), ("Soil_Grass_Deep_Full", 2)], 6)
    cv.fill(-2, 0, -6, 1, 0, 5, patches("orchard-aisle", [("Soil_Pathway", 3), (bh.GRASS, 1)], 2))
    holes = {(8, -4), (8, 1)}
    for z in (-4, 1, 6):
        for x in (-10, -5, 4, 8):
            if (x, z) in holes:
                for dx in (-1, 0, 1):
                    for dz in (-1, 0, 1):
                        cv.put(x + dx, 0, z + dz, "Soil_Dirt")
                cv.clear(x, 0, z)
                cv.put(x, -1, z, "Soil_Dirt")
                cv.put(x + 1, 1, z, "Soil_Dirt_Half")
                cv.put(x - 1, 1, z + 1, "Wood_Goldenwood_Beam")
                continue
            blossom = (x + z) % 3 == 0
            bh.tree(cv, x, z, 3, 2, "Wood_Apple_Trunk", "Plant_Leaves_Crystal" if blossom else "Plant_Leaves_Apple",
                    "orchard%d,%d" % (x, z))
            cv.put(x + 1, 1, z, "Plant_Petals_Pink" if blossom else "Plant_Fruit_Apple", over=False)
    for x in (-3, 2):                       # the lean-to: posts, a plank roof falling to the front, crates of fruit in it
        column(cv, x, 10, 1, 4, "Wood_Goldenwood_Beam")
        column(cv, x, 8, 1, 3, "Wood_Goldenwood_Beam")
    for x in range(-4, 4):
        cv.put(x, 5, 10, "Wood_Goldenwood_Planks")
        cv.put(x, 4, 9, "Wood_Goldenwood_Stairs", ck.facing("N"))
        cv.put(x, 4, 8, "Wood_Goldenwood_Planks_Half")
        cv.put(x, 5, 9, "Wood_Goldenwood_Planks_Half")
    for x, y, z, block in ((-2, 1, 10, VILLAGE_CRATE), (-1, 1, 10, VILLAGE_CRATE), (-1, 2, 10, "Plant_Fruit_Apple"),
                           (-2, 2, 10, VILLAGE_CRATE), (1, 1, 10, bh.BARREL), (0, 1, 10, BASKET), (3, 1, 8, "Deco_Bucket"),
                           (3, 1, 7, BASKET)):
        cv.put(x, y, z, block)
    for y in (1, 2, 3):
        cv.put(-6, y, 1, "Furniture_Crude_Ladder", ck.facing("W"), over=False)
    bh.hedge(cv, 0, 8)
    flowers(cv, [("Plant_Grass_Lush_Short", 5), ("Plant_Flower_Common_White", 2), ("Plant_Petals_White", 2)], "grass", 20)
    return cv


def plot_herbs(info, number):
    """A walled herb garden: beds in a cross, the wall behind them to its full height, and against it a glasshouse whose
    frame is up and whose panes are half in."""
    cv = small_site(info, number, [(bh.GRASS, 3), ("Soil_Pebbles", 4)], 8)
    for x, z, _ in outline(-11, -8, 10, 10):        # the wall, whole at the back, courses short toward the front
        if z == -8 and -5 <= x <= 4:
            continue
        high = 4 if z >= 4 else 3 if z > -2 else 2 if z > -6 else 1
        column(cv, x, z, 1, high, patches("herb-wall", [(bh.QUARTZ_COBBLE, 4), (bh.QUARTZ, 2)], 2)(x, 0, z))
        cv.put(x, high + 1, z, "Rock_Quartzite_Cobble_Half")
    beds = (("Plant_Flower_Bushy_Violet", "Plant_Flower_Tall_Violet"), ("Plant_Flower_Bushy_Yellow", "Plant_Fern"),
            ("Plant_Flower_Bushy_White", "Plant_Flower_Common_White"), ("Plant_Flower_Orchid_Pink", "Plant_Bush_Green"))
    for (x0, z0), (one, two) in zip(((-9, -6), (3, -6), (-9, -2), (3, -2)), beds):
        for x in range(x0, x0 + 6):
            for z in range(z0, z0 + 3):
                rim = x in (x0, x0 + 5)
                cv.put(x, 1, z, "Rock_Marble_Brick_Half" if rim else "Soil_Dirt_Tilled")
                if not rim and one_of(range(9), "herb", x, 0, z):
                    cv.put(x, 2, z, one if one_of((0, 0, 1), "herbs", x, 1, z) == 0 else two)
    cv.fill(-2, 0, -4, 1, 0, 9, bh.QUARTZ_COBBLE)
    x0, z0, x1, z1 = -7, 3, 6, 9
    frame, glass = "Wood_Goldenwood_Beam", bh.SKYLIGHT_GLASS
    for x, z, _ in outline(x0, z0, x1, z1):
        if z == z0 and -2 <= x <= 1:
            continue
        cv.put(x, 1, z, bh.MARBLE_BRICK)
        post = x in (x0, -3, 2, x1) and z in (z0, z1) or x in (x0, x1) and z == 6
        done = x < 0 or z == z1
        for y in (2, 3, 4):
            if post:
                cv.put(x, y, z, frame)
            elif done and not (z == z0 and y == 4 and x > -5):
                cv.put(x, y, z, glass)
    for x in range(x0, x1 + 1):
        for z, y in ((z0, 5), (z1, 5), (6, 8)):
            beam(cv, x, y, z, frame, "x")
        if x in (x0, -3, 2, x1):
            cv.put(x, 7, 6, "Wood_Goldenwood_Planks")
            for z, y in ((4, 6), (5, 7), (8, 6), (7, 7)):
                cv.put(x, y, z, "Wood_Goldenwood_Planks")
                cv.put(x, y - 1, z, "Wood_Goldenwood_Planks")
        elif x < -1:
            for z, y in ((4, 6), (5, 7), (8, 6), (7, 7)):
                cv.put(x, y, z, glass)
                cv.put(x, y - 1, z, glass)
    for x in (-6, -5, -4, 3, 4, 5):         # staging inside, and a stack of panes left out of the wall for the rest
        cv.put(x, 1, 8, "Wood_Goldenwood_Planks")
        cv.put(x, 2, 8, one_of(("Furniture_Village_Planter", "Furniture_Village_Pot", bh.TEMPLE_POT), "staging", x, 0, 0))
    cv.fill(8, 1, 5, 9, 2, 5, glass)
    cv.put(8, 1, 7, bh.CRATE)
    cv.put(0, 1, 7, bh.KWEEBEC_LANTERN)
    flowers(cv, [("Plant_Grass_Lush_Short", 3), ("Plant_Flower_Common_White", 1)], "grass", 14)
    return cv


# ---------------------------------------------------------------------------------------------------------------
# The builders' yard


def plot_frame(info, number):
    """A house begun: its timber frame up on a stone floor, one wall half laid, the goblins' stock and their fence."""
    cv = small_site(info, number, bh.SITE_GROUND)
    fx0, fz0, fx1, fz1 = -6, -4, 5, 7
    cv.fill(fx0, 0, fz0, fx1, 0, fz1, bh.QUARTZ_SMOOTH)
    bh.timber_frame(cv, fx0, fz0, fx1, fz1, 4)
    for x in range(fx0 + 1, fx0 + 5):
        column(cv, x, fz1, 2, 4 - (x - fx0) // 2, bh.QUARTZ)
    for z in range(fz0 + 1, fz0 + 6):
        column(cv, fx0, z, 2, 3, bh.QUARTZ)
    for x in (-1, 0):
        cv.clear(x, 1, fz0)
    for x, y, block in ((3, 1, bh.CRATE), (3, 2, bh.CRATE), (4, 1, bh.BARREL), (2, 1, bh.IRON_STACK)):
        cv.put(x, y, fz0 + 2, block)
    cv.put(-3, 1, 0, bh.SCRAP)
    rubble = ck.pick(bh.RUBBLE, "small")
    for x, z in ((8, 6), (-9, -2), (8, -3)):
        cv.put(x, 1, z, rubble(x, 1, z))
    bh.fence(cv, 1, 8)
    return cv


def plot_store(info, number):
    """The builders' store: a stone granary (the Enkindled's) between scaffold towers, stock stacked before it."""
    cv = small_site(info, number, bh.SITE_GROUND)
    bh.hub_stand(cv, 0, 4, bh.GRANARY[0], 0)
    bh.scaffold_tower(cv, -9, 2, 7, (3, 6))
    bh.yard(cv, 5, -6, "store-yard")
    cv.fill(-10, 1, -6, -8, 1, -5, "Wood_Beech_Trunk", 0)
    cv.fill(-10, 2, -6, -9, 2, -5, "Wood_Beech_Trunk", 0)
    bh.fence(cv, 1, 8)
    return cv


def plot_cutters(info, number):
    """The stone cutters' yard: a rough block of marble in its pit under the crane, half dressed, cut stone in courses to
    one side, spoil to the other."""
    cv = small_site(info, number, YARD_GROUND, 8)
    cv.fill(-4, 0, -1, 4, 0, 6, "Soil_Sand")
    for x, z, _ in outline(-5, -2, 5, 7):
        cv.put(x, 0, z, bh.QUARTZ)
    # The block: dressed smooth on its west, still rough and stepped on its east.
    for x in range(-3, 4):
        for z in range(1, 6):
            high = 4 if x < 1 else 3 - (x - 1) // 2 + (z % 2)
            for y in range(1, high + 1):
                cv.put(x, y, z, bh.MARBLE if x < 0 else bh.MARBLE_BRICK if x < 1 else "Rock_Marble")
    for z in range(1, 6):
        cv.put(-3, 5, z, bh.MARBLE_HALF)
    for y in (1, 2, 3, 4):
        cv.put(-1, y, 0, "Furniture_Goblin_Ladder", ck.facing("N"))
    for x, z in ((3, -1), (-4, 0), (4, 3), (2, 0)):
        cv.put(x, 1, z, "Rubble_Marble_Medium" if x > 2 else "Rubble_Marble")
    bh.crane(cv, 7, 9, 12, 8, bh.MARBLE_BRICK)
    for x0, block, high in ((-11, bh.QUARTZ_SMOOTH, 3), (-8, bh.MARBLE_BRICK, 2)):
        for x in (x0, x0 + 1):
            for z in range(1, 8):
                top = high - (z in (1, 7)) - (one_of(range(4), "stock", x, 0, z) == 0)
                for y in range(1, top + 1):
                    cv.put(x, y, z, block)
                cv.put(x, top + 1, z, bh.QUARTZ_HALF if z % 3 == 0 and x == x0 else "Empty")
    for x in range(7, 11):
        for z in range(-3, 4):
            high = 3 - abs(x - 9) - abs(z) // 2
            for y in range(1, high + 1):
                cv.put(x, y, z, "Soil_Quartzite_Gravel")
            if high >= 0 and one_of(range(3), "spoil", x, 0, z) == 0:
                cv.put(x, max(0, high) + 1, z, "Rubble_Marble")
    for x, y, z, block in ((-8, 1, -5, bh.GOBLIN_TABLE), (-8, 2, -5, "Deco_Bucket"), (-9, 1, -5, bh.GOBLIN_STOOL),
                           (-10, 1, -7, bh.CRATE), (-10, 2, -7, bh.CRATE), (-9, 1, -7, bh.BARREL),
                           (8, 1, -7, bh.IRON_STACK), (8, 2, -7, bh.IRON_STACK), (9, 1, -7, bh.SCRAP)):
        cv.put(x, y, z, block)
    bh.fence(cv, 0, 8)
    return cv


def plot_tower(info, number):
    """The foot of a round tower inside its scaffold: the wall stands past its first windows at the back and only two
    courses at the front, the stair begun inside, the next course stacked on the staging. Its foot is dark stone on a
    proud plinth, its middle tan, its windows and the course over them pale marble; on the east, where the goblins have
    got further, iron straps hold it and iron plate closes the top."""
    cv = small_site(info, number, YARD_GROUND, 9)
    cx, cz, r = -0.5, 2.5, 6.6
    for z in range(-5, 11):
        for x in range(-8, 8):
            d = math.hypot(x - cx, z - cz)
            if d > r:
                if d <= r + 1 and not (abs(x - cx) < 2.6 and z < cz):       # the plinth
                    cv.put(x, 0, z, bh.QUARTZ_DECO)
                    cv.put(x, 1, z, "Rock_Stone_Brick_Half")
                continue
            cv.put(x, 0, z, bh.QUARTZ_SMOOTH if d < r - 1.3 else bh.QUARTZ_DECO)
            if d <= r - 1.3 or abs(x - cx) < 1.6 and z < cz:
                continue
            front = (z - cz) / r                    # -1 at the front, 1 at the back
            high = int(round(5.6 + 3.6 * front + one_of((0, 0, 1), "tower", x // 2, 0, z // 2)))
            iron = x > 1 and front > -0.4           # the goblins' share of the round
            for y in range(1, max(2, high) + 1):
                window = y in (4, 5) and (x in (-1, 0) or z in (2, 3))
                if window:
                    continue
                frame = 3 <= y <= 6 and (x in (-2, -1, 0, 1) or z in (1, 2, 3, 4))
                cv.put(x, y, z, "Rock_Stone_Brick" if y <= 2 else bh.IRON_SMOOTH if iron and (y == 3 or y > 7)
                       else bh.MARBLE_BRICK if frame or y == 7 else bh.QUARTZ_COBBLE if y > 7 else bh.QUARTZ)
    # The pale course's corbels stand out from the wall round the back, a lamp's bracket or a beam's end for later.
    for k in range(7):
        a = math.pi * (0.08 + 0.14 * k)
        x, z = int(round(cx + (r + 0.6) * math.cos(a))), int(round(cz + (r + 0.6) * math.sin(a)))
        if cv.get(x, 7, z) is None and any(cv.get(x + i, 7, z + j) for i, j in ((1, 0), (-1, 0), (0, 1), (0, -1))):
            cv.put(x, 7, z, bh.IRON if x > 1 else bh.MARBLE_ORNATE)
    for k in range(8):                              # the stair, against the wall inside
        a = math.pi * (0.95 - 0.16 * k)
        x, z = int(round(cx + 4.4 * math.cos(a))), int(round(cz + 4.4 * math.sin(a)))
        for y in range(1, 1 + k // 2 + 1):
            cv.put(x, y, z, bh.QUARTZ_SMOOTH)
        if k % 2:
            cv.put(x, k // 2 + 2, z, bh.QUARTZ_HALF)
    bh.scaffold_tower(cv, -11, 2, 9, (4, 8))
    bh.scaffold_tower(cv, 8, 2, 9, (4, 8))
    bh.scaffold_tower(cv, 8, 7, 6, (4,))
    for y in range(1, 9):
        cv.put(-9, y, 1, "Furniture_Goblin_Ladder", ck.facing("N"))
    for x, y, z, block in ((-10, 9, 3, bh.QUARTZ), (-10, 9, 4, bh.QUARTZ_HALF), (9, 5, 3, bh.CRATE), (9, 9, 3, bh.QUARTZ),
                           (9, 5, 8, bh.BARREL), (7, 1, -5, bh.QUARTZ), (8, 1, -5, bh.QUARTZ), (7, 2, -5, bh.QUARTZ_HALF),
                           (9, 1, -5, bh.QUARTZ), (8, 2, -5, bh.QUARTZ), (9, 1, -3, bh.IRON_STACK),
                           (-9, 1, -5, "Soil_Sand"), (-8, 1, -5, "Soil_Gravel_Sand_Half"), (-9, 1, -6, "Deco_Bucket")):
        cv.put(x, y, z, block)
    bh.fence(cv, 0, 8)
    return cv


# ---------------------------------------------------------------------------------------------------------------
# The market


def plot_market(info, number):
    """A market pitch before the traders come: three cloth stalls, a cart, crates and barrels on trodden ground."""
    cv = small_site(info, number, MARKET_GROUND, 6)
    for (x0, x1, z), cloth in (((-10, -5, 0), "Red"), ((4, 9, 0), "Blue"), ((-4, 3, 8), "Yellow")):
        bh.stall(cv, "x", z, x0, x1, "N", cloth, depth=2)
        cv.fill(x0 + 1, 1, z + 1, x1 - 1, 1, z + 1,
                lambda x, y, zz: (bh.CRATE, bh.BARREL, bh.SACK, bh.CRATE)[x % 4])
    bh.hub_stand(cv, -8, 7, bh.CART[0], 1)
    cv.put(8, 1, 8, bh.CRATE)
    cv.put(9, 1, 8, bh.CRATE)
    cv.put(9, 2, 8, bh.CRATE)
    cv.put(0, 1, 2, bh.KWEEBEC_LANTERN)
    for x in (-11, 10):
        bh.tree(cv, x, -7, 4, 2, bh.TRUNK, bh.LEAVES, "market-tree%d" % x)
    return cv


def plot_cottage(info, number, shop=False):
    """A house almost done: one of the Enkindled's cottages (the game's own), a scaffold tower still at its side. As a
    `shop` it has its awning up beside the door already, and its first goods under it."""
    cv = small_site(info, number)
    bh.hub_stand(cv, -2, 1, bh.HOUSES_SMALL[0], 0)
    bh.scaffold_tower(cv, 6, 2, 8, (4, 7))
    cv.put(8, 1, 7, bh.CRATE)
    cv.put(9, 1, 7, bh.BARREL)
    if shop:
        bh.stall(cv, "x", -6, 5, 10, "N", "Orange", depth=2)
        for x, block in ((6, "Plant_Crop_Tomato_Item"), (7, BASKET), (8, "Plant_Crop_Onion_Item"), (9, BASKET)):
            cv.put(x, 1, -5, VILLAGE_CRATE)
            cv.put(x, 2, -5, block)
    else:
        cv.put(7, 1, -3, bh.SACK)
    bh.hedge(cv, 0, 8)
    flowers(cv, bh.FLOWERS, "flowers", 30)
    return cv


def plot_shop(info, number):
    return plot_cottage(info, number, shop=True)


def plot_wagons(info, number):
    """A wagon yard: a long open shed with its cloth half drawn over the rafters, wagons drawn up under it, a wheel off and
    the hay for the beasts in a rick."""
    cv = small_site(info, number, MARKET_GROUND + [("Soil_Dirt_Dry", 3)], 8)
    x0, x1, z0, z1 = -10, 9, 4, 10
    posts = (-10, -4, 3, 9)
    for x in posts:
        for z, high in ((z0, 5), (z1, 7)):
            cv.put(x, 1, z, bh.QUARTZ_COBBLE)
            column(cv, x, z, 2, high, "Wood_Hardwood_Beam")
        for k, z in enumerate(range(z0, z1 + 1)):
            cv.put(x, 6 + k // 3, z, "Wood_Hardwood_Planks")
    for x in range(x0, x1 + 1):
        cv.put(x, 5, z0, "Wood_Hardwood_Planks_Half", over=False)
        cv.put(x, 6, z0, "Wood_Hardwood_Planks", over=False)
        cv.put(x, 8, z1, "Wood_Hardwood_Planks", over=False)
        if x < 1:
            for k, z in enumerate(range(z0, z1 + 1)):
                cv.put(x, 7 + k // 3, z, "Cloth_Block_Wool_%s_Half" % ("Red" if x // 2 % 2 else "White"))
    # Two wagons: one loaded under the cloth, one on its blocks with a wheel leaning on it.
    for ax, load in ((-9, True), (4, False)):
        for x in range(ax, ax + 4):
            for z in range(5, 8):
                cv.put(x, 2, z, "Wood_Hardwood_Planks_Half")
            cv.put(x, 3, 7, "Wood_Hardwood_Fence")
            if load and x > ax:
                cv.put(x, 3, 6, "Ingredient_Hay" if x % 2 else VILLAGE_CRATE)
        for x in (ax, ax + 3):
            for z in (5, 7):
                cv.put(x, 1, z, "Wood_Hardwood_Ornate" if load or x == ax else bh.QUARTZ_COBBLE)
        for z in (3, 4):
            beam(cv, ax + 1, 2, z, "Wood_Hardwood_Beam", "z")
    cv.put(8, 1, 4, "Wood_Hardwood_Ornate")
    for x, y, z in ((6, 1, -2), (7, 1, -2), (8, 1, -2), (6, 1, -1), (7, 1, -1), (8, 1, -1), (7, 2, -2), (8, 2, -2), (8, 2, -1),
                    (8, 3, -2)):
        cv.put(x, y, z, "Ingredient_Hay")
    for x, y, z, block in ((5, 1, -2, "Plant_Hay_Bundle"), (6, 1, 0, "Plant_Hay_Bundle"), (9, 1, -1, "Plant_Hay_Bundle"),
                           (-9, 1, -3, bh.BARREL), (-10, 1, -3, bh.BARREL), (-10, 1, -4, bh.CRATE), (-10, 2, -4, BASKET),
                           (-8, 1, -4, bh.SACK), (-1, 1, 9, VILLAGE_CRATE), (0, 1, 9, VILLAGE_CRATE),
                           (0, 2, 9, "Plant_Crop_Pumpkin_Item"), (0, 1, 5, "Deco_Lantern")):
        cv.put(x, y, z, block)
    for x, z, turn in outline(-12, -12, 11, 11):
        if z == -12 and -5 <= x <= 4 or (x, 1, z) in cv.cells:
            continue
        if turn == 0 and x % 5 == 0 or turn and z % 5 == 0 or (x, z) in ((-12, -12), (11, -12), (-12, 11), (11, 11)):
            column(cv, x, z, 1, 2, "Wood_Hardwood_Beam")
        else:
            cv.put(x, 1, z, "Wood_Hardwood_Fence", turn)
    return cv


def plot_arcade(info, number):
    """An arcade of stalls round three sides of a court, its arches up all round, its roof on along one side only. The
    walls stand on red brick, tan above it, under a pale marble cornice; the arches carry marble keystones and the cloth
    of the stalls already let, and the east side, the goblins' own, is tied and capped with iron."""
    cv = small_site(info, number, [(bh.QUARTZ_COBBLE, 4), ("Soil_Pathway", 2)], 8)
    stone, trim, foot, cap = bh.QUARTZ, bh.MARBLE_ORNATE, "Soil_Clay_Brick", bh.MARBLE_BRICK
    back = [(x, 6) for x in (-9, -5, -1, 3, 8)]
    sides = [(x, z) for x in (-7, 6) for z in (-6, -2, 2)]
    for x, z in back:
        pillar(cv, x, z, 3, bh.QUARTZ_PILLAR_BASE, bh.QUARTZ_PILLAR, trim)
    for x, z in sides:
        pillar(cv, x, z, 3 if x < 0 or z > -5 else 2, bh.QUARTZ_PILLAR_BASE, bh.QUARTZ_PILLAR, trim if x < 0 or z > -5 else None)
    for x in range(-9, 9):
        cv.put(x, 5, 6, stone)
        cv.put(x, 6, 6, "Rock_Marble_Brick_Half")
    for z in range(-6, 7):
        cv.put(-7, 5, z, stone)
        if z < 6:
            cv.put(-7, 6, z, "Rock_Marble_Brick_Half")
        if z > -3:
            cv.put(6, 5, z, bh.IRON_SMOOTH if z < 6 else stone)
            if z < 6:
                cv.put(6, 6, z, bh.IRON_HALF)
    # What stands proud of the arches toward the court: a keystone over each pillar, the stalls' cloth between them.
    for x, _ in back[:4]:
        cv.put(x, 5, 5, trim)
    for x in (-8, -7, -6, -4, -3, -2):
        if cv.get(x, 5, 5) is None:
            cv.put(x, 5, 5, "Cloth_Block_Wool_%s_Half" % ("Red" if x % 2 else "Yellow"))
    for z in (-6, -2, 2):
        cv.put(-6, 5, z, trim)
        if z > -3:
            cv.put(5, 5, z, bh.IRON_ORNATE)
    for z in (-1, 0, 1):
        cv.put(-6, 5, z, "Cloth_Block_Wool_%s_Half" % ("Yellow" if z % 2 else "White"))
    for x, z, _ in outline(-11, -6, 10, 10):         # the outer wall, its courses running out at the front
        if z == -6:
            continue
        high = 5 if z > 4 or x < 0 else 3 if z > -2 else 2
        plate = x == 10 and z < 5                   # the goblins' wall, iron plate over the brick
        column(cv, x, z, 1, high, stone)
        cv.put(x, 1, z, foot)
        if plate:
            column(cv, x, z, 2, high, bh.IRON_SMOOTH if (z // 2) % 2 else bh.IRON)
        if high < 5:
            cv.put(x, high + 1, z, bh.IRON_HALF if plate else bh.QUARTZ_HALF)
        else:
            cv.put(x, 5, z, cap)
    # Piers of brick against the wall's inner face, under the marble.
    for x in (-10, -7, -3, 1, 5, 9):
        column(cv, x, 9, 1, 2, foot)
        column(cv, x, 9, 3, 5, cap)
    for z in (-3, 1, 5):
        column(cv, -10, z, 1, 2, foot)
        column(cv, -10, z, 3, 5, cap)
    roof = ("Cloth_Roof_Red", "Cloth_Roof_White")
    for x in range(-11, 11):                        # the back roof whole, the west one half drawn, the east bare rafters
        for z in (7, 8, 9):
            if x < 3 or z == 9:
                cv.put(x, 6 if z < 10 else 7, z, "Cloth_Block_Wool_%s_Half" % ("Red" if x // 2 % 2 else "White"), over=False)
    for z in range(-5, 7):
        for x in (-10, -9, -8):
            if z > -1:
                cv.put(x, 6, z, "Cloth_Block_Wool_%s_Half" % ("Yellow" if z // 2 % 2 else "White"), over=False)
        if z in (-1, 3):
            for x in range(7, 10):
                beam(cv, x, 5, z, "Wood_Hardwood_Beam", "x")
    # The first stalls: counters between the pillars, goods on those that are let.
    goods = ("Plant_Crop_Tomato_Item", BASKET, "Plant_Crop_Pumpkin_Item", "Plant_Crop_Onion_Item", "Plant_Crop_Carrot_Item")
    for k, x in enumerate((-8, -7, -6, -4, -3, -2, 4, 5, 6)):
        cv.put(x, 1, 7, "Wood_Hardwood_Planks")
        if k < 6:
            cv.put(x, 2, 7, goods[k % 5])
    for k, z in enumerate((-5, -4, -3, -1, 0, 1)):
        cv.put(-8, 1, z, "Wood_Hardwood_Planks")
        if k > 2:
            cv.put(-8, 2, z, goods[(k + 2) % 5])
    for x, y, z, block in ((8, 1, 1, bh.CRATE), (9, 1, 1, bh.CRATE), (9, 2, 1, bh.CRATE), (8, 1, 0, bh.BARREL),
                           (9, 1, -4, "Wood_Hardwood_Planks"), (9, 2, -4, "Wood_Hardwood_Planks_Half"),
                           (8, 1, -4, "Wood_Hardwood_Planks"), (0, 1, 2, bh.QUARTZ_DECO), (0, 2, 2, "Deco_Lantern"),
                           (8, 1, 8, bh.BARREL), (-10, 1, 8, VILLAGE_CRATE), (-10, 2, 8, BASKET)):
        cv.put(x, y, z, block)
    bh.scaffold_tower(cv, 7, -10, 5, (4,))
    return cv


# ---------------------------------------------------------------------------------------------------------------
# The ruins


def old_wall(cv, cells, salt):
    """The temple's wall along `cells` [(x, z, how high)], its top gone to moss."""
    stone = ck.pick(OLD_STONE, salt)
    for x, z, high in cells:
        for y in range(1, high + 1):
            cv.put(x, y, z, stone(x, y, z))
        if high:
            cv.put(x, high + 1, z, one_of((bh.MOSS_RUG, "Rock_Marble_Cobble_Half", bh.MOSS_RUG), salt + "top", x, 0, z))


WILD = [("Plant_Fern", 4), ("Plant_Grass_Lush", 4), ("Plant_Fern_Tall", 2), ("Rubble_Marble", 1),
        ("Plant_Flower_Common_White", 2), ("Plant_Flower_Bushy_Blue", 1)]
WILD_GROUND = (bh.GRASS, bh.MOSS, "Soil_Gravel_Mossy")


def ruin_site(info, number, path_depth=8):
    cv = small_site(info, number, RUIN_GROUND, path_depth)
    return cv


def plot_court(info, number):
    """A court of the old temple dug out of the ground it had sunk into: a floor one step down, its pillars standing
    round it at every height, the back row still carrying its lintel."""
    cv = ruin_site(info, number)
    x0, z0, x1, z1 = -7, -3, 6, 7
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            edge = x in (x0, x1) or z in (z0, z1)
            cv.put(x, -1, z, bh.MARBLE if (x + z) % 2 else bh.MARBLE_BRICK)
            if edge:
                cv.put(x, 0, z, bh.MARBLE_HALF)
            else:
                cv.clear(x, 0, z)
                if one_of(range(9), "court-moss", x, 0, z) == 0:
                    cv.put(x, -1, z, bh.MOSS)
    cv.fill(-2, -1, 0, 1, -1, 3, lambda x, y, z: bh.MARBLE_ORNATE if x in (-2, 1) or z in (0, 3) else bh.CHALK)
    for x, z, _ in outline(x0 - 1, z0 - 1, x1 + 1, z1 + 1):
        if not (z == z0 - 1 and -3 <= x <= 2):
            cv.put(x, 0, z, bh.MARBLE_BRICK)
    row = {(-8, 8): 6, (-4, 8): 6, (3, 8): 6, (7, 8): 4, (-8, 4): 5, (-8, 0): 2, (-8, -4): 3, (7, 4): 1, (7, 0): 3, (7, -4): 5}
    for (x, z), high in sorted(row.items()):
        pillar(cv, x, z, high, bh.MARBLE_PILLAR_BASE, bh.MARBLE_PILLAR, bh.MARBLE_ORNATE if high >= 5 else bh.MOSS_RUG)
    for x in range(-8, 4):
        cv.put(x, 8, 8, bh.MARBLE_BRICK if x % 4 else bh.MARBLE_DECO)
        if x < 0:
            cv.put(x, 9, 8, bh.MARBLE_HALF if x > -7 else bh.MARBLE_BRICK)
    cv.put(-6, 9, 8, bh.MOSS)
    old_wall(cv, [(x, 10, max(0, int(5 - abs(x + 2) * 0.55))) for x in range(-10, 9)], "court-wall")
    # The digging: a heap of earth with a plank up it, a brush pail, a stake line.
    for x in range(8, 11):
        for z in range(-8, -4):
            high = 2 - abs(x - 9) - (z in (-8, -5))
            for y in range(1, high + 1):
                cv.put(x, y, z, "Soil_Dirt")
            if high < 2:
                cv.put(x, max(0, high) + 1, z, "Soil_Dirt_Half")
    cv.put(-10, 1, -6, bh.CRATE)
    cv.put(-10, 1, -5, "Deco_Bucket")
    cv.put(3, 0, 1, bh.MARBLE_PILLAR)
    cv.put(4, 0, 1, bh.MARBLE_PILLAR, ck.LYING)
    flowers(cv, WILD, "wild", 26, WILD_GROUND)
    return cv


def plot_pool(info, number):
    """A still pool let into the ground, stepping stones across it to an old figure on its island, reeds at the back."""
    cv = ruin_site(info, number, 7)
    cx, cz = -0.5, 2.5
    wet = set()
    for x in range(-9, 9):
        for z in range(-4, 10):
            d = math.hypot((x - cx) / 8.4, (z - cz) / 6.2) + (one_of((0, 1, 2), "shore", x // 2, 0, z // 2) - 1) * 0.05
            if d <= 1 and math.hypot(x - cx, z - cz - 2) > 2.3:
                wet.add((x, z))
    stones = {(x, z) for z in range(-5, 4) for x in (-1, 0) if z % 2 == 0} | {(-1, 1), (0, -1), (-1, -3), (0, 3)}
    wet -= stones
    for x, z in sorted(wet):
        cv.put(x, -1, z, "Soil_Clay_Smooth_Cyan")
        cv.pour(x, 0, z)
    for x in range(-10, 10):
        for z in range(-5, 11):
            if (x, z) in wet:
                continue
            by_water = any((x + a, z + b) in wet for a, b in ((1, 0), (-1, 0), (0, 1), (0, -1)))
            if (x, z) in stones or by_water:
                cv.put(x, 0, z, one_of((bh.MARBLE_BRICK, "Rock_Marble_Cobble", "Rock_Stone_Brick_Mossy", bh.MARBLE), "bank", x, 0, z))
    for x in range(-2, 2):
        for z in range(3, 7):
            if (x, z) not in wet:
                cv.put(x, 0, z, bh.MARBLE)
    cv.put(-1, 1, 5, bh.MARBLE_ORNATE)
    cv.put(0, 1, 5, bh.MARBLE_ORNATE)
    cv.put(-1, 2, 5, "Furniture_Human_Ruins_Statue_Broken", ck.facing("N"))
    cv.put(0, 2, 5, bh.MOSS_RUG)
    for x, z, high in ((-9, 8, 6), (8, 8, 4), (-10, 3, 2), (9, 2, 5), (-8, -5, 3)):
        pillar(cv, x, z, high, bh.MARBLE_PILLAR_BASE, bh.MARBLE_PILLAR, bh.MARBLE_ORNATE if high >= 5 else "Rock_Marble_Cobble_Half")
    old_wall(cv, [(x, 11, 4 - abs(x + 6) // 2) for x in range(-11, 2) if 4 - abs(x + 6) // 2 > 0]
             + [(x, 11, 3 - abs(x - 8)) for x in range(6, 11)], "pool-wall")
    for x in (-6, -5, -3, 2, 3, 5, 6):
        if (x, 0, 10) in cv.cells and (x, 10) not in wet and cv.get(x, 1, 10) is None:
            cv.put(x, 1, 10, one_of(("Plant_Fern_Tall", "Plant_Bush_Lush", "Plant_Reeds_Marsh"), "reeds", x, 0, 0))
    cv.put(8, 1, -7, bh.QUARTZ)
    cv.put(9, 1, -7, bh.QUARTZ)
    cv.put(8, 2, -7, bh.QUARTZ_HALF)
    cv.put(9, 1, -6, "Deco_Bucket")
    cv.put(4, 1, 8, "VFX_Dungeon_Goblin_Temple_Motes") if (4, 8) not in wet else None
    flowers(cv, WILD, "wild", 34, WILD_GROUND)
    return cv


def plot_spring(info, number):
    """A great arch of the temple fallen over a spring: one foot still up with its curve breaking off in the air, the
    other in drums on the ground, the water welling up in a basin between them."""
    cv = ruin_site(info, number)
    stone = ck.pick(OLD_STONE, "arch")
    z0 = 5
    left, right = -8, 7
    for z in (z0, z0 + 1):
        for x in (left, left + 1):
            for y in range(1, 8):
                cv.put(x, y, z, bh.MARBLE_ORNATE if y in (1, 6) else stone(x, y, z))
        for k, (x, y) in enumerate(((left + 2, 7), (left + 2, 8), (left + 3, 8), (left + 3, 9), (left + 4, 9), (left + 5, 10),
                                    (left + 4, 10), (left + 6, 10), (left + 1, 8), (left + 7, 10))):
            if k < 9 or z == z0:
                cv.put(x, y, z, bh.MARBLE_BRICK if k % 3 else stone(x, y, z))
        for x in (right - 1, right):
            for y in range(1, 4 - (x == right - 1) - (z - z0)):
                cv.put(x, y, z, stone(x, y, z))
    for x, y, z in ((left, 8, z0), (left + 6, 11, z0), (left + 4, 11, z0 + 1), (right, 4, z0)):
        cv.put(x, y, z, bh.MOSS_RUG)
    # The fallen half: voussoirs in a line toward the front, half in the moss.
    for x, y, z, block in ((4, 1, 3, bh.MARBLE_BRICK), (5, 1, 3, bh.MARBLE_BRICK), (4, 2, 3, "Rock_Marble_Brick_Half"),
                           (5, 1, 1, stone(5, 1, 1)), (6, 1, 1, stone(6, 1, 1)), (6, 2, 1, bh.MOSS_RUG),
                           (8, 1, -1, bh.MARBLE_ORNATE), (7, 1, -2, "Rock_Marble_Cobble_Half"), (8, 1, 2, bh.MARBLE_PILLAR),
                           (9, 1, 4, "Rock_Marble_Cobble"), (3, 1, 5, "Rubble_Marble_Medium"), (9, 1, -4, "Rubble_Marble")):
        cv.put(x, y, z, block)
    basin = {(x, z) for x in range(-5, 3) for z in range(0, 8) if math.hypot(x + 1.5, z - 3.5) <= 3.4}
    for x, z in sorted(basin):
        cv.put(x, -1, z, "Soil_Clay_Smooth_Cyan")
        cv.pour(x, 0, z)
    for x in range(-6, 4):
        for z in range(-1, 9):
            if (x, z) in basin:
                continue
            near = min(math.hypot(x - a, z - b) for a, b in basin)
            if near < 1.5:
                cv.put(x, 0, z, bh.MARBLE_BRICK if (x + z) % 3 else "Rock_Stone_Brick_Mossy")
                if cv.get(x, 1, z) is None and z > 2 and near == 1:
                    cv.put(x, 1, z, one_of((bh.MARBLE_HALF, "Rock_Marble_Cobble_Half", "Plant_Fern"), "rim", x, 0, z))
    for x, high in ((-3, 3), (-2, 5), (-1, 6), (0, 4), (1, 3)):         # the rock it wells out of, moss down its face
        for y in range(1, high + 1):
            cv.put(x, y, 10, bh.MOSS if y == high else "Rock_Quartzite")
        if high > 3:
            cv.put(x, 1, 9, "Rock_Quartzite")
            cv.put(x, 2, 9, bh.MOSS)
    cv.put(-1, 3, 9, "VFX_Dungeon_Goblin_Cave_Drips")
    bh.tree(cv, 7, 9, 5, 3, "Wood_Ash_Trunk", "Plant_Leaves_Ash", "spring-tree")
    cv.put(-10, 1, -5, bh.CRATE)
    cv.put(-9, 1, -5, "Deco_Bucket")
    flowers(cv, WILD, "wild", 36, WILD_GROUND)
    return cv


def plot_stones(info, number):
    """A foundation cleared to its floor and laid out to be built again: the walls' first course in place, every stone
    that belongs on it set out in rows on the grass, a painted slip on each."""
    cv = ruin_site(info, number)
    x0, z0, x1, z1 = -8, 0, 7, 9
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            tile = "Rock_Marble_Cobble" if one_of(range(6), "found", x, 0, z) == 0 else bh.MARBLE if (x // 2 + z // 2) % 2 else bh.MARBLE_BRICK
            cv.put(x, 0, z, tile)
    old_wall(cv, [(x, z, 1 if z == z0 else 4 - abs(x + 4) // 3 if z == z1 else 1 + (z > 6) + (z > 7 and x < 0))
                  for x, z, _ in outline(x0, z0, x1, z1) if not (z == z0 and -3 <= x <= 2)], "found-wall")
    for x, z, high in ((x0, z1, 6), (x1, z1, 4), (x0, z0, 2), (x1, z0, 3)):
        pillar(cv, x, z, high, bh.MARBLE_PILLAR_BASE, bh.MARBLE_PILLAR, bh.MARBLE_ORNATE if high > 4 else bh.MARBLE_HALF)
    # The stones in their rows, each with its slip: a colour to a wall.
    slips = ("Red", "Blue", "Yellow", "White")
    for k, x in enumerate((-10, -8, -6, 5, 7, 9)):
        for m, z in enumerate((-8, -6, -4, -2)):
            if (x, z) in ((5, -8),):
                continue
            block = one_of((bh.MARBLE_BRICK, "Rock_Marble_Cobble", bh.MARBLE_ORNATE, bh.MARBLE_PILLAR), "stone", x, 0, z)
            cv.put(x, 1, z, block)
            if one_of(range(5), "slip", x, 0, z):
                cv.put(x, 2, z, "Cloth_Roof_%s_Flat" % slips[(k + m // 2) % 4])
    bh.scaffold_tower(cv, -4, 5, 5, (4,))
    cv.put(3, 1, 4, bh.GOBLIN_TABLE)
    cv.put(3, 2, 4, "Deco_Bucket")
    cv.put(2, 1, 4, bh.GOBLIN_STOOL)
    cv.put(4, 1, 7, bh.MARBLE_BRICK)
    cv.put(5, 1, 7, bh.MARBLE_BRICK)
    cv.put(5, 2, 7, bh.MARBLE_HALF)
    flowers(cv, WILD, "wild", 20, WILD_GROUND)
    return cv


# By quarter, the drawing of its first to its fourth lot; and what any quarter could hold, for the pool's other numbers.
DESIGNS = {
    "North_West": (plot_garden, plot_herbs, plot_orchard, plot_grove),
    "North_East": (plot_cutters, plot_frame, plot_tower, plot_store),
    "South_West": (plot_wagons, plot_market, plot_arcade, plot_shop),
    "South_East": (plot_court, plot_stones, plot_spring, plot_pool),
}
SPARE = [plot_frame, plot_cottage, plot_garden, plot_market, plot_grove, plot_store]
