package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.entity.EntityType
import net.minecraft.world.level.GameType
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.parkwork.DivingPlatform
import net.omori_sunny.create_waterparked.content.parkwork.DivingPlatform.Action.*
import net.omori_sunny.create_waterparked.content.pool.BrassSpringboardBlock
import net.omori_sunny.create_waterparked.content.pool.PoolLane
import net.omori_sunny.create_waterparked.content.pool.SpringboardFlight
import net.minecraft.core.Direction

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object SpringboardLaneGameTests {
    @JvmStatic
    @GameTest(template = "skipjack", batch = "springboard")
    fun toggleCancelAndRelease(test: GameTestHelper) {
        val level = test.level
        val relative = BlockPos(3, 4, 4)
        val tip = test.absolutePos(relative)
        val player = test.makeMockPlayer(GameType.SURVIVAL)
        player.setPos(Vec3.atCenterOf(tip))
        player.setOnGround(true)
        fun key(id: Int, action: DivingPlatform.Action, tick: Long) = DivingPlatform.input(player,id,action,tick)
        check(!key(1,CHARGE,0))
        check(!key(1,RELEASE,0))
        check(key(1,ENTER,1))
        val target = checkNotNull(DivingPlatform.target(player))
        check(target.feet == Vec3.atCenterOf(tip) && target.yaw == Direction.EAST.toYRot())
        check(key(1,CANCEL,20) && DivingPlatform.target(player) == null)
        check(key(2,ENTER,21) && key(2,CHARGE,21) && key(2,CANCEL,55))
        check(!key(2,RELEASE,56))
        check(player.deltaMovement == Vec3.ZERO && DivingPlatform.session(player) == null)
        check(key(3,ENTER,57))
        check(!key(3,RELEASE,60) && player.deltaMovement == Vec3.ZERO)
        check(key(4,ENTER,61) && key(4,CHARGE,130))
        check(level.getBlockState(tip).getValue(BrassSpringboardBlock.FLEX) == BrassSpringboardBlock.Flex.LOADED)
        check(level.getBlockEntity(tip) != null)
        // A mock player is absent from the spatial index. The charge itself
        // must carry the lip past every ordinary eight-tick contact check.
        val loaded = level.getBlockState(tip)
        loaded.tick(level,tip,level.random)
        check(level.getBlockState(tip) == loaded && DivingPlatform.chargingTip(level,tip))
        check(!key(3,CANCEL,131) && !key(2,RELEASE,132))
        check(key(4,CHARGE,133) && key(4,RELEASE,136))
        check(level.getBlockState(tip).getValue(BrassSpringboardBlock.FLEX) == BrassSpringboardBlock.Flex.REBOUND)
        check(!DivingPlatform.chargingTip(level,tip))
        check(player.deltaMovement == SpringboardFlight.impulse(Direction.EAST,.3))
        check(!key(4,RELEASE,137) && DivingPlatform.session(player) == null)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "skipjack", batch = "springboard")
    fun occupiedPoolStopsAtFirstSwimmer(test: GameTestHelper) {
        val relative = BlockPos(3, 4, 4)
        val first = test.spawn(EntityType.PIG, relative.east(2))
        val second = test.spawn(EntityType.PIG, relative.east(3))
        var checked = 0
        val volume = AABB(test.absolutePos(relative.east(2))).inflate(1.5)
        check(PoolLane.occupied(test.level, volume) { checked++; true })
        check(checked == 1)
        first.discard()
        second.discard()
        test.succeed()
    }
}
