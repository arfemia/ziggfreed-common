"""Build CommonLib's own temple hub districts: the Concourse and the scaffolding on unbuilt lots, as prefabs the hub's
generator paints, plus a check that every district's named spots stand on open ground.

    python -I tools/rooms/build_hub.py [--check]        (from the ziggfreed-common repository root)

The prefabs go to zc-instance's Server/Prefabs/ZiggfreedCommon/Hub/ (Concourse, Scaffold_Large, Scaffold_Small), each
drawn on a hubkit.Canvas: anchor-relative, front facing North (-Z), the lot's centre on the floor's own layer at Y 0,
a player walking Y 1. `--check` builds in memory and writes nothing. Pictures: `preview.py hub --out <folder> --png`.

The look follows the Forgotten Temple as Update 7's goblins extended it: the temple's tan quartzite and white marble
brick, its ledge-brick paths, pale lanterns and braziers, moss and old trees growing through it; goblin iron, pipes,
crates and scrap where the goblin builders are still at work; Kweebec lanterns in the gardens; void crystal at the
arrival. Every block id is the installed game's own or one of CommonLib's hub blocks (Server/Item/Items/Hub).

Every shipped district lays the same street block (STREET) as its Floor, so the streets between lots read as one
paving whatever stands on them; a district's prefab paves its own lot.

The spot check: each district file's Anchors (Server/ZiggfreedCommon/HubDistricts/) must stand on a cell with ground
under it and two cells of headroom, inside the lot, or the build fails naming the spot (hubkit.spot_problems).

A consumer's district script imports hubkit and these shapes (column, pillar, tree, balustrade, scatter, patches, foundation,
planter, niche) and the palette names here, draws its own Canvas with its own stamp, and checks its own district files
with hubkit.spot_problems; mmo-skills' tools/hub/build_hall.py is one.
"""
import argparse
import math
import os
import re
import sys
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import blockinfo as bi  # noqa: E402
import hubkit as hk  # noqa: E402

REPO = os.path.normpath(os.path.join(HERE, "..", ".."))
RESOURCES = os.path.join(REPO, "zc-instance", "src", "main", "resources", "Server")
PREFABS = os.path.join(RESOURCES, "Prefabs", "ZiggfreedCommon", "Hub")
DISTRICTS = os.path.join(RESOURCES, "ZiggfreedCommon", "HubDistricts")
HUB_LOTS = os.path.join(REPO, "zc-instance", "src", "main", "java", "com", "ziggfreed", "common", "instance", "hub",
                        "HubLots.java")

# ---------------------------------------------------------------------------------------------------------------
# The palette

STREET = "Rock_Ledge_Brick"
MARBLE = "Rock_Marble_Brick_Smooth"
MARBLE_BRICK = "Rock_Marble_Brick"
MARBLE_ORNATE = "Rock_Marble_Brick_Ornate"
MARBLE_DECO = "Rock_Marble_Brick_Decorative"
MARBLE_HALF = "Rock_Marble_Brick_Smooth_Half"
MARBLE_WALL = "Rock_Marble_Brick_Wall"
MARBLE_PILLAR_BASE = "Rock_Marble_Brick_Pillar_Base"
MARBLE_PILLAR = "Rock_Marble_Brick_Pillar_Middle"
QUARTZ = "Rock_Quartzite_Brick"
QUARTZ_SMOOTH = "Rock_Quartzite_Brick_Smooth"
QUARTZ_DECO = "Rock_Quartzite_Brick_Decorative"
QUARTZ_HALF = "Rock_Quartzite_Brick_Half"
QUARTZ_PILLAR_BASE = "Rock_Quartzite_Brick_Pillar_Base"
QUARTZ_PILLAR = "Rock_Quartzite_Brick_Pillar_Middle"
QUARTZ_COBBLE = "Rock_Quartzite_Cobble"
CHALK = "Rock_Chalk_Brick_Smooth"
STONE = "Rock_Stone"
VOID_BLOCK = "Rock_Crystal_Void_Block"
VOID_CRYSTALS = [("Rock_Crystal_Void_Small", 2), ("Rock_Crystal_Void_Medium", 2), ("Rock_Crystal_Void_Large", 1)]
LANTERN = "Furniture_Temple_Light_Lantern"
WINDOW_PANE = "Furniture_Temple_Light_Window"
BRAZIER = "Furniture_Temple_Light_Brazier"
STATUE = "Furniture_Temple_Light_Statue"
BENCH = "Furniture_Temple_Light_Bench"
TEMPLE_POT = "Furniture_Temple_Light_Pot"
KWEEBEC_LANTERN = "Furniture_Kweebec_Lantern"
GRASS = "Soil_Grass_Full"
MOSS = "Plant_Moss_Block_Green"
MOSS_RUG = "Plant_Moss_Rug_Green"
TRUNK = "Wood_Oak_Trunk"
LEAVES = "Plant_Leaves_Oak"
BEECH_TRUNK = "Wood_Beech_Trunk"
BEECH_LEAVES = "Plant_Leaves_Beech"
FLOWERS = [("Plant_Flower_Common_Red2", 2), ("Plant_Flower_Common_Yellow2", 2), ("Plant_Flower_Common_Cyan2", 1),
           ("Plant_Grass_Sharp_Short", 5), ("Plant_Bush", 2), ("Plant_Flower_Tall_Blue", 1)]
IRON = "Metal_Goblin_Iron"
IRON_SMOOTH = "Metal_Goblin_Iron_Smooth"
IRON_HALF = "Metal_Goblin_Iron_Half"
IRON_ORNATE = "Metal_Goblin_Iron_Ornate"
IRON_FENCE = "Metal_Goblin_Iron_Fence"
BRONZE_FENCE = "Metal_Bronze_Fence"
IRON_PLATFORM = "Metal_Goblin_Iron_Bars_Platforms"
IRON_STACK = "Metal_Goblin_Iron_Stack"
IRON_CHAINS = "Metal_Goblin_Iron_Chains_Vertical"
IRON_ROOF = "Metal_Goblin_Iron_Roof_Flat"
PIPE = "Metal_Goblin_Iron_Pipe_Large"
PIPE_GLOWY = "Metal_Goblin_Iron_Pipe_Large_Glowy"
GOBLIN_BRAZIER = "Furniture_Goblin_Brazier"
GOBLIN_CANDLE = "Furniture_Goblin_Candle"
GOBLIN_POT = "Furniture_Goblin_Pot_Loot"
GOBLIN_TABLE = "Furniture_Goblin_Table"
GOBLIN_STOOL = "Furniture_Goblin_Stool"
CRATE = "Furniture_Ancient_Crate"
BARREL = "Furniture_Ancient_Barrel"
SACK = "Furniture_Ancient_Sack"
SCRAP = "Deco_Scrap_Pile_Shiny"
RUBBLE = [("Rubble_Quartzite", 3), ("Rubble_Quartzite_Medium", 1), ("Rubble_Marble", 1)]

# CommonLib's own hub blocks (Server/Item/Items/Hub).
DOOR_TEMPLE = "Zc_Hub_Door_Temple"
DOOR_OVERWORLD = "Zc_Hub_Door_Overworld"
SIGN_BUILDING = "Zc_Hub_Sign_Building"
MAP_BOARD = "Zc_Hub_Map_Board"
NOTICE_BOARD = "Zc_Hub_Notice_Board"
LORE_WELCOME = "Zc_Hub_Lore_Welcome"
LORE_WORK_ORDER = "Zc_Hub_Lore_Work_Order"
LORE_KWEEBEC = "Zc_Hub_Lore_Kweebec"


def m(x):
    """The cell mirrored across the lot's middle line (a lot of even span has its middle between -1 and 0)."""
    return -1 - x


# ---------------------------------------------------------------------------------------------------------------
# Shapes


def column(cv, x, z, y0, y1, block, rot=0):
    for y in range(y0, y1 + 1):
        cv.put(x, y, z, block, rot)


def pillar(cv, x, z, height, base, middle, cap=None, light=None, y=1):
    """A pillar standing on the floor at Y `y`: its base, middle blocks up to `height`, a cap, and a light on top."""
    cv.put(x, y, z, base)
    column(cv, x, z, y + 1, y + height - 1, middle)
    top = y + height
    if cap:
        cv.put(x, top, z, cap)
        top += 1
    if light:
        cv.put(x, top, z, light)


def tree(cv, x, z, trunk_height, radius, trunk=TRUNK, leaves=LEAVES, salt="tree", y=1):
    """A rough old tree: a trunk and a lumpy crown, which never overwrites anything already drawn."""
    column(cv, x, z, y, y + trunk_height - 1, trunk)
    cy = y + trunk_height
    chance = hk.pick([(True, 5), (False, 1)], salt)
    for dy in range(-radius + 1, radius):
        for dz in range(-radius, radius + 1):
            for dx in range(-radius, radius + 1):
                d = (dx * dx + dz * dz) / float(radius * radius) + (dy * dy) / float(max(1, radius - 1) ** 2)
                if d > 1.05 or not chance(x + dx, cy + dy, z + dz):
                    continue
                c = (x + dx, cy + dy, z + dz)
                if cv.inside(*c) and c not in cv.cells:
                    cv.put(c[0], c[1], c[2], leaves)


def balustrade(cv, is_open, posts=()):
    """A low marble balustrade round the lot's edge, a lantern pillar every eight, at the corners and at each (x, z) of
    `posts`, nothing where `is_open(x, z)` or where something stands already. A wall runs along X unturned and keeps the
    turn it is drawn with, so the west and east edges' are turned a quarter to run along theirs."""
    lo, hi = cv.lo, cv.hi
    for i in range(lo, hi + 1):
        for x, z in ((i, lo), (i, hi), (lo, i), (hi, i)):
            if is_open(x, z) or (x, 1, z) in cv.cells:
                continue
            along_x = z in (lo, hi)
            along = x if along_x else z
            if along % 8 == 0 or along in (lo, hi) or (x, z) in posts:
                pillar(cv, x, z, 3, MARBLE_PILLAR_BASE, MARBLE_PILLAR, MARBLE_ORNATE, LANTERN)
            else:
                cv.put(x, 1, z, MARBLE_WALL, 0 if along_x else 1)


def scatter(cv, x0, z0, x1, z1, options, salt, density, y=1, only_on=None):
    """Props on the floor at Y `y` over a rectangle, a stable share of the free cells (`density` out of 100)."""
    roll = hk.pick([(True, density), (False, 100 - density)], salt + "/roll")
    choose = hk.pick(options, salt)
    for z in range(min(z0, z1), max(z0, z1) + 1):
        for x in range(min(x0, x1), max(x0, x1) + 1):
            if not cv.inside(x, y, z) or (x, y, z) in cv.cells or not roll(x, y, z) or near_prefab(cv, x, z):
                continue
            if only_on and cv.get(x, y - 1, z) not in only_on:
                continue
            cv.put(x, y, z, choose(x, y, z))


_ROOTS = []


def near_prefab(cv, x, z, margin=1):
    """Does a prefab `cv` spawns stand over the column (x, z) (its footprint, `margin` wider)? Moss and flowers
    leave its footing alone, so a spawned prefab never lands on them."""
    if not cv.children:
        return False
    if not _ROOTS:
        _ROOTS.extend(prefab_roots())
    for (cx, _, cz), (key, turns) in cv.children.items():
        b = hk.child_bounds(_ROOTS, key, turns)
        if b and cx + b[0][0] - margin <= x <= cx + b[1][0] + margin \
                and cz + b[0][2] - margin <= z <= cz + b[1][2] + margin:
            return True
    return False


def patches(salt, options, size=5):
    """A block per cell that changes in patches about `size` blocks across, not cell by cell."""
    chooser = hk.pick(options, salt)

    def at(x, y, z):
        return chooser(x // size, 0, z // size) if hk.pick([(True, 3), (False, 1)], salt + "/keep")(x, y, z) \
            else chooser(x, y, z)
    return at


def foundation(cv, block=QUARTZ, core=STONE):
    """Stone under the lot's paving, stepping in as it goes down, so its edge reads as built ground from below."""
    lo, hi = cv.lo, cv.hi
    cv.fill(lo, -1, lo, hi, -1, hi, block, over=False)
    cv.fill(lo + 2, -2, lo + 2, hi - 2, -2, hi - 2, block, over=False)
    if cv.below >= 3:
        cv.fill(lo + 5, -3, lo + 5, hi - 5, -3, hi - 5, core, over=False)


# ---------------------------------------------------------------------------------------------------------------
# The game's own prefabs, placed whole by marker (hubkit.spawn): the hub's painter writes each where its marker
# stands, so a vanilla tree costs one cell here. Every key is checked against the installed game by the build.


def keys(fmt, numbers):
    return tuple(fmt % n for n in numbers)


LAMP_POSTS = keys("Npc.Kweebec.Oak.Lampposts.Kweebec_Oak_Lampposts_%03d", (1, 3, 5, 7, 9))
BEECHES = keys("Orbis.Trees.Beech.Stage_4.Beech_Stage4_%03d", range(1, 11))
OAKS = keys("Orbis.Trees.Oak.Stage_4.Oak_Stage4_%03d", range(1, 7))
GREAT_OAKS = keys("Orbis.Trees.Oak.Stage_5.Oak_Stage5_%03d", range(1, 7))
MOSSY_ROCKS = keys("Rock_Formations.Rocks.Quartzite.Moss_Large.Rocks_Quartzite_Moss_Large_%03d", (1, 2))
MOSSY_STONES = keys("Rock_Formations.Rocks.Quartzite.Moss_Small.Rocks_Quartzite_Moss_Small_%03d", (1, 2, 3))
RUINS = keys("Monuments.Incidental.Quartzite.Ruins.Incidental_Quartzite_%03d", range(1, 6)) + keys(
    "Monuments.Incidental.Quartzite.Ruins.Incidental_Quartzite_Monuments_Incidental_Quartzite_%03d", (6, 7, 8))
FOUNTAIN = ("Orbis.NPC.Enkindled.Deco_Fountains.Deco_Fountains_001",)
KWEEBEC_SEATS = keys("Npc.Kweebec.Oak.Seats.Small.Kweebec_Oak_Seats_Small_%03d", (1, 2, 3))
HANGING_ROCKS = keys("Rock_Formations.Stalactites.Stone.Ceiling.Stalactites_Stone_Ceiling_%03d", (2, 2, 1))
FLOATING_ROCKS = keys("Rock_Formations.Rocks.Floating.Rocks_Floating_%03d", (1, 2))
CALCITE_GIANTS = keys("Rock_Formations.Rocks.Calcite.Floating.Giant.50.Rocks_Calcite_Floating_Giant_50_%03d",
                      range(1, 6))
CALCITE_ROCKS = keys("Rock_Formations.Rocks.Calcite.Floating.Large.20.Rocks_Calcite_Large_20_%03d", range(1, 11))
MESAS = keys("Rock_Formations.Pillars.Marble.Large.Pillars_Marble_Large_Pillar_%03d", (1, 2, 3, 4, 5, 6, 7, 9, 10))


def prefab_roots():
    """The Server/Prefabs folders a marker's key resolves in: the game's own (its shared source) first, as hubkit's
    checks read them, then CommonLib's."""
    return [os.path.join(bi.vanilla_server(HERE), "Prefabs"), os.path.join(RESOURCES, "Prefabs")]


def one_of(options, salt, x, y, z):
    """One of `options`, the same on every run for the same salt and place."""
    return hk.pick([(o, 1) for o in options], salt)(x, y, z)


def vanilla(cv, x, y, z, options, salt, turns=None):
    """One of the game's prefabs from `options`, its anchor (its own ground layer) on (x, y, z), picked and turned
    the same way on every run."""
    t = one_of((0, 1, 2, 3), salt + "/turn", x, y, z) if turns is None else turns
    return cv.spawn(x, y, z, one_of(options, salt, x, y, z), t)


# ---------------------------------------------------------------------------------------------------------------
# Shared pieces: drawn once here, used by the Concourse, the surroundings and every district script (mmo-skills'
# Adventurers' Hall), so a later district is built from the same parts.


def lamp_post(cv, x, z, salt, y=0):
    """A Kweebec oak lamp post, the game's own, rooted in the ground at (x, z) (the floor's layer): a trunk two cells
    across with a lantern about five blocks up."""
    return vanilla(cv, x, y, z, LAMP_POSTS, salt)


def wall_bay(cv, axis, line, a0, a1, height, outward, wall=QUARTZ, window=True, y=1):
    """One bay of a temple wall on the line `line`, running along `axis` ('x' or 'z') from a0 to a1: a quartzite
    plinth and a marble cornice, a pier with a marble capital at each end standing proud on the `outward` side (+1 or
    -1 across the wall), and (`window`) a tall window in the middle, the temple's pale panes under a pointed head."""
    def at(a, off=0):
        return (a, line + off) if axis == "x" else (line + off, a)
    top = y + height - 1
    w0, w1 = a0 + 2, a1 - 2
    sill, head = y + 2, top - 2
    mid = (w0 + w1) / 2.0
    pane = 0 if axis == "x" else 1
    for a in range(a0, a1 + 1):
        x, z = at(a)
        cv.put(x, y, z, QUARTZ_DECO)
        for yy in range(y + 1, top):
            opening = window and w0 <= a <= w1 and sill < yy < head + (abs(a - mid) < 1)
            cv.put(x, yy, z, WINDOW_PANE if opening else (MARBLE_DECO if yy in (sill, head) and window and
                                                          w0 <= a <= w1 else wall), pane if opening else 0)
        cv.put(x, top, z, MARBLE_BRICK)
    for a in (a0, a1):
        x, z = at(a, outward)
        cv.put(x, y, z, QUARTZ_PILLAR_BASE)
        column(cv, x, z, y + 1, top, QUARTZ_PILLAR)
        cv.put(x, top + 1, z, MARBLE_ORNATE)


def stall(cv, axis, front, a0, a1, toward, cloth, y=1, height=3, depth=1):
    """A stall's canopy: an oak post at each front corner (cells a0 and a1 along `axis` on the line `front`) and a
    cloth awning across them at `height` blocks, sloping down toward `toward` (the compass side its customers stand
    on), `depth` rows deep (each row back one higher, posts under the back corners too), a flap hanging along its low
    edge between the front posts. `cloth` is the game's cloth roof colour (Red, Blue, Green, Yellow, White, Orange,
    Leather, Hide)."""
    nx, nz = SIDES[toward][1]
    step = -(nx if axis == "z" else nz)

    def at(a, d=0):
        line = front + step * d
        return (a, line) if axis == "x" else (line, a)
    top = y + height
    roof = "Cloth_Roof_" + cloth
    for d in range(depth):
        if d in (0, depth - 1):
            for a in (a0, a1):
                x, z = at(a, d)
                column(cv, x, z, y, top + d - 1, TRUNK)
        for a in range(a0, a1 + 1):
            x, z = at(a, d)
            cv.put(x, top + d, z, roof, hk.facing(toward))
    for a in range(a0 + 1, a1):
        x, z = at(a)
        cv.put(x, top - 1, z, roof + "_Flap", hk.facing(OPPOSITE[toward]))


# ---------------------------------------------------------------------------------------------------------------
# The Concourse (a Large lot, 64 square)


def concourse(info):
    cv = hk.Canvas(info, 64, "Concourse", below=4)
    lo, hi = cv.lo, cv.hi  # -32, 31

    def ground(x, y, z):
        u, v = x + 0.5, z + 0.5
        au, av = abs(u), abs(v)
        r = math.hypot(u, v)
        if r <= 1.5:
            return VOID_BLOCK
        if r <= 3.6:
            return MARBLE_ORNATE
        if r <= 5.2:
            return QUARTZ_DECO
        if r <= 7.2:
            return CHALK
        if min(au, av) <= 2.5:
            return QUARTZ
        if min(au, av) <= 3.5:
            return QUARTZ_DECO
        if au >= 21 and av >= 21:
            return GRASS
        if max(au, av) >= 29.5:
            return MARBLE_BRICK
        if abs(r - 12.5) <= 0.5:
            return CHALK
        return MARBLE
    cv.fill(lo, 0, lo, hi, 0, hi, ground)
    foundation(cv)

    landing(cv)
    perimeter(cv)
    for x, z in ((0, lo), (0, hi), (lo, 0), (hi, 0)):
        gateway(cv, x, z)
    for sx in (1, -1):
        for sz in (1, -1):
            garden(cv, sx, sz)
    avenue_planters(cv)
    map_board(cv)
    temple_door(cv)
    overworld_door(cv)
    notice_boards(cv)
    construction_corner(cv)
    kweebec_corner(cv)
    moss(cv)
    return cv


def landing(cv):
    """The arrival: void crystal in the floor where players land, the rose round it, crystals on the diagonals and a
    ring of eight lantern pillars just outside, open along the avenues."""
    crystals = hk.pick(VOID_CRYSTALS, "rose")
    for x, z in ((4, 4), (m(4), 4), (4, m(4)), (m(4), m(4))):
        cv.put(x, 1, z, MARBLE_DECO)
        cv.put(x, 2, z, crystals(x, 2, z))
    for a, b in ((5, 10), (10, 5)):
        for x, z in ((a, b), (m(a), b), (a, m(b)), (m(a), m(b))):
            pillar(cv, x, z, 4, MARBLE_PILLAR_BASE, MARBLE_PILLAR, MARBLE_ORNATE, LANTERN)


def perimeter(cv):
    """The balustrade round the Concourse, open at the four gateways."""
    lo, hi = cv.lo, cv.hi
    balustrade(cv, lambda x, z: abs((x if z in (lo, hi) else z) + 0.5) <= 6)


def gateway(cv, x, z):
    """A gateway arch on the lot's edge at (x, z), the side lot's door straight across the street: two quartzite piers,
    a marble lintel and a crown of void crystal, a lantern either end."""
    along_x = z in (cv.lo, cv.hi)

    def at(k):
        return (k, z) if along_x else (x, k)

    for k in (5, 6, m(5), m(6)):
        px, pz = at(k)
        column(cv, px, pz, 1, 6, QUARTZ)
    for k in range(m(7), 7):
        px, pz = at(k)
        cv.put(px, 7, pz, MARBLE_ORNATE if k in (m(7), 6) else MARBLE_BRICK)
        if m(3) <= k <= 2:
            cv.put(px, 8, pz, MARBLE_DECO)
    for k in (m(0), 0):
        px, pz = at(k)
        cv.put(px, 9, pz, VOID_BLOCK)
    for k in (m(7), 6):
        px, pz = at(k)
        cv.put(px, 8, pz, LANTERN)


def garden(cv, sx, sz):
    """An overgrown corner: an old beech (the game's own) through the paving, a mossy boulder, flowers, a Kweebec
    lantern, a crystal and (south-west) the temple's statue; the north-east one holds the temple's old quartzite
    fountain (the Enkindled's, the game's own) instead of the beech."""
    cx = 25 if sx > 0 else m(25)
    cz = 25 if sz > 0 else m(25)
    salt = "garden%d%d" % (sx, sz)
    if (sx, sz) == (1, -1):
        vanilla(cv, cx + 1, 0, cz - 1, FOUNTAIN, salt, turns=0)
        scatter(cv, cx - 8, cz - 8, cx + 8, cz + 8, FLOWERS, salt + "f", 25, only_on=(GRASS,))
        return
    vanilla(cv, cx - sx, 0, cz - sz, BEECHES, salt)
    vanilla(cv, cx - sx, 0, cz - sz * 5, MOSSY_STONES, salt + "b")
    cv.put(cx - sx * 2, 1, cz + sz * 3, KWEEBEC_LANTERN, over=False)
    cv.put(cx + sx * 3, 1, cz - sz * 2, KWEEBEC_LANTERN, over=False)
    if (sx, sz) == (-1, 1):
        cv.put(cx + sx * 2, 1, cz - sz * 4, STATUE, hk.facing("N"), over=False)
    crystals = hk.pick(VOID_CRYSTALS, salt + "c")
    cv.put(cx - sx * 4, 1, cz + sz * 1, crystals(cx, 1, cz), over=False)
    scatter(cv, cx - 8, cz - 8, cx + 8, cz + 8, FLOWERS, salt + "f", 40, only_on=(GRASS,))


def planter(cv, x, z, salt, height=4, radius=2):
    """A square planter on the paving: grass in a quartzite rim, a young tree or a Kweebec lantern in it."""
    for dx in (-1, 0, 1):
        for dz in (-1, 0, 1):
            cv.put(x + dx, 0, z + dz, GRASS)
            if (dx, dz) != (0, 0):
                cv.put(x + dx, 1, z + dz, QUARTZ_HALF)
    tree(cv, x, z, height, radius, TRUNK, LEAVES, salt)


def avenue_planters(cv):
    """Young trees in planters lining the four avenues, two each side, and a Kweebec lamp post between each pair."""
    for d in (16, 24):
        for x, z in ((6, d), (m(6), d), (6, m(d)), (m(6), m(d)), (d, 6), (d, m(6)), (m(d), 6), (m(d), m(6))):
            planter(cv, x, z, "planter%d,%d" % (x, z), height=3 + (d == 24), radius=2)
    for x, z in ((4, 20), (m(5), 20), (4, m(21)), (m(5), m(21)), (20, 4), (20, m(5)), (m(21), 4), (m(21), m(5))):
        lamp_post(cv, x, z, "avenue-lamp")


def map_board(cv):
    """The hub map ahead-left of the arrival, just off the north avenue so the way north stays open: a framed board
    three wide facing the landing, the welcome note on its stand at its right end, the Porter beside that on the
    avenue's edge, and the temple's statue on a plinth across the avenue to match it."""
    z = -7
    x0 = m(9)
    for x in (x0, x0 + 4):
        pillar(cv, x, z, 3, MARBLE_PILLAR_BASE, MARBLE_PILLAR)
    cv.fill(x0 + 1, 1, z, x0 + 3, 1, z, MARBLE_DECO)
    for x in range(x0 + 1, x0 + 4):
        cv.put(x, 2, z, MAP_BOARD, hk.facing("S"))
    cv.fill(x0, 3, z, x0 + 4, 3, z, MARBLE_ORNATE)
    cv.put(x0 + 2, 4, z, LANTERN)
    cv.put(x0 + 5, 1, z + 1, MARBLE_DECO)
    cv.put(x0 + 5, 2, z + 1, LORE_WELCOME, hk.facing("S"))
    cv.put(m(x0 + 2), 1, z, MARBLE_ORNATE)
    cv.put(m(x0 + 2), 2, z, STATUE, hk.facing("S"))


def niche(cv, cx, cz, wall, trim, roof):
    """A three-sided niche round a door pad at (cx, cz - 1), open to the south: walls 7 wide and 5 high, a flat roof,
    trim on the front corners."""
    for x in range(cx - 3, cx + 4):
        column(cv, x, cz - 3, 1, 5, wall)
    for z in range(cz - 2, cz + 2):
        column(cv, cx - 3, z, 1, 5, wall)
        column(cv, cx + 3, z, 1, 5, wall)
    for x in range(cx - 3, cx + 4):
        for z in range(cz - 3, cz + 2):
            cv.put(x, 6, z, roof)
    for x in (cx - 3, cx + 3):
        cv.put(x, 6, cz + 1, trim)
        cv.put(x, 7, cz + 1, trim)


def temple_door(cv):
    """The way back to the temple, ahead-left of the arrival: a marble niche round a portal pad in the temple's own
    gateway shape, its pale braziers either side, the goblins' painting of the temple on its back wall."""
    cx, cz = m(15), m(15)
    niche(cv, cx, cz, MARBLE_BRICK, MARBLE_ORNATE, MARBLE_HALF)
    cv.fill(cx - 2, 0, cz - 2, cx + 2, 0, cz + 2, MARBLE_ORNATE)
    cv.put(cx, 1, cz - 1, DOOR_TEMPLE, hk.facing("S"))
    cv.put(cx - 1, 3, cz - 2, "Goblin_Painting_ForgottenTemple", hk.facing("S"))
    for x in (cx - 4, cx + 4):
        cv.put(x, 1, cz + 2, BRAZIER)
    cv.put(cx, 7, cz - 1, LANTERN)
    for x in (cx - 4, cx + 4):
        cv.put(x, 1, cz - 3, MOSS)
        cv.put(x, 2, cz - 3, MOSS_RUG)


def overworld_door(cv):
    """The way out to the overworld, ahead-right of the arrival: a goblin-built iron niche round the same pad, goblin
    braziers, a glowing pipe and the goblins' painting of a traveller."""
    cx, cz = 15 - 1, m(15)
    niche(cv, cx, cz, IRON, IRON_ORNATE, IRON_HALF)
    cv.fill(cx - 2, 0, cz - 2, cx + 2, 0, cz + 2, IRON_SMOOTH)
    cv.put(cx, 1, cz - 1, DOOR_OVERWORLD, hk.facing("S"))
    cv.put(cx - 1, 3, cz - 2, "Goblin_Painting_Portal", hk.facing("S"))
    for x in (cx - 4, cx + 4):
        cv.put(x, 1, cz + 2, GOBLIN_BRAZIER)
    column(cv, cx + 4, cz - 3, 1, 8, PIPE_GLOWY)
    cv.put(cx - 4, 1, cz - 3, IRON_STACK)
    cv.put(cx - 4, 2, cz - 3, GOBLIN_POT)


def notice_boards(cv):
    """The boards behind the arrival, a pair either side of the south avenue, each framed like the map and lit, a bench
    before each pair."""
    z = 13
    for x0 in (m(13), 8):
        for x in (x0, x0 + 5):
            pillar(cv, x, z, 3, MARBLE_PILLAR_BASE, MARBLE_PILLAR)
        cv.fill(x0 + 1, 1, z, x0 + 4, 1, z, MARBLE_DECO)
        for x in range(x0 + 1, x0 + 5):
            cv.put(x, 2, z, NOTICE_BOARD)
        cv.fill(x0, 3, z, x0 + 5, 3, z, MARBLE_ORNATE)
        cv.put(x0 + 2, 4, z, LANTERN)
        cv.put(x0 + 3, 4, z, LANTERN)
        cv.put(x0 + 2, 1, z - 3, BENCH, hk.facing("S"))


def construction_corner(cv):
    """The Concourse's own unfinished corner, south-east: a pavilion still in scaffolding, the goblin builder's pipe,
    crates, scrap and the goblins' work order on their table under a leather awning (the shared stall piece)."""
    x0, z0 = 9, 17
    cv.fill(x0, 0, z0, x0 + 8, 0, z0 + 6, QUARTZ_SMOOTH)
    for (x, z), h in (((x0, z0), 5), ((x0 + 8, z0), 5), ((x0, z0 + 6), 2), ((x0 + 8, z0 + 6), 1)):
        pillar(cv, x, z, h, QUARTZ_PILLAR_BASE, QUARTZ_PILLAR, QUARTZ_DECO if h == 5 else None)
    for x in range(x0, x0 + 9):
        cv.put(x, 7, z0, MARBLE_BRICK)
    for x in (x0 - 1, x0 + 4, x0 + 9):
        column(cv, x, z0 + 7, 1, 6, IRON)
    for x in range(x0 - 1, x0 + 10):
        cv.put(x, 4, z0 + 7, IRON_PLATFORM, over=False)
    column(cv, x0 + 4, z0 + 7, 7, 7, IRON)
    cv.put(x0 + 4, 8, z0 + 7, GOBLIN_BRAZIER)
    column(cv, x0 + 3, z0 + 3, 1, 3, PIPE)
    cv.put(x0 + 5, 1, z0 + 2, IRON_STACK)
    cv.put(x0 + 6, 1, z0 + 2, IRON_STACK)
    cv.put(x0 + 6, 2, z0 + 2, IRON_STACK)
    for x, z in ((x0 + 10, z0 + 2), (x0 + 11, z0 + 2), (x0 + 10, z0 + 3)):
        cv.put(x, 1, z, CRATE)
    cv.put(x0 + 10, 2, z0 + 2, CRATE)
    cv.put(x0 + 11, 1, z0 + 4, SCRAP)
    cv.put(x0 - 1, 1, z0 + 1, SCRAP)
    rubble = hk.pick(RUBBLE, "concourse-site")
    for x, z in ((x0 + 2, z0 + 5), (x0 + 7, z0 + 4), (x0 - 1, z0 + 2)):
        cv.put(x, 1, z, rubble(x, 1, z))
    cv.put(x0 - 2, 1, z0 + 3, GOBLIN_TABLE)
    cv.put(x0 - 2, 2, z0 + 3, LORE_WORK_ORDER, hk.facing("W"))
    cv.put(x0 - 2, 2, z0 + 4, GOBLIN_CANDLE)
    cv.put(x0 - 3, 1, z0 + 3, GOBLIN_STOOL)
    stall(cv, "z", x0 - 3, z0 + 2, z0 + 5, "W", "Leather", depth=2)


def kweebec_corner(cv):
    """The Kweebecs' bit of the old garden, north-west: a pot, a lantern and their note on its stand."""
    x, z = m(20), m(21)
    cv.put(x, 1, z, MARBLE_DECO, over=False)
    cv.put(x, 2, z, LORE_KWEEBEC, hk.facing("E"))
    cv.put(x - 1, 1, z, TEMPLE_POT, over=False)
    cv.put(x, 1, z + 1, KWEEBEC_LANTERN, over=False)


def moss(cv):
    """Moss creeping over the paving's outer half, never on the avenues."""
    patch = hk.pick([(MOSS_RUG, 1), (None, 11)], "moss")
    for z in range(cv.lo + 1, cv.hi):
        for x in range(cv.lo + 1, cv.hi):
            r = max(abs(x + 0.5), abs(z + 0.5))
            if 14 <= r <= 28 and (x, 1, z) not in cv.cells and cv.get(x, 0, z) == MARBLE \
                    and not near_prefab(cv, x, z):
                b = patch(x, 1, z)
                if b:
                    cv.put(x, 1, z, b)


# ---------------------------------------------------------------------------------------------------------------
# The scaffolding


SITE_GROUND = [("Soil_Pathway", 6), ("Soil_Gravel", 2), ("Rock_Quartzite_Cobble", 2)]


def site(cv, salt, path_width, path_depth):
    """The building site's ground (packed earth in patches of gravel and cobble), a cobbled way in from the lot's
    front, where the street meets it, and stone underneath."""
    cv.fill(cv.lo, 0, cv.lo, cv.hi, 0, cv.hi, patches(salt, SITE_GROUND, 4))
    half = path_width // 2
    cv.fill(-half, 0, cv.lo, half - 1, 0, cv.lo + path_depth - 1, QUARTZ_COBBLE)
    foundation(cv, STONE, STONE)


def fence(cv, inset, gap):
    """A goblin iron fence round the site, `inset` from the lot's edge, open `gap` blocks wide at the front."""
    lo, hi = cv.lo + inset, cv.hi - inset
    for i in range(lo, hi + 1):
        for x, z in ((i, lo), (i, hi), (lo, i), (hi, i)):
            if z == lo and abs(x + 0.5) <= gap / 2.0:
                continue
            cv.put(x, 1, z, IRON_FENCE, over=False)


def scaffold_tower(cv, x0, z0, height, levels):
    """A goblin scaffold tower: four iron posts round a 3 by 3 footprint, a platform at each of `levels`."""
    for x, z in ((x0, z0), (x0 + 2, z0), (x0, z0 + 2), (x0 + 2, z0 + 2)):
        column(cv, x, z, 1, height, IRON)
    for y in levels:
        for x in range(x0, x0 + 3):
            for z in range(z0, z0 + 3):
                cv.put(x, y, z, IRON_PLATFORM, over=False)


def yard(cv, x0, z0, salt):
    """A pile of building stock at (x0, z0): stacked stone, iron and crates, scrap and rubble round it."""
    cv.fill(x0, 1, z0, x0 + 2, 1, z0 + 1, QUARTZ)
    cv.fill(x0, 2, z0, x0 + 1, 2, z0 + 1, QUARTZ)
    cv.put(x0 + 4, 1, z0, IRON_STACK)
    cv.put(x0 + 4, 2, z0, IRON_STACK)
    cv.put(x0 + 4, 1, z0 + 1, IRON_STACK)
    cv.put(x0 + 1, 1, z0 + 3, CRATE)
    cv.put(x0 + 2, 1, z0 + 3, BARREL)
    cv.put(x0 + 1, 2, z0 + 3, CRATE)
    cv.put(x0 + 3, 1, z0 + 3, SACK)
    scatter(cv, x0 - 2, z0 - 2, x0 + 6, z0 + 5, RUBBLE + [(SCRAP, 1)], salt, 12)


def site_office(cv, x0, z0):
    """The goblins' site office: an iron roof on four posts over their table (two blocks square), stools, a pot and a
    candle."""
    for x, z in ((x0, z0), (x0 + 4, z0), (x0, z0 + 3), (x0 + 4, z0 + 3)):
        column(cv, x, z, 1, 3, IRON)
    for x in range(x0 - 1, x0 + 6):
        for z in range(z0 - 1, z0 + 5):
            cv.put(x, 4, z, IRON_ROOF, over=False)
    cv.put(x0 + 2, 1, z0 + 1, GOBLIN_TABLE)
    cv.put(x0 + 2, 2, z0 + 1, GOBLIN_CANDLE)
    cv.put(x0 + 1, 1, z0 + 1, GOBLIN_STOOL)
    cv.put(x0 + 2, 1, z0 + 3, GOBLIN_STOOL)
    cv.put(x0 + 1, 1, z0 + 2, GOBLIN_POT)


def scaffold_large(info):
    cv = hk.Canvas(info, 64, "Scaffold_Large", below=4)
    site(cv, "large", 6, 18)
    fence(cv, 2, 12)
    lo, hi = cv.lo, cv.hi
    # The hall's footprint: a raised quartzite base and its walls, some courses up, most still to come.
    bx0, bz0, bx1, bz1 = -14, -12, 13, 17
    cv.fill(bx0, 0, bz0, bx1, 0, bz1, QUARTZ)
    cv.fill(bx0 + 1, 1, bz0 + 1, bx1 - 1, 1, bz1 - 1, QUARTZ_SMOOTH)
    rise = {}
    for x in range(bx0, bx1 + 1):
        rise[(x, bz1)] = 5 if x < 0 else 3
        rise[(x, bz0)] = 0 if abs(x + 0.5) <= 3 else (3 if x < -6 else 2)
    for z in range(bz0, bz1 + 1):
        rise[(bx0, z)] = 6 if z > 4 else 4
        rise[(bx1, z)] = 1 + (z - bz0) // 7
    for (x, z), h in sorted(rise.items()):
        if h:
            column(cv, x, z, 1, h, QUARTZ)
    for x, z in ((bx0, bz0), (bx1, bz0), (bx0, bz1), (bx1, bz1)):
        pillar(cv, x, z, 8 if (x, z) != (bx1, bz0) else 4, QUARTZ_PILLAR_BASE, QUARTZ_PILLAR,
               QUARTZ_DECO if (x, z) != (bx1, bz0) else None)
    # An iron frame for the upper floor over the back half, on posts.
    for x in (bx0 + 7, bx1 - 7):
        column(cv, x, bz1 - 6, 2, 8, IRON)
    for x in range(bx0 + 1, bx1):
        cv.put(x, 9, bz1 - 6, IRON_HALF, over=False)
    for z in range(bz1 - 6, bz1):
        cv.put(bx0 + 7, 9, z, IRON_HALF, over=False)
        cv.put(bx1 - 7, 9, z, IRON_HALF, over=False)
    # Goblin scaffold towers against the west wall and the front corner.
    scaffold_tower(cv, bx0 - 4, 2, 10, (5, 9))
    scaffold_tower(cv, bx0 - 4, 9, 7, (5,))
    scaffold_tower(cv, bx1 + 2, bz0 - 1, 9, (4, 8))
    # A crane at the back: a tall post, an arm and a crate on its chain.
    cx, cz = bx1 - 4, bz1 - 3
    column(cv, cx, cz, 2, 18, IRON)
    for x in range(cx - 11, cx + 3):
        cv.put(x, 19, cz, IRON_HALF)
    column(cv, cx - 10, cz, 13, 18, IRON_CHAINS)
    cv.put(cx - 10, 12, cz, CRATE)
    cv.put(cx + 2, 20, cz, GOBLIN_BRAZIER)
    # Stock waiting, the site office, the builder's pipe by the front of the hall, and the sign by the way in.
    yard(cv, -25, -22, "large-yard")
    yard(cv, 19, -24, "large-yard2")
    yard(cv, 18, 22, "large-yard3")
    yard(cv, -26, 20, "large-yard4")
    site_office(cv, -24, -8)
    column(cv, 4, bz0 - 3, 1, 3, PIPE)
    cv.put(6, 1, bz0 - 3, IRON_STACK)
    cv.put(5, 1, lo + 3, SIGN_BUILDING, hk.facing("N"))
    for x in (m(6), 6):
        column(cv, x, lo + 2, 1, 2, IRON)
        cv.put(x, 3, lo + 2, GOBLIN_BRAZIER)
    return cv


def scaffold_small(info):
    cv = hk.Canvas(info, 24, "Scaffold_Small", below=3)
    site(cv, "small", 4, 6)
    fence(cv, 1, 6)
    lo, hi = cv.lo, cv.hi  # -12, 11
    # A footprint with corner posts and a first platform, the frame of something to come.
    fx0, fz0, fx1, fz1 = -6, -3, 5, 7
    cv.fill(fx0, 0, fz0, fx1, 0, fz1, QUARTZ)
    for x, z in ((fx0, fz0), (fx1, fz0), (fx0, fz1), (fx1, fz1)):
        column(cv, x, z, 1, 6, IRON)
    for x in range(fx0, fx1 + 1):
        cv.put(x, 5, fz1, IRON_PLATFORM, over=False)
    for z in range(fz0 + 1, fz1):
        cv.put(fx0, 5, z, IRON_PLATFORM, over=False)
    for x in range(fx0 + 1, fx0 + 5):
        column(cv, x, fz1, 1, 3 - (x - fx0) // 2, QUARTZ)
    for z in range(fz0 + 1, fz0 + 4):
        column(cv, fx0, z, 1, 2, QUARTZ)
    cv.put(fx1 - 2, 1, fz0 + 2, CRATE)
    cv.put(fx1 - 2, 2, fz0 + 2, CRATE)
    cv.put(fx1 - 1, 1, fz0 + 2, BARREL)
    cv.put(fx1 - 3, 1, fz0 + 2, IRON_STACK)
    cv.put(fx0 + 2, 1, fz0 + 3, SCRAP)
    rubble = hk.pick(RUBBLE, "small")
    for x, z in ((fx0 + 4, fz1 - 2), (fx1 + 2, fz1 - 1), (fx0 - 2, fz0 + 1), (fx1 + 3, fz0)):
        cv.put(x, 1, z, rubble(x, 1, z))
    cv.put(4, 1, lo + 2, SIGN_BUILDING, hk.facing("N"))
    column(cv, m(3), lo + 1, 1, 1, IRON)
    cv.put(m(3), 2, lo + 1, GOBLIN_BRAZIER)
    return cv


DESIGNS = (("Concourse", concourse), ("Scaffold_Large", scaffold_large), ("Scaffold_Small", scaffold_small))


# ---------------------------------------------------------------------------------------------------------------
# The surroundings: the land the hub stands in
#
# The hub is a new wing of the Forgotten Temple's own floating island, so it stands as the temple does: in the
# temple's sky (the hub template's Environment and Tint), on a ring of meadow round its lots and streets that ends in
# a rocky rim and a cliff, with the game's hanging rock under the cliff, floating islands round it and white marble
# mesas far off. The hub paints these tiles only outside its own ground (HubPlan.openGround), so no district ever
# needs an edit for them, and a server owner's own land goes in the template's Surroundings list beside or instead of
# them. Everything below is the readable description; the functions after it draw it.

def hub_ground():
    """The hub's own ground as HubLots.java lays its lots out: (lowest, highest) for X and Z alike, then for Y against
    the floor. Read from the source, whose whole(...) and corner(...) calls each floor one PITCH-wide cell round the
    centre they name (HubLots.reach); a map this cannot read, or one that is no centred square, stops the script."""
    with open(HUB_LOTS, encoding="utf-8") as f:
        source = f.read()

    def constant(name):
        found = re.search(r"\bint %s = (\d+);" % name, source)
        if not found:
            raise hk.DrawError("HubLots.java names no whole number %s" % name)
        return int(found.group(1))

    def centre(text):
        found = re.fullmatch(r"(-?)(?:(\d+) \* )?PITCH|0", text.strip())
        if not found:
            raise hk.DrawError("HubLots.java centres a cell on %s, which hub_ground cannot read" % text.strip())
        return 0 if text.strip() == "0" else (-1 if found.group(1) else 1) * int(found.group(2) or 1) * pitch

    pitch = constant("PITCH")
    build = re.search(r"List<Lot> build\(\) \{(.*?)return ", source, re.S)
    calls = re.findall(r"\b(?:whole\(|corner\(lots,)([^()]*)\)", build.group(1)) if build else []
    if not calls or len(calls) != build.group(1).count(";") - 1:
        raise hk.DrawError("HubLots.build() adds lots in a way hub_ground cannot read")
    centres = [[centre(part) for part in call.split(",")[1:3]] for call in calls]
    spans = {(min(axis) - pitch // 2, max(axis) + pitch // 2 - 1) for axis in zip(*centres)}
    if len(spans) != 1:
        raise hk.DrawError("the hub's ground is no longer the same in X and Z (%s): TILES needs both" % sorted(spans))
    return spans.pop(), (-constant("DEPTH"), constant("HEIGHT") - 1)


(HUB_LO, HUB_HI), HUB_Y = hub_ground()
REACH = 400                     # the tiles run this far out from the hub's centre each way
RING_WIDTH = (13, 27)           # the meadow and rim together, narrowest and widest, varying round the hub
RIM = 4                         # the rim's width (one more along some stretches)
RIM_TOP = (3, 6)                # how high the rim stands over the meadow: never less than 3, so nobody steps out
CLIFF = (9, 14)                 # how far its outer face drops below the meadow
HANGING_EVERY = 22              # blocks of rim between two of the game's hanging rocks under the cliff
OVERLOOK = {"half": 6, "out": 3}    # each side's overlook: half its width, and how far it juts past the rim
TREES_EVERY = 15                # the spacing the meadow's trees, ruins and boulders are tried on
# Islands in the sky round the hub: (x, z, the y of its top over the hub's floor, what it is). An "islet" is a grassy
# island drawn here with one of the game's beeches on it; the rest name a table of the game's floating rocks.
ISLANDS = (
    (-178, -44, 14, "islet"), (170, -152, 22, "islet"), (44, 186, 9, "islet"), (-156, 172, 26, "islet"),
    (208, 64, 7, "floating"), (-62, -208, 18, "floating"), (124, 204, 30, "floating"), (-226, 20, 34, "floating"),
    (-218, -154, 10, "giant"), (234, -24, 16, "giant"), (-34, 238, 21, "giant"), (150, -230, 40, "giant"),
    (92, -222, 5, "calcite"), (-204, 86, 12, "calcite"), (194, 152, 3, "calcite"), (-110, -190, 28, "calcite"),
)
ISLAND_KINDS = {"floating": FLOATING_ROCKS, "giant": CALCITE_GIANTS, "calcite": CALCITE_ROCKS}
# White marble mesas on the skyline: (x, z, the y of the anchor under the hub's floor). The game's own Pillars.
FAR_MESAS = ((-292, -232, -26), (302, -172, -30), (-322, 118, -22), (262, 282, -28), (18, -334, -24),
             (-124, 332, -20))
TILES = (("North", (HUB_LO, -REACH, HUB_HI, HUB_LO - 1)), ("South", (HUB_LO, HUB_HI + 1, HUB_HI, REACH - 1)),
         ("West", (-REACH, HUB_LO, HUB_LO - 1, HUB_HI)), ("East", (HUB_HI + 1, HUB_LO, REACH - 1, HUB_HI)),
         ("North_West", (-REACH, -REACH, HUB_LO - 1, HUB_LO - 1)),
         ("North_East", (HUB_HI + 1, -REACH, REACH - 1, HUB_LO - 1)),
         ("South_West", (-REACH, HUB_HI + 1, HUB_LO - 1, REACH - 1)),
         ("South_East", (HUB_HI + 1, HUB_HI + 1, REACH - 1, REACH - 1)))
MEADOW_PLANTS = [("Plant_Grass_Sharp_Short", 8), ("Plant_Grass_Lush_Short", 6), ("Plant_Flower_Common_Red2", 1),
                 ("Plant_Flower_Common_Yellow2", 2), ("Plant_Flower_Common_Cyan2", 1), ("Plant_Fern", 2),
                 ("Plant_Bush", 1), ("Plant_Flower_Tall_Blue", 1)]
RIM_ROCK = [("Rock_Quartzite", 6), ("Rock_Stone", 3), ("Rock_Calcite", 2)]
RIM_CAP = [(GRASS, 5), (MOSS, 3), ("Rock_Quartzite", 2)]
RIM_PLANTS = [("Plant_Bush", 2), ("Plant_Fern", 2), ("Plant_Grass_Sharp_Short", 3), (None, 9)]
DIRT = "Soil_Dirt"
PATH = [("Soil_Pathway", 5), (QUARTZ_COBBLE, 3), ("Soil_Gravel", 1)]
SIDES = {"N": ((1, 0), (0, -1)), "S": ((1, 0), (0, 1)), "E": ((0, 1), (1, 0)), "W": ((0, 1), (-1, 0))}
OPPOSITE = {"N": "S", "S": "N", "E": "W", "W": "E"}


class Tiles:
    """The surroundings drawn as one canvas and written as one compact prefab per tile (TILES), so the hub paints only
    the tiles a chunk reaches; `put`, `spawn` and `get` take world cells round the hub's centre."""

    def __init__(self, info):
        self.canvases = [hk.Canvas(info, 0, "Surroundings_" + name, below=64, above=120, bounds=rect, compact=True)
                         for name, rect in TILES]
        self.names = [name for name, _ in TILES]

    def of(self, x, z):
        for cv in self.canvases:
            if cv.x0 <= x <= cv.x1 and cv.z0 <= z <= cv.z1:
                return cv
        raise hk.DrawError("the surroundings hold no cell at %s (the hub's own ground, or past the reach)" % ((x, z),))

    def put(self, x, y, z, block, rotation=0, over=True):
        return self.of(x, z).put(x, y, z, block, rotation, over)

    def spawn(self, x, y, z, key, turns=0, over=True):
        return self.of(x, z).spawn(x, y, z, key, turns, over)

    def get(self, x, y, z):
        return self.of(x, z).get(x, y, z)

    def fill(self, x0, y0, z0, x1, y1, z1, block, rotation=0, over=True):
        for y in range(min(y0, y1), max(y0, y1) + 1):
            for z in range(min(z0, z1), max(z0, z1) + 1):
                for x in range(min(x0, x1), max(x0, x1) + 1):
                    b = block(x, y, z) if callable(block) else block
                    if b:
                        self.put(x, y, z, b, rotation, over)

    @property
    def children(self):
        out = {}
        for cv in self.canvases:
            out.update(cv.children)
        return out


def noise(x, z, scale, salt):
    """Smooth value noise in 0..1 over the ground, about `scale` blocks between its hills."""
    gx, gz = x / float(scale), z / float(scale)
    ix, iz = int(math.floor(gx)), int(math.floor(gz))
    fx, fz = gx - ix, gz - iz

    def h(a, b):
        return (zlib.crc32(("%s|%d,%d" % (salt, a, b)).encode("utf-8")) & 0xFFFF) / 65535.0
    sx, sz = fx * fx * (3 - 2 * fx), fz * fz * (3 - 2 * fz)
    north = h(ix, iz) + (h(ix + 1, iz) - h(ix, iz)) * sx
    south = h(ix, iz + 1) + (h(ix + 1, iz + 1) - h(ix, iz + 1)) * sx
    return north + (south - north) * sz


def ring_at(x, z):
    """(d, width, rim) for the column (x, z): how far outside the hub's ground its middle stands (0 on it), how wide
    the meadow and rim run there, and the rim's own width."""
    u, v = x + 0.5, z + 0.5
    dx = max(HUB_LO - u, 0.0, u - (HUB_HI + 1))
    dz = max(HUB_LO - v, 0.0, v - (HUB_HI + 1))
    t = math.atan2(v, u)
    s = 0.5 + 0.25 * math.sin(3 * t + 0.7) + 0.15 * math.sin(7 * t + 2.1) + 0.1 * math.sin(13 * t + 0.4)
    width = RING_WIDTH[0] + (RING_WIDTH[1] - RING_WIDTH[0]) * s
    return math.hypot(dx, dz), width, RIM + (1 if math.sin(5 * t + 1.3) > 0.2 else 0)


def side_cell(side, a, o):
    """The world column `a` along side `side` (N, S, E or W) and `o` out from the hub's edge (1 the first outside)."""
    if side in ("N", "S"):
        return a, (HUB_LO - o if side == "N" else HUB_HI + o)
    return (HUB_LO - o if side == "W" else HUB_HI + o), a


def side_coords(side, x, z):
    """(a, o) of the world column (x, z) for `side`: side_cell turned round."""
    if side in ("N", "S"):
        return x, (HUB_LO - z if side == "N" else z - HUB_HI)
    return z, (HUB_LO - x if side == "W" else x - HUB_HI)


_SPANS = {}


def overlook_span(side):
    """(the first and the last row out from the hub's edge) of the overlook on `side`: from inside the meadow's edge
    to OVERLOOK["out"] past the rim."""
    if side not in _SPANS:
        x, z = side_cell(side, 0, 1)
        _, width, rim = ring_at(x, z)
        _SPANS[side] = (int(width) - rim - 1, int(width) + OVERLOOK["out"])
    return _SPANS[side]


def in_overlook(x, z):
    """The side whose overlook holds the column (x, z), or None."""
    for side in SIDES:
        o0, o1 = overlook_span(side)
        a, o = side_coords(side, x, z)
        if -OVERLOOK["half"] <= a < OVERLOOK["half"] and o0 <= o <= o1:
            return side
    return None


def on_path(x, z):
    """Is (x, z) on the path from the hub's edge out to an overlook (four wide, down each side's middle)?"""
    for side in SIDES:
        a, o = side_coords(side, x, z)
        if -2 <= a <= 1 and 1 <= o < overlook_span(side)[0]:
            return True
    return False


def meadow_y(x, z):
    """The meadow's turf row at (x, z): 0 by the hub's edge, the paths and the rim, low hills between."""
    d, width, rim = ring_at(x, z)
    e = d - (width - rim)
    if d < 3 or e > -3 or on_path(x, z):
        return 0
    return int(min(2.0, max(0.0, (noise(x, z, 11, "hills") - 0.45) * 6)))


def cliff_bottom(x, z):
    """How far below the meadow the rim's outer face drops at (x, z)."""
    return -(CLIFF[0] + int(round((CLIFF[1] - CLIFF[0]) * noise(x, z, 9, "cliff"))))


def ring(tiles):
    """The meadow's ground (turf on low hills, the paths to the overlooks) and the rocky rim round it, its outer face
    dropping to a cliff, the rim closed off whole where it meets an overlook."""
    rock = hk.pick(RIM_ROCK, "rim-rock")
    cap = hk.pick(RIM_CAP, "rim-cap")
    rim_plants = hk.pick(RIM_PLANTS, "rim-plants")
    path = hk.pick(PATH, "meadow-path")
    band = RING_WIDTH[1] + RIM + 2
    for z in range(HUB_LO - band, HUB_HI + band + 1):
        for x in range(HUB_LO - band, HUB_HI + band + 1):
            d, width, rim = ring_at(x, z)
            if d <= 0 or d > width or in_overlook(x, z):
                continue
            e = d - (width - rim)
            if e <= 0:
                h = meadow_y(x, z)
                for y in range(0, h):
                    tiles.put(x, y, z, DIRT)
                tiles.put(x, h, z, path(x, 0, z) if on_path(x, z) else GRASS)
                continue
            top = RIM_TOP[0] + int(round((RIM_TOP[1] - RIM_TOP[0]) * noise(x, z, 7, "rim-top")))
            by_overlook = any(in_overlook(x + dx, z + dz) for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
            if e > rim - 1.2 or by_overlook:
                bottom = cliff_bottom(x, z)
            elif e <= 1.0:
                bottom = 0
            else:
                bottom = top - 1
            for y in range(bottom, top):
                tiles.put(x, y, z, rock(x, y, z))
            tiles.put(x, top, z, cap(x, top, z))
            b = rim_plants(x, top + 1, z)
            if b:
                tiles.put(x, top + 1, z, b)


def meadow_plants(tiles, taken):
    """Grass and flowers over the meadow's turf, off the paths and clear of every prefab footprint in `taken`."""
    plants = hk.pick(MEADOW_PLANTS, "meadow-plants")
    roll = hk.pick([(True, 22), (False, 78)], "meadow-roll")
    band = RING_WIDTH[1]
    for z in range(HUB_LO - band, HUB_HI + band + 1):
        for x in range(HUB_LO - band, HUB_HI + band + 1):
            d, width, rim = ring_at(x, z)
            if d <= 0 or d > width - rim or on_path(x, z) or in_overlook(x, z):
                continue
            if any(tx0 - 1 <= x <= tx1 + 1 and tz0 - 1 <= z <= tz1 + 1 for tx0, tz0, tx1, tz1 in taken):
                continue
            h = meadow_y(x, z)
            if roll(x, h + 1, z):
                tiles.put(x, h + 1, z, plants(x, h + 1, z))


def overlooks(tiles):
    """At each side's middle the rim opens onto a paved overlook jutting past the cliff, a bench facing the view and
    quartzite corbelling stepping in under it. Its barrier stands two high, since a player jumps one block: a marble
    wall with a bronze rail on it, which the view carries through, and lantern pillars at its corners. A wall or a
    rail runs along X unturned and keeps the turn it is drawn with (the game joins such pieces only when a player
    places one), so each piece is turned along its own edge."""
    half = OVERLOOK["half"]
    for side in SIDES:
        o0, o1 = overlook_span(side)
        rim_from = o1 - OVERLOOK["out"] - RIM
        for a in range(-half, half):
            for o in range(o0, o1 + 1):
                x, z = side_cell(side, a, o)
                edge = a in (-half, half - 1) or o == o1
                tiles.put(x, 0, z, MARBLE_ORNATE if edge else (QUARTZ_SMOOTH if (a + o) % 2 else QUARTZ_DECO))
                if o > rim_from:
                    depth = cliff_bottom(x, z) if o <= o1 - OVERLOOK["out"] else -(2 * (o1 - o) + 2)
                    for y in range(depth, 0):
                        tiles.put(x, y, z, QUARTZ if y > depth else QUARTZ_DECO)
                if edge and o > rim_from:
                    if a in (-half, half - 1) and (o1 - o) % 4 == 0:
                        pillar(tiles, x, z, 3, MARBLE_PILLAR_BASE, MARBLE_PILLAR, MARBLE_ORNATE, LANTERN)
                    else:
                        turn = 1 if (side in ("N", "S")) == (o != o1) else 0
                        tiles.put(x, 1, z, MARBLE_WALL, turn)
                        tiles.put(x, 2, z, BRONZE_FENCE, turn)
        bx, bz = side_cell(side, 0, o1 - 2)
        tiles.put(bx, 1, bz, BENCH, hk.facing(side))


def hanging_rocks(tiles):
    """The game's hanging rock under the cliff's foot every HANGING_EVERY blocks round the rim, its top grown into the
    cliff."""
    steps = int(2 * math.pi * (HUB_HI + 20) / HANGING_EVERY)
    for i in range(steps):
        t = 2 * math.pi * i / steps
        best = None
        r = 100.0
        while r < HUB_HI * 1.6 + RING_WIDTH[1]:
            x, z = int(math.floor(r * math.cos(t))), int(math.floor(r * math.sin(t)))
            d, width, _ = ring_at(x, z)
            if d > 0 and d <= width and not in_overlook(x, z):
                best = (x, z)
            elif best:
                break
            r += 0.5
        if best:
            x, z = best
            vanilla(tiles, x, cliff_bottom(x, z) - 3, z, HANGING_ROCKS, "hanging")


def meadow_props(tiles, roots):
    """The game's trees, quartzite ruins and mossy boulders on the meadow, each tried on a jittered lattice and kept
    where its whole footprint stands on the meadow, clear of the hub's ground, the rim, the paths and each other."""
    taken = []
    band = RING_WIDTH[1]
    for z in range(HUB_LO - band, HUB_HI + band + 1, TREES_EVERY):
        for x in range(HUB_LO - band, HUB_HI + band + 1, TREES_EVERY):
            jx = x + int(noise(x, z, 3, "prop-jx") * 9) - 4
            jz = z + int(noise(x, z, 3, "prop-jz") * 9) - 4
            d, width, rim = ring_at(jx, jz)
            room = (width - rim) - d
            if d <= 0 or room < 2 or on_path(jx, jz) or in_overlook(jx, jz):
                continue
            roll = noise(jx, jz, 2, "prop-kind")
            if d >= 15 and room >= 13 and roll < 0.35:
                options, salt = GREAT_OAKS, "great-oak"
            elif d >= 12 and room >= 11 and roll < 0.55:
                options, salt = OAKS, "oak"
            elif d >= 9 and room >= 8 and roll < 0.62:
                options, salt = RUINS, "ruin"
            elif d >= 8 and room >= 7 and roll < 0.85:
                options, salt = BEECHES, "beech"
            elif d >= 4 and room >= 4:
                options, salt = MOSSY_ROCKS + MOSSY_STONES, "boulder"
            else:
                continue
            key = one_of(options, salt, jx, 0, jz)
            turns = one_of((0, 1, 2, 3), salt + "/turn", jx, 0, jz)
            b = hk.child_bounds(roots, key, turns)
            if not b or not footprint_ok(jx, jz, b, taken):
                continue
            tiles.spawn(jx, meadow_y(jx, jz), jz, key, turns)
            taken.append((jx + b[0][0], jz + b[0][2], jx + b[1][0], jz + b[1][2]))
    return taken


def footprint_ok(x, z, bounds, taken):
    """Does a prefab at (x, z) with `bounds` stand wholly on meadow (no hub ground, rim, path or overlook under it) and
    clear of every footprint in `taken`?"""
    x0, z0, x1, z1 = x + bounds[0][0], z + bounds[0][2], x + bounds[1][0], z + bounds[1][2]
    for tx0, tz0, tx1, tz1 in taken:
        if x0 <= tx1 + 2 and x1 >= tx0 - 2 and z0 <= tz1 + 2 and z1 >= tz0 - 2:
            return False
    for cx in range(x0, x1 + 1):
        for cz in range(z0, z1 + 1):
            d, width, rim = ring_at(cx, cz)
            if d <= 0.5 or d > width - rim - 1 or on_path(cx, cz) or in_overlook(cx, cz):
                return False
    return True


def islet(tiles, x, z, top, salt):
    """A grassy island floating at (x, z) with its turf at `top`: rock tapering away below, one of the game's beeches
    on it, flowers."""
    r = 5 + int(noise(x, z, 1, salt + "r") * 4)
    rock = hk.pick(RIM_ROCK, salt + "rock")
    plants = hk.pick(MEADOW_PLANTS, salt + "plants")
    for dz in range(-r, r + 1):
        for dx in range(-r, r + 1):
            k = math.hypot(dx, dz) / (r + 0.3)
            k += (noise(x + dx, z + dz, 3, salt + "edge") - 0.5) * 0.25
            if k > 1:
                continue
            depth = 1 + int((1 - k) ** 0.8 * r * 1.5)
            for y in range(top - depth, top):
                tiles.put(x + dx, y, z + dz, DIRT if y >= top - 2 else rock(x + dx, y, z + dz))
            tiles.put(x + dx, top, z + dz, GRASS)
            if abs(dx) + abs(dz) > 4 and hk.pick([(True, 30), (False, 70)], salt)(dx, 0, dz):
                tiles.put(x + dx, top + 1, z + dz, plants(dx, top + 1, dz))
    vanilla(tiles, x, top, z, BEECHES, salt + "tree")


def islands(tiles, roots):
    """ISLANDS: the drawn islets, and the game's floating rocks hung with their tops at the height the table names."""
    for x, z, top, kind in ISLANDS:
        salt = "island%d,%d" % (x, z)
        if kind == "islet":
            islet(tiles, x, z, top, salt)
            continue
        options = ISLAND_KINDS[kind]
        key = one_of(options, salt, x, 0, z)
        turns = one_of((0, 1, 2, 3), salt + "/turn", x, 0, z)
        b = hk.child_bounds(roots, key, turns)
        tiles.spawn(x, top - b[1][1], z, key, turns)


def far_mesas(tiles):
    """FAR_MESAS: the game's marble pillars, standing on the skyline far off with grass on their tops."""
    for x, z, y in FAR_MESAS:
        vanilla(tiles, x, y, z, MESAS, "mesa")


def surroundings(info):
    """The whole surroundings, as Tiles."""
    roots = prefab_roots()
    tiles = Tiles(info)
    overlooks(tiles)
    ring(tiles)
    hanging_rocks(tiles)
    meadow_plants(tiles, meadow_props(tiles, roots))
    islands(tiles, roots)
    far_mesas(tiles)
    return tiles


def surroundings_cells(tiles, roots=None):
    """The surroundings as the hub paints them, {(x, y, z): (name, rotation)} for the pictures: every tile with the
    game's prefabs drawn in, and nothing on the hub's own ground, which the painter leaves to the lots
    (HubPlan.openGround)."""
    roots = roots or prefab_roots()
    out = {}
    for cv in tiles.canvases:
        for c, b in cv.expanded(roots, clip=False).items():
            if HUB_LO <= c[0] <= HUB_HI and HUB_LO <= c[2] <= HUB_HI and HUB_Y[0] <= c[1] <= HUB_Y[1]:
                continue
            out[c] = b
    return out


# ---------------------------------------------------------------------------------------------------------------
# The spot check


def check_spots(canvases):
    """Problems with each district's Anchors over the canvas its Prefab names, and a Floor other than STREET
    (hubkit.spot_problems over CommonLib's own district files)."""
    keyed = {"ZiggfreedCommon.Hub." + name: cv for name, cv in canvases.items()}
    return hk.spot_problems(hk.district_files(DISTRICTS), keyed, STREET)


def build(write=True):
    """Draw every district and the surroundings, check them, and write each prefab whose cells changed. Returns
    ({district name: canvas}, Tiles)."""
    info = bi.BlockInfo([bi.vanilla_server(HERE), RESOURCES])
    roots = prefab_roots()
    index = hk.installed_prefabs(HERE)
    canvases = {}
    problems = []
    for name, design in DESIGNS:
        cv = design(info)
        canvases[name] = cv
        problems.extend(cv.problems)
        problems.extend(hk.child_problems(cv, roots, index))
    problems.extend(check_spots(canvases))
    tiles = surroundings(info)
    for cv in tiles.canvases:
        problems.extend(cv.problems)
        problems.extend(hk.child_problems(cv, roots, index))
    if problems:
        raise hk.DrawError("\n".join(problems))
    if write:
        out = [(os.path.join(PREFABS, name + ".prefab.json"), cv) for name, cv in canvases.items()]
        out += [(os.path.join(PREFABS, "Surroundings", name + ".prefab.json"), cv)
                for name, cv in zip(tiles.names, tiles.canvases)]
        for path, cv in out:
            changed = hk.write(cv, path)
            print("%s %s (%d cells, %d of the game's prefabs)" % (
                "wrote" if changed else "unchanged", os.path.relpath(path, REPO), len(cv.cells), len(cv.children)))
    return canvases, tiles


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--check", action="store_true", help="build in memory and write nothing")
    args = ap.parse_args(argv)
    try:
        build(write=not args.check)
    except hk.DrawError as e:
        print(str(e), file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
