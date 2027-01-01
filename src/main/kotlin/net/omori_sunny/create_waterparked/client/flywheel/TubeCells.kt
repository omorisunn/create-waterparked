package net.omori_sunny.create_waterparked.client.flywheel

import net.omori_sunny.create_waterparked.game.TubePolygon

/** Rendering, physical support hit tests and previews use the same angular grid. */
internal object TubeCells {
    inline fun visit(start: Float, width: Float, segments: Int,
                     emit: (lo: Float, hi: Float, f0: Float, f1: Float, rawLo: Float, rawHi: Float) -> Unit) =
        TubePolygon.visit(start, width, segments, emit)
}
