"""Exercise real factory assembly, extraction filters and the saved ledger without a game."""

import json
import tempfile
import unittest
from pathlib import Path

from allstage import layout
from audit_press import CAPACITY, SHEETS, audit, inspect_lines, positions
from cargopilot import install
from geometry import SetPiece
from machinery import deploy
from qa_world import SavedWorld
from stage_api import Stage
from worldbuild import Regions


class PressTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.piece = SetPiece(Stage("factory").build(), *layout["factory"]).build_rails()
        deploy(cls.piece)
        cls.freight = install(cls.piece)
        cls.decks = [r for r in cls.piece.items if r["kind"] == "deck"]

    def test_exported_machines(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp)
            regions = Regions()
            self.piece.export(regions)
            regions.save(folder / "region")
            (folder / "tidal-show.json").write_text(json.dumps({"stations": self.piece.items}))
            result = audit(folder)
            self.assertEqual(result["errors"], [])
            self.assertEqual(result["lines"], 42)
            self.assertEqual(result["counts"]["supply"], CAPACITY * 42)
            self.assertEqual(result["total"], CAPACITY * 42)
            self.assertEqual(len(self.freight), 50)
            saved = SavedWorld(folder)
            outlets = {r["start"]: r for r in self.piece.items if r["kind"] == "press"}
            opposite = {"west": "east", "east": "west", "north": "south", "south": "north"}
            for row in self.decks:
                loc = positions(row)
                with self.subTest(start=row["start"]):
                    self.assertEqual(outlets[loc["depot"]]["item"], row["item"])
                    self.assertEqual(outlets[loc["depot"]]["end"], loc["press"])
                    self.assertEqual(saved.at(*loc["stock"])[0], "minecraft:barrel")
                    self.assertEqual(saved.at(*loc["hopper"])[1]["facing"], "down")
                    self.assertEqual(saved.at(*loc["dropper"])[0], "minecraft:dropper")
                    face = saved.at(*loc["roller"])[1]["facing"]
                    self.assertEqual(saved.at(*loc["dropper"])[1]["facing"], face)
                    self.assertEqual(saved.at(*loc["timer"])[1]["facing"], opposite[face])
                    self.assertIn(self.piece.tiles[loc["timer"]]["ScrollValue"], range(32, 39))
                    head = self.piece.tiles[loc["roller"]]
                    self.assertGreater(head["Speed"] * (1 if face in ("west", "south") else -1), 0)
                    self.assertEqual(head["Length"], row["length"])
                    self.assertEqual(saved.at(*loc["depot"])[0], "create:depot")
                    self.assertEqual(saved.at(*loc["press"])[0], "create:mechanical_press")
                    self.assertEqual(saved.at(*loc["chute"]), ("create:smart_chute", {"powered": "false"}))
                    self.assertEqual(saved.at(*loc["bin"])[0], "minecraft:barrel")

    def test_audit_accounts_for_each_handoff(self):
        # A single ingot travels through the save formats of both mods. Ghost
        # filters, rpm counters and rendered client shadows are never stock.
        for raw, sheet in SHEETS.items():
            deck = next(r for r in self.decks if r["item"] == raw)
            loc = positions(deck)
            tiles = {pos: dict(self.piece.tiles[pos]) for pos in loc.values()}
            stock = tiles[loc["stock"]]
            stock["Items"] = [dict(item) for item in stock["Items"]]
            stock["Items"][0]["count"] = 63
            blank, output = {"id": raw, "count": 1}, {"id": sheet, "count": 1}
            for part, key, data in (
                ("hopper", "Items", [blank]),
                ("dropper", "Items", [blank]),
                ("roller", "Inventory", {"Items": [{"Item": blank}]}),
                ("depot", "HeldItem", {"Item": blank}),
                ("depot", "HeldItem", {"Item": output}),
                ("chute", "Item", output),
                ("bin", "Items", [output]),
            ):
                node = tiles[loc[part]]
                node[key] = data
                check = inspect_lines([deck], tiles)
                self.assertEqual(check["errors"], [])
                self.assertEqual(check["total"], CAPACITY)
                if part == "bin":
                    self.assertEqual(check["products"][sheet], 1)
                del node[key]
            self.assertTrue(inspect_lines([deck], tiles)["errors"])
            tiles[loc["bin"]]["Items"] = [blank]
            self.assertEqual(inspect_lines([deck], tiles)["errors"][0][0], "misrouted")
