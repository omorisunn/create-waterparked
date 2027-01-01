"""Keep the water circuit live with the map's ordinary vanilla /forceload list.

The game never has to follow a camera dummy to make a portal work. Putting
one ticket in a chunk makes its immediate neighbours block-ticking, with
a further one-chunk ring of full chunks. Cover the slide connections, pumps
and motors, not the decorations or an entire rectangle enclosing the park.
"""

import gzip
import io
from pathlib import Path

import nbtlib as n

from worldbuild import MOD


def markers(sets):
    required = set()
    direct = set()
    for scene in sets:
        for pos, tile in scene.tiles.items():
            chunk = pos[0] // 16, pos[2] // 16
            key = str(tile["id"])
            if key == MOD + "waterslide_anchor" or key.endswith("_attachment"):
                required.add(chunk)
            # The input and output plugs of each aperture are separated by
            # several chunks. A motor should be ticking before an arrival.
            if key in {MOD+"portal_attachment", MOD+"mechanical_door_attachment",
                       MOD+"accelerator_attachment"}:
                direct.add(chunk)
    tickets = direct.copy()
    for x, z in sorted(required):
        if any((x+i, z+j) in tickets for i in (-1,0,1) for j in (-1,0,1)):
            continue
        def cover(p):
            a,b = p
            return sum((i,j) in required and
                       not any((i+u,j+v) in tickets for u in (-1,0,1) for v in (-1,0,1))
                       for i in range(a-1,a+2) for j in range(b-1,b+2))

        tickets.add(max(((x+i,z+j) for i in (0,1) for j in (0,1,-1)), key=cover))
    assert len(tickets) <= 256
    return sorted(tickets)


def save(folder: Path, sets):
    chunks = markers(sets)
    # ChunkPos packs the signed Z coordinate into the high word.
    forced = n.LongArray([(x & 0xffffffff) | (z << 32) for x,z in chunks])
    data = n.File(dict(DataVersion=n.Int(3955), data=n.Compound(Forced=forced)))
    out = io.BytesIO()
    data.write(out)
    (folder / "data").mkdir(exist_ok=True)
    (folder / "data/chunks.dat").write_bytes(gzip.compress(out.getvalue(), mtime=0))
    print(len(chunks), "vanilla chunk tickets for active slide connections")
