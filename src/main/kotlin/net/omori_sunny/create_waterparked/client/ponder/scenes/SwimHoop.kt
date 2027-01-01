package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllItems
import net.createmod.ponder.api.PonderPalette.BLUE
import net.createmod.ponder.api.PonderPalette.RED
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.Items
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.PipeBlock
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.TRIGGERED
import net.minecraft.world.level.block.state.properties.BlockStateProperties.WATERLOGGED
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.pool.HoopFrame
import net.omori_sunny.create_waterparked.content.pool.HoopPiece

internal fun Story.swimHoop() {
    fun state(name: String) = BuiltInRegistries.BLOCK.get(id(name)).defaultBlockState()
    scene.scaleSceneView(.66f)
    val foot = BlockPos(6, 3, 6)
    val center = foot.above().center()
    val lamp = foot.below()
    val rim = state("brass_swim_hoop")
    val water = Blocks.WATER.defaultBlockState()
    val signal = state("brass_signal_lamp")
    val floor = state("white_pool_tiles")
    val near = BlockPos(2, 3, 4)
    val far = BlockPos(10, 5, 8)
    fun display(dir: Direction, wet: Boolean) {
        for (part in HoopPiece.entries)
            world.setBlock(part.at(foot, dir), rim.setValue(FACING, dir)
                .setValue(HoopFrame.PIECE, part).setValue(WATERLOGGED, wet), false)
    }
    fun wall(p: BlockPos) = p.x in 2..10 && p.z in 4..8 && p.y in 3..5 &&
        (p.x == 2 || p.x == 10 || p.z == 4 || p.z == 8)
    fun pulse() {
        fun light(on: Boolean) {
            world.setBlock(foot, rim.setValue(FACING, Direction.EAST).setValue(WATERLOGGED, true)
                .setValue(TRIGGERED, on), false)
            world.setBlock(lamp, signal.setValue(LIT, on), false)
        }
        light(true)
        scene.effects().emitParticles(center, scene.effects().simpleParticleEmitter(
            ParticleTypes.BUBBLE, Vec3(.0, .06, .0)), 1.2f, 12)
        focus(lamp.center(), RED, 1.1, 16)
        waitFor(10)
        light(false)
    }

    beat(foot.center()) {
        // Clear the diving board marker from the shared pool stencil.
        world.setBlock(BlockPos(2, 5, 8), Blocks.AIR.defaultBlockState(), false)
        for (x in 2..10) for (z in 2..8) world.setBlock(BlockPos(x, 2, z), floor, false)
        world.setBlock(lamp, signal, false)
        waitFor(14)
        display(Direction.NORTH, false)
        show(near, far)
    }
    beat(foot.center()) {
        click(foot.center().add(.0, .85, .0), AllItems.WRENCH.get())
        waitFor(24)
        for (part in HoopPiece.entries) if (part.side != 0)
            world.setBlock(part.at(foot, Direction.NORTH), Blocks.AIR.defaultBlockState(), false)
        display(Direction.EAST, false)
    }
    beat(foot.west(2).above(2).center()) {
        val glass = state("brass_pool_window")
        for (p in BlockPos.betweenClosed(near, far)) {
            if (!wall(p)) continue
            var window = glass
            for ((dir, property) in PipeBlock.PROPERTY_BY_DIRECTION)
                window = window.setValue(property, wall(p.relative(dir)))
            world.setBlock(p.immutable(), window, false)
        }
        click(foot.west(2).above(2).center(), Items.WATER_BUCKET)
        waitFor(18)
        for (y in 3..5) {
            for (x in 3..9) for (z in 5..7) {
                if (x != foot.x) world.setBlock(BlockPos(x, y, z), water, false)
            }
            waitFor(6)
        }
        display(Direction.EAST, true)
    }
    // Open the front face for the crossing, keeping the complete waterlogged frame.
    // The row of water behind the swimmer remains visible above the direction line.
    for (p in BlockPos.betweenClosed(near, far)) {
        if (p.x == foot.x && p.z in 5..7) continue
        if (p.z <= 6 || p.x == 2 || p.x == 10)
            world.setBlock(p.immutable(), Blocks.AIR.defaultBlockState(), false)
    }
    // Expose the lamp through the floor on the camera side.
    for (x in 5..7) for (z in 4..5)
        world.setBlock(BlockPos(x, 2, z), Blocks.AIR.defaultBlockState(), false)
    val start = center.add(-2.6, -.30, .0)
    val end = center.add(2.6, -.30, .0)
    val swimmer = swimGuide(start)
    beat(start.add(.0, 1.6, .0)) {
        line(start.add(.0, .30, .0), end.add(.0, .30, .0), BLUE, 65)
        move(swimmer, start, end, 48)
        waitFor(28)
        pulse()
        waitFor(12)
    }
    beat(lamp.center()) {
        turnSwimmer(swimmer)
        move(swimmer, end, start, 48)
        waitFor(28)
        pulse()
        waitFor(12)
    }
    beat(foot.center()) {
        move(swimmer, start, start.add(.0, 1.2, .0), 18)
        waitFor(18)
        click(foot.center().add(.0, .85, .0), AllItems.WRENCH.get(), sneak = true)
        waitFor(26)
        for (piece in HoopPiece.entries) {
            val pos = piece.at(foot, Direction.EAST)
            world.setBlock(pos, if (pos.z > 6) water else Blocks.AIR.defaultBlockState(), false)
        }
        remove(swimmer)
    }
}
