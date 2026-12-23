"""The shapes of a rock wall: rock laid down in beds that run along it, the ledges and slots the weather leaves between
them, and the blocks that have come off it and lie at its foot. Every one a pure function of a place and a seed, like
noise.py: a place brings its own blocks and its own rule for where a player may stand.
"""
import math

from .noise import crease, ease, noise, roll


class Beds:
    """Rock in beds: each `thick` ([least, most]) rows deep, heaving by up to `heave` rows either way about every
    `grain` blocks, so a bed runs along a wall, dips, and breaks off a row where it steps."""

    ROWS = 160
    UNDER = 24

    def __init__(self, rocks, thick, heave, grain, seed):
        self.heave, self.grain, self.seed = heave, grain, seed
        self.rows = []
        bed, last = 0, None
        while len(self.rows) < self.ROWS:
            deep = thick[0] + int(roll(bed, 1, seed) * (thick[1] - thick[0] + 1))
            choice = [rock for rock in rocks if rock != last] or list(rocks)
            last = choice[int(roll(bed, 2, seed) * len(choice))]
            self.rows += [(bed, row, deep, last) for row in range(deep)]
            bed += 1

    def at(self, x, y, z):
        """(bed, row in it from its foot, its rows, its rock) of a cell."""
        swell = (noise(x, z, self.grain, self.seed + 1) - 0.5) * 2.0 * self.heave
        return self.rows[max(0, min(self.ROWS - 1, y + self.UNDER + math.floor(swell)))]

    def slot(self, x, y, z, share):
        """Whether the weather has cut this cell back: the foot row of a bed at least two deep, along `share` of its
        length. A slot is one row high, so nobody stands in it."""
        bed, row, deep, _ = self.at(x, y, z)
        return row == 0 and deep > 1 and noise(x + bed * 37, z - bed * 53, 7.0, self.seed + 2) < share


def buttress(x, z, out, grain, seed):
    """How far, -`out` to `out`, a wall's face is moved here: broad noses of rock with narrow clefts between them."""
    return out * (1.0 - 2.0 * crease(x, z, grain, seed, 2) ** 2)


def stepped(rise, step, seed, x, z):
    """`rise` broken into treads: level over most of a step, then up the next in a block or two."""
    if rise <= 0:
        return 0.0
    q = rise / step + 0.35 * (noise(x, z, 9.0, seed) - 0.5)
    whole = math.floor(q)
    return max(0.0, step * (whole + ease((q - whole - 0.7) / 0.2)))


def boulder(x, z, seed, size):
    """The cells (dx, dy, dz) of a fallen block about its foot at (x, z): a lump of `size` ([least, most]) cells, never
    a cube, each resting on the ground or on another."""
    count = size[0] + int(roll(x, z, seed) * (size[1] - size[0] + 1))
    cells = [(0, 0, 0)]
    for i in range(1, count * 4):
        if len(cells) >= count:
            break
        foot = cells[int(roll(x * 5 + i, z, seed + 1) * len(cells))]
        way = ((1, 0, 0), (0, 0, 1), (-1, 0, 0), (0, 0, -1), (0, 1, 0))[int(roll(x, z * 5 + i, seed + 2) * 5)]
        cell = tuple(a + b for a, b in zip(foot, way))
        if cell not in cells and (cell[1] == 0 or (cell[0], cell[1] - 1, cell[2]) in cells):
            cells.append(cell)
    return cells
