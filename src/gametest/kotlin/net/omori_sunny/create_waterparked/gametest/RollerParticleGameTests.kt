package net.omori_sunny.create_waterparked.gametest

import com.simibubi.create.content.kinetics.belt.behaviour.TransportedItemStackHandlerBehaviour
import com.simibubi.create.content.kinetics.belt.transport.TransportedItemStack
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.gametest.framework.GameTest
import net.minecraft.gametest.framework.GameTestHelper
import net.minecraft.world.item.ItemStack
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.gametest.GameTestHolder
import net.neoforged.neoforge.gametest.PrefixGameTestTemplate
import net.omori_sunny.create_waterparked.content.registry.ModBlocks
import net.omori_sunny.create_waterparked.content.roller.*

@GameTestHolder("create_waterparked")
@PrefixGameTestTemplate(false)
object RollerParticleGameTests {
    @JvmStatic
    @GameTest(template = "pool_test")
    fun rollerFanParticlesFollowCargo(test: GameTestHelper) {
        val start = BlockPos(2, 2, 2)
        val centre = Vec3.atCenterOf(test.absolutePos(start))
        for (facing in Direction.Plane.HORIZONTAL) {
            val state = ModBlocks.ROLLER_CONVEYOR.defaultBlockState()
                .setValue(RollerConveyorBlock.HORIZONTAL_FACING, facing)
            val next = start.relative(facing)
            test.setBlock(start, state)
            test.setBlock(next, state)
            val segment = test.getBlockEntity<RollerConveyorBlockEntity>(next)
            check(segment.index == 1)
            val handler = checkNotNull(segment.getBehaviour(TransportedItemStackHandlerBehaviour.TYPE))
            val load = TransportedItemStack(ItemStack(Items.GRAVEL))
            load.beltPosition = 1.25f
            for (face in RollerDeckFace.entries) {
                (load as RollerMomentumAccess).`waterparked$setDeckLane`(face.lane)
                for (side in listOf(-.25f, .25f)) {
                    load.sideOffset = side
                    val height = if (face == RollerDeckFace.UPPER) 7.0 / 16 else -9.0 / 16
                    val shift = if (facing.axis == Direction.Axis.X) Vec3(0.0, 0.0, -side.toDouble())
                        else Vec3(side.toDouble(), 0.0, 0.0)
                    val pivot = centre.relative(facing, .75).add(shift).add(0.0, height - .5, 0.0)
                    val actual = handler.getWorldPositionOf(load)
                    check(actual == pivot) { "Fan particles at $actual instead of $pivot on $facing / $face" }
                }
            }
            test.setBlock(next, Blocks.AIR)
            test.setBlock(start, Blocks.AIR)
        }
        test.succeed()
    }
}
