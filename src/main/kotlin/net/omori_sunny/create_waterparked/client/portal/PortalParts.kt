package net.omori_sunny.create_waterparked.client.portal

import dev.ryanhcode.sable.api.sublevel.SubLevelContainer
import dev.ryanhcode.sable.companion.math.BoundingBox3d
import dev.ryanhcode.sable.sublevel.ClientSubLevel
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.LevelRenderer
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.core.BlockPos
import net.minecraft.core.registries.BuiltInRegistries
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.omori_sunny.create_waterparked.client.SlideCameraHandler
import org.joml.Quaternionf
import kotlin.math.abs

/** Render the part of a limb already across the opening while awaiting the
 * torso crossing. Use SPR's own renderer, skin, equipment, scale and rotation.
 * The oblique near plane cuts these copies to the visible half. No sub-level
 * or entity is created, moved or updated for this draw. */
internal object PortalParts {
    private val part by lazy {
        BuiltInRegistries.BLOCK.getOptional(ResourceLocation.fromNamespaceAndPath(
            "sable_player_ragdoll","ragdoll_part")).orElse(null)
    }

    fun render(event: RenderLevelStageEvent, buffers: MultiBufferSource) {
        val mc = Minecraft.getInstance()
        val tx = PortalRenderer.captureView ?: (SlideCameraHandler.cameraPass
            ?.takeIf { event.camera === mc.gameRenderer.mainCamera && !PortalPerspective.nested() }) ?: return
        val block = part ?: return
        val level = mc.level ?: return
        val container = SubLevelContainer.getContainer(level) ?: return
        val center = tx.from.center
        val width = 2*(tx.from.radius*(tx.from.profile?.maxOrNull() ?: 1f)+2.0)
        val region = BoundingBox3d(AABB.ofSize(center,width,width,width))
        val pt = event.partialTick.getGameTimeDeltaPartialTick(false)
        val stack = event.poseStack
        for (sub in container.queryIntersecting(region)) {
            if (sub !is ClientSubLevel || sub.isRemoved || sub.level !== level) continue
            val plot = sub.getPlot()
            val chunk = plot.getChunk(plot.toLocal(plot.centerChunk)) ?: continue
            val at = plot.centerBlock
            if (chunk.getBlockState(at).block !== block) continue
            val pose = sub.renderPose(pt)
            val point = pose.transformPosition(at.center)
            val scale = pose.scale()
            val extent = maxOf(scale.x(),scale.y(),scale.z())
            if (abs(tx.from.depth(point)) > extent+1.25 || !tx.contains(point,-extent) ||
                point.distanceToSqr(center) >= point.distanceToSqr(tx.to.center)) continue
            val partEntity = chunk.getBlockEntity(at) ?: continue
            val renderer = mc.blockEntityRenderDispatcher.getRenderer(partEntity) ?: continue
            val origin = tx.point(pose.transformPosition(Vec3.atLowerCornerOf(at))).subtract(event.camera.position)
            val light = LevelRenderer.getLightColor(level,BlockPos.containing(point))
            stack.pushPose()
            try {
                stack.translate(origin.x,origin.y,origin.z)
                stack.mulPose(Quaternionf(tx.rotation().mul(pose.orientation())))
                stack.scale(scale.x().toFloat(),scale.y().toFloat(),scale.z().toFloat())
                renderer.render(partEntity,pt,stack,buffers,light,OverlayTexture.NO_OVERLAY)
            } finally {
                stack.popPose()
            }
        }
    }
}
