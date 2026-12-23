"""The Concourse, the plaza players land on: a void crystal rose, a ring walk under a ring of slim marble arches, open where
the four avenues leave, and a garden in each corner behind it.

build_hub.py calls `concourse` for its DESIGNS; run that script, never this one. Everything here is laid out by its
distance from the arrival: PAVING names the rings of the floor, RING and POSTS the arches, CLIMBERS what grows on each.
An arch's climber or a bay's furniture is one word in a table. The doors, the boards, the map and every spot of
Zc_Hub_Concourse.json stand where the ring leaves them a clear view and a clear front.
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
from buildkit.noise import salted_noise, segment_distance  # noqa: E402
from buildkit.shapes import column, near_prefab, pillar  # noqa: E402

m = bh.m

# ---------------------------------------------------------------------------------------------------------------
# The plan

AVENUE = 3.5                # half an avenue's paving; a marble verge runs from it to VERGE
VERGE = 6
# The floor from the middle out: (the radius each ring ends at, its block). "rays" are tan points on chalk that all
# point at the arrival; the avenues run over a ring whose third word is True and under the rest.
PAVING = ((1.5, bh.VOID_BLOCK), (3.6, bh.MARBLE_ORNATE), (5.2, bh.QUARTZ_DECO), (7.2, bh.CHALK), (8.3, bh.QUARTZ_DECO),
          (12.6, "rays"), (13.6, bh.MARBLE_ORNATE), (14.4, bh.QUARTZ_DECO), (17.6, "walk", True),
          (18.5, bh.QUARTZ_DECO), (20.7, bh.MARBLE_BRICK))
RAYS = 8                    # how many points the rays have round the whole circle
RING = 19.6                 # the arches' radius
POSTS = ((18, 6), (16, 10), (10, 16), (6, 18))      # a quarter's posts, counted out from the middle: small, great, small bay
CAPITAL = 6                 # the row of each post's capital
SPRING, RISE = 5, (2, 3)    # the row the arches spring from, and how much a small and a great one rise
COURSE = 8                  # the row of the stones over a small arch; a great one's lie one higher
CEILING_LANTERN = "Furniture_Temple_Light_Lantern_Ceiling"
# What climbs each bay, a quarter at a time from the east or west avenue round to the north or south one, never the
# same next door: a CLIMBING key, or None for clean stone. The south-east quarter is the goblins' (goblin_corner).
CLIMBERS = {(-1, -1): ("oak", "rose", None), (1, -1): ("wisteria", None, "oak"), (-1, 1): ("rose", "wisteria", "oak")}
CLIMBING = {"oak": ([(bh.LEAVES, 3), (bh.BEECH_LEAVES, 2)], "Plant_Vine_Green_Hanging"),
            "rose": ([(bh.LEAVES, 2), ("Plant_Leaves_Crystal", 3)], "Plant_Vine_Red_Hanging"),
            "wisteria": ([(bh.LEAVES, 2), ("Plant_Leaves_Windwillow", 3)], "Plant_Vine_Green_Hanging")}
GATE_OPEN = 10              # the open rows of a side gateway: high enough to see its landmark whole from the arrival
# The gateways' cloth, each the colour of the landmark its avenue ends on.
GATE_CLOTH = {"South": "Red", "West": "Orange", "East": "Blue"}
YOUNG_TREES = bh.keys("Orbis.Trees.Beech.Stage_2.Beech_Stage2_%03d", (1, 2, 3, 4))
GATE_STONE = ms.mottled("gate-stone", [(bh.QUARTZ, 7), (bh.QUARTZ_SMOOTH, 3), (bh.QUARTZ_COBBLE, 2)], 2)
WALK_STONE = ck.pick([(bh.QUARTZ_SMOOTH, 7), (bh.QUARTZ, 4), (bh.QUARTZ_COBBLE, 1)], "ring-walk")
# Flowers grow in drifts of one kind each, chosen by a slow noise: (the most of the noise, what grows there).
DRIFTS = ((0.34, [("Plant_Flower_Common_Yellow2", 5), ("Plant_Grass_Sharp_Short", 3)]),
          (0.47, [("Plant_Grass_Sharp_Short", 6), ("Plant_Fern", 1)]),
          (0.6, [("Plant_Flower_Common_Red2", 5), ("Plant_Bush", 2), ("Plant_Grass_Sharp_Short", 2)]),
          (1.01, [("Plant_Flower_Tall_Blue", 2), ("Plant_Flower_Common_Cyan2", 4), ("Plant_Grass_Sharp_Short", 3)]))


def concourse(info):
    """The Concourse (a Large lot, 64 square)."""
    cv = ck.Canvas(info, 64, "Concourse", bh.STAMP, below=4)
    lo, hi = cv.lo, cv.hi  # -32, 31
    cv.fill(lo, 0, lo, hi, 0, hi, floor(cv))
    bh.foundation(cv)

    rose(cv)
    perimeter(cv)
    main_gateway(cv)
    for x, z in ((0, hi), (lo, 0), (hi, 0)):
        gateway(cv, x, z)
    map_board(cv)
    temple_door(cv)
    overworld_door(cv)
    notice_boards(cv)
    for (sx, sz), climbers in CLIMBERS.items():
        arches(cv, sx, sz, climbers)
    goblin_corner(cv)
    avenue_sides(cv)
    for sx in (1, -1):
        for sz in (1, -1):
            garden(cv, sx, sz)
    kweebec_corner(cv)
    drifts(cv)
    moss(cv)
    for name, x0, z0, x1, z1 in (("North", -4, lo, 3, 0), ("South", -4, 0, 3, hi), ("West", lo, -4, 0, 3),
                                 ("East", 0, -4, hi, 3)):
        cv.mark(ck.WAY + "Avenue_" + name, ((x0 + x1) // 2, 1, (z0 + z1) // 2), name[0], ((x0, 1, z0), (x1, 3, z1)))
    return cv


# ---------------------------------------------------------------------------------------------------------------
# The floor


# The ways through the corner gardens, in a quarter's own cells out from the middle: {(sx, sz): [(x, z), ...]}.
GARDEN_WAYS = {(-1, 1): ((14, 14), (18, 18.5), (20, 23), (19.5, 26.5)),
               (1, -1): ((27, 5), (27, 12), (23, 18.5), (20.5, 22)),
               (-1, -1): ((27, 5), (27, 12), (23, 17.5), (20, 21.5))}


def floor(cv):
    """The paving as a function (x, y, z) -> block: PAVING's rings, the avenues out from them with the line of light up
    the north one, and grass in the corners with a way worn through each."""
    turn = 2 * math.pi / RAYS

    def at(x, y, z):
        u, v = x + 0.5, z + 0.5
        au, av, r = abs(u), abs(v), math.hypot(u, v)
        near = min(au, av)
        if r > 7.2 and au < 1 and v < 0:
            return bh.main_line(z)
        for row in PAVING:
            if r <= row[0]:
                if len(row) == 3 and near <= AVENUE:
                    break
                if row[1] == "rays":
                    off = abs((math.atan2(v, u) / turn + 0.5) % 1 - 0.5) * 2      # 0 on a ray's middle, 1 between two
                    return bh.QUARTZ if off < 0.08 + 0.62 * (r - 8.3) / 4.3 else bh.CHALK
                return WALK_STONE(x, 0, z) if row[1] == "walk" else row[1]
        if near <= 2.5:
            return bh.QUARTZ if near > 1.5 else WALK_STONE(x, 0, z)
        if near <= AVENUE:
            return bh.QUARTZ_DECO
        if max(au, av) >= 28.5 and near <= VERGE + 3 or max(au, av) >= 31:
            return bh.MARBLE_BRICK
        if near <= VERGE:
            return bh.MARBLE
        way = GARDEN_WAYS.get((1 if u > 0 else -1, 1 if v > 0 else -1))
        if way and min(segment_distance(au, av, p, q) for p, q in zip(way, way[1:])) <= \
                1.15 + 0.5 * salted_noise(x, z, 2, "garden-way"):
            return bh.QUARTZ_COBBLE if salted_noise(x, z, 1, "garden-way-stone") > 0.45 else "Soil_Pathway"
        return bh.GRASS
    return at


def rose(cv):
    """The arrival: void crystal in the floor where players land, a crystal on a marble block at each diagonal."""
    crystals = ck.pick(bh.VOID_CRYSTALS, "rose")
    for x, z in ((4, 4), (m(4), 4), (4, m(4)), (m(4), m(4))):
        cv.put(x, 1, z, bh.MARBLE_DECO)
        cv.put(x, 2, z, crystals(x, 2, z))


# ---------------------------------------------------------------------------------------------------------------
# The ring


def quarter(sx, sz):
    """(place, bays) of a quarter of the ring: `place((i, j))` is the lot's cell (x, z) of a quarter's cell counted out
    from the middle, and each bay (its first post, [the cells between], its second post)."""
    cells = ms.quarter_ring(RING)
    ends = [cells.index(p) for p in POSTS]
    bays = [(cells[a], cells[a + 1:b], cells[b]) for a, b in zip(ends, ends[1:])]
    return (lambda c: (c[0] if sx > 0 else m(c[0]), c[1] if sz > 0 else m(c[1]))), bays


def post(cv, x, z, top=COURSE):
    """One slim marble post of the ring, its capital in the row CAPITAL, up to the row `top`."""
    column(cv, x, z, 1, top, bh.MARBLE_PILLAR)
    cv.put(x, 1, z, bh.MARBLE_PILLAR_BASE)
    if top >= CAPITAL:
        cv.put(x, CAPITAL, z, bh.MARBLE_ORNATE)
    if top > CAPITAL:
        column(cv, x, z, CAPITAL + 1, top, bh.MARBLE_BRICK)


def mark_arch(cv, place, cells, n):
    """Name the arch over the bay `n` (counted from 0, off the east or west avenue) of a quarter, seen from the middle."""
    xs, zs = zip(*map(place, cells))
    x, z = place(cells[len(cells) // 2])
    front = ("W" if x > 0 else "E") if abs(x + 0.5) >= abs(z + 0.5) else ("N" if z > 0 else "S")
    cv.mark("Ring_Arch_%s_%d" % (bh.corner(x, z), n + 1), (x, 1, z), front,
            ((min(xs), 1, min(zs)), (max(xs), COURSE + (n == 1), max(zs))))


def arches(cv, sx, sz, climbers):
    """A quarter of the ring: a small arch, a great one on the diagonal with a lit crown, a small one, a lantern on
    every post, and what climbs each of the three (`climbers`)."""
    place, bays = quarter(sx, sz)
    for p in POSTS:
        post(cv, *place(p))
    for n, (_, cells, _) in enumerate(bays):
        great = n == 1
        heads = ms.bay_heads(cells, SPRING, RISE[great])
        for c, head in zip(cells, heads):
            x, z = place(c)
            for y in range(head + 1, COURSE + great + 1):
                cv.put(x, y, z, bh.MARBLE_BRICK if y == COURSE + great else bh.MARBLE)
        mid = len(cells) // 2
        x, z = place(cells[mid])
        if great:
            for k, block in ((mid - 1, bh.MARBLE_ORNATE), (mid, bh.GREEN_LIGHT), (mid + 1, bh.MARBLE_ORNATE)):
                kx, kz = place(cells[k])
                cv.put(kx, COURSE + 2, kz, block)
        elif cv.get(x, heads[mid], z) is None:
            cv.put(x, heads[mid], z, CEILING_LANTERN)
        climb(cv, [place(c) for c in cells], heads, climbers[n], "climb%d%d%d" % (sx, sz, n))
        mark_arch(cv, place, cells, n)
        if not great:
            bay_seat(cv, place, cells, n)
    for k, p in enumerate(POSTS):
        x, z = place(p)
        if k in (1, 2):
            cv.put(x, COURSE + 1, z, bh.MARBLE_ORNATE)
        cv.put(x, COURSE + 1 + (k in (1, 2)), z, bh.LANTERN)


def climb(cv, cells, heads, kind, salt):
    """What grows on one arch: leaves over its stones and down one shoulder, thick at one end and thin at the other,
    long strands under them."""
    if not kind:
        return
    leaf, vine = ck.pick(CLIMBING[kind][0], salt), CLIMBING[kind][1]
    if salted_noise(len(salt), sum(map(ord, salt)), 1, salt) > 0.5:
        cells, heads = cells[::-1], heads[::-1]
    n = len(cells)
    for k, ((x, z), head) in enumerate(zip(cells, heads)):
        thick = 1 - k / float(n)
        crown = max(y for y in range(head + 1, COURSE + 3) if (x, y, z) in cv.cells)
        if salted_noise(x, z, 1, salt + "/top") < 0.35 + 0.6 * thick:
            cv.put(x, crown + 1, z, leaf(x, crown + 1, z), over=False)
        ox, oz = (1 if x >= 0 else -1), (1 if z >= 0 else -1)
        for bx, bz in ((x + ox, z), (x, z + oz)):       # the outer face, where the garden is
            for y in range(head + 1 - int(2 * thick), crown + 1):
                if salted_noise(bx * 3 + y, bz * 3 - y, 1, salt + "/face") < 0.72 * thick:
                    cv.put(bx, y, bz, leaf(bx, y, bz), over=False)
        if k % 2 == 0 and thick > 0.3 and head >= 5 and not {(x, head, z), (x, head - 1, z)} & set(cv.cells):
            cv.put(x, head, z, vine, ck.RAISED)         # upside down, as the game hangs them; the green is two rows long


def bay_seat(cv, place, cells, n):
    """A small bay's furniture: a clipped hedge across it with flowers along its foot, a bench before it, facing in."""
    for c in cells:
        x, z = place(c)
        cv.put(x, 1, z, bh.LEAVES, over=False)
    i, j = (16, 7) if n == 0 else (7, 16)
    x, z = place((i, j))
    side = ("W" if x > 0 else "E") if n == 0 else ("N" if z > 0 else "S")
    cv.put(x, 1, z, bh.BENCH, ck.facing(side))


# ---------------------------------------------------------------------------------------------------------------
# The lot's edge and its gateways


def perimeter(cv):
    """The balustrade round the Concourse, open at the four gateways."""
    lo, hi = cv.lo, cv.hi
    bh.balustrade(cv, lambda x, z: abs((x if z in (lo, hi) else z) + 0.5) <= 6)


def gateway(cv, x, z):
    """A side gateway on the lot's edge at (x, z): two piers three deep on a dark foot, cloth down their inner faces in
    the colour of the landmark the avenue ends on, a slim marble lintel high enough to see that landmark whole through it, void crystal at its crown. The
    row under the lintel, and the one before it, stay empty for a season's garland."""
    side = {(0, cv.lo): "North", (0, cv.hi): "South", (cv.lo, 0): "West", (cv.hi, 0): "East"}[(x, z)]
    along_x = z in (cv.lo, cv.hi)
    inward = 1 if (z if along_x else x) == cv.lo else -1
    line = z if along_x else x

    def put(k, y, d, block, rotation=0):
        a, b = line + inward * d, k
        cv.put(b if along_x else a, y, a if along_x else b, block, rotation)
    head = GATE_OPEN + 1
    for k in range(m(7), 8):
        pier = out(k) >= 5
        for d in range(3):
            if pier:
                for y in range(1, head):
                    edge = out(k) in (5, 7) and d == 2
                    put(k, y, d, bh.QUARTZ_DECO if y == 1 else bh.QUARTZ_PILLAR if edge else
                        GATE_STONE(k, y, line + d))
            if pier or d == 0:
                put(k, head, d, bh.MARBLE_ORNATE if pier else bh.MARBLE_BRICK)
            if d < 2 or pier:
                put(k, head + 1, d, bh.MARBLE_BRICK if out(k) <= 3 and d == 0 or out(k) == 6 and d == 1 else bh.MARBLE_HALF)
        if out(k) <= 1:
            put(k, head + 2, 0, bh.VOID_BLOCK if out(k) == 0 else bh.MARBLE_ORNATE)
    for k in (6, m(6)):
        put(k, head + 2, 1, bh.LANTERN)
        bh.drape(cv, "x" if along_x else "z", line + inward * 3, k - 1, k + 1, 4, head, GATE_CLOTH[side])
    ax, az = (m(4), z) if along_x else (x, m(4))
    bx, bz = (4, z) if along_x else (x, 4)
    cv.mark("Gate_" + side, (x, 1, z), bh.OPPOSITE[side[0]], ((ax, 1, az), (bx, GATE_OPEN, bz)))


def main_gateway(cv):
    """The north gate, the way arrivals face: no lintel to hide what stands across the street, but two tall pylons on a
    dark foot, their corners piers, a green cloth down each under a marble cornice, green crystal and a brazier on top,
    the line of light running out between them."""
    lo = cv.lo
    for x0 in (6, m(8)):
        for z in range(lo, lo + 4):         # the foot, proud of the front and of the side away from the way
            for x in range(x0 - (x0 < 0), x0 + 3 + (x0 > 0)):
                cv.put(x, 1, z, bh.QUARTZ_DECO)
        for x in range(x0, x0 + 3):
            for z in range(lo, lo + 3):
                corner = x != x0 + 1 and z != lo + 1
                for y in range(2, 11):
                    cv.put(x, y, z, bh.QUARTZ_PILLAR if corner else GATE_STONE(x, y, z))
        for x in range(x0 - 1, x0 + 4):
            for z in range(lo, lo + 4):
                rim = x in (x0 - 1, x0 + 3) or z == lo + 3
                cv.put(x, 11, z, bh.MARBLE_BRICK if rim else bh.MARBLE_ORNATE)
        for z in (lo, lo + 1, lo + 2):
            cv.put(x0 + 1, 12, z, bh.BRAZIER if z == lo + 1 else bh.GREEN_LIGHT)
        cv.put(x0, 12, lo + 1, bh.GREEN_LIGHT)
        cv.put(x0 + 2, 12, lo + 1, bh.GREEN_LIGHT)
        bh.drape(cv, "x", lo + 3, x0, x0 + 2, 4, 10, "Green")
        cv.mark("Main_Gate_Cloth_" + ("West" if x0 < 0 else "East"), (x0 + 1, 1, lo + 3), "S",
                ((x0, 4, lo + 3), (x0 + 2, 10, lo + 3)))


# ---------------------------------------------------------------------------------------------------------------
# Along the avenues


def avenue_sides(cv):
    """Between the ring and each gateway: a young tree in a stone bed on either bank (none by the goblins' corner), and
    a Kweebec lamp post. The north avenue's stand further back, so nothing hangs over the way to its gate."""
    for x, z in ((10, 24), (m(10), 24), (10, m(24)), (m(10), m(24)), (24, 10), (24, m(10)), (m(24), 10), (m(24), m(10))):
        side, bank = avenue_side(x, z)
        if (side, bank) == ("South", "East"):
            continue
        for dx in (-1, 0, 1):
            for dz in (-1, 0, 1):
                cv.put(x + dx, 0, z + dz, bh.GRASS)
                if (dx, dz) != (0, 0):
                    cv.put(x + dx, 1, z + dz, bh.QUARTZ_HALF)
        bh.vanilla(cv, x, 0, z, YOUNG_TREES, "planter")
        box = bh.spawned_box(cv, x, z)
        cv.mark("Planter_%s_%s_1" % (side, bank), (x, 1, z), bh.OPPOSITE[side[0]],
                ((min(x - 1, box[0][0]), 0, min(z - 1, box[0][2])), (max(x + 1, box[1][0]), box[1][1],
                                                                     max(z + 1, box[1][2]))))
    for x, z in ((4, 25), (m(5), 25), (6, m(21)), (m(7), m(21)), (25, 4), (25, m(5)), (m(25), 4), (m(25), m(5))):
        bh.lamp_post(cv, x, z, "avenue-lamp")
        side, bank = avenue_side(x, z)
        cv.mark("Avenue_Lamp_%s_%s" % (side, bank), (x, 1, z), bh.OPPOSITE[side[0]], bh.spawned_box(cv, x, z))


def avenue_side(x, z):
    """(the avenue (x, z) stands along, the bank of it), as compass words: ("North", "West")."""
    along, across = bh.corner(x, z).split("_")
    return (along, across) if abs(z + 0.5) > abs(x + 0.5) else (across, along)


# ---------------------------------------------------------------------------------------------------------------
# The map, the doors, the boards


def map_board(cv):
    """The hub map ahead-left of the arrival, just off the north avenue so the way north stays open: a framed board
    three wide facing the landing, the welcome note on its stand at its right end, the Porter beside that on the
    avenue's edge, and the temple's statue on a plinth across the avenue to match it."""
    z = -7
    x0 = m(9)
    for x in (x0, x0 + 4):
        pillar(cv, x, z, 3, bh.MARBLE_PILLAR_BASE, bh.MARBLE_PILLAR)
    cv.fill(x0 + 1, 1, z, x0 + 3, 1, z, bh.MARBLE_DECO)
    for x in range(x0 + 1, x0 + 4):
        cv.put(x, 2, z, bh.MAP_BOARD, ck.facing("S"))
    cv.fill(x0, 3, z, x0 + 4, 3, z, bh.MARBLE_ORNATE)
    cv.put(x0 + 2, 4, z, bh.LANTERN)
    cv.mark("Map_Board", (x0 + 2, 1, z), "S", ((x0, 1, z), (x0 + 4, 4, z)))
    cv.put(x0 + 5, 1, z + 1, bh.MARBLE_DECO)
    cv.put(x0 + 5, 2, z + 1, bh.LORE_WELCOME, ck.facing("S"))
    cv.put(m(x0 + 2), 1, z, bh.MARBLE_ORNATE)
    cv.put(m(x0 + 2), 2, z, bh.STATUE, ck.facing("S"))


def temple_door(cv):
    """The way back to the temple, ahead-left of the arrival: a marble niche round a portal pad in the temple's own
    gateway shape, its pale braziers either side, the goblins' painting of the temple on its back wall."""
    cx, cz = m(15), m(15)
    bh.niche(cv, cx, cz, bh.MARBLE_BRICK, bh.MARBLE_ORNATE, bh.MARBLE_HALF)
    cv.fill(cx - 2, 0, cz - 2, cx + 2, 0, cz + 2, bh.MARBLE_ORNATE)
    cv.put(cx, 1, cz - 1, bh.DOOR_TEMPLE, ck.facing("S"))
    cv.put(cx - 1, 3, cz - 2, "Goblin_Painting_ForgottenTemple", ck.facing("S"))
    for x in (cx - 4, cx + 4):
        cv.put(x, 1, cz + 2, bh.BRAZIER)
    cv.put(cx, 6, cz - 1, bh.MARBLE_ORNATE)
    cv.put(cx, 7, cz - 1, bh.LANTERN)
    for x in (cx - 4, cx + 4):
        cv.put(x, 1, cz - 3, bh.MOSS)
        cv.put(x, 2, cz - 3, bh.MOSS_RUG)


def overworld_door(cv):
    """The way out to the overworld, ahead-right of the arrival: a goblin-built iron niche round the same pad, goblin
    braziers, a tall pipe and the goblins' painting of a traveller."""
    cx, cz = 15 - 1, m(15)
    bh.niche(cv, cx, cz, bh.IRON, bh.IRON_ORNATE, bh.IRON_HALF)
    cv.fill(cx - 2, 0, cz - 2, cx + 2, 0, cz + 2, bh.IRON_SMOOTH)
    cv.put(cx, 1, cz - 1, bh.DOOR_OVERWORLD, ck.facing("S"))
    cv.put(cx - 1, 3, cz - 2, "Goblin_Painting_Portal", ck.facing("S"))
    for x in (cx - 4, cx + 4):
        cv.put(x, 1, cz + 2, bh.GOBLIN_BRAZIER)
    column(cv, cx + 4, cz - 3, 1, 8, bh.PIPE_GLOWY)
    cv.put(cx - 4, 1, cz - 3, bh.IRON_STACK)
    cv.put(cx - 4, 2, cz - 3, bh.GOBLIN_POT)


def notice_boards(cv):
    """The boards behind the arrival, a pair either side of the south avenue, each framed like the map and lit, a bench
    before each pair."""
    z = 13
    for x0 in (m(13), 8):
        for x in (x0, x0 + 5):
            pillar(cv, x, z, 3, bh.MARBLE_PILLAR_BASE, bh.MARBLE_PILLAR)
        cv.fill(x0 + 1, 1, z, x0 + 4, 1, z, bh.MARBLE_DECO)
        for x in range(x0 + 1, x0 + 5):
            cv.put(x, 2, z, bh.NOTICE_BOARD)
        cv.fill(x0, 3, z, x0 + 5, 3, z, bh.MARBLE_ORNATE)
        cv.put(x0 + 2, 4, z, bh.LANTERN)
        cv.put(x0 + 3, 4, z, bh.LANTERN)
        cv.mark("Notice_Board_" + ("West" if x0 < 0 else "East"), (x0 + 2, 1, z), "N", ((x0, 1, z), (x0 + 5, 4, z)))
        cv.put(x0 + 2, 1, z - 3, bh.BENCH, ck.facing("S"))


# ---------------------------------------------------------------------------------------------------------------
# The corners


def garden(cv, sx, sz):
    """A corner behind the ring: an old beech (the game's own), a mossy boulder, a Kweebec lantern either side, and
    (south-west) the temple's statue with a bench under the tree; the north-east one holds the temple's old quartzite
    fountain (the Enkindled's, the game's own) instead of the beech, and the south-east one is still the goblins'."""
    cx = 25 if sx > 0 else m(25)
    cz = 25 if sz > 0 else m(25)
    salt = "garden%d%d" % (sx, sz)
    if (sx, sz) == (1, -1):
        bh.vanilla(cv, cx + 1, 0, cz - 1, bh.FOUNTAIN, salt, turns=0)
        cv.put(cx - 5, 1, cz + 4, bh.KWEEBEC_LANTERN, over=False)
        return
    bh.vanilla(cv, cx - sx, 0, cz - sz, bh.BEECHES, salt)
    cv.mark("Garden_Tree_" + bh.corner(cx, cz), (cx - sx, 1, cz - sz), "S" if cz < 0 else "N",
            bh.spawned_box(cv, cx - sx, cz - sz))
    bh.vanilla(cv, cx - sx, 0, cz - sz * 5, bh.MOSSY_STONES, salt + "b")
    cv.put(cx - sx * 2, 1, cz + sz * 3, bh.KWEEBEC_LANTERN, over=False)
    cv.put(cx + sx * 3, 1, cz - sz * 2, bh.KWEEBEC_LANTERN, over=False)
    if (sx, sz) == (-1, 1):
        cv.put(cx + sx * 2, 1, cz - sz * 4, bh.STATUE, ck.facing("N"), over=False)
        cv.put(cx + 5, 1, cz + 3, bh.BENCH, ck.facing("N"), over=False)
    crystals = ck.pick(bh.VOID_CRYSTALS, salt + "c")
    cv.put(cx - sx * 4, 1, cz + sz * 1, crystals(cx, 1, cz), over=False)


def kweebec_corner(cv):
    """The Kweebecs' bit of the old garden, north-west: a pot, a lantern and their note on its stand."""
    x, z = m(20), m(21)
    cv.put(x, 1, z, bh.MARBLE_DECO, over=False)
    cv.put(x, 2, z, bh.LORE_KWEEBEC, ck.facing("E"))
    cv.put(x - 1, 1, z, bh.TEMPLE_POT, over=False)
    cv.put(x, 1, z + 1, bh.KWEEBEC_LANTERN, over=False)


def goblin_corner(cv):
    """The south-east quarter of the ring, a job half done: its first arch stands, the great one springs in stone from
    both its posts and wants its middle, where timber centring waits under the gap for the stone the crane holds; the
    last post stands alone. Round it the goblins' yard: marble cut and stacked, iron, crates, their pipe and
    their work order on its table under a leather awning."""
    place, bays = quarter(1, 1)
    wood, prop = "Wood_Hardwood_Planks", "Wood_Hardwood_Beam"
    post(cv, 18, 6)
    post(cv, 16, 10)
    post(cv, 6, 18, CAPITAL)
    post(cv, 10, 16)
    for x, z, y in ((18, 6, COURSE + 1), (6, 18, CAPITAL + 1), (16, 10, COURSE + 1), (10, 16, COURSE + 1)):
        cv.put(x, y, z, bh.LANTERN)
    small, great = bays[0][1], bays[1][1]
    for c, head in zip(small, ms.bay_heads(small, SPRING, RISE[0])):
        for y in range(head + 1, COURSE + 1):
            cv.put(c[0], y, c[1], bh.MARBLE_BRICK if y == COURSE else bh.MARBLE)
    bay_seat(cv, place, small, 0)
    mark_arch(cv, place, small, 0)
    heads = ms.bay_heads(great, SPRING, RISE[1])
    laid = 4                                        # how many cells of the great arch are stone from either post
    for k, (c, head) in enumerate(zip(great, heads)):
        left = min(k, len(great) - 1 - k)
        if left < laid:                             # its course steps back towards the gap, as masons leave it
            for y in range(head + 1, COURSE + 2 - (left == laid - 1) - (left == laid - 2)):
                cv.put(c[0], y, c[1], bh.MARBLE_BRICK if y == COURSE + 1 else bh.MARBLE)
        else:
            cv.put(c[0], head, c[1], wood)          # the centring the middle stones will be laid on
    for k in (laid - 1, len(great) - laid):         # its two props under the last stones, a tie between them
        cv.put(great[k][0], heads[k], great[k][1], wood)
        column(cv, great[k][0], great[k][1], 1, heads[k] - 1, prop)
    for k in range(laid, len(great) - laid):
        cv.put(great[k][0], SPRING, great[k][1], wood + "_Half")
    for k in (laid - 1, len(great) - laid):         # each prop whole where the tie meets it
        cv.put(great[k][0], SPRING, great[k][1], wood)
    bh.scaffold_tower(cv, 9, 15, 3, (3,))
    # the crane, its chain over the gap: the arm runs west along z 13, the stone hangs over (13, 13)
    crane_x, crane_z, reach = 21, 13, 9
    bh.crane(cv, crane_x, crane_z, 17, reach, bh.MARBLE_ORNATE)
    for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)):
        cv.put(crane_x + dx, 1, crane_z + dz, bh.IRON_HALF)
    # the yard: trodden earth, a slab begun, stock in stacks against each other
    earth = ck.pick(bh.SITE_GROUND, "goblin-yard")
    for z in range(16, 31):
        for x in range(9, 31):
            r = math.hypot((x - 17.5) / 1.15, z - 20.5) + (salted_noise(x, z, 3, "goblin-yard/edge") - 0.5) * 4
            if r <= 7.5 and cv.get(x, 0, z) == bh.GRASS:
                cv.put(x, 0, z, earth(x // 2, 0, z // 2))
    cv.fill(10, 0, 19, 14, 0, 23, bh.QUARTZ_SMOOTH)
    column(cv, 12, 20, 1, 3, bh.PIPE)
    for x, y, z, block in ((14, 1, 19, bh.IRON_STACK), (15, 1, 19, bh.IRON_STACK), (15, 2, 19, bh.IRON_STACK),
                           (18, 1, 23, bh.CRATE), (19, 1, 23, bh.CRATE), (18, 2, 23, bh.CRATE), (18, 1, 24, bh.BARREL),
                           (20, 1, 24, bh.SCRAP), (12, 1, 25, bh.SCRAP), (17, 1, 19, bh.QUARTZ_HALF)):
        cv.put(x, y, z, block)
    for x0, z0, x1, z1, high in ((18, 16, 20, 17, 2), (18, 18, 19, 19, 1), (21, 18, 22, 19, 2), (22, 16, 22, 17, 1)):
        for y in range(1, high + 1):
            cv.fill(x0, y, z0, x1 - (y > 1), y, z1, bh.MARBLE_BRICK if x0 < 21 else bh.QUARTZ)
    cv.put(18, 3, 16, bh.MARBLE_PILLAR)
    cv.put(21, 3, 18, bh.GOBLIN_BRAZIER)
    cv.put(19, 1, 21, bh.MARBLE_PILLAR)
    cv.put(20, 1, 21, bh.MARBLE_PILLAR)
    rubble = ck.pick(bh.RUBBLE, "concourse-site")
    for x, z in ((11, 24), (16, 22), (14, 16), (21, 21), (12, 17)):
        cv.put(x, 1, z, rubble(x, 1, z), over=False)
    cv.put(8, 1, 23, bh.GOBLIN_TABLE)
    cv.put(8, 2, 23, bh.LORE_WORK_ORDER, ck.facing("W"))
    cv.put(8, 2, 24, bh.GOBLIN_CANDLE)
    cv.put(7, 1, 23, bh.GOBLIN_STOOL)
    bh.stall(cv, "z", 7, 22, 25, "W", "Leather", depth=2)


def drifts(cv):
    """Flowers and grass over the gardens' turf, each kind in a drift of its own, thickest along the ring's foot."""
    picks = [(top, ck.pick(options, "drift%d" % n)) for n, (top, options) in enumerate(DRIFTS)]
    for z in range(cv.lo, cv.hi + 1):
        for x in range(cv.lo, cv.hi + 1):
            if cv.get(x, 0, z) != bh.GRASS or (x, 1, z) in cv.cells or near_prefab(cv, bh.prefab_roots(), x, z):
                continue
            r = math.hypot(x + 0.5, z + 0.5)
            if salted_noise(x, z, 1, "drift-roll") > (0.75 if r < 23 else 0.3 + 0.35 * salted_noise(x, z, 4, "thick")):
                continue
            kind = salted_noise(x, z, 6, "drift-kind")
            cv.put(x, 1, z, next(p for top, p in picks if kind <= top)(x, 1, z))


def moss(cv):
    """Moss creeping over the paving under the arches and on the verges, never on the avenues."""
    patch = ck.pick([(bh.MOSS_RUG, 1), (None, 10)], "moss")
    for z in range(cv.lo + 1, cv.hi):
        for x in range(cv.lo + 1, cv.hi):
            if min(abs(x + 0.5), abs(z + 0.5)) > AVENUE and (x, 1, z) not in cv.cells and \
                    cv.get(x, 0, z) in (bh.MARBLE, bh.MARBLE_BRICK) and not near_prefab(cv, bh.prefab_roots(), x, z):
                b = patch(x, 1, z)
                if b:
                    cv.put(x, 1, z, b)
