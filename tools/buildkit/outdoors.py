"""What stands outdoors in any place: a way worn down its middle, a leafy crown cut to the room it has, a branch under it,
a line hung between two posts. Each brings no look of its own: the place names its blocks.
"""
import math

from .canvas import LYING, pick
from .noise import salted_noise
from .shapes import one_of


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


def crown(cv, middle, reach, leaves, salt, within=None, ragged=0.35, broken=0.0, tuft=None):
    """A tree's crown round the cell `middle` (x, y, z), `reach` (rx, ry, rz) cells out each way: a lump, not a ball,
    its edge broken in and out by `ragged`, hollow inside where nobody sees, and only in cells still empty. `leaves` is
    a block or a function (x, y, z) -> block; `within(x, y, z)` False leaves a cell out, so a crown over a street keeps
    off the house behind it. `broken` (0 to 1) is how much of its underside is bitten out or hangs a leaf lower, so it is
    no flat ceiling to whoever stands under it, and `tuft` a block of loose leaves hung under it here and there. Returns
    the cells it drew."""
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
    if broken:
        held = _whole(_bitten(held, broken, salt + "/under", within))
    drawn = []
    near = [(a, b, c) for a in (-1, 0, 1) for b in (-1, 0, 1) for c in (-1, 0, 1)]
    for x, y, z in sorted(held):
        if cv.get(x, y, z) is None and any((x + a, y + b, z + c) not in held for a, b, c in near):
            cv.put(x, y, z, leaves(x, y, z) if callable(leaves) else leaves)
            drawn.append((x, y, z))
    if tuft:
        lows = _lows(drawn)
        for x, z in sorted(lows):
            c = (x, lows[x, z] - 1, z)
            if one_of(range(4), salt + "/tuft", x, 0, z) == 0 and cv.get(*c) is None and (within is None or within(*c)):
                cv.put(c[0], c[1], c[2], tuft)
                drawn.append(c)
    return drawn


def _lows(cells):
    """{(x, z): the lowest row} of the columns of `cells`."""
    lows = {}
    for x, y, z in cells:
        lows[x, z] = min(y, lows.get((x, z), y))
    return lows


def _bitten(held, broken, salt, within):
    """`held` with its lowest leaves changed column by column: up to two gone where others hang over them, or one more
    under them where `within` has room."""
    out = set(held)
    tops = {(x, z): y for x, y, z in sorted(held, key=lambda c: c[1])}
    for (x, z), low in sorted(_lows(held).items()):
        luck = one_of(range(100), salt, x, low, z) / 100.0
        for k, share in ((0, 0.75), (1, 0.4)):
            if luck < broken * share and low + k < tops[x, z]:
                out.discard((x, low + k, z))
        if luck > 1 - broken * 0.15 and (within is None or within(x, low - 1, z)):
            out.add((x, low - 1, z))
    return out


def bough(cv, x, y, z, step, long, branch):
    """A branch grown out from the trunk at (x, y, z), `long` cells the way `step` (dx, dz), through empty cells alone and
    as far as the first that is not. `branch` stands upright unturned. Draw it before the crown that hides its end."""
    for k in range(1, long + 1):
        c = (x + step[0] * k, y, z + step[1] * k)
        if cv.get(*c) is not None:
            return
        cv.put(c[0], c[1], c[2], branch, LYING + (1 if step[0] else 0))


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
