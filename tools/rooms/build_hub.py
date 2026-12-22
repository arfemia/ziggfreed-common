"""Build CommonLib's own temple hub: the Concourse, what stands on unbuilt lots, the streets and the land around,
as prefabs the hub's generator paints, plus a check that every district's named spots stand on open ground.

    python -I tools/rooms/build_hub.py [--check]        (from the ziggfreed-common repository root)

The prefabs go to zc-instance's Server/Prefabs/ZiggfreedCommon/Hub/ (Concourse, the pools Scaffold_Large and
Scaffold_Small, the tiles of Streets and Surroundings), each drawn on a hubkit.Canvas: anchor-relative, front facing
North (-Z), the lot's centre on the floor's own layer at Y 0, a player walking Y 1. `--check` writes nothing and also
fails when a prefab on disk is not what this script draws. Pictures: `preview.py hub --out <folder> --png`.

The look follows the Forgotten Temple as Update 7's goblins extended it: the temple's tan quartzite and white marble
brick, its ledge-brick paths, pale lanterns and braziers, moss and old trees growing through it; goblin iron, pipes,
crates and scrap where the goblin builders are still at work; Kweebec lanterns in the gardens; void crystal at the
arrival. Every block id is the game's own or one of CommonLib's hub blocks (Server/Item/Items/Hub), and gameids fails
the build on one the installed game or the next version lacks.

The ground is the hub template's: its Floor block under everything (STREET reads it), then the Streets this script draws
over the ground between the lots, from the lots themselves. A district paves only its own lot.

What a season may dress (a planter, a gate, a lamp) is named where it is drawn, with a mark, and written to spots/ beside
this script; dress_hub.py draws a season's dressing on those names. A new thing worth dressing is one more `mark` line.

The spot check: each district file's Anchors (Server/ZiggfreedCommon/HubDistricts/) must stand on a cell with ground
under it and two cells of headroom, inside the lot, or the build fails naming the spot (hubkit.spot_problems).

A consumer's district script imports hubkit, the shapes here (column, pillar, tree, balustrade, scatter, patches,
foundation, planter, niche, drape, stall) and the palette names, draws its own Canvas with its own stamp, and checks its
own district files with district_problems; mmo-skills' tools/hub/build_hall.py is one.
"""
import argparse
import functools
import math
import os
import sys
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)

import blockinfo as bi  # noqa: E402
import gameids  # noqa: E402
import hubkit as hk  # noqa: E402
import hublots  # noqa: E402

REPO = os.path.normpath(os.path.join(HERE, "..", ".."))
RESOURCES = os.path.join(REPO, "zc-instance", "src", "main", "resources", "Server")
PREFABS = os.path.join(RESOURCES, "Prefabs", "ZiggfreedCommon", "Hub")
DISTRICTS = os.path.join(RESOURCES, "ZiggfreedCommon", "HubDistricts")
SPOTS = os.path.join(HERE, "spots")     # the marks a dressing finds what this script drew by

# ---------------------------------------------------------------------------------------------------------------
# The palette

STREET = hublots.street_block()   # the block the hub's template lays the ground in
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
GREEN_LIGHT = "Rock_Crystal_Green_Block"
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
SKYLIGHT_GLASS = "Zc_Hub_Skylight_Glass"    # glass that keeps rain and snow out; the game's own glass lets them through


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


def outline(x0, z0, x1, z1):
    """[(x, z, turn)] round a rectangle, each cell once: `turn` the rotation a wall, fence or rail there needs. Such a
    piece runs along X unturned and keeps the turn it is drawn with (the game joins them only when a player places
    one), so the west and east sides' are turned a quarter to run along theirs."""
    rows = [(x, z, 0) for z in sorted({z0, z1}) for x in range(x0, x1 + 1)]
    return rows + [(x, z, 1) for x in sorted({x0, x1}) for z in range(z0 + 1, z1)]


def balustrade(cv, is_open, posts=()):
    """A low marble balustrade round the lot's edge, a lantern pillar every eight, at the corners and at each (x, z) of
    `posts`, nothing where `is_open(x, z)` or where something stands already."""
    lo, hi = cv.lo, cv.hi
    for x, z, turn in outline(lo, lo, hi, hi):
        if is_open(x, z) or (x, 1, z) in cv.cells:
            continue
        along = z if turn else x
        if along % 8 == 0 or along in (lo, hi) or (x, z) in posts:
            pillar(cv, x, z, 3, MARBLE_PILLAR_BASE, MARBLE_PILLAR, MARBLE_ORNATE, LANTERN)
        else:
            cv.put(x, 1, z, MARBLE_WALL, turn)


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


def near_prefab(cv, x, z, margin=1):
    """Does a prefab `cv` spawns stand over the column (x, z) (its footprint, `margin` wider)? Moss and flowers
    leave its footing alone, so a spawned prefab never lands on them."""
    for (cx, _, cz), (key, turns) in cv.children.items():
        b = hk.child_bounds(prefab_roots(), key, turns)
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
FLOWERBED = ("Orbis.NPC.Enkindled.Deco_Flowerbeds.Deco_Flowerbed_001",)
STALLS = keys("Orbis.NPC.Enkindled.Deco_Stalls.Deco_Stalls_%03d", (1, 2))
CART = ("Orbis.NPC.Enkindled.Deco_Carts.Deco_Carts_001",)
HOUSES_SMALL = keys("Orbis.NPC.Enkindled.Houses_Small.Houses_Small_%03d", (1, 2, 3))
HOUSES_LARGE = keys("Orbis.NPC.Enkindled.Houses_Large.Houses_Large_%03d", (1, 2))
GRANARY = ("Orbis.NPC.Enkindled.Granaries.Granaries_001",)
YOUNG_BEECHES = keys("Orbis.Trees.Beech.Stage_3.Beech_Stage3_%03d", range(1, 11))
KWEEBEC_SEATS = keys("Npc.Kweebec.Oak.Seats.Small.Kweebec_Oak_Seats_Small_%03d", (1, 2, 3))
HANGING_ROCKS = keys("Rock_Formations.Stalactites.Stone.Ceiling.Stalactites_Stone_Ceiling_%03d", (2, 2, 1))
FLOATING_ROCKS = keys("Rock_Formations.Rocks.Floating.Rocks_Floating_%03d", (1, 2))
CALCITE_GIANTS = keys("Rock_Formations.Rocks.Calcite.Floating.Giant.50.Rocks_Calcite_Floating_Giant_50_%03d",
                      range(1, 6))
CALCITE_ROCKS = keys("Rock_Formations.Rocks.Calcite.Floating.Large.20.Rocks_Calcite_Large_20_%03d", range(1, 11))
MESAS = keys("Rock_Formations.Pillars.Marble.Large.Pillars_Marble_Large_Pillar_%03d", (1, 2, 3, 4, 5, 6, 7, 9, 10))


@functools.lru_cache(maxsize=None)
def prefab_roots():
    """The Server/Prefabs folders a marker's key resolves in: the game's own (its shared source) first, as hubkit's
    checks read them, then CommonLib's."""
    return [os.path.join(bi.vanilla_server(HERE), "Prefabs"), os.path.join(RESOURCES, "Prefabs")]


def one_of(options, salt, x, y, z):
    """One of `options`, the same on every run for the same salt and place."""
    return hk.pick([(o, 1) for o in options], salt)(x, y, z)


LOOSE_PATH = ("Soil_Pathway", "Soil_Gravel")     # the path a piece brings to drape over a slope
CLEARINGS = "Clearings"                          # the folder of the prefabs `stand` clears it with


def loose_path(key):
    """The cells of the game's prefab `key`, from its anchor, that hold loose path above its own ground row. The game's
    world generator lays such path only where there is soil already (the Mask round Houses_Small and Houses_Large), but
    a marker paints every row, which would leave it standing as a bank before the door."""
    roots = prefab_roots()
    ground = hk.ground_row(roots, key)
    return sorted(c for c, b in hk.child_cells(roots, key, (0, 0, 0), 0).items()
                  if b and b[0] in LOOSE_PATH and c[1] > ground)


def clearing(info, key):
    """The prefab of air that clears the loose path of the game's prefab `key`, drawn from the game's own file: one cell
    of air for each cell of `loose_path`, seen from the marker `stand` puts over the piece's own."""
    over = hk.free_row_over(prefab_roots(), key)
    cells = [(x, y - over, z) for x, y, z in loose_path(key)]
    reach = max(max(abs(v) for v in c) for c in cells)
    cv = hk.Canvas(info, 0, key.split(".")[-1], below=reach, above=reach, bounds=(-reach, -reach, reach, reach),
                   compact=True)
    for c in cells:
        cv.clear(*c)
    return cv


def clearing_key(key):
    return "ZiggfreedCommon.Hub.%s.%s" % (CLEARINGS, key.split(".")[-1])


def stand(cv, x, z, key, turns=0, y=0):
    """The game's prefab `key` standing on the floor whose blocks are in row `y`, its anchor's column on (x, z): its
    own ground row (hubkit.ground_row) lies in that row whatever row its anchor is in, so no caller types a height.

    A piece with loose path above its ground takes a second marker, for the prefab of air that clears it (`clearing`,
    which `build` writes for every such piece a canvas of this script spawns). It must be painted after the piece. The
    painter expands markers in the order the engine's buffer lists them, which within one column is bottom to top
    (PrefabBuffer.buildColumn; between columns it is a hash order, no order at all), so it stands in the piece's own
    column, in the first row over its marker the piece leaves empty."""
    roots = prefab_roots()
    at = y - hk.ground_row(roots, key)
    done = cv.spawn(x, at, z, key, turns)
    if done and loose_path(key):
        cv.spawn(x, at + hk.free_row_over(roots, key), z, clearing_key(key), turns)
    return done


def vanilla(cv, x, y, z, options, salt, turns=None):
    """One of the game's prefabs from `options`, standing (`stand`) on the floor in row `y` at (x, z), picked and
    turned the same way on every run."""
    t = one_of((0, 1, 2, 3), salt + "/turn", x, y, z) if turns is None else turns
    return stand(cv, x, z, one_of(options, salt, x, y, z), t, y)


def corner(x, z):
    """The corner of the hub or of a lot that (x, z) lies in, as a mark names it: North_West."""
    return "%s_%s" % ("North" if z < 0 else "South", "West" if x < 0 else "East")


def spawned_box(cv, x, z):
    """The box, for a mark, of what the prefabs standing in the column (x, z) paint."""
    boxes = [tuple(tuple(p + o for p, o in zip(at, end)) for end in hk.child_bounds(prefab_roots(), key, turns))
             for at, (key, turns) in cv.children.items()
             if (at[0], at[2]) == (x, z) and hk.child_bounds(prefab_roots(), key, turns)]
    return hk.pio.union_bounds(boxes)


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


def drape(cv, axis, line, a0, a1, y0, y1, cloth, trim="Yellow"):
    """A great cloth hung flat on a wall: wool in the colour `cloth` over the cells a0 to a1 along `axis` ('x' or 'z')
    on the row `line`, from y1 down to y0, a band of `trim` at its head and hem, its foot cut in at the corners when it
    is three wide or more. It reads from far off, where the game's own banner is a sliver."""
    wide = a1 - a0 >= 2
    for y in range(y0, y1 + 1):
        inset = 1 if wide and y == y0 else 0
        colour = trim if y == y1 or y == y0 + wide or inset else cloth
        for a in range(a0 + inset, a1 + 1 - inset):
            x, z = (a, line) if axis == "x" else (line, a)
            cv.put(x, y, z, "Cloth_Block_Wool_" + colour)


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
        if au < 1 and v < 0:
            return main_line(z)
        if min(au, av) <= 2.5:
            return QUARTZ
        if min(au, av) <= 3.5:
            return QUARTZ_DECO
        if au >= 21 and av >= 21:
            return GRASS
        if max(au, av) >= 29.5:
            return MARBLE_BRICK
        if abs(r - 12.5) <= 0.5 or abs(r - 25.5) <= 0.5:
            return CHALK
        if 19 <= r <= 21:
            return QUARTZ_DECO if 19.5 <= r <= 20.5 else QUARTZ_SMOOTH
        return MARBLE
    cv.fill(lo, 0, lo, hi, 0, hi, ground)
    foundation(cv)

    landing(cv)
    perimeter(cv)
    main_gateway(cv)
    for x, z in ((0, hi), (lo, 0), (hi, 0)):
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
    for name, x0, z0, x1, z1 in (("North", -4, lo, 3, 0), ("South", -4, 0, 3, hi), ("West", lo, -4, 0, 3),
                                 ("East", 0, -4, hi, 3)):
        cv.mark(hk.WAY + "Avenue_" + name, ((x0 + x1) // 2, 1, (z0 + z1) // 2), name[0], ((x0, 1, z0), (x1, 3, z1)))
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
    side = {(0, cv.lo): "North", (0, cv.hi): "South", (cv.lo, 0): "West", (cv.hi, 0): "East"}[(x, z)]
    (ax, az), (bx, bz) = at(m(4)), at(4)
    cv.mark("Gate_" + side, (x, 1, z), OPPOSITE[side[0]], ((ax, 1, az), (bx, 6, bz)))


def main_gateway(cv):
    """The north gate, the way arrivals face: no lintel to hide what stands across the street, but two tall pylons, a
    green cloth down each, green crystal and a brazier on top, the line of light running out between them."""
    for x0 in (6, m(8)):
        for x in range(x0, x0 + 3):
            for z in range(cv.lo, cv.lo + 3):
                cv.put(x, 1, z, MARBLE_BRICK)
                column(cv, x, z, 2, 10, QUARTZ)
                cv.put(x, 11, z, MARBLE_ORNATE)
        for z in (cv.lo, cv.lo + 1, cv.lo + 2):
            cv.put(x0 + 1, 12, z, BRAZIER if z == cv.lo + 1 else GREEN_LIGHT)
        cv.put(x0, 12, cv.lo + 1, GREEN_LIGHT)
        cv.put(x0 + 2, 12, cv.lo + 1, GREEN_LIGHT)
        drape(cv, "x", cv.lo + 3, x0, x0 + 2, 4, 10, "Green")
        cv.mark("Main_Gate_Cloth_" + ("West" if x0 < 0 else "East"), (x0 + 1, 1, cv.lo + 3), "S",
                ((x0, 4, cv.lo + 3), (x0 + 2, 10, cv.lo + 3)))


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
    cv.mark("Garden_Tree_" + corner(cx, cz), (cx - sx, 1, cz - sz), "S" if cz < 0 else "N",
            spawned_box(cv, cx - sx, cz - sz))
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
    """Young trees in planters lining the four avenues, two each side, and a Kweebec lamp post between each pair. The
    north avenue's stand further back, so nothing hangs over the way to its gate."""
    for d in (16, 24):
        for x, z in ((6, d), (m(6), d), (9, m(d)), (m(9), m(d)), (d, 6), (d, m(6)), (m(d), 6), (m(d), m(6))):
            height = 3 + (d == 24)
            planter(cv, x, z, "planter%d,%d" % (x, z), height=height, radius=2)
            side, bank = avenue_side(x, z)
            cv.mark("Planter_%s_%s_%d" % (side, bank, d // 8 - 1), (x, 1, z), OPPOSITE[side[0]],
                    ((x - 2, 0, z - 2), (x + 2, height + 3, z + 2)))
    for x, z in ((4, 20), (m(5), 20), (6, m(21)), (m(7), m(21)), (20, 4), (20, m(5)), (m(21), 4), (m(21), m(5))):
        lamp_post(cv, x, z, "avenue-lamp")
        side, bank = avenue_side(x, z)
        cv.mark("Avenue_Lamp_%s_%s" % (side, bank), (x, 1, z), OPPOSITE[side[0]], spawned_box(cv, x, z))


def avenue_side(x, z):
    """(the avenue (x, z) stands along, the bank of it), as compass words: ("North", "West")."""
    along, across = corner(x, z).split("_")
    return (along, across) if abs(z + 0.5) > abs(x + 0.5) else (across, along)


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
    cv.mark("Map_Board", (x0 + 2, 1, z), "S", ((x0, 1, z), (x0 + 4, 4, z)))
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
        cv.mark("Notice_Board_" + ("West" if x0 < 0 else "East"), (x0 + 2, 1, z), "N", ((x0, 1, z), (x0 + 5, 4, z)))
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
GREEN_GROUND = [(GRASS, 9), ("Soil_Pathway", 1)]
HEDGE = "Plant_Leaves_Oak"


def site(cv, salt, path_width, path_depth, soil=SITE_GROUND):
    """An unbuilt lot's ground (packed earth in patches of gravel and cobble, unless `soil` names another mix), a
    cobbled way in from the lot's front, where the street meets it, and stone underneath."""
    cv.fill(cv.lo, 0, cv.lo, cv.hi, 0, cv.hi, patches(salt, soil, 4))
    half = path_width // 2
    cv.fill(-half, 0, cv.lo, half - 1, 0, cv.lo + path_depth - 1, QUARTZ_COBBLE)
    foundation(cv, STONE, STONE)


def fence(cv, inset, gap):
    """A goblin iron fence round the site, `inset` from the lot's edge, a post at each corner and every six blocks,
    open `gap` blocks wide at the front."""
    lo, hi = cv.lo + inset, cv.hi - inset
    for x, z, turn in outline(lo, lo, hi, hi):
        if z == lo and abs(x + 0.5) <= gap / 2.0 or (x, 1, z) in cv.cells:
            continue
        if (x in (lo, hi) and z in (lo, hi)) or (z if turn else x) % 6 == 0:
            column(cv, x, z, 1, 2, IRON)
        else:
            cv.put(x, 1, z, IRON_FENCE, turn)


def hedge(cv, inset, gap):
    """A clipped hedge one block high round the lot, `inset` from its edge, a lantern on a marble post either side of
    the way in, open `gap` blocks wide at the front."""
    lo, hi = cv.lo + inset, cv.hi - inset
    half = gap // 2
    for x, z, _ in outline(lo, lo, hi, hi):
        if z == lo and -half <= x < half:
            continue
        if z == lo and x in (half, -half - 1):
            cv.put(x, 1, z, MARBLE_ORNATE)
            cv.put(x, 2, z, LANTERN)
        else:
            cv.put(x, 1, z, HEDGE, over=False)


def building_sign(cv, x, z):
    """The sign every unbuilt lot has at its way in (something new opens there soon), a goblin brazier across the path
    from it to light it."""
    cv.put(x, 1, z, SIGN_BUILDING, hk.facing("N"))
    cv.put(m(x), 1, z, IRON)
    cv.put(m(x), 2, z, GOBLIN_BRAZIER)


def scaffold_tower(cv, x0, z0, height, levels):
    """A goblin scaffold tower: four iron posts round a 3 by 3 footprint, a platform at each of `levels`."""
    for x, z in ((x0, z0), (x0 + 2, z0), (x0, z0 + 2), (x0 + 2, z0 + 2)):
        column(cv, x, z, 1, height, IRON)
    for y in levels:
        for x in range(x0, x0 + 3):
            for z in range(z0, z0 + 3):
                cv.put(x, y, z, IRON_PLATFORM, over=False)


def crane(cv, x, z, height, reach, load, y=1):
    """A goblin crane: an iron post, an arm `reach` blocks out to the west with a `load` on its chain, a brazier over
    the short end."""
    column(cv, x, z, y, height, IRON)
    for ax in range(x - reach, x + 3):
        cv.put(ax, height + 1, z, IRON_HALF)
    column(cv, x - reach + 1, z, height - 5, height, IRON_CHAINS)
    cv.put(x - reach + 1, height - 6, z, load)
    cv.put(x + 2, height + 2, z, GOBLIN_BRAZIER)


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


def builders_pipe(cv, ground=QUARTZ):
    """The pipe the goblin builder hammers, before the spot Builder of Zc_Hub_Scaffold_Large, on paving: every large
    unbuilt lot has it in the same place, whatever is going up behind it."""
    cv.fill(2, 0, -16, 7, 0, -12, ground)
    column(cv, 4, -15, 1, 3, PIPE)
    cv.put(6, 1, -15, IRON_STACK)
    cv.put(7, 1, -14, CRATE)


def large_site(info, number, soil=SITE_GROUND, path_depth=18):
    """A large unbuilt lot begun: its ground, the way in, the sign, two braziers and the builder's pipe."""
    cv = hk.Canvas(info, hk.SPANS["Large"], "Scaffold_Large_%03d" % number, below=4)
    site(cv, "large%d" % number, 6, path_depth, soil)
    builders_pipe(cv)
    cv.put(5, 1, cv.lo + 3, SIGN_BUILDING, hk.facing("N"))
    for x in (m(6), 6):
        column(cv, x, cv.lo + 2, 1, 2, IRON)
        cv.put(x, 3, cv.lo + 2, GOBLIN_BRAZIER)
    return cv


def rising_hall(info):
    """A great hall a few courses up: its raised floor and walls, an iron frame for the upper floor, scaffold towers, a
    crane, stock piles and the goblins' site office, inside their fence."""
    cv = large_site(info, 1)
    bx0, bz0, bx1, bz1 = -14, -11, 13, 17
    cv.fill(bx0, 0, bz0, bx1, 0, bz1, QUARTZ)
    cv.fill(bx0 + 1, 1, bz0 + 1, bx1 - 1, 1, bz1 - 1, QUARTZ_SMOOTH)
    rise = {}
    for x in range(bx0, bx1 + 1):
        rise[(x, bz1)] = 7 if x < 0 else 4
        rise[(x, bz0)] = 0 if abs(x + 0.5) <= 3 else (5 if x < -6 else 3)
    for z in range(bz0, bz1 + 1):
        rise[(bx0, z)] = 8 if z > 4 else 5
        rise[(bx1, z)] = 2 + (z - bz0) // 6
    for (x, z), h in sorted(rise.items()):
        if h:
            cv.put(x, 1, z, QUARTZ_DECO)
            column(cv, x, z, 2, h, QUARTZ)
    for z in (-6, 0, 6, 12):
        cv.put(bx0, 3, z, WINDOW_PANE, 1)
        cv.put(bx0, 4, z, WINDOW_PANE, 1)
    for x, z in ((bx0, bz0), (bx1, bz0), (bx0, bz1), (bx1, bz1)):
        done = (x, z) != (bx1, bz0)
        pillar(cv, x, z, 10 if done else 5, QUARTZ_PILLAR_BASE, QUARTZ_PILLAR, MARBLE_ORNATE if done else None)
    for x in (bx0 + 7, bx1 - 7):
        column(cv, x, bz1 - 6, 2, 8, IRON)
    for x in range(bx0 + 1, bx1):
        cv.put(x, 9, bz1 - 6, IRON_HALF, over=False)
    for z in range(bz1 - 6, bz1):
        cv.put(bx0 + 7, 9, z, IRON_HALF, over=False)
        cv.put(bx1 - 7, 9, z, IRON_HALF, over=False)
    for x in range(bx0 + 1, bx0 + 7):
        for z in range(bz1 - 5, bz1):
            cv.put(x, 9, z, IRON_PLATFORM, over=False)
    scaffold_tower(cv, bx0 - 4, 2, 10, (5, 9))
    scaffold_tower(cv, bx0 - 4, 9, 7, (5,))
    scaffold_tower(cv, bx1 + 2, bz0 - 1, 9, (4, 8))
    crane(cv, bx1 - 4, bz1 - 3, 18, 11, CRATE, y=2)
    yard(cv, -25, -22, "large-yard")
    yard(cv, 19, -24, "large-yard2")
    yard(cv, 18, 22, "large-yard3")
    yard(cv, -26, 20, "large-yard4")
    site_office(cv, -24, -8)
    fence(cv, 2, 14)
    return cv


def rising_theatre(info):
    """An open-air theatre half built: a round stage in the temple's marble, stone tiers rising round its back, whole
    on the west and still a few courses short on the east, where the scaffolding stands, under old trees."""
    cv = large_site(info, 2, GREEN_GROUND, 22)
    cx, cz = 0, 2
    for z in range(cz - 21, cz + 24):
        for x in range(cx - 23, cx + 23):
            u, v = x - cx + 0.5, z - cz + 0.5
            r = math.hypot(u, v)
            if r <= 9.5:
                cv.put(x, 0, z, CHALK if r <= 2 else MARBLE_ORNATE if 7.5 < r <= 8.5 else MARBLE)
            elif r <= 22.5 and v > -abs(u) * 0.35:
                tier = int((r - 9.5) // 2.6)
                built = tier + 1 if u < 5 or tier < 2 else 0
                aisle = abs(u) <= 1.5 or abs(abs(u) - v) <= 1.1
                if built:
                    column(cv, x, z, 0, built - 1, QUARTZ)
                    cv.put(x, built, z, QUARTZ_SMOOTH if aisle else MARBLE_BRICK if tier % 2 else QUARTZ_DECO)
                else:
                    cv.put(x, 0, z, QUARTZ_COBBLE)
    for a, h in ((-8, 6), (-5, 6), (4, 6), (7, 3)):
        pillar(cv, a, cz - 8, h, MARBLE_PILLAR_BASE, MARBLE_PILLAR, MARBLE_ORNATE if h == 6 else None,
               LANTERN if h == 6 else None)
    for x in range(-8, -4):
        cv.put(x, 8, cz - 8, MARBLE_BRICK, over=False)
    scaffold_tower(cv, 12, 11, 7, (3, 6))
    scaffold_tower(cv, 17, 4, 5, (4,))
    crane(cv, 24, 14, 13, 9, QUARTZ_DECO)
    yard(cv, 20, -23, "theatre-yard")
    yard(cv, 22, 23, "theatre-yard2")
    for x, z in ((-23, -20), (-24, 25)):
        vanilla(cv, x, 0, z, BEECHES, "theatre-tree")
    hedge(cv, 1, 14)
    scatter(cv, cv.lo + 2, cv.lo + 2, cv.hi - 2, cv.hi - 2, FLOWERS, "theatre-flowers", 16, only_on=(GRASS,))
    return cv


def rising_quarter(info):
    """A quarter of houses for newcomers: two of the Enkindled's stone houses (the game's own) either side of a lane,
    a third plot still a frame, a flower bed where the lane ends and a market stall already up."""
    cv = large_site(info, 3, GREEN_GROUND, 22)
    cv.fill(-3, 0, -10, 2, 0, 12, QUARTZ_COBBLE)
    cv.fill(-10, 0, -9, 9, 0, -7, QUARTZ_COBBLE)
    stand(cv, -19, 2, HOUSES_LARGE[0], 3)
    stand(cv, 19, 4, HOUSES_LARGE[1], 1)
    stand(cv, 0, 18, FLOWERBED[0], 0)
    scaffold_tower(cv, 27, -9, 9, (4, 8))
    scaffold_tower(cv, -11, 14, 7, (4,))
    timber_frame(cv, 12, 18, 24, 27, 5)
    crane(cv, 27, 24, 12, 8, "Wood_Beech_Trunk")
    stall(cv, "x", -20, -26, -20, "N", "Orange", depth=2)
    cv.fill(-25, 1, -21, -22, 1, -21, CRATE)
    cv.put(-20, 1, -21, BARREL, over=False)
    stand(cv, -15, -22, CART[0], 0)
    yard(cv, 20, -25, "quarter-yard")
    for x, z in ((-22, 24), (12, -20)):
        vanilla(cv, x, 0, z, YOUNG_BEECHES, "quarter-tree")
    for x, z in ((-6, -4), (5, 8)):
        lamp_post(cv, x, z, "quarter-lamp")
    hedge(cv, 1, 14)
    scatter(cv, cv.lo + 2, cv.lo + 2, cv.hi - 2, cv.hi - 2, FLOWERS, "quarter-flowers", 14, only_on=(GRASS,))
    return cv


def small_site(info, number, soil=GREEN_GROUND, path_depth=6):
    """A small unbuilt lot begun: its ground, the way in and the sign."""
    cv = hk.Canvas(info, hk.SPANS["Small"], "Scaffold_Small_%03d" % number, below=3)
    site(cv, "small%d" % number, 4, path_depth, soil)
    building_sign(cv, 3, cv.lo + 2)
    return cv


def timber_frame(cv, x0, z0, x1, z1, height, y=1):
    """A house's timber frame on a stone sill: oak posts, beams across them and the ridge of a roof to come."""
    trunk = BEECH_TRUNK
    for x, z, _ in outline(x0, z0, x1, z1):
        cv.put(x, y, z, QUARTZ_COBBLE, over=False)
    mid = (x0 + x1) // 2
    for x in (x0, mid, x1):
        for z in (z0, z1):
            column(cv, x, z, y, y + height, trunk)
    for x, z, _ in outline(x0, z0, x1, z1):
        cv.put(x, y + height, z, "Wood_Goldenwood_Planks", over=False)
    for k in range(1, (x1 - x0) // 2 + 1):
        for x in {x0 + k, x1 - k}:
            for z in (z0, z1):
                cv.put(x, y + height + k, z, trunk, over=False)
    for z in range(z0, z1 + 1):
        cv.put(mid, y + height + (x1 - x0) // 2, z, trunk, over=False)


def plot_frame(info):
    """A house begun: its timber frame up on a stone floor, one wall half laid, the goblins' stock and their fence."""
    cv = small_site(info, 1, SITE_GROUND)
    fx0, fz0, fx1, fz1 = -6, -4, 5, 7
    cv.fill(fx0, 0, fz0, fx1, 0, fz1, QUARTZ_SMOOTH)
    timber_frame(cv, fx0, fz0, fx1, fz1, 4)
    for x in range(fx0 + 1, fx0 + 5):
        column(cv, x, fz1, 2, 4 - (x - fx0) // 2, QUARTZ)
    for z in range(fz0 + 1, fz0 + 6):
        column(cv, fx0, z, 2, 3, QUARTZ)
    for x in (-1, 0):
        cv.clear(x, 1, fz0)
    for x, y, block in ((3, 1, CRATE), (3, 2, CRATE), (4, 1, BARREL), (2, 1, IRON_STACK)):
        cv.put(x, y, fz0 + 2, block)
    cv.put(-3, 1, 0, SCRAP)
    rubble = hk.pick(RUBBLE, "small")
    for x, z in ((8, 6), (-9, -2), (8, -3)):
        cv.put(x, 1, z, rubble(x, 1, z))
    fence(cv, 1, 8)
    return cv


def plot_cottage(info):
    """A house almost done: one of the Enkindled's cottages (the game's own), a scaffold tower still at its side."""
    cv = small_site(info, 2)
    stand(cv, -2, 1, HOUSES_SMALL[0], 0)
    scaffold_tower(cv, 6, 2, 8, (4, 7))
    cv.put(8, 1, 7, CRATE)
    cv.put(9, 1, 7, BARREL)
    cv.put(7, 1, -3, SACK)
    hedge(cv, 0, 8)
    scatter(cv, cv.lo + 1, cv.lo + 1, cv.hi - 1, cv.hi - 1, FLOWERS, "cottage-flowers", 30, only_on=(GRASS,))
    return cv


def plot_garden(info):
    """A garden square laid out ahead of the house: a stone flower bed (the Enkindled's), young trees, benches."""
    cv = small_site(info, 3, [(GRASS, 1)], 5)
    for x, z, _ in outline(-7, -5, 6, 8):
        cv.put(x, 0, z, QUARTZ_COBBLE)
    for x, z, _ in outline(-6, -4, 5, 7):
        cv.put(x, 0, z, QUARTZ_COBBLE)
    cv.fill(-2, 0, cv.lo, 1, 0, -5, QUARTZ_COBBLE)
    stand(cv, 0, 2, FLOWERBED[0], 0)
    for x, z in ((-9, -6), (8, -6), (-9, 9), (8, 9)):
        tree(cv, x, z, 5, 3, BEECH_TRUNK, BEECH_LEAVES, "garden-tree%d,%d" % (x, z))
    cv.put(-9, 1, 2, BENCH, hk.facing("E"))
    cv.put(8, 1, 2, BENCH, hk.facing("W"))
    hedge(cv, 0, 8)
    scatter(cv, cv.lo + 1, cv.lo + 1, cv.hi - 1, cv.hi - 1, FLOWERS, "garden-flowers", 34, only_on=(GRASS,))
    return cv


def plot_market(info):
    """A market pitch before the traders come: three cloth stalls, a cart, crates and barrels on trodden ground."""
    cv = small_site(info, 4, [("Soil_Pathway", 5), (QUARTZ_COBBLE, 3)], 6)
    for (x0, x1, z), cloth in (((-10, -5, 0), "Red"), ((4, 9, 0), "Blue"), ((-4, 3, 8), "Yellow")):
        stall(cv, "x", z, x0, x1, "N", cloth, depth=2)
        cv.fill(x0 + 1, 1, z + 1, x1 - 1, 1, z + 1, lambda x, y, zz: (CRATE, BARREL, SACK, CRATE)[x % 4])
    stand(cv, -8, 7, CART[0], 1)
    cv.put(8, 1, 8, CRATE)
    cv.put(9, 1, 8, CRATE)
    cv.put(9, 2, 8, CRATE)
    cv.put(0, 1, 2, KWEEBEC_LANTERN)
    for x in (-11, 10):
        tree(cv, x, -7, 4, 2, TRUNK, LEAVES, "market-tree%d" % x)
    return cv


def plot_grove(info):
    """A plot still wild: a great beech, a ring of the Kweebecs' stools, a mossy boulder, ferns."""
    cv = small_site(info, 5, GREEN_GROUND, 8)
    vanilla(cv, 3, 0, 4, BEECHES, "grove-tree", turns=0)
    stand(cv, -7, 1, KWEEBEC_SEATS[0], 0)
    vanilla(cv, -8, 0, 8, MOSSY_STONES, "grove-stone")
    cv.put(-4, 1, -4, KWEEBEC_LANTERN)
    cv.put(8, 1, -5, KWEEBEC_LANTERN)
    scatter(cv, cv.lo + 1, cv.lo + 1, cv.hi - 1, cv.hi - 1, FLOWERS + [("Plant_Fern", 4)], "grove-flowers", 40,
            only_on=(GRASS,))
    return cv


def plot_store(info):
    """The builders' store: a stone granary (the Enkindled's) between scaffold towers, stock stacked before it."""
    cv = small_site(info, 6, SITE_GROUND)
    stand(cv, 0, 4, GRANARY[0], 0)
    scaffold_tower(cv, -9, 2, 7, (3, 6))
    yard(cv, 5, -6, "store-yard")
    cv.fill(-10, 1, -6, -8, 1, -5, "Wood_Beech_Trunk", 0)
    cv.fill(-10, 2, -6, -9, 2, -5, "Wood_Beech_Trunk", 0)
    fence(cv, 1, 8)
    return cv


# The prefabs under Prefabs/ZiggfreedCommon/Hub/: the Concourse, and the two pools the unbuilt lots pick from, one
# file each by the lot's id, so no two lots of a corner look the same. A new look is one more function here.
DESIGNS = (("Concourse", (concourse,)),
           ("Scaffold_Large", (rising_hall, rising_theatre, rising_quarter)),
           ("Scaffold_Small", (plot_frame, plot_cottage, plot_garden, plot_market, plot_grove, plot_store)))


# ---------------------------------------------------------------------------------------------------------------
# The streets
#
# Everything between the lots, drawn from the lots themselves (hubkit.HUB reads HubLots.java): how far a cell stands
# from its lot decides what it is, so a changed map draws its own streets. The hub paints these tiles only outside every
# lot's box (HubPlan.streetGround), so they never touch a district and a district never needs them.

VERGE, KERB, WALK = 2, 3, 7     # cells out from a lot: a planted verge, a marble kerb, then the walk to the green median
WALK_PAVING = [(QUARTZ_SMOOTH, 6), (QUARTZ_COBBLE, 4), (QUARTZ, 2)]
WAY = {"Large": (2.5, 3.5, 6.5), "Small": (2.0, 2.0, 2.0)}      # half a way's paving, its border and its shoulders
CROSSINGS = {"square": 7.5, "green": 7.5, "corner": 5.0}         # how far a street crossing's round paving reaches
MAIN = "North"                  # the lot the main way leads to: a line of green light runs up its avenue


class Streets:
    """The hub's street map: each cell's lot, how far out it stands, the ways across and the crossings."""

    def __init__(self):
        self.hub = hk.HUB
        self.crossings = self._crossings()

    def lot(self, x, z):
        return next(l for l in self.hub.lots if l.floor[0] <= x <= l.floor[2] and l.floor[1] <= z <= l.floor[3])

    def out(self, lot, x, z):
        """How many cells (x, z) stands out from the lot's box, 0 on it."""
        x0, z0, x1, z1 = self.hub.box(lot)
        return max(x0 - x, x - x1, z0 - z, z - z1, 0)

    def way(self, lot, x, z):
        """How far (x, z) stands from the middle of a way into `lot`, or None off it: the Concourse has a way on every
        side, another lot one before its front."""
        u, v = x - lot.cx + 0.5, z - lot.cz + 0.5
        half = self.hub.spans[lot.size] / 2.0
        if lot.id == "Concourse":
            across = abs(u) if abs(v) > half else abs(v)
        else:
            nx, nz = SIDES[lot.facing[0]][1]
            if u * nx + v * nz <= half:
                return None
            across = abs(v) if nx else abs(u)
        return across if across <= WAY[lot.size][2] else None

    def _crossings(self):
        """[(x, z, kind)]: the Concourse's four corners, the middle of each corner cell and the corners between them."""
        near = sorted({abs(l.floor[2] + 1) for l in self.hub.lots if l.id == "Concourse"})
        far = sorted({abs(l.floor[i] + (i > 1)) for l in self.hub.lots if l.size == "Small" for i in range(4)}
                     - set(near) - {-self.hub.lo})
        out = [(sx * n, sz * n, "square") for n in near for sx in (1, -1) for sz in (1, -1)]
        for f in far:
            out += [(sx * f, sz * f, "green") for sx in (1, -1) for sz in (1, -1)]
            out += [c for n in near for sx in (1, -1) for sz in (1, -1)
                    for c in ((sx * f, sz * n, "corner"), (sx * n, sz * f, "corner"))]
        return out

    def crossing(self, x, z, margin=0.0):
        """(kind, distance from its middle) of the crossing (x, z) stands on, or None."""
        for cx, cz, kind in self.crossings:
            r = math.hypot(x + 0.5 - cx, z + 0.5 - cz)
            if r <= CROSSINGS[kind] + margin:
                return kind, r
        return None

    def edge(self, x, z):
        """How many cells (x, z) stands in from the hub's outer edge."""
        return min(x - self.hub.lo, self.hub.hi - x, z - self.hub.lo, self.hub.hi - z)


def main_line(k):
    """The line up the middle of the main way: green crystal, which gives light, set in chalk every fourth pair."""
    return GREEN_LIGHT if k % 4 in (0, 1) else CHALK


def street_ground(streets, walk, lot, x, z):
    out, across, edge = streets.out(lot, x, z), streets.way(lot, x, z), streets.edge(x, z)
    if across is not None:
        paved, border, _ = WAY[lot.size]
        if lot.size == "Small":
            return QUARTZ_COBBLE
        if across < 1 and (lot.id == MAIN or lot.id == "Concourse" and z < lot.cz and abs(x) < 2):
            return main_line(z)
        return QUARTZ if across <= paved else QUARTZ_DECO if across <= border else MARBLE
    on = streets.crossing(x, z)
    if on:
        kind, r = on
        rim = CROSSINGS[kind] - r
        return MARBLE_BRICK if rim < 1 else QUARTZ_DECO if rim < 2 and kind != "corner" else QUARTZ_SMOOTH
    if edge < 2:
        return QUARTZ_COBBLE if min(abs(x + 0.5), abs(z + 0.5)) <= 2 else GRASS
    if out <= VERGE:
        return GRASS
    if out == KERB:
        return MARBLE_BRICK
    return walk(x, 0, z) if out <= WALK or edge < 6 else GRASS


def street_tiles(info):
    """The streets as Tiles, one prefab to each lot's share of them: the paving, a median of trees, lamps and benches
    down their middle, something to steer by at every crossing, flowers in the verges."""
    streets = Streets()
    tiles = Tiles(info, [(lot.id, lot.floor) for lot in streets.hub.lots], "Streets", below=4, above=60)
    walk = patches("street-walk", WALK_PAVING, 3)
    ground = {}
    for lot in streets.hub.lots:
        x0, z0, x1, z1 = lot.floor
        for z in range(z0, z1 + 1):
            for x in range(x0, x1 + 1):
                if streets.out(lot, x, z):
                    ground[(x, z)] = street_ground(streets, walk, lot, x, z)
                    tiles.put(x, 0, z, ground[(x, z)])
    for x, z, kind in streets.crossings:
        {"square": square, "green": green, "corner": street_corner}[kind](tiles, x, z)
    for (x, z), block in sorted(ground.items()):
        if block != GRASS or streets.edge(x, z) < 8:
            continue
        for along, other in ((z, (x + 1, z)), (x, (x, z + 1))):
            if other in ground and streets.lot(*other) is not streets.lot(x, z) and along % 8 == 4:
                median(tiles, streets, x, z, along)
    roll = hk.pick([(True, 34), (False, 66)], "verge-roll")
    plants = hk.pick(FLOWERS, "verge")
    for (x, z), block in sorted(ground.items()):
        if block == GRASS and roll(x, 1, z) and tiles.get(x, 1, z) is None and not near_prefab(tiles, x, z, 0):
            tiles.put(x, 1, z, plants(x, 1, z))
    mark_ways(tiles, streets)
    return tiles


def mark_ways(tiles, streets):
    """Where players walk the streets: the way into each lot out to the middle of its street, and the walk round it."""
    for lot in streets.hub.lots:
        x0, z0, x1, z1 = streets.hub.box(lot)
        fx0, fz0, fx1, fz1 = lot.floor
        half = int(math.ceil(WAY[lot.size][1]))
        for side, ((ax, az), (nx, nz)) in sorted(SIDES.items()):
            if lot.id != "Concourse" and side != lot.facing[0]:
                continue
            near = (lot.cx if ax else x1 + 1 if nx > 0 else x0 - 1, lot.cz if az else z1 + 1 if nz > 0 else z0 - 1)
            far = (lot.cx if ax else fx1 if nx > 0 else fx0, lot.cz if az else fz1 if nz > 0 else fz0)
            tiles.mark("%s%s_%s" % (hk.WAY, lot.id, side), (near[0], 1, near[1]), side,
                       ((near[0] - half * ax, 1, near[1] - half * az),
                        (far[0] + (half - 1) * ax, 3, far[1] + (half - 1) * az)))
        for side, box in (("N", (x0 - WALK, z0 - WALK, x1 + WALK, z0 - KERB)),
                          ("S", (x0 - WALK, z1 + KERB, x1 + WALK, z1 + WALK)),
                          ("W", (x0 - WALK, z0 - WALK, x0 - KERB, z1 + WALK)),
                          ("E", (x1 + KERB, z0 - WALK, x1 + WALK, z1 + WALK))):
            box = max(box[0], fx0), max(box[1], fz0), min(box[2], fx1), min(box[3], fz1)
            tiles.mark("%s%s_Walk_%s" % (hk.WAY, lot.id, side), (box[0], 1, box[1]), side,
                       ((box[0], 1, box[1]), (box[2], 3, box[3])))


def lane(tiles, streets, x, z, thing):
    """(name, front) of the mark of the street's `thing` at (x, z): the two lots it stands between and its number down
    that lane, seen from the lane's middle, where the ways cross."""
    here, across_x, across_z = streets.lot(x, z), streets.lot(x + 1, z), streets.lot(x, z + 1)
    stem = "Street_%s_%s_%s" % (thing, here.id, (across_x if across_x is not here else across_z).id)
    number = 1 + sum(name.rsplit("_", 1)[0] == stem for name in tiles.marks)
    if across_x is not here:
        front = "N" if z > here.cz else "S"
    else:
        front = "W" if x > here.cx else "E"
    return "%s_%d" % (stem, number), front


def median(tiles, streets, x, z, along):
    """What stands on the median at (x, z): a beech every sixteen blocks, a lamp post or a pair of benches between,
    clear of the ways across and the crossings."""
    if streets.crossing(x, z, 5) or any(streets.way(streets.lot(cx, cz), cx, cz) is not None
                                        for cx in range(x - 3, x + 5) for cz in range(z - 3, z + 5)):
        return
    step = along // 8
    if step % 2 == 0:
        vanilla(tiles, x, 0, z, YOUNG_BEECHES, "median-tree")
        name, front = lane(tiles, streets, x, z, "Tree")
        tiles.mark(name, (x, 1, z), front, spawned_box(tiles, x, z))
    elif step % 4 == 1:
        lamp_post(tiles, x, z, "median-lamp")
        name, front = lane(tiles, streets, x, z, "Lamp")
        tiles.mark(name, (x, 1, z), front, spawned_box(tiles, x, z))
    else:
        tiles.put(x, 1, z, KWEEBEC_LANTERN)


def square(tiles, x, z):
    """A corner of the Concourse's own crossing: the Enkindled's fountain, or their flower bed with benches."""
    if x * z < 0:
        stand(tiles, x, z, FOUNTAIN[0], 0)
    else:
        stand(tiles, x, z, FLOWERBED[0], 0)
    for dx, dz in ((-6, -6), (5, -6), (-6, 5), (5, 5)):
        lamp = (x + dx, z + dz)
        tiles.put(lamp[0], 1, lamp[1], MARBLE_ORNATE)
        tiles.put(lamp[0], 2, lamp[1], LANTERN)
    reach = int(CROSSINGS["square"])
    tiles.mark("Square_" + corner(x, z), (x, 1, z), "S" if z < 0 else "N",
               ((x - reach, 1, z - reach), (x + reach - 1, 8, z + reach - 1)))


def green(tiles, x, z):
    """The middle of a corner of small lots: a great oak, or two market stalls and a cart."""
    if x * z > 0:
        for dx in range(-3, 4):
            for dz in range(-3, 4):
                if math.hypot(dx, dz) <= 3.3:
                    tiles.put(x + dx, 0, z + dz, GRASS)
        vanilla(tiles, x, 0, z, OAKS, "green-oak")
        return
    stand(tiles, x - 4, z - 1, STALLS[0], 0)
    stand(tiles, x + 3, z + 1, STALLS[1], 2)
    stand(tiles, x - 1, z + 5, CART[0], 1)


def street_corner(tiles, x, z):
    """A crossing between two lanes: a lantern pillar on a round of grass."""
    for dx in range(-2, 2):
        for dz in range(-2, 2):
            tiles.put(x + dx, 0, z + dz, GRASS)
    pillar(tiles, x, z, 5, MARBLE_PILLAR_BASE, MARBLE_PILLAR, MARBLE_ORNATE, LANTERN)


# ---------------------------------------------------------------------------------------------------------------
# The surroundings: the land the hub stands in
#
# The hub is a new wing of the Forgotten Temple's own floating island, so it stands as the temple does: in the
# temple's sky (the hub template's Environment and Tint), on a ring of meadow round its lots and streets that ends in
# a rocky rim and a cliff, with the game's hanging rock under the cliff, floating islands round it and white marble
# mesas far off. The hub paints these tiles only outside its own ground (HubPlan.openGround), so no district ever
# needs an edit for them, and a server owner's own land goes in the template's Surroundings list beside or instead of
# them. Everything below is the readable description; the functions after it draw it.

HUB_LO, HUB_HI = hk.HUB.lo, hk.HUB.hi
HUB_Y = (-hk.HUB.DEPTH, hk.HUB.HEIGHT - 1)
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
    """One drawing written as one compact prefab per tile, so the hub paints only the tiles a chunk reaches: `rects`
    [(name, (x0, z0, x1, z1))], in world cells round the hub's centre, as `put`, `spawn` and `get` take them. `folder`
    is where they go under Prefabs/ZiggfreedCommon/Hub/."""

    def __init__(self, info, rects, folder, below, above):
        self.folder = folder
        self.canvases = [hk.Canvas(info, 0, "%s_%s" % (folder, name), below=below, above=above, bounds=rect,
                                   compact=True) for name, rect in rects]
        self.names = [name for name, _ in rects]
        self.rect = tuple(f(r[i] for _, r in rects) for f, i in ((min, 0), (min, 1), (max, 2), (max, 3)))
        self._children = {}
        self.marks = {}

    def mark(self, name, cell, front, box):
        """hubkit.Canvas.mark, for a drawing cut into tiles: one mark, whatever tiles its box crosses."""
        if name in self.marks:
            raise hk.DrawError("%s: two marks are named %s" % (self.folder, name))
        self.marks[name] = hk.mark_row(name, cell, front, box, self.rect)

    def of(self, x, z):
        for cv in self.canvases:
            if cv.x0 <= x <= cv.x1 and cv.z0 <= z <= cv.z1:
                return cv
        raise hk.DrawError("%s: no tile holds the cell %s" % (self.folder, (x, z)))

    def put(self, x, y, z, block, rotation=0, over=True):
        return self.of(x, z).put(x, y, z, block, rotation, over)

    def spawn(self, x, y, z, key, turns=0, over=True):
        done = self.of(x, z).spawn(x, y, z, key, turns, over)
        if done:
            self._children[(x, y, z)] = (key, turns & 3)
        return done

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
        return self._children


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
            y = cliff_bottom(x, z) - 3
            tiles.spawn(x, y, z, one_of(HANGING_ROCKS, "hanging", x, y, z),
                        one_of((0, 1, 2, 3), "hanging/turn", x, y, z))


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
            stand(tiles, jx, jz, key, turns, meadow_y(jx, jz))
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
    tiles = Tiles(info, TILES, "Surroundings", below=64, above=120)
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


def check_spots(canvases, roots=None):
    """Problems with each district's Anchors over every canvas its Prefab may be (`canvases` {a DESIGNS name: [canvas]}),
    and a Floor other than STREET (hubkit.spot_problems over CommonLib's own district files)."""
    keyed = {"ZiggfreedCommon.Hub." + name: cvs[0] for name, cvs in canvases.items() if len(cvs) == 1}
    keyed.update({"ZiggfreedCommon.Hub.%s.*" % name: cvs for name, cvs in canvases.items() if len(cvs) > 1})
    return hk.spot_problems(hk.district_files(DISTRICTS), keyed, STREET, roots or prefab_roots())


def district_problems(cv, prefab_key, servers):
    """Everything a mod's own district script asks of its canvas before writing it as `prefab_key`: the canvas's own
    problems, the prefabs it spawns, the spots of each district file built on it, the spots its characters stand on,
    and every game id against the installed game and the next (gameids; what was looked up is printed). `servers` are
    the mod's Server folders; CommonLib's is read before them."""
    roots = prefab_roots() + [os.path.join(server, "Prefabs") for server in servers]
    own = {}
    for server in servers:
        own.update(hk.district_files(os.path.join(server, "ZiggfreedCommon", "HubDistricts")))
    problems = list(cv.problems)
    if not any((d.get("Prefab") or {}).get("Base") == prefab_key for d in own.values()):
        problems.append("%s: no district file is built from %s" % (cv.name, prefab_key))
    problems.extend(hk.child_problems(cv, roots))
    problems.extend(hk.ground_problems(cv, roots))
    problems.extend(hk.spot_problems(own, {prefab_key: cv}, STREET, roots))
    problems.extend(hk.placement_problems(servers, dict(hk.district_files(DISTRICTS), **own)))
    missing, notes = gameids.problems([cv], [RESOURCES] + list(servers), hublots.TEMPLATE, HERE)
    for note in notes:
        print(note)
    return problems + missing


def build(write=True):
    """Draw every district, the streets and the surroundings, check them, and write each prefab whose cells changed.
    Returns ({DESIGNS name: [canvas, ...]}, [the streets' Tiles, the surroundings'])."""
    info = bi.BlockInfo([bi.vanilla_server(HERE), RESOURCES])
    roots = prefab_roots()
    canvases = {name: [design(info) for design in designs] for name, designs in DESIGNS}
    tiles = [street_tiles(info), surroundings(info)]
    drawn = [cv for cvs in canvases.values() for cv in cvs] + [cv for t in tiles for cv in t.canvases]
    # The clearings first: the checks below read them from their files, as they read every prefab a canvas spawns.
    spawned = sorted({key for cv in drawn for key, _ in cv.children.values()})
    cleared = [clearing(info, key) for key in spawned if loose_path(key)]
    put_out([(os.path.join(PREFABS, CLEARINGS, cv.name + ".prefab.json"), cv) for cv in cleared], write)
    hk.forget_prefabs()
    problems = check_spots(canvases, roots)
    problems.extend(hk.placement_problems([RESOURCES], hk.district_files(DISTRICTS)))
    for cv in drawn:
        problems.extend(cv.problems)
        problems.extend(hk.child_problems(cv, roots))
    for cv in [cv for cvs in canvases.values() for cv in cvs] + tiles[0].canvases:
        problems.extend(hk.ground_problems(cv, roots))
    missing, notes = gameids.problems(drawn, [RESOURCES], hublots.TEMPLATE, HERE)
    problems.extend(missing)
    for note in notes:
        print(note)
    if problems:
        raise hk.DrawError("\n".join(problems))
    out = []
    for name, cvs in canvases.items():
        folder = os.path.join(PREFABS, name) if len(cvs) > 1 else PREFABS
        out += [(os.path.join(folder, cv.name + ".prefab.json"), cv) for cv in cvs]
    for t in tiles:
        out += [(os.path.join(PREFABS, t.folder, name + ".prefab.json"), cv) for name, cv in zip(t.names, t.canvases)]
    put_out(out, write)
    for name, cvs in canvases.items():
        for cv in cvs:
            if cv.marks:
                hk.put_marks(SPOTS, cv.name, "ZiggfreedCommon.Hub." + name, cv.marks, write)
    for t in tiles:
        if t.marks:
            hk.put_marks(SPOTS, t.folder, "ZiggfreedCommon.Hub.%s.*" % t.folder, t.marks, write)
    if not write:
        print("CLEAN: %d prefabs and their marks match what this script draws" % (len(out) + len(cleared)))
    return canvases, tiles


def put_out(prefabs, write):
    """Write each (path, canvas) whose cells changed, or without `write` stop at the first that is not on disk."""
    for path, cv in prefabs:
        if not write:
            hk.check_written(cv, path)
            continue
        changed = hk.write(cv, path)
        print("%s %s (%d cells, %d prefabs spawned)" % (
            "wrote" if changed else "unchanged", os.path.relpath(path, REPO), len(cv.cells), len(cv.children)))


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--check", action="store_true", help="write nothing; fail when a prefab differs from its drawing")
    args = ap.parse_args(argv)
    try:
        build(write=not args.check)
    except hk.DrawError as e:
        print(str(e), file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.exit(main())
