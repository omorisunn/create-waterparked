package net.omori_sunny.create_waterparked.gametest

import net.minecraft.commands.arguments.EntityAnchorArgument
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.effect.MobEffects
import net.minecraft.world.entity.player.Player
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.minecraft.world.ticks.LevelChunkTicks
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.park.RescueAid
import net.omori_sunny.create_waterparked.content.park.RescueRingEntity
import net.omori_sunny.create_waterparked.content.pool.ReelLine
import net.omori_sunny.create_waterparked.content.pool.BrassRescueReelBlock.Companion.PHASE
import net.omori_sunny.create_waterparked.content.pool.ReelPhase
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import java.util.UUID

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RescueReelGameTests {
    private val reel = BlockPos(3, 3, 9)

    private class Basin(val test: GameTestHelper) {
        val level = test.level
        val spool = test.absolutePos(reel)
        private val swimmers = mutableListOf<Player>()
        val operator = test.makeMockPlayer(GameType.ADVENTURE).apply {
            abilities.mayBuild = false
            setPos(Vec3.atBottomCenterOf(spool.west()))
        }

        init {
            for (x in 3..15) for (z in 6..12) for (y in 1..3) {
                val side = x == 3 || x == 15 || z == 6 || z == 12
                val material = if (side || y == 1) Blocks.STONE else Blocks.WATER
                level.setBlock(test.absolutePos(BlockPos(x, y, z)), material.defaultBlockState(), Block.UPDATE_CLIENTS)
            }
            val block = ModBlocks.poolArchitecture.single { it.id.path == "brass_rescue_reel" }.get()
            test.setBlock(reel, block.defaultBlockState().setValue(HORIZONTAL_FACING, Direction.EAST))
        }

        fun guest(x: Int, z: Int, air: Int): Player = test.makeMockPlayer(GameType.ADVENTURE).apply {
            setPos(Vec3.atBottomCenterOf(test.absolutePos(BlockPos(x, 2, z))).add(.0, .1, .0))
            check(level.addFreshEntity(this))
            swimmers.add(this)
            baseTick()
            check(isInWater) { "Dry test swimmer" }
            airSupply = air
        }

        fun use(player: Player = operator, pos: BlockPos = spool): RescueRingEntity {
            val hit = BlockHitResult(Vec3.atCenterOf(pos), Direction.WEST, pos, false)
            check(level.getBlockState(pos).useWithoutItem(level, player, hit).consumesAction())
            return checkNotNull(ReelLine.at(level, pos)) { "No ring held after right click" }
        }

        fun cast(point: Vec3, ring: RescueRingEntity = use(), player: Player = operator) {
            check(ring.held && ring.owner === player && player.mainHandItem.isEmpty)
            player.lookAt(EntityAnchorArgument.Anchor.EYES, point)
            ReelLine.throwHeld(player, ring.id, ring.uuid)
            check(!ring.held && ring.isAlive)
            check(ring.deltaMovement.normalize().dot(player.lookAngle) > .999)
            val velocity = ring.deltaMovement
            player.yRot += 90f
            ReelLine.throwHeld(player, ring.id, ring.uuid)
            check(velocity == ring.deltaMovement) { "A second packet redirected the ring in flight" }
            for (step in 1..40) {
                if (!ring.isAlive) break
                ring.tick()
            }
            check(ring.isRemoved && player.mainHandItem.isEmpty)
        }

        fun miss() = cast(operator.eyePosition.add(.0, 6.0, .0))

        fun expect(phase: ReelPhase) {
            val state = level.getBlockState(spool)
            check(state.getValue(PHASE) == phase) { "Expected $phase, saw $state" }
            check(state.getAnalogOutputSignal(level, spool) == if (phase == ReelPhase.REWINDING) 15 else 0)
        }

        fun clear() = swimmers.forEach { it.discard() }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_rescue")
    fun onlyTheFirstSwimmerInTheActualFlightPathGetsAir(test: GameTestHelper) {
        val basin = Basin(test)
        try {
            val target = basin.guest(7, 9, 120)
            val behind = basin.guest(9, 9, 2)
            val beside = basin.guest(7, 10, 1)
            val ring = basin.use()
            basin.expect(ReelPhase.OUT)
            repeat(6) { ring.tick() }
            check(ring.held && target.airSupply == 120 && ring.spool == basin.spool)
            basin.cast(target.eyePosition, ring)
            basin.expect(ReelPhase.REWINDING)
            check(target.airSupply == 270)
            check(target.getEffect(MobEffects.WATER_BREATHING)?.duration == RescueAid.BREATHING_TICKS)
            check(behind.airSupply == 2 && beside.airSupply == 1)
        } finally {
            basin.clear()
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_rescue")
    fun onlyTheHolderMayThrowAndOldRequestsExpire(test: GameTestHelper) {
        val basin = Basin(test)
        val other = test.makeMockPlayer(GameType.CREATIVE)
        other.setPos(Vec3.atBottomCenterOf(basin.spool.west(2)))
        val first = basin.use()
        check(basin.use(other) === first)
        ReelLine.throwHeld(other, first.id, first.uuid)
        ReelLine.throwHeld(basin.operator, first.id, UUID.randomUUID())
        check(first.held && first.owner === basin.operator)
        val second = reel.north(2)
        test.setBlock(second, test.getBlockState(reel).setValue(PHASE, ReelPhase.READY))
        val pos = test.absolutePos(second)
        test.getBlockState(second).useWithoutItem(basin.level, basin.operator,
            BlockHitResult(Vec3.atCenterOf(pos), Direction.WEST, pos, false))
        test.assertBlockProperty(second, PHASE, ReelPhase.READY)
        basin.operator.isShiftKeyDown = true
        first.tick()
        check(first.isRemoved)
        basin.expect(ReelPhase.READY)
        basin.operator.isShiftKeyDown = false
        val next = basin.use()
        ReelLine.throwHeld(basin.operator, first.id, first.uuid)
        ReelLine.throwHeld(basin.operator, next.id, first.uuid)
        check(next.held)
        test.setBlock(reel, Blocks.AIR)
        check(next.isRemoved && basin.operator.mainHandItem.isEmpty)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_rescue")
    fun lostHandsAndCopiedStationsReleaseTheRing(test: GameTestHelper) {
        val basin = Basin(test)
        fun cancel(change: Player.() -> Unit) {
            val ring = basin.use()
            basin.operator.change()
            ring.tick()
            check(ring.isRemoved)
            basin.expect(ReelPhase.READY)
        }
        cancel { inventory.selected = 1 }
        cancel { inventory.setItem(inventory.selected, ItemStack(Items.STICK)) }
        check(basin.operator.mainHandItem.`is`(Items.STICK))
        basin.operator.inventory.setItem(1, ItemStack.EMPTY)
        cancel { setPos(Vec3.atCenterOf(basin.spool.east(10))) }
        basin.operator.setPos(Vec3.atBottomCenterOf(basin.spool.west()))
        cancel { discard() }
        test.setBlock(reel, test.getBlockState(reel).setValue(PHASE, ReelPhase.OUT))
        test.runAfterDelay(ReelPhase.OUT.ticks + 2L) {
            basin.expect(ReelPhase.READY)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_rescue")
    fun theLineClearsItsOwnGuideInEveryDirection(test: GameTestHelper) {
        val basin = Basin(test)
        val block = test.getBlockState(reel).block
        val centre = BlockPos(9, 3, 9)
        val pos = test.absolutePos(centre)
        val hand = test.makeMockPlayer(GameType.SURVIVAL)
        test.setBlock(centre.below(), Blocks.STONE)
        try {
            for (direction in Direction.Plane.HORIZONTAL) {
                val aim = centre.relative(direction, 2)
                val swimmer = basin.guest(aim.x, aim.z, 40)
                test.setBlock(centre, block.defaultBlockState().setValue(HORIZONTAL_FACING, direction))
                hand.setPos(Vec3.atBottomCenterOf(pos.relative(direction.opposite)))
                basin.cast(swimmer.eyePosition, basin.use(hand, pos), hand)
                check(swimmer.airSupply == 190) { "Blocked line facing $direction" }
                swimmer.discard()
                test.setBlock(centre, Blocks.AIR)
            }
        } finally {
            basin.clear()
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_rescue")
    fun placingAReelAgainstLivePowerDoesNotCast(test: GameTestHelper) {
        val basin = Basin(test)
        val ready = test.getBlockState(reel)
        test.setBlock(reel, Blocks.AIR)
        test.setBlock(reel.west(), Blocks.REDSTONE_BLOCK)
        try {
            val guest = basin.guest(8, 9, 50)
            test.setBlock(reel, ready)
            test.setBlock(reel.north(), Blocks.STONE)
            basin.expect(ReelPhase.READY)
            check(guest.airSupply == 50)
            test.setBlock(reel.west(), Blocks.AIR)
            test.setBlock(reel.west(), Blocks.REDSTONE_BLOCK)
            basin.expect(ReelPhase.READY)
            check(guest.airSupply == 50)
        } finally {
            basin.clear()
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_rescue", timeoutTicks = 120)
    fun aReplacementReelUsesItsOwnCooldown(test: GameTestHelper) {
        val basin = Basin(test)
        val level = test.level
        val pos = basin.spool
        val ready = level.getBlockState(pos)
        val block = ready.block
        val queue = level.chunkSource.getChunkNow(pos.x shr 4, pos.z shr 4)!!.blockTicks as LevelChunkTicks<*>
        fun checkDelay(phase: ReelPhase) {
            basin.expect(phase)
            val tick = queue.all.filter { it.type() === block && it.pos() == pos }.toList().single()
            check(tick.triggerTick() == level.gameTime + phase.ticks)
        }
        level.scheduleTick(pos, Blocks.GLASS, 150)
        level.scheduleTick(pos.north(), block, 150)
        basin.miss()
        checkDelay(ReelPhase.MISSED)
        test.setBlock(reel, Blocks.AIR)
        check(!level.blockTicks.hasScheduledTick(pos, block))
        check(level.blockTicks.hasScheduledTick(pos, Blocks.GLASS))
        check(level.blockTicks.hasScheduledTick(pos.north(), block))
        test.setBlock(reel, ready)
        try {
            val swimmer = basin.guest(7, 9, 25)
            basin.cast(swimmer.eyePosition)
            check(swimmer.airSupply == 175)
            checkDelay(ReelPhase.REWINDING)
        } finally {
            basin.clear()
        }
        test.runAfterDelay(43) {
            basin.expect(ReelPhase.REWINDING)
            test.setBlock(reel, Blocks.AIR)
            test.setBlock(reel, ready)
            basin.miss()
            checkDelay(ReelPhase.MISSED)
            test.runAfterDelay(43) {
                basin.expect(ReelPhase.READY)
                test.succeed()
            }
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_rescue", timeoutTicks = 90)
    fun holdingCanSpanMultipleWatchdogTicks(test: GameTestHelper) {
        val basin = Basin(test)
        val ring = basin.use()
        test.runAfterDelay(47) {
            basin.expect(ReelPhase.OUT)
            check(ring.held && ring.isAlive)
            basin.operator.isShiftKeyDown = true
        }
        test.runAfterDelay(50) {
            basin.expect(ReelPhase.READY)
            check(ring.isRemoved)
            test.succeed()
        }
    }
}
