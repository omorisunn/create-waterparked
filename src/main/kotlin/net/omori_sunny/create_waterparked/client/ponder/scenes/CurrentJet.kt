package net.omori_sunny.create_waterparked.client.ponder.scenes

import com.simibubi.create.AllBlocks
import com.simibubi.create.AllItems
import net.createmod.ponder.api.PonderPalette.BLUE
import net.createmod.ponder.api.PonderPalette.GREEN
import net.createmod.ponder.api.PonderPalette.RED
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.RotatedPillarBlock
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.id

/** The two grilles occupy the walls of the poolside stencil. Keep the water at y=2. */
internal fun Story.currentJet() {
    val inlet = BlockPos(1, 2, 5)
    val turn = BlockPos(8, 2, 1)
    val shaft = inlet.north()
    val lever = inlet.above()
    val stop = inlet.east(4)
    val drive = util.select().fromTo(inlet, shaft)
    val jet = BuiltInRegistries.BLOCK.get(id("brass_current_jet")).defaultBlockState()
    val first = jet.setValue(HORIZONTAL_FACING, Direction.EAST)
    val axle = AllBlocks.SHAFT.get().defaultBlockState()
    fun surface(p: BlockPos) = p.center().add(.0, .5, .0)
    fun bubbles(p: BlockPos, direction: Direction, count: Int) {
        val emitter = scene.effects().simpleParticleEmitter(ParticleTypes.BUBBLE,
            Vec3(direction.stepX * .12, .01, direction.stepZ * .12))
        scene.effects().emitParticles(p.relative(direction).center(), emitter, .35f, count)
    }
    fun trace(p: BlockPos, direction: Direction, distance: Int) {
        line(surface(p), surface(p.relative(direction, distance)), BLUE, 66)
        bubbles(p, direction, 60)
    }

    scene.scaleSceneView(.65f)
    beat(inlet.center()) {
        world.setBlock(inlet, first, false)
        focus(inlet.center(), GREEN, 1.12)
        waitFor(16)
        line(surface(inlet), surface(inlet.east(9)))
    }
    beat(shaft.center()) {
        world.setBlock(shaft, axle.setValue(RotatedPillarBlock.AXIS, Direction.Axis.Z), false)
        world.setKineticSpeed(drive, 8f)
        trace(inlet, Direction.EAST, 4)
    }
    beat(surface(stop)) {
        world.setKineticSpeed(drive, 16f)
        trace(inlet, Direction.EAST, 8)
        val leaf = stack(surface(inlet.east()).add(0.0, .1, .0), Blocks.JUNGLE_LEAVES)
        move(leaf, surface(inlet.east()), surface(inlet.east(8)), 52)
        remove(leaf, 56)
    }
    beat(surface(stop)) {
        world.setBlock(stop, Blocks.GLASS.defaultBlockState(), false)
        focus(stop.center(), RED, 1.1, 60)
        click(surface(inlet), AllItems.GOGGLES.get())
        trace(inlet, Direction.EAST, 3)
    }
    beat(lever.center()) {
        world.setBlock(stop, Blocks.WATER.defaultBlockState(), false)
        world.setBlock(inlet, first.setValue(POWERED, true), false)
        world.setKineticSpeed(drive, 16f)
        place(lever, Blocks.REDSTONE_BLOCK)
        scene.effects().indicateRedstone(inlet)
        val start = surface(inlet.east(2)).add(.0, -.22, .0)
        val raft = boat(start)
        waitFor(44)
        world.setBlock(lever, Blocks.AIR.defaultBlockState(), false)
        world.setBlock(inlet, first, false)
        world.setKineticSpeed(drive, 16f)
        trace(inlet, Direction.EAST, 8)
        move(raft, start, start.add(5.0, .0, .0), 34)
        remove(raft, 40)
    }
    beat(turn.center()) {
        world.setBlock(turn, jet.setValue(HORIZONTAL_FACING, Direction.SOUTH), false)
        world.setBlock(turn.east(), axle.setValue(RotatedPillarBlock.AXIS, Direction.Axis.X), false)
        world.setKineticSpeed(util.select().fromTo(turn, turn.east()), -16f)
        trace(inlet, Direction.EAST, 6)
        trace(turn, Direction.SOUTH, 7)
        focus(surface(BlockPos(8, 2, 5)), GREEN, 1.3)
    }
    beat() {
        val start = surface(inlet.east(2)).add(.0, -.22, .0)
        val bend = start.add(4.0, .0, .0)
        val raft = boat(start, wide = true)
        bubbles(inlet, Direction.EAST, 52)
        bubbles(turn, Direction.SOUTH, 64)
        move(raft, start, bend, 32)
        // Quarter circle of radius one, tangent to each lane.
        animate(14, 32) { scene, tick ->
            val angle = Math.PI * tick / 28.0
            scene.resolve(raft)?.ifPresent {
                it.setPos(bend.x + kotlin.math.sin(angle), bend.y, bend.z + 1.0 - kotlin.math.cos(angle))
                it.yRot = -90f + tick * (90f / 14)
                it.deltaMovement = Vec3.ZERO
            }
        }
        move(raft, bend.add(1.0, .0, 1.0), bend.add(1.0, .0, 2.2), 12, delay = 46)
        waitFor(64)
        remove(raft)
    }
}
