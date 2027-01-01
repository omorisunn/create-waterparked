"""Workshop settings for the playable flumes.

A station identifies the upstream anchor of a manufactured piece, in local
block coordinates. The fractions are wrench positions on that piece. Nothing
here sets a rider's speed, destination, orientation or arrival time.
"""
import math

from nbtlib import Byte as B
from nbtlib import Compound as C
from nbtlib import Float as F
from nbtlib import Int as I
from nbtlib import Long as L
from nbtlib import String as S

from sky_course import ARRIVAL, DECK_DRIVES, support
from worldbuild import MOD, add, int3, packed, tag

# Water only enters at individual inlets. Each is supplied by a creative pump.
INLETS = {
    "returnway": {0, 183},
    "ocean": {0},
    "falls": {0},
    "reef": {0},
    "coast": {0, 97},
    "factory": {205},
    "home": {0},
    "resort": {0, 108},
    "grotto": {0, 172},
}

# Upper half in glass at the fast turns. Keep the open stretches open.
GLAZED = {
    "skyport": {48, 56, 63, 71, 94, 104, 110, *range(138, 199), ARRIVAL[0][0]},
    "coastline": {145, 154, 164, 174, 184, 194, 202},
    "home": {16},
    "liminal": {32, 44, 55, 66, 114, 126, 137, 149, 161, 173, 185, 198, 209, 221, 233},
    "returnway": {32, 42, 53, 108, 118, 127, 135, 183, 191, 199},
    "ocean": {12, 23, 34, 44, 56, 69, 80, 90, 101, 113, 125, 136, 145, 153, 164, 177, 188, 197, 206, 215},
    "falls": {30, 39, 51, 62, 74, 85, 115, 123, 130, 137, 145, 155, 164, 171, 178, 187},
    "reef": {12, 22, 32, 43, 55, 67, 78, 87, 96, 108, 120, 130, 140, 151, 164, 176, 185, 193, 203, 214, 225, 235, 245},
    "coast": {12, 19, 29, 39, 49, 58, 66, 97, 110, 120, 128, 136, 145, 152, 161, 171, 181, 192, 202, 212, 222, 231},
    "factory": {37, 52, 67, 81, 94, 106, 119, 134, 148, 205, 217, 229, 241},
    "resort": {65, 75, 88, 100, 110, 113, 109, 108, 112, 124, 138, 149, 155, 169, 179,
               190, 201, 209, 215, 224, 235, 247, 253, 256, 252, 246, 249, 261, 274, 284, 287, 288},
    "grotto": {12, 24, 35, 45, 56, 86, 96, 172, 180, 188, 196, 204, 214, 224},
}

# Both six-block halves are the same opaque tube, including across the
# relay within the harbour. The glass sight lines resume outside the joint.
PORT_LINING = {
    ("coast", "out"): "light_blue_concrete", ("reef", "in"): "light_blue_concrete",
    ("reef", "out"): "cyan_concrete", ("falls", "in"): "cyan_concrete",
    ("falls", "out"): "dark_prismarine", ("ocean", "in"): "dark_prismarine",
    ("ocean", "out"): "cyan_concrete", ("skyport", "in"): "cyan_concrete",
    ("skyport", "room1:out"): "cyan_concrete", ("skyport", "room1:in"): "cyan_concrete",
    ("skyport", "out"): "light_blue_concrete", ("returnway", "in"): "light_blue_concrete",
}


def submerged_frames(s, edges):
    """Socket the flume into the waterworks instead of exposing the aperture."""
    trim = {
        "coast": ("smooth_quartz", "blue_concrete"),
        "reef": ("prismarine_bricks", "waxed_oxidized_cut_copper"),
        "falls": ("dark_prismarine", "waxed_weathered_cut_copper"),
        "ocean": ("dark_prismarine", "waxed_cut_copper"),
    }
    if s.name not in trim:
        return
    casing, metal = trim[s.name]
    for e in edges:
        if e["meta"].get("portal") != "out":
            continue
        x, y, z = e["p"]
        # Carve afterwards so the ordinary native GhostBlocks fill the
        # inner corners. Nothing crosses the seated capsule or portal plane.
        for depth in range(4):
            outer = 4 if depth in (1, 2) else 3
            for dy in range(-outer, outer+1):
                for dz in range(-outer, outer+1):
                    row, col = sorted((abs(dy), abs(dz)))
                    if row+col > outer+2 or col < 2:
                        continue
                    block = casing
                    if depth in (0, 3) or (col == 4 and row == 0):
                        block = metal
                    if depth == 0 and col == 3 and row == 1:
                        block = "sea_lantern"
                    s.set(x+depth, y+dy, z+dz, block)


# Direction of the first control handle. Line up the mouth with the
# arrival angle, independently of the slope several blocks further on.
LIPS = {
    "skyport": {0: (1, 0, 0), 48: (12, -6, 0), 94: (12, -4, 0),
                138: (12, -9, 0), ARRIVAL[0]: (0, -5, 12)},
    "coastline": {35: (1, 0, 0), 45: (12, -10, 0), 145: (12, -9, 0)},
    "home": {0: (1, 0, 0)},
    "grotto": {172: (12, -10, 1)},
    "resort": {108: (1, -5, 12)},
    "factory": {205: (16, -4, 0)},
    "coast": {97: (14, -8, -1)},
    "falls": {115: (12, -5, 1)},
    "returnway": {108: (13, -6, -1), 183: (14, -10, 0)},
}

# Widen the receiving mouth and blend down over several sections.
RADII = {
    "skyport": {0: 1.6, ARRIVAL[-1]: 1.45, 48: 3.8, 56: 2.1,
                94: 4.8, 104: 3.6, 110: 1.0, 120: 1.6, 138: 4.25, 146: 2.2,
                ARRIVAL[0]: 4.4, ARRIVAL[1]: 2.1},
    "coastline": {45: 4.25, 54: 2.15, 145: 4.85, 154: 2.5},
    "returnway": {108: 5.3, 118: 2.6, 127: 1.8, 183: 5.3, 191: 3.1, 199: 1.9},
    "falls": {115: 2.95, 123: 1.95},
    "coast": {97: 4.75, 110: 2.1, 120: 1.65},
    "factory": {205: 3.35, 217: 2.2, 229: 1.8},
    "resort": {108: 2.45, 112: 1.86, 124: 1.58},
    "grotto": {172: 4.25, 180: 3.05, 188: 2.15, 196: 1.7},
}

# Upstream anchor, shaft RPM, fraction of the curve.
DRIVES = {
    "skyport": [(-9, -22, .4), *DECK_DRIVES, (ARRIVAL[0], -68, .7), (ARRIVAL[1], -38, .52)],
    "coastline": [(145, -63, .69), (154, -32, .5)],
    "returnway": [(12, 132, 0.44), (32, 34, 0.48), (53, 56, 0.56), (199, -30, 0.48), (206, -38, 0.42), (216, -56, 0.25)],
    "ocean": [(145, 85, 0.65), (164, 48, 0.23), (177, 23, 0.46), (188, 40, 0.5), (197, 43, 0.35), (206, 15, 0.4)],
    "falls": [(12, 112, 0.44), (30, 40, 0.52), (85, 17, 0.35), (123, 37, 0.48), (137, 41, 0.2), (178, -34, 0.29), (197, -34, 0.32), (212, -24, 0.46)],
    "reef": [(164, 103, 0.07), (185, 29, 0.5), (203, 31, 0.42), (225, 51, 0.47)],
    "coast": [(39, 120, 0.53), (58, 54, 0.6), (161, 90, 0.305)],
    # Dry reverse drive at the mill exit gives time to see the curve and
    # puts the coach under the lip with ordinary walking and running starts.
    "factory": [(37, 24, 0.5), (134, 40, 0.55), (162, 91, 0.52), (295, 112, 0.79), (362, -63, .53)],
    "resort": [(100, 125, 0.25), (109, 48, 0.66), (169, 70, 0.585), (215, 39, 0.45),
               (235, 49, 0.5), (247, 29, 0.45), (253, 36, 0.35), (256, 44, 0.22),
               (313, -24, 0.45)],
    "liminal": [(126, 14, 0.31), (209, 8, 0.3), (283, -22, 0.35)],
    "grotto": [(96, 70, 0.78), (106, 46, 0.38), (116, 127, 0.66), (214, 75, 0.22), (224, 24, 0.35)],
}


def radius(s, point, spec):
    if spec["ride"] and s.name == "coastline" and point in ((8, 52, 80), (209, 9, 0)):
        return 1.45
    if spec["ride"]:
        sizes = RADII.get(s.name, {})
        return sizes.get(point, sizes.get(point[0], spec["r"]))
    return spec["r"]


def drop(r):
    return max(3, math.ceil(r + 1.15))


def is_inlet(s, point, spec):
    if spec["ride"]:
        return point[0] in INLETS.get(s.name, ())
    # The parallel racing flumes have a head tank, not a tank on every joint.
    return spec.get("wet") and point == spec["points"][0]


def local_base(s, point, spec):
    # The support for a steep, tightly banked slope must clear both lips.
    deep = spec["ride"] and (s.name, point[0]) in {
        ("grotto", 124), ("falls", 130), ("falls", 171), ("coast", 97), ("coast", 246)
    }
    return add(point, (0, -drop(radius(s, point, spec)) - int(deep), 0))


def pump(a, p):
    at = add(p, (0, -1, 0))
    assert a.at(at) not in a.tiles, (a.stage.name, p)
    a.put(
        at,
        MOD + "creative_pump[facing=up]",
        C(
            id=S(MOD + "creative_pump"),
            PumpVersion=I(1),
            Revision=L(1),
            Selected=C(amount=I(1), id=S("minecraft:water")),
        ),
    )


def bracket(a, x, t):
    candidates = [e for e in a.hero if e["meta"]["kind"] == "rail" and x in (e["p"], e["p"][0])]
    assert len(candidates) == 1, (a.stage.name, x)
    e = candidates[0]
    start = local_base(a.stage, e["p"], e["meta"])
    if a.stage.name == "skyport":
        u, v = support(*start)
        start = u, start[1], v
    pos = add(start, (0, -2, 0))
    base = a.at(pos)
    assert base not in a.tiles, (a.stage.name, pos)
    mount = C(
        Site=S("INTERIOR"),
        BindingRev=L(packed(base) or 1),
        CurveA=L(packed(a.anchors[e["p"]])),
        CurveB=L(packed(a.anchors[e["q"]])),
        CurveT=F(t),
        WallAngle=F(270),
    )
    return pos, mount


def belt_finish(stage, color):
    # Opaque skins use a full block with the same colour as the trough. In
    # glazed runs, match the local handrails, tilework or the motor housings.
    if color.endswith(("_concrete", "_terracotta", "_planks")):
        return color
    return {
        "factory": "waxed_weathered_cut_copper",
        "grotto": "dark_prismarine",
        "liminal": "smooth_quartz",
        "resort": MOD + "light_blue_pool_tiles",
        "coast": MOD + "cyan_pool_tiles",
        "reef": "prismarine_bricks",
        "ocean": "dark_prismarine",
        "falls": "waxed_oxidized_cut_copper",
        "returnway": "waxed_cut_copper",
    }.get(stage, "light_blue_concrete")


def drive(a, x, rpm, t, turn=0):
    from machinery import motor

    pos, mount = bracket(a, x, t)
    color = next(e["meta"]["color"] for e in a.hero if e["meta"]["kind"] == "rail" and x in (e["p"], e["p"][0]))
    skin = tag(belt_finish(a.stage.name, color))
    mount.update(AttachmentMaterial=skin, AttachmentMaterialItem=C(id=skin["Name"], count=I(1)))
    shaft = add(pos, (0, 0, -1))
    assert a.at(shaft) not in a.tiles, (a.stage.name, shaft)
    mount.update(motor(a, shaft, "south", rpm, 1, 8))
    mount.update(
        id=S(MOD + "accelerator_attachment"),
        Type=S(MOD + "accelerator"),
        Data=C(AccelDistL=F(0.8), AccelDistR=F(0.8), AccelDir=F(turn)),
    )
    # The sign controls the motor. The paint only identifies planned braking zones.
    if rpm < 0:
        mount["Data"]["AccelBrake"] = B(1)
    a.put(pos, MOD + "accelerator_attachment[axis=z,powered=false]", mount)
    for delta in [(0, 1, 0), (0, -1, 0), (0, -1, -1)]:
        at = add(pos, delta)
        # The glass delivery pipe runs directly under this motor.
        if a.stage.name == "factory" and at == (162, 9, 4):
            continue
        if a.at(at) not in a.tiles and a.stage.get(*at) in ("air", "water"):
            a.put(at, "create:brass_casing" if delta[1] > 0 else "create:industrial_iron_block")


def install(a):
    for pos in a.anchors.values():
        if a.tiles[pos]["WaterActive"]:
            from geometry import localrot
            from worldbuild import sub

            pump(a, localrot(sub(pos, a.offset), -a.r))
    for motor in DRIVES.get(a.stage.name, ()):
        drive(a, *motor)
    if a.stage.name == "resort":
        airlock(a)


def airlock(a):
    """The rider's detector reverses the closing motor via a Create gearshift."""
    from machinery import motor

    pos, door = bracket(a, 19, 0.84)
    shift = add(pos, (0, 0, -1))
    sense = add(shift, (1, 0, 0))
    # At 20 RPM the leaves retract in 30 ticks. The extra eight ticks
    # keep the oncoming eye off the safety stop while the open packet arrives.
    power = motor(a, add(shift, (0, 0, -1)), "south", -20, 2, 2)
    a.put(shift, "create:gearshift[axis=z,powered=false]", C(**power, id=S("create:gearshift")))
    door.update(power)
    door.update(
        Source=int3(a.at(shift)),
        id=S(MOD + "mechanical_door_attachment"),
        Type=S(MOD + "mechanical_door"),
        Data=C(DoorOpenF=F(0), DoorMode=I(0), DoorStopL=F(2.25), DoorStopR=F(1.2)),
    )
    a.put(pos, MOD + "mechanical_door_attachment[axis=z,powered=false]", door)
    floor = tag("white_concrete")
    sensor = C(
        AttachmentMaterial=floor,
        AttachmentMaterialItem=C(id=floor["Name"], count=I(1)),
        id=S(MOD + "detector_attachment"),
        Type=S(MOD + "detector"),
        Site=S("INTERIOR"),
        Speed=F(0),
        BindingRev=L(packed(a.at(sense))),
        CurveA=door["CurveA"],
        CurveB=door["CurveB"],
        # Pick up the rider as soon as the entry piece begins. The downstream
        # handle covers the doorway so a slow rider keeps the motor powered.
        CurveT=F(0.38),
        WallAngle=F(270),
        Data=C(DetectorDistL=F(5), DetectorDistR=F(5)),
    )
    a.put(sense, MOD + "detector_attachment[axis=y,powered=false]", sensor)
    a.gate_drive = a.at(pos)
