package net.omori_sunny.create_waterparked.client.editor

import dev.silvergold.simulatedcoasters.client.track.BezierHandleEditMode
import net.minecraft.client.Minecraft
import net.minecraft.core.BlockPos
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideAnchorBlockEntity
import net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideControlPointEditor

@OnlyIn(Dist.CLIENT)
object SlideEditState {

    enum class Mode { NONE, SLIDE, ATTACHMENT }

    private var mode = Mode.NONE
    private var attachmentPos: BlockPos? = null

    fun mode(): Mode = mode

    fun isEditingAttachment(): Boolean = mode == Mode.ATTACHMENT

    fun isEditingSlide(): Boolean = mode == Mode.SLIDE

    fun editingAttachmentPos(): BlockPos? = attachmentPos

    // caller has already validated the attachment
    fun enterAttachment(pos: BlockPos): Boolean {
        if (mode == Mode.ATTACHMENT && attachmentPos == pos) return false
        if (SlideControlPointEditor.anyDragging()) return false
        BezierHandleEditMode.getActiveAnchor()?.let {
            if (Minecraft.getInstance().level?.getBlockEntity(it) !is WaterslideAnchorBlockEntity) return false
            BezierHandleEditMode.clear()
        }
        mode = Mode.ATTACHMENT
        attachmentPos = pos
        SlideControlPointEditor.suppressNextGrab()
        return true
    }

    fun exitAttachment() {
        if (mode != Mode.ATTACHMENT) return
        mode = Mode.NONE
        attachmentPos = null
    }

    fun enterSlide() {
        if (mode == Mode.SLIDE) return
        if (mode == Mode.ATTACHMENT) {
            if (SlideControlPointEditor.anyDragging()) return
            attachmentPos = null
        }
        mode = Mode.SLIDE
    }

    fun exitSlide() {
        if (mode != Mode.SLIDE) return
        mode = Mode.NONE
    }

    fun clear() {
        mode = Mode.NONE
        attachmentPos = null
    }
}
