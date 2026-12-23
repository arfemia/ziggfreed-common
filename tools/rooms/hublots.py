"""The hub's map for the Python tools, read from its two homes and written down nowhere else:

- HubLots.java (zc-instance, instance/hub/): the lots, their sizes, the streets between them, how high a district may
  build. `load` reads its constants, its Size enum, the calls in `build()` and the corner cell's quarters.
- The hub's template (Server/Instances/ZiggfreedCommon_Hub/instance.bson): the block its ground is laid in.

Standard library only; run every tool here with `python -I`. The two rules a call stands for, a whole cell and a corner
cell's four quarters, are followed here, so `load` compares HubLots' own `whole` and `corner` with the text these
functions were written from (RULES): a map this module would misread stops the tool instead of drawing the wrong hub.
"""
import collections
import json
import os
import re
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
RESOURCES = os.path.normpath(os.path.join(HERE, "..", "..", "zc-instance", "src", "main", "resources", "Server"))
HUB_LOTS = os.path.normpath(os.path.join(HERE, "..", "..", "zc-instance", "src", "main", "java", "com", "ziggfreed",
                                         "common", "instance", "hub", "HubLots.java"))
TEMPLATE = os.path.join(RESOURCES, "Instances", "ZiggfreedCommon_Hub", "instance.bson")

# The crc32 of each rule's body in HubLots.java with its whitespace taken out: change `lots_of` with the rule, then this.
RULES = {"whole": 2442359502, "corner": 3937401484}

# One lot, as HubLots.Lot holds it: `floor` its share of the ground, (x0, z0, x1, z1).
Lot = collections.namedtuple("Lot", "id size cx cz facing floor")


class MapError(Exception):
    pass


class HubMap:
    """The map: FLOOR_Y, DEPTH, HEIGHT, PITCH and STREET as HubLots names them, `spans` {size word: blocks}, `lots` in
    its order (the Concourse first), and `lo`, `hi`, the ground's first and last cell on X and Z alike."""

    def __init__(self, constants, spans, lots):
        self.FLOOR_Y, self.DEPTH, self.HEIGHT, self.PITCH, self.STREET = (
            constants[k] for k in ("FLOOR_Y", "DEPTH", "HEIGHT", "PITCH", "STREET"))
        self.spans = spans
        self.lots = lots
        reach = [f(lot.floor[i] for lot in lots) for f, i in ((min, 0), (min, 1), (max, 2), (max, 3))]
        if reach[0] != reach[1] or reach[2] != reach[3]:
            raise MapError("the hub's ground is no longer the same in X and Z (%s): build_hub's tiles need both"
                           % (reach,))
        self.lo, self.hi = reach[0], reach[2]

    def box(self, lot):
        """The columns a district on `lot` may write, (x0, z0, x1, z1)."""
        half = self.spans[lot.size] // 2
        return lot.cx - half, lot.cz - half, lot.cx - half + self.spans[lot.size] - 1, \
            lot.cz - half + self.spans[lot.size] - 1


def body(source, name):
    """The text between the braces of the method `name`."""
    start = re.search(r"private static [\w<>]+ %s\([^)]*\) \{" % name, source)
    if not start:
        raise MapError("HubLots.java has no method %s" % name)
    depth, i = 1, start.end()
    while depth:
        depth += {"{": 1, "}": -1}.get(source[i], 0)
        i += 1
    return source[start.end():i - 1]


def load(path=HUB_LOTS):
    """The HubMap HubLots.java describes; MapError when it says something this module cannot follow."""
    with open(path, encoding="utf-8") as f:
        source = f.read()
    constants = {n: int(v) for n, v in re.findall(r"\bstatic final int ([A-Z_]+) = (\d+);", source)}
    missing = {"FLOOR_Y", "DEPTH", "HEIGHT", "PITCH", "STREET"} - set(constants)
    if missing:
        raise MapError("HubLots.java names no whole number %s" % ", ".join(sorted(missing)))
    spans = {word: int(span) for word, span in re.findall(r'\b[A-Z]+\("(\w+)", (\d+)\)', source)}
    for name, want in RULES.items():
        got = zlib.crc32(re.sub(r"\s+", "", body(source, name)).encode("utf-8"))
        if got != want:
            raise MapError("HubLots.%s changed (%d): read it, bring hublots.lots_of in line, then set RULES[%r] to %d"
                           % (name, got, name, got))
    return HubMap(constants, spans, lots_of(source, constants, spans))


def lots_of(source, constants, spans):
    """Every Lot of `build()`, in its order."""
    pitch = constants["PITCH"]
    half, quarter = pitch // 2, pitch // 4

    def number(text):
        found = re.fullmatch(r"(-?)(?:(\d+) \* )?PITCH", text)
        if text != "0" and not found:
            raise MapError("HubLots.java centres a cell on %s, which hublots cannot read" % text)
        return 0 if text == "0" else (-1 if found.group(1) else 1) * int(found.group(2) or 1) * pitch

    built = body(source, "build")
    calls = re.findall(r"\b(whole|corner)\((?:lots, )?([^()]*)\)", built)
    if not calls or len(calls) != built.count(";") - 2:
        raise MapError("HubLots.build() adds lots in a way hublots cannot read")
    names = dict(re.findall(r'\bstatic final String ([A-Z_]+) = "(\w+)";', source))
    quarters = [(int(x), int(z)) for x, z in re.findall(r"\{(-?1), (-?1)\}", body(source, "corner"))]
    out = []
    for kind, args in calls:
        args = [a.strip() for a in args.split(",")]
        cell = names.get(args[0], args[0].strip('"'))
        cx, cz = number(args[1]), number(args[2])
        if kind == "whole":
            facing = args[3].split(".")[-1].capitalize()
            out.append(Lot(cell, "Large", cx, cz, facing, (cx - half, cz - half, cx + half - 1, cz + half - 1)))
            continue
        for i, (sx, sz) in enumerate(quarters):
            x0 = cx - half if sx < 0 else cx
            z0 = cz - half if sz < 0 else cz
            out.append(Lot("%s_%d" % (cell, i + 1), "Small", cx + sx * quarter, cz + sz * quarter,
                           "South" if sz < 0 else "North", (x0, z0, x0 + half - 1, z0 + half - 1)))
    return out


def street_block(path=TEMPLATE):
    """The block the hub's template lays its ground in (`WorldGen.Floor`), lots and streets alike."""
    with open(path, encoding="utf-8") as f:
        return json.load(f)["WorldGen"]["Floor"]


def pool_pick(lot_id, count):
    """Which of a pool's `count` prefabs the lot takes: HubPlan's rule, the lot id's Java hashCode over the pool."""
    h = 0
    for ch in lot_id:
        h = (31 * h + ord(ch)) & 0xFFFFFFFF
    return (h - (1 << 32) if h >> 31 else h) % count


def pool_of_its_own(lot_ids):
    """The smallest pool from which each of the lots takes a prefab no other one does (`pool_pick`)."""
    count = len(lot_ids)
    while len({pool_pick(lot_id, count) for lot_id in lot_ids}) < len(lot_ids):
        count += 1
    return count
