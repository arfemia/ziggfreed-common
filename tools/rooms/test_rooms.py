"""The room tools' structural gate (cards PD6, PD7a). Run from this folder or with discover:

    python -I -m unittest discover -s tools/rooms -t tools/rooms      (from the ziggfreed-common repository root)

- A door's At and Facing survive four turns, and one turn is the engine's (x, z) -> (z, -x).
- Every imported kit's every door can be met: it sits on its Box's outer face, another door shares its Kind, and a Cap
  room of that Kind exists that carries every tag the door's room carries.
- The importer re-run on unchanged vanilla input writes byte-identical files, the same bytes the repository ships.
  It needs vanilla's assets: HYTALE_ASSETS, or reference/shared-source/release/HytaleAssets in a folder above this one;
  without them that test is skipped.
- Every logic template's volumes, as the sample specs stamp them, use only trigger-volume Types, keys, event names and
  enum values the engine's own codecs read (the release source's builtin TriggerVolumes plugin, read once), and
  CommonLib's own Types the keys their sources declare; a missing source skips the check with the reason.
- The overlay placer never puts a block on a cell the base fills, and never lets a volume write one there; a door
  a spec seals is written ExitOnly; a door cut into a sealed base writes air only over its declared opening.
- A rune order puts a wrong rune out at every step, the first included; a room hint is said once per player.
- A skill lock with Branches stamps one volume per branch over the same cells, each tagged ZigWhere with its own
  Where, asking that Where and its own Requires, and saying only its own line.
- Two close crash pillars never watch the same cell, and a pillar's shatter notices read the others before it marks
  itself shattered.
- A season's dressing that stands in a player's way, hangs on nothing, is a container or names a mark no builder draws is
  refused by name, and one that does none of that draws with no change to the tool.
- A light walled in on every side is found in a painted place and in a drawing's own cells, a big lamp by what lies
  outside it alone, and glass, the unseen wall, leaves or a missing neighbour let its light out.
- A shifting floor's fallen section always rises again, and a settle's last write outlasts every write a crack still
  has pending, so no section is left down.
- The build kit (tools/buildkit), which consumers import on its own, imports nothing from this folder.
"""
import ast
import contextlib
import filecmp
import io
import os
import re
import shutil
import sys
import tempfile
import unittest

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path[:0] = [HERE, os.path.dirname(HERE)]

import build_room  # noqa: E402
import dress_hub  # noqa: E402
import hubkit  # noqa: E402
import import_kit  # noqa: E402
import logic_templates as lt  # noqa: E402
from buildkit import blockinfo, canvas  # noqa: E402
from buildkit import prefabio as pio  # noqa: E402

REPO = os.path.normpath(os.path.join(HERE, "..", ".."))
KITS = os.path.join(REPO, "zc-instance", "src", "main", "resources", "Server", "ZiggfreedCommon", "DungeonRooms",
                    "Kits")
CONFIG = os.path.join(HERE, "kits.json")


SPECS = os.path.join(HERE, "specs")
PALETTE = os.path.join(HERE, "palettes", "Crypt_Stone.json")


def find_assets():
    env = os.environ.get("HYTALE_ASSETS")
    if env and os.path.isdir(env):
        return env
    return blockinfo.find_reference(HERE, "HytaleAssets", ("Server", "Prefabs"))


def kit_rooms(kit):
    folder = os.path.join(KITS, kit)
    rooms = {}
    for fn in sorted(os.listdir(folder)):
        if fn.endswith(".json"):
            rooms[fn[:-5]] = pio.load_json(os.path.join(folder, fn))
    return rooms


def covers(cap_tags, room_tags):
    """True when the cap's Tags map holds every key and value of the room's (the engine's map: key -> values)."""
    return all(set(values) <= set(cap_tags.get(key, [])) for key, values in room_tags.items())


def shipped_kits():
    return sorted(k for k in pio.load_json(CONFIG)["Kits"] if os.path.isdir(os.path.join(KITS, k)))


class Turns(unittest.TestCase):
    def all_doors(self):
        doors = []
        for kit in shipped_kits():
            for room in kit_rooms(kit).values():
                doors.extend(room["Doors"])
        for facing in pio.FACINGS:
            doors.append({"At": {"X": 3, "Y": -2, "Z": -7}, "Facing": facing, "Kind": "Test"})
        return doors

    def test_a_door_survives_four_turns(self):
        for door in self.all_doors():
            turned = door
            seen = []
            for _ in range(4):
                turned = pio.rotate_door(turned, 1)
                seen.append((pio.xyz_tuple(turned["At"]), turned["Facing"]))
            self.assertEqual(turned, door)
            self.assertEqual(len(set(f for _, f in seen)), 4, "four turns face four ways")

    def test_one_turn_is_the_engines(self):
        self.assertEqual(pio.rotate_xz(1, 0, 1), (0, -1))
        self.assertEqual(pio.rotate_xz(0, 1, 1), (1, 0))
        self.assertEqual(pio.rotate_facing("North", 1), "West")
        self.assertEqual(pio.rotate_facing("East", 1), "North")
        door = {"At": {"X": 8, "Y": 0, "Z": -8}, "Facing": "East", "Kind": "K"}
        self.assertEqual(pio.rotate_door(door, 1), {"At": {"X": -8, "Y": 0, "Z": -8}, "Facing": "North", "Kind": "K"})

    def test_a_turned_door_stays_on_its_turned_box(self):
        for kit in shipped_kits():
            for rid, room in kit_rooms(kit).items():
                lo, hi = pio.xyz_tuple(room["Box"]["Min"]), pio.xyz_tuple(room["Box"]["Max"])
                for t in range(4):
                    blo, bhi = pio.rotate_box(lo, hi, t)
                    for door in room["Doors"]:
                        d = pio.rotate_door(door, t)
                        at = pio.xyz_tuple(d["At"])
                        out = pio.step(at, d["Facing"])
                        self.assertTrue(all(blo[i] <= at[i] <= bhi[i] for i in range(3)), "%s turn %d" % (rid, t))
                        self.assertFalse(all(blo[i] <= out[i] <= bhi[i] for i in range(3)), "%s turn %d" % (rid, t))


class KitDoors(unittest.TestCase):
    def test_every_door_finds_a_partner_kind_and_a_cap(self):
        kits = shipped_kits()
        self.assertTrue(kits, "no imported kit under " + KITS)
        for kit in kits:
            rooms = kit_rooms(kit)
            self.assertTrue(rooms, kit)
            doors_by_kind = {}
            caps_by_kind = {}
            for rid, room in rooms.items():
                for i, d in enumerate(room["Doors"]):
                    doors_by_kind.setdefault(d["Kind"], []).append((rid, i))
                if "Cap" in room["Roles"]:
                    self.assertEqual(len(room["Doors"]), 1, "a cap has one door: " + rid)
                    caps_by_kind.setdefault(room["Doors"][0]["Kind"], []).append(rid)
            for rid, room in rooms.items():
                lo, hi = pio.xyz_tuple(room["Box"]["Min"]), pio.xyz_tuple(room["Box"]["Max"])
                for i, d in enumerate(room["Doors"]):
                    at = pio.xyz_tuple(d["At"])
                    out = pio.step(at, d["Facing"])
                    where = "%s door %d %s %s" % (rid, i, at, d["Facing"])
                    self.assertTrue(all(lo[k] <= at[k] <= hi[k] for k in range(3)), where + " inside its Box")
                    self.assertFalse(all(lo[k] <= out[k] <= hi[k] for k in range(3)), where + " on its Box's face")
                    partners = [p for p in doors_by_kind[d["Kind"]] if p != (rid, i)]
                    self.assertTrue(partners, where + " shares its Kind " + d["Kind"] + " with another door")
                    self.assertTrue(caps_by_kind.get(d["Kind"]), where + " has a Cap of Kind " + d["Kind"])
                    tagged = [c for c in caps_by_kind[d["Kind"]] if covers(rooms[c]["Tags"], room["Tags"])]
                    self.assertTrue(tagged, where + " has a Cap carrying all its room's tags, so a tag filter that "
                                                    "admits the room admits the cap")


class Reimport(unittest.TestCase):
    def test_reimport_is_byte_identical(self):
        assets = find_assets()
        if assets is None:
            self.skipTest("vanilla assets not found (set HYTALE_ASSETS)")
        kits = shipped_kits()
        with tempfile.TemporaryDirectory() as a, tempfile.TemporaryDirectory() as b:
            for out in (a, b):
                import_kit.main(["--assets", assets, "--out", out] + sum((["--kit", k] for k in kits), []))
            for kit in kits:
                names = sorted(os.listdir(os.path.join(a, kit)))
                self.assertEqual(names, sorted(os.listdir(os.path.join(b, kit))), kit)
                shipped = sorted(fn for fn in os.listdir(os.path.join(KITS, kit)) if fn.endswith(".json"))
                self.assertEqual(names, shipped, kit + ": the shipped room files are the ones a fresh import writes")
                for fn in names:
                    fa, fb = os.path.join(a, kit, fn), os.path.join(b, kit, fn)
                    self.assertTrue(filecmp.cmp(fa, fb, shallow=False), fn + " differs between two runs")
                    with open(fa, "rb") as f:
                        fresh = f.read()
                    self.assertNotIn(b"\r\n", fresh, fn + " is written with LF line endings")
                    # A checkout may turn the shipped file's LF into CRLF (core.autocrlf), so compare it by lines.
                    with open(os.path.join(KITS, kit, fn), "rb") as f:
                        shipped_bytes = f.read().replace(b"\r\n", b"\n")
                    self.assertEqual(fresh, shipped_bytes, fn + " differs from the shipped file: re-run import_kit.py")


def load_spec(name):
    return pio.load_json(os.path.join(SPECS, name))


def sample_specs():
    return sorted(fn for fn in os.listdir(SPECS) if fn.endswith(".json"))


def build_sample(name, palette, assets):
    """The RoomBuild of one sample spec, or None for an overlay spec when vanilla's prefabs are not here."""
    spec = load_spec(name)
    base = base_room = None
    if "Base" in spec:
        if assets is None:
            return None
        base, base_room = build_room.load_base(spec, os.path.join(assets, "Server", "Prefabs"),
                                               [build_room.SHIPPED_ROOMS])
    rb = build_room.RoomBuild(spec, palette, base, base_room)
    rb.run()
    return rb


class TemplateCodecs(unittest.TestCase):
    """Every template, as the sample specs stamp it, against the codecs that read its volumes."""

    @classmethod
    def setUpClass(cls):
        import engine_codecs
        cls.ec = engine_codecs
        server = blockinfo.find_reference(HERE, "HytaleServer", ("builtin", "TriggerVolumes"))
        cls.codecs = None if server is None else engine_codecs.EngineCodecs(server, REPO)
        palette = build_room.Palette(pio.load_json(PALETTE))
        assets = find_assets()
        cls.builds = {}
        for name in sample_specs():
            rb = build_sample(name, palette, assets)
            if rb is not None:
                cls.builds[name] = rb

    def test_every_template_is_stamped_by_a_script_sample(self):
        used = set()
        for name in sample_specs():
            spec = load_spec(name)
            if "Base" not in spec:
                used.update(logic["Template"] for logic in spec.get("Logic", []))
        self.assertEqual(sorted(set(lt.TEMPLATES) - used), [],
                         "a script sample spec (built with no vanilla files) stamps every template, so the codec "
                         "check below always covers it")

    def test_samples_stay_in_their_room(self):
        for name, rb in sorted(self.builds.items()):
            self.assertEqual(rb.problems, [], name)
            self.assertEqual(lt.unscoped_keys(rb.entities), [], name + ": every MatchKey ends @room")
            self.assertEqual(lt.world_absolute_uses(rb.entities), [], name + ": no world-absolute position")

    def test_every_volume_uses_only_what_the_engine_reads(self):
        if self.codecs is None:
            self.skipTest("the release shared source (reference/shared-source/release/HytaleServer) is not here")
        problems, missing = [], {}
        for name, rb in sorted(self.builds.items()):
            for _, tv in lt.volumes(rb.entities):
                where = "%s %s" % (name, tv.get("Name"))
                self.check_volume(tv, where, problems, missing)
        for why, where in sorted(missing.items()):
            with self.subTest(type=why):
                self.skipTest("%s (first used by %s)" % (why, where))
        self.assertEqual(problems, [])

    def check_volume(self, tv, where, problems, missing):
        ec, codecs = self.ec, self.codecs
        for key, value in tv.items():
            if key in ("Effects", "RejectionEffects", "Conditions", "Shape", "Tags"):
                continue
            ec.check_value(codecs.volume, key, value, where, problems)
        shape = tv.get("Shape") or {}
        info = codecs.shapes.get(shape.get("Type"))
        if info is None:
            problems.append("%s: no shape Type %r" % (where, shape.get("Type")))
        else:
            for key, value in shape.items():
                if key != "Type":
                    ec.check_value(info, key, value, where + " shape", problems)
        for list_key, base in (("Effects", "TriggerEffect"), ("RejectionEffects", "TriggerEffect"),
                               ("Conditions", "TriggerCondition")):
            for part in tv.get(list_key) or []:
                info, why = codecs.type_of(base, part.get("Type"))
                if info is None:
                    if why.startswith("CommonLib"):
                        missing.setdefault(why, where)
                    else:
                        problems.append("%s: %s" % (where, why))
                    continue
                if part.get("Event") not in codecs.events:
                    problems.append("%s: %s fires on %r, an event the engine never raises" % (
                        where, part.get("Type"), part.get("Event")))
                for key, value in part.items():
                    if key not in ("Type", "Event"):
                        ec.check_value(info, key, value, "%s %s" % (where, part.get("Type")), problems)


def synthetic_base():
    """A small vanilla-like piece: a stone floor, walls, a ceiling, a pillar, and a south doorway 3 wide."""
    blocks = []
    for x in range(-3, 4):
        for z in range(-6, 1):
            for y in range(0, 5):
                edge = x in (-3, 3) or z in (-6, 0)
                doorway = z == 0 and -1 <= x <= 1 and 1 <= y <= 3
                pillar = (x, z) == (1, -3)
                solid = y in (0, 4) or (edge and not doorway) or pillar
                blocks.append(((x, y, z), {"name": "Rock_Stone" if solid else pio.EMPTY_BLOCK}))
    return pio.Prefab("synthetic", pio.prefab_doc((0, 0, 0), blocks))


SYNTHETIC_ROOM = {"Box": {"Min": {"X": -3, "Y": 0, "Z": -6}, "Max": {"X": 3, "Y": 4, "Z": 0}},
                  "Doors": [{"At": {"X": 0, "Y": 0, "Z": 0}, "Facing": "South", "Kind": "Test"}],
                  "Tags": {"Kit": ["Test"]}, "Fill": "Rock_Stone"}


def overlay_spec(**more):
    spec = {"Id": "Overlay_Test", "Base": {"Prefab": "Test.Base"}, "Overlay": "Test.Overlay", "Room": {"Roles": ["Room"]},
            "Closed": {"0": "Bars"},
            "Props": [{"At": {"X": -2, "Z": -5, "OnFloor": True}, "Slot": "Light"}],
            "Logic": [{"Template": "BrazierRelay", "Opens": [0],
                       "Braziers": [{"X": 2, "Z": -1, "OnFloor": True}, {"X": -2, "Z": -1, "OnFloor": True}]},
                      {"Template": "MemoryClue", "Canvas": {"X": -1, "Z": -3, "OnFloor": True},
                       "Variants": [[[0, 0], [0, 1]]]}]}
    spec.update(more)
    return spec


class OverlayPlacer(unittest.TestCase):
    """The overlay never puts a block on a cell the base fills, and never lets a volume write one there."""

    def setUp(self):
        self.palette = build_room.Palette(pio.load_json(PALETTE))
        self.base = synthetic_base()

    def build(self, spec):
        rb = build_room.RoomBuild(spec, self.palette, self.base, SYNTHETIC_ROOM)
        rb.run()
        return rb

    def assert_on_free_cells(self, rb, base, what):
        free = build_room.BaseGround(base).free_cells
        on_filled = sorted(c for c in rb.slots if c not in free)
        self.assertEqual(on_filled, [], what + ": overlay blocks on cells the base fills")
        written = sorted(c for _, c in lt.placed_cells(rb.entities) if c not in free)
        self.assertEqual(written, [], what + ": volumes writing blocks into cells the base fills")

    def test_an_overlay_fits_on_the_base_s_free_cells(self):
        rb = self.build(overlay_spec())
        self.assertEqual(rb.problems, [])
        self.assert_on_free_cells(rb, self.base, "synthetic")
        self.assertEqual(rb.slots[(-2, 1, -5)], "Light", "OnFloor puts a prop in the air cell over the floor")
        self.assertEqual(sorted(c for c, s in rb.slots.items() if s == "Bars"),
                         sorted((x, y, 0) for y in (1, 2, 3) for x in (-1, 0, 1)),
                         "a closed doorway fills exactly the doorway's free cells")
        room = rb.room()
        self.assertEqual((room["Prefab"], room["Overlay"]), ("Test.Base", "Test.Overlay"))
        self.assertEqual(room["Fill"], "Rock_Stone", "the base room's Fill carries over")
        self.assertIs(room["Doors"][0].get("ExitOnly"), True, "a sealed door is one the layout never enters by")

    def test_a_tall_block_writes_its_filler_cells(self):
        doc = pio.load_json(PALETTE)
        doc["Slots"]["Tall"] = {"Block": "Rock_Stone", "Height": 3}
        rb = build_room.RoomBuild(overlay_spec(Props=[{"At": {"X": -2, "Z": -5, "OnFloor": True}, "Slot": "Tall"}]),
                                  build_room.Palette(doc), self.base, SYNTHETIC_ROOM)
        rb.run()
        blocks = {(b["x"], b["y"], b["z"]): b for b in rb.prefab()["blocks"]}
        own = blocks[(-2, 1, -5)]
        self.assertNotIn("filler", own, "the block's own cell is no filler")
        for k in (1, 2):
            above = blocks[(-2, 1 + k, -5)]
            self.assertEqual((above["name"], above["filler"]), (own["name"], k << 10),
                             "the cell %d above is the block's filler, as the engine packs it" % k)
        self.assertNotIn((-2, 4, -5), blocks, "a block three cells tall writes two fillers, no more")

    def test_a_block_on_a_filled_cell_is_refused(self):
        cases = {
            "a prop in a wall": overlay_spec(Props=[{"At": {"X": -3, "Y": 1, "Z": -2}, "Slot": "Light"}]),
            "a template block in the pillar": overlay_spec(Logic=[{"Template": "BrazierRelay",
                                                                   "Braziers": [{"X": 1, "Y": 2, "Z": -3}]}]),
            "a fill over the floor": overlay_spec(Shapes=[{"Op": "Fill", "Slot": "Floor", "Min": {"X": 0, "Y": 0, "Z": -2},
                                                           "Max": {"X": 0, "Y": 1, "Z": -2}}]),
            "a carve": overlay_spec(Shapes=[{"Op": "Carve", "Min": {"X": 0, "Y": 1, "Z": -2},
                                             "Max": {"X": 0, "Y": 1, "Z": -2}}]),
        }
        for what, spec in cases.items():
            with self.subTest(what):
                with self.assertRaises(build_room.BuildError):
                    self.build(spec)

    def test_a_cut_door_carves_air_only_in_its_declared_opening(self):
        south = {"At": {"X": 0, "Y": 0, "Z": 0}, "Facing": "South", "Kind": "Test"}
        east = {"At": {"X": 3, "Y": 0, "Z": -3}, "Facing": "East", "Kind": "Test", "Width": 1, "Height": 2, "Cut": True}
        rb = self.build(overlay_spec(Doors=[south, east]))
        self.assertEqual(rb.problems, [])
        self.assertEqual(sorted(rb.cuts), [(3, 1, -3), (3, 2, -3)], "the cut is the declared opening and no more")
        self.assertTrue(all(self.base.solid_at(c) for c in rb.cuts), "the cut opens the base's own wall")
        free = build_room.BaseGround(self.base).free_cells
        self.assertEqual(sorted(c for c in rb.slots if c not in free and c not in rb.cuts), [],
                         "every other overlay block still stands on a free cell")
        listed = {(b["x"], b["y"], b["z"]): b["name"] for b in rb.prefab()["blocks"]}
        self.assertEqual([listed[c] for c in sorted(rb.cuts)], [pio.EMPTY_BLOCK] * 2,
                         "the overlay lists the cut as air, which the painter writes over the base")
        cut = [d for d in rb.room()["Doors"] if d["Facing"] == "East"]
        self.assertEqual(len(cut), 1, "the cut door is one of the room's doors")
        self.assertNotIn("ExitOnly", cut[0], "a cut door is a way in")
        with self.assertRaises(build_room.BuildError):
            self.build(overlay_spec(Doors=[south, dict(east, Closed="Bars")]))

    def test_a_volume_writing_into_a_filled_cell_is_a_problem(self):
        spec = overlay_spec(Logic=[{"Template": "MemoryClue", "Canvas": {"X": 1, "Y": 2, "Z": -3},
                                    "Variants": [[[0, 0]]]}])
        rb = self.build(spec)
        self.assertTrue(any("a cell the base fills" in p for p in rb.problems), rb.problems)

    def test_the_sample_overlays_sit_inside_their_bases(self):
        assets = find_assets()
        if assets is None:
            self.skipTest("vanilla assets not found (set HYTALE_ASSETS)")
        overlays = [n for n in sample_specs() if "Base" in load_spec(n)]
        self.assertTrue(overlays, "the samples include an overlay spec")
        for name in overlays:
            rb = build_sample(name, self.palette, assets)
            self.assertEqual(rb.problems, [], name)
            self.assert_on_free_cells(rb, rb.base, name)


class PuzzleLogic(unittest.TestCase):
    def ctx(self):
        palette = build_room.Palette(pio.load_json(PALETTE))
        return {"doors": [], "slot": palette.main_block, "name": "T_", "box": ((-5, 0, -5), (5, 5, 5))}

    def test_a_wrong_first_rune_is_put_out(self):
        params = {"Runes": [{"X": 0, "Y": 1, "Z": -2}, {"X": 2, "Y": 1, "Z": -2}, {"X": 4, "Y": 1, "Z": -2}],
                  "Glyphs": ["Rune_A", "Rune_B", "Rune_C"], "Lit": ["Rune_A_Lit", "Rune_B_Lit", "Rune_C_Lit"],
                  "Variants": [[2, 0, 1]], "Milestone": ""}
        made = lt.rune_order(params, self.ctx())
        controller = [tv for _, tv in lt.volumes(made.entities) if tv["Name"].startswith("T_Runes_")][0]
        for k, rune in enumerate([2, 0, 1]):
            wrong = [c.get("Entry", 0) for c in controller["Conditions"]
                     if c.get("TagKey") == "Rune" and c.get("Comparison") == "NotEquals" and c["TagValue"] == str(rune)]
            self.assertEqual(len(wrong), 1, "step %d has a wrong-rune entry" % k)
            entry = wrong[0]
            self.assertIn(str(k), [c["TagValue"] for c in controller["Conditions"]
                                   if c.get("Entry", 0) == entry and c.get("TagKey") == "Step"])
            puts_out = [e for e in controller["Effects"] if e.get("Entry", 0) == entry and e["Type"] == "ReplaceBlockType"]
            self.assertEqual(len(puts_out), 3, "a wrong rune at step %d puts every rune out" % k)

    def test_a_door_lock_fills_exactly_its_doorway(self):
        ctx = self.ctx()
        opening = [(0, 1, 0), (0, 2, 0), (0, 3, 0), (1, 1, 0), (1, 2, 0), (-1, 2, 0)]
        ctx["doors"] = [{"Opening": opening}]
        made = lt.skill_lock({"Lock": {"Door": 0}, "Param": "Level_Mining", "Min": 10,
                              "HintKey": "server.test.lock"}, ctx)
        self.assertEqual(sorted(made.blocks), sorted(opening), "the lock stands in every doorway cell, no other")
        tv = made.entities[0]["Components"]["TriggerVolume"]
        swapped = sorted((e["Offset"]["X"], e["Offset"]["Y"], e["Y"]) for e in tv["Effects"]
                         if e["Type"] == "ReplaceBlockType")
        self.assertEqual(len(swapped), 3, "opening it swaps the doorway column by column")

    def test_a_two_branch_lock_stamps_one_volume_per_server_each_with_its_own_line(self):
        with_mod = {"Factors": [{"Factor": "hytale:mod_installed", "Param": "Example:Skills", "Min": 1}]}
        without = {"Factors": [{"Factor": "hytale:mod_installed", "Param": "Example:Skills", "Max": 0}]}
        tool = {"Factors": [{"Factor": "hytale:tool_tier", "Param": "Rocks", "Min": 1}]}
        lock = {"Min": {"X": 0, "Y": 1, "Z": 0}, "Max": {"X": 0, "Y": 2, "Z": 0}}
        made = lt.skill_lock({"Lock": lock, "Branches": [
            {"Where": with_mod, "Param": "Level_Mining", "Min": 20, "HintKey": "server.test.level"},
            {"Where": without, "Requires": tool, "HintKey": "server.test.tool"}]}, self.ctx())
        vols = [tv for _, tv in lt.volumes(made.entities)]
        self.assertEqual(len(vols), 2, "one lock volume per branch")
        self.assertEqual(sorted(made.blocks), [(0, 1, 0), (0, 2, 0)], "the lock's blocks are placed once")
        level = {"Factors": [{"Factor": "hytale:stat", "Param": "Level_Mining", "Min": 20}]}
        for tv, where, asks, line in ((vols[0], with_mod, level, "server.test.level"),
                                      (vols[1], without, tool, "server.test.tool")):
            self.assertEqual(lt.json.loads(tv["Tags"][lt.WHERE_KEY]), where, "the tag carries the branch's Where")
            self.assertEqual([e["Message"] for e in tv["RejectionEffects"]], [line], "each says its own line alone")
            asked = [c["Requires"] for c in tv["Conditions"] if c["Type"] == "ZigRequires"]
            self.assertEqual(asked, [where, asks], "each opens only by its own server's Where and its own Requires")
        self.assertEqual(vols[0]["Effects"], vols[1]["Effects"], "both open the lock the same way")
        self.assertNotIn("Level", vols[1]["Tags"], "a branch with no level names none")
        single = lt.skill_lock({"Lock": lock, "Param": "Level_Mining", "Min": 20, "HintKey": "server.test.level"},
                               self.ctx())
        self.assertNotIn(lt.WHERE_KEY, single.entities[0]["Components"]["TriggerVolume"]["Tags"],
                         "a lock with no branches is placed on every server")
        for bad in ({"Lock": lock, "Branches": [{"Where": with_mod, "Param": "Level_Mining", "Min": 20,
                                                 "HintKey": "server.test.level"}]},
                    {"Lock": lock, "HintKey": "server.test.level", "Branches": [
                        {"Where": with_mod, "Requires": tool, "HintKey": "a"},
                        {"Where": without, "Requires": tool, "HintKey": "b"}]},
                    {"Lock": lock, "Branches": [{"Requires": tool, "HintKey": "a"},
                                                {"Where": without, "Requires": tool, "HintKey": "b"}]}):
            with self.assertRaises(ValueError):
                lt.skill_lock(bad, self.ctx())

    def test_a_room_hint_is_said_once_per_player(self):
        made = lt.room_hint({"HintKey": "server.test.hint"}, self.ctx())
        tv = made.entities[0]["Components"]["TriggerVolume"]
        self.assertEqual([(e["Event"], e["Type"], e["Message"]) for e in tv["Effects"]],
                         [("ENTER", "SendMessage", "server.test.hint")])
        self.assertGreaterEqual(tv["Cooldown"], 3600.0, "a per-player cooldown longer than a run")
        self.assertNotIn("CooldownMode", tv, "the engine's default cooldown is per entity")
        plates = lt.pressure_plates({"Plates": [{"X": 0, "Y": 1, "Z": 0}], "HintKey": "server.test.plates"},
                                    self.ctx())
        self.assertEqual(sum(1 for _, v in lt.volumes(plates.entities) if v["Name"] == "T_Hint"), 1,
                         "a puzzle's HintKey stamps the room hint")


LAMP_POST = "Monuments.Encounter.City_Ruins.Lampposts.City.Encounter_City_Ruins_City_002"    # stone and a lamp, no tree
LOOSE_LAMP_POST = LAMP_POST[:-1] + "1"    # its lanterns are of a kind that stands, and they stand on nothing


class Dressing(unittest.TestCase):
    """dress_hub's refusals, on the hub as its files on disk draw it."""

    @classmethod
    def setUpClass(cls):
        if find_assets() is None:
            raise unittest.SkipTest("vanilla assets not found (set HYTALE_ASSETS)")
        cls.server = os.path.join(tempfile.gettempdir(), "zc-dressing-test", "Server")
        cls.hub = dress_hub.Hub(cls.server)

    def found(self, *pieces, **extra):
        spec = dict(extra, Season="Test", Pieces=[dict({"On": "Zc_Hub_Concourse"}, **p) for p in pieces])
        targets = dress_hub.draw(self.hub, spec, {})
        with contextlib.redirect_stdout(io.StringIO()):
            return "\n".join(dress_hub.problems(self.hub, spec, targets, {}, self.server))

    def test_a_season_is_only_a_spec(self):
        self.assertEqual("", self.found(
            {"At": "Planter_*", "Block": "Deco_Halloween_Pumpkin_Scary"},
            {"At": "Gate_*", "Run": "Deco_Halloween_Lights"},
            {"On": "Streets", "At": "Street_Lamp_*", "Block": "Deco_Halloween_Pumpkin_Lamp_Orange"}))

    def test_what_stands_in_the_way_is_refused(self):
        pumpkin = "Deco_Halloween_Pumpkin_Scary"
        said = self.found(
            {"At": "Gate_South", "Block": pumpkin, "Shift": {"Out": 2}},
            {"At": "Map_Board", "Block": pumpkin, "Shift": {"Out": 1}},
            {"At": "Garden_Tree_North_West", "Block": pumpkin, "Shift": {"Right": 2, "Out": 3}},
            {"At": "Garden_Tree_North_West", "Block": "Furniture_Christmas_Chest_Small_Red", "Shift": {"Right": -3}},
            {"At": "Garden_Tree_South_West", "Clear": True, "Block": "WinterHoliday_Stocking", "Up": 3,
             "Shift": {"Right": 3}},
            SwitchesFrom=4)
        for part in ("on the way Way_Avenue_South", "Zc_Hub_Concourse's spot Map", "before the Zc_Hub_Lore_Kweebec",
                     "is a container", "WinterHoliday_Stocking at (-28, 4, 24) hangs on nothing",
                     "can be switched off by hand below row 4"):
            self.assertIn(part, said)

    def test_what_nothing_holds_is_refused(self):
        said = self.found({"At": "Garden_Tree_North_West", "Block": "Deco_Halloween_Pumpkin_Scary",
                           "Shift": {"Up": 8, "Out": 9}},
                          {"At": "Gate_East", "Run": "WinterHoliday_Garland", "Shift": {"Up": 9}},
                          {"At": "Garden_Tree_North_West", "Block": "Wood_Fir_Trunk_Full",
                           "Shift": {"Right": 5, "Up": 8, "Out": 13}})
        self.assertIn("Deco_Halloween_Pumpkin_Scary at (-25, 9, -16) has no ground under it", said)
        self.assertIn("is fixed to nothing", said)
        self.assertIn("Wood_Fir_Trunk_Full at (-20, 9, -12) has no ground under it", said)
        # The bank of full moss behind the garden's tree holds more moss up: it is ground, never open.
        with self.assertRaisesRegex(canvas.DrawError, "lands on Plant_Moss_Block_Yellow"):
            self.found({"At": "Garden_Tree_North_West", "Block": "Soil_Snow_Half", "Shift": {"Right": 0, "Out": 3}})

    def test_rows_of_marks_hang_their_lines_in_different_orders(self):
        names = ["Span_%s_%d" % (row, n) for row in ("East", "North", "South", "West") for n in range(1, 13)]
        orders = [tuple(dress_hub.turn_of("Span_%s_%d" % (row, n), names, 3) for n in range(1, 13))
                  for row in ("East", "North", "South", "West")]
        self.assertEqual(4, len(set(orders)))
        for order in orders:
            self.assertTrue(all(a != b for a, b in zip(order, order[1:])))

    def test_what_hangs_from_a_lamp_keeps_clear_of_a_rider(self):
        t, kept = dress_hub.Target(self.hub, "Streets", "Test.Hub.Streets"), self.hub.kept_open()
        for name, m in t.named("Street_Lamp_*"):
            c, _ = dress_hub.room_on(t, m, 4)
            if c:
                self.assertNotIn(t.world(c), kept, name)
                self.assertFalse(t.low(c), name)
        open_cell = next((x, 4, z) for x in range(36, 44) for z in range(-32, 32)
                         if not any((x, y, z) in t.now for y in range(1, 5)))
        under = (open_cell[0], 1, open_cell[2])
        for block, low in (("Rock_Marble_Cobble_Half", False), ("Plant_Leaves_Fir", False), ("Plant_Petals_Yellow", True),
                           ("Plant_Flower_Bushy_White", True), ("Plant_Moss_Rug_Green", True),
                           ("Wood_Goldenwood_Fence", True)):
            t.now[under] = (block, 0)
            self.assertEqual(low, t.low(open_cell), block)

    def test_every_other_lamp_with_room_carries_a_wreath(self):
        t = dress_hub.Target(self.hub, "Streets", "Test.Hub.Streets")
        marks = t.named("Street_Lamp_*")
        rows = {}
        for name, m in sorted(marks, key=lambda nm: (nm[1]["Cell"]["X"], nm[1]["Cell"]["Z"])):
            if dress_hub.room_on(t, m, 4)[0]:
                rows.setdefault((m["Front"], m["Cell"]["X" if m["Front"] in "EW" else "Z"]), []).append(name)
        kept = {name for name, _ in dress_hub.one_in_every(t, marks, {"Up": 3, "Every": 2})}
        self.assertTrue(rows)
        for names in rows.values():
            self.assertEqual(names[::2], [n for n in names if n in kept])

    def test_a_line_and_a_ring_are_held_as_a_whole_and_clear_a_rider(self):
        line = {"Blocks": ["WinterHoliday_Garland"], "Sag": 3}
        ring = {"Width": 5, "Blocks": ["Plant_Leaves_Fir"]}
        self.assertEqual("", self.found({"On": "Streets", "At": "Street_Span_*", "Up": 8, "Line": [line, dict(line, Sag=2)]},
                                        {"At": "Main_Gate_Cloth_East", "Wreath": ring, "Up": 5, "Shift": {"Out": 1}}))
        said = self.found({"On": "Streets", "At": "Street_Span_West_6", "Up": 7, "Line": line},
                          {"At": "Gate_South", "Wreath": dict(ring, Width=6), "Up": 15, "Shift": {"Out": 2}})
        self.assertRegex(said, "WinterHoliday_Garland at .* stands on the way .*, in the five rows over it")
        self.assertIn("the wreath on Gate_South has nothing behind it", said)
        said = self.found({"At": "Gate_South", "Wreath": dict(ring, Width=6), "Up": 9, "Shift": {"Out": 2}})
        self.assertRegex(said, "the wreath on Gate_South has only .* cells behind it")
        with self.assertRaisesRegex(canvas.DrawError, "finds nothing at both ends"):
            self.found({"On": "Streets", "At": "Street_Span_West_6", "Up": 12, "Line": line})

    def test_any_prefab_may_stand_where_a_tree_was_cleared(self):
        self.assertEqual("", self.found({"At": "Planter_North_West_1", "Clear": True, "Prefab": LAMP_POST}))

    def test_a_cleared_tree_leaves_the_lamp_post_it_leans_over(self):
        spec = {"Season": "Test", "Pieces": [
            {"On": "Zc_Hub_Concourse", "At": "Planter_North_West_1", "Clear": True, "Prefab": LAMP_POST}]}
        target = dress_hub.draw(self.hub, spec, {})[0]
        post = pio.xyz_tuple(target.marks["Avenue_Lamp_North_West"]["Cell"])
        self.assertIn("Trunk", target.now[post][0])
        self.assertNotIn(post, target.cv.cells)

    def test_a_light_nothing_holds_is_refused(self):
        said = self.found({"At": "Planter_North_West_1", "Clear": True, "Prefab": LOOSE_LAMP_POST})
        self.assertIn("using the Furniture_Human_Ruins_Lantern", said)
        self.assertIn("drops it, for nothing holds it", said)

    def test_a_dressing_file_no_piece_draws_and_a_misspelt_id_are_refused(self):
        folder = tempfile.mkdtemp()
        self.addCleanup(shutil.rmtree, folder)
        server = os.path.join(folder, "Server")
        store = os.path.join(server, "ZiggfreedCommon")
        pio.write_json(os.path.join(store, "HubDistricts", "Test_Concourse.json"), {
            "Season": "Test", "Dresses": {"District": "Zc_Hub_Concourse", "Environment": "Test_No_Environment"},
            "Prefab": {"Base": "Test.Concourse"}, "Anchors": [{"Name": "Here", "At": {"X": -19, "Y": 1, "Z": -25}}]})
        pio.write_json(os.path.join(store, "HubDistricts", "Test_Streets.json"), {
            "Season": "Test", "Dresses": {"Streets": True}, "Prefab": {"Base": "Test.Streets"}})
        pio.write_json(os.path.join(store, "NpcPlacements", "Test_Props.json"), {
            "Anchor": {"Custom": {"Provider": "ziggfreedcommon:hub",
                                  "Params": {"District": "Test_Concourse", "Anchor": "Here"}}},
            "Props": [{"Item": "Test_No_Item"}]})
        spec = {"Season": "Test", "Pieces": [{"On": "Zc_Hub_Concourse", "At": "Gate_*", "Run": "Deco_Halloween_Lights"}]}
        files = dress_hub.dressings(server, "Test")
        with self.assertRaisesRegex(canvas.DrawError, "Test_Streets"):
            dress_hub.draw(self.hub, spec, files)
        del files["Streets"]
        targets = dress_hub.draw(self.hub, spec, files)
        with contextlib.redirect_stdout(io.StringIO()) as notes:
            said = "\n".join(dress_hub.problems(self.hub, spec, targets, files, server))
        if "looked up in the installed game" in notes.getvalue():    # needs the workspace's index
            self.assertIn("Test_No_Item is not in the installed game", said)
            self.assertIn("Test_No_Environment is not in the installed game", said)

    def test_a_missing_mark_and_a_misspelt_key_stop_the_tool(self):
        with self.assertRaisesRegex(canvas.DrawError, "has no mark Gate_Nort"):
            self.found({"At": "Gate_Nort", "Run": "Deco_Halloween_Lights"})
        path = os.path.join(tempfile.mkdtemp(), "spec.json")
        self.addCleanup(shutil.rmtree, os.path.dirname(path))
        pio.write_json(path, {"Season": "Test", "Pieces": [
            {"On": "Streets", "At": "Street_Lamp_*", "Block": "Deco_Halloween_Pumpkin_Scary", "Clera": True}]})
        with self.assertRaisesRegex(canvas.DrawError, "Clera"):
            dress_hub.read_spec(path)


class ClosedIn(unittest.TestCase):
    """hubkit.closed_in, on made places."""

    LAMP, TALL, STONE = "Furniture_Kweebec_Lantern", "Furniture_Dungeon_Earth_Brazier", "Rock_Stone"    # TALL: two cells, Solid

    def test_a_light_is_walled_in_only_by_what_stops_light_round_all_of_it(self):
        if find_assets() is None:
            self.skipTest("vanilla assets not found (set HYTALE_ASSETS)")
        info = blockinfo.BlockInfo([blockinfo.vanilla_server(HERE)])
        up = pio.pack_filler(0, 1, 0)

        def shut(lamp, painted, **other):
            """Is `lamp` at (0, 0, 0) walled in, stone all round but for `other` {a side: its block, None for air}?"""
            body = [(0, 0, 0)] + ([(0, 1, 0)] if lamp == self.TALL else [])
            cells = {(x, y, z): (self.STONE, 0, 0, 0) for x in (-1, 0, 1) for y in (-1, 0, 1, 2) for z in (-1, 0, 1)}
            cells.update({c: (lamp, 0, up if c[1] else 0, 0) for c in body})
            for side, block in other.items():
                at = {"east": (1, 0, 0), "above": (0, len(body), 0)}[side]
                cells.pop(at)
                if block:
                    cells[at] = (block, 0, 0, 0)
            if not painted:     # a drawing's own cells: a big block is its one cell
                cells = {c: b[:2] for c, b in cells.items() if not b[2]}
            return len(hubkit.closed_in(info, "here", cells))

        for painted in (True, False):
            for lamp in (self.LAMP, self.TALL):
                self.assertEqual(1, shut(lamp, painted), lamp)
                for block in (None, "Glass_Test_White", "Barrier", "Plant_Leaves_Oak"):
                    for side in ("east", "above"):
                        self.assertEqual(0, shut(lamp, painted, **{side: block}), (lamp, side, block))
            self.assertEqual(1, shut(self.LAMP, painted, east=self.TALL), "a big block's own cell")
        # The far cell of a big block stops light, where a drawing leaves it out and where a painted place lists it.
        ring = {(1, 0, 0), (-1, 0, 0), (0, 0, 1), (0, 0, -1), (0, 1, 0)}
        drawn = {**{c: (self.STONE, 0) for c in ring}, (0, 0, 0): (self.LAMP, 0), (0, -2, 0): (self.TALL, 0)}
        place = {c: b + (0, 0) for c, b in drawn.items()}
        self.assertEqual(1, len(hubkit.closed_in(info, "here", drawn)))
        self.assertEqual(0, len(hubkit.closed_in(info, "here", place)), "the place lists no block in that cell")
        place[(0, -1, 0)] = (self.TALL, 0, up, 0)
        self.assertEqual(1, len(hubkit.closed_in(info, "here", place)))


class ArenaLogic(unittest.TestCase):
    def ctx(self):
        palette = build_room.Palette(pio.load_json(PALETTE))
        return {"doors": [], "slot": palette.main_block, "name": "T_", "box": ((-12, 0, -12), (12, 8, 12))}

    @staticmethod
    def cells(box):
        (x0, y0, z0), (x1, y1, z1) = box
        return {(x, y, z) for x in range(x0, x1 + 1) for y in range(y0, y1 + 1) for z in range(z0, z1 + 1)}

    def test_close_pillars_never_share_a_watched_cell_and_a_lone_one_keeps_its_reach(self):
        lone = {"Min": {"X": 6, "Y": 0, "Z": 6}, "Max": {"X": 7, "Y": 5, "Z": 7}}
        near = {"Min": {"X": -8, "Y": 0, "Z": -8}, "Max": {"X": -7, "Y": 5, "Z": -7}}
        rim = {"Min": {"X": -10, "Y": 2, "Z": -7}, "Max": {"X": -10, "Y": 7, "Z": -7}}
        boxes = lt.pillar_boxes([lone, near, rim], 2)
        self.assertEqual(boxes[0], ((4, 0, 4), (9, 5, 9)), "a pillar with no neighbour is watched Reach blocks round")
        self.assertFalse(self.cells(boxes[1]) & self.cells(boxes[2]), "two close pillars split the gap between them")
        for box, pillar in ((boxes[1], near), (boxes[2], rim)):
            plo, phi = lt.region(pillar)
            self.assertTrue(self.cells((plo, phi)) <= self.cells(box), "a pillar's own cells stay watched")

    def test_the_pillar_notices_read_the_others_before_the_shatter_marks_this_one(self):
        pillars = [{"Min": {"X": x, "Y": 0, "Z": 0}, "Max": {"X": x, "Y": 4, "Z": 0}} for x in (-8, 0, 8)]
        made = lt.crash_pillars({"Tag": "T_Arena", "Pillars": pillars, "Effect": "Mark", "Crash": "Root_Crash",
                                 "Cracked": "Rock_Stone_Cobble", "Stump": "Rock_Stone_Cobble_Half", "Reach": 2,
                                 "ShatterMoment": "Shattered", "LastMoment": "None_Left"}, self.ctx())
        for _, tv in lt.volumes(made.entities):
            notices = {e["Moment"]: e["Entry"] for e in tv["Effects"] if e["Type"] == "ZigFeedback"}
            shatter = {e["Entry"] for e in tv["Effects"] if e["Type"] == "ModifyTags" and e["TagValue"] == "Shattered"}
            self.assertEqual(len(shatter), 1)
            self.assertTrue(all(entry < min(shatter) for entry in notices.values()),
                            "the volume's entries run in order, so each notice reads the pillars first")
            counts = {c["Entry"]: c for c in tv["Conditions"] if c.get("Source") == "Radius"}
            self.assertEqual(counts[notices["None_Left"]]["MinimumCount"], 2, "the last: every other one shattered")
            self.assertFalse(counts[notices["None_Left"]]["Inverted"])
            self.assertTrue(counts[notices["Shattered"]]["Inverted"], "one of several: not every other one yet")
            self.assertTrue(counts[notices["Shattered"]]["MatchKey"].endswith(lt.ROOM), "it counts its own room's")

    def test_a_fallen_section_always_rises_and_a_settle_outlasts_its_pending_writes(self):
        sections = [{"Min": {"X": x, "Y": 0, "Z": 0}, "Max": {"X": x + 2, "Y": 0, "Z": 2}, "Slot": "Tile"}
                    for x in (-6, 0)]
        made = lt.shifting_floor({"Tag": "T_Arena", "Sections": sections, "Orders": [[0, 1], [1, 0]],
                                  "Crack": "Rock_Stone_Cobble", "GlowBlock": "Rock_Crystal_Void_Block",
                                  "Warn": 3, "Down": 24}, self.ctx())
        floor = [tv for _, tv in lt.volumes(made.entities) if "_Section_" in tv["Name"]]
        self.assertEqual(len(floor), 2)
        for tv in floor:
            swaps = {(tuple(e["FromBlockTypes"]), e["ToBlockType"], e["Delay"]) for e in tv["Effects"]
                     if e["Type"] == "ReplaceBlockType" and e.get("Entry") == 1}
            self.assertIn((("Rock_Stone_Cobble",), lt.EMPTY, 3.0), swaps, "only cracked stone falls")
            self.assertIn(((lt.EMPTY,), "Rock_Stone_Brick_Smooth", 27.0), swaps, "every fall is followed by a rise")
            pending = max(e["Delay"] for e in tv["Effects"] if e.get("Entry") == 1 and e["Type"] == "ModifyTags")
            for entry in (2, 3, 4):
                last = max(e["Delay"] for e in tv["Effects"] if e.get("Entry") == entry and e["Type"] == "ModifyTags")
                self.assertGreater(last, pending, "a settle's last write lands after a crack's last pending one")
        clocks = [tv for _, tv in lt.volumes(made.entities) if "_Clock_" in tv["Name"]]
        self.assertEqual(sorted(tv["Tags"][lt.VARIANT_KEY] for tv in clocks), ["Floor:1", "Floor:2"],
                         "one clock per order, so the run's seed picks one")


class BuildKit(unittest.TestCase):
    def test_the_kit_imports_nothing_from_the_rooms(self):
        rooms = {fn[:-3] for fn in os.listdir(HERE) if fn.endswith(".py")} | {os.path.basename(HERE)}
        kit = os.path.dirname(canvas.__file__)
        for fn in sorted(f for f in os.listdir(kit) if f.endswith(".py")):
            with open(os.path.join(kit, fn), encoding="utf-8") as f:
                tree = ast.parse(f.read())
            names = set()
            for node in ast.walk(tree):
                if isinstance(node, ast.Import):
                    names.update(part for a in node.names for part in a.name.split("."))
                elif isinstance(node, ast.ImportFrom):
                    names.update((node.module or "").split("."), (a.name for a in node.names))
            self.assertEqual(names & rooms, set(), fn)


if __name__ == "__main__":
    unittest.main()
