"""The support test's port (support.py) on small made places of the game's own blocks. From the ziggfreed-common
repository root:

    python -I -B -m unittest discover -s tools/buildkit -t tools/buildkit -p test_support.py
"""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from buildkit import blockinfo, prefabio, support  # noqa: E402

INFO = blockinfo.BlockInfo([blockinfo.vanilla_server(os.path.dirname(os.path.abspath(__file__)))])
STANDING, HANGING = "Deco_Lantern", "Deco_Lantern_Ceiling"
FULL, HALF, LEAVES, TRUNK = "Rock_Marble_Cobble", "Rock_Marble_Cobble_Half", "Plant_Leaves_Oak", "Wood_Oak_Trunk_Full"
REACH = 4               # how far the game's leaves hold from a trunk


def place(blocks, marked=()):
    """{cell: name} as a painter leaves it: placed as decoration in the cells `marked`, else with nothing stored."""
    return {c: (name, 0, 0, prefabio.DECO if c in marked else 0) for c, name in blocks.items()}


def used(blocks, cell, marked=()):
    """The cells that go when the light at `cell` is used."""
    held = place(blocks, marked)
    return set(support.falls(INFO, held, cell, support.switched(INFO, blocks[cell])))


class SupportTest(unittest.TestCase):

    def test_a_light_used_stays_only_on_what_holds_it(self):
        lamp, hung = (0, 1, 0), (0, 0, 0)
        for blocks, light, falls in (
                ({(0, 0, 0): FULL, lamp: STANDING}, lamp, False),
                ({(0, 0, 0): HALF, lamp: STANDING}, lamp, True),
                ({(0, 1, 0): FULL, hung: HANGING}, hung, False),
                ({(0, 1, 0): LEAVES, hung: HANGING}, hung, True)):
            with self.subTest(blocks=blocks):
                # Everything is marked: a used light loses its own mark, so the mark saves it from nothing.
                self.assertEqual(light in used(blocks, light, marked=blocks), falls)

    def test_leaves_hold_as_far_from_a_trunk_as_the_game_lets_them(self):
        # High on a trunk, so no leaf has the ground near it. The leaf on the trunk is held by it, each one after counts
        # its steps from that leaf.
        row = {(0, y, 0): TRUNK for y in range(4)}
        row.update({(i, 3, 0): LEAVES for i in range(1, REACH + 2)})
        held = place(row)
        held.update({(i, 3, 0): (LEAVES, 0, 0, i - 1) for i in range(1, REACH + 2)})
        self.assertEqual([support.distance(INFO, held, (i, 3, 0)) for i in range(1, REACH + 2)],
                         [support.HELD] + list(range(1, REACH + 1)))
        past = (REACH + 2, 3, 0)
        held[past] = (LEAVES, 0, 0, 0)
        self.assertFalse(support.meets(INFO, held, past))
        self.assertTrue(support.meets(INFO, held, (REACH + 1, 3, 0)))

    def test_what_is_marked_stays_when_its_neighbour_goes(self):
        blocks = {(0, 1, 0): LEAVES, (0, 0, 0): HANGING, (1, 0, 0): LEAVES}
        self.assertEqual(used(blocks, (0, 0, 0), marked=blocks), {(0, 0, 0)})
        self.assertIn((1, 0, 0), used(blocks, (0, 0, 0), marked=[(0, 0, 0), (0, 1, 0)]))

    def test_a_fault_names_the_light_and_what_goes_with_it(self):
        blocks = {(0, 0, 0): HALF, (0, 1, 0): STANDING}
        said = support.problems(INFO, "the place", place(blocks, marked=blocks))
        self.assertEqual(len(said), 1)
        self.assertIn("Deco_Lantern at (0, 1, 0) drops it", said[0])


if __name__ == "__main__":
    unittest.main()
