"""Does a block meet its own `Support`, and what falls when a player uses a light: the game server's own test, run over a
finished place before any server paints it.

A place is {(x, y, z): (name, rotation, filler, support)}: what a prefab stores in a cell (`filler` packed,
prefabio.pack_filler) and what the painter writes there (Canvas.layer and canvas.child_cells with `whole`). A cell that
is not in it is air.

- `meets` is the test alone, and `distance` its answer in full.
- `falls` is what goes when the block in one cell changes its state, as a lamp does when it is used.
- `use`, `switchable` and `switched` say what a player's Use does to a block.
- `faults` looks at every block of a place a player can switch, `problems` says them in words, and `canvas_problems` asks
  it of one canvas standing on a floor of its own. A place's builder refuses to write while there are any.
- `distances` works out the support values the game's prefab editor bakes into a selection.

A block placed as decoration (prefabio.DECO) is never ticked, so it never falls, and what leans on it counts it as near.
But a Use writes the block anew, which clears its own mark: a used light has to be held up by something for real.

The port, under reference/shared-source/release/HytaleServer (package paths shortened):
- the test: builtin/blockphysics/BlockPhysicsUtil.java, testBlockPhysics (:149-237: which cells of a big block are asked,
  and SupportsRequiredFor), testBlockPhysicsAtPosition (:239-400: each face, each neighbour, the distances),
  doesSatisfyRequirements (:484-546) and doesMatchFaceType (:548-565);
- what a tick does with the answer: applyBlockPhysics (:67-126) and BlockPhysicsSystems.java:81-103, a marked block
  skipped at :90, the neighbours woken at :178-222;
- a Use: ChangeStateInteraction.java:70 and :122, BlockOperations.setBlock (its last lines wake the cells round the block,
  then reset its support value) and updateBlockArea;
- a block that goes: BlockHarvestUtils.naturallyRemoveBlock, or FallingBlock.fallBlock when it drops whole;
- the faces: BlockFace.java and MergedBlockFaces.java; the turn: BlockType.getSupport and getSupporting, Rotation.rotate;
- a block's defaults and what a child, and a state, inherit: BlockType.java (its codec and processConfig),
  ContainedAssetCodec.java, StateData.java; its tags: AssetExtraInfo.Data.putTags; block sets: BlockSetModule.createSet;
- the editor's values: BlockSelectionSupportUtil.applySupportValues.

Not read: fluids are the caller's to give (`fluids` {cell: fluid id}); a block that drops whole is gone from its cell, and
where it lands is not followed. A block counts as one a player can switch only when changing its state is all its Use
does: one that changes state as a step of a longer Use (a coffin, an egg sack, a dungeon's button) is not looked at.
"""
import collections
import functools
import json
import math
import re

from . import blockinfo as bi
from . import prefabio as pio

FALLS, IGNORED, HELD = 0, -1, -2        # testBlockPhysics's answers; one over 0 is the distance to what holds it
AROUND = [(x, y, z) for x in (-1, 0, 1) for z in (-1, 0, 1) for y in (-1, 0, 1)]
AIR = (pio.EMPTY_BLOCK, 0, 0, 0)

# ---------------------------------------------------------------------------------------------------------------
# Faces (BlockFace, MergedBlockFaces), each as the step out of the block

STEP = {"Up": (0, 1, 0), "Down": (0, -1, 0), "North": (0, 0, -1), "East": (1, 0, 0), "South": (0, 0, 1),
        "West": (-1, 0, 0)}


def face(name):
    """The step a face's name stands for: "UpNorth" -> (0, 1, -1)."""
    return tuple(map(sum, zip(*(STEP[part] for part in re.findall("[A-Z][a-z]+", name)))))


# In the engine's order, which decides between two distances.
FACES = [face(name) for name in (
    "Up Down North East South West UpNorth UpSouth UpEast UpWest DownNorth DownSouth DownEast DownWest NorthEast SouthEast "
    "SouthWest NorthWest UpNorthEast UpSouthEast UpSouthWest UpNorthWest DownNorthEast DownSouthEast DownSouthWest "
    "DownNorthWest").split()]
MERGED = {
    "All": FACES,
    "BlockSides": [face(n) for n in ("Up", "Down", "North", "East", "South", "West")],
    "CardinalDirections": [face(n) for n in ("North", "East", "South", "West")],
    "Horizontal": [face(n) for n in ("North", "NorthEast", "East", "SouthEast", "South", "SouthWest", "West", "NorthWest")],
    "UpCardinalDirections": [face(n) for n in ("UpNorth", "UpEast", "UpSouth", "UpWest")],
    "DownCardinalDirections": [face(n) for n in ("DownNorth", "DownEast", "DownSouth", "DownWest")],
}


def turn(step, rotation):
    """A step or a filler's offset turned by a rotation index: the roll, then the pitch, then the yaw."""
    x, y, z = step
    for _ in range(rotation >> 4 & 3):
        x, y = -y, x
    for _ in range(rotation >> 2 & 3):
        y, z = -z, y
    return pio.rotate_cell((x, y, z), rotation & 3)


def connecting(step):
    """[(the neighbour's face, the way to that neighbour)] a face is joined to (getConnectingFaces0, directionTo). An
    edge's turns are taken about the axes the engine takes them, so some lead back to the block itself, which the test
    passes over."""
    if sum(map(abs, step)) == 1:
        faces = [tuple(-c for c in step)]
    elif not step[0]:
        faces = [turn(step, yaw) for yaw in (1, 2, 3)]
    elif not step[1]:
        faces = [turn(step, pitch << 2) for pitch in (1, 2, 3)]
    elif not step[2]:
        faces = [turn(step, roll << 4) for roll in (1, 2, 3)]
    else:
        faces = [turn(step, r) for r in (1, 2, 1 << 2, 2 << 2, 3 << 2, 2 << 4)] + [tuple(-c for c in step)]
    return [(other, tuple(a if a == -b else 0 for a, b in zip(step, other))) for other in faces]


CONNECTING = {step: connecting(step) for step in FACES}


def by_face(rows):
    """A `Support` or `Supporting` map with its merged names spread, {step: [entry]} (MergedEnumMapCodec)."""
    out = {}
    for name, entries in rows.items():
        for step in MERGED.get(name) or [face(name)]:
            out.setdefault(step, []).extend(entries)
    return {step: out[step] for step in FACES if step in out}


# ---------------------------------------------------------------------------------------------------------------
# Blocks


def expand(tags):
    """A `Tags` map as the engine reads it: each tag, each of its values and each `Tag=Value`."""
    return {t for tag, values in (tags or {}).items() for v in list(values) + [None]
            for t in ((tag,) if v is None else (v, "%s=%s" % (tag, v)))}


class Kind:
    """One block type, a state's included, as far as support goes. A key a child or a state writes replaces its parent's
    whole; only Interactions merge, slot by slot, and tags add up. What it does not write it takes from its parent as
    the server finished it, so a half block cut from a cube still holds on every side."""

    def __init__(self, info, name):
        self.info, self.name = info, name
        self.values, self.tags, self.states = {}, set(), {}
        self.known = name == pio.EMPTY_BLOCK or self.read(name)
        v = self.values
        self.solid = v.get("Material", "Empty") == "Solid" or not self.known
        self.group = v.get("Group")
        self.hitbox = v.get("HitboxType", "Full")
        self.farthest = v.get("MaxSupportDistance", 0)
        self.need_all = v.get("SupportsRequiredFor", "All") == "All"
        self.drops = v.get("SupportDropType", "Break")
        self.use = (v.get("Interactions") or {}).get("Use")
        support, supporting = v.get("Support"), v.get("Supporting")
        if name == pio.EMPTY_BLOCK:
            support = {}
        elif support is None and self.known and not self.solid and self.group != "@Tech":
            support = {"Down": [{"FaceType": "Full"}]}
        if supporting is None:
            whole = name != pio.EMPTY_BLOCK and self.solid and v.get("DrawType", "Cube") in (
                "Cube", "CubeWithModel", "GizmoCube")
            supporting = {"All": [{}]} if whole else {}
        # A child and a state take this finished pair, the defaults above included, never the raw keys they came from
        # (BlockType.java:565 and :578 copy the loaded parent's, which processConfig :2023-2036 has filled).
        self.finished = {key: rows for key, rows in (("Support", support), ("Supporting", supporting)) if rows is not None}
        self.support, self.supporting = by_face(support or {}), by_face(supporting)
        self.block = bi.Block(name, {"BlockType": v}, info._hitbox(self.hitbox))
        self.spread = any(not 0 <= c <= 1 for box in self.block.boxes for corner in box for c in corner)
        self._turned = {}

    def read(self, name):
        """Take what the block's own file says over what it inherits; False for a block no root ships."""
        if name.startswith("*") and bi.STATE_MARK in name:
            owner, state = name[1:].rsplit(bi.STATE_MARK, 1)
            base = kind(self.info, owner)
            own = ((base.values.get("State") or {}).get("Definitions") or {}).get(state)
            if not base.known or not isinstance(own, dict):
                return False
        else:
            path = self.info.items.get(name)
            if not path or not self.info.exists(name):
                return False
            with open(path, "r", encoding="utf-8-sig") as f:
                doc = json.load(f)
            own = doc["BlockType"] or {}
            self.tags |= expand(doc.get("Tags"))
            above = own.get("Parent") or self.parent(doc.get("Parent"))
            base = kind(self.info, above) if above else None
        if base:
            self.values, self.states = {**base.values, **base.finished}, base.states
            self.tags |= base.tags
        self.tags |= expand(own.get("Tags"))
        for key, value in own.items():
            if key == "Interactions":
                value = {k: v for k, v in {**(self.values.get(key) or {}), **value}.items() if v is not None}
            elif key == "State":
                if "Definitions" not in value:
                    continue
                self.states = {s: d if isinstance(d, str) else "*%s%s%s" % (name, bi.STATE_MARK, s)
                               for s, d in value["Definitions"].items()}
            self.values[key] = value
        return True

    def parent(self, name):
        """The block an item's `Parent` stands for: the nearest one up the line that is a block itself."""
        while name and not self.info.exists(name):
            path = self.info.items.get(name)
            if not path:
                return None
            with open(path, "r", encoding="utf-8-sig") as f:
                doc = json.load(f)
            self.tags |= expand(doc.get("Tags"))
            name = doc.get("Parent")
        return name

    def turned(self, rotation):
        """(what it needs {step: [(rule, its fillers)]}, what it offers {step: [(face type, its fillers)]}, its cells
        [offset], the box they fill (low, high)) turned by `rotation`; fillers are None when a rule is every cell's."""
        if rotation not in self._turned:
            needs, offers = {}, {}
            for step, rules in self.support.items():
                for rule in rules:
                    by = rotation if rule.get("Rotate", True) else 0
                    needs.setdefault(turn(step, by), []).append((rule, fillers(rule, by)))
            for step, rows in self.supporting.items():
                for row in rows:
                    offers.setdefault(turn(step, rotation), []).append(
                        (row.get("FaceType", "Full"), fillers(row, rotation)))
            boxes = self.block.turned(rotation)
            low = tuple(math.floor(min(b[0][i] for b in boxes)) for i in range(3))
            high = tuple(math.ceil(max(b[1][i] for b in boxes)) for i in range(3))
            self._turned[rotation] = ({s: needs[s] for s in FACES if s in needs}, offers, self.block.reach(rotation),
                                      (low, high))
        return self._turned[rotation]

    def offers(self, rotation, step, face_type, part):
        """Does its cell `part` (a filler's offset) offer `face_type` on the face `step`?"""
        return any(kind_of == face_type and (parts is None or part in parts)
                   for kind_of, parts in self.turned(rotation)[1].get(step, ()))


def fillers(rule, rotation):
    if rule.get("Filler") is None:
        return None
    return {turn((int(f.get("X", 0)), int(f.get("Y", 0)), int(f.get("Z", 0))), rotation) for f in rule["Filler"]}


@functools.lru_cache(maxsize=None)
def kind(info, name):
    """The Kind of the block `name`, read once for each blockinfo.BlockInfo."""
    return Kind(info, name)


@functools.lru_cache(maxsize=None)
def in_set(info, set_id, name):
    """Is the block `name` in the game's block set `set_id` (Server/Item/Block/Sets)?"""
    path = info.sets.get(set_id)
    if path is None:
        raise ValueError("no root ships the block set %s" % set_id)
    with open(path, "r", encoding="utf-8-sig") as f:
        doc = json.load(f)
    if doc.get("IncludeCategories") or doc.get("ExcludeCategories"):
        raise ValueError("the block set %s sorts by category, which this port does not read" % set_id)
    held = kind(info, name)

    def named(how):
        return any(value and re.fullmatch("".join(".*" if c == "*" else "." if c == "?" else re.escape(c) for c in p), value)
                   for key, value in (("BlockTypes", name), ("BlockGroups", held.group),
                                      ("HitboxTypes", held.hitbox.split("|")[0])) for p in doc.get(how + key) or ())

    inside = bool(doc.get("Parent")) and in_set(info, doc["Parent"], name)
    return (inside or bool(doc.get("IncludeAll")) or named("Include")) and not named("Exclude")


# ---------------------------------------------------------------------------------------------------------------
# The test


def distance(info, cells, cell, fluids=None, painted=True):
    """What the server's test says of the block at `cell`: FALLS, IGNORED (it asks for nothing), HELD, or over 0 how far
    off the block that holds it is. Without `painted` the place is a prefab in the editor: what lies outside it is ground
    below and nothing elsewhere."""
    name, rotation, filler, _ = cells[cell]
    held = kind(info, name)
    if not held.spread:
        return at_position(info, cells, cell, held, rotation, pio.unpack_filler(filler), fluids, painted)
    answer = IGNORED
    for part in held.turned(rotation)[2]:
        at = tuple(a + b for a, b in zip(cell, part))
        # The engine reads the turn from the cell each part fills.
        turned = (cells.get(at) or AIR)[1] if painted else rotation
        one = at_position(info, cells, at, held, turned, part, fluids, painted)
        if one == IGNORED:
            continue
        if held.need_all:
            if one == FALLS:
                return FALLS
            if one == HELD:
                answer = HELD
            elif answer == IGNORED:
                answer = one
        elif one == HELD:
            return HELD
        elif one == FALLS:
            answer = FALLS
        elif answer < one:
            answer = one
    return answer


def at_position(info, cells, at, held, rotation, part, fluids, painted):
    """`distance` for one cell `part` of the block `held`."""
    needs, _, _, (low, high) = held.turned(rotation)
    if not held.known or not needs:
        return IGNORED
    origin = tuple(a - p for a, p in zip(at, part))
    tested, nearest = False, None
    for step, rules in needs.items():
        for other, way in CONNECTING[step]:
            there = (at[0] + way[0], at[1] + way[1], at[2] + way[2])
            if all(low[i] <= there[i] - origin[i] < high[i] for i in range(3)):
                continue
            found = cells.get(there)
            ground = found is None and not painted and way[1] < 0
            if found is None and painted:
                found = AIR
            if found:
                n_name, n_rotation, n_filler, n_support = found
                neighbour, n_part = kind(info, n_name), pio.unpack_filler(n_filler)
                if n_filler and n_name == held.name and tuple(a - p for a, p in zip(there, n_part)) == origin:
                    continue
            holds = refused = False
            for rule, parts in rules:
                if parts is not None and part not in parts:
                    continue
                met = ground or found is not None and satisfies(
                    info, held, part, step, neighbour, n_rotation, n_part, other, (fluids or {}).get(there), rule)
                if met and held.farthest > 0 and rule.get("AllowSupportPropagation", True):
                    value = n_support if found else 0
                    if value == pio.DECO:
                        nearest = 1
                    elif nearest is None or value < nearest:
                        nearest = value
                wants = rule.get("Support", "Required")
                if wants != "Ignored":
                    tested = True
                    holds |= met and wants == "Required"
                    refused |= met and wants == "Disallowed"
            if holds and not refused:
                return HELD
    if not tested:
        return IGNORED
    if nearest is not None and held.farthest >= nearest + 1:
        return nearest + 1
    return FALLS


def satisfies(info, held, part, step, neighbour, n_rotation, n_part, n_step, fluid, rule):
    """Does the neighbour answer one rule of the block's `Support` (doesSatisfyRequirements)?"""
    if rule.get("BlockSetId") is not None and not in_set(info, rule["BlockSetId"], neighbour.name):
        return False
    if rule.get("BlockTypeId") is not None and rule["BlockTypeId"] != neighbour.name:
        return False
    if rule.get("FluidId") is not None and (neighbour.solid or fluid != rule["FluidId"]):
        return False
    if rule.get("TagId") is not None and rule["TagId"] not in neighbour.tags:
        return False
    if rule.get("FaceType") is not None and not neighbour.offers(n_rotation, n_step, rule["FaceType"], n_part):
        return False
    # The engine turns the block's own faces by its neighbour's turn here.
    if rule.get("SelfFaceType") is not None and not held.offers(n_rotation, step, rule["SelfFaceType"], part):
        return False
    same = rule.get("MatchSelf", "Ignored")
    return same == "Ignored" or (held.name == neighbour.name) == (same == "Required")


def meets(info, cells, cell, fluids=None):
    """Does the block at `cell` meet its own `Support` in the place `cells`?"""
    return distance(info, cells, cell, fluids) != FALLS


def distances(info, cells):
    """{cell: the support value the prefab editor works out} for every block of the prefab `cells` that has a `Support`
    (BlockSelectionSupportUtil.applySupportValues)."""
    now = {c: b[:3] + (0,) for c, b in cells.items()}
    asked = sorted((c for c, b in cells.items() if kind(info, b[0]).support or kind(info, b[0]).farthest > 0),
                   key=lambda c: (c[1], c))
    for _ in range(max([kind(info, b[0]).farthest for b in cells.values()], default=0) + 1):
        for c in asked:
            value = 0 if now[c][2] else max(0, distance(info, now, c, painted=False))
            now[c] = now[c][:3] + (value,)
    return {c: now[c][3] for c in asked}


# ---------------------------------------------------------------------------------------------------------------
# A block changes, and what follows


def falls(info, cells, cell, to=None, fluids=None):
    """{cell: block} of everything that goes when the block at `cell` becomes `to` (the state its Use gives it, when left
    out), itself included, a big block by its own cell alone. `cells` is left as it was."""
    now = collections.ChainMap({}, cells)
    name, rotation, filler, _ = cells[cell]
    to = to or switched(info, name)
    gone, waiting, listed = {}, collections.deque(), set()

    def wake(middle, offsets, below=None):
        for d in offsets:
            c = (middle[0] + d[0], middle[1] + d[1], middle[2] + d[2])
            held = now.get(c)
            if held and c not in listed and (below is None or held[3] <= below):
                listed.add(c)
                waiting.append(c)

    def take(c):
        """Clear the block at `c` and its own fillers."""
        was = now[c]
        origin = tuple(a - p for a, p in zip(c, pio.unpack_filler(was[2])))
        for part in kind(info, was[0]).turned(was[1])[2]:
            there = tuple(a + p for a, p in zip(origin, part))
            if (now.get(there) or AIR)[0] == was[0]:
                now[there] = None
        now[c] = None
        return origin, was[0]

    changed = kind(info, to)
    take(cell)
    now[cell] = (to, rotation, 0, 0)
    for part in changed.turned(rotation)[2]:
        there = tuple(a + p for a, p in zip(cell, part))
        if there != cell:
            if now.get(there):
                origin, block = take(there)
                gone[origin] = block
            now[there] = (to, rotation, pio.pack_filler(*part), 0)
    wake(cell, changed.block.reach(rotation, 1))
    while waiting:
        c = waiting.popleft()
        listed.discard(c)
        held = now.get(c)
        if held is None or held[3] == pio.DECO or held[2]:
            continue
        name, rotation, _, value = held
        answer = distance(info, now, c, fluids)
        if answer == IGNORED:
            continue
        if answer == FALLS:
            block = kind(info, name)
            whole = block.drops == "Fall"
            if whole and not block.solid:
                continue
            take(c)
            gone[c] = name
            wake(c, block.block.reach(rotation, 1) if whole else AROUND)
        elif answer == HELD and value or answer > 0 and value != answer:
            now[c] = held[:3] + (max(answer, 0),)
            wake(c, AROUND)
        elif answer > 0:
            wake(c, AROUND, answer - 1)
    return gone


# ---------------------------------------------------------------------------------------------------------------
# What a player can switch


def rows_of(info, name):
    use_of = kind(info, name).use
    return (use_of.get("Interactions") if isinstance(use_of, dict) else None) or ()


def use(info, name):
    """What pressing F on the block does: None, "switch" for one that only changes its own state (a lamp), "carry" for
    one that is only picked up (a loose pot, never a thing a player has to reach), else "use"."""
    if not kind(info, name).use:
        return None
    kinds = {r.get("Type") if isinstance(r, dict) else r for r in rows_of(info, name)}
    return {("ChangeState",): "switch", ("CarryBlock",): "carry"}.get(tuple(kinds), "use")


def switchable(info, name):
    """Can a player switch the block with Use?"""
    return use(info, name) == "switch"


def switched(info, name):
    """The block that stands there after a Use, or None when the state it is in has nowhere to go."""
    held = kind(info, name)
    state = next((s for s, block in held.states.items() if block == name), "default")
    for row in rows_of(info, name):
        to = (row.get("Changes") or {}).get(state)
        if to == "default":
            return name[1:].rsplit(bi.STATE_MARK, 1)[0]
        if to in held.states:
            return held.states[to]
    return None


def faults(info, cells, fluids=None):
    """[(cell, the block a player switches, {cell: block} it takes down)], itself included, in the place's order: once for
    each block, for the first state on its round that lets anything go. A place with none is safe to use."""
    out = []
    for cell, (name, rotation, filler, _) in sorted((c, b) for c, b in cells.items() if b and not b[2]):
        if not switchable(info, name):
            continue
        to, been = switched(info, name), set()
        while to and to not in been:
            been.add(to)
            gone = falls(info, cells, cell, to, fluids)
            if gone:
                out.append((cell, name, gone))
                break
            to = switched(info, to)
    return out


def words(place, found):
    """Each of `faults`' rows as a line for a builder to refuse with."""
    out = []
    for cell, name, gone in found:
        others = sorted(c for c in gone if c != cell)
        what = "%s: using the %s at %s " % (place, name, cell)
        if cell in gone:
            what += "drops it, for nothing holds it" + (", and " if others else "")
        if others:
            what += "takes down %d block(s), first %s at %s" % (len(others), gone[others[0]], others[0])
        out.append(what)
    return out


def problems(info, place, cells):
    """`faults` in words, for a place called `place`."""
    return words(place, faults(info, cells))


def canvas_place(canvas, prefab_roots, floor=None, air=None):
    """One canvas as a place, the prefabs it spawns drawn in; `floor` is the block the ground's own row is laid in, under
    the canvas and one block round it, and `air(name)` says which blocks the place's painter writes as air."""
    cells = {}
    if floor:
        cells = {(x, 0, z): (floor, 0, 0, 0) for x in range(canvas.x0 - 1, canvas.x1 + 2)
                 for z in range(canvas.z0 - 1, canvas.z1 + 2)}
    cells.update(canvas.layer(prefab_roots, whole=True))
    return {c: b for c, b in cells.items() if b and not (air and air(b[0]))}


def canvas_problems(canvas, prefab_roots, floor=None, air=None):
    """`problems` of one canvas as `canvas_place` lays it."""
    return problems(canvas.info, canvas.name, canvas_place(canvas, prefab_roots, floor, air))
