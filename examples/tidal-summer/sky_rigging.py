"""The moving ferry's sixteen stays, relative to its keel pivot.

Only the bare connectors go in the map. Simulated creates the rope on
the assembled ship, where it can save both ends against the real plot UUID.
"""

from nbtlib import Compound, String

from worldbuild import add

CONNECTOR = "simulated:rope_connector"
DECK = CONNECTOR + "[facing=up,axis_along_first=true]"
BEAM = CONNECTOR + "[facing=down,axis_along_first=true]"


def stays():
    # Four chevrons per side, in the order SkyRigging scans the rails.
    # The entire span is outboard of the columns and the spiral.
    for side in (-1, 1):
        # Keep a clear opening around station -14 at *both* elevations.
        # The low exit passes close to the hooks, the high inlet to the beams.
        for lower, upper in zip((-25, -18, -9, -3, 3, 9, 18, 25),
                                (-22, -20, -8, -6, 6, 8, 20, 22)):
            yield (side * 22, 4, lower), (side * 21, 34, upper)


def fit(ship):
    """Fit hooks to the mobile hull only, before checking the assembly box."""
    hooks = {}
    for lower, upper in stays():
        for pos, dy, state in ((lower, -1, DECK), (upper, 1, BEAM)):
            if pos in ship or pos in hooks or add(pos, (0, dy, 0)) not in ship:
                raise ValueError(("Obstructed or unsupported airship rope connector", pos))
            hooks[pos] = state
    ship.update(hooks)


def tiles(piece):
    """Emit empty connector entities after building and clearing the flume."""
    from stages.skyship import PIVOT

    for lower, upper in stays():
        for offset, state in ((lower, DECK), (upper, BEAM)):
            pos = add(PIVOT, offset)
            if piece.stage.get(*pos) != state or piece.at(pos) in piece.tiles:
                raise ValueError(("Missing or occupied airship rope connector", pos))
            piece.put(pos, state, Compound(id=String(CONNECTOR)))
