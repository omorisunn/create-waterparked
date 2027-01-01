import json
import math

from machinery import deploy
from score import compile_score
from stage_api import root
from worldbuild import add, center, mul


def finalise(sets, folder, extras=()):
    folder.mkdir(parents=True, exist_ok=True)
    from cargopilot import install as fit_freight
    from factory_motion import install as fit_rotors

    for a in (*sets, *extras):
        deploy(a)
        if a.stage.name == "factory":
            fit_freight(a)
            fit_rotors(a)
        count = a.seal_walls()
        if count:
            print(a.stage.name, count, "shaped wall blocks")
    script = compile_score((*sets, *extras))
    # Keep the inter-room tour first, in order, then the internal crossings.
    for internal in (False, True):
        for a in sets:
            for loc, source, b, target in a.pairs:
                if (b is a) != internal:
                    continue
                endpoints = []
                for j, (owner, port) in enumerate(((a, source), (b, target))):
                    p = a.at(add(loc, (j, 0, 0)))
                    assert p in a.tiles
                    ref = owner.ports[port][2]
                    origin = owner.pt(center(mul(add(ref["p"], ref["q"]), .5)))
                    assert math.dist(center(p), origin) < 188, (a.stage.name, p, origin)
                    endpoints.append(dict(host=p, p=origin))
                script["links"].append(dict(fromStage=a.stage.name, toStage=b.stage.name, ends=endpoints))
    script["edition"] = "public"
    file = folder / "tidal-show.json"
    file.write_text(
        json.dumps(script, ensure_ascii=False, allow_nan=False, separators=(",", ":")),
        encoding="utf-8",
        newline="\n",
    )
    cfg = folder / "serverconfig"
    cfg.mkdir(exist_ok=True)
    (cfg / "create_waterparked-server.toml").write_bytes((root / "scene-server.toml").read_bytes())
    summary = {k: len(v) if isinstance(v, list) else v for k, v in script.items()}
    print("Show scenery and guest cues", file.stat().st_size, summary)
