package net.omori_sunny.create_waterparked.client.portal

import com.mojang.blaze3d.systems.RenderSystem
import com.mojang.blaze3d.vertex.BufferUploader
import com.mojang.blaze3d.vertex.DefaultVertexFormat
import com.mojang.blaze3d.vertex.Tesselator
import com.mojang.blaze3d.vertex.VertexFormat
import foundry.veil.api.client.render.VeilLevelPerspectiveRenderer
import foundry.veil.api.client.render.framebuffer.AdvancedFbo
import net.minecraft.client.Minecraft
import net.minecraft.client.renderer.ShaderInstance
import net.minecraft.client.renderer.culling.Frustum
import net.minecraft.core.SectionPos
import net.minecraft.resources.ResourceLocation
import net.minecraft.world.phys.AABB
import net.minecraft.world.phys.Vec3
import net.neoforged.neoforge.client.event.RegisterShadersEvent
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.attachment.SlideAttachmentClientIndex
import net.omori_sunny.create_waterparked.client.compat.IrisColorwheelCompat
import net.omori_sunny.create_waterparked.client.flywheel.WaterslideTubeMesh
import net.omori_sunny.create_waterparked.config.ModClientConfig
import net.omori_sunny.create_waterparked.content.attachment.portal.*
import org.joml.Matrix4f
import org.joml.Quaternionf
import org.joml.Vector3d
import org.lwjgl.opengl.GL11
import org.lwjgl.opengl.GL33
import org.lwjgl.opengl.GL45
import org.lwjgl.BufferUtils

/** Render after the main world and before the hand. Veil (bundled with Sable)
 * scopes the secondary camera, frustum, light matrices, pipeline and render lists.
 * Veil has one secondary camera. Finish every world pass before drawing
 * the next one, and preserve each unfinished parent's colour and depth. */
internal object PortalRenderer {
    private var shader: ShaderInstance? = null
    private var target: AdvancedFbo? = null
    private val parents = arrayOfNulls<AdvancedFbo>(ModClientConfig.MAX_PORTAL_NESTING)
    private val lastUse = LongArray(parents.size)
    private val nestedBudgets = Array(parents.size) { PortalWindow.Budget() }
    private var nestingDepth = 0
    private var extraViews = 0
    @get:JvmStatic
    var targetVersion = -1
        private set
    private var failed = false
    var rendering = false
        private set
    @get:JvmStatic
    var virtualEye: Vec3? = null
        private set
    internal var exitSection: SectionPos? = null
        private set
    internal var captureView: PortalTransform? = null
        private set
    private val rims = arrayOfNulls<PortalRim>(8)
    private var nextRim = 0

    private fun rim(mapping: PortalTransform): PortalRim {
        val sides = WaterslideTubeMesh.crossSections()
        for (candidate in rims) if (candidate?.matches(mapping,sides) == true) return candidate
        return PortalRim(mapping,sides).also {
            rims[nextRim] = it
            nextRim = (nextRim + 1) % rims.size
        }
    }
    // Identical apertures can be visible directly, hidden through one doorway
    // and visible again through another. Only reuse a depth test on its own path.
    private data class Path(val parent: Path?, val center: Vec3)
    private class Aperture(val index: Int, val mapping: PortalTransform, val distance: Double,
                           val path: Path?, val query: PortalVisibility?, val rim: PortalRim, val window: PortalWindow,
                           val eye: Vec3, val source: PortalEnd, val bounds: PortalWindow.Bounds) {
        var draw = true
    }
    private val budget = PortalWindow.Budget()
    private val queries = HashMap<Path,PortalVisibility>()
    private val colors = BufferUtils.createByteBuffer(4)
    private var frame = 0L
    private var lastEye: Vec3? = null
    private var previousEye: Vec3? = null
    private val visible = ArrayList<Aperture>()
    private val closest = compareBy<Aperture> { it.distance }

    fun register(event: RegisterShadersEvent) {
        PortalWater.register(event)
        val id = ResourceLocation.fromNamespaceAndPath(CreateWaterparked.ID,"slide_portal")
        event.registerShader(ShaderInstance(event.resourceProvider,id,DefaultVertexFormat.POSITION)) { shader = it }
    }

    fun clear() {
        lastEye = null
        previousEye = null
        rims.fill(null)
        PortalViews.clear()
        visible.clear()
        for (query in queries.values) query.free()
        queries.clear()
        freeTargets()
        budget.reset()
        failed = false
    }

    private fun freeTargets() {
        target?.free()
        target = null
        for (i in parents.indices) {
            parents[i]?.free()
            parents[i] = null
            nestedBudgets[i].reset()
        }
    }

    private fun allocate(w: Int, h: Int): AdvancedFbo =
        AdvancedFbo.withSize(w,h).addColorTextureBuffer().setDepthTextureBuffer().build(true)

    private fun framebuffer(mc: Minecraft, tier: Int): AdvancedFbo {
        val w = PortalWindow.dimension(mc.mainRenderTarget.width,tier)
        val h = PortalWindow.dimension(mc.mainRenderTarget.height,tier)
        val old = target
        if (old != null && old.width == w && old.height == h) return old
        freeTargets()
        return allocate(w,h).also {
            target = it
            targetVersion--
        }
    }

    /** Slots are reused after a sibling has been composited. With Iris they
     * hold a copy of the parent. Otherwise each holds the child itself, so
     * a 50 px doorway never needs a full-screen depth/color copy. */
    private fun slot(depth: Int, width: Int, height: Int): AdvancedFbo {
        val index = depth - 1
        lastUse[index] = frame
        val old = parents[index]
        if (old != null && old.width == width && old.height == height) return old
        old?.free()
        parents[index] = null
        return allocate(width,height).also { parents[index] = it }
    }

    private var usingShaders = false
    private var exitFrustum: Frustum? = null
    val colorFrustum: Frustum?
        get() = exitFrustum?.takeIf { !usingShaders || IrisColorwheelCompat.canCullAgainstCamera() }

    // Flywheel and Colorwheel bind a separate R32F pyramid, never the scene depth here.
    // Keep their frustum tests. Only the secondary colour pass samples unobstructed Hi-Z.
    private val pyramidSwizzles = it.unimi.dsi.fastutil.ints.Int2IntOpenHashMap()

    @JvmStatic
    fun prepareDepthPyramid(texture: Int) {
        if (texture <= 0 || exitFrustum == null) return
        if (colorFrustum == null) {
            if (pyramidSwizzles.containsKey(texture))
                GL45.glTextureParameteri(texture, GL33.GL_TEXTURE_SWIZZLE_R, pyramidSwizzles.remove(texture))
            return
        }
        if (!pyramidSwizzles.containsKey(texture)) {
            pyramidSwizzles.put(texture, GL45.glGetTextureParameteri(texture, GL33.GL_TEXTURE_SWIZZLE_R))
            GL45.glTextureParameteri(texture, GL33.GL_TEXTURE_SWIZZLE_R, GL11.GL_ONE)
        }
    }

    private fun restorePyramids() {
        val it = pyramidSwizzles.int2IntEntrySet().fastIterator()
        while (it.hasNext()) {
            val e = it.next()
            if (GL11.glIsTexture(e.intKey)) GL45.glTextureParameteri(e.intKey, GL33.GL_TEXTURE_SWIZZLE_R, e.intValue)
        }
        pyramidSwizzles.clear()
    }

    fun afterSky(event: RenderLevelStageEvent) {
        if (captureView != null && usingShaders) PortalIris.afterSky(event)
    }

    private fun gather(event: RenderLevelStageEvent, vp: Matrix4f, width: Int, height: Int) {
        val eye = event.camera.position
        if (lastEye?.let { it.distanceToSqr(eye) > 1e-14 } != false) {
            previousEye = lastEye
            lastEye = eye
        }
        visible.clear()
        usingShaders = IrisColorwheelCompat.shadersInUse()
        val look = Vec3(event.camera.lookVector)
        frame++
        if (frame%60 == 0L) queries.values.removeIf { query ->
            if (query.expired(frame)) { query.free(); true } else false
        }
        val views = PortalViews.current()
        for (i in views.indices) {
            val item = project(i,views[i],eye,previousEye,look,event.frustum,vp,width,height) ?: continue
            visible.add(item)
        }
        visible.sortWith(closest)
    }

    private fun project(index: Int, mapping: PortalTransform, eye: Vec3, previous: Vec3?, look: Vec3,
                        frustum: Frustum, vp: Matrix4f, width: Int, height: Int,
                        cut: PortalPass.Cut? = null, bounds: PortalWindow.Bounds? = null, parent: Path? = null): Aperture? {
        val slice = mapping.from
        val radius = slice.radius*(slice.profile?.maxOrNull() ?: 1f)
        val offset = slice.center.subtract(eye)
        val distance = offset.lengthSqr()
        // A virtual eye often looks back at the outside of its entry tube.
        val depth = look.dot(offset)
        val extent = radius*radius*(1.0-look.dot(slice.normal).let { it*it }).coerceAtLeast(.0)
        if (depth < -.003 && depth*depth > extent) return null
        if (distance > (96.0+radius)*(96.0+radius)) return null
        if (distance > radius*radius && !frustum.isVisible(AABB.ofSize(slice.center,
                2*radius,2*radius,2*radius))) return null
        val origin = PortalProjection.stableEye(mapping,eye,previous) ?: return null
        val rim = rim(mapping)
        if (cut != null && !cut.admits(slice,rim)) return null
        val window = PortalWindow.project(slice,rim.points,vp,origin,width,height,usingShaders) ?: return null
        val region = if (bounds == null) window.bounds else bounds.intersect(window.bounds,width,height) ?: return null
        val path = if ((cut == null || parent != null) && PortalViews.stationary(index)) Path(parent,slice.center) else null
        val query = if (path != null && distance > (radius+3.0)*(radius+3.0))
            queries.getOrPut(path) { PortalVisibility() } else null
        return Aperture(index,mapping,distance,path,query,rim,window,origin,PortalViews.source(index),region)
    }

    fun between(from: Vec3, to: Vec3): PortalTransform? {
        var closest = Double.POSITIVE_INFINITY
        var pair: PortalTransform? = null
        val views = PortalViews.current()
        for (i in views.indices) {
            val mapping = views[i]
            val fraction = mapping.crossing(from,to)
            if (fraction != null && fraction < closest) {
                closest = fraction
                pair = mapping
            }
        }
        return pair
    }

    fun render(event: RenderLevelStageEvent) {
        val program = shader ?: return
        if (failed || PortalPerspective.nested()) return
        if (SlideAttachmentClientIndex.portals().isEmpty()) {
            if (target != null) clear()
            return
        }
        val mc = Minecraft.getInstance()
        if (event.camera !== mc.gameRenderer.mainCamera || event.levelRenderer !== mc.levelRenderer ||
            VeilLevelPerspectiveRenderer.isRenderingPerspective()) return
        val width = mc.mainRenderTarget.width
        val height = mc.mainRenderTarget.height
        if (width <= 0 || height <= 0) return
        val vp = Matrix4f(event.projectionMatrix).mul(event.modelViewMatrix)
        gather(event,vp,width,height)
        nestingDepth = ModClientConfig.portalNestingDepth()
        // A full-screen colour/depth pair can be large. Return it immediately
        // on a settings change or after the corresponding view has been idle.
        for (i in parents.indices) {
            if (parents[i] != null && (i >= nestingDepth || frame-lastUse[i] > 60)) {
                parents[i]?.free()
                parents[i] = null
                nestedBudgets[i].reset()
            }
        }
        if (visible.isEmpty()) return
        val look = Vec3(event.camera.lookVector)
        var requested = 0
        var planned = 0
        for (i in visible.indices) {
            val a = visible[i]
            a.draw = a.query?.needsView(frame,event.camera.position,look) != false
            // An early occlusion result may leave room for a later, wider
            // doorway. Size the target for every candidate we may promote.
            if (a.draw) {
                requested = maxOf(requested,a.window.tier)
                planned++
            }
        }
        val depth = GL11.glIsEnabled(GL11.GL_DEPTH_TEST)
        val cull = GL11.glIsEnabled(GL11.GL_CULL_FACE)
        val blend = GL11.glIsEnabled(GL11.GL_BLEND)
        val mask = GL11.glGetBoolean(GL11.GL_DEPTH_WRITEMASK)
        val depthFunc = GL11.glGetInteger(GL11.GL_DEPTH_FUNC)
        val texture = RenderSystem.getShaderTexture(0)
        val previous = RenderSystem.getShader()
        rendering = true
        var rendered = 0
        extraViews = maxOf(nestingDepth,PortalPass.EXTRA_VIEWS)
        try {
            val fbo = if (requested > 0) framebuffer(mc,budget.select(requested,System.nanoTime())) else target ?: return
            if (planned > 1) {
                mc.mainRenderTarget.bindWrite(true)
                preflight(visible, program, vp, look, fbo.getColorTextureAttachment(0).id, width, height, null)
            }
            for (i in visible.indices) {
                if (rendered >= 4) break
                val aperture = visible[i]
                if (aperture.draw && aperture.query?.visibleNow(frame) == false) continue
                val tx = aperture.mapping
                val eye = aperture.eye
                val draw = aperture.draw
                val crop = if (draw) aperture.window.crop(width,height,fbo.width,fbo.height) else PortalWindow.Crop.FULL
                val image = if (draw) {
                    rendered++
                    val pass = PortalPass.through(tx,eye,event.modelViewMatrix,event.camera.rotation(),
                        crop.projection(event.projectionMatrix),if (usingShaders) fbo.height else 0) ?: continue
                    val result = image(mc,event,program,fbo,aperture,pass,previousEye,aperture.bounds.crop(crop),1)
                    mc.mainRenderTarget.bindWrite(true)
                    PortalWater.overlay(mc,result,vp,tx,aperture.source,PortalViews.source(aperture.index xor 1),eye,crop)
                    result.getColorTextureAttachment(0).id
                } else fbo.getColorTextureAttachment(0).id
                composite(program,vp,aperture,look,image,crop,width,height)
            }
        } catch (e: LinkageError) {
            failed = true
            CreateWaterparked.LOGGER.error("Incompatible secondary camera renderer. Disabled slide portal views.",e)
        } catch (e: Exception) {
            failed = true
            CreateWaterparked.LOGGER.error("Could not render a slide portal. Will retry on resource reload.",e)
        } finally {
            rendering = false
            mc.mainRenderTarget.bindWrite(true)
            if (usingShaders && rendered > 0) PortalIris.restore(event)
            RenderSystem.setShaderTexture(0,texture)
            RenderSystem.setShader { previous }
            RenderSystem.depthFunc(depthFunc)
            RenderSystem.depthMask(mask)
            if (depth) RenderSystem.enableDepthTest() else RenderSystem.disableDepthTest()
            if (cull) RenderSystem.enableCull() else RenderSystem.disableCull()
            if (blend) RenderSystem.enableBlend() else RenderSystem.disableBlend()
        }
    }

    /** Test later openings against the current depth buffer before drawing
     * the closest view. A moving rider can travel too far in a single frame
     * to trust the previous query. Never stall waiting for the GPU. */
    private fun preflight(items: List<Aperture>, program: ShaderInstance, vp: Matrix4f, look: Vec3,
                          texture: Int, width: Int, height: Int, cut: PortalPass.Cut?) {
        var first = true
        for (item in items) {
            if (!item.draw) continue
            if (first) {
                first = false
                continue
            }
            if (item.query == null) continue
            item.draw = false
            composite(program,vp,item,look,texture,PortalWindow.Crop.FULL,width,height,cut)
            item.draw = true
        }
    }

    /** Iris keeps one fixed target so that its pipeline is never resized
     * mid-frame. Ordinary passes use the actual child window at each depth. */
    private fun image(mc: Minecraft, event: RenderLevelStageEvent, program: ShaderInstance,
                      fbo: AdvancedFbo, aperture: Aperture, pass: PortalPass, previous: Vec3?,
                      bounds: PortalWindow.Bounds, depth: Int): AdvancedFbo {
        val result = capture(mc,event,aperture.mapping,fbo,pass)
        if (depth > nestingDepth || extraViews <= 0) return result

        val views = PortalViews.current()
        val last = previous?.let(aperture.mapping::point)
        val look = Vec3(pass.orientation.transform(org.joml.Vector3f(0f,0f,-1f)))
        var children: ArrayList<Aperture>? = null
        for (i in views.indices) {
            if (i == (aperture.index xor 1)) continue // the doorway we just emerged from
            val child = project(i,views[i],pass.eye,last,look,pass.frustum,pass.vp,fbo.width,fbo.height,
                pass.cut,bounds,aperture.path) ?: continue
            if (children == null) children = ArrayList()
            children.add(child)
        }
        if (children == null) return result
        children.sortWith(closest)
        var request = 0
        var count = 0
        for (child in children) {
            child.draw = child.query?.needsView(frame,child.eye,look) != false
            if (child.draw) {
                request = maxOf(request, child.window.tier)
                count++
            }
        }
        if (count > 1) {
            result.bind(true)
            preflight(children,program,pass.vp,look,mc.mainRenderTarget.colorTextureId,fbo.width,fbo.height,pass.cut)
        }
        val tier = if (usingShaders || request == 0) PortalWindow.FULL
            else nestedBudgets[depth-1].select(request,System.nanoTime())
        val w = PortalWindow.nestedDimension(fbo.width,tier)
        val h = PortalWindow.nestedDimension(fbo.height,tier)
        var parent: AdvancedFbo? = null
        for (child in children) {
            if (extraViews <= 0) break
            if (!child.draw) {
                // Re-test on the parent's depth buffer without a copy or a world
                // pass. The main colour texture is separate from either target.
                (parent ?: result).bind(true)
                composite(program,pass.vp,child,look,mc.mainRenderTarget.colorTextureId,
                    PortalWindow.Crop.FULL,fbo.width,fbo.height,pass.cut)
                continue
            }
            if (child.query?.visibleNow(frame) == false) continue
            val tx = child.mapping
            val crop = child.window.crop(fbo.width,fbo.height,w,h)
            val next = PortalPass.through(tx,child.eye,pass.view,pass.orientation,crop.projection(pass.projection),
                if (usingShaders) fbo.height else 0) ?: continue
            val buffer = slot(depth,w,h)
            if (parent == null) {
                parent = if (usingShaders) {
                    result.resolveToAdvancedFbo(buffer)
                    buffer
                } else result
            }
            extraViews--
            val target = if (usingShaders) fbo else buffer
            val image = image(mc,event,program,target,child,next,last,child.bounds.crop(crop),depth+1)
            PortalWater.overlay(mc,image,pass.vp,tx,child.source,PortalViews.source(child.index xor 1),child.eye,crop,parent)
            parent.bind(true)
            composite(program,pass.vp,child,look,image.getColorTextureAttachment(0).id,
                crop,fbo.width,fbo.height,pass.cut)
        }
        return parent ?: result
    }

    private fun capture(mc: Minecraft, event: RenderLevelStageEvent, tx: PortalTransform, fbo: AdvancedFbo,
                        pass: PortalPass): AdvancedFbo {
        val pos = pass.eye
        // Veil appends the camera quaternion. Children still need the unmodified view.
        val beforeCamera = Matrix4f(pass.view).rotate(pass.orientation.conjugate(Quaternionf()))
        val distance = mc.options.effectiveRenderDistance.toFloat()
        RenderSystem.depthMask(true)
        fbo.clear()
        exitSection = pass.cut.terrainOrigin()
        exitFrustum = pass.frustum
        virtualEye = pos
        captureView = tx
        return try {
            PortalIris.wrappedMain.during(if (usingShaders) mc.mainRenderTarget else null) {
                VeilLevelPerspectiveRenderer.render(fbo,beforeCamera,pass.depthProjection,
                    Vector3d(pos.x,pos.y,pos.z),pass.orientation,distance,event.partialTick,false)
            }
        } finally {
            PortalIris.afterTerrainTraversal()
            exitSection = null
            captureView = null
            virtualEye = null
            exitFrustum = null
            restorePyramids()
        }
    }

    private fun composite(program: ShaderInstance, vp: Matrix4f, aperture: Aperture, look: Vec3,
                          texture: Int, crop: PortalWindow.Crop, width: Int, height: Int, cut: PortalPass.Cut? = null) {
        val query = aperture.query
        val measure = query?.begin(frame,aperture.eye,look) == true
        if (!aperture.draw) {
            if (!measure) return
            GL11.glGetBooleanv(GL11.GL_COLOR_WRITEMASK,colors)
            RenderSystem.colorMask(false,false,false,false)
        }
        try {
            drawFan(program,vp,aperture,texture,crop,width,height,cut)
        } finally {
            if (measure) query?.end()
            if (!aperture.draw) RenderSystem.colorMask(colors[0] != 0.toByte(),colors[1] != 0.toByte(),
                colors[2] != 0.toByte(),colors[3] != 0.toByte())
        }
    }

    private fun drawFan(program: ShaderInstance, vp: Matrix4f, aperture: Aperture, texture: Int,
                        crop: PortalWindow.Crop, width: Int, height: Int, cut: PortalPass.Cut?) {
        val eye = aperture.eye
        val from = aperture.mapping.from
        val origin = from.center.subtract(eye)
        RenderSystem.setShader { program }
        program.safeGetUniform("PortalViewProjection").set(vp)
        val parentExit = program.safeGetUniform("ParentExit")
        if (cut == null) parentExit.set(0f,0f,0f,1f)
        else parentExit.set(cut.normal.x.toFloat(),cut.normal.y.toFloat(),cut.normal.z.toFloat(),cut.offset(eye).toFloat())
        // Map actual fragment centres straight to the cropped target. A fan
        // clipped at the eye can have a badly conditioned interpolated XY/W.
        program.safeGetUniform("PortalCrop").set(crop.scaleX/width,crop.scaleY/height,
            .5f*(1f+crop.shiftX-crop.scaleX),.5f*(1f+crop.shiftY-crop.scaleY))
        RenderSystem.setShaderTexture(0,texture)
        RenderSystem.disableBlend()
        RenderSystem.disableCull()
        RenderSystem.enableDepthTest()
        RenderSystem.depthMask(aperture.draw)
        RenderSystem.depthFunc(GL11.GL_LEQUAL)
        val points = aperture.rim.points
        if (points.isEmpty()) return
        val mesh = Tesselator.getInstance().begin(VertexFormat.Mode.TRIANGLE_FAN,DefaultVertexFormat.POSITION)
        mesh.addVertex(origin.x.toFloat(),origin.y.toFloat(),origin.z.toFloat())
        for (i in 0..points.size) {
            val v = points[if (i == points.size) 0 else i]
            val p = origin.add(from.offset(v.x,v.y))
            mesh.addVertex(p.x.toFloat(),p.y.toFloat(),p.z.toFloat())
        }
        BufferUploader.drawWithShader(mesh.buildOrThrow())
    }
}
