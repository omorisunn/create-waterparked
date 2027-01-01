"""Spatial cues for the scenery. Only the guests and dolphins have animation clocks."""

import importlib
import math

import numpy as np

from worldbuild import add, center, mul, name, sub


def smooth(y, sigma):
    if sigma < 0.12:
        return y
    if y.ndim == 2:
        return np.stack([smooth(z, sigma) for z in y.T], axis=-1)
    n = math.ceil(3.25 * sigma)
    w = np.exp(-0.5 * (np.arange(-n, n + 1) / sigma) ** 2)
    return np.convolve(np.pad(y, (n, n), mode="edge"), w / w.sum(), mode="valid")


def normrow(v):
    return np.sqrt(np.sum(v * v, axis=1))


def normalize(v):
    return v / np.maximum(0.001, normrow(v)[:, None])


def interp(t, x, y):
    if y.ndim < 2:
        return np.interp(t, x, y)
    return np.column_stack([np.interp(t, x, z) for z in y.T])


def trace(way, key, precision=0.115):
    coords = []
    fields = []
    cuts = []
    offset = 0
    for edge in way:
        p, q = edge["p"], edge["q"]
        meta = edge["meta"]
        if meta["kind"] == "transfer":
            cuts.append(offset)
            continue
        left = 0
        right = 1
        if key != "parcel":
            if meta.get("portal", "").split(":")[-1] == "in":
                left = 0.5
            if meta.get("portal", "").split(":")[-1] == "out":
                right = 0.5
        a, b = add(p, mul(edge["u"], edge["h1"])), sub(q, mul(edge["v"], edge["h2"]))
        n = max(2, math.ceil((right - left) * math.dist(p, q) / precision))
        t = np.linspace(left, right, n + 1)[int(offset > 0 and offset not in cuts) :, None]
        z = 1.0 - t
        v = (
            z**3 * np.asarray(p)
            + 3 * z * z * t * np.asarray(a)
            + 3 * z * t * t * np.asarray(b)
            + t**3 * np.asarray(q)
        )
        coords.append(v)
        offset += len(v)
        fields.extend([[float(meta.get("closed", False)), float(meta["kind"] == "flight")]] * len(v))
    coords = np.vstack(coords)
    ds = np.r_[0.0, normrow(np.diff(coords, axis=0))]
    ds[cuts] = 0.0  # No distance, actor time or points inside the portal.
    s = np.cumsum(ds)
    return s, coords, np.array(fields)


def worldpoints(a, v):
    x, y, z = v.T
    return np.column_stack([(x, -z, -x, z)[a.r], y, (z, x, -z, -x)[a.r]]) + a.offset


def scenery(a, script):
    """The bounds and focal subjects are world-space annotations.
    They cannot place a rider. A cue is hit only by riding past it.
    """
    s = a.stage
    distance, rail, _ = trace(a.hero, s.name)
    world = worldpoints(a, rail + 0.5)
    script["rooms"].append(dict(
        name=s.name, lo=np.floor(world.min(axis=0)-12).astype(int).tolist(),
        hi=np.ceil(world.max(axis=0)+12).astype(int).tolist()
    ))

    def nearest(p):
        return int(np.argmin(np.sum((rail - p) ** 2, axis=1)))

    for look, subject, weight, reach in s.looks:
        script["looks"].append(dict(near=world[nearest(look)].round(3).tolist(),
            target=a.pt(center(subject)), weight=weight, reach=reach))
    for near, p, effect in s.cues:
        script["triggers"].append(dict(near=world[nearest(near)].round(3).tolist(),
            p=a.pt(center(p)), kind=effect))

    # Offset the local stroke cycles of swimmers along the different pools.
    def phase(p):
        return round(float(distance[nearest(p)]) / 17, 3)

    return phase


def compile_score(sets):
    script = dict(
        format=3,
        rooms=[],
        actors=[],
        rides=[],
        pods=[],
        triggers=[],
        looks=[],
        gates=[],
        machines=[],
        stations=[],
        links=[],
    )
    relays = []
    for a in sets:
        s = a.stage
        key = s.name
        at = scenery(a, script)
        if key == "ocean":
            from escort import pods

            script["pods"] = pods(a)
        for pos, id, capacity in a.machines:
            machine = dict(p=pos, name=id, capacity=capacity)
            if pos in a.fountain_delays:
                machine["delay"] = a.fountain_delays[pos]
            script["machines"].append(machine)
        script["stations"] += a.items
        for p, yaw, style, end, period in s.actors:

            def feet(p):
                return a.pt(add(p, (0.5, 0.0, 0.5)))

            person = dict(
                p=feet(p),
                yaw=yaw + 90 * a.r,
                style=style,
                seed=len(script["actors"]),
                period=period,
                time=at(end if end is not None else p),
            )
            if end is not None:
                person["end"] = feet(end)
            if key == "coast" and style == "diver" and end:
                # Three impacts, all before the suspension rods cross the view.
                impact = {3: -1.38, 5: -0.9, 10: -0.46}.get(p[1] - end[1], 0.0)
                person["time"] = round(8.64 + impact, 3)
            if key == "coast" and style == "swimmer" and end and abs(p[0] - end[0]) > 35:
                # Put the eight long lanes on the final approach together.
                person["time"] = round(person["time"] - 1.4, 3)
            if style == "relay":
                person.update(style="swimmer", seed=2000 + len(relays))
                relays.append(person)
            else:
                script["actors"].append(person)
        for boat in getattr(importlib.import_module("stages." + key), "BOATS", []):
            script["rides"].append(
                dict(
                    points=[a.pt(p) for p in boat["points"]],
                    time=boat["crest"],
                    duration=boat["duration"],
                    seed=42 + len(script["rides"]),
                    **({"impact": boat["impact"]} if "impact" in boat else {}),
                )
            )
        for left, right, block in s.gates:
            # Gate leaves slide along world Z. Building rotations can reverse that axis.
            direction = a.at((0, 0, 1))[2] - a.at((0, 0, 0))[2]
            assert abs(direction) == 1, "The gate requires pockets along world Z"
            slabs = []
            for x in range(left[0], right[0] + 1):
                for y in range(left[1], right[1] + 1):
                    for z in range(left[2], right[2] + 1):
                        p = x, y, z
                        st = s.get(*p)
                        if st == "air":
                            continue
                        slabs.append(dict(p=a.at(p), block=name(st.split("[")[0]), sign=-direction if z < 0 else direction))
                        s.set(*p, "air")
            script["gates"].append(dict(p=a.at((26, 8, 0)), drive=a.gate_drive, blocks=slabs))
    script["actors"].extend(relays)
    return script
