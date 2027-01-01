package net.omori_sunny.create_waterparked.gametest

import com.mojang.authlib.GameProfile
import com.simibubi.create.content.fluids.tank.FluidTankBlockEntity
import com.simibubi.create.content.kinetics.base.KineticBlockEntity
import net.minecraft.commands.arguments.EntityAnchorArgument.Anchor.EYES
import net.minecraft.core.BlockPos
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.Connection
import net.minecraft.network.protocol.PacketFlow
import net.minecraft.server.level.ClientInformation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.network.CommonListenerCookie
import net.minecraft.server.network.ServerGamePacketListenerImpl
import net.minecraft.world.InteractionHand.MAIN_HAND
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.current.CurrentMotion
import net.omori_sunny.create_waterparked.content.parkwork.ParkworkBlock
import net.omori_sunny.create_waterparked.content.parkwork.machine
import net.omori_sunny.create_waterparked.content.raft.InflatableBoat2x2Entity
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.gametest.FixturePrintGameTests.build
import java.util.UUID
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object WhirlpoolCoveGameTests {
    /** The distributed schematic pays for one casing. Print its frame through
     * Create, add water by bucket and sail on the power from both wheels. */
    @JvmStatic
    @GameTest(template = "fixture_plot",batch = "print_attractions",timeoutTicks = 810,skyAccess = true)
    fun printWhirlpoolCove(test: GameTestHelper) {
        val world = test.level
        test.build("whirlpool_cove.nbt",947,174)
        fun at(x: Int,y: Int,z: Int) = test.absolutePos(BlockPos(x,y+1,z))
        val root = at(9,6,12)
        val lever = root.above()
        val lamp = lever.above()
        val block = world.getBlockState(root).block as ParkworkBlock
        val jet = checkNotNull(world.machine(root))
        val tank = world.getBlockEntity(root.below()) as FluidTankBlockEntity
        val lane = CurrentMotion.Orbit.JUMBO
        val centre = Vec3.atBottomCenterOf(root.below()).add(.0,(8f/9f).toDouble(),.0)
        fun supply() = jet.cycle.water+tank.tankInventory.fluidAmount
        fun drive() {
            fun speed(x: Int,y: Int,z: Int, rpm: Float) {
                val pos = at(x,y,z)
                val kinetic = world.getBlockEntity(pos) as? KineticBlockEntity
                check(kinetic != null && abs(kinetic.speed)==rpm) {
                    "Expected $rpm RPM at $x,$y,$z, found ${world.getBlockState(pos)} at ${kinetic?.speed}"
                }
            }
            speed(12,2,1,8f)
            speed(12,2,2,8f)
            speed(11,1,6,16f)
            speed(9,2,6,32f)
            check(block.intact(world,root) && jet.spec.rate == 15) { "Jet lost its frame or rated flow" }
            check(world.getFluidState(at(8,2,4)).isSource) { "Dry intake well" }
        }
        fun flow(reverse: Boolean) {
            val port = if (reverse) 1 else 0
            check(jet.ends.size==2 && jet.ends[port]<0 && jet.ends[1-port]==0) {
                "Expected outlet $port. Found ${jet.ends.contentToString()} with ${supply()} mB in reserve"
            }
            check(world.getBlockState(lamp).getValue(LIT)==reverse) { "Incorrect direction lamp" }
        }
        // The six service sources must be reachable from the finished deck
        // and the north steps. Check the actual faces for a bucket placement.
        val staff = test.makeMockPlayer(GameType.SURVIVAL)
        fun aim(target: Vec3) = world.clip(ClipContext(staff.eyePosition,target,
            ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,staff)).also {
            check(it.type==HitResult.Type.BLOCK && it.location.distanceTo(staff.eyePosition)<=4.5) { "Cannot reach $target" }
        }
        fun toggle(pos: BlockPos) {
            val state = world.getBlockState(pos)
            val hit = aim(state.getShape(world,pos).bounds().move(pos).center)
            check(hit.blockPos==pos && state.useWithoutItem(world,staff,hit).consumesAction()) { "Cannot use $state from ${staff.position()}" }
        }
        for (x in 8..9) {
            staff.setPos(Vec3.atBottomCenterOf(at(x,3,3)))
            for (z in 4..5) {
                val cell = at(x,2,z)
                val hit = aim(Vec3.atBottomCenterOf(cell).add(.0,-.01,.0))
                check(hit.blockPos.relative(hit.direction)==cell) { "Missed $cell, hit ${hit.blockPos} ${hit.direction}" }
            }
        }
        for (z in 1..2) {
            staff.setPos(Vec3.atBottomCenterOf(at(14,6,z)))
            val cell = at(13,4,z)
            toggle(cell.above())
            val hit = aim(Vec3.atCenterOf(cell).add(-.51,.0,.0))
            check(hit.blockPos.relative(hit.direction)==cell) { "Missed $cell, hit ${hit.blockPos} ${hit.direction}" }
            toggle(cell.above())
        }
        staff.setPos(Vec3.atBottomCenterOf(at(12,5,12)))
        test.runAfterDelay(180) {
            drive()
            flow(false)
            val initial = supply()
            val profile = GameProfile(UUID.randomUUID(),"CoveCaptain")
            val captain = ServerPlayer(world.server,world,profile,ClientInformation.createDefault())
            captain.connection = ServerGamePacketListenerImpl(world.server,Connection(PacketFlow.SERVERBOUND),
                captain,CommonListenerCookie.createInitial(profile,false))
            captain.setGameMode(GameType.SURVIVAL)
            val launch = centre.add(lane.radius,.0,.0)
            val item = ModItems.INFLATABLE_BOAT_2X2
            captain.setPos(Vec3.atBottomCenterOf(at(16,6,10)))
            captain.setItemInHand(MAIN_HAND,ItemStack(item))
            captain.lookAt(EYES,launch)
            val placed = item.use(world,captain,MAIN_HAND).result
            check(placed.consumesAction() && captain.mainHandItem.isEmpty) { "Failed to deploy ($placed)" }
            val boat = world.getEntitiesOfClass(InflatableBoat2x2Entity::class.java,AABB.ofSize(launch,1.0,1.0,1.0)).single()
            captain.setGameMode(GameType.ADVENTURE)
            check(boat.interact(captain,MAIN_HAND).consumesAction()) { "Guest could not board" }

            var dx = boat.x-centre.x
            var dz = boat.z-centre.z
            var angle = .0
            fun sail(t: Int) {
                val x = boat.x-centre.x
                val z = boat.z-centre.z
                angle += atan2(dx*z-dz*x,dx*x+dz*z)
                dx = x
                dz = z
                check(boat.isAlive && captain.vehicle === boat && abs(hypot(x,z)-lane.radius)<.22) {
                    "t=$t, angle=$angle, offset=($x,$z), v=${boat.deltaMovement}"
                }
                if (t==190) {
                    check(angle>2*PI) { "Clockwise lap missing ($angle rad)" }
                    toggle(lever)
                    angle = .0
                } else flow(t>190)
                // A 32 RPM pump delivers up to 16 mB/t. Refilling the submerged
                // reservoir must keep up with the 15 mB/t jet on both laps.
                if (t==380) {
                    drive()
                    check(angle < -2*PI) { "Counterclockwise lap missing ($angle rad)" }
                    check(supply() in initial..initial+t) { "Supply changed from $initial to ${supply()} mB" }
                }
                if (t>=380 && x<0 && z>0 && abs(x+z)<.28) {
                    // The captain faces the SW corner. Press forward to leave
                    // the circuit, then release it beyond the current's reach.
                    captain.setPlayerInput(0f,1f,false,false)
                    test.runAfterDelay(24) {
                        captain.setPlayerInput(0f,0f,false,false)
                        check(hypot(boat.x-centre.x,boat.z-centre.z)>lane.edge) { "Still in the current at ${boat.position()}" }
                        toggle(lever)
                    }
                    test.runAfterDelay(39) {
                        flow(false)
                        check(boat.x<centre.x && boat.z>centre.z && captain.vehicle===boat) { "Missed the SW exit" }
                        check(hypot(boat.x-centre.x,boat.z-centre.z)>lane.edge) { "Still in the current at ${boat.position()}" }
                        captain.stopRiding()
                        test.succeed()
                    }
                } else test.runAfterDelay(1) { sail(t+1) }
            }
            test.runAfterDelay(1) { sail(1) }
        }
    }
}
