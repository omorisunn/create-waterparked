"""Check moving builds against the full scenery before Create assembles them."""

import unittest
from collections import defaultdict
from itertools import product
from math import asin, ceil, degrees, floor, hypot, sqrt

from course import GLAZED
from geometry import SetPiece
from harbour import mount, piers, pistes
from qa_world import FACES
from stage_api import Stage
from stages.skyship import PIVOT
from worldbuild import MOD, add, packed


def pier(name):
    stage = Stage(name).build()
    pistes(stage)
    piece = SetPiece(stage, *piers[name]).build_rails()
    mount(piece)
    return piece


class HarbourMotionTest(unittest.TestCase):
    def assembly(self, piece, left, right, floor, width, root, height=14, limit=2048, center_z=0):
        """Both glue and the ship's hull search require face-connected blocks."""
        stage = piece.stage
        cells = {
            q for q in product(range(left, right + 1), range(floor, floor + height),
                               range(center_z - width, center_z + width + 1))
            if stage.get(*q) != "air"
        }
        self.assertIn(root, cells)
        found = {root}
        pending = [root]
        while pending:
            p = pending.pop()
            for d in FACES:
                q = add(p, d)
                if q in cells and q not in found:
                    found.add(q)
                    pending.append(q)
        self.assertEqual(found, cells)
        if limit is not None:
            self.assertLessEqual(len(found), limit)  # Create's default maxBlocksMoved

        # The aquarium passes below two bridge stations at the same X.
        hosts = [piece.anchors[p] for p in stage.points()
                 if left <= p[0] <= right and abs(p[2]-center_z) <= width]
        aboard = {piece.at(q) for q in found if stage.get(*q).startswith(MOD + "waterslide_anchor")}
        self.assertEqual(aboard, set(hosts))
        self.assertGreaterEqual(len(hosts), 2)
        for i, host in enumerate(hosts):
            curves = piece.tiles[host]["AnchorPeerCurves"]
            neighbours = hosts[max(0, i - 1):i] + hosts[i + 1:i + 2]
            self.assertEqual({int(c["Peer"]) for c in curves}, {packed(q) for q in neighbours})
            for curve in curves:
                a, b = curve["Bezier"]["Positions"]
                self.assertEqual(tuple(a["Pos"]), (0, 0, 0))
                peer = add(host, tuple(int(v) for v in b["Pos"]))
                self.assertEqual(packed(peer), curve["Peer"])
        return found

    def sweep(self, piece, cells, moves, excepted=()):
        for delta in moves:
            for cell in cells:
                q = add(cell, delta)
                if q not in cells and q not in excepted:
                    self.assertEqual(piece.stage.get(*q), "air", (cell, q))

    def test_cloud_bridges(self):
        p = pier("skyport")
        turn = self.assembly(p, 48, 78, 33, 5, (63, 33, 0))
        # Test a full swept disk, including corners at intermediate angles
        # and the return stroke after a rider leaves the 102-degree turn.
        for x, y, z in product(range(45, 82), range(33, 47), range(-18, 19)):
            if hypot(x-63, z) <= 17.5 and (x, y, z) not in turn:
                self.assertEqual(p.stage.get(x, y, z), "air", (x, y, z))
        lift = self.assembly(p, 94, 120, 23, 5, (107, 23, 0))
        self.sweep(p, lift, [(0, i, 0) for i in range(1, 13)])
        # Include one spare block for a reloaded piston between grid stops.
        for y in (6, 7):
            self.assertEqual(p.stage.get(107, y, 0), "air")
        for y in (*range(8, 20), 21):
            self.assertTrue(p.stage.get(107, y, 0).startswith("create:piston_extension_pole"))
        self.assertTrue(p.stage.get(107, 22, 0).startswith("create:mechanical_piston_head"))
        self.assertTrue(p.stage.get(63, 32, 0).startswith("create:mechanical_bearing[facing=up"))
        jack = p.tiles[p.at((107, 20, 0))]
        self.assertEqual((int(jack["Offset"]), int(jack["ExtensionLength"])), (2, 14))
        self.assertTrue(p.stage.get(106, 20, 0).startswith("create:creative_motor[facing=east"))
        for x in (63, 107):
            self.assertNotEqual(p.stage.get(x, 0, 0), "air")
            self.assertNotEqual(p.stage.get(x, -1, 0), "air")

    def test_moored_airship(self):
        import numpy as np
        from scipy.ndimage import maximum_filter
        from sky_course import ARRIVAL, DECK, DECK_DRIVES, KEEL, TRAVEL, moored
        from stages.skyship import BOX

        p = pier("skyport")
        stage = p.stage
        # The terminal is pasted with air masked out. A hill protruding
        # through the colonnade can leave the whole flight collision-free.
        ax, _, az = ARRIVAL[0]
        plaza = stage.data[stage.oy-7:, stage.oz+az-6:stage.oz+az+58,
                           stage.ox+ax-51:stage.ox+ax+52]
        terrain = ("stone", "andesite", "moss_block", "dirt")
        intrusions = [stage.names[i] for i in np.unique(plaza) if stage.names[i] in terrain]
        self.assertEqual(intrusions, [], "Cliffs inside the terminal baths")
        self.assertEqual(PIVOT, KEEL)
        (x0, y0, z0), (x1, y1, z1) = BOX
        hull = self.assembly(p, x0, x1, y0, (z1-z0)//2, PIVOT, height=y1-y0+1,
                             limit=None, center_z=(z0+z1)//2)
        # The departure and arrival speeds come from actual pairs of kinetic
        # blocks, both of which must travel on the same plot as their rail.
        planned = {packed(p.anchors[q]): (packed(p.anchors[DECK[DECK.index(q)+1]]), rpm)
                   for q, rpm, _ in DECK_DRIVES}
        self.assertEqual(len(planned), 8)
        for cell in hull:
            if not stage.get(*cell).startswith(MOD + "accelerator_attachment"):
                continue
            hub = p.tiles[p.at(cell)]
            shaft = add(cell, (0, 0, -1))
            self.assertIn(shaft, hull)
            motor = p.tiles[p.at(shaft)]
            self.assertEqual(motor["id"], "create:motor")
            self.assertEqual(int(motor["Speed"]), int(hub["Speed"]))
            self.assertEqual(tuple(hub["Source"]), p.at(shaft))
            self.assertEqual(hub["AttachmentMaterial"]["Name"], "minecraft:yellow_concrete")
            self.assertEqual(planned.pop(int(hub["CurveA"])), (int(hub["CurveB"]), int(hub["Speed"])))
        self.assertFalse(planned)
        self.assertEqual(moored(DECK[-1]), (230, 1, 98))
        self.assertEqual(moored(DECK[-1])[0], ARRIVAL[0][0])
        self.assertGreater(ARRIVAL[0][2], moored(DECK[-1])[2])

        # Remove only the assembled blocks. Include the flume between its
        # anchors in the sweep, with room for the widest lip and curve bulge.
        cells = np.array(list(hull))
        x, y, z = cells.T
        static = stage.data != 0
        static[y+stage.oy, z+stage.oz, x+stage.ox] = False
        blocked = maximum_filter(static, size=5, mode="constant", cval=1)
        radius = ceil(max(float(p.tiles[p.anchors[q]]["Radius"]) for q in DECK))
        flume = maximum_filter(blocked, size=2*radius+1, mode="constant", cval=1)
        chord = [np.linspace(a, b, 13) for a, b in zip(DECK, DECK[1:])]
        dx, dy, dz = (np.vstack([cells, *chord]) - PIVOT).T
        # Uniform distance samples also cover the return. Even at the tip of
        # the rudder the arc between samples is shorter than half a block.
        travel = hypot(TRAVEL[0], TRAVEL[2]) + np.pi/2 * np.hypot(dx, dz).max()
        for t in np.linspace(0, 1, ceil(2*travel)+1):
            cs, sn = np.cos(t*np.pi/2), np.sin(t*np.pi/2)
            x = np.rint(PIVOT[0] + TRAVEL[0]*t + cs*dx - sn*dz).astype(int)
            y = np.rint(PIVOT[1] + TRAVEL[1]*t + dy).astype(int)
            z = np.rint(PIVOT[2] + TRAVEL[2]*t + sn*dx + cs*dz).astype(int)
            stage.bounds(x.min(), y.min(), z.min())
            stage.bounds(x.max(), y.max(), z.max())
            ix = y+stage.oy, z+stage.oz, x+stage.ox
            hit = blocked[ix]
            hit[len(hull):] = flume[tuple(a[len(hull):] for a in ix)]
            if hit.any():
                i = hit.argmax()
                self.fail(f"Insufficient skyport clearance near {(x[i], y[i], z[i])} at {t:.1%}")

    def test_harbour_train(self):
        p = pier("coastline")
        coach = self.assembly(p, 45, 100, 21, 2, (96, 21, 0))
        self.sweep(p, coach, ((dx, 0, 0) for dx in range(-5, 33)))
        bogeys = {q for q in coach if p.stage.get(*q).startswith("create:small_bogey")}
        self.assertEqual(bogeys, {(49, 21, 0), (96, 21, 0)})
        for x, z, target in ((0, -24, -18), (97, 4, 0), (129, 4, 0)):
            station = p.tiles[p.at((x, 23, z))]
            self.assertEqual(station["id"], "create:track_station")
            self.assertEqual(tuple(station["TargetTrack"]), (0, -3, target-z))
            self.assertEqual(bool(station["TargetDirection"]), x == 0)
            self.assertNotEqual(p.stage.get(x, 22, z), "air")
            self.assertEqual(p.stage.get(x, 23, z + (1 if x == 0 else -1)), "air")
        self.curve_clearance(p, coach)
        # Flight from the moving nose passes just over the end of the line.
        for q in product(range(137, 145), range(19, 30), range(-1, 2)):
            self.assertEqual(p.stage.get(*q), "air", q)

    def test_curve_connections(self):
        p = pier("coastline")
        curves = (((4, -18), (23, -9)), ((24, -9), (43, 0)))
        endpoints = {q for pair in curves for q in pair}
        rails = endpoints | {(x, -18) for x in range(-8, 4)} | {(x, 0) for x in range(44, 136)}
        self.assertEqual(rails, {
            (x, z) for x, z in product(range(-9, 137), range(-20, 2))
            if p.stage.get(x, 20, z).startswith("create:track[shape=xo")
        })
        for x, z in rails:
            self.assertNotEqual(p.stage.get(x, 19, z), "air")
            self.assertEqual("turn=true" in p.stage.get(x, 20, z), (x, z) in endpoints)
        for start, end in curves:
            for here, there in ((start, end), (end, start)):
                x, z = here
                dx, dz = there[0]-x, there[1]-z
                self.assertLess(hypot(dx, dz), 32)  # default placement reach
                self.assertGreaterEqual(abs(dx)-1, 2*abs(dz))
                direction = 1 if here == start else -1
                tile = p.tiles[p.at((x, 20, z))]
                self.assertEqual(tile["id"], "create:track")
                connection, = tile["Connections"]
                self.assertEqual(bool(connection["Primary"]), here == start)
                self.assertEqual(connection["Material"], "create:andesite")
                self.assertEqual([tuple(c["Pos"]) for c in connection["Positions"]], [(0, 0, 0), (dx, 0, dz)])
                self.assertEqual([tuple(c["V"]) for c in connection["Starts"]],
                                 [((direction+1)/2, 0, .5), (dx+(1-direction)/2, 0, dz+.5)])
                self.assertEqual([tuple(c["V"]) for c in connection["Axes"]], [(direction, 0, 0), (-direction, 0, 0)])
                self.assertEqual([tuple(c["V"]) for c in connection["Normals"]], [(0, 1, 0)] * 2)

    def curve_clearance(self, p, coach):
        # Sample the rear bogey from its westbound stop across both Beziers.
        # The front bogey stays on the straight, 47 blocks away in space.
        rear = [(x / 2, -18) for x in range(2, 10)]
        for x, z in ((4, -18), (24, -9)):
            for i in range(61):
                t = i / 60
                u = 1 - t
                cx, cz = x + .5 + 27*t*u*u + 27*t*t*u + 18*t**3, z + 27*u*t*t + 9*t**3
                rear.append((cx, cz))
                # Match the two outer samples of Create's track paver.
                dx, dz = u*u + t*t, 2*u*t
                for side in (-.97, .97):
                    scale = side / hypot(dx, dz)
                    q = round(cx+scale*dz), 19, round(cz-scale*dx)
                    self.assertNotEqual(p.stage.get(*q), "air", q)
            rear.extend((x + offset, z + 9) for offset in (19, 19.5, 20))
        self.assertAlmostEqual(degrees(asin(-rear[0][1] / 47)), 22.52, places=2)
        columns = defaultdict(set)
        for x, y, z in coach:
            columns[x, z].add(y)
        # Include the overhanging flume and mouth, beyond the glue box.
        roof = sorted((x, y, float(p.tiles[host]["Radius"])) for (x, y, z), host in p.anchors.items()
                      if 45 <= x <= 100 and z == 0)
        for (a, y, r), (b, h, radius) in zip(roof, roof[1:]):
            for x in range(a, b+1):
                t = (x-a) / (b-a)
                centre, width = round(y + t*(h-y)), round(r + t*(radius-r))
                top = centre + (width if a in GLAZED["coastline"] else 1)
                for z in range(-width, width+1):
                    columns[x, z].update(range(centre-width, top+1))
        swept = defaultdict(set)
        for u, v in rear:
            self.assertNotEqual(p.stage.get(round(u), 19, round(v)), "air", (u, v))
            sn = -v / 47
            cs = sqrt(1 - sn*sn)
            self.assertGreater(u + 47*cs, 43)
            half = (1 + cs + sn) / 2 - 1e-6
            for (x, z), ys in columns.items():
                px, pz = u + (x-49)*cs - z*sn, v + (x-49)*sn + z*cs
                for ix in range(ceil(px-half), floor(px+half)+1):
                    for iz in range(ceil(pz-half), floor(pz+half)+1):
                        swept[ix, iz].update(ys)
        collisions = {(x, y, z) for (x, z), ys in swept.items() for y in ys
                      if (x, y, z) not in coach and p.stage.get(x, y, z) != "air"}
        self.assertEqual(len(collisions), 0, sorted(collisions)[:10])


if __name__ == "__main__":
    unittest.main()
