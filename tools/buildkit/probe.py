"""Reads a finished place through the blocks' own boxes: where feet can stand, what a walker and a wide creature reach, what
a jumper could, what a leaper who sprints, grabs ledges and climbs vines gets to, where one steps off into nothing, how
much air stands over a spot, whether the place is sealed, and which blocks touch nothing that holds them (`loose`).

A place is any {cell: (block, rotation)}, its spawned prefabs drawn in (canvas.expanded, or a prefab read back). Cells are
(x, y, z), x east, y up, z south.
"""
import math

from .canvas import NORMAL

SIDES = tuple(NORMAL.values())
AROUND = [(dx, dy, dz) for dx in (-1, 0, 1) for dy in (-1, 0, 1) for dz in (-1, 0, 1) if dx or dy or dz]
BODY = 0.6      # how wide a player stands
SLIP = 1.0      # the lowest gap he could slip through
NEAR = 0.07     # two shapes this close touch: a wall vine or a lantern's ring stands that far off its block
# What `loose` never names: a crown grows corner on corner, a fruit hangs by its stalk, the rest is not seen at all.
UNHELD = ("Plant_Leaves_", "Plant_Fruit_", "VFX_", "Barrier")


class Leaper:
    """A player going as far as the game lets him: he sprints at `run`, a jump lifts him `jump`, he pulls himself onto a
    ledge up to `up` over his feet, and he falls faster by `fall` each second, in blocks and seconds."""

    def __init__(self, run=5.5 * 1.273, jump=11.8 ** 2 / (2 * 32.0), up=3.5, fall=32.0):
        # Server/Entity/MovementConfig/Default.json: BaseSpeed x ForwardSprintSpeedMultiplier, JumpForce.
        self.run, self.jump, self.up, self.fall = run, jump, up, fall

    def reach(self, rise):
        """How far he flies before his feet are `rise` over where he left (below 0: under it). A ledge higher than his
        jump he has to reach by the top of it."""
        return self.run * (math.sqrt(2 * self.jump / self.fall) + math.sqrt(2 * max(0.0, self.jump - rise) / self.fall))


class Probe:
    """A finished place as the blocks' own boxes fill it, by cell: `cells` {cell: (block, rotation)}, `info` a
    blockinfo.BlockInfo. A footing is (x, y, z), y the height the feet are at, the top of whatever stands there."""

    def __init__(self, info, cells):
        self.boxes, self.shut, self.names, self.holds = {}, set(), {}, {}
        self.passed = set()         # the cells of `boxes` whose block leaves a body room to stand beside it
        climbed = {}
        for cell, (name, rotation) in cells.items():
            block = info.get(name)
            x, y, z = cell
            if name not in climbed:
                moves = (info._doc(block.id).get("BlockType") or {}).get("MovementSettings") or {}
                climbed[name] = bool(moves.get("IsClimbable"))
            if climbed[name]:
                self.holds.setdefault((x, z), []).append(float(y))
            if not block.solid:
                continue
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
                    if room_beside(own, part) >= BODY - 1e-6:
                        self.passed.add(at)
                    else:
                        self.passed.discard(at)
        self.lowest = {}
        for (x, _, z), parts in self.boxes.items():
            low = min(lo for lo, _ in parts)
            if low < self.lowest.get((x, z), math.inf):
                self.lowest[(x, z)] = low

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
    def walk(feet, start, up, down=math.inf):
        """The footings reached from `start` by steps to a neighbour no more than `up` higher or `down` lower."""
        came, todo = {start}, [start]
        while todo:
            x, y, z = todo.pop()
            for dx, dz in SIDES:
                for ny in feet.get((x + dx, z + dz), ()):
                    there = (x + dx, ny, z + dz)
                    if -down <= ny - y <= up and there not in came:
                        came.add(there)
                        todo.append(there)
        return came

    @staticmethod
    def climb(feet, start, up, across, slope):
        """The footings a jumper reaches: `up` blocks higher at most, over a gap of `across` blocks to one level with him
        and `slope` less for each block up. What stands between never stops a jump, so this finds more than he has."""
        near = sorted((math.hypot(dx, dz), dx, dz) for dx in range(-9, 10) for dz in range(-9, 10) if dx or dz)
        return bounds_from(feet, start, up, lambda rise: across + 1 - slope * max(0, rise), near)

    def leap(self, feet, start, who):
        """What the Leaper `who` gets to from `start`: every footing and every vine or ladder he can cling to, as
        (x, height, z), leaping as far as each fall allows. Only what closes the air off whole stops him (`Air`): a wall
        he can get neither over, under nor round. A pillar or a tree in his way never does, so this finds more than he
        has."""
        air = Air(self)
        spots = {c: list(heights) for c, heights in feet.items()}
        for c, heights in self.holds.items():
            spots.setdefault(c, []).extend(h for h in heights if h not in spots[c])
        drop = max(max(heights) for heights in spots.values()) - min(min(heights) for heights in spots.values())
        far = math.ceil(who.reach(-drop) + 1 + BODY)
        # From cell to cell, less the half cell he stands past his own middle at either end and the half of his body
        # that still rests on the edge there.
        near = sorted((math.hypot(max(0.0, abs(dx) - 1 - BODY), max(0.0, abs(dz) - 1 - BODY)), dx, dz)
                      for dx in range(-far, far + 1) for dz in range(-far, far + 1))
        return bounds_from(spots, start, who.up, who.reach, near, air.joined)

    def drops(self, footing, tall=1.8):
        """The sides (dx, dz) on which a body `tall` high steps off `footing` into nothing: the column beside it is open
        at his height and nothing solid lies under it, however far down."""
        x, y, z = footing
        return [(dx, dz) for dx, dz in SIDES if self.lowest.get((x + dx, z + dz), math.inf) >= y
                and self.clear_over(x + dx, y, z + dz, tall)]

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


def loose(info, cells, drawn=None):
    """The cells of `cells` whose own shapes touch nothing that reaches the ground, row 0 and under: shapes that share a
    side, not a corner or an edge alone. With `drawn`, a canvas's own `cells`, those alone: what
    hangs inside one of the game's prefabs it spawns is the game's."""
    boxes, at = {}, {}
    for c, block in cells.items():
        if block and block[0] != "Empty":
            shape = info.get(block[0])
            boxes[c] = [[tuple(v + o for v, o in zip(p, c)) for p in box] for box in shape.turned(block[1])]
            for step in shape.reach(block[1]):
                at.setdefault(tuple(a + b for a, b in zip(c, step)), []).append(c)

    def touch(a, b):
        for lo, hi in boxes[a]:
            for low, high in boxes[b]:
                share = sorted(min(hi[i], high[i]) - max(lo[i], low[i]) for i in range(3))
                if share[0] >= -NEAR and share[1] > 0.04:       # a sheet of cloth is 0.05 thick
                    return True
        return False
    todo = [c for c in boxes if c[1] <= 0]
    held = set(todo)
    while todo:
        c = todo.pop()
        for step in info.get(cells[c][0]).reach(cells[c][1], 1):
            for n in at.get(tuple(a + b for a, b in zip(c, step)), ()):
                if n not in held and touch(c, n):
                    held.add(n)
                    todo.append(n)
    return sorted(c for c in set(boxes) - held if not cells[c][0].startswith(UNHELD)
                  and (drawn is None or tuple(drawn.get(c, ())[:2]) == tuple(cells[c][:2])))


def room_beside(boxes, part):
    """The widest strip of the cell `part` that `boxes` leave free along one of its four sides, from 0 to 1: a cloth or a
    painting on a wall leaves nearly all of it, a fence post under half, a slab none."""
    inside = [(lo, hi) for lo, hi in boxes if all(lo[i] < part[i] + 1 and hi[i] > part[i] for i in range(3))]
    return max(max(min(lo[i] for lo, _ in inside) - part[i], part[i] + 1 - max(hi[i] for _, hi in inside))
               for i in (0, 2))


class Air:
    """The open air over, round and under a Probe's place, by column: which gaps between its blocks feet can pass from one
    to the next, and how high they must rise to do it. A ladder or a vine fills none of it: a climber hangs there. Nor
    does a block a body fits beside in its own cell, though it may shut one side of that cell: this finds too much, never
    too little."""

    def __init__(self, probe):
        solid = {}
        for (x, y, z), parts in probe.boxes.items():
            if y not in probe.holds.get((x, z), ()) and (x, y, z) not in probe.passed:
                solid.setdefault((x, z), []).extend(parts)
        xs, zs = [c[0] for c in solid], [c[1] for c in solid]
        self.gaps, self.count = {}, 0       # {(x, z): [(the lowest and the highest feet in it, its number)]}
        for x in range(min(xs) - 1, max(xs) + 2):
            for z in range(min(zs) - 1, max(zs) + 2):
                rows, low = [], -math.inf
                for lo, hi in sorted(solid.get((x, z), ())) + [(math.inf, math.inf)]:
                    if lo - SLIP >= low:
                        rows.append((low, lo - SLIP, self.count))
                        self.count += 1
                    low = max(low, hi)
                self.gaps[(x, z)] = rows
        # Gaps joined in the order of the height it takes, each root keeping the height it was joined at, so one walk up
        # answers for any height.
        doors = sorted((max(a, c), i, j) for (x, z), rows in self.gaps.items() for side in ((x + 1, z), (x, z + 1))
                       for a, b, i in rows for c, d, j in self.gaps.get(side, ()) if max(a, c) <= min(b, d))
        self.over, self.at, size = list(range(self.count)), [math.inf] * self.count, [1] * self.count
        for height, i, j in doors:
            i, j = self.root(i, math.inf), self.root(j, math.inf)
            if i != j:
                if size[i] > size[j]:
                    i, j = j, i
                self.over[i], self.at[i] = j, height
                size[j] += size[i]

    def root(self, i, height):
        while self.over[i] != i and self.at[i] <= height:
            i = self.over[i]
        return i

    def gap(self, spot):
        """The number of the gap the feet at `spot` are in, or None inside a block."""
        x, y, z = spot
        return next((i for lo, hi, i in self.gaps[(x, z)] if lo <= y <= hi), None)

    def joined(self, a, b, height):
        """Can feet pass from the spot `a` to the spot `b` through open air without rising over `height`?"""
        i, j = self.gap(a), self.gap(b)
        return i is not None and j is not None and self.root(i, height) == self.root(j, height)


def bounds_from(feet, start, up, reach, near, joined=None):
    """The spots of `feet` {(x, z): [heights]} got to from `start` by bounds no more than `up` higher, each as far as
    `reach(rise)` carries: `near` [(how far, dx, dz)], nearest first, the columns a bound may end in, and
    `joined(a, b, height)` (Air.joined) whether the air is open between two spots up to a height, when anything stops one.

    Where the next column toward a goal holds a spot already reached that is no lower, in the same air, the bound from
    there is shorter and rises less, so it is left to that spot: on open ground a spot looks at its neighbours alone."""
    came, todo = {start}, [start]
    first = [row for row in near if max(abs(row[1]), abs(row[2])) <= 1]
    toward = {}
    for row in near:
        if max(abs(row[1]), abs(row[2])) > 1:
            toward.setdefault(((row[1] > 0) - (row[1] < 0), (row[2] > 0) - (row[2] < 0)), []).append(row)
    lowest = min(min(heights) for heights in feet.values() if heights)

    def bound(x, y, z, rows, farthest):
        for far, dx, dz in rows:
            if far > farthest:
                break
            for ny in feet.get((x + dx, z + dz), ()):
                there = (x + dx, ny, z + dz)
                if there not in came and ny - y <= up and far <= reach(ny - y) \
                        and (joined is None or joined((x, y, z), there, y + up)):
                    came.add(there)
                    todo.append(there)

    while todo:
        x, y, z = todo.pop()
        farthest = reach(lowest - y)
        bound(x, y, z, first, farthest)
        for (sx, sz), rows in toward.items():
            if not any(h >= y and (x + sx, h, z + sz) in came and (joined is None or joined(
                    (x, y, z), (x + sx, h, z + sz), y + up)) for h in feet.get((x + sx, z + sz), ())):
                bound(x, y, z, rows, farthest)
    return came
