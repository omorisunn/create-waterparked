package net.omori_sunny.create_waterparked.gametest

import com.mojang.authlib.GameProfile
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.Connection
import net.minecraft.network.protocol.Packet
import net.minecraft.network.protocol.PacketFlow
import net.minecraft.server.level.ClientInformation
import net.minecraft.server.level.ServerPlayer
import net.minecraft.server.network.CommonListenerCookie
import net.minecraft.server.network.ServerGamePacketListenerImpl
import net.minecraft.world.entity.Entity
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.material.Fluids
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.fluids.FluidStack
import net.neoforged.neoforge.fluids.capability.IFluidHandler.FluidAction.EXECUTE
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.game.water.micro.MicroWaterWorld
import net.omori_sunny.create_waterparked.gametest.FixtureGameTests.place
import java.util.UUID

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object SweeperGameTests {
    private val centre = BlockPos(9,3,9)
    private val arm = WorkKind.SWEEPER_JET

    // A real, registered server player is visible to the level's contact query.
    // Remove before leaving the test, even if a trajectory assertion fails.
    internal fun GameTestHelper.registerGuest(start: Vec3): ServerPlayer {
        val world = level
        val profile = GameProfile(UUID.randomUUID(),"PoolGuest")
        val visitor = ServerPlayer(world.server,world,profile,ClientInformation.createDefault())
        visitor.connection = object : ServerGamePacketListenerImpl(world.server,Connection(PacketFlow.SERVERBOUND),
            visitor,CommonListenerCookie.createInitial(profile,false)) {
            override fun send(packet: Packet<*>) = Unit
        }
        visitor.setPos(start)
        world.addNewPlayer(visitor)
        return visitor
    }

    internal fun GameTestHelper.guest(test: (ServerPlayer) -> Unit) {
        val visitor = registerGuest(Vec3.atBottomCenterOf(absolutePos(centre.east(2))))
        try { test(visitor) }
        finally { level.removePlayerImmediately(visitor,Entity.RemovalReason.DISCARDED) }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "sweeps",skyAccess = true)
    fun stepAndJump(test: GameTestHelper) {
        val root = test.absolutePos(centre)
        val world = test.level
        test.guest { guest ->
            for (size in WorkSize.entries) for (face in Direction.Plane.HORIZONTAL) {
                val cycle = test.place(centre,arm,size,face).cycle
                val stone = root.relative(face,size.span+1)
                val foot = Vec3.atBottomCenterOf(stone)
                world.setBlockAndUpdate(stone.below(),Blocks.STONE.defaultBlockState())
                fun pulse(height: Double): Int {
                    guest.setPos(foot.add(.0,height,.0))
                    guest.deltaMovement = Vec3.ZERO
                    cycle.restore(cycle.spec.rate,0,0,95)
                    val stop = checkNotNull(FixtureFlow.discharge(world,root,face,cycle)).single()
                    check(stop != 0 && cycle.water == 0 && cycle.driveCode == 0)
                    return stop
                }
                pulse(.0)
                val v = guest.deltaMovement
                check(v.y == .0 && v.x*face.stepX+v.z*face.stepZ > .4 && guest.hurtMarked) {
                    "Missed $size $face guest on $stone. Speed $v"
                }
                pulse(.75)
                check(guest.deltaMovement == Vec3.ZERO) { "Jet reached a jumping guest" }
                val wall = stone.relative(face.opposite)
                world.setBlockAndUpdate(wall,Blocks.GLASS.defaultBlockState())
                check(pulse(.0) < 0 && guest.deltaMovement == Vec3.ZERO) { "Jet crossed $wall" }
                world.removeBlock(wall,false)
                val back = stone.relative(face)
                world.setBlockAndUpdate(back,Blocks.GLASS.defaultBlockState())
                pulse(.0)
                check(guest.deltaMovement == Vec3.ZERO) { "Guest pushed against $back" }
                world.removeBlock(back,false)
                world.removeBlock(stone.below(),false)
                world.removeBlock(root,false)
            }
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "sweeps",skyAccess = true)
    fun oneHitPerTurn(test: GameTestHelper) {
        val root = test.absolutePos(centre)
        val world = test.level
        val machine = test.place(centre,arm,face=Direction.EAST)
        val cycle = machine.cycle
        cycle.restore(10,0,0,95)
        test.guest { guest ->
            fun shoot(): Boolean {
                guest.deltaMovement = Vec3.ZERO
                checkNotNull(FixtureFlow.discharge(world,root,Direction.EAST,cycle))
                check(cycle.water == 0)
                return guest.deltaMovement.horizontalDistanceSqr() > .0
            }
            check(shoot() && cycle.driveCode == 0)
            val switch = root.west()
            repeat(12) {
                world.setBlockAndUpdate(switch,Blocks.REDSTONE_BLOCK.defaultBlockState())
                check(FixtureFlow.discharge(world,root,Direction.EAST,cycle) == null && cycle.driveCode == 0)
                check(cycle.fill(10,true) == 10 && !shoot() && cycle.driveCode == 95)
                world.removeBlock(switch,false)
                check(cycle.fill(10,true) == 10 && !shoot() && cycle.driveCode == 0)
            }
            for (t in 1..96) {
                check(cycle.fill(10,true) == 10)
                check(shoot() == (t == 96)) { "Unexpected hit on paid step $t" }
            }
        }
        val far = root.offset(if (root.x > 0) -8192 else 8192,0,0)
        check(!world.isLoaded(far))
        cycle.fill(10,true)
        check(FixtureFlow.discharge(world,far,Direction.EAST,cycle) == null)
        check(!world.isLoaded(far) && cycle.water == 10 && cycle.driveCode == 0)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "sweeps",skyAccess = true)
    fun sweeperWaterMeter(test: GameTestHelper) {
        val machine = test.place(centre,arm)
        val cycle = machine.cycle
        fun feed(mb: Int) = check(machine.fill(FluidStack(Fluids.WATER,mb),EXECUTE) == mb)
        feed(21)
        test.runAfterDelay(6) {
            check(cycle.water == 1 && cycle.driveCode == 2 && machine.ends.isEmpty())
            check(machine.signal == 0 && machine.analog == 1)
            test.setBlock(centre.south(),Blocks.REDSTONE_BLOCK)
        }
        test.runAfterDelay(12) {
            check(cycle.water == 1 && cycle.driveCode == 2 && machine.ends.isEmpty())
            feed(19)
        }
        test.runAfterDelay(18) {
            check(cycle.water == 0 && cycle.driveCode == 0 && machine.ends.isEmpty())
            check(machine.signal == 0 && machine.analog == 0)
            test.succeed()
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "sweeps",skyAccess = true)
    fun waterOnlyCells(test: GameTestHelper) {
        val regs = test.level.registryAccess()
        val pos = test.absolutePos(centre)
        val state = MicroRegistry.block.get().defaultBlockState()
        fun host() = MicroWaterparkBlockEntity(pos,state)
        for (part in listOf(MicroPartDef.SWEEPER_JET,MicroPartDef.POLO_GOAL)) {
            val source = host()
            source.grid.put(4,part.word(MicroFace.N))
            val cell = checkNotNull(source.grid[4])
            cell.water = 18
            if (part == MicroPartDef.SWEEPER_JET) cell.control = 94
            val tag = source.saveWithoutMetadata(regs)
            val clean = host().apply { loadWithComponents(tag,regs) }
            check(!clean.readOnly && clean.grid[4]?.water == 18 && clean.grid[4]?.control == cell.control)
            tag.getList("Contents",10).getCompound(0)
                .put("Stack",FluidStack(Fluids.LAVA,1).saveOptional(regs))
            val rejected = host().apply { loadWithComponents(tag,regs) }
            check(rejected.readOnly && rejected.grid.occupied == 0)
            check(rejected.saveWithoutMetadata(regs).get("Contents") == tag.get("Contents"))
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "sweeps",skyAccess = true)
    fun microSweepCatch(test: GameTestHelper) {
        val world = test.level
        val root = test.absolutePos(centre)
        val flags = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE
        for (x in -6..6) for (z in -6..6) {
            val p = root.offset(x,-1,z)
            world.setBlock(p.below(),Blocks.STONE.defaultBlockState(),flags)
            val edge = x == -6 || x == 6 || z == -6 || z == 6
            world.setBlock(p,(if (edge) Blocks.STONE else Blocks.WATER).defaultBlockState(),flags)
        }
        test.setBlock(centre,MicroRegistry.block.get())
        val host = world.getBlockEntity(root) as MicroWaterparkBlockEntity
        check(host.install(mapOf(4 to MicroPartDef.SWEEPER_JET.word(MicroFace.N),
            7 to MicroPartDef.RETURN_DRAIN.word(MicroFace.S))))
        val c = checkNotNull(host.grid[4])
        val drain = checkNotNull(host.grid[7])
        fun ball(p: BlockPos) = BeachBallEntity(ModEntityTypes.BEACH_BALL,world).also {
            it.setPos(Vec3.atBottomCenterOf(p.below()).add(.0,8.0/9-.375,.0))
            check(world.addFreshEntity(it))
        }
        val exposed = ball(root.east())
        val sheltered = ball(root.south())
        val x = exposed.x
        val z = sheltered.z
        test.runAfterDelay(6) {
            c.water = 72
            MicroWaterWorld.wake(world,root)
        }
        test.runAfterDelay(88) {
            check(exposed.x > x+.3 && sheltered.z == z) {
                "Exposed ball at ${exposed.position()}, shielded ball at ${sheltered.position()}"
            }
            check(c.water == 0 && c.path.isEmpty() && c.control == 72)
            check(drain.water > 0 && drain.water+c.spilled == 72L && c.throughput == 72L)
            test.succeed()
        }
    }
}
