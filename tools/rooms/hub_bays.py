"""The bays of the hub's broad streets: KINDS, each one small scene in the band between a lot and the open way.

A bay is `n` cells long and three deep and is drawn from its front, the way's side: cell i 0 at its left end, j 0 on the
gutter, j 2 against the lot (buildkit.frame.Frame). Nothing in it leans over the way lower than CROWN_FOOT, and nothing
reaches the lot. A new scene is one function here and one line in KINDS: its lengths, how many trees it grows, and how
often it comes in each quarter of the hub (gardens north-west, builders north-east, market south-west, old ruins and
water south-east). hub_streets.py decides where each one stands.
"""
from collections import namedtuple

import build_hub as bh
from buildkit import canvas as ck
from buildkit.noise import salted_noise
from buildkit.outdoors import bough, crown
from buildkit.shapes import one_of

DEEP = 3                    # cells from the gutter to the lot
CROWN_FOOT = 5              # the lowest row a leaf over the way may hang in
FINE_FOOT = {-2: 6, -1: 5}  # ...and by row, a street tree's: over the way, over its gutter; FINE_LOW over the bay itself
FINE_LOW = 5
CROWN_TOP = 12
CROWN_REACH = {0: 0, 1: 3, 2: 2}    # how far a bay's trees spread along it, by how many it grows
SPOUT = "Metal_Goblin_Iron_Pipe_Short"

# Two flowers to a bed, so a bed reads as one colour with another through it.
BEDS = {
    "North_West": (("Plant_Flower_Bushy_Violet", "Plant_Flower_Bushy_White"),
                   ("Plant_Flower_Orchid_Pink", "Plant_Flower_Common_White"),
                   ("Plant_Flower_Bushy_Blue", "Plant_Flower_Bushy_White"),
                   ("Plant_Flower_Bushy_Red", "Plant_Flower_Orchid_Pink")),
    "North_East": (("Plant_Flower_Common_Yellow2", "Plant_Flower_Bushy_Yellow"),
                   ("Plant_Flower_Common_Blue2", "Plant_Flower_Bushy_White")),
    "South_West": (("Plant_Flower_Bushy_Yellow", "Plant_Flower_Orchid_Red"),
                   ("Plant_Flower_Orchid_Orange", "Plant_Flower_Bushy_White"),
                   ("Plant_Flower_Orchid_Red", "Plant_Flower_Common_Red2")),
    "South_East": (("Plant_Flower_Bushy_Blue", "Plant_Fern"),
                   ("Plant_Flower_Common_White", "Plant_Fern_Tall")),
}
TREES = {   # (trunk, leaves, the petals or litter under it)
    "North_West": (("Wood_Beech_Trunk", "Plant_Leaves_Beech", "Plant_Petals_White"),
                   ("Wood_Oak_Trunk", "Plant_Leaves_Crystal", "Plant_Petals_Pink")),
    "North_East": (("Wood_Birch_Trunk", "Plant_Leaves_Birch", "Plant_Petals_Yellow"),
                   ("Wood_Birch_Trunk", "Plant_Leaves_Amber", "Plant_Petals_Yellow")),
    "South_West": (("Wood_Apple_Trunk", "Plant_Leaves_Apple", "Plant_Petals_White"),
                   ("Wood_Oak_Trunk", "Plant_Leaves_Autumn", "Plant_Petals_Orange")),
    "South_East": (("Wood_Ash_Trunk", "Plant_Leaves_Ash", "Plant_Petals_Blue"),
                   ("Wood_Windwillow_Trunk", "Plant_Leaves_Windwillow", "Plant_Petals_Blue")),
}
DEEP_GREEN = ("Plant_Leaves_Beech", "Plant_Leaves_Ash", "Plant_Leaves_Windwillow")   # the crowns loose dark leaves hang from
# The dressed stone of a bay by quarter: (block, half, wall).
STONES = {
    "North_West": (bh.MARBLE_BRICK, "Rock_Marble_Brick_Half", bh.MARBLE_WALL),
    "North_East": (bh.QUARTZ, bh.QUARTZ_HALF, "Rock_Quartzite_Brick_Wall"),
    "South_West": (bh.QUARTZ_COBBLE, "Rock_Quartzite_Cobble_Half", "Rock_Quartzite_Brick_Wall"),
    "South_East": ("Rock_Marble_Cobble", "Rock_Marble_Cobble_Half", "Rock_Marble_Cobble_Wall"),
}
CLOTHS = (("Red", "White"), ("Yellow", "Orange"), ("Blue", "White"), ("Green", "Yellow"))
GOODS = ("Plant_Crop_Pumpkin_Item", "Plant_Crop_Lettuce_Item")


class Scene:
    """One bay being drawn: its frame, its length, the quarter whose look it wears, a stable roll, the cells its trees
    stand in and the cells a street lamp stands before (`posts`)."""

    def __init__(self, f, n, look, salt, trees, posts=(), fine=False):
        self.f, self.n, self.look, self.salt, self.trees, self.posts = f, n, look, salt, trees, posts
        self.fine = fine        # its trees grow branches and a broken underside, for a street one looks up in
        self.stone, self.half, self.wall = STONES[look]
        self.bed = self.one(BEDS[look], "bed")
        self.cloth = self.one(CLOTHS, "cloth")

    def one(self, options, tag, i=0, j=0):
        return one_of(tuple(options), self.salt + "/" + tag, i, 0, j)

    def clear_seat(self, i, aside):
        """`i`, or the next cell `aside` (1 or -1) of it no lamp stands before: nobody sits facing a post."""
        while i in self.posts:
            i += aside
        return i

    def spawned(self):
        """The cells the prefabs spawned about here paint."""
        f = self.f
        return {c for at, (key, turns) in f.cv.children.items() if abs(at[0] - f.x) + abs(at[2] - f.z) < 40
                for c in ck.child_cells(bh.prefab_roots(), key, at, turns)}

    def ground(self, block, i0=0, i1=None, j0=0, j1=DEEP - 1):
        """The floor of the bay, or a part of it: a block, or [(block, weight)]."""
        pick = ck.pick(block, self.salt + "/ground") if isinstance(block, list) else lambda x, y, z: block
        self.f.fill(i0, 0, j0, self.n - 1 if i1 is None else i1, 0, j1, pick)

    def drift(self, i0, i1, j, y=1, bed=None, thick=88):
        """Flowers in a row, in drifts of the bed's two colours, a little grass between."""
        a, b = bed or self.bed
        for i in range(i0, i1 + 1):
            if self.f.get(i, y, j) is not None:
                continue
            if self.one(range(100), "sown", i, j + 10 * y) < thick:
                second = salted_noise(i * 2 + j, j * 5, 4, self.salt + "/drift") > 0.55
                self.f.put(i, y, j, b if second else a)
            else:
                self.f.put(i, y, j, "Plant_Grass_Lush_Short")

    def tree(self, i, salt="tree", small=False):
        """A tree rooted in the middle row at `i`, its crown leaning out over the way's edge and cut off at the lot."""
        f = self.f
        trunk, leaves, litter = self.one(TREES[self.look], "tree")
        reach, top = (2, 2.0, 2) if small else (3, 2.4, 2), 8 if small else 9
        f.put(i, 0, 1, bh.GRASS)
        f.put(i, 0, 0, bh.GRASS)
        f.column(i, 1, 1, top, trunk)
        lean = self.one((-1, 1), "lean", i)
        grown = self.spawned()
        room = {f.at(a, j): FINE_FOOT.get(j, FINE_LOW) if self.fine else CROWN_FOOT
                for a in range(i - 3, i + 4) for j in range(-2, DEEP)}
        along_x = f.fx == 0
        if self.fine:
            x, z = f.at(i, 1)
            for d, y in ((lean, top - 4), (-lean, top - 3)):
                a, b = f.at(i + d, 1)
                bough(f.cv, x, y, z, (a - x, b - z), 1 if small else 2, trunk.replace("_Trunk", "_Branch_Long"))
        # Two lumps, the smaller one higher and off to a side, so no two street trees are the same round bush.
        for di, y, (a, b, c) in ((0, top - 1, reach), (lean, top + 1, (reach[0] - 1, 1.8, 1))):
            x, z = f.at(i + di, 0)
            crown(f.cv, (x, y, z), (a, b, c) if along_x else (c, b, a), leaves, self.salt + salt + str(i),
                  lambda cx, cy, cz: (cx, cz) in room and (cx, cy, cz) not in grown
                  and room[cx, cz] <= cy <= CROWN_TOP, 0.5, 0.9 if self.fine else 0.0,
                  "Plant_Bush_Hanging" if self.fine and leaves in DEEP_GREEN else None)
        return litter


# ---------------------------------------------------------------------------------------------------------------
# The scenes


def ring_tree(s):
    """A street tree in a stone ring wide enough to sit on, open toward the way, flowers at its foot."""
    f, (c,) = s.f, s.trees
    s.ground([(s.stone, 3), (bh.QUARTZ_COBBLE, 1)])
    s.ground(bh.GRASS, c - 1, c + 1, 0, 1)
    s.tree(c)
    for i in range(c - 2, c + 3):
        f.put(i, 1, 2, s.half)
    for j in (0, 1):
        f.put(c - 2, 1, j, s.half)
        f.put(c + 2, 1, j, s.half)
    s.drift(c - 1, c + 1, 0)
    s.drift(c - 1, c + 1, 1)
    end = 0 if c > s.n - 1 - c else s.n - 1
    f.put(end, 1, 2, bh.TEMPLE_POT)
    if s.look != "North_East":
        f.put(end + (1 if end == 0 else -1), 1, 2, "Plant_Bush_Green")


def shade_tree(s):
    """A bench under a tree, its back to the lot, a bed run up to it."""
    f, (c,) = s.f, s.trees
    s.ground([(bh.GRASS, 3), (bh.MOSS, 1)])
    litter = s.tree(c)
    side = 1 if c <= s.n // 2 else -1
    b = c + side * 3
    b = s.clear_seat(b, side if 1 <= b + side < s.n else -side)
    f.fill(min(b - 1, b), 0, 0, max(b - 1, b), 0, 2, s.stone)
    f.put(b, 1, 1, bh.BENCH, "front")
    for i in range(s.n):
        if i not in (b, b - 1) and f.get(i, 1, 2) is None:
            f.put(i, 1, 2, "Plant_Leaves_Oak" if abs(i - c) > 1 else "Plant_Bush_Green")
    s.drift(c - 2, c + 2, 0)
    for i in (c - 1, c + 1):
        if f.get(i, 1, 1) is None:
            f.put(i, 1, 1, litter)


def potted_pair(s):
    """Two slight trees in stone tubs with a low wall and a lantern between them."""
    f, (a, b) = s.f, s.trees
    s.ground([(bh.QUARTZ_SMOOTH, 2), (s.stone, 1)])
    for c in (a, b):
        s.tree(c, small=True)
        for i in (c - 1, c, c + 1):
            for j in (0, 1, 2):
                if (i, j) not in ((c, 1), (c, 0)):
                    f.put(i, 1, j, s.half)
        f.put(c, 1, 0, s.bed[0])
    for i in range(a + 2, b - 1):
        f.rail(i, 1, 2, s.wall)
    mid = (a + b) // 2
    f.put(mid, 2, 2, bh.KWEEBEC_LANTERN)


def flower_bed(s):
    """A raised bed, its edge at sitting height, the flowers in drifts, one tall shrub off its middle."""
    f, n = s.f, s.n
    for i in range(n):
        end = i in (0, n - 1)
        f.put(i, 1, 0, s.stone if end else s.half)
        f.put(i, 1, 2, s.stone if end else "Soil_Dirt_Tilled")
        f.put(i, 1, 1, s.half if end else "Soil_Dirt_Tilled")
    tall = s.one((2, 3, n - 4, n - 3), "tall")
    f.put(tall, 2, 2, "Plant_Leaves_Oak" if s.look != "North_East" else "Plant_Leaves_Birch")
    f.put(tall, 3, 2, "Plant_Leaves_Oak" if s.look != "North_East" else "Plant_Leaves_Birch")
    s.drift(1, n - 2, 1, 2)
    s.drift(1, n - 2, 2, 2, (s.bed[0], "Plant_Flower_Tall_Violet"))
    for i in (0, n - 1):
        f.put(i, 2, 2, bh.TEMPLE_POT)
        f.put(i, 2, 0, "Plant_Moss_Rug_Green")


def facing_benches(s):
    """Two benches turned to each other with a lantern between them, a rug of pale stone under them."""
    f, n = s.f, s.n
    s.ground(s.stone)
    s.ground(bh.CHALK, 2, n - 3)
    mid = n // 2
    bench = "Furniture_Village_Bench" if s.look == "South_West" else bh.BENCH
    f.put(s.clear_seat(1, 1), 1, 1, bench, "right")
    f.put(s.clear_seat(n - 2, -1), 1, 1, bench, "left")
    f.put(mid, 1, 2, bh.MARBLE_PILLAR_BASE)
    f.put(mid, 2, 2, bh.MARBLE_ORNATE)
    f.put(mid, 3, 2, bh.LANTERN)
    for i in (mid - 1, mid + 1):
        f.put(i, 1, 2, "Furniture_Village_Planter")
    for i in (0, n - 1):
        f.put(i, 1, 2, "Plant_Leaves_Beech")
        f.put(i, 1, 1, "Plant_Leaves_Beech")


def wall_basin(s):
    """An old wall with a spout and a tiled trough under it, vines down the stone."""
    f, n = s.f, s.n
    s.ground([(s.stone, 2), ("Rock_Stone_Brick_Mossy", 1)])
    a, b = 1, n - 2
    mid = n // 2
    for i in range(a, b + 1):
        high = 4 if abs(i - mid) <= 1 else 3
        f.column(i, 2, 1, high - 1, s.stone)
        f.put(i, high, 2, s.half)
    for i in (a, b):
        f.put(i, 1, 1, s.stone)
        f.put(i, 2, 1, bh.TEMPLE_POT if i == a else "Plant_Moss_Rug_Green")
        f.put(i, 1, 0, s.half)
    for i in range(a + 1, b):
        f.put(i, 1, 0, bh.MARBLE_HALF)
        f.put(i, 1, 1, "Soil_Clay_Smooth_Cyan_Half")
    f.put(mid, 3, 2, bh.MARBLE_ORNATE)
    for i in (a + 1, b - 1):
        f.put(i, 2, 1, "Plant_Vine_Wall", "front")
    f.put(0, 1, 2, "Plant_Fern")
    f.put(n - 1, 1, 2, "Plant_Bush_Green")


def trellis(s):
    """A trellis one can walk under, leaves and hanging flowers over it, beds at its feet."""
    f, n = s.f, s.n
    beam, rail = ("Wood_Goldenwood_Beam", "Wood_Goldenwood_Fence")
    s.ground([("Soil_Pebbles", 2), (bh.QUARTZ_COBBLE, 1)])
    s.ground(bh.GRASS, 0, n - 1, 2, 2)
    leaves = {"North_West": "Plant_Leaves_Wisteria_Wild", "South_West": "Plant_Leaves_Oak"}.get(s.look, "Plant_Leaves_Beech")
    posts = [0, n // 2, n - 1]
    for i in posts:
        for j in (0, 2):
            f.put(i, 1, j, s.stone)
            f.column(i, j, 2, 4, beam)
    for i in range(n):
        for j in range(DEEP):
            if s.one(range(10), "leaf", i, j) < 8 or i in posts and j != 1:
                f.put(i, 5, j, leaves)
            else:
                f.rail(i, 5, j, rail)
        if i not in posts:
            f.rail(i, 4, 0, rail)
            if s.one(range(10), "hang", i) < 4:
                f.put(i, 4, 1, leaves)
    for i in range(1, n - 1, 3):
        if (i, 2) not in [(p, 2) for p in posts] and f.get(i, 6, 1) is None and f.get(i, 5, 1) == leaves:
            f.put(i, 6, 1, leaves)
    s.drift(1, n - 2, 2)
    mid = n // 2                                          # a beam across the middle posts, the lantern on its boss
    for j in (0, 2):
        f.beam(mid, 5, j, beam, "j")
    f.put(mid, 5, 1, "Wood_Goldenwood_Ornate")
    for j in range(DEEP):
        f.put(mid, 6, j, leaves, over=False)
    f.put(mid, 4, 1, bh.KWEEBEC_LANTERN + "_Ceiling")


def broken_wall(s):
    """A stretch of the old temple's wall, fallen away toward one end, a pillar's drums beside it in the moss."""
    f, n = s.f, s.n
    s.ground([("Soil_Gravel_Mossy", 3), (bh.GRASS, 3), (bh.MOSS, 2)])
    old = [("Rock_Marble_Cobble", 4), (bh.MARBLE_BRICK, 2), ("Rock_Stone_Brick_Mossy", 2)]
    pick = ck.pick(old, s.salt + "/old")
    left = s.one((True, False), "turn")
    for k in range(n - 1):
        i = k if left else n - 1 - k
        high = max(0, int(round(4.4 - 4.8 * k / (n - 1.0) + 1.6 * (salted_noise(i, 0, 2, s.salt + "/top") - 0.5))))
        for y in range(1, high + 1):
            f.put(i, y, 2, pick(i, y, 0))
        if high and s.one(range(3), "cap", i):
            f.put(i, high + 1, 2, s.one(("Plant_Moss_Rug_Green", "Rock_Marble_Cobble_Half"), "capped", i))
        if high >= 3 and k % 2:
            f.put(i, high - 1, 1, "Plant_Vine_Wall", "front")
    base = 1 if left else n - 2
    f.put(base, 1, 1, bh.MARBLE_PILLAR_BASE)
    f.put(base, 2, 1, bh.MARBLE_PILLAR)
    for i, block in ((n // 2, bh.MARBLE_PILLAR), (n // 2 + (2 if left else -2), bh.MARBLE_ORNATE)):
        f.put(i, 1, 1, block)
        f.put(i, 2, 1, "Plant_Moss_Rug_Green")
    for i in range(n):
        for j in (0, 1):
            if f.get(i, 1, j) is None and s.one(range(10), "wild", i, j) < 4:
                f.put(i, 1, j, s.one(("Plant_Fern", "Rubble_Marble", "Plant_Grass_Lush", "Plant_Fern_Tall"), "wilds", i, j))


def stall_back(s):
    """The back of a trader's stall: a striped awning on posts and a ridge beam, a lantern hung from the beam, crates
    and sacks under it."""
    f, n = s.f, s.n
    s.ground([("Soil_Pathway", 3), (bh.QUARTZ_COBBLE, 2)])
    a, b = 0, n - 1
    for i in (a, b):
        f.column(i, 0, 1, 3, "Wood_Hardwood_Beam")
        f.column(i, 2, 1, 4, "Wood_Hardwood_Beam")
    for i in range(a, b + 1):
        cloth = "Cloth_Roof_" + s.cloth[i // 2 % 2]
        f.put(i, 4, 0, cloth, "front")
        f.put(i, 5, 1, cloth, "front")
        f.put(i, 5, 2, cloth, "back")
        if a < i < b:
            f.put(i, 3, 0, cloth + "_Flap", "back")
    for i in range(a + 1, b):
        f.put(i, 1, 2, bh.CRATE, "front")
        if s.one(range(3), "stack", i):
            f.put(i, 2, 2, bh.CRATE if i % 3 == 0 else s.one(GOODS, "goods", i))
    f.put(a + 1, 1, 1, bh.BARREL)
    f.put(a + 2, 1, 1, bh.SACK, "front")
    f.put(b - 1, 1, 1, bh.SACK, "right")
    f.put(b - 2, 1, 1, "Furniture_Village_Crate")
    f.put(b - 2, 2, 1, "Plant_Crop_Pumpkin_Item")
    for i in range(a, b + 1):
        f.beam(i, 4, 1, "Wood_Hardwood_Beam")
    f.put(a + 3, 4, 1, "Wood_Hardwood_Ornate")
    f.put(a + 3, 3, 1, "Deco_Lantern_Ceiling")


def parked_cart(s):
    """A cart left with its load, hay spilt round it."""
    f, n = s.f, s.n
    s.ground([("Soil_Pathway", 3), ("Soil_Gravel", 1), (bh.QUARTZ_COBBLE, 1)])
    c = n // 2 - 1
    cells = [f.at(i, j) for i in (c, c + 1) for j in (1, 2)]
    bh.hub_stand(f.cv, min(x for x, _ in cells), min(z for _, z in cells), bh.CART[0], 0)
    f.put(c - 2, 1, 2, "Ingredient_Hay")
    f.put(c - 2, 2, 2, "Plant_Hay_Bundle")
    f.put(c - 2, 1, 1, "Plant_Hay_Bundle")
    f.put(c - 1, 1, 0, "Plant_Hay_Bundle")
    f.put(c + 3, 1, 2, bh.BARREL)
    f.put(c + 3, 1, 1, bh.SACK, "front")
    f.put(c + 4, 1, 2, bh.CRATE, "front")
    f.put(c + 4, 2, 2, "Deco_Bucket")
    if c - 3 >= 0:
        f.put(c - 3, 1, 2, "Furniture_Village_Crate")
        f.put(c - 3, 2, 2, "Plant_Crop_Pumpkin_Item")


def building_stock(s):
    """Dressed stone and sawn timber stacked for the goblins, their pipes and a scrap heap at the end."""
    f, n = s.f, s.n
    s.ground([("Soil_Gravel", 2), ("Soil_Pathway", 2), (bh.QUARTZ_COBBLE, 2)])
    f.fill(0, 1, 1, 2, 1, 2, bh.QUARTZ)
    f.fill(0, 2, 2, 1, 2, 2, bh.QUARTZ_SMOOTH)
    f.put(2, 2, 2, bh.QUARTZ_HALF)
    f.put(0, 2, 1, bh.QUARTZ_HALF)
    a = n - 5
    for y in (1, 2):
        f.fill(a, y, 1, a + 2, y, 2, "Wood_Goldenwood_Planks" if y == 1 else "Wood_Goldenwood_Planks_Half")
    f.put(n - 1, 1, 2, bh.IRON_STACK)
    f.put(n - 1, 2, 2, bh.IRON_STACK)
    f.put(n - 1, 1, 1, bh.SCRAP, "front")
    f.put(3, 1, 2, "Rubble_Quartzite_Medium")
    f.put(1, 1, 0, "Rubble_Quartzite")
    f.put(a + 1, 1, 0, "Deco_Bucket")


def banners(s):
    """Three tall poles with cloth hung from them, low clipped green between their feet."""
    f, n = s.f, s.n
    s.ground([(bh.QUARTZ_SMOOTH, 2), (bh.QUARTZ_DECO, 1)])
    for k, i in enumerate((0, n // 2 - 1, n - 3)):
        f.put(i, 1, 1, bh.QUARTZ_PILLAR_BASE)
        f.column(i, 1, 2, 6, "Wood_Darkwood_Beam")
        f.put(i, 7, 1, "Wood_Darkwood_Ornate")      # a full block where the arm meets the pole: a beam is too thin to hold it
        f.put(i, 8, 1, bh.QUARTZ_DECO)
        for d in (1, 2):
            f.put(i + d, 7, 1, "Wood_Darkwood_Planks_Half")
            for y in range(3 if k == 1 else 4, 7):
                f.put(i + d, y, 1, "Cloth_Block_Wool_" + (s.cloth[1] if y == 6 else s.cloth[k % 2]))
    for i in range(n):
        f.put(i, 1, 2, "Plant_Leaves_Beech" if i % 4 else s.stone)


def shrine(s):
    """A small shrine in a niche of its own, an old figure in it with petals and lights at its feet."""
    f, n = s.f, s.n
    c = n // 2
    s.ground([(s.stone, 2), (bh.CHALK, 1)])
    f.fill(c - 2, 1, 2, c + 2, 4, 2, s.stone)
    for i in (c - 2, c + 2):
        f.put(i, 1, 1, bh.MARBLE_PILLAR_BASE)
        f.column(i, 1, 2, 4, bh.MARBLE_PILLAR)
    f.put(c, 1, 1, bh.MARBLE_ORNATE)
    f.put(c, 2, 1, bh.STATUE, "front")
    for i in range(c - 2, c + 3):
        f.put(i, 5, 1, bh.MARBLE_BRICK if abs(i - c) < 2 else bh.MARBLE_ORNATE)
        f.put(i, 5, 2, bh.MARBLE_BRICK)
        f.put(i, 6, 2, s.half)
    for i in range(c - 1, c + 2):
        f.put(i, 6, 1, "Rock_Marble_Brick_Stairs", "front")
    for i in (c - 1, c + 1):
        f.put(i, 1, 1, bh.KWEEBEC_LANTERN if i < c else bh.TEMPLE_POT)
        f.put(i, 1, 0, "Plant_Petals_White")
    f.put(c, 1, 0, "Plant_Petals_Pink")
    for i in (c - 3, c + 3):
        if 0 <= i < n:
            f.put(i, 1, 2, "Plant_Bush_Green")
            f.put(i, 1, 1, "Plant_Fern")


def clipped_hedges(s):
    """Clipped hedges in steps with two pointed shrubs, and pots along the front."""
    f, n = s.f, s.n
    leaf = "Plant_Leaves_Oak" if s.look in ("North_West", "South_East") else "Plant_Leaves_Beech"
    s.ground(bh.GRASS, 0, n - 1, 1, 2)
    s.ground(s.stone, 0, n - 1, 0, 0)
    tall = (2, n - 3)
    for i in range(n):
        f.put(i, 1, 2, leaf)
        if i in tall:
            f.column(i, 2, 2, 4, leaf)
            f.put(i, 1, 1, leaf)
            f.put(i, 2, 1, leaf)
        elif i in (0, n - 1):
            f.put(i, 1, 1, leaf)
    s.drift(tall[0] + 1, tall[1] - 1, 1)
    f.put(1, 1, 1, "Furniture_Village_Planter")
    f.put(n - 2, 1, 1, "Furniture_Village_Planter")


def pipework(s):
    """The goblins' pipes come up through the paving here, at three heights."""
    f, n = s.f, s.n
    s.ground([(bh.IRON_SMOOTH, 2), ("Soil_Gravel", 1)])
    c = n // 2
    for i, high, block in ((c - 2, 3, bh.PIPE), (c - 1, 5, bh.PIPE_GLOWY), (c + 1, 4, bh.PIPE)):
        f.column(i, 2, 1, high, block)
        f.put(i, high + 1, 2, bh.IRON_HALF if block == bh.PIPE else "Metal_Goblin_Iron_Pipe_Glowy")
    f.put(c, 1, 2, bh.IRON)
    f.put(c, 2, 2, bh.IRON_ORNATE)
    f.put(c, 3, 2, bh.GOBLIN_CANDLE)
    f.put(c + 1, 1, 1, bh.IRON_STACK)
    f.put(c - 2, 1, 1, bh.IRON)
    f.put(c - 1, 1, 1, bh.IRON_HALF)
    f.put(0, 1, 2, bh.BARREL)
    f.put(0, 1, 1, "Deco_Bucket")
    f.put(n - 1, 1, 2, bh.SCRAP, "front")
    f.put(c - 1, 0, 0, bh.IRON_PLATFORM)
    f.put(c - 1, -1, 0, bh.GREEN_LIGHT)
    f.put(c, 0, 0, bh.IRON_PLATFORM)
    f.put(c, -1, 0, bh.GREEN_LIGHT)


def masons(s):
    """A wall going up behind a scaffold: courses stepping down, a platform with a ladder, stone and mortar to hand."""
    f, n = s.f, s.n
    s.ground([("Soil_Gravel", 2), (bh.QUARTZ_COBBLE, 2), ("Soil_Pathway", 1)])
    for i in range(n):
        high = max(1, 6 - i * 6 // n)
        f.column(i, 2, 1, high, bh.QUARTZ if i % 3 else bh.QUARTZ_SMOOTH)
        if high < 5:
            f.put(i, high + 1, 2, bh.QUARTZ_HALF)
    a, b = 1, 5
    for i in (a, b):
        f.column(i, 0, 1, 5, "Wood_Deadwood_Beam")
        f.column(i, 1, 1, 3, "Wood_Deadwood_Beam")
    for i in range(a, b + 1):
        for j in (0, 1):
            if i in (a, b):                 # a full block on each post, the thin deck between them flush with its top
                f.put(i, 4, j, "Wood_Deadwood_Planks")
            else:
                f.raised(i, 4, j, "Wood_Deadwood_Planks_Half")
        if a < i < b:
            f.rail(i, 5, 0, "Wood_Deadwood_Fence")
    for y in (1, 2, 3):
        f.put(a + 1, y, 1, "Furniture_Goblin_Ladder", "front")
    f.put(b - 1, 1, 1, bh.QUARTZ)
    f.put(b - 1, 2, 1, bh.QUARTZ_HALF)
    f.put(n - 1, 1, 1, bh.CRATE, "front")
    f.put(n - 2, 1, 0, "Deco_Bucket")


def blossoms(s):
    """Two slight trees over a strip of grass, their petals lying under them."""
    f, n = s.f, s.n
    s.ground(bh.GRASS, 0, n - 1, 0, 2)
    for i in s.trees:
        litter = s.tree(i, small=True)
    for i in range(n):
        if f.get(i, 1, 2) is None:
            f.put(i, 1, 2, "Plant_Leaves_Beech" if s.look == "North_West" else "Plant_Bush_Green") if i % 3 == 0 else None
        for j in range(DEEP):
            if f.get(i, 1, j) is None:
                k = s.one(range(10), "fall", i, j)
                block = litter if k < 3 else s.bed[0] if k == 9 else "Plant_Grass_Lush_Short" if k > 6 else None
                if block:
                    f.put(i, 1, j, block)


def boulders(s):
    """Mossed rock pushed up through the paving, ferns round it."""
    f, n = s.f, s.n
    s.ground([(bh.GRASS, 3), (bh.MOSS, 2), ("Soil_Gravel_Mossy", 2)])
    c = s.one((3, n - 4), "side")
    rock = ck.pick([("Rock_Quartzite", 4), (bh.MOSS, 2), ("Rock_Stone", 1)], s.salt + "/rock")
    for i in range(c - 2, c + 3):
        for j in (1, 2):
            high = int(round(3.2 - 1.1 * abs(i - c) - 0.8 * (j == 1) + 1.2 * (salted_noise(i, j, 2, s.salt) - 0.5)))
            for y in range(1, high + 1):
                f.put(i, y, j, rock(i, y, j))
            if high > 0:
                f.put(i, high + 1, j, "Plant_Moss_Rug_Green") if s.one((0, 1), "rug", i, j) else None
    far = 0 if c > n // 2 else n - 1
    step = 1 if far == 0 else -1
    f.put(far + step, 1, 2, "Rock_Quartzite")
    f.put(far + step, 2, 2, "Plant_Moss_Rug_Green")
    for i in range(n):
        for j in range(DEEP):
            if f.get(i, 1, j) is None and s.one(range(10), "wild", i, j) < 5:
                f.put(i, 1, j, s.one(("Plant_Fern", "Plant_Fern_Tall", "Plant_Grass_Lush", "Plant_Bush_Lush",
                                      "Plant_Flower_Common_White"), "wilds", i, j))


def produce(s):
    """Market produce set out in steps: pumpkins and greens on crates, sacks in front, a cloth hung from a board behind."""
    f, n = s.f, s.n
    s.ground([("Soil_Pathway", 2), (bh.QUARTZ_COBBLE, 3)])
    for i in range(1, n - 1):
        f.put(i, 1, 2, "Furniture_Village_Crate")
        f.put(i, 2, 2, "Furniture_Village_Crate")
        f.put(i, 3, 2, GOODS[i // 2 % 2])
        f.put(i, 1, 1, "Furniture_Village_Crate")
        f.put(i, 2, 1, GOODS[(i // 2 + 1) % 2])
    for i, block in ((1, bh.SACK), (n - 2, bh.SACK), (n // 2, bh.BARREL)):
        f.put(i, 1, 0, block)
    for i in (0, n - 1):
        f.put(i, 1, 2, bh.QUARTZ_PILLAR_BASE)
        f.column(i, 2, 2, 5, "Wood_Hardwood_Beam")
    for i in range(n):          # a board, not a beam: a beam laid on its side reaches neither the posts nor the cloth
        f.put(i, 6, 2, "Wood_Hardwood_Planks_Half")
    for i in range(1, n - 1):
        f.put(i, 5, 2, "Cloth_Roof_%s_Vertical" % s.cloth[i // 2 % 2], "back")
    f.put(0, 1, 1, "Furniture_Village_Pot")


def orchard(s):
    """A fruit tree being picked: a ladder against it, full crates and a sack under it."""
    f, (c,) = s.f, s.trees
    s.ground([(bh.GRASS, 3), ("Soil_Pathway", 1)])
    s.tree(c)
    for y in (1, 2, 3, 4):
        f.put(c - 1, y, 1, "Furniture_Crude_Ladder", "left")
    side = c + 1 if c <= s.n // 2 else c - 3
    f.put(side, 1, 2, bh.CRATE, "front")
    f.put(side + 1, 1, 2, "Furniture_Village_Crate")
    f.put(side + 1, 2, 2, "Plant_Crop_Pumpkin_Item")
    f.put(side + 1, 1, 1, bh.SACK, "front")
    for i in range(s.n):
        for j in range(DEEP):
            if f.get(i, 1, j) is None and s.one(range(10), "grass", i, j) < 4:
                f.put(i, 1, j, s.one(("Plant_Grass_Lush", "Plant_Grass_Sharp_Short", s.bed[0]), "sown", i, j))


def overgrown_arch(s):
    """What is left of a doorway of the old temple, a tree grown up through its floor."""
    f, (c,) = s.f, s.trees
    s.ground([(bh.MOSS, 2), ("Soil_Gravel_Mossy", 2), ("Rock_Marble_Cobble", 2)])
    s.tree(c)
    side = 1 if c >= s.n // 2 else -1
    near, far = c - side * 2, c - side * 5
    if not 0 <= far < s.n:
        far = 0 if side > 0 else s.n - 1
    for i, high in ((near, 2), (far, 4)):
        f.put(i, 1, 2, bh.MARBLE_PILLAR_BASE)
        f.column(i, 2, 2, high, bh.MARBLE_PILLAR)
    f.put(far, 5, 2, bh.MARBLE_ORNATE)
    f.put(far, 3, 1, "Plant_Vine_Wall", "front")
    f.put(near, 3, 2, "Plant_Moss_Rug_Green")
    for i in range(min(near, far) + 1, max(near, far)):
        f.put(i, 1, 2, "Rock_Marble_Cobble_Half")
    for i in range(s.n):
        for j in range(DEEP):
            if f.get(i, 1, j) is None and s.one(range(10), "wild", i, j) < 5:
                f.put(i, 1, j, s.one(("Plant_Fern", "Plant_Fern_Tall", "Rubble_Marble", s.bed[0]), "wilds", i, j))


# ---------------------------------------------------------------------------------------------------------------
# The street's sides: what closes a bay's back row against the lot where the scene leaves it open, two rows high at most,
# so a street has an edge while the lots are bare and one still sees in. Each is drawn over the runs of open cells
# [(first, last)] it is given.

SOFT = ("Plant_Grass", "Plant_Fern", "Plant_Petals", "Rubble_")     # what a side may take the place of
SIDE_LEAF = {"North_West": "Plant_Leaves_Beech", "North_East": "Plant_Leaves_Birch", "South_West": "Plant_Leaves_Oak",
             "South_East": "Plant_Leaves_Ash"}
SIDE_RAIL = {"North_West": ("Wood_Goldenwood_Fence", "Wood_Goldenwood_Beam"), "North_East": (bh.IRON_FENCE, bh.IRON),
             "South_West": ("Wood_Hardwood_Fence", "Wood_Hardwood_Beam"),
             "South_East": ("Wood_Deadwood_Fence", "Wood_Deadwood_Beam")}


def posts_of(a, b, every):
    """The cells of a run its posts stand in: both ends, and one about each `every` cells between."""
    parts = max(1, int(round((b - a) / float(every))))
    return {a + int(round(k * (b - a) / float(parts))) for k in range(parts + 1)}


def side_wall(s, runs):
    """A low wall with a capped pier at each end; in the ruins, a stone or two of it down."""
    for a, b in runs:
        piers = posts_of(a, b, 4)
        for i in range(a, b + 1):
            if i in piers:
                s.f.put(i, 1, 2, s.stone)
                s.f.put(i, 2, 2, s.half, over=False)
            elif s.look == "South_East" and s.one(range(4), "down", i) == 0:
                s.f.put(i, 1, 2, "Rock_Marble_Cobble_Half")
            else:
                s.f.rail(i, 1, 2, s.wall)


def side_hedge(s, runs):
    """A clipped hedge, a ball of it standing up at each end."""
    for a, b in runs:
        balls = posts_of(a, b, 5)
        for i in range(a, b + 1):
            s.f.put(i, 0, 2, bh.GRASS)
            s.f.put(i, 1, 2, SIDE_LEAF[s.look])
            if i in balls and b - a > 1:
                s.f.put(i, 2, 2, SIDE_LEAF[s.look], over=False)


def side_fence(s, runs):
    """A rail between square posts, grass grown up along it."""
    rail, post = SIDE_RAIL[s.look]
    for a, b in runs:
        stands = posts_of(a, b, 3)
        for i in range(a, b + 1):
            if i in stands:
                s.f.put(i, 1, 2, post)
            else:
                s.f.rail(i, 1, 2, rail)


def side_planters(s, runs):
    """Planters in a row with flowers in the ground between them."""
    for a, b in runs:
        tubs = posts_of(a, b, 3)
        for i in range(a, b + 1):
            s.f.put(i, 0, 2, bh.GRASS)
            s.f.put(i, 1, 2, "Furniture_Village_Planter" if i in tubs else s.bed[i % 2])


def side_cloth(s, runs):
    """A rail with cloths thrown over it to dry."""
    rail, post = SIDE_RAIL[s.look]
    for a, b in runs:
        stands = posts_of(a, b, 5)
        for i in range(a, b + 1):
            if i in stands:
                s.f.put(i, 1, 2, post)
                continue
            s.f.rail(i, 1, 2, rail)
            if s.one(range(3), "thrown", i):
                s.f.put(i, 2, 2, "Cloth_Block_Wool_%s_Half" % s.cloth[i // 2 % 2], over=False)


def side_open(s, runs):
    """Nothing but a pot at either end: the look in."""
    for a, b in runs:
        for i in {a, b}:
            s.f.put(i, 1, 2, bh.TEMPLE_POT if s.look in ("North_West", "South_East") else "Furniture_Village_Pot")


Side = namedtuple("Side", "draw weights")
SIDES = {       # the side and its weight in each quarter, as KINDS has them
    "wall": Side(side_wall, (3, 3, 2, 6)),
    "hedge": Side(side_hedge, (6, 1, 1, 3)),
    "fence": Side(side_fence, (2, 6, 4, 1)),
    "planters": Side(side_planters, (4, 1, 3, 2)),
    "cloth": Side(side_cloth, (1, 1, 5, 1)),
    "open": Side(side_open, (2, 2, 2, 2)),
}


def side_runs(s):
    """[(first, last)] of the back row's cells the scene `s` left open, two together or more."""
    taken = s.spawned()

    def free(i):
        x, z = s.f.at(i, 2)
        held = s.f.get(i, 1, 2)
        return (held is None or held.startswith(SOFT)) and (x, 1, z) not in taken
    runs = []
    for i in range(s.n):
        if free(i):
            if runs and runs[-1][1] == i - 1:
                runs[-1][1] = i
            else:
                runs.append([i, i])
    return [(a, b) for a, b in runs if b > a]


# ---------------------------------------------------------------------------------------------------------------
# The kinds: the scene, its shortest and longest, how many trees it grows, and its weight in each quarter
# (North_West, North_East, South_West, South_East).

Kind = namedtuple("Kind", "draw least most trees weights")
KINDS = {
    "ring_tree": Kind(ring_tree, 8, 12, 1, (5, 3, 3, 3)),
    "shade_tree": Kind(shade_tree, 8, 12, 1, (3, 2, 2, 2)),
    "potted_pair": Kind(potted_pair, 9, 12, 2, (2, 3, 3, 1)),
    "flower_bed": Kind(flower_bed, 8, 12, 0, (6, 1, 2, 1)),
    "facing_benches": Kind(facing_benches, 9, 12, 0, (3, 2, 2, 3)),
    "wall_basin": Kind(wall_basin, 8, 11, 0, (2, 1, 1, 6)),
    "trellis": Kind(trellis, 9, 12, 0, (6, 1, 1, 1)),
    "broken_wall": Kind(broken_wall, 9, 12, 0, (1, 1, 1, 7)),
    "stall_back": Kind(stall_back, 8, 10, 0, (1, 1, 7, 1)),
    "parked_cart": Kind(parked_cart, 8, 12, 0, (1, 2, 6, 1)),
    "building_stock": Kind(building_stock, 9, 12, 0, (1, 7, 1, 1)),
    "banners": Kind(banners, 9, 12, 0, (2, 2, 4, 1)),
    "shrine": Kind(shrine, 8, 10, 0, (3, 1, 1, 4)),
    "clipped_hedges": Kind(clipped_hedges, 9, 12, 0, (5, 1, 2, 1)),
    "pipework": Kind(pipework, 8, 12, 0, (0, 7, 1, 1)),
    "masons": Kind(masons, 8, 11, 0, (0, 6, 1, 1)),
    "blossoms": Kind(blossoms, 10, 12, 2, (4, 3, 1, 2)),
    "boulders": Kind(boulders, 8, 12, 0, (1, 2, 0, 5)),
    "produce": Kind(produce, 8, 12, 0, (1, 1, 6, 0)),
    "orchard": Kind(orchard, 8, 12, 1, (2, 1, 5, 0)),
    "overgrown_arch": Kind(overgrown_arch, 8, 12, 1, (1, 1, 0, 5)),
}
