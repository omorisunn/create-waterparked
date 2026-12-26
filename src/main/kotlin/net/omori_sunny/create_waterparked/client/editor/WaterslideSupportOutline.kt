package net.omori_sunny.create_waterparked.client.editor

import com.mojang.blaze3d.vertex.PoseStack
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.world.item.AxeItem
import net.minecraft.world.phys.Vec3
import net.neoforged.api.distmarker.Dist
import net.neoforged.api.distmarker.OnlyIn
import org.joml.Matrix4f

@OnlyIn(Dist.CLIENT)
object WaterslideSupportOutline {
    @JvmStatic
    fun render(
        mc: Minecraft,
        poseStack: PoseStack,
        bufferSource: MultiBufferSource,
        cameraPos: Vec3,
        cameraRotation: Matrix4f
    ) {
        if (mc.screen != null || mc.options.hideGui || !mc.isWindowActive) return
        // Already transformed with the winning ray's pose; do not rebuild or transform a second time.
        val faces = WaterslideSupportEdit.outlineFaces()
        if (faces.isEmpty()) return
        val axe = mc.player?.mainHandItem?.item is AxeItem || mc.player?.offhandItem?.item is AxeItem
        val color = (if (axe) 0xFF4444 else WaterslideSupportEdit.HOVER_COLOR) or 0xff000000.toInt()
        val type = RenderType.lines()
        val lines = bufferSource.getBuffer(type)
        val pose = poseStack.last()
        val seen = HashSet<Pair<Vec3, Vec3>>()
        fun edge(a: Vec3, b: Vec3) {
            if ((b to a) in seen || !seen.add(a to b)) return
            val start = WaterslideEditorRenderTypes.worldToEye(cameraPos, cameraRotation, a)
            val end = WaterslideEditorRenderTypes.worldToEye(cameraPos, cameraRotation, b)
            val direction = org.joml.Vector3f(end).sub(start)
            if (direction.lengthSquared() < 1e-12f) return
            direction.normalize()
            lines.addVertex(pose, start.x, start.y, start.z).setColor(color)
                .setNormal(pose, direction.x, direction.y, direction.z)
            lines.addVertex(pose, end.x, end.y, end.z).setColor(color)
                .setNormal(pose, direction.x, direction.y, direction.z)
        }
        for (face in faces) {
            edge(face.a, face.b); edge(face.b, face.c)
            edge(face.c, face.d); edge(face.d, face.a)
        }
        if (bufferSource is MultiBufferSource.BufferSource) bufferSource.endBatch(type)
    }
}
