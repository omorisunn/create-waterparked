package net.omori_sunny.create_waterparked.content.attachment.grab_bar

import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlock
import com.simibubi.create.content.trains.track.BezierConnection
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelContext
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.minecraft.core.BlockPos
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.Mth
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.Pose
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.network.PacketDistributor
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.compat.ragdoll.RagdollSlideCompat
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.attachment.IHaveSlideAttachmentEditor
import net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachment
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlock
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentEntry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentKinetics
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentType
import net.omori_sunny.create_waterparked.content.attachment.accelerator.AcceleratorAttachment
import net.omori_sunny.create_waterparked.content.attachment.detector.DetectorAttachment
import net.omori_sunny.create_waterparked.content.attachment.door.MechanicalDoorAttachment
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.sit.SlideSitEntity
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.physics.GrabBarTrajectoryBuilder
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.PhysicsSlideTrajectoryBuilder
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController
import net.omori_sunny.create_waterparked.game.physics.SlideSpace
import net.omori_sunny.create_waterparked.game.physics.SlideSpaceAccess
import net.omori_sunny.create_waterparked.game.fluids.FlowResponse
import net.omori_sunny.create_waterparked.game.physics.SlideTrajectory
import net.omori_sunny.create_waterparked.game.physics.SubSlideSpaceAccess
import net.omori_sunny.create_waterparked.network.GrabBarHoldPayload
import java.util.UUID
import kotlin.math.atan2
import kotlin.math.sqrt

/** A slow render frame can deliver many key updates at once. Only fresh
 * input charges the bar. A brief silence pauses it without simulating W. */
internal object GrabBarCharge {
    private const val INPUT_TIMEOUT_TICKS = 5L
    private const val RESET_TICKS = 40L
    fun fresh(age: Long) = age in 0L..INPUT_TIMEOUT_TICKS
    fun step(progress: Double, forward: Boolean, age: Long, ticks: Int) = when {
        !forward || age !in 0L..RESET_TICKS -> 0.0
        !fresh(age) -> progress
        else -> (progress + 1.0 / ticks).coerceAtMost(1.0)
    }
}

// bar across a slide mouth: holds a player, blocks automatic entry and launches on a full charge
class GrabBarAttachment(
    type: SlideAttachmentType,
    entry: SlideAttachmentEntry
) : SlideAttachment(type, entry), IHaveSlideAttachmentEditor {

    override fun slideEditorKey(): String? = GrabBarHeightEditor.EDITOR_KEY

    override fun addToGoggleTooltip(sab: SlideAttachmentBlockEntity, tooltip: MutableList<Component>, isPlayerSneaking: Boolean) =
        counterGoggles(sab, tooltip, "display_source.grab_bar_grabs", grabs(data))

    companion object {
        const val TAG_HEIGHT = "GrabBarHeight"

        const val TAG_GRABS = "GrabBarGrabs"

        const val MIN_HEIGHT = -5.0f

        const val MAX_HEIGHT = 5.0f

        private const val START_SPEED = 3.0
        private const val RELEASE_PUSH = 0.3
        private const val RELEASE_LIFT = 0.08
        private const val SCAN_INTERVAL_TICKS = 5L
        private const val HOLD_COOLDOWN_TICKS = 10L
        private const val FRONT_TOLERANCE = 0.5
        private const val SEAT_HEIGHT_RATIO = 0.5f
        private const val PROGRESS_NONE = -1f
        private const val PROGRESS_LAUNCH = -2f

        private const val ARM_REACH = 0.586
        private const val SHOULDER_HEIGHT = 1.29
        private const val LEAN_PRESS = 0.15
        // Leave room between the crossbar and the head or lap. On a
        // hanging grip the bar must also stay above the first-person eye.
        private const val HIGH_GRIP_SPAN = 0.355
        private const val LOW_GRIP_SPAN = 0.235

        private val UP = Vec3(0.0, 1.0, 0.0)

        private val refusalReasons = HashMap<UUID, String>()
        private val holdsByBar = HashMap<String, Hold>()
        private val holdsByEntity = HashMap<UUID, Hold>()
        private val releaseCooldown = HashMap<UUID, Long>()
        private var nextHold = 0L

        internal fun unload(level: ServerLevel) {
            holdsByBar.values.filter { it.level === level }.forEach { it.release(false) }
        }

        fun clear() {
            holdsByBar.values.toList().forEach { it.release(false) }
            holdsByBar.clear(); holdsByEntity.clear(); releaseCooldown.clear(); refusalReasons.clear()
            GrabBarTrajectoryBuilder.clear()
        }

        private val RUNTIME_DATA_KEYS = setOf(
            TAG_GRABS,
            DetectorAttachment.TAG_COUNT,
            AcceleratorAttachment.TAG_RATE,
            MechanicalDoorAttachment.TAG_OPEN
        )

        private val grabBarTypeId: String by lazy { ModSlideAttachments.GRAB_BAR.id.toString() }

        private val acceleratorTypeId: String by lazy { ModSlideAttachments.SLIDE_ACCELERATOR.id.toString() }

        fun height(data: CompoundTag): Float =
            data.getFloat(TAG_HEIGHT).takeIf(Float::isFinite)?.coerceIn(MIN_HEIGHT, MAX_HEIGHT) ?: 0f

        fun grabs(data: CompoundTag): Int = data.getInt(TAG_GRABS)

        /** Signed lateral coordinates of the two supports, shared by the model and the seat. */
        fun chord(ctx: SlideAttachmentModelContext, y: Double): Pair<Double, Double>? {
            val sectors = ctx.sectorConfig?.let { WaterslideSectorLayout.place(it) }
            fun angle(x: Double) = Math.toDegrees(atan2(y, x)).toFloat()
            fun inside(x: Double) = kotlin.math.hypot(x, y) <= ctx.baseRadius * ctx.sectionMultAt(angle(x)) - .1
            if (!y.isFinite() || !inside(0.0)) return null
            fun support(sign: Double): Double? {
                var lo = 0.0
                var hi = sign * ctx.baseRadius * ctx.sectionMaxMult
                repeat(18) {
                    val x = (lo + hi) * .5
                    if (inside(x)) lo = x else hi = x
                }
                if (sectors != null && WaterslideSectorLayout.sectorAt(sectors, angle(lo))?.sector?.material != SectorMaterial.BLOCK) return null
                return lo.takeIf { kotlin.math.abs(it) > .075 }
            }
            return (support(-1.0) ?: return null) to (support(1.0) ?: return null)
        }

        fun blocksEntry(
            level: ServerLevel,
            access: SlideSpaceAccess,
            curve: BezierConnection,
            towardSecond: Boolean,
            startT: Float?
        ): Boolean {
            if (startT != null) return false
            for (be in SlideAttachmentManager.onEdge(level, curve.bePositions.getFirst(), curve.bePositions.getSecond())) {
                if (be.isRemoved || be.level !== level || !SlideAttachmentManager.connected(level,be)) continue
                val data = be.entry ?: continue
                if (data.typeId != grabBarTypeId) continue
                val barSpace = SlideSpace.ofLevelAndSub(level, data.curveA)
                if (barSpace is SlideSpace.Contraption) continue
                if (barSpace != access.space) continue
                if (!sameEdge(data.curveA, data.curveB, curve)) continue
                if ((data.t < 0.5f) == towardSecond) {
                    val ctx = SlideAttachmentGeometry.resolve(level, data.curveA, data.curveB, data.t, data.angle, be.blockPos)?.context ?: continue
                    if (chord(ctx, height(data.data).toDouble()) == null) continue
                    return true
                }
            }
            return false
        }

        fun releaseStale(level: ServerLevel) {
            val cooldowns = releaseCooldown.entries.iterator()
            while (cooldowns.hasNext()) {
                if (level.gameTime >= cooldowns.next().value) cooldowns.remove()
            }
            for (hold in holdsByBar.values.toList()) {
                if (hold.level !== level) continue
                if (!hold.valid(level) || !level.isLoaded(hold.barPos)) {
                    CreateWaterparked.LOGGER.info(
                        "[GrabBar] sweep released {} valid={} loaded={}",
                        hold.player.uuid, hold.valid(level), level.isLoaded(hold.barPos)
                    )
                    hold.release(false)
                    notifyRelease(hold)
                    continue
                }
                val be = level.getBlockEntity(hold.barPos) as? SlideAttachmentBlockEntity
                if (be === hold.host && be.bindingRev == hold.rev && be.attachment() is GrabBarAttachment && SlideAttachmentManager.connected(level,be)) continue
                hold.release(false)
                notifyRelease(hold)
            }
        }

        fun onClientInput(player: ServerPlayer, forward: Boolean, backward: Boolean, id: Long, sequence: Long) {
            val hold = holdsByEntity[player.uuid] ?: return
            if (hold.id != id || hold.player !== player || sequence <= hold.sequence || !hold.valid(player.serverLevel())) return
            hold.sequence = sequence
            hold.forwardFlag = forward
            hold.backwardFlag = backward
            hold.flagTick = hold.level.gameTime
            hold.flagSeen = true
        }

        private fun logRefusal(player: ServerPlayer, reason: String) {
            if (refusalReasons.put(player.uuid, reason) == reason) return
            CreateWaterparked.LOGGER.info("[GrabBar] {} not grabbed: {}", player.uuid, reason)
        }

        private fun clearRefusal(player: ServerPlayer) {
            refusalReasons.remove(player.uuid)
        }

        private fun holdKey(level: ServerLevel, pos: BlockPos): String =
            level.dimension().location().toString() + "|" + pos.asLong()

        private fun notifyLaunch(hold: Hold) {
            val entity = hold.player
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                entity,
                GrabBarHoldPayload(entity.id, 0.0, 0.0, 0.0, 0f, PROGRESS_LAUNCH, false, 0f, entity.uuid, hold.id, hold.level.gameTime)
            )
        }

        private fun notifyRelease(hold: Hold) {
            val entity = hold.player
            PacketDistributor.sendToPlayersTrackingEntityAndSelf(
                entity,
                GrabBarHoldPayload(entity.id, 0.0, 0.0, 0.0, 0f, PROGRESS_NONE, false, 0f, entity.uuid, hold.id, hold.level.gameTime)
            )
        }

        private fun sameEdge(a: BlockPos, b: BlockPos, curve: BezierConnection): Boolean {
            val first = curve.bePositions.getFirst()
            val second = curve.bePositions.getSecond()
            return (a == first && b == second) || (a == second && b == first)
        }
    }

    private class Hold(
        val level: ServerLevel,
        val host: SlideAttachmentBlockEntity,
        val player: ServerPlayer,
        val sit: SlideSitEntity
    ) {
        val barPos = host.blockPos
        val id = ++nextHold
        val rev = host.bindingRev
        var sequence = 0L
        var progress = 0.0
        var forwardFlag = false
        var backwardFlag = false
        var flagTick = level.gameTime
        var flagSeen = false
        var releaseDirection: Vec3? = null

        fun valid(level: ServerLevel): Boolean =
            level === this.level && player.level() === level && !player.isRemoved && player.isAlive && !player.isSpectator &&
                !host.isRemoved && host.bindingRev == rev && level.gameTime - flagTick <= 100 &&
                !sit.isRemoved && player.vehicle === sit

        fun release(push: Boolean) {
            holdsByBar.remove(holdKey(level, barPos), this)
            holdsByEntity.remove(player.uuid, this)
            val riding = player.vehicle === sit
            if (riding) player.stopRiding()
            sit.discard()
            if (player.level() !== level || player.uuid in holdsByEntity) return
            player.fallDistance = 0f
            if (player.vehicle != null) return
            if (!push) {
                player.deltaMovement = Vec3.ZERO
                return
            }
            val out = releaseDirection ?: return
            player.deltaMovement = out.scale(RELEASE_PUSH).add(0.0, RELEASE_LIFT, 0.0)
            player.hurtMarked = true
        }
    }

    private class Frame(
        val access: SlideSpaceAccess,
        val curve: BezierConnection,
        val towardSecond: Boolean,
        val startT: Float?,
        val startPos: Vec3,
        val startVel: Vec3,
        val outWorld: Vec3,
        val yaw: Float,
        val seated: Boolean,
        val grip: Vec3,
        val barA: Vec3,
        val barB: Vec3,
        val floorY: Double
    )

    private class BodyPose(val width: Double, val height: Double, val radius: Double, val response: FlowResponse)

    private class Reach(val feet: Vec3, val pitch: Double)

    private var cachedSignature: String? = null
    private var cachedTrajectory: SlideTrajectory? = null
    private var buildingSignature: String? = null
    private var frameTick = -SCAN_INTERVAL_TICKS

    private fun clearPath(level: ServerLevel, frame: Frame, pose: BodyPose, trajectory: SlideTrajectory): Boolean =
        trajectory.samples.isNotEmpty() && trajectory.samples.all {
            val world = frame.access.toWorld(it.position)
            level.isLoaded(BlockPos.containing(world)) && !PhysicsSlideTrajectoryBuilder.worldBlocksCollide(level, world, pose.width, pose.height)
        }

    fun workerFinished(level: ServerLevel, sab: SlideAttachmentBlockEntity, signature: String, result: SlideTrajectory?) {
        if (buildingSignature != signature) return
        buildingSignature = null
        val hold = holdsByBar[holdKey(level, sab.blockPos)] ?: return
        if (result == null || !hold.valid(level) || !SlideAttachmentManager.connected(level, sab)) return
        val frame = frameOf(level, sab) ?: return
        val pose = poseOf(hold.player, frame.seated)
        if (signatureOf(level, frame, pose) != signature || !clearPath(level, frame, pose, result)) return
        cachedTrajectory = result; cachedSignature = signature
    }

    override fun serverTick(level: ServerLevel, sab: SlideAttachmentBlockEntity) {
        val held = holdsByBar[holdKey(level, sab.blockPos)]
        if (held != null) {
            val frame = frameOf(level, sab)
            if (frame == null || held.host !== sab || !held.valid(level)) {
                held.release(false)
                setPowered(level, sab, false)
                notifyRelease(held)
                return
            }
            tickHold(level, sab, frame, held)
            return
        }
        if (sab.blockState.getValue(SlideAttachmentBlock.POWERED)) setPowered(level, sab, false)
        if (level.gameTime - frameTick < SCAN_INTERVAL_TICKS) return
        frameTick = level.gameTime
        val frame = frameOf(level, sab) ?: return
        val candidate = findCandidate(level, frame) ?: return
        takeHold(level, sab, frame, candidate)
    }

    private fun frameOf(level: ServerLevel, sab: SlideAttachmentBlockEntity): Frame? {
        val resolved = SlideAttachmentGeometry.resolve(
            level, entry.curveA, entry.curveB, entry.t, entry.angle, sab.blockPos, entry.data
        ) ?: return null
        val access = accessFor(level, SlideSpace.ofLevelAndSub(level, entry.curveA)) ?: return null
        val ctx = resolved.context
        val (lateral, up, _) = SlideAttachmentGeometry.basis(ctx)
        val bottomDeg = SlideCurveGeometry.bottomAngleDegrees(lateral, up)
        val inner = (ctx.baseRadius * ctx.sectionMultAt(bottomDeg) - 0.1f).coerceAtLeast(0.05f).toDouble()
        val outer = (ctx.radius + ctx.wallThickness - 0.1).toDouble()
        val spine = ctx.position.subtract(ctx.radialOut.scale(outer))
        val y = height(entry.data).toDouble()
        val (left, right) = chord(ctx, y) ?: return null
        val towardSecond = entry.t < 0.5f
        val tangent = ctx.tangent.normalize()
        if (!tangent.lengthSqr().isFinite() || tangent.lengthSqr() < 1.0E-12) return null
        val inward = if (towardSecond) tangent else tangent.scale(-1.0)
        val worldIn = access.toWorldNormal(inward).normalize()
        val grip = spine.add(up.scale(y))
        val seated = height(entry.data) < -SEAT_HEIGHT_RATIO * inner
        return Frame(
            access, resolved.curve, towardSecond, null,
            spine, inward.scale(START_SPEED), worldIn.scale(-1.0),
            Mth.wrapDegrees(Math.toDegrees(atan2(-worldIn.x, worldIn.z)).toFloat()),
            seated, grip,
            grip.add(lateral.scale(left)), grip.add(lateral.scale(right)),
            access.toWorld(spine.subtract(up.scale(inner))).y
        )
    }

    private fun accessFor(level: ServerLevel, space: SlideSpace): SlideSpaceAccess? = when (space) {
        SlideSpace.Main -> MainSlideSpaceAccess(level)
        is SlideSpace.SubLevel -> {
            val sub = SubLevelContainer.getContainer(level)?.getSubLevel(space.id) as? ServerSubLevel
            if (sub == null) null else SubSlideSpaceAccess(level, sub)
        }
        is SlideSpace.Contraption -> null
    }

    private fun reach(frame: Frame, progress: Double): Reach {
        val horizontalOut = Vec3(frame.outWorld.x, 0.0, frame.outWorld.z)
        val out = if (horizontalOut.lengthSqr() < 1.0E-6)
            Vec3.directionFromRotation(0f, frame.yaw).scale(-1.0) else horizontalOut.normalize()
        val shoulderY = frame.floorY + SHOULDER_HEIGHT
        val grip = frame.access.toWorld(frame.grip)
        val vertical0 = (grip.y - shoulderY).coerceIn(-ARM_REACH, ARM_REACH)
        val span0 = sqrt((ARM_REACH * ARM_REACH - vertical0 * vertical0).coerceAtLeast(0.0))
        val clearance = if (vertical0 >= 0) HIGH_GRIP_SPAN else LOW_GRIP_SPAN
        val span = (span0 - LEAN_PRESS * progress).coerceAtLeast(clearance)
        val vertical = sqrt((ARM_REACH * ARM_REACH - span * span).coerceAtLeast(0.0))
        val signed = if (vertical0 >= 0.0) vertical else -vertical
        val shoulder = grip.add(out.scale(span)).subtract(UP.scale(signed))
        val feet = shoulder.subtract(UP.scale(SHOULDER_HEIGHT))
        return Reach(frame.access.worldToLocal(feet), atan2(signed, span))
    }

    private fun findCandidate(level: ServerLevel, frame: Frame): ServerPlayer? {
        val barA = frame.access.toWorld(frame.barA)
        val barB = frame.access.toWorld(frame.barB)
        val middle = barA.add(barB).scale(0.5)
        val reach = ModConfig.grabDistance()
        val reachSq = reach * reach
        val box = AABB(middle, middle).inflate(reach + barA.distanceTo(barB) / 2.0)
        var best: ServerPlayer? = null
        var bestDist = Double.MAX_VALUE
        for (player in level.getEntitiesOfClass(ServerPlayer::class.java, box)) {
            if (player.isRemoved || !player.isAlive || player.isSpectator) continue
            // Builders must be able to approach and drag a handle without boarding.
            if (player.mayBuild() && com.simibubi.create.AllItems.WRENCH.isIn(player.mainHandItem)) continue
            if (player.isPassenger) {
                logRefusal(player, "riding something")
                continue
            }
            if (holdsByEntity.containsKey(player.uuid)) {
                logRefusal(player, "already in a hold")
                continue
            }
            val cooldown = releaseCooldown[player.uuid]
            if (cooldown != null) {
                if (level.gameTime < cooldown) {
                    logRefusal(player, "release cooldown")
                    continue
                }
                releaseCooldown.remove(player.uuid)
            }
            if (PlayerSlideController.isSliding(player)) {
                logRefusal(player, "sliding")
                continue
            }
            val closest = closestOnSegment(barA, barB, player.boundingBox.center)
            if (player.boundingBox.center.subtract(closest).dot(frame.outWorld) < -FRONT_TOLERANCE) {
                logRefusal(player, "behind the bar")
                continue
            }
            val distance = player.boundingBox.distanceToSqr(closest)
            if (distance > reachSq) {
                logRefusal(player, "out of grab range")
                continue
            }
            if (distance < bestDist) {
                bestDist = distance
                best = player
            }
        }
        return best
    }

    private fun closestOnSegment(a: Vec3, b: Vec3, point: Vec3): Vec3 {
        val ab = b.subtract(a)
        val lenSq = ab.lengthSqr()
        if (lenSq < 1.0E-9) return a
        return a.add(ab.scale((point.subtract(a).dot(ab) / lenSq).coerceIn(0.0, 1.0)))
    }

    private fun takeHold(
        level: ServerLevel,
        sab: SlideAttachmentBlockEntity,
        frame: Frame,
        player: ServerPlayer
    ) {
        if (PlayerSlideController.isSliding(player)) return
        val seat = frame.access.toWorld(reach(frame, 0.0).feet)
        val sit = SlideSitEntity(ModEntityTypes.SLIDE_SIT, level)
        sit.setPos(seat)
        sit.deltaMovement = Vec3.ZERO
        if (!level.addFreshEntity(sit)) return
        if (!player.startRiding(sit, true)) {
            sit.discard()
            return
        }
        val stale = player.zza
        player.zza = 0f
        player.xxa = 0f
        val hold = Hold(level, sab, player, sit)
        holdsByBar[holdKey(level, sab.blockPos)] = hold
        holdsByEntity[player.uuid] = hold
        releaseCooldown.remove(player.uuid)
        clearRefusal(player)
        CreateWaterparked.LOGGER.info("[GrabBar] {} grabbed the bar, staleInput reset from {}", player.uuid, stale)
        data.putInt(TAG_GRABS, grabs(data).coerceIn(0, Int.MAX_VALUE - 1) + 1)
        sync(sab)
        DisplayLinkBlock.notifyGatherers(level, sab.blockPos)
        setPowered(level, sab, true)
        sendHold(frame, hold)
        if (!RagdollSlideCompat.enabled) requestTrajectory(level, sab, frame, hold)
    }

    private fun tickHold(
        level: ServerLevel,
        sab: SlideAttachmentBlockEntity,
        frame: Frame,
        hold: Hold
    ) {
        val player = hold.player
        val age = level.gameTime - hold.flagTick
        val live = hold.flagSeen && GrabBarCharge.fresh(age)
        val backward = live && hold.backwardFlag
        if (backward) {
            CreateWaterparked.LOGGER.info(
                "[GrabBar] {} released by backward input, live flags {} at progress {}",
                player.uuid, live, hold.progress
            )
            hold.releaseDirection = frame.outWorld
            hold.release(true)
            setPowered(level, sab, false)
            notifyRelease(hold)
            releaseCooldown[player.uuid] = level.gameTime + HOLD_COOLDOWN_TICKS
            frameTick = -SCAN_INTERVAL_TICKS
            return
        }
        hold.progress = GrabBarCharge.step(hold.progress, hold.flagSeen && hold.forwardFlag, age, ModConfig.grabChargeTicks())
        pin(frame, hold)
        if (live && hold.progress >= 1.0 && launch(level, sab, frame, hold)) return
        sendHold(frame, hold)
    }

    private fun pin(frame: Frame, hold: Hold) {
        val solved = reach(frame, hold.progress)
        val world = frame.access.toWorld(solved.feet)
        hold.sit.setPos(world)
        hold.player.setPos(world)
        hold.player.deltaMovement = Vec3.ZERO
        hold.player.fallDistance = 0f
        hold.player.setYRot(frame.yaw)
        hold.player.setYHeadRot(frame.yaw)
        hold.player.setYBodyRot(frame.yaw)
    }

    private fun launch(
        level: ServerLevel,
        sab: SlideAttachmentBlockEntity,
        frame: Frame,
        hold: Hold
    ): Boolean {
        if (PlayerSlideController.tryLaunchFromBar(hold.player, hold.sit, frame.access, frame.curve,
                entry.t, frame.startPos, frame.startVel)) {
            if (hold.player.vehicle === hold.sit) {
                hold.progress = 0.0
                return false
            }
            return finishLaunch(level, sab, hold)
        }
        val pose = poseOf(hold.player, frame.seated)
        val signature = signatureOf(level, frame, pose)
        // A remote exit's attachments, solids and sector geometry are not
        // covered by the launch tube digest. Revalidate linked rides on release.
        var trajectory = if (cachedSignature == signature)
            cachedTrajectory?.takeIf { it.passages.isEmpty() && clearPath(level, frame, pose, it) } else null
        if (trajectory == null) {
            trajectory = PhysicsSlideTrajectoryBuilder.build(
                frame.access, frame.curve, frame.towardSecond, frame.startT,
                frame.startPos, frame.startVel, pose.width, pose.height, pose.radius, response = pose.response
            )
            if (trajectory == null) {
                CreateWaterparked.LOGGER.debug("Grab bar found no trajectory at {}", sab.blockPos)
                hold.progress = 0.0
                return false
            }
            cachedSignature = signature
            cachedTrajectory = trajectory
        }
        val startWorld = frame.access.toWorld(trajectory.samples.first().position)
        if (PhysicsSlideTrajectoryBuilder.worldBlocksCollide(level, startWorld, pose.width, pose.height)) {
            CreateWaterparked.LOGGER.debug("Grab bar start is blocked at {}", sab.blockPos)
            hold.progress = 0.0
            return false
        }
        if (!PlayerSlideController.startSlideAt(level, hold.player, frame.access, frame.startPos, trajectory)) {
            hold.progress = 0.0
            return false
        }
        return finishLaunch(level, sab, hold)
    }

    private fun finishLaunch(level: ServerLevel, sab: SlideAttachmentBlockEntity, hold: Hold): Boolean {
        holdsByBar.remove(holdKey(level, sab.blockPos), hold)
        holdsByEntity.remove(hold.player.uuid, hold)
        if (!hold.sit.isVehicle) hold.sit.discard()
        releaseCooldown[hold.player.uuid] = level.gameTime + HOLD_COOLDOWN_TICKS
        setPowered(level, sab, false)
        notifyLaunch(hold)
        return true
    }

    private fun poseOf(player: ServerPlayer, seated: Boolean): BodyPose {
        val dims = player.getDimensions(if (seated) Pose.SITTING else Pose.STANDING)
        val width = dims.width.toDouble()
        return BodyPose(width, dims.height.toDouble(), width / 2.0, FlowResponse.forEntity(player))
    }

    private fun sendHold(frame: Frame, hold: Hold) {
        val solved = reach(frame, hold.progress)
        val world = frame.access.toWorld(solved.feet)
        PacketDistributor.sendToPlayersTrackingEntityAndSelf(
            hold.player,
            GrabBarHoldPayload(
                hold.player.id, world.x, world.y, world.z, frame.yaw,
                hold.progress.toFloat(), frame.seated, solved.pitch.toFloat(),
                hold.player.uuid, hold.id, hold.level.gameTime
            )
        )
    }

    private fun setPowered(level: ServerLevel, sab: SlideAttachmentBlockEntity, powered: Boolean) {
        if (sab.blockState.getValue(SlideAttachmentBlock.POWERED) == powered) return
        level.setBlockAndUpdate(sab.blockPos, sab.blockState.setValue(SlideAttachmentBlock.POWERED, powered))
    }

    private fun requestTrajectory(
        level: ServerLevel,
        sab: SlideAttachmentBlockEntity,
        frame: Frame,
        hold: Hold
    ) {
        val pose = poseOf(hold.player, frame.seated)
        val signature = signatureOf(level, frame, pose)
        if (cachedSignature == signature) return
        if (buildingSignature == signature) return
        val step = try {
            PhysicsSlideTrajectoryBuilder.prepareBuild(
                frame.access, frame.curve, frame.towardSecond, frame.startT,
                frame.startPos, frame.startVel, pose.width, pose.height, pose.radius,
                worldChecks = false, response = pose.response
            )
        } catch (e: Exception) {
            CreateWaterparked.LOGGER.error("Grab bar prepare failed at {}", sab.blockPos, e)
            null
        }
        if (step == null) {
            CreateWaterparked.LOGGER.debug("Grab bar has no tube to ride at {}", sab.blockPos)
            return
        }
        buildingSignature = signature
        if (!GrabBarTrajectoryBuilder.request(level, sab.blockPos, signature, step)) {
            buildingSignature = null
        }
    }

    private fun signatureOf(level: ServerLevel, frame: Frame, pose: BodyPose): String {
        val hosts = ArrayList<SlideAttachmentBlockEntity>()
        val tube = PhysicsSlideTrajectoryBuilder.tubeDigest(
            frame.access, frame.curve, frame.towardSecond, frame.startT, hosts
        )
        val sb = StringBuilder(512)
        sb.append(tube?.digest ?: "-").append('|')
        sb.append(net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentManager.portalRevision(level)).append('|')
        sb.append(pose.width).append(',').append(pose.height).append('|').append(pose.response).append('|')
        sb.append(height(entry.data)).append('|').append(frame.startT).append('|')
        sb.append(ModConfig.slideMaxTrajectorySamples()).append('|')
        sb.append(ModConfig.slideMaxTrajectoryBlocks()).append('|')
        sb.append(ModConfig.slideWaterFriction()).append('|')
        if (tube != null) {
            hosts.sortBy { it.blockPos.asLong() }
            for (be in hosts) {
                val other = be.entry ?: continue
                sb.append(be.blockPos.asLong()).append('@').append(other.curveA.asLong())
                    .append('@').append(other.curveB.asLong()).append('@')
                sb.append(other.typeId).append('@').append(other.t).append('@').append(other.angle).append('@')
                for (key in other.data.allKeys.sorted()) {
                    if (key in RUNTIME_DATA_KEYS) continue
                    sb.append(key).append('=').append(other.data.get(key)).append(';')
                }
                if (other.typeId == acceleratorTypeId) {
                    sb.append("rpm=").append(SlideAttachmentKinetics.drivenSpeed(level, be)).append(';')
                }
                sb.append('|')
            }
        }
        return sb.toString()
    }

}
