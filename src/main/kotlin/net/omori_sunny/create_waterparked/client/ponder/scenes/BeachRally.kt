package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllItems
import net.createmod.catnip.math.Pointing
import net.createmod.ponder.api.PonderPalette.BLUE
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.PipeBlock
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.level.block.state.properties.BlockStateProperties.TRIGGERED
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.court.BrassRallyCounterBlock.Companion.POINTS
import net.omori_sunny.create_waterparked.content.park.BeachBallEntity
import net.omori_sunny.create_waterparked.content.registry.ModEntityTypes

/** The service mark is the same distance from the net and the low target as in Crosswind. */
internal fun Story.beachRally() {
    fun state(name: String) = BuiltInRegistries.BLOCK.get(id(name)).defaultBlockState()
    val net = BlockPos(10, 2, 8)
    val target = BlockPos(1, 2, 8)
    val score = target.south()
    val reader = score.east()
    val targetState = state("red_beach_target").setValue(FACING, Direction.EAST)
    val board = state("brass_rally_counter").setValue(FACING, Direction.EAST)
    val meter = Blocks.COMPARATOR.defaultBlockState().setValue(FACING, Direction.WEST)
    val serve = Vec3(14.5, 2.0, 8.5)
    val wall = Vec3(2.375, 2.3, 8.5)
    val paddle = item("beach_paddle")
    fun pulse(points: Int) {
        world.setBlock(target, targetState.setValue(TRIGGERED, true), false)
        world.setBlock(score, board.setValue(POINTS, points).setValue(POWERED, true), false)
        scene.effects().indicateRedstone(target)
        waitFor(10)
        world.setBlock(target, targetState, false)
        world.setBlock(score, board.setValue(POINTS, points), false)
    }
    fun hit(lob: Boolean) {
        val cue = overlay.showControls(serve.add(.0, 1.0, .0), Pointing.DOWN, 22)
            .leftClick().withItem(ItemStack(paddle))
        if (lob) cue.whileSneaking()
        waitFor(22)
    }
    beat {
        for (offset in -4..4) {
            val pos = net.south(offset)
            val post = state("beach_net").setValue(PipeBlock.NORTH, offset > -4)
                .setValue(PipeBlock.SOUTH, offset < 4)
            world.setBlock(pos, post, false)
            show(pos)
            waitFor(3)
        }
    }
    beat {
        world.setBlock(target, targetState.setValue(FACING, Direction.NORTH), false)
        show(target)
        click(target.above().center(), AllItems.WRENCH.get())
        waitFor(24)
        world.setBlock(target, targetState, false)
        world.setBlock(score, board, false)
        show(score)
        focus(target.center(), BLUE, 1.05)
    }
    lateinit var ball: Actor
    beat {
        focus(serve.add(.0, -.5, .0), BLUE, 1.04, 30)
        click(serve.add(.0, .25, .0), item("beach_ball"), sneak = true)
        waitFor(24)
        ball = world.createEntity { level ->
            BeachBallEntity(ModEntityTypes.BEACH_BALL, level).apply {
                setPos(serve)
                setNoGravity(true)
                isSilent = true
            }
        }
    }
    beat {
        hit(false)
        val stop = Vec3(10.97, 2.59, 8.5)
        move(ball, serve, stop, 12, arc = .08)
        move(ball, stop, serve, 20, delay = 12, arc = .2)
        waitFor(32)
    }
    beat {
        hit(true)
        move(ball, serve, wall, 42, arc = 2.95)
        waitFor(42)
        move(ball, wall, serve, 48, arc = 1.62)
        pulse(1)
        waitFor(38)
    }
    beat {
        world.setBlock(reader, meter.setValue(POWERED, true), false)
        show(reader)
        val origin = serve.add(.0, 1.25, .0)
        val balloon = stack(origin, item("water_balloon"))
        move(balloon, origin, wall.add(.0, .25, .0), 28, arc = .95)
        remove(balloon, 28)
        waitFor(28)
        pulse(2)
        scene.effects().indicateRedstone(reader)
    }
    beat {
        click(serve.add(.0, 1.0, .0), paddle)
        remove(ball, 15)
        waitFor(32)
        click(score.above().center(), sneak = true)
        waitFor(25)
        world.setBlock(score, board, false)
        world.setBlock(reader, meter, false)
    }
}
