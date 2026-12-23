"""What frames the way into a small lot of the hub: a tall piece on one side of it and a low one on the other, on the
lane's own ground against the lot's edge, and in the gap of the lot's fence the quarter's gateway over the way, with the
lot's sign inside it.

A quarter has one shape of gateway (GATEWAYS): a leafed arbor, the goblins' iron gantry, a cloth roof on poles, two broken
columns. It has three sets of pieces (GATES), which also give the gateway its stone or wood and its dress. The four lots of
a quarter take the sets by turns from a rolled start, so two neighbours never look alike. A new set is one tall and one low
function here and one more line in GATES.

A piece is drawn in `Side`'s cells: `a` 0 beside the way and 1 one further along the lane, `b` 0 against the lot and 1 one
out toward the walk. It keeps to those four columns, and a player walks past it on every other side.
"""
from collections import namedtuple

import build_hub as bh
from buildkit import canvas as ck
from buildkit.shapes import column, one_of

CRATE = "Furniture_Village_Crate"
BASKET = "Halloween_Basket_Straw"
PLANKS, WISTERIA, BEECH = "Wood_Goldenwood_Planks", "Plant_Leaves_Wisteria_Wild", "Plant_Leaves_Beech"
MOSSY, OLD = "Rock_Stone_Brick_Mossy", "Rock_Marble_Cobble"


class Side:
    """One side of a way in: `at(a, b)` gives its cells, `shine` puts the quarter's lamp up, `lit` says whether this
    side carries one."""

    def __init__(self, tiles, at, front, along_x, lit, shine):
        self.tiles, self.at, self.front, self.along_x, self.lit, self.shine = tiles, at, front, along_x, lit, shine

    def put(self, a, y, b, block, rotation=0):
        x, z = self.at(a, b)
        self.tiles.put(x, y, z, block, rotation)

    def column(self, a, b, y0, y1, block):
        for y in range(y0, y1 + 1):
            self.put(a, y, b, block)

    def rail(self, a, y, b, block):
        """A fence that runs along the lane."""
        self.put(a, y, b, block, 0 if self.along_x else 1)

    def lamp(self, post, cap):
        """The post beside the way, the quarter's lamp on it, or `cap` on a side with no lamp."""
        self.put(0, 1, 0, post)
        if self.lit:
            x, z = self.at(0, 0)
            self.shine(x, 2, z)
        elif cap:
            self.put(0, 2, 0, cap)


# ---------------------------------------------------------------------------------------------------------------
# The gardens


def trellis_post(s, post):
    s.lamp(post, "Plant_Flower_Bushy_White")
    s.column(1, 0, 1, 3, "Wood_Goldenwood_Beam")
    s.put(1, 4, 0, WISTERIA)
    s.put(1, 1, 1, PLANKS)
    s.put(1, 2, 1, "Plant_Flower_Bushy_Violet")


def planter(s, _):
    for a, flower in ((0, "Plant_Flower_Bushy_White"), (1, "Plant_Flower_Bushy_Violet")):
        s.put(a, 1, 0, PLANKS)
        s.put(a, 2, 0, flower)
    s.put(1, 1, 1, "Furniture_Village_Pot")


def clipped_post(s, post):
    s.lamp(post, bh.TEMPLE_POT)
    s.column(1, 0, 1, 3, BEECH)
    s.put(1, 1, 1, BEECH)


def clipped_step(s, _):
    s.put(0, 1, 0, BEECH)
    s.column(1, 0, 1, 2, BEECH)
    s.put(1, 1, 1, "Plant_Flower_Bushy_Red")


def urn_post(s, post):
    s.lamp(post, "Plant_Flower_Orchid_Pink")
    s.put(1, 1, 0, post)
    s.put(1, 2, 0, bh.TEMPLE_POT)
    s.put(1, 1, 1, "Rock_Marble_Brick_Half")


def urns(s, post):
    s.put(0, 1, 0, bh.TEMPLE_POT)
    s.put(1, 1, 0, post)
    s.put(1, 2, 0, "Plant_Bush_Green")
    s.put(1, 1, 1, "Plant_Fern")


# ---------------------------------------------------------------------------------------------------------------
# The builders' yard


def stone_courses(s, post):
    s.lamp(post, bh.QUARTZ_HALF)
    s.column(1, 0, 1, 2, bh.QUARTZ_SMOOTH)
    s.put(1, 3, 0, bh.QUARTZ_HALF)
    s.put(1, 1, 1, bh.QUARTZ_HALF)


def tool_rack(s, _):
    for a in (0, 1):
        for y in (1, 2):
            s.rail(a, y, 0, "Wood_Deadwood_Fence")
    s.put(1, 1, 1, "Deco_Bucket")


def pipe_ends(s, post):
    s.lamp(post, bh.IRON_HALF)
    s.column(1, 0, 1, 3, "Metal_Goblin_Iron_Pipe_Long")
    s.put(1, 4, 0, "Metal_Goblin_Iron_Pipe_Chimney")
    s.put(1, 1, 1, bh.IRON_STACK)


def rods(s, _):
    s.put(0, 1, 0, bh.IRON_STACK)
    s.column(1, 0, 1, 2, bh.IRON_STACK)
    s.put(1, 1, 1, bh.GOBLIN_STOOL)


def shoring(s, post):
    s.lamp(post, "Wood_Deadwood_Planks_Half")
    s.column(1, 0, 1, 3, "Wood_Deadwood_Beam")
    s.put(1, 4, 0, bh.IRON_HALF)
    s.put(1, 1, 1, bh.CRATE)


def sawn_boards(s, _):
    s.put(0, 1, 0, PLANKS)
    s.put(1, 1, 0, PLANKS)
    s.put(1, 2, 0, "Wood_Goldenwood_Planks_Half")
    s.put(1, 1, 1, bh.BARREL)


# ---------------------------------------------------------------------------------------------------------------
# The market


def cloth_post(s, post):
    s.lamp(post, BASKET)
    s.column(1, 0, 1, 3, "Wood_Hardwood_Beam")
    s.put(1, 4, 0, "Wood_Hardwood_Ornate")
    s.put(1, 5, 0, BASKET)
    s.put(1, 1, 1, CRATE)


def crate_stack(s, _):
    s.put(0, 1, 0, CRATE)
    s.put(0, 2, 0, "Plant_Crop_Tomato_Item")
    s.column(1, 0, 1, 2, CRATE)
    s.put(1, 1, 1, BASKET)


def barrel_stack(s, post):
    s.lamp(post, BASKET)
    s.column(1, 0, 1, 2, bh.BARREL)
    s.put(1, 1, 1, bh.SACK)


def barrel_low(s, _):
    s.put(0, 1, 0, bh.SACK)
    s.put(1, 1, 0, bh.BARREL)
    s.put(1, 2, 0, "Plant_Crop_Lettuce_Item")
    s.put(1, 1, 1, bh.BARREL)


def hay_stack(s, post):
    s.lamp(post, BASKET)
    s.column(1, 0, 1, 2, "Ingredient_Hay")
    s.put(1, 3, 0, BASKET)
    s.put(1, 1, 1, "Plant_Crop_Pumpkin_Item")


def hay_low(s, _):
    s.put(0, 1, 0, "Plant_Crop_Pumpkin_Item")
    s.put(1, 1, 0, "Ingredient_Hay")
    s.put(1, 2, 0, "Plant_Crop_Pumpkin_Item")
    s.put(1, 1, 1, "Plant_Hay_Bundle")


# ---------------------------------------------------------------------------------------------------------------
# The ruins


def standing_drums(s, post):
    s.lamp(post, bh.MOSS_RUG)
    s.put(1, 1, 0, bh.MARBLE_PILLAR_BASE)
    s.column(1, 0, 2, 3, bh.MARBLE_PILLAR)
    s.put(1, 4, 0, bh.MOSS_RUG)
    s.put(1, 1, 1, "Plant_Fern")


def fallen_drums(s, _):
    s.put(0, 1, 0, bh.MARBLE_PILLAR)
    s.put(0, 2, 0, bh.MOSS_RUG)
    s.put(1, 1, 0, "Plant_Fern_Tall")
    s.put(1, 1, 1, bh.MARBLE_PILLAR)


def jamb(s, post):
    s.lamp(post, "Rock_Marble_Cobble_Half")
    s.column(1, 0, 1, 2, OLD)
    s.put(1, 3, 0, MOSSY)
    s.put(1, 4, 0, "Rock_Marble_Cobble_Half")
    s.put(1, 1, 1, "Rock_Marble_Cobble_Half")


def jamb_down(s, _):
    s.put(0, 1, 0, OLD)
    s.put(0, 2, 0, "Rock_Marble_Cobble_Half")
    s.put(1, 1, 0, MOSSY)
    s.put(1, 2, 0, bh.MOSS_RUG)
    s.put(1, 1, 1, "Rubble_Marble")


def temple_urn(s, post):
    s.lamp(post, "Plant_Fern")
    s.put(1, 1, 0, bh.MARBLE_ORNATE)
    s.put(1, 2, 0, bh.TEMPLE_POT)
    s.put(1, 1, 1, "Plant_Fern_Tall")


def overgrown(s, _):
    s.put(0, 1, 0, "Plant_Fern_Tall")
    s.put(1, 1, 0, MOSSY)
    s.put(1, 2, 0, "Plant_Bush_Lush")
    s.put(1, 1, 1, "Plant_Fern")


# ---------------------------------------------------------------------------------------------------------------
# The gateways, each on the row `z` of an unbuilt lot's fence and the row behind it. Their feet stand at LEFT and RIGHT, as
# someone coming in sees them, and three rows of air or more stay over the way between them. `post` is the set's own
# block, `dress` what it wears.

LEFT, RIGHT = 3, -4
HEAD = 5            # the row of what lies across


def arbor(cv, z, post, dress):
    """Goldenwood posts on stone feet, a plank across them grown over with leaves, a lantern hung at either end."""
    for x in (RIGHT, LEFT):
        cv.put(x, 1, z, post)
        column(cv, x, z, 2, HEAD - 1, "Wood_Goldenwood_Beam")
        cv.put(x, HEAD, z, "Wood_Goldenwood_Ornate")
    for x in range(RIGHT + 1, LEFT):
        cv.put(x, HEAD, z, PLANKS)
    for x in range(RIGHT, LEFT + 1):
        roll = one_of(range(6), cv.name + "/arbor", x, 0, z)
        cv.put(x, HEAD + 1, z, dress if roll else BEECH)
        if roll < 4:
            cv.put(x, HEAD, z + 1, BEECH if roll == 1 else dress)
        if roll == 2:
            cv.put(x, HEAD + 2, z, dress)
    for x in (RIGHT + 1, LEFT - 1):
        cv.put(x, HEAD - 1, z, "Furniture_Kweebec_Lantern_Ceiling")


def gantry(cv, z, post, dress):
    """Two iron posts and a girder, a fire on either head, `dress` drawn up under the girder."""
    for x in (RIGHT, LEFT):
        cv.put(x, 1, z, post)
        column(cv, x, z, 2, HEAD - 1, bh.IRON)
        cv.put(x, HEAD, z, bh.IRON_ORNATE)
        cv.put(x, HEAD + 1, z, bh.GOBLIN_BRAZIER)
    for x in range(RIGHT + 1, LEFT):
        cv.put(x, HEAD, z, bh.IRON if x in (RIGHT + 1, LEFT - 1) else bh.IRON_SMOOTH)
    cv.put(RIGHT + 1, HEAD - 1, z, dress)


def cloth_roof(cv, z, post, dress):
    """A pitched roof of striped cloth on two poles, a flap and two lanterns hanging from its beam."""
    for x in (RIGHT, LEFT):
        cv.put(x, 1, z, post)
        column(cv, x, z, 2, HEAD - 1, "Wood_Hardwood_Beam")
        cv.put(x, HEAD, z, "Wood_Hardwood_Ornate")
        cv.put(x, HEAD, z + 1, "Wood_Hardwood_Ornate")
    for x in range(RIGHT, LEFT + 1):
        cloth = "Cloth_Roof_" + (dress if x % 2 else "White")
        if RIGHT < x < LEFT:
            cv.put(x, HEAD, z, "Wood_Hardwood_Planks")
            cv.put(x, HEAD, z + 1, "Wood_Hardwood_Planks")
        cv.put(x, HEAD + 1, z, cloth, ck.facing("N"))
        cv.put(x, HEAD + 1, z + 1, cloth, ck.facing("S"))
        if RIGHT + 1 < x < LEFT - 1:
            cv.put(x, HEAD - 1, z, cloth + "_Flap", ck.facing("S"))
    for x in (RIGHT + 1, LEFT - 1):
        cv.put(x, HEAD - 1, z, "Deco_Lantern_Ceiling")


def broken_columns(cv, z, post, dress):
    """Two columns of a gate of the temple's, one still carrying the end of its lintel, one broken off short, the pale fire
    on both. `dress` says whether the left one is the whole one."""
    whole, short = (LEFT, RIGHT) if dress else (RIGHT, LEFT)
    inward = 1 if whole == RIGHT else -1
    cv.put(whole, 1, z, post)
    column(cv, whole, z, 2, HEAD - 1, bh.MARBLE_PILLAR)
    cv.put(whole, HEAD, z, bh.MARBLE_ORNATE)
    cv.put(whole, HEAD + 1, z, bh.BRAZIER)
    cv.put(whole + inward, HEAD, z, bh.MARBLE_BRICK)
    cv.put(whole + inward, HEAD + 1, z, bh.MOSS_RUG)
    cv.put(whole + 2 * inward, HEAD, z, "Rock_Marble_Cobble_Half", ck.RAISED)
    cv.put(short, 1, z, post)
    cv.put(short, 2, z, bh.MARBLE_ORNATE)
    cv.put(short, 3, z, bh.BRAZIER)


GATEWAYS = {"North_West": arbor, "North_East": gantry, "South_West": cloth_roof, "South_East": broken_columns}

# By quarter: the tall piece, the low one, the block its lamps and its gateway stand on, what the gateway wears;
# `shape` is the pillar of the lamp on the kerb: how it is built up of the post ("post") and a glowing stone ("bright").
Gate = namedtuple("Gate", "tall low post dress shape")
SHAPES = (("post", "bright"), ("bright", "post"), ("post",))
GATES = {
    "North_West": (Gate(trellis_post, planter, "Wood_Goldenwood_Ornate", WISTERIA, SHAPES[0]),
                   Gate(clipped_post, clipped_step, bh.MARBLE_ORNATE, "Plant_Leaves_Apple", SHAPES[1]),
                   Gate(urn_post, urns, bh.MARBLE_BRICK, "Plant_Leaves_Crystal", SHAPES[2])),
    "North_East": (Gate(stone_courses, tool_rack, bh.QUARTZ, bh.IRON_CHAINS, SHAPES[0]),
                   Gate(pipe_ends, rods, bh.IRON, "Metal_Goblin_Iron_Pipe_Long", SHAPES[1]),
                   Gate(shoring, sawn_boards, "Wood_Deadwood_Ornate", bh.CRATE, SHAPES[2])),
    "South_West": (Gate(cloth_post, crate_stack, "Wood_Hardwood_Ornate", "Red", SHAPES[0]),
                   Gate(barrel_stack, barrel_low, bh.QUARTZ_COBBLE, "Blue", SHAPES[1]),
                   Gate(hay_stack, hay_low, "Wood_Hardwood_Planks", "Yellow", SHAPES[2])),
    "South_East": (Gate(standing_drums, fallen_drums, bh.MARBLE_ORNATE, True, SHAPES[0]),
                   Gate(jamb, jamb_down, MOSSY, False, SHAPES[1]),
                   Gate(temple_urn, overgrown, bh.MARBLE_BRICK, True, SHAPES[2])),
}


def gate(quarter, number):
    """The set of the quarter's lot `number`."""
    sets = GATES[quarter]
    return sets[(one_of(range(len(sets)), "gate-" + quarter, 0, 0, 0) + number) % len(sets)]


def pillar(lot, bright):
    """The blocks under the kerb's lamp at the way into `lot`, from the ground up, `bright` the glowing stone."""
    these = gate_of(lot)
    return tuple(bright if part == "bright" else these.post for part in these.shape)


def gate_of(lot):
    name, number = lot.id.rsplit("_", 1)
    return gate(name, int(number))


def gateway(cv, quarter, number):
    """In the gap of an unbuilt lot's fence, a row in from its edge: its quarter's gateway in the set's stone and dress, and its sign. The arrow on the
    sign runs up and to the right of whoever reads it, so the sign stands at the left of the way, against the gateway's
    foot, and the arrow runs through the gateway into the plot."""
    these = gate(quarter, number)
    GATEWAYS[quarter](cv, cv.lo + 1, these.post, these.dress)
    cv.put(LEFT - 1, 1, cv.lo + 1, bh.SIGN_BUILDING, ck.facing("N"))
