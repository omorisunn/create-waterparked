package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.contraptions.actors.seat.SeatEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.common.NeoForge
import net.neoforged.neoforge.event.entity.EntityJoinLevelEvent
import net.neoforged.neoforge.event.entity.EntityMountEvent
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.pool.BrassLifeguardChairBlock.Companion.ON_DUTY
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import java.util.function.Consumer

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object LifeguardSeatGameTests {
    private class Post(val test: GameTestHelper, x: Int = 4) {
        private val local = BlockPos(x, 2, 4)
        val world = test.level
        val pos = test.absolutePos(local)
        private val chair = ModBlocks.poolArchitecture.single { it.id.path == "brass_lifeguard_chair" }.get()
        init {
            test.setBlock(local.below(), Blocks.STONE)
            test.setBlock(local, chair)
        }

        fun sit(player: Player) {
            player.setPos(Vec3.atBottomCenterOf(pos.north()))
            val hit = BlockHitResult(Vec3.atCenterOf(pos), Direction.NORTH, pos, false)
            check(world.getBlockState(pos).useWithoutItem(world, player, hit).consumesAction())
        }

        fun checkDuty(rider: Player? = null) {
            val seats = world.getEntitiesOfClass(SeatEntity::class.java, AABB(pos))
            val state = world.getBlockState(pos)
            val occupied = rider != null
            check(state.getValue(ON_DUTY) == occupied)
            check(state.getAnalogOutputSignal(world, pos) == if (occupied) 15 else 0)
            if (rider == null) check(seats.isEmpty())
            else check(seats.single().passengers.single() === rider && rider.vehicle === seats.single())
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_rescue")
    fun oneGuardPerChairEvenDuringJoinCallbacks(test: GameTestHelper) {
        val first = Post(test)
        val other = Post(test, 6)
        val guard = test.makeMockPlayer(GameType.ADVENTURE).apply { abilities.mayBuild = false }
        val visitor = test.makeMockPlayer(GameType.SURVIVAL)
        var joins = 0
        val listener = Consumer<EntityJoinLevelEvent> { event ->
            if (event.level !== first.world || event.entity !is SeatEntity || event.entity.blockPosition() != first.pos)
                return@Consumer
            if (++joins == 1) {
                first.sit(visitor)
                check(!visitor.isPassenger)
                other.sit(visitor)
            }
        }
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent::class.java, listener)
        try {
            first.sit(guard)
        } finally {
            NeoForge.EVENT_BUS.unregister(listener)
        }
        check(joins == 1)
        first.checkDuty(guard)
        other.checkDuty(visitor)
        test.runAfterDelay(6) {
            first.checkDuty(guard)
            guard.stopRiding()
            test.runAfterDelay(6) {
                first.checkDuty()
                other.checkDuty(visitor)
                visitor.stopRiding()
                test.succeed()
            }
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_rescue")
    fun aCopiedDutyFlagClearsWithoutAWatchman(test: GameTestHelper) {
        val post = Post(test)
        val state = post.world.getBlockState(post.pos)
        post.world.setBlockAndUpdate(post.pos, state.setValue(ON_DUTY, true))
        test.runAfterDelay(7) {
            post.checkDuty()
            check(!post.world.blockTicks.hasScheduledTick(post.pos, state.block))
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "river_rescue")
    fun refusedSeatAndMountLeaveNoOccupantOrClaim(test: GameTestHelper) {
        val post = Post(test)
        val guard = test.makeMockPlayer(GameType.SURVIVAL)
        var spawns = 0
        var mounts = 0
        val denySeat = Consumer<EntityJoinLevelEvent> { event ->
            if (event.level === post.world && event.entity is SeatEntity && event.entity.blockPosition() == post.pos) {
                spawns++
                event.isCanceled = true
            }
        }
        val denyMount = Consumer<EntityMountEvent> { event ->
            if (event.entityMounting === guard && event.isMounting) {
                mounts++
                event.isCanceled = true
            }
        }
        NeoForge.EVENT_BUS.addListener(EntityJoinLevelEvent::class.java, denySeat)
        try {
            post.sit(guard)
            check(spawns == 1 && !guard.isPassenger)
            post.checkDuty()
        } finally {
            NeoForge.EVENT_BUS.unregister(denySeat)
        }
        NeoForge.EVENT_BUS.addListener(EntityMountEvent::class.java, denyMount)
        try {
            post.sit(guard)
            check(mounts == 1 && !guard.isPassenger)
            post.checkDuty()
        } finally {
            NeoForge.EVENT_BUS.unregister(denyMount)
        }
        post.sit(guard)
        post.checkDuty(guard)
        post.world.destroyBlock(post.pos, false)
        check(!guard.isPassenger)
        test.succeed()
    }
}
