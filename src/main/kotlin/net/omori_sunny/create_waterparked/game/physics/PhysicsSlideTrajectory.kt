package net.omori_sunny.create_waterparked.game.physics

import com.simibubi.create.content.trains.track.BezierConnection
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentKinetics
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalLink
import net.omori_sunny.create_waterparked.content.attachment.portal.SlidePortal
import net.omori_sunny.create_waterparked.content.attachment.accelerator.AcceleratorAttachment
import net.omori_sunny.create_waterparked.content.raft.RaftClearance
import net.omori_sunny.create_waterparked.content.raft.RaftPose
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.waterslide.PlacedSector
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.game.SlideAnchorIndex
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.SlideProfile
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation
import net.omori_sunny.create_waterparked.game.flow.api.*
import net.omori_sunny.create_waterparked.game.flow.solver.SurfaceProfileBuilder
import net.omori_sunny.create_waterparked.game.flow.solver.unwrap
import net.omori_sunny.create_waterparked.game.fluids.FlowResponse
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.Mth
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.max
import kotlin.math.sin

// free-flight 3d physics inside the slide tube
object PhysicsSlideTrajectoryBuilder {

    private const val GRAVITY = 32.0
    private const val DT = 1.0 / 100.0
    private const val SAMPLE_INTERVAL = 1.0 / 20.0
    private const val TUBE_MAX_TIME = 120.0
    private const val MAX_TIME = 300.0
    private const val MIN_WALL_DIST = 0.05
    private const val WORKER_FALL_TIME = 2.0

    private data class TubeFrame(
        val center: Vec3,
        val tangent: Vec3,
        val lateral: Vec3,
        val up: Vec3,
        val radius: Float,
        val profile: FloatArray? = null
    )

    private data class TubeInterval(val field: SlideSurfaceField?, val s0: Double, val s1: Double,
                                    val sectors: List<PlacedSector>)
    private class Tube {
        val frames = ArrayList<TubeFrame>()
        val intervals = ArrayList<TubeInterval>()
        var portals: List<PortalWindow> = emptyList()
        val distance by lazy {
            DoubleArray(frames.size).also { s ->
                for (i in 1..frames.lastIndex) s[i] = s[i-1]+frames[i].center.distanceTo(frames[i-1].center)
            }
        }
        fun distanceAt(hit: TubeHit) = distance[hit.idx]+(distance[hit.idx+1]-distance[hit.idx])*hit.t
        var startOpen = false
        var endOpen = false
        val curves = HashSet<BezierConnection>()
        val spans = ArrayList<CurveSpan>()
        var cursor = 0
        val tangentBlend = UnitBlend()
        val lateralBlend = UnitBlend()
        val upBlend = UnitBlend()

        var bodyRadius = .0
        var mob: MobSlide? = null
        fun hit(pos: Vec3): TubeHit = tubeHit(this, pos)
    }

    private class CurveSpan(
        val curve: BezierConnection,
        val first: Int,
        val last: Int,
        val reversed: Boolean
    )

    private class PortalWindow(val route: PortalLink, val first: Int, val last: Int)
    private class PortalHit(val link: PortalLink, val fraction: Double)

    private fun windows(access: SlideSpaceAccess, tube: Tube): List<PortalWindow> {
        val level = access.level
        if (access.space is SlideSpace.Contraption || !SlideAttachmentManager.hasPortals(level)) return emptyList()
        val windows = ArrayList<PortalWindow>()
        for (span in tube.spans) {
            val a = span.curve.bePositions.first
            val b = span.curve.bePositions.second
            for (host in SlideAttachmentManager.onEdge(level,a,b)) {
                if (host.type() !== ModSlideAttachments.PORTAL) continue
                val link = SlidePortal.resolve(host) ?: continue
                if (link.transform.exitOnly) continue
                if (access.getBlockEntity(link.source.a) !== level.getBlockEntity(link.source.a) ||
                    access.getBlockEntity(link.target.a) !== level.getBlockEntity(link.target.a)) continue
                windows.add(PortalWindow(link,span.first,span.last))
            }
        }
        return windows
    }

    /** Test the swept centre against the actual slice, not the nearest sample
     * or a distance from the base. Search only the current curve span and
     * any spans crossed in this step. Other slides can run directly overhead. */
    private fun Tube.crossing(from: Vec3, to: Vec3, start: Int, end: Int): PortalHit? {
        var closest: PortalHit? = null
        for (i in portals.indices) {
            val window = portals[i]
            if (maxOf(start,end) < window.first || minOf(start,end) >= window.last) continue
            val k = window.route.transform.crossing(from,to) ?: continue
            if (closest == null || k < closest.fraction) closest = PortalHit(window.route,k)
        }
        return closest
    }

    private fun portalObstructed(access: SlideSpaceAccess, center: Vec3, width: Double, height: Double, feet: Double): Boolean {
        val world = access.toWorld(center)
        if (!access.level.worldBorder.isWithinBounds(BlockPos.containing(world))) return true
        return worldBlocksCollide(access.level,world,width,height,feet) ||
            access is SubSlideSpaceAccess && worldBlocksCollide(access.level,center,width,height,feet)
    }

    /** A trajectory is a prediction. Re-resolve only the bases crossed in
     * this tick. An anchor can unload independently of its base and a player
     * can build a wall after the physics samples were recorded. */
    internal fun passagesClear(access: SlideSpaceAccess, path: SlideTrajectory, start: Int, end: Int,
                               width: Double, height: Double, feet: Double, raft: RaftClearance? = null): Boolean {
        if (path.passages.isEmpty() || end <= start) return true
        val level = access.level
        for (i in path.passages) {
            if (i <= start) continue
            if (i > end) break
            val before = path.samples[i-1]
            val after = path.samples[i]
            val pass = after.passage ?: return false
            val host = access.getBlockEntity(pass.host ?: return false) as? SlideAttachmentBlockEntity ?: return false
            val link = SlidePortal.resolve(host) ?: return false
            val tx = link.transform
            if (!tx.canEnterAlong(tx.from.normal.dot(pass.departure)) ||
                tx.from.center.distanceToSqr(before.tubeCenter) > 1e-8 ||
                tx.to.center.distanceToSqr(after.tubeCenter) > 1e-8 ||
                tx.from.up.dot(before.up) < .999999 || tx.to.up.dot(after.up) < .999999 ||
                abs(tx.from.normal.dot(pass.departure)) < .999999 ||
                tx.vector(pass.departure).dot(pass.arrival) < .999999 ||
                !tx.contains(before.center) || tx.point(before.center).distanceToSqr(after.center) > 1e-8) return false
            val hull = raft?.let { RaftObstacles(access,it,null) }
            for (j in i-1..i) {
                val sample = path.samples[j]
                if (hull != null) {
                    if (!level.worldBorder.isWithinBounds(BlockPos.containing(access.toWorld(sample.center))) ||
                        hull.blocked(sample)) return false
                } else if (portalObstructed(access,sample.center,width,height,feet)) return false
            }
        }
        return true
    }

    private class Destination(val tube: Tube, val index: Int)

    private fun destination(access: SlideSpaceAccess, link: PortalLink, velocity: Vec3): Destination? {
        val target = link.target
        val tube = buildTube(access,target.curve,velocity.dot(target.frame.normal) > .0) ?: return null
        val span = tube.spans.firstOrNull { sameEdge(it.curve,target.curve) } ?: return null
        if (tube.frames.size < 2) return null
        return Destination(tube,nearestInSpan(tube.frames,span,target.frame.center))
    }

    private class AcceleratorWindow(
        val first: Double,
        val last: Double,
        val angle: Double,
        val magnitude: Double,
        val sign: Double
    ) {
        var wasInside = false
    }

    private data class TubeHit(
        val center: Vec3,
        val tangent: Vec3,
        val lateral: Vec3,
        val up: Vec3,
        val radius: Float,
        val sectors: List<PlacedSector>,
        val field: SlideSurfaceField?,
        val arc: Double,
        val wet: WetSpan?,
        val orientation: Double,
        val idx: Int,
        val t: Double,
        val atEnd: Boolean,
        val atStart: Boolean,
        val profile: FloatArray? = null
    ) {
        val watered get() = wet != null
        fun sample(time: Double,pos: Vec3,vel: Vec3) = SlideSample(time,pos,center,safeTangent(vel,tangent),up,radius,
            vel.length(),true,watered,field?.edge,arc,field?.generation ?: 0L,wet?.runId)
        fun innerWallAt(angleDeg: Float): Double {
            val inner = max(0.1, radius - SLIDE_WALL_THICKNESS)
            return if (profile == null) inner.toDouble()
            else (inner * SlideProfile.multiplierAt(profile, angleDeg)).coerceAtLeast(0.05)
        }
    }

    private data class SegClosest(val t: Double, val distSq: Double)

    fun build(
        access: SlideSpaceAccess,
        entryCurve: BezierConnection,
        towardSecond: Boolean,
        startT: Float?,
        startPos: Vec3,
        startVel: Vec3,
        poseWidth: Double,
        poseHeight: Double,
        poseRad: Double = poseWidth / 2.0,
        response: FlowResponse = FlowResponse(),
        feetOffset: Double = poseHeight / 2.0,
        launch: RaftLaunch? = null,
        raft: RaftClearance? = null,
        mob: Boolean = false,
        resuming: Boolean = false
    ): SlideTrajectory? =
        prepareBuild(
            access, entryCurve, towardSecond, startT, startPos, startVel,
            poseWidth, poseHeight, poseRad, response = response, feetOffset = feetOffset, launch = launch, raft = raft,
            mob = mob, resuming = resuming
        )?.invoke()

    private class PreparedInput(
        val access: SlideSpaceAccess,
        val tube: Tube,
        val accelerators: List<AcceleratorWindow>,
        val worldSlideGrid: WorldSlideGrid?,
        val gravity: Vec3,
        val minBuildHeight: Int,
        val maxSamples: Int,
        val maxLength: Double,
        val response: FlowResponse,
        val startPos: Vec3,
        val startVel: Vec3,
        val poseWidth: Double,
        val poseHeight: Double,
        val poseRad: Double,
        val worldChecks: Boolean,
        val feetOffset: Double,
        val launch: RaftLaunch?,
        val raft: RaftClearance?
    )

    fun prepareBuild(
        access: SlideSpaceAccess,
        entryCurve: BezierConnection,
        towardSecond: Boolean,
        startT: Float?,
        startPos: Vec3,
        startVel: Vec3,
        poseWidth: Double,
        poseHeight: Double,
        poseRad: Double = poseWidth / 2.0,
        worldChecks: Boolean = true,
        response: FlowResponse = FlowResponse(),
        feetOffset: Double = poseHeight / 2.0,
        launch: RaftLaunch? = null,
        raft: RaftClearance? = null,
        mob: Boolean = false,
        resuming: Boolean = false
    ): (() -> SlideTrajectory?)? {
        val tube = buildTube(access, entryCurve, towardSecond, copyConfigs = !worldChecks) ?: return null
        // A grab-bar worker cannot read the destination world. Resolve linked
        // rides synchronously at release, after the ordinary world checks.
        if (tube.frames.size < 2 || !worldChecks && tube.portals.isNotEmpty()) return null
        tube.cursor = tube.spans.firstOrNull { sameEdge(it.curve,entryCurve) }?.let { nearestInSpan(tube.frames,it,startPos) }
            ?: return null
        if (mob) {
            val scale = access.localVector(access.toWorld(startPos), Vec3(.0, 1.0, .0)).length()
            tube.mob = MobSlide(poseWidth * scale, poseHeight * scale, access.localGravity())
        }
        tube.bodyRadius = tube.mob?.radius ?: poseRad
        val accelerators = acceleratorWindows(access, tube)
        // The velocity of a live sample already includes the impulse that put
        // it inside this window. A new flow revision must not fire it twice.
        if (resuming && accelerators.isNotEmpty()) {
            val distance = tube.distanceAt(tube.hit(startPos))
            for (window in accelerators) window.wasInside = distance in window.first..window.last
        }
        val input = PreparedInput(
            access,
            tube,
            accelerators,
            if (worldChecks) buildWorldSlideGrid(access) else null,
            access.localGravity(),
            access.level.minBuildHeight,
            ModConfig.slideMaxTrajectorySamples(),
            ModConfig.slideMaxTrajectoryBlocks(),
            response,
            startPos, startVel, poseWidth, poseHeight, poseRad, worldChecks, feetOffset,
            launch?.takeIf { it.space == access.space }, raft
        )
        return { runBuild(input) }
    }

    private fun runBuild(input: PreparedInput): SlideTrajectory? {
        val access = input.access
        val maxSamples = input.maxSamples
        val maxLength = input.maxLength
        val response = input.response
        val poseWidth = input.poseWidth
        val poseHeight = input.poseHeight
        val poseRad = input.poseRad
        val feetOffset = input.feetOffset
        val worldChecks = input.worldChecks
        val minBuildHeight = input.minBuildHeight
        val gravity = input.gravity
        val fallCap = if (worldChecks) MAX_TIME else WORKER_FALL_TIME
        val worldSlideGrid = input.worldSlideGrid
        var tube = input.tube
        val mob = tube.mob
        var accelerators = input.accelerators
        var transfers = 0
        var destinations: MutableMap<Pair<BlockPos,Boolean>,Destination>? = null

        var pos = input.startPos
        var vel = input.startVel
        var support = input.launch
        val samples = ArrayList<SlideSample>(256)
        val raft = input.raft
        val obstacles = if (worldChecks && raft != null) RaftObstacles(access, raft, input.launch) else null
        fun record(sample: SlideSample): Boolean {
            if (obstacles?.blocked(sample) == true) return false
            samples += sample
            return true
        }
        var time = 0.0
        var totalLength = 0.0
        var lastSampleTime = 0.0
        var limitHit = false
        var hardStop = false
        var inTubeState = true
        var openExit: SlideExit? = null
        var landedOnSlide = false
        var landings: PlayerSlideController.LandingProbe? = null
        var tubeCenter = tube.frames.first().center
        var tubeUp = tube.frames.first().up
        var tubeRadius = tube.frames.first().radius
        var hit = tube.hit(pos)
        // Heave moves the centre but does not point the bow down through the floor.
        // Keep the actual velocity in the integrator and on leaving the tube.
        fun riding() = hit.sample(time, pos, if (raft == null) vel else vel.subtract(hit.up.scale(vel.dot(hit.up))))
        fun clampBody(p: Vec3, h: TubeHit): Vec3 {
            // A raft is centred on its hull, not a standing body with its head a full
            // poseHeight above it. RaftClearance checks the hull and occupied seats.
            if (raft != null) return p
            if (mob != null) {
                val fit = mob.fit(p.subtract(h.center), h.tangent, time == .0) { cap ->
                    val angle = angleDeg(cap, h.lateral, h.up)
                    val excess = cap.length() + mob.radius - h.innerWallAt(angle)
                    if (excess > .0 && WaterslideSectorLayout.sectorAt(h.sectors, angle)?.sector?.material == SectorMaterial.BLOCK) excess else .0
                }
                if (fit == null) { hardStop = true; return p }
                return h.center.add(fit)
            }
            val head = p.add(h.up.scale(poseHeight))
            val headRadial = head.subtract(h.center)
            val headDist = headRadial.length()
            val headAngle = angleDeg(headRadial, h.lateral, h.up)
            val headLimit = max(MIN_WALL_DIST, h.innerWallAt(headAngle) - poseRad - 0.02)
            if (headDist > headLimit && WaterslideSectorLayout.sectorAt(h.sectors, headAngle)?.sector?.material == SectorMaterial.BLOCK) {
                return p.subtract(headRadial.normalize().scale(headDist - headLimit))
            }
            return p
        }
        pos = clampBody(pos, hit)
        if (hardStop) return null
        if (mob != null) hit = tube.hit(pos)
        support?.support(pos, vel)?.let { (p, v) -> pos = p; vel = v }
        if (!record(riding())) return null
        var contact = .0

        outer@ while (true) {
            // Re-entry supersedes the previous departure, even when this leg later stops or jumps.
            openExit = null
            landedOnSlide = false
            val segStart = time
            var leftTube = false
            var lastProgress = hit.idx + hit.t
            var lastProgressTime = segStart
            var prevPos = pos
            var step = 0
            while (time - segStart < TUBE_MAX_TIME && samples.size < maxSamples && !limitHit) {
                var previousDistance = if (accelerators.isEmpty()) .0 else tube.distanceAt(hit)
                val run = hit.wet
                if (run == null) {
                    contact = .0
                    vel = response.limit(vel.add(gravity.scale(DT)))
                } else {
                    contact += (1-contact)*.3
                    val u = (run.signedSpeedAt(hit.arc) ?: .0)*hit.orientation
                    vel = response.apply(vel,hit.tangent,u,gravity,DT,contact,run.fluid.relativeViscosity)
                }
                var newPos = pos.add(vel.scale(DT))
                // Resolve the original upper face on every physics substep, not
                // by exempting a fixed number of ticks or ignoring all rollers.
                if (support != null) {
                    val held = support.support(newPos, vel)
                    if (held == null) support = null else {
                        newPos = held.first
                        vel = held.second
                    }
                }
                var startIndex = hit.idx
                hit = tube.hit(newPos)
                if (tube.portals.isNotEmpty()) {
                    var spent = .0
                    var hops = 0
                    while (true) {
                        val crossing = tube.crossing(pos,newPos,startIndex,hit.idx) ?: break
                        // A malicious chain of coincident planes must not consume
                        // unbounded time, nor split a pair at the sample limit.
                        if (++hops > 8 || samples.size+2 >= maxSamples || ++transfers > 128)
                            return RaftClearance.stopped(samples)
                        val route = crossing.link
                        val tx = route.transform
                        val enter = pos.lerp(newPos,crossing.fraction)
                        if (!tx.clearsExit(enter,tube.bodyRadius)) return RaftClearance.stopped(samples)
                        val leave = tx.point(enter)
                        val outgoing = tx.vector(vel)
                        val towardSecond = outgoing.dot(tx.to.normal) > .0
                        val cache = destinations ?: HashMap<Pair<BlockPos,Boolean>,Destination>().also { destinations = it }
                        val key = route.target.host.blockPos to towardSecond
                        val next = cache[key] ?: destination(access,route,outgoing)?.also { cache[key] = it }
                            ?: return RaftClearance.stopped(samples)
                        if (obstacles == null &&
                            (portalObstructed(access,enter,poseWidth,poseHeight,feetOffset) ||
                             portalObstructed(access,leave,poseWidth,poseHeight,feetOffset)))
                            return RaftClearance.stopped(samples)

                        val entrance = tube.hit(enter)
                        vel = accelerated(accelerators,previousDistance,tube.distanceAt(entrance),entrance,vel,response)
                        val velocity = if (raft == null) vel else vel.subtract(tx.from.up.scale(vel.dot(tx.from.up)))
                        // Record the side actually crossed. A brake at the lip
                        // can reverse the outgoing velocity during this substep.
                        val direction = if (tx.from.depth(pos) > .0) -1.0 else 1.0
                        val passage = SlidePassage(tx.from.normal.scale(direction),tx.to.normal.scale(tx.sign*direction),
                            route.source.host.blockPos.immutable())
                        spent += (1.0-spent)*crossing.fraction
                        val at = time + DT*spent
                        val approach = entrance.sample(at,enter,velocity).copy(
                            tubeCenter=tx.from.center,up=tx.from.up)
                        if (!record(approach)) return RaftClearance.stopped(samples)
                        totalLength += enter.distanceTo(prevPos)

                        // A rigid change of chart has zero length and duration.
                        // Continue with the unspent part of this same substep.
                        tube = next.tube
                        tube.cursor = next.index
                        tube.bodyRadius = mob?.radius ?: poseRad
                        tube.mob = mob
                        support = null
                        contact = .0
                        pos = leave
                        prevPos = leave
                        vel = tx.vector(vel)
                        val exit = tube.hit(leave)
                        val arrival = exit.sample(at,leave,tx.vector(velocity)).copy(
                            tubeCenter=tx.to.center,up=tx.to.up,passage=passage)
                        if (!record(arrival)) return RaftClearance.stopped(samples)
                        lastSampleTime = at
                        lastProgress = exit.idx + exit.t
                        lastProgressTime = at
                        accelerators = acceleratorWindows(access,tube)
                        previousDistance = if (accelerators.isEmpty()) .0 else tube.distanceAt(exit)
                        startIndex = exit.idx
                        newPos = pos.add(vel.scale(DT*(1-spent)))
                        hit = tube.hit(newPos)
                    }
                }

                val offset = newPos.subtract(hit.center)
                val radial = mob?.lower(offset, hit.tangent) ?: offset
                val axisDist = radial.length()
                val angle = angleDeg(radial, hit.lateral, hit.up)
                val wallDist = if (mob == null) max(MIN_WALL_DIST, hit.innerWallAt(angle) - poseRad)
                    else max(.0, hit.innerWallAt(angle) - mob.radius)

                val mouth = hit.atEnd && vel.dot(hit.tangent) > 0 || hit.atStart && vel.dot(hit.tangent) < 0
                if (mouth) {
                    if (!(if (hit.atEnd) tube.endOpen else tube.startOpen)) { hardStop = true; break }
                    // The tube can run backwards relative to the primary curve. Record its physical
                    // endpoint and the index of the very first free sample, not the eventual impact.
                    // The nearest segment can become the terminal one *after* the lip plane was
                    // crossed on a curved descent. Do not require both events in the same 10 ms step.
                    if (worldChecks && mob == null && raft == null) {
                        openExit = hit.field?.let { SlideExit(samples.size, hit.atStart == (hit.orientation > 0), it.geometryRev) }
                    }
                    pos = newPos; time += DT
                    leftTube = true
                    break
                }
                if (axisDist > wallDist) {
                    val sector = WaterslideSectorLayout.sectorAt(hit.sectors, angle)
                    val open = sector == null || sector.sector.material == SectorMaterial.OPEN
                    val settling = open && raft != null &&
                        RaftClearance.settling(radial, newPos.subtract(pos), gravity, hit.innerWallAt(angle))
                    if (open && !settling && (mob == null || radial.dot(gravity) >= .0 || axisDist > hit.innerWallAt(angle) + mob.radius)) {
                        pos = newPos; time += DT
                        leftTube = true
                        break
                    }
                    // A partly exposed lower cap above the rim is still over the trough. Let it settle.
                    if (open) pos = newPos else {
                        val dir = radial.normalize()
                        val radialVel = vel.dot(dir)
                        if (radialVel > 0.0) vel = vel.subtract(dir.scale(radialVel))
                        pos = if (mob == null) hit.center.add(dir.scale(wallDist))
                            else newPos.subtract(dir.scale(axisDist - wallDist))
                    }
                } else {
                    pos = newPos
                }

                if (accelerators.isNotEmpty())
                    vel = accelerated(accelerators,previousDistance,tube.distanceAt(hit),hit,vel,response)

                pos = clampBody(pos, hit)
                if (hardStop) { pos = prevPos; break }
                support?.support(pos, vel)?.let { (p, v) -> pos = p; vel = v }
                totalLength += pos.distanceTo(prevPos)
                prevPos = pos
                if (totalLength > maxLength) {
                    limitHit = true
                    break
                }

                if (worldChecks && obstacles == null) {
                    step++
                    if (step % 5 == 0 && worldBlocksCollide(access.level, access.toWorld(pos), poseWidth, poseHeight)) {
                        hardStop = true
                        break
                    }
                }

                time += DT
                val progress = hit.idx + hit.t
                if (abs(progress - lastProgress) > 0.05) {
                    lastProgress = progress
                    lastProgressTime = time
                } else if (time-lastProgressTime >= 2.0 && abs(vel.dot(hit.tangent)) < .03) {
                    hardStop = true
                    break
                }
                // No wall, body or support adjustment since the crossing test?
                // The same position already has its resolved frame and fluid.
                if (pos !== newPos) hit = tube.hit(pos)
                if (time - lastSampleTime >= SAMPLE_INTERVAL - 1.0E-9 || samples.last().flowRun != hit.wet?.runId ||
                    samples.last().flowEdge != hit.field?.edge) {
                    if (!record(riding())) return RaftClearance.stopped(samples)
                    lastSampleTime = time
                }
            }
            if (!leftTube) { hardStop = true; break }

            tubeCenter = hit.center
            tubeUp = hit.up
            tubeRadius = hit.radius
            inTubeState = false

            if (!record(hit.sample(time,pos,vel).copy(inTube=false,watered=false,flowRun=null))) return RaftClearance.stopped(samples)
            lastSampleTime = time
            val fallStart = time
            // A raft or mob needs a live hull test. Players have the same
            // swept aperture and grab-bar checks here and at initial entry.
            if (landings == null && worldChecks && raft == null && mob == null)
                landings = PlayerSlideController.landingProbe(access, poseRad, feetOffset)
            var prevLocal = pos
            while (time - fallStart < fallCap && samples.size < maxSamples) {
                prevLocal = pos
                vel = vel.add(gravity.scale(DT))
                pos = pos.add(vel.scale(DT))
                totalLength += vel.length() * DT
                if (totalLength > maxLength) {
                    limitHit = true
                    break
                }
                time += DT
                if (worldChecks) {
                    val worldPos = access.toWorld(pos)
                    val collided = obstacles == null && worldBlocksCollide(access.level, worldPos, poseWidth, poseHeight, feetOffset)
                    if (collided) {
                        pos = prevLocal
                        hardStop = true
                        break
                    }
                    // Keep the first point *inside* the receiving tube for the live swept entry test.
                    // A broad-phase capsule includes both empty space before the lip and the outer wall.
                    if (worldSlideGrid != null && worldSlideGrid.hit(worldPos, if (openExit != null) poseRad else null) != null) {
                        landedOnSlide = true
                        if (openExit == null) pos = prevLocal
                        hardStop = true
                        break
                    }
                    if (hitsGround(access, pos, feetOffset)) {
                        val surfaceY = groundSurfaceY(access, pos, feetOffset)
                        if (surfaceY != null) pos = Vec3(pos.x, surfaceY, pos.z)
                        break
                    }
                }
                if (pos.y < minBuildHeight - 10) {
                    break
                }
                val start = landings?.crossed(prevLocal, pos, vel)
                if (start != null) {
                    val nextTube = buildTube(access, start.curve, start.towardSecond)
                    if (nextTube == null || nextTube.frames.size < 2) break
                    nextTube.cursor = nextTube.spans.firstOrNull { sameEdge(it.curve, start.curve) }
                        ?.let { nearestInSpan(nextTube.frames, it, pos) } ?: nearestIndex(nextTube.frames, pos)
                    nextTube.bodyRadius = poseRad
                    tube = nextTube
                    accelerators = acceleratorWindows(access, tube)
                    hit = tube.hit(pos)
                    contact = .0
                    if (!record(riding())) return RaftClearance.stopped(samples)
                    lastSampleTime = time
                    inTubeState = true
                    continue@outer
                }
                // Sample at server tick rate so the camera follows the apex of the parabola.
                if (time - lastSampleTime >= SAMPLE_INTERVAL - 1.0E-9) {
                    if (!record(SlideSample(
                        time, pos, tubeCenter, safeTangent(vel, tubeUp),
                        tubeUp, tubeRadius, vel.length(), false, false
                    ))) return RaftClearance.stopped(samples)
                    lastSampleTime = time
                }
            }
            if (!worldChecks && time - fallStart >= fallCap - 1.0E-9) return null
            break
        }

        if (samples.size < 2) return null
        val last = samples.last()
        if (last.time < time - 1.0E-9) {
            val end = if (inTubeState) riding() else SlideSample(
                time, pos, tubeCenter, safeTangent(vel, tubeUp),tubeUp, tubeRadius, vel.length(),false,false)
            if (!record(end)) return RaftClearance.stopped(samples)
        }
        val stopped = inTubeState && hardStop
        return SlideTrajectory(samples, if (stopped) SlideEndReason.STOPPED else SlideEndReason.EXITED,
            !stopped && (hit.atEnd || hit.atStart), if (stopped) Vec3.ZERO else vel, landedOnSlide,
            openExit.takeIf { worldChecks && !limitHit && samples.size < maxSamples && !inTubeState })
    }

    class TubeDigest(val digest: String, val endpoints: Set<Long>)

    fun tubeDigest(
        access: SlideSpaceAccess,
        entryCurve: BezierConnection,
        towardSecond: Boolean,
        startT: Float?
    ): TubeDigest? = tubeDigest(access, entryCurve, towardSecond, startT, null)

    /** Visit the same connected curves as the solver. A cache check needs neither interpolated
     * frames nor intervals, and no block entity is passed to the trajectory worker. */
    internal fun tubeDigest(
        access: SlideSpaceAccess,
        entryCurve: BezierConnection,
        towardSecond: Boolean,
        startT: Float?,
        hosts: MutableList<SlideAttachmentBlockEntity>?
    ): TubeDigest? {
        val endpoints = HashSet<Long>()
        val sb = StringBuilder(256)
        sb.append(entryCurve.bePositions.first.asLong()).append(',').append(entryCurve.bePositions.second.asLong())
            .append(',').append(towardSecond).append(',').append(startT).append('|')
        var count = 0
        var lastCenter: Vec3? = null
        walkCurves(access, entryCurve, towardSecond, HashSet()) { curve, atFirst, cached ->
            val a = curve.bePositions.first
            val b = curve.bePositions.second
            endpoints.add(a.asLong())
            endpoints.add(b.asLong())
            val base = cached.frames
            val first = max(0, count - 1)
            for (i in base.indices) {
                val center = base[if (atFirst) i else base.lastIndex - i].center
                if (!joined(lastCenter, center)) {
                    lastCenter = center
                    count++
                }
            }
            if (count - 1 > first) {
                val config = SlideCurveGeometry.sectorConfig(access, a, b)
                    ?: SlideCurveGeometry.sectorConfig(access, b, a)
                sb.append(a.asLong()).append(',').append(b.asLong()).append(',').append(atFirst)
                    .append(',').append(cached.revision).append(',').append(configDigest(config)).append(',')
                    .append(flow(access, a, b)?.generation).append(';')
                if (hosts != null) {
                    for (be in SlideAttachmentManager.onEdge(access.level, a, b)) {
                        if (!be.isRemoved && be.level === access.level) hosts.add(be)
                    }
                }
            }
        }
        if (count == 0) return null
        val gravity = access.localGravity()
        sb.append(count).append('|')
        sb.append(gravity.x).append(',').append(gravity.y).append(',').append(gravity.z)
        return TubeDigest(sb.toString(), endpoints)
    }

    private fun anchorLegs(access: SlideSpaceAccess, pos: BlockPos): Int =
        (access.getBlockEntity(pos) as? CoasterAnchorpointBlockEntity)?.legCount() ?: -1

    private fun configDigest(config: WaterslideSectorConfig?): String {
        if (config == null) return "-"
        val sb = StringBuilder(64)
        sb.append(config.startAngle)
        for (sector in config.sectors) {
            sb.append(',').append(sector.id).append(':').append(sector.material).append(':')
                .append(sector.type).append(':').append(sector.widthDegrees)
        }
        return sb.toString()
    }

    // The cap and branch choice must agree between grab-bar validation and the ride itself.
    private inline fun walkCurves(
        access: SlideSpaceAccess,
        entryCurve: BezierConnection,
        towardSecond: Boolean,
        curves: MutableSet<BezierConnection>,
        visit: (BezierConnection, Boolean, CachedFrames) -> Unit
    ) {
        var bc = if (entryCurve.isPrimary) entryCurve else entryCurve.secondary()
        var atFirst = if (entryCurve.isPrimary) towardSecond else !towardSecond
        // A mid-edge entry may reverse past its starting point. Retain the complete upstream leg.
        val previous = HashSet<BlockPos>()
        while (previous.size < 31) {
            val pos = if (atFirst) bc.bePositions.first else bc.bePositions.second
            if (!previous.add(pos)) break
            val be = access.getBlockEntity(pos) as? WaterslideAnchorBlockEntity ?: break
            if (be.legCount() != 2) break
            val next = be.anchorPeerCurvesView.values.firstOrNull { !sameEdge(bc,it) && WaterslideTrackMaterials.isWaterslide(it) } ?: break
            bc = if (next.isPrimary) next else next.secondary()
            atFirst = bc.bePositions.second == pos
        }
        var guard = 0
        while (guard++ < 64) {
            val a = bc.bePositions.getFirst()
            val b = bc.bePositions.getSecond()
            if (curves.any { sameEdge(it,bc) }) break
            curves.add(bc)
            val r0 = SlideCurveGeometry.radiusAt(access, a)
            val r1 = SlideCurveGeometry.radiusAt(access, b)
            val cached = frameSet(access, bc, r0, r1)
            if (cached.frames.isEmpty()) break
            visit(bc, atFirst, cached)
            val exitPos = if (atFirst) b else a
            val exitBe = access.getBlockEntity(exitPos) as? WaterslideAnchorBlockEntity ?: break
            if (exitBe.legCount() <= 1) break

            val next = exitBe.anchorPeerCurvesView.values
                .asSequence()
                .mapNotNull { if (it.isPrimary) it else it.secondary() }
                .filter { !sameEdge(it, bc) && touches(it, exitPos) && WaterslideTrackMaterials.isWaterslide(it) }
                .minByOrNull { it.bePositions.first.asLong() xor it.bePositions.second.asLong() }
                ?: break
            bc = next
            atFirst = next.bePositions.getFirst() == exitPos
        }
    }

    private fun buildTube(
        access: SlideSpaceAccess,
        entryCurve: BezierConnection,
        towardSecond: Boolean,
        copyConfigs: Boolean = false
    ): Tube? {
        val tube = Tube()
        val configCopies =
            if (copyConfigs) java.util.IdentityHashMap<WaterslideSectorConfig, WaterslideSectorConfig>() else null

        walkCurves(access, entryCurve, towardSecond, tube.curves) { bc, atFirst, cached ->
            val a = bc.bePositions.first
            val b = bc.bePositions.second
            val base = cached.frames
            if (tube.frames.isEmpty()) tube.startOpen = anchorLegs(access,if (atFirst) a else b) == 1
            tube.endOpen = anchorLegs(access,if (atFirst) b else a) == 1
            val walkFrames = if (atFirst) base else SlideCurveGeometry.reversed(base)
            val config = SlideCurveGeometry.sectorConfig(access, a, b)
                ?: SlideCurveGeometry.sectorConfig(access,b,a)
                ?: WaterslideSectorConfig.defaultConfig()
            val frameConfig = if (configCopies == null) config
            else configCopies.getOrPut(config) { config.copyOf() }
            val sectors = WaterslideSectorLayout.place(frameConfig)
            val field = flow(access,a,b)
            val arcs = DoubleArray(base.size)
            for (i in 1..base.lastIndex) arcs[i] = arcs[i-1]+base[i-1].center.distanceTo(base[i].center)
            val firstFrame = max(0,tube.frames.lastIndex)
            for ((i,f) in walkFrames.withIndex()) {
                val size = tube.frames.size
                pushFrame(tube.frames,f)
                if (size == 0 || tube.frames.size == size) continue
                val j = if (atFirst) i else base.lastIndex-i
                val s = arcs[j]
                val last = if (i == 0) s else arcs[if (atFirst) j-1 else j+1]
                tube.intervals.add(TubeInterval(if (i==0) null else field,last,s,sectors))
            }
            val lastFrame = tube.frames.size - 1
            if (lastFrame > firstFrame) tube.spans += CurveSpan(bc, firstFrame, lastFrame, !atFirst)
        }
        if (tube.frames.isEmpty()) return null
        tube.portals = windows(access,tube)
        return tube
    }

    private fun joined(previous: Vec3?, current: Vec3): Boolean =
        previous != null && previous.distanceToSqr(current) < 1.0E-6

    private fun pushFrame(
        frames: MutableList<TubeFrame>,
        f: SlideCurveGeometry.Frame
    ) {
        val last = frames.lastOrNull()
        if (last != null && joined(last.center, f.center)) {
            val tan = last.tangent.add(f.tangent)
            val tanN = if (tan.lengthSqr() < 1.0E-9) last.tangent else tan.normalize()
            val up = last.up.add(f.up)
            val upN = if (up.lengthSqr() < 1.0E-9) last.up else up.normalize()
            val lat = upN.cross(tanN).normalize()
            frames[frames.size - 1] = TubeFrame(
                last.center, tanN, lat, upN, max(last.radius, f.radius), f.profile
            )
        } else {
            frames += TubeFrame(f.center, f.tangent, f.lateral, f.up, f.radius, f.profile)
        }
    }

    private val acceleratorTypeId: String by lazy { ModSlideAttachments.SLIDE_ACCELERATOR.id.toString() }

    private fun accelerated(windows: List<AcceleratorWindow>, previous: Double, distance: Double, hit: TubeHit,
                            incoming: Vec3, response: FlowResponse): Vec3 {
        var velocity = incoming
        for (window in windows) {
            val crossed = minOf(previous,distance) <= window.last && max(previous,distance) >= window.first
            if (crossed && !window.wasInside) {
                val dir = hit.tangent.scale(Math.cos(window.angle) * window.sign)
                    .add(hit.lateral.scale(Math.sin(window.angle)))
                velocity = response.limit(velocity.add(dir.scale(window.magnitude)))
            }
            window.wasInside = distance in window.first..window.last
        }
        return velocity
    }

    private fun acceleratorWindows(access: SlideSpaceAccess, tube: Tube): List<AcceleratorWindow> {
        val typeId = acceleratorTypeId
        val out = ArrayList<AcceleratorWindow>()
        // A curve appears at most once in the walk. Use its indexed hosts in travel order,
        // including only live and connected accelerators in this level.
        for (span in tube.spans) {
            val ends = span.curve.bePositions
            val hosts = SlideAttachmentManager.onEdge(access.level, ends.first, ends.second)
            for (i in hosts.indices) {
                val be = hosts[if (span.reversed) hosts.lastIndex - i else i]
                if (be.isRemoved || be.level !== access.level) continue
                val entry = be.entry ?: continue
                if (entry.typeId != typeId) continue
                val rpm = SlideAttachmentKinetics.drivenSpeed(access.level, be)
                if (rpm == 0f) continue
                val anchor = access.getBlockEntity(entry.curveA) as? WaterslideAnchorBlockEntity ?: continue
                val raw = anchor.anchorPeerCurvesView[entry.curveB.immutable()] ?: continue
                val curve = if (raw.isPrimary) raw else raw.secondary() ?: continue
                if (!sameEdge(span.curve, curve)) continue
                val low = tube.distance[span.first]; val high = tube.distance[span.last]
                val edge = SlideEdgeKey(ServerWaterSimulation.spaceKey(access),curve.bePositions.first,curve.bePositions.second)
                val s = ServerWaterSimulation.arcAt(edge,entry.t)
                val centre = if (s != null) (if (span.reversed) high-s else low+s) else {
                    val hub = curve.getPosition(entry.t.toDouble())
                    tube.distance[nearestInSpan(tube.frames,span,hub)]
                }
                val left = AcceleratorAttachment.distL(entry.data).toDouble()
                val right = AcceleratorAttachment.distR(entry.data).toDouble()
                val back = if (span.reversed) left else -left
                val front = if (span.reversed) -right else right
                val first = (centre+back).coerceIn(low,high)
                val last = (centre+front).coerceIn(low,high)
                out += AcceleratorWindow(
                    minOf(first, last), maxOf(first, last),
                    AcceleratorAttachment.directionRadians(entry.data),
                    AcceleratorAttachment.pulseSpeed(rpm),
                    if (span.reversed) -1.0 else 1.0
                )
            }
        }
        return out
    }

    private fun nearestInSpan(frames: List<TubeFrame>, span: CurveSpan, pos: Vec3): Int {
        var best = span.first
        var bestDist = Double.MAX_VALUE
        for (i in span.first..span.last) {
            val d = frames[i].center.distanceToSqr(pos)
            if (d < bestDist) {
                bestDist = d
                best = i
            }
        }
        return best
    }

    private fun tubeHit(tube: Tube, pos: Vec3): TubeHit {
        val frames = tube.frames
        var idx = tube.cursor.coerceIn(0, frames.size - 2)

        val current = closestOnSegment(frames[idx], frames[idx + 1], pos)
        var best = current.distSq
        var t = current.t
        while (idx < frames.size - 2) {
            val next = closestOnSegment(frames[idx + 1], frames[idx + 2], pos)
            if (next.distSq < best) {
                best = next.distSq
                t = next.t
                idx++
            } else break
        }
        while (idx > 0) {
            val prev = closestOnSegment(frames[idx - 1], frames[idx], pos)
            if (prev.distSq < best) {
                best = prev.distSq
                t = prev.t
                idx--
            } else break
        }
        tube.cursor = idx

        val fa = frames[idx]
        val fb = frames[idx + 1]
        val center = fa.center.lerp(fb.center, t)
        val tan = tube.tangentBlend.at(fa.tangent, fb.tangent, t)
        val interval = tube.intervals[idx]
        val orientation = if (interval.s1 >= interval.s0) 1.0 else -1.0
        val lat = tube.lateralBlend.at(fa.lateral, fb.lateral, t).scale(orientation)
        val upB = if (fa.up.dot(fb.up) < 0.0) fb.up.scale(-1.0) else fb.up
        val up = tube.upBlend.at(fa.up, upB, t)
        val radius = fa.radius + (fb.radius - fa.radius) * t.toFloat()
        val atEnd = idx == frames.size-2 && pos.subtract(fb.center).dot(fb.tangent) >= .0
        val atStart = idx == 0 && pos.subtract(fa.center).dot(fa.tangent) <= .0
        val section = SlideProfile.blend(fa.profile, fb.profile, t.toFloat())
        val s = interval.s0+(interval.s1-interval.s0)*t
        val wet = interval.field?.sample(s)?.takeIf { run ->
            val surface = SurfaceProfileBuilder.interpolate(run,s) ?: return@takeIf false
            val offset = pos.subtract(center)
            val v = tube.mob?.lower(offset, tan) ?: offset
            val a = unwrap(atan2(v.dot(up),v.dot(lat)),surface.centerAngle)
            val wall = (radius-.1)*(section?.let { SlideProfile.multiplierAt(it,Math.toDegrees(a).toFloat()) } ?: 1f)
            abs(a-surface.centerAngle) <= surface.halfAngle && v.length()+tube.bodyRadius >= wall-surface.wallClearance-surface.thickness-.01
        }
        return TubeHit(center,tan,lat,up,radius,interval.sectors,interval.field,s,wet,orientation,idx,t,atEnd,atStart,section)
    }

    private fun closestOnSegment(a: TubeFrame, b: TubeFrame, pos: Vec3): SegClosest {
        val ab = b.center.subtract(a.center)
        val lenSq = ab.lengthSqr()
        val t = if (lenSq < 1.0E-12) 0.0
        else ((pos.subtract(a.center)).dot(ab) / lenSq).coerceIn(0.0, 1.0)
        val point = a.center.add(ab.scale(t))
        return SegClosest(t, pos.distanceToSqr(point))
    }

    private fun nearestIndex(frames: List<TubeFrame>, pos: Vec3): Int {
        var best = 0
        var bestDist = Double.MAX_VALUE
        for (i in frames.indices) {
            val d = frames[i].center.distanceToSqr(pos)
            if (d < bestDist) {
                bestDist = d
                best = i
            }
        }
        return best.coerceAtMost(frames.size - 2)
    }

    private fun nearestFrameIndex(frames: List<SlideCurveGeometry.Frame>, target: Vec3): Int {
        var best = 0
        var bestDist = Double.MAX_VALUE
        for (i in frames.indices) {
            val d = frames[i].center.distanceToSqr(target)
            if (d < bestDist) {
                bestDist = d
                best = i
            }
        }
        return best
    }

    private fun flow(access: SlideSpaceAccess,a: BlockPos,b: BlockPos) =
        ServerFlowViews.field(SlideEdgeKey(ServerWaterSimulation.spaceKey(access),a,b))

    private fun sameEdge(x: BezierConnection, y: BezierConnection): Boolean {
        val xa = x.bePositions.getFirst().asLong()
        val xb = x.bePositions.getSecond().asLong()
        val ya = y.bePositions.getFirst().asLong()
        val yb = y.bePositions.getSecond().asLong()
        return (xa == ya && xb == yb) || (xa == yb && xb == ya)
    }

    private fun touches(bc: BezierConnection, pos: BlockPos): Boolean =
        bc.bePositions.getFirst() == pos || bc.bePositions.getSecond() == pos

    private fun safeTangent(vel: Vec3, fallback: Vec3): Vec3 {
        if (vel.lengthSqr() < 1.0E-12) return fallback.normalize()
        return vel.normalize()
    }

    private fun angleDeg(radial: Vec3, lat: Vec3, up: Vec3): Float =
        Math.toDegrees(atan2(radial.dot(up), radial.dot(lat))).toFloat()

    private fun hitsGround(access: SlideSpaceAccess, pos: Vec3, feetDrop: Double): Boolean {
        val feet = BlockPos.containing(pos.x, pos.y - feetDrop - 0.01, pos.z)
        return solidBlock(access, feet)
    }

    private fun solidBlock(access: SlideSpaceAccess, pos: BlockPos): Boolean {
        val state = access.getBlockState(pos)
        return !state.getCollisionShape(access.level, pos).isEmpty()
    }

    private fun groundSurfaceY(access: SlideSpaceAccess, pos: Vec3, feetDrop: Double): Double? {
        val blockX = Mth.floor(pos.x)
        val blockZ = Mth.floor(pos.z)
        val feetY = pos.y - feetDrop
        for (y in Mth.floor(feetY - 0.01) downTo Mth.floor(feetY - 3.0)) {
            val blockPos = BlockPos(blockX, y, blockZ)
            val state = access.getBlockState(blockPos)
            val shape = state.getCollisionShape(access.level, blockPos)
            if (shape.isEmpty()) continue
            return y + shape.max(Direction.Axis.Y) + 0.02 + feetDrop
        }
        return null
    }

    // Sweep the playback path. Only the original launching plate gets a hull-plane test.
    private class RaftObstacles(private val access: SlideSpaceAccess, raft: RaftClearance, private var launch: RaftLaunch?) {
        private val local = if (access is SubSlideSpaceAccess) raft.Sweep(RaftPose.from(
            access.worldNormalToLocal(Vec3(.0, .0, 1.0)), access.worldNormalToLocal(Vec3(.0, 1.0, .0)))) { box, at, hullUp ->
            worldBlocksCollide(access.level, box.inflate(.05), launch, at, hullUp)
        } else null
        private val world = raft.Sweep { box, at, hullUp ->
            worldBlocksCollide(access.level, box.inflate(.05), launch?.takeIf { it.space == SlideSpace.Main }, at, hullUp)
        }

        fun blocked(sample: SlideSample): Boolean {
            if (sample.passage != null) {
                world.arrive()
                local?.arrive()
                launch = null
            }
            if (local != null && local.blocked(sample.center, RaftPose.from(sample.tangent, sample.up))) return true
            val pose = RaftPose.from(access.toWorldNormal(sample.tangent), access.toWorldNormal(sample.up))
            if (world.blocked(access.toWorld(sample.center), pose)) return true
            if (launch?.cleared(sample.center) == true) launch = null
            return false
        }
    }

    fun worldBlocksCollide(level: ServerLevel, pos: Vec3, width: Double, height: Double, feetDrop: Double = height / 2.0): Boolean {
        val minYBox = pos.y - feetDrop
        val maxYBox = max(pos.y + height / 2.0, minYBox + height)
        val box = AABB(
            pos.x - width / 2.0, minYBox, pos.z - width / 2.0,
            pos.x + width / 2.0, maxYBox, pos.z + width / 2.0
        ).inflate(0.05)
        return worldBlocksCollide(level, box, null, box)
    }

    private fun worldBlocksCollide(level: ServerLevel, box: AABB, launch: RaftLaunch?, at: AABB, hullUp: Vec3? = null): Boolean {
        val minX = Mth.floor(box.minX)
        val minY = Mth.floor(box.minY)
        val minZ = Mth.floor(box.minZ)
        val maxX = Mth.floor(box.maxX)
        val maxY = Mth.floor(box.maxY)
        val maxZ = Mth.floor(box.maxZ)
        for (cx in (minX shr 4)..(maxX shr 4)) {
            for (cz in (minZ shr 4)..(maxZ shr 4)) {
                if (!level.hasChunk(cx,cz)) return true
            }
        }
        val bp = BlockPos.MutableBlockPos()
        for (x in minX..maxX) {
            for (y in minY..maxY) {
                for (z in minZ..maxZ) {
                    bp.set(x, y, z)
                    val state = level.getBlockState(bp)
                    if (state.isAir) continue
                    val shape = state.getCollisionShape(level, bp)
                    if (shape.isEmpty) continue
                    for (aabb in shape.toAabbs()) {
                        val solid = aabb.move(bp)
                        if (!solid.intersects(box)) continue
                        // Pins, other lanes and any actual penetration still collide.
                        if (launch != null && state.block is RollerConveyorBlock && launch.isTop(bp, solid) &&
                            launch.abovePlate(solid, at, hullUp)) continue
                        return true
                    }
                }
            }
        }
        return false
    }

    private data class WorldTubeSeg(val a: Vec3, val b: Vec3, val radius: Double, val access: SlideSpaceAccess,
                                    val first: SlideCurveGeometry.Frame, val last: SlideCurveGeometry.Frame)

    private fun buildWorldSlideGrid(access: SlideSpaceAccess): WorldSlideGrid? {
        val level = access.level
        val out = ArrayList<WorldTubeSeg>()

        fun addSpace(spaceAccess: SlideSpaceAccess, toWorld: (Vec3) -> Vec3, radiusScale: Double) {
            for (anchorPos in ContraptionSlideSpaces.anchorPositions(spaceAccess)) {
                val be = spaceAccess.getBlockEntity(anchorPos) as? WaterslideAnchorBlockEntity ?: continue
                for (raw in be.anchorPeerCurvesView.values) {
                    val bc = if (raw.isPrimary) raw else raw.secondary()
                    if (!WaterslideTrackMaterials.isWaterslide(bc)) continue
                    val a = bc.bePositions.getFirst()
                    val b = bc.bePositions.getSecond()
                    val r0 = SlideCurveGeometry.radiusAt(spaceAccess, a)
                    val r1 = SlideCurveGeometry.radiusAt(spaceAccess, b)
                    val frames = cachedFrames(spaceAccess, bc, r0, r1)
                    for (i in 0 until frames.size - 1) {
                        val fa = frames[i]
                        val fb = frames[i + 1]
                        out += WorldTubeSeg(
                            toWorld(fa.center), toWorld(fb.center),
                            (max(fa.radius * fa.maxMultiplier, fb.radius * fb.maxMultiplier).toDouble() + 0.25) * radiusScale,
                            spaceAccess, fa, fb
                        )
                    }
                }
            }
        }

        if (access.space != SlideSpace.Main) {
            val main = MainSlideSpaceAccess(level)
            addSpace(main, { it }, 1.0)
        }
        val container = SubLevelContainer.getContainer(level)
        container?.allSubLevels?.forEach { raw ->
            val sub = raw as? ServerSubLevel ?: return@forEach
            if (access.space == SlideSpace.SubLevel(sub.uniqueId)) return@forEach
            val subAccess = SubSlideSpaceAccess(level, sub)
            val scale = sub.logicalPose().scale()
            val s = maxOf(scale.x(), scale.y(), scale.z()).coerceAtLeast(0.1)
            addSpace(subAccess, { subAccess.toWorld(it) }, s.toDouble())
        }
        if (out.isEmpty()) return null
        val grid = WorldSlideGrid()
        for (seg in out) grid.add(seg)
        return grid
    }

    private class WorldSlideGrid {
        private val buckets = HashMap<Long, MutableList<WorldTubeSeg>>()

        fun add(seg: WorldTubeSeg) {
            val r = seg.radius + 0.5
            val minX = Mth.floor((minOf(seg.a.x, seg.b.x) - r) / GRID)
            val maxX = Mth.floor((maxOf(seg.a.x, seg.b.x) + r) / GRID)
            val minY = Mth.floor((minOf(seg.a.y, seg.b.y) - r) / GRID)
            val maxY = Mth.floor((maxOf(seg.a.y, seg.b.y) + r) / GRID)
            val minZ = Mth.floor((minOf(seg.a.z, seg.b.z) - r) / GRID)
            val maxZ = Mth.floor((maxOf(seg.a.z, seg.b.z) + r) / GRID)
            for (x in minX..maxX) {
                for (y in minY..maxY) {
                    for (z in minZ..maxZ) {
                        buckets.getOrPut(key(x, y, z)) { ArrayList() } += seg
                    }
                }
            }
        }

        fun hit(pos: Vec3, bodyRadius: Double?): WorldTubeSeg? {
            val cx = Mth.floor(pos.x / GRID)
            val cy = Mth.floor(pos.y / GRID)
            val cz = Mth.floor(pos.z / GRID)
            var best: WorldTubeSeg? = null
            var bestDist = Double.MAX_VALUE
            for (x in cx - 1..cx + 1) {
                for (y in cy - 1..cy + 1) {
                    for (z in cz - 1..cz + 1) {
                        val list = buckets[key(x, y, z)] ?: continue
                        for (s in list) {
                            val ab = s.b.subtract(s.a)
                            val lenSq = ab.lengthSqr()
                            if (lenSq < 1.0E-12) continue
                            val t = ((pos.subtract(s.a)).dot(ab) / lenSq).coerceIn(0.0, 1.0)
                            val closest = s.a.lerp(s.b, t)
                            val d = pos.distanceToSqr(closest)
                            if (d < s.radius * s.radius && d < bestDist) {
                                if (bodyRadius != null && !SlideExit.insideSpan(s.first, s.last,
                                        s.access.worldToLocal(pos), s.access.localVector(pos, Vec3(.0, bodyRadius, .0)).length())) continue
                                bestDist = d
                                best = s
                            }
                        }
                    }
                }
            }
            return best
        }

        companion object {
            const val GRID = 8.0

            fun key(x: Int, y: Int, z: Int): Long =
                ((x.toLong() and 0x1FFFFF) shl 42) or
                    ((y.toLong() and 0x1FFFFF) shl 21) or
                    (z.toLong() and 0x1FFFFF)
        }
    }

    private class CachedFrames(val signature: String, val revision: Long, val frames: List<SlideCurveGeometry.Frame>)

    // Server thread only. A changed frame set also invalidates a warmed grab-bar trajectory.
    private var nextFrameRevision = 0L
    private val frameCache = object : LinkedHashMap<SlideEdgeKey, CachedFrames>(128, .75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<SlideEdgeKey, CachedFrames>) = size > 1024
    }

    internal fun clear() = frameCache.clear()

    internal fun unload(level: ServerLevel) {
        val dim = level.dimension().location()
        frameCache.keys.removeIf { (it.space as? FlowSpaceKey.World)?.dimension == dim }
    }

    private fun cachedFrames(
        access: SlideSpaceAccess, bc: BezierConnection, r0: Float, r1: Float
    ) = frameSet(access, bc, r0, r1).frames

    private fun frameSet(
        access: SlideSpaceAccess, bc: BezierConnection, r0: Float, r1: Float
    ): CachedFrames {
        val a = bc.bePositions.first
        val b = bc.bePositions.second
        val key = SlideEdgeKey(ServerWaterSimulation.spaceKey(access), a, b)
        val first = access.getBlockEntity(a) as? WaterslideAnchorBlockEntity
        val second = access.getBlockEntity(b) as? WaterslideAnchorBlockEntity
        // These are exactly the three profiles blended by SlideCurveGeometry.sectionSampler.
        val own = first?.curveProfileFor(b) ?: second?.curveProfileFor(a)
        val before = first?.let { SlideCurveGeometry.neighborProfile(it, b, it.curveProfiles) }
        val after = second?.let { SlideCurveGeometry.neighborProfile(it, a, it.curveProfiles) }
        val sig = buildString {
            append(key.primaryDirection).append('|').append(r0).append(',').append(r1)
            append('|').append(bc.starts.first).append(',').append(bc.starts.second)
            append('|').append(bc.axes).append(',').append(bc.normals).append(',').append(bc.getSegmentCount())
            append('|').append(own?.signature()).append('|').append(before?.signature()).append('|').append(after?.signature())
            append('|').append(first?.legCount()).append(',').append(second?.legCount())
            append('|').append(first?.openEndExtensionBlocks).append(',').append(second?.openEndExtensionBlocks)
            append('|').append(ServerFlowViews.field(key)?.geometryRev)
        }
        frameCache[key]?.let { if (it.signature == sig) return it }
        val frames = SlideCurveGeometry.sampleFrames(access, bc, r0, r1)
        return CachedFrames(sig, ++nextFrameRevision, frames).also { frameCache[key] = it }
    }

    // Several 100 Hz steps commonly lie in one interval. Cache only the
    // angular factors and preserve the original spherical interpolation.
    // Each tube belongs to a single build, including on the worker thread.
    private class UnitBlend {
        private var cosine = Double.NaN
        private var omega = .0
        private var denominator = .0

        fun at(a: Vec3, b: Vec3, f: Double): Vec3 {
            if (a.lengthSqr() < 1.0E-12) return if (b.lengthSqr() < 1.0E-12) Vec3(0.0, 1.0, 0.0) else b.normalize()
            if (b.lengthSqr() < 1.0E-12) return a.normalize()
            val dot = (a.dot(b) / (a.length() * b.length())).coerceIn(-1.0, 1.0)
            if (dot != cosine) {
                cosine = dot
                omega = kotlin.math.acos(dot)
                denominator = sin(omega)
            }
            if (omega < 1.0E-6 || denominator < 1.0E-6) return a.normalize()
            val wa = sin((1.0 - f) * omega) / denominator
            val wb = sin(f * omega) / denominator
            return Vec3(a.x * wa + b.x * wb, a.y * wa + b.y * wb, a.z * wa + b.z * wb).normalize()
        }
    }
}
