"""What stands at the end of each of the hub's four avenues, in the meadow outside its ground: a bell tower in the north,
a beacon in the east, a great gate in the south, a windmill on its mound in the west. One look at an outline tells a
player which way he faces, so no two share one: a steep green spire, a white round tower with a light in its head, two
towers and an arch, a wheel of sails. Temple stone, white marble and a coloured roof make them one family.

build_hub.py calls `landmarks` while it draws the surroundings; run that script, never this one. The ground each
stands on is build_hub's LANDMARKS, and the way round the mound its BENT_PATHS. A player jumps two blocks and pulls
himself up another, so he gets onto the lower ledges, the mound and the mill; build_hub's `barrier` on the land's edge
stands higher than any place near it he reaches, and test_hub_landmarks.py measures that.
"""
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]

import build_hub as bh  # noqa: E402
from buildkit import canvas as ck  # noqa: E402
from buildkit import masonry as ms  # noqa: E402
from buildkit.cliffs import Beds, boulder  # noqa: E402
from buildkit.masonry import out  # noqa: E402
from buildkit.noise import salted_noise  # noqa: E402
from buildkit.shapes import column  # noqa: E402

COPPER = "Metal_Copper"             # the gate's roofs
SLATE = "Rock_Shale_Brick"          # the beacon's
VERDIGRIS = "Rock_Aqua_Cobble"      # the bell tower's, the green of weathered copper
BRONZE, BRONZE_DECO = "Metal_Bronze_Smooth", "Metal_Bronze_Ornate"
BRONZE_POST = "Metal_Bronze_Pipe_Large"
BEAM = "Wood_Hardwood_Planks"
FIRE = "Rock_Crystal_Yellow_Block"  # the warm light every landmark carries at its top
PALE_FIRE = "Rock_Crystal_White_Block"      # in the beacon's way
HUNG = 8                            # the turn that hangs a block upside down
CEILING_LANTERN = "Furniture_Temple_Light_Lantern_Ceiling"
LIGHTS = {FIRE, PALE_FIRE, CEILING_LANTERN, bh.LANTERN, bh.BRAZIER}
QUARTZ_STAIRS, MARBLE_STAIRS = "Rock_Quartzite_Brick_Stairs", "Rock_Marble_Brick_Stairs"
CHALK_ROUGH = "Rock_Chalk_Brick"
WINDMILL = "Orbis.NPC.Enkindled.Windmills.Windmills_002"

ROUGH = "Rock_Stone_Cobble"         # the grey field stone every landmark's foot stands in
ROUGH_STAIRS = "Rock_Stone_Cobble_Stairs"
GROUND = {bh.GRASS, bh.DIRT, ROUGH, "Soil_Pathway", "Soil_Gravel", bh.QUARTZ_COBBLE, bh.QUARTZ_SMOOTH, bh.QUARTZ,
          bh.MARBLE_BRICK, bh.STONE, "Rock_Quartzite", "Rock_Calcite"}      # what a lamp post may stand on
DOOR_WOOD, DOOR_IRON = "Wood_Hardwood_Planks", "Wood_Hardwood_Decorative"
FOOT_STONE = ms.mottled("landmark-foot", [(ROUGH, 6), ("Rock_Stone_Brick", 3), ("Rock_Stone_Cobble_Mossy", 2)], 2)
WALL_STONE = ms.mottled("landmark-wall", [(bh.QUARTZ, 9), (bh.QUARTZ_SMOOTH, 4), (bh.QUARTZ_COBBLE, 2)], 3)
WHITE_STONE = ms.mottled("landmark-white", [(bh.CHALK, 6), (bh.MARBLE, 5), (CHALK_ROUGH, 2)], 3)

# The columns each landmark on a level foot stands in, (x0, z0, x1, z1): what the rim drew there makes way for it, and
# nowhere else does a landmark change the rim (test_hub_landmarks.py).
LEVELLED = {"N": (-8, -138, 7, -123), "E": (125, -8, 140, 7), "S": (-17, 124, 16, 135)}


def landmarks(tiles):
    bell_tower(tiles, 0, -130)
    beacon(tiles, 133, 0)
    great_gate(tiles, 0, 130)
    windmill(tiles, -133, 0)
    way_lights(tiles)


# ---------------------------------------------------------------------------------------------------------------
# Shared parts


def ground(tiles, side, block):
    """Level, empty ground under a landmark: what the rim drew there taken away, stone below for it to stand on."""
    x0, z0, x1, z1 = LEVELLED[side]
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            cells = tiles.of(x, z).cells
            for y in range(1, 14):
                cells.pop((x, y, z), None)
            for y in range(-4, 0):
                tiles.put(x, y, z, bh.STONE)
            tiles.put(x, 0, z, ms.of(block, x, 0, z))


def paved(axis, cx, cz, lit=False):
    """The floor of a way through a landmark: worn stone down the middle, a marble line either side, `lit` by a crystal in
    it every fifth block where the way is wide enough to leave it open."""
    worn = ck.pick([(bh.QUARTZ_SMOOTH, 5), (bh.QUARTZ_COBBLE, 3), (bh.QUARTZ, 2)], "landmark-floor")

    def at(x, y, z):
        i = out((x - cx) if axis == "z" else (z - cz))
        if i == 2:
            return FIRE if lit and ((z - cz) if axis == "z" else (x - cx)) % 5 == 2 else bh.MARBLE_BRICK
        return worn(x, 0, z) if i < 2 else bh.GRASS
    return at


def porch(tiles, cx, cz, axis, near, far, way, posts=(True, True)):
    """A gabled porch either end of a way through a tower's foot, from `near` cells out to `far`: marble round the
    opening, stone behind it, a small roof. `axis` is the way's; `posts` says whether a brazier stands either side of the
    porch at the way's low end and at its high one."""
    sides = {"z": ("E", "W"), "x": ("S", "N")}[axis]

    def put(d, y, k, block, side=None):
        x, z = (cx + d, cz + k) if axis == "z" else (cx + k, cz + d)
        tiles.put(x, y, z, block, ck.facing(side) if side else 0)
    for k in list(range(near, far + 1)) + list(range(-far - 1, -near)):
        face = out(k) == far
        for d in range(-5, 5):
            i, side = out(d), sides[0] if d >= 0 else sides[1]
            for y in range(1, 11 - i):
                if way.open(d, y) or i == 4 and y != 6:
                    continue
                last = y == 10 - i
                if last:
                    put(d, y, k, "Rock_Marble_Brick_Roof", side)
                elif i < 4:
                    ringed = way.ring(d, y)
                    put(d, y, k, bh.MARBLE_BRICK if face and ringed else (FOOT_STONE if y <= 2 else WALL_STONE)(
                        cx + d, y, cz + k))
        if face:
            for y in range(1, 5):
                put(3, y, k, bh.QUARTZ_PILLAR if y > 1 else bh.QUARTZ_PILLAR_BASE)
                put(-4, y, k, bh.QUARTZ_PILLAR if y > 1 else bh.QUARTZ_PILLAR_BASE)
            for d in (0, -1):
                x, z = (cx + d, cz + k) if axis == "z" else (cx + k, cz + d)
                tiles.put(x, 8, z, bh.WINDOW_PANE, 0 if axis == "z" else 1)
            for d in (5, -6) if posts[k > 0] else ():       # a brazier either side of the way in, on a post of its own
                put(d, 1, k, bh.QUARTZ_PILLAR_BASE)
                put(d, 2, k, bh.MARBLE_ORNATE)
                put(d, 3, k, bh.BRAZIER)


def hollow_way(tiles, cx, cz, axis, half, way, top):
    """The solid mass round a way through a tower's foot, up to the row `top`, two lamps hung in its vault and
    crystals in its walls."""
    def through(dx, y, dz):
        return way.open(dx if axis == "z" else dz, y)
    for y in range(1, top + 1):
        ms.plate(tiles, cx, cz, half - 1, y, WALL_STONE, keep=through)
    hang_lamps(tiles, cx, cz, axis, way)
    wall_lights(tiles, cx, cz, axis, way, (-3, 2))
    return through


def hang_lamps(tiles, cx, cz, axis, way):
    """Two pairs of lamps under the vault of a way through a foot, one lamp by either wall, so they hang even about its
    middle."""
    for k in (-2, 1):
        for d in (way.half - 1, -way.half):
            x, z = (cx + d, cz + k) if axis == "z" else (cx + k, cz + d)
            tiles.put(x, way.top(d), z, CEILING_LANTERN)


def wall_lights(tiles, cx, cz, axis, way, places, rows=((2, bh.QUARTZ_DECO), (3, FIRE))):
    """A light in either wall of a way through a foot at each of `places` along it: `rows` [(row, block)], a crystal at a
    man's height over a carved stone."""
    for k in places:
        for d in (way.half, -way.half - 1):
            for y, block in rows:
                tiles.put(*((cx + d, y, cz + k) if axis == "z" else (cx + k, y, cz + d)), block)


def recess(tiles, cx, cz, side, half, way, kind):
    """What a tower's arched recess holds (masonry.recesses cut it): a "door" up two steps, a stone "seat" between two
    pots, or a "bed" of flowers under a bronze plate, the last two lit from the arch's head. A marble arch round it, a light on the plinth either side."""
    def put(d, y, k, block, front=None):
        tiles.put(*cell(cx, cz, side, d, y, k), block, ck.facing(front) if front else 0)
    for d in range(-way.half - 1, way.half + 1):
        for y in range(1, way.top(0) + 2):
            if way.ring(d, y):
                put(d, y, half, bh.MARBLE_BRICK)
        if out(d) == way.half:
            put(d, 1, half + 1, bh.QUARTZ_DECO)
            put(d, 2, half + 1, bh.MARBLE_ORNATE)
            put(d, 3, half + 1, bh.BRAZIER)
    inside = range(-way.half, way.half)
    for d in inside:
        for y in range(1, way.top(d) + 1):
            put(d, y, half - 1, FIRE if kind != "door" and out(d) == 0 and y == way.top(0) - 1 else bh.CHALK)
        for k in (half + 2, half + 3) if kind != "bed" else ():
            x, y, z = cell(cx, cz, side, d, 0, k)
            if tiles.get(x, y, z) == bh.GRASS:
                tiles.put(x, y, z, bh.QUARTZ_COBBLE)
    if kind == "door":
        for d in inside:
            put(d, 1, half, bh.QUARTZ_SMOOTH)
            put(d, 1, half + 1, QUARTZ_STAIRS, side)
            for y in range(2, way.top(d) + 1):
                put(d, y, half - 1, DOOR_IRON if y == 3 else DOOR_WOOD)
    elif kind == "seat":
        put(0 if side in "SW" else -1, 1, half, bh.BENCH, side)
        for d in (-way.half, way.half - 1):
            put(d, 1, half + 1, bh.TEMPLE_POT)
    else:
        growing = ck.pick([("Plant_Bush", 2), ("Plant_Flower_Tall_Blue", 2), ("Plant_Fern", 1)], "recess")
        for d in inside:
            put(d, 1, half, bh.GRASS)
            put(d, 1, half + 1, bh.QUARTZ_HALF)
            put(d, 2, half, growing(cx + d, ord(side), cz))
        for d in (-1, 0):
            for y in range(2, way.top(0) - 1):
                put(d, y, half - 1, BRONZE_DECO)


def corner_lights(tiles, cx, cz, half):
    """A brazier on each corner of a square tower's plinth, in the nook between its two buttresses, but for a corner the
    ground outside closes in."""
    for dx in (half + 1, -half - 2):
        for dz in (half + 1, -half - 2):
            if all(tiles.get(cx + dx + a, 3, cz + dz + b) for a, b in ck.NORMAL.values()):
                continue
            tiles.put(cx + dx, 3, cz + dz, bh.BRAZIER)


def ivy(tiles, cx, cz, half, corner, high, salt, reach=5):
    """A climbing plant up one corner of a tower whose shaft is `half` out, `corner` the two sides that meet there ("SE"):
    strands over whatever stands furthest out, `reach` along the first side and two along the other, `high` rows at the
    corner, wall between them, thick at the root and thin at the tip, a cell clear of every light."""
    leaves = ck.pick([(bh.LEAVES, 3), (bh.BEECH_LEAVES, 2)], salt)
    for n, side in enumerate(corner):
        ahead = sum(ck.NORMAL[corner[1 - n]]) > 0       # the corner lies on the plus side along this face
        for a in range(2 if n else reach):
            d = half + 1 - a if ahead else -half - 2 + a
            top = int(high if a == n == 0 else high * (0.35 + 0.4 * salted_noise(a, n, 1, salt)))
            for y in range(1, top + 1):
                if (y > 1 or a % 2) and salted_noise(a + 9 * n, y, 1, salt + "/gap") < 0.12 + (0.2 + 0.25 * (a % 2)) * y / top:
                    continue
                k = next((k for k in range(half + 2, half - 2, -1) if tiles.get(*cell(cx, cz, side, d, y, k))), None)
                if k is None:
                    continue
                deep = y <= top * 0.4 and salted_noise(a, y + 20 * n, 1, salt + "/deep") > 0.6
                for out_ in (1, 2) if deep else (1,):
                    c = cell(cx, cz, side, d, y, k + out_)
                    if not near_light(tiles, *c):
                        tiles.put(*c, leaves(d, y, k), over=False)


def near_light(tiles, x, y, z):
    """Is a light in the cell (x, y, z) or in one that touches it, by a corner too?"""
    return any(tiles.get(a, b, c) in LIGHTS for a in (x - 1, x, x + 1) for c in (z - 1, z, z + 1) for b in (y - 1, y, y + 1)
               if not (bh.HUB_LO <= a <= bh.HUB_HI and bh.HUB_LO <= c <= bh.HUB_HI))     # its ground is no tile's


def cell(cx, cz, side, d, y, k):
    """masonry.on_face with its row."""
    x, z = ms.on_face(cx, cz, side, d, k)
    return x, y, z


def overgrown(tiles, x0, z0, x1, z1, salt):
    """What gathers on the grass against a foot: rubble, moss and bushes in groups, bare grass between them."""
    kinds = ((0.36, [("Rubble_Stone_Mossy", 3), ("Rubble_Quartzite_Medium", 2), (bh.MOSS_RUG, 2)]),
             (0.6, [(None, 1)]),
             (1.01, [("Plant_Bush", 1), ("Plant_Fern", 3), (bh.MOSS_RUG, 3)]))
    picks = [(top, ck.pick(options, salt + str(n))) for n, (top, options) in enumerate(kinds)]
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            if tiles.get(x, 0, z) != bh.GRASS or tiles.get(x, 1, z) or salted_noise(x, z, 1, salt + "/roll") > 0.72:
                continue
            plant = next(p for top, p in picks if salted_noise(x, z, 4, salt) <= top)(x, 1, z)
            if plant:
                tiles.put(x, 1, z, plant)


def lamp(tiles, x, z, stone=bh.QUARTZ_DECO, light=bh.LANTERN):
    """A low stone post with a light on it for the side of a way, on the open ground (x, z) has: ground under solid blocks,
    such as the rim's, is refused."""
    y = next((y for y in range(MOUND, -1, -1) if tiles.get(x, y, z) in GROUND), None)
    info = tiles.of(x, z).info
    over = [r for r in range(y + 1, y + 12) if tiles.get(x, r, z) and info.get(tiles.get(x, r, z)).full] \
        if y is not None else [None]
    if over:
        raise ck.DrawError("no open ground for a lamp at %s" % ((x, z),))
    tiles.put(x, y + 1, z, stone)
    tiles.put(x, y + 2, z, light)


# Lamps on the grass round a landmark, out of the reach of the lights on its foot, as (a, o) of build_hub.side_cell: behind
# the bell tower and the beacon, and either side of the beacon's portico.
FOOT_LAMPS = {"N": ((8, 16),), "E": ((8, 18), (-9, 17), (7, 5), (-8, 5))}


def way_lights(tiles):
    """The light of the ways out: a lamp either side of each straight path where it leaves the hub and two crystals between
    them, and crystals let into the paving of every overlook."""
    for side in bh.SIDES:
        o0, o1 = bh.overlook_span(side)
        if side not in bh.BENT_PATHS:
            for a in (2, -3):
                lamp(tiles, *bh.side_cell(side, a, 2))
            for a in (0, -1):
                x, z = bh.side_cell(side, a, 1)
                tiles.put(x, 0, z, FIRE)
            for a, o in FOOT_LAMPS.get(side, ()):
                lamp(tiles, *bh.side_cell(side, a, o), light=bh.BRAZIER)
        for a in (3, -4):
            for o in range(o1 - 3, max(o0 - 1, bh.LANDMARKS[side][2]), -4):
                x, z = bh.side_cell(side, a, o)
                tiles.put(x, 0, z, FIRE)


def slit(tiles, cx, cz, half, y, tall, faces="SNEW", lit=False):
    """A pair of windows in the middle of each of `faces` of a square tower, a marble sill and head to them; `lit` puts a
    crystal behind every pane, inside the hollow shaft."""
    for d in range(-2, 2):
        for row in range(y - 1, y + tall + 1):
            inner = out(d) == 0
            if not inner and row in (y - 1, y + tall):
                continue
            block = bh.WINDOW_PANE if inner and y <= row < y + tall else bh.MARBLE_BRICK
            for face in faces:
                x, z = ms.on_face(cx, cz, face, d, half - 1)
                tiles.put(x, row, z, block, 1 if block == bh.WINDOW_PANE and face in "EW" else 0)
                if lit and block == bh.WINDOW_PANE:
                    tiles.put(*cell(cx, cz, face, d, row, half - 2), FIRE)


# ---------------------------------------------------------------------------------------------------------------
# North: the bell tower


# The footpath round the tower's foot to the overlook, (d, k) from its middle: down its side and in behind its back porch,
# the same on the other side.
ROUND_TOWER = tuple((7, k) for k in range(-8, 0)) + ((6, -8), (5, -8), (4, -8), (3, -8))


def bell_tower(tiles, cx, cz):
    """Close to seventy tall, so its belfry and spire stand over the Great Hall's roof from the plaza: a stone shaft in two stages
    on a battered foot, lit windows and a golden sun on each face, an open belfry with its bell under a glowing ceiling, a
    steep green spire. The path to the overlook goes through its foot, and a footpath round it on either side."""
    ground(tiles, "N", paved("z", cx, cz))
    trodden = ck.pick(bh.PATH, "bell-round")
    for x, z in [(cx + side, cz + k) for d, k in ROUND_TOWER for side in (d, bh.m(d))]:
        tiles.put(x, 0, z, trodden(x, 0, z))
    way = ms.Archway(2, 4, 2)
    through = hollow_way(tiles, cx, cz, "z", 5, way, 8)
    ms.shaft(tiles, cx, cz, 5, 1, 24, WALL_STONE, keep=through)
    # the lower stage: corner piers, a band half way, one tall window a face
    for y in range(1, 24):
        for sx in (5, -6):
            for sz in (5, -6):
                for x, z in ((sx, sz), (sx - (1 if sx > 0 else -1), sz), (sx, sz - (1 if sz > 0 else -1))):
                    tiles.put(cx + x, y, cz + z, bh.MARBLE_BRICK if y in (14, 23) else bh.QUARTZ_PILLAR)
    ms.plate(tiles, cx, cz, 5, 14, bh.MARBLE_BRICK, inner=4)
    slit(tiles, cx, cz, 5, 16, 5, lit=True)
    slit(tiles, cx, cz, 5, 12, 1, lit=True)
    # the ground storey: buttressed, a seat in the arch of its east face and flowers in the west one's, ivy up a corner
    niche = ms.Archway(2, 4, 2)
    cut = ms.recesses(5, "EW", niche)
    ms.storey(tiles, cx, cz, 5, 1, 9, FOOT_STONE, WALL_STONE, bh.MARBLE_BRICK, (ROUGH_STAIRS, MARBLE_STAIRS),
              keep=lambda dx, y, dz: through(dx, y, dz) or cut(dx, y, dz))
    recess(tiles, cx, cz, "E", 5, niche, "seat")
    recess(tiles, cx, cz, "W", 5, niche, "bed")
    porch(tiles, cx, cz, "z", 5, 7, way, posts=(False, True))       # the footpaths come round where its back pair would stand
    wall_lights(tiles, cx, cz, "z", way, (-7, 6))
    corner_lights(tiles, cx, cz, 5)
    ivy(tiles, cx, cz, 5, "ES", 10, "ivy-bell")
    overgrown(tiles, cx - 9, cz - 9, cx + 8, cz + 8, "foot-bell")
    ms.sloped(tiles, cx, cz, 6, 24, MARBLE_STAIRS, bh.MARBLE_HALF)
    # the upper stage, plainer and paler, a window and a sun on each face
    ms.shaft(tiles, cx, cz, 5, 25, 45, lambda x, y, z: bh.QUARTZ_PILLAR if out(x - cx) == out(z - cz) == 4
             else WALL_STONE(x, y, z))
    ms.plate(tiles, cx, cz, 5, 44, bh.QUARTZ_DECO, inner=4)
    slit(tiles, cx, cz, 5, 28, 4, lit=True)
    for dx, dy in sorted(ms.disc(3.0)):
        r = math.hypot(dx + 0.5, dy + 0.5)
        block = BRONZE_DECO if r > 2 else bh.CHALK if r > 1 else FIRE
        for x, z in ((cx + dx, cz + 5), (cx + dx, cz - 6), (cx + 5, cz + dx), (cx - 6, cz + dx)):
            tiles.put(x, 37 + dy, z, block)
    ms.plate(tiles, cx, cz, 6, 45, bh.MARBLE_BRICK, inner=5)
    ms.plate(tiles, cx, cz, 7, 46, bh.MARBLE_ORNATE)
    # the belfry: four stone corners, a round arch a side, a rail between them
    arch = ms.Archway(3, 52, 2)
    for y in range(47, 56):
        for dx, dz, side in ms.edge(5):
            d = dx if side in ("N", "S") else dz
            if side and arch.open(d, y):
                if y == 47:
                    tiles.put(cx + dx, y, cz + dz, bh.MARBLE_WALL, 0 if side in ("N", "S") else 1)
                continue
            tiles.put(cx + dx, y, cz + dz, bh.MARBLE_BRICK if side and arch.ring(d, y) else bh.QUARTZ_PILLAR
                      if side is None else bh.QUARTZ)
    for sx in (5, -6):
        for sz in (5, -6):
            tiles.put(cx + sx, 47, cz + sz, bh.MARBLE_ORNATE)
            tiles.put(cx + sx, 48, cz + sz, bh.LANTERN)
    # its ceiling: beams round the bell's own, crystals between them, seen from the plaza through the arches
    ms.plate(tiles, cx, cz, 4, 55, lambda x, y, z: FIRE if out(x - cx) % 2 and out(z - cz) % 2 else BEAM)
    for z in (cz - 1, cz):
        for x in range(cx - 4, cx + 4):
            tiles.put(x, 55, z, BEAM)
    ms.bell(tiles, cx, cz, 54, BRONZE, BRONZE_DECO, "Metal_Bronze_Half", bh.IRON)
    for dx, dz in ((3, 3), (-4, 3), (3, -4), (-4, -4)):
        tiles.put(cx + dx, 47, cz + dz, FIRE)
    ms.plate(tiles, cx, cz, 6, 56, bh.MARBLE_BRICK)
    ms.sloped(tiles, cx, cz, 6, 57, VERDIGRIS + "_Roof", VERDIGRIS)
    for sx in (5, -6):                      # a fire on each corner of its eaves lights the spire
        for sz in (5, -6):
            tiles.put(cx + sx, 58, cz + sz, bh.BRAZIER)
    top = ms.hip_roof(tiles, cx, cz, 5, 57, VERDIGRIS + "_Roof_Steep", VERDIGRIS)
    ms.plate(tiles, cx, cz, 1, top, BRONZE)
    tiles.put(cx, top + 1, cz, FIRE)
    tiles.mark("Landmark_Bell_Tower", (cx, 1, cz + 8), "S", ((cx - 6, 1, cz - 6), (cx + 5, top, cz + 5)))


# ---------------------------------------------------------------------------------------------------------------
# East: the beacon


def portico(tiles, cx, cz):
    """The beacon's porch, the same at either end of the way through it: two pairs of white columns under a level beam and a
    lean-to of slate, a lamp hung between the columns of each pair, the round wall behind."""
    for k in (6, 7, -7, -8):
        face, front = out(k) == 7, "E" if k > 0 else "W"
        x = cx + k
        for d in range(-5, 5):
            z = cz + d
            if face and out(d) in (2, 4):
                tiles.put(x, 1, z, bh.MARBLE_PILLAR_BASE)
                column(tiles, x, z, 2, 5, bh.MARBLE_PILLAR)
            elif face and out(d) == 3:
                tiles.put(x, 5, z, CEILING_LANTERN)
            tiles.put(x, 6, z, bh.MARBLE_ORNATE if out(d) in (2, 4) else bh.MARBLE_BRICK)
            tiles.put(x, 7 if face else 8, z, SLATE + "_Roof", ck.facing(front))
            if not face:
                tiles.put(x, 7, z, SLATE)


def beacon(tiles, cx, cz):
    """A white round tower that narrows as it rises, two stone bands round it, lit windows climbing it, a gallery, and a
    great crystal alight between bronze posts under a small slate cap. The path goes through its foot: a square white way
    behind a portico, lit by pale crystals in bronze."""
    ground(tiles, "E", paved("x", cx, cz))
    way = ms.Archway(2, 5, 0)

    def through(dx, y, dz):
        return way.open(dz, y)

    seat = ms.Archway(2, 3, 2)
    cut = ms.recesses(5, "NS", seat)

    def radius(y):
        return 7.3 if y <= 2 or y == 7 else 6.5 if y < 7 else 5.9 - 2.0 * ((y - 5) / 19.0) ** 0.8
    for y in range(1, 9):
        for dx, dz in sorted(ms.disc(5.4)):
            if not through(dx, y, dz):
                tiles.put(cx + dx, y, cz + dz, WHITE_STONE(cx + dx, y, cz + dz))
    ms.drum(tiles, cx, cz, 1, 24, radius, lambda x, y, z: FOOT_STONE(x, y, z) if y <= 2 else
            WALL_STONE(x, y, z) if y < 7 else bh.MARBLE_BRICK if y == 7 else bh.QUARTZ_DECO if y in (12, 19) else
            bh.QUARTZ if y in (13, 20) else WHITE_STONE(x, y, z),
            keep=lambda dx, y, dz: through(dx, y, dz) or cut(dx, y, dz))
    for dx in (4, -5):                      # a stepped buttress on each diagonal, a lantern on its foot
        for dz in (4, -5):
            sx, sz = (1 if dx > 0 else -1), (1 if dz > 0 else -1)
            for x, z, top in ((dx + sx, dz, 5), (dx, dz + sz, 5), (dx + sx, dz + sz, 3)):
                column(tiles, cx + x, cz + z, 1, top - 1, ROUGH)
                tiles.put(cx + x, top, cz + z, bh.MARBLE_ORNATE)
            tiles.put(cx + dx + sx, 4, cz + dz + sz, bh.BRAZIER)
    for side, kind in (("N", "bed"), ("S", "seat")):
        for d in range(-3, 3):
            for k in (4, 5):
                if k == 4 or out(d) == 2:
                    x, z = ms.on_face(cx, cz, side, d, k)
                    column(tiles, x, z, 1, 6, bh.QUARTZ)
        recess(tiles, cx, cz, side, 5, seat, kind)
    hang_lamps(tiles, cx, cz, "x", way)
    portico(tiles, cx, cz)
    wall_lights(tiles, cx, cz, "x", way, (-5, -1, 0, 4), ((1, BRONZE_DECO), (2, PALE_FIRE), (3, PALE_FIRE), (4, BRONZE_DECO)))
    ivy(tiles, cx, cz, 4, "SW", 8, "ivy-beacon")
    overgrown(tiles, cx - 9, cz - 9, cx + 8, cz + 8, "foot-beacon")
    # windows climbing round it, as its stair would
    for y, side in ((10, "S"), (12, "W"), (14, "N"), (16, "E"), (18, "S"), (21, "W")):
        k = max(d for d, e in ms.disc(radius(y)) if e == 0) if side in "ES" else \
            -min(d for d, e in ms.disc(radius(y)) if e == 0)
        for d in (0, -1):
            x, z = {"S": (cx + d, cz + k), "N": (cx + d, cz - k), "E": (cx + k, cz + d), "W": (cx - k, cz + d)}[side]
            for row in (y, y + 1):
                tiles.put(x, row, z, bh.WINDOW_PANE, 0 if side in "NS" else 1)
                tiles.put(*cell(cx, cz, side, d, row, (k if side in "ES" else k - 1) - 1), FIRE)
    # the gallery
    for dx, dz in sorted(ms.disc(4.6)):
        tiles.put(cx + dx, 24, cz + dz, bh.MARBLE_BRICK)
    held = ms.disc(5.7)
    for dx, dz in sorted(held):
        tiles.put(cx + dx, 25, cz + dz, bh.MARBLE_ORNATE)
        rim = [s for s, (a, b) in ck.NORMAL.items() if (dx + a, dz + b) not in held]
        if rim:
            tiles.put(cx + dx, 26, cz + dz, bh.BRONZE_FENCE if len(rim) == 1 else bh.MARBLE_ORNATE,
                      0 if len(rim) > 1 or rim[0] in "NS" else 1)
    # the light: a crystal cut to a point at both ends, eight posts, a slate cap
    for y, r in ((26, 1.6), (27, 2.3), (28, 2.3), (29, 2.3), (30, 1.6), (31, 0.8)):
        for dx, dz in sorted(ms.disc(r)):
            tiles.put(cx + dx, y, cz + dz, FIRE)
    for dx in range(-4, 4):
        for dz in range(-4, 4):
            if sorted((out(dx), out(dz))) == [1, 3]:
                column(tiles, cx + dx, cz + dz, 26, 32, BRONZE_POST)
    ring = ms.disc(4.3)
    for dx, dz in sorted(ring - ms.disc(2.4)):
        tiles.put(cx + dx, 33, cz + dz, bh.MARBLE_BRICK)
    top = ms.cone(tiles, cx, cz, 34, (4.8, 3.9, 3.0, 1.6, 0.8), SLATE)
    tiles.put(cx, top, cz, BRONZE_DECO)
    tiles.mark("Landmark_Beacon", (cx - 8, 1, cz), "W", ((cx - 6, 1, cz - 6), (cx + 5, top, cz + 5)))


# ---------------------------------------------------------------------------------------------------------------
# South: the great gate


def great_gate(tiles, cx, cz):
    """Two stout towers under low copper roofs and one wide arch between them, a walk with battlements over it, red
    cloth down each tower on both faces. The path runs under the arch."""
    way = ms.Archway(6, 7, 5)
    ground(tiles, "S", paved("z", cx, cz, lit=True))
    for side, tx in (("West", cx - 11), ("East", cx + 11)):
        for y in range(1, 3):
            ms.plate(tiles, tx, cz, 4, y, bh.STONE)
        ms.shaft(tiles, tx, cz, 4, 1, 21, WALL_STONE, lambda x, y, z: bh.MARBLE_BRICK if y in (12, 20) else
                 bh.QUARTZ_PILLAR_BASE if y == 5 else bh.QUARTZ_PILLAR)
        door, outer, inner = (ms.Archway(2, 2, 2),) + (("W", "E") if tx < cx else ("E", "W"))
        ms.storey(tiles, tx, cz, 4, 1, 5, FOOT_STONE, WALL_STONE, bh.MARBLE_BRICK, (ROUGH_STAIRS, MARBLE_STAIRS),
                  keep=ms.recesses(4, "NEW", door))      # its south face looks on the rim
        recess(tiles, tx, cz, "N", 4, door, "door")
        recess(tiles, tx, cz, outer, 4, door, "bed")
        recess(tiles, tx, cz, inner, 4, door, "bed")
        corner_lights(tiles, tx, cz, 4)
        ms.plate(tiles, tx, cz, 4, 12, bh.MARBLE_BRICK, inner=3)
        slit(tiles, tx, cz, 4, 14, 4)
        slit(tiles, tx, cz, 4, 8, 2, outer)
        ms.plate(tiles, tx, cz, 5, 21, bh.MARBLE_BRICK, inner=3)
        ms.plate(tiles, tx, cz, 6, 22, bh.MARBLE_ORNATE)
        for dx, dz, turn in ms.edge(6):
            if turn is None or out(dx if turn in "NS" else dz) in (0, 3):
                tiles.put(tx + dx, 23, cz + dz, bh.MARBLE_BRICK)
                # A corner over the rim carries a whole glowing block, never a lantern: the hub's unseen wall runs up
                # through one of them, and a lantern leaves a gap in it.
                light = FIRE if dz > 0 else bh.LANTERN
                tiles.put(tx + dx, 24, cz + dz, light if turn is None else bh.MARBLE_HALF)
            else:
                tiles.put(tx + dx, 23, cz + dz, bh.MARBLE_HALF)
        for y in (23, 24, 25):
            ms.plate(tiles, tx, cz, 3, y, lambda x, y, z: FIRE if y == 24 and 1 in (out(x - tx), out(z - cz))
                     and out(x - tx) != out(z - cz) or y == 24 and 0 in (out(x - tx), out(z - cz)) else bh.QUARTZ,
                     inner=2)
        ms.sloped(tiles, tx, cz, 4, 26, COPPER + "_Roof", COPPER + "_Smooth")
        ms.plate(tiles, tx, cz, 3, 26, bh.QUARTZ)
        top = ms.hip_roof(tiles, tx, cz, 3, 27, COPPER + "_Roof", COPPER + "_Smooth", rise=1)
        ms.plate(tiles, tx, cz, 1, top, BRONZE)
        tiles.put(tx, top + 1, cz, FIRE)
        for z, front in ((cz - 5, "N"), (cz + 4, "S")):
            bh.drape(tiles, "x", z, tx - 2, tx + 1, 6, 19, "Red")
            tiles.mark("Landmark_Gate_Cloth_%s_%s" % (side, front), (tx, 1, z), front, ((tx - 2, 6, z), (tx + 1, 19, z)))
    ivy(tiles, cx - 11, cz, 4, "WS", 9, "ivy-gate-w")
    ivy(tiles, cx + 11, cz, 4, "EN", 11, "ivy-gate-e")
    overgrown(tiles, cx - 17, cz - 7, cx + 16, cz + 5, "foot-gate")
    # the arch, three deep, its face a band of marble, and the walk over it
    for z in range(cz - 2, cz + 2):
        face = out(z - cz) == 1
        for x in range(cx - 7, cx + 7):
            d = x - cx
            for y in range(1, 18):
                if way.open(d, y) or out(d) == 6 and y < 5:
                    continue
                tiles.put(x, y, z, bh.MARBLE_BRICK if way.ring(d, y) or y == 17 else WALL_STONE(x, y, z)
                          if not face or y > 15 else bh.QUARTZ_SMOOTH)
            tiles.put(x, 18, z, bh.MARBLE_ORNATE)
            if face:
                tiles.put(x, 19, z, bh.MARBLE_BRICK if out(d) % 2 == 0 else bh.MARBLE_HALF)
    for d in (0, -1):
        for z in (cz - 3, cz + 2):
            for y, b in ((13, bh.MARBLE_DECO), (14, bh.GREEN_LIGHT), (15, bh.MARBLE_DECO)):
                tiles.put(cx + d, y, z, b)
    for d in (3, -4):
        tiles.put(cx + d, way.top(d), cz, CEILING_LANTERN)
    tiles.mark("Landmark_Great_Gate", (cx, 1, cz - 3), "N", ((cx - 16, 1, cz - 5), (cx + 15, 30, cz + 4)))


# ---------------------------------------------------------------------------------------------------------------
# West: the windmill


MOUND = 6           # rows from the meadow to the mill's ground
MOUND_TOP = (7.7, 9.5)      # half the mound's top along the avenue's axis and across it, its middle one off the mill's
SLOPE = (1.6, 7.4)          # how far the mound runs out from its top on its steep side, bare rock, and on its gentle one
GENTLE = (0.66, -0.75)      # the way the gentle side faces: north-east, to the avenue
# The path up the mound, (x, z, rows over the meadow) from the mill's middle: off the avenue, up round the gentle side.
CLIMB = ((12.5, 0.0, 0.0), (10.0, -5.0, 1.5), (6.2, -11.3, 3.75), (2.2, -11.2, 5.0), (1.2, -8.2, 6.0))
CLIMB_HALF = 1.45           # half the path's width
# The way round the mound begins on open ground, the hill cut back from it behind a wall: its paving's columns (x) and
# rows (z), the marble edge its outermost columns, a column of grass between it and the wall that holds the hill up.
WAYSIDE = ((-126, -122), (2, 7))
CUT = (-127, -1, 9)         # the hill's wall stands west of this column from row to row, its piers in it
PIER = (-1, 1)              # the rows of the pier before the mill's own footing; south of it the wall is a column deep
# Fallen rock at the foot of the drop and by the path, (x, z, least and most blocks) from the mill's middle.
BOULDERS = ((5, 11, (3, 5)), (-6, -15, (3, 5)), (-4, -16, (1, 2)), (4, -15, (2, 4)))
RAIL = range(-4, 5)
# Lamps by the path up, on the top and round the hill's far foot, from the mill's middle; then those by the way round it.
CLIMB_LAMPS = ((12, -7), (8, -3), (3, -8), (-6, -6), (-8, 4), (-4, 10), (-8, -13), (-3, -16), (5, -17), (12, -17), (0, 13))
PATH_LAMPS = ((-127, 2), (-121, 4), (-122, 15), (-128, 19), (-142, 16), (-145, 8))
WAYSTONE = (-128, 5)        # in the niche of the hill's wall
SAIL = 9            # how far each new sail's spar runs out from the axle, a cell across and a cell up at a time
AXLE = (6, 10)      # the game's axle, seen from the mill's middle: the last cell it reaches, its row over the ground
MILL_WOOD, MILL_POST = "Wood_Deadwood_Planks", "Wood_Fir_Trunk"     # the timber the game built the mill of


def windmill(tiles, cx, cz):
    """The game's own windmill on a hill: turf on the gentle side, where a worn path climbs from the avenue, rock in beds
    breaking out on the steep one, a wall over the way to the overlook that bends round its foot. An old mill with its sails in
    rags, it has a new set towards the hub, white cloth on timber, on the end of its axle, a light at every tip. A seat
    looks out over the hub from the wall; the miller's cart and stock stand below."""
    heights, climb = mound(cx, cz)
    tiles.put(cx + 5, MOUND + 1, cz - 6, bh.BENCH, ck.facing("E"))
    hill(tiles, cx, cz, heights, climb)
    bh.hub_stand(tiles, cx, cz, WINDMILL, 2, MOUND)
    head(tiles, cx, MOUND + AXLE[1], cz)
    sails(tiles, cx + AXLE[0] + 1, MOUND + AXLE[1], cz)
    # his cart and stock on the grass by the path, where nobody can climb from them onto a sail
    bh.hub_stand(tiles, cx + 10, cz - 15, bh.CART[0], 1)
    for x, y, z, block in ((8, 1, -15, bh.BARREL), (7, 1, -15, bh.BARREL), (8, 1, -16, bh.CRATE), (7, 1, -16, bh.SACK),
                           (8, 2, -16, bh.SACK), (9, 1, -17, bh.SACK)):
        tiles.put(cx + x, y, cz + z, block)
    hill_wall(tiles)
    wayside(tiles, cx, cz)
    tiles.mark("Landmark_Windmill", (cx + 13, 1, cz), "E", ((cx - 10, MOUND + 1, cz - 9), (cx + 8, MOUND + 20, cz + 9)))


def along(line, x, z):
    """(how far (x, z) lies from the polyline `line` [(x, z, ...)], the height it has there, how far along that is)."""
    best, gone = None, 0.0
    for p, q in zip(line, line[1:]):
        length = math.hypot(q[0] - p[0], q[1] - p[1])
        t = max(0.0, min(1.0, ((x - p[0]) * (q[0] - p[0]) + (z - p[1]) * (q[1] - p[1])) / length ** 2))
        far = math.hypot(x - p[0] - t * (q[0] - p[0]), z - p[1] - t * (q[1] - p[1]))
        if best is None or far < best[0]:
            best = far, p[2] + t * (q[2] - p[2]), gone + t * length
        gone += length
    return best


def mound(cx, cz):
    """({(x, z): the row of the hill's turf there}, {(x, z): the path's height over the meadow, in half blocks})."""
    heights, climb = {}, {}
    for dz in range(-17, 16):
        for dx in range(-9, 13):                        # clear of the overlook behind it and of the hub
            x, z = cx + dx, cz + dz
            if bh.on_path(x, z) or x >= CUT[0] - (z > PIER[1]) and CUT[1] <= z <= CUT[2]:
                continue
            u, v = dx + 0.5, dz - 0.5
            r = math.hypot(u, v)
            past = r * (1 - 1 / max(1e-6, math.hypot(u / MOUND_TOP[0], v / MOUND_TOP[1])))
            facing_ = max(0.0, (u * GENTLE[0] + v * GENTLE[1]) / max(r, 1e-6))
            run = SLOPE[0] + (SLOPE[1] - SLOPE[0]) * min(1.0, 1.25 * facing_) ** 1.3
            past += (salted_noise(x, z, 4, "mound") - 0.5) * (1.4 if past > -1.5 else 0)
            high = MOUND * (1 - max(0.0, past) / run)
            if past > 0.6:                              # no two steps of the slope as wide or as high
                high += (salted_noise(x, z, 5, "mound-steps") - 0.5) * 3.2 + (salted_noise(x, z, 2, "mound-lumps") - 0.5) * 1.4
            far, rise, _ = along(CLIMB, dx + 0.5, dz + 0.5)
            off = max(0.0, far - CLIMB_HALF)            # the hill carries its path, and rises from it as a bank
            high = max(high, rise + 0.9 - 0.75 * off)
            if dx > 5 or dz < -6:                       # but under the mill itself
                high = min(high, rise + 0.6 + 1.05 * off)
            high = min(high, 0.95 * (12.7 - dx))         # down to the grass before the hub's edge
            if dx >= 6 and dz <= -14:                   # the miller's yard
                high = 0
            if high >= 0.5:
                heights[(x, z)] = min(MOUND, int(high + 0.5))
            if far <= CLIMB_HALF:
                climb[(x, z)] = int(rise * 2 + 0.5) / 2.0
    return heights, climb


def hill(tiles, cx, cz, heights, climb):
    """The mound's ground: rock in beds under a skin of turf that breaks off where the hill falls away, the path with a
    low stone edge on its open side, boulders and bushes in groups, a rail along the top of the drop, lamps by the way."""
    beds = Beds(("Rock_Quartzite", bh.STONE, "Rock_Calcite", bh.QUARTZ_COBBLE), (1, 2), 1.6, 9.0, 11)
    worn = ck.pick([("Soil_Pathway", 5), ("Soil_Gravel", 2), (bh.QUARTZ_COBBLE, 2)], "mound-path")
    sides = list(ck.NORMAL.values())
    heights.update({c: math.ceil(h) for c, h in climb.items()})
    edge = {}
    for (x, z), h in climb.items():             # the bank that holds the path up on its open side
        for dx, dz in sides:
            c = x + dx, z + dz
            if h >= 1 and c not in climb and heights.get(c, 0) <= math.ceil(h) and not bh.on_path(*c):
                edge[c] = max(edge.get(c, 0), int(h))
    heights.update(edge)
    falls = {(x, z): h - min(heights.get((x + dx, z + dz), 0) for dx, dz in sides) for (x, z), h in heights.items()}
    for (x, z), h in sorted(heights.items()):
        for y in range(1, h):
            tiles.put(x, y, z, beds.at(x, y, z)[3] if falls[(x, z)] >= 2 or y < h - 1 else bh.DIRT)
        if (x, z) in climb:
            if h:
                tiles.put(x, h, z, worn(x, 0, z) + ("_Half" if climb[(x, z)] < h else ""))
        elif (x, z) in edge:
            tiles.put(x, h, z, ROUGH if falls[(x, z)] else bh.GRASS)
            if salted_noise(x, z, 1, "mound-edge") > 0.35:
                tiles.put(x, h + 1, z, ROUGH + "_Half")
        elif h:
            bare = falls[(x, z)] >= 2 and (h < MOUND or salted_noise(x, z, 3, "mound-bare") > 0.55)
            # over a step the turf runs down here and breaks off over rock there
            broken = falls[(x, z)] == 1 and salted_noise(x, z, 3, "mound-edge-turf") > 0.72
            tiles.put(x, h, z, beds.at(x, h, z)[3] if bare or broken else bh.GRASS)
    for dx, dz, size in BOULDERS:
        x, z = cx + dx, cz + dz
        for ox, oy, oz in boulder(x, z, 5, size):
            c = x + ox, z + oz
            if c not in climb and c not in edge and not bh.on_path(*c) \
                    and not (c[0] > CUT[0] and CUT[1] <= c[1] <= CUT[2]):
                tiles.put(c[0], heights.get(c, 0) + 1 + oy, c[1], beds.at(c[0], oy, c[1])[3])
    mill = {(x, z) for (x, y, z), b in ck.child_cells(bh.prefab_roots(), WINDMILL, (cx, MOUND, cz), 2).items()
            if b and y <= MOUND + 2}
    for dz in RAIL:                             # a rail where the top ends over the drop on the avenue's side
        x = max((x for x, z in heights if z == cz + dz and heights[(x, z)] == MOUND), default=None)
        if x is not None and x >= cx + 5 and (x, cz + dz) not in climb and (x, cz + dz) not in mill:
            tiles.put(x, MOUND + 1, cz + dz, "Wood_Deadwood_Fence", 1)
    for dx, dz in CLIMB_LAMPS:
        lamp(tiles, cx + dx, cz + dz, light=bh.BRAZIER)
    plants = ck.pick([("Plant_Grass_Sharp_Short", 5), ("Plant_Grass_Lush_Short", 4), ("Plant_Bush", 2), ("Plant_Fern", 2),
                      ("Plant_Flower_Common_Yellow2", 1), ("Plant_Flower_Tall_Blue", 1)], "mound-plants")
    for (x, z), h in sorted(heights.items()):
        if h and (x, z) not in mill and tiles.get(x, h, z) == bh.GRASS and not tiles.get(x, h + 1, z) \
                and salted_noise(x, z, 1, "mound-roll") < 0.75 * salted_noise(x, z, 4, "mound-thick"):
            tiles.put(x, h + 1, z, plants(x, h, z))


def wayside(tiles, cx, cz):
    """Where the way round the mound leaves the avenue, made plain to see: paving five wide between marble edges with
    crystals down its middle, a lamp either side of its start and a waystone with a light in its head beside it, then a
    lamp at each bend to the overlook."""
    (x0, x1), (z0, z1) = WAYSIDE
    laid = ck.pick([(bh.QUARTZ_SMOOTH, 6), (bh.QUARTZ, 3), (bh.QUARTZ_COBBLE, 3)], "wayside")
    for z in range(CUT[1], CUT[2] + 1):
        for x in range(x0 if z <= z1 else x0 + 1, bh.HUB_LO):
            if tiles.get(x, 1, z):
                continue
            if z0 <= z <= z1:
                block = bh.MARBLE_BRICK if x in (x0, x1) else bh.GRASS if x > x1 else \
                    FIRE if 2 * x == x0 + x1 and (z - z0) % 3 == 1 else laid(x, 0, z)
            else:                                       # the open ground before it, and its narrowing to the path
                block = FIRE if x == bh.HUB_LO - 1 and z in (-1, 0) else laid(x, 0, z)
            tiles.put(x, 0, z, block)
    for x, z in PATH_LAMPS:
        lamp(tiles, x, z, light=bh.BRAZIER)
    x, z = WAYSTONE
    for y, block in ((1, ROUGH), (2, bh.QUARTZ_DECO), (3, FIRE)):
        tiles.put(x, y, z, block)
    for dx, dz, plant in ((0, -1, "Plant_Fern"), (0, 1, "Plant_Flower_Tall_Blue"), (1, 1, "Plant_Bush"),
                          (1, 3, "Rubble_Quartzite_Medium"), (1, 4, "Plant_Fern")):
        tiles.put(x + dx, 1, z + dz, plant)


def hill_wall(tiles):
    """The wall that holds the hill up over the wayside: pale stone on a rough course under a marble cap, its upper rows a
    block back behind a leaning course where the mill's footing leaves room, a broad pier before that footing, a buttress
    either side of the arched niche the waystone stands in, a rail on top."""
    face, (z0, z1), way = CUT[0] - 1, (PIER[1] + 1, CUT[2]), WAYSTONE[1]
    east = ck.facing("E")

    def stone(x, y, z, top):
        tiles.put(x, y, z, FOOT_STONE(x, y, z) if y == 1 else bh.MARBLE_BRICK if y == top else WHITE_STONE(x, y, z))

    for z in range(z0, z1 + 1):
        back = z >= way - 1                     # the mill's footing stands close behind the rows before
        for y in range(1, MOUND + 1):
            niche = abs(z - way) <= (1 if y <= 3 else 0 if y == 4 else -1)
            jamb = abs(z - way) == 2 and 1 < y <= 3 or abs(z - way) == 1 and y == 4
            if niche:
                tiles.put(face - 1, y, z, bh.CHALK)
            elif back and y == MOUND - 1:
                tiles.put(face, y, z, MARBLE_STAIRS, east)
            elif not back or y < MOUND:
                stone(face, y, z, 0 if back else MOUND)
                if jamb:
                    tiles.put(face, y, z, bh.MARBLE_BRICK)
            if back and y >= MOUND - 1:
                stone(face - 1, y, z, MOUND)
        tiles.put(face - back, MOUND + 1, z, "Wood_Deadwood_Fence", 1)
    for x, low in ((face - 1, 1), (face - 2, 4)):           # its end, round the corner
        for y in range(low, MOUND + 1):
            stone(x, y, z1, MOUND)
    tiles.put(face, 3, z1, FIRE)
    for z in (way - 2, way + 2):
        for y in range(1, MOUND - 1):
            tiles.put(CUT[0], y, z, ROUGH if y == 1 else bh.MARBLE_BRICK)
        tiles.put(CUT[0], MOUND - 1, z, MARBLE_STAIRS, east)
    for z in range(PIER[0], PIER[1] + 1):                   # as high as the footing behind it
        for y in range(1, MOUND + 2):
            tiles.put(CUT[0], y, z, ROUGH if y == 1 else bh.MARBLE_BRICK if y == MOUND else
                      bh.MARBLE_PILLAR if z else BRONZE_DECO if y in (3, 4) else WHITE_STONE(CUT[0], y, z))
        tiles.put(CUT[0], MOUND + 2, z, MARBLE_STAIRS, east)


def head(tiles, cx, y, cz):
    """The housing the axle runs in, built out from the mill's wall in its own timber: a boarded box under a gable, on
    corbels over a gallery, so the new sails hang from the mill."""
    x0, x1 = cx + 5, cx + AXLE[0]
    for x in (x0, x1):
        for dz in (-1, 0, 1):
            for dy in (-1, 0, 1):
                if dz or dy:                    # the axle runs through the middle
                    tiles.put(x, y + dy, cz + dz, MILL_POST if dz and dy else MILL_WOOD)
        for dz, side in ((-2, "N"), (2, "S")):
            tiles.put(x, y + 1, cz + dz, "Wood_Deadwood_Roof", ck.facing(side))
            tiles.put(x, y + 2, cz + dz // 2, "Wood_Deadwood_Roof", ck.facing(side))
        tiles.put(x, y + 2, cz, MILL_WOOD)
        tiles.put(x, y + 3, cz, "Wood_Deadwood_Planks_Half")
    for dz in range(-3, 4):                     # a narrow gallery under them, where the miller reaches his cloths
        for x in (x0, x1):
            tiles.put(x, y - 4, cz + dz, MILL_WOOD + "_Half", HUNG)
        tiles.put(x1, y - 3, cz + dz, "Wood_Deadwood_Fence", 1)
    for dz in (-1, 0, 1):
        tiles.put(x1, y - 2, cz + dz, "Wood_Deadwood_Stairs", HUNG + ck.facing("W"))
        tiles.put(x0, y - 2, cz + dz, MILL_WOOD)
        tiles.put(x0, y - 3, cz + dz, "Wood_Deadwood_Stairs", HUNG + ck.facing("W"))


def sails(tiles, x, y, z):
    """Four sails crossed on the axle's end at (x, y, z), each a timber spar with a cloth three wide down one side."""
    for quarter in range(4):
        def put(a, b, block):
            for _ in range(quarter):
                a, b = -b, a
            tiles.put(x, y + b, z + a, block)
        for t in range(1, SAIL + 1):
            put(t, t, FIRE if t == SAIL else BEAM)
            if t >= 3:
                for w in (1, 2, 3):
                    put(t, t - w, "Cloth_Block_Wool_" + ("Red" if t == SAIL or t == 3 else "White"))
    for a, b in ((0, 0), (1, 0), (-1, 0), (0, 1), (0, -1)):
        tiles.put(x, y + a, z + b, BRONZE)
    tiles.put(x + 1, y, z, FIRE)
