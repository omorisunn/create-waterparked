package net.omori_sunny.create_waterparked.content.micro

/**
 * A paid tap descends strictly from its rim. The next rim resets the height.
 * This leaves the payload compatible with 80-point paths and avoids drawing
 * (or applying water along) a diagonal connection back to the next nozzle.
 */
internal fun List<MicroPoint>.ringStreams(): List<List<MicroPoint>> {
    if (size < 2) return emptyList()
    return buildList(8) {
        var start = 0
        val points = this@ringStreams
        for (i in 1..points.size) {
            if (i < points.size && points[i].y < points[i-1].y) continue
            if (i-start >= 2) add(points.subList(start,i))
            start = i
        }
    }
}
