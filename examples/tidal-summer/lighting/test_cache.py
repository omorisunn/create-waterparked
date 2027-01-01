"""Only native lighting and heightmaps may survive a warm-up pass."""

import unittest
from copy import deepcopy

import nbtlib as n
from bake import FULL, ONLY, transplant
from cache import apply_to_chunk, extract
from chunks import serialize
from test_bake import fixture


class CacheTest(unittest.TestCase):
    def pair(self, mode=FULL):
        raw = fixture()
        lit = deepcopy(raw)
        transplant(lit, fixture(donor=True), mode)
        return raw, lit

    def test_both_modes_round_trip(self):
        for mode in (FULL, ONLY):
            with self.subTest(mode=mode):
                raw, lit = self.pair(mode)
                info = extract(serialize(raw), serialize(lit), (0, 0))
                self.assertNotIn("block_entities", info)
                self.assertTrue(all("block_states" not in s for s in info["sections"]))
                rebuilt, tag = apply_to_chunk(serialize(raw), info, (0, 0))
                self.assertEqual(tag, mode)
                self.assertEqual(serialize(rebuilt), serialize(lit))

    def test_inventory_not_transferred(self):
        raw, lit = self.pair()
        lit["block_entities"][0]["id"] = n.String("played")
        with self.assertRaisesRegex(ValueError, "Lit chunk differs"):
            extract(serialize(raw), serialize(lit), (0, 0))

    def test_modified_source_invalidates_snapshot(self):
        raw, lit = self.pair()
        info = extract(serialize(raw), serialize(lit), (0, 0))
        raw["block_entities"][0]["id"] = n.String("edited")
        with self.assertRaisesRegex(ValueError, "World has changed"):
            apply_to_chunk(serialize(raw), info, (0, 0))

    def test_modified_light_detected(self):
        raw, lit = self.pair()
        info = extract(serialize(raw), serialize(lit), (0, 0))
        info["sections"][0]["BlockLight"] = n.ByteArray([0] * 2048)
        with self.assertRaisesRegex(ValueError, "Lit chunk differs"):
            apply_to_chunk(serialize(raw), info, (0, 0))

    def test_fallback_chunk_reports_its_location_and_reason(self):
        raw, staged = self.pair()
        for chunk in (raw, staged):
            chunk["isLightOn"] = n.Byte(0)
            with self.assertRaisesRegex(ValueError, r"chunk \(0, 0\).*not_lit.*bake-report"):
                extract(serialize(raw), serialize(chunk), (0, 0))

    def test_lit_flag_alone_cannot_replace_native_skylight(self):
        raw, staged = self.pair()
        for section in staged["sections"]:
            section.pop("SkyLight", None)
        with self.assertRaisesRegex(ValueError, r"chunk \(0, 0\).*missing_sky"):
            extract(serialize(raw), serialize(staged), (0, 0))

    def test_wrong_coordinates(self):
        raw, lit = self.pair()
        with self.assertRaisesRegex(ValueError, "coordinate_mismatch"):
            extract(serialize(raw), serialize(lit), (0, 1))


if __name__ == "__main__":
    unittest.main()
