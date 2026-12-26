package net.omori_sunny.create_waterparked.content.attachment

import com.simibubi.create.content.kinetics.base.IRotate
import net.createmod.catnip.lang.LangBuilder
import net.minecraft.ChatFormatting
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.omori_sunny.create_waterparked.CreateWaterparked

// framework handles placement and detection; subclasses react
abstract class SlideAttachment(
    val type: SlideAttachmentType,
    val entry: SlideAttachmentEntry
) {

    // only while the host block is loaded
    open fun serverTick(level: ServerLevel, sab: SlideAttachmentBlockEntity) {}

    // The host may still be ticking while the other end of its curve is unloaded.
    open fun disconnected(sab: SlideAttachmentBlockEntity) {}

    // candidate is the triggering entity; arc is signed along the slide, negative upstream
    open fun onTrigger(
        level: ServerLevel,
        sab: SlideAttachmentBlockEntity,
        candidate: Entity?,
        arc: Double
    ) {}

    // only called when the type declares CUSTOM
    open fun shouldTrigger(level: ServerLevel, sab: SlideAttachmentBlockEntity, candidate: Entity): Boolean = false

    // null = no opinion; the framework keeps the minimum over all attachments
    open fun speedScale(candidate: Entity?): Double? = null

    // distance is the remaining arc length in blocks to the attachment
    open fun speedScaleAt(distance: Double): Double? = speedScale(null)

    // only reached while the player wears Engineer's Goggles
    open fun addToGoggleTooltip(
        sab: SlideAttachmentBlockEntity,
        tooltip: MutableList<Component>,
        isPlayerSneaking: Boolean
    ) {}

    val data: CompoundTag get() = entry.data

    protected fun speedGoggles(sab: SlideAttachmentBlockEntity, tooltip: MutableList<Component>) {
        IRotate.SpeedLevel.getFormattedSpeedText(sab.speed, sab.isOverStressed).forGoggles(tooltip, 1)
    }

    protected fun counterGoggles(sab: SlideAttachmentBlockEntity, tooltip: MutableList<Component>, label: String, count: Int) {
        LangBuilder(CreateWaterparked.ID).translate(label).style(ChatFormatting.GRAY)
            .space().text(ChatFormatting.GOLD, count.toString()).forGoggles(tooltip, 1)
        // The signal can stay high for several ticks after a rider has left. It is not an occupancy count.
        val powered = sab.blockState.getValue(SlideAttachmentBlock.POWERED)
        LangBuilder(CreateWaterparked.ID).translate("gui.goggles.redstone_output").style(ChatFormatting.GRAY)
            .space().text(if (powered) ChatFormatting.RED else ChatFormatting.DARK_GRAY, if (powered) "15" else "0")
            .forGoggles(tooltip, 1)
    }

    // marks the host changed so edits reach clients
    protected fun sync(sab: SlideAttachmentBlockEntity) {
        sab.setChanged()
        sab.notifyBlockUpdated()
    }
}
