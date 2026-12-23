"""The lamps along the hub's broad streets: LAMPS, each one design, and where each stands. hub_streets.py calls `plan`
once its bays are laid, then `draw`; run build_hub.py, never this file.

A street has a slot for a lamp every seven blocks or so (SLOTS), the slots taking turns between its two sides. Which
design stands in a slot leans by the quarter of the hub, and none comes back within LAMP_APART blocks, measured from
foot to foot. A lamp stands in the gutter, one cell deep and three long at most, clear of every way in, bench
and tree. Beside the lamps stand the posts a season hangs its lines between (SPANS): facing pairs, all of one height, a
few of them carrying the lamp of their slot and the rest a pennant, a basket or nothing.

A new design is one function here and one line in LAMPS. Its light stands on or hangs from a full block: a beam laid on
its side holds nothing, and a light drops when a player switches it.
"""
from collections import namedtuple

import build_hub as bh
from hub_bays import CROWN_REACH
from buildkit import canvas as ck
from buildkit import light
from buildkit.shapes import one_of

SPAN_ROW = 9                # the row a line between a pair of posts ties to
SPANS = (8, 22, 50, 65, 93, 108)    # where a pair of posts stands, in cells out from the street's middle, both ways
SLOTS = (8, 15, 22, 29, 50, 57, 65, 72, 86, 93, 101, 108)   # ...and where a lamp does, on one side or the other
SHIFT = 6                   # how far along the street a lamp may stand from its slot
LAMP_APART = 42             # the same design never stands nearer to itself than this
ELBOW = 4                   # nor any two lamps of a street, counted along it, on whichever side each stands, than this
POSTS = {   # the posts of a pair: foot, the shaft's lower and upper half, head, and the half block of an arm
    "marble": (bh.MARBLE_PILLAR_BASE, "Rock_Marble_Brick_Beam", "Rock_Marble_Brick_Beam", bh.MARBLE_ORNATE,
               "Rock_Marble_Brick_Half"),
    "timber": (bh.QUARTZ_PILLAR_BASE, "Rock_Quartzite_Brick_Beam", "Wood_Darkwood_Beam", "Wood_Darkwood_Ornate",
               "Wood_Darkwood_Planks_Half"),
}
POST_OF = {"North": "marble", "South": "marble", "West": "timber", "East": "timber"}
STONES = {"North_West": (bh.MARBLE_BRICK, "Rock_Marble_Brick_Half"), "North_East": (bh.QUARTZ, bh.QUARTZ_HALF),
          "South_West": (bh.QUARTZ_COBBLE, "Rock_Quartzite_Cobble_Half"),
          "South_East": ("Rock_Marble_Cobble", "Rock_Marble_Cobble_Half")}


def span_post(f, post):
    """One post of a pair, on a one-cell frame that faces the way."""
    foot, low, high, head, _ = POSTS[post]
    f.put(0, 1, 0, foot)
    f.column(0, 0, 2, 4, low)
    f.column(0, 0, 5, SPAN_ROW - 1, high)
    f.put(0, SPAN_ROW, 0, head)


def reach_out(f, d, y, block, boss):
    """An arm of `block` on side `d` of a shaft. A shaft is a beam, too thin to touch what stands in the next cell, so it
    swells to the full block `boss` in the arm's row."""
    f.put(0, y, 0, boss)
    f.put(d, y, 0, block)


# ---------------------------------------------------------------------------------------------------------------
# What a post without a lamp carries, on its side `d` (1 or -1), never toward the other post


def pennant(f, post, d, cloth):
    reach_out(f, d, 8, POSTS[post][4], POSTS[post][3])
    for y in (6, 7):
        f.put(d, y, 0, "Cloth_Block_Wool_" + cloth)


def basket(f, post, d, cloth):
    reach_out(f, d, 5, POSTS[post][3], POSTS[post][3])
    f.put(d, 6, 0, "Plant_Leaves_Beech")
    f.put(d, 7, 0, "Plant_Flower_Bushy_White" if cloth == "Blue" else "Plant_Flower_Bushy_Red")


def plain(f, post, d, cloth):
    pass


CARRIED = (pennant, basket, plain, plain)     # taken in turn along a street: every second post is left bare
CLOTHS = {"North_West": "Blue", "North_East": "Yellow", "South_West": "Red", "South_East": "Green"}


# ---------------------------------------------------------------------------------------------------------------
# The lamps, each on a one-cell frame that faces the way, `d` the side (1 or -1) it leans to, `stone` its quarter's
# (block, half). Each returns the top row it reaches.


def tall(f, post, d, stone):
    """A pair's post with its lanterns at its head."""
    span_post(f, post)
    if post == "marble":
        for i in (-1, 1):
            f.put(i, SPAN_ROW, 0, "Rock_Marble_Brick_Half")
            f.put(i, SPAN_ROW - 1, 0, bh.LANTERN + "_Ceiling")
        f.put(0, SPAN_ROW + 1, 0, bh.LANTERN)
        return SPAN_ROW + 1
    f.put(0, SPAN_ROW, 1, "Wood_Darkwood_Planks_Half")
    f.put(0, SPAN_ROW - 1, 1, "Deco_Lantern_Ceiling")
    reach_out(f, d, SPAN_ROW - 2, "Wood_Darkwood_Planks_Half", "Wood_Darkwood_Ornate")
    f.put(d, SPAN_ROW - 3, 0, "Deco_Lantern_Ceiling")
    return SPAN_ROW


def arm(f, post, d, stone):
    """A pair's post with one lantern hung low on a short arm."""
    span_post(f, post)
    for y in (6, 7):
        reach_out(f, d, y, POSTS[post][3 if y == 6 else 4], POSTS[post][3])
    f.put(d, 5, 0, (bh.KWEEBEC_LANTERN if post == "marble" else "Deco_Lantern") + "_Ceiling")
    return SPAN_ROW


def hanging(f, post, d, stone):
    """A short post, a lantern hung under its arm at a rider's shoulder."""
    f.put(0, 1, 0, bh.QUARTZ_PILLAR_BASE)
    f.column(0, 0, 2, 5, "Wood_Darkwood_Beam")
    f.put(0, 6, 0, "Wood_Darkwood_Planks_Half")
    reach_out(f, d, 5, "Wood_Darkwood_Ornate", "Wood_Darkwood_Ornate")
    f.put(d, 4, 0, "Deco_Lantern_Ceiling")
    return 6


def bracket(f, post, d, stone):
    """A stone pier with a buttress to one side and a lantern under a bracket on the other."""
    block, half = stone
    f.column(0, 0, 1, 3, block)
    f.put(0, 4, 0, bh.QUARTZ_DECO)
    f.put(0, 5, 0, half)
    f.put(-d, 1, 0, block)
    f.put(-d, 2, 0, half)
    f.put(d, 4, 0, block)
    f.put(d, 3, 0, "Deco_Lantern_Ceiling")
    return 5


def low(f, post, d, stone):
    """A lantern left on a low stone."""
    block, half = stone
    f.put(0, 1, 0, block)
    f.put(d, 1, 0, half)
    f.put(0, 2, 0, bh.KWEEBEC_LANTERN)
    return 2


def goblin(f, post, d, stone):
    """The builders' fire: a brazier on an iron stand."""
    f.put(0, 1, 0, bh.IRON)
    f.put(0, 2, 0, bh.IRON_ORNATE)
    f.put(0, 3, 0, bh.GOBLIN_BRAZIER)
    f.put(d, 1, 0, bh.IRON_HALF)
    return 3


def bowl(f, post, d, stone):
    """A wide bowl of fire on a carved plinth."""
    f.put(0, 1, 0, bh.QUARTZ_DECO)
    for i in (-1, 1):
        f.put(i, 1, 0, bh.QUARTZ_HALF)
    f.put(0, 2, 0, bh.QUARTZ)
    f.put(0, 3, 0, "Furniture_Jungle_Brazier")
    return 3


def pillar(f, post, d, stone):
    """A short column of the old temple with its lantern on its head."""
    f.put(0, 1, 0, bh.MARBLE_PILLAR_BASE)
    f.column(0, 0, 2, 3, bh.MARBLE_PILLAR)
    f.put(0, 4, 0, bh.MARBLE_ORNATE)
    f.put(0, 5, 0, bh.LANTERN)
    return 5


def gallows(f, post, d, stone):
    """A lantern hung in a small gate of light timber."""
    for i in (-1, 1):
        f.column(i, 0, 1, 4, "Wood_Goldenwood_Beam")
        f.put(i, 5, 0, "Wood_Goldenwood_Planks_Half")
    f.put(0, 5, 0, "Wood_Goldenwood_Ornate")
    f.put(0, 4, 0, "Deco_Lantern_Ceiling")
    return 5


Lamp = namedtuple("Lamp", "draw on_post under weights")
LAMPS = {   # the design, whether it needs a pair's post, whether it is low enough for the room under a tree's crown, its
            # weight in each quarter (hub_streets.QUARTERS' order)
    "tall": Lamp(tall, True, False, (2, 2, 2, 2)),
    "arm": Lamp(arm, True, False, (3, 3, 3, 3)),
    "hanging": Lamp(hanging, False, False, (4, 2, 4, 2)),
    "bracket": Lamp(bracket, False, False, (3, 3, 3, 4)),
    "low": Lamp(low, False, True, (4, 2, 2, 5)),
    "goblin": Lamp(goblin, False, True, (1, 7, 2, 1)),
    "bowl": Lamp(bowl, False, True, (2, 3, 4, 3)),
    "pillar": Lamp(pillar, False, False, (4, 2, 1, 5)),
    "gallows": Lamp(gallows, False, False, (4, 2, 4, 1)),
}


# ---------------------------------------------------------------------------------------------------------------
# Where they stand


Stand = namedtuple("Stand", "street t s design")
SEATS = ("shade_tree",)     # the bays whose bench, beside its tree, looks at the way: no lamp stands before one


def both_ways(streets, street, places):
    """The cells along the street of `places`, counted out from its middle both ways, that lie on it."""
    return sorted(t for n in places for t in (n, -1 - n) if streets.edge(*street.cell(t, 0)) >= 8)


def foot(hs, street, t, s):
    """The cell (x, z) of the gutter a lamp of `street` stands in, `t` along it on side `s`."""
    return street.cell(t, hs.GUTTER if s > 0 else -1 - hs.GUTTER)


def plan(hs, streets, bays):
    """The lamps of the four broad streets, [Stand] in order along each. `hs` is hub_streets, `bays` its plan."""
    order = [s.name for s in streets.broad]
    slots = []
    for street in streets.broad:        # begun on the side that keeps the most slots on their own
        begun = [_slots(hs, streets, street, bays, side) for side in (-1, 1)]
        slots += min(begun, key=lambda row: sum(a == b for a, b in zip(_sides(row), _sides(row)[1:])))
    for attempt in range(4000):
        salt = "lamps%d" % attempt
        drawn = hs.lay_apart(slots, salt, LAMP_APART)
        if drawn is not None:
            out = sorted((Stand(*option[2:], name) for _, name, option in drawn),
                         key=lambda l: (order.index(l.street.name), l.t))
            if all(evenly([l for l in out if l.street is street]) for street in streets.broad):
                return out
    raise ck.DrawError("no way found to lay the lamps of hub_lamps.LAMPS %d blocks apart" % LAMP_APART)


def evenly(lamps):
    """Do the lamps of one street, in order along it, stand ELBOW blocks apart at least, whichever side each is on, and
    never more than two in a row on one side?"""
    return all(b.t - a.t >= ELBOW for a, b in zip(lamps, lamps[1:])) \
        and not any(a.s == b.s == c.s for a, b, c in zip(lamps, lamps[1:], lamps[2:]))


def _sides(row):
    return [next(iter(left.values()))[4] for _, left in row]


def _slots(hs, streets, street, bays, side):
    """[(its cell in the street's middle, {design: (weight, the lamp's cell there, street, t, side)})] of each slot of
    `street`. The slots take turns between the two sides, `side` first; one goes to the other side only when no design at
    all fits its own."""
    spans = both_ways(streets, street, SPANS)
    shut = {-1: set(), 1: set()}            # the gutter cells no lamp of its own foot may take, by side
    crowns = {-1: set(), 1: set()}          # ...and those only a low one may
    for bay in bays:
        if bay.street is street:
            reach = CROWN_REACH[len(bay.trees)]
            for i in bay.trees:
                at = bay.along(i)
                crowns[bay.s] |= set(range(at - reach, at + reach + 1))
                shut[bay.s] |= {at} | (set(range(at - 5, at + 6)) - {at - 1, at + 1} if bay.kind in SEATS else set())
    for s in (-1, 1):
        for t in spans:
            shut[s] |= {t - 1, t, t + 1}
        shut[s] |= hs.gutter_gaps(streets, street, s)
    slots = both_ways(streets, street, SLOTS)
    out, stood = {}, []
    # The slots beside no post first: they have the less room, so the others keep ELBOW blocks off where these stand.
    for t in sorted(slots, key=lambda t: (t in spans, t)):
        lean, own = hs.leaning(*street.cell(t, 0)), side * (-1) ** slots.index(t)
        near = [at for at in sorted(range(t - SHIFT, t + SHIFT + 1), key=lambda a: (abs(a - t), a))
                if hs.two_lots(streets, street, at) == hs.two_lots(streets, street, t)
                and all(abs(at - other) >= ELBOW for other in stood)]
        for s in (own, -own):
            left = {}
            for name, lamp in LAMPS.items():
                taken = shut[s] if lamp.under else shut[s] | crowns[s]
                at = (t if t in spans else None) if lamp.on_post else next(
                    (a for a in near if not {a - 1, a, a + 1} & taken), None)
                if at is not None:
                    left[name] = (int(100 * sum(a * w for a, w in zip(lean, lamp.weights))) or 1,
                                  foot(hs, street, at, s), street, at, s)
            if left:
                break
        out[t] = (street.cell(t, 0), left)
        if t not in spans:
            stood += [option[3] for option in left.values()]
    return [out[t] for t in slots]


def draw(hs, tiles, streets, lamps):
    """Every pair's posts and every lamp, marked: each pair as one span a line may be hung across, each lamp by its cell
    and the box it fills."""
    carried = {(l.street.name, l.t, l.s) for l in lamps if LAMPS[l.design].on_post}
    for street in streets.broad:
        for n, t in enumerate(both_ways(streets, street, SPANS), 1):
            for s in (-1, 1):
                if (street.name, t, s) in carried:
                    continue
                f = street.frame(tiles, s, t, t, hs.GUTTER)
                span_post(f, POST_OF[street.name])
                at = f.at(0)
                CARRIED[(n + (s > 0) * 2 + ("NSWE".index(street.name[0]))) % len(CARRIED)](
                    f, POST_OF[street.name], one_of((-1, 1), "carried", at[0], 0, at[1]), CLOTHS[hs.quarter(*at)])
            a, b = street.cell(t, -1 - hs.GUTTER), street.cell(t, hs.GUTTER)
            name = "Street_Span_%s_%d" % (street.name, n)
            tiles.mark(name, (a[0], 1, a[1]), "E" if street.along_x else "S", ((a[0], 1, a[1]), (b[0], SPAN_ROW, b[1])))
            tiles.spans.append(name)
    for l in lamps:
        f = l.street.frame(tiles, l.s, l.t, l.t, hs.GUTTER)
        x, z = f.at(0)
        top = LAMPS[l.design].draw(f, POST_OF[l.street.name], one_of((-1, 1), "lamp-lean", x, 0, z), STONES[hs.quarter(x, z)])
        tiles.mark(hs.numbered(tiles, "Lamp", hs.two_lots(streets, l.street, l.t)), (x, 1, z), f.front,
                   f.box(-1, 1, 0, 1, top, 1))


# ---------------------------------------------------------------------------------------------------------------
# The glowing stones in the paving


DIM = 7                     # the light a cell of the way is given at least, by the lamps in the street and its floor


def rosette(a, c):
    """A small round of pale and dark stone, two glowing stones at its heart."""
    u = abs(c + 0.5)
    return "bright" if a == 0 and u < 1 else "pale" if abs(a) + u < 2 else "dark" if abs(a) + u < 3 else None


def runner(a, c):
    """A pale line down the way's worn middle, dark at both ends, two glowing stones halfway along it."""
    return None if abs(c + 0.5) > 1 else "bright" if a == 0 else "pale" if abs(a) < 3 else "dark" if abs(a) == 3 else None


INLAYS = (rosette, runner)      # taken by turns; each (row, cell across) -> the stone laid there or None


def light_floor(hs, tiles, streets, street, look, bands):
    """An inlay with glowing stones at its heart, in the street's own pale and dark stone, wherever the lamps in its
    gutters and the stones its `bands` already hold leave a cell under DIM; clear of the bands and the lanes' rounds
    where the light reaches from there. Counted by steps from each light, as the game counts them in the open."""
    lights = []
    for cv in tiles.canvases:
        for (x, y, z), cell in cv.cells.items():
            if 0 <= y <= 12 and -1 - hs.GUTTER <= street.coords(x, z)[1] <= hs.GUTTER:
                colour = light.look(cv.info, cell[0])[1]
                if colour:
                    lights.append(street.coords(x, z) + (y, max(colour)))

    def dim(t):
        near = [l for l in lights if abs(l[0] - t) < 14]
        return any(max([level - abs(t - a) - abs(c - b) - abs(y - 1) for a, b, y, level in near] or [0]) < DIM
                   for c in range(-hs.CLEAR, hs.CLEAR))
    span = {t for t in range(streets.hub.lo + hs.RING, streets.hub.hi - hs.RING + 1)
            if streets.part(*street.cell(t, 0))[0] == "broad"}
    drawn = set(bands) | {m + k for m, _ in streets.mouths(street) for k in range(-hs.CLEAR - 1, hs.CLEAR + 1)}
    stones = {"bright": hs.BRIGHT, "pale": look.pale, "dark": look.dark}
    turn = 0
    for t in sorted(span):
        if not dim(t):
            continue
        near = [a for a in (t + 3, t + 2, t + 1, t, t - 1, t - 2, t - 3) if a in span]
        at = min(near, key=lambda a: sum(a + k in drawn for k in (-2, -1, 0, 1, 2)) * 10 + near.index(a))
        for a in range(-3, 4):
            for c in range(-3, 3):
                stone = INLAYS[turn % 2](a, c)
                x, z = street.cell(at + a, c)
                if stone and at + a in span and (a == 0 or at + a not in drawn) and tiles.get(x, 0, z) != hs.BRIGHT:
                    tiles.put(x, 0, z, stones[stone])
                    if stone == "bright":
                        lights.append((at + a, c, 0, 14))
        turn += 1
