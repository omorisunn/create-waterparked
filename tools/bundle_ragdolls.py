"""Pack a separate NeoForge edition with the unmodified Sable Ragdolls API mod.

Usage: python tools/bundle_ragdolls.py build/libs/create_waterparked-...jar sable_player_ragdoll-1.21.1-0.8.1.jar
The standard build and the external JAR remain untouched. This tool works offline.
"""

import argparse
import hashlib
import io
import json
from pathlib import Path
import shutil
import tempfile
from zipfile import ZipFile, ZipInfo

# https://modrinth.com/mod/sable-ragdolls/version/7VQ9pGev
SHA512 = ("3cb14194cd5fac318cd0933a059442463a6a620926bdccb04d44d81e7c9fb057"
          "8f7a95f494f37f9b70ee32fac1e2f18e81203a2acc52f4d264897f1a691f8b85")
EMBEDDED = "META-INF/jarjar/sable_player_ragdoll-1.21.1-0.8.1.jar"
METADATA = "META-INF/jarjar/metadata.json"


def bundle(source, dependency):
    data = dependency.read_bytes()
    if hashlib.sha512(data).hexdigest() != SHA512:
        raise ValueError("Expected the official NeoForge Sable Ragdolls 0.8.1 release (7VQ9pGev)")
    with ZipFile(io.BytesIO(data)) as jar:
        notices = {name: jar.read("META-INF/" + name) for name in ("LICENSE", "NOTICE")}
    with ZipFile(source) as jar:
        if b'create_waterparked' not in jar.read('META-INF/neoforge.mods.toml'):
            raise ValueError("Expected the Waterparked NeoForge build")
        if METADATA in jar.namelist():
            raise ValueError("Expected the standard build without bundled mods")
    metadata = {"jars": [{
        "identifier": {"group": "dev.leo", "artifact": "sable_player_ragdoll"},
        "version": {"range": "[0.8.1,0.9)", "artifactVersion": "0.8.1"},
        "path": EMBEDDED,
        "isObfuscated": False
    }]}
    target = source.with_name(source.stem + "-with-ragdolls.jar")
    with tempfile.TemporaryDirectory(dir=target.parent) as folder:
        tmp = Path(folder) / target.name
        shutil.copyfile(source, tmp)
        with ZipFile(tmp, "a") as jar:
            jar.writestr(ZipInfo(EMBEDDED), data)
            jar.writestr(ZipInfo(METADATA), json.dumps(metadata, indent=2) + "\n")
            for name, notice in notices.items():
                jar.writestr(ZipInfo("META-INF/sable-ragdolls/" + name), notice)
        with ZipFile(tmp) as jar:
            if jar.testzip() is not None or jar.read(EMBEDDED) != data:
                raise ValueError("Nested mod verification failed")
        tmp.replace(target)
    return target


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("waterparked", type=Path)
    parser.add_argument("sable_ragdolls", type=Path)
    args = parser.parse_args()
    print(bundle(args.waterparked, args.sable_ragdolls))
