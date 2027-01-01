package net.omori_sunny.create_waterparked.client.portal

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import foundry.veil.api.client.render.framebuffer.AdvancedFbo
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.ShaderInstance
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.water.WaterFlowSimulation
import net.omori_sunny.create_waterparked.client.water.render.LiquidMesh
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalEnd
import net.omori_sunny.create_waterparked.content.attachment.portal.PortalTransform
import net.omori_sunny.create_waterparked.game.flow.api.ArcSpan
import net.omori_sunny.create_waterparked.game.flow.api.FluidKey
import net.omori_sunny.create_waterparked.game.flow.api.SurfaceCrossSection
import net.omori_sunny.create_waterparked.game.flow.solver.SurfaceProfileBuilder
import net.omori_sunny.create_waterparked.game.flow.solver.unwrap
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL14
import kotlin.math.*

/** The two pipes can have independent pumps, speeds and bank angles. Only
 * crossfade on the part of the aperture wetted on BOTH sides. The extension
 * is a mask on existing top triangles, never a new surface or a flow link. */
internal class PortalWaterBand private constructor(val angle: Double, val half: Double,
                                                  val solid: Double, val reach: Double) {
    class Sample<F : Any>(val fluid: F, val arc: ArcSpan, val row: SurfaceCrossSection)

    companion object {
        fun at(water: WaterFlowSimulation.CurveWater, end: PortalEnd): Sample<FluidKey>? {
            if (water.field.edge.primaryStart != end.a.asLong()) return null
            val arc = water.geometry?.arcAt(end.t) ?: return null
            val span = water.field.sample(arc) ?: return null
            val row = SurfaceProfileBuilder.interpolate(span,arc) ?: return null
            return Sample(span.fluidKey,span.arc,row)
        }

        fun match(source: Sample<*>?, target: Sample<*>?, flipped: Boolean,
                  distance: Double, offAxis: Double): PortalWaterBand? {
            if (source == null || target == null || source.fluid != target.fluid) return null
            val a = source.row
            val b = target.row
            val other = unwrap(if (flipped) PI-b.centerAngle else b.centerAngle,a.centerAngle)
            val low = max(a.centerAngle-a.halfAngle,other-b.halfAngle)
            val high = min(a.centerAngle+a.halfAngle,other+b.halfAngle)
            if (low >= high || min(a.thickness,b.thickness) <= .0) return null
            val bottomA = a.surfaceRadius+a.thickness
            val bottomB = b.surfaceRadius+b.thickness
            if (a.surfaceRadius >= bottomB || b.surfaceRadius >= bottomA) return null

            // Project the radial step onto the source skin. The steeper
            // view near a crossing needs progressively less overlap. Keep
            // the exact clip at a dry boundary, a bank or a grazing eye.
            val radius = min(a.surfaceRadius,b.surfaceRadius)
            val clearance = radius-offAxis
            if (clearance <= 1e-4 || distance <= .0) return null
            val scale = distance/clearance
            val waves = min(.04,a.wallClearance*.45) + min(.04,b.wallClearance*.45)
            // Thickness varies across a bank. Sample the two shared edges
            // and the centre using the same area profile as the baked skin.
            fun drop(angle: Double): Double {
                val x = (angle-a.centerAngle)/a.halfAngle
                val y = (angle-other)/b.halfAngle * (if (flipped) -1 else 1)
                return SurfaceProfileBuilder.surfaceRadiusAt(a,bottomA,x) -
                    SurfaceProfileBuilder.surfaceRadiusAt(b,bottomB,y)
            }
            val step = max(.0,maxOf(drop(low),drop(high),drop((low+high)*.5))) + waves
            fun room(s: Sample<*>) = min(s.row.s-s.arc.s0,s.arc.s1-s.row.s)
            // Limit re-use to a short length of the same two spans. The
            // feather never grows beyond 16% of the eye-plane distance.
            val available = min(min(.35,distance*.16),min(room(source),room(target)))
            val reach = min(available,scale*(step+min(.08,radius*.06)))
            if (reach < 1e-5) return null
            return PortalWaterBand((low+high)*.5,(high-low)*.5,min(reach*.8,scale*step),reach)
        }
    }
}

/** The aperture is drawn after translucency. Keep the already shaded water
 * between the camera and the doorway, without sampling the active draw buffer. */
internal object PortalWater {
    private var shader: ShaderInstance? = null

    fun register(event: RegisterShadersEvent) {
        val id = ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"slide_portal_water")
        event.registerShader(ShaderInstance(event.resourceProvider,id,DefaultVertexFormat.POSITION_COLOR)) { shader = it }
    }

    fun overlay(mc: Minecraft, fbo: AdvancedFbo, vp: Matrix4f, mapping: PortalTransform,
                site: PortalEnd, exit: PortalEnd, eye: Vec3, crop: PortalWindow.Crop, parent: AdvancedFbo? = null) {
        val program = shader ?: return
        val level = mc.level ?: return
        val water = WaterFlowSimulation.resultFor(level,site.curve) ?: return
        if (!water.exists) return
        val main = mc.mainRenderTarget
        val color = parent?.getColorTextureAttachment(0)?.id ?: main.colorTextureId
        val depth = parent?.getDepthTextureAttachment()?.id ?: main.depthTextureId
        if (!fbo.isDepthTextureAttachment || fbo.getDepthTextureAttachment().id == depth ||
            fbo.getColorTextureAttachment(0).id == color) return

        val from = mapping.from
        val local = site.frame
        val localEye: Vec3
        val localVP: Matrix4f
        if (from === local) {
            localEye = eye
            localVP = vp
        } else {
            val transform = PortalTransform(local,from)
            val scale = from.radius/local.radius
            localEye = local.center.add(transform.inverse().vector(eye.subtract(from.center)).scale(1.0/scale))
            localVP = Matrix4f(vp).rotate(Quaternionf(transform.rotation())).scale(scale.toFloat())
        }
        val d = local.depth(localEye)
        val n = if (d >= .0) local.normal else local.normal.reverse()
        val relative = localEye.subtract(local.center)
        val source = PortalWaterBand.at(water,site)
        val target = if (source == null) null else WaterFlowSimulation.resultFor(level,exit.curve)?.let {
            PortalWaterBand.at(it,exit)
        }
        val band = PortalWaterBand.match(source,target,mapping.flipped,abs(d),sqrt(max(.0,relative.lengthSqr()-d*d)))
        val mesh = LiquidMesh.portalSurface(water,localEye,n,abs(d),LiquidMesh.renderSeconds(level),
            source?.row?.s,band?.reach ?: .0,target?.fluid) ?: return
        val src = GL11.glGetInteger(GL14.GL_BLEND_SRC_RGB)
        val dst = GL11.glGetInteger(GL14.GL_BLEND_DST_RGB)
        val srcAlpha = GL11.glGetInteger(GL14.GL_BLEND_SRC_ALPHA)
        val dstAlpha = GL11.glGetInteger(GL14.GL_BLEND_DST_ALPHA)
        try {
            // The remote pass has finished. Its depth has no further consumers.
            fbo.bind(true)
            RenderSystem.depthMask(true)
            fbo.clear(GL11.GL_DEPTH_BUFFER_BIT)
            RenderSystem.enableDepthTest()
            RenderSystem.depthFunc(GL11.GL_LESS)
            RenderSystem.disableCull()
            RenderSystem.enableBlend()
            RenderSystem.blendFuncSeparate(GL11.GL_SRC_ALPHA,GL11.GL_ONE_MINUS_SRC_ALPHA,GL11.GL_ZERO,GL11.GL_ONE)
            RenderSystem.setShaderTexture(0,color)
            RenderSystem.setShader { program }
            program.safeGetUniform("PortalViewProjection").set(localVP)
            program.safeGetUniform("PortalPlane").set(n.x.toFloat(),n.y.toFloat(),n.z.toFloat(),abs(d).toFloat())
            program.safeGetUniform("PortalCrop").set(crop.scaleX,crop.scaleY,crop.shiftX,crop.shiftY)
            program.safeGetUniform("PortalEye").set(relative.x.toFloat(),relative.y.toFloat(),relative.z.toFloat())
            val overlap = program.safeGetUniform("PortalOverlap")
            val extent = program.safeGetUniform("PortalExtent")
            if (band == null) {
                overlap.set(0f,0f,0f,1f)
                extent.set(0f,0f)
            } else {
                val dir = local.offset(cos(band.angle),sin(band.angle))
                overlap.set(dir.x.toFloat(),dir.y.toFloat(),dir.z.toFloat(),cos(band.half).toFloat())
                extent.set(band.solid.toFloat(),band.reach.toFloat())
            }
            BufferUploader.drawWithShader(mesh)
        } finally {
            if (parent == null) main.bindWrite(true) else parent.bind(true)
            RenderSystem.blendFuncSeparate(src,dst,srcAlpha,dstAlpha)
        }
    }
}
