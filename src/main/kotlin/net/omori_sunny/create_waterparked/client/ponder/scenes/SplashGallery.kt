package net.omori_sunny.create_waterparked.client.ponder.scenes

import net.createmod.ponder.api.PonderPalette.BLUE
import net.createmod.ponder.api.PonderPalette.GREEN
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWER
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.court.ScoreCabinetBlock.Companion.POINTS
import net.omori_sunny.create_waterparked.content.gallery.GalleryArt
import net.omori_sunny.create_waterparked.content.gallery.BrassSplashTargetBlock.Companion.RING
import net.omori_sunny.create_waterparked.content.registry.ModItems

/** Two adjacent cabinets. Each shot ends on an actual pixel of the duck's current pose. */
internal fun Story.splashGallery() {
    fun state(path: String) = BuiltInRegistries.BLOCK.get(id(path)).defaultBlockState()
    val target = BlockPos(2, 2, 2)
    val race = target.east(2)
    val indicator = race.east()
    val origin = Vec3(3.25, 2.95, 5.75)
    val face = state("brass_splash_target").setValue(HORIZONTAL_FACING, Direction.SOUTH)
    val duck = state("brass_duck_race").setValue(HORIZONTAL_FACING, Direction.SOUTH)
    val band = state("brass_tide_lamp")
    val lamp = Blocks.REDSTONE_LAMP.defaultBlockState()

    fun jet(at: Vec3) {
        line(origin, at, BLUE, 9)
        scene.effects().emitParticles(at,
            scene.effects().simpleParticleEmitter(ParticleTypes.SPLASH, Vec3(.0, .05, .08)), .65f, 6)
    }

    fun update(score: Int) {
        world.setBlock(race, duck.setValue(POINTS, score), false)
        for (n in 0..4) world.setBlock(race.above(n + 1), band.setValue(POWER, maxOf(0, score - 3 * n)), false)
        world.setBlock(indicator, lamp.setValue(LIT, score == 15), false)
    }

    val centre = target.center().add(.0, .0, .52)
    val duckFace = race.center().add(.0, .0, .52)
    fun wing(points: Int) = duckFace.add(
        GalleryArt.wingX(points).toDouble() / GalleryArt.SIZE - .5,
        .5 - GalleryArt.wingY(points).toDouble() / GalleryArt.SIZE, .0
    )
    beat(centre) {
        world.setBlock(target, face, false)
        show(target)
        click(origin, ModItems.BRASS_WATER_BLASTER)
        waitFor(20)
        jet(centre)
        world.setBlock(target, face.setValue(RING, 3), false)
        waitFor(8)
        world.setBlock(target, face, false)
    }
    beat(centre) {
        for (i in 1..3) {
            jet(centre.add(.5 - i / 6.0, .0, .0))
            world.setBlock(target, face.setValue(RING, i), false)
            scene.effects().indicateRedstone(target)
            waitFor(8)
            world.setBlock(target, face, false)
            waitFor(12)
        }
    }
    beat(duckFace) {
        world.setBlock(race, duck, false)
        show(race)
        waitFor(14)
        jet(wing(0).add(2.5 / 16, 3.5 / 16, .0))
        world.setBlock(race, duck.setValue(POINTS, 1), false)
    }
    beat(race.above(2).center()) {
        update(1)
        for (n in 1..5) {
            show(race.above(n))
            waitFor(5)
        }
        focus(wing(1), GREEN, .15)
        waitFor(24)
        jet(wing(1))
        update(4)
    }
    beat(indicator.center()) {
        show(indicator)
        for (score in 4..13 step 3) {
            waitFor(14)
            jet(wing(score))
            update(minOf(score + 3, 15))
        }
        scene.effects().indicateRedstone(race)
    }
    beat(duckFace) {
        click(duckFace, sneak = true)
        waitFor(23)
        update(0)
    }
}
