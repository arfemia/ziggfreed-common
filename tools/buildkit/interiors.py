"""What the inside of any built place is dressed with: walls laid in courses between piers, an arch cut through one, a
picture drawn on one in blocks, the timbers under a pitched roof. Each brings no look of its own: the place names its
blocks.

A wall runs along `axis` ('x' or 'z') on the row `line`, one cell thick, and `cells` are its places along that axis.
"""
from .masonry import bay_heads


def spot(axis, line, a):
    """The (x, z) of the place `a` along a wall."""
    return (a, line) if axis == "x" else (line, a)


def courses(*rows):
    """A block per row of a wall from its foot up: `rows` is [(the last row it reaches, block)], lowest first; above the
    last one its block goes on."""
    def at(y):
        for top, block in rows:
            if y <= top:
                return block
        return rows[-1][1]
    return at


def wall(cv, axis, line, cells, y0, y1, coat, piers=(), pier=None, over=True):
    """The rows y0 to y1 of a wall over `cells`: `coat(y)` between its piers, `pier(y)` at the places in `piers`."""
    for a in cells:
        x, z = spot(axis, line, a)
        for y in range(y0, y1 + 1):
            cv.put(x, y, z, (pier if pier and a in piers else coat)(y), 0, over)


def archway(cv, axis, line, cells, spring, rise, top, coat, ring, key=None):
    """A round-headed opening the whole width of `cells` and the wall over it up to the row `top`: its head laid in
    `ring`, the stone or two at its crown in `key`. Returns the highest open row over each cell."""
    heads = bay_heads(cells, spring, rise)
    for i, (a, head) in enumerate(zip(cells, heads)):
        x, z = spot(axis, line, a)
        for y in range(head + 1, top + 1):
            crown = key and i in (len(cells) // 2, (len(cells) - 1) // 2)
            cv.put(x, y, z, (key if crown else ring) if y <= head + 1 else coat(y))
    return heads


def picture(cv, axis, line, cells, top, rows, legend):
    """A picture in blocks: `rows` its lines from the row `top` down, one letter a cell, read along `cells` in the order
    a viewer sees them from left to right; `legend` {letter: block}, a letter it lacks leaves the cell alone."""
    for i, row in enumerate(rows):
        for a, letter in zip(cells, row):
            if letter in legend:
                x, z = spot(axis, line, a)
                cv.put(x, top - i, z, legend[letter])


def truss(cv, axis, line, a0, a1, y, under, beam, post):
    """A roof truss across a hall from a0 to a1 with its tie beam in the row `y`: a king post up the middle, a strut
    halfway out on either side, and rafters that follow the roof, `under(a)` being the highest free row below it."""
    middle = {(a0 + a1) // 2, (a0 + a1 + 1) // 2}
    quarter = (a1 - a0) // 4
    for a in range(a0, a1 + 1):
        x, z = spot(axis, line, a)
        roof = under(a)
        cv.put(x, y, z, beam)
        if roof > y:
            cv.put(x, roof, z, beam)
        if a in middle or min(a - a0, a1 - a) == quarter:
            for row in range(y + 1, roof):
                cv.put(x, row, z, post)
