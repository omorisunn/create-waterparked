package net.omori_sunny.create_waterparked.client.attachment

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.createmod.catnip.animation.AnimationTickHolder
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.renderer.LightTexture
import net.minecraft.client.renderer.MultiBufferSource
import net.minecraft.client.renderer.RenderType
import net.minecraft.client.renderer.texture.OverlayTexture
import net.minecraft.client.renderer.texture.TextureAtlas
import net.minecraft.client.renderer.texture.TextureAtlasSprite
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.level.block.state.BlockState
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentBlockEntity
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelContext
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelProvider.Quad
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladeRules
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladeMount
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.CrossBladeMesh
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.CrossBladeModelProvider

internal object CrossBladeRenderer {
    private data class Key(val revision: Long, val radius: Double, val reach: Double, val angle: Float,
                           val winding: Int, val base: Float, val profile: Int, val saddleMask: Int,
                           val material: BlockState)
    private val meshes = object : LinkedHashMap<Key,CrossBladeMesh>(64,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key,CrossBladeMesh>) = size > 128
    }
    private val textures = listOf("black","brass","stripe","iron","steel","edge").associateWith {
        ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "textures/block/cross_blade_$it.png")
    }

    fun clear() = meshes.clear()

    fun draw(be: SlideAttachmentBlockEntity, ctx: SlideAttachmentModelContext, poses: PoseStack,
             buffers: MultiBufferSource, light: Int, partial: Float, alpha: Int, material: TextureAtlasSprite?) {
        if (!CrossBladeModelProvider.fits(ctx)) return
        val angle = be.entry?.angle ?: return
        val mount = BladeMount(ctx,angle)
        val pivot = mount.pivot
        val key = Key(be.bindingRev, mount.radius, mount.reach, angle, mount.winding, ctx.baseRadius,
            ctx.sectionRadii.contentHashCode(), mount.saddleMask(), be.attachmentMaterial)
        val mesh = meshes.getOrPut(key) { mount.mesh() }
        val world = be.level ?: return
        val rotation = if (world is PonderLevel) (AnimationTickHolder.getRenderTime(world) * BladeRules.rpm(be.speed) * .3) % 360.0
            else be.bladePhase().at(world.gameTime, partial.toDouble())
        poses.translate(pivot.x,pivot.y,pivot.z)
        poses.pushPose()
        try {
            poses.mulPose(Axis.ZP.rotation(mount.support.toFloat()))
            emit(mesh.fixed, poses.last(), buffers, light, alpha, material)
        } finally { poses.popPose() }
        poses.mulPose(Axis.ZP.rotationDegrees(rotation.toFloat()))
        emit(mesh.rotor, poses.last(), buffers, light, alpha, null)
    }

    private fun emit(parts: Map<String,List<Quad>>, pose: PoseStack.Pose, buffers: MultiBufferSource,
                     light: Int, alpha: Int, material: TextureAtlasSprite?) {
        for ((name, faces) in parts) {
            val sprite = if (name == "beam") material else null
            val texture = if (sprite != null) TextureAtlas.LOCATION_BLOCKS else textures.getValue(if (name == "beam") "iron" else name)
            val consumer = buffers.getBuffer(if (alpha == 255) RenderType.entityCutout(texture) else RenderType.entityTranslucent(texture))
            val packed = if (name == "edge") LightTexture.pack(maxOf(11,LightTexture.block(light)),LightTexture.sky(light)) else light
            for (q in faces) {
                fun vertex(x: Double, y: Double, z: Double, u: Float, v: Float) {
                    consumer.addVertex(pose,x.toFloat(),y.toFloat(),z.toFloat()).setColor(255,255,255,alpha)
                        .setUv(sprite?.getU(u) ?: u,sprite?.getV(v) ?: v)
                        .setOverlay(OverlayTexture.NO_OVERLAY).setLight(packed)
                        .setNormal(pose,q.nx.toFloat(),q.ny.toFloat(),q.nz.toFloat())
                }
                vertex(q.x0,q.y0,q.z0,q.u0,q.v0); vertex(q.x1,q.y1,q.z1,q.u1,q.v1)
                vertex(q.x2,q.y2,q.z2,q.u2,q.v2); vertex(q.x3,q.y3,q.z3,q.u3,q.v3)
            }
        }
    }
}
