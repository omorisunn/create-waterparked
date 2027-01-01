package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.trains.track.BezierConnection
import net.createmod.catnip.data.Couple
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.raft.RaftClearance
import net.omori_sunny.create_waterparked.content.raft.RaftPose
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerDeckFace
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideTrackMaterials
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorConfig
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSector
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.game.SlideCurveGeometry
import net.omori_sunny.create_waterparked.game.contraption.AnchorPeerCurveDataAccess
import net.omori_sunny.create_waterparked.game.flow.api.SlideEdgeKey
import net.omori_sunny.create_waterparked.game.physics.MainSlideSpaceAccess
import net.omori_sunny.create_waterparked.game.physics.PoolSurfaceClip
import net.omori_sunny.create_waterparked.game.water.ServerWaterSimulation as Water

/** Three rollers feeding a short slide with a one-block drop and horizontal ends. */
@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerSlideGameTests {
    @JvmStatic
    @GameTest(template = "current_basin", timeoutTicks = 260)
    fun rollerTandemDownhill(test: GameTestHelper) = ride(test, Direction.EAST, .5f, rider = false)

    @JvmStatic
    @GameTest(template = "current_basin", timeoutTicks = 260)
    fun rollerRiddenTandemDownhill(test: GameTestHelper) = ride(test, Direction.NORTH, .15f, rider = true)

    @JvmStatic
    @GameTest(template = "current_basin", timeoutTicks = 260)
    fun rollerRiddenTandemIntoPool(test: GameTestHelper) =
        ride(test, Direction.SOUTH, .5f, rider = true, depth = 2, span = 3)

    @JvmStatic
    @GameTest(template = "current_basin", timeoutTicks = 260)
    fun rollerFamilyShallowPool(test: GameTestHelper) =
        ride(test, Direction.WEST, .5f, rider = false, depth = 1, large = true)

    @JvmStatic
    @GameTest(template = "current_basin", timeoutTicks = 260)
    fun rollerFamilySubmergedOutlet(test: GameTestHelper) =
        ride(test, Direction.EAST, 1f, rider = true, depth = 3, large = true)

    @JvmStatic
    @GameTest(template = "current_basin", batch = "roller_flow_rebuild")
    fun rollerFamilyDuringNearbyEdit(test: GameTestHelper) =
        ride(test, Direction.EAST, 1f, rider = true, depth = 3, large = true, nearbyEdit = true)

    @JvmStatic
    @GameTest(template = "current_basin", timeoutTicks = 260)
    fun rollerPoolToSlideToPool(test: GameTestHelper) =
        ride(test, Direction.EAST, .5f, rider = true, depth = 2, span = 3, pickupRpm = 64f)

    @JvmStatic
    @GameTest(template = "current_basin", timeoutTicks = 260)
    fun rollerPoolFastShallow(test: GameTestHelper) =
        ride(test, Direction.NORTH, .5f, rider = true, depth = 1, span = 3, pickupRpm = 128f)

    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerPoolSurfaceDepthChange(test: GameTestHelper) {
        val cell = BlockPos(2, 1, 2)
        val pos = test.absolutePos(cell)
        val base = Vec3.atBottomCenterOf(pos)
        val ray = PoolSurfaceClip(base.add(.0, 1.5, .0), base)
        for (depth in listOf(0, 4)) {
            test.setBlock(cell, Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL, depth))
            for (above in listOf(Blocks.WATER, Blocks.AIR, Blocks.WATER, Blocks.AIR)) {
                test.setBlock(cell.above(), above)
                val state = test.level.getFluidState(pos)
                val height = state.getHeight(test.level, pos).toDouble()
                check(ray.getFluidShape(state, test.level, pos).max(Direction.Axis.Y) == height)
                if (above == Blocks.AIR) {
                    val hit = test.level.clip(ray)
                    check(hit.blockPos == pos && hit.direction == Direction.UP)
                    check(kotlin.math.abs(hit.location.y - pos.y - height) < 1e-6)
                }
            }
        }
        test.succeed()
    }

    private fun ride(test: GameTestHelper, direction: Direction, extension: Float, rider: Boolean,
                     depth: Int = 0, span: Int = 4, large: Boolean = false, pickupRpm: Float = 0f,
                     nearbyEdit: Boolean = false) {
        val fromPool = pickupRpm > 0f
        val level = test.level
        val axis = Vec3.atLowerCornerOf(direction.normal)
        val shift = if (fromPool) 3 else 0
        val end = BlockPos(9, 1, 9).relative(direction, shift)
        val start = end.above().relative(direction.opposite, span)
        val head = start.above(2).relative(direction.opposite, 3)
        if (depth > 0) test.rollerPool(end, direction, depth, 9 - shift)
        if (fromPool) test.rollerPool(head.below(), direction.opposite, 1, 6)
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState().setValue(RollerConveyorBlock.HORIZONTAL_FACING, direction)
        repeat(3) { test.setBlock(head.relative(direction, it), state) }
        val deck = test.getBlockEntity<RollerConveyorBlockEntity>(head)

        fun anchor(pos: BlockPos, lip: Float): WaterslideAnchorBlockEntity {
            test.setBlock(pos.below(), Blocks.STONE)
            test.setBlock(pos, ModBlocks.WATERSLIDE_ANCHOR)
            return test.getBlockEntity<WaterslideAnchorBlockEntity>(pos).also {
                it.setOpenEndExtensionBlocks(lip)
                if (large) it.setRadius(1.5f)
            }
        }
        val first = anchor(start, extension)
        val second = anchor(end, .5f)
        val a = first.blockPos
        val b = second.blockPos
        val entry = first.resolvedSlideCenter(first.rawSlideLift())
        fun connect(from: WaterslideAnchorBlockEntity, to: WaterslideAnchorBlockEntity): BezierConnection {
            val up = Vec3(0.0, 1.0, 0.0)
            val points = Couple.create(from.resolvedSlideCenter(from.rawSlideLift()), to.resolvedSlideCenter(to.rawSlideLift()))
            val curve = BezierConnection(Couple.create(from.blockPos, to.blockPos), points, Couple.create(axis, axis.reverse()),
                Couple.create(up, up), true, false, WaterslideTrackMaterials.WATERSLIDE)
            AnchorPeerCurveDataAccess::class.java.cast(from).`waterparked$anchorPeerCurves`()[to.blockPos] = curve
            AnchorPeerCurveDataAccess::class.java.cast(to).`waterparked$anchorPeerCurves`()[from.blockPos] = curve.secondary()
            return curve
        }
        val curve = connect(first, second)
        val beside = start.relative(direction.clockWise, 5)
        if (nearbyEdit) connect(anchor(beside, .5f), anchor(end.relative(direction.clockWise, 5), .5f))
        if (rider) {
            val openTop = WaterslideSectorConfig.defaultConfig()
            openTop.sectors.add(0, WaterslideSector(openTop.newId(), SectorMaterial.OPEN))
            first.setSectorConfig(b, openTop)
            second.setSectorConfig(a, openTop.copyOf())
        }
        val key = SlideEdgeKey(Water.spaceKey(MainSlideSpaceAccess(level)), a, b)
        val player = when {
            fromPool -> test.rollerDriver()
            rider -> test.makeMockPlayer(GameType.SURVIVAL)
            else -> null
        }
        val item = if (large) ModItems.INFLATABLE_BOAT_2X2 else ModItems.INFLATABLE_BOAT_1X2
        var swam = false
        var boarded = false
        var edited = false
        var entered = false
        var released = 0
        fun watch() {
            if (fromPool) {
                player?.zza = if (entered) 0f else 1f
                deck.setSpeed((direction.stepZ - direction.stepX) * pickupRpm)
            }
            val boats = level.getEntitiesOfClass(InflatableBoat1x2Entity::class.java, test.bounds).filter { it.isAlive }
            check(boats.size <= 1)
            val boat = boats.singleOrNull()
            if (boat != null) {
                if (player != null) check(player.vehicle === boat)
                val along = boat.position().subtract(entry).dot(axis)
                if (fromPool && !entered) {
                    if (boat.isInWater && along < -3.5) swam = true
                    if (swam && boat.onGround() && along < -.5) boarded = true
                }
                if (boat.slidePose != null) {
                    if (nearbyEdit && !edited && along > span + .25) {
                        // Rebuild the shared flow field without changing the occupied route.
                        test.setBlock(beside, Blocks.AIR)
                        Water.markDirty(level)
                        edited = true
                    }
                    if (fromPool) check(boarded) { "The boat skipped the pool or rollers" }
                    check(released == 0)
                    entered = true
                    check(!boat.onGround()) { "The roller still owns the airborne hull's friction" }
                    check(RaftPose.flat(boat.yRot).forward.dot(axis) > .98) { "Boat turned across a straight slide" }
                    check(boat.boundingBox == boat.placementBox(boat.yRot)) { "Hull still uses the previous tick's yaw" }
                }
                if (entered && boat.slidePose == null) {
                    check(depth > 0 && along >= span) { "Boat released before the outlet at $along" }
                    if (released++ == 0) {
                        if (nearbyEdit) check(edited) { "The raft never crossed the edit point" }
                        val minimum = if (nearbyEdit) .35 else .25
                        check(boat.deltaMovement.dot(axis) > minimum) { "Lost launch speed at the rim: ${boat.deltaMovement}" }
                        check(!boat.isNoGravity && !boat.onGround() && boat.xRot == 0f)
                    }
                    if (released >= 10) {
                        val waterline = b.y + depth - 1 + 8.0 / 9
                        check(boat.isInWater && !boat.onGround() && kotlin.math.abs(boat.y - waterline) < .25)
                        check(along > span + 3 && RaftPose.flat(boat.yRot).forward.dot(axis) > .98)
                        if (fromPool) player?.stopRiding()
                        test.succeed()
                        return
                    }
                } else if (depth == 0 && along >= span - .5) {
                    check(entered && boat.slidePose != null)
                    test.succeed()
                    return
                }
            }
            test.runAfterDelay(1) { watch() }
        }
        fun startWhenWet() {
            if (Water.field(key)?.wetSpans.isNullOrEmpty()) {
                test.runAfterDelay(1) { startWhenWet() }
                return
            }
            // The test server may place the course millions of blocks from the origin.
            val sideways = Vec3.atLowerCornerOf(direction.clockWise.normal)
            check(Water.frames(key).all { kotlin.math.abs(it.tangent.dot(sideways)) < 1e-8 })
            check((0..127).all { kotlin.math.abs(SlideCurveGeometry.unitTangentAt(curve, it / 127f).dot(sideways)) < 1e-8 })
            if (fromPool) {
                val y = -1 + 8.0 / 9 - .0625 - .02
                val pos = Vec3.atBottomCenterOf(deck.blockPos).add(.0, y, .0).subtract(axis.scale(4.0))
                check(item.deploy(level, ItemStack(item), pos, direction.toYRot(), player))
            } else if (player == null) {
                check(checkNotNull(deck.handler()).insertItem(0, ItemStack(item), false).isEmpty)
            } else {
                // Start broadside. The short run must align the boat before the lip.
                val y = RollerDeckFace.UPPER.surface + RaftClearance.HALF_HEIGHT - InflatableBoat1x2Entity.CENTRE_OFFSET_Y
                val pos = Vec3.atBottomCenterOf(deck.blockPos).add(.0, y, .0)
                check(item.deploy(level, ItemStack(item), pos, direction.clockWise.toYRot(), player))
            }
            watch()
        }
        test.runAfterDelay(5) {
            first.refillWater()
            Water.refresh(level)
            test.runAfterDelay(2) { startWhenWet() }
        }
    }
}
