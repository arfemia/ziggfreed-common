"""A piece drawn once from its own front and stood facing any side: its cells counted along its front, back from it and
up, so a stall, a shrine or a bench needs no compass in its drawing. A piece is turned, never mirrored, so a block two
cells wide keeps its cells beside it.
"""
from .canvas import LYING, NORMAL, RAISED, facing

LOOKS = ("front", "right", "back", "left")      # the sides of a piece, as someone facing it sees them


class Frame:
    """`cv` seen from a piece's front: `i` cells to the right as someone facing it sees it, `j` cells back from its
    front row, `y` as the canvas counts. (`x`, `z`) is the piece's cell i 0, j 0 and `front` the side it faces."""

    def __init__(self, cv, x, z, front):
        self.cv, self.x, self.z, self.front = cv, x, z, front
        self.fx, self.fz = NORMAL[front]

    def at(self, i, j=0):
        return self.x + self.fz * i - self.fx * j, self.z - self.fx * i - self.fz * j

    def side(self, look):
        """The compass side of the piece's own side `look`."""
        fx, fz = self.fx, self.fz
        want = {"front": (fx, fz), "right": (fz, -fx), "back": (-fx, -fz), "left": (-fz, fx)}[look]
        return next(s for s, n in NORMAL.items() if n == want)

    def put(self, i, y, j, block, look=None, over=True):
        """`block` in one cell, its own front turned to the piece's side `look` (None: unturned, for a block that has
        no front)."""
        x, z = self.at(i, j)
        return self.cv.put(x, y, z, block, facing(self.side(look)) if look else 0, over)

    def rail(self, i, y, j, block, along="i", over=True):
        """A wall, fence or pane, which runs along X unturned, turned to run along the piece's `i` or `j`."""
        x, z = self.at(i, j)
        return self.cv.put(x, y, z, block, 0 if (self.fz != 0) == (along == "i") else 1, over)

    def beam(self, i, y, j, block, along="i", over=True):
        """A beam, pole or pipe, which stands upright unturned, laid on its side along the piece's `i` or `j`. A block
        laid so holds nothing on its long sides: what hangs from it hangs from a full block let into it."""
        x, z = self.at(i, j)
        return self.cv.put(x, y, z, block, LYING + ((self.fz != 0) == (along == "i")), over)

    def raised(self, i, y, j, block, over=True):
        """A half block in its cell's upper half, for what stands on it."""
        x, z = self.at(i, j)
        return self.cv.put(x, y, z, block, RAISED, over)

    def get(self, i, y, j):
        x, z = self.at(i, j)
        return self.cv.get(x, y, z)

    def fill(self, i0, y0, j0, i1, y1, j1, block, look=None, over=True):
        """Every cell of the box, `block` a block id or a function (i, y, j) -> block id or None (skip)."""
        for y in range(y0, y1 + 1):
            for j in range(j0, j1 + 1):
                for i in range(i0, i1 + 1):
                    b = block(i, y, j) if callable(block) else block
                    if b:
                        self.put(i, y, j, b, look, over)

    def column(self, i, j, y0, y1, block):
        self.fill(i, y0, j, i, y1, j, block)

    def box(self, i0, y0, j0, i1, y1, j1):
        """The two corners of the box in the canvas's cells, as a mark takes them."""
        (ax, az), (bx, bz) = self.at(i0, j0), self.at(i1, j1)
        return (ax, y0, az), (bx, y1, bz)
