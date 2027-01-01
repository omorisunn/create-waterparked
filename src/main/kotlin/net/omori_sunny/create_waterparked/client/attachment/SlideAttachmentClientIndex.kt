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

    private val portalHosts = ConcurrentHashMap.newKeySet<SlideAttachmentBlockEntity>()
    internal var portalRevision = 0L
        private set
    internal fun portals(): Collection<SlideAttachmentBlockEntity> = portalHosts

    fun add(be: SlideAttachmentBlockEntity) {
        if (be.level !== net.minecraft.client.Minecraft.getInstance().level || be.entry == null) return
        // Repeated calls include block-entity updates for a flip or a new peer.
        if (be.type() === net.omori_sunny.create_waterparked.content.attachment.ModSlideAttachments.PORTAL) {
            portalHosts.add(be)
            portalRevision++
        }
        if (bes.add(be)) {
            CreateWaterparked.LOGGER.debug(
                "[SARender] index add at {} type={} size={}",
                be.blockPos, be.entry?.typeId, bes.size
            )
        }
    }

    fun remove(be: SlideAttachmentBlockEntity) {
        if (bes.remove(be)) {
            if (portalHosts.remove(be)) portalRevision++
            if (net.omori_sunny.create_waterparked.client.editor.SlideAttachmentEdit.isEditing(be)) net.omori_sunny.create_waterparked.client.editor.SlideAttachmentEdit.exit()
            CreateWaterparked.LOGGER.debug("[SARender] index remove at {} size={}", be.blockPos, bes.size)
        }
    }

    internal inline fun forEachLoaded(visit: (SlideAttachmentBlockEntity) -> Unit) {
        val level = net.minecraft.client.Minecraft.getInstance().level
        for (be in bes) if (!be.isRemoved && be.level === level && be.entry != null) visit(be)
    }

    fun all(): Collection<SlideAttachmentBlockEntity> = buildList { forEachLoaded { add(it) } }

    fun clear() {
        bes.clear()
        portalHosts.clear()
        portalRevision++
        net.omori_sunny.create_waterparked.client.editor.SlideAttachmentEdit.exit()
        net.omori_sunny.create_waterparked.client.editor.SlideAttachmentPlacement.clear()
        net.omori_sunny.create_waterparked.client.editor.controlpoint.SlideAttachmentEditorRegistry.clear()
    }
}
