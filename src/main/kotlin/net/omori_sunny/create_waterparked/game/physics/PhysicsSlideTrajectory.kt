package net.omori_sunny.create_waterparked.game.physics

import com.simibubi.create.content.trains.track.BezierConnection
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.silvergold.simulatedcoasters.track.anchor.CoasterAnchorpointBlockEntity
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentKinetics
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager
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
import net.minecraft.resources.ResourceKey
import net.minecraft.server.level.ServerLevel
import net.minecraft.util.Mth
import net.minecraft.world.level.Level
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
    private const val SELF_REENTRY_COOLDOWN = 0.25

    private data class TubeFrame(
        val center: Vec3,
        val tangent: Vec3,
        val lateral: Vec3,
        val up: Vec3,
        val radius: Float,
        val config: WaterslideSectorConfig,
        val profile: FloatArray? = null
    )

    private data class TubeInterval(val field: SlideSurfaceField?, val s0: Double, val s1: Double,
                                    val config: WaterslideSectorConfig)
    private class Tube {
        val frames = ArrayList<TubeFrame>()
        val intervals = ArrayList<TubeInterval>()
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
        val config: WaterslideSectorConfig,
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

    private data class ReentrySegment(val a: Vec3, val b: Vec3, val radius: Double, val curve: BezierConnection)

    private data class ReentryStart(
        val curve: BezierConnection,
        val towardSecond: Boolean,
        val startT: Float?,
        val pos: Vec3,
        val vel: Vec3,
        val center: Vec3,
        val tangent: Vec3,
        val lateral: Vec3,
        val up: Vec3,
        val radius: Float
    )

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
        mob: Boolean = false
    ): SlideTrajectory? =
        prepareBuild(
            access, entryCurve, towardSecond, startT, startPos, startVel,
            poseWidth, poseHeight, poseRad, response = response, feetOffset = feetOffset, launch = launch, raft = raft, mob = mob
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
        mob: Boolean = false
    ): (() -> SlideTrajectory?)? {
        val tube = buildTube(access, entryCurve, towardSecond, startT, copyConfigs = !worldChecks) ?: return null
        if (tube.frames.size < 2) return null
        tube.cursor = tube.spans.firstOrNull { sameEdge(it.curve,entryCurve) }?.let { nearestInSpan(tube.frames,it,startPos) }
            ?: return null
        if (mob) {
            val scale = access.localVector(access.toWorld(startPos), Vec3(.0, 1.0, .0)).length()
            tube.mob = MobSlide(poseWidth * scale, poseHeight * scale, access.localGravity())
        }
        tube.bodyRadius = tube.mob?.radius ?: poseRad
        val input = PreparedInput(
            access,
            tube,
            acceleratorWindows(access, tube),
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
                    if (excess > .0 && sectorAt(h.config, angle)?.sector?.material == SectorMaterial.BLOCK) excess else .0
                }
                if (fit == null) { hardStop = true; return p }
                return h.center.add(fit)
            }
            val head = p.add(h.up.scale(poseHeight))
            val headRadial = head.subtract(h.center)
            val headDist = headRadial.length()
            val headAngle = angleDeg(headRadial, h.lateral, h.up)
            val headLimit = max(MIN_WALL_DIST, h.innerWallAt(headAngle) - poseRad - 0.02)
            if (headDist > headLimit) {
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
                val previousDistance = if (accelerators.isEmpty()) .0 else tube.distanceAt(hit)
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
                hit = tube.hit(newPos)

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
                    val sector = sectorAt(hit.config, angle)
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

                if (accelerators.isNotEmpty()) {
                    val distance = tube.distanceAt(hit)
                    for (window in accelerators) {
                        val crossed = minOf(previousDistance,distance) <= window.last && max(previousDistance,distance) >= window.first
                        if (crossed && !window.wasInside) {
                            val dir = hit.tangent.scale(Math.cos(window.angle) * window.sign)
                                .add(hit.lateral.scale(Math.sin(window.angle)))
                            vel = response.limit(vel.add(dir.scale(window.magnitude)))
                        }
                        window.wasInside = distance in window.first..window.last
                    }
                }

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
                hit = tube.hit(pos)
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
            val exitAtMouth = hit.atEnd || hit.atStart
            val selfCurves = if (exitAtMouth) tube.curves.toSet() else null
            val noSelfUntil = if (selfCurves != null) time + SELF_REENTRY_COOLDOWN
            else Double.NEGATIVE_INFINITY

            val fallStart = time
            // Rafts and mobs need a real crossing and a live grab-bar check, not a nearest segment.
            // PlayerSlideController tests its swept flight during playback, even in this space.
            val grid = if (worldChecks && raft == null && mob == null) ReentryGrid() else null
            if (grid != null) {
                for (s in allReentrySegments(access)) grid.add(s)
            }
            val fallSampleInterval = SAMPLE_INTERVAL * 4
            var check = 0
            var wasClear = false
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
                if (worldChecks && ++check % 2 == 0) {
                    val seg = grid?.hit(pos)
                    if (seg != null) {
                        val isSelf = selfCurves != null && seg.curve in selfCurves
                        val selfBlocked = isSelf && (time < noSelfUntil || !wasClear)
                        if (wasClear || !selfBlocked) landedOnSlide = true
                        if (!selfBlocked) {
                            val start = reentryStart(access, seg, pos, vel, poseWidth)
                            if (start != null) {
                                val nextTube = buildTube(access, start.curve, start.towardSecond, start.startT)
                                if (nextTube == null || nextTube.frames.size < 2) break
                                nextTube.cursor = nextTube.spans.firstOrNull { sameEdge(it.curve,start.curve) }
                                    ?.let { nearestInSpan(nextTube.frames,it,start.pos) } ?: nearestIndex(nextTube.frames,start.pos)
                                nextTube.bodyRadius = poseRad
                                tube = nextTube
                                accelerators = acceleratorWindows(access, tube)
                                pos = start.pos
                                vel = start.vel
                                hit = tube.hit(pos)
                                contact = .0
                                if (!record(riding())) return RaftClearance.stopped(samples)
                                lastSampleTime = time
                                inTubeState = true
                                continue@outer
                            }
                        }
                    } else {
                        wasClear = true
                    }
                }
                if (time - lastSampleTime >= fallSampleInterval - 1.0E-9) {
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
    ): TubeDigest? {
        val tube = buildTube(access, entryCurve, towardSecond, startT) ?: return null
        val endpoints = HashSet<Long>()
        for (curve in tube.curves) {
            endpoints.add(curve.bePositions.getFirst().asLong())
            endpoints.add(curve.bePositions.getSecond().asLong())
        }
        val sb = StringBuilder(256)
        for (span in tube.spans) {
            val curve = span.curve
            val a = curve.bePositions.getFirst()
            val b = curve.bePositions.getSecond()
            val h0 = curve.starts.getFirst()
            val h1 = curve.starts.getSecond()
            sb.append(a.asLong()).append(',').append(b.asLong()).append(',')
                .append(curve.getSegmentCount()).append(',')
                .append(h0.x).append(',').append(h0.y).append(',').append(h0.z).append(',')
                .append(h1.x).append(',').append(h1.y).append(',').append(h1.z).append(',')
                .append(SlideCurveGeometry.radiusAt(access, a)).append(',')
                .append(SlideCurveGeometry.radiusAt(access, b)).append(',')
                .append(anchorLegs(access, a)).append(',').append(anchorLegs(access, b)).append(',')
                .append(configDigest(SlideCurveGeometry.sectorConfig(access, a, b))).append(',')
                .append(flow(access,a,b)?.generation).append(';')
        }
        val gravity = access.localGravity()
        sb.append(tube.frames.size).append('|')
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

    private fun buildTube(
        access: SlideSpaceAccess,
        entryCurve: BezierConnection,
        towardSecond: Boolean,
        startT: Float?,
        copyConfigs: Boolean = false
    ): Tube? {
        val tube = Tube()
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
        val configCopies =
            if (copyConfigs) java.util.IdentityHashMap<WaterslideSectorConfig, WaterslideSectorConfig>() else null

        while (guard++ < 64) {
            val a = bc.bePositions.getFirst()
            val b = bc.bePositions.getSecond()
            if (tube.curves.any { sameEdge(it,bc) }) break
            tube.curves.add(bc)
            val r0 = SlideCurveGeometry.radiusAt(access, a)
            val r1 = SlideCurveGeometry.radiusAt(access, b)
            val base = cachedFrames(access, bc, r0, r1)
            if (base.isEmpty()) break

            if (tube.frames.isEmpty()) tube.startOpen = anchorLegs(access,if (atFirst) a else b) == 1
            tube.endOpen = anchorLegs(access,if (atFirst) b else a) == 1
            val walkFrames = if (atFirst) base else SlideCurveGeometry.reversed(base)
            val config = SlideCurveGeometry.sectorConfig(access, a, b)
                ?: SlideCurveGeometry.sectorConfig(access,b,a)
                ?: WaterslideSectorConfig.defaultConfig()
            val frameConfig = if (configCopies == null) config
            else configCopies.getOrPut(config) { config.copyOf() }
            val field = flow(access,a,b)
            val arcs = DoubleArray(base.size)
            for (i in 1..base.lastIndex) arcs[i] = arcs[i-1]+base[i-1].center.distanceTo(base[i].center)
            val firstFrame = max(0,tube.frames.lastIndex)
            for ((i,f) in walkFrames.withIndex()) {
                val size = tube.frames.size
                pushFrame(tube.frames,f,frameConfig)
                if (size == 0 || tube.frames.size == size) continue
                val j = if (atFirst) i else base.lastIndex-i
                val s = arcs[j]
                val last = if (i == 0) s else arcs[if (atFirst) j-1 else j+1]
                tube.intervals.add(TubeInterval(if (i==0) null else field,last,s,frameConfig))
            }
            val lastFrame = tube.frames.size - 1
            if (lastFrame > firstFrame) tube.spans += CurveSpan(bc, firstFrame, lastFrame, !atFirst)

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

        return if (tube.frames.isEmpty()) null else tube
    }

    private fun pushFrame(
        frames: MutableList<TubeFrame>,
        f: SlideCurveGeometry.Frame,
        config: WaterslideSectorConfig
    ) {
        val last = frames.lastOrNull()
        if (last != null && last.center.distanceToSqr(f.center) < 1.0E-6) {
            val tan = last.tangent.add(f.tangent)
            val tanN = if (tan.lengthSqr() < 1.0E-9) last.tangent else tan.normalize()
            val up = last.up.add(f.up)
            val upN = if (up.lengthSqr() < 1.0E-9) last.up else up.normalize()
            val lat = upN.cross(tanN).normalize()
            frames[frames.size - 1] = TubeFrame(
                last.center, tanN, lat, upN, max(last.radius, f.radius), config, f.profile
            )
        } else {
            frames += TubeFrame(f.center, f.tangent, f.lateral, f.up, f.radius, config, f.profile)
        }
    }

    private val acceleratorTypeId: String by lazy { ModSlideAttachments.SLIDE_ACCELERATOR.id.toString() }

    private fun acceleratorWindows(access: SlideSpaceAccess, tube: Tube): List<AcceleratorWindow> {
        val typeId = acceleratorTypeId
        val out = ArrayList<AcceleratorWindow>()
        for (be in SlideAttachmentManager.allAttachments()) {
            if (be.isRemoved || be.level !== access.level) continue
            val entry = be.entry ?: continue
            if (entry.typeId != typeId) continue
            val rpm = SlideAttachmentKinetics.drivenSpeed(access.level, be)
            if (rpm == 0f) continue
            val anchor = access.getBlockEntity(entry.curveA) as? WaterslideAnchorBlockEntity ?: continue
            val raw = anchor.anchorPeerCurvesView[entry.curveB.immutable()] ?: continue
            val curve = if (raw.isPrimary) raw else raw.secondary() ?: continue
            val span = tube.spans.firstOrNull { sameEdge(it.curve, curve) } ?: continue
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

        while (idx < frames.size - 2) {
            val cur = closestOnSegment(frames[idx], frames[idx + 1], pos)
            val nxt = closestOnSegment(frames[idx + 1], frames[idx + 2], pos)
            if (nxt.distSq < cur.distSq) idx++ else break
        }
        while (idx > 0) {
            val cur = closestOnSegment(frames[idx], frames[idx + 1], pos)
            val prev = closestOnSegment(frames[idx - 1], frames[idx], pos)
            if (prev.distSq < cur.distSq) idx-- else break
        }
        tube.cursor = idx

        val fa = frames[idx]
        val fb = frames[idx + 1]
        val seg = closestOnSegment(fa, fb, pos)
        val t = seg.t
        val center = fa.center.lerp(fb.center, t)
        val tan = slerpUnit(fa.tangent, fb.tangent, t)
        val interval = tube.intervals[idx]
        val orientation = if (interval.s1 >= interval.s0) 1.0 else -1.0
        val lat = slerpUnit(fa.lateral, fb.lateral, t).scale(orientation)
        val upB = if (fa.up.dot(fb.up) < 0.0) fb.up.scale(-1.0) else fb.up
        val up = slerpUnit(fa.up, upB, t)
        val radius = fa.radius + (fb.radius - fa.radius) * t.toFloat()
        val cfg = interval.config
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
        return TubeHit(center,tan,lat,up,radius,cfg,interval.field,s,wet,orientation,idx,t,atEnd,atStart,section)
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

    private fun sectorAt(config: WaterslideSectorConfig, angle: Float): PlacedSector? =
        WaterslideSectorLayout.sectorAt(WaterslideSectorLayout.place(config), angle)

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

    // Sweep exactly the path used for playback. Only a departing hull can touch the
    // original plate through the clearance padding; all other obstacles stay solid.
    private class RaftObstacles(private val access: SlideSpaceAccess, raft: RaftClearance, private var launch: RaftLaunch?) {
        private val local = if (access is SubSlideSpaceAccess) raft.Sweep(RaftPose.from(
            access.worldNormalToLocal(Vec3(.0, .0, 1.0)), access.worldNormalToLocal(Vec3(.0, 1.0, .0)))) { box, at ->
            worldBlocksCollide(access.level, box.inflate(.05), launch, at)
        } else null
        private val world = raft.Sweep { box, at ->
            worldBlocksCollide(access.level, box.inflate(.05), launch?.takeIf { it.space == SlideSpace.Main }, at)
        }

        fun blocked(sample: SlideSample): Boolean {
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

    private fun worldBlocksCollide(level: ServerLevel, box: AABB, launch: RaftLaunch?, at: AABB): Boolean {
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
        for (x in minX..maxX) {
            for (y in minY..maxY) {
                for (z in minZ..maxZ) {
                    val bp = BlockPos(x, y, z)
                    val state = level.getBlockState(bp)
                    if (state.isAir) continue
                    val shape = state.getCollisionShape(level, bp)
                    if (shape.isEmpty) continue
                    for (aabb in shape.toAabbs()) {
                        val solid = aabb.move(bp)
                        if (!solid.intersects(box)) continue
                        // Only the contact padding may overlap the launching plate.
                        // Pins, other lanes and any actual penetration still collide.
                        if (launch != null && state.block is RollerConveyorBlock && launch.isTop(bp, solid) &&
                            !solid.intersects(at.deflate(1e-6))) continue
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

    private val reentryCache =
        HashMap<Pair<ResourceKey<Level>, SlideSpace>, Pair<String, List<ReentrySegment>>>()

    private fun allReentrySegments(access: SlideSpaceAccess): List<ReentrySegment> {
        val cacheKey = access.level.dimension() to access.space
        val sig = structureSignature(access)
        reentryCache[cacheKey]?.let { if (it.first == sig) return it.second }
        val out = ArrayList<ReentrySegment>()
        for (anchorPos in ContraptionSlideSpaces.anchorPositions(access)) {
            val be = access.getBlockEntity(anchorPos) as? WaterslideAnchorBlockEntity ?: continue
            for (raw in be.anchorPeerCurvesView.values) {
                val bc = if (raw.isPrimary) raw else raw.secondary()
                if (!WaterslideTrackMaterials.isWaterslide(bc)) continue
                val a = bc.bePositions.getFirst()
                val b = bc.bePositions.getSecond()
                val r0 = SlideCurveGeometry.radiusAt(access, a)
                val r1 = SlideCurveGeometry.radiusAt(access, b)
                val frames = cachedFrames(access, bc, r0, r1)
                for (i in 0 until frames.size - 1) {
                    val fa = frames[i]
                    val fb = frames[i + 1]
                    out += ReentrySegment(
                        fa.center, fb.center,
                        max(fa.radius * fa.maxMultiplier, fb.radius * fb.maxMultiplier).toDouble() + 0.25,
                        bc
                    )
                }
            }
        }
        reentryCache[cacheKey] = sig to out
        return out
    }

    private fun structureSignature(access: SlideSpaceAccess): String {
        val sb = StringBuilder()
        sb.append(access.space.cacheKey(access.level)).append('|')
        for (pos in ContraptionSlideSpaces.anchorPositions(access).sortedBy { it.asLong() }) {
            val be = access.getBlockEntity(pos) as? WaterslideAnchorBlockEntity ?: continue
            sb.append(pos.asLong()).append('|')
            for (e in be.anchorPeerCurvesView.entries.sortedBy { it.key.asLong() }) {
                val raw = e.value
                val bc = if (raw.isPrimary) raw else raw.secondary()
                if (!WaterslideTrackMaterials.isWaterslide(bc)) continue
                val a = bc.bePositions.getFirst()
                val b = bc.bePositions.getSecond()
                sb.append(a.asLong()).append(',').append(b.asLong()).append(',')
                    .append(bc.getSegmentCount()).append(',')
                    .append(bc.starts.getFirst().x).append(',')
                    .append(bc.starts.getFirst().y).append(',')
                    .append(bc.starts.getFirst().z).append(',')
                    .append(bc.starts.getSecond().x).append(',')
                    .append(bc.starts.getSecond().y).append(',')
                    .append(bc.starts.getSecond().z).append(',')
                    .append(SlideCurveGeometry.radiusAt(access, a)).append(',')
                    .append(SlideCurveGeometry.radiusAt(access, b))
                for (pro in listOf(
                    be.curveProfileFor(b), be.curveProfileFor(a)
                )) {
                    if (pro != null) sb.append(',').append(pro.signature())
                }
                for (n in be.anchorPeerCurvesView.keys.sortedBy { it.asLong() }) {
                    val np = be.curveProfileFor(n) ?: continue
                    sb.append(',').append(np.signature())
                }
                sb.append(';')
            }
        }
        return sb.toString()
    }

    private val frameCache = HashMap<Pair<Long, Long>, Pair<String, List<SlideCurveGeometry.Frame>>>()

    private fun cachedFrames(
        access: SlideSpaceAccess,
        bc: BezierConnection,
        r0: Float,
        r1: Float
    ): List<SlideCurveGeometry.Frame> {
        val a = bc.bePositions.getFirst()
        val b = bc.bePositions.getSecond()
        val key = if (a.asLong() <= b.asLong()) a.asLong() to b.asLong()
        else b.asLong() to a.asLong()
        val h0 = bc.starts.getFirst()
        val h1 = bc.starts.getSecond()
        val anchorBe = access.getBlockEntity(a) as? WaterslideAnchorBlockEntity
        val ownSig = anchorBe?.curveProfileFor(b)?.signature()
        val peer = access.getBlockEntity(b) as? WaterslideAnchorBlockEntity
        val ownSig2 = peer?.curveProfileFor(a)?.signature()
        var neighborSigs = ""
        anchorBe?.anchorPeerCurvesView?.keys?.sortedBy { it.asLong() }?.forEach { n ->
            anchorBe.curveProfileFor(n)?.let { neighborSigs += it.signature() }
        }
        val sig = "${ServerWaterSimulation.spaceKey(access)}|$r0,$r1,$h0,$h1,${bc.axes},${bc.normals},${bc.getSegmentCount()},$ownSig,$ownSig2,$neighborSigs,${anchorBe?.legCount()},${peer?.legCount()},${anchorBe?.openEndExtensionBlocks},${peer?.openEndExtensionBlocks},${flow(access,a,b)?.geometryRev}"
        frameCache[key]?.let { if (it.first == sig) return it.second }
        val frames = SlideCurveGeometry.sampleFrames(access, bc, r0, r1)
        if (frameCache.size > 1024) frameCache.clear()
        frameCache[key] = sig to frames
        return frames
    }

    private fun reentryStart(
        access: SlideSpaceAccess,
        seg: ReentrySegment,
        pos: Vec3,
        vel: Vec3,
        poseWidth: Double
    ): ReentryStart? {
        val bc = seg.curve
        val a = bc.bePositions.getFirst()
        val b = bc.bePositions.getSecond()
        val frames = cachedFrames(
            access, bc, SlideCurveGeometry.radiusAt(access, a), SlideCurveGeometry.radiusAt(access, b)
        )
        if (frames.size < 2) return null
        var bestI = 0
        var bestT = 0.0
        var bestD = Double.MAX_VALUE
        for (i in 0 until frames.size - 1) {
            val fa = frames[i]
            val fb = frames[i + 1]
            val ab = fb.center.subtract(fa.center)
            val lenSq = ab.lengthSqr()
            val t = if (lenSq < 1.0E-12) 0.0
            else ((pos.subtract(fa.center)).dot(ab) / lenSq).coerceIn(0.0, 1.0)
            val d = pos.distanceToSqr(fa.center.add(ab.scale(t)))
            if (d < bestD) {
                bestD = d
                bestI = i
                bestT = t
            }
        }
        val fa = frames[bestI]
        val fb = frames[bestI + 1]
        val startT = fa.t + (fb.t - fa.t) * bestT.toFloat()
        val tan = fa.tangent.lerp(fb.tangent, bestT).normalize()
        val lat = fa.lateral.lerp(fb.lateral, bestT).normalize()
        val upB = if (fa.up.dot(fb.up) < 0.0) fb.up.scale(-1.0) else fb.up
        val up = fa.up.lerp(upB, bestT).normalize()
        val radius = fa.radius + (fb.radius - fa.radius) * bestT.toFloat()
        val proj = vel.dot(tan)
        val towardSecond = when {
            abs(proj) > 0.5 -> proj >= 0
            tan.y < -0.02 -> true
            tan.y > 0.02 -> false
            else -> b.y <= a.y
        }
        val entryTan = if (towardSecond) tan else tan.scale(-1.0)
        val center = fa.center.lerp(fb.center, bestT)
        val entryPos = pos
        val entryVel = vel
        return ReentryStart(
            bc, towardSecond, startT, entryPos, entryVel, center, entryTan, lat, up, radius
        )
    }

    private class ReentryGrid {
        private val buckets = HashMap<Long, MutableList<ReentrySegment>>()

        fun add(seg: ReentrySegment) {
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

        fun hit(pos: Vec3): ReentrySegment? {
            val cx = Mth.floor(pos.x / GRID)
            val cy = Mth.floor(pos.y / GRID)
            val cz = Mth.floor(pos.z / GRID)
            var best: ReentrySegment? = null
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

    private fun slerpUnit(a: Vec3, b: Vec3, f: Double): Vec3 {
        if (a.lengthSqr() < 1.0E-12) return if (b.lengthSqr() < 1.0E-12) Vec3(0.0, 1.0, 0.0) else b.normalize()
        if (b.lengthSqr() < 1.0E-12) return a.normalize()
        val dot = (a.dot(b) / (a.length() * b.length())).coerceIn(-1.0, 1.0)
        val omega = kotlin.math.acos(dot)
        if (omega < 1.0E-6) return a.normalize()
        val sinOmega = sin(omega)
        if (sinOmega < 1.0E-6) return a.normalize()
        val wa = sin((1.0 - f) * omega) / sinOmega
        val wb = sin(f * omega) / sinOmega
        return a.scale(wa).add(b.scale(wb)).normalize()
    }
}
