"""How bright a drawn place is: the game server's own light flood, run over blocks before any server paints them.

    python -I -B tools/buildkit/light.py --prefab <file> [--below 6] [--from=x,y,z] [--box=x0,z0,x1,z1] [--no-sky]
                                         [--origin=x,y,z [--turns=n]] [--server <a pack's Server folder>]

prints how many cells a player can stand in there are at each level, and those under `--below`. With `--from`, only what he
walks to from that footing counts, so roofs and closed rooms are left out; with `--box`, only what lies in it. `--no-sky`
shows a place by its own lamps. `--origin` says where in the world the prefab is painted (the cell its own (0, 0, 0) lands
on) and `--turns` its quarter turns there, for the light the game itself gives it. Write all three with `=`: a first number
below zero is otherwise read as an option.

From a script: `flood(info, cells, origin=..., turns=...)` over {cell: (block, rotation)} as canvas.Canvas.expanded gives
them, then `dark(levels, footings, below)`.

The rules are FloodLightCalculation.java's (the shared source, core/universe/world/lighting):

- Four channels, red, green, blue and sky, 0 to 15 each, spread by themselves across the six faces of a cell; a cell keeps
  the strongest value of each that reaches it (propagate, spread, maxLanes: lines 659-701, 776). Two equal lamps never add up.
- A block's `Light.Color` is its level per channel, one hex digit each, two digits divided by 17 (seedEmitter 519-526;
  ColorParseUtil.hexStringToColorLightDirect). Every cell a big block fills carries its block's id, so each one glows and
  each one stops light (seedBlockEmitters 491-505, classify 446).
- Light leaving a cell loses one level, two out of a Semitransparent or a Cutout block (666), and one more on its way into
  a Cutout (689). It enters a Solid block and never leaves it (663), so a lamp whose own block is Solid, which is the
  default `Opacity`, lights only itself. No block and an unknown one are Transparent (741-752).
- Daylight is 15 in every cell at or above the highest block of its column that is not Transparent (449-472, 485;
  LegacyHeightmap.walkDown), that block's own cell included, and spreads from there by the same rules. So it falls through any
  number of Transparent blocks at full strength, and one Semitransparent pane makes it an ordinary light of 15 that loses
  two levels below the pane and one a block from there on.
- A fluid glows and never stops light (507-517): `glow` takes such lights, and any other a caller knows of, wherever they
  lie.

The server works in cubes of 32 cells. It lights each by itself first, its own lamps and daylight, nothing crossing its
faces (floodLocalLight 443-479). Then each cube takes one hop out of its 26 neighbours' first light, never their finished
one, and spreads that inside itself (floodGlobalLight 533-558, spreadFromNeighbour 583-643). The hop costs one level for
each axis it crosses, one more out of a Semitransparent or a Cutout block and one more into a Cutout; past an edge or a
corner it skips the cells between. So light that must cross two borders is lost, and how bright a place is depends on where
it stands: a flood that knows the `origin` works by those cubes. Without one the place is flooded whole and errs within a
few cells of wherever a border will fall: bright, since it keeps the light a second border would stop, and dark only in
the rare cell a hop past an edge reaches between two walls.

Against the game's baked light in four Deepworks rooms the flood by cubes agrees on every cell of three (3605, 6834 and
5097) and on all but 29 of the fourth's 22322; the whole flood misses 53, 3, 0 and 120.
"""
import argparse
import collections
import math
import os
import sys

if __package__ in (None, ""):
    sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from buildkit import blockinfo as bi  # noqa: E402
from buildkit import canvas, iso, prefabio  # noqa: E402
from buildkit.probe import Probe  # noqa: E402

FULL = 15
SOLID, CLEAR, SEMI, CUTOUT = "Solid", "Transparent", "Semitransparent", "Cutout"
LEAVING = {CLEAR: 1, SEMI: 2, CUTOUT: 2}    # levels lost by light leaving such a block
CUBE = 32                                   # the server lights a world in cubes this wide


def look(info, name):
    """(its `Opacity`, its (red, green, blue) levels or None) of the block `name`, a block in a state by the state's own."""
    doc = info._doc(bi.base_id(name)).get("BlockType")
    if doc is None:
        return CLEAR, None
    if bi.STATE_MARK in name:
        state = ((doc.get("State") or {}).get("Definitions") or {}).get(name.split(bi.STATE_MARK, 1)[1])
        doc = bi.merge(doc, state or {})
    colour = (doc.get("Light") or {}).get("Color")
    return doc.get("Opacity") or SOLID, tuple(c // 17 for c in bi.hex_rgb(colour)) if colour else None


def flood(info, cells, sky=True, glow=None, fillers=True, origin=None, turns=0):
    """{cell: (red, green, blue, sky)} for every cell light can pass, in the box of `cells` and `glow` and one block round
    it, which is as far as light can take a detour that matters. `cells` {cell: (block, rotation)}; `sky` False for a place
    deep underground; `glow` {cell: (red, green, blue)} more lights, a fluid's; `fillers` False when `cells` already lists
    every cell a big block fills.

    `origin` is the world cell the place's own (0, 0, 0) is painted on and `turns` its quarter turns about it
    (iso.turn_point): with them the light is the game's, cube by cube. With no `origin` the place is flooded whole, which
    errs near a cube's border, almost always bright."""
    if not cells and not glow:
        return {}
    if turns % 4 and origin is None:
        raise ValueError("turns say nothing about light without the origin the place is turned about")
    kinds, held = {}, {}
    for cell, (name, rotation) in cells.items():
        if name not in kinds:
            kinds[name] = look(info, name)
        held[cell] = kinds[name]
    if fillers:
        for (x, y, z), (name, rotation) in cells.items():
            for dx, dy, dz in info.get(name).fillers(rotation):
                held.setdefault((x + dx, y + dy, z + dz), kinds[name])

    ox, oy, oz = origin or (0, 0, 0)

    def world(cell):
        x, z = iso.turn_point(cell[0], cell[2], turns)
        return x + ox, cell[1] + oy, z + oz

    held = {world(c): kind for c, kind in held.items()}
    glow = {world(c): colour for c, colour in (glow or {}).items()}
    lo = [min(c[i] for lit in (held, glow) for c in lit) - 1 for i in range(3)]
    hi = [max(c[i] for lit in (held, glow) for c in lit) + 1 for i in range(3)]
    nx, ny, nz = (b - a + 1 for a, b in zip(lo, hi))
    layer = nx * nz
    size = layer * ny

    def index(cell):
        return (cell[1] - lo[1]) * layer + (cell[2] - lo[2]) * nx + cell[0] - lo[0]

    leaving, entering = bytearray([1]) * size, bytearray(size)
    seeds = [[], [], [], []]
    tops = {}
    for cell, (opacity, colour) in held.items():
        i = index(cell)
        leaving[i] = LEAVING.get(opacity, 0)    # 0: nothing leaves
        entering[i] = opacity == CUTOUT
        if opacity != CLEAR:
            column = i % layer
            tops[column] = max(tops.get(column, 0), i)
        for channel, level in enumerate(colour or ()):
            seeds[channel].append((i, level))
    for cell, colour in glow.items():
        for channel, level in enumerate(colour):
            seeds[channel].append((index(cell), level))
    if sky:
        seeds[3] = [(i, FULL) for column in range(layer) for i in range(tops.get(column, column), size, layer)]

    # The rows on each axis light may not step down or up from: the box's own ends, where a step would land on the far
    # side of the row, and the borders of the server's cubes.
    ends = []
    for low, high in zip(lo, hi):
        rows = range(low, high + 1)
        ends.append((bytes(v == low or origin is not None and v % CUBE == 0 for v in rows),
                     bytes(v == high or origin is not None and v % CUBE == CUBE - 1 for v in rows)))
    steps = []
    for (down, up), step, spread_out in zip(ends, (1, layer, nx), (
            lambda row: row * (ny * nz),
            lambda row: b"".join(bytes([v]) * layer for v in row),
            lambda row: b"".join(bytes([v]) * nx for v in row) * ny)):
        steps += [(-step, spread_out(down)), (step, spread_out(up))]
    hops = list(border_hops(ends, (nx, ny, nz), (1, layer, nx))) if origin is not None else []

    def spread(level, lights):
        """Raise `level` by the `lights` [(cell, value)] and by all that comes of them."""
        waiting = [[] for _ in range(FULL + 1)]     # the cells to spread from, by their level, brightest first
        for i, value in lights:
            if value > level[i]:
                level[i] = value
                waiting[value].append(i)
        for value in range(FULL, 1, -1):
            for i in waiting[value]:
                if level[i] != value or not leaving[i]:
                    continue
                on = value - leaving[i]
                for step, stop in steps:
                    if stop[i]:
                        continue
                    j = i + step
                    reached = on - entering[j]
                    if reached > level[j]:
                        level[j] = reached
                        waiting[reached].append(j)

    found = []
    for lights in seeds:
        level = bytearray(size)
        spread(level, lights)
        if hops:    # all of them out of the first light, before any of it lands
            spread(level, [(j, level[i] - cost - leaving[i] - entering[j]) for i, j, cost in hops
                           if level[i] > cost + 1 and leaving[i]])
        found.append(level)
    red, green, blue, day = found
    out = {}
    for i in range(size):
        if leaving[i]:
            x, z = iso.turn_point(i % nx + lo[0] - ox, i // nx % nz + lo[2] - oz, -turns)
            out[x, i // layer + lo[1] - oy, z] = (red[i], green[i], blue[i], day[i])
    return out


def border_hops(ends, sizes, strides):
    """(from, to, cost) of every hop over a border of the server's cubes, `cost` the levels it takes beyond what leaving the
    first cell does: by x, y and z, `ends` marks the rows light may not step down or up from, `sizes` counts the rows and
    `strides` is how far apart two of them lie. A row on the box's own end is no border: nothing is known past it."""
    ways = []       # by axis: {-1, 0 or 1: the rows a hop from that side lands on}
    for (down, up), size in zip(ends, sizes):
        ways.append({0: range(size), -1: [v for v in range(1, size) if down[v]], 1: [v for v in range(size - 1) if up[v]]})
    for dx, dy, dz in ((x, y, z) for x in ways[0] for y in ways[1] for z in ways[2] if x or y or z):
        back = dx * strides[0] + dy * strides[1] + dz * strides[2]
        cost = abs(dx) + abs(dy) + abs(dz) - 1
        for y in ways[1][dy]:
            for z in ways[2][dz]:
                row = y * strides[1] + z * strides[2]
                for x in ways[0][dx]:
                    yield row + x + back, row + x, cost


def at_feet(levels, footing):
    """The levels where a player on the footing (x, y, z) stands, y the height of his feet: in the cell they are in, or the
    one over it when that one holds a Solid block (a slab under his feet)."""
    x, y, z = footing
    row = math.floor(y + 1e-6)
    return levels.get((x, row, z)) or levels.get((x, row + 1, z)) or (0, 0, 0, 0)


def dark(levels, footings, below):
    """[(footing, its brightest value)] of the `footings` whose brightest value is under `below`, darkest first."""
    found = [(f, max(at_feet(levels, f))) for f in footings]
    return sorted((row for row in found if row[1] < below), key=lambda row: (row[1], row[0]))


def lamps(info, cells):
    """Counter of the blocks among `cells` that light more than themselves, each big block once."""
    count = collections.Counter(name for name, _ in cells.values())
    return collections.Counter({name: n for name, n in count.items()
                                if any(look(info, name)[1] or ()) and look(info, name)[0] != SOLID})


# ----------------------------------------------------------------------------------------------------------------
# The command


def rows(found):
    """The lines that list `dark`'s footings: one for each level and row along X, its runs of cells written a..b."""
    lines = collections.defaultdict(list)
    for (x, y, z), level in found:
        lines[level, y, z].append(x)
    out = []
    for (level, y, z), xs in sorted(lines.items()):
        runs = []
        for x in sorted(xs):
            if runs and x == runs[-1][1] + 1:
                runs[-1][1] = x
            else:
                runs.append([x, x])
        out.append("  %d at y %g, z %d: x %s" % (level, y, z, ", ".join(
            "%d" % a if a == b else "%d..%d" % (a, b) for a, b in runs)))
    return out


def server_of(path):
    """The `Server` folder the file `path` lies in, or None."""
    d = os.path.dirname(os.path.abspath(path))
    while os.path.dirname(d) != d:
        if os.path.basename(d) == "Server":
            return d
        d = os.path.dirname(d)
    return None


def fluid_lights(servers, fluids):
    """{cell: (red, green, blue)} of the fluids that glow among `fluids` {cell: its prefab entry}: the last of `servers`
    that ships a fluid's file is read."""
    found = {}
    for name in {f.get("name") for f in fluids.values()}:
        for server in servers:
            path = os.path.join(server, "Item", "Block", "Fluids", "%s.json" % name)
            if os.path.isfile(path):
                colour = (prefabio.load_json(path).get("Light") or {}).get("Color")
                found[name] = tuple(c // 17 for c in bi.hex_rgb(colour)) if colour else None
    return {cell: found[f["name"]] for cell, f in fluids.items() if found.get(f.get("name"))}


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--prefab", required=True, help="the prefab file to light")
    ap.add_argument("--below", type=int, default=6, help="list the footings darker than this (6)")
    ap.add_argument("--from", dest="start", help="x,y,z of a footing, written --from=x,y,z: count only what a player walks to from it")
    ap.add_argument("--box", help="x0,z0,x1,z1, written --box=x0,z0,x1,z1: count only the footings in it")
    ap.add_argument("--server", action="append", default=[], help="one more pack's Server folder its blocks come from")
    ap.add_argument("--no-sky", action="store_true", help="leave daylight out")
    ap.add_argument("--origin", help="x,y,z, written --origin=x,y,z: the world cell the prefab's own (0, 0, 0) is painted on; "
                                     "light it as the game does there")
    ap.add_argument("--turns", type=int, default=0, help="the prefab's quarter turns about --origin")
    args = ap.parse_args(argv)
    if args.turns and not args.origin:
        ap.error("--turns needs --origin")
    kit = os.path.dirname(os.path.abspath(__file__))
    own = os.path.join(kit, "..", "..", "zc-instance", "src", "main", "resources", "Server")
    servers = [s for s in [bi.vanilla_server(kit), own] + args.server + [server_of(args.prefab)] if s]
    info = bi.BlockInfo(servers)
    folder, name = os.path.split(os.path.abspath(args.prefab))
    roots = [folder] + [os.path.join(s, "Prefabs") for s in servers]
    drawn = canvas.child_cells(roots, name[:-len(prefabio.PREFAB_SUFFIX)], (0, 0, 0), 0)
    cells = {c: b for c, b in drawn.items() if b is not None}
    fluids = prefabio.load_prefab(args.prefab).fluids
    levels = flood(info, cells, sky=not args.no_sky, glow=fluid_lights(servers, fluids),
                   origin=tuple(int(v) for v in args.origin.split(",")) if args.origin else None, turns=args.turns)
    feet = Probe(info, cells).footings()
    if args.start:
        start = tuple(float(v) for v in args.start.split(","))
        start = (int(start[0]), start[1], int(start[2]))
        if start[1] not in feet.get((start[0], start[2]), ()):
            ap.error("nobody can stand at %s" % args.start)
        footings = Probe.walk(feet, start, 0.5)
    else:
        footings = {(x, y, z) for (x, z), heights in feet.items() for y in heights}
    if args.box:
        x0, z0, x1, z1 = (int(v) for v in args.box.split(","))
        footings = {f for f in footings if x0 <= f[0] <= x1 and z0 <= f[2] <= z1}
    count = collections.Counter(max(at_feet(levels, f)) for f in footings)
    print("%d footings" % len(footings))
    for level in range(FULL + 1):
        if count[level]:
            print("  level %2d: %d" % (level, count[level]))
    found = dark(levels, footings, args.below)
    print("%d under %d" % (len(found), args.below))
    for line in rows(found):
        print(line)
    return 0


if __name__ == "__main__":
    sys.exit(main())
