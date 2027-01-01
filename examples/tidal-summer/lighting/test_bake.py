"""Regression tests for conservative fallbacks; no input worlds needed."""

import tempfile
import unittest
from pathlib import Path

import nbtlib as n
import numpy as np
from bake import (
    BASE,
    FULL,
    HEIGHT,
    KEEP,
    MARKER,
    ONLY,
    compress,
    equivalent,
    plan,
    write_region,
)
from chunks import (
    BLOCK,
    HALF_LIGHT,
    HIGH,
    LOW,
    MC_VERSION,
    SKY,
    Region,
    sectionmap,
    serialize,
)
from verify_bake import verify


def section(y, block="minecraft:stone", props=None):
    state = n.Compound(Name=n.String(block))
    if props:
        state["Properties"] = n.Compound({k: n.String(v) for k, v in props.items()})
    return n.Compound(Y=n.Byte(y), block_states=n.Compound(palette=n.List[n.Compound]([state])))


def bytes_(nbytes):
    return n.ByteArray(np.full(nbytes, -1, dtype=np.int8))


def fixture(donor=False):
    chunk = n.File(
        {
            "xPos": n.Int(0),
            "yPos": n.Int(LOW),
            "zPos": n.Int(0),
            "DataVersion": n.Int(MC_VERSION),
            "Status": n.String("minecraft:full"),
            "isLightOn": n.Byte(int(donor)),
            "sections": n.List[n.Compound]([section(LOW)]),
            "block_entities": n.List[n.Compound](
                [n.Compound(id=n.String("raw" if not donor else "donor"))]
            ),
        }
    )
    if donor:
        # Fully uniform 16-block-tall stone foundation, otherwise air.
        height = [sum(16 << (k * 9) for k in range(7))] * 36 + [sum(16 << (k * 9) for k in range(4))]
        chunk["Heightmaps"] = n.Compound({k: n.LongArray(height) for k in HEIGHT})
        sec = chunk["sections"]
        sec.insert(0, n.Compound(Y=n.Byte(LOW - 1), BlockLight=bytes_(2048)))
        sec.append(section(3, "minecraft:air"))
        sec[-1]["SkyLight"] = bytes_(2048)
        sec.append(n.Compound(Y=n.Byte(HIGH + 1), SkyLight=bytes_(2048)))
    return chunk


def put(path, chunk):
    path.mkdir()
    rec = compress(chunk)
    count = (len(rec) + 4095) // 4096
    (path / "r.0.0.mca").write_bytes(
        b"\0\0\2" + bytes([count]) + bytes(8188) + rec + bytes(4096 * count - len(rec))
    )


class BakeTest(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory(dir=BASE)
        root = Path(self.tmp.name)
        self.raw = root / "raw"
        self.warm = root / "warm"
        self.out = root / "out"
        self.c = fixture()
        self.d = fixture(True)

    def tearDown(self):
        self.tmp.cleanup()

    def donor(self, flag=False):
        put(self.raw, self.c)
        put(self.warm, self.d)
        self.out.mkdir()
        plans, *_ = plan(self.raw, self.warm, flag)
        write_region(Region(self.raw / "r.0.0.mca"), plans, self.out)
        verify(self.raw, self.warm, self.out, flag)
        result = Region(self.out / "r.0.0.mca").chunk(0)
        return plans[0, 0], result

    def unchanged(self, why):
        plan, result = self.donor()
        self.assertEqual((plan.mode, plan.why), (KEEP, why))
        self.assertEqual(serialize(result), serialize(self.c))

    def test_copy_light_without_block_palette(self):
        plan, result = self.donor()
        self.assertEqual(plan.mode, FULL)
        self.assertEqual(plan.added, 3)
        for sec in result["sections"]:
            if sec["Y"] != LOW:
                self.assertTrue(set(sec) <= set(HALF_LIGHT))
        self.assertEqual(result["block_entities"][0]["id"], "raw")

    def test_missing_valid_light_flag(self):
        self.d["isLightOn"] = n.Byte(0)
        self.unchanged("not_lit")

    def test_bad_array(self):
        self.d["sections"][0][BLOCK] = bytes_(2047)
        self.unchanged("invalid_light_array")

    def test_unlit_sky(self):
        for s in self.d["sections"]:
            s.pop(SKY, None)
        self.unchanged("missing_sky")

    def test_bad_height(self):
        self.d["Heightmaps"]["WORLD_SURFACE"][0] = 0
        self.unchanged("world_surface_mismatch")

    def test_incomplete_height(self):
        self.d["Heightmaps"].pop("OCEAN_FLOOR")
        self.unchanged("incomplete_heightmaps")

    def test_misplaced_chunk(self):
        self.d["zPos"] = n.Int(2)
        self.unchanged("coordinate_mismatch")

    def test_new_create_mechanisms_only_accept_default_dry_state(self):
        for block in (
            "brown_seat",
            "cyan_seat",
            "red_seat",
            "cogwheel",
            "controls",
            "track_station",
            "small_bogey",
            "mechanical_piston_head",
            "piston_extension_pole",
        ):
            with self.subTest(block=block):
                name = "create:" + block
                self.assertEqual(equivalent((name, ()), (name, (("waterlogged", "false"),))), "same")
                self.assertEqual(
                    equivalent((name, ()), (name, (("waterlogged", "true"),))), "state_changed"
                )
        name = "create:unknown"
        self.assertEqual(equivalent((name, ()), (name, (("waterlogged", "false"),))), "state_changed")

    def test_pristine_cogwheel_survives_a_complete_bake(self):
        name = "create:cogwheel"
        self.c["sections"][0] = section(LOW, name, {"axis": "z"})
        self.d["sections"][1] = section(LOW, name, {"axis": "z", "waterlogged": "false"})
        plan, result = self.donor()
        self.assertEqual(plan.mode, FULL)
        self.assertEqual(sectionmap(result)[LOW]["block_states"], self.c["sections"][0]["block_states"])

    def test_stair_shape_and_axis_changes_are_not_defaults(self):
        stairs = "minecraft:jungle_stairs"
        raw = (stairs, (("facing", "east"), ("half", "bottom")))
        for shape in ("straight", "inner_right", "outer_left"):
            warm = (stairs, raw[1] + (("shape", shape), ("waterlogged", "false")))
            self.assertEqual(equivalent(raw, warm), "same" if shape == "straight" else "state_changed")
        self.c["sections"][0] = section(LOW, "create:cogwheel", {"axis": "z"})
        self.d["sections"][1] = section(LOW, "create:cogwheel", {"axis": "x", "waterlogged": "false"})
        self.unchanged("state_changed")

    def test_concourse_posts_do_not_hide_real_rail_or_water_changes(self):
        fence = "minecraft:dark_oak_fence"
        props = {k: "false" for k in ("east", "north", "south", "waterlogged", "west")}
        self.assertEqual(equivalent((fence, ()), (fence, tuple(props.items()))), "same")
        for prop in props:
            variant = props | {prop: "true"}
            self.assertEqual(equivalent((fence, ()), (fence, tuple(variant.items()))), "state_changed")

    def test_unknown_property(self):
        self.d["sections"][1] = section(LOW, "minecraft:stone", {"lit": "true"})
        self.unchanged("state_changed")

    def test_duplicate_section(self):
        self.d["sections"].append(section(LOW))
        self.unchanged("bad section Y")

    def test_strict_track(self):
        self.d["sections"].append(section(2, MARKER, {"waterlogged": "false"}))
        self.unchanged("transient_track")

    def test_opt_track(self):
        self.d["sections"].append(section(2, MARKER, {"waterlogged": "false"}))
        plan, result = self.donor(True)
        self.assertEqual(plan.mode, ONLY)
        self.assertNotIn("Heightmaps", result)
        self.assertNotIn(2, sectionmap(result))

    def test_wet_marker_does_not_replace_air(self):
        self.d["sections"].append(section(2, MARKER, {"waterlogged": "true"}))
        plan, result = self.donor(True)
        self.assertEqual(plan.mode, KEEP)

    def test_wet_marker_must_have_source_water(self):
        wet = (MARKER, (("waterlogged", "true"),))
        self.assertEqual(equivalent(("minecraft:water", ()), wet), "wet_marker")
        self.assertEqual(equivalent(("minecraft:water", (("level", "1"),)), wet), "block_changed")

    def test_disallow_actor_and_marker_injection(self):
        _, result = self.donor()
        result["block_entities"][0]["id"] = n.String("donor")
        modified = self.out.parent / "tampered"
        put(modified, result)
        with self.assertRaisesRegex(ValueError, "raw content changed"):
            verify(self.raw, self.warm, modified)

    def test_reject_unexpected_section_payload(self):
        _, result = self.donor()
        result["sections"][0]["extra"] = n.Int(1)
        modified = self.out.parent / "tampered"
        put(modified, result)
        with self.assertRaisesRegex(ValueError, "Unexpected non-light section"):
            verify(self.raw, self.warm, modified)

    def test_unmodified_missing_warm_region(self):
        put(self.raw, self.c)
        self.warm.mkdir()
        plans, *_ = plan(self.raw, self.warm, True)
        self.assertEqual(plans[0, 0].why, "missing_donor")


if __name__ == "__main__":
    unittest.main()
