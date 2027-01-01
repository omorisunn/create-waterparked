package net.omori_sunny.create_waterparked.client.portal

import com.mojang.blaze3d.pipeline.RenderTarget
import foundry.veil.api.client.render.VeilLevelPerspectiveRenderer
import net.minecraft.core.SectionPos
import net.neoforged.neoforge.client.event.RenderLevelStageEvent
import net.omori_sunny.create_waterparked.CreateWaterparked
import net.omori_sunny.create_waterparked.client.compat.IrisColorwheelCompat
import org.joml.Matrix4f
import org.joml.Matrix4fc
import java.util.concurrent.atomic.AtomicInteger

/** Visibility generations for Veil perspectives and optional Iris state restoration. */
internal object PortalIris {
    @get:JvmStatic val wrappedMain = PortalTarget<RenderTarget>()

    // Veil 4.1 gives Sodium one visibility generation per perspective. Iris
    // visits the same sections for shadows before the sky. Unless the colour
    // pass gets a fresh generation, its collector considers those regions
    // already submitted and whole chunks disappear behind the opening.
    private val generation: AtomicInteger? by lazy {
        runCatching {
            val field = VeilLevelPerspectiveRenderer::class.java.getDeclaredField("ID")
            check(field.trySetAccessible())
            field.get(null) as AtomicInteger
        }.onFailure {
            CreateWaterparked.LOGGER.warn("Could not separate Veil shadow and terrain lists for slide portals",it)
        }.getOrNull()
    }

    private var previousTraversal = Int.MIN_VALUE
    private var searchThread: Thread? = null

    // Only the search seed moves to the opening. Keep the original camera
    // for the frustum, fog, distance tests, shadow passes and translucent sort.
    @JvmStatic
    fun searchOrigin(original: SectionPos): SectionPos =
        if (searchThread === Thread.currentThread()) PortalRenderer.exitSection ?: original else original

    @JvmStatic
    fun afterTerrainTraversal() {
        searchThread = null
    }

    /** Flawless Frames can run more than one terrain search in a single
     * colour pass. Veil tags visited sections by perspective ID, while
     * Sodium discards the old list before every search. Reusing the ID
     * can leave the new terrain list empty. */
    @JvmStatic
    fun beforeTerrainTraversal() {
        if (!VeilLevelPerspectiveRenderer.isRenderingPerspective()) return
        val current = VeilLevelPerspectiveRenderer.getID()
        if (current == previousTraversal) generation?.compareAndSet(current, current + 1)
        previousTraversal = VeilLevelPerspectiveRenderer.getID()
        searchThread = if (!IrisColorwheelCompat.shadersInUse() || IrisColorwheelCompat.canCullAgainstCamera())
            Thread.currentThread() else null
    }

    fun afterSky(event: RenderLevelStageEvent) {
        if (!VeilLevelPerspectiveRenderer.isRenderingPerspective()) return
        val current = VeilLevelPerspectiveRenderer.getID()
        generation?.compareAndSet(current,current+1)
        // Both passes share an eye, but their frusta differ.
        event.levelRenderer.needsUpdate()
    }

    // Veil restores LevelRenderer.pipeline. Iris also keeps a separate
    // current pipeline in its manager and uses it after AFTER_LEVEL for
    // colour conversion. Re-select the main dimension once after all views.
    private class MainPass {
        private val iris = Class.forName("net.irisshaders.iris.Iris")
        private val manager = iris.getMethod("getPipelineManager")
        private val dimension = iris.getMethod("getCurrentDimension")
        private val select = manager.returnType.getMethod("preparePipeline",dimension.returnType)
        private val state = Class.forName("net.irisshaders.iris.uniforms.CapturedRenderingState")
        private val captured = state.getField("INSTANCE").get(null)
        private val view = state.getMethod("setGbufferModelView",Matrix4fc::class.java)
        private val projection = state.getMethod("setGbufferProjection",Matrix4f::class.java)

        fun restore(event: RenderLevelStageEvent) {
            select.invoke(manager.invoke(null),dimension.invoke(null))
            view.invoke(captured,event.modelViewMatrix)
            projection.invoke(captured,event.projectionMatrix)
        }
    }

    private var unavailable = false
    private var main: MainPass? = null

    fun restore(event: RenderLevelStageEvent) {
        if (unavailable) return
        runCatching {
            val pass = main ?: MainPass().also { main = it }
            pass.restore(event)
        }.onFailure {
            unavailable = true
            CreateWaterparked.LOGGER.warn("Could not restore Iris camera uniforms after a slide portal view",it)
        }
    }
}

/** Scope the wrapped target to a single Veil draw, including exceptional exits. */
internal class PortalTarget<T : Any> {
    private var active: T? = null

    fun matches(candidate: Any): Boolean = active === candidate

    inline fun <R> during(target: T?, draw: () -> R): R {
        val previous = active
        active = target
        return try {
            draw()
        } finally {
            active = previous
        }
    }
}
