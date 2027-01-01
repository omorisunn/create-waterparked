"""Prepare the four local dependencies used by both Gradle and CI. Requires Python 3.9+."""

import hashlib
import io
import json
import os
from pathlib import Path
import re
import tempfile
from urllib.request import Request, urlopen
from zipfile import ZipFile

ROOT = Path(__file__).resolve().parents[1]
LIBS = ROOT / "libs"
QUERY = "game_versions=%5B%221.21.1%22%5D&loaders=%5B%22neoforge%22%5D"


def fetch(url):
    request = Request(url, headers={"User-Agent": "omorisunn/create-waterparked build/1"})
    with urlopen(request, timeout=90) as response:
        return response.read()


def resolve(project, version):
    releases = json.loads(fetch(f"https://api.modrinth.com/v2/project/{project}/version?{QUERY}"))
    for release in releases:
        if release["version_number"] == version:
            return next(file for file in release["files"] if file["primary"])
    raise ValueError(f"No NeoForge 1.21.1 release for {project} {version}")


def sodium_renderer(data):
    # Sodium distributes its renderer inside the outer mod jar alongside Fabric libraries.
    with ZipFile(io.BytesIO(data)) as archive:
        renderer, = [name for name in archive.namelist()
                     if name.startswith("META-INF/jarjar/") and "sodium" in name and name.endswith(".jar")]
        return archive.read(renderer)


def install(project, version, filename):
    target = LIBS / filename
    metadata = resolve(project, version)
    expected = metadata["hashes"]["sha512"]
    if target.exists() and hashlib.sha512(target.read_bytes()).hexdigest() == expected:
        print(f"Verified {filename}")
        return
    data = fetch(metadata["url"])
    if hashlib.sha512(data).hexdigest() != expected:
        raise ValueError(f"SHA-512 mismatch for {project} {version}")
    if project == "sodium":
        data = sodium_renderer(data)
    if target.exists():
        if target.read_bytes() == data:
            print(f"Verified {filename}")
            return
        raise FileExistsError(f"{target} differs from the published dependency. Move it aside to replace it.")
    with tempfile.TemporaryDirectory(dir=LIBS) as staging:
        temp = Path(staging) / filename
        temp.write_bytes(data)
        temp.replace(target)
    print(f"Installed {filename}")


if __name__ == "__main__":
    properties = (ROOT / "gradle.properties").read_text(encoding="utf-8")
    version = os.environ.get("ORG_GRADLE_PROJECT_simulatedcoasters_version") or re.search(
        r"^simulatedcoasters_version=(.+)$", properties, re.MULTILINE
    ).group(1).strip()
    if not re.fullmatch(r"[a-zA-Z0-9.+_-]+", version):
        raise ValueError("Invalid simulatedcoasters_version")
    LIBS.mkdir(exist_ok=True)
    install("W1ZUfWdr", version, f"simulatedcoasters-{version}.jar")
    install("colorwheel", "1.2.9+mc1.21.1", "colorwheel-1.2.9.jar")
    install("iris", "1.8.14-beta.1+1.21.1-neoforge", "iris-1.8.14-beta.jar")
    install("sodium", "mc1.21.1-0.8.12-neoforge", "sodium-renderer-0.8.12.jar")
