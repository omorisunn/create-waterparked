"""Two pairs of dolphins pacing the outside of the ocean flume.

Each knot gives the phase of a swim, the lead along the flume, the angular
position above it and the distance from the glass axis. Spatial phases
follow the reef shelves, so even the back pair clear the roof on the bend.
"""

import numpy as np

_HZ = 10
_SWIMS = (
    # Ahead of the first shelf. Scoot through the open water above the
    # channel, then fall behind before the frame opens on the stone face.
    (
        (0.6, -3.2, -71, 2.78),
        (1.7, 4.4, -82, 2.74),
        (2.8, 5.6, -68, 2.70),
        (3.6, 6.1, -77, 2.79),
        (4.65, 7.7, 0, 2.75),
        (5.7, 5.2, 75, 2.82),
        (6.2, 4.3, 69, 2.80),
        (7.5, -3.5, 90, 2.95),
    ),
    (
        (1.3, -3.4, 89, 2.76),
        (2.3, 4.5, 57, 2.66),
        (3.2, 5.3, 88, 2.74),
        (4.0, 4.2, 92, 2.76),
        (5.3, -3.3, 84, 2.95),
    ),
    # The second pair trade places on the ascent. The inside dolphin
    # cuts the bend a little earlier so their paths do not touch.
    (
        (8.9, -3.4, 86, 2.93),
        (10.3, 7.6, 77, 2.67),
        (10.9, 8.4, 0, 2.75),
        (11.8, 7.8, -84, 2.74),
        (12.65, 5.8, -52, 2.69),
        (13.45, 4.8, -85, 2.7),
        (14.4, 4.4, -63, 2.84),
        (15.2, 5.3, -85, 2.68),
        (16.9, -3.3, -70, 2.70),
    ),
    (
        (9.3, -3.4, -68, 2.75),
        (10.4, 3.6, -68, 2.68),
        (11.0, 4.0, -74, 2.84),
        (11.95, 3.8, 0, 2.72),
        (12.59, 5.0, 25, 2.70),
        (13.82, 7.5, 17, 2.70),
        (14.63, 6.4, 90, 2.75),
        (15.05, 5.8, 79, 2.74),
        (16.4, -3.4, 77, 2.91),
    ),
)


def pods(piece):
    """Sample only the dolphins. No player coordinates or lens animation."""
    from score import interp, normalize, smooth, trace, worldpoints

    distance, axis, _ = trace(piece.hero, "ocean", 0.038)
    # Pace the swimmers between the shelves. They dive at the trench and
    # slow at the rock arch, before climbing quickly to the second skylight.
    shelves = np.array([6.5, 24, 56, 96, 124, 141, 148, 155, 176, 211, 230.5])
    tick = np.array([0, 1.05, 3.30, 5.54, 6.67, 7.75, 8.90, 9.98, 11.13, 13.31, 14.38])
    arc = np.interp(shelves, axis[:, 0] + .5, distance)
    axis = worldpoints(piece, axis + 0.5)
    tangent = normalize(np.gradient(axis, axis=0))
    right = normalize(np.cross(tangent, [0, 1, 0]))
    up = np.cross(right, tangent)
    result = []
    for j, swim in enumerate(_SWIMS):
        k = np.asarray(swim, dtype=float)
        k[:, 0] *= 0.82
        start, end = k[0, 0], k[-1, 0]
        high = np.arange(round((_HZ * 8) * (end - start)) + 1) / (_HZ * 8) + start
        # Keep turns soft and change the relative speed of each dolphin.
        lead, bank, radius = smooth(interp(high, k[:, 0], k[:, 1:]), 0.235 * 8 * _HZ).T[:, ::8]
        times = high[::8]
        bank = np.radians(bank + 3.4 * np.sin(times * 4.2 + j * 2.1))
        radius += 0.05 * np.sin(times * 3.9 + j * 1.4)
        u = np.interp(times, tick, arc) + lead
        assert u.min() > 0 and u.max() < distance[-1] and end < tick[-1]
        side = interp(u, distance, right)
        top = interp(u, distance, up)
        p = interp(u, distance, axis) + radius[:, None] * (
            np.sin(bank)[:, None] * side + np.cos(bank)[:, None] * top
        )
        result.append(
            dict(begin=round(float(start), 4), hz=_HZ, points=p.round(5).tolist())
        )
    return result
