package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllDisplayTargets
import com.simibubi.create.AllItems
import com.simibubi.create.api.behaviour.display.DisplaySource
import com.simibubi.create.content.kinetics.motor.CreativeMotorBlockEntity
import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlockEntity
import com.simibubi.create.content.redstone.displayLink.DisplayLinkContext
import com.simibubi.create.content.redstone.displayLink.target.DisplayTargetStats
import com.simibubi.create.content.trains.display.FlapDisplayBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.world.InteractionHand
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.InteractionHand.OFF_HAND
import net.minecraft.world.InteractionResult
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.context.UseOnContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.ComparatorBlockEntity
import net.minecraft.world.level.block.entity.SignBlockEntity
import net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWER
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.park.ParkSplash
import net.omori_sunny.create_waterparked.content.park.WaterBalloonEntity
import net.omori_sunny.create_waterparked.content.park.WaterBlasterItem
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModDisplaySources
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.content.river.BrassRiverSprintTargetBlock.Companion.PHASE
import net.omori_sunny.create_waterparked.content.river.RiverSprint
import net.omori_sunny.create_waterparked.content.river.RiverSprintBlockEntity
import net.omori_sunny.create_waterparked.content.river.SprintPhase
import kotlin.math.atan2
import kotlin.math.hypot

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RiverSprintGameTests {
    private val face = Direction.SOUTH
    private val target = BlockPos(9, 3, 3)
    private val block get() = ModBlocks.BRASS_RIVER_SPRINT_TARGET.get()

    internal fun aim(player: Player, front: Vec3) {
        player.vehicle?.positionRider(player)
        val aim = front.subtract(player.eyePosition)
        player.yRot = Math.toDegrees(atan2(-aim.x, aim.z)).toFloat()
        player.xRot = -Math.toDegrees(atan2(aim.y, hypot(aim.x, aim.z))).toFloat()
    }

    internal fun fire(player: Player, front: Vec3, hand: InteractionHand) {
        val gun = ModItems.BRASS_WATER_BLASTER
        val stack = player.getItemInHand(hand)
        val before = WaterBlasterItem.water(stack)
        val world = player.level()
        aim(player, front)
        check(!player.cooldowns.isOnCooldown(gun))
        gun.use(world, player, hand)
        gun.releaseUsing(stack, world, player, gun.getUseDuration(stack, player) - 20)
        player.stopUsingItem()
        check(WaterBlasterItem.water(stack) == before - WaterBlasterItem.SHOT)
    }

    private class Lane(val test: GameTestHelper) {
        val world = test.level
        val pos = test.absolutePos(target)
        val state get() = world.getBlockState(pos)
        val phase get() = state.getValue(PHASE)
        val front = Vec3.atCenterOf(pos).relative(face, .5)
        val hit = BlockHitResult(front, face, pos, false)
        val lamp = ModBlocks.poolArchitecture.single { it.id.path == "brass_tide_lamp" }.get()

        init {
            val origin = test.absolutePos(BlockPos.ZERO)
            for (x in 1..17) for (z in 3..9) for (y in 1..2) {
                val wall = y == 1 || x == 1 || x == 17 || z == 3 || z == 9
                val tile = if (wall) Blocks.PRISMARINE else Blocks.WATER
                world.setBlock(origin.offset(x, y, z), tile.defaultBlockState(), Block.UPDATE_CLIENTS)
            }
            test.setBlock(target, block.defaultBlockState().setValue(HORIZONTAL_FACING, face))
            for (i in 1..2) test.setBlock(target.above(i), lamp)
        }

        fun guest() = test.makeMockPlayer(GameType.ADVENTURE).apply {
            abilities.mayBuild = false
            setPos(Vec3.atBottomCenterOf(pos.west(3)))
            setOnGround(true)
        }

        fun launch(x: Int, large: Boolean = false, east: Boolean = true): InflatableBoat1x2Entity {
            val type = if (large) ModEntityTypes.INFLATABLE_BOAT_2X2 else ModEntityTypes.INFLATABLE_BOAT_1X2
            val hull = checkNotNull(type.create(world))
            hull.yRot = if (east) -90f else 90f
            hull.setPos(Vec3.atBottomCenterOf(test.absolutePos(BlockPos(x, 2, 6))).add(.0, .82, .0))
            check(world.addFreshEntity(hull))
            return hull
        }

        fun jet(east: Boolean) {
            val dir = if (east) Direction.EAST else Direction.WEST
            val nozzle = BlockPos(if (east) 1 else 17, 2, 6)
            val motor = nozzle.relative(dir.clockWise)
            test.setBlock(nozzle, ModBlocks.BRASS_CURRENT_JET.get().defaultBlockState().setValue(HORIZONTAL_FACING, dir))
            test.setBlock(motor, AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(FACING, dir.counterClockWise))
            test.getBlockEntity<CreativeMotorBlockEntity>(motor).generatedSpeed.setValue(if (east) 32 else 24)
        }

        fun blaster(player: Player, off: Boolean = false) {
            val hand = if (off) OFF_HAND else MAIN_HAND
            val stack = ItemStack(ModItems.BRASS_WATER_BLASTER).apply { set(ModDataComponents.BLASTER_WATER, 50) }
            player.setItemInHand(hand, stack)
            fire(player, front, hand)
        }

        fun balloon(player: Player) {
            val balloon = WaterBalloonEntity(ModEntityTypes.WATER_BALLOON, world)
            balloon.owner = player
            balloon.setPos(front.relative(face, .75))
            balloon.deltaMovement = Vec3(.0, .0, -1.0)
            check(world.addFreshEntity(balloon))
            balloon.tick()
            check(balloon.isRemoved)
        }

        fun checkState(expected: SprintPhase) {
            check(phase == expected) { "Expected $expected at $pos, found $phase" }
            check(state.getAnalogOutputSignal(world, pos) == expected.progress)
            check(state.getSignal(world, pos, Direction.EAST) == if (expected.won) expected.progress else 0)
            check(state.getSignal(world, pos, Direction.DOWN) == expected.progress)
            test.assertBlockProperty(target.above(), POWER, expected.progress)
            test.assertBlockProperty(target.above(2), POWER, (expected.progress - 3).coerceAtLeast(0))
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_sprint", timeoutTicks = 180)
    fun twoRidersOnAFamilyRaft(test: GameTestHelper) = drift(test, true)

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_sprint", timeoutTicks = 180)
    fun soloRiderReturningUpstream(test: GameTestHelper) = drift(test, false)

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_sprint", timeoutTicks = 180)
    fun reloadDuringFinishClearsDisplaysAndAdmitsAnotherCrew(test: GameTestHelper) =
        drift(test, family = false, reloadDuringFinish = true)

    /** Feed both faces of an oak sign and a pair of cog-driven boards through separate links. */
    private class TimeBoard(private val lane: Lane) {
        val marker = lane.test.getBlockEntity<RiverSprintBlockEntity>(target)
        private val source = ModDisplaySources.RIVER_SPRINT_TIME.get()
        private val mount = target.north()
        private val link: DisplayLinkBlockEntity
        private val sign: SignBlockEntity
        private val flaps: FlapDisplayBlockEntity

        init {
            val test = lane.test
            check(source in DisplaySource.getAll(lane.world, lane.pos))
            test.setBlock(mount, AllBlocks.DISPLAY_LINK.get().defaultBlockState().setValue(FACING, Direction.NORTH))
            link = test.getBlockEntity(mount)
            val board = mount.east(2).north()
            test.setBlock(board.below(), Blocks.STONE)
            test.setBlock(board, Blocks.OAK_SIGN)
            sign = test.getBlockEntity(board)
            link.target(test.absolutePos(board))
            link.activeSource = source
            link.tickSource()
            check(link.sourcePosition == lane.pos && link.activeTarget === AllDisplayTargets.SIGN.get())
            expect("")

            val panel = BlockPos(3, 4, 1)
            val state = AllBlocks.DISPLAY_BOARD.get().defaultBlockState().setValue(HORIZONTAL_FACING, Direction.SOUTH)
            test.setBlock(panel, state)
            test.setBlock(panel.east(), state)
            flaps = test.getBlockEntity(panel)
            val gear = panel.west()
            test.setBlock(gear, AllBlocks.COGWHEEL.get().defaultBlockState().setValue(AXIS, Direction.Axis.Z))
            test.setBlock(gear.south(), AllBlocks.CREATIVE_MOTOR.get().defaultBlockState().setValue(FACING, Direction.NORTH))
            test.getBlockEntity<CreativeMotorBlockEntity>(gear.south()).generatedSpeed.setValue(64)
            test.setBlock(target.west(), AllBlocks.DISPLAY_LINK.get().defaultBlockState().setValue(FACING, Direction.WEST))
            val reader = test.getBlockEntity<DisplayLinkBlockEntity>(target.west())
            reader.target(test.absolutePos(panel.east()))
            reader.activeSource = source
            reader.sourceConfig.putString("Label", "A")
        }

        fun lock(locked: Boolean) = lane.test.setBlock(mount.west(), if (locked) Blocks.REDSTONE_BLOCK else Blocks.AIR)

        fun expect(value: String) {
            for (front in listOf(true, false)) {
                val text = sign.getText(front).getMessage(0, false).string
                check(text == value) { "Expected sign '$value', found '$text'" }
            }
        }

        fun verifyFlaps(value: String) {
            val context = DisplayLinkContext(lane.world, link)
            fun row(width: Int): List<String> {
                val stats = DisplayTargetStats(1, width, AllDisplayTargets.DISPLAY_BOARD.get())
                return source.provideFlapDisplayText(context, stats).single().map { it.string }
            }
            check(row(5) == listOf(value))
            link.sourceConfig.putString("Label", "A")
            check(row(7) == listOf("A ", value))
            check(row(2) == listOf("A ", ""))
            link.sourceConfig.remove("Label")

            check(flaps.isController && flaps.xSize == 2 && flaps.isRunning) {
                "No driven display at ${flaps.blockPos}, width ${flaps.xSize}, ${flaps.speed} RPM"
            }
            val registry = lane.world.registryAccess()
            val row = flaps.getLines().first().sections.map { section ->
                Component.Serializer.fromJson(section.write(registry).getString("Text"), registry)?.string
            }
            check(row == listOf("A ", value)) { "Expected label and '$value' on the board, found $row" }
        }
    }

    private fun drift(test: GameTestHelper, family: Boolean, reloadDuringFinish: Boolean = false) {
        val lane = Lane(test)
        val board = TimeBoard(lane)
        if (reloadDuringFinish) test.setBlock(target.east(), Blocks.COMPARATOR.defaultBlockState()
            .setValue(HORIZONTAL_FACING, Direction.WEST))
        val boat = lane.launch(if (family) 5 else 13, family, family)
        val first = lane.guest()
        val second = if (family) lane.guest() else first
        check(first.startRiding(boat))
        if (family) check(second.startRiding(boat))
        val start = lane.world.gameTime
        lane.blaster(first)
        lane.checkState(if (family) SprintPhase.TO_RIGHT else SprintPhase.TO_LEFT)
        lane.jet(family)
        var finished = -1
        var reading = ""
        for (tick in 1..150) test.runAfterDelay(tick.toLong()) {
            first.cooldowns.tick()
            if (finished < 0 && lane.phase.ready && tick >= 26) {
                lane.checkState(if (family) SprintPhase.HIT_RIGHT else SprintPhase.HIT_LEFT)
                if (family) board.lock(true)
                lane.blaster(second, off = family)
                check(lane.phase.won) { "No finish from ${boat.position()} at tick $tick" }
                lane.checkState(lane.phase)
                finished = tick
                val elapsed = (lane.world.gameTime - start).toInt()
                check(board.marker.lastTicks == elapsed)
                reading = RiverSprint.time(elapsed)
                check(reading.isNotEmpty())
                if (family) {
                    board.expect("")
                    board.lock(false)
                }
                board.expect(reading)
                board.verifyFlaps(reading)
                check(board.marker.saveCustomOnly(lane.world.registryAccess()).isEmpty)
                lane.balloon(first)
                check(lane.phase.won)
            }
            if (finished > 0 && reloadDuringFinish && tick == finished + 6) {
                check(lane.world.blockTicks.hasScheduledTick(lane.pos, block))
                check(test.getBlockEntity<ComparatorBlockEntity>(target.east()).outputSignal == lane.phase.progress)
                lane.world.scheduleTick(lane.pos, Blocks.STONE, 36)
                lane.world.scheduleTick(lane.pos.east(2), block, 36)
                board.marker.onChunkUnloaded()
                board.marker.onLoad()
                check(board.marker.lastTicks == 0)
                check(lane.state.getSignal(lane.world, lane.pos, Direction.DOWN) == 0)
            }
            if (finished > 0 && tick - finished == (if (reloadDuringFinish) 9 else 42)) {
                if (reloadDuringFinish) {
                    board.expect("")
                    board.verifyFlaps("")
                    check(lane.world.blockTicks.hasScheduledTick(lane.pos, Blocks.STONE))
                    check(lane.world.blockTicks.hasScheduledTick(lane.pos.east(2), block))
                }
                lane.checkState(SprintPhase.IDLE)
                lane.balloon(lane.guest())
                board.expect(if (reloadDuringFinish) "" else reading) // stray shots cannot erase a time
                if (family) {
                    board.marker.onChunkUnloaded()
                    board.marker.onLoad()
                } else {
                    val guest = lane.guest()
                    check(guest.startRiding(lane.launch(13)))
                    lane.balloon(guest)
                    lane.checkState(SprintPhase.TO_LEFT)
                    board.expect("")
                    guest.stopRiding()
                }
            }
            if (finished > 0 && reloadDuringFinish && tick == finished + 16) {
                lane.checkState(SprintPhase.IDLE)
                check(test.getBlockEntity<ComparatorBlockEntity>(target.east()).outputSignal == 0)
            }
            if (tick == 150) {
                board.expect("")
                board.verifyFlaps("")
                check(board.marker.lastTicks == 0)
                check(finished in 26..100) { "Never crossed the target at ${lane.pos}, ${boat.position()} ${lane.phase}" }
                lane.checkState(SprintPhase.IDLE)
                check(!lane.world.blockTicks.hasScheduledTick(lane.pos, block))
                test.succeed()
            }
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_sprint", timeoutTicks = 235)
    fun helperAddsTwoSecondsOnlyOnce(test: GameTestHelper) {
        val lane = Lane(test)
        val boat = lane.launch(5)
        val rider = lane.guest()
        val helper = lane.guest()
        check(rider.startRiding(boat))
        lane.balloon(helper)
        lane.checkState(SprintPhase.IDLE)
        lane.balloon(rider)
        lane.balloon(helper)
        lane.checkState(SprintPhase.TO_RIGHT)
        test.runAfterDelay(12) { lane.balloon(helper) }
        test.runAfterDelay(75) { lane.balloon(helper) }
        test.runAfterDelay(166) { lane.checkState(SprintPhase.TO_RIGHT) }
        test.runAfterDelay(204) {
            lane.checkState(SprintPhase.IDLE)
            lane.balloon(rider)
            lane.checkState(SprintPhase.TO_RIGHT)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_sprint", timeoutTicks = 200)
    fun simultaneousHitsCannotStealOrExtendARun(test: GameTestHelper) {
        val lane = Lane(test)
        val a = lane.guest()
        val b = lane.guest()
        check(a.startRiding(lane.launch(5)) && b.startRiding(lane.launch(13)))
        lane.balloon(a)
        lane.balloon(b)
        lane.balloon(lane.guest())
        lane.checkState(SprintPhase.TO_RIGHT)
        test.runAfterDelay(24) {
            lane.blaster(b)
            lane.checkState(SprintPhase.TO_RIGHT)
        }
        test.runAfterDelay(167) {
            lane.checkState(SprintPhase.IDLE)
            lane.balloon(b)
            lane.checkState(SprintPhase.TO_LEFT)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_sprint")
    fun requireClearFrontRealSourcesAndAnOccupiedRaft(test: GameTestHelper) {
        val lane = Lane(test)
        val a = lane.guest()
        val boat = lane.launch(5)
        check(a.startRiding(boat))
        test.setBlock(target.south(), Blocks.GLASS)
        lane.blaster(a)
        lane.checkState(SprintPhase.IDLE)
        test.setBlock(target.south(), Blocks.AIR)
        ParkSplash.burst(lane.world, a, lane.front, null)
        ParkSplash.burst(lane.world, a, lane.front, lane.hit.withDirection(Direction.NORTH))
        lane.checkState(SprintPhase.IDLE)
        lane.balloon(a)
        lane.checkState(SprintPhase.TO_RIGHT)
        val cell = BlockPos(5, 2, 6)
        test.setBlock(cell, Blocks.PRISMARINE_SLAB.defaultBlockState().setValue(WATERLOGGED, true))
        test.runAfterDelay(8) {
            lane.checkState(SprintPhase.IDLE)
            test.setBlock(cell, Blocks.WATER)
            boat.setPos(Vec3.atBottomCenterOf(test.absolutePos(cell)).add(.0, .82, .0))
            lane.balloon(a)
            lane.checkState(SprintPhase.TO_RIGHT)
            a.stopRiding()
        }
        test.runAfterDelay(16) {
            lane.checkState(SprintPhase.IDLE)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_sprint")
    fun copiedSignalAndWrenchCannotReplayAWin(test: GameTestHelper) {
        val lane = Lane(test)
        val builder = test.makeMockPlayer(GameType.SURVIVAL)
        val guest = lane.guest()
        fun wrench(player: Player) = UseOnContext(player, MAIN_HAND, lane.hit)
        guest.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack())
        builder.setItemInHand(MAIN_HAND, AllItems.WRENCH.asStack())
        check(block.onWrenched(lane.state, wrench(guest)) == InteractionResult.FAIL)
        check(guest.startRiding(lane.launch(5)))
        lane.balloon(guest)
        check(block.onWrenched(lane.state, wrench(builder)) == InteractionResult.FAIL)
        check(block.onSneakWrenched(lane.state, wrench(guest)) == InteractionResult.FAIL)
        val be = test.getBlockEntity<RiverSprintBlockEntity>(target)
        val copied = lane.state.setValue(PHASE, SprintPhase.GOLD)
        check(block.filterStates(null, copied).getValue(PHASE) == SprintPhase.IDLE)
        check(be.saveCustomOnly(lane.world.registryAccess()).isEmpty)
        test.setBlock(target, Blocks.AIR)
        test.setBlock(target, copied)
        check(lane.state.getSignal(lane.world, lane.pos, Direction.DOWN) == 0)
        test.runAfterDelay(6) {
            lane.checkState(SprintPhase.IDLE)
            check(block.onWrenched(lane.state, wrench(builder)).consumesAction())
            check(lane.state.getValue(HORIZONTAL_FACING) == face.clockWise)
            check(lane.state.block === block && guest.mainHandItem.`is`(AllItems.WRENCH.get()))
            test.succeed()
        }
    }
}
