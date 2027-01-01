"""Fault injection for the offline world audit. No save is edited.

Set TIDAL_TEST_WORLD to use an existing pristine export. Otherwise a fresh
world is built once in a temporary directory, using only the Python tools.
"""

import contextlib
import copy
import io
import json
import math
import os
import tempfile
import tomllib
import unittest
from pathlib import Path
from unittest.mock import patch

import nbtlib

import qa_world as qa


class SightGlassTest(unittest.TestCase):
    def shell(self, x=19, ride=True, closed=False, color="white_concrete"):
        from geometry import slide_shell
        return slide_shell("resort", (x, 0, 0), dict(ride=ride, closed=closed, color=color))

    def test_symmetric_lower_windows(self):
        for x, upper in [(19, "OPEN"), (65, "BLOCK")]:
            config = self.shell(x)
            layout = qa.sector_layout(config)
            self.assertEqual(config["Start"], 180)
            self.assertEqual([w for _, _, w in layout], [45, 90, 45, 180])
            self.assertEqual(layout[0], ("BLOCK", "tidalshow:observation_glass", 45))
            self.assertEqual(layout[2], layout[0])
            self.assertEqual(layout[1][1], "minecraft:white_concrete")
            self.assertEqual(layout[3][0], upper)
            self.assertEqual(config["NextId"], 5)

    def test_airship_and_bridge_windows_keep_the_coloured_keel(self):
        from geometry import slide_shell
        from sky_course import DECK

        for x, bed in ((48, "orange_concrete"), (94, "light_blue_concrete"),
                       *((p[0], "yellow_concrete") for p in DECK[:-1])):
            layout = qa.sector_layout(slide_shell("skyport", (x, 0, 0),
                                                   dict(ride=True, closed=False, color=bed)))
            self.assertEqual(layout, (("BLOCK", "tidalshow:observation_glass", 45),
                                      ("BLOCK", "minecraft:" + bed, 90),
                                      ("BLOCK", "tidalshow:observation_glass", 45),
                                      ("BLOCK", "tidalshow:observation_glass", 180)))

    def test_other_materials_and_enclosed_tubes(self):
        self.assertEqual(qa.sector_layout(self.shell(closed=True)), (("BLOCK", "minecraft:white_concrete", 360),))
        for cfg in (self.shell(ride=False), self.shell(color="yellow_concrete")):
            self.assertEqual([w for _, _, w in qa.sector_layout(cfg)], [180, 180])

    def test_invalid_fixed_widths(self):
        for angle in (0., .25, float("nan"), 225., 360.):
            cfg = self.shell()
            cfg["Sectors"][0]["Width"] = nbtlib.Float(angle)
            with self.assertRaises(ValueError):
                qa.sector_layout(cfg)


class ExportTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        folder = os.environ.get("TIDAL_TEST_WORLD")
        if not folder:
            from allstage import build_world

            temp = tempfile.TemporaryDirectory()
            cls.addClassCleanup(temp.cleanup)
            folder = Path(temp.name) / "export"
            with contextlib.redirect_stdout(io.StringIO()):
                build_world(folder)
        root = Path(folder)
        cls.data = json.loads((root / "tidal-show.json").read_bytes())
        cls.config = tomllib.loads((root / "serverconfig/create_waterparked-server.toml").read_text(encoding="utf8"))
        cls.world = qa.SavedWorld(root)
        with contextlib.redirect_stdout(io.StringIO()):
            cls.world.scan(False)
        cls.course = qa.Course(cls.world, cls.config)
        cls.portal, cls.peer = (tuple(end["host"]) for end in cls.data["links"][0]["ends"])

    def test_whole_export(self):
        with contextlib.redirect_stdout(io.StringIO()):
            self.world.check_door_and_deck()
            qa.check_score(self.data)
            qa.check_tickets(self.world)
            self.course.check_links(self.data["links"])
            qa.check_drives(self.course, self.data["gates"])
            qa.check_water(self.world, self.data["machines"], self.config)
            qa.check_stations(self.course, self.data["stations"])

    def test_return_lip_has_a_settled_pool_edge(self):
        for x, z in ((20, 0), (21, -1), (21, 0), (21, 1)):
            self.assertEqual(self.world.at(x, 80, z), ("minecraft:water", {"level": str(22 - x)}))
            self.assertNotIn(self.world.at(x, 79, z)[0], {"minecraft:air", "minecraft:water"})

    def test_old_route_fields_rejected_but_animals_keep_local_clocks(self):
        self.assertTrue(self.data["pods"][0]["points"])
        qa.check_score(self.data)
        for key in ("sections", "frames", "frequency", "total"):
            with self.subTest(field=key), self.assertRaises(ValueError):
                qa.check_score(self.data | {key: []})
        with patch.dict(self.data["triggers"][0], at=10), self.assertRaises(ValueError):
            qa.check_score(self.data)
        with self.assertRaisesRegex(ValueError, "Duplicate scenery field"):
            json.loads('{"format":2,"format":3}', object_pairs_hook=qa.unique_object)

    def test_annotated_portal_must_match_actual_curve(self):
        links = copy.deepcopy(self.data["links"])
        links[0]["ends"][0]["p"][1] += .5
        with self.assertRaisesRegex(ValueError, "off the actual curve"):
            self.course.check_links(links)

    def test_adjacent_portals_can_still_be_disconnected_or_reversed(self):
        data = self.world.tiles[self.peer]["Data"]
        face = nbtlib.Int(1 + int(data["PortalFace"]) % 6)
        with patch.dict(data, PortalFace=face), self.assertRaisesRegex(ValueError, "does not face"):
            qa.check_pair(self.world, self.portal, self.peer)
        with patch.dict(data, PortalFlip=nbtlib.Byte(1)), self.assertRaisesRegex(ValueError, "reverses"):
            qa.check_pair(self.world, self.portal, self.peer)

    def test_garden_portals_allow_only_the_forward_ride(self):
        garden = [link for link in self.data["links"] if "home" in (link["fromStage"], link["toStage"])]
        self.assertEqual([(p["fromStage"], p["toStage"]) for p in garden],
                         [("home", "grotto"), ("returnway", "home")])
        for link in garden:
            source, target = (self.world.tiles[tuple(end["host"])]["Data"] for end in link["ends"])
            self.assertEqual(source["PortalOneWay"], nbtlib.Byte(1))
            self.assertNotIn("PortalOneWay", target)
            for data, flag in [(source, -1), (source, 0), (target, 1)]:
                with patch.dict(data, PortalOneWay=nbtlib.Byte(flag)):
                    with self.assertRaisesRegex(ValueError, "Incorrect portal direction"):
                        self.course.check_links(self.data["links"])

    def test_hidden_transfers_reject_glass_or_an_exposed_support(self):
        pairs = [link for link in self.data["links"]
                 if link["fromStage"] in ("coast", "reef", "falls", "ocean", "skyport")]
        self.assertEqual(len(pairs), 6)
        for link in pairs:
            for end in link["ends"]:
                edge = self.course.mounts[tuple(end["host"])][0]
                glass = (("BLOCK", "tidalshow:observation_glass", 360),)
                with self.subTest(edge=edge), patch.object(self.course.edges[edge], "sectors", glass):
                    with self.assertRaisesRegex(ValueError, "portal lining"):
                        self.course.check_transfer_shell(link)
                for p in edge:
                    with self.subTest(bracket=p), patch.dict(self.world.tiles[p], SupportBracketVisible=1):
                        with self.assertRaisesRegex(ValueError, "portal bracket"):
                            self.course.check_transfer_shell(link)

    def test_missing_underwater_collar_light(self):
        original = self.world.at
        for link in self.data["links"]:
            if link["fromStage"] not in ("coast", "reef", "falls", "ocean"):
                continue
            edge = self.course.mounts[tuple(link["ends"][0]["host"])][0]
            x, y, z = map(math.floor, self.course.edges[edge].start)

            def without_lamp(*p):
                return ("minecraft:water", {}) if p == (x, y+1, z-3) else original(*p)

            with patch.object(self.world, "at", side_effect=without_lamp):
                with self.assertRaisesRegex(ValueError, "Missing light"):
                    self.course.check_transfer_shell(link)

    def test_the_harbour_can_be_seen_from_the_approach(self):
        # Vanilla view distance 16. Allow two chunks of lead while the
        # rider approaches the source, including the underwater transfer.
        for link in self.data["links"]:
            a, b = [end["p"] for end in link["ends"]]
            span = math.hypot(*(a[k] // 16 - b[k] // 16 for k in (0, 2)))
            self.assertLessEqual(span, 14, link)

    def test_two_existing_anchors_need_an_actual_primary_curve(self):
        tile = self.world.tiles[self.peer]
        other = self.world.tiles[self.portal]
        with patch.dict(tile, CurveB=other["CurveB"]), self.assertRaisesRegex(ValueError, "primary curve"):
            qa.Course(self.world, self.config)

    def test_canonical_handles_must_agree_in_both_directions(self):
        a, b = self.course.mounts[self.portal][0]
        leg = next(m for m in self.world.tiles[b]["AnchorPeerCurves"] if m["Peer"] == qa.packed(a))
        with patch.dict(leg, HLo=leg["HLo"] + .2), self.assertRaisesRegex(ValueError, "Different geometry"):
            qa.anchor_curves(self.world)

    def test_remote_host_reach_matters(self):
        cfg = copy.deepcopy(self.config)
        cfg["slide"]["maxSlideAttachmentDistance"] = 16
        with self.assertRaisesRegex(ValueError, "exceeds host reach"):
            qa.Course(self.world, cfg)

    def test_forced_chunks_decode_both_signed_words(self):
        self.assertEqual(qa.signed32(-1), -1)
        self.assertEqual(qa.signed32(0xfffffffb), -5)
        data = {"data": {"Forced": nbtlib.LongArray([0])}}
        with patch.object(nbtlib, "load", return_value=data), self.assertRaisesRegex(ValueError, "ticket|ticking"):
            qa.check_tickets(self.world)

    def test_misconfigured_pump_and_spillway_cell(self):
        pump = self.world.tiles[next(iter(self.world.by_type[qa.PUMP]))]
        cell = self.world.tiles[next(iter(self.world.by_type[qa.CELL]))]
        head = next(tile for tile in self.world.tiles.values() if "SpillwayV1" in tile and tile["id"] != qa.CELL)
        with patch.dict(pump["Selected"], id="minecraft:lava"), self.assertRaisesRegex(ValueError, "pump"):
            qa.check_water(self.world, self.data["machines"], self.config)
        with patch.dict(cell["SpillwayV1"], I=99), self.assertRaisesRegex(ValueError, "spillway cell"):
            qa.check_water(self.world, self.data["machines"], self.config)
        with patch.dict(head["SpillwayV1"], Copied=1), self.assertRaisesRegex(ValueError, "controller"):
            qa.check_water(self.world, self.data["machines"], self.config)

    def test_a_closed_gate_needs_an_upstream_detector(self):
        sensor = self.world.tiles[next(iter(self.world.by_type[qa.DETECTOR]))]
        with patch.dict(sensor, CurveT=.98), self.assertRaisesRegex(ValueError, "upstream gate sensor"):
            qa.check_drives(self.course, self.data["gates"])

    def test_sensor_powers_the_full_gate_approach(self):
        sensor = self.world.tiles[next(iter(self.world.by_type[qa.DETECTOR]))]
        for handle in ("DetectorDistL", "DetectorDistR"):
            with self.subTest(handle=handle), patch.dict(sensor["Data"], {handle: 1.1}):
                with self.assertRaisesRegex(ValueError, "detector window"):
                    qa.check_drives(self.course, self.data["gates"])
        gate = self.world.tiles[next(iter(self.world.by_type[qa.DOOR]))]
        with patch.dict(gate["Data"], DoorStopL=4), self.assertRaisesRegex(ValueError, "gate run-in"):
            qa.check_drives(self.course, self.data["gates"])

    def test_swapped_freight_return_is_not_a_closed_circuit(self):
        stations = copy.deepcopy(self.data["stations"])
        a, b = [s for s in stations if s["kind"] == "freight"][:2]
        a["end"], b["end"] = b["end"], a["end"]
        with self.assertRaisesRegex(ValueError, "cannot reach"):
            qa.check_stations(self.course, stations)

    def test_workshop_needs_forward_rollers_and_a_live_return_slot(self):
        stations = self.data["stations"]
        deck = next(r for r in stations if r["kind"] == "deck")
        roller = self.world.tiles[tuple(deck["start"])]
        with patch.dict(roller, Speed=-roller["Speed"]), self.assertRaisesRegex(ValueError, "Unlinked roller"):
            qa.check_stations(self.course, stations)
        line = next(r for r in stations if r["kind"] == "freight")
        endpoint = self.world.tiles[tuple(line["end"])]
        with patch.dict(endpoint, BindingRev=5), self.assertRaisesRegex(ValueError, "Inactive freight port"):
            qa.check_stations(self.course, stations)
        stack = endpoint["PortBuffer"]["Items"][0]
        with patch.dict(stack, Slot=1), self.assertRaisesRegex(ValueError, "Freight stock"):
            qa.check_stations(self.course, stations)


if __name__ == "__main__":
    unittest.main()
