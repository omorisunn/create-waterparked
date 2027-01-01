package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.component.DataComponents
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.network.chat.Component
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.InteractionHand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.component.DyedItemColor
import net.minecraft.world.level.ClipContext
import net.minecraft.world.level.GameType
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.LiquidBlock
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.HitResult
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.micro.*
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.park.ParkSplash
import net.omori_sunny.create_waterparked.content.park.WaterBalloonEntity
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.content.registry.ModDataComponents
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes
import net.omori_sunny.create_waterparked.content.registry.ModItems
import net.omori_sunny.create_waterparked.gametest.FixtureGameTests.place
import kotlin.math.abs

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object BallSpoutGameTests {
    private const val FLAGS = Block.UPDATE_CLIENTS or Block.UPDATE_KNOWN_SHAPE
    private const val COLOUR = 0x49A7C9

    internal class Lane(val test: GameTestHelper, val span: Int, private val at: BlockPos, val face: Direction = Direction.EAST,
                       val slot: Int = 13) {
        val world = test.level
        val root = test.absolutePos(at)
        val source = root.relative(face,if (span < 2) 1 else 2).below()
        val mark = Vec3.atBottomCenterOf(source).add(.0,(8f/9f).toDouble(),.0)
        val machine = if (span == 0) null else test.place(at,WorkKind.BALL_SPOUT,WorkSize.entries[span-1],face)
        val host = if (span > 0) null else {
            test.setBlock(at,MicroRegistry.block.get())
            (world.getBlockEntity(root) as MicroWaterparkBlockEntity).also {
                check(it.grid.put(slot,MicroPartDef.BALL_SPOUT.word(face.micro)))
                it.structureChanged()
            }
        }
        val cell get() = host?.grid?.get(slot)
        val capacity = if (span == 0) 125 else 500*span*span
        val water get() = machine?.cycle?.water ?: cell!!.water
        val analog get() = machine?.analog ?: host!!.analog()
        val signal get() = machine?.signal ?: host!!.signal()
        val spraying get() = if (span == 0) cell!!.phase == BucketPhase.DUMP else machine!!.cycle.phase == Phase.DUMP
        val guest = test.makeMockPlayer(GameType.ADVENTURE).apply {
            abilities.mayBuild = false
            setPos(Vec3.atBottomCenterOf(root.relative(face.opposite,4)))
        }

        fun pool() {
            for (d in 0..(if (span < 2) 8 else 11)) for (side in -1..1) {
                val p = source.relative(face,d).relative(face.clockWise,side)
                world.setBlock(p.below(),Blocks.STONE.defaultBlockState(),FLAGS)
                world.setBlock(p,Blocks.WATER.defaultBlockState(),FLAGS)
            }
        }

        fun fill(amount: Int = capacity) {
            if (machine != null) {
                check(machine.cycle.fill(amount,true) == amount)
                machine.changed()
            } else {
                val spout = checkNotNull(cell)
                spout.water += amount
            }
        }

        fun ball(across: Double = .0): BeachBallEntity = BeachBallEntity(ModEntityTypes.BEACH_BALL,world).apply {
            setPos(mark.relative(face.clockWise,across).add(.0,-.375,.0))
            ballStack = ItemStack(ModItems.BEACH_BALL).apply {
                set(DataComponents.CUSTOM_NAME,Component.literal("Manta"))
                set(DataComponents.DYED_COLOR,DyedItemColor(COLOUR,true))
            }
            check(world.addFreshEntity(this))
        }

        fun valve(high: Boolean): Vec3 {
            val centre = if (span == 0) MicroCoord(root.asLong(),slot).center().let { Vec3(it.x/3,it.y/3,it.z/3) }
                else Vec3.atCenterOf(root)
            val dx = if (high) .5 else -.5
            val scale = if (span == 0) 48.0 else 16.0
            val rear = if (span == 0) 8.0 else span*8.0-1
            return centre.relative(face.opposite,rear/scale)
                .relative(face.clockWise,BallServe.panelWidth(span)*dx/scale).add(.0,1/scale,.0)
        }

        fun fire(high: Boolean) {
            val hand = if (high) InteractionHand.OFF_HAND else InteractionHand.MAIN_HAND
            val stack = ItemStack(ModItems.BRASS_WATER_BLASTER)
            stack.set(ModDataComponents.BLASTER_WATER,25)
            guest.setItemInHand(hand,stack)
            RiverSprintGameTests.fire(guest,valve(high),hand)
        }

        fun hit(high: Boolean) {
            val point = valve(high)
            val hit = world.clip(ClipContext(point.relative(face.opposite,2.0),point.relative(face,.3),
                ClipContext.Block.OUTLINE,ClipContext.Fluid.NONE,guest))
            check(hit.type == HitResult.Type.BLOCK && hit.direction == face.opposite)
            ParkSplash.burst(world,guest,hit.location,hit)
        }

        fun balloon(high: Boolean) {
            val balloon = WaterBalloonEntity(ModEntityTypes.WATER_BALLOON,world)
            balloon.owner = guest
            balloon.setPos(valve(high).relative(face.opposite,.65))
            balloon.deltaMovement = Vec3.atLowerCornerOf(face.normal)
            check(world.addFreshEntity(balloon))
            balloon.tick()
            check(balloon.isRemoved)
        }

        fun checkLaunch(ball: BeachBallEntity, high: Boolean) {
            check(spraying && ball.hasImpulse && ball.hurtMarked) { "No launch for $span $high at $root" }
            val target = BallServe.of(span,high)
            check(ball.deltaMovement == target.impulse(mark,face,ball.position())) {
                "Double hit or wrong band for $span $high at $root, got ${ball.deltaMovement}"
            }
            check(ball.ballStack.hoverName.string == "Manta" && ball.ballStack.get(DataComponents.DYED_COLOR)?.rgb == COLOUR)
            check(ball.ballStack.count == 1 && world.getEntity(ball.uuid) === ball)
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "ball_spout", skyAccess = true)
    fun actualBlasterPasses(test: GameTestHelper) = timed(test,false)

    @JvmStatic
    @GameTest(template = "current_basin", batch = "ball_spout", skyAccess = true)
    fun actualBlasterLobs(test: GameTestHelper) = timed(test,true)

    private fun timed(test: GameTestHelper, high: Boolean) {
        val landed = BooleanArray(4)
        val lanes = (0..3).map { span ->
            val lane = Lane(test,span,BlockPos(4,3,3+4*span))
            lane.pool()
            lane.fill()
            val ball = lane.ball(.08)
            if (high) {
                val net = BuiltInRegistries.BLOCK.get(ResourceLocation.fromNamespaceAndPath("create_waterparked","beach_net"))
                val middle = lane.source.relative(lane.face,BallServe.of(span,true).blocks/2).above()
                lane.world.setBlockAndUpdate(middle,net.defaultBlockState())
            }
            check(lane.analog == 15 && lane.signal == 0)
            lane.fire(high)
            lane.checkLaunch(ball,high)
            lane to ball
        }
        for (t in 1..37) test.runAfterDelay(t.toLong()) {
            for ((lane,ball) in lanes) {
                if (t == 5) {
                    check(lane.signal == 15 && lane.analog in 1..14) { "No paid pulse on ${lane.span}" }
                    lane.cell?.let { cell ->
                        val hit = cell.path.last()
                        check(abs(hit.y/3-lane.mark.y) < 1e-6) { "Stream stopped at $hit above ${lane.mark}" }
                    }
                }
                if (t == 16) check(lane.water == 0 && lane.analog == 0 && lane.signal == 0 && !lane.spraying)
                if (landed[lane.span] || t < 6 || ball.y > lane.mark.y || ball.deltaMovement.y >= 0.0) continue
                val serve = BallServe.of(lane.span,high)
                val target = lane.mark.relative(lane.face,serve.blocks.toDouble())
                check(abs(ball.x-target.x) < 1e-4 && abs(ball.z-target.z) < 1e-4) {
                    "Serve ${lane.span} $high at tick $t landed ${ball.position()}, expected $target"
                }
                check(ball.ballStack.hoverName.string == "Manta" && ball.isAlive)
                landed[lane.span] = true
            }
            if (t == 37) {
                check(landed.all { it }) { "Missing splash ${landed.toList()}" }
                test.succeed()
            }
        }
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "ball_spout")
    fun bothValvesAllTurns(test: GameTestHelper) {
        val at = BlockPos(9,3,9)
        for (span in 1..3) for (face in Direction.Plane.HORIZONTAL) {
            val lane = Lane(test,span,at,face)
            val machine = checkNotNull(lane.machine)
            lane.world.setBlock(lane.source,Blocks.WATER.defaultBlockState(),FLAGS)
            val ball = lane.ball()
            for (high in listOf(false,true)) {
                lane.fill()
                lane.balloon(high)
                lane.checkLaunch(ball,high)
                val launch = ball.deltaMovement
                lane.hit(!high)
                check(ball.deltaMovement == launch)
                repeat(10) {
                    machine.tick(lane.world)
                    check(machine.signal == 15 && machine.ends.single() < 0 && lane.water == (9-it)*lane.capacity/10)
                }
                machine.tick(lane.world)
                check(lane.water == 0 && lane.signal == 0)
                ball.deltaMovement = Vec3.ZERO
            }
            ball.discard()
            lane.world.removeBlock(lane.root,false)
            lane.world.setBlock(lane.source,Blocks.AIR.defaultBlockState(),FLAGS)
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "ball_spout")
    fun blockedAndCrowdedSource(test: GameTestHelper) {
        val lane = Lane(test,2,BlockPos(7,3,9))
        val source = lane.source
        fun failed() {
            lane.hit(false)
            check(!lane.spraying && lane.water == lane.capacity && lane.signal == 0)
        }
        lane.fill(lane.capacity-1)
        lane.hit(true)
        check(lane.water == lane.capacity-1 && !lane.spraying)
        lane.fill(1)
        failed()
        lane.world.setBlock(source,Blocks.WATER.defaultBlockState().setValue(LiquidBlock.LEVEL,1),FLAGS)
        failed()
        lane.world.setBlock(source,Blocks.WATER.defaultBlockState(),FLAGS)
        failed()
        val first = lane.ball(-.18)
        val second = lane.ball(.18)
        failed()
        second.discard()
        lane.world.setBlock(source.above(),Blocks.GLASS.defaultBlockState(),FLAGS)
        failed()
        lane.world.setBlock(source.above(),Blocks.AIR.defaultBlockState(),FLAGS)
        val mark = lane.valve(true)
        ParkSplash.burst(lane.world,lane.guest,mark,null)
        ParkSplash.burst(lane.world,lane.guest,mark,BlockHitResult(mark,lane.face.opposite,lane.root,true))
        check(!lane.spraying && first.deltaMovement == Vec3.ZERO)
        lane.hit(true)
        lane.checkLaunch(first,true)
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin", batch = "ball_spout")
    fun microValvesAndBlockedCells(test: GameTestHelper) {
        val at = BlockPos(9,3,9)
        val lane = Lane(test,0,at)
        val host = checkNotNull(lane.host)
        lane.world.setBlock(lane.source,Blocks.WATER.defaultBlockState(),FLAGS)
        lane.fill()
        val ball = lane.ball()
        check(host.grid.put(14,MicroPartDef.COPPER_PIPE.word(MicroFace.E)))
        host.structureChanged()
        lane.hit(false)
        check(lane.water == 125 && !lane.spraying)
        host.grid.remove(14)
        host.structureChanged()
        lane.balloon(true)
        lane.checkLaunch(ball,true)
        test.runAfterDelay(5) {
            check(lane.signal == 15 && lane.analog in 1..14 && lane.cell!!.path.isNotEmpty())
        }
        test.runAfterDelay(16) {
            check(lane.signal == 0 && lane.water == 0 && lane.cell!!.spilled == 125L)
            test.succeed()
        }
    }
}
