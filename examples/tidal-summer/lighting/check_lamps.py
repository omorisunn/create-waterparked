"""Independent light sanity checks at known luminaires and directly exposed columns."""

import argparse
from collections import Counter

import numpy as np
from bake import require_lit_sections, surface
from chunks import BLOCK, LOW, SKY, Region, check, rawfiles, states

# Always on, unaffected by block orientation. Ignore conditional emitters.
levels = {
    15: "sea_lantern lantern glowstone shroomlight ochre_froglight pearlescent_froglight verdant_froglight jack_o_lantern",
    14: "torch wall_torch end_rod",
    10: "soul_lantern soul_torch soul_wall_torch",
}
emission = {"minecraft:" + name: v for v, words in levels.items() for name in words.split()}


def values(layer, indices):
    if layer is None:
        return np.zeros(len(indices), dtype=np.uint8)
    arr = np.asarray(layer).view(np.uint8)
    return (arr[indices >> 1] >> ((indices & 1) * 4)) & 15


def validate(root):
    lamp = Counter()
    errors = []
    sky = Counter()
    for path in rawfiles(root):
        reg = Region(path)
        for i in reg.entries:
            chunk = reg.chunk(i)
            sec = require_lit_sections(chunk, reg.pos(i))
            for y, s in sec.items():
                if "block_states" not in s:
                    continue
                pal, ids = states(s)
                for idx, (name, props) in enumerate(pal):
                    # The office fill lights and pinned floating flowers are
                    # steady emitters too. Ignore transient flower states.
                    if name == "minecraft:light":
                        expected = int(dict(props).get("level", "15"))
                    elif (
                        name == "create_waterparked:floating_lotus_lantern" and ("bloom", "pinned") in props
                    ):
                        expected = 14
                    elif name in emission:
                        expected = emission[name]
                    else:
                        continue
                    indices = np.arange(4096) if ids is None else np.flatnonzero(ids == idx)
                    values_here = values(s.get(BLOCK), indices)
                    lamp[name] += len(indices)
                    if np.any(values_here < expected):
                        errors.append((reg.pos(i), y, name, int(values_here.min())))
            # First air voxel above each physical column. A missing sky layer can be
            # reconstructed by vanilla. Every directly stored sample should be 15.
            top = surface(sec)
            section_id = LOW + top // 16
            for y in np.unique(section_id):
                columns = np.flatnonzero(section_id == y)
                layer = sec.get(int(y), {}).get(SKY)
                if layer is None:
                    sky["implicit"] += len(columns)
                    continue
                ids = (top[columns] % 16) * 256 + columns
                readings = values(layer, ids)
                sky["measured"] += len(readings)
                sky["wrong"] += int(np.count_nonzero(readings != 15))
                if np.any(readings != 15):
                    errors.append((reg.pos(i), y, "open_sky", int(readings.min())))
    print("Sources", sum(lamp.values()), dict(lamp))
    print("Sky", dict(sky))
    print("Errors", len(errors), errors[:12])
    check(not errors, "Unexpected measured light differences")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("stage")
    validate(parser.parse_args().stage)
