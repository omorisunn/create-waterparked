package net.omori_sunny.create_waterparked.content.roller

import com.simibubi.create.content.kinetics.base.IRotate
import dev.ryanhcode.sable.api.SubLevelAssemblyHelper
import dev.ryanhcode.sable.api.physics.constraint.RotaryConstraintConfiguration
import dev.ryanhcode.sable.api.physics.constraint.RotaryConstraintHandle
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.api.sublevel.ServerSubLevelContainer
import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import dev.ryanhcode.sable.sublevel.system.SubLevelPhysicsSystem
import dev.ryanhcode.sable.sublevel.storage.SubLevelRemovalReason
import net.minecraft.core.BlockPos
import net.minecraft.world.level.ChunkPos
import net.minecraft.core.Direction
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtUtils
import net.minecraft.nbt.NumericTag
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.BlockState
import kotlin.math.abs
import kotlin.math.atan2
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.game.physics.initializeWorldBounds
import net.omori_sunny.create_waterparked.mixin.ServerChunkCacheInvoker
import org.joml.Quaterniond
import org.joml.Vector3d
import java.util.UUID

// a hinged run leaves the world: the shaft stays behind and the assembled body turns about it every tick
object RollerHingeTilt {

    private const val RECORD = "waterparked_hinge"
    private const val RETURN_PENDING = "ReturnPending"
    private const val WORLD_SHAFT = "WorldShaftInstalled"
    private const val DEGREES_PER_RPM_TICK = 6.0 / 20.0
    // the physics reads its swing in rad/s, and the belt carries it in blocks per tick
    private const val TICKS_PER_SECOND = 20.0
    private const val ASSEMBLE_RETRY_TICKS = 20
    private const val HEAL_TICKS = 20
    private const val BLOCK_MARGIN = 16
    private const val RECORD_SCAN_TICKS = 20L
    // one debug line per hundred ticks shows whether a run is being driven
    private const val SHAFT_LOG_TICKS = 100L
    // only used when the plot container cannot answer: plots are saved millions of blocks out
    private const val PLOT_COORD_LIMIT = 1 shl 20
    // negative when the deck swings against the shaft it is driven by
    private const val ANGLE_SIGN = 1.0
    // the pin only steps in when physics really moved the run away from the pose it was given
    private const val PIN_EPSILON = 1.0 / 1024.0
    private const val PIN_ROT_EPSILON = 1.0E-4

    private class Run {
        var basePos: Vector3d? = null
        var baseRot: Quaterniond? = null
        var axis: Vector3d? = null
        var pivot: Vector3d? = null
        var baseCom: Vector3d? = null
        var angle = 0f
        var pinnedPos: Vector3d? = null
        var pinnedRot: Quaterniond? = null
        var healTicks = 0
        var returning = false
        var loggedDiag = ""
        var lastDiagTick = -100L
        var reported = ""
        var entryDiag = ""
        // the latch the run really sits in: a locked run follows its shaft, an unlocked one hangs on its bearing
        var locked = true
        // an unlocked run whose bearing was refused stays on its angle drive and is never pinned by hand
        var fallback = false
        // the one bearing the run may hold, up to the moment the engine or its own unlock takes it back
        var constraint: RotaryConstraintHandle? = null
    }

    private val runs = HashMap<UUID, Run>()
    private var disassembling = false

    // the plot controller carries the run's own copy of the record, so a lost tag can be rebuilt from it
    private fun recordOf(
        sub: ServerSubLevel, deck: RollerConveyorBlockEntity, worldPivot: BlockPos, installed: Boolean
    ): CompoundTag {
        val record = CompoundTag()
        record.putString("UUID", sub.uniqueId.toString())
        if (installed) record.putBoolean(WORLD_SHAFT, true)
        record.put("Controller", NbtUtils.writeBlockPos(deck.blockPos))
        record.put("WorldPivot", NbtUtils.writeBlockPos(worldPivot))
        record.putString("Facing", (deck.hingeFacing ?: deck.deckFacing).serializedName)
        // the block state is what the player sees, so it decides where the hinge is
        val marker = deck.level?.let { hingeMarker(it, deck) }
        record.putString("Side", (marker?.second ?: deck.hingeSide).serializedName)
        val index = marker?.third ?: deck.hingeIndex
        record.putInt("Index", index)
        record.put("Pivot", NbtUtils.writeBlockPos(deck.positionForOffset(index)))
        record.putInt("Length", deck.deckLength)
        record.putFloat("Angle", deck.hingeAngle)
        return record
    }

    // a run whose record went missing is found again from the hinge state its plot controller still carries
    private fun hingedDeckInPlot(level: ServerLevel, sub: ServerSubLevel): RollerConveyorBlockEntity? {
        // The actor list is already scoped to this plot. Never reinterpret a local offset as a world cell.
        for (actor in sub.plot.blockEntityActors) {
            if (actor is RollerConveyorBlockEntity && actor.isController &&
                actor.hingeSub.equals(sub.uniqueId.toString(), ignoreCase = true) &&
                level.isLoaded(actor.blockPos) && level.getBlockEntity(actor.blockPos) === actor) return actor
        }
        return null
    }

    // temporary: the entry state of every input, so a run that never tilts names its own null
    private fun diagEntry(
        sub: ServerSubLevel,
        run: Run,
        record: CompoundTag,
        controller: BlockPos?,
        worldPivot: BlockPos?,
        facing: Direction?,
        side: RollerHinge.Side?,
        deck: RollerConveyorBlockEntity?,
        handleOk: Boolean,
        physics: Boolean
    ) {
        val fingerprint = "${controller != null}|${worldPivot != null}|${facing != null}|${side != null}|" +
            "${deck != null}|$handleOk|$physics|${record.size()}|${deck?.hingeSide}"
        if (fingerprint == run.entryDiag) return
        run.entryDiag = fingerprint
        CreateWaterparked.LOGGER.debug(
            "[roller hinge entry] sub={} controller={} worldPivot={} facing={} side={} deck={} handle={} physics={} keys={} deckSide={}",
            sub.uniqueId.toString().take(8), controller, worldPivot, facing, side, deck != null,
            handleOk, physics, record.size(), deck?.hingeSide
        )
    }

    // one error per run per state, so a stuck run explains itself without flooding the log
    private fun report(run: Run, sub: ServerSubLevel, message: String, vararg args: Any?): Boolean {
        if (message == run.reported) return false
        run.reported = message
        CreateWaterparked.LOGGER.error("[roller hinge] run {} $message", sub.uniqueId, *args)
        return false
    }

    // rivet parity with WaterslideRivetSpawner.hold: one absolute pose per tick, COM compensation, cleared velocities
    private fun hold(sub: ServerSubLevel, run: Run, pivot: Vector3d, axis: Vector3d, angle: Float): Boolean {
        val basePos = run.basePos ?: return false
        val baseRot = run.baseRot ?: return false
        val rotation = Quaterniond().rotationAxis(Math.toRadians(angle.toDouble()), axis.x, axis.y, axis.z)
        val offset = Vector3d(basePos).sub(pivot)
        rotation.transform(offset)
        val q = rotation.mul(baseRot, Quaterniond())
        val world = Vector3d(pivot).add(offset)
        // block edits inside the plot shift the body-local COM; physics keeps the world COM fixed, so
        // compensate the anchor the same way the rivet does
        val baseCom = run.baseCom
        val comNow = comOf(sub)
        if (baseCom != null && comNow != null) {
            val drift = Vector3d(comNow).sub(baseCom)
            if (drift.lengthSquared() > 1.0E-12) {
                q.transform(drift)
                world.add(drift)
            }
        }
        val handle = RigidBodyHandle.of(sub)
            ?: return report(run, sub, "has no physics handle, so it cannot be held")
        if (!handle.isValid()) return report(run, sub, "has an invalid physics handle, so it cannot be held")
        handle.teleport(world, q)
        // cancel whatever gravity accumulated between the teleports
        val linear = handle.getLinearVelocity(Vector3d())
        val angular = handle.getAngularVelocity(Vector3d())
        handle.addLinearAndAngularVelocity(linear.negate(), angular.negate())
        run.pinnedPos = world
        run.pinnedRot = q
        return true
    }

    // the run is pinned again on every physics substep, so physics never gets to move it between game ticks
    @JvmStatic
    @JvmOverloads
    fun pinRun(sub: ServerSubLevel, deck: RollerConveyorBlockEntity? = null) {
        val run = runs[sub.uniqueId]
        if (run == null) {
            if (deck != null) resumeLocked(sub, deck)
            return
        }
        // an unlocked run hangs on its bearing and a fallback run on nothing at all, so neither is pinned here
        if (!run.locked) return
        val pivot = run.pivot ?: return
        val axis = run.axis ?: return
        val handle = RigidBodyHandle.of(sub) ?: return
        if (!handle.isValid()) return
        val linear = handle.getLinearVelocity(Vector3d())
        val angular = handle.getAngularVelocity(Vector3d())
        if (linear.lengthSquared() > 1.0E-12 || angular.lengthSquared() > 1.0E-12) {
            handle.addLinearAndAngularVelocity(linear.negate(), angular.negate())
        }
        if (!drifted(sub, run)) return
        hold(sub, run, pivot, axis, run.angle)
    }

    // the pin wakes up only when the body really left the pose the run was last given
    private fun drifted(sub: ServerSubLevel, run: Run): Boolean {
        val pinned = run.pinnedPos ?: return true
        val pose = sub.logicalPose()
        if (pose.position().distanceSquared(pinned) > PIN_EPSILON * PIN_EPSILON) return true
        val rot = run.pinnedRot ?: return true
        return abs(pose.orientation().dot(rot)) < 1.0 - PIN_ROT_EPSILON
    }

    // a wrench on a run flips its latch, and only a run that left the world has one to flip: a run still in the
    // world keeps the wrench it always had, so the click goes back to the default interaction. The driver on the
    // world shaft builds or drops the bearing on its next tick, so one click never has two owners.
    @JvmStatic
    fun toggleLock(level: Level, pos: BlockPos): Boolean {
        val segment = level.getBlockEntity(pos) as? RollerConveyorBlockEntity ?: return false
        val linked = segment.controllerPosition()?.takeIf(level::isLoaded)?.let { level.getBlockEntity(it) }
        val head = linked as? RollerConveyorBlockEntity ?: segment
        if (!head.hingeAssembled()) return false
        if (level.isClientSide) return true
        head.setHingeLocked(!head.hingeLocked)
        return true
    }

    // the shaft a run left behind flips the very same latch its deck does, and only a run that is still assembled
    // has one to flip: a shaft with no run in the world hands the click back instead of swallowing it. The server
    // owns the answer, so a client never guesses a latch it cannot see.
    @JvmStatic
    fun toggleLockAtShaft(level: Level, pos: BlockPos): Boolean {
        val server = level as? ServerLevel ?: return false
        if (!server.isLoaded(pos)) return false
        val shaft = server.getBlockEntity(pos) as? RollerWorldShaftBlockEntity ?: return false
        val id = shaft.runId ?: return false
        val sub = SubLevelContainer.getContainer(server)?.getSubLevel(id) as? ServerSubLevel ?: return false
        val tag = sub.userDataTag ?: CompoundTag()
        val record = tag.getCompound(RECORD)
        var deck = NbtUtils.readBlockPos(record, "Controller").orElse(null)?.let { plotDeckOf(server, sub, it) }
        if (deck == null) deck = hingedDeckInPlot(server, sub)
        if (deck == null || !deck.hingeAssembled() || record.getBoolean(RETURN_PENDING)) return false
        val saved = NbtUtils.readBlockPos(record, "WorldPivot").orElse(null)
        if (!matchesShaft(pos, saved, deck)) return false
        deck.setHingeLocked(!deck.hingeLocked)
        return true
    }

    // A copied shaft can have a genuine run ID. Require every available anchor to agree
    // with its location, allowing an old record to recover from the plot controller.
    private fun matchesShaft(pos: BlockPos, saved: BlockPos?, deck: RollerConveyorBlockEntity?): Boolean {
        if (saved != null && saved != pos) return false
        val anchor = deck?.hingeWorldPivot ?: return saved != null
        return anchor == pos
    }

    // the latch the driver last applied to a run, read back by its own world shaft so both name one state
    @JvmStatic
    fun latchOf(sub: ServerSubLevel): Pair<Boolean, Boolean> {
        val run = runs[sub.uniqueId] ?: return true to false
        return run.locked to run.fallback
    }

    // a run that is gone hands nothing back to the engine, and keeps nothing of its own either
    @JvmStatic
    fun forgetRun(id: UUID) {
        val run = runs.remove(id) ?: return
        forgetBearing(run)
    }

    private fun forgetRun(sub: ServerSubLevel) {
        forgetRun(sub.uniqueId)
    }

    // the bearing goes back to the engine in the very place a run is dropped, so no run holds two of them and
    // no body walks off with one still attached
    private fun forgetBearing(run: Run) {
        val bearing = run.constraint ?: return
        run.constraint = null
        runCatching { bearing.remove() }
    }

    // a bearing the engine no longer knows (its body removed, its scene dropped) is not a bearing
    private fun bearingHolds(run: Run): Boolean {
        val bearing = run.constraint ?: return false
        return runCatching { bearing.isValid() }.getOrDefault(false)
    }

    // the latch the run really sits in, applied here and nowhere else: a locked run is pinned to its shaft, an
    // unlocked one is handed one rotary bearing between the world and its own body. The switch is one tick
    // wide, the old bearing out before the new one is asked for, and the deck's own flag is what asks.
    private fun applyLatch(level: ServerLevel, sub: ServerSubLevel, deck: RollerConveyorBlockEntity?, run: Run) {
        val want = deck?.hingeLocked ?: run.locked
        if (run.locked == want) return
        run.locked = want
        if (want) {
            forgetBearing(run)
            run.fallback = false
        } else {
            unlock(level, sub, run)
        }
        deck?.setHingeFallback(!want && run.fallback)
    }

    // the run is let loose: any old bearing goes first, the body is no longer pinned, and one bearing is asked
    // for. A bearing the engine will not hand over falls the run back to its angle drive at once.
    private fun unlock(level: ServerLevel, sub: ServerSubLevel, run: Run) {
        forgetBearing(run)
        run.fallback = false
        val reason = buildBearing(level, sub, run)
        if (reason == null) return
        run.fallback = true
        CreateWaterparked.LOGGER.debug("[roller hinge] run {} stays on its angle drive: {}", sub.uniqueId, reason)
    }

    // the bearing itself: the world holds the hinge point the shaft stands at, and the body turns about the
    // width axis running through it. The world side is a level coordinate and the body side the same point read
    // in the plot, which is the frame a sub-level body is posed in.
    private fun buildBearing(level: ServerLevel, sub: ServerSubLevel, run: Run): String? {
        val pivot = run.pivot ?: return "the run has no hinge point"
        val axis = run.axis ?: return "the run has no hinge axis"
        val pipeline = SubLevelPhysicsSystem.get(level)?.pipeline ?: return "the level has no physics pipeline"
        val pose = sub.logicalPose()
        val anchor = Vector3d(pivot)
        val local = pose.transformPositionInverse(Vector3d(pivot))
        val worldAxis = Vector3d(axis).normalize()
        val localAxis = pose.transformNormalInverse(Vector3d(axis)).normalize()
        val bearing = runCatching {
            pipeline.addConstraint(null, sub, RotaryConstraintConfiguration(anchor, local, worldAxis, localAxis))
        }.getOrElse { error -> return "the engine refused the bearing (" + error.message + ")" }
        if (bearing == null) return "the engine did not take the bearing"
        if (!runCatching { bearing.isValid() }.getOrDefault(false)) return "the engine dropped the bearing at once"
        run.constraint = bearing
        return null
    }

    // the angle a run really swung to, read off the pose it holds: the turn about the hinge axis since the run
    // was assembled. One rotation reads as two opposite quaternions, so the short way round is the one measured.
    private fun swungAngle(sub: ServerSubLevel, run: Run, axis: Vector3d): Float {
        val base = run.baseRot ?: return run.angle
        val delta = Quaterniond(sub.logicalPose().orientation()).mul(Quaterniond(base).conjugate())
        if (delta.w < 0.0) delta.set(-delta.x, -delta.y, -delta.z, -delta.w)
        val along = delta.x * axis.x + delta.y * axis.y + delta.z * axis.z
        return Math.toDegrees(2.0 * atan2(along, delta.w)).toFloat()
    }

    // the belt a swinging run carries, in blocks per tick: the swing rate about the width axis in rad/s over the
    // lever arm the hinge sits at, divided into ticks. The sign is applied here once, by the signed rate the
    // projection keeps, so an unlocked run travels the way a locked one does for the same sense of turn.
    private fun measuredSwing(sub: ServerSubLevel, axis: Vector3d, pivotIndex: Int): Float {
        val handle = RigidBodyHandle.of(sub) ?: return 0f
        if (!handle.isValid()) return 0f
        val omega = handle.getAngularVelocity(Vector3d())
        val rate = omega.x * axis.x + omega.y * axis.y + omega.z * axis.z
        return (rate * pivotIndex / TICKS_PER_SECOND).toFloat()
    }

    // A reload frees the old run. The plot can receive physics before the world shaft ticks.
    // Read the matching saved pair only, without looking up the shaft or touching its chunk.
    private fun resumeLocked(sub: ServerSubLevel, deck: RollerConveyorBlockEntity) {
        if (!deck.hingeLocked || deck.hingeSub != sub.uniqueId.toString()) return
        val record = sub.userDataTag?.getCompound(RECORD) ?: return
        if (!record.getBoolean(WORLD_SHAFT) || record.getString("UUID") != deck.hingeSub) return
        val pivot = deck.hingeWorldPivot ?: return
        if (NbtUtils.readBlockPos(record, "WorldPivot").orElse(null) != pivot ||
            NbtUtils.readBlockPos(record, "Controller").orElse(null) != deck.blockPos) return
        // A malformed saved vertical facing has no left or right rail.
        val facing = deck.hingeFacing?.takeIf { it.axis.isHorizontal } ?: return
        val face = deck.hingeSide.face(facing) ?: return
        val angle = usableAngle(storedAngle(record), deck)
        if (!angle.isFinite()) return
        holdAtOnce(sub, pivot, face, facing, angle)
    }

    // Sable may run several physics steps before the world shaft can tick. Remember the
    // assembled pose immediately so pinRun can hold it and the first drive starts here.
    private fun holdAtOnce(
        sub: ServerSubLevel, worldPivot: BlockPos, face: Direction, facing: Direction, angle: Float
    ) {
        val run = runs.getOrPut(sub.uniqueId) { Run() }
        val pivot = shaftCentre(worldPivot, face)
        val axis = axisOf(facing)
        run.pivot = pivot
        run.axis = axis
        run.angle = angle
        captureBase(sub, pivot, axis, angle, run)
        hold(sub, run, pivot, axis, angle)
    }

    // temporary: one line per state change, so a run that never tilts names its own cause
    private fun diag(
        level: ServerLevel,
        run: Run,
        sub: ServerSubLevel,
        deck: RollerConveyorBlockEntity?,
        rpm: Float,
        angle: Float,
        held: Boolean
    ) {
        if (!CreateWaterparked.LOGGER.isDebugEnabled || level.gameTime - run.lastDiagTick < 20L) return
        val physics = SubLevelPhysicsSystem.get(level) != null
        val fingerprint = "$rpm|${(angle / 5f).toInt()}|$held|${deck != null}|$physics"
        if (fingerprint == run.loggedDiag) return
        run.loggedDiag = fingerprint
        run.lastDiagTick = level.gameTime
        CreateWaterparked.LOGGER.debug(
            "[roller hinge diag] sub={} rpm={} angle={} held={} deck={} physics={}",
            sub.uniqueId.toString().take(8), rpm, angle, held, deck != null, physics
        )
    }

    @JvmStatic
    fun tryAssemble(level: Level, deck: RollerConveyorBlockEntity) {
        if (level !is ServerLevel) return
        if (level.isClientSide) return
        val now = level.gameTime
        if (deck.hingeRetryAt > now) return
        val side = deck.hingeSide
        val pivot = deck.hingePivot
        if (side == RollerHinge.Side.NONE || pivot == null) {
            deck.hingeRetryAt = 0L
            return
        }
        // A plot controller may tick before its saved run has reclaimed it. A nested assembly
        // has no world cell to which it can ever return.
        if (plotCoordinate(level, deck.blockPos)) return
        val facing = deck.deckFacing
        val face = side.face(facing) ?: return
        val run = RollerDeck.segments(level, deck.blockPos, facing)
        val pivotIndex = run.indexOf(pivot)
        if (run.firstOrNull() != deck.blockPos || pivotIndex < 0) {
            deck.hingeRetryAt = now + ASSEMBLE_RETRY_TICKS
            return
        }
        val limit = run.size + BLOCK_MARGIN
        // temporary: the world pivot has to stay where the player left it, so watch that cell
        diagPivotCell(level, "before", pivot)
        val gathered = SubLevelAssemblyHelper.gatherConnectedBlocks(
            deck.blockPos, level, limit
        ) { _, _, _, state, direction ->
            state.block is RollerConveyorBlock &&
                direction != null && direction.axis == facing.axis &&
                state.getValue(RollerConveyorBlock.HORIZONTAL_FACING) == facing
        }
        if (gathered.assemblyState() != SubLevelAssemblyHelper.GatherResult.State.SUCCESS) {
            deck.hingeRetryAt = now + ASSEMBLE_RETRY_TICKS
            return
        }
        // the whole run leaves the world, pivot cell included, so the deck has no hole in it
        val blocks = gathered.blocks() ?: return
        if (blocks.size != run.size || !blocks.containsAll(run)) {
            CreateWaterparked.LOGGER.debug("[roller hinge] incomplete run at {} for pivot {}", deck.blockPos, pivot)
            deck.hingeRetryAt = now + ASSEMBLE_RETRY_TICKS
            return
        }
        val bounds = gathered.boundingBox() ?: return
        val pivotState = level.getBlockState(pivot)
        // A plot slot can be recycled in the same tick. Sable writes to its new holder directly,
        // but reads through ServerLevel can still hit the previous occupant in vanilla's four-slot cache.
        clearPlotCache(level)
        val assembled = RollerSubLevelScope.around {
            runCatching { SubLevelAssemblyHelper.assembleBlocks(level, pivot, blocks, bounds) }
        }
        val sub = assembled.getOrElse { error ->
            CreateWaterparked.LOGGER.error("[roller hinge] assembly failed at {}", deck.blockPos, error)
            deck.hingeRetryAt = now + ASSEMBLE_RETRY_TICKS
            return
        }
        deck.hingeRetryAt = 0L
        CreateWaterparked.LOGGER.debug(
            "[roller hinge diag] assembled {} blocks={} pivot={} anchor={} plotCenter={}",
            deck.blockPos, blocks.size, pivot, pivot, sub.plot.centerBlock
        )
        diagPivotCell(level, "after", pivot)
        // assembleBlocks maps its anchor (the clicked segment) to the centre. The new copies do not
        // yet carry a run UUID, so only these exact cells, not the reload lookup, can be claimed.
        val plotPivot = sub.plot.centerBlock
        val chain = plotChain(run, plotPivot, pivot)
        val plotController = chain.first()
        val members = claimPlot(level, sub, deck, chain, pivot, pivotState, pivotIndex) ?: return
        members.forEachIndexed { index, member ->
            member.clearKineticInformation()
            member.setDeck(plotController, index, chain.size)
        }
        val plotDeck = members.first()
        plotDeck.setHingeAssembly(sub.uniqueId.toString(), facing, pivotIndex, pivot, side, deck.hingeOwned)
        (sub as? RollerSubLevel)?.setRun(plotController, plotPivot, side, facing, pivotIndex, chain)
        val tag = sub.userDataTag ?: CompoundTag()
        tag.put(RECORD, recordOf(sub, plotDeck, pivot, installed = true))
        sub.userDataTag = tag
        holdAtOnce(sub, pivot, face, facing, 0f)
        sub.initializeWorldBounds()
        CreateWaterparked.LOGGER.debug(
            "[roller hinge] assembled {} blocks about {} side {} shaft {}",
            blocks.size, pivot, side.serializedName, pivot.relative(face)
        )
    }

    // Claim only the members held by this plot. Matching coordinates alone can identify
    // a retired plot with exactly the same shape as the new one.
    internal fun claimPlot(
        level: ServerLevel, sub: ServerSubLevel, source: RollerConveyorBlockEntity, chain: List<BlockPos>,
        pivot: BlockPos, pivotState: BlockState, pivotIndex: Int
    ): List<RollerConveyorBlockEntity>? {
        val members = chain.mapNotNull { pos ->
            val chunk = sub.plot.getChunk(sub.plot.toLocal(ChunkPos(pos))) ?: return@mapNotNull null
            val member = chunk.getBlockEntity(pos) as? RollerConveyorBlockEntity ?: return@mapNotNull null
            member.takeIf { !it.isRemoved && level.getBlockEntity(pos) === it }
        }
        if (members.size == chain.size &&
            placeWorldShaft(level, pivot, RollerConveyorBlock.rotationAxisOf(pivotState), sub.uniqueId)
        ) return members

        val facing = pivotState.getValue(RollerConveyorBlock.HORIZONTAL_FACING)
        val row = layDownWorld(level, facing, pivotIndex, chain.size, pivot, sub.uniqueId) ?: run {
            CreateWaterparked.LOGGER.error("[roller hinge] incomplete assembly at {}, retaining plot {}", pivot, sub.uniqueId)
            return null
        }
        val restored = row.controller
        if (restored != null) {
            restored.loadWithComponents(source.saveWithFullMetadata(level.registryAccess()), level.registryAccess())
            level.setBlockAndUpdate(pivot, pivotState)
            restored.notifyUpdate()
            // Assembly removed the original controller. Throttle its live replacement.
            restored.hingeRetryAt = level.gameTime + ASSEMBLE_RETRY_TICKS
        } else {
            source.releaseInventory()?.dropAt(level, row.dropAt)
        }
        releaseSub(level, sub)
        CreateWaterparked.LOGGER.warn("[roller hinge] rejected incomplete assembly at {}, restored the run", pivot)
        return null
    }

    // the run's plot cells in travel order, counted from the pivot the world shaft stands at
    internal fun plotChain(run: List<BlockPos>, center: BlockPos, pivot: BlockPos): List<BlockPos> =
        run.map { center.offset(it.subtract(pivot)) }

    // the world pivot cell gets the shaft that drives the run, placed without a sound or a particle
    private fun placeWorldShaft(level: ServerLevel, pos: BlockPos, axis: Direction.Axis, runId: UUID): Boolean {
        val state = ModBlocks.ROLLER_HINGE_SHAFT.defaultBlockState().setValue(BlockStateProperties.AXIS, axis)
        if (!level.setBlockAndUpdate(pos, state)) return false
        val shaft = level.getBlockEntity(pos) as? RollerWorldShaftBlockEntity ?: return false
        shaft.runId = runId
        shaft.notifyUpdate()
        return true
    }

    // the run goes home at most once at a time, whatever took its shaft away
    private fun closeRunGuarded(level: ServerLevel, sub: ServerSubLevel, shaft: BlockPos? = null): Boolean {
        if (disassembling) return false
        disassembling = true
        return try {
            closeRun(level, sub, shaft)
        } finally {
            disassembling = false
        }
    }

    private fun closeRun(level: ServerLevel, sub: ServerSubLevel, shaft: BlockPos?): Boolean {
        if (sub.isRemoved) return false
        val tag = sub.userDataTag ?: CompoundTag()
        val record = tag.getCompound(RECORD)
        val recorded = NbtUtils.readBlockPos(record, "Controller").orElse(null)
        val deck = recorded?.let { plotDeckOf(level, sub, it) } ?: hingedDeckInPlot(level, sub)
        val saved = NbtUtils.readBlockPos(record, "WorldPivot").orElse(null)
        if (shaft != null && !matchesShaft(shaft, saved, deck)) return false
        val worldPivot = deck?.hingeWorldPivot ?: saved ?: return false
        val facing = deck?.hingeFacing ?: RollerHinge.savedFacing(record.getString("Facing")) ?: return false
        val pivotIndex = deck?.hingeIndex ?: record.getInt("Index")
        val length = deck?.deckLength ?: record.getInt("Length")
        // A damaged record must not turn into an unbounded placement or touch an unrelated plot.
        if (facing.axis.isVertical || length !in 1..256 || pivotIndex !in 0 until length || plotCoordinate(level, worldPivot)) {
            return false
        }
        // Missing chunks and stale actor links do not prove that the deck has no inventory.
        val unresolved = deck == null && (
            (recorded != null && sub.plot.contains(recorded.x.toDouble(), recorded.z.toDouble()) && !level.isLoaded(recorded)) ||
                sub.plot.blockEntityActors.any { it is RollerConveyorBlockEntity && it.isController && !it.isRemoved }
            )
        val row = if (unresolved) null else layDownWorld(level, facing, pivotIndex, length, worldPivot, sub.uniqueId)
        if (row == null) {
            // No cell has changed. Keep the plot and cargo, even across a world reload.
            if (!record.getBoolean(RETURN_PENDING)) {
                record.putBoolean(RETURN_PENDING, true)
                tag.put(RECORD, record)
                sub.userDataTag = tag
            }
            parkRun(sub, facing)
            val container = SubLevelContainer.getContainer(level) as? ServerSubLevelContainer ?: return false
            RollerLegacyAdoption.retry(container, sub.uniqueId)
            return false
        }
        val target = row.controller
        if (deck != null && target != null) {
            target.loadWithComponents(deck.saveWithFullMetadata(level.registryAccess()), level.registryAccess())
            target.setHinge(RollerHinge.Side.NONE, null, false)
            target.clearHingeAssembly()
            target.healChain()
        } else {
            deck?.releaseInventory()?.dropAt(level, row.dropAt)
        }
        tag.remove(RECORD)
        sub.userDataTag = tag
        forgetRun(sub)
        releaseSub(level, sub)
        CreateWaterparked.LOGGER.debug("[roller hinge] run {} laid back down at {}", sub.uniqueId, worldPivot)
        return true
    }

    // A blocked return no longer has a driving shaft. Hold the current pose until space opens.
    private fun parkRun(sub: ServerSubLevel, facing: Direction) {
        val run = runs.getOrPut(sub.uniqueId) { Run() }
        if (run.returning) return
        run.returning = true
        run.locked = true
        run.fallback = false
        forgetBearing(run)
        val pivot = Vector3d(sub.logicalPose().position())
        val axis = axisOf(facing)
        run.axis = axis
        run.pivot = pivot
        run.angle = 0f
        captureBase(sub, pivot, axis, 0f, run)
        pinRun(sub)
    }

    @JvmStatic
    fun dismantleRun(level: Level, pos: BlockPos): Boolean {
        if (level !is ServerLevel || disassembling || !level.isLoaded(pos)) return false
        return dismantleRun(level, pos, runOfShaft(level, pos) ?: return false)
    }

    internal fun dismantleRun(level: ServerLevel, pos: BlockPos, id: UUID): Boolean {
        if (disassembling) return false
        val sub = SubLevelContainer.getContainer(level)?.getSubLevel(id) as? ServerSubLevel
            ?: return false
        return closeRunGuarded(level, sub, pos)
    }

    // a run assembled before the world shaft existed gets one, once its pivot is back inside its plot
    @JvmStatic
    fun adoptLegacyRun(level: ServerLevel, sub: ServerSubLevel): Boolean =
        checkLegacyRun(level, sub) == Adoption.ADOPTED

    internal fun checkLegacyRun(level: ServerLevel, sub: ServerSubLevel): Adoption {
        if (sub.isRemoved) return Adoption.SKIP
        val tag = sub.userDataTag ?: return Adoption.SKIP
        val record = tag.getCompound(RECORD)
        if (record.isEmpty) return Adoption.SKIP
        val installed = record.getBoolean(WORLD_SHAFT)
        if (installed && record.getString("UUID") != sub.uniqueId.toString()) return Adoption.SKIP
        if (record.getBoolean(RETURN_PENDING)) {
            return if (closeRunGuarded(level, sub)) Adoption.ADOPTED else Adoption.RETRY
        }
        val worldPivot = NbtUtils.readBlockPos(record, "WorldPivot").orElse(null) ?: return Adoption.SKIP
        if (level.isOutsideBuildHeight(worldPivot) || plotCoordinate(level, worldPivot)) return Adoption.SKIP
        if (!level.isLoaded(worldPivot)) return Adoption.RETRY
        val worldState = level.getBlockState(worldPivot)
        val shaft = if (worldState.block is RollerWorldShaftBlock) {
            val existing = level.getBlockEntity(worldPivot) as? RollerWorldShaftBlockEntity ?: return Adoption.SKIP
            if (existing.runId != null) return Adoption.SKIP
            existing
        } else null
        // The shaft may have been broken while its plot was unloaded. Require the live plot
        // controller to confirm the saved world position before restoring a run or relinking a shaft.
        if (installed) {
            val controller = NbtUtils.readBlockPos(record, "Controller").orElse(null) ?: return Adoption.SKIP
            if (level.isOutsideBuildHeight(controller) ||
                !sub.plot.contains(controller.x.toDouble(), controller.z.toDouble())
            ) return Adoption.SKIP
            if (!level.isLoaded(controller)) return Adoption.RETRY
            val deck = plotDeckOf(level, sub, controller) ?: return Adoption.SKIP
            if (deck.hingeWorldPivot != worldPivot) return Adoption.SKIP
            if (shaft == null) return if (closeRunGuarded(level, sub)) Adoption.ADOPTED else Adoption.RETRY
        }
        if (shaft != null) {
            if (!installed && hingedDeckInPlot(level, sub) == null) return Adoption.SKIP
            shaft.runId = sub.uniqueId
            shaft.notifyUpdate()
            return Adoption.ADOPTED
        }
        if (worldState.block !is RollerConveyorBlock) return Adoption.SKIP
        val plotPivot = NbtUtils.readBlockPos(record, "Pivot").orElse(null) ?: return Adoption.SKIP
        val facing = RollerHinge.savedFacing(record.getString("Facing")) ?: return Adoption.SKIP
        if (worldState.getValue(RollerConveyorBlock.HORIZONTAL_FACING) != facing) return Adoption.SKIP
        if (!sub.plot.contains(plotPivot.x.toDouble(), plotPivot.z.toDouble()) || level.isOutsideBuildHeight(plotPivot)) return Adoption.SKIP
        if (!level.isLoaded(plotPivot)) return Adoption.RETRY
        val worldDeck = level.getBlockEntity(worldPivot) as? RollerConveyorBlockEntity ?: return Adoption.SKIP
        if (!level.getBlockState(plotPivot).canBeReplaced()) {
            CreateWaterparked.LOGGER.warn("[roller hinge] run {} cannot be adopted, its plot pivot cell {} is taken", sub.uniqueId, plotPivot)
            return Adoption.SKIP
        }
        val pivotTag = worldDeck.saveWithFullMetadata(level.registryAccess())
        if (!movePivotIntoPlot(level, sub, plotPivot, worldState, pivotTag)) return Adoption.SKIP
        worldDeck.releaseInventory()
        level.setBlockAndUpdate(worldPivot, Blocks.AIR.defaultBlockState())
        rechainPlot(level, sub, tag, record, plotPivot, worldPivot, facing)
        if (!placeWorldShaft(level, worldPivot, RollerConveyorBlock.rotationAxisOf(worldState), sub.uniqueId)) {
            CreateWaterparked.LOGGER.warn("[roller hinge] adopted run {} but its world shaft did not come up", sub.uniqueId)
            return Adoption.SKIP
        }
        CreateWaterparked.LOGGER.debug("[roller hinge] adopted the run {} saved before the world shaft existed", sub.uniqueId)
        return Adoption.ADOPTED
    }

    // Only a live, matching pair can prove that this shaft was paid for. A neighboring
    // drive, a copied shaft or an old unverified record must never mint a new item.
    internal fun hasPaidShaft(level: ServerLevel, shaft: RollerWorldShaftBlockEntity): Boolean {
        val pos = shaft.blockPos
        if (shaft.isRemoved || shaft.level !== level || !level.isLoaded(pos) || level.getBlockEntity(pos) !== shaft) return false
        val id = shaft.runId ?: return false
        val sub = SubLevelContainer.getContainer(level)?.getSubLevel(id) as? ServerSubLevel ?: return false
        val record = sub.userDataTag?.getCompound(RECORD) ?: return false
        if (sub.isRemoved || !record.getBoolean(WORLD_SHAFT) || record.getBoolean(RETURN_PENDING) ||
            record.getString("UUID") != id.toString() || NbtUtils.readBlockPos(record, "WorldPivot").orElse(null) != pos) return false
        val controller = NbtUtils.readBlockPos(record, "Controller").orElse(null) ?: return false
        val deck = plotDeckOf(level, sub, controller) ?: return false
        return deck.hingeOwned && deck.hingeWorldPivot == pos
    }

    // the pivot block and its data move into the plot cell the record points at, so the chain has no hole
    private fun movePivotIntoPlot(level: ServerLevel, sub: ServerSubLevel, plotPivot: BlockPos, state: BlockState, data: CompoundTag): Boolean {
        val plot = sub.plot
        val accessor = plot.embeddedLevelAccessor
        val local = plotPivot.subtract(plot.centerBlock)
        accessor.setBlock(local, state, 3, 512)
        val deck = accessor.getBlockEntity(local) as? RollerConveyorBlockEntity
        if (deck == null) {
            accessor.setBlock(local, Blocks.AIR.defaultBlockState(), 3, 512)
            CreateWaterparked.LOGGER.warn("[roller hinge] could not move the pivot of run {} into its plot", sub.uniqueId)
            return false
        }
        deck.loadWithComponents(data, level.registryAccess())
        return true
    }

    // the run is hung again from its pivot cell, now that the whole chain sits in the plot
    private fun rechainPlot(level: ServerLevel, sub: ServerSubLevel, tag: CompoundTag, record: CompoundTag,
                            plotPivot: BlockPos, worldPivot: BlockPos, facing: Direction) {
        RollerDeck.init(level, plotPivot)
        val chain = RollerDeck.segments(level, plotPivot, facing)
        val controller = chain.firstOrNull() ?: return
        val deck = level.getBlockEntity(controller) as? RollerConveyorBlockEntity ?: return
        val side = hingeMarker(level, deck)?.second ?: sideOf(record.getString("Side")) ?: deck.hingeSide
        val index = chain.indexOf(plotPivot)
        if (index < 0) return
        val angle = usableAngle(storedAngle(record), deck)
        if (!angle.isFinite()) return
        deck.clearKineticInformation()
        deck.setHingeAssembly(sub.uniqueId.toString(), facing, index, worldPivot, side, deck.hingeOwned, angle)
        record.putString("Side", side.serializedName)
        record.putInt("Index", index)
        record.put("Controller", NbtUtils.writeBlockPos(controller))
        record.putInt("Length", chain.size)
        tag.put(RECORD, record)
        sub.userDataTag = tag
        (sub as? RollerSubLevel)?.setRun(controller, plotPivot, side, facing, index, chain)
    }

    // the run a world shaft stands for: its own block entity first, the saved records second
    internal fun runOfShaft(level: ServerLevel, pos: BlockPos): UUID? {
        if (disassembling) return null
        val shaft = level.getBlockEntity(pos) as? RollerWorldShaftBlockEntity
        if (shaft?.runId != null) return shaft.runId
        val container = SubLevelContainer.getContainer(level) ?: return null
        for (raw in container.allSubLevels) {
            val sub = raw as? ServerSubLevel ?: continue
            val tag = sub.userDataTag ?: continue
            val record = tag.getCompound(RECORD)
            if (record.isEmpty) continue
            if (NbtUtils.readBlockPos(record, "WorldPivot").orElse(null) == pos) return sub.uniqueId
        }
        return null
    }

    // the world shaft owns the clock of its run, so the run's tick path takes the speed it is handed
    @JvmStatic
    @JvmOverloads
    fun driveFromShaft(
        level: ServerLevel, sub: ServerSubLevel, rpm: Float, shaft: RollerWorldShaftBlockEntity? = null
    ) {
        val tag = sub.userDataTag ?: CompoundTag()
        drive(level, sub, tag, tag.getCompound(RECORD), rpm, shaft)
        if (!CreateWaterparked.LOGGER.isDebugEnabled || level.gameTime % SHAFT_LOG_TICKS != 0L) return
        val record = sub.userDataTag?.getCompound(RECORD) ?: CompoundTag()
        CreateWaterparked.LOGGER.debug(
            "[roller hinge diag] shaft rpm={} angle={} segments={} pose={}",
            rpm, record.getFloat("Angle"), segmentsOf(sub, record), sub.logicalPose().position()
        )
    }

    // a claimed run counts its own chain, a reloaded one counts the length its record kept
    private fun segmentsOf(sub: ServerSubLevel, record: CompoundTag): Int =
        (sub as? RollerSubLevel)?.takeIf { it.claimed }?.length ?: record.getInt("Length")

    private fun drive(
        level: ServerLevel, sub: ServerSubLevel, tag: CompoundTag, record: CompoundTag,
        rpm: Float, shaft: RollerWorldShaftBlockEntity?
    ) {
        val existing = runs[sub.uniqueId]
        if (existing?.returning == true || record.getBoolean(RETURN_PENDING)) return
        var rec = record
        val live = (sub as? RollerSubLevel)?.takeIf { it.claimed }
        val recorded = live?.controller ?: NbtUtils.readBlockPos(rec, "Controller").orElse(null)
        var deck = recorded?.let { plotDeckOf(level, sub, it) }
        // the scan is the last resort, so it only runs on the same slow cadence as the record refill
        if (deck == null && level.gameTime % RECORD_SCAN_TICKS == 0L) deck = hingedDeckInPlot(level, sub)
        var worldPivot = NbtUtils.readBlockPos(rec, "WorldPivot").orElse(null)
        if (shaft != null && (shaft.isRemoved || shaft.level !== level || shaft.runId != sub.uniqueId ||
                !matchesShaft(shaft.blockPos, worldPivot, deck))) return
        val run = existing ?: Run().also { runs[sub.uniqueId] = it }
        var facing = live?.facing ?: RollerHinge.savedFacing(rec.getString("Facing"))
        var side: RollerHinge.Side? = live?.side ?: sideOf(rec.getString("Side"))
        if (CreateWaterparked.LOGGER.isDebugEnabled) {
            val handleOk = RigidBodyHandle.of(sub)?.isValid() == true
            val physics = SubLevelPhysicsSystem.get(level) != null
            diagEntry(sub, run, rec, recorded, worldPivot, facing, side, deck, handleOk, physics)
        }
        if (deck != null && deck.hingeSide == RollerHinge.Side.NONE) restoreHinge(level, deck)
        if (deck != null && (recorded != deck.blockPos || worldPivot == null || facing == null ||
                side == null || side == RollerHinge.Side.NONE || rec.getInt("Length") != deck.deckLength ||
                !rec.contains("Pivot"))) {
            val anchor = deck.hingeWorldPivot ?: worldPivot ?: return
            tag.put(RECORD, recordOf(sub, deck, anchor, installed = rec.getBoolean(WORLD_SHAFT)))
            sub.userDataTag = tag
            rec = tag.getCompound(RECORD)
            worldPivot = NbtUtils.readBlockPos(rec, "WorldPivot").orElse(null)
            facing = RollerHinge.savedFacing(rec.getString("Facing"))
            side = sideOf(rec.getString("Side"))
            CreateWaterparked.LOGGER.warn("[roller hinge] rebuilt the record of {} from its plot deck", sub.uniqueId)
        }
        if (worldPivot == null || facing == null || side == null) {
            report(run, sub, "has no hinge geometry, record {}", rec)
            return
        }
        val previousAngle = storedAngle(rec)
        val startAngle = usableAngle(previousAngle, deck)
        if (!startAngle.isFinite()) return
        if (deck != null) {
            run.healTicks++
            if (run.healTicks >= HEAL_TICKS) {
                run.healTicks = 0
                deck.healChain()
            }
            if (deck.hingeSide == RollerHinge.Side.NONE) {
                // only a run whose record still points into the world can be laid back down
                if (!plotCoordinate(level, worldPivot)) {
                    closeRunGuarded(level, sub)
                    return
                }
                report(run, sub, "is assembled but shows no hinge marker and no world anchor")
                // the run cannot go home, but it must never be left to fall on its own
                val anchoredPivot = run.pivot
                val anchoredAxis = run.axis
                // an unlocked run is already held by its own bearing, so only a locked one is pinned here
                if (run.locked && anchoredPivot != null && anchoredAxis != null) {
                    hold(sub, run, anchoredPivot, anchoredAxis, startAngle)
                }
                return
            }
        }
        val face = side.face(facing)
        if (face == null) {
            report(run, sub, "has no hinge side to turn about, record {}", rec)
            return
        }
        val speedChanged = deck != null && deck.getTheoreticalSpeed() != rpm
        deck?.setSpeed(rpm)
        val pivot = run.pivot ?: shaftCentre(worldPivot, face).also { run.pivot = it }
        val axis = run.axis ?: axisOf(facing).also { run.axis = it }
        if (run.basePos == null || run.baseRot == null) captureBase(sub, pivot, axis, startAngle, run)
        // a bearing the engine dropped is no bearing at all, so the latch is taken from the deck once more.
        // A run already fallen back is left alone, so no tick ever rebuilds a bearing the engine refuses.
        if (!run.locked && !run.fallback && !bearingHolds(run)) run.locked = true
        applyLatch(level, sub, deck, run)
        shaft?.setRunLatch(run.locked, run.fallback)
        var angle = run.angle
        var held = false
        if (run.locked || run.fallback) {
            // the shaft drives the angle, and only a locked run is pinned to the pose that angle gives it
            val limit = ModConfig.rollerHingeMaxAngleDegrees().toFloat()
            angle = startAngle + (rpm * DEGREES_PER_RPM_TICK * ANGLE_SIGN).toFloat()
            if (limit > 0f) angle = angle.coerceIn(-limit, limit)
            run.angle = angle
            held = run.locked && hold(sub, run, pivot, axis, angle)
        } else {
            // an unlocked run is read, never driven: its angle comes off the pose it holds and its belt off the
            // swing rate the physics gives its body, so nothing here sets a speed or adds to an angle
            angle = swungAngle(sub, run, axis)
            run.angle = angle
            // the belt this run carries is the swing of its own body, and the deck carries that number to
            // whoever asks, a client included
            deck?.setHingeSwing(measuredSwing(sub, axis, rec.getInt("Index")))
        }
        diag(level, run, sub, deck, rpm, angle, held)
        if (angle != previousAngle) {
            rec.putFloat("Angle", angle)
            tag.put(RECORD, rec)
            sub.userDataTag = tag
        }
        deck?.setHingeAngle(angle)
        deck?.tickPlotDeck(speedChanged)
    }

    // temporary: prints the block that owns a cell and its six neighbours
    private fun diagPivotCell(level: ServerLevel, stage: String, pivot: BlockPos) {
        if (!CreateWaterparked.LOGGER.isDebugEnabled || !level.isLoaded(pivot)) return
        val cells = Direction.values().joinToString(",") { side ->
            val pos = pivot.relative(side)
            val block = if (level.isLoaded(pos)) level.getBlockState(pos).block.toString() else "unloaded"
            side.serializedName + "=" + block
        }
        CreateWaterparked.LOGGER.debug(
            "[roller hinge diag] pivot {} {} holds={} neighbours={}",
            stage, pivot, level.getBlockState(pivot).block, cells
        )
    }

    internal fun plotCoordinate(level: ServerLevel, pos: BlockPos): Boolean {
        val container = SubLevelContainer.getContainer(level)
        if (container != null) return container.inBounds(ChunkPos(pos))
        return abs(pos.x) > PLOT_COORD_LIMIT || abs(pos.z) > PLOT_COORD_LIMIT
    }

    // the block state carries the hinge the player sees, so it is the source of truth for the side
    private fun hingeMarker(level: Level, deck: RollerConveyorBlockEntity): Triple<BlockPos, RollerHinge.Side, Int>? {
        // After assembly the marker lives on the plot, not on the world shaft. A tail pivot can
        // be much farther from the head than the old hinge limit.
        val span = deck.deckLength.coerceIn(1, ModConfig.rollerDeckMaxLength())
        return findRollerMarker(deck.blockPos, deck.deckFacing, span, deck.hingeIndex, level::isLoaded) { pos, offset ->
            val state = level.getBlockState(pos)
            if (state.block !is RollerConveyorBlock) return@findRollerMarker null
            val side = state.getValue(RollerConveyorBlock.HINGE)
            if (side != RollerHinge.Side.NONE) Triple(pos.immutable(), side, offset) else null
        }
    }

    // a lay down that skipped an occupied pivot leaves its marker behind while the entity was cleared
    @JvmStatic
    fun restoreHinge(level: Level, deck: RollerConveyorBlockEntity) {
        val hit = hingeMarker(level, deck)
        if (deck.hingeSide != RollerHinge.Side.NONE) {
            if (hit == null) {
                CreateWaterparked.LOGGER.debug("[roller hinge diag] run {} is hinged in the entity without a block", deck.blockPos)
            }
            return
        }
        val found = hit?.first ?: return
        CreateWaterparked.LOGGER.debug("[roller hinge diag] run {} shows a hinge on its block, restoring it", deck.blockPos)
        deck.setHinge(hit.second, found, deck.hingeOwned)
        CreateWaterparked.LOGGER.info("[roller hinge] restored the hinge of the run at {} from its block", deck.blockPos)
    }

    // the pose the run was assembled at, recovered from the current pose and the angle it was saved with
    private fun captureBase(sub: ServerSubLevel, pivot: Vector3d, axis: Vector3d, angle: Float, run: Run) {
        val pose = sub.logicalPose()
        val inverse = Quaterniond().rotationAxis(Math.toRadians(-angle.toDouble()), axis.x, axis.y, axis.z)
        val offset = Vector3d(pose.position()).sub(pivot)
        inverse.transform(offset)
        run.basePos = Vector3d(pivot).add(offset)
        run.baseRot = inverse.mul(pose.orientation(), Quaterniond())
        run.baseCom = comOf(sub)
    }

    private fun comOf(sub: ServerSubLevel): Vector3d? =
        runCatching { sub.massTracker.centerOfMass }.getOrNull()?.let { Vector3d(it) }

    private data class RestoredRow(val controller: RollerConveyorBlockEntity?, val dropAt: BlockPos)

    // Probe the whole footprint before changing anything. A blocked cell keeps its occupant.
    private fun layDownWorld(
        level: ServerLevel,
        facing: Direction,
        pivotIndex: Int,
        length: Int,
        worldPivot: BlockPos,
        owner: UUID
    ): RestoredRow? {
        val cells = List(length) { worldPivot.relative(facing, it - pivotIndex) }
        if (cells.any { !level.isLoaded(it) || plotCoordinate(level, it) }) return null
        val shaft = level.getBlockEntity(worldPivot) as? RollerWorldShaftBlockEntity
        val ownsShaft = shaft?.runId == owner
        fun clear(pos: BlockPos): Boolean {
            val state = level.getBlockState(pos)
            return state.isAir || state.`is`(Blocks.WATER)
        }
        // Prefer open space above the row. Newly placed rollers only occupy its lower 3/16.
        val dropAt = cells.asSequence().map { it.above() }.firstOrNull { level.isLoaded(it) && clear(it) }
            ?: cells.firstOrNull { clear(it) || (it == worldPivot && ownsShaft) }
            ?: return null
        if (ownsShaft) level.setBlockAndUpdate(worldPivot, Blocks.AIR.defaultBlockState())

        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
            .setValue(RollerConveyorBlock.HORIZONTAL_FACING, facing)
        var blocked = 0
        for (pos in cells) {
            if (!clear(pos)) {
                blocked++
                continue
            }
            val wet = level.getFluidState(pos).isSource
            if (!level.setBlockAndUpdate(pos, state.setValue(BlockStateProperties.WATERLOGGED, wet))) blocked++
        }
        // A complete row can still have merged with a neighbouring conveyor. Never overwrite its cargo.
        val controller = if (blocked != 0) null else (level.getBlockEntity(cells.first()) as? RollerConveyorBlockEntity)
            ?.takeIf { it.isController && it.deckLength == length && it.deckFacing == facing &&
                it.hingeSide == RollerHinge.Side.NONE && it.inventory?.hasCargo() == false }
        repeat(blocked) { Block.dropResources(state, level, dropAt) }
        return RestoredRow(controller, dropAt)
    }

    private fun releaseSub(level: ServerLevel, sub: ServerSubLevel) {
        val container = SubLevelContainer.getContainer(level) ?: return
        if (container.getSubLevel(sub.uniqueId) == null) return
        sub.plot.kickAllEntities()
        container.removeSubLevel(sub, SubLevelRemovalReason.REMOVED)
        clearPlotCache(level)
    }

    private fun clearPlotCache(level: ServerLevel) {
        (level.chunkSource as ServerChunkCacheInvoker).`waterparked$clearChunkCache`()
    }

    // A saved controller is an absolute plot cell. Only this run's controller can answer a shaft click.
    private fun plotDeckOf(level: ServerLevel, sub: ServerSubLevel, plotController: BlockPos): RollerConveyorBlockEntity? {
        if (!sub.plot.contains(plotController.x.toDouble(), plotController.z.toDouble()) || !level.isLoaded(plotController)) return null
        val deck = level.getBlockEntity(plotController) as? RollerConveyorBlockEntity ?: return null
        return deck.takeIf { it.isController && it.hingeSub.equals(sub.uniqueId.toString(), ignoreCase = true) }
    }

    private fun shaftCentre(worldPivot: BlockPos, face: Direction): Vector3d {
        val centre = Vec3.atCenterOf(worldPivot).add(Vec3.atLowerCornerOf(face.normal))
        return Vector3d(centre.x, centre.y, centre.z)
    }

    private fun axisOf(facing: Direction): Vector3d =
        if (facing.axis == Direction.Axis.X) Vector3d(0.0, 0.0, 1.0) else Vector3d(1.0, 0.0, 0.0)

    // A damaged tag must never pass NaN or infinity to the pose math. The controller
    // stores the same angle separately and can supply it when its record is corrupt.
    private fun storedAngle(record: CompoundTag): Float =
        (record.get("Angle") as? NumericTag)?.asFloat ?: Float.NaN

    private fun usableAngle(angle: Float, deck: RollerConveyorBlockEntity?): Float =
        if (deck != null && !angle.isFinite()) deck.hingeAngle else angle

    private fun sideOf(name: String): RollerHinge.Side? =
        RollerHinge.Side.entries.firstOrNull { it.serializedName == name }
            ?: RollerHinge.Side.entries.firstOrNull { it.serializedName.equals(name, ignoreCase = true) }
}
