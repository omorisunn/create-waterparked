"""Physical anchor coordinates at the loading berth and the unloading pier."""

from math import cos, pi, sin

KEEL = (168, -7, 14)
TRAVEL = (48, 0, 54)


def spiral(sides=8):
    # One block of fall per octant. Form a real helical flume: a lap never
    # reconnects with its starting anchor, which is eight blocks higher.
    pitch = 8 / sides
    return [
        (round(168 + 14*sin(i*2*pi/sides)), round(18 - pitch*i), round(14 - 14*cos(i*2*pi/sides)))
        for i in range(2*sides + 1)
    ]


DECK = [(138, 20, 0), (146, 18, 0), (156, 18, 0), *spiral(),
        (178, 1, 0), (188, 1, 0), (198, 1, 0)]


def moored(p):
    """The Sable joint translates the keel, then turns local +X to world +Z."""
    dx, dy, dz = (a-b for a, b in zip(p, KEEL))
    return tuple(a+b+c for a, b, c in zip(KEEL, TRAVEL, (-dz, dy, dx)))


LIP = moored(DECK[-1])
ARRIVAL = [(LIP[0], y, LIP[2] + gap) for y, gap in ((-3, 16), (-4, 23), (-5, 30))]

# A bend between the two doors hides the next aperture until the client has
# received the waterside district behind it. Keep both end pieces straight.
GALLERY = [(x, -36, z) for x, z in (
    (86, 88), (74, 88), (62, 91), (54, 99), (51, 110), (51, 122),
)]


def gallery_door(end):
    a, b = GALLERY[-2:] if end else GALLERY[:2]
    return tuple((u + v) // 2 for u, v in zip(a, b))


# Real, skin-matched kinetic drives, addressed by helix station, not X.
# Shed speed along the entry straight, trim the gain from each half lap
# and pick it back up over the last two straight sections for the jump.
DECK_DRIVES = [
    (DECK[i], speed, at) for i, speed, at in (
        (1, -54, .36), (2, -50, .47), (6, -14, .71), (10, -16, .40),
        (14, -16, .55), (17, -12, .51), (20, 40, .52), (21, 28, .32),
    )
]


def support(x, y, z):
    """Place the mast and its motor inside the helix, clear of the next turn."""
    if not (154 <= x <= 182 and y > 0 and x != 156):
        return x, z
    dx, dz = x - KEEL[0], z - KEEL[2]
    if abs(dx) == abs(dz):
        return x - (4 if dx > 0 else -4), z - (4 if dz > 0 else -4)
    if abs(dx) > abs(dz):
        return x - (5 if dx > 0 else -5), z
    return x, z - (5 if dz > 0 else -5)
