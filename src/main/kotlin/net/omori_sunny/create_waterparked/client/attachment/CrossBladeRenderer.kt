package net.omori_sunny.create_waterparked.client.attachment

import com.mojang.blaze3d.vertex.PoseStack
import com.mojang.math.Axis
import net.createmod.catnip.animation.AnimationTickHolder
import net.createmod.ponder.api.level.PonderLevel
import net.minecraft.client.Minecraft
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
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentGeometry
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelContext
import net.omori_sunny.create_waterparked.content.attachment.SlideAttachmentModelProvider.Quad
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladePhase
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.BladeRules
import net.omori_sunny.create_waterparked.content.attachment.cross_blade.CrossBladeModelProvider
import net.omori_sunny.create_waterparked.content.waterslide.SectorMaterial
import net.omori_sunny.create_waterparked.content.waterslide.WaterslideSectorLayout
import java.util.WeakHashMap
import kotlin.math.atan2
import kotlin.math.min

internal object CrossBladeRenderer {
    private data class Key(val revision: Long, val radius: Double, val reach: Double, val angle: Float,
                           val winding: Int, val base: Float, val profile: Int, val saddleMask: Int,
                           val material: BlockState)
    private val meshes = object : LinkedHashMap<Key,CrossBladeMesh>(64,.75f,true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<Key,CrossBladeMesh>) = size > 128
    }
    private val phases = WeakHashMap<SlideAttachmentBlockEntity,BladePhase>()
    private val textures = listOf("black","brass","stripe","iron","steel","edge").associateWith {
        ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID, "textures/block/cross_blade_$it.png")
    }

    fun clear() { meshes.clear(); phases.clear() }
    fun tick() {
        val mc = Minecraft.getInstance()
        if (mc.isPaused) return
        // Only track BEs that have actually drawn, without walking all other attachments.
        val it = phases.entries.iterator()
        while (it.hasNext()) {
            val (be, phase) = it.next()
            if (be.isRemoved || be.level !== mc.level) it.remove() else phase.tick(be.speed)
        }
    }

    fun draw(be: SlideAttachmentBlockEntity, ctx: SlideAttachmentModelContext, poses: PoseStack,
             buffers: MultiBufferSource, light: Int, partial: Float, alpha: Int, material: TextureAtlasSprite?) {
        if (!CrossBladeModelProvider.fits(ctx)) return
        val pivot = CrossBladeModelProvider.pivot(ctx)
        val angle = be.entry?.angle ?: return
        val winding = if (SlideAttachmentGeometry.basis(ctx).second.dot(ctx.up) < 0) -1 else 1
        val rotorRadius = CrossBladeModelProvider.radius(ctx)
        val innerReach = (ctx.radius - .1f).coerceAtLeast(.05f).toDouble()
        val placed = ctx.sectorConfig?.let(WaterslideSectorLayout::place)
        fun solidAt(offset: Double): Boolean {
            if (placed == null) return true
            val theta = angle + winding * Math.toDegrees(offset).toFloat()
            return WaterslideSectorLayout.sectorAt(placed, theta)?.sector?.material != SectorMaterial.OPEN
        }
        val unit = min(1.0 / 16, rotorRadius / 9)
        val step = min(.17, 2 * unit / innerReach)
        var saddleMask = 0
        for (i in -2..2) {
            if (i == 0 || (solidAt((i - .5) * step) && solidAt((i + .5) * step))) {
                saddleMask = saddleMask or (1 shl (i + 2))
            }
        }
        val key = Key(be.bindingRev, rotorRadius, innerReach, angle, winding, ctx.baseRadius,
            ctx.sectionRadii.contentHashCode(), saddleMask, be.attachmentMaterial)
        val mesh = meshes.getOrPut(key) {
            CrossBladeMesh(
                key.radius,
                key.reach,
                wallAt = { offset ->
                    val theta = angle + winding * Math.toDegrees(offset).toFloat()
                    (ctx.baseRadius * ctx.sectionMultAt(theta) - .1f).coerceAtLeast(.05f).toDouble()
                },
                solidAt = ::solidAt
            )
        }
        val world = be.level
        val rotation = if (world is PonderLevel) (AnimationTickHolder.getRenderTime(world) * BladeRules.rpm(be.speed) * .3) % 360.0
            else phases.getOrPut(be) { BladePhase().also { it.tick(be.speed) } }.at(partial)
        poses.translate(pivot.x,pivot.y,pivot.z)
        poses.pushPose()
        try {
            poses.mulPose(Axis.ZP.rotation(atan2(-pivot.y,-pivot.x).toFloat()))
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
