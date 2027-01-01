"""Compile an untouched adventure save and its scenery cues."""

import argparse
import time
from pathlib import Path

import numpy as np

from geometry import SetPiece, pair
from harbour import piers, pistes, mount
from stage_api import Stage, root
from stages.home import SPAWN
from worldbuild import Regions, output_world

layout = {
    "home": ((0, 80, 0), 0),
    "grotto": ((-144, 32, 0), 2),
    "liminal": ((-544, 48, 0), 2),
    "resort": ((-992, 96, 0), 2),
    "factory": ((-1472, 48, 16), 1),
    "coastline": piers["coastline"],
    "coast": ((-1040, 32, 352), 0),
    "reef": ((-704, 48, 384), 0),
    "falls": ((-368, 96, 432), 0),
    "ocean": ((-80, 48, 496), 0),
    "skyport": piers["skyport"],
    "returnway": ((96, 64, 352), 3),
}


def portal_host(scene):
    # Both halves of a pair must share a face. The cloud harbour rises
    # above the ocean and exits across the bay. Mount each pair in the
    # seabed between its mouths, in range of both without widening reach.
    name = scene.stage.name
    if name == "ocean":
        return 230, 4, -87
    if name == "skyport":
        from sky_course import gallery_door
        x, y, z = gallery_door(True)
        return x, y-6, z
    return (6 if name == "home" else scene.stage.length - 6), -4, 0


def create(key):
    start = time.monotonic()
    s = Stage(key).build()
    if key in piers:
        pistes(s)
        a = SetPiece(s, *piers[key]).build_rails()
        mount(a)
    else:
        a = SetPiece(s, *layout[key]).build_rails()
    c = np.array(np.nonzero(np.any(s.data, axis=0)))
    d = np.array([s.z0, s.x0])
    print(
        s.report(),
        (c.min(axis=1) + d).tolist()[::-1],
        (c.max(axis=1) + d).tolist()[::-1],
        "carve",
        a.carved,
        "in",
        round(time.monotonic() - start, 1),
        flush=True,
    )
    return a


def build_world(folder):
    """Create all sets and production cues, leaving the opening walk to the player."""
    from dressing import finalise
    from chunkloads import save

    folder = Path(folder)
    folder.mkdir(parents=True, exist_ok=False)
    sets = [create(k) for k in layout]
    for i, scene in enumerate(sets):
        following = sets[(i + 1) % len(sets)]
        pair(scene, following, portal_host(scene))
    save(folder, sets)
    finalise(sets, folder)
    regions = Regions()
    for piece in sets:
        piece.export(regions)
    output_world(folder, regions, sets[0].pt(SPAWN))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "folder",
        type=Path,
        nargs="?",
        default=root / "work/TidalSummer",
        help="A new folder for a pristine world",
    )
    build_world(parser.parse_args().folder)
