"""Read and write Hytale `.prefab.json` files, and the Y-axis turn math every builder shares.

Standard library only; run every tool here with `python -I`. Nothing in this module touches the disk except
`load_json`, `load_lenient_json`, `load_prefab`, `pool_files` and `write_json`.

Coordinates are anchor-relative block cells: a prefab file stores absolute cells plus `anchorX/Y/Z`, and the engine
subtracts the anchor on load (BsonPrefabBufferDeserializer.java:86-91, the same for fluids at :135-140 and entity
positions at :249-250). A paste puts the anchor at the paste position.

A turn is one step of the engine's `PrefabRotation` (ROTATION_0, _90, _180, _270 are turns 0 to 3). One turn maps a
cell (x, z) to (z, -x) (PrefabRotation.java:151-186, RotationExecutor_90), and blocks, child offsets and footprints all
use that one executor (PrefabBuffer.java:637-638). Compass: North is -Z, South +Z, East +X, West -X
(Vector3iUtil.java:52-55,65-68), so one turn sends North to West, West to South, South to East and East to North.
"""
import json
import os
import re

FACINGS = ("North", "East", "South", "West")
FACING_VEC = {"North": (0, -1), "East": (1, 0), "South": (0, 1), "West": (-1, 0)}
OPPOSITE = {"North": "South", "South": "North", "East": "West", "West": "East"}
EMPTY_BLOCK = "Empty"
DECO = 15   # a cell's `support` for placed decoration (BlockPhysics.IS_DECO_VALUE): it never falls for want of support


# ---------------------------------------------------------------------------------------------------------------
# Turns


def rotate_xz(x, z, turns):
    """Turn a cell (x, z) about the anchor by `turns` engine steps (each (x, z) -> (z, -x))."""
    for _ in range(turns % 4):
        x, z = z, -x
    return x, z


def rotate_cell(cell, turns):
    """Turn an (x, y, z) cell about the anchor's vertical axis."""
    x, z = rotate_xz(cell[0], cell[2], turns)
    return (x, cell[1], z)


def rotate_facing(facing, turns):
    """The compass facing a door takes after `turns` engine steps."""
    vx, vz = rotate_xz(*FACING_VEC[facing], turns)
    for name, vec in FACING_VEC.items():
        if vec == (vx, vz):
            return name
    raise ValueError(facing)


def step(cell, facing, n=1):
    """The cell `n` steps from `cell` along `facing`."""
    vx, vz = FACING_VEC[facing]
    return (cell[0] + vx * n, cell[1], cell[2] + vz * n)


def rotate_box(box_min, box_max, turns):
    """The axis-aligned box a turned box covers, as (min, max)."""
    a = rotate_cell(box_min, turns)
    b = rotate_cell(box_max, turns)
    return ((min(a[0], b[0]), min(a[1], b[1]), min(a[2], b[2])),
            (max(a[0], b[0]), max(a[1], b[1]), max(a[2], b[2])))


def rotate_door(door, turns):
    """Turn a door dict ({At: {X, Y, Z}, Facing, Kind}) about the anchor; Kind is kept."""
    at = rotate_cell(xyz_tuple(door["At"]), turns)
    out = dict(door)
    out["At"] = xyz_dict(at)
    out["Facing"] = rotate_facing(door["Facing"], turns)
    return out


def turns_from_rotation(value):
    """Engine rotation text or number (0, "90", "ROTATION_180", ...) as turns 0 to 3 (PrefabRotation.valueOfExtended)."""
    text = str(value).strip()
    if text.startswith("ROTATION_"):
        text = text[len("ROTATION_"):]
    degrees = int(float(text))
    if degrees % 90 != 0:
        raise ValueError("rotation is not a multiple of 90: %r" % (value,))
    return (degrees // 90) % 4


def xyz_dict(cell):
    return {"X": int(cell[0]), "Y": int(cell[1]), "Z": int(cell[2])}


def xyz_tuple(d):
    return (int(d["X"]), int(d["Y"]), int(d["Z"]))


# ---------------------------------------------------------------------------------------------------------------
# Prefab files


class Prefab:
    """A loaded prefab with anchor-relative cells: `blocks` maps (x, y, z) to the block entry (its `name` and any
    `rotation`, `support`, `filler`, `components`), `fluids` likewise, `entities` keeps the raw entity documents."""

    def __init__(self, path, doc):
        self.path = path
        self.doc = doc
        self.anchor = (int(doc.get("anchorX", 0)), int(doc.get("anchorY", 0)), int(doc.get("anchorZ", 0)))
        ax, ay, az = self.anchor
        self.blocks = {}
        for b in doc.get("blocks") or []:
            self.blocks[(int(b["x"]) - ax, int(b["y"]) - ay, int(b["z"]) - az)] = b
        self.fluids = {}
        for f in doc.get("fluids") or []:
            self.fluids[(int(f["x"]) - ax, int(f["y"]) - ay, int(f["z"]) - az)] = f
        self.entities = list(doc.get("entities") or [])

    def bounds(self):
        """(min, max) over every block and fluid cell, anchor-relative, or None for an empty prefab."""
        cells = list(self.blocks) + list(self.fluids)
        if not cells:
            return None
        return ((min(c[0] for c in cells), min(c[1] for c in cells), min(c[2] for c in cells)),
                (max(c[0] for c in cells), max(c[1] for c in cells), max(c[2] for c in cells)))

    def is_empty(self):
        return not self.blocks and not self.fluids and not self.entities

    def name_at(self, cell):
        b = self.blocks.get(cell)
        return None if b is None else b.get("name")

    def solid_at(self, cell):
        """True when a block other than Empty stands at the cell."""
        n = self.name_at(cell)
        return n is not None and n != EMPTY_BLOCK


BLOCKING_PREFIXES = ("Rock_", "Soil_", "Wood_", "Ore_")
OPENING_REACH = 16


def lateral_axis(facing):
    """The axis (0 for X, 2 for Z) a doorway facing `facing` runs across."""
    return 0 if facing in ("North", "South") else 2


def doorway_cells(variant, at, facing):
    """The open cells of a doorway in its face plane (the plane through At, across the facing), flooded from the cell
    over At, as ({(sideways step, rise above At)}, whether the flood reached OPENING_REACH). Sideways steps run along
    the facing's lateral axis. A cell is open when the variant lists it as Empty or as a block that is not rock, soil,
    wood or ore (a door, bars, a rug, rubble); an unlisted cell is the rock vanilla digs the piece into (Fill at paint
    time), so it closes the opening. None when the cell over At is closed."""
    lateral = lateral_axis(facing)

    def is_open(w, dy):
        c = list(at)
        c[lateral] += w
        c[1] += dy
        b = variant.blocks.get(tuple(c))
        if b is None:
            return False
        name = b.get("name") or ""
        return name == EMPTY_BLOCK or not name.startswith(BLOCKING_PREFIXES)

    if not is_open(0, 1):
        return None
    seen = {(0, 1)}
    todo = [(0, 1)]
    reached = False
    while todo:
        w, dy = todo.pop()
        for nw, ndy in ((w + 1, dy), (w - 1, dy), (w, dy + 1), (w, dy - 1)):
            if (nw, ndy) in seen or ndy < 1:
                continue
            if abs(nw) > OPENING_REACH or ndy > OPENING_REACH:
                reached = True
                continue
            if is_open(nw, ndy):
                seen.add((nw, ndy))
                todo.append((nw, ndy))
    return seen, reached


def doorway_world_cells(at, facing, steps):
    """The anchor-relative cells of doorway steps ((sideways step, rise) pairs from doorway_cells)."""
    lateral = lateral_axis(facing)
    out = []
    for w, dy in sorted(steps):
        c = list(at)
        c[lateral] += w
        c[1] += dy
        out.append(tuple(c))
    return out


def load_json(path):
    with open(path, "r", encoding="utf-8-sig") as f:
        return json.load(f)


def load_prefab(path):
    return Prefab(path, load_json(path))


def union_bounds(boxes):
    boxes = [b for b in boxes if b is not None]
    if not boxes:
        return None
    return ((min(b[0][0] for b in boxes), min(b[0][1] for b in boxes), min(b[0][2] for b in boxes)),
            (max(b[1][0] for b in boxes), max(b[1][1] for b in boxes), max(b[1][2] for b in boxes)))


PREFAB_SUFFIX = ".prefab.json"


def pool_files(prefabs_root, pool):
    """The `.prefab.json` files an engine prefab name resolves to, sorted by their path under `prefabs_root`.

    `A.B.*` is every prefab under folder A/B, subfolders included (PrefabLoader.java:52-90 walks the tree with no depth
    limit); a name without `.*` is the one file A/B.prefab.json (PrefabLoader.java:34-48)."""
    if pool.endswith(".*"):
        folder = os.path.join(prefabs_root, *pool[:-2].split("."))
        found = []
        if os.path.isdir(folder):
            for dirpath, dirnames, filenames in os.walk(folder):
                dirnames.sort()
                for name in filenames:
                    if name.endswith(PREFAB_SUFFIX):
                        full = os.path.join(dirpath, name)
                        found.append((os.path.relpath(full, prefabs_root).replace(os.sep, "/"), full))
        return [full for _, full in sorted(found)]
    single = os.path.join(prefabs_root, *pool.split(".")) + PREFAB_SUFFIX
    return [single] if os.path.isfile(single) else []


# ---------------------------------------------------------------------------------------------------------------
# Lenient worldgen JSON (node graphs are read by Gson in lenient mode: // and /* */ comments, trailing commas, a BOM)


def strip_lenient(text):
    """Remove comments and trailing commas outside strings, so the strict parser reads a lenient Gson file."""
    out = []
    i, n = 0, len(text)
    in_string = False
    while i < n:
        c = text[i]
        if in_string:
            out.append(c)
            if c == "\\" and i + 1 < n:
                out.append(text[i + 1])
                i += 2
                continue
            if c == '"':
                in_string = False
            i += 1
            continue
        if c == '"':
            in_string = True
            out.append(c)
            i += 1
        elif text.startswith("//", i):
            j = text.find("\n", i)
            i = n if j < 0 else j
        elif text.startswith("/*", i):
            j = text.find("*/", i + 2)
            i = n if j < 0 else j + 2
        elif c == "#":
            j = text.find("\n", i)
            i = n if j < 0 else j
        else:
            out.append(c)
            i += 1
    cleaned = "".join(out)
    return re.sub(r",(\s*[}\]])", r"\1", cleaned)


def load_lenient_json(path):
    with open(path, "r", encoding="utf-8-sig") as f:
        return json.loads(strip_lenient(f.read()))


# ---------------------------------------------------------------------------------------------------------------
# Deterministic output


def dumps(obj):
    """Sorted keys, two-space indent, UTF-8 text, one trailing newline: a re-run on the same input gives the same bytes."""
    return json.dumps(obj, indent=2, sort_keys=True, ensure_ascii=False) + "\n"


def dumps_compact(obj):
    """`dumps` with each entry of a prefab's `blocks`, `fluids` and `entities` on one line of its own, keys sorted: the
    same document at under half the size, for a big generated prefab, and still one changed line per changed cell."""
    keys = sorted(obj)
    lines = ["{"]
    for i, k in enumerate(keys):
        comma = "," if i < len(keys) - 1 else ""
        v = obj[k]
        if k in ("blocks", "fluids", "entities") and isinstance(v, list) and v:
            lines.append("  %s: [" % json.dumps(k))
            for j, e in enumerate(v):
                lines.append("    " + json.dumps(e, sort_keys=True, separators=(",", ":"), ensure_ascii=False)
                             + ("," if j < len(v) - 1 else ""))
            lines.append("  ]" + comma)
        else:
            lines.append("  %s: %s%s" % (json.dumps(k), json.dumps(v, sort_keys=True, ensure_ascii=False), comma))
    lines.append("}")
    return "\n".join(lines) + "\n"


def write_text(path, text):
    """Write `text` with LF line endings, only when the text differs: an unchanged file keeps its timestamp, one a
    checkout turned to CRLF (core.autocrlf) included, so a rerun never leaves a file git reports for its line endings."""
    data = text.encode("utf-8")
    if os.path.isfile(path):
        with open(path, "rb") as f:
            if f.read().replace(b"\r\n", b"\n") == data:
                return False
    parent = os.path.dirname(path)
    if parent:
        os.makedirs(parent, exist_ok=True)
    with open(path, "wb") as f:
        f.write(data)
    return True


def write_json(path, obj):
    return write_text(path, dumps(obj))


def pack_filler(x, y, z):
    """A filler cell's `filler` value: its offset from the block's own cell, five bits an axis, x then z then y, the
    engine's packing (FillerBlockUtil.pack). A cell one above the block packs to 1024, two above to 2048."""
    return (x & 31) | ((z & 31) << 5) | ((y & 31) << 10)


def held(entry, whole=False):
    """A prefab's block entry as a place's cells hold it: (name, rotation), and with `whole` its filler and support."""
    out = (entry["name"], int(entry.get("rotation", 0)))
    return out + (int(entry.get("filler", 0)), int(entry.get("support", 0))) if whole else out


def turned(block, turns):
    """What a cell holds (`held`) once its place has turned by `turns`."""
    out = (block[0], block[1] & ~3 | (block[1] + turns) & 3)
    return out + (pack_filler(*rotate_cell(unpack_filler(block[2]), turns)), block[3]) if len(block) > 2 else out


def unpack_filler(filler):
    """The offset (x, y, z) `pack_filler` packed."""
    return tuple((filler >> shift & 31 ^ 16) - 16 for shift in (0, 10, 5))


def prefab_doc(anchor, blocks, fluids=(), entities=()):
    """A `.prefab.json` document (version 8, blockIdVersion 11, vanilla's values) from anchor-relative cells.

    `blocks` is an iterable of ((x, y, z), entry) where entry holds `name` and optionally `rotation`, `support`,
    `filler`, `components`; cells are written absolute (cell + anchor) in a stable y, z, x order."""
    ax, ay, az = anchor
    out_blocks = []
    for cell, entry in sorted(blocks, key=lambda kv: (kv[0][1], kv[0][2], kv[0][0])):
        b = {"x": cell[0] + ax, "y": cell[1] + ay, "z": cell[2] + az, "name": entry["name"]}
        for key in ("rotation", "support", "filler", "components"):
            if entry.get(key) not in (None, 0, {}, []):
                b[key] = entry[key]
        out_blocks.append(b)
    doc = {"version": 8, "blockIdVersion": 11, "anchorX": ax, "anchorY": ay, "anchorZ": az, "blocks": out_blocks}
    fl = [{"x": c[0] + ax, "y": c[1] + ay, "z": c[2] + az, "name": e["name"], "level": e.get("level", 8)}
          for c, e in sorted(fluids, key=lambda kv: (kv[0][1], kv[0][2], kv[0][0]))]
    if fl:
        doc["fluids"] = fl
    ents = list(entities)
    if ents:
        doc["entities"] = ents
    return doc
