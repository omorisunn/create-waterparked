package net.omori_sunny.create_waterparked.client.portal

import net.neoforged.fml.ModList
import java.lang.reflect.Method

/** Immersive Portals can reuse the game's main Camera to draw another
 * world. Respect its nested render stack without linking the optional mod
 * or claiming its stencil, framebuffer, hand or camera controls. */
internal object PortalPerspective {
    private var other: Method? = run {
        if (!ModList.get().isLoaded("immersive_portals")) return@run null
        val root = "qouteall.imm_ptl.core.render.context_management."
        listOf("WorldRenderInfo","PortalRendering").firstNotNullOfOrNull { name ->
            runCatching {
                Class.forName(root+name,false,javaClass.classLoader).getMethod("isRendering")
            }.getOrNull()
        }
    }

    fun nested(): Boolean {
        if (PortalRenderer.rendering) return true
        val active = other ?: return false
        return try {
            active.invoke(null) == true
        } catch (_: ReflectiveOperationException) {
            other = null
            false
        } catch (_: LinkageError) {
            other = null
            false
        }
    }
}
