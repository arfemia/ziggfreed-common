"""Does every game id the hub uses exist, in the installed game and in the next one? Both builders' `--check` ask here.

The ids are read from the workspace's index of each game line (reference/index/release and reference/index/pre-release,
the hytale-index skill): `asset-ids.tsv` lists what each line ships, `schema-keys.tsv` which kind of asset a JSON key
names. Standard library only; run every tool here with `python -I`.

`problems(...)` takes the drawn canvases and the server folders whose JSON belongs to the hub, and looks at:

- every block a canvas writes and every prefab it spawns that no given folder ships itself;
- every native file the hub leads to, followed rather than listed, so a new block, character or district is looked at
  with no edit here: the hub's template, the district files, each character placement standing at the hub, the blocks
  the canvases write, then every native file of ours one of those names (a role, its parent, a model, a config). In
  each, a texture, model, sound or icon path, a key the schema says names an asset, and any other text that is an id
  the installed game ships;
- the native assets a file of our own stores names in a key no game schema has (`OWN_REFS`): the id must be one of the
  game's or a file of that kind in a given folder.

An id the installed game lacks breaks the hub today; one only the next line lacks breaks it at the next update, which is
when a builder should hear of it. A line whose index is not on this machine is not checked, and `problems` says so.
"""
import json
import os
import re

from . import blockinfo as bi
from . import prefabio as pio

LINES = (("release", "the installed game"), ("pre-release", "the next game version"))
FILE_REF = re.compile(r"\.(png|blockymodel|blockyanim|ogg|particlesystem|particlespawner)$")
MARKER_ICONS = "UI/WorldMap/MapMarkers/"
AT_THE_HUB = "ziggfreedcommon:hub"
# Kinds whose ids are plain words ("Wood", "Stone") that other keys use for other things.
WORDY = ("AudioCategory", "TagPattern", "GameModeType")

# {store: (path to the key, kind of asset, its folder under Server/)}: `[]` steps through a list.
OWN_REFS = {
    "NpcPlacements": (("Props", "[]", "Item"), "Item", "Item/Items"),
    "HubDistricts": (("Dresses", "Environment"), "Environment", "Environments"),
}


class Line:
    """What one game line ships: `ids` {id: {kind, ...}}, `common` and `prefabs` the paths, `version`."""

    def __init__(self, folder):
        self.ids = {}
        self.common = set()
        self.prefabs = set()
        with open(os.path.join(folder, "asset-ids.tsv"), encoding="utf-8") as f:
            for row in f:
                part = row.rstrip("\n").split("\t")
                if row.startswith("#") or len(part) < 3:
                    continue
                if part[0] == "@Common":
                    self.common.add(part[1])
                elif part[1].startswith("Prefabs/"):
                    self.prefabs.add(part[1])
                elif not part[0].startswith("@"):
                    self.ids.setdefault(part[1], set()).add(part[0])
        with open(os.path.join(folder, "manifest.json"), encoding="utf-8") as f:
            self.version = json.load(f)["install"]["jar"]["version"]

    def ships_file(self, path):
        return path in self.common or MARKER_ICONS + path in self.common

    def ships_prefab(self, key):
        path = "Prefabs/" + key.replace(".", "/")
        if key.endswith(".*"):
            return any(p.startswith(path[:-1]) for p in self.prefabs)
        return path + pio.PREFAB_SUFFIX in self.prefabs


def index_folder(line, start):
    d = os.path.abspath(start)
    while True:
        cand = os.path.join(d, "reference", "index", line)
        if os.path.isfile(os.path.join(cand, "asset-ids.tsv")):
            return cand
        parent = os.path.dirname(d)
        if parent == d:
            return None
        d = parent


def asset_keys(folder):
    """{JSON key: the kinds of asset it names} for every key that names an asset wherever the schema has it."""
    kinds, plain = {}, set()
    with open(os.path.join(folder, "schema-keys.tsv"), encoding="utf-8") as f:
        for row in f:
            part = row.rstrip("\n").split("\t")
            if row.startswith("#") or len(part) < 4:
                continue
            refs = {re.sub(r"[\[{].*", "", r) for r in part[3].split(",") if r}
            if refs and "{key}" not in part[3]:
                kinds.setdefault(part[1], set()).update(refs)
            else:
                plain.add(part[1])
    return {k: v for k, v in kinds.items() if k not in plain}


class Ours:
    """The files of the given server folders: `files` {id: [path, ...]}, `common` the paths under Common/."""

    def __init__(self, servers):
        self.files = {}
        self.common = set()
        self.docs = {}
        for server in servers:
            for dirpath, dirnames, names in os.walk(server):
                dirnames[:] = sorted(d for d in dirnames if d != "Languages")
                for name in sorted(names):
                    if name.endswith(".json") and not name.endswith(pio.PREFAB_SUFFIX):
                        self.files.setdefault(name[:-5], []).append(os.path.join(dirpath, name))
            common = os.path.join(os.path.dirname(server), "Common")
            for dirpath, _, names in os.walk(common):
                rel = os.path.relpath(dirpath, common).replace(os.sep, "/")
                self.common.update((rel + "/" + n).lstrip("./") for n in names)

    def doc(self, path):
        if path not in self.docs:
            with open(path, encoding="utf-8-sig") as f:
                self.docs[path] = json.load(f)
        return self.docs[path]

    @staticmethod
    def native(path):
        """Is the file one the game reads (not one of a mod's own stores, Server/<Mod>/)?"""
        return not re.search(r"[\\/]Server[\\/](ZiggfreedCommon|MMOSkillTree)[\\/]", path)


def texts(node, key=None):
    """Every (key, text) under `node`, a list's texts under the list's key, comments left out."""
    if isinstance(node, dict):
        for k, v in node.items():
            if not k.startswith("$"):
                yield from texts(v, k)
    elif isinstance(node, list):
        for v in node:
            yield from texts(v, key)
    elif isinstance(node, str) and node:
        yield key, node


def own_refs(path, doc):
    """[(id, kind, folder)] of the native assets a file of our own stores names (OWN_REFS)."""
    store = next((s for s in OWN_REFS if s in re.split(r"[\\/]", path)), None)
    if store is None:
        return []
    steps, kind, folder = OWN_REFS[store]
    held = [doc]
    for step in steps:
        held = [v for h in held for v in (h if isinstance(h, list) else [])] if step == "[]" else \
            [h[step] for h in held if isinstance(h, dict) and step in h]
    return [(text, kind, folder) for text in held if isinstance(text, str)]


def hub_files(ours, template, blocks):
    """The files the hub leads to: see the module's note."""
    todo = [template]
    for name, paths in ours.files.items():
        for path in paths:
            store = os.path.basename(os.path.dirname(path)) if "HubDistricts" not in path else "HubDistricts"
            if store == "HubDistricts" or ("NpcPlacements" in path and
                                           any(t == AT_THE_HUB for _, t in texts(ours.doc(path)))):
                todo.append(path)
    for block in blocks:
        todo.extend(p for p in ours.files.get(block, ()) if ours.native(p))
    seen = []
    while todo:
        path = todo.pop()
        if path in seen:
            continue
        seen.append(path)
        for _, text in texts(ours.doc(path)):
            todo.extend(p for p in ours.files.get(text, ()) if ours.native(p))
    return sorted(seen)


def problems(canvases, servers, template, start):
    """(problems, notes): each id a game line lacks, and a line of what was checked against which version."""
    lines = []
    out, notes = [], []
    schema = None
    for line, words in LINES:
        folder = index_folder(line, start)
        if folder is None:
            notes.append("no index of %s (reference/index/%s): its ids were not checked" % (words, line))
            continue
        lines.append((words, Line(folder)))
        schema = schema or asset_keys(folder)
    if not lines:
        return out, notes
    ours = Ours(servers)
    blocks, prefabs = {}, {}
    for cv in canvases:
        for name, _, filler in cv.cells.values():
            if not filler and name != pio.EMPTY_BLOCK:
                blocks.setdefault(bi.base_id(name), cv.name)
        for key, _ in cv.children.values():
            prefabs.setdefault(key, cv.name)
    files = hub_files(ours, template, blocks)
    own_prefabs = [os.path.join(s, "Prefabs") for s in servers]
    refs = {}
    for path in files:
        where = os.path.basename(path)
        for text, kind, folder in own_refs(path, ours.doc(path)):
            if not any("/Server/%s/" % folder in p.replace(os.sep, "/") for p in ours.files.get(text, ())):
                refs.setdefault(("id", text, (kind,)), where)
        for key, text in texts(ours.doc(path)):
            if FILE_REF.search(text):
                if text not in ours.common and MARKER_ICONS + text not in ours.common:
                    refs.setdefault(("file", text), where)
            elif text not in ours.files and key in schema and not schema[key] & set(WORDY):
                refs.setdefault(("id", text, tuple(sorted(schema[key]))), where)
            elif text not in ours.files:
                refs.setdefault(("maybe", text), where)
    installed = lines[0][1]
    counts = {"block": 0, "prefab": 0, "other": 0}
    for words, line in lines:
        for block, where in sorted(blocks.items()):
            if block not in ours.files:
                counts["block"] += line is installed
                if "Item" not in line.ids.get(block, ()):
                    out.append("%s: the block %s is not in %s (%s)" % (where, block, words, line.version))
        for key, where in sorted(prefabs.items()):
            if not any(pio.pool_files(r, key) for r in own_prefabs):
                counts["prefab"] += line is installed
                if not line.ships_prefab(key):
                    out.append("%s: the prefab %s is not in %s (%s)" % (where, key, words, line.version))
        for ref, where in sorted(refs.items(), key=str):
            text = ref[1]
            if ref[0] == "file":
                there = line.ships_file(text)
            elif ref[0] == "id":
                there = bool(line.ids.get(text, set()) & set(ref[2])) or text in ("Empty", "Unknown")
            else:
                # A text the schema does not type counts once the installed game ships an id of its spelling.
                if "_" not in text or text not in installed.ids:
                    continue
                there = text in line.ids
            counts["other"] += line is installed
            if not there:
                out.append("%s: %s is not in %s (%s)" % (where, text, words, line.version))
    notes.append("ids: %d blocks, %d of the game's prefabs and %d ids and files named by %d hub files, looked up in %s"
                 % (counts["block"], counts["prefab"], counts["other"], len(files),
                    " and ".join("%s (%s)" % (w, l.version) for w, l in lines)))
    return out, notes
