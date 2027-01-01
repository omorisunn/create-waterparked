package net.omori_sunny.create_waterparked.content.gallery

import net.createmod.catnip.math.VoxelShaper
import net.minecraft.core.Direction
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.server.level.ServerLevel
import net.minecraft.sounds.SoundEvents
import net.minecraft.sounds.SoundSource
import net.minecraft.world.entity.player.Player
import net.minecraft.world.level.block.Block
import net.minecraft.world.level.block.state.BlockState
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING
import net.minecraft.world.phys.BlockHitResult
import net.minecraft.world.phys.shapes.Shapes
import net.neoforged.neoforge.common.util.FakePlayer
import net.omori_sunny.create_waterparked.content.park.WaterImpact

/** The blaster's first unobstructed hit and a balloon's direct impact share this exact test.
 * Nearby splashes, particles, other projectiles and a shot from inside the cabinet do not count. */
internal interface WaterTarget : WaterImpact {
    fun score(level: ServerLevel, state: BlockState, hit: BlockHitResult, player: Player, x: Int, y: Int): Int

    override fun splash(level: ServerLevel, state: BlockState, hit: BlockHitResult, player: Player) {
        val face = hit.direction
        if (face != state.getValue(HORIZONTAL_FACING) || hit.isInside ||
            player is FakePlayer || !player.isAlive || player.level() !== level) return
        val pos = hit.blockPos
        val point = hit.location
        // North is painted from east to west. Rotate the same texture clockwise with the cabinet.
        val u = when (face) {
            Direction.NORTH -> pos.x + 1.0 - point.x
            Direction.EAST -> pos.z + 1.0 - point.z
            Direction.SOUTH -> point.x - pos.x
            Direction.WEST -> point.z - pos.z
            else -> return
        }
        val v = pos.y + 1.0 - point.y
        if (u !in 0.0..1.0 || v !in 0.0..1.0) return
        val value = score(level, state, hit, player, GalleryArt.pixel(u), GalleryArt.pixel(v))
        if (value == 0) return
        level.playSound(null, pos, SoundEvents.AMETHYST_BLOCK_HIT, SoundSource.BLOCKS, .75f, .55f + .25f * value)
        level.sendParticles(ParticleTypes.GLOW, point.x + face.stepX * .08, point.y, point.z + face.stepZ * .08,
            value * 3, .1, .1, .1, .025)
    }

    companion object {
        // Both paintings meet the block boundary. Behind them, leave room for the
        // fabric roll to slope down and the switch to protrude from its timber case.
        private val FACE = Block.box(.0, .0, .0, 16.0, 16.0, 2.0)
        private val FOOT = Block.box(.0, .0, 2.0, 16.0, 2.0, 13.0)
        val DUCK_CASE = VoxelShaper.forHorizontal(Shapes.or(FACE, FOOT,
            Block.box(1.0, 2.0, 2.0, 15.0, 8.0, 12.0),
            Block.box(1.0, 8.0, 2.0, 15.0, 10.0, 11.5),
            Block.box(2.0, 10.0, 2.0, 14.0, 13.5, 8.5),
            Block.box(1.0, 13.5, 2.0, 15.0, 15.75, 5.5)), Direction.NORTH)
        val TARGET_CASE = VoxelShaper.forHorizontal(Shapes.or(FACE, FOOT,
            Block.box(1.0, 2.0, 2.0, 15.0, 15.0, 12.0),
            Block.box(5.0, 5.0, 12.0, 11.0, 9.0, 14.5)), Direction.NORTH)
    }
}
