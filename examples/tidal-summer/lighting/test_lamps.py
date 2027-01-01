"""Check native light samples on completely baked and rejected regions."""

import io
import tempfile
import unittest
from contextlib import redirect_stdout
from pathlib import Path

import nbtlib as n
import numpy as np
from check_lamps import validate
from chunks import BLOCK, LOW
from test_bake import fixture, put, section


class LampTest(unittest.TestCase):
    def audit(self, chunk):
        with tempfile.TemporaryDirectory() as root, redirect_stdout(io.StringIO()):
            path = Path(root) / "region"
            put(path, chunk)
            validate(path)

    def test_missing_illumination_is_never_skipped(self):
        with self.assertRaisesRegex(ValueError, "not_lit"):
            self.audit(fixture())

    def test_fixed_emitters_respect_their_own_levels(self):
        for name, props, expected in (
            ("minecraft:light", {"level": "12"}, 12),
            ("create_waterparked:floating_lotus_lantern", {"bloom": "pinned"}, 14),
        ):
            with self.subTest(name=name):
                chunk = fixture(donor=True)
                src = section(LOW, name, props)
                chunk["sections"][1] = src
                src[BLOCK] = n.ByteArray(np.full(2048, 17 * expected, dtype=np.uint8).view(np.int8))
                self.audit(chunk)
                # A single low nibble must fail, even when the next lamp is fine.
                src[BLOCK][0] -= 1
                with self.assertRaisesRegex(ValueError, "Unexpected measured light"):
                    self.audit(chunk)


if __name__ == "__main__":
    unittest.main()
