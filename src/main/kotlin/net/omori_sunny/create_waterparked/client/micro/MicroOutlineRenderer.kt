package net.omori_sunny.create_waterparked.client.micro

import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.RenderType
import net.minecraft.world.phys.HitResult
import net.neoforged.neoforge.client.event.RenderHighlightEvent
import net.omori_sunny.create_waterparked.content.micro.*

object MicroOutlineRenderer {
    fun highlight(e: RenderHighlightEvent.Block) {
        val mc = Minecraft.getInstance()
        if (e.isCanceled || mc.options.hideGui || mc.screen != null) return
        val hit = e.target
        if (hit.type != HitResult.Type.BLOCK) return
        val pos = hit.blockPos
        val be = mc.level?.getBlockEntity(pos) as? MicroWaterparkBlockEntity ?: return
        val selected = MicroEdit.selected(hit,be) ?: return
        val camera = e.camera.position
        val box = MicroVoxelShapes.boxes[selected].bounds().inflate(.002).move(pos.x-camera.x,pos.y-camera.y,pos.z-camera.z)
        LevelRenderer.renderLineBox(e.poseStack,e.multiBufferSource.getBuffer(RenderType.lines()),box,0f,0f,0f,.4f)
        e.isCanceled = true
    }
}
