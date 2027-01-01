package net.omori_sunny.create_waterparked.content.raft

import com.simibubi.create.content.kinetics.belt.BeltBlock
import net.omori_sunny.create_waterparked.content.dock.BoatHookItem
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.roller.RollerMotion
import net.omori_sunny.create_waterparked.content.roller.RollerShore
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.nbt.CompoundTag
import net.minecraft.server.level.ServerPlayer
import net.minecraft.util.Mth
import net.minecraft.tags.FluidTags
import net.minecraft.tags.DamageTypeTags
import net.minecraft.network.syncher.EntityDataAccessor
import net.minecraft.network.syncher.EntityDataSerializers
import net.minecraft.network.syncher.SynchedEntityData
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionResult
import net.minecraft.world.damagesource.DamageSource
import net.minecraft.world.entity.Entity
import net.minecraft.world.entity.EntityDimensions
import net.minecraft.world.entity.EntityType
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.HumanoidArm
import net.minecraft.world.entity.LivingEntity
import net.minecraft.world.entity.Mob
import net.minecraft.world.entity.MoverType
import net.minecraft.world.entity.Pose
import net.minecraft.world.entity.vehicle.DismountHelper
import net.minecraft.world.entity.ai.attributes.AttributeSupplier
import net.minecraft.world.entity.ai.attributes.Attributes
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.Level
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.game.physics.PlayerSlideController
import kotlin.math.abs
import kotlin.math.roundToInt

open class InflatableBoat1x2Entity(type: EntityType<out LivingEntity>, level: Level) : LivingEntity(type, level) {

    companion object {
        private val HULL: EntityDataAccessor<ItemStack> =
            SynchedEntityData.defineId(InflatableBoat1x2Entity::class.java, EntityDataSerializers.ITEM_STACK)
        private val SEAT_IDS = List(4) {
            SynchedEntityData.defineId(InflatableBoat1x2Entity::class.java, EntityDataSerializers.INT)
        }

        // bb centre above the entity origin, matching the rendered hull centre
        const val CENTRE_OFFSET_Y = 0.11375

        fun createAttributes(): AttributeSupplier.Builder =
            Mob.createMobAttributes()
                .add(Attributes.MOVEMENT_SPEED, 0.0)
                .add(Attributes.MAX_HEALTH, 6.0)
    }

    protected open val hullItem get() = ModItems.INFLATABLE_BOAT_1X2
    var slidePose: RaftPose? = null

    fun setHull(stack: ItemStack) {
        if (stack.`is`(hullItem)) entityData.set(HULL, stack.copyWithCount(1))
    }

    var color: Int
        get() = entityData.get(HULL).get(DataComponents.DYED_COLOR)?.rgb() ?: 0xFFFFFF
        set(value) {
            val stack = createItemStack()
            stack.set(DataComponents.DYED_COLOR, net.minecraft.world.item.component.DyedItemColor(value, true))
            setHull(stack)
        }

    init {
        setNoGravity(false)
    }

    override fun defineSynchedData(builder: SynchedEntityData.Builder) {
        super.defineSynchedData(builder)
        builder.define(HULL, ItemStack.EMPTY)
        SEAT_IDS.forEach { builder.define(it, -1) }
    }

    override fun readAdditionalSaveData(tag: CompoundTag) {
        super.readAdditionalSaveData(tag)
        if (tag.contains("Hull")) setHull(ItemStack.parseOptional(registryAccess(), tag.getCompound("Hull")))
        else if (tag.contains("Color") && tag.getInt("Color") != 0xFFFFFF) color = tag.getInt("Color")
    }

    override fun addAdditionalSaveData(tag: CompoundTag) {
        super.addAdditionalSaveData(tag)
        // Slide sessions are transient; chunk reload must not leave a hovering hull.
        if (slidePose != null) tag.remove("NoGravity")
        tag.put("Hull", createItemStack().save(registryAccess()))
    }

    override fun startSeenByPlayer(player: ServerPlayer) {
        super.startSeenByPlayer(player)
        if (slidePose != null) PlayerSlideController.syncRaftTo(this, player)
    }

    override fun showVehicleHealth() = false
    override fun canDrownInFluidType(type: net.neoforged.neoforge.fluids.FluidType) = false
    override fun fireImmune() = true
    override fun causeFallDamage(distance: Float, multiplier: Float, source: DamageSource) = false
    override fun getPickResult() = createItemStack()

    override fun getBoundingBoxForCulling(): AABB = boundingBox.inflate(2.0)

    override fun tick() {
        super.tick()
        if (level().isClientSide) return
        // package-style: the insertion countdown recovers while not absorbed,
        // so the belt/depot centring animation replays after each insertion
        insertionDelay = (insertionDelay + 1).coerceAtMost(30)
        // face the travel direction: belts steer directly (with one block of
        // lookahead, so the hull pre-rotates into a corner at the belt tail,
        // turning the short way around), everything else follows the actual
        // horizontal movement; a slide session owns the pose while active
        if (slidePose == null && pose != Pose.SITTING && !steered) {
            // A short roller may reach the mouth before a random toss yaw can lerp
            // into line. turnTo still checks the whole resulting box for collisions.
            val drive = rollerYaw()
            if (drive != null) turnTo(drive, onConveyor = true)
            else {
                val belt = conveyorYaw()
                val target = belt ?: displacementYaw()
                if (target != null) {
                    // A lerp can stop at -89.99999°. One trig-table sample of error
                    // leaves a one-block hull too wide for a one-block doorway.
                    val angle = Mth.wrapDegrees(target - yRot)
                    val next = if (belt != null && abs(angle) < .5f) target else yRot + .3f * angle
                    turnTo(next, onConveyor = belt != null)
                }
            }
        }
        if (slidePose == null) xRot = 0f
        lastTickX = x
        lastTickZ = z
        // ridden boats broadcast their pose every tick: the vanilla tracker
        // applies updates through a 3-tick lerp, which riders feel as stutter
        if (slidePose == null && passengers.any { it is Player }) {
            net.neoforged.neoforge.network.PacketDistributor.sendToPlayersTrackingEntity(
                this,
                net.omori_sunny.create_waterparked.network.BoatSyncPayload(
                    id, x, y, z, yRot, xRot
                )
            )
        }
    }

    private var lastTickX = Double.NaN
    private var lastTickZ = Double.NaN
    private var steered = false
    private var turnSpeed = 0f

    override fun travel(input: Vec3) {
        if (level().isClientSide) return super.travel(input)
        steered = false
        // The slide controller advances the trajectory once, at ServerTick.Post.
        if (slidePose != null || pose == Pose.SITTING) {
            turnSpeed = 0f
            return
        }
        // Residual launch speed moves the hull during entity travel, before Create
        // applies its own step. Check it independently so the rider cannot coast
        // past an otherwise safe stop.
        val coast = deltaMovement
        if (isVehicle && (coast.horizontalDistanceSqr() > 1e-12 || coast.y > 0) && inBlockState.block is BeltBlock)
            allowBeltStep(coast)
        val surface = if (isNoGravity) Double.NEGATIVE_INFINITY else raftWaterLevel(level(), boundingBox)
        if (!surface.isFinite()) {
            turnSpeed = 0f
            return super.travel(input)
        }
        var velocity = deltaMovement
        val driver = firstPassenger as? ServerPlayer
        if (driver != null && !driver.isSpectator && rollerYaw() == null && conveyorYaw() == null) {
            // Vanilla syncs xxa/zza for every passenger. Do not grant the client
            // vehicle authority: the server owns movement and the slide handoff.
            steered = true
            turnSpeed = turnSpeed * .68f - driver.xxa * 1.65f
            turnTo(yRot + turnSpeed)
            val forward = RaftPose.flat(yRot).forward
            val along = velocity.dot(forward)
            val throttle = driver.zza.toDouble()
            if (throttle * along < 0.0) velocity = velocity.subtract(forward.scale(along * .18))
            velocity = velocity.add(forward.scale(throttle * if (throttle >= 0) .024 else .013))
        } else turnSpeed = 0f
        val dy = floatVelocity(surface - boundingBox.minY, velocity.y)
        setDeltaMovement(velocity.x, dy, velocity.z)
        fallDistance = 0f
        // The lift is a step onto the powered roller. Never keep its height as jump velocity.
        val step = RollerMotion.fromWater(this, deltaMovement, surface)
        if (step !== deltaMovement) {
            steered = false
            turnSpeed = 0f
            setDeltaMovement(step.x, .0, step.z)
        }
        move(MoverType.SELF, step)
        // Keep collision responses, fluid currents and bubble-column impulses.
        deltaMovement = deltaMovement.multiply(.9, 1.0, .9)
    }

    fun allowBeltStep(step: Vec3): Boolean {
        // A descending belt clips the fall against its own surface. Sweeping down
        // through the belt beneath the current seat would stop every descent.
        val sweep = if (step.y < .0) Vec3(step.x, .0, step.z) else step
        if (RollerShore.passengersClear(this, sweep)) return true
        setDeltaMovement(.0, minOf(deltaMovement.y, .0), .0)
        return false
    }

    private fun turnTo(next: Float, onConveyor: Boolean = false) {
        val box = placementBox(next)
        if (next == yRot && box == boundingBox) return
        if (onConveyor && next != yRot && !RollerShore.passengersClear(this, Vec3.ZERO, next)) return
        if (!level().noBlockCollision(this, box.deflate(1e-6))) return
        yRot = next
        boundingBox = box
    }

    // yaw the hull should steer towards, null to keep the current heading
    private fun conveyorYaw(): Float? {
        val belt = com.simibubi.create.content.kinetics.belt.BeltHelper
            .getSegmentBE(level(), blockPosition())
        if (belt != null) {
            val facing = belt.movementFacing
            if (facing.axis.isHorizontal) {
                // belt tail lookahead: a perpendicular belt one block ahead in
                // the travel direction wins, so corners pre-rotate cleanly
                val next = level().getBlockEntity(blockPosition().relative(facing))
                    as? com.simibubi.create.content.kinetics.belt.BeltBlockEntity
                val steer = if (next != null && next.movementFacing.axis != facing.axis)
                    next.movementFacing
                else facing
                return Math.toDegrees(
                    kotlin.math.atan2(-steer.stepX.toDouble(), steer.stepZ.toDouble())
                ).toFloat()
            }
        }
        return null
    }

    private fun rollerYaw(): Float? {
        val deck = RollerMotion.steeringDeck(this) ?: return null
        if (RollerMotion.waitingForBow(this, deck)) return yRot
        val speed = deck.runDeckSpeed()
        if (!speed.isFinite() || speed == 0f) return null
        val facing = if (speed > 0f) deck.deckFacing else deck.deckFacing.opposite
        val axis = Vec3.atLowerCornerOf(facing.normal)
        val world = deck.plotPose()?.transformNormal(axis) ?: axis
        return Math.toDegrees(kotlin.math.atan2(-world.x, world.z)).toFloat()
    }

    private fun displacementYaw(): Float? {
        val dx = x - lastTickX
        val dz = z - lastTickZ
        if (dx * dx + dz * dz > 1.0E-7) {
            return Math.toDegrees(kotlin.math.atan2(-dx, dz)).toFloat()
        }
        return null
    }

    // package-style insertion countdown, see PackageEntity: while an absorbing
    // belt/depot centres the entity it slides toward the target spot and the
    // timer ticks down 3 per call; the host absorbs the boat once it hits 0
    var insertionDelay = 30
        private set

    fun decreaseInsertionTimer(targetSpot: Vec3?): Boolean {
        if (targetSpot != null) {
            setDeltaMovement(deltaMovement.scale(0.75).multiply(1.0, 0.25, 1.0))
            val pos = position().add(targetSpot.subtract(position()).scale(0.2))
            setPos(pos.x, pos.y, pos.z)
            val yawTarget = (yRot / 90f).roundToInt() * 90f
            turnTo(Mth.rotLerp(.5f, yRot, yawTarget))
        }
        insertionDelay = (insertionDelay - 3).coerceAtLeast(0)
        return insertionDelay == 0
    }

    fun canPack() = isAlive && !isVehicle && !isPassenger && slidePose == null && pose != Pose.SITTING

    fun createItemStack(): ItemStack = entityData.get(HULL).takeUnless { it.isEmpty }?.copyWithCount(1) ?: ItemStack(hullItem)

    private fun recover(player: Player): Boolean {
        if (!canPack() || !player.mayBuild() || !level().mayInteract(player, blockPosition())) return false
        if (!player.abilities.instabuild) {
            val stack = createItemStack()
            if (!player.inventory.add(stack) &&
                !dropPackedBoat(level(), Vec3(x, boundingBox.maxY, z), stack)) return false
        }
        discard()
        return true
    }

    override fun interact(player: Player, hand: InteractionHand): InteractionResult {
        if (player.isSpectator || !level().mayInteract(player, blockPosition())) return InteractionResult.FAIL
        val hook = player.getItemInHand(hand).item as? BoatHookItem
        if (hook != null) return hook.retrieve(player, this)
        if (level().isClientSide) return InteractionResult.SUCCESS
        if (player.isSecondaryUseActive) return if (recover(player)) InteractionResult.CONSUME else InteractionResult.FAIL
        return if (player.startRiding(this)) InteractionResult.CONSUME else InteractionResult.PASS
    }

    protected open val seats get() = 2

    protected open fun localSeat(index: Int) = Vec3(0.0, .5 / 16, (if (index == 0) 5.5 else -5.5) / 16)

    private fun seatIndex(passenger: Entity): Int {
        val assigned = (0 until seats).firstOrNull { entityData.get(SEAT_IDS[it]) == passenger.id }
        if (assigned != null) return assigned
        // Passenger and entity-data packets may arrive in either order.
        val occupied = passengers.map { it.id }
        val free = (0 until seats).filter { entityData.get(SEAT_IDS[it]) !in occupied }
        val unassigned = passengers.filter { rider -> SEAT_IDS.none { entityData.get(it) == rider.id } }
        return free.getOrNull(unassigned.indexOf(passenger)) ?: 0
    }

    fun seatPosition(passenger: Entity, center: Vec3, basis: RaftPose): Vec3 =
        center.add(basis.transform(localSeat(seatIndex(passenger))))

    fun seatOffset(passenger: Entity): Vec3 = seatPosition(passenger, Vec3(0.0, CENTRE_OFFSET_Y, 0.0), slidePose ?: RaftPose.flat(yRot))

    override fun getPassengerAttachmentPoint(
        passenger: Entity,
        dimensions: EntityDimensions,
        partialTick: Float
    ): Vec3 = seatOffset(passenger)

    internal fun seatedBox(passenger: Entity, at: Vec3): AABB = passenger.getDimensions(Pose.STANDING)
        .makeBoundingBox(at.subtract(passenger.getVehicleAttachmentPoint(this))).setMinY(at.y)

    private fun availableSeat(passenger: Entity): Int? {
        val basis = RaftPose.flat(yRot)
        val center = position().add(0.0, CENTRE_OFFSET_Y, 0.0)
        return (0 until seats).firstOrNull { index ->
            if (entityData.get(SEAT_IDS[index]) != -1) return@firstOrNull false
            val at = center.add(basis.transform(localSeat(index)))
            val seated = seatedBox(passenger, at)
            level().worldBorder.isWithinBounds(seated) && level().noCollision(passenger, seated)
        }
    }

    override fun canAddPassenger(passenger: Entity) = passenger is Player && passenger.bbWidth <= .60001 &&
        passengers.size < seats && slidePose == null && pose != Pose.SITTING && isAlive && availableSeat(passenger) != null

    override fun addPassenger(passenger: Entity) {
        super.addPassenger(passenger)
        if (level().isClientSide) return
        val seat = availableSeat(passenger) ?: (0 until seats).firstOrNull { entityData.get(SEAT_IDS[it]) == -1 } ?: return
        entityData.set(SEAT_IDS[seat], passenger.id)
        positionRider(passenger)
    }

    override fun removePassenger(passenger: Entity) {
        super.removePassenger(passenger)
        if (!level().isClientSide) SEAT_IDS.firstOrNull { entityData.get(it) == passenger.id }?.let { entityData.set(it, -1) }
    }

    override fun getDismountLocationForPassenger(passenger: LivingEntity): Vec3 {
        val hull = boundingBox
        val standing = passenger.getDimensions(Pose.STANDING)
        fun safe(at: Vec3, waterSurface: Boolean = false): Boolean {
            val box = standing.makeBoundingBox(at)
            // The non-solid hull is intentionally ignored by Level.noCollision.
            if (box.intersects(hull)) return false
            // containsAnyLiquid tests entire cells. At a water surface the feet
            // can share its cell, but no fluid is allowed above that cell.
            val dry = if (waterSurface) box.setMinY(kotlin.math.ceil(at.y)) else box
            return box.minY >= level().minBuildHeight && box.maxY <= level().maxBuildHeight &&
                level().worldBorder.isWithinBounds(box) && level().noCollision(passenger, box) &&
                !level().containsAnyLiquid(dry.deflate(1e-5))
        }
        // Cast each ray to the expanded hull edge. Snapping to the block centre
        // can move the passenger half a block back towards the hull on either axis.
        val padding = maxOf(passenger.bbWidth, standing.width()) * .5 + .5
        val rx = hull.xsize * .5 + padding
        val rz = hull.zsize * .5 + padding
        var water: Vec3? = null
        for (ring in 0..1) for (i in 0..7) {
            val dir = Vec3(0.0, 0.0, 1.0).yRot((yRot + i * 45) * -.017453292f)
            val distance = 1.0 / maxOf(abs(dir.x) / (rx + ring), abs(dir.z) / (rz + ring))
            val pos = BlockPos.containing(position().add(dir.scale(distance)))
            if (!level().hasChunkAt(pos)) continue
            for (dy in 1 downTo -1) {
                val candidate = pos.above(dy)
                val floor = DismountHelper.findSafeDismountLocation(passenger.type, level(), candidate, true)
                if (floor != null && safe(floor)) return floor
                val fluid = level().getFluidState(candidate)
                if (water == null && fluid.`is`(FluidTags.WATER)) {
                    val top = Vec3.atBottomCenterOf(candidate).add(0.0, fluid.getHeight(level(), candidate).toDouble(), 0.0)
                    if (safe(top, waterSurface = true)) water = top
                }
            }
        }
        return water ?: Vec3(x, hull.maxY, z).takeIf { safe(it) }
            ?: Vec3(passenger.x, maxOf(passenger.y, hull.maxY), passenger.z)
    }

    // collision locked to the rendered hull centre: the renderer's net offset
    // is T(0, 0.02, 0), so the hull centre sits 0.11375 above the entity
    // origin (hull spans y 0.02..0.2075). Include bow and stern in collisions.
    override fun makeBoundingBox(): AABB = placementBox(yRot)

    fun placementBox(yaw: Float): AABB {
        val forward = RaftPose.flat(yaw).forward
        val rx = abs(forward.x) + abs(forward.z) * bbWidth / 2.0
        val rz = abs(forward.z) + abs(forward.x) * bbWidth / 2.0
        val cy = y + CENTRE_OFFSET_Y
        return AABB(
            x - rx, cy - 0.09375, z - rz,
            x + rx, cy + 0.09375, z + rz
        )
    }

    // slide sessions anchor the trajectory at the box centre; the generic
    // bbHeight/2 guess is wrong for the boat because the box is hull-centred
    open fun slideCentreOffsetY(): Double = CENTRE_OFFSET_Y

    // package parity: not solid, so a freshly tossed boat cannot shove the
    // player; pushing the boat around still works through isPushable
    override fun canBeCollidedWith(): Boolean = false

    override fun isPickable(): Boolean = true

    override fun hurt(damageSource: DamageSource, amount: Float): Boolean {
        if (damageSource.`is`(DamageTypeTags.BYPASSES_INVULNERABILITY)) return super.hurt(damageSource, amount)
        if (isInvulnerableTo(damageSource) || !canPack()) return false
        val attacker = damageSource.directEntity as? Player ?: return false
        return level().isClientSide || recover(attacker)
    }

    // ---- LivingEntity scaffolding: no armour, no drops ----

    override fun getArmorSlots(): Iterable<ItemStack> = emptyList()

    override fun getItemBySlot(slot: EquipmentSlot): ItemStack = ItemStack.EMPTY

    override fun setItemSlot(slot: EquipmentSlot, stack: ItemStack) {}

    override fun getMainArm(): HumanoidArm = HumanoidArm.RIGHT
}

// One damped step toward a 1/16-block draft; cap the first submerged impact.
internal fun floatVelocity(depth: Double, vertical: Double) =
    (vertical.coerceIn(-.25, .25) * .45 + (depth - .0625) * .25).coerceIn(-.12, .14)
