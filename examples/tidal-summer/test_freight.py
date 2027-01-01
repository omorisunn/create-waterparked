"""Check the real, independently supplied glass freight circuits and audit guards."""

import contextlib
import copy
import io
import json
import tempfile
import unittest
from collections import Counter
from pathlib import Path

import nbtlib as n

from allstage import layout
from audit_freight import audit
from cargopilot import STOCK, install
from geometry import SetPiece
from machinery import deploy
from stage_api import Stage
from worldbuild import Regions, packed


class FreightTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.factory = SetPiece(Stage("factory").build(), *layout["factory"]).build_rails()
        deploy(cls.factory)
        cls.lines = install(cls.factory)

    def test_two_slopes_per_pump(self):
        a = self.factory
        self.assertEqual(len(self.lines), 50)
        self.assertEqual(len({row[k] for row in self.lines for k in ("start", "end")}), 100)
        self.assertFalse(install(a))
        hosts = {packed(p): p for p in a.tiles}
        directions = Counter()
        for row in self.lines:
            positive = row["length"] > 0
            inlet = a.tiles[row["start"]]
            outlet = a.tiles[row["end"]]
            crown = hosts[inlet["CurveA" if positive else "CurveB"]]
            directions[crown, positive] += 1
            for end, port in ((row["start"], inlet), (row["end"], outlet)):
                self.assertEqual(port["BindingRev"], packed(end))
                head = hosts[port["CurveA"]]
                tail = hosts[port["CurveB"]]
                # Losing the chunk that holds the port also unloads its anchor.
                near = head if (port is inlet) == positive else tail
                self.assertEqual((end[0] >> 4, end[2] >> 4), (near[0] >> 4, near[2] >> 4))
                peer = next(c for c in a.tiles[head]["AnchorPeerCurves"] if c["Peer"] == packed(tail))
                self.assertTrue(peer["Bezier"]["Primary"])
            self.assertEqual(outlet["PortOutput"], 6)
            self.assertFalse(inlet["PortBuffer"]["Items"])
            self.assertEqual(outlet["PortBuffer"]["Items"][0]["count"], STOCK)
        self.assertEqual(len(directions), 50)
        for (crown, positive), n in directions.items():
            self.assertEqual(n, 1)
            self.assertEqual(directions[crown, not positive], 1)
            x, y, z = crown
            pump = a.tiles[(x, y - 1, z)]
            self.assertEqual(pump["id"], "create_waterparked:creative_pump")
            self.assertEqual(pump["Selected"]["id"], "minecraft:water")

    def test_saved_water_and_stock(self):
        with tempfile.TemporaryDirectory() as tmp, contextlib.redirect_stdout(io.StringIO()):
            folder = Path(tmp)
            regions = Regions()
            self.factory.export(regions)
            regions.save(folder / "region")
            (folder / "tidal-show.json").write_text(json.dumps({"stations": self.lines}))
            result = audit(folder)
            self.assertEqual(result["errors"], [])
            self.assertEqual(result["total"], 400)
            self.assertEqual(result["wet_crowns"], 25)
            self.assertEqual(result["supply_pumps"], 25)
            self.assertTrue(audit(folder, require_output=True)["errors"])

            # Regression: after enough ticks, a one-off fill leaves pristine
            # inventory counts but no usable flow. Read the same path again.
            dry = copy.copy(self.factory)
            dry.tiles = self.factory.tiles.copy()
            port = dry.tiles[self.lines[0]["start"]]
            head = next(p for p in dry.tiles if packed(p) == port["CurveB"])
            x, y, z = head
            del dry.tiles[(x, y - 1, z)]
            dry.tiles[head] = n.Compound(dry.tiles[head], WaterTank=n.Compound())
            regions = Regions()
            dry.export(regions)
            regions.save(folder / "region")
            result = audit(folder)
            self.assertEqual(result["total"], 400)
            self.assertIn(("missing pumps", 1, "dry crowns", 1), result["errors"])
