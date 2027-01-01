"""The eight tandem rafts that cross above and below the first return jump.

All lanes are real, separately supplied flumes. The guest actors start inside
their own troughs and enter the water on the opposite side of the lagoon.
Positions describe the underside of the raft, in continuous stage coordinates.
"""

from bisect import bisect_right
from math import ceil, dist, hypot, pi, sin, sqrt
from typing import NamedTuple

from worldbuild import cbezier, makepath

GRAVITY = 32.0
SURFACE = 13.91
FLOOR_DROP = 0.98
RADIUS = 1.40
RECOVERY = 0.38

IRON = "create:industrial_iron_block"
BRASS = "create:brass_block"
RIVET = "create:brass_casing"
WEATHERED = "waxed_oxidized_cut_copper"
WHITE = "smooth_quartz"
LAMP = "ochre_froglight"
SEA = "sea_lantern"
POOL = "create_waterparked:light_blue_pool_tiles"
ROPE = "create_waterparked:floating_lane_rope[axis=z]"
FENCE = "create_waterparked:brass_pool_railing[east=true,west=true]"


class Launch(NamedTuple):
    x: int
    side: int
    height: int
    lip: int
    rise: int
    goal: int
    cross: float
    paint: str

    def lane(self):
        x, h, z, d = self.x, self.height, self.lip, self.side
        return [(x, h + 6, d * (z + 26)), (x, h, d * (z + 16)), (x, h - self.rise, d * (z + 8)), (x, h, d * z)]


# Crossing times at z = .5 are relative to entering this room. The lower
# cyan tandem passes below the player's arc just before the catch basin.
HEAT = (
    Launch(82, -1, 43, 22, 5, 28, 2.70, "red_concrete"),
    Launch(86, -1, 45, 20, 6, 36, 2.25, "orange_concrete"),
    Launch(90, 1, 41, 20, 6, 39, 2.25, "light_blue_concrete"),
    Launch(94, 1, 41, 22, 6, 39, 2.50, "blue_concrete"),
    Launch(98, 1, 39, 20, 6, 36, 2.75, "yellow_concrete"),
    Launch(102, -1, 27, 22, 4, 20, 3.20, "cyan_concrete"),
    Launch(106, 1, 37, 20, 6, 39, 2.95, "red_concrete"),
    Launch(110, -1, 39, 22, 6, 17, 3.05, "orange_concrete"),
)


def _chute(lane):
    """Follow the actual exported curves, including the changing floor normal."""
    edges = makepath([dict(kind="rail", points=lane)])
    samples = []
    for edge in edges:

        def point(t):
            return cbezier(edge["p"], edge["q"], edge["u"], edge["v"], edge["h1"], edge["h2"], t)

        for i in range(int(bool(samples)), 41):
            q = i / 40
            x, y, z = point(q)
            _, a, b = point(max(0, q - 0.0001))
            _, c, d = point(min(1, q + 0.0001))
            dy, dz = c - a, d - b
            scale = FLOOR_DROP / hypot(dy, dz)
            samples.append((x + 0.5, y + 0.5 - abs(dz) * scale, z + 0.5 + dy * scale * (1 if dz > 0 else -1)))
    return samples


def _ride(launch):
    points = _chute(launch.lane())
    x, y, z = points[-1]
    direction = -launch.side
    span = abs(z - 0.5) + launch.goal
    # The takeoff direction is the tangent of the final eight-block bend.
    # Solve the flight time at the actual height of this lane's waterline.
    slope = launch.rise / 8
    flight = sqrt(2 * (y - SURFACE + slope * span) / GRAVITY)
    vz = span / flight
    vy = slope * vz
    start_speed_sq = vz * vz + vy * vy
    speeds = [sqrt(max(100.0, start_speed_sq + 2 * GRAVITY * (y - p[1]))) for p in points]
    travel = [0.0]
    for i, (a, b) in enumerate(zip(points, points[1:])):
        travel.append(travel[-1] + 2 * dist(a, b) / (speeds[i] + speeds[i + 1]))

    takeoff = travel[-1]
    impact = takeoff + flight
    # Make contact a sample boundary. Interpolating between a descending
    # sample and the wake otherwise puts the splash visibly above the pool.
    landing_step = ceil(impact * 40)
    wake = round(RECOVERY * landing_step / impact)
    recovery = wake * impact / landing_step
    duration = impact + recovery
    start = launch.cross - abs(z - 0.5) / vz - takeoff

    def at(time):
        if time < takeoff:
            j = bisect_right(travel, time) - 1
            p = (time - travel[j]) / (travel[j + 1] - travel[j])
            return tuple(a + (b - a) * p for a, b in zip(points[j], points[j + 1]))
        if time < impact:
            t = time - takeoff
            return x, y + t * (vy - GRAVITY * t / 2), z + direction * vz * t
        # The incoming velocity bleeds off across a short pool run. Keep
        # the water-entry time separate from the end of the foam wake.
        q = (time - impact) / recovery
        drift = vz * recovery * q * (1 - q + q * q / 3)
        return x, SURFACE - 0.26 * sin(pi * q) * (1 - q), 0.5 + direction * (launch.goal + drift)

    count = landing_step + wake
    return dict(
        crest=round(start + duration / 2, 5),
        duration=round(duration, 5),
        impact=round(impact, 5),
        points=[tuple(round(v, 5) for v in at(duration * i / count)) for i in range(count + 1)],
    )


BOATS = tuple(map(_ride, HEAT))


# The four enclosed racing flumes pass beneath these takeoffs. Carry the
# loads sideways around their bores, with a shared central pier at (94, 20).
FOOTINGS = {
    (82, -22): (82, -16),
    (86, -20): (92, -20),
    (90, 20): (94, 20),
    (94, 22): (94, 20),
    (98, 20): (94, 20),
    (94, 30): (94, 32),
    (98, 28): (98, 27),
    (102, -22): (102, -21),
    (106, 36): (106, 40),
    (106, 28): (106, 24),
    (106, 20): (106, 15),
    (110, -22): (110, -21),
}


def _tower(s, launch):
    lane = launch.lane()
    side, paint = launch.side, launch.paint
    s.rail(lane, paint, r=RADIUS, ride=False, wet=True)
    for x, y, z in lane:
        a, b = FOOTINGS.get((x, z), (x, z))
        s.box(a, 3, b, a, y - 4, b, IRON)
        s.box(x, y - 4, z, a, y - 4, b, RIVET)
        s.set(a, y - 5, b, BRASS)
        for k in range(15, y - 7, 7):
            s.set(a, k, b, paint)
    # A roof and a waiting platform behind the first anchor. The front
    # narrow steel columns leave a clear three-block opening.
    x, h, z = lane[0]
    front, back = z + 4 * side, z + 8 * side
    s.box(x - 2, h - 1, front, x + 2, h, back, WHITE)
    s.box(x - 1, h, front, x + 1, h, back, paint)
    s.box(x - 1, h - 1, z + 2 * side, x + 1, h - 1, z + 3 * side, RIVET)
    s.box(x - 1, h, z + 3 * side, x + 1, h, z + 3 * side, paint)
    s.box(x - 2, h + 1, back, x + 2, h + 1, back, FENCE)
    for a in (-2, 2):
        s.box(x + a, 3, front, x + a, h + 5, front, WEATHERED)
        s.box(x + a, h + 1, back, x + a, h + 5, back, RIVET)
        s.set(x + a, h + 4, front, LAMP)
    s.box(x - 2, h + 6, z, x + 2, h + 6, back, paint)
    s.box(x - 1, h + 6, z, x + 1, h + 6, back, WHITE)
    s.box(x - 1, h + 5, z, x + 1, h + 5, z, BRASS)
    s.set(x, h + 5, z, LAMP)
    s.npc((x, h + 1, z + 6 * side), 180 if side > 0 else 0, "lifeguard")
    _, h, z = lane[-1]
    s.box(x - 1, h - 4, z, x + 1, h - 4, z, RIVET)
    for a in (-1, 1):
        s.set(x + a, h - 4, z - side, LAMP)


def _basin(s, launch):
    x, z, d = launch.x, -launch.side * launch.goal, -launch.side
    for v in range(-2, 7):
        k = z + v * d
        s.box(x - 1, 3, k, x + 1, 9, k, POOL)
        if v in (0, 4):
            s.set(x, 9, k, SEA)
        for delta in (-2, 2):
            s.set(x + delta, 14, k, ROPE)
            if v in (-2, 6):
                s.box(x + delta, 3, k, x + delta, 13, k, WEATHERED)
                s.set(x + delta, 14, k, launch.paint)


def build(s):
    for entry in HEAT:
        _tower(s, entry)
        _basin(s, entry)
