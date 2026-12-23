"""Build CommonLib's own temple hub: the Concourse, what stands on unbuilt lots, the streets and the land around,
as prefabs the hub's generator paints, plus a check that every district's named spots stand on open ground.

    python -I tools/rooms/build_hub.py [--check]        (from the ziggfreed-common repository root)

The prefabs go to zc-instance's Server/Prefabs/ZiggfreedCommon/Hub/ (Concourse, the pools Scaffold_Large and
Scaffold_Small, the tiles of Streets and Surroundings), each drawn on a canvas.Canvas: anchor-relative, front facing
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

What any built place shares (the canvas, the plain shapes, the noise, the pictures) is the build kit, tools/buildkit/. A
consumer's district script imports that, hubkit, and from here the hub's own pieces (tree, balustrade, foundation,
planter, niche, drape, stall) and the palette names, draws its own Canvas with its own stamp, and checks its own
district files with district_problems; mmo-skills' tools/hub/build_hall.py is one.
"""
import argparse
import functools
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]

import hubkit as hk  # noqa: E402
import hublots  # noqa: E402
from buildkit import blockinfo as bi  # noqa: E402
from buildkit import canvas as ck  # noqa: E402
from buildkit import gameids  # noqa: E402
from buildkit import masonry  # noqa: E402
from buildkit import prefabio as pio  # noqa: E402
from buildkit import support  # noqa: E402
from buildkit.noise import ease, salted_noise, segment_distance  # noqa: E402
from buildkit.shapes import (clearing, column, keys, loose_path, one_of, outline, patches,  # noqa: E402
                             pillar, scatter, stand)

REPO = os.path.normpath(os.path.join(HERE, "..", ".."))
RESOURCES = os.path.join(REPO, "zc-instance", "src", "main", "resources", "Server")
PREFABS = os.path.join(RESOURCES, "Prefabs", "ZiggfreedCommon", "Hub")
DISTRICTS = os.path.join(RESOURCES, "ZiggfreedCommon", "HubDistricts")
SPOTS = os.path.join(HERE, "spots")     # the marks a dressing finds what this script drew by
STAMP = "tools/rooms/build_hub.py"
CLEARINGS = "ZiggfreedCommon.Hub.Clearings"     # the folder of the prefabs of air shapes.stand clears a piece with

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
WOOD_LANTERN = "Deco_Lantern"
TIMBER, TIMBER_PLANKS = "Wood_Deadwood_Beam", "Wood_Deadwood_Planks"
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


def tree(cv, x, z, trunk_height, radius, trunk=TRUNK, leaves=LEAVES, salt="tree", y=1):
    """A rough old tree: a trunk and a lumpy crown, which never overwrites anything already drawn."""
    column(cv, x, z, y, y + trunk_height - 1, trunk)
    cy = y + trunk_height
    chance = ck.pick([(True, 5), (False, 1)], salt)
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


def foundation(cv, block=QUARTZ, core=STONE):
    """Stone under the lot's paving, stepping in as it goes down, so its edge reads as built ground from below."""
    lo, hi = cv.lo, cv.hi
    cv.fill(lo, -1, lo, hi, -1, hi, block, over=False)
    cv.fill(lo + 2, -2, lo + 2, hi - 2, -2, hi - 2, block, over=False)
    if cv.below >= 3:
        cv.fill(lo + 5, -3, lo + 5, hi - 5, -3, hi - 5, core, over=False)


# ---------------------------------------------------------------------------------------------------------------
# The game's own prefabs, placed whole by marker (canvas.Canvas.spawn): the hub's painter writes each where its marker
# stands, so a vanilla tree costs one cell here. Every key is checked against the installed game by the build.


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
    """The Server/Prefabs folders a marker's key resolves in: the game's own (its shared source) first, as the
    canvas's checks read them, then CommonLib's."""
    return [os.path.join(bi.vanilla_server(HERE), "Prefabs"), os.path.join(RESOURCES, "Prefabs")]


def hub_stand(cv, x, z, key, turns=0, y=0):
    """shapes.stand with the hub's prefab folders and its clearings, which `build` writes."""
    return stand(cv, prefab_roots(), CLEARINGS, x, z, key, turns, y)


def vanilla(cv, x, y, z, options, salt, turns=None):
    """One of the game's prefabs from `options`, standing (`hub_stand`) on the floor in row `y` at (x, z), picked and
    turned the same way on every run."""
    t = one_of((0, 1, 2, 3), salt + "/turn", x, y, z) if turns is None else turns
    return hub_stand(cv, x, z, one_of(options, salt, x, y, z), t, y)


def corner(x, z):
    """The corner of the hub or of a lot that (x, z) lies in, as a mark names it: North_West."""
    return "%s_%s" % ("North" if z < 0 else "South", "West" if x < 0 else "East")


def spawned_box(cv, x, z):
    """The box, for a mark, of what the prefabs standing in the column (x, z) paint."""
    boxes = [tuple(tuple(p + o for p, o in zip(at, end)) for end in ck.child_bounds(prefab_roots(), key, turns))
             for at, (key, turns) in cv.children.items()
             if (at[0], at[2]) == (x, z) and ck.child_bounds(prefab_roots(), key, turns)]
    return pio.union_bounds(boxes)


# ---------------------------------------------------------------------------------------------------------------
# Shared pieces: drawn once here, used by the Concourse, the surroundings and every district script (mmo-skills'
# Adventurers' Hall), so a later district is built from the same parts.


def lamp_post(cv, x, z, salt, y=0):
    """A Kweebec oak lamp post, the game's own, rooted in the ground at (x, z) (the floor's layer): a trunk two cells
    across with a lantern about five blocks up."""
    return vanilla(cv, x, y, z, LAMP_POSTS, salt)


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
            cv.put(x, top + d, z, roof, ck.facing(toward))
    for a in range(a0 + 1, a1):
        x, z = at(a)
        cv.put(x, top - 1, z, roof + "_Flap", ck.facing(OPPOSITE[toward]))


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
    """The plaza players land on, as hub_plaza draws it."""
    import hub_plaza    # here, not above: it draws with this module's palette and pieces
    return hub_plaza.concourse(info)


def planter(cv, x, z, salt, height=4, radius=2):
    """A square planter on the paving: grass in a quartzite rim, a young tree or a Kweebec lantern in it."""
    for dx in (-1, 0, 1):
        for dz in (-1, 0, 1):
            cv.put(x + dx, 0, z + dz, GRASS)
            if (dx, dz) != (0, 0):
                cv.put(x + dx, 1, z + dz, QUARTZ_HALF)
    tree(cv, x, z, height, radius, TRUNK, LEAVES, salt)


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


# ---------------------------------------------------------------------------------------------------------------
# The scaffolding


SITE_GROUND = [("Soil_Pathway", 6), ("Soil_Gravel", 2), ("Rock_Quartzite_Cobble", 2)]
GREEN_GROUND = [(GRASS, 9), ("Soil_Pathway", 1)]
HEDGE = "Plant_Leaves_Oak"
WAY_HALF, BACK_GAP = 3, 8       # half the way through a large lot, and how wide its back opens onto the ring road
SITE_LAMPS = ((IRON, GOBLIN_BRAZIER), (TIMBER_PLANKS, WOOD_LANTERN))     # what lights that way, (post, light), by design
TEMPLE_LAMPS = ((MARBLE_ORNATE, KWEEBEC_LANTERN), (MARBLE_BRICK, WOOD_LANTERN))
QUARTER_LAMPS = ((QUARTZ_COBBLE, WOOD_LANTERN), ("Wood_Goldenwood_Ornate", KWEEBEC_LANTERN))


def site(cv, salt, path_width, path_depth, soil=SITE_GROUND):
    """An unbuilt lot's ground (packed earth in patches of gravel and cobble, unless `soil` names another mix), a
    cobbled way in from the lot's front, where the street meets it, and stone underneath."""
    cv.fill(cv.lo, 0, cv.lo, cv.hi, 0, cv.hi, patches(salt, soil, 4))
    half = path_width // 2
    cv.fill(-half, 0, cv.lo, half - 1, 0, cv.lo + path_depth - 1, QUARTZ_COBBLE)
    foundation(cv, STONE, STONE)


def enclosure(cv, inset, gap, back=0):
    """[(x, z, turn, post)] round the lot, `inset` from its edge, but for the `gap` open cells at the middle of its front
    and the `back` ones at the middle of its back: `post` is "front" or "back" for the two cells beside such a gap."""
    lo, hi = cv.lo + inset, cv.hi - inset
    rows = []
    for x, z, turn in outline(lo, lo, hi, hi):
        side, half = ("front", gap // 2) if z == lo else ("back", back // 2) if z == hi else (None, 0)
        if not -half <= x < half:
            rows.append((x, z, turn, side if half and x in (half, m(half)) else None))
    return rows


def fence(cv, inset, gap, back=0):
    """A goblin iron fence round the site, `inset` from the lot's edge, a post at each corner and every six blocks,
    open `gap` blocks wide at the front and `back` at the back, there between two posts with a brazier on each."""
    lo, hi = cv.lo + inset, cv.hi - inset
    for x, z, turn, post in enclosure(cv, inset, gap, back):
        if (x, 1, z) in cv.cells:
            continue
        if post == "back":
            low_lamp(cv, x, z, IRON, GOBLIN_BRAZIER)
        elif (x in (lo, hi) and z in (lo, hi)) or (z if turn else x) % 6 == 0:
            column(cv, x, z, 1, 2, IRON)
        else:
            cv.put(x, 1, z, IRON_FENCE, turn)


def hedge(cv, inset, gap, back=0):
    """A clipped hedge one block high round the lot, `inset` from its edge, open `gap` blocks wide at the front and `back`
    at the back, a lamp on a marble post either side of each: the temple's pale lantern in front, a warm one behind."""
    for x, z, _, post in enclosure(cv, inset, gap, back):
        if post:
            low_lamp(cv, x, z, MARBLE_ORNATE, LANTERN if post == "front" else KWEEBEC_LANTERN)
        else:
            cv.put(x, 1, z, HEDGE, over=False)


def low_lamp(cv, x, z, post, light, y=1):
    """A light at a walker's waist, on one block of `post` standing on the floor at Y `y`."""
    cv.put(x, y, z, post)
    cv.put(x, y + 1, z, light)


def way_lamps(cv, rows, kinds, y=1):
    """Low lamps in pairs either side of the way through a large lot, in the rows `rows`: `kinds` [(post, light)] take
    turns along the way and across it. A light of level 13 keeps the way at level 6 for three rows before and behind."""
    for i, z in enumerate(rows):
        for k, x in enumerate((m(WAY_HALF), WAY_HALF)):
            low_lamp(cv, x, z, *kinds[(i + k) % len(kinds)], y=y)


def scaffold_tower(cv, x0, z0, height, levels):
    """A goblin scaffold tower: four iron posts round a 3 by 3 footprint, a platform at each of `levels`."""
    for x, z in ((x0, z0), (x0 + 2, z0), (x0, z0 + 2), (x0 + 2, z0 + 2)):
        column(cv, x, z, 1, height, IRON)
    for y in levels:
        for x in range(x0, x0 + 3):
            for z in range(z0, z0 + 3):
                cv.put(x, y, z, IRON_PLATFORM, over=False)


def crane(cv, x, z, height, reach, load, y=1):
    """A goblin crane: an iron post, an arm `reach` blocks out to the west with a `load` on its chain, a block of
    iron for a counterweight on the short end and a brazier on that."""
    column(cv, x, z, y, height, IRON)
    for ax in range(x - reach, x + 3):
        cv.put(ax, height + 1, z, IRON_HALF if ax < x + 2 else IRON_ORNATE)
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
    scatter(cv, prefab_roots(), x0 - 2, z0 - 2, x0 + 6, z0 + 5, RUBBLE + [(SCRAP, 1)], salt, 12)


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


def large_site(info, number, soil=SITE_GROUND, lamps=SITE_LAMPS):
    """A large unbuilt lot begun: its ground, the sign, two braziers, the builder's pipe, and a cobbled way from the middle
    of its front to the middle of its back, where a landmark stands across the ring road. A design keeps that way open
    past whatever it builds: WAY_HALF cells to each side, no step over half a block, four clear rows, `lamps` along it."""
    cv = ck.Canvas(info, hk.SPANS["Large"], "Scaffold_Large_%03d" % number, STAMP, below=4)
    site(cv, "large%d" % number, 2 * WAY_HALF, cv.span, soil)
    half = BACK_GAP // 2
    cv.fill(-half, 0, cv.hi - 3, half - 1, 0, cv.hi, QUARTZ_COBBLE)
    builders_pipe(cv)
    way_lamps(cv, (cv.lo + 3, cv.lo + 9, cv.lo + 15), lamps)
    cv.put(5, 1, cv.lo + 3, SIGN_BUILDING, ck.facing("N"))
    for x in (m(6), 6):
        column(cv, x, cv.lo + 2, 1, 2, IRON)
        cv.put(x, 3, cv.lo + 2, GOBLIN_BRAZIER)
    return cv


def rising_hall(info):
    """A great hall a few courses up: its raised floor and walls, an iron frame for the upper floor, scaffold towers, a
    crane, stock piles and the goblins' site office, inside their fence. The way runs up onto its floor at the front
    door, between the first drums of its two rows of columns, and out by a gap left in the back wall, whose courses step
    down to it under a beam on two props."""
    cv = large_site(info, 1)
    bx0, bz0, bx1, bz1 = -14, -11, 13, 17
    cv.fill(bx0, 0, bz0, bx1, 0, bz1, QUARTZ)
    laid = patches("hall-floor", [(QUARTZ_SMOOTH, 6), (QUARTZ, 3), (QUARTZ_COBBLE, 2)], 3)
    cv.fill(bx0 + 1, 1, bz0 + 1, bx1 - 1, 1, bz1 - 1,
            lambda x, y, z: QUARTZ_SMOOTH if m(WAY_HALF) < x < WAY_HALF else laid(x, y, z))
    rise = {}
    for x in range(bx0, bx1 + 1):
        beside = max(x, m(x)) - WAY_HALF        # 0 in the course next to the way, less on the way itself
        rise[(x, bz1)] = 0 if beside < 0 else min(7 if x < 0 else 4, 2 + beside)
        rise[(x, bz0)] = 0 if beside < 0 else (5 if x < -6 else 3)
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
    for z, out in ((bz0, bz0 - 1), (bz1, bz1 + 1)):      # half a block up onto the floor, and down off it
        cv.fill(m(WAY_HALF) + 1, 1, z, WAY_HALF - 1, 1, out, QUARTZ_HALF)
        low_lamp(cv, m(WAY_HALF), out, QUARTZ_DECO, GOBLIN_BRAZIER)
        low_lamp(cv, WAY_HALF, out, QUARTZ_DECO, WOOD_LANTERN)
    drums = ((bz0 + 7, 4, 2), (bz0 + 14, 3, 5), (bz0 + 21, 5, 3))
    way_lamps(cv, [z for z, _, _ in drums], ((QUARTZ_PILLAR_BASE, WOOD_LANTERN), (QUARTZ, GOBLIN_BRAZIER)), y=2)
    for z, west, east in drums:
        pillar(cv, m(WAY_HALF + 1), z, west, QUARTZ_PILLAR_BASE, QUARTZ_PILLAR, y=2)
        pillar(cv, WAY_HALF + 1, z, east, QUARTZ_PILLAR_BASE, QUARTZ_PILLAR, y=2)
    for x in (m(WAY_HALF), WAY_HALF):
        column(cv, x, bz1, 1, 6, TIMBER)
    cv.fill(m(WAY_HALF + 1), 7, bz1, WAY_HALF + 1, 7, bz1, TIMBER_PLANKS)
    for x in (m(WAY_HALF) + 1, WAY_HALF - 1):
        cv.put(x, 6, bz1, WOOD_LANTERN + "_Ceiling")
    for x in (bx0 + 7, bx1 - 7, bx1 - 1):
        column(cv, x, bz1 - 6, 2, 9, IRON)      # up through the frame, whose beams lie flush with the deck's top
    for x in range(bx0 + 1, bx1):       # open over the way, so the landmark behind shows whole
        if not bx0 + 7 < x < bx1 - 7:
            cv.put(x, 9, bz1 - 6, IRON_HALF, ck.RAISED, over=False)
    for z in range(bz1 - 6, bz1):
        cv.put(bx0 + 7, 9, z, IRON_HALF, ck.RAISED, over=False)
        cv.put(bx1 - 7, 9, z, IRON_HALF, ck.RAISED, over=False)
    for x in range(bx0 + 1, bx0 + 7):
        for z in range(bz1 - 5, bz1):
            cv.put(x, 9, z, IRON_PLATFORM, over=False)
    scaffold_tower(cv, bx0 - 4, 2, 10, (5, 9))
    scaffold_tower(cv, bx0 - 4, 9, 7, (5,))
    scaffold_tower(cv, bx1 + 2, bz0 - 1, 9, (4, 8))
    crane(cv, bx1 + 9, 6, 18, 12, CRATE)        # in the yard, off the line of sight to the landmark behind
    yard(cv, -25, -22, "large-yard")
    yard(cv, 19, -24, "large-yard2")
    yard(cv, 18, 22, "large-yard3")
    yard(cv, -26, 20, "large-yard4")
    site_office(cv, -24, -8)
    way_lamps(cv, (24,), SITE_LAMPS)
    fence(cv, 2, 14, BACK_GAP)
    return cv


def rising_theatre(info):
    """An open-air theatre half built: a round stage in the temple's marble, stone tiers rising round its back, whole
    on the west and still a few courses short on the east, where the scaffolding stands, under old trees. The way crosses
    the stage between its fire bowls and goes on level through the tiers, lamps set in their cut ends, under a marble
    gate where it passes the top one."""
    cv = large_site(info, 2, GREEN_GROUND, TEMPLE_LAMPS)
    cx, cz = 0, 2
    for z in range(cz - 21, cz + 24):
        for x in range(cx - 23, cx + 23):
            u, v = x - cx + 0.5, z - cz + 0.5
            r = math.hypot(u, v)
            if r <= 9.5:
                cv.put(x, 0, z, CHALK if r <= 2 else MARBLE_ORNATE if 7.5 < r <= 8.5 else MARBLE)
            elif r <= 22.5 and v > -abs(u) * 0.35 and abs(u) > WAY_HALF:
                tier = int((r - 9.5) // 2.6)
                built = tier + 1 if u < 5 or tier < 2 else 0
                aisle = abs(abs(u) - v) <= 1.1
                if built:
                    column(cv, x, z, 0, built - 1, QUARTZ)
                    cv.put(x, built, z, QUARTZ_SMOOTH if aisle else MARBLE_BRICK if tier % 2 else QUARTZ_DECO)
                else:
                    cv.put(x, 0, z, QUARTZ_COBBLE)
    for a, h in ((-8, 6), (-5, 6), (4, 6), (7, 3)):
        pillar(cv, a, cz - 8, h, MARBLE_PILLAR_BASE, MARBLE_PILLAR, MARBLE_ORNATE if h == 6 else None,
               LANTERN if h == 6 else None)
    for x in range(-7, -5):             # the lintel, from cap to cap
        cv.put(x, 7, cz - 8, MARBLE_BRICK)
    way_lamps(cv, (cz - 13, cz + 25), TEMPLE_LAMPS)
    for x in (m(WAY_HALF + 1), WAY_HALF + 1):
        for z in (cz - 5, cz + 4):
            cv.put(x, 1, z, BRAZIER)
    gate = cz + 21
    for x in (m(WAY_HALF), WAY_HALF):
        for z in (cz + 11, cz + 18):    # on the lowest tier, then in the cut ends of the higher ones
            cv.put(x, 2, z, KWEEBEC_LANTERN)
        pillar(cv, x, gate, 7, MARBLE_PILLAR_BASE, MARBLE_PILLAR)
    cv.fill(m(WAY_HALF + 1), 8, gate, WAY_HALF + 1, 8, gate, MARBLE_BRICK)
    cv.fill(m(WAY_HALF + 1), 9, gate, WAY_HALF + 1, 9, gate,
            lambda x, y, z: MARBLE_HALF if m(WAY_HALF + 1) < x <= WAY_HALF else MARBLE_ORNATE)
    scaffold_tower(cv, 12, 11, 7, (3, 6))
    scaffold_tower(cv, 17, 4, 5, (4,))
    crane(cv, 24, 14, 13, 9, QUARTZ_DECO)
    yard(cv, 20, -23, "theatre-yard")
    yard(cv, 22, 23, "theatre-yard2")
    for x, z in ((-23, -20), (-24, 25)):
        vanilla(cv, x, 0, z, BEECHES, "theatre-tree")
    hedge(cv, 1, 14, BACK_GAP)
    scatter(cv, prefab_roots(), cv.lo + 2, cv.lo + 2, cv.hi - 2, cv.hi - 2, FLOWERS, "theatre-flowers", 16,
            only_on=(GRASS,))
    return cv


def rising_quarter(info):
    """A quarter of houses for newcomers: two of the Enkindled's stone houses (the game's own) either side of a lane,
    a third plot still a frame, a market stall already up, and a flower bed the lane parts round on its way out."""
    cv = large_site(info, 3, GREEN_GROUND, QUARTER_LAMPS)
    cv.fill(-10, 0, -9, 9, 0, -7, QUARTZ_COBBLE)
    for z in range(9, 28):
        for x in range(-9, 10):
            if math.hypot(x, z - 18) <= 9.5:
                cv.put(x, 0, z, QUARTZ_COBBLE)
    hub_stand(cv, -19, 2, HOUSES_LARGE[0], 3)
    hub_stand(cv, 19, 4, HOUSES_LARGE[1], 1)
    hub_stand(cv, 0, 18, FLOWERBED[0], 0)
    scaffold_tower(cv, 27, -9, 9, (4, 8))
    scaffold_tower(cv, -11, 14, 7, (4,))
    timber_frame(cv, 12, 18, 24, 27, 5)
    crane(cv, 27, 24, 12, 8, "Wood_Beech_Trunk")
    stall(cv, "x", -20, -26, -20, "N", "Orange", depth=2)
    cv.fill(-25, 1, -21, -22, 1, -21, CRATE)
    cv.put(-20, 1, -21, BARREL, over=False)
    hub_stand(cv, -15, -22, CART[0], 0)
    yard(cv, 20, -25, "quarter-yard")
    for x, z in ((-22, 24), (12, -20)):
        vanilla(cv, x, 0, z, YOUNG_BEECHES, "quarter-tree")
    for x, z in ((-6, -4), (5, 8)):
        lamp_post(cv, x, z, "quarter-lamp")
    way_lamps(cv, (-11, -5, 1, 7), QUARTER_LAMPS)
    for x, z in ((-4, 18), (4, 17), (1, 14), (0, 22)):      # on the flower bed's own stone rim
        cv.put(x, 2, z, KWEEBEC_LANTERN)
    for i, (x, z) in enumerate(((-9, 12), (8, 12), (-9, 24), (8, 24))):
        low_lamp(cv, x, z, *QUARTER_LAMPS[i % 2])
    hedge(cv, 1, 14, BACK_GAP)
    scatter(cv, prefab_roots(), cv.lo + 2, cv.lo + 2, cv.hi - 2, cv.hi - 2, FLOWERS, "quarter-flowers", 14,
            only_on=(GRASS,))
    return cv


def timber_frame(cv, x0, z0, x1, z1, height, y=1):
    """A house's timber frame on a stone sill: oak posts, beams across them, stepped rafters at either end and
    the ridge of a roof to come."""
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
            for z in (z0, z1):          # each step on a block that joins it to the one below
                column(cv, x, z, y + height + max(k - 1, 1), y + height + k, trunk)
    for z in range(z0, z1 + 1):
        cv.put(mid, y + height + (x1 - x0) // 2, z, trunk, over=False)


def small_plot(number, info):
    """The small unbuilt lot in the pool's file `number`, counted from 0, as hub_plots draws it."""
    import hub_plots    # here, not above: it draws with this module's palette and pieces
    return hub_plots.plot(info, number)


# The prefabs under Prefabs/ZiggfreedCommon/Hub/: the Concourse, and the two pools the unbuilt lots pick from, one
# file each by the lot's id. A new look for a large lot is one more function here; the small ones are hub_plots.py's, in
# as many files as it takes for each small lot to have its own.
DESIGNS = (("Concourse", (concourse,)),
           ("Scaffold_Large", (rising_hall, rising_theatre, rising_quarter)),
           ("Scaffold_Small", tuple(functools.partial(small_plot, k) for k in range(hublots.pool_of_its_own(
               [lot.id for lot in hk.lots() if lot.size == "Small"])))))


def main_line(k):
    """The line up the middle of the main way: green crystal, which gives light, set in chalk every fourth pair."""
    return GREEN_LIGHT if k % 4 in (0, 1) else CHALK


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
RIM_TOP = (3, 6)                # how high the rim stands over the meadow
BARRIER = "Barrier"             # the game's own block for closing a ledge: solid, drawn as nothing, light goes through
# The row the barrier on the land's outer edge ends in, all round: five over the highest place within twelve columns of
# the edge that a player leaps or climbs to, the ledges of the mill's roof, where his feet are in row 22.
BARRIER_TOP = 27
CLIFF = (9, 14)                 # how far its outer face drops below the meadow
HANGING_EVERY = 22              # blocks of rim between two of the game's hanging rocks under the cliff
OVERLOOK = {"half": 6, "out": 3}    # each side's overlook: half its width, and how far it juts past the rim
TREES_EVERY = 15                # the spacing the meadow's trees, ruins and boulders are tried on
# The four landmarks the avenues end on (hub_landmarks.py draws them), each in a rectangle of level meadow no tree,
# boulder or hill comes into: {side: (half its width along the hub's edge, its first and last row out from it)}.
LANDMARKS = {"N": (9, 2, 17), "E": (9, 4, 21), "S": (18, 4, 17), "W": (18, 1, 23)}
# West of the hub the meadow reaches further out, a headland with room for the windmill's mound and a way round it.
HEADLAND = {"side": "W", "width": 29.0, "flat": 22, "fade": 50, "rim": 3}     # ...and its rim stands `rim` higher
# The middle line of a path that bends round what stands on its axis, as (a, o) of side_cell; the rest run straight.
BENT_PATHS = {"W": ((0, 0), (9, 1.5), (15, 6), (16, 13), (13, 20), (6, 24.5), (0, 26))}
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
# Each side of the hub or a lot: the step along it, the step out of it.
SIDES = {side: ((abs(nz), abs(nx)), (nx, nz)) for side in "NSEW" for nx, nz in [ck.NORMAL[side]]}
OPPOSITE = {"N": "S", "S": "N", "E": "W", "W": "E"}


class Tiles:
    """One drawing written as one compact prefab per tile, so the hub paints only the tiles a chunk reaches: `rects`
    [(name, (x0, z0, x1, z1))], in world cells round the hub's centre, as `put`, `spawn` and `get` take them. `folder`
    is where they go under Prefabs/ZiggfreedCommon/Hub/."""

    def __init__(self, info, rects, folder, below, above):
        self.folder = folder
        self.canvases = [ck.Canvas(info, 0, "%s_%s" % (folder, name), STAMP, below=below, above=above, bounds=rect,
                                   compact=True) for name, rect in rects]
        self.names = [name for name, _ in rects]
        self.rect = tuple(f(r[i] for _, r in rects) for f, i in ((min, 0), (min, 1), (max, 2), (max, 3)))
        self._children = {}
        self.marks = {}

    def mark(self, name, cell, front, box):
        """canvas.Canvas.mark, for a drawing cut into tiles: one mark, whatever tiles its box crosses."""
        if name in self.marks:
            raise ck.DrawError("%s: two marks are named %s" % (self.folder, name))
        self.marks[name] = ck.mark_row(name, cell, front, box, self.rect)

    def of(self, x, z):
        for cv in self.canvases:
            if cv.x0 <= x <= cv.x1 and cv.z0 <= z <= cv.z1:
                return cv
        raise ck.DrawError("%s: no tile holds the cell %s" % (self.folder, (x, z)))

    def put(self, x, y, z, block, rotation=0, over=True):
        return self.of(x, z).put(x, y, z, block, rotation, over)

    def spawn(self, x, y, z, key, turns=0, over=True):
        done = self.of(x, z).spawn(x, y, z, key, turns, over)
        if done:
            self._children[(x, y, z)] = (key, turns & 3)
        return done

    def pour(self, x, y, z, fluid=ck.WATER):
        self.of(x, z).pour(x, y, z, fluid)

    @property
    def name(self):
        return self.folder

    @property
    def fluids(self):
        return {c: f for cv in self.canvases for c, f in cv.fluids.items()}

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


def ring_at(x, z):
    """(d, width, rim) for the column (x, z): how far outside the hub's ground its middle stands (0 on it), how wide
    the meadow and rim run there, and the rim's own width."""
    u, v = x + 0.5, z + 0.5
    dx = max(HUB_LO - u, 0.0, u - (HUB_HI + 1))
    dz = max(HUB_LO - v, 0.0, v - (HUB_HI + 1))
    t = math.atan2(v, u)
    s = 0.5 + 0.25 * math.sin(3 * t + 0.7) + 0.15 * math.sin(7 * t + 2.1) + 0.1 * math.sin(13 * t + 0.4)
    width = RING_WIDTH[0] + (RING_WIDTH[1] - RING_WIDTH[0]) * s
    width += max(0.0, HEADLAND["width"] - width) * on_headland(x, z)
    return math.hypot(dx, dz), width, RIM + (1 if math.sin(5 * t + 1.3) > 0.2 else 0)


def on_headland(x, z):
    """How much of the headland (x, z) has: 1 along its flat middle, 0 past its ends."""
    a, o = side_coords(HEADLAND["side"], x, z)
    if o < 1:
        return 0.0
    return 1 - ease((abs(a + 0.5) - HEADLAND["flat"]) / float(HEADLAND["fade"] - HEADLAND["flat"]))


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


def on_land(x, z):
    """Is the column (x, z) part of the hub's land: its own ground, the meadow, the rim or an overlook?"""
    d, width, _ = ring_at(x, z)
    return d <= width or in_overlook(x, z) is not None


def on_edge(x, z):
    """Is (x, z) one of the land's outermost columns, with a side or a corner on the open sky?"""
    return on_land(x, z) and not all(on_land(x + dx, z + dz) for dx in (-1, 0, 1) for dz in (-1, 0, 1))


def on_path(x, z):
    """Is (x, z) on the path from the hub's edge out to an overlook (four wide, down each side's middle unless
    BENT_PATHS leads it round something)?"""
    for side in SIDES:
        a, o = side_coords(side, x, z)
        if not 1 <= o < overlook_span(side)[0]:
            continue
        line = BENT_PATHS.get(side)
        if line is None:
            if -2 <= a <= 1:
                return True
        elif min(segment_distance(a + 0.5, o, p, q) for p, q in zip(line, line[1:])) <= 2.1:
            return True
    return False


def by_landmark(x, z, margin=0):
    """The side whose landmark's level ground, `margin` wider, holds the column (x, z), or None."""
    for side, (half, o0, o1) in LANDMARKS.items():
        a, o = side_coords(side, x, z)
        if masonry.out(a) < half + margin and max(1, o0 - margin) <= o <= o1 + margin:
            return side
    return None


def meadow_y(x, z):
    """The meadow's turf row at (x, z): 0 by the hub's edge, the paths and the rim, low hills between."""
    d, width, rim = ring_at(x, z)
    e = d - (width - rim)
    if d < 3 or e > -3 or on_path(x, z) or by_landmark(x, z):
        return 0
    if by_landmark(x, z, 2):
        return min(1, int(max(0.0, (salted_noise(x, z, 11, "hills") - 0.45) * 6)))
    return int(min(2.0, max(0.0, (salted_noise(x, z, 11, "hills") - 0.45) * 6)))


def cliff_bottom(x, z):
    """How far below the meadow the rim's outer face drops at (x, z)."""
    return -(CLIFF[0] + int(round((CLIFF[1] - CLIFF[0]) * salted_noise(x, z, 9, "cliff"))))


def ring(tiles):
    """The meadow's ground (turf on low hills, the paths to the overlooks) and the rocky rim round it, solid from the
    meadow's row up so nobody walks in under its cap, its outer face dropping to a cliff."""
    rock = ck.pick(RIM_ROCK, "rim-rock")
    cap = ck.pick(RIM_CAP, "rim-cap")
    rim_plants = ck.pick(RIM_PLANTS, "rim-plants")
    path = ck.pick(PATH, "meadow-path")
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
            top = RIM_TOP[0] + int(round((RIM_TOP[1] - RIM_TOP[0]) * salted_noise(x, z, 7, "rim-top")
                                         + HEADLAND["rim"] * on_headland(x, z)))
            by_overlook = any(in_overlook(x + dx, z + dz) for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
            if e > rim - 1.2 or by_overlook:
                bottom = cliff_bottom(x, z)
            else:
                bottom = 0
            for y in range(bottom, top):
                tiles.put(x, y, z, rock(x, y, z))
            tiles.put(x, top, z, cap(x, top, z))
            b = rim_plants(x, top + 1, z)
            if b and not on_edge(x, z):
                tiles.put(x, top + 1, z, b)


def meadow_plants(tiles, taken):
    """Grass and flowers over the meadow's turf, off the paths and clear of every prefab footprint in `taken`."""
    plants = ck.pick(MEADOW_PLANTS, "meadow-plants")
    roll = ck.pick([(True, 22), (False, 78)], "meadow-roll")
    band = RING_WIDTH[1]
    for z in range(HUB_LO - band, HUB_HI + band + 1):
        for x in range(HUB_LO - band, HUB_HI + band + 1):
            d, width, rim = ring_at(x, z)
            if d <= 0 or d > width - rim or on_path(x, z) or in_overlook(x, z):
                continue
            if any(tx0 - 1 <= x <= tx1 + 1 and tz0 - 1 <= z <= tz1 + 1 for tx0, tz0, tx1, tz1 in taken):
                continue
            h = meadow_y(x, z)
            if tiles.get(x, h, z) != GRASS or tiles.get(x, h + 1, z) is not None:
                continue
            if roll(x, h + 1, z):
                tiles.put(x, h + 1, z, plants(x, h + 1, z))


def overlooks(tiles):
    """At each side's middle the rim opens onto a paved overlook jutting past the cliff, a bench facing the view and
    quartzite corbelling stepping in under it. Its rail is a marble wall under a player's eye, with lantern pillars at its
    corners; he can jump that, so `barrier` closes the air over it. A wall runs along X unturned and keeps the turn it is
    drawn with (the game joins such pieces only when a player places one), so each piece is turned along its own edge."""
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
        bx, bz = side_cell(side, 0, o1 - 2)
        tiles.put(bx, 1, bz, BENCH, ck.facing(side))


def barrier(tiles):
    """An unseen wall on the land's outermost columns, on the rim's cap and on the overlooks' rails, up to BARRIER_TOP:
    a player jumps two blocks and pulls himself up another, so no rim that leaves a view holds him in."""
    band = RING_WIDTH[1] + RIM + OVERLOOK["out"] + 2
    for z in range(HUB_LO - band, HUB_HI + band + 1):
        for x in range(HUB_LO - band, HUB_HI + band + 1):
            if ring_at(x, z)[0] > 0 and on_edge(x, z):
                for y in range(1, BARRIER_TOP + 1):
                    tiles.put(x, y, z, BARRIER, over=False)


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
            jx = x + int(salted_noise(x, z, 3, "prop-jx") * 9) - 4
            jz = z + int(salted_noise(x, z, 3, "prop-jz") * 9) - 4
            d, width, rim = ring_at(jx, jz)
            room = (width - rim) - d
            if d <= 0 or room < 2 or on_path(jx, jz) or in_overlook(jx, jz):
                continue
            roll = salted_noise(jx, jz, 2, "prop-kind")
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
            b = ck.child_bounds(roots, key, turns)
            if not b or not footprint_ok(jx, jz, b, taken):
                continue
            hub_stand(tiles, jx, jz, key, turns, meadow_y(jx, jz))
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
            if d <= 0.5 or d > width - rim - 1 or on_path(cx, cz) or in_overlook(cx, cz) or by_landmark(cx, cz):
                return False
    return True


def islet(tiles, x, z, top, salt):
    """A grassy island floating at (x, z) with its turf at `top`: rock tapering away below, one of the game's beeches
    on it, flowers."""
    r = 5 + int(salted_noise(x, z, 1, salt + "r") * 4)
    rock = ck.pick(RIM_ROCK, salt + "rock")
    plants = ck.pick(MEADOW_PLANTS, salt + "plants")
    for dz in range(-r, r + 1):
        for dx in range(-r, r + 1):
            k = math.hypot(dx, dz) / (r + 0.3)
            k += (salted_noise(x + dx, z + dz, 3, salt + "edge") - 0.5) * 0.25
            if k > 1:
                continue
            depth = 1 + int((1 - k) ** 0.8 * r * 1.5)
            for y in range(top - depth, top):
                tiles.put(x + dx, y, z + dz, DIRT if y >= top - 2 else rock(x + dx, y, z + dz))
            tiles.put(x + dx, top, z + dz, GRASS)
            if abs(dx) + abs(dz) > 4 and ck.pick([(True, 30), (False, 70)], salt)(dx, 0, dz):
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
        b = ck.child_bounds(roots, key, turns)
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
    import hub_landmarks    # here, not above: it draws with this module's palette and land
    hub_landmarks.landmarks(tiles)
    barrier(tiles)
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


def painted_hub(streets, land, concourse, roots):
    """The hub as its painter writes it, for the checks of its lights (`light_problems`): the floor, the land round it, the
    streets and the Concourse, the other lots left as bare floor."""
    out = {(x, 0, z): (STREET, 0, 0, 0) for x in range(HUB_LO, HUB_HI + 1) for z in range(HUB_LO, HUB_HI + 1)}
    lots = [hk.HUB.box(lot) for lot in hk.HUB.lots]
    lot_columns = {(x, z) for x0, z0, x1, z1 in lots for x in range(x0, x1 + 1) for z in range(z0, z1 + 1)}

    def paint(cv, ours, clip=False):
        for c, b in cv.layer(roots, clip, whole=True).items():
            if ours(c):
                if b is None or hk.container(cv.info, b[0]):
                    out.pop(c, None)
                else:
                    out[c] = b

    def in_hub(c):
        return HUB_LO <= c[0] <= HUB_HI and HUB_LO <= c[2] <= HUB_HI

    for cv in land.canvases:
        paint(cv, lambda c: not (in_hub(c) and HUB_Y[0] <= c[1] <= HUB_Y[1]))
    for cv in streets.canvases:
        paint(cv, lambda c: in_hub(c) and (c[0], c[2]) not in lot_columns)
    paint(concourse, in_hub, clip=True)
    return out


def light_problems(canvases, tiles, roots):
    """Each light of the hub that a Use would drop or that would take something down, and each one walled in on every side:
    the hub as one place, then each drawing for an unbuilt lot on a floor of its own."""
    info = canvases["Concourse"][0].info
    hub = painted_hub(tiles[0], tiles[1], canvases["Concourse"][0], roots)
    out = support.problems(info, "the hub", hub) + hk.closed_in(info, "the hub", hub)
    for name, cvs in canvases.items():
        for cv in cvs if name != "Concourse" else ():
            out += hk.light_problems(cv, roots)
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
    problems.extend(ck.child_problems(cv, roots))
    problems.extend(ck.ground_problems(cv, roots))
    problems.extend(hk.spot_problems(own, {prefab_key: cv}, STREET, roots))
    problems.extend(hk.light_problems(cv, roots))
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
    import hub_streets    # here, not above: it draws with this module's palette and pieces
    tiles = [hub_streets.street_tiles(info), surroundings(info)]
    drawn = [cv for cvs in canvases.values() for cv in cvs] + [cv for t in tiles for cv in t.canvases]
    # The clearings first: the checks below read them from their files, as they read every prefab a canvas spawns.
    spawned = sorted({key for cv in drawn for key, _ in cv.children.values()})
    cleared = [clearing(info, roots, key, STAMP) for key in spawned if loose_path(roots, key)]
    put_out([(os.path.join(RESOURCES, "Prefabs", *CLEARINGS.split("."), cv.name + ".prefab.json"), cv)
             for cv in cleared], write)
    ck.forget_prefabs()
    problems = check_spots(canvases, roots)
    problems.extend(hk.placement_problems([RESOURCES], hk.district_files(DISTRICTS)))
    for cv in drawn:
        problems.extend(cv.problems)
    for drawing in [cv for cvs in canvases.values() for cv in cvs] + tiles:
        problems.extend(ck.child_problems(drawing, roots))
    for cv in [cv for cvs in canvases.values() for cv in cvs] + tiles[0].canvases:
        problems.extend(ck.ground_problems(cv, roots))
    for drawing in [cv for cvs in canvases.values() for cv in cvs] + tiles:
        problems.extend(ck.spill_problems(drawing, info, roots))
    problems.extend(light_problems(canvases, tiles, roots))
    missing, notes = gameids.problems(drawn, [RESOURCES], hublots.TEMPLATE, HERE)
    problems.extend(missing)
    for note in notes:
        print(note)
    if problems:
        raise ck.DrawError("\n".join(problems))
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
                ck.put_marks(SPOTS, cv.name, "ZiggfreedCommon.Hub." + name, cv.marks, write)
    for t in tiles:
        if t.marks:
            ck.put_marks(SPOTS, t.folder, "ZiggfreedCommon.Hub.%s.*" % t.folder, t.marks, write)
    if not write:
        print("CLEAN: %d prefabs and their marks match what this script draws" % (len(out) + len(cleared)))
    return canvases, tiles


def put_out(prefabs, write):
    """Write each (path, canvas) whose cells changed, or without `write` stop at the first that is not on disk."""
    for path, cv in prefabs:
        if not write:
            ck.check_written(cv, path)
            continue
        changed = ck.write(cv, path)
        print("%s %s (%d cells, %d prefabs spawned)" % (
            "wrote" if changed else "unchanged", os.path.relpath(path, REPO), len(cv.cells), len(cv.children)))


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--check", action="store_true", help="write nothing; fail when a prefab differs from its drawing")
    args = ap.parse_args(argv)
    try:
        build(write=not args.check)
    except ck.DrawError as e:
        print(str(e), file=sys.stderr)
        return 2
    return 0


if __name__ == "__main__":
    sys.modules["build_hub"] = sys.modules["__main__"]    # one copy, for the modules that import it back
    sys.exit(main())
