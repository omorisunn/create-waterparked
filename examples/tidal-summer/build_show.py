"""Compile the standalone map companion with the same classpath as Waterparked."""

import json
import os
import shutil
import subprocess
from argparse import ArgumentParser
from hashlib import sha256, sha512
from pathlib import Path
from tempfile import TemporaryDirectory
from zipfile import ZIP_DEFLATED, ZipFile, ZipInfo

ROOT = Path(__file__).resolve().parent
JAR = "TidalShow-1.1.0-neoforge-1.21.1.jar"


def compiler():
    home = os.environ.get("JAVA_HOME")
    name = "javac.exe" if os.name == "nt" else "javac"
    java = Path(home) / "bin" / name if home else shutil.which(name)
    if not java or not Path(java).is_file():
        raise SystemExit("Set JAVA_HOME to a JDK 21 installation.")
    return str(java)


def zip_entry(archive, path, body):
    info = ZipInfo(path, date_time=(2026, 1, 1, 0, 0, 0))
    info.create_system = 3
    info.external_attr = 0o100644 << 16
    archive.writestr(info, body, compress_type=ZIP_DEFLATED, compresslevel=6)


def simulated_api(tmp):
    """Read Simulated from the pinned Aeronautics bundle. Never ship it in our JAR."""
    manifest = json.loads((ROOT / "handbook/dependencies.json").read_bytes())
    record = next(f for f in manifest["files"] if f["path"].startswith("mods/create-aeronautics-bundled-"))
    local = ROOT / "work/deps" / Path(record["path"]).name
    bundle = Path(os.environ.get("TIDAL_AERONAUTICS", local))
    if not bundle.is_file() or sha512(bundle.read_bytes()).hexdigest() != record["hashes"]["sha512"]:
        raise SystemExit(f"Place the pinned Create Aeronautics bundle at {local} or set TIDAL_AERONAUTICS. "
                         f"Download {record['downloads'][0]}")
    api = tmp / "simulated-api.jar"
    with ZipFile(bundle) as jar:
        path, = (f for f in jar.namelist() if f.startswith("META-INF/jarjar/dev.simulated_team.simulated.")
                 and f.endswith(".jar"))
        api.write_bytes(jar.read(path))
    return api


def build(cp_file, check=None):
    if not cp_file.is_file():
        raise SystemExit("Run Gradle with -I examples/tidal-summer/classpath.gradle tidalClasspath first.")
    cp = cp_file.read_text(encoding="utf-8").strip()
    if not cp or not all(Path(path).exists() for path in cp.split(os.pathsep)):
        raise SystemExit("A classpath entry is missing. Re-run tidalClasspath on this machine.")
    output = ROOT / "work"
    output.mkdir(exist_ok=True)
    dest = output / JAR
    with TemporaryDirectory(dir=output) as tmp:
        tmp = Path(tmp)
        cp = cp + os.pathsep + str(simulated_api(tmp))
        classes = tmp / "classes"
        classes.mkdir()
        sources = sorted((ROOT / "src").rglob("*.java"))
        if not sources:
            raise SystemExit("No Java sources found.")

        # Use an argument file so a complete moddev classpath fits on Windows.
        def quote(value):
            return '"' + str(value).replace("\\", "/").replace('"', '\\"') + '"'

        options = [
            "-proc:none",
            "-encoding",
            "UTF-8",
            "-g:lines,source",
            "--release",
            "21",
        ]

        def run(program, args):
            argfile = tmp / "java.args"
            argfile.write_text("\n".join(map(quote, args)), encoding="utf-8")
            subprocess.run([program, "@" + str(argfile)], cwd=tmp, check=True)

        javac = Path(compiler())
        run(javac, [*options, "-d", classes, "-cp", cp, *sources])
        with ZipFile(tmp / JAR, mode="x") as jar:
            zip_entry(jar, "META-INF/MANIFEST.MF", b"Manifest-Version: 1.0\r\n\r\n")
            if check is not None:
                # Local scenery only. A saved replay never needs the original world,
                # its machinery, or a working integrated server to draw the guests.
                show = json.loads((check / "tidal-show.json").read_text(encoding="utf-8"))
                cast = {k: show[k] for k in ("format", "rooms", "actors", "rides", "pods", "triggers", "gates")}
                cast.update(machines=[], stations=[], looks=[])
                data = json.dumps(cast, ensure_ascii=False, allow_nan=False, separators=(",", ":"))
                zip_entry(jar, "io/tidal/show/scenery.json", data.encode("utf-8"))
            for folder in (ROOT / "pack", classes):
                for path in sorted(folder.rglob("*")):
                    if not path.is_file() or path.name.startswith("."):
                        continue
                    zip_entry(jar, path.relative_to(folder).as_posix(), path.read_bytes())
        if check is not None:
            # Test against the packaged classes. Keep test code out of the release.
            tests = tmp / "tests"
            tests.mkdir()
            test_cp = os.pathsep.join((str(tmp / JAR), cp))
            checks = sorted((ROOT / "test/io/tidal/show").glob("*Test.java"))
            run(javac, [*options, "-d", tests, "-cp", test_cp, *checks])
            java = javac.with_name("java" + javac.suffix)
            for case in checks:
                args = [check.resolve()] if case.stem == "ScoreTest" else []
                run(java, ["-cp", str(tests) + os.pathsep + test_cp, "io.tidal.show." + case.stem, *args])
        (tmp / JAR).replace(dest)
    print(sha256(dest.read_bytes()).hexdigest(), dest)


if __name__ == "__main__":
    parser = ArgumentParser(description=__doc__)
    parser.add_argument("--classpath", type=Path, default=ROOT.parent.parent / "build/tidal/classpath.txt")
    parser.add_argument("--check", type=Path, metavar="WORLD", help="Check the exported score with the compiled JAR")
    args = parser.parse_args()
    build(args.classpath, args.check)
