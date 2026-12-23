"""The leaper's air (probe.Air) on small made places. From the ziggfreed-common repository root:

    python -I -B -m unittest discover -s tools/buildkit -t tools/buildkit -p test_probe.py
"""
import os
import sys
import unittest

sys.path.insert(0, os.path.dirname(os.path.dirname(os.path.abspath(__file__))))

from buildkit import blockinfo, probe  # noqa: E402

HITBOXES = {"Cloth": ((0.0, 0.0, 0.0), (0.05, 1.0, 1.0)), "Post": ((0.375, 0.0, 0.375), (0.625, 1.0, 0.625)),
            "Panel": ((0.0, 0.0, 0.0), (0.45, 1.0, 1.0))}


class Info(blockinfo.BlockInfo):
    def __init__(self):
        super().__init__([])
        self._docs = {"Wall": {"BlockType": {"DrawType": "Cube", "Material": "Solid"}}}
        for name, box in HITBOXES.items():
            self._docs[name] = {"BlockType": {"DrawType": "Model", "Material": "Solid", "HitboxType": name}}
            self._boxes[name] = [box]


def room_with_a_door(held):
    """A walled room five wide with one door a block wide in its east wall, `held` standing the door's whole height; a
    floor inside and out. The door is at (3, 0)."""
    cells = {(x, 0, z): ("Wall", 0) for x in range(-3, 8) for z in range(-3, 4)}
    for y in range(1, 12):
        for x in range(-3, 4):
            for z in range(-3, 4):
                if max(abs(x), abs(z)) == 3 and (x, z) != (3, 0):
                    cells[(x, y, z)] = ("Wall", 0)
        if held:
            cells[(3, y, 0)] = (held, 0)
    return cells


class AirTest(unittest.TestCase):

    def test_only_what_leaves_a_body_no_room_shuts_a_door(self):
        for held, out in ((None, True), ("Cloth", True), ("Post", False), ("Panel", False), ("Wall", False)):
            with self.subTest(held=held):
                place = probe.Probe(Info(), room_with_a_door(held))
                reached = place.leap(place.footings(), (0, 1.0, 0), probe.Leaper())
                self.assertEqual((6, 1.0, 0) in reached, out)


if __name__ == "__main__":
    unittest.main()
