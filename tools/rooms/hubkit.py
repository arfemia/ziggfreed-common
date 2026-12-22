"""A canvas for script-built hub districts: draw blocks into a lot-sized grid, then write the prefab the hub paints.

Standard library only; run every tool here with `python -I`. `build_hub.py` draws CommonLib's own districts with it;
a consumer's district script imports it the same way.

- Cells are anchor-relative, as the hub reads a district prefab: the anchor is the lot's centre on the floor's own
  layer (Y 0), a player walks Y 1, and the front faces North (-Z). A lot of span S holds X and Z from -S/2 to S/2 - 1;
  the canvas refuses a cell outside it, so a district never writes onto a street or a neighbour.
- `put` writes one block; a multi-cell block (a painting, a pad, a statue) also writes the filler cells its hitbox
  reaches (blockinfo.Block.fillers), since the hub's painter writes a prefab's stored cells and rebuilds no filler. A
  filler landing on a cell already drawn is refused, so two props never overlap.
- `facing` turns a block's front toward a compass side, and `put` refuses a turn the block's own VariantRotation does
  not offer (a Wall block such as the game's map panel turns only a quarter, a None block not at all). A block's front faces South (+Z) unturned (a painting hangs on
  the wall to its north and shows its picture south, Painting_4x2's box): one turn is the engine's yaw step (Rotation
  Ninety, (x, z) -> (z, -x)), which sends that front East.
- `write` keeps build_room.py's guard: a prefab is replaced only while it carries its script's stamp (the Canvas's
  `stamp`, build_hub.py's unless a consumer's script names its own) and still hashes to it, so a prefab saved from the
  game's editor or edited by hand is never overwritten.
- `spot_problems` checks a district file's Anchors over the canvas its Prefab names: every spot inside the lot, on
  ground, with two cells of headroom, and no Floor of the district's own but the hub's street block.
- `spawn` places a whole prefab (the game's own, or any pack's) by name: a `Prefab_Spawner_Block` cell, vanilla's own
  child-prefab marker, which the hub's painter expands where it stands (the child's anchor on the cell, turned with it,
  the marker cell itself left air), so a vanilla tree or lamp post costs one cell here. `expanded` draws the children
  for the pictures from the prefab folders it is given, and `child_problems` names a child no folder ships.
- `mark` names what a builder drew, so a dressing (dress_hub.py) finds it again: a planter, a gate, a lamp. Marks draw
  nothing and are written beside the builder (`put_marks`, spots/<prefab>.json), its `--check` comparing them as it
  compares its prefabs. A mark's name is a contract with every season's spec: move the thing freely, rename it never.
- A canvas built with `bounds` covers any rectangle instead of a lot (the hub's surroundings), and one built with
  `compact` writes its prefab a block a line, for the big generated ones.
"""
import hashlib
import json
import os
import sys
import zlib

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

import hublots  # noqa: E402
import prefabio as pio  # noqa: E402

STAMP_KEY = "zcGeneratedBy"
STAMP_VALUE = "tools/rooms/build_hub.py"
HASH_KEY = "zcHash"
HAND_BUILT_KEY = "zcHandBuilt"
FRONT = {"S": 0, "E": 1, "N": 2, "W": 3}
WAY = "Way_"    # a mark whose name starts so is ground players walk: a dressing leaves it open
SPAWNER = "Prefab_Spawner_Block"


class DrawError(Exception):
    pass


def facing(front):
    """The rotation index that turns a block's front toward `front` (S, E, N or W)."""
    return FRONT[front]


class Canvas:
    def __init__(self, info, span, name, below=4, above=48, stamp=STAMP_VALUE, bounds=None, compact=False):
        self.info = info
        self.span = span
        self.name = name
        self.stamp = stamp
        self.lo = -(span // 2)
        self.hi = span - span // 2 - 1
        # The rectangle the canvas holds, (x0, z0, x1, z1): the lot, unless `bounds` names another.
        self.x0, self.z0, self.x1, self.z1 = bounds if bounds else (self.lo, self.lo, self.hi, self.hi)
        self.below = below
        self.above = above
        self.compact = compact
        self.cells = {}
        self.fillers = set()
        self.children = {}
        self.marks = {}
        self.problems = []

    # ---------------------------------------------------------------------------------------------------------
    # Drawing

    def inside(self, x, y, z):
        return self.x0 <= x <= self.x1 and self.z0 <= z <= self.z1 and -self.below <= y <= self.above

    def put(self, x, y, z, block, rotation=0, over=True):
        """Write `block` at (x, y, z), with its fillers. `over` False leaves a cell already drawn alone."""
        if not self.inside(x, y, z):
            raise DrawError("%s: %s at %s lies outside the lot" % (self.name, block, (x, y, z)))
        if (x, y, z) in self.fillers:
            raise DrawError("%s: %s at %s lands on another block's filler" % (self.name, block, (x, y, z)))
        if not over and (x, y, z) in self.cells:
            return False
        self.children.pop((x, y, z), None)
        if block != "Empty" and not self.info.exists(block):
            self.problems.append("%s at %s is no block any loaded root ships" % (block, (x, y, z)))
        if block != "Empty" and rotation & 3:
            turns = self.info.get(block).variant_rotation
            if turns not in ("NESW", "UpDownNESW") and not (turns == "Wall" and rotation & 3 == 1):
                raise DrawError("%s: %s at %s is turned %d, which its VariantRotation %s does not allow" % (
                    self.name, block, (x, y, z), rotation & 3, turns))
        extra = self.info.get(block).fillers(rotation) if block != "Empty" else []
        for dx, dy, dz in extra:
            c = (x + dx, y + dy, z + dz)
            if not self.inside(*c):
                raise DrawError("%s: %s at %s reaches %s, outside the lot" % (self.name, block, (x, y, z), c))
            if c in self.cells and self.cells[c][0] != "Empty":
                raise DrawError("%s: %s at %s reaches %s, which holds %s" % (self.name, block, (x, y, z), c,
                                                                             self.cells[c][0]))
        self.cells[(x, y, z)] = (block, rotation, 0)
        for dx, dy, dz in extra:
            c = (x + dx, y + dy, z + dz)
            self.cells[c] = (block, rotation, pio.pack_filler(dx, dy, dz))
            self.fillers.add(c)
        return True

    def clear(self, x, y, z):
        """Air at (x, y, z): written as Empty, so the cell is carved even over the lot's floor."""
        self.children.pop((x, y, z), None)
        self.cells[(x, y, z)] = ("Empty", 0, 0)

    def spawn(self, x, y, z, key, turns=0, over=True):
        """The prefab `key` (dot form, as Server/Prefabs/ names it: `Orbis.Trees.Oak.Stage_5.Oak_Stage5_001`, or a
        pool `Folder.*`) painted with its anchor on (x, y, z), turned `turns` steps the engine's way: one marker cell
        here. Which of the prefab's rows is its ground differs from piece to piece, so a piece that stands on a floor
        goes through build_hub.stand, which asks `ground_row`. Its blocks land wherever it reaches, over what this canvas drew there, clipped only by the piece
        the hub paints this canvas as (a lot's box, the surroundings' reach)."""
        if not self.inside(x, y, z):
            raise DrawError("%s: the prefab %s at %s lies outside the lot" % (self.name, key, (x, y, z)))
        if (x, y, z) in self.fillers:
            raise DrawError("%s: the prefab %s at %s lands on another block's filler" % (self.name, key, (x, y, z)))
        if not over and (x, y, z) in self.cells:
            return False
        self.cells[(x, y, z)] = (SPAWNER, turns & 3, 0)
        self.children[(x, y, z)] = (key, turns & 3)
        return True

    def mark(self, name, cell, front, box):
        """Name what was drawn at `cell` for a dressing to use: `front` the compass side (N, E, S, W) it is seen from,
        `box` its two corners, cut here to the canvas's own rectangle."""
        if name in self.marks:
            raise DrawError("%s: two marks are named %s" % (self.name, name))
        self.marks[name] = mark_row(name, cell, front, box, (self.x0, self.z0, self.x1, self.z1))

    def fill(self, x0, y0, z0, x1, y1, z1, block, rotation=0, over=True):
        """Every cell of the box, `block` a block id or a function (x, y, z) -> block id or None (skip)."""
        for y in range(min(y0, y1), max(y0, y1) + 1):
            for z in range(min(z0, z1), max(z0, z1) + 1):
                for x in range(min(x0, x1), max(x0, x1) + 1):
                    b = block(x, y, z) if callable(block) else block
                    if b:
                        self.put(x, y, z, b, rotation, over)

    def get(self, x, y, z):
        c = self.cells.get((x, y, z))
        return None if c is None else c[0]

    # ---------------------------------------------------------------------------------------------------------
    # Output

    def blocks(self):
        """The cells as preview scenes read them: {(x, y, z): (name, rotation)} with fillers left out, and each
        spawned prefab as its marker cell (`expanded` draws the prefab instead)."""
        return {c: (n, r) for c, (n, r, f) in self.cells.items() if not f and n != "Empty"}

    def expanded(self, prefab_roots, clip=True):
        """`blocks` with every spawned prefab drawn as the painter writes it (its own children too, to the painter's
        depth), read from the first of `prefab_roots` (Server/Prefabs folders) that ships it; a pool draws its first
        file. With `clip`, a child's cells outside the canvas's rectangle are left out, as a lot's box cuts them."""
        return {c: b for c, b in self.layer(prefab_roots, clip).items() if b is not None}

    def layer(self, prefab_roots, clip=True):
        """`expanded` with each cell the canvas carves kept, as None: what it does to the blocks already standing where
        it is painted, a dressing's to the district it dresses."""
        out = {c: None if n == "Empty" else (n, r) for c, (n, r, f) in self.cells.items() if not f}
        for cell in self.children:
            out[cell] = None
        for cell, (key, turns) in sorted(self.children.items()):
            for c, b in child_cells(prefab_roots, key, cell, turns).items():
                if clip and not (self.x0 <= c[0] <= self.x1 and self.z0 <= c[2] <= self.z1):
                    continue
                out[c] = b
        return out

    def doc(self):
        entries = []
        for cell, (name, rot, filler) in self.cells.items():
            e = {"name": name}
            if rot:
                e["rotation"] = rot
            if filler:
                e["filler"] = filler
            if cell in self.children:
                e["components"] = {"Components": {"PrefabSpawner": {
                    "PrefabPath": self.children[cell][0], "FitHeightmap": False, "InheritSeed": True,
                    "InheritHeightCondition": True}}}
            entries.append((cell, e))
        doc = pio.prefab_doc((0, 0, 0), entries)
        doc[STAMP_KEY] = self.stamp
        doc["zcDistrict"] = self.name
        doc[HASH_KEY] = content_hash(doc)
        return doc


def mark_row(name, cell, front, box, rect):
    """One mark as its file holds it, its box's corners in order and cut to the rectangle `rect` (x0, z0, x1, z1)."""
    if front not in FRONT:
        raise DrawError("the mark %s faces %s, not N, E, S or W" % (name, front))
    lo = [min(a, b) for a, b in zip(*box)]
    hi = [max(a, b) for a, b in zip(*box)]
    lo[0], lo[2] = max(lo[0], rect[0]), max(lo[2], rect[1])
    hi[0], hi[2] = min(hi[0], rect[2]), min(hi[2], rect[3])
    if lo[0] > hi[0] or lo[2] > hi[2]:
        raise DrawError("the mark %s lies outside its canvas" % name)
    return {"Cell": pio.xyz_dict(cell), "Front": front, "Min": pio.xyz_dict(lo), "Max": pio.xyz_dict(hi)}


def put_marks(folder, name, prefab_key, marks, write=True):
    """Write the marks of the prefab `prefab_key` to `folder`/<name>.json, one mark a line, or without `write` stop when
    the file there says anything else. Returns whether the file changed."""
    path = os.path.join(folder, name + ".json")
    doc = {"Prefab": prefab_key, "Marks": marks}
    if not write:
        if not os.path.isfile(path) or pio.load_json(path) != doc:
            raise DrawError("%s is not what this script marks: run it without --check to write it" % path)
        return False
    rows = ["    %s: %s" % (json.dumps(k), json.dumps(marks[k])) for k in sorted(marks)]
    return pio.write_text(path, '{\n  "Prefab": %s,\n  "Marks": {\n%s\n  }\n}\n' % (
        json.dumps(prefab_key), ",\n".join(rows)))


MAX_CHILD_DEPTH = 10
_CHILD_CACHE = {}


def child_prefab(prefab_roots, key):
    """The prefab `key` names, from the first root that ships it (a pool: its first file), or None."""
    for root in prefab_roots:
        files = pio.pool_files(root, key)
        if files:
            if files[0] not in _CHILD_CACHE:
                _CHILD_CACHE[files[0]] = pio.load_prefab(files[0])
            return _CHILD_CACHE[files[0]]
    return None


_CELLS_CACHE = {}


def child_cells(prefab_roots, key, at, turns, depth=1):
    """{(x, y, z): (name, rotation) or None for a carved cell} of the prefab `key` spawned at `at` turned `turns`, its
    own spawned children drawn in turn (RoomPainter's expansion, for the pictures)."""
    ax, ay, az = at
    return {(c[0] + ax, c[1] + ay, c[2] + az): b for c, b in _child_cells(prefab_roots, key, turns & 3, depth).items()}


def _child_cells(prefab_roots, key, turns, depth):
    """`child_cells` from the anchor, kept per prefab and turn."""
    memo = (tuple(prefab_roots), key, turns, depth)
    if memo in _CELLS_CACHE:
        return _CELLS_CACHE[memo]
    out = {}
    p = child_prefab(prefab_roots, key)
    if p is None or depth > MAX_CHILD_DEPTH:
        return out
    nested = []
    for c, b in p.blocks.items():
        if b.get("filler"):
            continue
        x, z = pio.rotate_xz(c[0], c[2], turns)
        cell = (x, c[1], z)
        name = b.get("name")
        rot = int(b.get("rotation", 0))
        spawner = ((b.get("components") or {}).get("Components") or {}).get("PrefabSpawner")
        if spawner and spawner.get("PrefabPath"):
            nested.append((cell, spawner["PrefabPath"], (turns + (rot & 3)) % 4))
            out[cell] = None
            continue
        out[cell] = None if name == pio.EMPTY_BLOCK else (name, (rot & ~3) | (((rot & 3) + turns) % 4))
    for cell, child, t in nested:
        out.update(child_cells(prefab_roots, child, cell, t, depth + 1))
    _CELLS_CACHE[memo] = out
    return out


def child_problems(canvas, prefab_roots):
    """Each prefab `canvas` spawns that no root ships (gameids asks the installed game itself), and each that lands on a
    block the canvas drew above the ground it stands in (its marker's row), so a vanilla tree or lamp post never eats a
    sign, a seat or a wall."""
    out = []
    for cell, (key, turns) in sorted(canvas.children.items()):
        if child_prefab(prefab_roots, key) is None:
            out.append("%s: the prefab %s at %s is shipped by no prefab folder" % (canvas.name, key, cell))
            continue
        hit = sorted(c for c, b in child_cells(prefab_roots, key, cell, turns).items()
                     if b is not None and c[1] > cell[1] and c in canvas.cells and canvas.cells[c][0] != "Empty"
                     and c not in canvas.children and not natural_ground(canvas.cells[c][0]))
        if hit:
            out.append("%s: the prefab %s at %s lands on %d drawn block(s), first %s at %s" % (
                canvas.name, key, cell, len(hit), canvas.cells[hit[0]][0], hit[0]))
    return out


def natural_ground(name):
    """Is `name` bare ground (soil, turf, moss or raw rock, no brick, cobble or crystal), which a spawned prefab may
    grow into: a boulder into a hillside, the game's hanging rock into a cliff?"""
    if name.startswith("Soil_") or name.startswith("Plant_Moss_Block"):
        return True
    return name.startswith("Rock_") and not any(w in name for w in ("Brick", "Cobble", "Crystal", "Ledge", "_Half"))


def child_bounds(prefab_roots, key, turns=0):
    """((x0, y0, z0), (x1, y1, z1)) of the cells the prefab `key` paints turned `turns`, from its anchor, or None."""
    memo = (tuple(prefab_roots), key, turns & 3)
    if memo not in _BOUNDS_CACHE:
        cells = [c for c, b in _child_cells(prefab_roots, key, turns & 3, 1).items() if b is not None]
        _BOUNDS_CACHE[memo] = None if not cells else (
            tuple(min(c[i] for c in cells) for i in range(3)), tuple(max(c[i] for c in cells) for i in range(3)))
    return _BOUNDS_CACHE[memo]


_BOUNDS_CACHE = {}


def covered(cells, row):
    """How many columns the blocks of `row` cover or close in all round: a paved disc and a closed ring of walls count
    whole, a ring with a doorway only its blocks."""
    held = {(x, z) for x, y, z in cells if y == row}
    if not held:
        return 0
    x0, x1 = min(x for x, _ in held) - 1, max(x for x, _ in held) + 1
    z0, z1 = min(z for _, z in held) - 1, max(z for _, z in held) + 1
    outside, todo = {(x0, z0)}, [(x0, z0)]
    while todo:
        x, z = todo.pop()
        for c in ((x + 1, z), (x - 1, z), (x, z + 1), (x, z - 1)):
            if x0 <= c[0] <= x1 and z0 <= c[1] <= z1 and c not in held and c not in outside:
                outside.add(c)
                todo.append(c)
    return (x1 - x0 + 1) * (z1 - z0 + 1) - len(outside)


def ground_row(prefab_roots, key):
    """The row of the prefab `key`, from its anchor, that lies level with the ground it is made to stand in, read from
    its blocks: the row its anchor's trunk is rooted in; else the highest row up to the anchor's that still covers its
    footing (two thirds of its widest row there: a stall's own path, a fountain's paving, a house's wall below its
    doorway); and the row under its lowest for a piece that brings neither soil nor stone there (a cart)."""
    cells = {c: b[0] for c, b in _child_cells(prefab_roots, key, 0, 1).items()
             if b is not None and not b[0].startswith("Plant_")}
    if not cells:
        return 0
    if "_Trunk" in cells.get((0, 0, 0), ""):
        return 0
    low = min(c[1] for c in cells)
    if not any(name.startswith(("Soil_", "Rock_")) for c, name in cells.items() if c[1] == low):
        return low - 1
    spread = {row: covered(cells, row) for row in range(low, 1)}
    return max((row for row, n in spread.items() if n * 3 >= max(spread.values()) * 2), default=0)


def free_row_over(prefab_roots, key):
    """The first row over the anchor of the prefab `key` in which its anchor's own column holds nothing of it."""
    p = child_prefab(prefab_roots, key)
    held = {c[1] for c in p.blocks if (c[0], c[2]) == (0, 0)}
    held |= {c[1] for c in _child_cells(prefab_roots, key, 0, 1) if (c[0], c[2]) == (0, 0)}
    return next(row for row in range(1, max(held | {0}) + 2) if row not in held)


def forget_prefabs():
    """Drop what was read of the prefab files, for a script that has just written one of them."""
    for cache in (_CHILD_CACHE, _CELLS_CACHE, _BOUNDS_CACHE):
        cache.clear()


def ground_problems(canvas, prefab_roots, floor=0):
    """Each prefab `canvas` spawns whose own ground does not lie in the row `floor`, so it stands sunk or floating, and
    each whose marker takes a block out of that row and puts none back, which leaves a pit. A prefab of air alone (what
    build_hub.stand clears a piece's loose path with) has no ground. For a canvas with one floor: a lot, the streets."""
    out = []
    for cell, (key, turns) in sorted(canvas.children.items()):
        if child_bounds(prefab_roots, key, turns) is None:
            continue
        row = cell[1] + ground_row(prefab_roots, key)
        if row != floor:
            out.append("%s: the prefab %s at %s has its ground in row %d, not in the floor's row %d: place it with "
                       "build_hub.stand" % (canvas.name, key, cell, row, floor))
        elif cell[1] == floor and child_cells(prefab_roots, key, cell, turns).get(cell) is None:
            out.append("%s: the prefab %s at %s leaves a pit in the floor under its marker" % (canvas.name, key, cell))
    return out


# The hub's map, read from HubLots.java (hublots.py): nothing below is a copy to keep in step.
HUB = hublots.load()
FLOOR_Y, PITCH, STREET, SPANS = HUB.FLOOR_Y, HUB.PITCH, HUB.STREET, HUB.spans


def lots():
    """The hub's fixed lots, the Concourse first (hublots.Lot)."""
    return list(HUB.lots)


TURNS = {"North": 0, "West": 1, "South": 2, "East": 3}


def pick(options, salt):
    """A stable weighted pick per cell: `options` [(block, weight), ...] read the same way on every run."""
    total = sum(w for _, w in options)

    def chooser(x, y, z):
        h = zlib.crc32(("%s|%d,%d,%d" % (salt, x, y, z)).encode("utf-8")) % total
        for block, w in options:
            h -= w
            if h < 0:
                return block
        return options[-1][0]
    return chooser


def content_hash(doc):
    body = {k: doc.get(k) for k in ("anchorX", "anchorY", "anchorZ", "blocks", "fluids", "entities")}
    return hashlib.sha1(pio.dumps(body).encode("utf-8")).hexdigest()


def may_overwrite(path, stamp=STAMP_VALUE):
    """None when the prefab may be (re)written by the script stamping `stamp`, else why not."""
    if not os.path.isfile(path):
        return None
    try:
        doc = pio.load_json(path)
    except ValueError:
        return "it does not parse, so it was not written by this tool"
    if doc.get(HAND_BUILT_KEY):
        return "it is marked hand-built (%s)" % HAND_BUILT_KEY
    if doc.get(STAMP_KEY) != stamp:
        return "it carries no %s stamp of %s, so it was built or saved by hand" % (STAMP_KEY, stamp)
    if doc.get(HASH_KEY) != content_hash(doc):
        return "its blocks changed since this tool wrote it"
    return None


def write(canvas, path):
    why = may_overwrite(path, canvas.stamp)
    if why:
        raise DrawError("refusing to overwrite %s: %s" % (path, why))
    if canvas.compact:
        return pio.write_text(path, pio.dumps_compact(canvas.doc()))
    return pio.write_json(path, canvas.doc())


def check_written(canvas, path):
    """Stops when the prefab at `path` is not what `canvas` draws: a script changed and never run, or a hand edit."""
    if not os.path.isfile(path) or may_overwrite(path, canvas.stamp) \
            or pio.load_json(path).get(HASH_KEY) != canvas.doc()[HASH_KEY]:
        raise DrawError("%s is not what this script draws: run it without --check to write it" % path)


# ---------------------------------------------------------------------------------------------------------------
# The spot check


def district_files(folder):
    """{id: district file} for every .json under `folder` (a HubDistricts folder), the filename its id."""
    out = {}
    for dirpath, dirnames, filenames in os.walk(folder):
        dirnames.sort()
        for fn in sorted(filenames):
            if fn.endswith(".json"):
                out[fn[:-5]] = pio.load_json(os.path.join(dirpath, fn))
    return out


def spots(district):
    """[(name, x, y, z, yaw)]: the district file's Anchors, which are the spots' one home; a builder reads its own
    file here and draws round them."""
    return [(a["Name"],) + tuple(int(a["At"].get(k, 0)) for k in "XYZ") + (int(a.get("Yaw", 0)),)
            for a in district.get("Anchors") or []]


def placement_problems(servers, districts):
    """Each character placement in the server folders that stands at the hub on a district or a spot no district file
    of `districts` has: a renamed spot would leave its character out of the hub without a word."""
    problems = []
    for server in servers:
        for pid, row in district_files(os.path.join(server, "ZiggfreedCommon", "NpcPlacements")).items():
            custom = ((row.get("Anchor") or {}).get("Custom") or {}) if isinstance(row, dict) else {}
            if custom.get("Provider") != "ziggfreedcommon:hub":
                continue
            params = custom.get("Params") or {}
            did, name = params.get("District"), params.get("Anchor")
            if did not in districts:
                problems.append("the placement %s stands on %s, which is no district file" % (pid, did))
            elif name not in [s[0] for s in spots(districts[did])]:
                problems.append("the placement %s stands on the spot %s, which %s has not" % (pid, name, did))
    return problems


def solid(canvas, name):
    """Does the block `name` fill its cell's full height somewhere (ground a character can stand on)?"""
    return any(b[1][1] >= 0.99 for b in canvas.info.get(name).boxes)


def spot_problems(districts, canvases, street, roots=()):
    """Problems with each district's Anchors over the canvas its Prefab.Base names (`canvases` keyed by that dot-form
    key, a pool `Folder.*` as the list of its canvases; a district whose base is not among them is skipped), and a Floor
    other than the hub's `street` block (one left out takes the hub's own)."""
    problems = []
    for did, district in sorted(districts.items()):
        prefab = district.get("Prefab") or {}
        found = canvases.get((prefab.get("Base") or "").strip())
        if found is None:
            continue
        if prefab.get("Floor") not in (None, street):
            problems.append("%s lays its streets in %s, not the hub's street block %s" % (did, prefab.get("Floor"),
                                                                                        street))
        for cv in found if isinstance(found, list) else [found]:
            problems.extend(anchor_problems(did, district, cv, roots))
    return problems


def anchor_problems(did, district, cv, roots=()):
    """Each of the district's Anchors that `cv`, with the prefabs it spawns from `roots` (Server/Prefabs folders)
    drawn in, leaves outside the lot, off the ground or blocked."""
    problems = []
    drawn = cv.expanded(roots) if roots and cv.children else {}
    for anchor in district.get("Anchors") or []:
        at = anchor.get("At") or {}
        x, y, z = int(at.get("X", 0)), int(at.get("Y", 0)), int(at.get("Z", 0))
        name = anchor.get("Name")
        if not cv.inside(x, y, z):
            problems.append("%s: spot %s at %s lies outside the lot" % (did, name, (x, y, z)))
            continue
        below = cv.get(x, y - 1, z)
        if not below or below == "Empty" or not solid(cv, below):
            problems.append("%s: spot %s at %s has no ground under it (%s)" % (did, name, (x, y, z), below))
        for dy in (0, 1):
            here = cv.get(x, y + dy, z) or drawn.get((x, y + dy, z), (None,))[0]
            if here and here != "Empty" or (x, y + dy, z) in cv.fillers:
                problems.append("%s: spot %s at %s is blocked by %s at Y %d" % (did, name, (x, y, z), here,
                                                                                y + dy))
    return problems
