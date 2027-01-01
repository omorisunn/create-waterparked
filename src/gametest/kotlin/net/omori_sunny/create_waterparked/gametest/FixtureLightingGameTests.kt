package net.omori_sunny.create_waterparked.gametest

import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.level.BlockGetter
import net.minecraft.world.level.EmptyBlockGetter
import net.minecraft.world.level.LevelReader
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.parkwork.*
import net.omori_sunny.create_waterparked.gametest.FixtureGameTests.place
import java.util.concurrent.CompletableFuture

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object FixtureLightingGameTests {
    @JvmStatic
    @GameTest(template = "current_basin",batch = "fixture_light")
    fun frameLightDoesNotReadTheWorld(test: GameTestHelper) {
        // Lighting may run while the anchor's chunk is already unloading.
        val closed = object : BlockGetter by EmptyBlockGetter.INSTANCE {
            override fun getBlockState(pos: BlockPos) = error("Light requested block $pos")
            override fun getBlockEntity(pos: BlockPos) = error("Light requested entity $pos")
        }
        for (frame in ParkworkRegistry.fixtureFrame.get().stateDefinition.possibleStates) {
            check(frame.getLightBlock(closed,BlockPos.ZERO)==0)
            check(frame.propagatesSkylightDown(closed,BlockPos.ZERO))
            check(frame.getOcclusionShape(closed,BlockPos.ZERO).isEmpty)
        }
        // Keep the constant light value honest when adding new profiles.
        for (spec in WorkSpec.all) {
            if (spec.kind.fixture==null || spec.size==WorkSize.MEDIUM) continue
            val last = if (spec.kind==WorkKind.LIFT_PLATFORM) LiftPlatform.TRAVEL else 0
            for (height in 0..last) {
                val body = FixtureBody(spec,height)
                for (cell in spec.cells) if (cell!=Cell.ORIGIN) for (turn in 0..3) {
                    check(!Block.isShapeFullBlock(body.shape(turn,cell))) { "Opaque frame ${spec.id} $height $turn $cell" }
                }
            }
        }
        test.succeed()
    }

    @JvmStatic
    @GameTest(template = "current_basin",batch = "fixture_light")
    fun frameAtAChunkBoundary(test: GameTestHelper) {
        val world = test.level
        val x = (1..16).first { (test.absolutePos(BlockPos(it,2,9)).x and 15)==0 }
        val local = BlockPos(x,2,9)
        test.place(local,WorkKind.SWITCH_SPOUT,WorkSize.JUMBO,Direction.EAST)
        val root = test.absolutePos(local)
        val west = root.west()
        val frame = world.getBlockState(west)
        val host = world.getBlockState(root)
        // This arm is empty facing east. Its placement fallback is a full
        // voxel, so this distinguishes the two paths without extra hooks.
        check(frame.block is FixtureFrame && frame.getShape(world,west).isEmpty)
        check(frame.getCollisionShape(world,west).isEmpty)
        fun snapshot(state: BlockState) = object : BlockGetter by EmptyBlockGetter.INSTANCE {
            override fun getBlockState(pos: BlockPos): BlockState {
                check(pos==root)
                return state
            }
        }
        check(frame.getShape(snapshot(host),west).isEmpty)
        check(!frame.getShape(snapshot(host.setValue(HORIZONTAL_FACING,Direction.NORTH)),west).isEmpty)
        val small = ParkworkRegistry.facilities.getValue(WorkSpec(WorkKind.SWITCH_SPOUT,WorkSize.LARGE))
            .get().defaultBlockState().setValue(HORIZONTAL_FACING,Direction.EAST)
        check(!frame.getShape(snapshot(small),west).isEmpty)
        check(!frame.getShape(EmptyBlockGetter.INSTANCE,west).isEmpty)
        check(!frame.getShape(world.getChunkAt(west),west).isEmpty)
        val unloaded = object : LevelReader by world {
            @Suppress("OVERRIDE_DEPRECATION")
            override fun hasChunkAt(pos: BlockPos) = pos!=root
            override fun getBlockState(pos: BlockPos) = error("Requested absent neighbour $pos")
            override fun getBlockEntity(pos: BlockPos) = error("Requested absent neighbour entity $pos")
        }
        check(!frame.getShape(unloaded,west).isEmpty)
        // A worker cannot ask the main thread to fetch the anchor. Keep the
        // main thread ticking so even a regression cannot hang this test.
        val fallback = CompletableFuture.supplyAsync { frame.getShape(world,west) }
        test.succeedWhen {
            test.assertTrue(fallback.isDone,"Waiting for the off-thread shape lookup")
            check(!fallback.join().isEmpty)
        }
    }
}
