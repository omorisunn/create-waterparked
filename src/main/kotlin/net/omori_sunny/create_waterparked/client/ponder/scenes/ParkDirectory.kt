package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllItems
import net.createmod.ponder.api.PonderPalette.GREEN
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.DyeColor
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.AttachFace
import net.minecraft.world.level.block.state.properties.BlockStateProperties.ATTACH_FACE
import net.minecraft.world.level.block.state.properties.BlockStateProperties.AXIS
import net.minecraft.world.level.block.state.properties.BlockStateProperties.DOWN
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.NORTH
import net.minecraft.world.level.block.state.properties.BlockStateProperties.UP
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.pool.BrassDirectoryBoardBlock.Companion.ARROW
import net.omori_sunny.create_waterparked.content.pool.BrassDirectoryBoardBlock.Companion.DESTINATION
import net.omori_sunny.create_waterparked.content.pool.BrassDirectoryBoardEntity
import net.omori_sunny.create_waterparked.content.pool.DirectoryArrow
import net.omori_sunny.create_waterparked.content.pool.ParkDestination

internal fun Story.parkDirectory() {
    fun block(name: String) = BuiltInRegistries.BLOCK.get(id(name))
    val board = block("brass_directory_board")
    val post = block("brass_directory_post").defaultBlockState()
    val tile = block("white_pool_tiles").defaultBlockState()
    val first = BlockPos(4, 4, 5)
    val hanging = BlockPos(8, 4, 6)
    val front = first.center().add(.0, .0, .28)
    val symbol = front.add(.25, .0, .0)
    val arrow = front.add(-.25, .0, .0)
    var route = board.defaultBlockState().setValue(ATTACH_FACE, AttachFace.WALL)
    val overhead = board.defaultBlockState().setValue(ATTACH_FACE, AttachFace.CEILING)
        .setValue(DESTINATION, ParkDestination.FOOD).setValue(ARROW, DirectoryArrow.RIGHT)

    fun column(x: Int) {
        for (y in 3..5) {
            val state = post.setValue(DOWN, y > 3).setValue(UP, y < 5).setValue(NORTH, x == 4 && y >= 4)
            world.setBlock(BlockPos(x, y, 6), state, false)
        }
        show(BlockPos(x, 3, 6), BlockPos(x, 5, 6))
    }

    scene.scaleSceneView(.71f)
    beat(first.above().center()) {
        for (x in 3..10) for (z in 5..7)
            world.setBlock(BlockPos(x, 2, z), tile, false)
        column(4)
        waitFor(16)
        click(first.above().south().center(), board)
        waitFor(18)
        world.setBlock(first.above(), route.setValue(ARROW, DirectoryArrow.LEFT), false)
        world.setBlock(first, route, false)
        show(first, first.above())
    }
    beat(symbol) {
        click(symbol.add(.0, .5, .0), sneak = true)
        focus(symbol, GREEN, .43)
        waitFor(20)
        route = route.setValue(DESTINATION, ParkDestination.STAIRS)
        world.setBlock(first, route, false)
    }
    beat(arrow) {
        click(arrow.add(.0, .5, .0), sneak = true)
        focus(arrow, GREEN, .43)
        waitFor(20)
        route = route.setValue(ARROW, DirectoryArrow.RIGHT)
        world.setBlock(first, route, false)
        waitFor(18)
        click(front.add(.0, .5, .0))
    }
    beat(front) {
        click(front.add(.0, .45, .0), Items.YELLOW_DYE)
        waitFor(18)
        world.modifyBlockEntity(first, BrassDirectoryBoardEntity::class.java) { it.paint(DyeColor.YELLOW) }
        scene.effects().indicateSuccess(first)
    }
    beat(hanging.center()) {
        column(7)
        column(9)
        world.setBlock(hanging.above(), block("brass_ridge_light").defaultBlockState()
            .setValue(AXIS, Direction.Axis.X), false)
        show(hanging.above())
        click(hanging.above().center(), board)
        waitFor(20)
        world.setBlock(hanging, overhead, false)
        show(hanging)
        waitFor(15)
        line(hanging.center(), hanging.west().center(), GREEN, 65)
        scene.rotateCameraY(180f)
        waitFor(40)
    }
    beat(hanging.center()) {
        click(hanging.center().add(.0, .5, .0), AllItems.WRENCH.get())
        waitFor(20)
        world.setBlock(hanging, overhead.setValue(HORIZONTAL_FACING, Direction.EAST), false)
        waitFor(20)
        click(hanging.center().add(.0, .5, .0), AllItems.WRENCH.get(), sneak = true)
        waitFor(20)
        world.setBlock(hanging, Blocks.AIR.defaultBlockState(), false)
        scene.rotateCameraY(-180f)
        waitFor(45)
    }
}
