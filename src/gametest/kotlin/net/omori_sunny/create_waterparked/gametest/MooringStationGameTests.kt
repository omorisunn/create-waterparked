package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import net.minecraft.core.BlockPos
import net.minecraft.core.component.DataComponents
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerPlayer
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.entity.Entity
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.dock.BrassRaftDockBlockEntity
import net.omori_sunny.create_waterparked.content.parkwork.machine
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat1x2Entity
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.gametest.FixturePrintGameTests.build
import net.omori_sunny.create_waterparked.gametest.SweeperGameTests.registerGuest
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object MooringStationGameTests {
    /** Print the full river. The one water wheel has to run all four
     * currents and refill the stop without a creative motor or fluid. */
    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "print_attractions",timeoutTicks = 1100,skyAccess = true)
    fun printRiverLanding(test: GameTestHelper) {
        val world = test.level
        test.build("river_landing.nbt",735,77)
        fun at(x: Int,y: Int,z: Int) = test.absolutePos(BlockPos(x,y+1,z))
        val area = AABB.encapsulatingFullBlocks(at(3,3,6),at(13,6,16))
        val dock = at(3,4,8)
        val rack = world.getBlockEntity(dock) as BrassRaftDockBlockEntity
        val jet = checkNotNull(world.machine(at(8,4,16)))
        val lever = at(9,4,16)
        val centre = Vec3.atBottomCenterOf(at(8,4,11))
        val staff = test.makeMockPlayer(GameType.SURVIVAL)
        fun speed(x: Int,y: Int,z: Int, rpm: Float = 16f) {
            val pos = at(x,y,z)
            val motor = world.getBlockEntity(pos) as? KineticBlockEntity
            check(motor != null && abs(motor.speed)==rpm) {
                "Expected $rpm RPM at $x,$y,$z. Found ${world.getBlockState(pos)} at ${motor?.speed}"
            }
        }
        fun drive() {
            speed(4,2,1,8f)
            speed(3,3,8)
            speed(11,3,6)
            speed(13,3,14)
            speed(5,3,16)
            speed(8,3,17)
            check(world.getFluidState(at(8,3,18)).isSource) { "Pump intake is dry" }
        }
        fun aim(pos: BlockPos): net.minecraft.world.phys.BlockHitResult {
            val target = world.getBlockState(pos).getShape(world,pos).bounds().move(pos).center
            val hit = world.clip(ClipContext(staff.eyePosition,target,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,staff))
            check(hit.blockPos == pos && hit.type == HitResult.Type.BLOCK && staff.canInteractWithBlock(pos,.0)) {
                "Cannot reach $pos from ${staff.position()}, hit $hit"
            }
            return hit
        }
        // A filled structure can hide an unreachable source. Prove the
        // player can actually target each service cell from a printed tile.
        fun bucket(pos: BlockPos, point: Vec3) {
            val hit = world.clip(ClipContext(staff.eyePosition,point,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,staff))
            check(hit.type == HitResult.Type.BLOCK && hit.blockPos.relative(hit.direction) == pos &&
                staff.canInteractWithBlock(hit.blockPos,.0)) { "No bucket access to $pos, hit $hit" }
        }
        staff.setPos(Vec3.atBottomCenterOf(at(5,5,2)))
        val hatch = at(5,5,1)
        check(world.getBlockState(hatch).useWithoutItem(world,staff,aim(hatch)).consumesAction())
        bucket(at(5,4,1),Vec3.atCenterOf(at(6,4,1)).add(-.475,.0,.0))
        check(world.getBlockState(hatch).useWithoutItem(world,staff,aim(hatch)).consumesAction())
        for (z in 18..19) {
            staff.setPos(Vec3.atBottomCenterOf(at(10,4,z)))
            for (x in 8..9) bucket(at(x,3,z),Vec3.atBottomCenterOf(at(x,3,z)).add(.0,-.01,.0))
        }
        fun bypass(on: Boolean) {
            staff.setPos(Vec3.atBottomCenterOf(at(10,4,16)))
            check(world.getBlockState(lever).useWithoutItem(world,staff,aim(lever)).consumesAction())
            check(world.getBlockState(lever).getValue(POWERED) == on)
        }
        fun launch(): InflatableBoat1x2Entity {
            staff.setPos(Vec3.atBottomCenterOf(at(2,4,8)))
            val stack = ItemStack(ModItems.INFLATABLE_BOAT_1X2)
            stack.set(DataComponents.CUSTOM_NAME,Component.literal("Willow"))
            staff.setItemInHand(MAIN_HAND,stack)
            world.getBlockState(dock).useItemOn(stack,world,staff,MAIN_HAND,aim(dock))
            check(staff.mainHandItem.isEmpty && rack.occupied)
            check(world.getBlockState(dock).useWithoutItem(world,staff,aim(dock)).consumesAction())
            check(!rack.occupied)
            return world.getEntitiesOfClass(InflatableBoat1x2Entity::class.java,area).single()
        }
        var rider: ServerPlayer? = null
        fun board(boat: InflatableBoat1x2Entity) {
            val guest = test.registerGuest(Vec3.atBottomCenterOf(at(7,4,16)))
            rider = guest
            guest.setGameMode(GameType.ADVENTURE)
            val target = boat.boundingBox.center
            val sight = world.clip(ClipContext(guest.eyePosition,target,ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,guest))
            check(sight.type == HitResult.Type.MISS && guest.canInteractWithEntity(boat,.0)) {
                "Cannot board from ${guest.position()}, hit $sight on the way to $target"
            }
            check(guest.interactOn(boat,MAIN_HAND).consumesAction() && guest.vehicle === boat)
        }
        fun leave() {
            rider?.let {
                it.stopRiding()
                world.removePlayerImmediately(it,Entity.RemovalReason.DISCARDED)
            }
            rider = null
        }
        test.runAfterDelay(150) {
            drive()
            check(jet.cycle.water == 250 && jet.ends.isEmpty()) { "Idle stop has ${jet.cycle.water} mB" }
            val hull = launch()
            var dx = hull.x-centre.x
            var dz = hull.z-centre.z
            var lap = .0
            var visits = 0
            var held = 0
            var bypass = false
            fun sample(t: Int) {
                try {
                    val x = hull.x-centre.x
                    val z = hull.z-centre.z
                    lap += atan2(dx*z-dz*x,dx*x+dz*z)
                    dx = x
                    dz = z
                    fun log() = "t=$t stops=$visits held=$held angle=$lap x=$x z=$z v=${hull.deltaMovement} water=${jet.cycle.water}"
                    check(t < 900 && hull.isAlive) { log() }
                    check(abs(x) <= 4 && abs(z) <= 4 && maxOf(abs(x),abs(z)) >= 1.8) { log() }
                    if (rider != null) check(rider!!.vehicle === hull) { log() }
                    if (jet.ends.singleOrNull()?.let { it < 0 } == true) {
                        check(!bypass) { "A powered stop caught a boat. "+log() }
                        if (held++ == 0) visits++
                        if (held == 24) {
                            check(abs(x)<.13 && abs(z-3)<.13 && hull.deltaMovement.horizontalDistanceSqr() < .001) { log() }
                            if (visits > 1) check(abs(lap-2*PI) < .20) { log() }
                            lap = .0
                            when (visits) {
                                1 -> board(hull)
                                2 -> {
                                    check(rider != null)
                                    leave()
                                }
                                3 -> {
                                    check(hull.passengers.isEmpty())
                                    bypass(true)
                                }
                                else -> error(log())
                            }
                        }
                    } else {
                        if (held > 0) {
                            check(held == when (visits) { 1 -> 50; 2 -> 24; else -> 34 }) { log() }
                            held = 0
                            if (visits == 3) bypass = true
                        }
                        if (bypass && lap > 2*PI+.6) {
                            drive()
                            bypass(false)
                            check(hull.createItemStack().get(DataComponents.CUSTOM_NAME)?.string == "Willow")
                            check(jet.cycle.water == 250)
                            check(world.getEntitiesOfClass(InflatableBoat1x2Entity::class.java,area).single() === hull)
                            test.succeed()
                            return
                        }
                    }
                    test.runAfterDelay(1) { sample(t+1) }
                } catch (failure: Throwable) {
                    leave()
                    throw failure
                }
            }
            sample(0)
        }
    }
}
