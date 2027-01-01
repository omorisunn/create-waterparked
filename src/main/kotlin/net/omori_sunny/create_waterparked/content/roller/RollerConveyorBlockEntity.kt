package net.omori_sunny.create_waterparked.content.roller

import com.simibubi.create.api.stress.BlockStressValues
import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import com.simibubi.create.content.kinetics.belt.behaviour.DirectBeltInputBehaviour
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour
import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour.TransportedResult
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import com.simibubi.create.foundation.blockEntity.behaviour.BlockEntityBehaviour
import com.simibubi.create.foundation.blockEntity.behaviour.inventory.VersionedInventoryTrackerBehaviour
import dev.ryanhcode.sable.api.block.BlockEntitySubLevelActor
import dev.ryanhcode.sable.Sable
import dev.ryanhcode.sable.api.physics.handle.RigidBodyHandle
import dev.ryanhcode.sable.companion.math.Pose3d
import dev.ryanhcode.sable.sublevel.ServerSubLevel
import net.createmod.catnip.math.VecHelper
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.HolderLookup
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.nbt.CompoundTag
import net.minecraft.nbt.NbtUtils
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.MoverType
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.level.block.entity.BlockEntityType
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.capabilities.Capabilities
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent
import net.neoforged.neoforge.items.IItemHandler
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.config.ModConfig
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.registry.ModBlockEntities
import java.util.WeakHashMap
import java.util.function.Function
import kotlin.math.abs
import kotlin.math.min

// the deck owns its segments, its loads and its passengers, with no Create belt behind it
class RollerConveyorBlockEntity(type: BlockEntityType<*>, pos: BlockPos, state: BlockState) :
    KineticBlockEntity(type, pos, state), BlockEntitySubLevelActor {

    var deckLength: Int = 0
    var index: Int = 0
    var hingeSide: RollerHinge.Side = RollerHinge.Side.NONE
        private set
    var hingePivot: BlockPos? = null
        private set
    var hingeOwned: Boolean = false
        private set
    var hingeSub: String = ""
        private set
    var hingeAngle: Float = 0f
        private set
    var hingeFacing: Direction? = null
        private set
    var hingeIndex: Int = 0
        private set
    var hingeWorldPivot: BlockPos? = null
        private set
    var hingeGravity: Boolean = false
        private set
    // the run's hinge latch: a locked run follows its shaft, an unlocked one is left free
    var hingeLocked: Boolean = true
        private set
    // an unlocked run the engine would not give a bearing to stays on its angle drive alone
    var hingeFallback: Boolean = false
        private set
    private var syncedAngle = 0f
    private var syncedGravity = false
    // the swing the run's own body was measured with, in blocks per tick, and the last keyframe it sent
    var swingSpeed: Float = 0f
        private set
    // Transient like the assembly attempt itself. A removed deck cannot delay a
    // replacement at the same coordinates, including one in another dimension.
    internal var hingeRetryAt = 0L
    private var lastRunSync = -1L
    private var controller: BlockPos? = null
    // A stored tail can outlive its head if the run changed while this chunk was absent.
    private var checkSavedController = false
    private var itemHandler: ItemHandlerRollerSegment? = null
    // Inspect an existing load list without creating one. Automation still uses
    // inventory, which resolves the owning controller and allocates on demand.
    internal var deckInventory: RollerDeckInventory? = null
        private set
    // Unloaded or parked plot controllers may not tick. Do not keep departed entities alive.
    private var passengers: WeakHashMap<Entity, DeckPassenger>? = null
    private var lastPassengerSweep = Long.MIN_VALUE
    internal val trackedPassengerCount: Int get() = passengers?.size ?: 0

    val deckFacing: Direction get() = blockState.getValue(RollerConveyorBlock.HORIZONTAL_FACING)

    val isController: Boolean get() = controller == null || controller == worldPosition

    // Every segment uses one signed speed relative to the run, never the segment's own kinetic state.
    val movementFacing: Direction get() = if (directionAwareTravelSpeed < 0f) deckFacing.opposite else deckFacing

    val travelSpeed: Float get() = runDeckSpeed() * 480f
    val deckMovementSpeed: Float get() = runDeckSpeed()
    val directionAwareTravelSpeed: Float get() = runDeckSpeed()

    // Rendering needs the drive and shared rider scan even on a row without cargo.
    internal fun deckController(): RollerConveyorBlockEntity? =
        if (isController) this else controllerBE()?.takeIf { it.isController }

    val inventory: RollerDeckInventory?
        get() {
            if (!isController) return deckController()?.inventory
            if (deckInventory == null) deckInventory = RollerDeckInventory(this)
            return deckInventory
        }

    // Keep the idle motor out of Create's kinetic network.
    fun kineticSpeed(): Float = super.getSpeed()

    // the run drags whoever stands on it the way its own loads travel, so only the magnitude is needed
    fun carriedMovementSpeed(): Float = abs(runDeckSpeed())

    // a run is an assembled hinge once its controller carries the sub-level link
    fun hingeAssembled(): Boolean = (controllerBE() ?: this).hingeSub.isNotEmpty()

    // the speed the run is hooked up to right now, before sable moves it out of the network
    fun networkSpeed(): Float = super.getSpeed()

    // a run whose latch is open and whose bearing really holds it: the two flags its controller keeps. Only an
    // assembled run can hang on a bearing, so one still in the world keeps reading its shaft whatever the latch.
    fun hingeUnlocked(): Boolean {
        val head = controllerBE() ?: this
        if (!head.hingeAssembled()) return false
        return !head.hingeLocked && !head.hingeFallback
    }

    // the run's deck speed is the one its controller holds, and a run with no incoming speed stays still —
    // unless it is unlocked, whose belt comes from its own swing and not from the shaft
    fun runDeckSpeed(): Float {
        val head = if (isController) this else controllerBE() ?: this
        val assembled = head.hingeSub.isNotEmpty()
        if (assembled && !head.hingeLocked && !head.hingeFallback)
            return RollerMotion.alongRun(head.deckFacing, head.swingSpeed)
        return RollerMotion.shaftSpeed(head.deckFacing, head.kineticSpeed(), assembled, head.isVirtual)
    }

    // the travel direction of the run is the controller's as well
    fun runTravelSpeed(): Float = runDeckSpeed()

    // a hinged run reads as level inside the tilt band its latch already uses, so gravity only pulls outside it
    fun hingeOffLevel(): Boolean {
        val head = controllerBE() ?: this
        return head.hingeAssembled() && abs(head.hingeAngle) > HINGE_TILT_EXIT
    }

    // a hinged run whose shaft stands still moves nothing but what gravity takes, on the bare speed
    fun gravityOnly(): Boolean = hingeAssembled() && runDeckSpeed() == 0f

    // gravity takes the loads over past the enter angle and only hands them back below the exit angle
    fun hingeTilted(): Boolean {
        val head = controllerBE() ?: this
        if (head.hingeSub.isEmpty()) return false
        if (head.hingeGravity) {
            if (abs(head.hingeAngle) <= HINGE_TILT_EXIT) {
                head.hingeGravity = false
                head.syncHingeState()
            }
        } else if (abs(head.hingeAngle) >= HINGE_TILT_ENTER) {
            head.hingeGravity = true
            head.syncHingeState()
        }
        return head.hingeGravity
    }

    internal fun driveControlsDirection(): Boolean {
        val head = if (isController) this else controllerBE() ?: this
        return head.hingeSub.isNotEmpty() || head.kineticSpeed() != 0f
    }

    fun loadBeltSpeed(carried: Float, sliding: Boolean): Float =
        RollerMotion.beltSpeed(runDeckSpeed(), driveControlsDirection(), carried, sliding)

    // the same speed with whatever a slope has added, so the rollers and the transport read one source
    fun loadTravelSpeed(carried: Float, sliding: Boolean): Float =
        loadBeltSpeed(carried, sliding) + (if (sliding) carried else 0f)

    // the speed a load on the deck sees, without any slope term
    fun itemTravelSpeed(landing: Float): Float =
        loadBeltSpeed(if (landing == RollerMomentum.NO_LANDING) 0f else landing, false)

    fun controllerPosition(): BlockPos? = controller

    fun positionForOffset(offset: Int): BlockPos {
        val step = deckFacing.normal
        return worldPosition.offset(offset * step.x, 0, offset * step.z)
    }

    fun vectorForOffset(offset: Float): Vec3 {
        val step = deckFacing.normal
        return VecHelper.getCenterOf(worldPosition)
            .add(Vec3.atLowerCornerOf(step).scale((offset - .5f).toDouble()))
    }

    // the run tells every segment where it sits, and a reshaped run re-anchors its kinetics
    fun setDeck(controllerPos: BlockPos, segmentIndex: Int, length: Int) {
        if (controller == controllerPos && index == segmentIndex && deckLength == length) return
        passengers = null
        controller = controllerPos
        index = segmentIndex
        deckLength = length
        invalidateRenderBoundingBox()
        hingeRetryAt = 0L
        invalidateItemHandler()
        attachKinetics()
        setChanged()
        sendData()
    }

    // a rebuilt run lets go of its loads, and the shaft it turns about belongs to its controller
    fun setHinge(side: RollerHinge.Side, pivot: BlockPos?, owned: Boolean) {
        hingeRetryAt = 0L
        hingeSide = side
        hingePivot = pivot
        hingeOwned = owned
        hingeGravity = false
        alignSync()
        setChanged()
        sendData()
    }

    // the player flips the run's latch: the driver builds or drops the bearing on its next tick
    fun setHingeLocked(locked: Boolean) {
        if (hingeLocked == locked) return
        hingeLocked = locked
        hingeFallback = false
        setChanged()
        sendData()
    }

    // an unlocked run the engine would not hold reads as a fallback, and only a real move is ever sent
    fun setHingeFallback(fallback: Boolean) {
        if (hingeFallback == fallback) return
        hingeFallback = fallback
        setChanged()
        sendData()
    }

    // the swing the run's body was measured with, written by the driver every tick and carried out on the
    // next sync, so both sides read the very same number
    fun setHingeSwing(swing: Float) {
        swingSpeed = swing
    }

    // the run tells its clients about a change at once, and otherwise waits for the next keyframe. A load that
    // only moved is never dragged across the wire on its own.
    fun syncRun(force: Boolean) {
        val world = level ?: return
        if (world.isClientSide) return
        if (!isController) return
        val now = world.gameTime
        if (!force && now - lastRunSync < ModConfig.rollerDeckSyncIntervalTicks()) return
        lastRunSync = now
        sendData()
    }

    // the assembled run keeps its sub-level link, its swing angle and where it lands again
    fun setHingeAssembly(sub: String, facing: Direction, pivotIndex: Int, worldPivot: BlockPos,
                         side: RollerHinge.Side, owned: Boolean, angle: Float = 0f) {
        hingeSide = side
        hingeOwned = owned
        hingePivot = positionForOffset(pivotIndex)
        hingeSub = sub
        hingeGravity = false
        hingeFacing = facing
        hingeIndex = pivotIndex
        hingeWorldPivot = worldPivot
        hingeAngle = angle
        if (abs(angle) <= HINGE_TILT_EXIT) inventory?.clearSlopeSpeeds()
        alignSync()
        setChanged()
        sendData()
    }

    // a run that comes back level drops the slope speed its loads gathered, in the very tick it comes level
    fun setHingeAngle(angle: Float) {
        if (hingeAngle == angle) return
        hingeAngle = angle
        if (abs(angle) <= HINGE_TILT_EXIT) inventory?.clearSlopeSpeeds()
        setChanged()
        syncHingeState()
    }

    // the bookkeeping follows the state, so the next move of it is always sent
    private fun alignSync() {
        syncedAngle = hingeAngle
        syncedGravity = hingeGravity
    }

    // traffic only when the mode flips or the angle moves past the sync step
    private fun syncHingeState() {
        if (level?.isClientSide != false) return
        if (!isController) return
        if (hingeGravity == syncedGravity && abs(hingeAngle - syncedAngle) < SYNC_ANGLE_DEGREES) return
        alignSync()
        syncRun(false)
    }

    // a run taken out of its hinge comes level, so its loads drop the slope speed they gathered
    fun clearHingeAssembly() {
        hingeSub = ""
        hingeGravity = false
        hingeFacing = null
        hingeIndex = 0
        hingeWorldPivot = null
        hingeAngle = 0f
        inventory?.clearSlopeSpeeds()
        alignSync()
        setChanged()
        sendData()
    }

    // a run moved into a plot keeps a world coordinate controller link, so it re-anchors its own chain
    fun healChain() {
        val world = level ?: return
        if (world.isClientSide) return
        if (isController) {
            if (deckLength < 2) return
            val next = positionForOffset(1)
            if (!world.isLoaded(next)) return
            val segment = world.getBlockEntity(next) as? RollerConveyorBlockEntity
            if (segment?.controllerPosition() == worldPosition && segment.index == 1) return
        } else {
            val head = controller ?: return
            if (!world.isLoaded(head)) return
            val owner = world.getBlockEntity(head) as? RollerConveyorBlockEntity
            if (owner != null && belongsTo(owner)) {
                checkSavedController = false
                return
            }
        }
        RollerDeck.init(world, worldPosition)
    }

    fun releaseInventory(): RollerDeckInventory? {
        val released = deckInventory
        deckInventory = null
        invalidateItemHandler()
        return released
    }

    fun handler(): IItemHandler? {
        initializeItemHandler()
        return itemHandler
    }

    internal fun owns(candidate: RollerDeckInventory, offset: Int): Boolean =
        !isRemoved && isController && deckInventory === candidate && offset in 0 until deckLength

    fun invalidateItemHandler() {
        itemHandler?.revoke()
        itemHandler = null
        invalidateCapabilities()
    }

    override fun addBehaviours(behaviours: MutableList<BlockEntityBehaviour>) {
        behaviours.add(
            DirectBeltInputBehaviour(this)
                .onlyInsertWhen { canInsertFrom(it) }
                .setInsertionHandler { transported, side, simulate -> insertFromSide(transported, side, simulate) }
                .considerOccupiedWhen { isOccupied(it) }
        )
        behaviours.add(
            TransportedItemStackHandlerBehaviour(this) { maxDistance, processFunction ->
                applyToAllItems(maxDistance, processFunction)
            }.withStackPlacement { getWorldPositionOf(it) }
        )
        behaviours.add(VersionedInventoryTrackerBehaviour(this))
    }

    // the deck ticks its loads and then drags whoever stands on it, at the speed the run really carries
    override fun tick() {
        val world = level ?: return
        // A transferred controller has no local Create source for validateKinetics to check.
        if (!world.isClientSide && hingeSub.isNotEmpty()) return
        if (deckLength == 0) RollerDeck.init(world, worldPosition)
        super.tick()
        if (world.isClientSide) {
            // Local players take the signed step in their own move, never in a deck tick or render pass.
            mirrorTick()
            return
        }
        if (!isController) {
            // Check saved ownership once. If a chunk is missing, retry without loading it.
            if (checkSavedController && rollerMaintenanceDue(worldPosition, world.gameTime)) healChain()
            return
        }
        healChain()
        if (!isController || isRemoved) return
        RollerEntry.tick(world.gameTime)
        if (hingeSide != RollerHinge.Side.NONE) {
            RollerHingeTilt.tryAssemble(world, this)
            if (isRemoved) return // the shaft owns the transferred inventory now
        } else if (rollerMaintenanceDue(worldPosition, world.gameTime)) {
            RollerHingeTilt.restoreHinge(world, this)
        }
        deckInventory?.tick()
        carryPassengers()
    }

    // sable never ticks plot entities, so the hinge driver runs this side: a level idle run keeps still, a tilted one slides
    fun tickPlotDeck(speedChanged: Boolean) {
        val world = level ?: return
        if (deckLength == 0) RollerDeck.init(world, worldPosition)
        if (speedChanged || world.gameTime % HINGE_SYNC_TICKS == 0L) syncRun(true)
        grabLowerLane(world)
        // an unlocked run is carried by its own swing, so a still shaft never stops its loads
        if (parkedPlot()) {
            passengers = null
            return
        }
        // only a run that really sits in a sub-level is driven from here, so a world run keeps its own single path
        if (!RollerConveyorBlock.insideSubLevel(world, worldPosition)) return
        inventory?.tick()
        carryPassengers()
    }

    // Plot block entities may only be reached from the client tick or renderer.
    // Tick ownership and catch-up belong to the inventory shared by every segment.
    fun mirrorTick() {
        if (isController && level?.isClientSide == true && !isVirtual) deckInventory?.tick()
    }

    // the plot pose this run sits in, read once a tick: the sweep, the carry and the inventory all asked for it
    // separately before, and no caller can see it change inside one tick
    private var poseCacheTick = Long.MIN_VALUE
    private var poseCache: Pose3d? = null

    fun plotPose(): Pose3d? {
        val here = level ?: return null
        val now = here.gameTime
        if (poseCacheTick != now) {
            poseCacheTick = now
            poseCache = Sable.HELPER.getContaining(here, worldPosition)?.logicalPose()
        }
        return poseCache
    }

    // a load pressed against the deck from below sits in the cell beneath it, so the run reaches down for it
    private fun grabLowerLane(world: Level) {
        if (world.isClientSide || deckLength <= 0) return
        val pose = plotPose() ?: return
        val strip = RollerLowerLane.bounds(pose, worldPosition, deckFacing, deckLength)
        for (entity in world.getEntities(null, strip)) {
            val box = entity.boundingBox
            val foot = pose.transformPositionInverse(Vec3(entity.x, box.minY, entity.z))
            if (RollerDeckFace.at(foot.y - worldPosition.y) != RollerDeckFace.LOWER) continue
            val cell = positionForOffset(RollerLowerLane.offset(worldPosition, deckFacing, deckLength, foot))
            // On a tilt the world bounds of the strip include air. Test only the occupied cell.
            if (deckLength > 1 && !RollerLowerLane.bounds(pose, cell, deckFacing).intersects(box)) continue
            RollerConveyorBlock.takeIn(world, cell, entity, RollerDeckFace.LOWER)
        }
    }

    // the world shaft keeps the clock, so the plot side only pins the body back between physics substeps
    override fun `sable$physicsTick`(subLevel: ServerSubLevel, handle: RigidBodyHandle, timeStep: Double) {
        if (isRemoved || !isController || hingeSub.isEmpty()) return
        RollerHingeTilt.pinRun(subLevel, this)
    }

    // the whole run costs what its length costs, and only its controller reports that to the network
    override fun calculateStressApplied(): Float {
        if (!isController) return 0f
        return (BlockStressValues.getImpact(blockState.block) * deckLength).toFloat()
    }

    // Wrench rotations can change the heading without changing the deck membership.
    @Suppress("OVERRIDE_DEPRECATION", "DEPRECATION")
    override fun setBlockState(state: BlockState) {
        if (state !== blockState) invalidateRenderBoundingBox()
        super.setBlockState(state)
    }

    override fun createRenderBoundingBox(): AABB =
        if (isController) RollerRenderBounds.deck(worldPosition, deckFacing, deckLength)
        else super.createRenderBoundingBox()

    // Only the controller carries stress for the whole deck. Never load a missing segment for a tooltip.
    override fun addToGoggleTooltip(tooltip: MutableList<Component>, isPlayerSneaking: Boolean): Boolean {
        val head = if (isController) this else controller?.takeIf { level?.isLoaded(it) == true }
            ?.let { controllerBE() }?.takeIf { it.isController && !it.isRemoved }
        val source = head ?: this
        source.addDriveStats(tooltip, isPlayerSneaking)
        rollerGoggles(tooltip, source.kineticSpeed(), source.isOverStressed, source.deckLength,
            head?.takeIf { it.hingeSub.isNotEmpty() }?.hingeLocked, source.hingeFallback)
        if (showRemovalWarning(isPlayerSneaking)) rollerRemovalWarning(tooltip)
        return true
    }

    // Only the targeted controller can eject the whole row. Its client inventory is already synced.
    internal fun showRemovalWarning(sneaking: Boolean): Boolean =
        sneaking && !isRemoved && isController && deckLength > 1 && hingeSide == RollerHinge.Side.NONE &&
            hingeSub.isEmpty() && deckInventory?.hasCargo() == true

    private fun addDriveStats(tooltip: MutableList<Component>, sneaking: Boolean) =
        super.addToGoggleTooltip(tooltip, sneaking)

    // A physical conveyor may span several capped inventories. Only co-directed,
    // end-to-end segments carry the shaft across a controller boundary.
    internal fun joins(target: RollerConveyorBlockEntity, forward: Boolean): Boolean {
        if (deckLength <= 0 || target.deckLength <= 0 || deckFacing != target.deckFacing) return false
        if (controller == null || target.controller == null || controller == target.controller) return false
        if (forward) return target.index == 0 &&
            target.blockPos == worldPosition.relative(deckFacing, deckLength - index)
        return target.index == target.deckLength - 1 &&
            target.blockPos == worldPosition.relative(deckFacing.opposite, index + 1)
    }

    override fun propagateRotationTo(
        target: KineticBlockEntity,
        stateFrom: BlockState,
        stateTo: BlockState,
        diff: BlockPos,
        connectedViaAxes: Boolean,
        connectedViaCogs: Boolean
    ): Float {
        if (target !is RollerConveyorBlockEntity || connectedViaAxes) return 0f
        if (controller != null && controller == target.controller) return 1f
        return if (index == deckLength - 1 && joins(target, true) || index == 0 && joins(target, false)) 1f else 0f
    }

    override fun write(compound: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
        controller?.let { compound.put("Controller", NbtUtils.writeBlockPos(it)) }
        compound.putBoolean("IsController", isController)
        compound.putInt("Length", deckLength)
        compound.putInt("Index", index)
        if (isController) {
            val loads = deckInventory
            if (loads == null) compound.remove("Inventory")
            else compound.put("Inventory", loads.write(registries, clientPacket))
            compound.putString("Hinge", hingeSide.serializedName)
            hingePivot?.let { compound.put("HingePivot", NbtUtils.writeBlockPos(it)) }
            compound.putBoolean("HingeOwned", hingeOwned)
            compound.putString("HingeSub", hingeSub)
            compound.putFloat("HingeAngle", hingeAngle)
            hingeFacing?.let { compound.putString("HingeFacing", it.serializedName) }
            compound.putInt("HingePivotIndex", hingeIndex)
            hingeWorldPivot?.let { compound.put("HingeWorldPivot", NbtUtils.writeBlockPos(it)) }
            compound.putBoolean("HingeGravity", hingeGravity)
            compound.putBoolean("HingeLocked", hingeLocked)
            compound.putBoolean("HingeFallback", hingeFallback)
            compound.putFloat("HingeSwing", swingSpeed)
        }
        super.write(compound, registries, clientPacket)
    }

    override fun read(compound: CompoundTag, registries: HolderLookup.Provider, clientPacket: Boolean) {
        super.read(compound, registries, clientPacket)
        val previousHead = controller
        val previousIndex = index
        val previousLength = deckLength
        if (compound.getBoolean("IsController")) controller = worldPosition
        else controller = NbtUtils.readBlockPos(compound, "Controller").orElse(null)
        index = compound.getInt("Index")
        deckLength = compound.getInt("Length")
        if (!clientPacket) checkSavedController = !isController
        if (previousLength != deckLength || previousHead != controller) invalidateRenderBoundingBox()
        if (itemHandler != null && (previousHead != controller || previousIndex != index)) invalidateItemHandler()
        if (isController) {
            // An absent inventory is an empty keyframe. A former load or a lazy
            // client item must disappear even when this is still the controller.
            val loads = deckInventory
            if (loads != null) loads.read(compound.getCompound("Inventory"), registries)
            else if (compound.contains("Inventory")) {
                val saved = compound.getCompound("Inventory")
                if (clientPacket || !RollerDeckInventory.pristineSave(saved)) inventory?.read(saved, registries)
            }
        } else {
            // A demotion packet omits controller-only data. Release its old cargo and reset its hinge.
            if (!clientPacket || (deckInventory == null && previousHead != worldPosition)) return
            deckInventory = null
        }
        readHinge(compound)
    }

    private fun readHinge(compound: CompoundTag) {
        val hingeName = compound.getString("Hinge")
        hingeSide = RollerHinge.Side.entries.firstOrNull { it.serializedName == hingeName }
            ?: RollerHinge.Side.entries.firstOrNull { it.serializedName.equals(hingeName, ignoreCase = true) }
            ?: RollerHinge.Side.NONE
        hingePivot = NbtUtils.readBlockPos(compound, "HingePivot").orElse(null)
        hingeOwned = compound.getBoolean("HingeOwned")
        hingeSub = compound.getString("HingeSub")
        hingeAngle = compound.getFloat("HingeAngle").takeIf { it.isFinite() } ?: 0f
        hingeFacing = RollerHinge.savedFacing(compound.getString("HingeFacing"))
        hingeIndex = compound.getInt("HingePivotIndex")
        hingeWorldPivot = NbtUtils.readBlockPos(compound, "HingeWorldPivot").orElse(null)
        hingeGravity = compound.getBoolean("HingeGravity")
        // a run saved before the latch existed was always held on its shaft, so it reads as locked
        hingeLocked = !compound.contains("HingeLocked") || compound.getBoolean("HingeLocked")
        hingeFallback = compound.getBoolean("HingeFallback")
        swingSpeed = compound.getFloat("HingeSwing").takeIf { it.isFinite() } ?: 0f
        alignSync()
    }

    override fun destroy() {
        // Sable already copied the inventory before removing the old block with isMoving=true.
        if (isController && !RollerSubLevelScope.active()) deckInventory?.ejectAll()
        super.destroy()
    }

    override fun invalidate() {
        passengers = null
        super.invalidate()
        invalidateItemHandler()
    }

    // a deck the client holds steps itself, so it is written down the moment its own level hands it over
    override fun setLevel(level: Level) {
        super.setLevel(level)
        if (level.isClientSide) registerClientDeck(this)
    }

    private fun parkedPlot(): Boolean =
        hingeSub.isNotEmpty() && !hingeUnlocked() && kineticSpeed() == 0f && !hingeOffLevel()

    fun addPassenger(entity: Entity, pos: BlockPos, state: BlockState) {
        if (entity is Player || entity is InflatableBoat1x2Entity || entity.isPassenger || !entity.isAlive) return
        val world = level ?: return
        if (world.isClientSide || entity.level() !== world || isRemoved) return
        val head = if (isController) this else controllerBE()?.takeIf { it.isController && !it.isRemoved } ?: return
        if (state.getValue(RollerConveyorBlock.HORIZONTAL_FACING) != head.deckFacing) return
        if (head.parkedPlot()) {
            entity.setOnGround(true)
            return
        }
        head.rememberPassenger(entity, pos, world.gameTime)
    }

    private fun rememberPassenger(entity: Entity, pos: BlockPos, now: Long) {
        val contacts = passengers ?: WeakHashMap<Entity, DeckPassenger>().also {
            passengers = it
            lastPassengerSweep = now
        }
        // Contacts may continue while the shaft is unloaded. Bound even the still-live entries.
        if (now - lastPassengerSweep !in 0L..2L) {
            contacts.values.removeIf { !it.fresh(now) }
            lastPassengerSweep = now
        }
        val info = contacts[entity]
        if (info == null) {
            contacts[entity] = DeckPassenger(pos, now)
            entity.setOnGround(true)
            return
        }
        if (info.lastContact != now || info.ticksSinceLastCollision != 0 || pos == entity.blockPosition()) {
            info.refresh(pos, now)
        }
    }

    private fun belongsTo(owner: RollerConveyorBlockEntity): Boolean =
        owner.isController && !owner.isRemoved && owner.deckLength == deckLength &&
            index in 1 until deckLength && owner.deckFacing == deckFacing && owner.positionForOffset(index) == worldPosition

    private fun controllerBE(): RollerConveyorBlockEntity? {
        val pos = controller ?: return null
        val world = level ?: return null
        if (pos == worldPosition && !isRemoved) return this
        if (!world.isLoaded(pos)) return null
        val owner = world.getBlockEntity(pos) as? RollerConveyorBlockEntity ?: return null
        if (checkSavedController && !world.isClientSide) {
            // Automation can ask for inventory before this member's first maintenance tick.
            if (!belongsTo(owner)) return null
            checkSavedController = false
        }
        return owner
    }

    private fun initializeItemHandler() {
        val world = level ?: return
        if (world.isClientSide || isRemoved || itemHandler != null) return
        val deck = controllerBE()?.takeIf { it.isController && !it.isRemoved } ?: return
        val inventory = deck.inventory ?: return
        itemHandler = ItemHandlerRollerSegment(this, inventory)
        invalidateCapabilities()
    }

    // a run moves its loads by its drive, or by its own slope while the drive stands still
    private fun runMoves(): Boolean = runDeckSpeed() != 0f || hingeOffLevel()

    // a load that touches a deck is taken in on the face it touched, whichever face that is
    @JvmOverloads
    fun absorb(stack: ItemStack, face: RollerDeckFace, speed: Float = RollerMomentum.NO_LANDING): ItemStack =
        if (isRemoved) stack else inventory?.insertOn(face, index, stack, face.side, landing = speed) ?: stack

    // the lower lane only exists while the run is assembled, and only a load pushed in from below rides it
    private fun allowsFace(side: Direction): Boolean {
        if (isRemoved || !isController) return false
        return if (hingeSub.isEmpty()) side != Direction.DOWN else runMoves()
    }

    private fun canInsertFrom(side: Direction): Boolean {
        if (isRemoved) return false
        val head = controllerBE() ?: return false
        return head.allowsFace(side) && head.movementFacing != side.opposite
    }

    private fun accepts(inventory: RollerDeckInventory, side: Direction, stack: ItemStack = ItemStack.EMPTY): Boolean =
        inventory.deck.allowsFace(side) && inventory.canInsertAtFromSide(index, side, RollerDeckFace.of(side).lane, stack)

    private fun isOccupied(side: Direction): Boolean =
        isRemoved || inventory?.let { accepts(it, side) } != true

    // Items pushed in from a funnel or another deck enter along the controller's current direction.
    private fun insertFromSide(transported: TransportedItemStack, side: Direction, simulate: Boolean): ItemStack {
        if (isRemoved || transported.stack.isEmpty) return transported.stack
        val inventory = inventory ?: return transported.stack
        if (!accepts(inventory, side, transported.stack)) return transported.stack
        return inventory.offerStack(transported.stack, simulate) { count ->
            val inserted = transported.copy()
            inserted.stack.count = count
            enqueueFromSide(inventory, inserted, side)
        }
    }

    private fun enqueueFromSide(inventory: RollerDeckInventory, inserted: TransportedItemStack, side: Direction) {
        (inserted as RollerMomentumAccess).`waterparked$setDeckLane`(RollerDeckFace.of(side).lane)
        inserted.beltPosition = inventory.inletOffset(index, side)
        if (!side.axis.isVertical) {
            // A roller stores velocity along its own facing. Create belts copy that tag
            // unchanged, even when they turn or connect runs built in opposite directions.
            val carried = inserted.`waterparked$rollerSpeed`()
            if (carried.isFinite() && carried != 0f) {
                inserted.`waterparked$setRollerSpeed`(Math.copySign(carried, inventory.deck.directionAwareTravelSpeed))
            }
            val facing = inventory.deck.deckFacing
            if (side.axis != facing.axis) {
                inserted.sideOffset = side.axisDirection.step * .675f
                if (side.axis == Direction.Axis.X) inserted.sideOffset *= -1
            } else {
                val world = level
                if (inserted.prevBeltPosition != 0f && world != null &&
                    RollerDeck.isSegment(world, worldPosition.relative(side.opposite))
                ) inserted.beltPosition += if (side == facing) -.26f else .26f
            }
        }
        inserted.prevSideOffset = inserted.sideOffset
        inserted.insertedAt = index
        inserted.insertedFrom = side
        inserted.prevBeltPosition = inserted.beltPosition
        inventory.addItem(inserted)
        // Only the controller serializes this inventory. A side input may be in a different chunk.
        inventory.deck.notifyUpdate()
    }

    // funnels and arms only reach a hinged run whose shaft turns, never one standing still under gravity
    private fun applyToAllItems(maxDistanceFromCenter: Float, processFunction: Function<TransportedItemStack, TransportedResult>) {
        if (isRemoved || gravityOnly()) return
        inventory?.applyToEachWithin(index + .5f, maxDistanceFromCenter) { processFunction.apply(it) }
    }

    private fun getWorldPositionOf(transported: TransportedItemStack): Vec3 {
        val head = controllerBE() ?: return Vec3.ZERO
        val face = RollerDeckFace.ofLane((transported as RollerMomentumAccess).`waterparked$deckLane`())
        val origin = head.blockPos
        val facing = head.deckFacing
        val offset = transported.beltPosition
        val side = transported.sideOffset.toDouble()
        return Vec3(
            origin.x + RollerDeckFace.cargoX(facing, offset, side),
            origin.y + face.cargoHeight,
            origin.z + RollerDeckFace.cargoZ(facing, offset, side)
        )
    }

    // the run drags whatever stands on it the way a belt does, and drops whatever left the deck
    private fun carryPassengers() {
        val contacts = passengers ?: return
        val world = level ?: return
        val now = world.gameTime
        lastPassengerSweep = now
        val iterator = contacts.entries.iterator()
        while (iterator.hasNext()) {
            val (entity, info) = iterator.next()
            if (!entity.isAlive || entity.isPassenger || entity.level() !== world || !info.fresh(now)) {
                iterator.remove()
                continue
            }
            info.tick()
            carry(entity, info)
        }
        if (contacts.isEmpty()) passengers = null
    }

    private fun carry(entity: Entity, info: DeckPassenger) {
        if (exemptFromCarry(entity)) return reportCarry(entity, info) { "exempt" }
        val pos = info.lastCollidedPos
        val drive = runDeckSpeed()
        val speed = abs(drive)
        if (speed * 480f < 1f) return
        val fall = entity.deltaMovement.y
        val pose = plotPose()
        val foot = Vec3(entity.x, entity.boundingBox.minY, entity.z)
        val localFoot = if (pose == null) foot else pose.transformPositionInverse(foot)
        val height = localFoot.y - pos.y
        val face = RollerConveyorBlock.contactFace(pose, pos, entity)
        if (abs(height - face.surface) > RollerDeckFace.BAND) return reportCarry(entity, info) { "off the deck dy=$fall" }

        // A wrench can turn a single-block run without replacing its controller.
        val facing = deckFacing
        val localAxis = Vec3.atLowerCornerOf(facing.normal)
        val axis = pose?.transformNormal(localAxis) ?: localAxis
        if (!RollerMotion.overlapsRun(entity.boundingBox, localFoot, axis, worldPosition, facing, deckLength)) return
        val diffCenter =
            if (facing.axis == Direction.Axis.Z) (pos.x + .5 - localFoot.x) else (pos.z + .5 - localFoot.z)
        if (abs(diffCenter) > 48 / 64.0) return reportCarry(entity, info) { "off the middle of the deck dy=$fall" }

        // A wide passenger can touch both controllers at a partition boundary.
        if (!(entity as RollerMotion.Access).`waterparked$rollerMotion`().claimPassenger(entity.tickCount)) return
        val centeringDirection = Direction.get(Direction.AxisDirection.POSITIVE, facing.clockWise.axis).normal
        var across = Vec3.atLowerCornerOf(centeringDirection)
        var centering = across.scale(diffCenter * min(speed.toDouble(), 0.1) * 4)
        var hold = Vec3(0.0, face.surface - height, 0.0)
        var normal = Vec3(0.0, face.lift, 0.0)
        if (pose != null) {
            centering = pose.transformNormal(centering)
            hold = pose.transformNormal(hold)
            normal = pose.transformNormal(normal)
            across = pose.transformNormal(across)
        }
        var movement = axis.scale(drive.toDouble())
        if (entity !is LivingEntity || (entity.zza == 0f && entity.xxa == 0f)) movement = movement.add(centering)
        if (pose != null) {
            movement = movement.add(hold)
            val motion = entity.deltaMovement
            val into = motion.dot(normal)
            val sideways = motion.dot(across)
            entity.setDeltaMovement(
                motion.subtract(normal.scale(if (into < 0.0) into else 0.0)).subtract(across.scale(sideways))
            )
        }
        reportCarry(entity, info) { "moved $speed dy=$fall" }

        entity.fallDistance = 0f
        entity.move(MoverType.SELF, movement)
        entity.setOnGround(true)
    }

    private inline fun reportCarry(entity: Entity, info: DeckPassenger, describe: () -> String) {
        if (!CreateWaterparked.LOGGER.isDebugEnabled) return
        val reason = describe()
        if (info.reported == reason) return
        info.reported = reason
        CreateWaterparked.LOGGER.debug(
            "[roller carry] deck={} entity={} at={} result={}", worldPosition, entity.type, info.lastCollidedPos, reason
        )
    }

    // the deck only carries entity passengers: a floating contraption or sub-level runs on its own physics next
    // to it, and an id listed in the config is left to its own physics too. An unknown or malformed id only ever
    // answers at DEBUG, and never stops the carry of anything else
    internal fun exemptFromCarry(entity: Entity): Boolean {
        val exempt = ModConfig.rollerDeckCarryExemptEntities()
        if (exempt.isEmpty()) return false
        val id = EntityType.getKey(entity.type)
        for (entry in exempt) {
            val key = ResourceLocation.tryParse(entry)
            if (key == null || !BuiltInRegistries.ENTITY_TYPE.containsKey(key)) {
                CreateWaterparked.LOGGER.debug("[roller carry] exempt entity id is unknown or malformed: {}", entry)
                continue
            }
            if (key == id) return true
        }
        return false
    }

    private class DeckPassenger(pos: BlockPos, now: Long) {
        var lastContact = now
            private set
        var reported: String = ""
        var ticksSinceLastCollision: Int = 0
            private set
        var lastCollidedPos: BlockPos = pos.immutable()
            private set

        fun fresh(now: Long): Boolean = RollerMotion.passengerActive(lastContact, now, ticksSinceLastCollision)

        fun refresh(pos: BlockPos, now: Long) {
            lastContact = now
            ticksSinceLastCollision = 0
            lastCollidedPos = pos.immutable()
        }

        fun tick() {
            ticksSinceLastCollision++
        }
    }

    companion object {
        // the decks a client holds, drawn or not: a plot copy is never ticked by the world, so the client steps it
        private val clientDecks = LinkedHashSet<RollerConveyorBlockEntity>()

        @JvmStatic
        fun registerClientDeck(deck: RollerConveyorBlockEntity) {
            clientDecks.add(deck)
        }

        // one step per game tick for every deck the client holds, and a deck that is gone is dropped right here
        @JvmStatic
        fun tickClientDecks() {
            val iterator = clientDecks.iterator()
            while (iterator.hasNext()) {
                val deck = iterator.next()
                if (deck.isRemoved || deck.level == null) {
                    iterator.remove()
                    continue
                }
                deck.mirrorTick()
            }
        }

        @JvmStatic
        fun forgetClientDecks() {
            clientDecks.clear()
        }

        // a run already in a plot repeats its assembly state, since the first sync can miss the client
        private const val HINGE_SYNC_TICKS = 20L
        // a flat hinged run still conveys its loads; the two ends keep a tilting run from flip flopping
        const val HINGE_TILT_ENTER = 5f
        const val HINGE_TILT_EXIT = 3f
        // the client only needs the tilt mode and the angle when one of them really moved
        private const val SYNC_ANGLE_DEGREES = 1f
        @JvmStatic
        fun registerItemCapability(event: RegisterCapabilitiesEvent) {
            event.registerBlockEntity<IItemHandler, Direction?, RollerConveyorBlockEntity>(
                Capabilities.ItemHandler.BLOCK,
                ModBlockEntities.ROLLER_CONVEYOR_BE
            ) { be, _ -> be.handler() }
        }
    }
}
