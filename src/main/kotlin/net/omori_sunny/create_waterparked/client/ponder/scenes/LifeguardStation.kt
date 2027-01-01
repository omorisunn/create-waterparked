package net.omori_sunny.create_waterparked.client.ponder.scenes

import net.createmod.catnip.math.Pointing
import net.createmod.ponder.api.PonderPalette.BLUE
import net.minecraft.core.BlockPos
import net.minecraft.core.Direction
import net.minecraft.core.Rotations
import net.minecraft.core.particles.ParticleTypes
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.world.entity.EquipmentSlot
import net.minecraft.world.entity.decoration.ArmorStand
import net.minecraft.world.item.ItemStack
import net.minecraft.world.level.block.Blocks
import net.minecraft.world.level.block.state.properties.BlockStateProperties.HORIZONTAL_FACING as FACING
import net.minecraft.world.level.block.state.properties.BlockStateProperties.LIT
import net.minecraft.world.level.block.state.properties.BlockStateProperties.POWERED
import net.minecraft.world.phys.Vec3
import net.omori_sunny.create_waterparked.client.ponder.catalog.id
import net.omori_sunny.create_waterparked.content.pool.BrassLifeguardChairBlock.Companion.ON_DUTY
import net.omori_sunny.create_waterparked.content.pool.BrassRescueReelBlock.Companion.PHASE
import net.omori_sunny.create_waterparked.content.pool.BrassRescueReelBlock.Companion.outlet
import net.omori_sunny.create_waterparked.content.pool.ReelPhase

internal fun Story.lifeguardStation() {
    fun state(name: String) = BuiltInRegistries.BLOCK.get(id(name)).defaultBlockState()
    val seat = BlockPos(9, 3, 9)
    val post = BlockPos(6, 3, 9)
    val chair = state("brass_lifeguard_chair")
    val reel = state("brass_rescue_reel")
    val signal = state("brass_signal_lamp")
    val reader = Blocks.COMPARATOR.defaultBlockState()
    beat(seat.center()) {
        world.setBlock(seat, chair, false)
        show(seat)
        waitFor(12)
        for (dy in 1..2) focus(seat.above(dy).center(), BLUE, .9)
    }
    beat(seat.center()) {
        world.setBlock(seat.east(), reader.setValue(FACING, Direction.WEST), false)
        world.setBlock(seat.east(2), signal, false)
        show(seat.east(), seat.east(2))
        click(seat.center())
        waitFor(12)
        val guard = world.createEntity { level ->
            ArmorStand(level, 9.5, 2.78, 9.5).apply {
                moveTo(9.5, 2.78, 9.5, 180f, 0f)
                setNoGravity(true)
                setNoBasePlate(true)
                setShowArms(true)
                setLeftLegPose(Rotations(-88f, 0f, 0f))
                setRightLegPose(Rotations(-88f, 0f, 0f))
            }
        }
        world.setBlock(seat, chair.setValue(ON_DUTY, true), false)
        world.setBlock(seat.east(), reader.setValue(FACING, Direction.WEST).setValue(POWERED, true), false)
        world.setBlock(seat.east(2), signal.setValue(LIT, true), false)
        scene.effects().indicateSuccess(seat.east(2))
        waitFor(48)
        remove(guard)
        world.setBlock(seat, chair, false)
        world.setBlock(seat.east(), reader.setValue(FACING, Direction.WEST), false)
        world.setBlock(seat.east(2), signal, false)
    }
    val guide = outlet(post, Direction.NORTH)
    val hand = Vec3(7.15, 4.2, 8.9)
    val lifeguard = rider(Vec3(7.5, 3.0, 9.5))
    fun hold(held: Boolean) {
        world.modifyEntity(lifeguard) { person ->
            if (person is ArmorStand) {
                person.moveTo(7.5, 3.0, 9.5, 180f, 0f)
                person.setRightArmPose(Rotations(if (held) -84f else -10f, 0f, 0f))
                person.setItemSlot(EquipmentSlot.MAINHAND, if (held) ItemStack(item("rescue_ring")) else ItemStack.EMPTY)
            }
        }
        world.setBlock(post, reel.setValue(PHASE, if (held) ReelPhase.OUT else ReelPhase.READY), false)
    }
    beat(post.center()) {
        hold(false)
        show(post)
        click(post.center())
        waitFor(15)
        hold(true)
        line(guide, hand)
    }
    val surface = Vec3(6.5, 2.95, 4.5)
    val swimmer = rider(surface.add(.0, -1.35, .0))
    beat(surface) {
        focus(surface, BLUE)
        line(hand, surface, BLUE, 22)
        click(surface)
        waitFor(18)
        world.modifyEntity(lifeguard) { if (it is ArmorStand) it.setItemSlot(EquipmentSlot.MAINHAND, ItemStack.EMPTY) }
        val ring = stack(hand, item("rescue_ring"))
        move(ring, hand, surface, 15, arc = .25)
        waitFor(15)
        line(guide, surface)
        scene.effects().emitParticles(surface,
            scene.effects().simpleParticleEmitter(ParticleTypes.SPLASH, Vec3(.0, .15, .0)), 2f, 8)
        move(ring, surface, guide, 16, delay = 7)
        remove(ring, 23)
        waitFor(23)
        world.setBlock(post, reel.setValue(PHASE, ReelPhase.REWINDING), false)
    }
    beat(surface) {
        scene.effects().emitParticles(surface,
            scene.effects().simpleParticleEmitter(ParticleTypes.BUBBLE, Vec3(.0, .08, .0)), 1f, 35)
        focus(post.center(), BLUE, 1.0)
        waitFor(34)
        remove(swimmer)
        hold(false)
        scene.effects().indicateSuccess(post)
    }
    beat(hand) {
        click(post.center())
        waitFor(12)
        hold(true)
        waitFor(22)
        overlay.showControls(hand, Pointing.DOWN, 20).whileSneaking()
        waitFor(10)
        hold(false)
        scene.effects().indicateSuccess(post)
    }
}
