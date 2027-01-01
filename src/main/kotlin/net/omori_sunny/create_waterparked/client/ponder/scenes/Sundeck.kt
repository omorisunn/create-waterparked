package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllItems
import net.createmod.ponder.api.PonderPalette.BLUE
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.Rotations
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.pool.Backrest
import net.omori_sunny.create_waterparked.content.pool.BrassCafeTableBlock
import net.omori_sunny.create_waterparked.content.pool.PoolBenchBlock
import net.omori_sunny.create_waterparked.content.pool.SunLoungerBlock.Companion.BACKREST

internal fun Story.sundeck() {
    fun block(path: String) = BuiltInRegistries.BLOCK.get(id(path))
    val bench = block("slatted_pool_bench").defaultBlockState().setValue(FACING, Direction.SOUTH)
    val seat = BlockPos(4, 3, 9)
    beat(seat.center()) {
        for (end in 3..5) {
            for (x in 3..end) {
                val pos = BlockPos(x, 3, 9)
                world.setBlock(pos, bench.setValue(PoolBenchBlock.LEFT, x < end)
                    .setValue(PoolBenchBlock.RIGHT, x > 3), false)
                if (x == end) show(pos)
            }
            waitFor(11)
        }
    }
    beat(seat.center()) {
        click(seat.center())
        waitFor(12)
        val guest = world.createEntity { level ->
            ArmorStand(level, 4.5, 2.78, 9.5).apply {
                setNoGravity(true)
                setNoBasePlate(true)
                setShowArms(true)
                setLeftLegPose(Rotations(-88f, 0f, 0f))
                setRightLegPose(Rotations(-88f, 0f, 0f))
                setLeftArmPose(Rotations(-34f, -10f, -6f))
                setRightArmPose(Rotations(-34f, 10f, 6f))
            }
        }
        focus(seat.center().add(.0, .8, .0), BLUE, .9)
        remove(guest, 55)
    }

    val chair = BlockPos(8, 3, 9)
    fun lounger(color: String) = block("${color}_sun_lounger").defaultBlockState().setValue(FACING, Direction.SOUTH)
    val upright = lounger("cyan")
    val sloped = upright.setValue(BACKREST, Backrest.RECLINED)
    val flat = upright.setValue(BACKREST, Backrest.FLAT)
    beat(chair.center()) {
        for ((i, color) in listOf("red", "cyan", "yellow").withIndex()) {
            val pos = chair.offset(i - 1, 0, 0)
            val facing = if (pos == chair) Direction.EAST else Direction.SOUTH
            world.setBlock(pos, lounger(color).setValue(FACING, facing), false)
            show(pos)
            waitFor(6)
        }
        click(chair.center(), AllItems.WRENCH.get())
        waitFor(15)
        world.setBlock(chair, upright, false)
    }
    beat(chair.center()) {
        click(chair.center(), sneak = true)
        waitFor(10)
        world.setBlock(chair, sloped, false)
        waitFor(25)
        click(chair.east().center(), sneak = true)
        world.setBlock(chair.east(), lounger("yellow").setValue(BACKREST, Backrest.RECLINED), false)
        waitFor(26)
        world.setBlock(chair.east(), lounger("yellow").setValue(BACKREST, Backrest.FLAT), false)
    }
    val foot = chair.south()
    beat(foot.center()) {
        world.setBlock(foot, upright, false)
        show(foot)
        for (pose in listOf(sloped, flat)) {
            waitFor(22)
            click(foot.center(), sneak = true)
            world.setBlock(foot, pose, false)
        }
        scene.effects().indicateSuccess(foot)
    }
    val table = BlockPos(6, 3, 9)
    beat(table.center()) {
        val top = block("brass_cafe_table").defaultBlockState().setValue(HORIZONTAL_AXIS, Direction.Axis.Z)
        world.setBlock(table, top, false)
        show(table)
        waitFor(14)
        world.setBlock(table, top.setValue(BrassCafeTableBlock.POSITIVE, true), false)
        world.setBlock(table.south(), top.setValue(BrassCafeTableBlock.NEGATIVE, true), false)
        show(table.south())
        waitFor(16)
        click(table.center().add(.0, .5, .0), Blocks.FLOWER_POT)
        place(table.above(), Blocks.FLOWER_POT)
        waitFor(22)
        world.setBlock(table.above(), Blocks.POTTED_RED_TULIP.defaultBlockState(), false)
    }
}
