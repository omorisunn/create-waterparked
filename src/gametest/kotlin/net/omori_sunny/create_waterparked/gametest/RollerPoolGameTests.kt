package net.omori_sunny.create_waterparked.gametest

import com.mojang.authlib.GameProfile
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ClientInformation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.util.FakePlayerFactory
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.raft.RaftPose
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlock
import net.omori_sunny.create_waterparked.content.roller.RollerConveyorBlockEntity
import net.omori_sunny.create_waterparked.content.roller.RollerDeckFace
import java.util.UUID
import kotlin.math.abs

// The mouth can flow back above a one-block bank at high tide.
internal fun GameTestHelper.rollerPool(bank: BlockPos, away: Direction, depth: Int, length: Int) {
    for (row in 0..length) for (col in -3..3) {
        val pos = bank.relative(away, row).relative(away.clockWise, col)
        setBlock(pos.below(), Blocks.STONE)
        if (row == 0) {
            setBlock(pos, Blocks.STONE)
            continue
        }
        val fill = if (row == length || abs(col) == 3) Blocks.STONE else Blocks.WATER
        repeat(depth) { setBlock(pos.above(it), fill) }
    }
}

// Exercise the server throttle and steering path without logging a client into the test world.
internal fun GameTestHelper.rollerDriver() = ServerPlayer(level.server, level,
    GameProfile(UUID.randomUUID(), "RollerRider"), ClientInformation.createDefault()).apply {
    connection = FakePlayerFactory.getMinecraft(this@rollerDriver.level).connection
}

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerPoolGameTests {
    private enum class Inlet(val accepts: Boolean = false) {
        OPEN(true), DRIVER(true), IDLE, OUTBOUND, LOW_BEAM, POST, SIDE_WALL, DIAGONAL, BACKWARDS, AIRBORNE
    }

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerPoolRider(test: GameTestHelper) = recover(test, Direction.EAST)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerPoolEmptyFamily(test: GameTestHelper) =
        recover(test, Direction.SOUTH, large = true, ridden = false, reverse = true)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerPoolNeedsPower(test: GameTestHelper) = recover(test, Direction.WEST, Inlet.IDLE)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerPoolRejectsOutflow(test: GameTestHelper) = recover(test, Direction.NORTH, Inlet.OUTBOUND)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerPoolChecksRiderHead(test: GameTestHelper) = recover(test, Direction.SOUTH, Inlet.LOW_BEAM)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerPoolChecksWideHull(test: GameTestHelper) = recover(test, Direction.WEST, Inlet.SIDE_WALL, large = true)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerPoolBetweenLanes(test: GameTestHelper) = recover(test, Direction.NORTH, Inlet.DIAGONAL)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerPoolRejectsStern(test: GameTestHelper) = recover(test, Direction.WEST, Inlet.BACKWARDS)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerPoolOnlyLiftsWetHull(test: GameTestHelper) = recover(test, Direction.SOUTH, Inlet.AIRBORNE)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerPoolDriverAtLip(test: GameTestHelper) = recover(test, Direction.SOUTH, Inlet.DRIVER)

    @JvmStatic
    @GameTest(template = "current_basin")
    fun rollerPoolChecksCentrePost(test: GameTestHelper) = recover(test, Direction.EAST, Inlet.POST)

    private fun recover(test: GameTestHelper, direction: Direction, inlet: Inlet = Inlet.OPEN,
                        large: Boolean = false, ridden: Boolean = true, reverse: Boolean = false) {
        val bank = BlockPos(9, 1, 9)
        val across = direction.clockWise
        test.rollerPool(bank, direction.opposite, 1, 8)
        val start = bank.above()
        val facing = if (reverse) direction.opposite else direction
        val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState().setValue(RollerConveyorBlock.HORIZONTAL_FACING, facing)
        fun row(first: BlockPos): RollerConveyorBlockEntity {
            repeat(6) { test.setBlock(first.relative(direction, it), state) }
            return test.getBlockEntity(if (reverse) first.relative(direction, 5) else first)
        }
        val deck = row(start)
        val other = if (inlet == Inlet.DIAGONAL) row(start.relative(across)) else null
        if (inlet == Inlet.POST) test.setBlock(start.above(), Blocks.IRON_BARS)
        if (inlet == Inlet.LOW_BEAM) test.setBlock(start.above(), Blocks.STONE)
        if (inlet == Inlet.SIDE_WALL) test.setBlock(start.relative(across), Blocks.STONE)
        val rpm = (direction.stepZ - direction.stepX) * when (inlet) {
            Inlet.IDLE -> 0f
            Inlet.OUTBOUND -> -64f
            else -> 64f
        }

        val player = when {
            !ridden -> null
            inlet == Inlet.DRIVER -> test.rollerDriver()
            else -> test.makeMockPlayer(GameType.SURVIVAL)
        }
        val item = if (large) ModItems.INFLATABLE_BOAT_2X2 else ModItems.INFLATABLE_BOAT_1X2
        val hull = ItemStack(item).apply { set(DataComponents.CUSTOM_NAME, Component.literal("River")) }
        val axis = Vec3.atLowerCornerOf(direction.normal)
        val side = Vec3.atLowerCornerOf(across.normal)
        val shore = Vec3.atBottomCenterOf(test.absolutePos(bank)).subtract(axis.scale(.5))
        val water = 8.0 / 9 - .0625 - .02
        val height = 1 + RollerDeckFace.UPPER.surface - .02
        val offset = when (inlet) {
            Inlet.POST -> .37
            Inlet.DIAGONAL -> -.75
            else -> .25
        }
        val distance = when (inlet) {
            Inlet.BACKWARDS, Inlet.AIRBORNE -> 1.125
            Inlet.DRIVER -> 1.07
            else -> 3.5
        }
        val elevation = if (inlet == Inlet.AIRBORNE) .078125 else .0
        val origin = shore.add(.0, water + elevation, .0).subtract(axis.scale(distance)).add(side.scale(offset))
        val yaw = when (inlet) {
            Inlet.BACKWARDS -> direction.opposite.toYRot()
            Inlet.OPEN, Inlet.DRIVER -> direction.toYRot() + if (ridden) 8f else 0f
            else -> direction.toYRot()
        }
        val velocity = if (inlet == Inlet.DRIVER) Vec3.ZERO else axis.scale(.48).add(side.scale(if (other == null) .0 else .24))
        var boarded = false

        fun watch(boat: InflatableBoat1x2Entity, tick: Int) {
            deck.setSpeed(rpm)
            other?.setSpeed(rpm)
            val inventory = checkNotNull(deck.inventory)
            if (player != null) check(player.vehicle === boat && boat.isAlive)
            if (player is ServerPlayer) player.zza = 1f
            val rel = boat.position().subtract(shore)
            if (!inlet.accepts) {
                check(!boat.onGround() && abs(rel.y - water) < .09 && inventory.transportedItems.isEmpty())
                if (tick > 22) {
                    check(boat.isInWater && rel.dot(axis) in -1.4..-.99)
                    test.succeed()
                    return
                }
            } else if (boat.isAlive) {
                if (rel.y > 1) {
                    check(abs(rel.y - height) < 1e-5 && boat.deltaMovement.y <= 1e-5)
                    if (rel.dot(axis) > -1) check(RaftPose.flat(boat.yRot).forward.dot(axis) > .999999)
                    boarded = true
                }
                if (player != null && rel.dot(axis) > 2) {
                    check(boarded && abs(rel.dot(side)) < 1e-5 && inventory.transportedItems.isEmpty())
                    player.stopRiding()
                    test.succeed()
                    return
                }
            } else if (inventory.transportedItems.isNotEmpty()) {
                val load = inventory.transportedItems.single().stack
                check(boarded && load.count == 1 && ItemStack.isSameItemSameComponents(load, hull))
                check(test.level.getEntitiesOfClass(InflatableBoat1x2Entity::class.java, test.bounds).none { it.isAlive })
                test.succeed()
                return
            }
            test.runAfterDelay(1) { watch(boat, tick + 1) }
        }

        test.runAfterDelay(5) {
            check(item.deploy(test.level, hull, origin, yaw, player, velocity))
            val boat = test.level.getEntitiesOfClass(InflatableBoat1x2Entity::class.java, test.bounds).single()
            watch(boat, 0)
        }
    }
}
