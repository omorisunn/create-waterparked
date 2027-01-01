package net.omori_sunny.create_waterparked.game.physics

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.content.raft.RaftClearance
import net.omori_sunny.create_waterparked.content.raft.RaftPose
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSector
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry.Frame
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.flow.api.FlowSpaceKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.flow.api.SlideAnchorLiftContract as Lift
import net.omori_sunny.create_waterparked.game.flow.solver.FrozenEdge
import kotlin.math.abs
import kotlin.math.hypot

/** Exercises the server's mouth test without a world or an entity registry. */
object RaftSlideEntryTest {
    @JvmStatic fun main(args: Array<String>) {
        RaftPoseTest.run()
        if ("--pose-benchmark" in args) RaftPoseTest.benchmark()
        rollerSweep()
        firstScan()
        flightSweep()
        worldObstacles()
        downhillClearance()
        RaftClearanceIndexTest.run()
        if ("--clearance-benchmark" in args) RaftClearanceIndexTest.benchmark()
        topEntry()
        handoff()
        val x = Vec3(1.0, .0, .0)
        val y = Vec3(.0, 1.0, .0)
        val z = Vec3(.0, .0, 1.0)
        val bow = RaftPose.flat(0f)
        for (width in listOf(1.0, 2.0)) {
            val frame = Frame(0f, Vec3.ZERO, z, x, y, (width / 2 + .5).toFloat())
            fun hit(a: Double = -.001, b: Double = .001, at: Vec3 = Vec3.ZERO,
                    drift: Vec3 = Vec3.ZERO, pose: RaftPose = bow, mouth: Frame = frame,
                    inward: Vec3 = z) = RaftSlideEntry.hit(mouth, inward, at.add(z.scale(a)),
                at.add(z.scale(b)).add(drift), pose, width * .5)?.takeIf { it.clearance >= 0.0 }

            // The roller moves the root by 0.002 blocks without setting deltaMovement.
            val slow = checkNotNull(hit()) { "Lost the $width-wide raft on a slow roller" }
            check(abs(slow.fraction - .5) < 1e-8 && abs(slow.speed - .04) < 1e-8)
            val floating = Vec3(.04, -.5, .0)
            check((hit(-.12, .04, floating)?.point?.distanceToSqr(floating) ?: 1.0) < 1e-12) {
                "A flat $width-wide hull fits below the axis even when its bounding disk does not"
            }
            check(hit(.0, .002) != null)
            check(hit(.0, .4)?.fraction == 0.0) { "Start exactly on the plane at speed" }
            check(hit(-.001, .001, drift = y.scale(.03)) != null) { "Water bob is not lateral drift" }
            check(hit(-.02, .02, drift = x.scale(.015), pose = RaftPose.flat(-12f)) != null)
            val overlap = checkNotNull(hit(.08, .082))
            check(overlap.fraction == 1.0 && abs(overlap.point.z - .082) < 1e-9) { "Do not rewind a late pickup" }
            check(hit(.5, .51) == null && hit(-.6, -.58) == null)
            check(hit(.05, .05) == null && hit(.1, .095) == null && hit(.01, -.01) == null)
            check(hit(pose = RaftPose.flat(180f)) == null) { "Reversing stern first" }
            check(hit(pose = RaftPose.flat(90f)) == null) { "Broadside" }
            check(hit(drift = x.scale(.08)) == null) { "Across the mouth" }
            check(hit(at = x.scale(1.0)) == null) { "Parallel lane" }
            check(hit(at = x, mouth = frame.copy(radius = 3f)) == null) { "A wide mouth must not steal the next lane" }
            check(hit(pose = RaftPose.flat(55f), mouth = frame.copy(radius = 3f)) == null) { "Bow points across the lane" }
            check(hit(at = x.scale(.405)) == null) { "Outside the rim" }
            check(hit(mouth = frame.copy(radius = (width * .5 + .1).toFloat())) == null) { "Too narrow" }
            val pinched = FloatArray(SlideProfile.SAMPLES) { .45f }
            check(hit(mouth = frame.copy(profile = pinched)) == null) { "Solid shaped wall" }
            val notch = FloatArray(SlideProfile.SAMPLES) { if (it == 0) .45f else 1f }
            check(hit(mouth = frame.copy(profile = notch)) == null) { "Collision between the two right-hand corners" }
            check(hit(.1, -.1, pose = RaftPose.flat(180f), inward = z.scale(-1.0)) != null)
            val drop = Frame(0f, Vec3.ZERO, y.scale(-1.0), x, z, 2f)
            fun fall(f: Frame, drift: Double) = RaftSlideEntry.hit(f, f.tangent, y.scale(.01),
                Vec3(drift, -.01, .0), bow, width * .5)?.takeIf { it.clearance >= .0 }
            check(fall(drop, .0) != null && fall(drop, .2) == null) { "Skimming a vertical shaft is not falling in" }
            check(fall(drop.copy(radius = frame.radius), .0) == null) { "The horizontal bow must clear the shaft" }
            val downhill = Vec3(.0, -.8, .6)
            check(hit(mouth = frame.copy(tangent = downhill, up = downhill.cross(x)), inward = downhill) != null) {
                "Measure the slice at a sloped lip, not the shadow of the entire hull"
            }
            riders(width, frame.copy(radius = if (width == 1.0) 1f else 1.25f))
        }
        println("Raft entry OK: both hulls, roller, waterline, overlap, direction, neighbours, walls, riders and bends")
    }

    private fun rollerSweep() {
        for (travel in Direction.Plane.HORIZONTAL) for (width in listOf(1.0, 2.0)) {
            val run = RaftLaunch(SlideSpace.Main, BlockPos.ZERO.relative(travel), travel, 2)
            val up = Vec3(0.0, 1.0, 0.0)
            val side = up.cross(run.axis)
            val frame = Frame(0f, run.exit, run.axis, side, up, (width / 2 + .5).toFloat())
            fun sweep(from: Double, to: Double, lip: Frame = frame, space: SlideSpace = SlideSpace.Main) =
                run.crossing(space, lip, lip.tangent, 2.0 - from, to - from, width * .5)
            val fast = checkNotNull(sweep(1.6375, 2.0375)) { "192 RPM skipped the last quarter" }
            check(abs(fast.fraction - .90625) < 1e-6 && abs(fast.speed - 8.0) < 1e-6)
            val r = frame.radius.toDouble()
            val lift = Lift.effectiveLift(r, Lift.DEFAULT_RAW_LIFT, Lift.safeLift(Lift.outerRadius(r, .5)))
            fun clears(y: Int, edit: Double = .0): Boolean {
                val axisY = Lift.resolvedCenter(BlockPos(0, y, 0), Direction.UP, lift + edit).y
                val lip = frame.copy(center = Vec3(run.exit.x, axisY - 3, run.exit.z))
                return (sweep(1.6375, 2.0375, lip)?.clearance ?: -1.0) >= .0
            }
            check(clears(1) && clears(0) && !clears(2) && !clears(3))
            val limit = kotlin.math.sqrt((r - .1) * (r - .1) - width * width / 4) - RaftClearance.HALF_HEIGHT
            val delta = limit + 3 + run.exit.y - (1.25 + lift)
            check(clears(1, delta - .0001) && !clears(1, delta + .0001)) { "Hull corners at the default lift" }
            val extended = frame.copy(center = run.exit.subtract(run.axis.scale(.5)))
            check(sweep(1.4375, 1.4375 + 32.0 / 480, extended) != null) { "Cross the extended lip before ejection" }
            check(sweep(1.4375, 1.4375 + 32.0 / 480) == null)
            check(sweep(1.77083, 1.83750, extended) == null) { "Do not invent a second crossing downstream" }
            check(sweep(1.6375, 2.0375, frame.copy(center = run.exit.add(run.axis.scale(.02)))) == null)
            check(sweep(1.6375, 2.0375, frame.copy(tangent = run.axis.reverse())) == null)
            check(sweep(1.6375, 2.0375, frame.copy(center = run.exit.add(side), radius = 3f)) == null)
            check(sweep(1.6375, 2.0375, space = SlideSpace.Contraption(3)) == null)
            check(sweep(1.6375, 2.0375, frame.copy(radius = (width / 2).toFloat()))!!.clearance < 0.0)
            val a = extended.center.add(run.axis.scale(.27083))
            val b = extended.center.add(run.axis.scale(.33750))
            val pose = RaftPose.flat(travel.toYRot())
            // A remote plot origin must never enter the main-world sweep. Transform only
            // the support of a deployed boat; the inventory cannot bridge the two spaces.
            val plot = RaftLaunch(SlideSpace.SubLevel(java.util.UUID(0, 1)), BlockPos(5000000, 12, 20), Direction.WEST, 2)
            val world = checkNotNull(plot.onMain(run.exit, run.axis, up))
            check(plot.onMain(run.exit, run.axis, up.reverse()) == null)
            check(world.crossing(SlideSpace.Main, frame, run.axis, .01, .1, width / 2) == null)
            for (gap in listOf(.0, .5)) {
                val lip = frame.copy(center = run.exit.add(run.axis.scale(gap)))
                val from = lip.center.subtract(run.axis.scale(.04))
                val to = lip.center.add(run.axis.scale(.04))
                fun sweepWorld(a: Vec3, b: Vec3) = RaftSlideEntry.hit(lip, run.axis, a, b, pose, width / 2, world)
                check(sweepWorld(from, to) != null && sweepWorld(lip.center, to) != null)
                check(sweepWorld(to, to.add(run.axis.scale(.04))) == null && sweepWorld(to, from) == null)
                check(sweepWorld(from.add(side), to.add(side)) == null)
                check(world.support(to.subtract(up.scale(.01)), run.axis)?.first?.y == run.exit.y)
            }
            // Immediately after a reversal the roller can drive a still backwards-facing hull.
            // Only an actual sweep along this run may use its heading instead of the yaw.
            for (rpm in listOf(32.0, 192.0)) {
                val step = run.axis.scale(rpm / 480)
                val speed = rpm / 480
                // A lip beyond the deck must be reached by the deployed hull, not a
                // synthetic crossing or a second item throw. A blocked spawn consumes nothing.
                var count = 3
                var placements = 0
                fun release(remaining: Double, clear: Boolean) = run.release(remaining, speed, { center, velocity ->
                    check(center == run.exit && velocity == step)
                    placements++
                    clear
                }, { count-- })
                check(!release(speed + .001, true) && !release(-.001, true) && placements == 0)
                check(release(speed, false) && count == 3 && placements == 1)
                check(release(speed / 2, true) && count == 2 && placements == 2)
                check(release(.0, true) && count == 1 && placements == 3)
                val start = run.exit.subtract(step.scale(.5))
                val end = start.add(step)
                val stern = RaftPose.flat(travel.opposite.toYRot())
                val sideways = RaftPose.flat(travel.clockWise.toYRot())
                fun driven(from: Vec3, to: Vec3, hull: RaftPose, bar: Boolean = false) =
                    RaftSlideEntry.hit(frame, run.axis, from, to, hull, width / 2, run, blocked = { bar })
                val clear = checkNotNull(driven(start, end, pose)).clearance
                check(abs((driven(start, end, stern)?.clearance ?: -1.0) - clear) < 1e-6) {
                    "A $width-wide boat driven $travel by $rpm RPM must follow its movement, not stale yaw"
                }
                check(driven(start, end, sideways) == null && driven(end, start, stern) == null)
                check(driven(start, end, stern, true) == null && driven(start.add(side), end.add(side), stern) == null)
                val ahead = frame.copy(center = run.exit.add(run.axis.scale(.5)))
                val beforeLip = ahead.center.subtract(step.scale(.5))
                val afterLip = beforeLip.add(step)
                check(run.crossed(ahead, run.axis, beforeLip, afterLip, pose, width / 2))
                check(!run.crossed(ahead, run.axis, start, end, pose, width / 2))
            }
            val before = run.exit.add(run.axis.scale(.6 + 13 * 32.0 / 480 - 2.0))
            val after = before.add(run.axis.scale(32.0 / 480))
            check(run.crossed(extended, run.axis, before, after, pose, width / 2)) { "Fifteenth contact must not pack before Post" }
            check(!run.crossed(extended, run.axis, after, after.add(run.axis.scale(.1)), pose, width / 2))
            check(RaftSlideEntry.hit(extended, run.axis, a, b, pose, width / 2) == null)
            val late = checkNotNull(RaftSlideEntry.hit(extended, run.axis, a, b, pose, width / 2, run))
            check(late.fraction == 1.0 && late.point == b)
            // 1.45 -> 1.85 (wet job pending) -> 2.25 (published) -> 2.65 (too late).
            fun at(offset: Double) = run.exit.add(run.axis.scale(offset - 2.0))
            fun entered(from: Double, to: Double) =
                RaftSlideEntry.hit(extended, run.axis, at(from), at(to), pose, width / 2, run)
            check(entered(2.25, 2.65) == null)
            val resumed = checkNotNull(entered(1.85, 2.25))
            check(resumed.fraction == 1.0 && resumed.point == at(2.25) && abs(resumed.speed - 8.0) < 1e-6)
            check(entered(.15, 2.25) == null) { "Never treat a multi-block teleport as a roller step" }
            check(!run.crossed(extended, run.axis, at(.15), at(2.25), pose, width / 2)) { "No pack veto after teleport" }
            check(run.nearLip(extended.center, run.axis, at(1.85)))
            check(!run.nearLip(extended.center, run.axis, at(2.65)))
            check(!run.nearLip(extended.center.add(side), run.axis, at(1.85)))
            check(!run.nearLip(extended.center, run.axis.reverse(), at(1.85)))
            check(run.sameRun(RaftLaunch(SlideSpace.Main, BlockPos.ZERO.relative(travel), travel, 2)))
            check(!run.sameRun(RaftLaunch(SlideSpace.Contraption(3), BlockPos.ZERO.relative(travel), travel, 2)))
            check(!run.sameRun(null))
        }
    }

    private fun firstScan() {
        val mouths = RaftMouths()
        val space = FlowSpaceKey.Ponder.fresh()
        val z = Vec3(.0, .0, 1.0)
        val up = Vec3(.0, 1.0, .0)
        val first = Frame(0f, Vec3.ZERO, z, up.cross(z), up, 1f)
        val last = first.copy(t = 1f, center = z.scale(64.0))
        val start = z.scale(1.6375 - 2.0)
        check(mouths.nearby(space, start) == null) { "The first BE tick must not eject before Post" }
        mouths.scanned(space)
        check(mouths.nearby(space, start)?.isEmpty() == true) { "An empty Post must release the stack on retry" }
        val edge = FrozenEdge(SlideEdgeKey(space, 1L, 2L), listOf(first, last),
            WaterslideSectorConfig.defaultConfig(), up.scale(-32.0), true, true)
        mouths.add(edge)
        check(mouths.nearby(space, start)?.single() == edge to true)
        check(mouths.nearby(space, last.center)?.single() == edge to false)
        check(mouths.nearby(space, z.scale(32.0))?.isEmpty() == true)
        check(mouths.nearby(FlowSpaceKey.Ponder.fresh(), start) == null)
        mouths.clear()
        check(mouths.nearby(space, start) == null)
    }

    private fun flightSweep() {
        val z = Vec3(.0, .0, 1.0)
        val up = Vec3(.0, 1.0, .0)
        val pose = RaftPose.flat(0f)
        for (width in listOf(.5, 1.0)) {
            val lip = Frame(0f, Vec3.ZERO, z, up.cross(z), up, (width + .5).toFloat())
            fun flight(from: Double, to: Double, bar: Boolean = false) = RaftSlideEntry.hit(
                lip, z, z.scale(from), z.scale(to), pose, width, airborne = true, blocked = { bar })
            check(flight(-.6, -.1) == null) { "Proximity to the next tube is not an entry" }
            check(flight(-.2, .2, true) == null) { "A flight must not bypass a grab bar" }
            check(flight(.02, .2) == null) { "No late catch behind a bar" }
            check(flight(-.2, .2)?.fraction == .5) { "A clear second tube must accept an actual crossing" }
        }
    }

    private fun downhillClearance() {
        val up = Vec3(.0, 1.0, .0)
        for (direction in Direction.Plane.HORIZONTAL) for (width in listOf(.5, 1.0)) {
            val last = BlockPos(8754274, -12, -6248713)
            val run = RaftLaunch(SlideSpace.Main, last, direction, 3)
            val plate = AABB(.0, .0, .0, 1.0, 3.0 / 16, 1.0).move(last)
            val hull = RaftClearance(width, emptyList())
            val down = RaftPose.from(run.axis.add(.0, -.25, .0), up)
            val center = run.exit.add(run.axis.scale(.65))
            fun blocked(at: Vec3, pose: RaftPose) = hull.Sweep { _, box, normal ->
                check(normal != null)
                if (at === center) {
                    check(plate.intersects(box)) { "The pitched bow lowers the AABB below the plate" }
                    check(!run.abovePlate(plate, box, null)) { "Passenger boxes must retain full clearance" }
                }
                !run.abovePlate(plate, box, normal)
            }.blocked(at, pose)

            check(!blocked(center, down)) { "The stern is above the roller on a downhill launch" }
            check(blocked(run.exit.subtract(run.axis.scale(.4)), down)) { "The bow still cuts into the roller" }
            check(blocked(center, RaftPose.from(run.axis.add(.0, .25, .0), up))) { "The stern cuts into the roller" }
            check(blocked(run.exit.subtract(up.scale(.001)), RaftPose.flat(direction.toYRot())))
        }
    }

    private fun worldObstacles() {
        val step = (7 + 32.0 / 24) / 20
        val p = Vec3(.0, 3.28125, .0)
        val pose = RaftPose.flat(0f)
        val wall = AABB(-1.0, 3.0, 1.0, 1.0, 4.0, 2.0)
        check(step + .55 < wall.minZ && step + 1 > wall.minZ)
        val beam = AABB(-1.0, 4.0, .1, 1.0, 5.0, .8)
        val head = RaftClearance.Head(Vec3(.0, 1.2625, .34375), .3)
        for (width in listOf(.5, 1.0)) {
            val empty = RaftClearance(width, emptyList())
            val full = RaftClearance(width, listOf(head))
            val front = empty.Sweep { sweep, _, _ -> sweep.intersects(wall) }
            check(!front.blocked(p, pose) && front.blocked(p.add(.0, .0, step), pose))
            check(!empty.Sweep { box, _, _ -> box.intersects(beam) }.blocked(p, pose))
            check(full.Sweep { box, _, _ -> box.intersects(beam) }.blocked(p, pose))
            val diving = RaftPose.from(Vec3(.0, -1.0, .0), pose.forward)
            val overhead = AABB(-.25, p.y + .78, .20, .25, p.y + .83, .25)
            fun collides(body: RaftClearance) = body.Sweep { box, _, _ -> box.intersects(overhead) }.blocked(p, diving)
            check(!collides(empty) && collides(full)) { "The seat tilts, but the rider stays upright under the beam" }
            val across = empty.Sweep { box, _, _ -> box.intersects(wall) }
            check(!across.blocked(p.add(.0, .0, -2.0), pose) && across.blocked(p.add(.0, .0, 4.0), pose))
            val samples = (0..1).map { SlideSample(.05 * it, p.add(.0, .0, step * it), p, pose.forward, pose.up, 2f, 8.0) }
            check(RaftClearance.stopped(samples.take(1)) == null)
            val stopped = checkNotNull(RaftClearance.stopped(samples))
            check(stopped.endReason == SlideEndReason.BLOCKED && stopped.exitVelocity == Vec3.ZERO &&
                stopped.exitPosition == samples.last().position)
        }
    }

    private fun topEntry() {
        val y = Vec3(0.0, 1.0, 0.0)
        val z = Vec3(0.0, 0.0, 1.0)
        val edgeKey = SlideEdgeKey(FlowSpaceKey.Ponder.fresh(), 1L, 2L)
        for (width in listOf(1.0, 2.0)) {
            val first = Frame(0f, Vec3.ZERO, z, y.cross(z), y, (width / 2 + .5).toFloat())
            val last = first.copy(t = 1f, center = z.scale(6.0))
            fun drop(s: Double = .25, open: Boolean = true, blocked: Boolean? = null, lateral: Double = .0,
                     motion: Vec3 = y.reverse(), yaw: Float = 0f): Boolean {
                val config = WaterslideSectorConfig().apply {
                    if (open) sectors += WaterslideSector(0, SectorMaterial.OPEN)
                    sectors += WaterslideSector(1, SectorMaterial.BLOCK)
                }
                val edge = FrozenEdge(edgeKey, listOf(first, last), config, y.scale(-32.0), true, true)
                val point = Vec3(lateral, .39, s)
                return RaftSlideEntry.topEntry(edge, s, point, motion, RaftPose.flat(yaw), width / 2) { it == blocked }
            }
            check(drop()) { "Unobstructed vertical descent 1/4 block from an open end" }
            check(drop(s = 5.75, yaw = 180f))
            check(!drop(open = false) && !drop(blocked = true) && !drop(s = 5.75, yaw = 180f, blocked = false))
            check(!drop(s = 1.03, blocked = true) && !drop(s = 4.97, yaw = 180f, blocked = false)) { "Stern overlaps bar thickness" }
            check(drop(s = 1.076, blocked = true)) { "Past the bar" }
            check(!drop(s = 1.11, yaw = 10f, blocked = true)) { "Oblique stern still overlaps the bar" }
            check(drop(s = 3.0, motion = z, blocked = true)) { "The lip guard must leave distant side entries alone" }
            check(!drop(lateral = 1.0) && !drop(motion = y) && !drop(motion = z.reverse()))
            val radial = y.scale(.62625)
            val gravity = y.scale(-32.0)
            val wall = first.radius - SLIDE_WALL_THICKNESS
            check(RaftClearance.settling(radial, z, gravity, wall)) { "Stern still on the roller, bow under an open rim" }
            check(RaftClearance.settling(radial, y.reverse(), gravity, wall))
            check(!RaftClearance.settling(radial, y, gravity, wall)) { "Leaving upwards through the opening" }
            check(!RaftClearance.settling(radial.reverse(), y.reverse(), gravity, wall)) { "An open bottom is not a floor" }
            check(!RaftClearance.settling(radial, z, gravity, .5)) { "Outside the rim" }
        }
    }

    private fun handoff() {
        for (spawn in listOf(false, true)) for (accept in listOf(false, true)) {
            var count = 3
            var live = 0
            var sessions = 0
            val ok = RaftSlideEntry.handoff(add = { if (spawn) live++; spawn }, enter = {
                check(live == 1 && count == 3)
                if (accept) sessions++
                accept
            }, discard = { live-- }, consume = { check(sessions == 1); count-- })
            check(ok == (spawn && accept) && count + live == 3 && live == sessions)
        }
    }

    private fun riders(width: Double, frame: Frame) {
        val closed = WaterslideSectorConfig().apply { sectors += WaterslideSector(0, SectorMaterial.BLOCK) }
        val openTop = WaterslideSectorConfig().apply {
            sectors += WaterslideSector(0, SectorMaterial.OPEN)
            sectors += WaterslideSector(1, SectorMaterial.BLOCK)
        }
        val front = if (width == 1.0) 5.5 / 16 else .375
        val seats = if (width == 1.0) listOf(.0) else listOf(-.375, .375)
        val heads = seats.flatMap { x -> listOf(-front, front).map { z ->
            RaftClearance.Head(Vec3(x, .03125 + 1.8 - .6 + .03125, z), .3)
        } }
        val halfWidth = width * .5
        val inner = frame.radius - SLIDE_WALL_THICKNESS
        val disk = hypot(halfWidth, .09375)
        val afloat = Vec3(.0, if (width == 1.0) -.5 else -.4, .0)
        fun sample(center: Vec3) = SlideSample(.0, center, frame.center, frame.tangent, frame.up, frame.radius, 7.0)
        val empty = RaftClearance(halfWidth, emptyList()).apply { add(listOf(frame), closed) }
        val loaded = RaftClearance(halfWidth, heads).apply { add(listOf(frame), closed) }
        check(empty.fits(sample(afloat)) && loaded.fits(sample(afloat)))
        val roof = WaterslideSectorLayout.place(closed)
        check(empty.solverRadius(frame, afloat, frame.tangent, roof) == disk)
        // PhysicsSlideTrajectory limits the centre's distance to innerWall - poseRad.
        fun resting(radius: Double) = sample(frame.up.scale(radius - inner))
        check(!loaded.fits(resting(disk))) { "Old disk lifts seated heads through the roof" }
        // Choose the radius before a trajectory and its nearby wall grid exist.
        val entering = RaftClearance(halfWidth, heads)
        val support = entering.solverRadius(frame, afloat, frame.tangent, roof)
        check(entering.solverRadius(frame, afloat, frame.tangent, WaterslideSectorLayout.place(openTop)) == disk)
        check(support > 0 && support < disk && loaded.fits(resting(support))) { "Room for hull and heads" }
        check(!loaded.fits(sample(Vec3.ZERO))) { "Riders still hit a closed roof" }
        check(RaftClearance(halfWidth, heads).apply { add(listOf(frame), openTop) }.fits(sample(Vec3.ZERO)))
        val dir = Vec3(1.0, .0, 1.0).normalize()
        val turn = frame.copy(center = Vec3(.7 * (1.0 - dir.z), .0, .7 * dir.x),
            tangent = dir, lateral = frame.up.cross(dir))
        empty.add(listOf(turn), closed)
        check(!empty.fits(sample(afloat))) { "The bow still strikes the wall in a tight bend" }
    }
}
