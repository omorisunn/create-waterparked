package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity
import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.entity.ComparatorBlockEntity
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.parkwork.machine
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.gametest.FixturePrintGameTests.build
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object WavePoolGameTests {
    /** No creative motor, initial fluid tag or fake redstone. Use the printed
     * crank until the indicator lights, release two waves with the button. */
    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "print_attractions",timeoutTicks = 495,skyAccess = true)
    fun printWavePool(test: GameTestHelper) {
        val world = test.level
        test.build("wave_pool.nbt",436,46)
        fun at(x: Int,y: Int,z: Int) = test.absolutePos(BlockPos(x,y+1,z))
        val staff = test.makeMockPlayer(GameType.SURVIVAL)
        val root = at(5,4,5)
        val machine = checkNotNull(world.machine(root))
        val tank = world.getBlockEntity(root.below()) as FluidTankBlockEntity
        val crank = at(4,5,5)
        val pump = at(5,2,5)
        val button = at(6,5,5)
        val reader = at(5,4,4)
        val lamp = at(5,4,3)
        fun lit() = world.getBlockState(lamp).getValue(LIT)
        fun rpm() = abs((world.getBlockEntity(pump) as KineticBlockEntity).speed)
        fun storage() = machine.cycle.water+tank.tankInventory.fluidAmount
        fun report() = "pump ${rpm()} rpm, ${storage()} mB in station, ${machine.cycle.water} mB in paddle, lamp ${lit()}, " +
            "${world.getBlockState(reader)} reads ${(world.getBlockEntity(reader) as? ComparatorBlockEntity)?.outputSignal}"
        fun trace(point: Vec3) = world.clip(ClipContext(staff.eyePosition,point,
            ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,staff)).also {
            check(it.type == HitResult.Type.BLOCK && it.location.distanceTo(staff.eyePosition) <= 4.5)
        }
        fun hit(p: BlockPos) = trace(world.getBlockState(p).getShape(world,p).bounds().move(p).center).also {
            check(it.blockPos == p) { "Missed control $p. Hit ${it.blockPos}" }
        }
        for (p in listOf(at(5,1,4),at(6,1,5))) {
            staff.setPos(Vec3.atBottomCenterOf(BlockPos(p.x,p.y+1,root.z-2)))
            val target = trace(Vec3.atBottomCenterOf(p).add(.0,-.01,.0))
            check(target.blockPos.relative(target.direction) == p) { "Blocked bucket access to $p" }
        }
        staff.setPos(Vec3.atBottomCenterOf(at(4,5,4)))
        fun ball(x: Int,z: Int) = BeachBallEntity(ModEntityTypes.BEACH_BALL,world).also {
            it.setPos(Vec3.atBottomCenterOf(at(x,4,z)).add(.0,8.0/9-.375,.0))
            check(world.addFreshEntity(it))
        }
        val left = ball(4,8)
        val middle = ball(5,11)
        val inflatable = ModItems.INFLATABLE_BOAT_1X2
        val launch = Vec3.atBottomCenterOf(at(6,4,8)).add(.15,8.0/9-.02,.0)
        val boat = checkNotNull(inflatable.prepare(world,ItemStack(inflatable),launch,0f))
        check(world.addFreshEntity(boat))
        val rider = test.makeMockPlayer(GameType.SURVIVAL)
        rider.setPos(launch)
        check(rider.startRiding(boat))
        val start = left.z
        val parked = middle.z

        fun press() {
            check(machine.analog == 15 && machine.signal == 0 && lit()) { report() }
            check(world.getBlockState(button).useWithoutItem(world,staff,hit(button)).consumesAction())
            check(world.getBlockState(button).getValue(POWERED))
        }

        fun fill(turns: Int, release: () -> Unit) {
            check(turns < 48) { "Crank stalled. ${report()}" }
            if (!lit()) {
                check(world.getBlockState(crank).useItemOn(ItemStack.EMPTY,world,staff,MAIN_HAND,hit(crank)).consumesAction())
                test.runAfterDelay(4) {
                    check(rpm() == 32f) { report() }
                    fill(turns+1,release)
                }
                return
            }
            test.runAfterDelay(14) {
                check(rpm() == 0f && machine.cycle.water == 1000) { report() }
                release()
            }
        }
        test.runAfterDelay(45) {
            check(!lit() && storage() == 0 && rpm() == 0f) { report() }
            check(world.getBlockState(reader).`is`(Blocks.COMPARATOR)) { report() }
            for (x in 3..7) for (z in 6..14) {
                val p = at(x,4,z)
                check(if (x == 5 && z == 10) world.getBlockState(p).`is`(Blocks.GLASS)
                    else world.getFluidState(p).isSource && world.isEmptyBlock(p.above())) { "Blocked pool at $p" }
            }
            for (x in 5..6) for (z in 4..5) check(world.getFluidState(at(x,1,z)).isSource)
            fill(0) {
                val before = storage()
                press()
                test.runAfterDelay(26) {
                    check(!lit() && storage() == before-1000) { "First stroke from $before mB. "+report() }
                    check(left.z > start+.4 && boat.z > start+.3 && middle.z == parked) {
                        "After stroke, left ${left.position()}, right ${boat.position()} yaw ${boat.yRot} ${boat.boundingBox} carrying ${boat.isVehicle}, shielded ${middle.position()}"
                    }
                    fill(0) {
                        val second = storage()
                        press()
                        test.runAfterDelay(24) {
                            check(storage() == second-1000 && middle.z == parked) { "Second stroke from $second mB. "+report() }
                            rider.stopRiding()
                            test.succeed()
                        }
                    }
                }
            }
        }
    }
}
