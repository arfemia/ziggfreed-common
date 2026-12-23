"""The light flood's rules, one small made case each. From the ziggfreed-common repository root:

    python -I -B -m unittest discover -s tools/buildkit -t tools/buildkit -p test_light.py
"""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from buildkit import blockinfo, light  # noqa: E402

BLOCKS = {
    "Wall": {},
    "Lamp": {"Opacity": "Transparent", "Light": {"Color": "#a62"},
             "State": {"Definitions": {"Off": {"Light": {"Color": "#000"}}}}},
    "Shut_Lamp": {"Light": {"Color": "#fff"}},
    "Tall_Lamp": {"Opacity": "Transparent", "Light": {"Color": "#aa6622"}, "HitboxType": "Two_Tall"},
    "Grate": {"Opacity": "Transparent"},
    "Pane": {"Opacity": "Semitransparent"},
    "Leaves": {"Opacity": "Cutout"},
}


class Info(blockinfo.BlockInfo):
    def __init__(self):
        super().__init__([])
        self._docs = {name: {"BlockType": block} for name, block in BLOCKS.items()}
        self._boxes["Two_Tall"] = [((0.0, 0.0, 0.0), (1.0, 2.0, 1.0))]


INFO = Info()


def shell(size, block="Wall"):
    """A closed box of `block`, its inside from 0 to `size` - 1 each way."""
    span = range(-1, size + 1)
    return {(x, y, z): (block, 0) for x in span for y in span for z in span
            if not all(0 <= v < size for v in (x, y, z))}


def tunnel(*path):
    """Solid all round the cells of `path`, which stay open."""
    return {(x + dx, y + dy, z + dz): ("Wall", 0) for x, y, z in path for dx in (-1, 0, 1) for dy in (-1, 0, 1)
            for dz in (-1, 0, 1) if (x + dx, y + dy, z + dz) not in path}


def flood(cells, **options):
    return light.flood(INFO, cells, **options)


class Flood(unittest.TestCase):
    def test_a_lamp_in_the_open_loses_a_level_a_step(self):
        room = shell(9)
        room[4, 4, 4] = ("Lamp", 0)
        levels = flood(room)
        self.assertEqual((10, 6, 2, 0), levels[4, 4, 4])
        self.assertEqual((7, 3, 0, 0), levels[4, 4, 1])
        self.assertEqual((6, 2, 0, 0), levels[2, 4, 2])     # a diagonal is two steps each

    def test_a_wall_stops_a_lamp_and_light_goes_round_it(self):
        room = shell(9)
        room[4, 4, 4] = ("Lamp", 0)
        wall = {(x, y, 5): ("Wall", 0) for x in range(9) for y in range(9)}
        self.assertEqual((0, 0, 0, 0), flood({**room, **wall})[4, 4, 6])
        del wall[4, 6, 5]
        self.assertEqual((4, 0, 0, 0), flood({**room, **wall})[4, 4, 6])

    def test_a_lamp_whose_block_is_solid_lights_only_itself(self):
        room = shell(5)
        room[2, 2, 2] = ("Shut_Lamp", 0)
        self.assertEqual({(0, 0, 0, 0)}, set(flood(room, sky=False).values()))
        self.assertFalse(light.lamps(INFO, room))

    def test_two_equal_lamps_do_not_add_up(self):
        room = shell(9)
        room[2, 4, 4] = room[6, 4, 4] = ("Lamp", 0)
        self.assertEqual((8, 4, 0, 0), flood(room)[4, 4, 4])

    def test_every_cell_of_a_big_lamp_glows(self):
        room = shell(9)
        room[4, 0, 4] = ("Tall_Lamp", 0)
        self.assertEqual((9, 5, 1, 0), flood(room)[4, 2, 4])

    def test_a_lamp_switched_off_is_dark(self):
        room = shell(5)
        room[2, 2, 2] = ("*Lamp_State_Definitions_Off", 0)
        self.assertEqual((0, 0, 0, 0), flood(room)[2, 2, 1])

    def test_daylight_falls_through_a_transparent_roof(self):
        room = shell(5)
        room[2, 5, 2] = ("Grate", 0)
        levels = flood(room)
        self.assertEqual(15, levels[2, 0, 2][3])
        self.assertEqual(14, levels[1, 0, 2][3])
        self.assertEqual(0, max(level[3] for level in flood(room, sky=False).values()))

    def test_a_semitransparent_roof_ends_daylight(self):
        room = shell(5)
        room[2, 5, 2] = ("Pane", 0)
        levels = flood(room)
        self.assertEqual([15, 13, 12, 11, 10, 9], [levels[2, y, 2][3] for y in range(5, -1, -1)])

    def test_a_roof_of_leaves_ends_daylight(self):
        room = shell(5)
        room[2, 5, 2] = ("Leaves", 0)
        levels = flood(room)
        self.assertEqual([15, 13, 12, 11, 10, 9], [levels[2, y, 2][3] for y in range(5, -1, -1)])

    def test_leaves_take_light_on_the_way_in_and_out(self):
        room = shell(9)
        room[2, 4, 4] = ("Lamp", 0)
        room.update({(3, y, z): ("Leaves", 0) for y in range(9) for z in range(9)})
        levels = flood(room)
        self.assertEqual((8, 6), (levels[3, 4, 4][0], levels[4, 4, 4][0]))

    def test_light_across_two_cube_borders_is_lost(self):
        """The lamp's only way to the last cell, which lies in its own cube, runs out through the next cube and back."""
        path = [(31, 0, 0), (32, 0, 0), (32, 0, 1), (32, 0, 2), (31, 0, 2)]
        cells = tunnel(*path)
        cells[path[0]] = ("Lamp", 0)

        def reds(**place):
            levels = flood(cells, sky=False, **place)
            return [levels[c][0] for c in path]

        self.assertEqual([10, 9, 8, 7, 6], reds())
        self.assertEqual([10, 9, 8, 7, 0], reds(origin=(0, 0, 0)))
        self.assertEqual([10, 9, 8, 7, 6], reds(origin=(16, 0, 0)))             # clear of every border
        self.assertEqual([10, 9, 8, 7, 6], reds(origin=(0, 0, 0), turns=2))
        self.assertEqual([10, 9, 8, 7, 0], reds(origin=(63, 0, 0), turns=2))
        with self.assertRaises(ValueError):
            reds(turns=2)

    def test_cubes_stack_upward_from_the_height_the_place_stands_at(self):
        """The same detour, out through a cube's roof and back."""
        path = [(0, 31, 0), (0, 32, 0), (1, 32, 0), (2, 32, 0), (2, 31, 0)]
        cells = tunnel(*path)
        cells[path[0]] = ("Lamp", 0)

        def reds(height):
            levels = flood(cells, sky=False, origin=(0, height, 0))
            return [levels[c][0] for c in path]

        self.assertEqual([10, 9, 8, 7, 0], reds(0))
        self.assertEqual([10, 9, 8, 7, 6], reds(16))
        self.assertEqual([10, 9, 8, 7, 0], reds(96))

    def test_a_turned_place_meets_the_cubes_where_its_turn_puts_it(self):
        path = [(31, 0, 0), (32, 0, 0), (32, 0, 1), (32, 0, 2), (31, 0, 2)]
        cells = tunnel(*path)
        cells[path[0]] = ("Lamp", 0)

        def reds(turns):
            levels = flood(cells, sky=False, origin=(16, 0, 0), turns=turns)
            return [levels[c][0] for c in path]

        self.assertEqual([10, 9, 8, 7, 6], reds(1))     # the detour runs from z -31 to -32, inside one cube
        self.assertEqual([10, 9, 8, 7, 0], reds(3))     # and here from z 31 to 32, over a border

    def test_light_hops_an_edge_between_cubes_over_the_walls_there(self):
        path = [(31, 0, 31), (32, 0, 32)]
        cells = tunnel(*path)
        cells[path[0]] = ("Lamp", 0)
        self.assertEqual((0, 0, 0, 0), flood(cells, sky=False)[path[1]])
        self.assertEqual((8, 4, 0, 0), flood(cells, sky=False, origin=(0, 0, 0))[path[1]])

    def test_a_hop_past_a_corner_costs_a_level_for_each_border(self):
        path = [(31, 31, 31), (32, 32, 32)]
        cells = tunnel(*path)
        cells[path[0]] = ("Lamp", 0)
        self.assertEqual((7, 3, 0, 0), flood(cells, sky=False, origin=(0, 0, 0))[path[1]])

    def test_a_cube_border_takes_what_the_blocks_beside_it_take(self):
        path = [(x, 0, 0) for x in range(30, 34)]
        cells = tunnel(*path)
        cells.update({(30, 0, 0): ("Lamp", 0), (31, 0, 0): ("Pane", 0), (32, 0, 0): ("Leaves", 0)})
        levels = flood(cells, sky=False, origin=(0, 0, 0))
        self.assertEqual([10, 9, 6, 4], [levels[c][0] for c in path])

    def test_a_fluid_glows_wherever_it_lies(self):
        self.assertEqual((8, 4, 0, 0), flood(shell(9), sky=False, glow={(4, 4, 4): (10, 6, 2)})[4, 4, 2])
        far = flood({(0, 0, 0): ("Wall", 0)}, sky=False, glow={(6, 0, 0): (10, 6, 2)})
        self.assertEqual((5, 1, 0, 0), far[1, 0, 0])

    def test_feet_on_a_slab_are_lit_by_the_cell_over_it(self):
        room = shell(5)
        room[2, 0, 2] = ("Wall", 0)         # what fills only half its cell is as solid to light
        room[2, 2, 2] = ("Lamp", 0)
        levels = flood(room)
        self.assertEqual((9, 5, 1, 0), light.at_feet(levels, (2, 0.5, 2)))
        self.assertEqual((7, 3, 0, 0), light.at_feet(levels, (1, 0.0, 2)))

    def test_dark_lists_the_footings_under_a_level(self):
        room = shell(9)
        room[4, 1, 4] = ("Lamp", 0)
        footings = [(4, 0.0, 4), (4, 0.0, 0), (0, 0.0, 0)]
        self.assertEqual([((0, 0.0, 0), 1), ((4, 0.0, 0), 5)], light.dark(flood(room), footings, 6))


if __name__ == "__main__":
    unittest.main()
