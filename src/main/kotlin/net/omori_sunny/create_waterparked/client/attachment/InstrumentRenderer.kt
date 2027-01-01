package net.omori_sunny.create_waterparked.client.attachment

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import com.simibubi.create.content.kinetics.base.KineticBlockEntityRenderer
import dev.engine_room.flywheel.lib.model.baked.PartialModel
import net.createmod.catnip.animation.AnimationTickHolder
import net.createmod.catnip.render.CachedBuffers
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.core.Direction
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.block.RotatedPillarBlock.AXIS
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.RollerBufferDraw
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlock
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.station.Instrument
import net.omori_sunny.create_waterparked.content.attachment.station.SlideInstrument
import net.omori_sunny.create_waterparked.content.attachment.station.StationMotion

/** Only the moving pieces pass through the block entity renderer. The housing is chunk baked. */
internal object InstrumentRenderer {
    fun init() = Unit

    private fun part(kind: Instrument, name: String) = PartialModel.of(ResourceLocation.fromNamespaceAndPath(
        CreateWaterparked.ID, "block/instrument/${kind.id}_$name"))

    private val hand = part(Instrument.SPEED, "hand")
    private val bell = part(Instrument.BELL, "bell")
    private val drum = part(Instrument.BRAKE, "drum")
    private val glass = part(Instrument.DISPATCH, "glass")
    private val pin = part(Instrument.MANIFEST, "pin")
    private val units = part(Instrument.DIVIDER, "units")
    private val tens = part(Instrument.DIVIDER, "tens")

    fun draw(be: SlideAttachmentBlockEntity, kind: Instrument, partial: Float, pose: PoseStack,
             buffers: MultiBufferSource, light: Int) {
        val level = be.level ?: return
        val state = be.blockState
        val axis = state.getValue(AXIS)
        val consumer = buffers.getBuffer(RenderType.solid())
        pose.pushPose()
        pose.translate(.5, .5, .5)
        // Same transform order as the blockstate variants. +Z is the positive shaft direction.
        if (axis != Direction.Axis.Z) pose.mulPose(Axis.YP.rotationDegrees(90f))
        if (axis == Direction.Axis.Y) pose.mulPose(Axis.XP.rotationDegrees(-90f))
        fun part(model: PartialModel) {
            pose.translate(-.5, -.5, -.5)
            RollerBufferDraw.draw(CachedBuffers.partial(model, state), pose, consumer, light)
        }
        if (kind == Instrument.BRAKE) {
            pose.mulPose(Axis.ZP.rotation(KineticBlockEntityRenderer.getAngleForBe(be, be.blockPos, axis)))
            part(drum)
        } else {
            val reading = be.entry?.data?.getInt(SlideInstrument.READING) ?: 0
            val motion = be.stationMotion ?: StationMotion().also { be.stationMotion = it }
            val time = if (level is PonderLevel) AnimationTickHolder.getRenderTime(level).toDouble()
                       else level.gameTime.toDouble() + partial
            motion.observe(reading, state.getValue(SlideAttachmentBlock.POWERED), time)
            when (kind) {
                Instrument.SPEED -> {
                    pose.mulPose(Axis.XP.rotationDegrees(motion.needleDegrees))
                    part(hand)
                }
                Instrument.BELL -> {
                    pose.mulPose(Axis.ZP.rotationDegrees(motion.bellDegrees))
                    part(bell)
                }
                Instrument.DISPATCH -> {
                    pose.mulPose(Axis.YP.rotationDegrees(motion.glassDegrees))
                    part(glass)
                }
                Instrument.MANIFEST -> {
                    pose.translate(0.0, motion.pinRise / 16.0, 0.0)
                    part(pin)
                }
                Instrument.DIVIDER -> {
                    pose.pushPose()
                    pose.mulPose(Axis.ZP.rotationDegrees(-36f * motion.units))
                    part(units)
                    pose.popPose()
                    pose.mulPose(Axis.ZP.rotationDegrees(-36f * motion.tens))
                    part(tens)
                }
                Instrument.BRAKE -> Unit
            }
        }
        pose.popPose()
    }
}
