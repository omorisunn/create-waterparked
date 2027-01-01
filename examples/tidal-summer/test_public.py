"""Small checks on public export boundaries. No game installation required."""

import json
import re
import tempfile
import tomllib
import unittest
from pathlib import Path
from zipfile import ZipFile

from handbook import CHAPTERS, DEPENDENCIES, GUIDE, LABELS, PARK_VERSION, SAVE_FOLDER, STEM, TITLE, page
from publish import BASICS, JAR, PARK, ROOT, archive, read_clean_world, read_mod

MAIN_LINE = ("home", "grotto", "liminal", "resort", "factory", "coastline",
             "coast", "reef", "falls", "ocean", "skyport", "returnway")
ACTIONS = ("camera on", "camera off", "guide", "free", "reset", "train", "sky")


def public_score():
    return {
        "format": 3,
        "edition": "public",
        "rooms": [{"name": key} for key in MAIN_LINE],
        "links": [dict(fromStage=a, toStage=b) for a, b in zip(MAIN_LINE, MAIN_LINE[1:] + MAIN_LINE[:1])]
                 + [dict(fromStage="liminal", toStage="liminal") for _ in range(4)]
                 + [dict(fromStage="skyport", toStage="skyport")],
    }


class ReleaseTest(unittest.TestCase):
    def setUp(self):
        temp = tempfile.TemporaryDirectory()
        self.addCleanup(temp.cleanup)
        self.root = Path(temp.name)

    def set_up_world(self):
        for name in BASICS | {"region/r.-1.0.mca"}:
            file = self.root / name
            file.parent.mkdir(exist_ok=True)
            file.write_bytes(b"payload")

    def test_world_is_allowlisted(self):
        self.set_up_world()
        self.assertEqual(len(read_clean_world(self.root)), len(BASICS) + 1)

    def test_played_world_rejected(self):
        self.set_up_world()
        for name in ("playerdata/p.dat", "stats/test.json", "session.lock", "level.dat_old", "data/x.dat"):
            path = self.root / name
            path.parent.mkdir(exist_ok=True)
            path.write_bytes(b"played")
            with self.subTest(name=name), self.assertRaises(ValueError):
                read_clean_world(self.root)
            path.unlink()
            if path.parent != self.root and not any(path.parent.iterdir()):
                path.parent.rmdir()

    def test_missing_metadata_rejected(self):
        self.set_up_world()
        (self.root / "tidal-show.json").unlink()
        with self.assertRaises(ValueError):
            read_clean_world(self.root)

    def test_chunk_tickets_are_required_but_no_other_world_data_is_allowed(self):
        self.set_up_world()
        data = self.root / "data"
        ticket = data / "chunks.dat"
        ticket.unlink()
        with self.assertRaisesRegex(ValueError, "Missing"):
            read_clean_world(self.root)
        ticket.write_bytes(b"vanilla-ticket-data")
        self.assertEqual(read_clean_world(self.root)["data/chunks.dat"], ticket.read_bytes())
        (data / "chunks.dat_old").write_bytes(b"conserved")
        with self.assertRaisesRegex(ValueError, "Unexpected"):
            read_clean_world(self.root)

    def test_archive_paths(self):
        for n, name in enumerate(("/x", "..", "x/../y", "d:/x", "x\\y", "x//y", "ICON.png")):
            with self.subTest(name=name), self.assertRaises(ValueError):
                archive(self.root / f"{n}.zip", {"icon.png": b"a", name: b"b"})

    def test_non_public_mod_rejected(self):
        for n, entry in enumerate(
            ("pool_qa/test", "io/tidal/liminal/block.class", "assets/liminal_spaces/staged.png")
        ):
            jar = self.root / f"{n}.jar"
            with ZipFile(jar, "x") as z:
                z.writestr("META-INF/neoforge.mods.toml", 'modLoader="javafml"')
                z.writestr(entry, "test")
            with self.subTest(entry=entry), self.assertRaisesRegex(ValueError, "Non-public"):
                read_mod(jar, jar.name)

    def test_renamed_or_outdated_mod_rejected(self):
        for filename, mod_id, version in (
            (PARK, "create_waterparked", PARK_VERSION),
            (JAR, "tidalshow", DEPENDENCIES["versionId"]),
        ):
            jar = self.root / filename
            for key, value in [(mod_id, version), (mod_id, "0.0.0"), ("another_mod", version)]:
                with ZipFile(jar, "w") as z:
                    z.writestr("META-INF/neoforge.mods.toml", f'[[mods]]\nmodId="{key}"\nversion="{value}"\n')
                with self.subTest(filename=filename, mod=key, version=value):
                    if (key, value) == (mod_id, version):
                        self.assertEqual(read_mod(jar, filename), jar.read_bytes())
                    else:
                        with self.assertRaisesRegex(ValueError, "ID or version"):
                            read_mod(jar, filename)

    def test_guide_follows_the_portal_pairs(self):
        score = public_score()
        html = page(score).decode("utf-8")
        self.assertNotIn("[[", html)
        self.assertEqual(html.count("data:image/png;base64,"), 7)
        self.assertNotIn("<script", html.lower())
        self.assertEqual([stage for stage, _, _ in CHAPTERS], [*MAIN_LINE, "home"])
        body, spoilers = html.split('<details id="appendix">')
        self.assertIn("含剧透", spoilers)
        self.assertIn("17 对", spoilers)
        self.assertIn("4 对", spoilers)
        for _, title, note in CHAPTERS:
            self.assertIn(title, spoilers)
            self.assertIn(note, spoilers)
            self.assertNotIn(note, body)
        links, rooms = score["links"], score["rooms"]
        # Reject a previous edition that bypassed the train and any export
        # which dropped a corridor shortcut or the airship transfer.
        bypass = links[:4] + [dict(fromStage="factory", toStage="coast")] + links[6:]
        for bad in (dict(score, links=bypass), dict(score, links=links[:-1]), dict(score, rooms=rooms[:-1]),
                    dict(score, rooms=rooms + rooms[:1]), dict(score, edition="private")):
            with self.subTest(score=bad), self.assertRaises(ValueError):
                page(bad)

    def check_public_instructions(self, document):
        for literal in (DEPENDENCIES["versionId"], PARK_VERSION, "第一人称", "库存", "data/chunks.dat"):
            self.assertIn(literal, document)
        duration = r"(\d+)\s*分\s*(\d+)\s*秒"
        expected, = re.findall(duration, DEPENDENCIES["summary"])
        self.assertIn(expected, re.findall(duration, document))
        for action in ACTIONS:
            self.assertIn("/tidal " + action, document)
        self.assertNotRegex(document, r"/tidal (pause|resume|rate|seek)\b")

    def test_readme_matches_the_release(self):
        self.check_public_instructions((ROOT / "README.md").read_text(encoding="utf-8"))

    def test_visitor_instructions(self):
        version = DEPENDENCIES["versionId"]
        metadata = (ROOT / "pack/META-INF/neoforge.mods.toml").read_text(encoding="utf-8")
        self.assertEqual(tomllib.loads(metadata)["mods"][0]["version"], version)
        self.assertIn(PARK_VERSION, metadata)
        self.assertIn("17 对", DEPENDENCIES["summary"])
        self.assertIn("13 次", DEPENDENCIES["summary"])
        for document in (page(public_score()).decode("utf-8"), (GUIDE / "START-HERE.txt").read_text(encoding="utf-8")):
            self.check_public_instructions(document)
            for literal in ("13 次", "右击", "松开移动键", "栅栏门", "云港", "主线", "自动运镜",
                            "ReForgedPlay 0.3", "Sable ReForgedPlay Compat 1.0.0", "普通回放", "Quick Mode",
                            "聊天", "录屏", "回放文件"):
                self.assertIn(literal, document)
            for (name, version), row in zip(LABELS, DEPENDENCIES["files"], strict=True):
                self.assertIn(name, document)
                self.assertIn(version, document)
                self.assertIn(row["downloads"][0], document)
        self.assertEqual(TITLE, "Create: Waterparked Trailer Pack")
        self.assertEqual(tomllib.loads(metadata)["mods"][0]["displayName"], TITLE)
        self.assertNotIn(":", STEM)
        self.assertNotIn(":", SAVE_FOLDER)
        self.assertIn(TITLE, page(public_score()).decode("utf-8"))
        self.assertIn(TITLE, (GUIDE / "START-HERE.txt").read_text(encoding="utf-8"))

    def test_recording_is_local_and_export_is_1440p60(self):
        settings = json.loads((ROOT / "config/replaymod.json").read_bytes())
        self.assertTrue(settings["recording"]["recordSingleplayer"])
        self.assertTrue(settings["recording"]["autoStartRecording"])
        self.assertFalse(settings["recording"]["recordServer"])
        self.assertFalse(settings["replay"]["showChat"])
        render = json.loads((ROOT / "config/replaymod-rendersettings.json").read_bytes())
        self.assertEqual((render["videoWidth"], render["videoHeight"], render["framesPerSecond"]),
                         (2560, 1440, 60))
        self.assertFalse(render["renderNameTags"])
        self.assertIn("libx264", render["exportArgumentsBgra"])
        self.assertIn("%FILENAME%", render["exportArgumentsBgra"])
        options = (ROOT / "config/options.txt").read_text().splitlines()
        self.assertIn("bobView:false", options)
        self.assertIn("autoJump:false", options)

    def test_guide_translations(self):
        folder = ROOT / "pack/assets/tidalshow/lang"
        english, chinese = (json.loads((folder / file).read_bytes()) for file in ("en_us.json", "zh_cn.json"))
        self.assertEqual(english.keys(), chinese.keys())
        self.assertIn("block.tidalshow.observation_glass", chinese)
        for translation in (english, chinese):
            self.assertEqual(translation["screen.tidalshow.guide.title"], TITLE)
        for name in ("door", "start", "look", "auto", "manual", "reset", "free", "train", "sky",
                     "gate", "inventory"):
            key = "screen.tidalshow.guide." + name
            self.assertNotEqual(chinese[key], english[key])

    def test_addons_load_after_create(self):
        preset = tomllib.loads((ROOT / "config/fml.toml").read_text(encoding="utf-8"))
        self.assertEqual(preset, {"dependencyOverrides": {
            "createdeco": ["+create"], "aeronautics": ["+create"]}})

    def test_camera_preset_matches_the_manual(self):
        preset = ROOT / "config/flywheel-client.toml"
        config = tomllib.loads(preset.read_text(encoding="utf-8"))
        self.assertEqual(config["backend"], "flywheel:instancing")
        self.assertEqual(config["workerThreads"], -1)
        command = "/flywheel backend " + config["backend"]
        sodium = json.loads((ROOT / "config/sodium-options.json").read_bytes())
        self.assertEqual(sodium, {"performance": {"chunk_build_defer_mode": "ZERO_FRAMES"}})
        for name in ("START-HERE.txt", "guide.html"):
            with self.subTest(name=name):
                body = (ROOT / "handbook" / name).read_text(encoding="utf-8")
                self.assertIn(command, body)
                self.assertIn("Immediate", body)
                self.assertIn("F1", body)

    def test_download_list(self):
        self.assertEqual(DEPENDENCIES["dependencies"], {"minecraft": "1.21.1", "neoforge": "21.1.248"})
        files = DEPENDENCIES["files"]
        self.assertEqual(len(files), 9)
        self.assertEqual({r["path"] for r in files[5:]}, {
            "mods/create-aeronautics-bundled-1.21.1-1.3.3.jar", "mods/createdeco-2.1.3.jar",
            "mods/reforgedplaymod-1.21.1-0.3.jar", "mods/sablereforgedplay-1.21.1-1.0.0.jar",
        })
        self.assertEqual(len({r["path"] for r in files}), len(files))
        for row in files:
            if row["path"] == "mods/reforgedplaymod-1.21.1-0.3.jar":
                self.assertEqual(row["downloads"], [
                    "https://mediafilez.forgecdn.net/files/6942/967/reforgedplaymod-1.21.1-0.3.jar"
                ])
            else:
                self.assertTrue(row["downloads"][0].startswith("https://cdn.modrinth.com/data/"))
            self.assertEqual(set(row["hashes"]), {"sha1", "sha512"})
            self.assertEqual(len(row["hashes"]["sha512"]), 128)
            self.assertTrue(row["path"].startswith("mods/"))
            self.assertEqual(row["env"]["server"], "unsupported")
            self.assertGreater(row["fileSize"], 0)


if __name__ == "__main__":
    unittest.main()
