package net.omori_sunny.create_waterparked.client.ponder

import com.mojang.blaze3d.vertex.VertexSorting

// Ponder's GUI projection is orthographic, but PonderUI selects DISTANCE_TO_ORIGIN for uploads.
internal val ponderDepthOrder: VertexSorting = VertexSorting.ORTHOGRAPHIC_Z

/** Ponder flushes a shared builder when the type changes. Glass and slide water must sort together. */
internal class PonderLayers<T : Any>(private val glass: T, private val slide: T, private val fluid: T,
                                     private val slidePass: T, private val ribbonPass: T) {
    inline fun <B> route(type: T, normal: (T) -> B, late: (T) -> B): B = when {
        type === glass || type === slide -> late(slidePass)
        type === fluid -> late(ribbonPass)
        else -> normal(type)
    }
}
