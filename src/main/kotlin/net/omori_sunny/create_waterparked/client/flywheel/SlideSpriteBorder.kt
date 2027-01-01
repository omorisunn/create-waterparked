package net.omori_sunny.create_waterparked.client.flywheel

/**
 * Width of the widest continuous opaque edge on a glass texture. Image coordinates
 * refer to one frame, not the full animation strip. Reserve at least one centre pixel
 * for the repeating part of the slide UVs. Only inspect the outer eight bands.
 */
internal inline fun slideSpriteBorder(width: Int, height: Int, alpha: (Int, Int) -> Int): Int {
    val limit = minOf(8, (minOf(width, height) - 1) / 2)
    if (limit <= 1) return 1
    var left = 0
    var right = 0
    var top = 0
    var bottom = 0
    for (i in 0 until limit) {
        if (left == i && (0 until height).all { alpha(i, it) >= 128 }) left++
        if (right == i && (0 until height).all { alpha(width - i - 1, it) >= 128 }) right++
        if (top == i && (0 until width).all { alpha(it, i) >= 128 }) top++
        if (bottom == i && (0 until width).all { alpha(it, height - i - 1) >= 128 }) bottom++
        if (maxOf(left, right, top, bottom) <= i) break
    }
    return maxOf(1, left, right, top, bottom)
}
