"""Draw a season's dressing of the temple hub from a spec, as prefabs the hub paints over what it dresses, and refuse one
that gets in a player's way. It knows no season: a season is a spec, and what it names must exist.

    python -I tools/rooms/dress_hub.py --spec <file> --out <Server/Prefabs> [--check] [--previews <folder> [--png]]

A dressing goes on names, never on coordinates: the hub's builders mark what they draw (canvas.Canvas.mark, written to
`tools/*/spots/<prefab>.json` beside each), and a spec says what to put on which mark. The builders' prefabs and marks
are read from disk, from every repository family.properties names, so a pack's own district is dressed the same way as
CommonLib's with no edit here. After a builder moves something, run this again and the dressing moves with it.

The spec: `Season`, `Pieces`, and optionally `SwitchesFrom` (the lowest row a block a player can switch off may hang
in; none when left out) and `Views` (more cameras for the pictures: `Name`, `Title`, `Eye` {X, Y, Z}, `Yaw`, `Pitch`,
`Fov`, and `On` when the eye stands in a district's own cells). A piece names its target, `On` (a district id, or
`Streets`), its marks, `At` (a name, `*` for any text), `Clear` (true takes the leaves, trunk and branches in the mark's
box away first), and one of:

- `Tree`: a full fir drawn there. `Height`, `Radius`, `Trunk`, `Leaves` (a block, or two: the leaves open to the sky,
  then the rest), optional `Skirt` (the first row with leaves), `Foot` (a block laid round it on bare ground that need
  not stay open, or {`Block`, `Reach` (how far out, half the radius when left out), `Paved` (true lays it on paving
  too)}), `Stud` ({`Block`, `Every`}: a leaf in so many of the outer ones is this block instead) and `Lamps` ({`Block`,
  `On`, `Every`}: a lamp that hangs from above, under the crown's overhangs, the leaf over each made the full block `On`,
  which holds it when it is switched).
- `Prefab`: a prefab, the game's or a pack's, standing on the ground (shapes.stand); a list picks one a mark.
- `Block`: one block, on the nearest free ground before, beside or behind the mark that need not stay open, or with `Up`
  hung on the marked thing that many rows over its foot, or the first row above that it can hang in, over no way and,
  in a rider's five rows, over no bare floor: on its front, else on the sides beside it; with a
  `Shift`, exactly there. A list picks one a mark. Of the things an `At` with a `*` names, one with nowhere to hang it
  (a lamp that is all light up there) goes without, and the run says so. With `Every` beside `Up`, of the ones in a row
  that face the same way only one in so many of those with room carries it.
- `Run`: a block, or a list taking turns, repeated along the top row of the mark's box, one in every `Every` cells, taken
  ones skipped, and ones where a block that hangs has nothing behind it.
- `Line`: a line hung across the mark's box, the longer way over it, between the two things that stand at its ends (posts,
  walls) in the row `Up` over the mark's foot, the box's top row when left out: {`Blocks` (taking turns along it), `Sag`
  (how many rows its middle hangs lower)}. With a list of lines, marks take turns by the number their names end in, so
  no two next to each other match, and each row of marks (the names that differ in that number alone) starts at another
  line, then runs the list backwards, before two rows match.
- `Edge`: a block, or a list taking turns, under the lower edge of whatever spans the mark's box, as a garland follows an
  arch; a vine hanging there gives way. With `Up`, only from that many rows over the mark's foot.
- `Wreath`: a ring drawn flat in blocks, seen from the mark's front, over the middle of its box: {`Width`, `Blocks`
  (taking turns round it from the bottom)}, its lowest row `Up` over the mark's foot.
- `Drape`: a cloth over the mark's box, in the rows `Rows` [first, last] counted from its foot: it replaces cloth and
  fills open cells.

`Tree` and `Prefab` take `Top` (a block on the tip) and `Hang` (blocks hung on the outer leaves, one place in `Every`, none
in a rider's five rows but over the tree's own boughs or another thing on the ground),
and `Wreath` takes `Hang` and `Every` for the front of its ring. `Block`, `Run`, `Drape`, `Line` and `Wreath` take `Shift` {Right, Up, Out}, in cells, as someone facing the mark's front sees it.

The prefab's name is the one the pack's own dressing file gives (HubDistricts, `Dresses` with the same target and
Season); a spec with no such folder beside it writes `<Season>.Hub.<the dressed prefab's name>`.

A dressing is refused, with every fault named, when a block of it stands on, over or beside a named spot of any
district or in the three cells before one; before anything a player uses; in the five rows over a way, a rider's
height; by the arrival below head height; on something that is not a loose plant; when a hanging block has nothing behind it, a standing one no ground
under it or a run or a cloth nothing it is fixed to; when a line has nothing at either end or half a ring or more has nothing behind it; when it takes the ground from under a plant that stays; when a
dressing file dresses what no piece draws on; when a block is a container (the hub's painter writes those as air); when a prop a character placement stands at
the dressing is on a way or off the ground; when a light of the dressed hub, the hub's own or the dressing's, would fall
or take something down on being used (buildkit/support.py), or is walled in on every side; when a mark is gone, a piece leaves what it dresses, or a game line lacks
an id (gameids). `--check` writes nothing and also fails when a prefab on disk is not what the spec draws.
"""
import argparse
import fnmatch
import glob
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]

import build_hub as bh  # noqa: E402
import hubkit as hk  # noqa: E402
import hublots  # noqa: E402
import preview  # noqa: E402
from buildkit import blockinfo as bi  # noqa: E402
from buildkit import canvas as ck  # noqa: E402
from buildkit import gameids, iso, outdoors, persp, support, workspace  # noqa: E402
from buildkit import prefabio as pio  # noqa: E402

STAMP = "tools/rooms/dress_hub.py"
STREETS = "Streets"
KINDS = ("Tree", "Prefab", "Block", "Run", "Drape", "Line", "Edge", "Wreath")
OPTIONS = {"Tree": {"Top", "Hang", "Every"}, "Prefab": {"Top", "Hang", "Every"}, "Block": {"Up", "Shift", "Every"},
           "Run": {"Every", "Shift"}, "Drape": {"Rows", "Shift"}, "Line": {"Up", "Shift"}, "Edge": {"Up"},
           "Wreath": {"Up", "Shift", "Hang", "Every"}}
# The keys of each group a piece may hold: {group: (the ones it needs, the rest)}.
GROUPS = {"Tree": (("Height", "Radius", "Trunk", "Leaves"),
                   ("Skirt", "Foot", "Stud", "Lamps", "Top", "Hang", "Every")),
          "Foot": (("Block",), ("Reach", "Paved")), "Stud": (("Block", "Every"), ()),
          "Lamps": (("Block", "On", "Every"), ()), "Line": (("Blocks",), ("Sag",)), "Wreath": (("Width", "Blocks"), ())}
LAND = 8                # how far past the hub's own ground the support test looks
HEAD = 3                # a player's head, and a jump, reach this row over the floor's layer
RIDER = 5               # and a rider's this one: nothing stands or hangs lower over a way
BY_ARRIVAL = 4          # nothing low stands within this many blocks of the spot players land on
BEFORE = 3              # cells kept open before a spot and before anything with a Use
HANG_FROM = 4           # nothing hangs on a tree lower than this
ON_FACE = 0.5           # more than this share of a ring has a block of the hub's own behind it
GAP = 0.3               # the most a hanging block may stand off what it hangs on, in blocks
VECTOR = {"N": (0, -1), "E": (1, 0), "S": (0, 1), "W": (-1, 0)}
YAW_SIDE = {0: "N", 90: "W", 180: "S", 270: "E"}


# ---------------------------------------------------------------------------------------------------------------
# What there is to dress, read from disk


def repositories(start):
    """CommonLib's own repository, then every other repository and pack of the workspace round `start`."""
    out = [bh.REPO]
    for path in workspace.folders(start):
        if os.path.normcase(path) not in map(os.path.normcase, out):
            out.append(path)
    return out


class Hub:
    """The hub as its files say: every repository's Server folder, marks and districts, and `out_server`, the pack the
    dressing is written into."""

    def __init__(self, out_server, start=HERE):
        self.servers, self.marks = [], {}
        for repo in repositories(start):
            for pattern in ("Server", "src/main/resources/Server", "*/src/main/resources/Server"):
                self.servers += [os.path.normpath(p) for p in sorted(glob.glob(os.path.join(repo, pattern)))]
            for path in sorted(glob.glob(os.path.join(repo, "tools", "*", "spots", "*.json"))):
                doc = pio.load_json(path)
                self.marks[doc["Prefab"]] = doc["Marks"]
        if os.path.normcase(out_server) not in map(os.path.normcase, self.servers):
            self.servers.append(out_server)
        self.info = bi.BlockInfo([bi.vanilla_server(HERE)] + self.servers)
        own = [os.path.join(s, "Prefabs") for s in self.servers]
        self.roots = bh.prefab_roots()[:1] + own
        self.own_roots = own
        rows = preview.hub_districts([os.path.join(s, "ZiggfreedCommon", "HubDistricts") for s in self.servers])
        self.districts = {k: d for k, d in rows.items() if "Dresses" not in d}
        self.lots = {lot.id: lot for lot in hk.lots()}
        self._world = self._painted = self._faults = self._kept = self._shaky = None

    def kept_open(self):
        if self._kept is None:
            self._kept = kept_open(self)
        return self._kept

    def standing(self, did):
        """The lots the district `did` may stand on: the one it claims, or each empty one of its size."""
        lot = self.districts[did].get("Lot") or {}
        if lot.get("Id"):
            return [l for l in self.lots.values() if l.id.lower() == lot["Id"].lower()]
        return [l for l in self.lots.values() if lot.get("FillsEmpty") and lot.get("Size") in (None, l.size)]

    def world(self):
        """The undressed hub, {(x, y, z): (name, rotation)} in blocks round its centre."""
        if self._world is None:
            scene = iso.Scene(self.info)
            for lot, did, _ in preview.hub_layout(self.districts):
                cells, floor = preview.district_cells(self.own_roots, self.districts[did], self.roots, lot.id)
                preview.lot_scene(scene, lot, self.districts[did], cells, floor)
            scene.cells.update(preview.street_cells(self.own_roots, self.roots))
            self._world = scene.cells
        return self._world

    def painted(self):
        """The undressed hub as its painter writes it, for the support test: the same cells as `world` as Canvas.layer
        gives them `whole`, and the land round it."""
        if self._painted is None:
            out = preview.land_cells(self.own_roots, self.roots, hk.HUB.hi + LAND, whole=True)
            for lot, did, _ in preview.hub_layout(self.districts):
                cells, floor = preview.district_cells(self.own_roots, self.districts[did], self.roots, lot.id,
                                                       whole=True)
                x0, z0, x1, z1 = lot[5]
                out.update(((x, 0, z), (floor, 0, 0, 0)) for x in range(x0, x1 + 1) for z in range(z0, z1 + 1))
                x0, z0, x1, z1 = hk.HUB.box(lot)        # a turned lot's edge row falls outside, and is not painted
                for c, b in cells.items():
                    x, y, z = to_world(c, lot)
                    if x0 <= x <= x1 and z0 <= z <= z1:
                        out[(x, y, z)] = pio.turned(b, hk.TURNS[lot.facing])
            out.update(preview.street_cells(self.own_roots, self.roots, whole=True))
            self._painted = out
        return self._painted

    def faults(self, painted):
        """(support.faults, hubkit.closed_in) of a hub as its painter writes it, which writes a container as air."""
        cells = {c: b for c, b in painted.items() if not hk.container(self.info, b[0])}
        return support.faults(self.info, cells), hk.closed_in(self.info, "the dressed hub", cells)

    def shaky(self):
        """The cells beside a block of the hub's that nothing holds, such as the hay on one of the game's wagons: it falls
        as soon as a neighbour changes, so nothing a player may switch is placed there."""
        if self._shaky is None:
            painted = self.painted()
            loose = [c for c, b in painted.items() if support.kind(self.info, b[0]).support and not b[3]
                     and not support.meets(self.info, painted, c)]
            self._shaky = {(x + dx, y + dy, z + dz) for x, y, z in loose
                           for dx in (-1, 0, 1) for dy in (-1, 0, 1) for dz in (-1, 0, 1)}
        return self._shaky

    def own_faults(self):
        if self._faults is None:
            self._faults = self.faults(self.painted())
        return self._faults

    def spots(self):
        """[(name, world cell, side it faces)] of every named spot of every district, standing or switched off."""
        out = []
        for did, d in sorted(self.districts.items()):
            for lot in self.standing(did):
                for name, x, y, z, yaw in hk.spots(d):
                    out.append(("%s's spot %s" % (did, name), to_world((x, y, z), lot),
                                turned_side(YAW_SIDE.get(yaw % 360, "N"), hk.TURNS[lot.facing])))
        return out

    def ways(self):
        """[(name, box's low corner, its high corner)] of every marked way, in the world."""
        out = []
        for key, marks in sorted(self.marks.items()):
            lots = [None] if key == streets_key() else [
                lot for did, d in self.districts.items() if (d.get("Prefab") or {}).get("Base") == key
                for lot in self.standing(did)]
            for name, m in sorted(marks.items()):
                if name.startswith(ck.WAY):
                    for lot in lots:
                        a, b = to_world(pio.xyz_tuple(m["Min"]), lot), to_world(pio.xyz_tuple(m["Max"]), lot)
                        out.append((name, tuple(map(min, a, b)), tuple(map(max, a, b))))
        return out


def streets_key():
    """The prefabs the hub's template paints its streets from: what `Streets` in a spec stands for."""
    return preview.hub_template()["Streets"][0]


def to_world(cell, lot):
    """A cell of the district on `lot` in blocks round the hub's centre (`lot` None: the streets, already there)."""
    if lot is None:
        return tuple(cell)
    x, z = pio.rotate_xz(cell[0], cell[2], hk.TURNS[lot.facing])
    return (x + lot.cx, cell[1], z + lot.cz)


def turned_side(side, turns):
    x, z = pio.rotate_xz(*VECTOR[side], turns)
    return next(s for s, v in VECTOR.items() if v == (x, z))


# ---------------------------------------------------------------------------------------------------------------
# What a block is


def gives_way(info, name):
    """May a dressing take the block's cell? A plant a player walks through (grass, moss, vines, leaves), by its own Tags
    and Material: a full moss block is Solid and holds up what stands on it. The game's carpets carry a plant's Tags too,
    so a thing the creative menu files as furniture is none."""
    doc = info._doc(bi.base_id(name))
    return "Plant" in ((doc.get("Tags") or {}).get("Type") or ()) \
        and (doc.get("BlockType") or {}).get("Material") != "Solid" \
        and not any(c.startswith("Furniture") for c in doc.get("Categories") or ())


def keeps_out(info, held):
    """Does the block `held` (name, rotation) keep a rider out of its cell? A Solid one does whose box is half a block or
    more every way, a kerb's half block being the least: no rug, rail, petal or plant. So does a tree's bough: who rides
    in there is in the tree already."""
    if held is None:
        return False
    if gives_way(info, held[0]):
        return "Leaves" in held[0]
    solid = (info._doc(bi.base_id(held[0])).get("BlockType") or {}).get("Material") == "Solid"
    return solid and any(min(b[1][i] - b[0][i] for i in (0, 2)) >= 0.5 and b[1][1] >= 0.5
                         for b in info.get(held[0]).turned(held[1]))


def needs_ground(info, name):
    support = (info._doc(bi.base_id(name)).get("BlockType") or {}).get("Support") or {}
    return "Down" in support


def clings(info, name):
    """Does the block hold on to what is beside it, as a creeper does?"""
    support_ = (info._doc(bi.base_id(name)).get("BlockType") or {}).get("Support") or {}
    return bool(set(support_) & {"North", "East", "South", "West", "CardinalDirections"})


def needs_above(info, name):
    """Does the block hang from what is over it, as a ceiling lamp does?"""
    support_ = support.kind(info, name).values.get("Support") or {}
    return "Up" in support_ and "Down" not in support_


def only_grounded(info, name):
    """Does the block stand on what is under it and nothing else (a wall moss may cling to a wall instead)?"""
    return set((info._doc(bi.base_id(name)).get("BlockType") or {}).get("Support") or {}) == {"Down"}


def hangs(info, name):
    """Is the block a thin one that hangs on a wall behind it?"""
    boxes = info.get(name).boxes
    return max(b[1][2] for b in boxes) <= 0.5 and min(b[0][2] for b in boxes) <= 0.0


def reaches(info, held, side):
    """Can something hang on the block `held` (name, rotation): does it reach its cell's face on `side`, within GAP? A
    lamp never holds anything, which would cover its light."""
    if held is None or info.get(held[0]).light or gives_way(info, held[0]) and "Leaves" not in held[0]:
        return False
    axis, far = (0 if side in "EW" else 2), side in "ES"
    boxes = info.get(held[0]).turned(held[1])
    return (max(b[1][axis] for b in boxes) >= 1 - GAP) if far else (min(b[0][axis] for b in boxes) <= GAP)


def top_of(info, name):
    return max(b[1][1] for b in info.get(name).boxes)


def of_a_tree(name):
    return name.startswith(("Plant_Leaves", "Plant_Vine")) or name.startswith("Wood_") and any(
        w in name for w in ("Trunk", "Branch", "Root"))


# ---------------------------------------------------------------------------------------------------------------
# One target being dressed


class NoPlace(ck.DrawError):
    """One marked thing has nowhere to hang the piece: `why`, and the mark's `name`."""

    def __init__(self, why, name):
        super().__init__("%s at %s" % (why, name))
        self.why, self.name = why, name


class Target:
    """The district or the streets a spec dresses: `now` its cells as they stand with the pieces drawn so far, `cv` the
    dressing's own canvas."""

    def __init__(self, hub, on, key):
        self.hub, self.on, self.info = hub, on, hub.info
        if on == STREETS:
            self.lot, base = None, streets_key()
            rect = (hk.HUB.lo, hk.HUB.lo, hk.HUB.hi, hk.HUB.hi)
            self.now = preview.street_cells(hub.own_roots, hub.roots)
            self.closed = preview.lot_columns()
            self.owner = {}
        else:
            district = hub.districts.get(on)
            if district is None or not hub.standing(on):
                raise ck.DrawError("a piece is on %s, which is no district with a lot, nor %s" % (on, STREETS))
            self.lot, base = hub.standing(on)[0], (district.get("Prefab") or {}).get("Base")
            half = hk.SPANS[self.lot.size] // 2
            rect = (-half, -half, hk.SPANS[self.lot.size] - half - 1, hk.SPANS[self.lot.size] - half - 1)
            self.owner = {}         # {cell: the marker's cell} of each block a spawned prefab painted
            self.now = preview.district_cells(hub.own_roots, district, hub.roots, self.lot.id, owner=self.owner)[0]
            self.closed = set()
        if base not in hub.marks:
            raise ck.DrawError("%s has no marks: its builder writes none for %s" % (on, base))
        self.marks = hub.marks[base]
        self.key = key
        # {cell: (the kind of piece that drew it, the side its mark faces)} of each block the dressing writes itself:
        # never a cell it clears, nor one a prefab it spawns paints.
        self.stood = dict(self.now)     # ...and before any piece
        self.by = {}
        self.hung = []          # [(what it is, [its cells], [the cells of it that must be held])] of each line and ring
        self.cv = ck.Canvas(self.info, 0, key.split(".")[-1], STAMP, above=60, bounds=rect, compact=True)
        self.fillers = {tuple(c[i] + d[i] for i in range(3)) for c, (n, r) in self.now.items()
                        if not self.info.get(n).full for d in self.info.get(n).fillers(r)}

    def named(self, pattern):
        """[(name, mark)] the pattern `At` names."""
        found = [n for n in sorted(self.marks) if fnmatch.fnmatchcase(n, pattern)]
        if not found:
            raise ck.DrawError("%s has no mark %s" % (self.on, pattern))
        return [(n, self.marks[n]) for n in found]

    def free(self, c):
        return c not in self.fillers and (c not in self.now or gives_way(self.info, self.now[c][0]))

    def solid_under(self, c):
        """Does what is under `c` hold up what stands there? A floor grate, for one, holds nothing."""
        held = self.now.get((c[0], c[1] - 1, c[2]))
        return held is not None and not gives_way(self.info, held[0]) and top_of(self.info, held[0]) >= 0.99 \
            and bool(support.kind(self.info, held[0]).supporting)

    def low(self, c):
        """Would something hung at `c` hang in a rider's five rows with nothing under it that keeps riders out?"""
        return c[1] <= RIDER and not any(keeps_out(self.info, self.now.get((c[0], y, c[2]))) for y in range(1, c[1]))

    def holds(self, c):
        """Is there something of the hub's own at `c` a line can be tied to: no loose plant but a tree's leaves? A block the
        season swapped for another, as a drape does a cloth, still holds."""
        held = self.now.get(c)
        if held is None or gives_way(self.info, held[0]) and "Leaves" not in held[0]:
            return False
        own = self.stood.get(c)
        return c not in self.by and c not in self.cv.cells or \
            own is not None and not gives_way(self.info, own[0]) and not gives_way(self.info, held[0])

    def uproot(self, c):
        """Take the loose plant that fills `c` away, all of it: a long vine is one block two rows tall."""
        for y in (c[1], c[1] - 1, c[1] + 1):
            root = (c[0], y, c[2])
            name, rotation = self.now.get(root, ("", 0))
            if not name or not gives_way(self.info, name):
                continue
            fill = {tuple(root[i] + d[i] for i in range(3)) for d in self.info.get(name).fillers(rotation)}
            if c == root or c in fill:
                for cell in {root} | fill:
                    self.cv.clear(*cell)
                del self.now[root]
                self.fillers -= fill

    def put(self, c, block, side=None, over=False):
        """Draw `block` at `c` facing `side`. `over` lets it take a block's place (ground, a cloth)."""
        blk = self.info.get(block)
        rotation = ck.facing(side) if side and blk.variant_rotation in ("NESW", "UpDownNESW") else 0
        cells = [c] + [tuple(c[i] + d[i] for i in range(3)) for d in blk.fillers(rotation)]
        for cell in cells:
            if (cell[0], cell[2]) in self.closed:
                raise ck.DrawError("%s: %s at %s leaves the streets for a lot" % (self.on, block, c))
            if not over and not self.free(cell):
                raise ck.DrawError("%s: %s at %s lands on %s" % (self.on, block, c, self.now.get(
                    cell, ("another block's filler",))[0]))
        self.cv.put(c[0], c[1], c[2], block, rotation)
        for cell in cells[1:]:
            self.now.pop(cell, None)
            self.fillers.add(cell)
        self.now[c] = (block, rotation)

    def clear(self, m):
        """Take the tree in the mark's box away: its leaves, wood and what hung on it, and ground where it was rooted. What
        another spawned prefab painted there stays, such as the oak post of a street lamp a tree leans over."""
        lo, hi = pio.xyz_tuple(m["Min"]), pio.xyz_tuple(m["Max"])
        inside = [c for c in self.now if all(lo[i] <= c[i] <= hi[i] for i in range(3))]
        x, _, z = pio.xyz_tuple(m["Cell"])
        own = next((at for at in sorted(set(self.owner.values())) if (at[0], at[2]) == (x, z)), None)
        gone = {c for c in inside if of_a_tree(self.now[c][0]) and self.owner.get(c) in (None, own)}
        for c in sorted(inside, key=lambda c: c[1]):
            if c[1] > 1 and gives_way(self.info, self.now[c][0]) and (c[0], c[1] - 1, c[2]) in gone:
                gone.add(c)
        for c in sorted(gone):
            if c[1] < 0:
                continue
            if c[1] == 0:
                near = min((g for g in inside if g[1] == 0 and g not in gone),
                           key=lambda g: ((g[0] - c[0]) ** 2 + (g[2] - c[2]) ** 2, g), default=None)
                if near:
                    self.put(c, self.now[near][0], over=True)
                continue
            self.cv.clear(*c)
            self.by.pop(c, None)
            del self.now[c]

    def layer(self, whole=False):
        return {c: b for c, b in self.cv.layer(self.hub.roots, whole=whole).items() if (c[0], c[2]) not in self.closed}

    def world(self, c):
        return to_world(c, self.lot)


def shifted(m, cell, shift):
    """`cell` moved by a piece's Shift, as someone facing the mark's front sees it."""
    fx, fz = VECTOR[m["Front"]]
    right, up, out = (int((shift or {}).get(k, 0)) for k in ("Right", "Up", "Out"))
    return (cell[0] + fz * right + fx * out, cell[1] + up, cell[2] - fx * right + fz * out)


def one(options, salt, cell):
    return ck.pick([(o, 1) for o in options], salt)(*cell) if isinstance(options, list) else options


def draw_tree(t, name, m, piece):
    tree = piece["Tree"]
    x, y0, z = pio.xyz_tuple(m["Cell"])
    height, radius = int(tree["Height"]), float(tree["Radius"])
    leaves = tree["Leaves"] if isinstance(tree["Leaves"], list) else [tree["Leaves"]]
    skirt = int(tree.get("Skirt", max(HANG_FROM, height // 6)))
    tier = max(3, height // 6)
    ragged = ck.pick([(False, 6), (True, 1)], "tree-edge")
    crown = set()
    for y in range(skirt, height + 1):
        p = (y - skirt) % tier
        r = radius * (1 - (y - p - skirt) / float(height + 1 - skirt)) * (1 - 0.5 * p / (tier - 1))
        for dx in range(-int(radius) - 1, int(radius) + 2):
            for dz in range(-int(radius) - 1, int(radius) + 2):
                d = math.hypot(dx, dz)
                if d <= max(r, 0.4) + 0.2 and not (d > r - 0.8 and d > 1 and ragged(x + dx, y, z + dz)):
                    crown.add((x + dx, y, z + dz))
    thick = ((0, 0), (1, 0), (-1, 0), (0, 1), (0, -1)) if radius >= 5 else ((0, 0),)
    for y in range(y0, height):
        if y >= skirt and (x + 1, y, z) not in crown:
            continue        # the tip is all leaf, no bare trunk under the star
        for dx, dz in thick if y < height // 3 else ((0, 0),):
            t.put((x + dx, y, z + dz), tree["Trunk"])
    stud = tree.get("Stud")
    studded = ck.pick([(True, 1), (False, int(stud["Every"]) - 1)], name + "/stud") if stud else None
    drawn = []
    for c in sorted(crown):
        if t.free(c):
            outer = any((c[0] + dx, c[1], c[2] + dz) not in crown for dx, dz in VECTOR.values())
            t.put(c, stud["Block"] if stud and outer and studded(*c) else
                  leaves[0] if (c[0], c[1] + 1, c[2]) not in crown else leaves[-1])
            drawn.append(c)
    if tree.get("Lamps"):
        hang_lamps(t, name, drawn, tree["Lamps"])
    if tree.get("Foot"):
        foot = tree["Foot"] if isinstance(tree["Foot"], dict) else {"Block": tree["Foot"]}
        reach = float(foot.get("Reach", radius / 2.0)) + 0.4
        for dx in range(-int(reach), int(reach) + 1):
            for dz in range(-int(reach), int(reach) + 1):
                c = (x + dx, y0, z + dz)
                ground = t.now.get((c[0], y0 - 1, c[2]), ("",))[0]
                if math.hypot(dx, dz) <= reach and t.free(c) and t.world(c) not in t.hub.kept_open() and (
                        ck.natural_ground(ground) or foot.get("Paved") and t.solid_under(c)):
                    t.put(c, foot["Block"])
    finish_tree(t, name, drawn, dict(tree, **{k: piece[k] for k in ("Top", "Hang", "Every") if k in piece}))


def hang_lamps(t, name, crown, lamps):
    """A lamp under one in so many of the leaves that overhang open air, each hung from a full block in the leaf's place."""
    here = ck.pick([(True, 1), (False, int(lamps["Every"]) - 1)], name + "/lamps")
    hung = set()
    for x, y, z in sorted(crown):
        at = (x, y - 1, z)
        if y - 1 >= HANG_FROM and not t.low(at) and at not in t.now and t.free(at) and here(x, y, z) \
                and t.world(at) not in t.hub.kept_open() \
                and not any(math.dist(at, other) < 2 for other in hung):
            t.put((x, y, z), lamps["On"], over=True)
            t.put(at, lamps["Block"])
            hung.add(at)
    if not hung:
        raise ck.DrawError("%s: no lamp found an overhang to hang under at %s" % (t.on, name))


def draw_prefab(t, name, m, piece):
    x, y, z = pio.xyz_tuple(m["Cell"])
    keys = piece["Prefab"] if isinstance(piece["Prefab"], list) else [piece["Prefab"]]
    ways = [(key, turn) for key in keys for turn in range(4)]
    first = ck.pick([(i, 1) for i in range(len(ways))], name)(x, y, z)
    # The mark's own pick first, then the next that fits, so a tree in a tight planter turns its branches away.
    why = None
    for key, turns in ways[first:] + ways[:first]:
        bad = misfit(t, key, (x, y, z), turns)
        if not bad:
            break
        why = why or bad
    else:
        raise ck.DrawError("%s: no prefab of the piece on %s fits there: %s" % (t.on, name, why))
    before = dict(t.cv.children)
    bh.hub_stand(t.cv, x, z, key, turns, y - 1)
    leaves = []
    for at, (child, turn) in t.cv.children.items():
        if at in before:
            continue
        for c, b in ck.child_cells(t.hub.roots, child, at, turn).items():
            t.by.pop(c, None)
            if b is None:
                t.now.pop(c, None)
                continue
            t.now[c] = b
            leaves += [c] if "Leaves" in b[0] else []
    finish_tree(t, name, leaves, piece)


def misfit(t, key, at, turns):
    """Why the prefab `key` cannot stand at `at` turned `turns`, or None."""
    if ck.child_prefab(t.hub.roots, key) is None:
        return "the prefab %s is shipped by no prefab folder" % key
    foot = (at[0], at[1] - 1 - ck.ground_row(t.hub.roots, key), at[2])
    for c, b in sorted(ck.child_cells(t.hub.roots, key, foot, turns).items()):
        if b is None:
            continue
        if not t.cv.inside(*c) or (c[0], c[2]) in t.closed:
            return "%s leaves what it dresses at %s" % (key, c)
        if c[1] >= at[1]:
            if not t.free(c):
                return "%s lands on %s at %s" % (key, t.now.get(c, ("another block's filler",))[0], c)
            why = t.hub.kept_open().get(t.world(c))
            if why:
                return "%s at %s stands %s" % (key, c, why)
    return None


def turns_of(blocks):
    """The nth of a block, or of a list of them taking turns."""
    blocks = blocks if isinstance(blocks, list) else [blocks]
    return lambda n: blocks[n % len(blocks)]


def longer_way(lo, hi):
    """The axis (0 or 2) a box is longer along."""
    return 0 if hi[0] - lo[0] >= hi[2] - lo[2] else 2


def side_across(m, axis):
    """The side a row along `axis` is seen from: the mark's front, or S or E when that looks along the row."""
    return m["Front"] if VECTOR[m["Front"]][axis // 2] == 0 else "S" if axis == 0 else "E"


def backed(t, c, block, side):
    """The side `block` faces at `c` with its back to what it hangs on: `side`, else the other way, None with neither. A
    block that does not hang faces `side`."""
    if not hangs(t.info, block):
        return side
    for s in (side, bh.OPPOSITE[side]):
        if reaches(t.info, t.now.get((c[0] - VECTOR[s][0], c[1], c[2] - VECTOR[s][1])), s):
            return s
    return None


def finish_tree(t, name, leaves, piece):
    """The star on a tree's tip and what hangs on its outer leaves."""
    if piece.get("Top"):
        tip = max(leaves, key=lambda c: (c[1], -abs(c[0]) - abs(c[2]), c))
        t.put((tip[0], tip[1] + 1, tip[2]), piece["Top"])
    if not piece.get("Hang"):
        return
    here = ck.pick([(True, 1), (False, int(piece.get("Every", 6)) - 1)], name + "/hang")
    placed = 0
    for c in sorted(leaves):
        for i, (side, (dx, dz)) in enumerate(sorted(VECTOR.items())):
            at = (c[0] + dx, c[1], c[2] + dz)
            if c[1] >= HANG_FROM and not t.low(at) and at not in t.now and t.free(at) and t.cv.inside(*at) \
                    and t.world(at) not in t.hub.kept_open() and (at[0], at[2]) not in t.closed and here(c[0] * 4 + i, c[1], c[2]):
                t.put(at, one(piece["Hang"], name + "/piece", at), side)
                placed += 1
    if not placed:
        raise ck.DrawError("%s: nothing found a leaf to hang on at %s" % (t.on, name))


def draw_block(t, name, m, piece):
    start = shifted(m, pio.xyz_tuple(m["Cell"]), piece.get("Shift"))
    block = one(piece["Block"], name, start)
    fx, fz = VECTOR[m["Front"]]
    if "Up" not in piece:
        if "Shift" in piece:
            return t.put(start, block, m["Front"])
        for i in range(9):
            for sx, sz in ((fx, fz), (fz, -fx), (-fz, fx), (-fx, -fz)):
                c = (start[0] + sx * i, start[1], start[2] + sz * i)
                if t.cv.inside(*c) and (c[0], c[2]) not in t.closed and t.free(c) and t.solid_under(c) \
                        and t.world(c) not in t.hub.kept_open() and t.world(c) not in t.hub.shaky():
                    return t.put(c, block, m["Front"])
        raise NoPlace("%s: %s finds no free ground" % (t.on, block), name)
    if "Shift" in piece:
        return t.put((start[0], start[1] + int(piece["Up"]), start[2]), block, m["Front"])
    c, side = room_on(t, m, start[1] + int(piece["Up"]))
    if c is None:
        raise NoPlace("%s: %s finds nothing to hang on" % (t.on, block), name)
    t.put(c, block, side)


def room_on(t, m, up):
    """(cell, side) of the first place from row `up` where a block can hang on the marked thing, over no way and not low
    over bare floor (Target.low): its front, then the sides beside it, each a cell off its middle before the next row. (None, None) with
    none."""
    start, (fx, fz) = pio.xyz_tuple(m["Cell"]), VECTOR[m["Front"]]
    lo, hi = pio.xyz_tuple(m["Min"]), pio.xyz_tuple(m["Max"])
    right = (fz, -fx)
    for y in range(up, hi[1] + 1):
        for side in (m["Front"],) + tuple(s for s in "ENSW" if VECTOR[s] in (right, (-right[0], -right[1]))):
            sx, sz = VECTOR[side]
            for off in (0, 1, -1):
                for i in range(1, 5):
                    c = (start[0] + sx * i + abs(sz) * off, y, start[2] + sz * i + abs(sx) * off)
                    behind = (c[0] - sx, y, c[2] - sz)
                    if lo[0] <= behind[0] <= hi[0] and lo[2] <= behind[2] <= hi[2] and c not in t.now and t.free(c) \
                            and t.cv.inside(*c) and not t.low(c) and t.world(c) not in t.hub.kept_open() \
                            and reaches(t.info, t.now.get(behind), side):
                        return c, side
    return None, None


def one_in_every(t, marks, piece):
    """The marks a piece with `Every` draws on: of those with room, in a row and facing the same way, the first and then
    one in so many. The ones without room stay in, for the run to name."""
    out, seen = [], {}
    for name, m in sorted(marks, key=lambda nm: (pio.xyz_tuple(nm[1]["Cell"]), nm[0])):
        x, y, z = pio.xyz_tuple(m["Cell"])
        if room_on(t, m, y + int(piece["Up"]))[0] is not None:
            row = (m["Front"], x if m["Front"] in "EW" else z)
            seen[row] = seen.get(row, -1) + 1
            if seen[row] % int(piece["Every"]):
                continue
        out.append((name, m))
    return out


def draw_run(t, name, m, piece):
    lo, hi = pio.xyz_tuple(m["Min"]), pio.xyz_tuple(m["Max"])
    axis, block = longer_way(lo, hi), turns_of(piece["Run"])
    every, length = int(piece.get("Every", 1)), hi[axis] - lo[axis] + 1
    placed = 0
    for i in range((length - 1) % every // 2, length, every):
        c = [lo[0], hi[1], lo[2]]
        c[axis] += i
        c = shifted(m, c, piece.get("Shift"))
        side = backed(t, c, block(i // every), side_across(m, axis))
        if side and t.free(c):
            t.put(c, block(i // every), side)
            placed += 1
    if not placed:
        raise ck.DrawError("%s: %s found no free cell along %s" % (t.on, piece["Run"], name))


def turn_of(name, names, many):
    """Which of `many` the mark `name` takes, of all the `names` a piece reaches (see `Line`)."""
    row, _, number = name.rpartition("_")
    if not number.isdigit():
        return 0
    rows = sorted({n.rpartition("_")[0] for n in names if n.rpartition("_")[2].isdigit()})
    start = rows.index(row)
    return (start + (int(number) - 1) * (-1 if start // many % 2 else 1)) % many


def draw_line(t, name, m, piece):
    lines = piece["Line"] if isinstance(piece["Line"], list) else [piece["Line"]]
    line = lines[turn_of(name, [n for n, _ in t.named(piece["At"])], len(lines))]
    lo, hi = pio.xyz_tuple(m["Min"]), pio.xyz_tuple(m["Max"])
    axis, foot = longer_way(lo, hi), pio.xyz_tuple(m["Cell"])
    row = foot[1] + int(piece["Up"]) if "Up" in piece else hi[1]

    def at(k):
        c = [foot[0], row, foot[2]]
        c[axis] = k
        return shifted(m, c, piece.get("Shift"))
    held = [k for k in range(lo[axis], hi[axis] + 1) if t.holds(at(k))]
    gaps = [(b - a, a, b) for a, b in zip(held, held[1:]) if b - a > 1]
    if not gaps:
        raise ck.DrawError("%s: a line across %s in row %d finds nothing at both ends to be tied to" % (
            t.on, name, at(lo[axis])[1]))
    _, a, b = max(gaps, key=lambda g: (g[0], -g[1]))
    a, b = at(a), at(b)
    block, side = turns_of(line["Blocks"]), side_across(m, axis)
    drawn = []
    for k, x, y, z in outdoors.hung_line((a[0], a[2]), (b[0], b[2]), a[1], int(line.get("Sag", 0))):
        t.put((x, y, z), block(k - 1), side)
        drawn.append((x, y, z))
    t.hung.append(("the line across %s" % name, drawn, (a, b)))


def draw_edge(t, name, m, piece):
    lo, hi = pio.xyz_tuple(m["Min"]), pio.xyz_tuple(m["Max"])
    block, placed, lowest = turns_of(piece["Edge"]), 0, pio.xyz_tuple(m["Cell"])[1] + int(piece.get("Up", 0))
    for x in range(lo[0], hi[0] + 1):
        for z in range(lo[2], hi[2] + 1):
            loose = {c for y in range(lo[1], hi[1] + 1) for c in [(x, y, z)]
                     if c in t.fillers and c not in t.now or c in t.now and gives_way(t.info, t.now[c][0])}
            over = next((y for y in range(lo[1] + 1, hi[1] + 1) if (x, y, z) in t.now and (x, y, z) not in loose), None)
            c = (x, over - 1, z) if over else None
            if c is None or c[1] < lowest or c in t.now and c not in loose or not reaches_down(t, (x, over, z)):
                continue
            t.uproot(c)
            if t.free(c):
                t.put(c, block(placed), m["Front"])
                placed += 1
    if not placed:
        raise ck.DrawError("%s: nothing spans %s for %s to hang under" % (t.on, name, piece["Edge"]))


def reaches_down(t, c):
    """Can something hang under the block at `c`: no lamp, and it fills its cell's foot?"""
    block = t.info.get(t.now[c][0])
    return not block.light and min(b[0][1] for b in block.turned(t.now[c][1])) <= GAP


def draw_wreath(t, name, m, piece):
    ring = piece["Wreath"]
    width, block = int(ring["Width"]), turns_of(ring["Blocks"])
    lo, hi = pio.xyz_tuple(m["Min"]), pio.xyz_tuple(m["Max"])
    start = shifted(m, pio.xyz_tuple(m["Cell"]), piece.get("Shift"))
    fx, fz = VECTOR[m["Front"]]
    across = 0 if fx == 0 else 2
    shift = start[across] - pio.xyz_tuple(m["Cell"])[across]
    first = (lo[across] + hi[across] + 1 - width) // 2 + shift
    cells = []
    for i in range(width):
        for j in range(width):
            u, v = i + 0.5 - width / 2.0, j + 0.5 - width / 2.0
            if width / 2.0 - 1.3 < math.hypot(u, v) <= width / 2.0:
                c = [start[0], start[1] + int(piece.get("Up", 0)) + j, start[2]]
                c[across] = first + i
                cells.append((math.atan2(u, -v) % (2 * math.pi), tuple(c)))
    cells = [c for _, c in sorted(cells)]
    for n, c in enumerate(cells):
        t.put(c, block(n), m["Front"])
    t.hung.append(("the wreath on %s" % name, cells, [(c[0] - fx, c[1], c[2] - fz) for c in cells]))
    if piece.get("Hang"):
        here = turns_of([True] + [False] * (int(piece.get("Every", 4)) - 1))
        for n, c in enumerate(cells):
            at = (c[0] + fx, c[1], c[2] + fz)
            if here(n) and t.free(at):
                t.put(at, turns_of(piece["Hang"])(n // int(piece.get("Every", 4))), m["Front"])


def draw_drape(t, name, m, piece):
    lo, hi = pio.xyz_tuple(m["Min"]), pio.xyz_tuple(m["Max"])
    first, last = piece.get("Rows") or (0, hi[1] - lo[1])
    placed = 0
    for y in range(lo[1] + first, min(hi[1], lo[1] + last) + 1):
        for z in range(lo[2], hi[2] + 1):
            for x in range(lo[0], hi[0] + 1):
                c = shifted(m, (x, y, z), piece.get("Shift"))
                held = t.now.get(c, ("",))[0]
                if held.startswith("Cloth_") or t.free(c):
                    t.put(c, piece["Drape"], over=True)
                    placed += 1
    if not placed:
        raise ck.DrawError("%s: %s found no cloth and no open cell at %s" % (t.on, piece["Drape"], name))


DRAW = {"Tree": draw_tree, "Prefab": draw_prefab, "Block": draw_block, "Run": draw_run, "Drape": draw_drape,
        "Line": draw_line, "Edge": draw_edge, "Wreath": draw_wreath}


# ---------------------------------------------------------------------------------------------------------------
# From spec to canvases


def read_spec(path):
    """The spec, stopped on anything this tool would not read: a misspelt key would otherwise do nothing."""
    spec = pio.load_json(path)
    bad = ["the spec's %s is no key of a spec" % k for k in sorted(set(spec) - {
        "$Comment", "Season", "SwitchesFrom", "Pieces", "Views"})]
    if not spec.get("Season") or not spec.get("Pieces"):
        bad.append("the spec needs a Season and Pieces")
    for i, piece in enumerate(spec.get("Pieces") or []):
        kinds = [k for k in KINDS if k in piece]
        if len(kinds) != 1 or not piece.get("On") or not piece.get("At"):
            bad.append("piece %d needs On, At and one of %s" % (i + 1, ", ".join(KINDS)))
            continue
        extra = set(piece) - {"$Comment", "On", "At", "Clear", kinds[0]} - OPTIONS[kinds[0]]
        bad += ["piece %d's %s is no key of a %s piece" % (i + 1, k, kinds[0]) for k in sorted(extra)]
        if kinds[0] == "Block" and "Every" in piece and ("Up" not in piece or "Shift" in piece):
            bad.append("piece %d's Every counts what hangs with Up and no Shift" % (i + 1))
        if kinds[0] in GROUPS:
            bad += ["piece %d's %s" % (i + 1, said) for said in misread(kinds[0], piece[kinds[0]])]
    if bad:
        raise ck.DrawError("\n".join(bad))
    return spec


def misread(group, said):
    """What is wrong with the keys of a piece's `group` (GROUPS), in words; a list holds several of the same."""
    out = []
    for one_of_them in said if isinstance(said, list) else [said]:
        if not isinstance(one_of_them, dict):
            out.append("%s is written as { ... }" % group)
            continue
        needs, may = GROUPS[group]
        out += ["%s needs %s" % (group, k) for k in needs if k not in one_of_them]
        out += ["%s's %s is no key of it" % (group, k) for k in sorted(set(one_of_them) - set(needs) - set(may))]
        for k, held in one_of_them.items():
            if k in ("Stud", "Lamps") or k == "Foot" and isinstance(held, dict):
                out += misread(k, held)
    return out


def dressings(server, season):
    """{target: (id, dressing file)} of the pack's own dressings for the season: target a district id or Streets."""
    out = {}
    for did, d in hk.district_files(os.path.join(server, "ZiggfreedCommon", "HubDistricts")).items():
        dresses = d.get("Dresses")
        if dresses and d.get("Season") == season:
            on = STREETS if dresses.get("Streets") else dresses.get("District")
            if on in out:
                raise ck.DrawError("%s and %s both dress %s for %s: a spec draws one" % (out[on][0], did, on, season))
            out[on] = (did, d)
    return out


def draw(hub, spec, files):
    """[Target] with every piece of the spec drawn, in the spec's order."""
    targets = {}
    for piece in spec["Pieces"]:
        on = piece["On"]
        if on not in targets:
            if on in files:
                key = (files[on][1].get("Prefab") or {}).get("Base")
            elif files:
                raise ck.DrawError("no dressing file of %s dresses %s, so its prefab would never be painted" % (
                    spec["Season"], on))
            else:
                base = streets_key() if on == STREETS else (hub.districts.get(on, {}).get("Prefab") or {}).get("Base")
                key = "%s.Hub.%s" % (spec["Season"], (base or on).replace(".*", "").split(".")[-1])
            targets[on] = Target(hub, on, key)
        t = targets[on]
        kind = next(k for k in KINDS if k in piece)
        marks, without = t.named(piece["At"]), {}
        if kind == "Block" and "Every" in piece:
            marks = one_in_every(t, marks, piece)
        for name, m in marks:
            if piece.get("Clear"):
                t.clear(m)
            before = dict(t.cv.cells)
            try:
                DRAW[kind](t, name, m, piece)
            except NoPlace as e:
                without.setdefault(e.why, []).append(e.name)
                if "*" not in piece["At"] or sum(map(len, without.values())) == len(marks):
                    raise
            t.by.update((c, (kind, m["Front"])) for c, b in t.cv.cells.items()
                        if before.get(c) != b and b[0] != pio.EMPTY_BLOCK and c not in t.cv.children)
        for why, names in sorted(without.items()):
            print("left out: %s at %d of %d: %s" % (why, len(names), len(t.named(piece["At"])), ", ".join(names)))
    unused = sorted("%s (%s)" % (did, on) for on, (did, _) in files.items() if on not in targets)
    if unused:
        raise ck.DrawError("no piece of the spec draws on what these dressing files dress, so an old prefab would ship: "
                           + ", ".join(unused))
    return list(targets.values())


# ---------------------------------------------------------------------------------------------------------------
# The refusals


def dressed_world(hub, targets, whole=False):
    """The hub with every target's dressing painted over it: `Hub.world`'s cells, or with `whole` `Hub.painted`'s."""
    world = dict(hub.painted() if whole else hub.world())
    for t in targets:
        for c, b in t.layer(whole).items():
            w = t.world(c)
            if b is None:
                world.pop(w, None)
            else:
                world[w] = pio.turned(b, hk.TURNS[t.lot.facing] if t.lot else 0)
    return world


def light_problems(hub, targets):
    """Each light of the dressed hub that a Use would drop or that would take something down (buildkit/support.py), and each
    one walled in, but for what the hub does without the dressing: that is its own builder's to refuse."""
    (falling, closed), (known, shut) = hub.faults(dressed_world(hub, targets, whole=True)), hub.own_faults()
    return support.words("the dressed hub", [row for row in falling if row not in known]) + [
        p for p in closed if p not in shut]


def problems(hub, spec, targets, files, server):
    """Every reason the dressing may not stand, in words."""
    info, out = hub.info, []
    world = dressed_world(hub, targets)
    kept = hub.kept_open()
    switches = spec.get("SwitchesFrom")
    for t in targets:
        out += t.cv.problems + ck.child_problems(t.cv, hub.roots)
        out += ck.ground_problems(t.cv, hub.roots)
        turns = hk.TURNS[t.lot.facing] if t.lot else 0
        seen = set()
        layer = t.layer()
        for c, b in sorted(layer.items()):
            over = (c[0], c[1] + 1, c[2])
            left = t.now.get(over)
            if left and over not in layer and only_grounded(info, left[0]) and not t.solid_under(over):
                out.append("%s: the %s at %s is left with no ground under it" % (t.key, left[0], over))
            if b is None or c[1] < 1:
                continue
            name, rot = b
            cells = [c] + [tuple(c[i] + d[i] for i in range(3)) for d in info.get(name).fillers(rot)]
            what = "%s: %s at %s" % (t.key, name, c)
            for cell in cells:
                why = kept.get(t.world(cell))
                if why and (name, why) not in seen:
                    seen.add((name, why))
                    out.append("%s stands %s" % (what, why))
            if hk.container(info, name):
                out.append("%s is a container, which the hub's painter writes as air: stand it as a prop" % what)
            if switches is not None and support.use(info, name) in ("switch", "use") and c[1] < switches:
                out.append("%s can be switched off by hand below row %d" % (what, switches))
            own = c in t.by and t.cv.cells[c][:2] == b    # else a spawned prefab paints it (ck.child_problems)
            if own and not (of_a_tree(name) and t.by[c][0] in ("Tree", "Prefab")):
                why = unheld(t, c, name, rot)
                if why:
                    out.append("%s %s" % (what, why))
        for what, _, ties in t.hung:
            held = [c for c in ties if t.holds(c)]
            if what.startswith("the line"):
                if len(held) < len(ties):
                    out.append("%s: %s has nothing at %s" % (t.key, what, "one of its ends" if held else "its ends"))
            elif len(held) <= len(ties) * ON_FACE:
                out.append("%s: %s has %s behind it, and most of a ring lies on what it hangs on" % (
                    t.key, what, "nothing" if not held else "only %d of its %d cells" % (len(held), len(ties))))
        if t.on in files:
            did, d = files[t.on]
            out += hk.anchor_problems(did, d, stand_in(t))
    out += prop_problems(hub, server, files, targets, world, kept)
    out += light_problems(hub, targets)
    missing, notes = gameids.problems([t.cv for t in targets], [bh.RESOURCES, server], hublots.TEMPLATE, HERE)
    for note in notes:
        print(note)
    return out + missing


def unheld(t, c, name, rot):
    """Why nothing holds the block the dressing put at `c`, or None: a hanging one needs what is behind it, a run or a
    cloth the thing it is fixed to, a tree's own tip and foot what is under them, and any other solid ground."""
    kind, front = t.by[c]
    side = next(s for s, r in ck.FRONT.items() if r == rot & 3) if hangs(t.info, name) else front
    behind = (c[0] - VECTOR[side][0], c[1], c[2] - VECTOR[side][1])
    under = (c[0], c[1] - 1, c[2])
    if kind == "Line" or kind == "Wreath" and not hangs(t.info, name):
        return None         # held as a whole: Target.hung
    if kind == "Edge":
        return None if t.holds((c[0], c[1] + 1, c[2])) else "hangs under nothing"
    if hangs(t.info, name):
        return None if reaches(t.info, t.now.get(behind), side) else "hangs on nothing"
    if kind in ("Run", "Drape") and not needs_ground(t.info, name):
        fixed = [a for a in (behind, under, (c[0], c[1] + 1, c[2])) if a not in t.by and not t.free(a)]
        return None if fixed else "is fixed to nothing"
    if kind in ("Tree", "Prefab") and clings(t.info, name) and any(
            "Leaves" in t.now.get((c[0] + dx, c[1], c[2] + dz), ("",))[0] for dx, dz in VECTOR.values()):
        return None
    if kind == "Tree" and needs_above(t.info, name):
        over = t.now.get((c[0], c[1] + 1, c[2]))
        return None if over and support.kind(t.info, over[0]).supporting else "hangs from nothing"
    if kind in ("Tree", "Prefab") and not needs_ground(t.info, name):
        return None if under in t.now else "has nothing under it"
    return None if t.solid_under(c) else "has no ground under it"


def stand_in(t):
    """A canvas holding the target as it stands dressed, for hubkit's own spot check."""
    cv = ck.Canvas(t.info, 0, t.key, STAMP, below=t.cv.below + 8, above=t.cv.above + 20,
                   bounds=(t.cv.x0, t.cv.z0, t.cv.x1, t.cv.z1))
    cv.cells = {c: (n, r, 0) for c, (n, r) in t.now.items()}
    cv.fillers = t.fillers
    return cv


def kept_open(hub):
    """{world cell: why a dressing may not stand there}."""
    out = {}

    def keep(x, y, z, why):
        out.setdefault((x, y, z), why)

    for name, (x, y, z), side in hub.spots():
        fx, fz = VECTOR[side]
        near = {(x + dx, z + dz) for dx in (-1, 0, 1) for dz in (-1, 0, 1)}
        near |= {(x + fx * i, z + fz * i) for i in range(1, BEFORE + 1)}
        for cx, cz in near:
            for cy in range(y, y + 3):
                keep(cx, cy, cz, "on, over or before %s" % name)
        if name.endswith(" Arrival"):
            for dx in range(-BY_ARRIVAL, BY_ARRIVAL + 1):
                for dz in range(-BY_ARRIVAL, BY_ARRIVAL + 1):
                    for cy in range(1, HEAD + 1):
                        keep(x + dx, cy, z + dz, "by the arrival below head height")
    world = hub.world()
    for (x, y, z), (name, rot) in world.items():
        if support.use(hub.info, name) != "use" or hk.container(hub.info, name):    # a container is painted as air
            continue
        for fx, fz in VECTOR.values():
            for i in range(1, BEFORE + 1):
                held = world.get((x + fx * i, y, z + fz * i))
                if held and hub.info.get(held[0]).opaque:
                    break
                for cy in range(max(1, y - 1), y + 2):
                    keep(x + fx * i, cy, z + fz * i, "before the %s at %s" % (name, (x, y, z)))
    for name, lo, hi in hub.ways():
        for x in range(lo[0], hi[0] + 1):
            for z in range(lo[2], hi[2] + 1):
                for y in range(1, RIDER + 1):
                    keep(x, y, z, "on the way %s, in the five rows over it" % name)
    return out


def props(server, files, hub, targets):
    """[(placement, item, world point, scale)] of every prop a placement of the pack stands at one of its dressings."""
    spots = {}
    for t in targets:
        if t.on in files:
            did, d = files[t.on]
            for name, x, y, z, _ in hk.spots(d):
                spots[(did, name)] = t.world((x, y, z))
    out = []
    for pid, row in sorted(hk.district_files(os.path.join(server, "ZiggfreedCommon", "NpcPlacements")).items()):
        custom = (row.get("Anchor") or {}).get("Custom") or {}
        params = custom.get("Params") or {}
        if custom.get("Provider") != gameids.AT_THE_HUB or params.get("District") not in [i for i, _ in files.values()]:
            continue
        spot = spots.get((params["District"], params.get("Anchor")))
        if spot is None:
            out.append((pid, None, params.get("Anchor"), 0))
            continue
        for prop in row.get("Props") or []:
            at = prop.get("Offset") or {}
            out.append((pid, prop["Item"], (spot[0] + 0.5 + at.get("X", 0), spot[1] + at.get("Y", 0),
                                            spot[2] + 0.5 + at.get("Z", 0)), float(prop.get("Scale", 1))))
    return out


def prop_problems(hub, server, files, targets, world, kept):
    out = []
    for pid, item, at, scale in props(server, files, hub, targets):
        if item is None:
            out.append("the placement %s stands on the spot %s, which its dressing has not" % (pid, at))
            continue
        foot = at[1] - 0.5 * scale
        cell = (int(math.floor(at[0])), int(math.floor(foot + 0.01)), int(math.floor(at[2])))
        what = "the placement %s's %s at %s" % (pid, item, tuple(round(v, 2) for v in at))
        if cell in kept:
            out.append("%s stands %s" % (what, kept[cell]))
        held, under = world.get(cell), world.get((cell[0], cell[1] - 1, cell[2]))
        ground = cell[1] + top_of(hub.info, held[0]) if held and not gives_way(hub.info, held[0]) else \
            cell[1] - 1 + top_of(hub.info, under[0]) if under else None
        if ground is None or abs(ground - foot) > 0.1:
            out.append("%s has its foot at %.2f, not on the ground there (%s)" % (what, foot, ground))
    return out


# ---------------------------------------------------------------------------------------------------------------
# Pictures


def pictures(hub, spec, targets, files, server, folder, png):
    """Before and after, from preview's shared cameras and the spec's own, and the whole hub from the south-east."""
    os.makedirs(folder, exist_ok=True)
    after = dressed_world(hub, targets)
    for _, item, at, scale in props(server, files, hub, targets):
        if item:    # in the cell its foot stands in, in place of any low snow there
            after[(math.floor(at[0]), math.floor(at[1] - 0.5 * scale + 0.01), math.floor(at[2]))] = (item, 0)
    views = [(n,) + v for n, v in preview.hub_views().items()]
    for v in spec.get("Views") or []:
        eye, yaw = (v["Eye"]["X"], v["Eye"]["Y"], v["Eye"]["Z"]), v.get("Yaw", 0)
        if v.get("On"):
            lot = hub.standing(v["On"])[0]
            x, y, z = to_world(eye, lot)
            eye, yaw = (x + 0.5, y, z + 0.5), yaw + 90 * hk.TURNS[lot.facing]
        views.append((v["Name"], v.get("Title", v["Name"]), eye, yaw, v.get("Pitch", 0), v.get("Fov", 70)))
    reach = hk.HUB.hi + bh.RING_WIDTH[1] + bh.OVERLOOK["out"] + 4
    land = preview.land_cells(hub.own_roots, hub.roots, bh.REACH)
    ring = {c: b for c, b in land.items() if max(abs(c[0]), abs(c[2])) <= reach}
    count = 0
    for when, cells in (("before", hub.world()), ("after", after)):
        faces = persp.Faces(hub.info, {**land, **cells})
        for i, (name, title, eye, yaw, pitch, fov) in enumerate(views):
            rgb = persp.render(faces, eye, yaw, pitch, fov=fov)
            persp.write_png(os.path.join(folder, "%s-%02d-%s.png" % (when, i + 2, name)), 1280, 720, rgb)
            count += 1
        scene = iso.Scene(hub.info)
        scene.cells.update(ring)
        scene.cells.update(cells)
        path = os.path.join(folder, "%s-01-hub-se.svg" % when)
        pio.write_text(path, scene.svg(view="SE", scale=3.2, title="The temple hub from the south-east, %s %s" % (
            when, spec["Season"])))
        if png and iso.png(path, path[:-4] + ".png"):
            os.remove(path)
        count += 1
    print("wrote %d pictures to %s" % (count, folder))


def main(argv=None):
    ap = argparse.ArgumentParser(description=__doc__.split("\n")[0])
    ap.add_argument("--spec", required=True)
    ap.add_argument("--out", required=True, help="the Server/Prefabs folder the dressing's prefabs go to")
    ap.add_argument("--check", action="store_true", help="write nothing; fail when a prefab differs from the spec")
    ap.add_argument("--previews", help="also draw before and after pictures into this folder")
    ap.add_argument("--png", action="store_true", help="with --previews, the picture from above as a PNG too")
    args = ap.parse_args(argv)
    try:
        return run(args)
    except ck.DrawError as e:
        print(str(e), file=sys.stderr)
        return 2


def run(args):
    out = os.path.abspath(args.out)
    server = os.path.dirname(out)
    spec = read_spec(args.spec)
    hub = Hub(server)
    files = dressings(server, spec["Season"])
    targets = draw(hub, spec, files)
    found = problems(hub, spec, targets, files, server)
    if found:
        raise ck.DrawError("\n".join(found))
    for t in targets:
        path = os.path.join(out, *t.key.split(".")) + pio.PREFAB_SUFFIX
        if args.check:
            ck.check_written(t.cv, path)
        else:
            print("%s %s (%d cells, %d prefabs spawned)" % ("wrote" if ck.write(t.cv, path) else "unchanged", t.key,
                                                            len(t.cv.cells), len(t.cv.children)))
    if args.check:
        print("CLEAN: %d dressing prefabs match %s" % (len(targets), os.path.basename(args.spec)))
    if args.previews:
        pictures(hub, spec, targets, files, server, args.previews, args.png)
    return 0


if __name__ == "__main__":
    sys.exit(main())
