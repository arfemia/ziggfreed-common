"""The temple hub's own rules for a district's script: the hub's map, and the check of each district's named spots.

Standard library only; run every tool here with `python -I`. A district is drawn on the build kit's canvas
(tools/buildkit/canvas.py), its anchor the lot's centre on the floor's own layer (Y 0), its front facing North (-Z), a
canvas of the lot's span. `build_hub.py` draws CommonLib's own districts; a consumer's district script does the same.

- `HUB`, `SPANS`, `lots` and the rest of the map are read from HubLots.java (hublots.py).
- `spot_problems` checks a district file's Anchors over the canvas its Prefab names: every spot inside the lot, on
  ground, with two cells of headroom, and no Floor of the district's own but the hub's street block.
- `light_problems` finds the lights of a district's canvas that something falls by when a player uses them, and those
  walled in.
- `closed_in` finds the lights of any place walled in on every side, which light nothing.
- `placement_problems` finds a character placed on a district or a spot no district file has.
"""
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]

import hublots  # noqa: E402
from buildkit import blockinfo as bi  # noqa: E402
from buildkit import light  # noqa: E402
from buildkit import prefabio as pio  # noqa: E402
from buildkit import support  # noqa: E402

# The hub's map, read from HubLots.java (hublots.py): nothing below is a copy to keep in step.
HUB = hublots.load()
FLOOR_Y, PITCH, STREET, SPANS = HUB.FLOOR_Y, HUB.PITCH, HUB.STREET, HUB.spans


def lots():
    """The hub's fixed lots, the Concourse first (hublots.Lot)."""
    return list(HUB.lots)


TURNS = {"North": 0, "West": 1, "South": 2, "East": 3}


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


def container(info, name):
    """Is the block a container, which the hub's painter writes as air (RoomPainter.containerOf)?"""
    entity = (info._doc(bi.base_id(name)).get("BlockType") or {}).get("BlockEntity") or {}
    return any("ItemContainer" in k for k in entity.get("Components") or {})


def light_problems(cv, roots):
    """Each light of the canvas, with the prefabs it spawns drawn in on the hub's own floor, that a Use would drop or that
    would take something down (support.problems), and each one walled in (closed_in)."""
    place = support.canvas_place(cv, roots, hublots.street_block(), lambda name: container(cv.info, name))
    return support.problems(cv.info, cv.name, place) + closed_in(cv.info, cv.name, place)


def closed_in(info, place, cells):
    """Each light among `cells`, in words for a place called `place`, whose every side is a block that stops light: nobody
    sees it. A big block is one light, by its own cell, and only what lies outside all its cells can wall it in.

    `cells` is a painted place {(x, y, z): (block, rotation, filler, support)}, which lists every cell a big block fills
    (support.canvas_place), or a drawing's own {(x, y, z): (block, rotation[, filler])}, where the cells it does not list
    are filled in from the block's own. A cell in neither is open air."""
    looks, stops, lamps = {}, set(), {}
    for c, b in cells.items():
        if b[0] not in looks:
            looks[b[0]] = light.look(info, b[0])
        opacity, colour = looks[b[0]]
        lit = any(colour or ())
        if not lit and opacity != light.SOLID:
            continue
        part = pio.unpack_filler(b[2]) if len(b) > 2 and b[2] else (0, 0, 0)
        filled = [c]
        if part == (0, 0, 0) and len(b) < 4:
            filled += [n for d in info.get(b[0]).fillers(b[1]) for n in [tuple(map(sum, zip(c, d)))] if n not in cells]
        if opacity == light.SOLID:
            stops.update(filled)
        if lit:
            lamps.setdefault((tuple(a - p for a, p in zip(c, part)), b[0]), set()).update(filled)
    sides = ((1, 0, 0), (-1, 0, 0), (0, 1, 0), (0, -1, 0), (0, 0, 1), (0, 0, -1))
    return ["%s: the light %s at %s is closed in on every side" % (place, name, at)
            for (at, name), body in sorted(lamps.items())
            if all(n in body or n in stops for c in body for d in sides for n in [tuple(map(sum, zip(c, d)))])]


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
