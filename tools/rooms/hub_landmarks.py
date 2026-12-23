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
CEILING_LANTERN = "Furniture_Temple_Light_Lantern_Ceiling"
QUARTZ_STAIRS, MARBLE_STAIRS = "Rock_Quartzite_Brick_Stairs", "Rock_Marble_Brick_Stairs"
CHALK_ROUGH = "Rock_Chalk_Brick"
WINDMILL = "Orbis.NPC.Enkindled.Windmills.Windmills_002"

FOOT_STONE = ms.mottled("landmark-foot", [(bh.QUARTZ_COBBLE, 6), (bh.QUARTZ_DECO, 3), (bh.MOSS, 1)], 2)
WALL_STONE = ms.mottled("landmark-wall", [(bh.QUARTZ, 9), (bh.QUARTZ_SMOOTH, 4), (bh.QUARTZ_COBBLE, 2)], 3)
WHITE_STONE = ms.mottled("landmark-white", [(bh.CHALK, 6), (bh.MARBLE, 5), (CHALK_ROUGH, 2)], 3)


def landmarks(tiles):
    bell_tower(tiles, 0, -130)
    beacon(tiles, 133, 0)
    great_gate(tiles, 0, 130)
    windmill(tiles, -133, 0)


# ---------------------------------------------------------------------------------------------------------------
# Shared parts


def ground(tiles, x0, z0, x1, z1, block=None):
    """Level, empty ground under a landmark: what the rim drew there taken away, stone below for it to stand on."""
    for x in range(x0, x1 + 1):
        for z in range(z0, z1 + 1):
            cells = tiles.of(x, z).cells
            for y in range(1, 14):
                cells.pop((x, y, z), None)
            for y in range(-4, 0):
                tiles.put(x, y, z, bh.STONE)
            tiles.put(x, 0, z, ms.of(block, x, 0, z) if block else bh.GRASS)


def paved(axis, cx, cz):
    """The floor of a way through a landmark: worn stone down the middle, a marble line either side."""
    worn = ck.pick([(bh.QUARTZ_SMOOTH, 5), (bh.QUARTZ_COBBLE, 3), (bh.QUARTZ, 2)], "landmark-floor")

    def at(x, y, z):
        i = out((x - cx) if axis == "z" else (z - cz))
        return worn(x, 0, z) if i < 2 else bh.MARBLE_BRICK if i == 2 else bh.GRASS
    return at


def porch(tiles, cx, cz, axis, near, far, way):
    """A gabled porch either end of a way through a tower's foot, from `near` cells out to `far`: marble round the
    opening, stone behind it, a small roof. `axis` is the way's."""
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
                    put(d, y, k, bh.MARBLE_BRICK if face and ringed else bh.QUARTZ_DECO if face and y == 1 else
                        WALL_STONE(cx + d, y, cz + k))
        if face:
            for y in range(1, 5):
                put(3, y, k, bh.QUARTZ_PILLAR if y > 1 else bh.QUARTZ_PILLAR_BASE)
                put(-4, y, k, bh.QUARTZ_PILLAR if y > 1 else bh.QUARTZ_PILLAR_BASE)
            for d in (0, -1):
                x, z = (cx + d, cz + k) if axis == "z" else (cx + k, cz + d)
                tiles.put(x, 8, z, bh.WINDOW_PANE, 0 if axis == "z" else 1)


def hollow_way(tiles, cx, cz, axis, half, way, top):
    """The solid mass round a way through a tower's foot, up to the row `top`, two lamps hung in its vault."""
    def through(dx, y, dz):
        return way.open(dx if axis == "z" else dz, y)
    for y in range(1, top + 1):
        ms.plate(tiles, cx, cz, half - 1, y, WALL_STONE, keep=through)
    for k in (-2, 1):
        x, z = (cx, cz + k) if axis == "z" else (cx + k, cz)
        tiles.put(x, way.top(0), z, CEILING_LANTERN)
    return through


def slit(tiles, cx, cz, half, y, tall, faces="SNEW"):
    """A pair of windows in the middle of each of `faces` of a square tower, a marble sill and head to them."""
    for d in range(-2, 2):
        for row in range(y - 1, y + tall + 1):
            inner = out(d) == 0
            if not inner and row in (y - 1, y + tall):
                continue
            block = bh.WINDOW_PANE if inner and y <= row < y + tall else bh.MARBLE_BRICK
            for face, x, z in (("S", cx + d, cz + half - 1), ("N", cx + d, cz - half),
                               ("E", cx + half - 1, cz + d), ("W", cx - half, cz + d)):
                if face in faces:
                    tiles.put(x, row, z, block, 1 if block == bh.WINDOW_PANE and face in "EW" else 0)


# ---------------------------------------------------------------------------------------------------------------
# North: the bell tower


def bell_tower(tiles, cx, cz):
    """Close to seventy tall, so its belfry and spire stand over the Great Hall's roof from the plaza: a stone shaft in two stages
    on a battered foot, a golden sun on each face, an open belfry with its bell, a steep green spire. The path to the
    overlook goes through its foot."""
    ground(tiles, cx - 8, cz - 8, cx + 7, cz + 7, paved("z", cx, cz))
    way = ms.Archway(2, 4, 2)
    through = hollow_way(tiles, cx, cz, "z", 5, way, 8)
    ms.shaft(tiles, cx, cz, 5, 1, 24, WALL_STONE, keep=through)
    ms.foot(tiles, cx, cz, 7, 1, 2, FOOT_STONE, QUARTZ_STAIRS, bh.QUARTZ_HALF, keep=through)
    porch(tiles, cx, cz, "z", 5, 7, way)
    # the lower stage: buttress piers, a band half way, one tall window a face
    for y in range(1, 24):
        for sx in (5, -6):
            for sz in (5, -6):
                for x, z in ((sx, sz), (sx - (1 if sx > 0 else -1), sz), (sx, sz - (1 if sz > 0 else -1))):
                    tiles.put(cx + x, y, cz + z, bh.MARBLE_BRICK if y in (14, 23) else bh.QUARTZ_PILLAR)
    ms.plate(tiles, cx, cz, 5, 14, bh.MARBLE_BRICK, inner=4)
    slit(tiles, cx, cz, 5, 16, 5)
    slit(tiles, cx, cz, 5, 7, 4, "EW")
    ms.sloped(tiles, cx, cz, 6, 24, MARBLE_STAIRS, bh.MARBLE_HALF)
    # the upper stage, plainer and paler, a sun on each face
    ms.shaft(tiles, cx, cz, 5, 25, 45, lambda x, y, z: bh.QUARTZ_PILLAR if out(x - cx) == out(z - cz) == 4
             else WALL_STONE(x, y, z))
    ms.plate(tiles, cx, cz, 5, 44, bh.QUARTZ_DECO, inner=4)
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
    for z in (cz - 1, cz):
        for x in range(cx - 4, cx + 4):
            tiles.put(x, 55, z, BEAM)
    ms.bell(tiles, cx, cz, 54, BRONZE, BRONZE_DECO, "Metal_Bronze_Half", bh.IRON)
    for dx, dz in ((3, 3), (-4, 3), (3, -4), (-4, -4)):
        tiles.put(cx + dx, 47, cz + dz, FIRE)
    ms.plate(tiles, cx, cz, 6, 56, bh.MARBLE_BRICK)
    ms.sloped(tiles, cx, cz, 6, 57, VERDIGRIS + "_Roof", VERDIGRIS)
    top = ms.hip_roof(tiles, cx, cz, 5, 57, VERDIGRIS + "_Roof_Steep", VERDIGRIS)
    ms.plate(tiles, cx, cz, 1, top, BRONZE)
    tiles.put(cx, top + 1, cz, FIRE)
    tiles.mark("Landmark_Bell_Tower", (cx, 1, cz + 8), "S", ((cx - 6, 1, cz - 6), (cx + 5, top, cz + 5)))


# ---------------------------------------------------------------------------------------------------------------
# East: the beacon


def beacon(tiles, cx, cz):
    """A white round tower that narrows as it rises, two stone bands round it, a gallery, and a great crystal alight
    between bronze posts under a small slate cap. The path goes through its foot."""
    ground(tiles, cx - 8, cz - 8, cx + 7, cz + 7, paved("x", cx, cz))
    way = ms.Archway(2, 4, 2)

    def through(dx, y, dz):
        return way.open(dz, y)

    def radius(y):
        return 7.3 if y <= 3 else 6.4 if y == 4 else 5.9 - 2.0 * ((y - 5) / 19.0) ** 0.8
    for y in range(1, 9):
        for dx, dz in sorted(ms.disc(4.4)):
            if not through(dx, y, dz):
                tiles.put(cx + dx, y, cz + dz, WALL_STONE(cx + dx, y, cz + dz))
    ms.drum(tiles, cx, cz, 1, 24, radius, lambda x, y, z: FOOT_STONE(x, y, z) if y <= 4 else
            bh.QUARTZ_DECO if y in (5, 12, 19) else bh.QUARTZ if y in (13, 20) else WHITE_STONE(x, y, z), keep=through)
    for k in (-2, 1):
        tiles.put(cx + k, way.top(0), cz, CEILING_LANTERN)
    porch(tiles, cx, cz, "x", 5, 7, way)
    # windows climbing round it, as its stair would
    for y, side in ((10, "S"), (12, "W"), (14, "N"), (16, "E"), (18, "S"), (21, "W")):
        k = max(d for d, e in ms.disc(radius(y)) if e == 0) if side in "ES" else \
            -min(d for d, e in ms.disc(radius(y)) if e == 0)
        for d in (0, -1):
            x, z = {"S": (cx + d, cz + k), "N": (cx + d, cz - k), "E": (cx + k, cz + d), "W": (cx - k, cz + d)}[side]
            for row in (y, y + 1):
                tiles.put(x, row, z, bh.WINDOW_PANE, 0 if side in "NS" else 1)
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
    walk = paved("z", cx, cz)
    ground(tiles, cx - 17, cz - 6, cx - 6, cz + 5)
    ground(tiles, cx + 5, cz - 6, cx + 16, cz + 5)
    ground(tiles, cx - 5, cz - 6, cx + 4, cz + 5, walk)
    for side, tx in (("West", cx - 11), ("East", cx + 11)):
        for y in range(1, 3):
            ms.plate(tiles, tx, cz, 4, y, bh.STONE)
        ms.shaft(tiles, tx, cz, 4, 1, 21, WALL_STONE, lambda x, y, z: bh.MARBLE_BRICK if y in (12, 20) else
                 bh.QUARTZ_PILLAR_BASE if y == 5 else bh.QUARTZ_PILLAR)
        ms.foot(tiles, tx, cz, 6, 1, 2, FOOT_STONE, QUARTZ_STAIRS, bh.QUARTZ_HALF)
        ms.plate(tiles, tx, cz, 4, 12, bh.MARBLE_BRICK, inner=3)
        slit(tiles, tx, cz, 4, 14, 4)
        slit(tiles, tx, cz, 4, 7, 3, "W" if tx < cx else "E")
        ms.plate(tiles, tx, cz, 5, 21, bh.MARBLE_BRICK, inner=3)
        ms.plate(tiles, tx, cz, 6, 22, bh.MARBLE_ORNATE)
        for dx, dz, turn in ms.edge(6):
            if turn is None or out(dx if turn in "NS" else dz) in (0, 3):
                tiles.put(tx + dx, 23, cz + dz, bh.MARBLE_BRICK)
                tiles.put(tx + dx, 24, cz + dz, bh.LANTERN if turn is None else bh.MARBLE_HALF)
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
    # the arch, three deep, its face a band of marble, and the walk over it
    for z in range(cz - 2, cz + 2):
        face = out(z - cz) == 1
        for x in range(cx - 7, cx + 7):
            d = x - cx
            for y in range(1, 18):
                if way.open(d, y) or tiles.get(x, y, z) and out(d) == 6 and y < 5:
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
LEDGE = 1.25        # how much further out each of the two ledges under the top reaches, two rows lower each
SAIL = 9            # how far each new sail's spar runs out from the axle, a cell across and a cell up at a time
AXLE = (6, 10)      # the game's axle, seen from the mill's middle: the last cell it reaches, its row over the ground


def windmill(tiles, cx, cz):
    """The game's own windmill, an old one with its sails in rags, on a rocky mound: steps from the avenue climb to it
    under a new set of sails, white cloth on timber, hung on the end of its axle towards the hub, a light at every tip.
    A seat looks out over the hub from the wall, his cart and stock stand below; the path to the overlook bends round the mound."""
    rock = ms.mottled("mound", [("Rock_Quartzite", 6), (bh.QUARTZ_COBBLE, 2), (bh.STONE, 2), (bh.MOSS, 2)], 2)
    turf = ck.pick([(bh.GRASS, 7), (bh.MOSS, 2), ("Soil_Pathway", 1)], "mound-top")
    steps = {(cx + 12 - k, cz + d): k + 1 for k in range(MOUND) for d in range(-2, 2)}
    top = {}
    for dz in range(-14, 16):
        for dx in range(-12, 13):
            x, z = cx + dx, cz + dz
            ragged = (salted_noise(x, z, 3, "mound") - 0.5) * 1.2
            for k in range(3):
                if math.hypot((dx + 0.5) / (MOUND_TOP[0] + k * LEDGE + ragged),
                              (dz - 0.5) / (MOUND_TOP[1] + k * LEDGE + ragged)) <= 1:
                    if not bh.on_path(x, z) and dx >= -9:      # clear of the overlook behind it
                        top[(x, z)] = MOUND - 2 * k
                    break
    top.update({c: h for c, h in steps.items()})
    for (x, z), h in sorted(top.items()):
        for y in range(1, h):
            tiles.put(x, y, z, rock(x, y, z))
        if (x, z) in steps:
            tiles.put(x, h, z, "Rock_Quartzite_Cobble_Stairs", ck.facing("E"))
        else:
            tiles.put(x, h, z, turf(x, h, z))
    for dz in (-3, 2):          # a low wall either side of the steps, a lantern at its foot and its head
        for k in range(MOUND):
            for y in range(1, k + 2):
                tiles.put(cx + 12 - k, y, cz + dz, bh.QUARTZ_COBBLE)
        tiles.put(cx + 12, 2, cz + dz, bh.QUARTZ_PILLAR)
        tiles.put(cx + 12, 3, cz + dz, bh.LANTERN)
        tiles.put(cx + 7, MOUND + 1, cz + dz, bh.QUARTZ_PILLAR)
        tiles.put(cx + 7, MOUND + 2, cz + dz, bh.LANTERN)
    bh.hub_stand(tiles, cx, cz, WINDMILL, 2, MOUND)
    sails(tiles, cx + AXLE[0] + 1, MOUND + AXLE[1], cz)
    tiles.put(cx + 5, MOUND + 1, cz - 6, bh.BENCH, ck.facing("E"))
    # his cart and stock on the grass by the steps, where nobody can climb from them onto a sail
    bh.hub_stand(tiles, cx + 10, cz - 15, bh.CART[0], 1)
    for x, y, z, block in ((8, 1, -15, bh.BARREL), (7, 1, -15, bh.BARREL), (8, 1, -16, bh.CRATE), (7, 1, -16, bh.SACK),
                           (8, 2, -16, bh.SACK), (9, 1, -17, bh.SACK)):
        tiles.put(cx + x, y, cz + z, block)
    tiles.mark("Landmark_Windmill", (cx + 13, 1, cz), "E", ((cx - 10, MOUND + 1, cz - 9), (cx + 8, MOUND + 20, cz + 9)))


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
