"""Shapes a natural cave is dug from and dressed with, and the walks that prove one: rooms that run into each other, a
winding way in, ledges, standing ice, hung ice, a skin of rock, snow banks, crystals, a nest and a fallen tent.

A `Cave` is air first: the rooms and the way are dug, ice stands in them, the skin closes everything round them, and what
is laid on top goes in last. Each step is one method, called in that order, and takes plain numbers and block ids, so a
place keeps its own in data. Every roll is a pure function of a cell and the seed: a rerun draws the same cave.

Cells are (x, y, z), x east, y up, z south; `stand` is the row a player's feet are in, `h` a height over it, a spot on the
floor (x, z), and `out` how far a spot lies past a room's edge (below 0 inside). A `Rough` is {"Grain": blocks between its
swells, "By": how far they move an edge}.

`Probe` reads a finished cave (any {cell: (block, rotation)}) through the blocks' own boxes: where feet can stand, what a
walker and a wide creature reach, what a jumper could, how much air stands over a spot, and whether it is sealed.
"""
import math

from .noise import ease, segment_distance

FACES = ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1))
AROUND = [(dx, dy, dz) for dx in (-1, 0, 1) for dy in (-1, 0, 1) for dz in (-1, 0, 1) if dx or dy or dz]
SIDES = ((1, 0), (-1, 0), (0, 1), (0, -1))
UPSIDE_DOWN = 8         # the rotation index of a block that hangs (blockinfo)
LYING = {"x": 5, "z": 4}  # the rotation index of a log lying along x or z
STANDS = 15             # the game's mark (BlockPhysics.IS_DECO_VALUE) for a placed block that never falls for want of support


def roll3(x, y, z, seed):
    n = (x * 374761393 + y * 668265263 + z * 2147483647 + seed * 1442695041) & 0xFFFFFFFF
    n = ((n ^ (n >> 13)) * 1274126177) & 0xFFFFFFFF
    n = ((n ^ (n >> 15)) * 2246822519) & 0xFFFFFFFF
    return ((n ^ (n >> 16)) & 0xFFFFFF) / 16777216.0


def noise3(x, y, z, scale, seed):
    """Smooth value noise in space, 0 to 1, one swell about every `scale` blocks."""
    x, y, z = x / scale, y / scale, z / scale
    ix, iy, iz = math.floor(x), math.floor(y), math.floor(z)
    fx, fy, fz = x - ix, y - iy, z - iz
    fx, fy, fz = fx * fx * (3 - 2 * fx), fy * fy * (3 - 2 * fy), fz * fz * (3 - 2 * fz)
    layers = []
    for dy in (0, 1) if fy else (0,):
        a = roll3(ix, iy + dy, iz, seed) * (1 - fx) + roll3(ix + 1, iy + dy, iz, seed) * fx
        b = roll3(ix, iy + dy, iz + 1, seed) * (1 - fx) + roll3(ix + 1, iy + dy, iz + 1, seed) * fx
        layers.append(a * (1 - fz) + b * fz)
    return layers[0] if len(layers) == 1 else layers[0] * (1 - fy) + layers[1] * fy


def blend(a, b, reach):
    """The nearer of two distances, melted together where both are within `reach` of each other."""
    h = max(reach - abs(a - b), 0) / reach
    return min(a, b) - h * h * reach / 4


def path_distance(x, z, through):
    return min(segment_distance(x, z, a, b) for a, b in zip(through, through[1:]))


class Cave:
    """`air` the open cells, `ice` {cell: the number of the piece of standing ice that fills it}, `rooms` and `way` {(x, z): out} of their floors,
    `cells` {cell: (block, rotation)} as drawn so far."""

    def __init__(self, seed, stand):
        self.seed, self.stand = seed, stand
        self.air, self.ice = set(), {}
        self.rooms, self.way = {}, {}
        self.cells = {}
        self.scores = set()
        self.scored = None

    def swell(self, x, z, rough, salt):
        return (noise3(x, 0, z, rough["Grain"], self.seed + salt) - 0.5) * rough["By"]

    def floor(self):
        """{(x, z): out} of every column whose floor is open, a room's before the way's."""
        return {c: out for c, out in {**self.way, **self.rooms}.items() if (c[0], self.stand, c[1]) in self.air}

    def dig(self, x, z, low, high):
        self.air.update((x, self.stand + h, z) for h in range(low, high + 1))

    # -------------------------------------------------------------------------------------------------------------
    # The air

    def dig_rooms(self, ovals, melt, rough, within, roof, ledges):
        """Rooms that run into each other: `ovals` [{"At": [x, z], "Size": [across, along]}] half sizes, melted together
        over `melt` blocks, no floor past `within` [x, z, radius]. `roof` {"Edge": blocks of air by the wall, "Rise": how
        much more over the middle, "Over": how far in it takes to rise, "Rough"}. `ledges` {"From": the lowest ledge over
        the floor, "Rise": blocks between ledges, "Deep": how far back the wall is broken, "Rough"}: above From the wall
        steps back, below it stands sheer, so nothing there can be climbed."""
        cx, cz, far = within
        reach = ledges["Deep"] + 2
        x0 = min(o["At"][0] - o["Size"][0] for o in ovals) - reach
        x1 = max(o["At"][0] + o["Size"][0] for o in ovals) + reach
        z0 = min(o["At"][1] - o["Size"][1] for o in ovals) - reach
        z1 = max(o["At"][1] + o["Size"][1] for o in ovals) + reach
        for x in range(math.floor(x0), math.ceil(x1) + 1):
            for z in range(math.floor(z0), math.ceil(z1) + 1):
                out = 99.0
                for o in ovals:
                    a, b = o["Size"]
                    q = math.hypot((x - o["At"][0]) / a, (z - o["At"][1]) / b)
                    out = blend(out, (q - 1) * min(a, b), melt)
                out += self.swell(x, z, rough, 0) + self.swell(x, z, {"Grain": 2.2, "By": rough["By"] * 0.45}, 16)
                out = max(out, math.hypot(x - cx, z - cz) - far)
                if out >= reach:
                    continue
                top = roof["Edge"] + noise3(x, 0, z, roof["Rough"]["Grain"], self.seed + 2) * roof["Rough"]["By"]
                if out < 0:
                    self.rooms[(x, z)] = out
                    self.dig(x, z, 0, int(top + roof["Rise"] * ease(-out / roof["Over"])))
                    continue
                back = int((out * 1.5 + 3 * noise3(x, 0, z, 5, self.seed + 3)) / 3) * ledges["Rise"]
                low = ledges["From"] + int(ledges["Rough"]["By"] * noise3(x, 0, z, ledges["Rough"]["Grain"], self.seed + 15))
                for h in range(low + back, int(top - out * 0.9) + 1):
                    if out + (noise3(x, h, z, 5, self.seed + 4) - 0.5) * 3 < ledges["Deep"]:
                        self.air.add((x, self.stand + h, z))

    def dig_way(self, through, width, rough, roof):
        """A winding way: `through` [[x, z], ...], `width` from its middle to its wall, `roof` {"Edge", "Rough"}."""
        reach = width + rough["By"] + 1
        for x in range(math.floor(min(p[0] for p in through) - reach), math.ceil(max(p[0] for p in through) + reach) + 1):
            for z in range(math.floor(min(p[1] for p in through) - reach),
                           math.ceil(max(p[1] for p in through) + reach) + 1):
                out = path_distance(x, z, through) - width + self.swell(x, z, rough, 1)
                if out < 0:
                    self.way[(x, z)] = out
                    top = roof["Edge"] + noise3(x, 0, z, roof["Rough"]["Grain"], self.seed + 5) * roof["Rough"]["By"]
                    self.dig(x, z, 0, int(top + 0.7 * min(3, -out)))

    # -------------------------------------------------------------------------------------------------------------
    # Standing ice

    def stand_ice(self, pieces, keep=()):
        """Ice from floor to roof: `pieces` [{"At": [x, z], "Radius": r, "Foot": wider by this at the floor, "Swell": wider
        by this for each block up, "Crown": wider by this for each block over CrownFrom, "Lean": [dx, dz] for each block
        over CrownFrom, "Ribs": how deep upright ribs cut it}]. No ice takes a cell of the columns `keep`."""
        for i, p in enumerate(pieces):
            (px, pz), start = p["At"], p.get("CrownFrom", 12)
            lx, lz = p.get("Lean", (0, 0))
            ribs = p.get("Ribs", 0)
            for x, y, z in [c for c in self.air if (c[0], c[2]) not in keep]:
                h = y - self.stand
                over = max(0, h - start)
                r = p["Radius"] + p.get("Foot", 0) * max(0, 1 - h / 3.0) + p.get("Swell", 0) * h + p.get("Crown", 0) * over
                off = math.hypot(x - px - lx * over, z - pz - lz * over)
                if off > r + ribs + 1:
                    continue
                r += (noise3(x, y, z, 3, self.seed + 6 + i) - 0.5) * 0.9
                if ribs:
                    r += (noise3(x * 1.5, y * 0.2, z * 1.5, 2.2, self.seed + 60 + i) - 0.5) * 2 * ribs
                if off < r:
                    self.fill_ice([(x, y, z)], i)

    def fill_ice(self, cells, piece=None):
        for cell in cells:
            if cell in self.air:
                self.air.discard(cell)
                self.ice[cell] = piece

    def ground_ice(self, tall, keep=()):
        """Makes the lowest `tall` rows of a room's standing ice sheer: a column of it that fills half of them or more fills
        them all, and one that fills less goes, but for a foot one block high where it stood on the floor. So no floor lies
        under a low overhang and no bulge is a step up. A floor cell that ice shuts in on three sides fills up too. Columns
        in `keep` lose what stands in them."""
        low = {c: [(c[0], self.stand + h, c[1]) for h in range(tall)] for c in self.rooms}
        for c, cells in low.items():
            held = [cell for cell in cells if cell not in self.air]
            if not held or len(held) == tall and c not in keep:
                continue
            if c not in keep and (len(held) * 2 >= tall or any(cell not in self.ice for cell in held)):
                self.fill_ice(cells, self.ice.get(held[0]))
                continue
            for cell in held:
                if cell in self.ice and (cell[1] > self.stand or c in keep):
                    del self.ice[cell]
                    self.air.add(cell)
        shut = True
        while shut:
            shut = [c for c, cells in low.items() if cells[0] in self.air and c not in keep and sum(
                (c[0] + dx, self.stand + 1, c[1] + dz) in self.ice for dx, dz in SIDES) >= 3]
            for c in shut:
                self.fill_ice(low[c])

    def fill_niches(self, tall, wide, reach, keep=()):
        """Fills, `tall` rows up, every floor cell of a room too tight to be reached: one further than `reach` from the
        middle of any open square `wide` cells across. Columns in `keep` stay open."""
        half = wide // 2
        near = [(dx, dz) for dx in range(-half, half + 1) for dz in range(-half, half + 1)]
        span = math.ceil(reach)
        about = [(dx, dz) for dx in range(-span, span + 1) for dz in range(-span, span + 1) if math.hypot(dx, dz) <= reach]
        ground = {c for c in {**self.way, **self.rooms} if (c[0], self.stand + 1, c[1]) in self.air}
        middle = {(x, z) for x, z in ground if all((x + dx, z + dz) in ground for dx, dz in near)}
        for x, z in sorted(ground & set(self.rooms)):
            if (x, z) not in keep and not any((x + dx, z + dz) in middle for dx, dz in about):
                self.fill_ice([(x, self.stand + h, z) for h in range(tall)])

    def score(self, slashes, block, piece):
        """Claw marks: `slashes` [{"From": [x, h], "To": [x, h]}] cut across the south face of the standing ice `piece`."""
        for s in slashes:
            (x0, h0), (x1, h1) = s["From"], s["To"]
            for h in range(min(h0, h1), max(h0, h1) + 1):
                x = round(x0 + (x1 - x0) * (h - h0) / (h1 - h0))
                face = [z for (ix, iy, z), n in self.ice.items()
                        if n == piece and (ix, iy) == (x, self.stand + h) and (ix, iy, z + 1) in self.air]
                if face:
                    self.scores.add((x, self.stand + h, max(face)))
        self.scored = block

    # -------------------------------------------------------------------------------------------------------------
    # The skin

    def skin(self, thick, ground, rock, ice, snow):
        """Closes everything round the air `thick` blocks deep. `ground` {"Snow", "Bare": blocks showing through it,
        "Share": how much of it, "Under": what lies below, "Trail": {"Through", "Width", "Block"}}; `rock` {"Main", "Band"};
        `ice` {"Light", "Dark", "Cold": [z where ice is rare, z where it is thickest], "Heart": a block that glows, "Hearts":
        0 to 1, how much of the standing ice's face it seams, out of a step's reach
        and clear of the claw marks}; `snow` caps every ledge."""
        reach = range(-thick, thick + 1)
        shell = {(x + dx, y + dy, z + dz) for x, y, z in self.air for dx in reach for dy in reach for dz in reach}
        warm, cold = ice["Cold"]
        by_claws = {(x + dx, y + dy) for x, y, _ in self.scores for dx in (-2, -1, 0, 1, 2) for dy in (-1, 0, 1)}
        trail = ground["Trail"]
        for x, y, z in sorted((shell | set(self.ice)) - self.air):
            if y < self.stand:
                block = ground["Under"]
                if y == self.stand - 1:
                    block = ground["Snow"]
                    wide = trail["Width"] * (0.1 + noise3(x, 0, z, 3.5, self.seed + 21))
                    if path_distance(x, z, trail["Through"]) < wide and roll3(x, 0, z, self.seed) < 0.72:
                        block = trail["Block"]
                    elif noise3(x, 0, z, 6, self.seed + 20) < ground["Share"]:
                        block = ground["Bare"][int(noise3(x, 0, z, 2.5, self.seed + 22) * len(ground["Bare"]))]
            elif (x, y, z) in self.scores:
                block = self.scored
            elif (x, y, z) in self.ice:
                block = ice["Light"] if noise3(x * 1.5, y * 0.3, z * 1.5, 3, self.seed + 13) > 0.46 else ice["Dark"]
                if 2 < y - self.stand < 12 and noise3(x, y * 0.4, z, 2, self.seed + 17) < ice["Hearts"] and (x, y) not in by_claws \
                        and any((x + dx, y, z + dz) in self.air for dx, dz in SIDES):
                    block = ice["Heart"]
            elif (x, y + 1, z) in self.air:
                block = snow
            else:
                share = 0.26 * ease((warm - z) / float(warm - cold))
                vein = noise3(x + y * 0.6, y * 1.5, z - y * 0.4, 6, self.seed + 10)
                if vein > 0.72 - share and noise3(x, y, z, 3, self.seed + 12) > 0.42:
                    block = ice["Light"]
                elif vein > 0.64 - share:
                    block = ice["Dark"]
                else:
                    block = rock["Band"] if noise3(x * 0.3, y * 2.2, z * 0.3, 5, self.seed + 11) > 0.66 else rock["Main"]
            self.cells[(x, y, z)] = (block, 0)
        for x, y, z in self.ice:    # a foot of ice low enough to step on wears snow: ice is slippery ground
            if (x, y + 1, z) in self.air:
                self.cells[(x, y, z)] = (snow, 0)

    # -------------------------------------------------------------------------------------------------------------
    # What lies, grows and hangs in it. `free(x, z)` says whether a spot may hold anything.

    def bank_snow(self, full, half, stone, free):
        """Snow heaped against the foot of the walls and the ice, a block by the wall and a half before it, and stone fallen
        from the walls where the snow is thin: `stone` {"Full", "Half", "Bits": [blocks]}."""
        floor = self.floor()
        for x, z in sorted(floor):
            near = min((math.hypot(dx, dz) for dx in (-2, -1, 0, 1, 2) for dz in (-2, -1, 0, 1, 2)
                        if (x + dx, z + dz) not in floor), default=9)
            deep = noise3(x, 0, z, 4, self.seed + 30)
            if not free(x, z) or near >= 2.3:
                continue
            q = roll3(x, 1, z, self.seed + 31)
            if deep > 0.45:
                self.cells[(x, self.stand, z)] = (full if near < 1.1 and deep > 0.53 else half, 0)
            elif near < 1.1 and q < 0.55:
                self.cells[(x, self.stand, z)] = (stone["Full"] if q < 0.25 else stone["Half"], 0)
            elif q < 0.25:
                self.cells[(x, self.stand, z)] = (stone["Bits"][int(q * 4 * len(stone["Bits"]))], 0)

    def hang(self, pieces, count, apart, clear, inside):
        """Hangs up to `count` whole pieces of ice from the rooms' roofs, `apart` blocks from each other, none lower than
        `clear` over the floor nor nearer a wall than `inside`: `pieces` [[(cell, (block, rotation)), ...]] as their files
        hold them."""
        top = {}
        for x, y, z in self.air:
            top[(x, z)] = max(top.get((x, z), y), y)
        hung = []
        for _, x, z in sorted((roll3(x, 7, z, self.seed + 40), x, z) for (x, z), out in self.rooms.items() if out < -inside):
            if len(hung) == count:
                break
            if any(math.hypot(x - a, z - b) < apart for a, b in hung) or (x, z) not in top:
                continue
            piece = pieces[int(roll3(z, 3, x, self.seed + 41) * len(pieces))]
            turns = int(roll3(x, 9, z, self.seed) * 4)
            root = top[(x, z)] + 1 - max(c[1] for c, _ in piece)
            put = {}
            for (a, b, c), (block, rotation) in piece:
                for _ in range(turns):
                    a, c = c, -a
                put[(x + a, root + b, z + c)] = (block, rotation & ~3 | (rotation + turns) & 3)
            if any(c in self.air and c[1] < self.stand + clear for c in put):
                continue
            self.cells.update((c, b) for c, b in put.items() if c in self.air)
            hung.append((x, z))
        return hung

    def over(self, cell, clear, low):
        """May anything hang in `cell`: `clear` blocks up over a room's floor, `low` anywhere else?"""
        return cell[1] - self.stand >= (clear if (cell[0], cell[2]) in self.rooms else low)

    def drip(self, block, share, clear, low):
        """Icicles in clusters on the roof and under whatever juts from the walls, `clear` blocks up or more over
        a room's floor and `low` anywhere else: on `share` of the cells there where they hang thickest."""
        for x, y, z in sorted(self.air):
            if (x, y + 1, z) in self.air or (x, y, z) in self.cells \
                    or roll3(x, y, z, self.seed + 42) >= share * ease(noise3(x, y, z, 6, self.seed + 45) * 3 - 1):
                continue
            above = self.cells.get((x, y + 1, z), ("",))[0]
            if above.startswith("Rock_") and "Icicle" not in above and "Crystal" not in above and self.over((x, y, z), clear, low):
                self.cells[(x, y, z)] = (block, UPSIDE_DOWN)

    def grow_crystals(self, blocks, share, lit, clear, low, free):
        """Crystals on the ledges, and by the wall's foot where the cave is deepest: a `share` [least, most] of the spots,
        thickening from `lit` [z of the least, z of the most], and as many again hung from the roof, where `over`
        lets them. Between the wall's foot and `low` blocks up, where a jump reaches, there are none."""
        far, near = lit
        floor = self.floor()
        for x, y, z in sorted(self.air):
            under = self.cells.get((x, y - 1, z), ("",))[0]
            over = self.cells.get((x, y + 1, z), ("",))[0]
            hung = self.over((x, y, z), clear, low) and over.startswith("Rock_") and "Icicle" not in over and "Crystal" not in over
            if (x, y, z) in self.cells or not hung and (not under.startswith(("Soil_Snow", "Rock_")) or "_Half" in under):
                continue
            cold = ease((far - z) / float(far - near))
            foot = y == self.stand and cold > 0.5 and floor[(x, z)] > -1.2 and free(x, z)
            if (y >= self.stand + low or foot) and roll3(x, y, z, self.seed + 43) < share[0] + (share[1] - share[0]) * cold:
                self.cells[(x, y, z)] = (blocks[int(roll3(x, y, z, self.seed + 44) * len(blocks))],
                                         UPSIDE_DOWN if hung else 0)

    def nest(self, at, size, gap, bed, rim, tusk, tusks, litter, free):
        """A great beast's nest, open to the south: `at` [x, z], `size` [half across, half along] of its bedding, `gap` the
        half width of its way in, `bed` the blocks of its floor, `rim` {"Log", "Half", "Fill"} heaped round it a block high,
        the logs lying along it and the ground round it trodden bare, `tusk` a bone, `tusks` of which stand round the rim,
        `litter` {block: share} strewn over the bedding."""
        horns = {(round(at[0] + 1.1 * size[0] * math.sin(a)), round(at[1] + 1.1 * size[1] * math.cos(a)))
                 for i in range(tusks) for a in [2 * math.pi * (i + 0.5 + 0.5 * (roll3(i, 0, 0, self.seed + 52) - 0.5)) / tusks]}
        for x, z in sorted(self.floor()):
            dx, dz = (x - at[0]) / float(size[0]), (z - at[1]) / float(size[1])
            r = math.hypot(dx, dz) + (noise3(x, 0, z, 3, self.seed + 50) - 0.5) * 0.2
            if r >= 1.45 or not free(x, z):
                continue
            q = roll3(x, 2, z, self.seed + 51)
            here = (x, self.stand, z)
            self.cells[(x, self.stand - 1, z)] = (bed[int(noise3(x, 1, z, 2.5, self.seed + 53) * len(bed))], 0)
            self.cells.pop(here, None)
            if r >= 1.28:
                continue
            if r >= 0.92:
                if abs(x - at[0]) <= gap and z > at[1]:
                    continue
                along = "x" if abs(dz) > abs(dx) else "z"
                horn = (x, z) in horns and (x, self.stand + 1, z) in self.air
                if horn or q < 0.55:
                    self.cells[here] = (rim["Log"], LYING[along])
                else:
                    self.cells[here] = (rim["Fill"] if q < 0.8 else rim["Half"], 0)
                if horn:
                    self.cells[(x, self.stand + 1, z)] = (tusk, 0)
                continue
            for block, share in litter.items():
                if q < share:
                    self.cells[here] = (block, 0)
                    break
                q -= share

    def fallen_tent(self, at, way, ridge, hide, sheet, snow, drift, torn, free):
        """A tent fallen in on the snow that drifted into it, so it shelters nobody: `at` [x, z] the middle of its mouth,
        `way` 1 or -1 the way along x it runs back, `ridge` the height of its ridge row by row from the mouth, `hide` the
        sloped hide, `sheet` the flat one, `drift` the half block of snow that lies round it, `torn` the share of
        the hide that is gone."""
        wide = max(ridge) + 1
        for k, tall in enumerate([-1] + list(ridge) + [-1], -1):
            for i in range(-wide, wide + 1):
                x, z, h = at[0] + way * k, at[1] + i, tall - abs(i)
                if (x, self.stand, z) not in self.air or not free(x, z):
                    continue
                if h < 0 and (tall < 0 or h < -1 or abs(i) == wide):
                    if abs(i) < wide or 0 <= k < len(ridge):
                        self.cells[(x, self.stand, z)] = (drift, 0)
                    continue
                q = roll3(x, k, z, self.seed + 70)
                for up in range(max(h, 0)):
                    self.cells[(x, self.stand + up, z)] = (snow, 0)
                if h < 0:
                    if q < 0.5:
                        self.cells[(x, self.stand, z)] = (sheet, 0)
                elif q >= torn:
                    self.cells[(x, self.stand + h, z)] = (hide, 0 if i > 0 else 2) if i else (sheet, 0)
                else:
                    self.cells.pop((x, self.stand + h, z), None)

    def entries(self, ground):
        """{cell: prefab entry}, every block that is none of `ground` marked to stand without support."""
        out = {}
        for cell, (block, rotation) in self.cells.items():
            out[cell] = {"name": block}
            if rotation:
                out[cell]["rotation"] = rotation
            if block not in ground:
                out[cell]["support"] = STANDS
        return out


# ----------------------------------------------------------------------------------------------------------------
# The proof


class Probe:
    """A finished cave as the blocks' own boxes fill it, by cell: `cells` {cell: (block, rotation)}, `info` a
    blockinfo.BlockInfo. A footing is (x, y, z), y the height the feet are at, the top of whatever stands there."""

    def __init__(self, info, cells):
        self.boxes, self.shut, self.names = {}, set(), {}
        for cell, (name, rotation) in cells.items():
            block = info.get(name)
            if not block.solid:
                continue
            x, y, z = cell
            own = block.turned(rotation)
            if block.shuts:
                self.shut.add(cell)
            for part in [(0, 0, 0)] + block.fillers(rotation):
                inside = [(max(lo[1], part[1]), min(hi[1], part[1] + 1)) for lo, hi in own
                          if all(lo[i] < part[i] + 1 and hi[i] > part[i] for i in range(3))]
                if inside:
                    at = (x + part[0], y + part[1], z + part[2])
                    self.boxes.setdefault(at, []).append((y + min(a for a, _ in inside), y + max(b for _, b in inside)))
                    self.names[at] = name

    def clear_over(self, x, y, z, tall):
        """Is there nothing in the column (x, z) between the heights `y` and `y + tall`?"""
        return not any(lo < y + tall and hi > y + 1e-6 for row in range(math.floor(y), math.ceil(y + tall))
                       for lo, hi in self.boxes.get((x, row, z), ()))

    def footings(self, tall=1.8):
        """{(x, z): [heights]} a body `tall` high can stand at."""
        out = {}
        for (x, _, z), parts in self.boxes.items():
            for _, top in parts:
                if top not in out.get((x, z), ()) and self.clear_over(x, top, z, tall):
                    out.setdefault((x, z), []).append(top)
        return out

    @staticmethod
    def walk(feet, start, up):
        """The footings reached from `start` by steps to a neighbour no more than `up` higher, and any drop."""
        came, todo = {start}, [start]
        while todo:
            x, y, z = todo.pop()
            for dx, dz in SIDES:
                for ny in feet.get((x + dx, z + dz), ()):
                    there = (x + dx, ny, z + dz)
                    if ny - y <= up and there not in came:
                        came.add(there)
                        todo.append(there)
        return came

    @staticmethod
    def climb(feet, start, up, across, slope):
        """The footings a jumper reaches: `up` blocks higher at most, over a gap of `across` blocks to one level with him
        and `slope` less for each block up. What stands between never stops a jump, so this finds more than he has."""
        near = sorted((math.hypot(dx, dz), dx, dz) for dx in range(-9, 10) for dz in range(-9, 10) if dx or dz)
        came, todo = {start}, [start]
        while todo:
            x, y, z = todo.pop()
            for far, dx, dz in near:
                if far > across + 1:
                    break
                for ny in feet.get((x + dx, z + dz), ()):
                    there = (x + dx, ny, z + dz)
                    if there not in came and ny - y <= up and far <= across + 1 - slope * max(0, ny - y):
                        came.add(there)
                        todo.append(there)
        return came

    def body_footings(self, wide, tall):
        """{(x, z): [heights]} a body `wide` across and `tall` high can stand at with its middle on a cell's, resting on the
        highest thing under it."""
        reach = math.ceil(wide / 2.0 - 0.5)
        under = [(dx, dz) for dx in range(-reach, reach + 1) for dz in range(-reach, reach + 1)]
        tops = self.footings(0.01)
        out = {}
        for (x, z), heights in tops.items():
            around = {h for dx, dz in under for h in tops.get((x + dx, z + dz), ())}
            for h in sorted(around):
                if any(abs(h - own) <= 1.01 for own in heights) \
                        and all(self.clear_over(x + dx, h, z + dz, tall) for dx, dz in under):
                    out.setdefault((x, z), []).append(h)
        return out

    def leak(self, start, bounds):
        """The first cell outside `bounds` ((x, y, z), (x, y, z)) that air poured in at the cell `start` gets to, by faces,
        edges or corners, through all but whole, opaque cubes; None when the place is sealed."""
        lo, hi = bounds
        held, todo = {start}, [start]
        while todo:
            cell = todo.pop()
            for d in AROUND:
                there = tuple(c + s for c, s in zip(cell, d))
                if there in self.shut or there in held:
                    continue
                if any(c < a or c > b for c, a, b in zip(there, lo, hi)):
                    return there
                held.add(there)
                todo.append(there)
        return None
