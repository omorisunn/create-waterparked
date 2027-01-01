package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllItems
import net.createmod.ponder.api.PonderPalette.BLUE
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.PipeBlock
import net.minecraft.world.level.block.state.properties.Half
import net.minecraft.world.level.block.state.properties.BlockStateProperties
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.Lesson
import net.omori_sunny.create_waterparked.client.ponder.catalog.SetPiece
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.pool.BrassPoolSignBlock
import net.omori_sunny.create_waterparked.content.pool.PoolSignSymbol
import net.omori_sunny.create_waterparked.content.pool.PoolAwningBlock

/** The poolside schematic has two water layers and a three-block deck on the south side. */
internal fun Story.poolside() {
    fun block(path: String) = BuiltInRegistries.BLOCK.get(id(path))
    val edge = lesson.set.width - 2
    val top = when (lesson.set) {
        SetPiece.COUNTER, SetPiece.ARCADE -> 1
        else -> 2
    }
    show(BlockPos(1, 1, 1), BlockPos(edge, top, edge))
    waitFor(18)
    when (lesson) {
        Lesson.D0 -> {
            val arrow = BlockPos(6, 2, 10)
            val signal = BlockPos(9, 3, 9)
            val lamp = BlockPos(3, 2, 9)
            beat(point(4, 2, 10)) {
                for (x in 2..10) {
                    world.setBlock(BlockPos(x, 2, 9), block("wave_border_tiles").defaultBlockState(), false)
                    world.setBlock(BlockPos(x, 2, 10), block("cyan_pool_tiles").defaultBlockState(), false)
                    waitFor(3)
                }
            }
            beat(arrow.center()) {
                for (x in 3..9) {
                    val marker = when (x) {
                        6 -> "lane_arrow_tiles"
                        9 -> "lane_end_tiles"
                        else -> "lane_line_tiles"
                    }
                    val facing = if (x == 6) Direction.NORTH else Direction.EAST
                    world.setBlock(BlockPos(x, 2, 10), block(marker).defaultBlockState()
                        .setValue(BlockStateProperties.HORIZONTAL_FACING, facing), false)
                }
                click(arrow.center(), AllItems.WRENCH.get())
                waitFor(20)
                world.setBlock(arrow, block("lane_arrow_tiles").defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.EAST), true)
                line(arrow.center().add(.0, .6, .0), point(9, 3, 10))
            }
            beat(lamp.center()) {
                world.setBlock(lamp, block("brass_pool_lamp").defaultBlockState(), true)
                focus(lamp.center(), size = 1.05)
                place(signal, block("brass_signal_lamp"))
            }
            beat(signal.center()) {
                place(signal.east(), Blocks.REDSTONE_BLOCK)
                waitFor(12)
                world.setBlock(signal, block("brass_signal_lamp").defaultBlockState()
                    .setValue(BlockStateProperties.LIT, true), false)
                scene.effects().indicateSuccess(signal)
            }
            val platform = signal.west()
            val base = block("brass_starting_block").defaultBlockState()
            val light = block("brass_signal_lamp").defaultBlockState()
            world.setBlock(signal.east(), Blocks.AIR.defaultBlockState(), false)
            world.setBlock(signal, light, false)
            world.setBlock(platform, base, false)
            show(platform)
            val start = platform.center().add(.0, .5, .0)
            val end = start.add(.0, -2.0, -6.0)
            val athlete = rider(start)
            waitFor(20)
            beat(start) {
                click(start)
                waitFor(12)
                world.setBlock(platform, base.setValue(BlockStateProperties.TRIGGERED, true), false)
                world.setBlock(signal, light.setValue(BlockStateProperties.LIT, true), false)
                move(athlete, start, end, 18, arc = 2.3)
                waitFor(10)
                world.setBlock(platform, base, false)
                waitFor(4)
                world.setBlock(signal, light, false)
                scene.effects().emitParticles(end.add(.0, 1.0, .0),
                    scene.effects().simpleParticleEmitter(ParticleTypes.SPLASH, Vec3(.0, .2, .0)), 3f, 8)
            }
        }
        Lesson.D1 -> {
            val surface = Vec3(6.5, 2.95, 6.5)
            val deck = Vec3(6.5, 4.25, 10.5)
            beat(surface) {
                click(surface, item("brass_depth_gauge"))
                line(surface, surface.add(.0, -1.95, .0), BLUE)
                focus(surface.add(.0, -1.45, .0), BLUE)
            }
            val swimmer = rider(surface.add(.0, -1.4, .0))
            beat(surface) {
                click(deck, item("rescue_ring"))
                val ring = stack(deck, item("rescue_ring"))
                move(ring, deck, surface, 28, arc = 1.15)
                remove(ring, 28)
                waitFor(28)
                scene.effects().emitParticles(surface,
                    scene.effects().simpleParticleEmitter(ParticleTypes.SPLASH, Vec3(.0, .15, .0)), 2f, 8)
            }
            beat(surface) {
                ring(surface, 3.0, false)
                scene.effects().emitParticles(surface,
                    scene.effects().simpleParticleEmitter(ParticleTypes.BUBBLE, Vec3(.0, .08, .0)), 1f, 25)
                move(swimmer, surface.add(.0, -1.4, .0), surface.add(.0, -.9, .0), 36)
            }
            beat(deck) { focus(deck); stack(deck, item("rescue_ring")) }
        }
        Lesson.D2 -> {
            val platform = BlockPos(6, 3, 1)
            val finish = BlockPos(6, 2, 8)
            val signal = finish.south().above()
            val start = platform.center().add(.0, .5, .0)
            val entry = Vec3(6.5, 1.9, 5.5)
            val wall = Vec3(6.5, 1.9, 8.68)
            val base = block("brass_starting_block").defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH)
            val light = block("brass_signal_lamp").defaultBlockState()
            val pad = block("brass_finish_pad").defaultBlockState()
                .setValue(BlockStateProperties.WATERLOGGED, true)
            world.setBlock(platform, base, false)
            show(platform)
            world.setBlock(finish, pad, false)
            place(signal, light.block)
            val watch = item("brass_stopwatch")
            val swimmer = rider(start, watch)
            beat(start) { focus(start.add(.0, 1.0, .0), BLUE, .95); click(start) }
            beat(entry) {
                world.setBlock(platform, base.setValue(BlockStateProperties.TRIGGERED, true), false)
                move(swimmer, start, entry, 21, arc = 1.85)
                waitFor(10)
                world.setBlock(platform, base, false)
                waitFor(11)
                scene.effects().emitParticles(entry.add(.0, 1.4, .0),
                    scene.effects().simpleParticleEmitter(ParticleTypes.SPLASH, Vec3(.0, .2, .0)), 3f, 8)
                line(entry.add(.0, 1.6, .0), finish.center(), BLUE)
            }
            beat(finish.center()) {
                move(swimmer, entry, wall, 34)
                waitFor(34)
                world.setBlock(finish, pad.setValue(BlockStateProperties.TRIGGERED, true), false)
                world.setBlock(signal, light.setValue(BlockStateProperties.LIT, true), false)
                scene.effects().indicateSuccess(signal)
                focus(finish.center(), size = 1.05)
                waitFor(10)
                world.setBlock(finish, pad, false)
                waitFor(4)
                world.setBlock(signal, light, false)
            }
            val display = Vec3(4.5, 4.0, 9.5)
            beat(display) {
                stack(display, watch)
                click(display, watch)
                waitFor(46)
                click(display, watch, sneak = true)
            }
        }
        Lesson.D3 -> {
            val post = BlockPos(4, 3, 9)
            val sign = post.above()
            val board = block("brass_pool_sign").defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH)
            beat(sign.center()) {
                place(post, block("brass_pool_railing"))
                waitFor(12)
                world.setBlock(sign, board, false)
                show(sign)
            }
            beat(sign.center()) {
                click(sign.center(), sneak = true)
                for (symbol in listOf(PoolSignSymbol.LEFT, PoolSignSymbol.RIGHT, PoolSignSymbol.SWIMMING)) {
                    waitFor(12)
                    world.setBlock(sign, board.setValue(BrassPoolSignBlock.SYMBOL, symbol), false)
                }
                click(sign.center())
            }
            val end = BlockPos(6, 3, 8)
            val rope = block("floating_lane_rope").defaultBlockState()
            val straight = rope.setValue(BlockStateProperties.HORIZONTAL_AXIS, Direction.Axis.Z)
            beat(point(6, 3, 6)) {
                click(point(6, 3, 2), rope.block)
                for (z in 2..8) {
                    val pos = BlockPos(6, 3, z)
                    world.setBlock(pos, if (pos == end) rope else straight, false)
                    show(pos)
                    waitFor(4)
                }
            }
            beat(end.center()) {
                click(end.center(), AllItems.WRENCH.get())
                waitFor(14)
                world.setBlock(end, straight, false)
                val swimmer = Vec3(4.5, 1.45, 5.5)
                move(rider(swimmer), swimmer, swimmer.add(4.0, .0, .0), 46)
            }
        }
        Lesson.D4 -> {
            val glass = block("brass_pool_window").defaultBlockState()
            val grate = block("brass_walkway_grate").defaultBlockState()
                .setValue(BlockStateProperties.HALF, Half.TOP)
                .setValue(BlockStateProperties.HORIZONTAL_AXIS, Direction.Axis.Z)
                .setValue(BlockStateProperties.WATERLOGGED, true)
            val post = block("brass_awning_post").defaultBlockState()
            val beam = post.setValue(BlockStateProperties.AXIS, Direction.Axis.X)
            val shade = BlockPos(6, 6, 10)
            val panel = block("red_pool_awning").defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.SOUTH)
            beat(point(6, 2, 1)) {
                for (x in 3..9) {
                    for (y in 1..2) world.setBlock(BlockPos(x, y, 1), glass
                        .setValue(PipeBlock.WEST, x != 3).setValue(PipeBlock.EAST, x != 9)
                        .setValue(PipeBlock.DOWN, y == 2).setValue(PipeBlock.UP, y == 1), false)
                    waitFor(4)
                }
            }
            beat(point(9, 2, 4)) {
                click(point(9, 2, 1).add(.0, .3, .5), grate.block)
                for (z in 2..8) {
                    world.setBlock(BlockPos(9, 2, z), grate, false)
                    waitFor(4)
                }
            }
            // The awning is on the far side of the windows. Bring the controls into the foreground.
            scene.rotateCameraY(180f)
            waitFor(48)
            beat(point(6, 6, 9), ticks = 108) {
                for (y in 3..5) {
                    for (x in listOf(4, 8)) {
                        val pos = BlockPos(x, y, 9)
                        world.setBlock(pos, post, false)
                        show(pos)
                    }
                    waitFor(5)
                }
                for (x in 4..8) {
                    val pos = BlockPos(x, 6, 9)
                    world.setBlock(pos, beam, false)
                    show(pos)
                    waitFor(3)
                }
                val colors = listOf("cyan", "yellow", "red", "yellow", "cyan")
                for (x in 4..8) {
                    val state = block(colors[x - 4] + "_pool_awning").defaultBlockState()
                    for (side in listOf(Direction.NORTH, Direction.SOUTH)) {
                        val pos = BlockPos(x, 6, 9).relative(side)
                        world.setBlock(pos, state.setValue(BlockStateProperties.HORIZONTAL_FACING, side), false)
                        show(pos)
                    }
                    waitFor(5)
                }
            }
            beat(shade.center()) {
                click(shade.center())
                waitFor(12)
                world.setBlock(shade, panel.setValue(PoolAwningBlock.ROLLED, true), false)
                waitFor(28)
                click(shade.center())
                waitFor(10)
                world.setBlock(shade, panel, false)
            }
            beat(shade.center()) {
                place(shade.above(), Blocks.REDSTONE_BLOCK)
                waitFor(10)
                world.setBlock(shade, panel.setValue(BlockStateProperties.POWERED, true), false)
                waitFor(35)
                world.setBlock(shade.above(), Blocks.AIR.defaultBlockState(), false)
                world.setBlock(shade, panel, false)
                scene.effects().indicateSuccess(shade)
            }
        }
        Lesson.D6 -> raceScore()
        Lesson.D5 -> {
            val gate = BlockPos(6, 3, 10)
            val reader = gate.center().add(-.375, .3125, .125)
            val power = gate.west()
            val meter = gate.east()
            val lamp = meter.east()
            val pass = item("waterpark_pass")
            val closed = block("brass_turnstile").defaultBlockState()
                .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.NORTH)
            val open = closed.setValue(BlockStateProperties.OPEN, true)
            val bypass = open.setValue(BlockStateProperties.POWERED, true)
            val rail = block("brass_pool_railing").defaultBlockState()
                .setValue(PipeBlock.WEST, true).setValue(PipeBlock.EAST, true)
            beat(reader) {
                for (x in 2..10) {
                    val pos = BlockPos(x, 3, 10)
                    val state = if (pos == gate) closed else rail.setValue(PipeBlock.WEST, x > 2)
                        .setValue(PipeBlock.EAST, x < 10)
                    world.setBlock(pos, state, false)
                    show(pos)
                    waitFor(3)
                }
                focus(reader, BLUE)
            }
            val start = Vec3(6.5, 3.0, 9.5)
            val threshold = start.add(.0, .0, 1.0)
            val exit = start.add(.0, .0, 2.0)
            val guest = rider(start, pass)
            beat(reader) {
                click(reader, pass)
                waitFor(14)
                world.setBlock(gate, open, false)
                scene.effects().indicateSuccess(gate)
                move(guest, start, threshold, 22)
            }
            beat(threshold.add(.0, .8, .0)) {
                focus(gate.center(), size = 1.0)
                waitFor(20)
                move(guest, threshold, exit, 20)
                waitFor(22)
                world.setBlock(gate, closed, false)
                remove(guest, 16)
            }
            beat(power.center()) {
                world.setBlock(power, Blocks.REDSTONE_BLOCK.defaultBlockState(), false)
                world.setBlock(gate, bypass, false)
                focus(reader, BLUE)
                val visitor = rider(start)
                move(visitor, start, exit, 38)
                remove(visitor, 54)
                waitFor(58)
                world.setBlock(power, rail, false)
                world.setBlock(gate, open, false)
                waitFor(8)
                world.setBlock(gate, closed, false)
            }
            beat(meter.center()) {
                val comparator = Blocks.COMPARATOR.defaultBlockState()
                    .setValue(BlockStateProperties.HORIZONTAL_FACING, Direction.WEST)
                val light = block("brass_signal_lamp").defaultBlockState()
                world.setBlock(meter, comparator, false)
                world.setBlock(lamp, light, false)
                focus(meter.center(), size = 1.0)
                waitFor(22)
                click(reader, pass)
                world.setBlock(gate, open, false)
                world.setBlock(meter, comparator.setValue(BlockStateProperties.POWERED, true), false)
                world.setBlock(lamp, light.setValue(BlockStateProperties.LIT, true), false)
                waitFor(32)
                world.setBlock(power, Blocks.REDSTONE_BLOCK.defaultBlockState(), false)
                world.setBlock(gate, bypass, false)
                line(reader, meter.center(), BLUE)
            }
            beat(point(6, 5, 10)) {
                val post = block("brass_awning_post").defaultBlockState()
                val beam = post.setValue(BlockStateProperties.AXIS, Direction.Axis.X)
                for (x in listOf(3, 9)) for (y in 4..5) place(BlockPos(x, y, 10), post.block)
                for (x in 3..9) {
                    val ridge = BlockPos(x, 6, 10)
                    world.setBlock(ridge, beam, false)
                    show(ridge)
                    waitFor(3)
                }
                for (x in 4..8) {
                    place(BlockPos(x, 5, 10), block("pool_pennants"))
                    waitFor(5)
                }
            }
        }
        Lesson.D7 -> sundeck()
        Lesson.D8 -> changingBooths()
        Lesson.D9 -> lifeguardStation()
        Lesson.D10 -> beachRally()
        Lesson.D11 -> rinseShower()
        Lesson.D12 -> springboard()
        Lesson.D13 -> iceShaver()
        Lesson.D14 -> parasolStand()
        Lesson.D15 -> swimHoop()
        Lesson.D16 -> currentJet()
        Lesson.D17 -> glasshouse()
        Lesson.D18 -> jadeCourtyard()
        Lesson.D19 -> raftDock()
        Lesson.D20 -> parkDirectory()
        Lesson.D21 -> queueLanes()
        Lesson.D23 -> riverSprint()
        Lesson.D24 -> riverTimeBoard()
        Lesson.D22 -> splashGallery()
        else -> error(lesson)
    }
}
