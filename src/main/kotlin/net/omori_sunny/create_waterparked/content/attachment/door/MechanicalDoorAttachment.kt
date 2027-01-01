package net.omori_sunny.create_waterparked.content.attachment.door

import com.simibubi.create.content.redstone.displayLink.DisplayLinkBlock
import com.simibubi.create.foundation.blockEntity.behaviour.scrollValue.ScrollOptionBehaviour
import com.simibubi.create.foundation.item.TooltipHelper
import net.createmod.catnip.lang.LangBuilder
import net.minecraft.ChatFormatting
import net.minecraft.nbt.CompoundTag
import net.minecraft.network.chat.Component
import net.minecraft.server.level.ServerLevel
import net.minecraft.world.entity.Entity
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachment
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentEntry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentKinetics
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentType
import net.omori_sunny.create_waterparked.content.attachment.SlideHandleDistance

// shaft rotation drives it: positive speed opens, negative closes
class MechanicalDoorAttachment(
    type: SlideAttachmentType,
    entry: SlideAttachmentEntry
) : SlideAttachment(type, entry),
    net.omori_sunny.create_waterparked.content.attachment.IHaveSlideAttachmentEditor {

    override fun slideEditorKey(): String? = DoorStopDistanceEditor.EDITOR_KEY

    companion object {
        const val TAG_OPEN = "DoorOpenF"

        const val TAG_MODE = "DoorMode"

        const val TAG_STOP_L = "DoorStopL"

        const val TAG_STOP_R = "DoorStopR"

        private const val OPEN_PER_TICK_AT_REF = 1.0f / 37.5f
        private const val REF_SPEED = 16f

        fun stopL(data: CompoundTag): Float = SlideHandleDistance.read(data, TAG_STOP_L)

        fun stopR(data: CompoundTag): Float = SlideHandleDistance.read(data, TAG_STOP_R)
    }

    private var open = 0f
        set(value) {
            field = if (value.isFinite()) value.coerceIn(0f, 1f) else 0f
            data.putFloat(TAG_OPEN, field)
        }

    internal val fullyOpen get() = open >= 1f

    private var lastRiderSeen = Long.MIN_VALUE

    private var lastNotifiedPercent = -1

    init {
        open = data.getFloat(TAG_OPEN).coerceIn(0f, 1f)
    }

    // mirrored into the data so the client renderer can read the mode
    private fun currentMode(sab: SlideAttachmentBlockEntity): Int =
        (sab.getBehaviour(ScrollOptionBehaviour.TYPE) as? ScrollOptionBehaviour<*>)
            ?.value?.coerceIn(0, MechanicalDoorMode.entries.size - 1) ?: 0

    override fun serverTick(level: ServerLevel, sab: SlideAttachmentBlockEntity) {
        val mode = currentMode(sab)
        if (data.getInt(TAG_MODE) != mode) {
            data.putInt(TAG_MODE, mode)
            sync(sab)
        }
        val speed = SlideAttachmentKinetics.drivenSpeed(level, sab)
        if (speed == 0f || (speed < 0 && lastRiderSeen >= level.gameTime - 2)) return
        val before = open
        val delta = (speed / REF_SPEED) * OPEN_PER_TICK_AT_REF
        open = (open + delta).coerceIn(0f, 1f)
        if (open != before) {
            sync(sab)
            val percent = (open * 100f).toInt()
            if (percent != lastNotifiedPercent) {
                lastNotifiedPercent = percent
                DisplayLinkBlock.notifyGatherers(level, sab.blockPos)
            }
        }
    }

    override fun onTrigger(
        level: ServerLevel,
        sab: SlideAttachmentBlockEntity,
        candidate: Entity?,
        arc: Double
    ) {
        holdOpen(level.gameTime)
    }

    /** Also refreshed by individual ragdoll boxes crossing the panel plane. */
    internal fun holdOpen(tick: Long) {
        lastRiderSeen = tick
    }

    fun clears(halfX: Double, halfY: Double, ctx: net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelContext): Boolean {
        fun extent(angle: Float) = MechanicalDoorGeometry.bore(ctx.baseRadius,
            minOf(ctx.sectionMultAt(angle),ctx.sectionMultAt(angle+180f)))
        val x = extent(0f); val y = extent(90f)
        if (halfX > x || halfY > y) return false
        return when (MechanicalDoorMode.entries.getOrNull(data.getInt(TAG_MODE))) {
            MechanicalDoorMode.LIFT -> halfY <= y * open
            MechanicalDoorMode.APERTURE -> kotlin.math.hypot(halfX, halfY) <= minOf(x, y) * open
            else -> halfX <= x * open
        }
    }

    override fun addToGoggleTooltip(
        sab: SlideAttachmentBlockEntity,
        tooltip: MutableList<Component>,
        isPlayerSneaking: Boolean
    ) {
        speedGoggles(sab, tooltip)
        val progress = (open * 100f).toInt()
        val color = if (progress == 100) ChatFormatting.GREEN else ChatFormatting.GOLD
        LangBuilder(CreateWaterparked.ID).translate("gui.goggles.door_open_ratio").style(ChatFormatting.GRAY).space()
            .text(color, TooltipHelper.makeProgressBar(10, progress / 10)).text(color, "$progress%")
            .forGoggles(tooltip, 1)
    }

}
