package net.omori_sunny.create_waterparked.client.editor.controlpoint

import net.minecraft.core.BlockPos
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.minecraft.network.chat.Component
import net.omori_sunny.create_waterparked.content.attachment.IHaveSlideAttachmentEditor
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentSite

@OnlyIn(Dist.CLIENT)
object SlideAttachmentEditorRegistry {

    private val factories = HashMap<String, (BlockPos) -> SlideControlPointEditor>()
    private val byPos = HashMap<BlockPos, SlideControlPointEditor>()

    @JvmStatic
    fun registerFactory(key: String, factory: (BlockPos) -> SlideControlPointEditor) {
        factories[key] = factory
    }

    internal fun lookup(pos: BlockPos): SlideControlPointEditor? = byPos[pos]

    @JvmStatic
    fun editorFor(be: SlideAttachmentBlockEntity): SlideControlPointEditor? {
        val key = (be.attachment() as? IHaveSlideAttachmentEditor)?.slideEditorKey()
        val factory = factories[key] ?: if (be.entry?.site == SlideAttachmentSite.INTERIOR)
            ::PositionEditor else return null
        val pos = be.blockPos
        val editor = byPos.getOrPut(pos) { factory(pos) }
        SlideControlPointEditor.register(editor)
        return editor
    }

    @JvmStatic
    fun discard(pos: BlockPos) {
        byPos.remove(pos)?.let(SlideControlPointEditor::unregister)
    }

    fun clear() { byPos.keys.toList().forEach(::discard) }

    // Interior attachments without dedicated settings still support the server's "t" edit.
    private class PositionEditor(pos: BlockPos) : SlideDistanceHandleEditor(pos, "position") {
        override val readoutKey = "create_waterparked.attachment.position"
        override val commitPrefix = ""
        override fun handleTag(side: Int) = ""
        override val positionOnly = true
        override fun line(): Component = Component.translatable(readoutKey, "%.2f".format(positionMeters()))
    }
}
