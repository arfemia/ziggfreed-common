"""What frames the way into a small lot of the hub: a tall piece on one side of it and a low one on the other, on the
lane's own ground against the lot's edge, and across from the lot's sign a post of the same stone or wood.

Each quarter has three such sets (GATES). The four lots of a quarter take them by turns from a rolled start, so two
neighbours never look alike. A new set is one tall and one low function here and one more line in GATES.

A piece is drawn in `Side`'s cells: `a` 0 beside the way and 1 one further along the lane, `b` 0 against the lot and 1 one
out toward the walk. It keeps to those four columns, and a player walks past it on every other side.
"""
from collections import namedtuple

import build_hub as bh
from buildkit import canvas as ck
from buildkit.shapes import one_of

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
    s.put(1, 4, 0, "Cloth_Block_Wool_Red")
    s.put(1, 5, 0, "Cloth_Block_Wool_Yellow_Half")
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


# By quarter: the tall piece, the low one, the block its lamps stand on, what tops the post inside the lot;
# `shape` is the pillar of the lamp on the kerb: how it is built up of the post ("post") and a glowing stone ("bright").
Gate = namedtuple("Gate", "tall low post top shape")
SHAPES = (("post", "bright"), ("bright", "post"), ("post",))
GATES = {
    "North_West": (Gate(trellis_post, planter, "Wood_Goldenwood_Ornate", "Plant_Flower_Bushy_Violet", SHAPES[0]),
                   Gate(clipped_post, clipped_step, bh.MARBLE_ORNATE, BEECH, SHAPES[1]),
                   Gate(urn_post, urns, bh.MARBLE_BRICK, bh.TEMPLE_POT, SHAPES[2])),
    "North_East": (Gate(stone_courses, tool_rack, bh.QUARTZ, bh.QUARTZ_HALF, SHAPES[0]),
                   Gate(pipe_ends, rods, bh.IRON, bh.IRON_STACK, SHAPES[1]),
                   Gate(shoring, sawn_boards, "Wood_Deadwood_Ornate", bh.CRATE, SHAPES[2])),
    "South_West": (Gate(cloth_post, crate_stack, "Wood_Hardwood_Ornate", CRATE, SHAPES[0]),
                   Gate(barrel_stack, barrel_low, bh.QUARTZ_COBBLE, bh.BARREL, SHAPES[1]),
                   Gate(hay_stack, hay_low, "Wood_Hardwood_Planks", "Plant_Crop_Pumpkin_Item", SHAPES[2])),
    "South_East": (Gate(standing_drums, fallen_drums, bh.MARBLE_ORNATE, bh.MARBLE_PILLAR, SHAPES[0]),
                   Gate(jamb, jamb_down, MOSSY, "Rock_Marble_Cobble_Half", SHAPES[1]),
                   Gate(temple_urn, overgrown, bh.MARBLE_BRICK, "Plant_Fern_Tall", SHAPES[2])),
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


def sign_and_post(cv, quarter, number, x, z):
    """Inside an unbuilt lot: its sign at (x, z), and across the path from it a post of the set's. The lamp and the glowing
    stone just outside light them both."""
    these = gate(quarter, number)
    cv.put(x, 1, z, bh.SIGN_BUILDING, ck.facing("N"))
    cv.put(-1 - x, 1, z, these.post)
    cv.put(-1 - x, 2, z, these.top)
