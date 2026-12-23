"""What a mason builds in any place: a shaft on a buttressed ground storey, an arch cut through a wall, a steep roof, a round
tower, a ring of arches, a bell. Each brings no look of its own: the place names its blocks, or a function that picks
one for a cell.

A square or round plan here is even: its middle is the corner where four cells meet, (cx, cz) the first cell on the
plus side of it, so a way of even width runs straight through. `out` counts a cell's place from that middle, 0 for the
two cells beside it, the same on both sides.
"""
import math

from .canvas import NORMAL, facing, pick


def out(d):
    """How many cells `d` stands from the middle between -1 and 0."""
    return d if d >= 0 else -1 - d


def of(block, x, y, z):
    return block(x, y, z) if callable(block) else block


def mottled(salt, options, size=3, loose=4):
    """A block per cell of a wall, in stains about `size` cells across and as high, one cell in `loose` its own.
    `options` is [(block, weight)], or a function y -> such a list, for a wall that changes as it rises."""
    own = pick([(True, 1), (False, loose - 1)], salt + "/loose")
    picks = {}

    def at(x, y, z):
        rows = options(y) if callable(options) else options
        key = tuple(rows)
        if key not in picks:
            picks[key] = pick(rows, salt)
        return picks[key](x, y, z) if own(x, y, z) else picks[key](x // size, y // size, z // size)
    return at


class Archway:
    """An opening 2 * `half` wide with a round head: its sides rise to the row `spring`, its middle `rise` over that."""

    def __init__(self, half, spring, rise):
        self.half, self.spring, self.rise = half, spring, rise

    def top(self, d):
        """The highest open row `d` cells across from the middle, or None beside the opening."""
        i = out(d)
        if i >= self.half:
            return None
        return self.spring + int(round(self.rise * math.sqrt(1 - ((i + 0.5) / self.half) ** 2)))

    def open(self, d, y):
        top = self.top(d)
        return top is not None and y <= top

    def ring(self, d, y):
        """Is the cell one of the stones round the opening?"""
        return not self.open(d, y) and any(self.open(d + a, y - b) for a in (-1, 0, 1) for b in (0, 1))


def plate(cv, cx, cz, half, y, block, inner=0, keep=None):
    """One row of a square plan `half` cells out each way, hollow inside `inner`, but where `keep(dx, y, dz)`."""
    for dz in range(-half, half):
        for dx in range(-half, half):
            if max(out(dx), out(dz)) >= inner and not (keep and keep(dx, y, dz)):
                b = of(block, cx + dx, y, cz + dz)
                if b:
                    cv.put(cx + dx, y, cz + dz, b)


def edge(half):
    """[(dx, dz, side)] round a square plan `half` out: `side` the way each cell faces, None at a corner."""
    k = half - 1
    rows = []
    for dz in range(-half, half):
        for dx in range(-half, half):
            a, b = out(dx) == k, out(dz) == k
            if a and b:
                rows.append((dx, dz, None))
            elif a:
                rows.append((dx, dz, "E" if dx > 0 else "W"))
            elif b:
                rows.append((dx, dz, "S" if dz > 0 else "N"))
    return rows


def sloped(cv, cx, cz, half, y, slope, corner, keep=None):
    """One course round a square plan whose blocks lean back: `slope` a stair or a roof block, turned to its side."""
    for dx, dz, side in edge(half):
        if keep and keep(dx, y, dz):
            continue
        if side:
            cv.put(cx + dx, y, cz + dz, slope, facing(side))
        elif corner:
            cv.put(cx + dx, y, cz + dz, corner)


def on_face(cx, cz, side, d, k):
    """The cell (x, z) of a square plan's face `side`: `d` along it from the middle, `k` out from the middle (`out`)."""
    nx, nz = NORMAL[side]
    return cx + (d if nz else k if nx > 0 else -1 - k), cz + (d if nx else k if nz > 0 else -1 - k)


def recesses(half, faces, way):
    """A `keep` for `storey`: an arched recess shaped as the Archway `way` in the middle of each of `faces`, as deep as
    the storey is thick, so the shaft's own wall closes it."""
    def inside(dx, y, dz):
        for side in faces:
            nx, nz = NORMAL[side]
            along, across = (dz, dx) if nx else (dx, dz)
            if out(across) >= half and (across >= 0) == (nx + nz > 0) and way.open(along, y):
                return True
        return False
    return inside


def storey(cv, cx, cz, half, y, tall, rough, wall, band, slopes, keep=None):
    """The ground storey of a square tower whose shaft is `half` out: a wall one proud of the shaft, on a plinth of `rough`
    stone one prouder that leans back in its third row, a course of `band` round its head in the row `y + tall - 1` with a
    leaning course over it, and at each corner two buttresses that step back under it. `slopes` is (the leaning block
    of the plinth, of the head); `keep(dx, y, dz)` leaves cells open (`recesses`, a way through)."""
    def put(dx, row, dz, block, turn=0):
        if not (keep and keep(dx, row, dz)):
            cv.put(cx + dx, row, cz + dz, of(block, cx + dx, row, cz + dz), turn)
    for row in range(y, y + tall):
        for dx, dz, _ in edge(half + 1):
            put(dx, row, dz, band if row == y + tall - 1 else wall)
    sloped(cv, cx, cz, half + 1, y + tall, slopes[1], band, keep)
    for row in (y, y + 1):
        for dx, dz, _ in edge(half + 2):
            put(dx, row, dz, rough)
    sloped(cv, cx, cz, half + 2, y + 2, slopes[0], None, keep)
    for side in NORMAL:
        for d in range(-half - 1, half + 1):
            if out(d) >= half - 1:
                x, z = on_face(cx, cz, side, d, half + 1)
                for row in range(y, y + tall - 2):
                    put(x - cx, row, z - cz, rough)
                put(x - cx, y + tall - 2, z - cz, slopes[0], facing(side))


def shaft(cv, cx, cz, half, y0, y1, wall, pier=None, keep=None):
    """A square tower's walls, one thick, and with `pier` a pier standing one proud of both faces at each corner."""
    for y in range(y0, y1 + 1):
        for dx, dz, _ in edge(half):
            if not (keep and keep(dx, y, dz)):
                cv.put(cx + dx, y, cz + dz, of(wall, cx + dx, y, cz + dz))
        if pier:
            for sx in (half, -half - 1):
                for sz in (half, -half - 1):
                    for x, z in ((sx, sz), (sx - (1 if sx > 0 else -1), sz), (sx, sz - (1 if sz > 0 else -1))):
                        cv.put(cx + x, y, cz + z, of(pier, cx + x, y, cz + z))


def hip_roof(cv, cx, cz, half, y, slope, rib, rise=2):
    """A roof of four slopes over a square plan, drawn from its eaves at `half` in to its tip: `slope` a roof block
    `rise` rows high (the game's Roof is one, its Roof_Steep two), `rib` the hips. Returns the row over its tip."""
    for k in range(half, 0, -1):
        for dx, dz, side in edge(k):
            if side:
                cv.put(cx + dx, y, cz + dz, slope, facing(side))
            else:
                for row in range(rise):
                    cv.put(cx + dx, y + row, cz + dz, rib)
        y += rise
    return y


def disc(radius):
    """The cells of a round even plan: every one whose middle lies within `radius`."""
    reach = int(math.ceil(radius)) + 1
    return {(dx, dz) for dx in range(-reach, reach) for dz in range(-reach, reach)
            if math.hypot(dx + 0.5, dz + 0.5) <= radius}


def drum(cv, cx, cz, y0, y1, radius, block, keep=None):
    """A round tower's wall, `radius(y)` out in each row, closed where one row stands wider than its neighbour."""
    rows = {y: disc(radius(y)) for y in range(y0, y1 + 1)}
    for y, held in rows.items():
        over, under = rows.get(y + 1, held), rows.get(y - 1, held)
        for dx, dz in sorted(held):
            inside = all((dx + a, dz + b) in held for a, b in NORMAL.values())
            if inside and (dx, dz) in over and (dx, dz) in under or keep and keep(dx, y, dz):
                continue
            b = of(block, cx + dx, y, cz + dz)
            if b:
                cv.put(cx + dx, y, cz + dz, b)


def cone(cv, cx, cz, y, radii, block):
    """A round roof: one filled row to each of `radii`, from the eaves up. Returns the row over the last."""
    for r in radii:
        for dx, dz in sorted(disc(r)):
            cv.put(cx + dx, y, cz + dz, of(block, cx + dx, y, cz + dz))
        y += 1
    return y


def bell(cv, cx, cz, top, metal, trim, lip, clapper):
    """A bell six wide and five high hung with its crown in the row `top`: a narrow crown, a waist, a flared `lip`
    (half blocks), its clapper showing under it."""
    plate(cv, cx, cz, 1, top, trim)
    for y in (top - 1, top - 2):
        plate(cv, cx, cz, 2, y, metal, keep=lambda dx, _, dz, y=y: y == top - 1 and out(dx) == out(dz) == 1)
    plate(cv, cx, cz, 2, top - 3, trim)
    plate(cv, cx, cz, 3, top - 4, lip, inner=1, keep=lambda dx, _, dz: out(dx) == out(dz) == 2)
    plate(cv, cx, cz, 1, top - 4, clapper)


def quarter_ring(radius):
    """[(i, j)] a quarter of a ring one cell thick, counted out from the middle both ways, in order from the first
    axis to the second, every cell sharing a side with the next, so a wall on it has no gap at its corners."""
    cells = sorted(((i, j) for i in range(int(radius) + 2) for j in range(int(radius) + 2)
                    if abs(math.hypot(i + 0.5, j + 0.5) - radius) < 0.5),
                   key=lambda c: math.atan2(c[1] + 0.5, c[0] + 0.5))
    path = [cells[0]]
    for i, j in cells[1:]:
        a, b = path[-1]
        if a != i and b != j:
            path.append((a, j))
        path.append((i, j))
    return list(dict.fromkeys(path))


def bay_heads(cells, spring, rise):
    """The highest open row over each of a bay's `cells` (the cells between its two posts, in order), a round arch."""
    n = len(cells)
    return [spring + int(round(rise * math.sqrt(1 - ((k + 0.5) * 2.0 / n - 1) ** 2))) for k in range(n)]
