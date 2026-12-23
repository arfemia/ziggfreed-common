"""What stands outdoors in any place: a way worn down its middle, a leafy crown cut to the room it has, a line hung
between two posts. Each brings no look of its own: the place names its blocks.
"""
import math

from .canvas import pick
from .noise import salted_noise


def worn_way(salt, middle, edge, repair=None, half=4.0, slab=4):
    """The paving of a way as a function (t, u) -> block, `t` along it and `u` across from its middle line. The stones
    lie along the way, `slab` cells long, each row starting apart from its neighbour, so the grain leads down it; the
    row picks `middle` where feet have worn it and `edge` toward `half`, the border between them wandering. `repair`
    [(block, weight)] fills a patch here and there, always off the middle line. Options are [(block, weight)]."""
    smooth, rough = pick(middle, salt + "/middle"), pick(edge, salt + "/edge")
    mend = pick(repair, salt + "/mend") if repair else None

    def at(t, u):
        row = int(math.floor(u))
        start = int(salted_noise(row * 7, 3, 1, salt + "/row") * slab * 4)
        stone = (t + start) // slab
        if mend and abs(u) > 1 and salted_noise(t, u * 1.5, 5, salt + "/patch") > 0.87:
            return mend(t // 6, 0, int(u > 0))
        worn = half - 1.6 + (salted_noise(t, 0 if u < 0 else 40, 7, salt + "/worn") - 0.5) * 2.2
        return smooth(stone, 0, row) if abs(u) <= worn else rough(stone, 0, row)
    return at


def crown(cv, middle, reach, leaves, salt, within=None, ragged=0.35):
    """A tree's crown round the cell `middle` (x, y, z), `reach` (rx, ry, rz) cells out each way: a lump, not a ball,
    its edge broken in and out by `ragged`, hollow inside where nobody sees, and only in cells still empty. `leaves` is
    a block or a function (x, y, z) -> block; `within(x, y, z)` False leaves a cell out, so a crown over a street keeps
    off the house behind it. Returns the cells it drew."""
    cx, cy, cz = middle
    rx, ry, rz = reach
    held = set()
    for y in range(int(-ry) - 1, int(ry) + 2):
        for z in range(int(-rz) - 1, int(rz) + 2):
            for x in range(int(-rx) - 1, int(rx) + 2):
                d = math.sqrt((x / (rx + 0.4)) ** 2 + (y / (ry + 0.4)) ** 2 + (z / (rz + 0.4)) ** 2)
                lump = salted_noise(cx + x + 5 * y, cz + z - 3 * y, 2, salt)
                if d + (lump - 0.5) * 2 * ragged * min(1.0, d) <= 1 and (within is None or within(cx + x, cy + y, cz + z)):
                    held.add((cx + x, cy + y, cz + z))
    held = _whole(held)
    drawn = []
    near = [(a, b, c) for a in (-1, 0, 1) for b in (-1, 0, 1) for c in (-1, 0, 1)]
    for x, y, z in sorted(held):
        if cv.get(x, y, z) is None and any((x + a, y + b, z + c) not in held for a, b, c in near):
            cv.put(x, y, z, leaves(x, y, z) if callable(leaves) else leaves)
            drawn.append((x, y, z))
    return drawn


def _whole(cells):
    """The largest part of `cells` joined face to face, so no leaf floats beside its crown."""
    best, left = set(), set(cells)
    while left:
        part = {min(left)}
        todo = list(part)
        while todo:
            x, y, z = todo.pop()
            for c in ((x + 1, y, z), (x - 1, y, z), (x, y + 1, z), (x, y - 1, z), (x, y, z + 1), (x, y, z - 1)):
                if c in left and c not in part:
                    part.add(c)
                    todo.append(c)
        left -= part
        best = max(best, part, key=len)
    return best


def hung_line(a, b, y, sag):
    """[(k, x, y, z)] of the cells of a line hung between the columns `a` and `b` (x, z), which share a row or a column,
    from the row `y` at both ends down by `sag` at its middle, the ends' own cells left out. Where it steps down, both
    rows are in the list, so nothing on it hangs from the air."""
    n = max(abs(b[0] - a[0]), abs(b[1] - a[1]))
    if min(abs(b[0] - a[0]), abs(b[1] - a[1])) != 0:
        raise ValueError("a line hangs along one row or column, not from %s to %s" % (a, b))
    dx, dz = (b[0] - a[0]) // n, (b[1] - a[1]) // n
    rows = [y - int(round(sag * (1 - (2.0 * k / n - 1) ** 2))) for k in range(n + 1)]
    out = []
    for k in range(1, n):
        top = max(rows[k], min(y, rows[k - 1]) if k <= n / 2.0 else rows[k], rows[k + 1] if k >= n / 2.0 else rows[k])
        out += [(k, a[0] + dx * k, row, a[1] + dz * k) for row in range(rows[k], top + 1)]
    return out
