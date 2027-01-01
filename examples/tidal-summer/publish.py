"""Assemble a local public release of the map without uploading anything."""

import json
import re
import tomllib
from argparse import ArgumentParser
from hashlib import sha256
from pathlib import Path, PurePosixPath
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZIP_STORED, ZipFile, ZipInfo

from build_show import JAR, ROOT
from handbook import DEPENDENCIES, GUIDE, PARK_VERSION, SAVE_FOLDER, STEM, page

PARK = f"create_waterparked-{PARK_VERSION}-coaster0.1.5.jar"
VERSION = DEPENDENCIES["versionId"]
DOCS = ("NOTICE.txt", "START-HERE.txt", "dependencies.json")
BASICS = {"level.dat", "icon.png", "tidal-show.json", "data/chunks.dat", "serverconfig/create_waterparked-server.toml"}


def archive(path, files):
    seen = set()
    with ZipFile(path, "x") as z:
        for name, body in sorted(files.items()):
            key = PurePosixPath(name)
            if (
                key.is_absolute()
                or ".." in key.parts
                or str(key) != name
                or "\\" in name
                or ":" in name
                or name.casefold() in seen
            ):
                raise ValueError("Bad package entry " + name)
            seen.add(name.casefold())
            info = ZipInfo(name, (2026, 12, 31, 12, 0, 0))
            info.create_system = 3
            info.external_attr = 0o100644 << 16
            z.writestr(
                info,
                body,
                compress_type=ZIP_STORED if key.suffix == ".jar" else ZIP_DEFLATED,
                compresslevel=8,
            )
    with ZipFile(path) as check:
        failed = check.testzip()
        if failed is not None:
            raise ValueError(f"Archive check failed for {failed}")


def read_mod(path, expected):
    if path.name != expected:
        raise ValueError("Expected " + expected)
    with ZipFile(path) as jar:
        if "META-INF/neoforge.mods.toml" not in jar.namelist():
            raise ValueError(f"Not a NeoForge mod: {path}")
        for item in jar.infolist():
            if item.filename.startswith(("pool_qa/", "io/tidal/liminal/")):
                raise ValueError("Non-public package in " + path.name)
            if b"liminal_spaces" in jar.read(item) or "liminal_spaces" in item.filename:
                raise ValueError("Non-public asset in " + path.name)
        # A previous build can be renamed without updating its NeoForge metadata.
        identities = {PARK: ("create_waterparked", PARK_VERSION), JAR: ("tidalshow", VERSION)}
        metadata = tomllib.loads(jar.read("META-INF/neoforge.mods.toml").decode("utf-8"))
        mods = [(mod.get("modId"), mod.get("version")) for mod in metadata.get("mods", [])]
        if expected not in identities or mods != [identities[expected]]:
            raise ValueError("Unexpected mod ID or version in " + path.name)
    return path.read_bytes()


def read_clean_world(world):
    saves = {}
    for path in world.rglob("*"):
        name = path.relative_to(world).as_posix()
        if path.is_symlink():
            raise ValueError(f"Unexpected link in world: {name}")
        if path.is_dir():
            if name not in {"serverconfig", "region", "data"}:
                raise ValueError("Use a fresh, unplayed world. Extra folder: " + name)
            continue
        if name not in BASICS and not re.fullmatch(r"region/r\.-?\d+\.-?\d+\.mca", name):
            raise ValueError(f"Unexpected world file: {name}")
        saves[name] = path.read_bytes()
    if not BASICS.issubset(saves):
        raise ValueError("Missing required world file")
    return saves


def generate(world, park, show, output):
    from qa_world import audit

    if output.exists() or output.is_symlink():
        raise ValueError("Choose a new output path")
    saves = read_clean_world(world)
    audit(world, lit=False)
    score = json.loads(saves["tidal-show.json"])
    docs = {name: (GUIDE / name).read_bytes() for name in DOCS}
    docs[STEM + ".html"] = page(score)
    docs["LICENSE.txt"] = (ROOT / "pack/LICENSE.txt").read_bytes()
    mods = {"mods/" + PARK: read_mod(park, PARK), "mods/" + JAR: read_mod(show, JAR)}
    files = docs | mods | {f"saves/{SAVE_FOLDER}/" + key: data for key, data in saves.items()}
    # Pack-local presets for fresh instances only. The companion never
    # rewrites the loader or graphics settings of an existing instance.
    presets = ("flywheel-client.toml", "sodium-options.json", "fml.toml", "replaymod.json",
               "replaymod-rendersettings.json")
    for preset in presets:
        files["config/" + preset] = (ROOT / "config" / preset).read_bytes()
    files["options.txt"] = (ROOT / "config/options.txt").read_bytes()
    output.parent.mkdir(parents=True, exist_ok=True)
    with TemporaryDirectory(dir=output.parent) as tmp:
        folder = Path(tmp) / "public"
        folder.mkdir()
        for name, data in docs.items():
            (folder / name).write_bytes(data)
        archive(
            folder / (STEM + ".mrpack"),
            {"modrinth.index.json": docs["dependencies.json"]}
            | {"overrides/" + key: data for key, data in files.items()},
        )
        # Both ZIPs carry the same title. Keep them apart in the output directory.
        (folder / "manual").mkdir()
        (folder / "map").mkdir()
        archive(folder / "manual" / (STEM + ".zip"), files)
        archive(folder / "map" / (STEM + ".zip"), {f"{SAVE_FOLDER}/" + key: data for key, data in saves.items()})
        (folder / JAR).write_bytes(mods["mods/" + JAR])
        sums = "".join(
            f"{sha256(p.read_bytes()).hexdigest()}  {p.relative_to(folder).as_posix()}\n"
            for p in sorted(folder.rglob("*")) if p.is_file()
        )
        (folder / "SHA256SUMS").write_bytes(sums.encode("utf-8"))
        folder.rename(output)
    print(output)


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("world", type=Path)
    parser.add_argument("--park", type=Path, default=ROOT.parent.parent / "build/libs" / PARK)
    parser.add_argument("--show", type=Path, default=ROOT / "work" / JAR)
    parser.add_argument("--output", type=Path, default=ROOT / "work/public")
    args = parser.parse_args()
    generate(args.world, args.park, args.show, args.output)
