package net.omori_sunny.create_waterparked.client.attachment

import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import java.util.concurrent.ConcurrentHashMap

// client-side set of loaded SAB BEs (rebuilt from BE load/remove events);
// the attachment renderer walks this to draw every live attachment
@OnlyIn(Dist.CLIENT)
object SlideAttachmentClientIndex {

    private val bes = ConcurrentHashMap.newKeySet<SlideAttachmentBlockEntity>()

    fun add(be: SlideAttachmentBlockEntity) {
        if (be.level === net.minecraft.client.Minecraft.getInstance().level && be.entry != null && bes.add(be)) {
            CreateWaterparked.LOGGER.debug(
                "[SARender] index add at {} type={} size={}",
                be.blockPos, be.entry?.typeId, bes.size
            )
        }
    }

    fun remove(be: SlideAttachmentBlockEntity) {
        if (bes.remove(be)) {
            if (net.omori_sunny.create_waterparked.client.editor.SlideAttachmentEdit.isEditing(be)) net.omori_sunny.create_waterparked.client.editor.SlideAttachmentEdit.exit()
            CreateWaterparked.LOGGER.debug("[SARender] index remove at {} size={}", be.blockPos, bes.size)
        }
    }

    fun all(): Collection<SlideAttachmentBlockEntity> {
        val level = net.minecraft.client.Minecraft.getInstance().level
        return bes.filter { !it.isRemoved && it.level === level && it.entry != null }
    }
    fun clear() {
        bes.clear()
        net.omori_sunny.create_waterparked.client.editor.SlideAttachmentEdit.exit()
        net.omori_sunny.create_waterparked.client.editor.SlideAttachmentPlacement.clear()
        net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideAttachmentEditorRegistry.clear()
    }
}
