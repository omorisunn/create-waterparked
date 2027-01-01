package net.omori_sunny.create_waterparked.content.gallery

/** One texel per sixteenth of a block. The frame, water and wake are misses. */
internal object GalleryArt {
    const val SIZE = 16
    fun pixel(coordinate: Double) = (coordinate * SIZE).toInt().coerceAtMost(SIZE - 1)

    fun ring(x: Int, y: Int): Int {
        // Pixel centres in half-pixels from the bull's-eye. Diameters are 4, 8 and 13 pixels.
        val dx = 2 * x + 1 - SIZE
        val dy = 2 * y + 1 - SIZE
        return when (dx * dx + dy * dy) {
            in 0..16 -> 3
            in 17..64 -> 2
            in 65..169 -> 1
            else -> 0
        }
    }

    // The duck zigzags up the channel. The red wing (+) awards three points.
    private val left = intArrayOf(2, 3, 4, 5, 6, 5, 4, 3, 2, 3, 4, 5, 6, 5, 4, 3)
    private fun top(points: Int) = 8 - points / 2
    private val mask = arrayOf(
        "....###.",
        "...####.",
        "...#####",
        "#...###.",
        "##++###.",
        ".#++##..",
        "..###..."
    )

    fun duck(points: Int, x: Int, y: Int) = when (mask.getOrNull(y - top(points))?.getOrNull(x - left[points])) {
        '+' -> 3
        '#' -> 1
        else -> 0
    }

    fun wingX(points: Int) = left[points] + 3
    fun wingY(points: Int) = top(points) + 5
}
